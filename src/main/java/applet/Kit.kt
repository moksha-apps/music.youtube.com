package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The applet's shared pieces: colours, spacing, motion, controls and loading shapes.
// Screens arrange these. Change the colours and shapes here to give the applet its own look.

class Palette(val dark: Boolean, canvas: Long, background: Long, chip: Long,
              text: Long, meta: Long, border: Long, highlight: Long) {
    val paper = Color(canvas)
    val card = Color(background)
    val surface = Color(chip)
    val ink = Color(text)
    val muted = Color(meta)
    val line = Color(border)
    val accent = Color(highlight)
    val onAccent = if (dark) Color(0xff2a1512) else Color.White
}

internal val Moksha = Palette(false, 0xffffffff, 0xfffbf7ef, 0xfff1e8da, 0xff22100c, 0xff65585e, 0xffe8deda, 0xff5e1a14)
// Classic is YouTube Music's own dark: a warm plum-brown night with a coral highlight.
internal val Classic = Palette(true, 0xff140f11, 0xff231a1d, 0xff2f2429, 0xfff8f1ec, 0xffb6a9a4, 0xff3a2d30, 0xffff9a84)

/** The warm highlight that lifts a single moment, such as the play button or a welcome wash. */
internal val Peach = Color(0xffedc9a0)

private val palettes = staticCompositionLocalOf { Moksha }
internal val paper: Color @Composable get() = palettes.current.paper
internal val card: Color @Composable get() = palettes.current.card
internal val surface: Color @Composable get() = palettes.current.surface
internal val ink: Color @Composable get() = palettes.current.ink
internal val muted: Color @Composable get() = palettes.current.muted
internal val line: Color @Composable get() = palettes.current.line
internal val accent: Color @Composable get() = palettes.current.accent
internal val onAccent: Color @Composable get() = palettes.current.onAccent

@Composable
fun Themed(palette: Palette, content: @Composable () -> Unit) =
    CompositionLocalProvider(palettes provides palette, LocalIndication provides Press, content = content)

/** Every screen edge, and the space between groups. */
internal val Gutter = 16.dp

/** Corners stay crisp: a small radius on every control, card and picture; a softer top on sheets. */
internal val Corner = 3.dp
internal val SheetCorner = 14.dp

internal object Motion {
    val ease = CubicBezierEasing(.2f, 0f, 0f, 1f)
    fun <T> quick(): TweenSpec<T> = tween(180, easing = ease)
    fun <T> page(): TweenSpec<T> = tween(320, easing = ease)
}

// ---- Press feedback -------------------------------------------------------

/** A soft tint that fades in on press and focus. Clip the target before making it clickable. */
private object Press : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 1
}

private class PressNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val level = Animatable(0f)
    override fun onAttach() {
        coroutineScope.launch {
            val held = mutableSetOf<Interaction>()
            source.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> held.add(event)
                    is PressInteraction.Release -> held.remove(event.press)
                    is PressInteraction.Cancel -> held.remove(event.press)
                    is FocusInteraction.Focus -> held.add(event)
                    is FocusInteraction.Unfocus -> held.remove(event.focus)
                }
                val target = if (held.isEmpty()) 0f else 1f
                launch { level.animateTo(target, tween(if (target > 0) 60 else 220)) }
            }
        }
    }
    override fun ContentDrawScope.draw() {
        drawContent()
        if (level.value > 0f) drawRect(currentValueOf(palettes).ink, alpha = .09f * level.value)
    }
}

// ---- Text -----------------------------------------------------------------

// Zen Maru Gothic carries every word; IBM Plex Mono marks times, counts and small labels.
// Both fall back to the system glyphs, so anything outside the bundled Latin subset still renders.
internal val Display = FontFamily(
    Font(applet.android.R.font.zen_maru_regular, FontWeight.Normal),
    Font(applet.android.R.font.zen_maru_medium, FontWeight.Medium),
    Font(applet.android.R.font.zen_maru_bold, FontWeight.Bold))
internal val Mono = FontFamily(Font(applet.android.R.font.ibm_plex_mono, FontWeight.Normal))

/** Headings breathe tighter than body, so large type never drifts apart. */
private fun leading(size: Int): Float = when { size >= 26 -> 1.12f; size >= 20 -> 1.2f; size >= 17 -> 1.3f; else -> 1.45f }

@Composable
fun Label(text: String, modifier: Modifier = Modifier, size: Int = 15, color: Color = ink,
          weight: FontWeight = FontWeight.Normal, lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified,
          mono: Boolean = false, tracking: TextUnit = TextUnit.Unspecified) {
    BasicText(text, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis, style = TextStyle(color = color,
        fontFamily = if (mono) Mono else Display, fontSize = size.sp, lineHeight = (size * leading(size)).sp,
        fontWeight = weight, textAlign = align, letterSpacing = tracking))
}

