package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.key.*
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The applet's shared pieces: colours, spacing, motion, controls and loading shapes.
// Screens arrange these. Change the colours and shapes here to give the applet its own look.

class Palette(val dark: Boolean, canvas: Long, background: Long, chip: Long, empty: Long,
              text: Long, body: Long, meta: Long, border: Long, outline: Long, highlight: Long, pressed: Long, warning: Long) {
    val paper = Color(canvas)
    val card = Color(background)
    val surface = Color(chip)
    val fog = Color(empty)
    val ink = Color(text)
    val soft = Color(body)
    val muted = Color(meta)
    val line = Color(border)
    val edge = Color(outline)
    val accent = Color(highlight)
    val held = Color(pressed)
    val alarm = Color(warning)
    val onAccent = if (dark) Color(0xff2a1512) else Color(0xfffbf7ef)
}

internal val Moksha = Palette(false, 0xffffffff, 0xfffbf7ef, 0xfff1e8da, 0xffe9e1d1, 0xff22100c, 0xff3b2f35, 0xff65585e,
    0x1f3c1828, 0x3d3c1828, 0xff5e1a14, 0xff4a140f, 0xffa0322f)
// Classic is YouTube Music's own dark: a warm plum-brown night with a coral highlight.
internal val Classic = Palette(true, 0xff140f11, 0xff231a1d, 0xff2f2429, 0xff33282c, 0xfff8f1ec, 0xffe2d7d1, 0xffb6a9a4,
    0x24f8f1ec, 0x47f8f1ec, 0xffff9a84, 0xffe88570, 0xffff8a80)

/** Player surfaces stay a warm night in every theme. */
internal val Night = Color(0xff231a1d)
internal val Cream = Color(0xfff7f1e6)
internal val Haze = Color(0xffcdbfb3)
internal val Peach = Color(0xffecc6a0)
internal val NightLine = Color(0x33f7f1e6)
/** The dark plate behind short messages. */
internal val Plate = Color(0xff22100c)
/** The single warm action a screen may carry. */
internal val Gold = Brush.verticalGradient(0f to Color(0xfff7d98c), .48f to Color(0xffe8ba5c), 1f to Color(0xffd29a3c))

private val palettes = staticCompositionLocalOf { Moksha }
internal val paper: Color @Composable get() = palettes.current.paper
internal val card: Color @Composable get() = palettes.current.card
internal val surface: Color @Composable get() = palettes.current.surface
internal val ink: Color @Composable get() = palettes.current.ink
internal val muted: Color @Composable get() = palettes.current.muted
internal val line: Color @Composable get() = palettes.current.line
internal val accent: Color @Composable get() = palettes.current.accent
internal val onAccent: Color @Composable get() = palettes.current.onAccent
internal val fog: Color @Composable get() = palettes.current.fog
internal val soft: Color @Composable get() = palettes.current.soft
internal val edge: Color @Composable get() = palettes.current.edge
internal val held: Color @Composable get() = palettes.current.held
internal val alarm: Color @Composable get() = palettes.current.alarm
internal val darkTheme: Boolean @Composable get() = palettes.current.dark

@Composable
fun Themed(palette: Palette, content: @Composable () -> Unit) =
    CompositionLocalProvider(palettes provides palette, LocalIndication provides Press, content = content)

/** Every screen edge, and the space between groups. */
internal val Gutter = 16.dp

/** Corners stay crisp: a small radius on every control, card and picture; a softer top on sheets. */
internal val Corner = 3.dp
internal val SheetCorner = 8.dp
internal val Square = RoundedCornerShape(Corner)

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
                launch { level.animateTo(target, tween(if (target > 0) 60 else Motion.SMALL, easing = Motion.ease)) }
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
private fun leading(size: Float): Float = when { size >= 26 -> 1.08f; size >= 20 -> 1.15f; size >= 17 -> 1.3f; else -> 1.4f }

