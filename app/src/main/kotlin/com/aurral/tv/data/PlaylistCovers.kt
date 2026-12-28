package com.aurral.tv.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.pxOrElse
import coil3.toBitmap
import com.aurral.tv.core.AurralApi
import com.aurral.tv.playback.artworkUrl
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

/**
 * Gives a playlist the covers of its first four albums when the server has no
 * artwork for it, which is so for most that a person made. Done as the picture
 * loads, so a playlist looks the same on a card, on its page and behind Home.
 */
class PlaylistCovers(private val api: () -> AurralApi?, private val loader: () -> ImageLoader) : Interceptor {
    /** Playlists the server had no artwork for, with their songs' covers. A changed playlist has a new address. */
    private val known = ConcurrentHashMap<String, List<String>>()

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val address = chain.request.data as? String ?: return chain.proceed()
        val playlist = ARTWORK.find(address)?.groupValues?.get(1) ?: return chain.proceed()
        val side = maxOf(chain.size.width.pxOrElse { SIDE }, chain.size.height.pxOrElse { SIDE }).coerceAtMost(SIDE)
        val key = MemoryCache.Key("covers:$address:$side")
        loader().memoryCache?.get(key)?.let { return SuccessResult(it.image, chain.request, DataSource.MEMORY_CACHE, key) }

        val asked = address.substringBefore("w=").trimEnd('&', '?')
        val covers = known[asked] ?: run {
            val served = chain.proceed()
            if (served !is ErrorResult) return served
            val api = api() ?: return served
            val found = runCatching { api.playlistJobs(playlist) }.getOrElse { return served }
                .mapNotNull { it.artworkUrl }.distinct().take(12)
            found.also { known[asked] = it }
        }
        val picture = draw(chain.request, covers, side)
            ?: return ErrorResult(null, chain.request, NoSuchElementException("No covers in the playlist"))
        val image = picture.asImage()
        if (chain.request.memoryCachePolicy.writeEnabled) loader().memoryCache?.set(key, MemoryCache.Value(image))
        return SuccessResult(image, chain.request, DataSource.NETWORK, key)
    }

    /** Four covers two by two, or the first alone when there are fewer. Albums without one are passed over. */
    private suspend fun draw(request: ImageRequest, covers: List<String>, side: Int): Bitmap? {
        val found = ArrayList<Pair<String, Bitmap>>()
        for (some in covers.chunked(4)) {
            found += coroutineScope { some.map { async { cover(request, it, side / 2)?.let { cover -> it to cover } } }.awaitAll() }.filterNotNull()
            if (found.size >= 4) break
        }
        if (found.isEmpty()) return null
        // Alone it fills the whole picture, for which half its size is too small.
        if (found.size < 4) return found.first().let { (address, small) -> cover(request, address, side) ?: small }
        val half = side / 2
        val whole = Bitmap.createBitmap(half * 2, half * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(whole)
        found.take(4).forEachIndexed { place, (_, cover) ->
            val left = place % 2 * half
            val top = place / 2 * half
            val edge = minOf(cover.width, cover.height)
            val from = Rect((cover.width - edge) / 2, (cover.height - edge) / 2, (cover.width + edge) / 2, (cover.height + edge) / 2)
            canvas.drawBitmap(cover, from, Rect(left, top, left + half, top + half), null)
        }
        return whole
    }

    private suspend fun cover(request: ImageRequest, address: String, px: Int): Bitmap? {
        val url = artworkUrl(api(), address, px) ?: return null
        // Not a hardware bitmap: those can't be drawn onto another.
        val asked = ImageRequest.Builder(request.context).data(url).size(px, px)
            .memoryCachePolicy(request.memoryCachePolicy).allowHardware(false).build()
        return loader().execute(asked).image?.toBitmap()
    }

    private companion object {
        val ARTWORK = Regex("/api/playlists/artwork/([^/?]+)")

        /** Enough for the largest, the one at the top of Home. */
        const val SIDE = 1280
    }
}
