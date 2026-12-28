package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Edits an own playlist. Nothing changes on the site before Save. */
@Composable internal fun EditPage(entry: Entry, form: Choice?, lost: Boolean, unsure: Boolean, songs: List<Entry>, visit: () -> Unit, ask: (Question) -> Unit, close: () -> Unit, byHand: () -> Unit,
                                  save: suspend (Choice, String, String, String, List<Entry>) -> Answer, done: (Answer) -> Unit) {
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf<Choice?>(null) }
    if (first?.section.isNullOrEmpty() && form != null) first = form
    val drafts = LocalDrafts.current
    // What was typed before the account had to prove itself again comes back, together with the values it was typed over.
    val draft = remember(first != null) { drafts[entry.route] }
    val start = first?.let { draft?.start ?: it }
    var name by remember(start != null) { mutableStateOf(draft?.name ?: start?.title ?: entry.title) }
    var about by remember(start != null) { mutableStateOf(draft?.about ?: start?.detail.orEmpty()) }
    var audience by remember(start?.section) { mutableStateOf(draft?.audience ?: start?.section.orEmpty()) }
    var out by remember { mutableStateOf(emptyList<Entry>()) }
    var busy by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val changed = start != null && (name.trim() != start.title || about != start.detail || audience != start.section || out.isNotEmpty())
    val typed = start != null && (name != start.title || about != start.detail || audience != start.section)
    LaunchedEffect(start, name, about, audience) { if (start != null && start.section.isNotEmpty()) drafts[entry.route] = if (typed) Draft(start, name, about, audience) else null }
    val close = { drafts[entry.route] = null; close() }
    fun leave() {
        if (busy) return
        if (changed) ask(Question("Discard changes?", "The name, details and removals go back to how they were.", "Discard", "Keep editing", danger = true, answer = close)) else close()
    }
    if (changed || busy) HoldBack(::leave)
    Column(Modifier.fillMaxSize().imePadding()) {
        PageBar("Edit playlist", ::leave, close = true) {
            Action(if (busy) "Saving…" else "Save", Modifier.padding(end = 12.dp), Tone.MAIN, enabled = changed && !busy && !unsure && form != null && audience.isNotEmpty() && name.isNotBlank(), height = 43.dp) {
                val ready = form ?: return@Action
                fun send() {
                    busy = true
                    scope.launch { try { done(save(ready, name.trim(), about, audience, out).also { if (!it.stay) drafts[entry.route] = null }) } finally { busy = false } }
                }
                // Somebody changed the playlist in the meantime. Their words are not written over without asking.
                if (start != null && (ready.title != start.title || ready.detail != start.detail || ready.section != start.section))
                    ask(Question("Replace newer details?", "This playlist changed on YouTube Music after you opened it. It is now called “${ready.title}”.", "Replace", "Keep editing", danger = true, answer = ::send))
                else send()
            }
        }
        if (start == null) {
            if (lost) Note("YouTube Music didn’t open its editor here.", Modifier.padding(Gutter)) { TextLink("Open original page", action = visit) }
            else Loading { repeat(5) { SheetBone(it) } }
            return@Column
        }
        if (start.section.isEmpty() || form != null && form.token.isEmpty()) return@Column Unclear(byHand)
        if (unsure) Note("YouTube Music hasn’t confirmed your changes. Check them there before you save again.", Modifier.padding(Gutter)) { TextLink("Check", action = byHand) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("form") {
                Column {
                    PlaylistFields(name, { name = it }, about, { about = it })
                    Divider(Modifier.padding(top = 4.dp))
                    SheetRow("Who can see it", value = audiences.firstOrNull { it.first == audience }?.second.orEmpty(), trailing = { Mark(Symbol.Right, muted, 18) }) { choosing = true }
                    SheetRow("Work on it together", value = "Opens page", trailing = { Mark(Symbol.Site, muted, 18) }, press = visit)
                    Eyebrow("Songs", Modifier.padding(start = Gutter, top = 18.dp, bottom = 8.dp))
                }
            }
            items(songs.filter { it !in out }, { it.id }) { song ->
                Row(Modifier.animateItem().fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).padding(start = Gutter, top = 7.dp, bottom = 7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Cover(song.image, Modifier.size(50.dp))
                        Column { Label(song.title, weight = androidx.compose.ui.text.font.FontWeight.Medium, lines = 1); Label(song.subtitle, size = 13, color = muted, lines = 1) }
                    }
                    if (song.menu.isNotEmpty()) Tool(Symbol.Trash, "Remove ${song.title}", tint = alarm, enabled = !busy) { out = out + song }
                }
            }
            if (out.isNotEmpty()) item("undo") {
                Note(if (out.size == 1) "1 song leaves when you save." else "${out.size} songs leave when you save.", Modifier.animateItem().padding(Gutter)) { TextLink("Put back") { out = emptyList() } }
            }
            item("order") { Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("To change the order, use the original page.", Modifier.weight(1f), 13, muted)
                TextLink("Open", action = visit)
            } }
        }
    }
    Sheet(if (choosing) true else null, { choosing = false }) {
        SheetTitle("Who can see it")
        Audience(audience, "On your profile and in search") { audience = it; choosing = false }
    }
}
