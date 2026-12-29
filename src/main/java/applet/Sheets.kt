package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the last value on screen while its surface leaves. */
@Composable
private fun <T : Any> leaving(value: T?, open: Animatable<Float, AnimationVector1D>, speed: () -> Float = { 0f }): T? {
    var last by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(value) {
        if (value != null) {
            last = value
            open.animateTo(1f, Motion.sheet())
        } else if (last != null) {
            val carried = speed()
            if (carried > 1f) open.animateTo(0f, Motion.settle(), -carried) else open.animateTo(0f, Motion.sheetLeave())
            last = null
        }
    }
    return value ?: last
}

/** Knows whether [value] itself stood on the screen in full. What stood there before it does not count, however fast one follows the other. */
@Stable
private class Arrival(val value: Any?) {
    var drawn by mutableStateOf(false)
        private set
    /** Told from the draw step of the surface. */
    fun draw(open: Float) { if (value != null && open >= 1f && !drawn) drawn = true }
}

@Composable
private fun arrival(value: Any?): Arrival = remember(value) { Arrival(value) }

/** Presses in a window over the page. One that was under way when the window lost the focus means nothing there any more. */
@Composable
private fun apart(): Presses {
    val outer = LocalPresses.current
    val window = LocalWindowInfo.current
    val away = remember { mutableIntStateOf(0) }
    LaunchedEffect(window) {
        var had = false
        snapshotFlow { window.isWindowFocused }.collect { if (it) had = true else if (had) away.intValue++ }
    }
    return remember(outer) { (outer ?: Presses { null }).again { away.intValue } }
}

/** What a page opens over itself. It goes at once with the page and with the proof it was opened under, also while it closes. */
@Composable
internal fun <T : Any> over(): MutableState<T?> {
    val value = remember(LocalProof.current) { mutableStateOf<T?>(null) }
    if (!LocalFront.current) SideEffect { value.value = null }
    return value
}

@Composable
internal fun <T : Any> PageSheet(value: MutableState<T?>, content: @Composable ColumnScope.(T) -> Unit) {
    if (LocalFront.current) key(value) { Sheet(value.value, { value.value = null }, { value.value === it }, content) }
}

@Composable
internal fun PageQuestion(value: MutableState<Question?>) {
    if (LocalFront.current) key(value) { Confirm(value.value, { value.value === it }) { value.value = null } }
}

@Composable
internal fun PlainWindow() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect {
        window?.setDimAmount(0f)
        window?.setWindowAnimations(0)
    }
}

/**
 * A bottom sheet for menus and choices. It follows the finger, and so does the scrim. Back and a tap beside it close the one that is
 * [asked] right now from the first moment on, also when it was never drawn. Only its rows wait.
 */
@Composable
fun <T : Any> Sheet(value: T?, close: () -> Unit, asked: (T) -> Boolean = { true }, content: @Composable ColumnScope.(T) -> Unit) {
    val open = remember { Animatable(0f) }
    var speed by remember { mutableFloatStateOf(0f) }
    val shown = leaving(value, open) { speed.also { speed = 0f } } ?: return
    val arrival = arrival(value)
    val dismiss by rememberUpdatedState { if (value != null && asked(value)) close() }
    Dialog({ dismiss() }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        PlainWindow()
        BackOf(value) { dismiss() }
        val presses = apart()
        // Rows wait until the whole sheet was seen, and a finger that pulls it afterwards changes nothing.
        val ready = arrival.drawn && LocalWindowInfo.current.isWindowFocused
        val scope = rememberCoroutineScope()
        var height by remember { mutableIntStateOf(0) }
        // One that is leaving goes on leaving. A finger would stop it halfway, with nothing left to close it.
        val held by rememberUpdatedState(value != null)
        fun drag(delta: Float) {
            if (held && height > 0) scope.launch { if (held) open.snapTo((open.value - delta / height).coerceIn(0f, 1f)) }
        }
        suspend fun release(velocity: Float) {
            if (!held) return
            if (height > 0 && (velocity > 900f || open.value < .7f)) {
                speed = velocity / height
                dismiss()
            } else open.animateTo(1f, Motion.settle())
        }
        // A list inside the sheet scrolls first. Pulling past its top moves the sheet.
        val nested = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y < 0 && open.value < 1f) { drag(available.y); return available.copy(x = 0f) }
                    return Offset.Zero
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y > 0 && source == NestedScrollSource.UserInput) { drag(available.y); return available.copy(x = 0f) }
                    return Offset.Zero
                }
                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (open.value >= 1f) return Velocity.Zero
                    release(available.y)
                    return available
                }
            }
        }
        CompositionLocalProvider(LocalPresses provides presses) { Box(Modifier.fillMaxSize().guarded(presses)) {
            Spacer(Modifier.fillMaxSize().drawBehind { drawRect(Color(0xff1e1419), alpha = .5f * open.value); if (shown === value) arrival.draw(open.value) }
                .pointerInput(value) { detectTapGestures { dismiss() } })
            val shape = RoundedCornerShape(topStart = SheetCorner, topEnd = SheetCorner)
            Column(Modifier.align(Alignment.BottomCenter).departing(value == null).statusBarsPadding().padding(top = 24.dp).widthIn(max = 560.dp).fillMaxWidth()
                .onSizeChanged { height = it.height }
                .graphicsLayer { translationY = (1f - open.value) * size.height }
                .clip(shape).background(card).border(1.dp, edge, shape)
                .pointerInput(Unit) { detectTapGestures { } }
                .nestedScroll(nested)
                .draggable(rememberDraggableState { drag(it) }, Orientation.Vertical, onDragStopped = { release(it) })
                .navigationBarsPadding().imePadding().semantics { paneTitle = "Options" }) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 9.dp, bottom = 5.dp).size(36.dp, 4.dp).background(Haze, CircleShape))
                // On its way in a finger can already pull the sheet, but its rows wait.
                Box(Modifier.weight(1f, false)) {
                    Column(Modifier.hushed(!ready).verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) { content(shown) }
                    if (!ready) Shield(Modifier.matchParentSize())
                }
            }
        } }
    }
}

