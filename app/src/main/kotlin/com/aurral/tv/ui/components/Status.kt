package com.aurral.tv.ui.components

import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.ui.components.Text
import com.aurral.tv.data.friendly
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A loading message. With [holdFocus] it keeps focus while the page loads: the
 * card that opened the page is gone, and focus would otherwise be nowhere. The
 * page's primary item takes focus from it once loaded. In a page whose top bar
 * has focus, it stays there.
 */
@Composable
fun Loading(modifier: Modifier = Modifier, label: String = "Loading…", holdFocus: Boolean = true) {
    val holder = remember { FocusRequester() }
    val bar = LocalBar.current
    if (holdFocus) LaunchedEffect(Unit) { if (!bar.hasFocus) runCatching { holder.requestFocus() } }
    Box(
        modifier
            .fillMaxSize()
            .then(if (holdFocus) Modifier.focusRequester(holder).focusable() else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = AurralColors.Subtle)
    }
}

/** An error with a way to try again, which takes focus so the remote can reach it. */
@Composable
fun ErrorView(error: Throwable, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(ScreenPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(error.friendly(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 640.dp))
        if (onRetry != null) {
            Spacer(Modifier.height(20.dp))
            ActionButton("Try again", Icons.Refresh, onRetry, focusKey = "retry", primary = true)
        }
    }
}

@Composable
fun EmptyView(title: String, body: String? = null, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(ScreenPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (body != null) {
            Spacer(Modifier.height(8.dp))
            Text(body, style = MaterialTheme.typography.bodyLarge, color = AurralColors.Subtle, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 640.dp))
        }
    }
}

private val directions = mapOf(
    Key.DirectionUp to FocusDirection.Up, Key.DirectionDown to FocusDirection.Down,
    Key.DirectionLeft to FocusDirection.Left, Key.DirectionRight to FocusDirection.Right,
)

/** The TV's own keyboard, for one [TextInput]. */
@Stable
class TvKeyboard {
    /** The field it types in. */
    val field = FocusRequester()

    /**
     * Set to open it. A field that doesn't open the keyboard on focus has no
     * connection to it either, so asking to show it does nothing; saying that
     * it does open it connects them.
     */
    internal var asked by mutableStateOf(false)

    /** Goes to the field and opens the keyboard on it. */
    fun open() {
        if (runCatching { field.requestFocus() }.getOrDefault(false)) asked = true
    }
}

/**
 * A text field that reads well from across the room and shows focus clearly.
 * Passwords are masked, showing the last character typed for a moment.
 */