/** A small uppercase monospace label that titles a section or names the source. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = accent) =
    Label(text.uppercase(), modifier.semantics { heading() }, 11, color, FontWeight.Medium, mono = true, tracking = 0.08.em)

// ---- Welcome art ----------------------------------------------------------

/** A warm generated wash that greets a signed-out visitor: a full-bleed orbit motif that meets the
 *  page at a clean edge. Purely decorative — it carries no logo or wordmark. */
@Composable
fun Banner(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().clipToBounds()) {
        val h = size.height
        val center = Offset(size.width * .544f, h * .573f)
        // A warm wash, light peach settling into orange, full-bleed to every edge.
        drawRect(Brush.verticalGradient(0f to Color(0xfff1ceb9), 1f to Color(0xffe87c45)))
        // Three orbit rings, plum at the core out to orange at the rim.
        drawCircle(Color(0xff6e1b3f), radius = h * .295f, center = center, style = Stroke(width = h * .013f))
        drawCircle(Color(0xffb0372f), radius = h * .427f, center = center, style = Stroke(width = h * .016f))
        drawCircle(Color(0xffe8743a), radius = h * .564f, center = center, style = Stroke(width = h * .018f))
        // The plum core and one dark satellite riding the middle ring.
        drawCircle(Color(0xff6e1b3f), radius = h * .15f, center = center)
        drawCircle(Color(0xff241a1d), radius = h * .052f, center = Offset(center.x + h * .295f, center.y - h * .298f))
    }
}

// ---- Controls -------------------------------------------------------------

enum class Tone { MAIN, SOFT, PLAIN }

/** One button for every action with words. MAIN is the one next step on a screen. */
@Composable
fun Action(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.SOFT, enabled: Boolean = true, action: () -> Unit) {
    val fill by animateColorAsState(when (tone) { Tone.MAIN -> accent; Tone.PLAIN -> Color.Transparent; Tone.SOFT -> surface }, Motion.quick())
    val tint = when (tone) { Tone.MAIN -> onAccent; Tone.PLAIN -> accent; Tone.SOFT -> ink }
    Box(modifier.graphicsLayer { alpha = if (enabled) 1f else .45f }
        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).clip(RoundedCornerShape(Corner)).background(fill)
        .clickable(enabled = enabled, role = Role.Button, onClick = action)
        .padding(horizontal = if (tone == Tone.PLAIN) 12.dp else 18.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Label(text, color = tint, weight = FontWeight.Medium, align = TextAlign.Center)
    }
}

// ---- Groups and messages --------------------------------------------------

@Composable
internal fun Divider(modifier: Modifier = Modifier) =
    Spacer(modifier.fillMaxWidth().height(with(LocalDensity.current) { 1.toDp() }).background(line))

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    Label(text, modifier.padding(start = 4.dp, bottom = 8.dp).semantics { heading() }, 13, muted, FontWeight.Bold)

/** Related rows in one card. */
@Composable
fun Group(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) Heading(title)
        val shape = RoundedCornerShape(Corner)
        Column(Modifier.fillMaxWidth().clip(shape).background(card).border(1.dp, line, shape), content = content)
    }
}

/** What a screen says when it has nothing to list, with the next step when there is one. */
@Composable
fun Blank(title: String, detail: String = "", actions: @Composable RowScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Label(title, size = 17, weight = FontWeight.Bold, align = TextAlign.Center)
        if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 6.dp), color = muted, align = TextAlign.Center)
        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions)
    }
}

/** A message with its next steps, inside a page. The steps sit beside a short message and below a long one. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Layout({
        Label(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 14)
        FlowRow { actions() }
    }, modifier.fillMaxWidth().clip(RoundedCornerShape(Corner)).background(surface).animateContentSize(Motion.quick())
        .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)) { (message, steps), space ->
        val loose = space.copy(minWidth = 0, minHeight = 0)
        val gap = 8.dp.roundToPx()
        val end = steps.measure(loose)
        val beside = message.maxIntrinsicWidth(Constraints.Infinity) + gap + end.width <= space.maxWidth
        val start = message.measure(loose.copy(maxWidth = space.maxWidth - gap - if (beside) end.width else 0))
        val height = if (beside) maxOf(start.height + gap * 2, end.height) else start.height + gap * (if (end.height > 0) 1 else 2) + end.height
        layout(space.maxWidth, height) {
            start.placeRelative(0, if (beside) (height - start.height) / 2 else gap)
            end.placeRelative(space.maxWidth - end.width, height - end.height)
        }
    }
}

/** A [Note] above the content. It opens and closes in place, so the page below slides instead of jumping. */
@Composable
fun Notice(shown: Boolean, text: String, actions: @Composable RowScope.() -> Unit = {}) {
    var last by remember { mutableStateOf(text) }
    if (shown) last = text
    AnimatedVisibility(shown, enter = expandVertically(Motion.quick()) + fadeIn(Motion.quick()),
        exit = shrinkVertically(Motion.quick()) + fadeOut(Motion.quick())) {
        Note(last, Modifier.padding(horizontal = Gutter, vertical = 6.dp), actions)
    }
}

