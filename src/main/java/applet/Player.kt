package applet

import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.zIndex
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the player shows. Null [track] means the account is still being checked. */
@Immutable internal class Now(val track: Track?, val rating: String = "", val links: List<Link> = emptyList(), val notice: String = "",
                              val sleepAt: Long = 0, val sleepAtEnd: Boolean = false, val checking: Boolean = false, val video: Boolean = false,
                              /** The start that failed, while [track] is a song the site can’t play. */
                              val failure: Failure? = null,
                              /** Whether the listener chose to stay with that failure. */
                              val stays: Boolean = false,
                              /** Grows whenever the picture was covered from outside. */
                              val covers: Int = 0,
                              /** What the music waits for. Empty while nothing holds it up. */
                              val stall: String = "",
                              /** Whether a song was asked for and isn't heard yet. Until then every button cancels it. */
                              val coming: Boolean = false,
                              /** Whether the song can be started again. Not while an earlier start could still come through. */
                              val startable: Boolean = false,
                              /** What that start is called. */
                              val start: String = "Start it") {
    /** Whether the buttons offer Pause. */
    val sounds get() = track?.playing == true || coming && track?.failed != true
}

/** Everything the player's buttons do. */
internal interface Deck {
    fun send(action: String) {}
    /** Counts the times the listener paused. Null while they still want quiet. */
    val mark: Int? get() = 0
    /** Leaves the song that failed to start. Does nothing when another start took its place. A skip that comes by itself names the
     *  [mark] it began at, and a Pause since then ends it. */
    fun skip(failure: Failure, since: Int? = null) {}
    /** Keeps the song that failed where it is, until the listener chooses something else. */
    fun stay(failure: Failure) {}
    fun next() {}
    fun seek(second: Long) {}
    /** Opens the site's player at this song, where it can be rated. */
    fun rate() {}
    fun mode(video: Boolean) {}
    fun menu() {}
    fun speed() {}
    fun sleep() {}
    fun advertiser() {}
    fun cast() {}
    fun full() {}
    fun stop() {}
    fun visit() {}
}

private val tabs = listOf("Up next", "Lyrics", "Comments", "Related", "Details")

/** The sheet of night paper that rises from the mini player and follows a finger back down. */
@Stable internal class Lift(private val scope: CoroutineScope) {
    val far = Animatable(0f)
    var up by mutableStateOf(false)
        private set
    /** True until the player is wholly gone, also while it closes or a finger holds it halfway. */
    val there by derivedStateOf { up || far.value > .001f }
    fun open() { up = true; scope.launch { far.animateTo(1f, Motion.page()) } }
    fun shut() { up = false; scope.launch { far.animateTo(0f, Motion.leave()) } }
    fun drag(part: Float) { scope.launch { far.snapTo((far.value - part).coerceIn(0f, 1f)) } }
    /** [speed] is in screens a second, downwards. */
    fun release(speed: Float) {
        up = if (abs(speed) > .6f) speed < 0 else far.value > .72f
        scope.launch { far.animateTo(if (up) 1f else 0f, Motion.settle(), -speed) }
    }
}

private class Spots { var stop by mutableStateOf(Rect.Zero); var pause by mutableStateOf(Rect.Zero); var full by mutableStateOf(Rect.Zero); var head by mutableStateOf(Rect.Zero); var root: LayoutCoordinates? = null }

/** Tells the player where its Pause is. That one keeps working while everything else waits for the player to stand still. */
private val LocalPause = staticCompositionLocalOf<(LayoutCoordinates) -> Unit> { { } }

private fun between(a: Rect, b: Rect, far: Float) = Rect(a.left + (b.left - a.left) * far, a.top + (b.top - a.top) * far,
    a.right + (b.right - a.right) * far, a.bottom + (b.bottom - a.bottom) * far)

/**
 * One player for its three sizes. The cover is a single picture that travels between the mini player, the full page and the
 * small header above Up next, Lyrics, Comments and Related.
 */