@Composable
fun SheetTitle(title: String, detail: String = "", trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 8.dp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(title, Modifier.semantics { heading() }, 17, weight = FontWeight.Bold, tracking = (-.01).em)
            if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 2.dp), 13, muted)
        }
        trailing()
    }
    Divider()
}

/** One action in a sheet or a settings page. */
@Composable
internal fun SheetRow(text: String, icon: Symbol? = null, detail: String = "", value: String = "", danger: Boolean = false,
             enabled: Boolean = true, divider: Boolean = true, trailing: @Composable (() -> Unit)? = null, press: () -> Unit) {
    val tint = if (danger) alarm else ink
    Column(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = press)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).graphicsLayer { alpha = if (enabled) 1f else .45f }
            .padding(horizontal = Gutter, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            if (icon != null) Mark(icon, tint, 21)
            Column(Modifier.weight(1f)) {
                Label(text, color = tint, weight = FontWeight.Medium)
                if (detail.isNotEmpty()) Label(detail, size = 13, color = muted)
            }
            if (value.isNotEmpty()) Label(value, Modifier.widthIn(max = 150.dp), 14, muted, lines = 1)
            trailing?.invoke()
        }
        if (divider) Divider()
    }
}

@Composable
internal fun SwitchRow(text: String, on: Boolean, detail: String = "", icon: Symbol? = null, enabled: Boolean = true, change: (Boolean) -> Unit) {
    val touch = androidx.compose.ui.platform.LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch) {
        touch.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        change(it)
    }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).graphicsLayer { alpha = if (enabled) 1f else .45f }
            .padding(horizontal = Gutter, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            if (icon != null) Mark(icon, ink, 21)
            Column(Modifier.weight(1f)) {
                Label(text, weight = FontWeight.Medium)
                if (detail.isNotEmpty()) Label(detail, size = 13, color = muted)
            }
            Toggle(on)
        }
        Divider()
    }
}

/** One of several answers. */
@Composable
fun ChoiceRow(text: String, on: Boolean, detail: String = "", many: Boolean = false, enabled: Boolean = true, press: () -> Unit) {
    Column(Modifier.fillMaxWidth().then(
        if (many) Modifier.toggleable(on, enabled = enabled, role = Role.Checkbox) { press() }
        else Modifier.selectable(on, enabled = enabled, role = Role.RadioButton, onClick = press))) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).graphicsLayer { alpha = if (enabled) 1f else .45f }
            .padding(horizontal = Gutter, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(text, weight = FontWeight.Medium)
                if (detail.isNotEmpty()) Label(detail, size = 13, color = muted)
            }
            if (many) CheckBox(on) else RadioDot(on)
        }
        Divider()
    }
}

/** The last button of a sheet, across its width. */
@Composable
fun SheetAction(text: String, enabled: Boolean = true, tone: Tone = Tone.MAIN, press: () -> Unit) =
    Action(text, Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp), tone, enabled, action = press)

@Composable
fun SheetNote(text: String) = Label(text, Modifier.padding(horizontal = Gutter, vertical = 10.dp), 13, muted)

/** A question that needs an answer before anything happens. With [refuse] the other button is an answer as well, and not a way out. */
data class Question(val title: String, val detail: String, val yes: String, val no: String = "Cancel",
                    val danger: Boolean = false, val refuse: (() -> Unit)? = null, val plain: Boolean = false, val answer: () -> Unit)

/**
 * Asks one question after the other. An answer counts only for the one that is [asked] right now, once that one was seen in full. Back and
 * a tap beside it are no answer. They only take the question away, from the first moment on and also when it was never drawn. [accept]
 * takes it away and gives the answer.
 */
