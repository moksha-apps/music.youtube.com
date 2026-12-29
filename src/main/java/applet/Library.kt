package applet

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal val collections = linkedMapOf(
    "/library/playlists" to "Playlists",
    "/library/songs" to "Songs",
    "/library/albums" to "Albums",
    "/library/artists" to "Artists",
    "/library/podcasts" to "Podcasts",
    "/library/profiles" to "Profiles",
    "/library/subscriptions" to "Subscriptions",
    "/library/podcast_channels" to "Podcast channels",
)

private val orders = listOf("Site order" to "Recent activity", "A to Z" to "A to Z", "Z to A" to "Z to A")

/** The library as one list. Its kind, order and layout come back next time. */
@Composable internal fun LibraryPage(path: String, page: Page?, trouble: String, list: LazyListState, order: String, grid: Boolean,
                                     display: (String, Boolean) -> Unit, ended: Boolean = false, face: String = "") {
    val host = LocalHost.current
    var sorting by remember { mutableStateOf<String?>(null) }
    val site = page?.choosers?.firstOrNull()
    Endless(list, page)
    Column(Modifier.fillMaxSize()) {
        TopBar("Library", face)
        ChipRow(Modifier.padding(top = 8.dp)) {
            items(collections.entries.take(6), { it.key }) { (route, name) -> Chip(name, path == route) { host.open(if (path == route) "/library" else route) } }
        }
        Row(Modifier.fillMaxWidth().padding(start = Gutter, top = if (large()) 8.dp else 0.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip(site?.title ?: orders.first { it.first == order }.second, false, after = Symbol.Down) { if (site != null) host.choose(site) else sorting = order }
            Spacer(Modifier.weight(1f))
            if (path != "/library/songs") Tool(if (grid) Symbol.Rows else Symbol.Grid, if (grid) "Show as a list" else "Show as a grid", tint = muted) { display(order, !grid) }
        }
        Swap(page != null || trouble.isNotEmpty(), Modifier.weight(1f)) { ready ->
            if (!ready) Loading { SongBones(9, 54.dp) }
            else if (page == null) Trouble(trouble, "Your library")
            else Pull({ host.retry() }) {
                val rows = remember(page, order) {
                    when (order) {
                        "A to Z" -> page.rows.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
                        "Z to A" -> page.rows.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.title })
                        else -> page.rows
                    }
                }
                val tiles = grid && path != "/library/songs"
                LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = if (tiles) 14.dp else 0.dp)) {
                    if (rows.isEmpty()) item("empty") {
                        val name = collections[path]?.lowercase()
                        Blank(if (name == null) "Your library is empty" else "No $name yet", if (name == null) "Like a song or save an album and it lands here." else "What you save on YouTube Music lands here.") {
                            Action("Explore music", tone = Tone.MAIN) { host.open("/explore") }
                        }
                    }
                    if (path == "/library/songs" && rows.isNotEmpty()) item("play") {
                        val play = rows.firstOrNull { it.playable != null }
                        val shuffle = page.entries.flatMap { it.actions }.firstOrNull { it.title.contains("shuffle", true) }
                        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
                            if (play != null) Action("Play", Modifier.weight(1f), Tone.MAIN, icon = Symbol.Play) { host.play(play.playable!!, play) }
                            if (shuffle != null) Action("Shuffle", Modifier.weight(1f), icon = Symbol.Shuffle) { host.play(shuffle.path) }
                        }
                    }
                    if (tiles) items(rows.chunked(2), { it.first().id }) { pair ->
                        Pairs(pair, Modifier.animateItem().padding(bottom = 18.dp), 14) { entry, space -> CoverTile(entry, space) }
                    } else items(rows, { it.id }, { if (it.path.startsWith("/watch?")) "song" else "place" }) {
                        if (it.path.startsWith("/watch?")) SongRow(it, Modifier.animateItem()) else PlaceRow(it, Modifier.animateItem())
                    }
                    if (path == "/library" || path == "/library/playlists") item("new") { NewPlaylist { host.newPlaylist() } }
                    foot(page, ended)
                }
            }
        }
    }
    Sheet(sorting, { sorting = null }) { now ->
        SheetTitle("Sort")
        orders.forEach { (value, name) -> ChoiceRow(name, value == now) { display(value, grid); sorting = null } }
    }
}

@Composable private fun NewPlaylist(press: () -> Unit) = Column(Modifier.clickable(role = Role.Button, onClick = press)) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = Gutter), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Mark(Symbol.Plus, muted, 22)
        Label("New playlist", weight = FontWeight.Medium)
    }
    Divider()
}

/** What was played, by day. */
@Composable internal fun HistoryPage(page: Page?, trouble: String, list: LazyListState, ended: Boolean = false) {
    val host = LocalHost.current
    var searching by remember { mutableStateOf(false) }
    var term by remember { mutableStateOf("") }
    Endless(list, page)
    if (searching) HoldBack { searching = false; term = "" }
    val rows = page?.rows.orEmpty()
    val days = remember(page) { page?.shelves.orEmpty().flatMap { day -> day.entries.map { it.id to day.title } }.toMap() }
    val found = remember(rows, term) { val needle = term.trim(); if (needle.isEmpty()) rows else rows.filter { it.title.contains(needle, true) || it.subtitle.contains(needle, true) } }
    Column(Modifier.fillMaxSize()) {
        AnimatedContent(searching, transitionSpec = { Motion.still() }, label = "search") { open -> Box(Modifier.departing(open != searching)) {
            if (open) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                Column {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = Gutter), verticalAlignment = Alignment.CenterVertically) {
                        Tool(Symbol.Back, "Close search") { searching = false; term = "" }
                        Field(term, { term = it }, "Search your history", Modifier.weight(1f), Symbol.Search, focus = focus) {
                            if (term.isNotEmpty()) Tool(Symbol.Close, "Clear", tint = muted) { term = "" }
                        }
                    }
                    Divider()
                }
            } else PageBar("History", { host.back() }) {
                if (rows.isNotEmpty()) Tool(Symbol.Search, "Search your history") { searching = true }
                Tool(Symbol.More, "History options") { host.local(Local.HistoryOptions) }
            }
        } }
        Swap(page != null || trouble.isNotEmpty(), Modifier.weight(1f)) { ready ->
            if (!ready) Loading { Bone(.24f, Modifier.padding(Gutter), 12); SongBones(9) }
            else if (page == null) Trouble(trouble, "History")
            else if (rows.isEmpty()) Blank("Nothing played yet", "Songs appear here as you play them.", Art.Bars) { Action("Find something", tone = Tone.MAIN) { host.open("#search") } }
            else LazyColumn(Modifier.fillMaxSize(), list) {
                if (term.isNotBlank()) {
                    item("count") { Eyebrow(if (found.size == 1) "1 song" else "${found.size} songs", Modifier.padding(start = Gutter, top = 16.dp, bottom = 8.dp)) }
                    items(found, { it.id }) { row ->
                        SongRow(row.copy(subtitle = listOf(row.subtitle, days[row.id].orEmpty().replaceFirstChar { it.lowercase() }).filter(String::isNotBlank).joinToString(" · ")), Modifier.animateItem())
                    }
                } else {
                    page.shelves.forEachIndexed { index, day ->
                        if (day.title.isNotBlank()) item("day$index") { Eyebrow(day.title, Modifier.padding(start = Gutter, top = 18.dp, bottom = 8.dp)) }
                        items(day.entries, { it.id }) { SongRow(it, Modifier.animateItem()) }
                    }
                }
                foot(page, ended)
            }
        }
    }
}
