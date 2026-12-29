package com.aurral.tv.ui.components

import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import android.os.Build
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.ui.components.Text
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import com.aurral.tv.playback.artworkUrl
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.HeroBody
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** What the top of a page says about the item in focus. */
@Immutable
data class HeroInfo(
    val title: String,
    /** Such as "Album • 2026 • 12 songs". */
    val meta: String? = null,
    val body: String? = null,
    val artwork: String? = null,
    /** A small line above the title. */
    val eyebrow: String? = null,
    /** In place of artwork, a wash of the Favorites colors. */
    val cover: Cover = Cover.Artwork,
    /** Whether [artwork] is of an artist, whose face is near its top. */
    val person: Boolean = false,
)

/** The hero of a page with one. Cards say what it is to show as they get focus. */
@Stable
class HeroStage {
    internal var wanted by mutableStateOf<HeroInfo?>(null)
    var shown by mutableStateOf<HeroInfo?>(null)
        internal set

    fun show(info: HeroInfo) {
        wanted = info
    }
}

val LocalHero = staticCompositionLocalOf<HeroStage?> { null }

/** Only once focus has settled for this long does the hero follow it. */
private const val SETTLE_MS = 250L

@Composable
fun rememberHeroStage(): HeroStage {
    val stage = remember { HeroStage() }
    LaunchedEffect(stage) {
        snapshotFlow { stage.wanted }.filterNotNull().collectLatest { info ->
            if (stage.shown != null) delay(SETTLE_MS)
            stage.shown = info
        }
    }
    return stage
}

private val FAVORITES = listOf(Color(0xFF4D7C0F), Color(0xFF84CC16), Color(0xFFD9F99D))

/** The Favorites colors, for its cover and its hero. */
internal fun favoritesBrush() = Brush.linearGradient(FAVORITES)

/** Where the hero's picture is, in dp: the top right of the screen, under the top bar. */
private const val ART_WIDTH = 620
private const val ART_HEIGHT = 350

/** Pixels enough for colors alone. */
private val SOFT_ART = IntSize(ART_WIDTH, ART_HEIGHT)

/** The hero's picture in the screen's own pixels, but on a 4K screen no larger than covers come. */
@Composable
private fun sharpArt(): IntSize {
    val scale = LocalDensity.current.density.coerceIn(1f, 2f)
    return IntSize((ART_WIDTH * scale).roundToInt(), (ART_HEIGHT * scale).roundToInt())
}

/**
 * The picture of [info], at the top right of a page. It fades into the page to
 * its left and below. The fades are drawn into the picture once, off the main
 * thread, so that showing it costs a TV no more than any other picture. The
 * last one stays until the next has loaded, and they change over without a layer
 * of their own, which would have a TV draw this part of the screen three times.
 * [soft] leaves only its colors, for behind a list: covers often have words on them.
 */
@Composable
fun BoxScope.HeroArt(info: HeroInfo?, strength: Float = 1f, soft: Boolean = false) {
    val context = LocalContext.current
    val api = LocalApi.current
    val large = LocalApp.current.largePictures
    val art = sharpArt()
    val url = info?.artwork?.let { artworkUrl(api, it, if (soft) 128 else art.width) }
    var before by remember { mutableStateOf<ImageBitmap?>(null) }
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(url, info?.cover) {
        if (info == null) return@LaunchedEffect
        suspend fun changeOver(next: ImageBitmap?) {
            progress.snapTo(0f)
            before = picture
            picture = next
            progress.animateTo(1f, tween(300, easing = LinearEasing))
            before = null
        }
        val top = if (info.person) FACE_TOP else COVER_TOP
        var sharp = soft
        val next = when {
            info.cover == Cover.Favorites -> washed(null, SOFT_ART)
            url == null -> null
            soft -> softCover(context, url)?.let { washed(it.asAndroidBitmap(), SOFT_ART) }
            else -> large.known(url, art.width)?.let { heroPicture(context, it, art, top) }?.also { sharp = true } ?: heroPicture(context, url, art, top)
        }
        if (next == null && picture == null) return@LaunchedEffect
        changeOver(next)
        // The one at hand is shown first, as looking for a larger one takes a moment.
        if (next == null || url == null || sharp) return@LaunchedEffect
        large.find(url, art.width)?.let { heroPicture(context, it, art, top) }?.let { changeOver(it) }
    }
    Spacer(
        Modifier.align(Alignment.TopEnd).size(ART_WIDTH.dp, ART_HEIGHT.dp).drawBehind {
            val whole = IntSize(size.width.toInt(), size.height.toInt())
            val p = progress.value
            // Both are the page's color at their edges, so the new one can simply come up over the old.
            before?.let { drawImage(it, dstSize = whole, alpha = if (picture != null) strength else strength * (1f - p)) }
            picture?.let { drawImage(it, dstSize = whole, alpha = strength * p) }
        },
    )
}

