package com.aurral.tv.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.behindText
import com.aurral.tv.core.softBackdrop
import com.aurral.tv.playback.artworkUrl
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.opaque
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Covers are blurred at this size; stretching them over the screen smooths them further. */
private const val COVER_PX = 64

/** The last cover made, for the next page that shows it: Now Playing and the idle screen share one. */
private class SoftCover(val url: String, val image: ImageBitmap)

private var lastCover: SoftCover? = null
private val making = Mutex()

/** The pixels of the picture at [url], [COVER_PX] each way; null when it can't be had. */
private suspend fun coverPixels(context: Context, url: String): IntArray? {
    // Its pixels are read back, which one in the graphics card's memory doesn't allow.
    val request = ImageRequest.Builder(context).data(url).size(COVER_PX, COVER_PX).allowHardware(false).build()
    val image = SingletonImageLoader.get(context).execute(request).image ?: return null
    return withContext(Dispatchers.Default) {
        IntArray(COVER_PX * COVER_PX).also { image.toBitmap(COVER_PX, COVER_PX).getPixels(it, 0, COVER_PX, 0, 0, COVER_PX, COVER_PX) }
    }
}

internal suspend fun softCover(context: Context, url: String): ImageBitmap? = making.withLock {
    lastCover?.takeIf { it.url == url }?.let { return it.image }
    val pixels = coverPixels(context, url) ?: return null
    val soft = withContext(Dispatchers.Default) {
        Bitmap.createBitmap(softBackdrop(pixels, COVER_PX, COVER_PX, light = false), COVER_PX, COVER_PX, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    lastCover = SoftCover(url, soft)
    soft
}

/**
 * The colors of [artwork], blurred by the app itself, as Android 11 and older
 * can't. The last cover stays until the next is ready; without one, nothing is drawn.
 */
@Composable
internal fun CoverBackdrop(artwork: String?, api: AurralApi?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val url = remember(artwork, api) { artworkUrl(api, artwork, 128) }
    // One already made is there from the start, rather than fading in each time a page opens.
    var cover by remember { mutableStateOf(lastCover?.takeIf { it.url == url }?.image) }
    LaunchedEffect(url) { cover = url?.let { softCover(context, it) } }
    Crossfade(cover, modifier.fillMaxSize(), tween(1_200), label = "backdrop") { shown ->
        if (shown != null) Image(shown, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** The average color of [artwork], dark enough to stand behind it; null until it is known. */
@Composable
internal fun coverColor(artwork: String?): Color? {
    val context = LocalContext.current
    val api = LocalApi.current
    val url = remember(artwork, api) { artworkUrl(api, artwork, 128) }
    var color by remember(url) { mutableStateOf<Color?>(null) }
    LaunchedEffect(url) {
        val pixels = url?.let { coverPixels(context, it) } ?: return@LaunchedEffect
        fun mean(shift: Int) = pixels.sumOf { it shr shift and 0xFF } / pixels.size
        color = opaque(behindText(mean(16) shl 16 or (mean(8) shl 8) or mean(0), light = false))
    }
    return color
}
