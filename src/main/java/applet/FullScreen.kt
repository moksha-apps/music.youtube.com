package applet

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.OrientationEventListener
import android.view.Surface

/**
 * Turns the screen for a full picture, and back again afterwards. A phone that lies flat doesn't tell Android which way is up, so the app
 * would stay sideways. It goes back to how it stood before the press and holds that until the phone itself is turned to match.
 */
internal class FullScreen(private val activity: Activity) {
    /** How the screen stood before the press, while the picture is full. */
    private var before: Int? = null
    /** What is held afterwards, until the phone agrees. */
    private var held: Int? = null
    private var ahead = false
    /** Whether the device stands upright by nature, as a phone does and many tablets don't. Read before the press turns anything. */
    private var upright = true
    private val portrait get() = activity.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
    // Made only once a full picture has ended.
    private val sensor = lazy {
        object : OrientationEventListener(activity) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != ORIENTATION_UNKNOWN && agrees(degrees)) free()
            }
        }
    }
    private val turned by sensor
    private fun deaf() { if (sensor.isInitialized()) turned.disable() }

    fun show(on: Boolean, front: Boolean) {
        if (on) {
            if (before != null) return
            // During a hold the screen may still be on its way back, so what is held says how it should stand.
            before = held ?: if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            @Suppress("DEPRECATION") val rotation = activity.windowManager.defaultDisplay.rotation
            if (held == null) upright = portrait == (rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_180)
            held = null
            deaf()
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            val back = before ?: return
            before = null
            if (!front || !turned.canDetectOrientation()) return free()
            held = back
            activity.requestedOrientation = back
            if (ahead) turned.enable()
        }
    }

    /** Listens only while something is held and the app is in front. */
    fun front(on: Boolean) {
        ahead = on
        if (on && held != null) turned.enable() else deaf()
    }

    /** Ends the hold. The phone's own setting for turning counts again. */
    fun free() {
        deaf()
        held = null
        if (before == null) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    /** [degrees] count from the way the device stands by nature. Halfway between two sides nothing is certain. */
    private fun agrees(degrees: Int): Boolean {
        val side = (degrees + 45) / 90
        return kotlin.math.abs(degrees - side * 90) <= 25 && (side % 2 == 0) == (upright == (held == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT))
    }
}
