package applet

import android.os.Build
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.Window
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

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

/**
 * What stood in front when Back began, or null for the page itself. It counts on release, and then it is meant for that one or for
 * nothing. There is one for all windows, because a Back can begin in one window and end in the next.
 */
internal object Began {
    /** How long a touch that the system took away, or a window that is gone, may still be a Back on its way. */
    private const val LINGER = 3_000L
    private var known = false
    private var keyed = false
    /** What stood in front, not kept from being thrown away. [page] says that it was the page itself. */
    private var front = java.lang.ref.WeakReference<Any>(null)
    private var page = false
    private var side = false
    /** When the beginning stops counting, or 0 while its finger or gesture still goes on. */
    private var until = 0L
    private val stands get() = known && (until == 0L || SystemClock.uptimeMillis() < until)
    fun begin(now: Any?, key: Boolean = false) { known = true; keyed = key; front = java.lang.ref.WeakReference(now); page = now == null; until = 0L }
    fun end() { known = false; front.clear() }
    /** Nobody hears any more how it goes on. It either ends in a Back very soon or never. */
    fun fade() { if (known && !keyed && until == 0L) until = SystemClock.uptimeMillis() + LINGER }
    /** Takes the beginning, if there was one. A Back in one step has none and means what is there. */
    fun fits(now: Any?) = (!stands || if (page) now == null else now != null && front.get() === now).also { end() }
    /** An older Android tells of the gesture only once it is over. What came before is a finger at the side that the system took away. */
    fun touch(event: MotionEvent, now: Any?, view: View) { if (Build.VERSION.SDK_INT < 34) side(event, now, view.width, 48 * view.resources.displayMetrics.density) }
    fun side(event: MotionEvent, now: Any?, width: Int, edge: Float) = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> { side = event.x < edge || event.x > width - edge; begin(now) }
        MotionEvent.ACTION_CANCEL -> if (side) fade() else end()
        MotionEvent.ACTION_UP -> end()
        else -> Unit
    }
    /** The gesture ends in a key of no device. A key of a real one never does, so it always begins something new. */
    fun key(event: KeyEvent, now: Any?) {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && (!stands || keyed || event.deviceId != KeyCharacterMap.VIRTUAL_KEYBOARD)) begin(now, key = true)
    }
}

/** Back in a window over the page. It calls [leave] when [front] is still what stood there as the key went down or the gesture began. */
@Composable internal fun BackOf(front: Any?, leave: () -> Unit) {
    val view = LocalView.current
    val now by rememberUpdatedState(front)
    val go by rememberUpdatedState(leave)
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        val own = window?.callback
        val watch = own?.let { object : Window.Callback by it {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean { Began.touch(event, now, view); return it.dispatchTouchEvent(event) }
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode != KeyEvent.KEYCODE_BACK) return it.dispatchKeyEvent(event)
                Began.key(event, now)
                return try { it.dispatchKeyEvent(event) } finally { if (event.action == KeyEvent.ACTION_UP) Began.end() }
            }
        } }
        if (watch != null) window.callback = watch
        val back = object : OnBackPressedCallback(true) {
            override fun handleOnBackStarted(backEvent: BackEventCompat) = Began.begin(now)
            override fun handleOnBackCancelled() = Began.end()
            override fun handleOnBackPressed() { if (Began.fits(now)) go() }
        }
        view.findViewTreeOnBackPressedDispatcherOwner()?.onBackPressedDispatcher?.addCallback(back)
        onDispose { back.remove(); Began.fade(); if (watch != null && window.callback === watch) window.callback = own }
    }
}