@Composable internal fun PlayerLayer(now: Now, deck: Deck, lift: Lift, mini: () -> Rect, bar: () -> Rect, panel: String?, open: (String?) -> Unit,
                                     frame: (Rect?) -> Unit = {}, pulled: () -> Float = { 0f }, miniature: @Composable () -> Unit = {}, front: Boolean = true, body: @Composable (String) -> Unit) {
    if (!lift.there) return
    val spots = remember { Spots() }
    val tuck = animateFloatAsState(if (panel != null) 1f else 0f, if (panel != null) Motion.page() else Motion.leave(), label = "panel")
    // A Back gesture draws the panel a little way down before it closes.
    val tucked = remember { derivedStateOf { tuck.value * (1f - .12f * pulled()) } }
    // Below this the panel can't be seen, and what can't be seen isn't there: it would still take the player's touches.
    val folding by remember { derivedStateOf { tucked.value > .3f } }
    val folded by remember { derivedStateOf { tucked.value >= 1f } }
    val swipe = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var height by remember { mutableIntStateOf(1) }
    var width by remember { mutableIntStateOf(1) }
    val settled by remember { derivedStateOf { lift.far.value >= 1f && tucked.value <= 0f && swipe.value == 0f } }
    val live by rememberUpdatedState(now)
    LaunchedEffect(settled, now.video, now.covers, spots.full) { frame(if (settled && now.video) spots.full else null) }
    DisposableEffect(Unit) { onDispose { frame(null) } }
    // The large player is really there: up, not behind a panel, and on a screen that is on.
    val seen by remember { derivedStateOf { lift.up && lift.far.value > .9f && tucked.value < .1f } }
    // The mini player fades out before the large one fades in, so only one of them is ever there.
    val small by remember { derivedStateOf { lift.far.value < .25f } }
    // Buttons work once the player, or the panel over it, has come to rest.
    val calm by remember(panel != null) { derivedStateOf { lift.up && lift.far.value > .99f && if (panel != null) tucked.value > .99f else tucked.value < .01f } }
    // A panel that opens takes the drag away from the finger. The player never stays where that left it.
    LaunchedEffect(panel != null) { if (!lift.far.isRunning && lift.far.value > 0f && lift.far.value < 1f) lift.release(0f) }
    val drag = Modifier.draggable(rememberDraggableState { lift.drag(it / height) }, Orientation.Vertical,
        onDragStopped = { lift.release(it / height) })
    Box(Modifier.fillMaxSize().onSizeChanged { height = it.height.coerceAtLeast(1); width = it.width.coerceAtLeast(1) }.graphicsLayer { translationY = (1f - lift.far.value) * bar().top }
        .drawWithContent {
            val from = bar().height
            clipRect(bottom = from + (size.height - from) * (lift.far.value * 1.5f).coerceAtMost(1f)) { this@drawWithContent.drawContent() }
        }.hushed(!lift.up).background(Night).onGloballyPositioned { spots.root = it }
        .still().then(if (panel == null || !calm) drag else Modifier)) {
        if (small) Box(Modifier.graphicsLayer { alpha = (1f - lift.far.value * 4f).coerceIn(0f, 1f) }.hushed(true)) { miniature() }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = ((lift.far.value - .25f) / .6f).coerceIn(0f, 1f) }.hushed(!calm)) {
            if (!folded) Box(Modifier.zIndex(if (folding) 0f else 1f).fillMaxSize().graphicsLayer { alpha = 1f - (tucked.value * 1.8f).coerceAtMost(1f) }.hushed(panel != null)) {
                CompositionLocalProvider(LocalPause provides { at -> spots.root?.let { spots.pause = it.localBoundingBoxOf(at, false) } }) { FullPlayer(now, deck, seen && front && panel == null, lift::shut, open, Modifier.pointerSwipe(now.track, swipe, scope, { width }) { forward ->
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val song = live.track
                    if (song != null) if (forward) deck.next() else deck.send("previous")
                }) { found -> spots.root?.let { spots.full = it.localBoundingBoxOf(found, false) } } }
            }
            if (folding || panel != null) Column(Modifier.fillMaxSize().graphicsLayer { alpha = ((tucked.value - .3f) / .7f).coerceIn(0f, 1f) }.hushed(panel == null)) {
                PanelHead(now, deck, if (calm) drag else Modifier, { open(null) }, { at -> spots.root?.let { spots.stop = it.localBoundingBoxOf(at, false) } }) { found -> spots.root?.let { spots.head = it.localBoundingBoxOf(found, false) } }
                val names = tabs.filter { it in now.track?.tabs.orEmpty() || it in now.track?.dim.orEmpty() }
                var last by remember { mutableStateOf(panel.orEmpty()) }
                if (panel != null) last = panel
                Column(Modifier.weight(1f).graphicsLayer { translationY = (1f - tucked.value) * 160.dp.toPx() }.background(paper)) {
                    PanelTabs(names, last, now.track?.dim.orEmpty()) { open(it) }
                    AnimatedContent(last, Modifier.weight(1f).fillMaxWidth(), transitionSpec = {
                        val side = if (names.indexOf(targetState) >= names.indexOf(initialState)) 1 else -1
                        Motion.swap(side * 36)
                    }, label = "panel") { name -> Box(Modifier.fillMaxSize().departing(name != last || moving)) { body(name) } }
                }
            }
        }
        // On its way in or out nothing can be pressed by accident. A finger still catches the sheet, and Pause still stops the music.
        if (!calm) Shield { if (!now.sounds || lift.far.value < .4f) Rect.Zero else if (folding) spots.stop else spots.pause }
        // The travelling cover. Its size changes in layout only while it moves.
        val track = now.track
        val hidden = now.video && settled || track?.failed == true && !folding
        if (track != null && !hidden && spots.full != Rect.Zero) {
            Layout({ Cover(track.image, Modifier.fillMaxSize(), size = CoverSize.FULL) }, Modifier.graphicsLayer {
                translationX = swipe.value * (1f - tucked.value)
                alpha = 1f - (abs(swipe.value) / size.width.coerceAtLeast(1f)).coerceAtMost(1f)
            }) { parts, limits ->
                val big = between(spots.full, if (spots.head == Rect.Zero) spots.full else spots.head, tucked.value)
                val small = mini().translate(0f, -(1f - lift.far.value) * bar().top)
                val at = between(if (small.width <= 0f) big else small, big, lift.far.value)
                val picture = parts.first().measure(Constraints.fixed(at.width.roundToInt().coerceAtLeast(1), at.height.roundToInt().coerceAtLeast(1)))
                layout(limits.maxWidth, limits.maxHeight) { picture.place(at.left.roundToInt(), at.top.roundToInt()) }
            }
        }
    }
}

