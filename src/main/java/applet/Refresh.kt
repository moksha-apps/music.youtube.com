package applet

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Changes with every loss of the account's proof. */
internal val LocalProof = compositionLocalOf { 0 }

/** Pulling past the top draws three bars that grow with the finger. Letting go beyond the mark asks for new picks. */
@Composable internal fun Pull(refresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    val proof = LocalProof.current
    val pulled = remember(proof) { Animatable(0f) }
    // A finger that was already down when the account was lost or another page came pulls nothing. The next touch does.
    val presses = LocalPresses.current
    val touched = remember { arrayOf(presses?.mark()) }
    val mark = with(LocalDensity.current) { 72.dp.toPx() }
    val touch = LocalHapticFeedback.current
    val run by rememberUpdatedState(refresh)
    val nested = remember(mark, proof) {
        object : NestedScrollConnection {
            fun move(delta: Float) {
                val next = (pulled.value + delta * .5f).coerceIn(0f, mark * 1.6f)
                if (pulled.value < mark && next >= mark) touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                scope.launch { pulled.snapTo(next) }
            }
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0 || pulled.value == 0f) return Offset.Zero
                move(available.y * 2)
                return Offset(0f, available.y)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0 || touched[0] != presses?.mark() || source != NestedScrollSource.UserInput) return Offset.Zero
                move(available.y)
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pulled.value == 0f) return Velocity.Zero
                if (pulled.value >= mark && touched[0] == presses?.mark()) run()
                pulled.animateTo(0f, Motion.settle(), available.y.coerceAtMost(0f))
                return available
            }
        }
    }
    Box(modifier.pointerInput(Unit) {
        awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); touched[0] = presses?.mark() }
    }.nestedScroll(nested)) {
        val tint = accent
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = pulled.value * .6f }, content = content)
        Canvas(Modifier.align(Alignment.TopCenter).padding(top = 10.dp).size(24.dp).graphicsLayer {
            alpha = (pulled.value / mark).coerceIn(0f, 1f)
        }) {
            val share = (pulled.value / mark).coerceIn(0f, 1f)
            for (bar in 0..2) {
                val high = size.height * (.25f + .75f * share * (if (bar == 1) 1f else .7f))
                drawRect(tint, Offset(bar * size.width * .38f, (size.height - high) / 2), androidx.compose.ui.geometry.Size(size.width * .2f, high))
            }
        }
    }
}
