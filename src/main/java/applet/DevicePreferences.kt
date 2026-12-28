package applet

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.provider.AlarmClock
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.runtime.MokshaSettings

@Composable
internal fun DevicePreferences(activity: Activity) {
    var unavailable by remember { mutableStateOf(false) }
    fun open(intent: Intent) {
        unavailable = false
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            unavailable = true
        } catch (_: SecurityException) {
            unavailable = true
        }
    }
    Group("On this device") {
        Action("Alarms", Modifier.fillMaxWidth(), Tone.PLAIN) { open(Intent(AlarmClock.ACTION_SHOW_ALARMS)) }
        Action("Timers", Modifier.fillMaxWidth(), Tone.PLAIN) { open(Intent(AlarmClock.ACTION_SHOW_TIMERS)) }
        Action("Android notifications", Modifier.fillMaxWidth(), Tone.PLAIN) {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
        }
        Action("Sound and output", Modifier.fillMaxWidth(), Tone.PLAIN) { open(Intent(Settings.ACTION_SOUND_SETTINGS)) }
        Action("App information and storage", Modifier.fillMaxWidth(), Tone.PLAIN) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
        }
        if (unavailable) Label("These settings are unavailable on this device.", Modifier.padding(16.dp), color = accent)
    }
    var about by remember { mutableStateOf(false) }
    Action(if (about) "Hide details" else "About and help", Modifier.fillMaxWidth()) { about = !about }
    if (about) {
        val version = remember(activity) {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName?.takeIf { it.isNotBlank() }
        }
        Label("Independent YouTube Music applet. This app is not affiliated with Google or YouTube.")
        Label(version?.let { "Version $it" } ?: "Development build", color = muted)
        Label("Find the Zen Maru Gothic and IBM Plex Mono notices under Licenses.", color = muted)
        Action("Open Moksha Settings", Modifier.fillMaxWidth()) { MokshaSettings.show(activity) }
        Label("For account help, terms and privacy, open Help or Settings in the website profile menu. For applet problems, report the screen and the action that failed. Leave out account details and listening history.")
    }
}