/** One finger on the cover: the song it began on, and how far it went. */
private class Pull { var song: String? = null; var moved = 0f }

private fun Modifier.pointerSwipe(track: Track?, far: Animatable<Float, AnimationVector1D>, scope: CoroutineScope, width: () -> Int, turn: (Boolean) -> Unit): Modifier = composed {
    val ready = track != null && !track.pauseOnly && !track.episode
    val edge = with(LocalDensity.current) { 64.dp.toPx() }
    val pull = remember { Pull() }
    // Without the finger that moved it, or with another song on it, the cover belongs in its place.
    LaunchedEffect(track?.id, ready) { if (!far.isRunning && far.value != 0f) far.snapTo(0f) }
    DisposableEffect(Unit) { onDispose { scope.launch { far.snapTo(0f) } } }
    val now by rememberUpdatedState(track)
    val act by rememberUpdatedState(turn)
    pointerInput(ready) {
        if (!ready) return@pointerInput
        val meter = VelocityTracker()
        fun end(cancelled: Boolean) {
            val song = now
            val speed = if (cancelled) 0f else meter.calculateVelocity().x
            // Only this finger's own way counts. The cover may still have been returning from the swipe before.
            val forward = pull.moved < 0
            // A gesture that Android took away chose nothing, however far it went.
            val go = !cancelled && pull.song != null && pull.song == song?.id && (abs(pull.moved) > edge || abs(speed) > 1800 && speed < 0 == forward) &&
                (if (forward) "next" else "previous") in song?.controls.orEmpty()
            pull.song = null
            // The cover finds its way back even when the player's page goes away meanwhile.
            scope.launch {
                if (go) {
                    act(forward)
                    // It has faded out by the edge, so it can come back in from the other one without a jump.
                    val edges = width().toFloat()
                    far.animateTo(if (forward) -edges else edges, Motion.quick())
                    far.snapTo(if (forward) edges else -edges)
                }
                far.animateTo(0f, Motion.settle(), if (go) 0f else speed)
            }
        }
        detectHorizontalDragGestures({ pull.song = now?.id; pull.moved = 0f; meter.resetTracking() }, { end(false) }, { end(true) }) { change, delta ->
            meter.addPosition(change.uptimeMillis, change.position)
            if (pull.song == now?.id) { pull.moved += delta; scope.launch { far.snapTo(far.value + delta) } }
        }
    }
}

