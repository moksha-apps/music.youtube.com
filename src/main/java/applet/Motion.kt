package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Every duration, curve and spring in the applet. Compose already scales all of these by the
 *  phone's animator setting, so turning animations off makes each change immediate. */
internal object Motion {
    const val PRESS = 100
    const val SMALL = 180
    const val ENTER = 320
    const val LEAVE = 260
    const val SHEET = 300
    const val SHEET_LEAVE = 200

    val ease = CubicBezierEasing(.2f, 0f, 0f, 1f)
    val away = CubicBezierEasing(.4f, 0f, 1f, 1f)

    fun <T> press(): TweenSpec<T> = tween(PRESS, easing = ease)
    fun <T> quick(): TweenSpec<T> = tween(SMALL, easing = ease)
    fun <T> page(): TweenSpec<T> = tween(ENTER, easing = ease)
    fun <T> leave(): TweenSpec<T> = tween(LEAVE, easing = ease)
    fun <T> sheet(): TweenSpec<T> = tween(SHEET, easing = ease)
    fun <T> sheetLeave(): TweenSpec<T> = tween(SHEET_LEAVE, easing = away)

    /** Follows a released finger without overshooting. */
    fun <T> settle(): SpringSpec<T> = spring(Spring.DampingRatioNoBouncy, 420f)
    /** The one small bounce, for a like or a pin that lands. */
    fun <T> land(): SpringSpec<T> = spring(.55f, 700f)

    /** How far a page travels while it fades. */
    val shift: Dp = 32.dp

    fun push(distance: Int): ContentTransform =
        (slideInHorizontally(page()) { distance } + fadeIn(tween(220, 40, ease))) togetherWith
            (slideOutHorizontally(leave()) { -distance / 3 } + fadeOut(tween(160, easing = ease)))

    fun pop(distance: Int): ContentTransform =
        (slideInHorizontally(page()) { -distance / 3 } + fadeIn(tween(220, 40, ease))) togetherWith
            (slideOutHorizontally(leave()) { distance } + fadeOut(tween(160, easing = away)))

    fun swap(distance: Int): ContentTransform =
        (slideInHorizontally(tween(SMALL + 40, easing = ease)) { distance } + fadeIn(tween(SMALL, 30, ease))) togetherWith
            fadeOut(tween(110, easing = ease))

    fun still(): ContentTransform = fadeIn(quick()) togetherWith fadeOut(quick())

    val open: EnterTransition = expandVertically(quick()) + fadeIn(quick())
    val close: ExitTransition = shrinkVertically(quick()) + fadeOut(tween(120))
}