@Composable
fun TextInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    onSubmit: () -> Unit = {},
    focusRequester: FocusRequester? = null,
    leading: androidx.compose.ui.graphics.vector.ImageVector? = null,
    /** Whether the keyboard opens as focus gets here, rather than with OK: only where typing is all there is to do. */
    keyboardOnFocus: Boolean = false,
    focusKey: String? = null,
    primary: Boolean = false,
    /** What OK does in place of opening the TV's keyboard, which [tvKeyboard] can still open. */
    onPress: (() -> Unit)? = null,
    tvKeyboard: TvKeyboard = remember { TvKeyboard() },
) {
    var focused by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    val press by rememberUpdatedState(onPress)
    val focusManager = LocalFocusManager.current
    val softKeyboard = LocalSoftwareKeyboardController.current
    if (focusKey == null) LogFocus("field:$placeholder", focused)
    // The field keeps its own text state; callers keep a plain String.
    val state = rememberTextFieldState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    // Texts reported to the caller that it hasn't handed back yet. A value that
    // is one of them is only the caller catching up, and copying it in would
    // undo keys typed since; any other value was changed outside the field
    // (cleared, upper-cased) and is copied in.
    val pending = remember { ArrayDeque<String>() }
    // What the caller knows of. It is told only of what is typed here: handed back a text it gave a
    // moment ago, it would take that for typing, and undo a letter it has added since.
    val known = remember { arrayOf(state.text.toString()) }
    LaunchedEffect(value) {
        val echo = pending.indexOf(value)
        if (echo >= 0) {
            repeat(echo + 1) { pending.removeFirst() }
        } else {
            pending.clear()
            known[0] = value
            if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect {
            if (it != known[0]) {
                known[0] = it
                pending.addLast(it)
                latestOnChange(it)
            }
        }
    }

    val fieldModifier = modifier
        .focusRequester(tvKeyboard.field)
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        .then(if (focusKey != null) Modifier.rememberFocus(focusKey, primary) else Modifier)
        .onFocusChanged { focused = it.isFocused; pressed = false; if (!it.isFocused) tvKeyboard.asked = false }
        .onPreviewKeyEvent { event ->
            // A field typed in from elsewhere has no use for its cursor, which would take these keys first.
            // The TV's keyboard does: some have keys of their own to move it.
            val way = directions[event.key]
            if (press != null && way != null && !tvKeyboard.asked) {
                if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(way)
                return@onPreviewKeyEvent true
            }
            if (!event.isSelectKey()) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown) pressed = true
            else if (pressed) {
                pressed = false
                val instead = press
                when {
                    instead != null -> instead()
                    tvKeyboard.asked || keyboardOnFocus -> softKeyboard?.show()
                    else -> tvKeyboard.asked = true
                }
            }
            true
        }
        .clearOfKeyboard()
    val textStyle = MaterialTheme.typography.bodyMedium.copy(color = AurralColors.Text)
    val cursor = SolidColor(AurralColors.Brand)
    val keyboard = KeyboardOptions(
        keyboardType = if (password) KeyboardType.Password else keyboardType,
        imeAction = imeAction,
        autoCorrectEnabled = false,
        showKeyboardOnFocus = keyboardOnFocus || tvKeyboard.asked,
    )
    val decorator = TextFieldDecorator { inner ->
        Row(
            Modifier
                .fillMaxWidth()
                .height(40.dp)
                .focusRing(focused, Round, gap = (-1).dp)
                .background(AurralColors.Field, CircleShape)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Icon(leading, null, tint = AurralColors.Text, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(13.dp))
            }
            Box(Modifier.weight(1f)) {
                if (state.text.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Tertiary, maxLines = 1)
                inner()
            }
        }
    }
    if (password) {
        BasicSecureTextField(
            state = state,
            modifier = fieldModifier,
            textStyle = textStyle,
            keyboardOptions = keyboard,
            onKeyboardAction = { if (imeAction != ImeAction.Next) softKeyboard?.hide(); onSubmit() },
            cursorBrush = cursor,
            decorator = decorator,
        )
    } else {
        BasicTextField(
            state = state,
            modifier = fieldModifier,
            textStyle = textStyle,
            keyboardOptions = keyboard,
            onKeyboardAction = { if (imeAction != ImeAction.Next) softKeyboard?.hide(); onSubmit() },
            lineLimits = TextFieldLineLimits.SingleLine,
            cursorBrush = cursor,
            decorator = decorator,
        )
    }
}

/** Short messages, such as "Added to queue", shown at the top right for a few seconds. */
@Stable
class Toaster {
    var message by mutableStateOf<String?>(null)
        private set
    var serial by mutableIntStateOf(0)
        private set

    fun show(text: String) {
        message = text
        serial += 1
    }

    internal fun hide(at: Int) {
        if (serial == at) message = null
    }
}