@Composable
internal fun Confirm(question: Question?, asked: (Question) -> Boolean = { true }, accept: ((() -> Unit) -> Unit)? = null, close: () -> Unit) {
    val open = remember { Animatable(0f) }
    val shown = leaving(question, open) ?: return
    val arrival = arrival(question)
    val dismiss by rememberUpdatedState { if (question != null && asked(question)) close() }
    Dialog({ dismiss() }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        PlainWindow()
        BackOf(question) { dismiss() }
        val presses = apart()
        val ready = arrival.drawn && LocalWindowInfo.current.isWindowFocused
        fun settle(answer: (() -> Unit)?) {
            if (question == null || !ready || !asked(question)) return
            if (answer == null) close() else if (accept != null) accept(answer) else { close(); answer() }
        }
        CompositionLocalProvider(LocalPresses provides presses) { Box(Modifier.fillMaxSize().guarded(presses).drawBehind { drawRect(Color(0xff1e1419), alpha = .5f * open.value); if (shown === question) arrival.draw(open.value) }
            .pointerInput(question) { detectTapGestures { dismiss() } }.safeDrawingPadding().padding(24.dp), Alignment.Center) {
            Column(Modifier.departing(!ready).widthIn(max = 360.dp).fillMaxWidth()
                .graphicsLayer { val k = .96f + .04f * open.value; scaleX = k; scaleY = k; alpha = open.value }
                .clip(Square).background(card).border(1.dp, line, Square).pointerInput(Unit) { detectTapGestures { } }
                .padding(start = 20.dp, end = 16.dp, top = 20.dp, bottom = 14.dp)) {
                Label(shown.title, Modifier.semantics { heading() }, 18, weight = FontWeight.Bold, tracking = (-.015).em)
                Label(shown.detail, Modifier.padding(top = 8.dp, end = 4.dp).weight(1f, false).verticalScroll(rememberScrollState()), 14, soft)
                FlowRow(Modifier.fillMaxWidth().padding(top = 18.dp), Arrangement.spacedBy(8.dp, Alignment.End),
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    if (shown.no.isNotEmpty()) Action(shown.no, tone = Tone.PLAIN, height = 44.dp) { settle(shown.refuse) }
                    Action(shown.yes, tone = if (shown.danger) Tone.DANGER else Tone.MAIN, height = 44.dp) { settle(shown.answer) }
                }
            }
        } }
    }
}

/** Short messages above the bars. A newer message replaces the one on screen. */
@Stable
internal class Messages {
    data class Message(val text: String, val action: String, val run: () -> Unit, val serial: Int, val plain: Boolean = false, val player: Boolean = false, val until: Long = 0)
    var current by mutableStateOf<Message?>(null)
        private set
    private var serial = 0
    /** [plain] ones name nothing of an account, so they may stay when it is no longer proven. Those of the [player] go with its proof. */
    fun show(text: String, action: String = "", plain: Boolean = false, player: Boolean = false, run: () -> Unit = {}) { current = Message(text, action, run, ++serial, plain, player, android.os.SystemClock.elapsedRealtime() + if (action.isEmpty()) 3_200 else 5_600) }
    /** Counts discarded messages, so that none of them slides away with its text still readable. */
    var dropped by mutableIntStateOf(0)
        private set
    fun discard() { if (current?.plain != true) current = null; dropped++ }
    /** Takes away what named a song of the player, also while it slides out. */
    fun discardPlayer() { if (current?.player == true) current = null; dropped++ }
    private fun live(message: Message) = current?.serial == message.serial
    fun clear(message: Message) { if (live(message)) current = null }
    /** Runs the button once, and only while its message is the one on screen and in time. A message on its way out takes no taps. */
    fun press(message: Message) {
        val fits = live(message) && android.os.SystemClock.elapsedRealtime() < message.until
        clear(message)
        if (fits) message.run()
    }
}

@Composable
internal fun MessageBar(messages: Messages, modifier: Modifier = Modifier) {
    val message = messages.current
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        delay(message.until - android.os.SystemClock.elapsedRealtime())
        messages.clear(message)
    }
    key(messages.dropped) { AnimatedContent(message, modifier.fillMaxWidth(), transitionSpec = {
        (slideInVertically(Motion.sheet()) { it / 2 } + fadeIn(Motion.quick())) togetherWith
            (slideOutVertically(Motion.sheetLeave()) { it / 2 } + fadeOut(tween(140))) using SizeTransform(false) { _, _ -> snap() }
    }, label = "message") { shown ->
        if (shown == null) Spacer(Modifier.fillMaxWidth()) else
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).clip(Square).background(Plate)
                .border(1.dp, NightLine, Square).heightIn(min = 48.dp).padding(start = 14.dp, end = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                Label(shown.text, Modifier.weight(1f).padding(vertical = 10.dp), 14, Cream)
                if (shown.action.isNotEmpty()) TextLink(shown.action, tint = Peach) { messages.press(shown) }
            }
    } }
}

/** A strip under a bar that explains the state of the whole page. */
@Composable
internal fun Strip(text: String, icon: Symbol, action: String = "", run: () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().background(surface).heightIn(min = 48.dp).padding(start = Gutter, end = 8.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Mark(icon, soft, 20)
        Label(text, Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, 14, soft)
        if (action.isNotEmpty()) TextLink(action, action = run)
    }
