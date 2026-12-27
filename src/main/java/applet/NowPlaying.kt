package applet

import androidx.compose.foundation.*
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
    collapse: () -> Unit, queue: () -> Unit, options: () -> Unit, website: () -> Unit,
    command: (String) -> Unit, seek: (Long) -> Unit, siteTab: (String) -> Unit) {
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(
        listOf(Color(0xff332635), paper, paper))).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Tool(Symbol.Collapse, "Collapse player", press = collapse)
            Box(Modifier.weight(1f), Alignment.Center) {
                Label("Now playing", size = 16, weight = FontWeight.Bold)
            }
            Tool(Symbol.More, "Playback options", press = options)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(14.dp))
            art.Cover(song.image, Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f))
            Spacer(Modifier.height(26.dp))
            Label(song.title.ifBlank { "Now playing" }, Modifier.fillMaxWidth().semantics { heading() }, 24, weight = FontWeight.Bold)
            Label(song.artist, Modifier.fillMaxWidth().padding(top = 4.dp), 16, color = muted)
            if (song.buffering || notice.isNotBlank()) Label(notice.ifBlank { "Buffering…" },
                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, color = accent)
            Timeline(song, seek)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                if (song.shuffleLabel.isNotBlank()) Tool(Symbol.Shuffle, song.shuffleLabel) { command("shuffle") }
                else Spacer(Modifier.width(12.dp))
                if ("rewind" in song.controls) Action("−10s", tone = Tone.PLAIN) { command("rewind") }
                else if ("previous" in song.controls) Tool(Symbol.Previous) { command("previous") }
                else Spacer(Modifier.size(48.dp))
                Tool(if (song.playing) Symbol.Pause else Symbol.Play, large = true) {
                    command(if (song.playing) "pause" else "play")
                }
                if ("forward" in song.controls) Action("+30s", tone = Tone.PLAIN) { command("forward") }
                else if ("next" in song.controls) Tool(Symbol.Next) { command("next") }
                else Spacer(Modifier.size(48.dp))
                if (song.repeatLabel.isNotBlank()) Tool(Symbol.Repeat, song.repeatLabel) { command("repeat") }
                else Spacer(Modifier.width(12.dp))
            }
            Row(Modifier.padding(vertical = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (mode in listOf("audio", "video").filter { song.mode.isNotBlank() && it in song.controls }) {
                    Action(mode.replaceFirstChar { it.uppercase() }, Modifier.semantics { selected = song.mode == mode },
                        tone = if (song.mode == mode) Tone.MAIN else Tone.SOFT) {
                        if (song.mode != mode) command(mode)
                    }
                }
                Action(if (song.mode == "video") "Watch on website" else "Website player", tone = Tone.PLAIN, action = website)
            }
        }
        Row(Modifier.fillMaxWidth().background(card).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Action("Up next", tone = Tone.PLAIN, action = queue)
            song.tabs.filterNot { it.equals("Up next", true) }.forEach { tab ->
                Action("$tab · site", tone = Tone.PLAIN) { siteTab(tab) }
            }
        }
    }
}
