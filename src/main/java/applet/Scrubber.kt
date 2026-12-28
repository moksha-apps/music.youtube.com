package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.roundToLong

internal fun timestamp(seconds: Long): String {
    val minutes = seconds / 60
    val hours = if (minutes >= 60) "${minutes / 60}:" else ""
    val mm = if (minutes >= 60) (minutes % 60).toString().padStart(2, '0') else minutes.toString()
    return hours + mm + ":" + (seconds % 60).toString().padStart(2, '0')
}

@Composable fun Scrubber(track: Track, player: Transport) {
    Timeline(track) { second -> if (player.track?.id == track.id) player.command("seek", second) }
}

@Composable internal fun Timeline(track: Track, commit: (Long) -> Unit) {
    val length = track.duration
    if (length <= 0 || track.ad) return
    var preview by remember(track.id, length) { mutableStateOf<Long?>(null) }
    val position = (preview ?: track.position).coerceIn(0, length)
    val fraction = position.toFloat() / length
    fun seek(second: Long) {
        commit(second.coerceIn(0, length))
        preview = null
    }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(48.dp)
            .semantics {
                contentDescription = "Playback position"
                stateDescription = timestamp(position) + " of " + timestamp(length)
                progressBarRangeInfo = ProgressBarRangeInfo(position.toFloat(), 0f..length.toFloat())
                setProgress { seek(it.roundToLong()); true }
            }
            .pointerInput(track.id, length) {
                detectTapGestures { seek((length * it.x / size.width.coerceAtLeast(1)).roundToLong()) }
            }
            .pointerInput(track.id, length) {
                detectHorizontalDragGestures(
                    onDragCancel = { preview = null },
                    onDragEnd = { preview?.let { seek(it) } }
                ) { change, _ ->
                    change.consume()
                    preview = (length * change.position.x / size.width.coerceAtLeast(1)).roundToLong()
                }
            }, contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(4.dp).background(line, CircleShape))
            Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(accent, CircleShape))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (fraction > 0f) Spacer(Modifier.weight(fraction))
                Box(Modifier.size(12.dp).background(accent, CircleShape))
                if (fraction < 1f) Spacer(Modifier.weight(1f - fraction))
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
            Label(timestamp(position), size = 13, color = muted, mono = true)
            Label(timestamp(length), size = 13, color = muted, mono = true)
        }
    }
}
