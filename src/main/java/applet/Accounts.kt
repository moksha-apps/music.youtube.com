package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

/** One sign-in on this phone. Names stay on the site, so each account goes by its number here. */
@Immutable internal data class Account(val handle: String, val slot: Int, val current: Boolean, val waiting: Boolean, val number: Int = slot + 1) {
    val name get() = "Account $number"
    val state get() = when { waiting -> "Not signed in yet"; current -> "In use"; else -> "Signed in on this phone" }
}

/** Why no account is open: nobody knows which one was in use, the list can't be read, or the phone didn't store it. */
internal enum class Hold { CHOOSE, UNREADABLE, UNSAVED }

private const val DAMAGED = "Some account records on this phone are damaged. They stay as they are. The accounts listed here still work, but none can be added, moved or removed, and a switch lasts only until the app closes."

/** Stands in for the whole app until an account is chosen. Nothing was opened or changed before it. */
@Composable internal fun HoldPage(hold: Hold, accounts: List<Account>, open: (Account) -> Unit, add: () -> Unit, retry: () -> Unit, damaged: Boolean = false, info: () -> Unit) =
    Column(Modifier.fillMaxSize().background(paper).statusBarsPadding()) {
        if (hold == Hold.CHOOSE) LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("top") {
                SheetTitle("Choose an account", "The app can’t tell which one was in use. None is open yet.")
            }
            items(accounts, { it.handle }) { account -> AccountRow(account, account.state, { }) { open(account) } }
            item("add") { if (damaged) SheetNote(DAMAGED) else SheetRow("Add another account", Symbol.Plus, press = add) }
        }
        else Blank(if (hold == Hold.UNREADABLE) "Your accounts can’t be read" else "Your accounts could not be saved",
            if (hold == Hold.UNREADABLE) "The app can’t tell which accounts were removed, so it opens none of them. Nothing was changed or erased, and the sign-ins are still stored.\n\nRestart the phone, open the app and try again. If that doesn’t help, keep the app installed and leave its storage alone. An update may be able to read the list."
            else "The phone did not store a change to the list of accounts. Nothing was opened or erased. Free some storage and try again.", Art.Hills) {
            Action("Try again", tone = Tone.MAIN, action = retry)
            if (hold == Hold.UNSAVED) Action("Android settings", action = info)
        }
    }

@Composable private fun AccountRow(account: Account, detail: String, end: @Composable () -> Unit, press: () -> Unit) = Column {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = press).heightIn(min = 60.dp).padding(start = Gutter, end = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).background(fog, CircleShape).border(1.dp, line, CircleShape), Alignment.Center) {
            Label("${account.number}", size = 14, weight = FontWeight.Bold, color = if (account.current) accent else soft)
        }
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Label(account.name, weight = FontWeight.Medium, lines = 1)
            Label(detail, size = 13, color = muted, lines = 2)
        }
        end()
    }
    Divider()
}

/** The quick switcher behind the picture in every top bar. */
@Composable internal fun SwitcherSheet(accounts: List<Account>, signedIn: Boolean, pick: (Account) -> Unit, add: () -> Unit, manage: () -> Unit, channels: () -> Unit, damaged: Boolean = false, settings: () -> Unit) {
    SheetTitle("Accounts")
    accounts.forEach { account ->
        AccountRow(account, account.state, { if (account.current) Box(Modifier.size(44.dp), Alignment.Center) { Mark(Symbol.Check, accent, 20) } }) { pick(account) }
    }
    if (!damaged) SheetRow("Add another account", Symbol.Plus, press = add)
    if (signedIn) SheetRow("Switch channel", Symbol.Switch, value = "Opens page", press = channels)
    SheetRow("Manage accounts", Symbol.People, press = manage)
    SheetRow("Settings", Symbol.Settings, press = settings)
    SheetNote(if (damaged) DAMAGED else "Each account keeps its own sign-in and settings inside the YouTube Music applet.")
}

