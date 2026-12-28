package applet

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaybackOptions(track: Track, player: Transport, close: () -> Unit, openPlayer: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(paper, RoundedCornerShape(SheetCorner))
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
        if (track.duration == 0L) Action("Pause", Modifier.fillMaxWidth(), Tone.MAIN) { player.command("pause") }
        if (track.duration > 0) {
            Scrubber(track, player)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Action("−15s") { player.command("seek", (track.position - 15).coerceAtLeast(0)) }
                Action(if (track.playing) "Pause" else "Play", tone = Tone.MAIN) {
                    player.command(if (track.playing) "pause" else "play")
                }
                Action("+15s") { player.command("seek", (track.position + 15).coerceAtMost(track.duration)) }
            }
        }
        if (track.episode) {
            Heading("Playback speed · ${track.speed}×")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (rate in listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f)) {
                    Category("$rate×", rate == track.speed) {
                        if (rate != track.speed) player.command("speed", rate = rate)
                    }
                }
            }
        }
        var timerChoices by remember { mutableStateOf(false) }
        val minutes = player.sleepMinutes
        Action("Sleep timer · " + if (minutes > 0) "$minutes min left" else "Off", Modifier.fillMaxWidth()) {
            timerChoices = !timerChoices
        }
        if (timerChoices) {
            Label("Pauses this listening session. Stopping playback or opening the website cancels the timer.", color = muted, size = 13)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (duration in listOf(0, 5, 15, 30, 45, 60)) {
                    Action(if (duration == 0) "Off" else "$duration min", tone = Tone.PLAIN) {
                        player.setSleepTimer(duration)
                        timerChoices = false
                    }
                }
            }
        }
        var details by remember(track.id) { mutableStateOf(false) }
        Action(if (details) "Hide playback details" else "Playback details", Modifier.fillMaxWidth()) { details = !details }
        if (details) {
            Label(when {
                track.buffering -> "Buffering"
                track.playing -> "Playing"
                else -> "Paused"
            }, weight = FontWeight.Bold)
            if (track.duration > 0) Label("${timestamp(track.position)} of ${timestamp(track.duration)} · ${track.speed}×", mono = true)
            if (track.mode.isNotBlank()) Label("Mode · ${track.mode}")
            if (track.videoWidth > 0 && track.videoHeight > 0) Label("Video · ${track.videoWidth} × ${track.videoHeight}")
        }
        if (track.shuffleLabel.isNotBlank()) Action(track.shuffleLabel, Modifier.fillMaxWidth()) {
            player.command("shuffle")
        }
        if (track.repeatLabel.isNotBlank()) Action(track.repeatLabel, Modifier.fillMaxWidth()) {
            player.command("repeat")
        }
        track.shareLink()?.let { link ->
            key(track.id) { SharePlayingItem(track.id, link, player) }
        }
        val feedback = when (player.rating) {
            "liked" -> "Liked"
            "disliked" -> "Disliked"
            "none" -> "No rating"
            else -> null
        }
        if (feedback != null) {
            Label("$feedback on YouTube Music", weight = FontWeight.SemiBold)
            Label("Changing your rating can also affect YouTube.", color = muted, size = 13)
            Action("Rate on website", Modifier.fillMaxWidth(), action = openPlayer)
        }
        if (track.videoMenu.isNotBlank()) Action("Quality and captions on website", Modifier.fillMaxWidth()) {
            player.command("videoMenu", menu = track.videoMenu, onAccepted = openPlayer)
        }
        if (track.songMenu.isNotBlank()) Action("Item menu on website", Modifier.fillMaxWidth()) {
            player.command("songMenu", menu = track.songMenu, onAccepted = openPlayer)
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

@Composable
private fun SharePlayingItem(id: String, link: String, player: Transport) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val view = LocalView.current
    var checking by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    Action("Share current item…", Modifier.fillMaxWidth(), enabled = !checking) {
        if (checking) return@Action
        checking = true
        notice = ""
        scope.launch {
            try {
                val verified = player.canShare(id)
                ensureActive()
                if (!verified || !view.hasWindowFocus()) {
                    notice = "Could not verify this item. Check the player."
                    return@launch
                }
                val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                context.startActivity(Intent.createChooser(intent, "Share music link"))
            } catch (_: ActivityNotFoundException) {
                notice = "No sharing app available."
            } catch (_: SecurityException) {
                notice = "Sharing is blocked on this device."
            } finally {
                checking = false
            }
        }
    }
    if (notice.isNotBlank()) Label(notice, color = muted, size = 13)
}
