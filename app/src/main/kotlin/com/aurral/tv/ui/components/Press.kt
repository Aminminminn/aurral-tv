package com.aurral.tv.ui.components

import androidx.compose.runtime.DisposableEffect
import android.util.Log
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Left and Right stop at the ends of this row. The nearest item on that side
 * of the last card is in another row, and that is not where a press sideways
 * should end up.
 */
fun Modifier.staysInRow(): Modifier = focusProperties {
    onExit = { if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right) cancelFocusChange() }
}.focusGroup()

/** The corner of something round: more than any item here is wide. */
val Round = 999.dp

/**
 * What shows where the remote is: a white outline just outside the item, with
 * a gap, and nothing else. Nothing grows or moves, so a page only has to draw
 * the outline again as focus passes.
 */
fun Modifier.focusRing(focused: Boolean, corner: Dp = 0.dp, gap: Dp = 2.dp): Modifier = drawWithContent {
    drawContent()
    if (!focused) return@drawWithContent
    val width = 2.dp.toPx()
    val out = gap.toPx() + width / 2
    val size = Size(size.width + 2 * out, size.height + 2 * out)
    val radius = if (corner == 0.dp) 1.dp.toPx() else minOf(corner.toPx() + out, size.minDimension / 2)
    drawRoundRect(Color.White, Offset(-out, -out), size, CornerRadius(radius), style = Stroke(width))
}

internal fun KeyEvent.isSelectKey() =
    key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter || key == Key.ButtonA

/**
 * Something the remote can go to and press. [content] is told whether it has
 * focus, and draws that itself, most often with [focusRing] around a part of it.
 * Holding OK, or the Menu button, calls [onLongClick].
 */
@Composable
fun Pressable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    focusKey: String? = null,
    primary: Boolean = false,
    /** What a screen reader says of an item without text, such as an icon. */
    label: String? = null,
    onFocused: (() -> Unit)? = null,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    val on by rememberUpdatedState(enabled)
    val press = remember { Press() }
    if (focusKey == null) LogFocus(label ?: "?", focused)
    Box(
        modifier
            .then(if (focusKey != null) Modifier.rememberFocus(focusKey, primary) else Modifier)
            .onFocusChanged {
                if (it.isFocused != focused) {
                    focused = it.isFocused
                    if (it.isFocused) onFocused?.invoke() else press.down = false
                }
            }
            .onKeyEvent { event -> press.take(event, { if (on) click() }, longClick) }
            // Focus stays on an item that is switched off, such as a button whose work is under way.
            .focusable()
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (label != null) contentDescription = label
                if (!enabled) disabled()
                onClick { if (on) click(); on }
            },
        contentAlignment = contentAlignment,
    ) { content(focused) }
}

/** Tells a press of OK from OK held, and lets each count once. */
private class Press {
    var down = false

    fun take(event: KeyEvent, click: () -> Unit, longClick: (() -> Unit)?): Boolean {
        if (event.key == Key.Menu) {
            if (longClick == null) return false
            if (event.type == KeyEventType.KeyUp) longClick()
            return true
        }
        if (!event.isSelectKey()) return false
        if (event.type == KeyEventType.KeyDown) {
            if (event.nativeKeyEvent.repeatCount == 0) {
                down = true
            } else if (down && longClick != null) {
                // Android repeats a key once it has been held long enough to be a long press.
                down = false
                longClick()
            }
        } else if (event.type == KeyEventType.KeyUp && down) {
            // On the way up, so whatever the press opens doesn't get the rest of it.
            down = false
            click()
        }
        return true
    }
}

/** Has the log know of an item without a key of its own. */
@Composable
internal fun LogFocus(label: String, focused: Boolean) {
    if (FocusLog.on) DisposableEffect(label, focused) {
        if (focused) FocusLog.write(label, true)
        onDispose { if (focused) FocusLog.write(label, false) }
    }
}

/**
 * Writes where focus goes to the log, for tests on a TV that can't see it:
 * `adb shell setprop log.tag.AurralFocus DEBUG`, before the app starts.
 */
internal object FocusLog {
    private const val TAG = "AurralFocus"
    var on = runCatching { Log.isLoggable(TAG, Log.DEBUG) }.getOrDefault(false)

    /** What has focus, the latest last: a menu over a page has its own. */
    private val held = ArrayList<String>()

    /** The item with focus now. Only known while the log is on. */
    @get:Synchronized
    val now: String? get() = held.lastOrNull()

    /** Forgets what had focus, for the next test. */
    @Synchronized
    fun clear() = held.clear()

    fun write(key: String, focused: Boolean) {
        if (!on) return
        synchronized(this) {
            held.remove(key)
            if (focused) held.add(key)
        }
        Log.d(TAG, (if (focused) "+" else "-") + key)
    }
}