@Composable
fun Label(text: String, modifier: Modifier = Modifier, size: Int = 15, color: Color = ink,
          weight: FontWeight = FontWeight.Normal, lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified,
          mono: Boolean = false, tracking: TextUnit = TextUnit.Unspecified, cut: TextOverflow = TextOverflow.Ellipsis) =
    Label(text, size.toFloat(), modifier, color, weight, lines, align, mono, tracking, cut)

@Composable
fun Label(text: String, size: Float, modifier: Modifier = Modifier, color: Color = ink,
          weight: FontWeight = FontWeight.Normal, lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified,
          mono: Boolean = false, tracking: TextUnit = TextUnit.Unspecified, cut: TextOverflow = TextOverflow.Ellipsis) {
    BasicText(text, modifier, maxLines = lines, overflow = cut, style = TextStyle(color = color,
        fontFamily = if (mono) Mono else Display, fontSize = size.sp, lineHeight = (size * leading(size)).sp,
        fontWeight = weight, textAlign = align, letterSpacing = tracking))
}

/** One line whose color is read while drawing, so it can cross without building the text again. */
@Composable
internal fun Label(text: String, size: Float, tint: () -> Color, weight: FontWeight) =
    BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis, color = { tint() }, style = TextStyle(
        fontFamily = Display, fontSize = size.sp, lineHeight = (size * leading(size)).sp, fontWeight = weight))

/** Limits text growth where several names must share one line, so each name stays whole. */
@Composable
internal fun Snug(most: Float = 1.3f, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, most)), content)
}

/** A small uppercase monospace label that titles a section or names the source. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = alarm) =
    Label(text.uppercase(), modifier.semantics { heading() }, 11, color, mono = true, tracking = 0.08.em)

// ---- Controls -------------------------------------------------------------

enum class Tone { MAIN, OUTLINE, SOFT, PLAIN, DANGER, GOLD }

/** One button for every action with words. MAIN is the one next step on a screen. */
@Composable
internal fun Action(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.OUTLINE, enabled: Boolean = true,
           icon: Symbol? = null, height: Dp = 46.dp, action: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) .98f else 1f, Motion.press(), label = "press")
    val fill by animateColorAsState(when (tone) {
        Tone.MAIN -> if (pressed) held else accent
        Tone.SOFT -> surface
        else -> Color.Transparent
    }, Motion.press(), label = "fill")
    val tint = when (tone) {
        Tone.MAIN -> onAccent; Tone.PLAIN -> accent; Tone.DANGER -> alarm; Tone.GOLD -> Color(0xff2a1406); else -> ink
    }
    val rim = when (tone) {
        Tone.OUTLINE -> ink.copy(alpha = .55f); Tone.DANGER -> alarm; Tone.GOLD -> Color(0xffc99636); else -> Color.Transparent
    }
    Row(modifier.graphicsLayer { alpha = if (enabled) 1f else .45f; scaleX = scale.value; scaleY = scale.value }
        .defaultMinSize(minWidth = 44.dp, minHeight = maxOf(height, 44.dp)).clip(Square)
        .then(if (tone == Tone.GOLD) Modifier.background(Gold) else Modifier.background(fill))
        .border(1.dp, rim, Square)
        .clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = action)
        .padding(horizontal = if (tone == Tone.PLAIN) 10.dp else if (height < 44.dp) 14.dp else 20.dp, vertical = 8.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (icon != null) Mark(icon, tint, 18)
        Label(text, size = if (height < 44.dp) 14 else 15, color = tint, weight = FontWeight.Bold, align = TextAlign.Center)
    }
}