@Composable private fun FullPlayer(now: Now, deck: Deck, seen: Boolean, shut: () -> Unit, open: (String) -> Unit, swipe: Modifier, placed: (LayoutCoordinates) -> Unit) {
    val track = now.track
    BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().displayCutoutPadding()) {
        val wide = maxWidth > maxHeight
        if (wide) Row(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxHeight().weight(.42f).padding(Gutter), Alignment.Center) { Stage(now, deck, seen, swipe, placed) }
            Column(Modifier.fillMaxHeight().weight(.58f).verticalScroll(rememberScrollState())) {
                TopRow(now, deck, shut)
                Controls(now, deck)
                Footer(track, open)
            }
        } else {
            // At large text sizes the controls keep their room and the cover gives way.
            Column(Modifier.fillMaxSize()) {
                TopRow(now, deck, shut)
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), Alignment.Center) { Stage(now, deck, seen, swipe, placed) }
                Controls(now, deck)
                Footer(track, open)
            }
        }
    }
}

@Composable private fun TopRow(now: Now, deck: Deck, shut: () -> Unit) {
    val track = now.track
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Tool(Symbol.Down, "Close the player", tint = Cream, press = shut)
        Box(Modifier.weight(1f), Alignment.Center) {
            when {
                track == null -> Unit
                track.ad -> Box(Modifier.background(Cream, Square).padding(horizontal = 6.dp, vertical = 2.dp)) { Label("Ad", size = 12, color = Plate, weight = FontWeight.Bold) }
                track.mode.isNotBlank() && "audio" in track.controls && "video" in track.controls -> Segments(track.mode == "video") { deck.mode(it) }
                track.episode -> Label(track.artist, size = 15, color = Cream, weight = FontWeight.Bold, lines = 1)
            }
        }
        if (LocalHost.current.casting) Tool(Symbol.Cast, "Play on another device", tint = Cream, press = deck::cast)
        Tool(Symbol.More, "Song options", tint = Cream, enabled = track?.pauseOnly == false, press = deck::menu)
    }
}

@Composable private fun Segments(video: Boolean, pick: (Boolean) -> Unit) {
    var guess by remember(video) { mutableStateOf(video) }
    LaunchedEffect(guess) { if (guess != video) { delay(5_000); guess = video } }
    val at = animateFloatAsState(if (guess) 1f else 0f, Motion.quick(), label = "mode")
    Row(Modifier.border(1.dp, Cream.copy(.3f), Square).clip(Square).selectableGroup().drawBehind {
        drawRect(Cream, topLeft = androidx.compose.ui.geometry.Offset(size.width / 2 * at.value, 0f), size = Size(size.width / 2, size.height))
    }) {
        for (side in listOf(false, true)) {
            val tone by animateColorAsState(if (guess == side) Plate else Cream, Motion.quick(), label = "mode text")
            Box(Modifier.widthIn(min = 76.dp).heightIn(min = 44.dp).selectable(guess == side, role = Role.RadioButton) { if (guess != side) { guess = side; pick(side) } }
                .padding(horizontal = 10.dp), Alignment.Center) { Label(if (side) "Video" else "Song", 13.5f, color = tone, weight = FontWeight.Bold) }
        }
    }
}

@Composable private fun Stage(now: Now, deck: Deck, seen: Boolean, swipe: Modifier, placed: (LayoutCoordinates) -> Unit) {
    val track = now.track
    if (now.failure != null) return key(now.failure) { Unavailable(now.failure, now.stays, seen, deck) }
    val shape = if (now.video && track != null && track.videoWidth > 0 && track.videoHeight > 0)
        (track.videoWidth.toFloat() / track.videoHeight).coerceIn(.6f, 2.4f) else 1f
    // The square is as large as the space allows, never wider than the column.
    Layout({
        Box(swipe.onGloballyPositioned(placed).then(if (now.video) Modifier.clickable(onClickLabel = "Full screen", onClick = deck::full) else Modifier)) {
            if (track == null) Bone(1f, Modifier.fillMaxSize())
        }
        Box { if (now.video) Tool(Symbol.Full, "Full screen", tint = Cream, press = deck::full) }
    }) { parts, limits ->
        val width = minOf(limits.maxWidth.toFloat(), limits.maxHeight * shape).coerceAtLeast(1f)
        val box = parts[0].measure(Constraints.fixed(width.roundToInt(), (width / shape).roundToInt().coerceAtLeast(1)))
        val full = parts[1].measure(Constraints())
        layout(limits.maxWidth, limits.maxHeight) {
            val x = (limits.maxWidth - box.width) / 2
            val y = (limits.maxHeight - box.height) / 2
            box.place(x, y)
            full.place(x + box.width - full.width, (y + box.height).coerceAtMost(limits.maxHeight - full.height))
        }
    }
}

