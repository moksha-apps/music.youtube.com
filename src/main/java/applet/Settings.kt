package applet

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.runtime.MokshaSettings

/** Opens one of Android's own screens. False when this phone has none. */
internal fun Activity.system(intent: Intent): Boolean = try { startActivity(intent); true }
    catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }

private fun mark(title: String) = title.lowercase().let {
    when {
        "general" in it -> Symbol.General
        "playback" in it || "restriction" in it -> Symbol.Playback
        "download" in it || "storage" in it -> Symbol.Download
        "privacy" in it || "data" in it -> Symbol.Lock
        "recommend" in it -> Symbol.Spark
        "notif" in it -> Symbol.Bell
        "language" in it || "location" in it -> Symbol.Globe
        "premium" in it || "membership" in it -> Symbol.Crown
        "connected" in it || "device" in it -> Symbol.Phone
        else -> Symbol.Settings
    }
}

@Composable private fun Part(title: String) = Eyebrow(title, Modifier.padding(start = Gutter, top = 20.dp, bottom = 6.dp))

/** The site's own settings first, then what belongs to this phone. */
@Composable internal fun SettingsPage(signedIn: Boolean, account: Account?, count: Int, rows: List<Choice>?, lost: Boolean, back: () -> Unit,
                                      section: (Choice) -> Unit, switch: () -> Unit, visit: () -> Unit, open: (Local) -> Unit) = Column(Modifier.fillMaxSize()) {
    PageBar("Settings", back)
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (account != null) item("account") { SheetRow(account.name, Symbol.Person, account.state, trailing = { Mark(Symbol.Switch, muted, 20) }, press = switch) }
        if (signedIn) {
            val tabs = rows.orEmpty().filter { it.kind == "tab" }
            if (tabs.isEmpty() && !lost) items(5, { "bone:$it" }) { SheetBone(it) }
            else if (tabs.isEmpty()) item("lost") {
                Note("YouTube Music didn’t open its settings here.", Modifier.padding(Gutter)) { TextLink("Open original page", action = visit) }
            } else items(tabs, { "tab:${it.title}" }) { SheetRow(it.title, mark(it.title), trailing = { Mark(Symbol.Right, muted, 18) }) { section(it) } }
        }
        if (signedIn) {
            item("site") { Part("On YouTube Music") }
            item("channel") { SheetRow("Channel", Symbol.Person, value = "Opens page", trailing = { Mark(Symbol.Site, muted, 18) }, press = visit) }
            item("premium") { SheetRow("Music Premium", Symbol.Crown, value = "Opens page", trailing = { Mark(Symbol.Site, muted, 18) }, press = visit) }
        }
        item("phone") { Part("This phone") }
        item("accounts") { SheetRow("Manage accounts", Symbol.People, value = "$count", trailing = { Mark(Symbol.Right, muted, 18) }) { open(Local.Accounts) } }
        item("look") { SheetRow("Appearance", Symbol.Moon, trailing = { Mark(Symbol.Right, muted, 18) }) { open(Local.Appearance) } }
        item("clock") { SheetRow("Alarm and timers", Symbol.Clock, trailing = { Mark(Symbol.Right, muted, 18) }) { open(Local.Clock) } }
        item("help") { SheetRow("Help", Symbol.Help, trailing = { Mark(Symbol.Right, muted, 18) }) { open(Local.Help) } }
        item("about") { SheetRow("About", Symbol.Info, trailing = { Mark(Symbol.Right, muted, 18) }) { open(Local.About) } }
    }
}

/** One group of the site's settings. Every line presses the site's own control and follows what it then shows. */
@Composable internal fun SectionPage(title: String, rows: List<Choice>?, lost: Boolean, busy: Boolean, back: () -> Unit, press: (Choice) -> Unit, visit: () -> Unit, open: (Choice) -> Boolean = { false }) {
    val here = rows.orEmpty().any { it.kind == "tab" && it.on && it.title == title }
    val lines = if (here) rows.orEmpty().filter { it.kind == "setting" || it.kind == "option" } else emptyList()
    // A switch moves under the finger and goes back when the site keeps its old state.
    var asked by remember { mutableStateOf<Choice?>(null) }
    LaunchedEffect(asked) { if (asked != null) { kotlinx.coroutines.delay(4_000); asked = null } }
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(lines.isEmpty()) { slow = false; if (lines.isEmpty()) { kotlinx.coroutines.delay(4_000); slow = true } }
    Column(Modifier.fillMaxSize()) {
        PageBar(title, back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (lines.isEmpty() && (slow || lost)) item("none") {
                Note("This part of the settings opens on the original page.", Modifier.padding(Gutter)) { TextLink("Open original page", action = visit) }
            } else if (lines.isEmpty()) items(5, { "bone:$it" }) { SheetBone(it) }
            lines.forEachIndexed { index, row ->
                if (row.section.isNotEmpty() && row.section != title && lines.getOrNull(index - 1)?.section != row.section) item("part:${row.section}:$index") { Part(row.section) }
                item("${row.kind}:${row.title}:$index") {
                    if (row.kind == "option") SheetRow(row.title, value = row.detail, enabled = !busy, trailing = { Mark(Symbol.Right, muted, 18) }) { press(row) }
                    // The site did not say whether this one is on. Its own page can.
                    else if (!row.known) SheetRow(row.title, value = "Opens page", trailing = { Mark(Symbol.Site, muted, 18) }, press = visit)
                    // Its last press has no answer. Pressing it offers a look on the site.
                    else if (open(row)) SheetRow(row.title, value = "Not confirmed", trailing = { Mark(Symbol.Info, muted, 18) }) { press(row) }
                    else SwitchRow(row.title, asked?.takeIf { it.title == row.title }?.on ?: row.on, row.detail, enabled = !busy) { if (it != row.on) { asked = row.copy(on = it); press(row) } }
                }
            }
            item("more") { SheetRow("All settings", Symbol.Site, value = "Opens page", divider = false, press = visit) }
        }
    }
}