/** Everything about the accounts on this phone, in the order the switcher lists them. */
@Composable internal fun AccountsPage(accounts: List<Account>, back: () -> Unit, options: (Account) -> Unit, add: () -> Unit, damaged: Boolean = false, reorder: (Account, Int) -> Unit) {
    val list = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    // The order under the finger, saved when the finger lifts.
    var order by remember(accounts) { mutableStateOf(accounts) }
    var held by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val landings = remember { Landings(scope) }
    fun top(handle: String?) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == handle }?.offset
    fun drag(handle: String, delta: Float) {
        if (held != handle) return
        offset += delta
        val rows = list.layoutInfo.visibleItemsInfo
        val mine = rows.firstOrNull { it.key == handle } ?: return
        val middle = (mine.offset + mine.size / 2 + offset).toInt()
        val over = rows.firstOrNull { row -> row.key != handle && order.any { it.handle == row.key } && middle in row.offset..(row.offset + row.size) } ?: return
        val from = order.indexOfFirst { it.handle == handle }
        val to = order.indexOfFirst { it.handle == over.key }
        order = order.toMutableList().apply { add(to, removeAt(from)) }
        offset += mine.offset - over.offset + if (to > from) mine.size - over.size else 0
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    fun drop(handle: String) {
        if (held != handle) return
        val to = order.indexOfFirst { it.handle == handle }
        val account = order.getOrNull(to)
        if (account != null) landings.start(handle, offset)
        held = null
        offset = 0f
        if (account != null && accounts.indexOf(account) != to) reorder(account, to)
    }
    // The gesture was taken away before the finger lifted. That chooses nothing, so every row goes back.
    fun cancel(handle: String) {
        if (held != handle) return
        val from = accounts.indexOfFirst { it.handle == handle }
        val now = top(handle)
        val then = top(order.getOrNull(from)?.handle)
        if (now != null) landings.start(handle, offset + if (then != null) now - then else 0)
        order = accounts
        held = null
        offset = 0f
    }
    // A running gesture keeps its first lambda, so it reaches the current ones through these.
    val move by rememberUpdatedState(::drag)
    val settle by rememberUpdatedState(::drop)
    val undo by rememberUpdatedState(::cancel)
    Column(Modifier.fillMaxSize()) {
        PageBar("Manage accounts", back)
        LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item("top") { Eyebrow("On this phone", Modifier.padding(start = Gutter, top = 18.dp, bottom = 6.dp)) }
            itemsIndexed(order, { _, it -> it.handle }) { index, account ->
                val lifted = held == account.handle
                // A row that is gone, or scrolled away, can't be held any more.
                DisposableEffect(account.handle) { onDispose { undo(account.handle) } }
                val place = if (lifted || account.handle in landings) Modifier.zIndex(1f).graphicsLayer { translationY = if (lifted) offset else landings.left(account.handle) }.background(card) else Modifier.animateItem()
                Box(place.semantics {
                    if (!damaged) customActions = buildList {
                        if (index > 0) add(CustomAccessibilityAction("Move up") { reorder(account, index - 1); true })
                        if (index < order.lastIndex) add(CustomAccessibilityAction("Move down") { reorder(account, index + 1); true })
                    }
                }) {
                    AccountRow(account, account.state, {
                        Row {
                            if (order.size > 1 && !damaged) Box(Modifier.pointerInput(account.handle) {
                                detectDragGestures({
                                    // One row at a time. A second finger waits for the first.
                                    if (held == null) { held = account.handle; offset = landings.take(account.handle); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                }, { settle(account.handle) }, { undo(account.handle) }) { change, by ->
                                    change.consume()
                                    move(account.handle, by.y)
                                }
                            }.size(48.dp).semantics { contentDescription = "Drag to reorder ${account.name}" }, Alignment.Center) { Mark(Symbol.Handle, muted, 20) }
                            Tool(Symbol.More, "Options for ${account.name}", tint = muted) { options(account) }
                        }
                    }) { options(account) }
                }
            }
            if (!damaged) item("add") { SheetRow("Add another account", Symbol.Plus, press = add) }
            item("foot") { SheetNote(if (damaged) DAMAGED else "Each account keeps its own Google sign-in. Removing one here never changes the account itself.") }
        }
    }
}

@Composable internal fun AccountSheet(account: Account, proven: Boolean, use: () -> Unit, google: () -> Unit, damaged: Boolean = false, remove: () -> Unit) {
    SheetTitle(account.name, account.state)
    if (!account.current) SheetRow(if (account.waiting) "Continue signing in" else "Use this account", Symbol.Switch, press = use)
    else if (account.waiting) SheetRow("Finish sign-in", Symbol.Person, value = "Opens page", press = google)
    else SheetRow("Google account and channels", Symbol.Site, value = "Opens page", press = google)
    // Only the account that is signed in right now can be asked about.
    if (damaged) SheetNote("Accounts can’t be removed while some account records on this phone are damaged.")
    else if (account.current && proven) SheetRow("Remove from this phone", Symbol.Trash, danger = true, press = remove)
    else if (account.current) SheetNote("This account can be removed here once it is signed in and checked.")
    else SheetNote("Switch to this account to remove it from this phone.")
}
