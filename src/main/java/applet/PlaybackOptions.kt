package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaybackOptions(track: Track, player: Transport, close: () -> Unit, openPlayer: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(paper, RoundedCornerShape(24.dp))
        .verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Playback", Modifier.weight(1f), 22, weight = FontWeight.Bold)
            Action("Close", tone = Tone.PLAIN, action = close)
        }
        Label(track.title, weight = FontWeight.SemiBold, lines = 2)
        Label(if (track.muted) "Player muted" else "Player volume · ${track.volume}%", color = muted)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Action("−10%", enabled = track.volume > 0) {
                player.command("volume", percent = (track.volume - 10).coerceAtLeast(0))
            }
            Action(if (track.muted) "Unmute" else "Mute", tone = Tone.PLAIN) {
                player.command(if (track.muted) "unmute" else "mute")
            }
            Action("+10%", enabled = track.volume < 100) {
                player.command("volume", percent = (track.volume + 10).coerceAtMost(100))
            }
        }
        if (track.duration > 0) {
            Scrubber(track, player)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Action("−10s") { player.command("seek", (track.position - 10).coerceAtLeast(0)) }
                Action(if (track.playing) "Pause" else "Play", tone = Tone.MAIN) {
                    player.command(if (track.playing) "pause" else "play")
                }
                Action("+30s") { player.command("seek", (track.position + 30).coerceAtMost(track.duration)) }
            }
        }
        if (track.shuffleLabel.isNotBlank()) Action(track.shuffleLabel, Modifier.fillMaxWidth()) {
            player.command("shuffle")
        }
        if (track.repeatLabel.isNotBlank()) Action(track.repeatLabel, Modifier.fillMaxWidth()) {
            player.command("repeat")
        }
        if (track.tabs.isNotEmpty()) {
            Label("On the YouTube Music website", size = 14, color = muted)
            track.tabs.forEach { tab ->
                Action("Open $tab on website", Modifier.fillMaxWidth()) {
                    player.command("tab", tab = tab, onAccepted = openPlayer)
                }
            }
        }
        if (player.error.isNotBlank()) Label(player.error, color = accent)
        Action("Website player", Modifier.fillMaxWidth(), tone = Tone.PLAIN, action = openPlayer)
    }
}