@Composable private fun Simple(title: String, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize()) {
    PageBar(title, back)
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) { item { Column(content = content) } }
}

@Composable internal fun AppearancePage(classic: Boolean, back: () -> Unit, pick: (Boolean) -> Unit) = Simple("Appearance", back) {
    ChoiceRow("Moksha", !classic, "Warm paper and ink") { pick(false) }
    ChoiceRow("Classic dark", classic, "Dark, like YouTube Music") { pick(true) }
}

@Composable internal fun ClockPage(activity: Activity, sleep: String, back: () -> Unit, timer: () -> Unit, failed: () -> Unit) = Simple("Alarm and timers", back) {
    fun go(intent: Intent) { if (!activity.system(intent)) failed() }
    Part("While music plays")
    SheetRow("Sleep timer", Symbol.Moon, value = sleep, enabled = sleep.isNotEmpty(), press = timer)
    if (sleep.isEmpty()) SheetNote("Start a song to set the sleep timer.")
    Part("In Android")
    SheetRow("Alarms", Symbol.Bell, value = "Opens Android") { go(Intent(AlarmClock.ACTION_SHOW_ALARMS)) }
    SheetRow("Timers", Symbol.Clock, value = "Opens Android") { go(Intent(AlarmClock.ACTION_SHOW_TIMERS)) }
    SheetRow("Sound and output", Symbol.Speaker, value = "Opens Android") { go(Intent(Settings.ACTION_SOUND_SETTINGS)) }
}

@Composable internal fun HelpPage(activity: Activity, back: () -> Unit, visit: () -> Unit, reconnect: () -> Unit, failed: () -> Unit) = Simple("Help", back) {
    fun go(intent: Intent) { if (!activity.system(intent)) failed() }
    Part("Something isn’t right")
    SheetRow("Reload and check sign-in", Symbol.Refresh, press = reconnect)
    SheetRow("Open original page", Symbol.Site, press = visit)
    Part("This phone")
    SheetRow("Notifications", Symbol.Bell, value = "Opens Android") {
        go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
    }
    SheetRow("App information and storage", Symbol.Phone, value = "Opens Android") {
        go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
    }
    SheetRow("Moksha Settings", Symbol.Settings) { MokshaSettings.show(activity) }
    SheetNote("When you report a problem, say which screen you were on and what you pressed. Leave out account details and listening history.")
}

@Composable internal fun AboutPage(activity: Activity, back: () -> Unit, said: (String) -> Unit) {
    val version = remember(activity) { activity.packageManager.getPackageInfo(activity.packageName, 0).versionName?.takeIf { it.isNotBlank() } }
    fun page(address: String) { if (!activity.system(Intent(Intent.ACTION_VIEW, Uri.parse(address)))) said("No browser is available on this phone.") }
    Simple("About", back) {
        Column(Modifier.padding(Gutter, 20.dp)) {
            Illustration(Art.Orbit, Modifier.size(72.dp))
            Label("YouTube Music for Moksha", Modifier.padding(top = 14.dp), 19, weight = androidx.compose.ui.text.font.FontWeight.Bold)
            Label(version?.let { "Version $it" } ?: "Development build", size = 13, color = muted, mono = true)
            Label("An independent applet that shows music.youtube.com in a native way. It isn’t made by Google.", Modifier.padding(top = 10.dp), 14, soft)
        }
        Divider()
        SheetRow("YouTube terms", Symbol.Note, value = "Opens browser") { page("https://www.youtube.com/t/terms") }
        SheetRow("Privacy policy", Symbol.Lock, value = "Opens browser") { page("https://policies.google.com/privacy") }
        SheetRow("Open source licences", Symbol.Code, value = "In Moksha Settings") { MokshaSettings.show(activity) }
        SheetRow("Copy details for support", Symbol.Copy) {
            activity.copy("YouTube Music for Moksha\n${version ?: "Development build"}\nAndroid ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}")
            said("Copied. It holds only versions and the phone model.")
        }
    }
}