/** Wine text that opens the rest of a section. */
@Composable
internal fun TextLink(text: String, modifier: Modifier = Modifier, tint: Color = accent, icon: Symbol? = null, action: () -> Unit) =
    Row(modifier.clip(Square).clickable(role = Role.Button, onClick = action)
        .defaultMinSize(44.dp, 44.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (icon != null) Mark(icon, tint, 18)
        Label(text, size = 14, color = tint, weight = FontWeight.Bold, lines = 1)
    }

/** A choice in a row of filters. Without [press] it only shows what will be there. [waiting] adds a small ring in its edge, so nothing moves. */
@Composable
internal fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, icon: Symbol? = null, after: Symbol? = null, waiting: Boolean = false, press: (() -> Unit)?) {
    val fill by animateColorAsState(if (selected) accent else card, Motion.quick(), label = "chip")
    val tint by animateColorAsState(if (selected) onAccent else soft, Motion.quick(), label = "chip text")
    // The chip draws 36 dp tall inside a 44 dp target.
    Box(modifier.heightIn(min = 44.dp).clip(Square).then(if (press != null) Modifier.selectable(selected, role = Role.Tab, onClick = press) else Modifier)
        .then(if (waiting) Modifier.semantics { stateDescription = "Waiting for YouTube Music" } else Modifier), Alignment.Center) {
        Row(Modifier.heightIn(min = 36.dp).clip(Square).background(fill)
            .border(1.dp, if (selected) Color.Transparent else edge, Square).padding(horizontal = 13.dp, vertical = 6.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (icon != null) Mark(icon, tint, 18)
            Label(text, size = 14, color = tint, weight = if (selected) FontWeight.Bold else FontWeight.Medium, lines = 1)
            if (after != null) Mark(after, tint, 15)
        }
        if (waiting) Spinner(tint, 7, Modifier.align(Alignment.CenterEnd).padding(end = 3.dp), 1.25f)
    }
}

/** Dragged rows on their way from where the finger let go to their places in the list. Several can be on their way at once. */
@Stable
internal class Landings(private val scope: kotlinx.coroutines.CoroutineScope) {
    private val all = mutableStateMapOf<String, Animatable<Float, AnimationVector1D>>()
    operator fun contains(key: String) = key in all
    fun left(key: String) = all[key]?.value ?: 0f
    fun start(key: String, from: Float) {
        val way = Animatable(from)
        all[key] = way
        scope.launch { way.animateTo(0f, Motion.settle()); if (all[key] === way) all.remove(key) }
    }
    /** A finger takes the row again, from where it is now. */
    fun take(key: String) = left(key).also { all.remove(key) }
}

/** What is on its way out may still be seen, but it takes no touch, no key and no action of a screen reader. */
internal fun Modifier.departing(gone: Boolean): Modifier = composed {
    val now by rememberUpdatedState(gone)
    pointerInput(Unit) {
        awaitPointerEventScope { while (true) { val event = awaitPointerEvent(PointerEventPass.Initial); if (now) event.changes.forEach { it.consume() } } }
    }.hushed(gone)
}

/** True while this part of a page still arrives or already leaves. Until it stands still a tap could meet the wrong thing. */
internal val androidx.compose.animation.AnimatedVisibilityScope.moving @Composable get() = transition.currentState != transition.targetState

/** Touches stop here, so nothing beneath reacts. What is around it still gets them, a drag for example. */
internal fun Modifier.still() = pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }

/** Covers what lies beneath with [still], except for the one place that [free] names. */
@Composable internal fun Shield(modifier: Modifier = Modifier, free: () -> androidx.compose.ui.geometry.Rect = { androidx.compose.ui.geometry.Rect.Zero }) =
    androidx.compose.ui.layout.Layout({ repeat(4) { Spacer(Modifier.still()) } }, modifier.fillMaxSize()) { parts, limits ->
        val wide = limits.maxWidth; val high = limits.maxHeight
        val hole = free()
        val left = hole.left.toInt().coerceIn(0, wide); val right = hole.right.toInt().coerceIn(left, wide)
        val top = hole.top.toInt().coerceIn(0, high); val bottom = hole.bottom.toInt().coerceIn(top, high)
        fun put(part: Int, width: Int, height: Int) = parts[part].measure(androidx.compose.ui.unit.Constraints.fixed(width, height))
        val above = put(0, wide, top); val below = put(1, wide, high - bottom)
        val before = put(2, left, bottom - top); val after = put(3, wide - right, bottom - top)
        layout(wide, high) { above.place(0, 0); below.place(0, bottom); before.place(0, top); after.place(right, top) }
    }