@Composable private fun Unavailable(failure: Failure, stays: Boolean, seen: Boolean, deck: Deck) {
    var left by remember { mutableIntStateOf(5) }
    // Pause wins, from wherever it came. Only the button leaves the song after that.
    val stay = stays || deck.mark == null
    // It counts only while it can be read, and from the start each time.
    LaunchedEffect(stay, seen) {
        left = 5
        if (stay || !seen) return@LaunchedEffect
        val since = deck.mark ?: return@LaunchedEffect
        while (left > 0) { delay(1_000); left-- }
        deck.skip(failure, since)
    }
    Column(Modifier.fillMaxWidth().border(1.dp, Cream.copy(.3f), Square).padding(28.dp)) {
        Mark(Symbol.Warning, Peach, 28)
        Label("This song isn’t available", Modifier.padding(top = 14.dp, bottom = 8.dp), 21, Cream, FontWeight.Bold)
        Label(if (stay) "YouTube Music can’t play it here." else "YouTube Music can’t play it here. Skipping in $left ${if (left == 1) "second" else "seconds"}.", size = 15, color = Haze)
        Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Action("Skip now", tone = Tone.GOLD, height = 44.dp) { deck.skip(failure) }
            if (!stay) TextLink("Stay", tint = Cream) { deck.stay(failure) }
        }
    }
}

@Composable private fun Controls(now: Now, deck: Deck) {
    val track = now.track
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(Triple(track?.id, track?.title, track?.ad), Modifier.weight(1f), transitionSpec = { Motion.still() }, contentAlignment = Alignment.CenterStart, label = "title") { (id, title, ad) ->
                Column {
                    if (id == null || title == null) {
                        Label(if (now.checking) "Checking your account" else "Loading", size = 23, color = Cream, weight = FontWeight.Bold, lines = 1)
                    } else {
                        Label(if (ad == true) track?.promo?.sponsor?.ifBlank { null } ?: "Advertisement" else title.ifBlank { "Loading" },
                            Modifier.basicMarquee(), 23, Cream, FontWeight.Bold, 1)
                        Label(if (ad == true) listOf("Sponsored", track?.promo?.sequence.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ") else track?.artist.orEmpty(),
                            color = Haze, size = 15.5f, lines = 1)
                    }
                }
            }
            if (track != null && !track.pauseOnly && now.rating.isNotEmpty()) Thumbs(track.id, now.rating, deck)
        }
        AnimatedVisibility(track?.buffering == true && !track.pauseOnly, enter = Motion.open, exit = Motion.close) {
            Label("Loading", Modifier.padding(horizontal = 24.dp, vertical = 2.dp), 13, Haze)
        }
        AnimatedVisibility(now.sleepAt > 0 || now.sleepAtEnd, enter = Motion.open, exit = Motion.close) { SleepLine(now.sleepAt, deck::sleep) }
        AnimatedVisibility(now.notice.isNotBlank(), enter = Motion.open, exit = Motion.close) {
            var last by remember { mutableStateOf("") }
            if (now.notice.isNotBlank()) last = now.notice
            Label(last, Modifier.padding(horizontal = 24.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, 14, Peach)
        }
        AnimatedVisibility(now.stall.isNotBlank(), enter = Motion.open, exit = Motion.close) {
            var last by remember { mutableStateOf(now) }
            if (now.stall.isNotBlank()) last = now
            Stalled(last, deck, now.stall.isBlank())
        }
        if (track != null && track.duration > 0 && !track.failed) Timeline(track, Modifier.padding(horizontal = 24.dp), !track.ad) { deck.seek(it) }
        else Spacer(Modifier.height(44.dp))
        if (track?.ad == true) AdRow(track, deck, now.sounds)
        // A failed song leaves by itself in a moment, so Pause has something to stop.
        else Buttons(now, deck, now.failure != null && !now.stays && deck.mark != null)
    }
}

