package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.contracts.*
import computer.nirvana.moksha.sdk.*
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

@Composable
fun UpNext(artwork: Artwork, session: Session, id: String, player: Transport, close: () -> Unit, openPlayer: () -> Unit) {
    var requested by remember(session, id) { mutableIntStateOf(player.queuePlan?.page ?: -1) }
    var fresh by remember(session, id, requested) { mutableStateOf(false) }
    var empty by remember(session, id, requested) { mutableStateOf(false) }
    var summary by remember(session, id, requested) { mutableStateOf<JSONObject?>(null) }
    var rows by remember(session, id, requested) { mutableStateOf<List<JSONObject>>(emptyList()) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val list = remember(session, id, requested) { LazyListState() }
    val scope = rememberCoroutineScope()
    var term by remember(session, id) { mutableStateOf("") }
    val shown = remember(rows, term) {
        val needle = term.trim()
        if (needle.isEmpty()) rows else rows.filter { row ->
            row.optString("title").contains(needle, ignoreCase = true) ||
                row.optString("artist").contains(needle, ignoreCase = true)
        }
    }
    val first = rows.firstOrNull()
    val revision = first?.optString("revision").orEmpty()
    val selectedIndex = first?.optInt("current", -1) ?: -1
    val plan = player.queuePlan
    val ready = fresh && selectedIndex != -2 && player.queueRequest == null
    LaunchedEffect(fresh, revision, selectedIndex, empty) {
        if (fresh && (revision.isNotEmpty() || empty)) player.checkQueue(revision, selectedIndex)
    }
    val current = rows.indices.singleOrNull { rows[it].optBoolean("selected") }
    var initialScroll by remember(session, id, requested) { mutableStateOf(true) }
    LaunchedEffect(id, requested, current, term) {
        if (initialScroll && current != null && term.isBlank()) {
            list.scrollToItem(current)
            initialScroll = false
        }
    }
    LaunchedEffect(session, id, requested) {
        val query = Query("player", "queue", emptyMap(), "account", emptyList(), "private")
        try {
            session.observeObjects(query, Bounds(0, 25)).use { subscription ->
                subscription.states.collect { state ->
                    val page = if (state is FeedState.Rows && !state.cached)
                        state.items.map { it.value }.filter { it.optString("id") == id && it.optInt("requested", -2) == requested }
                    else emptyList()
                    summary = page.firstOrNull()?.optJSONObject("summary")
                    empty = page.singleOrNull()?.optBoolean("empty") == true
                    rows = if (empty) emptyList() else page
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { rows = emptyList(); summary = null; empty = false }
    }
    LaunchedEffect(session, id) {
        val current = player.track
        if (current?.id == id && "Up next" in current.tabs) player.command("tab", tab = "Up next")
    }
    // Only inspect queue rows while this item’s sheet is visible.
    LaunchedEffect(session, id, requested) {
        val args = JSONObject().put("action", "refreshQueue").put("id", id).put("page", requested)
        while (true) {
            try {
                // The private feed owns row retirement. An unchanged queue need not
                // publish again after an unavailable control becomes usable.
                fresh = session.control("player", "transport", args, Arguments) { it == "true" }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { fresh = false }
            kotlinx.coroutines.delay(1500)
        }
    }
    Column(Modifier.fillMaxWidth().fillMaxHeight(.76f).background(paper, RoundedCornerShape(SheetCorner)).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Label("Up next", Modifier.weight(1f), 22, weight = FontWeight.Bold)
            Action("Close", tone = Tone.PLAIN, action = close)
        }
        player.track?.takeIf { it.id == id && !it.pauseOnly }?.let { song ->
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                artwork.Cover(song.image, Modifier.size(42.dp))
                Column(Modifier.weight(1f).padding(start=12.dp)) {
                    Label("Now playing",color=accent,size=12)
                    Label(song.title,weight=FontWeight.Bold,lines=1)
                }
                Tool(if (song.playing) Symbol.Pause else Symbol.Play) {
                    player.command(if (song.playing) "pause" else "play")
                }
            }
        }
        if (player.queueNotice.isNotBlank()) Label(player.queueNotice,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, size = 13, color = accent)
        if (plan != null) {
            if (fresh && plan.revision == revision) {
                PlanEditor(plan, rows, player, selectedIndex, ready)
            } else {
                var waiting by remember { mutableStateOf(true) }
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(4500)
                    waiting = false
                }
                Label(if (waiting) "Checking your plan against the queue…" else "Could not confirm the queue. Open the player or end the plan.",
                    Modifier.weight(1f), color = muted)
                if (!waiting) Action("Website player", Modifier.fillMaxWidth(), action = openPlayer)
                Action("End plan", Modifier.fillMaxWidth()) { player.queuePlan = null }
            }
            return@Column
        }
        if (selectedIndex == -2) Label("Multiple current items. Check the website player.", size = 13, color = muted)
        else if (!fresh && rows.isNotEmpty()) Label("Checking queue…", size = 13, color = muted)
        if (fresh) summary?.let { info ->
            val source = info.optString("source")
            val tuning = info.optString("tuning")
            val autoplay = when (info.optString("autoplay")) {
                "true" -> "Autoplay on"
                "false" -> "Autoplay off"
                else -> ""
            }
            val detail = listOf(source, tuning, autoplay).filter { it.isNotBlank() }.joinToString(" · ")
            if (detail.isNotBlank()) Label(detail, size = 13, color = muted, lines = 2)
        }
        if (first != null) {
            val page = first.getInt("page")
            val last = first.getInt("last")
            if (last > 0) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Action("Previous", Modifier.semantics { contentDescription = "Previous queue page" }, tone = Tone.PLAIN, enabled = ready && page > 0) {
                        focus.clearFocus(force = true)
                        requested = page - 1
                    }
                    Label("${page + 1} / ${last + 1}", Modifier.weight(1f), size = 13)
                    Action("Next", Modifier.semantics { contentDescription = "Next queue page" }, tone = Tone.PLAIN, enabled = ready && page < last) {
                        focus.clearFocus(force = true)
                        requested = page + 1
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                BasicTextField(term, { query ->
                    term = query.take(120)
                    initialScroll = false
                    list.requestScrollToItem(0)
                }, Modifier.weight(1f).semantics { contentDescription = "Find in queue" }
                    .background(surface, RoundedCornerShape(Corner)).heightIn(min = 48.dp).padding(12.dp),
                    singleLine = true, textStyle = TextStyle(color = ink, fontFamily = Display, fontSize = 16.sp),
                    decorationBox = { field -> if (term.isEmpty()) Label("Find in queue", color = muted); field() })
                if (term.isNotEmpty()) Action("Clear", tone = Tone.PLAIN) {
                    focus.clearFocus(force = true)
                    term = ""
                    list.requestScrollToItem(current ?: 0)
                } else if (selectedIndex >= 0) Action("Current item", tone = Tone.PLAIN, enabled = ready) {
                    focus.clearFocus(force = true)
                    if (current == null) requested = -1
                    else scope.launch { list.scrollToItem(current) }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Label("${shown.size} of ${rows.size} on this page", Modifier.weight(1f), size = 13, color = muted)
                if (term.isBlank() && rows.any { it.optBoolean("playable") }) {
                    Action("Plan order", tone = Tone.PLAIN, enabled = ready) {
                        focus.clearFocus(force = true)
                        player.queuePlan = QueuePlan.start(revision, page,
                            rows.filter { it.optBoolean("playable") }.map { it.getInt("index") })
                    }
                }
            }
            if (last > 0 && term.isNotEmpty()) {
                Label("Use Previous and Next to search other pages.", size = 13, color = muted)
            }
        }
        LazyColumn(Modifier.weight(1f), state = list) {
            if (rows.isEmpty()) item {
                val message = if (fresh && empty) "Your queue is empty" else "Open the player to see the queue for this item."
                Label(message, Modifier.padding(vertical = 18.dp), color = muted)
            }
            if (rows.isNotEmpty() && shown.isEmpty()) item {
                Label("No matches on this page", Modifier.padding(vertical = 18.dp), color = muted)
            }
            items(shown, key = { it.getString("token") }) { row ->
                val index = row.getInt("index")
                val selected = row.optBoolean("selected")
                val tap = if (ready && row.optBoolean("playable")) Modifier.clickable(role = Role.Button, onClickLabel = "Play this entry") {
                    player.playEntry(row)
                } else Modifier
                Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).then(tap).heightIn(min=52.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                        if (row.optString("image").isNotBlank()) artwork.Cover(row.optString("image"),Modifier.size(40.dp))
                        else Label((index+1).toString(),Modifier.width(38.dp),color=muted,size=13)
                        Column(Modifier.weight(1f).padding(start=10.dp)) {
                            Label(row.optString("title").ifBlank { "Unavailable entry" },color=if (selected) accent else ink,weight=FontWeight.SemiBold,lines=2)
                            Label(listOf(row.optString("artist"),row.optString("duration")).filter { it.isNotBlank() }.joinToString(" · "),size=13,color=muted,lines=1)
                        }
                    }
                    if (ready && row.optBoolean("options")) Tool(Symbol.More,"Options for item ${index+1} on website") {
                        player.command("queueMenu", entry = row, onAccepted = openPlayer)
                    }
                }
            }
        }
        val save = summary?.optString("save").orEmpty()
        if (ready && first != null && save.isNotBlank()) {
            Action("Save queue to playlist on website", Modifier.fillMaxWidth()) {
                player.command("saveQueueMenu", entry = first, menu = save, onAccepted = openPlayer)
            }
        }
        if (player.error.isNotBlank()) Label(player.error, color = accent)
        if (player.track?.tabs?.contains("Up next") == true) {
            Action("Manage queue on site", Modifier.fillMaxWidth(), tone = Tone.PLAIN) {
                player.command("tab", tab = "Up next", onAccepted = openPlayer)
            }
        } else Action("Website player", Modifier.fillMaxWidth(), tone = Tone.PLAIN, action = openPlayer)
    }
}

@Composable
private fun ColumnScope.PlanEditor(plan: QueuePlan, rows: List<JSONObject>, player: Transport, current: Int, ready: Boolean) {
    val byIndex = remember(rows) { rows.associateBy { it.getInt("index") } }
    val next = plan.next(current)?.let(byIndex::get)
    val list = remember(plan.revision) { LazyListState() }
    fun change(updated: QueuePlan?) {
        if (player.queuePlan === plan && player.queueRequest == null) player.queuePlan = updated
    }
    fun play(row: JSONObject) {
        if (player.queuePlan === plan && row.optString("revision") == plan.revision) player.playEntry(row)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Label("Session plan", Modifier.weight(1f), 18, weight = FontWeight.Bold)
        Action("End plan", tone = Tone.PLAIN, enabled = ready) { change(null) }
    }
    LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Label("Arrange playable items on this page. Tap to play each one. YouTube Music keeps its own order and autoplay.",
                color = muted, size = 13)
        }
        if (plan.order.isEmpty()) item { Label("This plan is empty.") }
        itemsIndexed(plan.order, key = { _, source -> source }) { position, source ->
            val row = byIndex[source] ?: return@itemsIndexed
            val selected = source == current
            Group {
                Row(Modifier.fillMaxWidth().padding(start = 10.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Label("${position + 1} · Queue item ${source + 1}", size = 12, color = muted, mono = true)
                        Label(row.optString("title"), weight = FontWeight.SemiBold, lines = 2)
                        if (row.optString("artist").isNotBlank()) Label(row.optString("artist"), color = muted, size = 13, lines = 1)
                    }
                    when {
                        selected -> Label("Current", Modifier.padding(8.dp), color = accent, size = 13)
                        !row.optBoolean("playable") -> Label("Unavailable", Modifier.padding(8.dp), color = muted, size = 13)
                        ready -> Tool(Symbol.Play, "Play queue item ${source + 1}") { play(row) }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    Action("Up", Modifier.semantics { contentDescription = "Move item ${source + 1} up" },
                        Tone.PLAIN, ready && position > 0) { change(plan.move(source, position - 1)) }
                    Action("Down", Modifier.semantics { contentDescription = "Move item ${source + 1} down" },
                        Tone.PLAIN, ready && position < plan.order.lastIndex) { change(plan.move(source, position + 1)) }
                    Action("Remove", Modifier.semantics { contentDescription = "Remove item ${source + 1} from plan" },
                        Tone.PLAIN, ready) { change(plan.remove(source)) }
                }
            }
        }
    }
    if (plan.notice.isNotBlank()) Label(plan.notice, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = accent, size = 13)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        if (next != null) {
            val label = if (current in plan.order) "Play next" else "Play first"
            Action(label, tone = Tone.MAIN, enabled = ready && next.optBoolean("playable")) { play(next) }
        }
        if (plan.canUndo) Action("Undo", tone = Tone.PLAIN, enabled = ready) { change(plan.undo()) }
        if (plan.order.isNotEmpty()) Action("Clear plan", tone = Tone.PLAIN, enabled = ready) { change(plan.clear()) }
    }
}