/** How much of what is cut off a square picture comes off its top: with a cover, a little less than half. */
private const val COVER_TOP = 0.4f

/** Of an artist's photo nothing: many end just above the eyes. */
internal const val FACE_TOP = 0f

private suspend fun heroPicture(context: Context, url: String, art: IntSize, top: Float): ImageBitmap? {
    val request = ImageRequest.Builder(context).data(url)
        .size(art.width, art.height).scale(Scale.FILL).precision(Precision.INEXACT)
        // As large as the covers of a whole shelf, which would have to make room for it.
        .memoryCachePolicy(CachePolicy.READ_ONLY)
        // Its pixels are drawn from, which a picture in the graphics card's memory doesn't allow.
        .allowHardware(false).build()
    val image = SingletonImageLoader.get(context).execute(request).image ?: return null
    return washed(image.toBitmap(), art, top)
}

/** [cover], or the Favorites colors without one, cropped to [art] with its edges fading into the page. [from] is the share of the crop taken off its top. */
private suspend fun washed(cover: Bitmap?, art: IntSize, from: Float = COVER_TOP): ImageBitmap = withContext(Dispatchers.Default) {
    val w = art.width.toFloat()
    val h = art.height.toFloat()
    val out = Bitmap.createBitmap(art.width, art.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    if (cover != null) {
        val scale = maxOf(w / cover.width, h / cover.height)
        val cw = (w / scale).toInt().coerceAtMost(cover.width)
        val ch = (h / scale).toInt().coerceAtMost(cover.height)
        val left = (cover.width - cw) / 2
        val top = ((cover.height - ch) * from).toInt()
        canvas.drawBitmap(cover, Rect(left, top, left + cw, top + ch), RectF(0f, 0f, w, h), paint)
    } else {
        paint.shader = LinearGradient(0f, 0f, w, h, FAVORITES.map { it.toArgb() }.toIntArray(), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
    }
    val page = AurralColors.Background.toArgb()
    val clear = page and 0x00FFFFFF
    fun fade(x0: Float, y0: Float, x1: Float, y1: Float) {
        paint.shader = LinearGradient(x0, y0, x1, y1, page, clear, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
    }
    paint.shader = null
    canvas.drawColor((0x26 shl 24) or clear)
    fade(0f, 0f, w * 0.42f, 0f)
    fade(0f, h, 0f, h * 0.68f)
    // Behind the top bar, so its words can be read on any picture.
    fade(0f, -h * 0.12f, 0f, h * 0.36f)
    // Sent to the graphics card here rather than in the middle of a frame.
    val sent = if (Build.VERSION.SDK_INT >= 26) runCatching { out.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() else null
    (sent ?: out).asImageBitmap()
}

/** What [info] says, at the left of the top of a page, [dimmed] while focus is in the top bar. */
@Composable
fun HeroText(info: HeroInfo?, dimmed: Boolean, modifier: Modifier = Modifier) {
    val light by animateFloatAsState(if (dimmed) 0.5f else 1f, tween(200), label = "hero text")
    val arrival = remember { Animatable(1f) }
    LaunchedEffect(info) {
        arrival.snapTo(0f)
        arrival.animateTo(1f, tween(200, easing = LinearEasing))
    }
    Box(modifier.padding(start = ScreenPadding).size(400.dp, 358.dp), contentAlignment = Alignment.CenterStart) {
        info?.let { shown ->
            Column(Modifier.graphicsLayer { alpha = light * arrival.value; compositingStrategy = CompositingStrategy.ModulateAlpha }) {
                if (shown.eyebrow != null) {
                    Text(shown.eyebrow, style = MaterialTheme.typography.labelLarge, color = AurralColors.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                }
                Text(shown.title, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!shown.meta.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(shown.meta, style = HeroBody, color = AurralColors.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!shown.body.isNullOrBlank()) {
                    Spacer(Modifier.height(7.dp))
                    Text(shown.body, style = HeroBody, color = AurralColors.Subtle, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 340.dp))
                }
            }
        }
    }
}