// ---- Sheets ---------------------------------------------------------------

/** A bottom sheet for menus and choices. It keeps the last value on screen while it slides away. */
@Composable
fun <T : Any> Sheet(value: T?, close: () -> Unit, content: @Composable ColumnScope.(T) -> Unit) {
    var last by remember { mutableStateOf<T?>(null) }
    val open = remember { Animatable(0f) }
    LaunchedEffect(value) {
        if (value != null) {
            last = value
            open.animateTo(1f, Motion.page())
        } else if (last != null) {
            open.animateTo(0f, tween(200, easing = Motion.ease))
            last = null
        }
    }
    val shown = value ?: last ?: return
    val dismiss by rememberUpdatedState(close)
    Dialog({ dismiss() }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setDimAmount(0f)
            window?.setWindowAnimations(0)
        }
        val scope = rememberCoroutineScope()
        var height by remember { mutableIntStateOf(0) }
        Box(Modifier.fillMaxSize()) {
            Spacer(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = .5f * open.value) }
                .pointerInput(Unit) { detectTapGestures { dismiss() } })
            val shape = RoundedCornerShape(topStart = SheetCorner, topEnd = SheetCorner)
            Column(Modifier.align(Alignment.BottomCenter).statusBarsPadding().padding(top = 24.dp).widthIn(max = 560.dp).fillMaxWidth()
                .onSizeChanged { height = it.height }
                .graphicsLayer { translationY = (1f - open.value) * size.height }
                // A lighter top edge keeps the sheet visible on a black page.
                .clip(shape).background(line).padding(top = 1.dp).clip(shape).background(card)
                .pointerInput(Unit) { detectTapGestures { } }
                .draggable(rememberDraggableState { delta ->
                    if (height > 0) scope.launch { open.snapTo((open.value - delta / height).coerceIn(0f, 1f)) }
                }, Orientation.Vertical, onDragStopped = { speed ->
                    if (speed > 900f || open.value < .7f) dismiss() else open.animateTo(1f, Motion.quick())
                }).navigationBarsPadding().imePadding().semantics { paneTitle = "Options" }) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).background(line, CircleShape))
                Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) { content(shown) }
            }
        }
    }
}

@Composable
fun SheetTitle(title: String, detail: String = "") {
    Column(Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 6.dp, bottom = 10.dp)) {
        Label(title, Modifier.semantics { heading() }, 17, weight = FontWeight.Bold)
        if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 2.dp), 13, muted)
    }
}

// ---- Loading --------------------------------------------------------------

/** Placeholders fade in after a moment, so a fast answer never flashes them, then breathe slowly. */
@Composable
fun Loading(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(120); shown.animateTo(1f, tween(200)) }
    val pulse = rememberInfiniteTransition(label = "loading")
        .animateFloat(1f, .5f, infiniteRepeatable(tween(850, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "loading")
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Loading" }
        .graphicsLayer { alpha = shown.value * pulse.value }, content = content)
}

/** A dimmed bar as tall as one line of text of [size], so content replaces it without moving anything. */
@Composable
fun Bone(width: Float, modifier: Modifier = Modifier, size: Int = 15) {
    val height = with(LocalDensity.current) { (size * leading(size)).sp.toDp() }
    Box(modifier.fillMaxWidth(width).height(height), contentAlignment = Alignment.CenterStart) {
        Spacer(Modifier.fillMaxWidth().height(height * .6f).background(line, RoundedCornerShape(Corner)))
    }
}

@Composable
fun BoneShape(width: Dp, height: Dp, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(Corner)) =
    Spacer(modifier.size(width, height).background(line, shape))

/** A thin line for work that leaves the content in place. It always takes the same space. */
@Composable
fun Working(active: Boolean, modifier: Modifier = Modifier, rail: Boolean = true) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) { delay(250); shown.animateTo(1f, tween(150)) } else shown.animateTo(0f, tween(200))
    }
    val color = accent
    val edge = if (rail) line else Color.Transparent
    Box(modifier.fillMaxWidth().height(2.dp).drawBehind { drawRect(edge, Offset(0f, size.height - 1f), Size(size.width, 1f)) }) {
        if (active || shown.value > 0f) {
            val x = rememberInfiniteTransition(label = "working")
                .animateFloat(-.4f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "working")
            Spacer(Modifier.fillMaxSize().clipToBounds().semantics { if (active) contentDescription = "Refreshing" }.drawBehind {
                drawRect(color, Offset(size.width * x.value, 0f), Size(size.width * .4f, size.height), alpha = shown.value)
            })
        }
    }
}
