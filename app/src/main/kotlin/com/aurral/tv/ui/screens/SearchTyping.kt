package com.aurral.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusEnterExitScope
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.components.Artwork
import com.aurral.tv.ui.components.CentredScrolling
import com.aurral.tv.ui.components.Pressable
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.StayAtStart
import com.aurral.tv.ui.components.Text
import com.aurral.tv.ui.components.askUntilTaken
import com.aurral.tv.ui.components.focusRing
import com.aurral.tv.ui.components.wholeSection

private val KeySize = 40.dp
private val KeyWidth = 44.dp
private val KeyGap = 6.dp
private const val Columns = 6

/** The letters and digits, as they stand on the keys. */
private val KeyRows = (('a'..'z') + ('1'..'9') + '0').chunked(Columns)

/** One line beside the keys: something found, or something to search for. */
internal class Hit(
    val key: String,
    val title: String,
    val about: String? = null,
    val artwork: String? = null,
    /** In place of a picture, for a line that isn't music. */
    val icon: ImageVector? = null,
    val placeholder: ImageVector = Icons.Album,
    val round: Boolean = false,
    val onMore: (() -> Unit)? = null,
    val open: () -> Unit,
)

/**
 * Typing with the remote: keys at the left, and beside them what the letters
 * so far find. The TV's own keyboard covers the whole page, so it is only for
 * what these keys lack, and for typing from a phone. A real keyboard types too.
 */
@Composable
internal fun Typing(
    height: Dp,
    /** The keys; asking for focus here gives it to the one used last. */
    keys: FocusRequester,
    onType: (Char) -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    onTvKeyboard: () -> Unit,
    /** What [hits] are for, to start at the first when it changes. */
    about: String,
    hits: List<Hit>,
    /** Shown in place of [hits] when there are none. */
    note: String,
) {
    Row(
        Modifier.fillMaxWidth().height(height).wholeSection().onKeyEvent { typed(it, onType, onDelete) },
        horizontalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        val first = remember { FocusRequester() }
        val start = remember { FocusRequester() }
        val list = rememberLazyListState()
        // The line in focus, null while focus is elsewhere. It can go as more answers come, which would leave the remote with nothing.
        val on = remember { arrayOfNulls<String>(1) }
        val gone = remember(hits) { on[0] != null && hits.none { it.key == on[0] } }
        LaunchedEffect(hits) {
            if (!gone) return@LaunchedEffect
            if (hits.isNotEmpty()) list.scrollToItem(0)
            (if (hits.isEmpty()) keys else start).askUntilTaken()
        }
        Column(
            Modifier
                .padding(start = ScreenPadding)
                .leaving { way ->
                    // With nothing beside the keys, the nearest item to the right is up in the top bar.
                    if (way == FocusDirection.Left || way == FocusDirection.Right && hits.isEmpty()) cancelFocusChange()
                }
                .focusRequester(keys)
                .focusRestorer(first)
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(KeyGap),
        ) {
            KeyRows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
                    row.forEach { char ->
                        TypingKey(char.toString(), "key:$char", { onType(char) }, if (char == 'a') Modifier.focusRequester(first) else Modifier)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
                TypingKey("space", "key:space", { onType(' ') }, width = KeyWidth * 2 + KeyGap)
                TypingKey("Delete", "key:delete", onDelete, icon = Icons.Backspace, onHold = onClear)
                TypingKey("Clear", "key:clear", onClear, icon = Icons.Close)
                TypingKey("TV keyboard", "key:tv", onTvKeyboard, width = KeyWidth * 2 + KeyGap)
            }
        }
        if (hits.isEmpty()) {
            Text(note, style = MaterialTheme.typography.bodyLarge, color = AurralColors.Subtle, modifier = Modifier.padding(top = 10.dp, end = ScreenPadding))
        } else {
            Hits(about, hits, keys, list, start) { on[0] = it }
        }
    }
}