/** True on a page that slides away without its rows. Its shapes stand in for them at once, without a fade or a pulse. */
internal val LocalShapes = compositionLocalOf { false }

/**
 * One visit to a page or a search field. [asked] is true once its field had the focus, whoever gave it, or was asked to take it. [writing]
 * is true while the person writes in it. It stays true when only the account check took the focus away. [hid] is true once the person put
 * the keyboard away and left the field as it was.
 */
internal class Stay { var asked = false; var writing = false; var hid = false }

/** Whether this part of a page can be seen right now. A page that lies covered stays built, and nothing in it runs or answers Back. */
internal val LocalSeen = staticCompositionLocalOf<() -> Boolean> { { true } }

/** True while the page stands still and nothing lies over it. */
internal val LocalFront = compositionLocalOf { true }

/** Asks at this very moment whether what is around this belongs to the page in front, and whether its account is certain. */
internal val LocalLive = staticCompositionLocalOf<() -> Boolean> { { true } }

/**
 * Opens the keyboard for a field once in a [visit]: when the page is in front for the first time. The [Field] knows the same visit, so
 * one that was already used is left alone. If the person or Android takes the focus away, only a tap on the field brings it back. If an
 * account check did, the field gets it back with the proof, unless the person had put the keyboard away. The focus would bring that back.
 * The keyboard connects anew then, and nothing it still held from before counts.
 */
@Composable internal fun FocusOnce(focus: androidx.compose.ui.focus.FocusRequester, visit: Stay, ready: Boolean) {
    val front = ready && LocalFront.current && androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(front, LocalProof.current) {
        if (!front || visit.asked && (!visit.writing || visit.hid)) return@LaunchedEffect
        visit.asked = true
        // In the same step as the look at what happened so far, so nothing the person does can fall in between.
        runCatching { focus.requestFocus() }
    }
}

/** Tells when a finger comes to rest on this and when the last one leaves, without taking anything from what it touches. */
internal fun Modifier.handled(tell: (Boolean) -> Unit): Modifier = composed {
    val now by rememberUpdatedState(tell)
    DisposableEffect(Unit) { onDispose { now(false) } }
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val fingers = awaitPointerEvent(PointerEventPass.Initial).changes
                if (fingers.none { it.pressed }) now(false) else if (fingers.any { it.changedToDownIgnoreConsumed() }) now(true)
            }
        }
    }
}

/** Takes keys, focus and the screen reader away from what lies hidden, and leaves touch to whatever covers it. */
internal fun Modifier.hushed(hidden: Boolean): Modifier = if (!hidden) this else
    focusProperties { onEnter = { cancelFocusChange() } }.focusGroup().onPreviewKeyEvent { it.key != Key.Back }.clearAndSetSemantics { }

/** Text so large that a line with a button beside it needs two rows. */
@Composable
internal fun large() = LocalDensity.current.fontScale > 1.5f

