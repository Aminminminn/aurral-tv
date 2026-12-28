package com.aurral.tv.data

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import com.aurral.tv.BuildConfig
import com.aurral.tv.MainActivity
import com.aurral.tv.aurralApp
import com.aurral.tv.core.AurralJson
import com.aurral.tv.core.compareVersions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Finds a newer version among this app's releases on GitHub, downloads it and
 * has Android install it. The only server it talks to is GitHub, and it sends
 * nothing about the user. Android itself refuses an update signed with another key.
 */
class Updater(
    private val context: Context,
    private val scope: CoroutineScope,
    /** Where the latest release is described. */
    private val feed: String = BuildConfig.UPDATE_FEED,
    /** What the address of every file of a release starts with. */
    private val downloads: String = BuildConfig.UPDATE_DOWNLOADS,
    private val current: String = BuildConfig.VERSION_NAME,
) {
    /** A version downloaded and checked, with what is new in it. */
    data class Update(val version: String, val news: List<String>, val apk: File, val profile: File?)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class UpToDate(val version: String) : State
        data class Downloading(val version: String, val percent: Int) : State
        data class Ready(val update: Update) : State
        data class Installing(val version: String) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null
    private val store get() = context.aurralApp.store
    private val folder get() = File(context.cacheDir, "updates")

    // Its own client: the app's adds the user's token and proxy headers for their server.
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.MINUTES)
            .build()
    }

    /** Looks for a newer version and downloads it. A [quiet] look, one nobody asked for, says nothing when it fails. */
    fun check(quiet: Boolean = false) {
        if (job?.isActive == true || _state.value is State.Installing) return
        val before = _state.value
        job = scope.launch {
            if (before !is State.Ready) _state.value = State.Checking
            _state.value = try {
                val update = withContext(Dispatchers.IO) { find() }
                if (update == null) State.UpToDate(current) else State.Ready(update)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No update: $e")
                when {
                    before is State.Ready && before.update.apk.exists() -> before
                    quiet -> State.Idle
                    e is Refused -> State.Failed(e.message.orEmpty())
                    else -> State.Failed("Couldn't get the update from GitHub. Check the TV's internet connection and try again.")
                }
            }
            // Allowing Aurral to install can close it, and this carries on from there.
            (_state.value as? State.Ready)?.let { if (store.updateWanted == it.update.version && mayInstall()) install(it.update) }
        }
    }

    private fun find(): Update? {
        val release = get(feed) { AurralJson.decodeFromString(Release.serializer(), it.string()) }
        val version = release.tagName.removePrefix("v")
        val old = folder.listFiles().orEmpty().toMutableList()
        try {
            if (compareVersions(version, current) <= 0) return null
            val apk = release.assets.firstOrNull { it.name == APK } ?: throw Refused("Version $version can't be downloaded yet. Try again later.")
            // What the TV should compile when it installs. Without it the app stutters until the TV's next night.
            val profile = release.assets.firstOrNull { Build.VERSION.SDK_INT >= 28 && it.name == if (Build.VERSION.SDK_INT >= 31) PROFILE_12 else PROFILE_9 }
            folder.mkdirs()
            val file = File(folder, "$version.apk").also(old::remove)
            if (!(file.exists() && file.matches(apk))) download(apk, file, version)
            verify(file)
            val compiled = File(folder, "$version.dm").also(old::remove)
            val withProfile = profile?.digest != null && runCatching { if (!(compiled.exists() && compiled.matches(profile))) download(profile, compiled, null) }.isSuccess
            return Update(version, newsIn(release.body.orEmpty()), file, compiled.takeIf { withProfile })
        } finally {
            old.forEach { it.delete() }
        }
    }

    private fun <T> get(url: String, read: (okhttp3.ResponseBody) -> T): T {
        val request = Request.Builder().url(url).header("User-Agent", "AurralTV/$current").build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("${response.code} from ${response.request.url.host}")
            read(response.body)
        }
    }

    private fun download(asset: Asset, to: File, version: String?) {
        if (!asset.url.startsWith(downloads)) throw Refused("The update isn't among this app's releases, so it wasn't downloaded.")
        if (asset.size > MAX_BYTES) throw Refused("The update is larger than it should be, so it wasn't downloaded.")
        val part = File(to.path + ".part")
        get(asset.url) { body ->
            body.byteStream().use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        read += n
                        if (read > MAX_BYTES) throw Refused("The update is larger than it should be, so it wasn't downloaded.")
                        output.write(buffer, 0, n)
                        if (version != null && asset.size > 0) _state.value = State.Downloading(version, (read * 100 / asset.size).toInt().coerceAtMost(100))
                    }
                }
            }
        }
        if (!part.matches(asset)) {
            part.delete()
            throw IOException("${asset.name} came damaged")
        }
        if (!part.renameTo(to)) throw IOException("Can't keep ${to.name}")
    }

    private fun File.matches(asset: Asset): Boolean {
        val expected = asset.digest?.removePrefix("sha256:") ?: return asset.size == 0L || length() == asset.size
        val sum = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; sum.update(buffer, 0, n) }
        }
        return sum.digest().joinToString("") { "%02x".format(it) } == expected
    }

    /** That the file is this app, newer, and signed with the same key, so that the user isn't sent to an installer that says no. */
    @SuppressLint("PackageManagerGetSignatures")
    private fun verify(file: File) {
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(file.path, SIGNERS) ?: run { file.delete(); throw Refused("The download isn't an app. Try again later.") }
        val installed = pm.getPackageInfo(context.packageName, SIGNERS)
        if (archive.packageName != installed.packageName) throw Refused("The download is another app, so it wasn't installed.")
        if (PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installed)) throw Refused("The download isn't newer than this version.")
        if (signers(archive) != signers(installed)) throw Refused("The update isn't signed with this app's key, so it wasn't installed.")
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val signing = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else null
        // Android 9 gives a file's signers only in the old way.
        return (signing?.takeIf { it.isNotEmpty() } ?: info.signatures).orEmpty().map { it.toCharsString() }.toSet()
    }

    /** Whether Android lets this app install apps, which the user has to allow once. */
    fun mayInstall(): Boolean = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    /** Opens the TV's page where the user allows Aurral to install its updates; [update] is installed once they have. */
    fun askToAllow(update: Update) {
        if (Build.VERSION.SDK_INT < 26) return
        store.updateWanted = update.version
        val page = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
        try {
            context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            _state.value = State.Failed("Allow Aurral to install apps in the TV's settings, under unknown sources. Then try again.")
        }
    }

    /** The app came to the front: from the page above, perhaps. */
    fun resumed() {
        if (_state.value is State.Installing) {
            // Left Android's question without an answer. Had it been yes, this app would be gone by then.
            scope.launch {
                delay(20_000)
                if (_state.value is State.Installing) result(PackageInstaller.STATUS_FAILURE_ABORTED, "no answer")
            }
            return
        }
        val ready = _state.value as? State.Ready ?: return
        if (store.updateWanted != ready.update.version) return
        if (mayInstall()) install(ready.update) else store.updateWanted = null
    }

    /** Hands [update] to Android, which asks the user once more, or from Android 12 on may not need to. This app is closed for it. */
    fun install(update: Update) {
        store.updateWanted = null
        _state.value = State.Installing(update.version)
        scope.launch {
            try {
                withContext(Dispatchers.IO) { commit(update) }
            } catch (e: Exception) {
                Log.w(TAG, "Can't install", e)
                _state.value = State.Failed("The TV couldn't start installing the update. Try again.")
            }
        }
    }

    // Android writes the result into the intent, so it can't be immutable.
    @SuppressLint("UnspecifiedImmutableFlag")
    private fun commit(update: Update) {
        val installer = context.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            // The profile belongs to the APK of the same name.
            for ((name, file) in listOfNotNull("base.apk" to update.apk, update.profile?.let { "base.dm" to it })) {
                session.openWrite(name, 0, file.length()).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            store.updatingTo = update.version
            session.commit(PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java), flags).intentSender)
        }
    }

    internal fun result(status: Int, message: String?) {
        val version = (_state.value as? State.Installing)?.version ?: return
        Log.w(TAG, "Installing $version ended with $status: $message")
        store.updatingTo = null
        if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            // The user said no. It stays in Settings for when they change their mind.
            _state.value = State.Idle
            check(quiet = true)
        } else {
            _state.value = State.Failed(
                if (status == PackageInstaller.STATUS_FAILURE_STORAGE) "There isn't enough space on the TV for the update. Remove something and try again."
                else "The TV didn't install the update. Try again.",
            )
        }
    }

    /** What can go wrong that the user should read. */
    private class Refused(message: String) : Exception(message)

    @Serializable
    private data class Release(@SerialName("tag_name") val tagName: String, val body: String? = null, val assets: List<Asset> = emptyList())

    @Serializable
    private data class Asset(val name: String, @SerialName("browser_download_url") val url: String, val size: Long = 0, val digest: String? = null)

    companion object {
        /** What a release's files are called; `scripts/release.sh` names them so. */
        private const val APK = "aurral-tv.apk"
        private const val PROFILE_9 = "aurral-tv-android9.dm"
        private const val PROFILE_12 = "aurral-tv-android12.dm"
        private const val MAX_BYTES = 100L * 1024 * 1024
        private const val TAG = "AurralUpdater"

        @Suppress("DEPRECATION")
        private val SIGNERS = PackageManager.GET_SIGNATURES or if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0

        /** The first points of a release's notes, without their Markdown. */
        internal fun newsIn(notes: String): List<String> = notes.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("- ") || it.startsWith("* ") }
            .map { it.drop(2).replace(Regex("\\[([^]]*)]\\([^)]*\\)"), "$1").replace("**", "").replace("`", "").trim() }
            .filter { it.isNotEmpty() }.take(4).toList()
    }
}

/** Hears from Android how installing an update goes, and opens the app again once it is done. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.aurralApp
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // From Android 10 on, an app can't come to the front by itself.
            if (app.store.updatingTo == BuildConfig.VERSION_NAME && Build.VERSION.SDK_INT < 29) {
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let {
                context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> app.updater.result(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }
}
