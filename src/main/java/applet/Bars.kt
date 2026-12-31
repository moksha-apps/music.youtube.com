package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

/** The name of a tab with history, casting and the account beside it. */
@Composable internal fun TopBar(title: String, face: String = "", divider: Boolean = true) {
    val host = LocalHost.current
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = Gutter, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(title, Modifier.weight(1f).semantics { heading() }, 24, weight = FontWeight.Bold, lines = 1, tracking = (-.02).em)
            if (!host.guest) Tool(Symbol.Clock, "History") { host.open("/history") }
            if (host.casting) Tool(Symbol.Cast, "Play on another device") { host.cast() }
            if (host.guest) Action("Sign in", Modifier.padding(horizontal = 8.dp), height = 36.dp) { host.signIn() }
            else Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Switch account") { host.account() }
                .semantics { contentDescription = "Your account" }, Alignment.Center) { Face(face) }
        }
        if (divider) Divider()
    }
}

/** A round account picture, or a quiet person when the site has not supplied one. */
@Composable internal fun Face(image: String, side: Int = 32) =
    if (image.isNotEmpty()) Cover(image, Modifier.size(side.dp), true)
    else Box(Modifier.size(side.dp).background(fog, CircleShape).border(1.dp, line, CircleShape), Alignment.Center) { Mark(Symbol.Person, muted, side * 5 / 8) }

@Composable internal fun PageBar(title: String, back: () -> Unit, divider: Boolean = true, close: Boolean = false, detail: String = "", actions: @Composable RowScope.() -> Unit = {}) {
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Tool(if (close) Symbol.Close else Symbol.Back, if (close) "Close" else "Back", press = back)
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Label(title, Modifier.semantics { heading() }, 18, weight = FontWeight.Bold, lines = 1, tracking = (-.01).em)
                if (detail.isNotEmpty()) Label(detail, size = 13, color = muted, lines = 1)
            }
            actions()
        }
        if (divider) Divider()
    }
}

internal enum class Tab(val title: String, val path: String, val symbol: Symbol) {
    HOME("Home", "/", Symbol.Home), EXPLORE("Explore", "/explore", Symbol.Explore),
    SEARCH("Search", "#search", Symbol.Search), LIBRARY("Library", "/library", Symbol.Library)
}

/** Four tabs. One wine line glides to the chosen one. */
@Composable internal fun Tabs(selected: Tab, press: (Tab) -> Unit) {
    val place = animateFloatAsState(selected.ordinal.toFloat(), spring(Spring.DampingRatioNoBouncy, 700f), label = "tab")
    val mark = accent
    Column(Modifier.fillMaxWidth().background(card)) {
        Divider()
        Row(Modifier.fillMaxWidth().selectableGroup().drawBehind {
            val quarter = size.width / Tab.entries.size
            val x = quarter * if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) place.value else Tab.entries.size - 1 - place.value
            drawRect(mark, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Size(quarter, 2.dp.toPx()))
        }) {
            for (tab in Tab.entries) {
                val on = tab == selected
                val tint = animateColorAsState(if (on) accent else muted, Motion.quick(), label = "tab tint")
                val fill = animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "tab fill")
                Column(Modifier.weight(1f).selectable(on, role = Role.Tab) { press(tab) }.heightIn(min = 56.dp).padding(top = 9.dp, bottom = 7.dp),
                    Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    Mark(tab.symbol, { tint.value }, 23, { fill.value }, .14f)
                    Label(tab.title, 11.5f, { tint.value }, if (on) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

/** The song in the player, resting above the tabs. */
@Composable internal fun MiniPlayer(track: Track?, checking: Boolean, notice: String, casting: Boolean, cover: @Composable (Modifier) -> Unit,
                                    expand: () -> Unit, press: (String) -> Unit, cast: () -> Unit, stop: () -> Unit, modifier: Modifier = Modifier, coming: Boolean = false) {
    val far = animateFloatAsState(track?.let { if (it.duration > 0) it.position.toFloat() / it.duration else 0f }?.coerceIn(0f, 1f) ?: 0f,
        // How far a song got goes with the song, at once.
        if (track == null) snap() else tween(500, easing = LinearEasing), label = "progress")
    val line = Peach
    val rest = NightLine
    Row(modifier.fillMaxWidth().background(Night).clickable(role = Role.Button, onClickLabel = "Open the player", onClick = expand)
        .drawBehind {
            val high = 4.dp.toPx()
            drawRect(rest, size = androidx.compose.ui.geometry.Size(size.width, high))
            drawRect(line, size = androidx.compose.ui.geometry.Size(size.width * far.value, high))
        }.heightIn(min = 64.dp).padding(start = 12.dp, top = 10.dp, end = 4.dp, bottom = 6.dp),
        Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        cover(Modifier.size(44.dp))
        Column(Modifier.weight(1f)) {
            val title = when {
                track == null || checking -> "Checking your account"
                track.ad -> track.promo?.sponsor?.ifBlank { null } ?: "Advertisement"
                track.failed -> "This song isn’t available"
                else -> track.title.ifBlank { "Loading" }
            }
            Label(title, 14.5f, color = Cream, weight = FontWeight.Bold, lines = 1)
            val detail = notice.ifBlank { if (track == null || track.pauseOnly) "" else if (track.buffering) "Loading" else track.artist }
            if (detail.isNotBlank()) Label(detail, 12.5f, color = Haze, lines = 1)
        }
        if (casting) Tool(Symbol.Cast, "Play on another device", tint = Cream, press = cast)
        if (track == null || checking) {
            PlayPause(true, Cream, 22) { press("pause") }
            Tool(Symbol.Close, "Stop", tint = Cream, press = stop)
        }
        // Next and other devices need a player, and there is none before Play.
        else if (track.mode == "resting") PlayPause(false, Cream, 22) { press("play") }
        else {
            // Music that is on its way can be stopped, also while its row has no name or stands still.
            val sounds = track.playing || coming && !track.failed
            PlayPause(sounds, Cream, 22, !track.pauseOnly || sounds) { press(if (sounds) "pause" else "play") }
            if (!track.episode && ALONE) Unit
            else if (!track.episode) Tool(Symbol.Next, "Next", tint = Cream, enabled = "next" in track.controls && !track.pauseOnly) { press("next") }
            else Tool(Symbol.Forward, "Forward 15 seconds", tint = Cream, enabled = !track.pauseOnly) { press("forward") }
        }
    }
}

/** Play and pause trade places with a small turn. */
@Composable internal fun PlayPause(playing: Boolean, tint: androidx.compose.ui.graphics.Color, side: Int, enabled: Boolean = true, press: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = press)
        .semantics { contentDescription = if (playing) "Pause" else "Play" }, Alignment.Center) { PlayPauseMark(playing, tint, side) }
}

@Composable internal fun PlayPauseMark(playing: Boolean, tint: androidx.compose.ui.graphics.Color, side: Int) {
    val turn = animateFloatAsState(if (playing) 1f else 0f, Motion.quick(), label = "play")
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer { alpha = 1f - turn.value; rotationZ = 60f * turn.value; scaleX = 1f - .3f * turn.value; scaleY = scaleX }) { Mark(Symbol.Play, tint, side) }
        Box(Modifier.graphicsLayer { alpha = turn.value; rotationZ = -60f * (1f - turn.value); scaleX = .7f + .3f * turn.value; scaleY = scaleX }) { Mark(Symbol.Pause, tint, side) }
    }
}