/** Says what the music waits for and leaves the choice to the person. */
@Composable private fun Stalled(now: Now, deck: Deck, gone: Boolean) {
    // The row of a paused ad has its own button for the player.
    val opens = now.track?.ad != true || now.sounds
    val ready = now.startable
    Column(Modifier.departing(gone).fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp)) {
        Label(now.stall, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 15, Cream)
        FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(4.dp)) {
            if (ready) TextLink(now.start, Modifier.offset(x = (-8).dp), Peach) { deck.send("play") }
            if (opens) TextLink("Open player", if (ready) Modifier else Modifier.offset(x = (-8).dp), Peach, action = deck::visit)
            TextLink("Stop", if (ready || opens) Modifier else Modifier.offset(x = (-8).dp), Peach, action = deck::stop)
        }
    }
}

@Composable private fun Thumbs(id: String, rating: String, deck: Deck) {
    for (like in listOf(false, true)) {
        val name = if (like) "liked" else "disliked"
        val on = rating == name
        Tool(if (like) Symbol.Like else Symbol.Dislike, if (on) if (like) "Remove like" else "Remove dislike" else if (like) "Like" else "Dislike",
            tint = if (on) Peach else Cream, filled = on, press = deck::rate)
    }
}

@Composable internal fun SleepLine(at: Long, press: () -> Unit) {
    var left by remember(at) { mutableLongStateOf(((at - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)) }
    LaunchedEffect(at) { if (at > 0) while (true) { left = ((at - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0); delay(1_000) } }
    Row(Modifier.clickable(role = Role.Button, onClickLabel = "Change the sleep timer", onClick = press).heightIn(min = 44.dp).padding(horizontal = 24.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Mark(Symbol.Moon, Peach, 16)
        Label(if (at > 0) "Stops in ${timestamp(left)}" else "Stops after this song", size = 14, color = Peach, weight = FontWeight.Medium)
    }
}

@Composable private fun AdRow(track: Track, deck: Deck, sounds: Boolean) {
    val promo = track.promo
    val can = !promo?.token.isNullOrEmpty()
    FlowRow(Modifier.fillMaxWidth().padding(24.dp, 14.dp, 24.dp, 16.dp).heightIn(min = 72.dp), Arrangement.SpaceBetween, Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        Row(Modifier.border(1.dp, Cream.copy(.45f), Square).clip(Square).clickable(role = Role.Button, onClick = deck::advertiser).heightIn(min = 46.dp).padding(horizontal = 20.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Mark(Symbol.Site, Cream, 18)
            Label("Visit advertiser", size = 15, color = Cream, weight = FontWeight.Bold)
        }
        // An ad can be paused here. Only the site's own player can go on with it.
        if (sounds) Box(Modifier.onGloballyPositioned(LocalPause.current)) { PlayPause(true, Cream, 24) { deck.send("pause") } }
        else Action("Go on in the player", tone = Tone.GOLD, action = deck::visit)
        if (can || !promo?.countdown.isNullOrBlank()) Box(Modifier.clip(Square).background(if (can) Peach else Cream.copy(.85f)).clickable(enabled = can, role = Role.Button) { deck.send("skipAd") }
            .heightIn(min = 46.dp).padding(horizontal = 20.dp), Alignment.Center) {
            val wait = promo.countdown.filter { it.isDigit() }
            Label(if (can) "Skip ad" else if (wait.isEmpty()) "Skip soon" else "Skip in $wait", size = 15, color = if (can) Plate else Plate.copy(.6f), weight = FontWeight.Bold)
        }
    }
}

internal fun on(label: String) = label.lowercase() in setOf("shuffle on", "shuffle: on", "repeat all", "repeat: all", "repeat on") || one(label)
internal fun one(label: String) = label.lowercase() in setOf("repeat one", "repeat: one")

@Composable private fun Buttons(now: Now, deck: Deck, skips: Boolean = false) {
    val track = now.track
    val ready = track != null && !track.pauseOnly
    fun can(action: String) = ready && action in track.controls
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        if (track?.episode == true) {
            Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 44.dp).clip(Square).clickable(enabled = ready, onClickLabel = "Playback speed", onClick = deck::speed), Alignment.Center) {
                Label(rateName(track.speed), size = 15, color = Cream, weight = FontWeight.Bold)
            }
            Tool(Symbol.Rewind, "Back 15 seconds", tint = Cream, enabled = ready) { deck.seek((track.position - 15).coerceAtLeast(0)) }
        } else {
            val mixed = on(track?.shuffleLabel.orEmpty())
            Tool(Symbol.Shuffle, if (ready && track.shuffleLabel.isEmpty()) "Shuffle, state unknown" else if (mixed) "Turn shuffle off" else "Shuffle", tint = if (mixed) Peach else Cream, enabled = can("shuffle")) { deck.send("shuffle") }
            Tool(Symbol.Previous, "Previous", tint = Cream, enabled = can("previous")) { deck.send("previous") }
        }
        Big(now, deck, skips)
        if (track?.episode == true) {
            Tool(Symbol.Forward, "Forward 15 seconds", tint = Cream, enabled = ready) { deck.seek((track.position + 15).coerceAtMost(track.duration)) }
            Tool(Symbol.Moon, "Sleep timer", tint = Cream, enabled = ready, press = deck::sleep)
        } else {
            Tool(Symbol.Next, "Next", tint = Cream, enabled = can("next")) { deck.next() }
            val label = track?.repeatLabel.orEmpty()
            Tool(if (one(label)) Symbol.RepeatOne else Symbol.Repeat, if (ready && label.isEmpty()) "Repeat, state unknown" else if (one(label)) "Repeating this song" else if (on(label)) "Repeating all" else "Repeat",
                tint = if (on(label)) Peach else Cream, enabled = can("repeat")) { deck.send("repeat") }
        }
    }
}

internal fun rateName(speed: Float) = (if (speed % 1f == 0f) speed.toInt().toString() else "%.2f".format(java.util.Locale.ROOT, speed).trimEnd('0')) + "×"

@Composable private fun Big(now: Now, deck: Deck, skips: Boolean) {
    val track = now.track
    val playing = now.sounds || skips
    var guess by remember(playing, track?.id) { mutableStateOf(playing) }
    LaunchedEffect(guess) { if (guess != playing) { delay(3_000); guess = playing } }
    val source = remember { MutableInteractionSource() }
    val usable = track == null || playing || !track.pauseOnly
    Box(Modifier.onGloballyPositioned(LocalPause.current).size(72.dp).graphicsLayer { alpha = if (usable) 1f else .5f }.clip(Square).background(Peach)
        .clickable(source, LocalIndication.current, usable, role = Role.Button) {
            if (track == null) deck.send("pause") else { val go = if (guess) "pause" else "play"; guess = !guess; deck.send(go) }
        }.semantics { contentDescription = if (track == null || guess) "Pause" else "Play" }, Alignment.Center) {
        when {
            track == null -> PlayPauseMark(true, Plate, 32)
            guess && (track.buffering || now.coming) -> Spinner(Plate)
            else -> PlayPauseMark(guess, Plate, 32)
        }
    }
}

@Composable internal fun Spinner(tint: Color, side: Int = 28, modifier: Modifier = Modifier.semantics { contentDescription = "Loading" }, stroke: Float = 2.5f) {
    val turn = rememberInfiniteTransition("wait").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "wait")
    Canvas(modifier.size(side.dp)) {
        drawArc(tint, turn.value, 270f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable private fun Footer(track: Track?, open: (String) -> Unit) {
    val names = tabs.filter { it in track?.tabs.orEmpty() || it in track?.dim.orEmpty() }
    Box(Modifier.fillMaxWidth().height(1.dp).background(NightLine))
    // Large text makes the names wider than the screen. Then the row scrolls, and each name stays whole.
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        val share = maxWidth / names.size.coerceAtLeast(1)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            names.forEach { name ->
                Box(Modifier.widthIn(min = share).heightIn(min = 50.dp).clickable(role = Role.Button) { open(name) }.padding(horizontal = 10.dp), Alignment.Center) {
                    Label(name, size = 14, color = if (name in track?.dim.orEmpty()) Cream.copy(alpha = .5f) else Cream, weight = FontWeight.Bold, lines = 1)
                }
            }
        }
    }
}

@Composable private fun PanelHead(now: Now, deck: Deck, drag: Modifier, back: () -> Unit, pause: (LayoutCoordinates) -> Unit, placed: (LayoutCoordinates) -> Unit) {
    val track = now.track
    val far = animateFloatAsState(track?.takeIf { it.duration > 0 }?.let { it.position.toFloat() / it.duration }?.coerceIn(0f, 1f) ?: 0f, tween(500, easing = LinearEasing), label = "progress")
    Row(drag.fillMaxWidth().background(Night).statusBarsPadding().clickable(onClickLabel = "Back to the player", onClick = back)
        .drawBehind {
            val high = 4.dp.toPx()
            drawRect(NightLine, androidx.compose.ui.geometry.Offset(0f, size.height - high), Size(size.width, high))
            drawRect(Peach, androidx.compose.ui.geometry.Offset(0f, size.height - high), Size(size.width * far.value, high))
        }.padding(start = 12.dp, top = 6.dp, end = 4.dp, bottom = 12.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).onGloballyPositioned(placed))
        Column(Modifier.weight(1f)) {
            Label(track?.title?.ifBlank { "Loading" } ?: "Checking your account", size = 15, color = Cream, weight = FontWeight.Bold, lines = 1)
            if (track != null) Label(track.artist, size = 13, color = Haze, lines = 1)
        }
        if (track != null) {
            Box(Modifier.onGloballyPositioned(pause)) { PlayPause(now.sounds, Cream, 24, !track.pauseOnly || now.sounds) { deck.send(if (now.sounds) "pause" else "play") } }
            if (!track.episode) Tool(Symbol.Next, "Next", tint = Cream, enabled = "next" in track.controls && !track.pauseOnly) { deck.next() }
        }
        Tool(Symbol.Down, "Back to the player", tint = Cream, press = back)
    }
}

