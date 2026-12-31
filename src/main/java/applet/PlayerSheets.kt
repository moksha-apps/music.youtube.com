package applet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** Sheets that belong to the song in the player. */
internal enum class PlayerSheet { SLEEP, SPEED, STATS }

private val rests = listOf(0 to "Off", 5 to "5 minutes", 15 to "15 minutes", 30 to "30 minutes", 45 to "45 minutes", 60 to "1 hour")

@Composable internal fun SleepSheet(picked: Int, end: Boolean, pick: (Int) -> Unit) {
    SheetTitle("Sleep timer")
    rests.forEach { (minutes, name) -> ChoiceRow(name, !end && picked == minutes) { pick(minutes) } }
    ChoiceRow("End of this song", end) { pick(-1) }
    SheetNote("The end is approximate. The music stops a moment early, and now and then the start of the next song can be heard.")
}

internal val speeds = listOf(.5f, .75f, .8f, 1f, 1.2f, 1.25f, 1.5f, 1.75f, 2f)

@Composable internal fun SpeedSheet(speed: Float, pick: (Float) -> Unit) {
    SheetTitle("Playback speed")
    // Letting go picks the nearest speed the site accepts.
    var held by remember { mutableStateOf<Float?>(null) }
    fun near(part: Float) = speeds.minBy { kotlin.math.abs(it - (.5f + 1.5f * part.coerceIn(0f, 1f))) }
    val now = held?.let(::near) ?: speed
    Row(Modifier.fillMaxWidth().padding(Gutter, 14.dp, Gutter, 0.dp), Arrangement.SpaceBetween) {
        Label("Speed")
        Label(rateName(now), color = muted, size = 14)
    }
    val front = accent
    val back = fog
    Canvas(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = Gutter).semantics {
        contentDescription = "Playback speed"
        progressBarRangeInfo = ProgressBarRangeInfo(now, .5f..2f)
        setProgress { pick(near((it - .5f) / 1.5f)); true }
    }.pointerInput(Unit) { detectTapGestures { pick(near(it.x / size.width)) } }
        .pointerInput(Unit) {
            detectHorizontalDragGestures({ held = it.x / size.width }, { held?.let { pick(near(it)) }; held = null }, { held = null }) { change, _ -> change.consume(); held = (change.position.x / size.width).coerceIn(0f, 1f) }
        }) {
        val part = held ?: ((speed - .5f) / 1.5f).coerceIn(0f, 1f)
        val high = 4.dp.toPx()
        val round = CornerRadius(high / 2)
        drawRoundRect(back, Offset(0f, center.y - high / 2), Size(size.width, high), round)
        drawRoundRect(front, Offset(0f, center.y - high / 2), Size(size.width * part, high), round)
        drawRoundRect(front, Offset(size.width * part - 6.dp.toPx(), center.y - 7.dp.toPx()), Size(12.dp.toPx(), 14.dp.toPx()), round)
    }
    Divider()
    ChipRow(Modifier.padding(vertical = 10.dp)) { items(listOf(.8f, 1f, 1.2f, 1.5f, 2f)) { value -> Chip(rateName(value), value == speed) { pick(value) } } }
    SheetAction("Back to normal", speed != 1f, Tone.OUTLINE) { pick(1f) }
}

/** What this phone can say about playback. The site does not tell applets its codec or loudness. */
@Composable internal fun StatsSheet(track: Track, ahead: Int, copy: (String) -> Unit) {
    val rows = buildList {
        add("Buffer" to "$ahead s")
        add("State" to if (track.buffering) "loading" else if (track.playing) "playing" else "paused")
        if (track.videoWidth > 0) add("Picture" to "${track.videoWidth} × ${track.videoHeight}")
        add("Speed" to rateName(track.speed))
        add("Volume" to if (track.muted) "muted" else "${track.volume}%")
        add("Position" to "${timestamp(track.position)} / ${timestamp(track.duration)}")
        add("Song" to track.id)
    }
    SheetTitle("Stats")
    rows.forEach { (name, value) ->
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = Gutter), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Label(name, Modifier.weight(1f))
            Label(value, size = 13, color = muted, mono = true)
        }
        Divider()
    }
    Box(Modifier.padding(Gutter)) { Action("Copy", Modifier.fillMaxWidth(), icon = Symbol.Copy) { copy(rows.joinToString("\n") { "${it.first}: ${it.second}" }) } }
}
