package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable internal fun CompactPlayer(art: Artwork, song: Track, expand: () -> Unit, queue: () -> Unit, toggle: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(card)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Now playing", onClick = expand)
                .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                art.Cover(song.image, Modifier.size(46.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Label(song.title.ifBlank { "Now playing" }, weight = FontWeight.Bold, lines = 1)
                    Label(if (song.buffering) "Buffering…" else song.artist, size = 13, color = muted, lines = 1)
                }
            }
            Tool(Symbol.Queue, "Up next", press = queue)
            Tool(if (song.playing) Symbol.Pause else Symbol.Play, press = toggle)
        }
        if (song.duration > 0) Box(Modifier.fillMaxWidth().height(2.dp).background(line)) {
            Box(Modifier.fillMaxWidth((song.position.toFloat()/song.duration).coerceIn(0f,1f)).height(2.dp).background(accent))
        }
    }
}

@Composable internal fun PlayingScreen(art: Artwork, song: Track, notice: String,
    collapse: () -> Unit, queue: () -> Unit, options: () -> Unit,
    openTab: (String) -> Unit, command: (String) -> Unit, seek: (Long) -> Unit) {
    val latestCommand by rememberUpdatedState(command)
    val gestures = Modifier.pointerInput(song.id, song.controls) {
        var travel = Offset.Zero
        val threshold = 64.dp.toPx()
        detectDragGestures(
            onDragStart = { travel = Offset.Zero },
            onDragEnd = {
                when {
                    travel.y > threshold && travel.y > abs(travel.x) -> collapse()
                    abs(travel.x) > threshold && abs(travel.x) > abs(travel.y) && !song.episode -> {
                        val direction = if (travel.x < 0) "next" else "previous"
                        if (direction in song.controls) latestCommand(direction)
                    }
                }
            }
        ) { change, delta ->
            change.consume()
            travel += delta
        }
    }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(
        listOf(Color(0xff28282e), paper, paper))).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Tool(Symbol.Collapse, "Collapse player", press = collapse)
            Box(Modifier.weight(1f), Alignment.Center) {
                if (song.mode.isNotBlank() && "audio" in song.controls && "video" in song.controls) {
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                        for (mode in listOf("audio","video")) Category(mode.replaceFirstChar { it.uppercase() },song.mode == mode, onGradient = true) {
                            if (song.mode != mode) command(mode)
                        }
                    }
                } else Label("Now playing", size = 16, weight = FontWeight.Bold)
            }
            Tool(Symbol.More, "Playback options", press = options)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp))
            art.Cover(song.image, Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f).then(gestures), expanded = true)
            Spacer(Modifier.height(30.dp))
            Label(song.title.ifBlank { "Now playing" }, Modifier.fillMaxWidth().semantics { heading() }, 24, weight = FontWeight.Bold)
            Label(song.artist, Modifier.fillMaxWidth().padding(top = 4.dp), 16, color = muted)
            if (song.buffering || notice.isNotBlank()) Label(notice.ifBlank { "Buffering…" },
                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, color = accent)
            Spacer(Modifier.height(12.dp))
            if (song.episode && song.duration > 0) {
                Label("${timestamp((song.duration - song.position).coerceAtLeast(0))} left · ${song.speed}×", color = muted, size = 13)
            }
            Timeline(song, seek)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                if (song.shuffleLabel.isNotBlank()) ToggleTool(Symbol.Shuffle,song.shuffleLabel) { command("shuffle") }
                else Spacer(Modifier.width(12.dp))
                if (song.episode && song.duration > 0) TimeJump("−15s") { seek((song.position - 15).coerceAtLeast(0)) }
                else if ("rewind" in song.controls) TimeJump("−10s") { command("rewind") }
                else if ("previous" in song.controls) Tool(Symbol.Previous) { command("previous") }
                else TimeJump("−10s") { seek((song.position-10).coerceAtLeast(0)) }
                Tool(if (song.playing) Symbol.Pause else Symbol.Play, large = true) {
                    command(if (song.playing) "pause" else "play")
                }
                if (song.episode && song.duration > 0) TimeJump("+15s") { seek((song.position + 15).coerceAtMost(song.duration)) }
                else if ("forward" in song.controls) TimeJump("+30s") { command("forward") }
                else if ("next" in song.controls) Tool(Symbol.Next) { command("next") }
                else TimeJump("+30s") { seek((song.position+30).coerceAtMost(song.duration)) }
                if (song.repeatLabel.isNotBlank()) ToggleTool(Symbol.Repeat,song.repeatLabel) { command("repeat") }
                else Spacer(Modifier.width(12.dp))
            }
            Spacer(Modifier.height(20.dp))
        }
        Row(Modifier.fillMaxWidth().background(card).horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Category("Up next", action = queue)
            for (tab in song.tabs.filterNot { it == "Up next" }) {
                Category("$tab on site") { openTab(tab) }
            }
        }
    }
}

@Composable private fun TimeJump(label: String, press: () -> Unit) {
    Box(Modifier.size(48.dp).clickable(role=Role.Button,onClick=press),Alignment.Center) {
        Label(label,size=13,weight=FontWeight.Bold)
    }
}

// A command label can describe what a tap would do. Only mark explicit states.
@Composable private fun ToggleTool(icon: Symbol,label: String,press: () -> Unit) {
    val state = label.trim().lowercase()
    val one = state == "repeat one" || state == "repeat: one"
    val active = one || state in setOf("shuffle on", "shuffle: on", "repeat all", "repeat: all", "repeat on")
    Box(contentAlignment = Alignment.BottomCenter) {
        Tool(if (one) Symbol.RepeatOne else icon,label,tint=if (active) accent else muted,press=press)
        if (active) Spacer(Modifier.size(4.dp).background(accent,CircleShape))
    }
}