@Composable private fun PanelTabs(names: List<String>, selected: String, dim: List<String>, pick: (String) -> Unit) {
    val at = animateFloatAsState(names.indexOf(selected).coerceAtLeast(0).toFloat(), Motion.quick(), label = "tab")
    val mark = accent
    val thin = line
    Row(Modifier.fillMaxWidth().selectableGroup().drawBehind {
        drawRect(thin, androidx.compose.ui.geometry.Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
        if (names.isNotEmpty()) {
            val part = size.width / names.size
            drawRect(mark, androidx.compose.ui.geometry.Offset(part * at.value, size.height - 2.dp.toPx()), Size(part, 2.dp.toPx()))
        }
    }) {
        names.forEach { name ->
            Box(Modifier.weight(1f).heightIn(min = 44.dp).selectable(name == selected, role = Role.Tab) { pick(name) }, Alignment.Center) {
                Snug { Label(name, size = 14, color = if (name == selected) accent else if (name in dim) muted.copy(alpha = .5f) else muted, weight = if (name == selected) FontWeight.Bold else FontWeight.Medium, lines = 1) }
            }
        }
    }
}

/** The film with its controls, turned to fill the screen. The controls rest after a few seconds. */
@Composable internal fun FullVideo(now: Now, deck: Deck, captions: () -> Unit, quality: () -> Unit, close: () -> Unit) {
    val track = now.track ?: return
    var shown by remember { mutableStateOf(true) }
    LaunchedEffect(shown, track.playing) { if (shown && track.playing) { delay(3_500); shown = false } }
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Show the controls") { shown = !shown }) {
        AnimatedVisibility(shown, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.quick())) {
            Column(Modifier.fillMaxSize().departing(!shown || moving).background(Night.copy(.5f)).safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Label(track.title, size = 17, color = Cream, weight = FontWeight.Bold, lines = 1)
                        Label(track.artist, size = 14, color = Haze, lines = 1)
                    }
                    Tool(Symbol.Captions, "Captions", tint = Cream, press = captions)
                    Tool(Symbol.Settings, "Quality", tint = Cream, press = quality)
                }
                Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 440.dp)) { Buttons(now, deck) }
                Row(Modifier.padding(horizontal = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { if (track.duration > 0) Timeline(track, enabled = !track.ad) { deck.seek(it) } }
                    Tool(Symbol.Full, "Leave full screen", tint = Cream, press = close)
                }
            }
        }
    }
}