/** Has [onExit] say what a press out of here does. A group of its own, as [focusRestorer] needs the inner one's exit to note which item had focus. */
private fun Modifier.leaving(onExit: FocusEnterExitScope.(way: FocusDirection) -> Unit): Modifier =
    focusProperties { this.onExit = { onExit(requestedFocusDirection) } }.focusGroup()

@Composable
private fun Hits(
    about: String,
    hits: List<Hit>,
    keys: FocusRequester,
    state: LazyListState,
    /** Leads to the line to go to from the keys. */
    start: FocusRequester,
    /** Told the line in focus, and null as focus leaves them. */
    onLine: (String?) -> Unit,
) {
    // From any key, the first line; coming back while they are for the same letters, the one left.
    var left by rememberSaveable(about) { mutableStateOf<String?>(null) }
    val startKey = hits.find { it.key == left }?.key ?: hits.first().key
    // Other letters start at the top; coming back from a page to the same ones doesn't.
    var showing by rememberSaveable { mutableStateOf(about) }
    LaunchedEffect(about) {
        if (about == showing) return@LaunchedEffect
        showing = about
        state.scrollToItem(0)
    }
    // What may have been meant arrives in front, a while after the rest.
    StayAtStart(state)
    CentredScrolling {
        LazyColumn(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth()
                .onFocusChanged { if (!it.hasFocus) onLine(null) }
                .leaving { way ->
                    if (way == FocusDirection.Left) keys.requestFocus()
                    else if (way == FocusDirection.Right) cancelFocusChange()
                }
                .focusProperties { onEnter = { start.requestFocus() } }
                .focusGroup(),
            state = state,
            // Room for the outline, and for the last line to come up from the screen's edge.
            contentPadding = PaddingValues(start = 4.dp, top = 4.dp, end = ScreenPadding, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(hits, key = { it.key }, contentType = { if (it.icon == null) "found" else "word" }) { hit ->
                HitRow(hit, if (hit.key == startKey) Modifier.focusRequester(start) else Modifier) { left = hit.key; onLine(hit.key) }
            }
        }
    }
}

@Composable
private fun HitRow(hit: Hit, modifier: Modifier, onFocused: () -> Unit) {
    Pressable(hit.open, modifier.fillMaxWidth(), onLongClick = hit.onMore, focusKey = hit.key, onFocused = onFocused) { focused ->
        Row(
            Modifier.fillMaxWidth().height(46.dp).focusRing(focused, 4.dp, gap = 0.dp).clip(RoundedCornerShape(4.dp))
                .then(if (focused) Modifier.background(AurralColors.SurfaceHigh) else Modifier).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hit.icon != null) {
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { Icon(hit.icon, null, tint = AurralColors.Subtle, modifier = Modifier.size(16.dp)) }
            } else {
                Artwork(hit.artwork, Modifier.size(36.dp), sizeHint = 36.dp, placeholder = hit.placeholder, shape = if (hit.round) CircleShape else RectangleShape)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(hit.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!hit.about.isNullOrBlank()) Text(hit.about, style = MaterialTheme.typography.labelMedium, color = AurralColors.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TypingKey(
    label: String,
    focusKey: String,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = KeyWidth,
    icon: ImageVector? = null,
    onHold: (() -> Unit)? = null,
) {
    Pressable(onPress, modifier.size(width, KeySize), onLongClick = onHold, focusKey = focusKey, label = label) { focused ->
        // White under the remote rather than outlined: keys stand too close for a ring to be seen from afar.
        Box(
            Modifier.fillMaxSize().background(if (focused) AurralColors.Text else AurralColors.Surface, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val color = if (focused) AurralColors.Background else AurralColors.Text
            if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
            else Text(label, style = if (label.length == 1) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
        }
    }
}

/** A key of a real keyboard, plugged in or over Bluetooth. */
private fun typed(event: KeyEvent, onType: (Char) -> Unit, onDelete: () -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown || event.isCtrlPressed) return false
    if (event.key == Key.Backspace) {
        onDelete()
        return true
    }
    val char = event.utf16CodePoint.takeIf { it in 0x20..0xFFFF && !Character.isISOControl(it) }?.toChar() ?: return false
    onType(char)
    return true
}
