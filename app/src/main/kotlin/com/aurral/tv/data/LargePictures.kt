package com.aurral.tv.data

import android.content.Context
import android.graphics.BitmapFactory
import coil3.ImageLoader
import coil3.network.HttpException
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.largerPicture
import com.aurral.tv.core.samePicture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** How much of the width it is shown at a picture must have. One a little small doesn't show from the sofa. */
private const val ENOUGH = 0.8f

/** Two pictures are compared at this size. */
private const val LOOK_PX = 64

/**
 * Finds a larger version of a picture that is to be drawn over much of the
 * screen. What the server gives is often 500 wide, its own copy as well as the
 * catalogue's, while the place it came from has more. Only ever another size of
 * the same picture: a cover someone chose themselves stays.
 */
class LargePictures(private val context: Context, private val api: () -> AurralApi?, private val loader: () -> ImageLoader) {
    /** The larger version by width and address, empty where there is none. */
    private val known = ConcurrentHashMap<String, String>()

    /** The larger version of the picture at [url], if [find] has found it before. */
    fun known(url: String, width: Int): String? = known["$width $url"]?.ifEmpty { null }

    /** The address of a larger version of the picture at [url], shown [width] wide; null when it is large enough, or there is none. */
    suspend fun find(url: String, width: Int): String? {
        val key = "$width $url"
        known[key]?.let { return it.ifEmpty { null } }
        // Nothing is known for good when the server, or the place a picture is from, can't be reached just now.
        return try {
            val small = look(url) ?: return null
            val larger = if (small.width >= width * ENOUGH) null else {
                source(url)?.let { largerPicture(it, width) }?.takeIf { it != url }
                    ?.takeIf { address -> look(address)?.let { it.width > small.width && samePicture(small.pixels, it.pixels, LOOK_PX) } == true }
            }
            known[key] = larger.orEmpty()
            larger
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** Where the picture at [url] is from, for one on the Aurral server; [url] itself for any other. */
    private suspend fun source(url: String): String? {
        val api = api() ?: return null
        val path = url.removePrefix(api.serverUrl.trimEnd('/')).substringBefore('?')
        if (path.startsWith("http")) return url
        ARTIST.find(path)?.let { return api.artistPicture(it.groupValues[1]) }
        LIBRARY_ARTIST.find(path)?.let { found -> return api.artistAlbums(found.groupValues[1]).first?.mbid?.let { api.artistPicture(it) } }
        RELEASE_GROUP.find(path)?.let { return api.releaseGroup(it.groupValues[1]).coverUrl }
        LIBRARY_ALBUM.find(path)?.let { found -> return api.album(found.groupValues[1])?.releaseGroupMbid?.let { api.releaseGroup(it).coverUrl } }
        return null
    }

    private class Look(val width: Int, val pixels: IntArray)

    /** The picture at [url] in few pixels, with the width it really has. Null when there is none there; fails when that can't be told. */
    private suspend fun look(url: String): Look? {
        val request = ImageRequest.Builder(context).data(url).size(LOOK_PX, LOOK_PX)
            // Its pixels are read, which one in the graphics card's memory doesn't allow.
            .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()
        val result = when (val answer = loader().execute(request)) {
            is SuccessResult -> answer
            is ErrorResult -> if (answer.throwable.isForNow()) throw answer.throwable else return null
        }
        return withContext(Dispatchers.IO) {
            // As it was loaded it is on the TV now, whole.
            val whole = loader().diskCache?.openSnapshot(result.diskCacheKey ?: url)?.use { saved ->
                BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(saved.data.toString(), it) }.outWidth
            } ?: return@withContext null
            val pixels = IntArray(LOOK_PX * LOOK_PX)
            result.image.toBitmap(LOOK_PX, LOOK_PX).getPixels(pixels, 0, LOOK_PX, 0, 0, LOOK_PX, LOOK_PX)
            Look(whole, pixels)
        }
    }

    /** Whether trying again later may go better: nothing was reached, or it was too busy to answer. */
    private fun Throwable.isForNow(): Boolean = this is IOException || this is HttpException && (response.code >= 500 || response.code in PASSING)

    private companion object {
        /** Request Timeout and Too Many Requests. */
        val PASSING = setOf(408, 429)
        val ARTIST = Regex("^/api/artists/([^/]+)/image$")
        val LIBRARY_ARTIST = Regex("^/api/library/artists/([^/]+)/cover$")
        val LIBRARY_ALBUM = Regex("^/api/library/albums/([^/]+)/cover$")
        val RELEASE_GROUP = Regex("^/api/artists/release-group/([^/]+)/cover/image$")
    }
}