/** A row of chips. The chosen one, at place [chosen], slides into view when it is off the edge. */
@Composable
fun ChipRow(modifier: Modifier = Modifier, chosen: Int = -1, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(chosen) {
        if (chosen < 0) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        val view = list.layoutInfo
        val chip = view.visibleItemsInfo.firstOrNull { it.index == chosen }
        if (chip == null || chip.offset < 0 || chip.offset + chip.size > view.viewportEndOffset - view.afterContentPadding) list.animateScrollToItem(chosen.coerceAtLeast(0))
    }
    androidx.compose.foundation.lazy.LazyRow(modifier.fillMaxWidth(), list, PaddingValues(horizontal = Gutter),
        horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/** A square switch whose thumb slides. The row around it owns the press. */
@Composable
fun Toggle(on: Boolean, modifier: Modifier = Modifier) {
    val place = animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "switch")
    val from = fog; val to = accent; val rim = edge
    Canvas(modifier.size(46.dp, 26.dp)) {
        val round = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
        drawRoundRect(androidx.compose.ui.graphics.lerp(from, to, place.value), cornerRadius = round)
        if (place.value < 1f) drawRoundRect(rim, cornerRadius = round, alpha = 1f - place.value, style = Stroke(1.dp.toPx()))
        val side = 20.dp.toPx(); val inset = 3.dp.toPx()
        drawRoundRect(Color.White, Offset(inset + (size.width - side - inset * 2) * place.value, inset), Size(side, side),
            androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
    }
}

@Composable
fun RadioDot(on: Boolean) {
    val level = animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "radio")
    val fill = accent; val rim = edge
    Canvas(Modifier.size(22.dp)) {
        drawCircle(rim, size.minDimension / 2 - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
        drawCircle(fill, (size.minDimension / 2) * level.value)
        drawCircle(Color.White, 4.dp.toPx() * level.value)
    }
}

@Composable
fun CheckBox(on: Boolean) {
    val level = animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "check")
    val fill = accent; val rim = edge; val tick = onAccent
    Canvas(Modifier.size(22.dp)) {
        val round = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
        drawRoundRect(rim, cornerRadius = round, style = Stroke(1.5.dp.toPx()))
        drawRoundRect(fill, cornerRadius = round, alpha = level.value)
        val path = Path().apply { moveTo(size.width * .24f, size.height * .53f); lineTo(size.width * .43f, size.height * .71f); lineTo(size.width * .77f, size.height * .32f) }
        val measure = PathMeasure().apply { setPath(path, false) }
        val part = Path(); measure.getSegment(0f, measure.length * level.value, part)
        if (level.value > 0f) drawPath(part, tick, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * A text field on warm card with a hairline that turns wine while it has focus. A keyboard sends its last letters when it is done with a
 * word, which can be after the person left or the account was lost. So every letter and Done count only for what the field was drawn for.
 */
@Composable
internal fun Field(value: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier, icon: Symbol? = null,
          lines: Int = 1, limit: Int = 200, fill: Color = card, focus: androidx.compose.ui.focus.FocusRequester? = null, visit: Stay? = null, done: (() -> Unit)? = null,
          trailing: @Composable RowScope.() -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    val live = LocalLive.current
    val presses = LocalPresses.current
    val manager = androidx.compose.ui.platform.LocalFocusManager.current
    val drawn = presses?.mark()
    val here = live()
    fun mine() = live() && presses?.mark() == drawn
    // Leaving the page ends what the keyboard still writes into it.
    LaunchedEffect(here) { if (!here && focused) manager.clearFocus() }
    if (visit != null) {
        // A keyboard that goes while the field keeps the focus in the window in front was put away by the person.
        val keys = WindowInsets.ime
        val density = androidx.compose.ui.platform.LocalDensity.current
        val window = androidx.compose.ui.platform.LocalWindowInfo.current
        val may by rememberUpdatedState(live)
        LaunchedEffect(visit, keys, density, window) {
            var up = false
            snapshotFlow { keys.getBottom(density) > 0 }.collect { now ->
                if (now) { if (focused) visit.hid = false } else if (up && focused && may() && window.isWindowFocused) visit.hid = true
                up = now
            }
        }
    }
    val rim by animateColorAsState(if (focused) alarm else edge, Motion.quick(), label = "field")
    Row(modifier.fillMaxWidth().heightIn(min = 46.dp).clip(Square).background(fill).border(1.dp, rim, Square)
        .padding(start = 12.dp), Arrangement.spacedBy(10.dp), if (lines == 1) Alignment.CenterVertically else Alignment.Top) {
        if (icon != null) Mark(icon, muted, 20)
        Box(Modifier.weight(1f).padding(vertical = 11.dp), Alignment.CenterStart) {
            if (value.isEmpty()) Label(hint, color = muted, lines = 1)
            // A keyboard that wrote before the account was lost is not connected to the field that comes back with it.
            key(LocalProof.current) { androidx.compose.foundation.text.BasicTextField(value, { if (mine()) change(it.take(limit)) },
                Modifier.fillMaxWidth().onFocusChanged {
                    if (it.isFocused) { visit?.asked = true; visit?.writing = true } else if (focused && mine()) visit?.writing = false
                    focused = it.isFocused
                }
                    .then(if (focus != null) Modifier.focusRequester(focus) else Modifier).semantics { contentDescription = hint },
                singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 8,
                textStyle = TextStyle(color = ink, fontFamily = Display, fontSize = 15.sp, lineHeight = 21.sp),
                cursorBrush = SolidColor(accent),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    capitalization = if (icon == null) androidx.compose.ui.text.input.KeyboardCapitalization.Sentences else androidx.compose.ui.text.input.KeyboardCapitalization.None,
                    imeAction = if (done == null) androidx.compose.ui.text.input.ImeAction.Default
                        else if (icon == Symbol.Search) androidx.compose.ui.text.input.ImeAction.Search else androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (mine()) done?.invoke() }, onSearch = { if (mine()) done?.invoke() })) }
        }
        Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

// ---- Groups and messages --------------------------------------------------

@Composable
internal fun Divider(modifier: Modifier = Modifier) =
    Spacer(modifier.fillMaxWidth().height(with(LocalDensity.current) { 1.toDp() }).background(line))

/** A shelf title, with the way into the rest of it. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier, more: String? = null, open: () -> Unit = {}) =
    Row(modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = Gutter, end = 8.dp, top = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Label(text, Modifier.weight(1f).semantics { heading() }, 18, weight = FontWeight.Bold, tracking = (-.015).em)
        if (more != null) TextLink(more, action = open)
    }

/** What a screen says when it has nothing to list: a small picture, a sentence and the next step. */
@Composable
fun Blank(title: String, detail: String = "", art: Art? = Art.Orbit, modifier: Modifier = Modifier, seed: Int = 0, actions: @Composable FlowRowScope.() -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 40.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.Center) {
        if (art != null) Illustration(art, Modifier.size(120.dp), seed = seed)
        Label(title, Modifier.padding(top = if (art == null) 0.dp else 22.dp).semantics { heading() }, 22, weight = FontWeight.Bold, tracking = (-.02).em)
        if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 8.dp), color = muted)
        FlowRow(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = actions)
    }
}

/** A message with its next steps, inside a page. The steps sit beside a short message and below a long one. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Layout({
        Label(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 14)
        FlowRow { actions() }
    }, modifier.fillMaxWidth().clip(Square).background(surface).animateContentSize(Motion.quick())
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

// ---- Loading --------------------------------------------------------------

/** Placeholders fade in after a moment, so a fast answer never flashes them, then breathe slowly. */
@Composable
fun Loading(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val quiet = modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Loading" }
    // On its way out a page keeps still, so nothing runs that nobody sees.
    if (LocalShapes.current || !LocalSeen.current()) return Column(quiet, content = content)
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(120); shown.animateTo(1f, tween(200)) }
    val pulse = rememberInfiniteTransition(label = "loading")
        .animateFloat(1f, .5f, infiniteRepeatable(tween(850, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "loading")
    // The bars don't overlap, so each one takes the alpha itself. The usual way draws the whole page twice in every frame of the wait.
    Column(quiet.graphicsLayer { compositingStrategy = CompositingStrategy.ModulateAlpha; alpha = shown.value * pulse.value }, content = content)
}

/** A dimmed bar as tall as one line of text of [size], so content replaces it without moving anything. */
@Composable
fun Bone(width: Float, modifier: Modifier = Modifier, size: Int = 15) {
    val height = with(LocalDensity.current) { (size * leading(size.toFloat())).sp.toDp() }
    Box(modifier.fillMaxWidth(width).height(height), contentAlignment = Alignment.CenterStart) {
        Spacer(Modifier.fillMaxWidth().height(height * .6f).background(fog, Square))
    }
}

@Composable
fun BoneShape(width: Dp, height: Dp, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(Corner)) =
    Spacer(modifier.size(width, height).background(fog, shape))
