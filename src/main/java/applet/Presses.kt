package applet

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalFocusManager

/**
 * Remembers what a press began on. [now] names what is in front and how often something was withdrawn. A press that began under another
 * answer is nobody's any more: the finger or the key may have meant what stood there before.
 */
@Stable internal class Presses(private val now: () -> Any?) {
    private var began: Any? = null
    private var down = false
    fun mark(): Any? = now()
    fun begin() { began = now(); down = true }
    fun end() { down = false }
    /** Also true for an action of a screen reader, which is one step and has no beginning. */
    val stands get() = !down || began == now()
    /** The same rule for a window of its own, whose fingers are not the ones of this one. [also] ends a press there as well when it changes. */
    fun again(also: () -> Any? = { null }) = Presses { now() to also() }
}

internal val LocalPresses = staticCompositionLocalOf<Presses?> { null }

/**
 * Ends a press that outlived what it began on, for everything inside. It belongs on something that holds the content, never on a layer
 * of its own above it, and it leaves every press alone that still stands.
 */
@Composable internal fun Modifier.guarded(presses: Presses): Modifier {
    val focus = LocalFocusManager.current
    val keys = remember(presses) { HashMap<Long, Any?>() }
    return pointerInput(presses) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.changedToDownIgnoreConsumed() } && event.changes.none { it.previousPressed }) presses.begin()
                if (!presses.stands) event.changes.forEach { it.consume() }
                if (event.changes.none { it.pressed }) presses.end()
            }
        }
    }.onPreviewKeyEvent {
        // Back has its own rule, and it must always be able to leave.
        if (it.key == Key.Back) return@onPreviewKeyEvent false
        when (it.type) {
            KeyEventType.KeyDown -> { keys.getOrPut(it.key.keyCode) { presses.mark() }; false }
            KeyEventType.KeyUp -> (it.key.keyCode in keys && keys.remove(it.key.keyCode) != presses.mark()).also { late -> if (late) focus.clearFocus() }
            else -> false
        }
    }
}