@Composable
fun BoxScope.ToastHost(toaster: Toaster) {
    val message = toaster.message
    val serial = toaster.serial
    LaunchedEffect(serial) {
        delay(3_200)
        toaster.hide(serial)
    }
    // The words stay while the note fades out.
    var last by remember { mutableStateOf("") }
    if (message != null) last = message
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(tween(200)) + slideInVertically { -it / 2 },
        exit = fadeOut(tween(200)),
        modifier = Modifier.align(Alignment.TopEnd).padding(top = 32.dp, end = 48.dp),
    ) {
        Box(
            Modifier
                .defaultMinSize(minWidth = 220.dp, minHeight = 48.dp)
                .widthIn(max = 340.dp)
                .background(AurralColors.Toast, RoundedCornerShape(4.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) { Text(last, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
    }
}

/** One choice of a long-press menu. */
data class MenuItem(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector?, val action: () -> Unit)

/** Long-press menus, as one dialog for the whole app. */
@Stable
class MenuHost {
    var title by mutableStateOf<String?>(null)
        private set
    var items by mutableStateOf<List<MenuItem>>(emptyList())
        private set
    /** Label and value rows shown above the choices, as a song's About has. */
    var details by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set

    /** Whether a menu or a question is over the page. */
    val isOpen: Boolean get() = title != null || prompt != null

    /** Goes up at each menu, so one opened from another starts on its own first choice. */
    internal var serial by mutableIntStateOf(0)
        private set

    internal class Prompt(val title: String, val placeholder: String, val initial: String, val confirm: String, val onText: (String) -> Unit)
    internal var prompt by mutableStateOf<Prompt?>(null)
        private set

    /** Asks for a line of text; [onText] gets it trimmed and never blank. */
    fun ask(title: String, placeholder: String, confirm: String, initial: String = "", onText: (String) -> Unit) {
        dismiss()
        prompt = Prompt(title, placeholder, initial, confirm, onText)
    }

    fun show(title: String, items: List<MenuItem>, details: List<Pair<String, String>> = emptyList()) {
        if (items.isEmpty()) return
        prompt = null
        serial += 1
        this.title = title
        this.items = items
        this.details = details
    }

    fun dismiss() {
        prompt = null
        title = null
        items = emptyList()
        details = emptyList()
    }
}

@Composable
fun MenuDialog(host: MenuHost) {
    host.prompt?.let { return PromptDialog(host, it) }
    val title = host.title ?: return
    val first = remember(host.serial) { FocusRequester() }
    // The menu opens while OK is still held from the long press. Until OK is
    // pressed afresh, its repeats and its release are swallowed, so letting go
    // doesn't choose the first item.
    var armed by remember(host.serial) { mutableStateOf(false) }
    // Long details scroll above the choices, which stay in view.
    val reading = remember(host.serial) { ScrollState(0) }
    val scope = rememberCoroutineScope()
    var chosen by remember(host.serial) { mutableIntStateOf(0) }
    fun read(key: Key): Boolean {
        val way = when {
            host.details.isEmpty() -> return false
            key == Key.DirectionDown && reading.canScrollForward -> 1
            key == Key.DirectionUp && chosen == 0 && reading.canScrollBackward -> -1
            else -> return false
        }
        scope.launch { reading.animateScrollBy(way * reading.viewportSize * 0.6f) }
        return true
    }
    Dialog(onDismissRequest = host::dismiss) {
        Column(
            Modifier
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && read(event.key)) return@onPreviewKeyEvent true
                    if (!event.isSelectKey()) return@onPreviewKeyEvent false
                    if (!armed && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) armed = true
                    !armed
                }
                .width(if (host.details.isEmpty()) 330.dp else 480.dp)
                .background(AurralColors.Surface, RoundedCornerShape(8.dp))
                // A long list, as of playlists, scrolls.
                .then(if (host.details.isEmpty()) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
            if (host.details.isNotEmpty()) {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(reading).padding(start = 6.dp, end = 6.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    host.details.forEach { (label, value) ->
                        Row {
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Subtle, modifier = Modifier.width(150.dp))
                            Text(value, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Text)
                        }
                    }
                }
            }
            host.items.forEachIndexed { index, item ->
                Pressable(
                    onClick = {
                        host.dismiss()
                        item.action()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (index == 0) Modifier.focusRequester(first) else Modifier),
                    label = "menu:${item.label}",
                    onFocused = { chosen = index },
                ) { focused ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .background(if (focused) AurralColors.SurfaceHigh else AurralColors.Clear, RoundedCornerShape(4.dp))
                            .focusRing(focused, 4.dp, gap = (-2).dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(26.dp)) { item.icon?.let { Icon(it, null, tint = AurralColors.Subtle, modifier = Modifier.size(15.dp)) } }
                        Text(item.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    LaunchedEffect(host.serial) {
        delay(50)
        runCatching { first.requestFocus() }
    }
}

/** Asks for a line of text, such as a playlist's name. At the top of the screen, clear of the keyboard. */
@Composable
private fun PromptDialog(host: MenuHost, prompt: MenuHost.Prompt) {
    val field = remember(prompt) { FocusRequester() }
    var text by remember(prompt) { mutableStateOf(prompt.initial) }
    fun submit() {
        if (text.isBlank()) return
        host.dismiss()
        prompt.onText(text.trim())
    }
    Dialog(onDismissRequest = host::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().padding(top = 36.dp), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.width(480.dp).background(AurralColors.Surface, RoundedCornerShape(8.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(prompt.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                TextInput(text, { text = it.take(100) }, prompt.placeholder, onSubmit = ::submit, focusRequester = field, keyboardOnFocus = true)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ActionButton(prompt.confirm, Icons.Check, ::submit, emphasized = true, enabled = text.isNotBlank())
                    ActionButton("Cancel", Icons.Close, host::dismiss)
                }
            }
        }
    }
    LaunchedEffect(prompt) {
        delay(50)
        runCatching { field.requestFocus() }
    }
}
