package com.aurral.tv.core

import kotlin.math.abs
import kotlin.math.sqrt

private val DEEZER = Regex("""^(https?://[\w-]+\.dzcdn\.net/images/[a-z]+/[0-9a-f]+/)(\d+)x\d+(-[^/?#]*\.(?:jpg|png))$""", RegexOption.IGNORE_CASE)

/** Aurral's own copies of Deezer's artist photos, 500 wide, under the names Deezer has them by. */
private val AURRAL_ARTIST = Regex("""^https://img\.aurral\.org/artist/([0-9a-f]{32})\.webp$""")
private val APPLE = Regex("""^(https://is\d+(?:-ssl)?\.mzstatic\.com/image/thumb/[^?#]+/)(\d+)x\d+(bb\.[a-z]+)$""", RegexOption.IGNORE_CASE)
private val COVER_ARCHIVE = Regex("""^(https?://(?:coverartarchive\.org|caa\.aurral\.org)/release/[^/?#]+/[^/?#]+)-(?:250|500)(\.[a-z]+)$""", RegexOption.IGNORE_CASE)

/**
 * Where the picture at [url] can be had about [width] wide, from a host known
 * to keep it in several sizes; [url] itself from any other. The host may still
 * not have it, or no larger.
 */
fun largerPicture(url: String, width: Int): String {
    // Deezer makes any size up to 1,900, and answers with less when it has less.
    val deezer = if (width > 1400) 1900 else 1400
    AURRAL_ARTIST.find(url)?.let { return "https://cdn-images.dzcdn.net/images/artist/${it.groupValues[1]}/${deezer}x$deezer-000000-80-0-0.jpg" }
    DEEZER.find(url)?.let { found ->
        val (before, size, after) = found.destructured
        return if (size.toInt() < deezer) "$before${deezer}x$deezer$after" else url
    }
    APPLE.find(url)?.let { found ->
        val (before, size, after) = found.destructured
        return if (size.toInt() < 1200) "${before}1200x1200$after" else url
    }
    return COVER_ARCHIVE.replace(url, "$1-1200$2")
}

/** Each side of the pictures [samePicture] compares. */
private const val COARSE = 16

/** How far apart, of 255, their average red, green and blue may be. Beyond it the colors would visibly change as one takes the other's place. */
private const val COLOR_APART = 16.0

/**
 * Whether [a] and [b], [side] by [side] pixels each, are one picture in two
 * sizes, whatever was lost in shrinking it. Another edition's cover, another
 * scan in other colors, or a picture someone chose themselves, is not. Nothing
 * can be said of one with a single color.
 */
fun samePicture(a: IntArray, b: IntArray, side: Int): Boolean {
    require(a.size == side * side && b.size == side * side && side % COARSE == 0)
    val x = coarse(a, side)
    val y = coarse(b, side)
    if ((0..2).any { c -> abs((c until x.size step 3).sumOf { x[it] - y[it] }) / (x.size / 3) > COLOR_APART }) return false
    val mx = x.average()
    val my = y.average()
    var xy = 0.0
    var xx = 0.0
    var yy = 0.0
    for (i in x.indices) {
        val dx = x[i] - mx
        val dy = y[i] - my
        xy += dx * dy
        xx += dx * dx
        yy += dy * dy
    }
    val flat = 9.0 * x.size
    return xx > flat && yy > flat && xy / sqrt(xx * yy) >= 0.9
}

/** The red, green and blue of [pixels] shrunk to [COARSE] each way, one after the other. */
private fun coarse(pixels: IntArray, side: Int): DoubleArray {
    val step = side / COARSE
    val out = DoubleArray(COARSE * COARSE * 3)
    for (y in 0 until side) for (x in 0 until side) {
        val pixel = pixels[y * side + x]
        val at = (y / step * COARSE + x / step) * 3
        for (c in 0..2) out[at + c] += (pixel shr (16 - 8 * c) and 0xFF).toDouble() / (step * step)
    }
    return out
}
