package com.aurral.tv.ui.components

import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.AnimationSpec
import com.aurral.tv.ui.AurralColors
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.relocation.BringIntoViewResponder
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How long things take to arrive on screen. */
const val MotionMs = 240

/**
 * Fades this in, sliding it [offset] sideways into place, each time [key]
 * changes. It only moves pixels: layout and focus are where they end up
 * from the first frame, so nothing jumps and the remote works at once.
 */
@Composable
fun Modifier.motionIn(key: Any?, offset: Dp = 0.dp, scaleFrom: Float = 1f, durationMs: Int = MotionMs): Modifier {
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { progress.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing)) }
    val px = with(LocalDensity.current) { offset.toPx() }
    return graphicsLayer {
        val p = progress.value
        alpha = p
        translationX = (1f - p) * px
        val scale = scaleFrom + (1f - scaleFrom) * p
        scaleX = scale
        scaleY = scale
    }
}

/** [content] arriving with [motionIn] each time [key] changes. */
@Composable
fun MotionIn(key: Any?, modifier: Modifier = Modifier, offset: Dp = 0.dp, content: @Composable () -> Unit) {
    Box(modifier.motionIn(key, offset)) { content() }
}

/**
 * How lists move under the focus: off at once, then coming to rest. A spring
 * keeps its speed when the next press comes before it has, so holding a key
 * runs through a list evenly.
 */
private val Glide: AnimationSpec<Float> = spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.5f)

/** Keeps whatever has focus with its leading edge [pin] pixels from the start of the list, which moves under it. */
@OptIn(ExperimentalFoundationApi::class)
private class Pinned(private val pin: Float) : BringIntoViewSpec {
    @Deprecated("Still what sets the pace")
    override val scrollAnimationSpec = Glide
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - pin
}

/**
 * Scrolling the way Spotify's TV app does it: what has focus stays put, [pin]
 * from the start of the list in [content], and the rest moves past it. Near
 * the ends, where the list can't move further, focus moves instead.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PinnedScrolling(pin: Dp, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val spec = remember(pin, density) { Pinned(with(density) { pin.toPx() }) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** Has the row in focus stay in the middle of its list, once the list can move. */
@OptIn(ExperimentalFoundationApi::class)
internal object InTheMiddle : BringIntoViewSpec {
    @Deprecated("Still what sets the pace")
    override val scrollAnimationSpec = Glide
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset + size / 2 - containerSize / 2
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CentredScrolling(content: @Composable () -> Unit) = CompositionLocalProvider(LocalBringIntoViewSpec provides InTheMiddle, content = content)

/**
 * Turns a request from anything inside to come on screen, such as a focused
 * card or button, into one for the whole of this section, so the page moves
 * by sections under [PinnedScrolling]. [above] is room for a heading that
 * isn't inside it, so it stops at the same height as one that is.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.wholeSection(above: Dp = 0.dp): Modifier {
    val bounds = remember { floatArrayOf(0f, 0f, 0f) }
    bounds[2] = with(LocalDensity.current) { above.toPx() }
    val responder = remember {
        object : BringIntoViewResponder {
            override fun calculateRectForParent(localRect: Rect) = Rect(0f, -bounds[2], bounds[0], bounds[1])
            override suspend fun bringChildIntoView(localRect: () -> Rect?) = Unit
        }
    }
    return onSizeChanged { bounds[0] = it.width.toFloat(); bounds[1] = it.height.toFloat() }.bringIntoViewResponder(responder)
}

/**
 * Has a list fade into the page's color over its top [height] while [active],
 * so what scrolls out melts away under the top bar instead of stopping at a
 * hard line. Painted over the list, which costs a TV far less than erasing it;
 * [overPicture] erases it all the same, for where the page isn't one color.
 */
fun Modifier.fadeTop(height: Dp, overPicture: Boolean = false, active: () -> Boolean): Modifier = if (overPicture) {
    graphicsLayer { compositingStrategy = if (active()) CompositingStrategy.Offscreen else CompositingStrategy.Auto }.drawWithContent {
        drawContent()
        if (!active()) return@drawWithContent
        val fade = height.toPx()
        drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, endY = fade), size = Size(size.width, fade), blendMode = BlendMode.DstIn)
    }
} else drawWithContent {
    drawContent()
    if (!active()) return@drawWithContent
    val fade = height.toPx()
    drawRect(Brush.verticalGradient(0f to AurralColors.Background, 1f to AurralColors.Background.copy(alpha = 0f), endY = fade), size = Size(size.width, fade))
}
