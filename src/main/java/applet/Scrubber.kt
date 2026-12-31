package applet

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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

/** The song's position. The thumb follows the finger and the site is asked once, on release. */
@Composable internal fun Timeline(track: Track, modifier: Modifier = Modifier, enabled: Boolean = true, commit: (Long) -> Unit) {
    val length = track.duration
    if (length <= 0) return
    var held by remember(track.id, length) { mutableStateOf<Float?>(null) }
    // After a seek the thumb waits where it was left until the site reports from there.
    var asked by remember(track.id, length) { mutableStateOf<Long?>(null) }
    LaunchedEffect(asked) { if (asked != null) { kotlinx.coroutines.delay(2_500); asked = null } }
    if (asked != null && kotlin.math.abs(track.position - asked!!) <= 2) SideEffect { asked = null }
    val position = (held?.let { (it * length).roundToLong() } ?: asked ?: track.position).coerceIn(0, length)
    val still = held != null || asked != null
    val far = animateFloatAsState(held ?: (position.toFloat() / length), if (still) snap() else tween(500, easing = LinearEasing), label = "position")
    val grip = animateFloatAsState(if (held != null) 1.35f else 1f, Motion.press(), label = "grip")
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    fun seek(part: Float) {
        val second = (part.coerceIn(0f, 1f) * length).roundToLong()
        asked = second
        held = null
        commit(second)
    }
    Column(modifier.fillMaxWidth()) {
        val touch = if (!enabled) Modifier else Modifier
            .pointerInput(track.id, length) { detectTapGestures { seek(it.x / size.width.coerceAtLeast(1)) } }
            .pointerInput(track.id, length) {
                detectHorizontalDragGestures(onDragStart = { held = (it.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) }, onDragCancel = { held = null }, onDragEnd = {
                    held?.let { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); seek(it) }
                }) { change, _ -> change.consume(); held = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) }
            }
        Canvas(Modifier.fillMaxWidth().height(30.dp).semantics {
            contentDescription = "Playback position"
            stateDescription = timestamp(position) + " of " + timestamp(length)
            progressBarRangeInfo = ProgressBarRangeInfo(position.toFloat(), 0f..length.toFloat())
            if (enabled) setProgress { seek(it / length); true }
        }.then(touch)) {
            val high = 4.dp.toPx()
            val top = (size.height - high) / 2
            val round = CornerRadius(2.dp.toPx())
            drawRoundRect(Cream.copy(alpha = .25f), Offset(0f, top), Size(size.width, high), round)
            drawRoundRect(Peach, Offset(0f, top), Size(size.width * far.value, high), round)
            val thumb = Size(12.dp.toPx() * grip.value, 14.dp.toPx() * grip.value)
            drawRoundRect(Cream, Offset(size.width * far.value - thumb.width / 2, (size.height - thumb.height) / 2), thumb, round)
        }
        Row(Modifier.fillMaxWidth().padding(top = 1.dp), Arrangement.SpaceBetween) {
            Label(timestamp(position), size = 11, color = if (held != null) Cream else Haze, mono = true)
            Label(timestamp(length), size = 11, color = Haze, mono = true)
        }
    }
}
