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
/** Orders only the site knows. Choosing one leads to its page. */
private val siteOrders = listOf("Recently saved", "Recently played")
private const val SONGS = "/library/songs"
/** The site names its own order for songs in its menu. Without that menu nobody knows which one it is. */
private fun nameOf(order: String, path: String) = if (order == "Site order" && path == SONGS) "Site order" else orders.first { it.first == order }.second

private val songCount = Regex("""\d[\d.,]* songs?""", RegexOption.IGNORE_CASE)
private val anyCount = Regex("""\d[\d.,]* (?:songs?|tracks?|episodes?|videos?)""", RegexOption.IGNORE_CASE)
/** The line under a name, from what the site says about it. A number it leaves out stays out. */
private fun lineOf(entry: Entry, path: String, tile: Boolean): Entry {
    val parts = entry.subtitle.split('·', '•').map(String::trim).filter(String::isNotEmpty)
    val line = when {
        path == "/library/artists" && parts.size == 1 && songCount.matches(parts[0]) -> parts[0] + " in your library"
        path == "/library/albums" && parts.size > 1 && parts[0].equals("Album", true) -> parts.drop(1).joinToString(" · ")
        tile && (path == "/library" || path == "/library/playlists") -> parts.lastOrNull(anyCount::matches)
        else -> null
    }
    return if (line == null) entry else entry.copy(subtitle = line)
}
private val people = setOf("/library/artists", "/library/profiles", "/library/subscriptions", "/library/podcast_channels")

/** The two lists of episodes that every account has. Their address is the same for everyone. */
private val episodeLists = listOf("SE" to "Episodes for later", "RDPN" to "New episodes")
private fun listIn(entry: Entry) = android.net.Uri.parse(entry.path).takeIf { it.isHierarchical }?.sole("list")?.removePrefix("VL").orEmpty()

/** One of them. Without the site's own row it opens the same address. */
@Composable private fun EpisodeList(id: String, name: String, found: Entry?) =
    PlaceRow(found ?: Entry("list:$id", name, "Auto playlist", path = "/playlist?list=$id"), menu = false,
        art = if (found?.image.isNullOrEmpty()) if (id == "SE") Art.Orbit else Art.Arcs else null)

/** The library as one list. Its kind, order and layout come back next time. Until the page is here and its choices are [known], their buttons are only shapes. */
@Composable internal fun LibraryPage(path: String, page: Page?, trouble: String, list: LazyListState, order: String, grid: Boolean,
                                     display: (String?, Boolean?) -> Unit, ended: Boolean = false, face: String = "", known: Boolean = true, kind: (String) -> Unit = {}) {
    val host = LocalHost.current
    val sorting = over<String>()
    // Only the mixed list, the playlists and the songs can be put in another order. Albums are always covers, and people and shows always rows.
    val mixed = path == "/library" || path == "/library/playlists"
    val sortable = mixed || path == SONGS
    val sorted = if (sortable) order else "Site order"
    // The site's own button names the site's order. While the rows stand in another one it would be wrong.
    val site = page?.choosers?.firstOrNull()?.takeIf { sorted == "Site order" }
    val tiles = path == "/library/albums" || mixed && grid
    val rows = remember(page, sorted, tiles) {
        val found = page?.rows.orEmpty().filterNot { path == SONGS && it.shufflesAll }.map { lineOf(it, path, tiles) }
        when (sorted) {
            "A to Z" -> found.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            "Z to A" -> found.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.title })
            else -> found
        }
    }
    // Taken apart once for each page, not again while it is first drawn.
    val podcasts = path == "/library/podcasts"
    val pairs = remember(rows, tiles) { if (tiles) rows.chunked(2) else emptyList() }
    val lists = remember(rows, podcasts) { if (podcasts) rows.groupBy(::listIn) else emptyMap() }
    val shows = remember(rows, lists) { if (podcasts) rows.filter { row -> episodeLists.none { (id) -> lists[id].orEmpty().any { it === row } } } else rows }
    val sure = known && page != null
    val sort: @Composable () -> Unit = { if (!sure) Unknown(112) else Chip(site?.title ?: nameOf(sorted, path), false, after = Symbol.Down) { if (site != null) host.choose(site) else sorting.value = sorted } }
    Endless(list, page)
    Column(Modifier.fillMaxSize()) {
        TopBar("Library", face)
        ChipRow(Modifier.padding(top = 8.dp), collections.keys.take(6).indexOf(path)) {
            items(collections.entries.take(6), { it.key }) { (route, name) -> Chip(name, path == route) { (if (path == route) "/library" else route).let { kind(it); host.open(it) } } }
        }
        if (mixed && (page == null || rows.isNotEmpty())) Row(Modifier.fillMaxWidth().padding(start = Gutter, top = if (large()) 8.dp else 0.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            sort()
            Spacer(Modifier.weight(1f))
            if (!sure) Box(Modifier.size(44.dp), Alignment.Center) { Unknown(22, 22) }
            else Tool(if (grid) Symbol.Rows else Symbol.Grid, if (grid) "Show as a list" else "Show as a grid", tint = muted) { display(null, !grid) }
        }
        // The site leaves the page empty for a library without shows. The two lists are there all the same.
        val vacant = podcasts && page == null && trouble == "quiet"
        Swap(page != null || trouble.isNotEmpty(), Modifier.weight(1f)) { ready ->
            if (!ready) {
                if (podcasts) episodeLists.forEach { (id, name) -> EpisodeList(id, name, null) }
                Loading { SongBones(if (podcasts) 6 else 9, 54.dp) }
            }
            else if (page == null && !vacant) Trouble(trouble, "Your library")
            else Pull({ host.retry() }) {
                Rows(Modifier.fillMaxSize(), list, PaddingValues(top = if (tiles) 14.dp else 0.dp)) {
                    if (podcasts) items(episodeLists, { "list:${it.first}" }) { (id, name) -> EpisodeList(id, name, lists[id]?.first()) }
                    if (podcasts && shows.isNotEmpty()) item("shows") { Eyebrow("Shows", Modifier.padding(start = Gutter, top = 20.dp, bottom = 8.dp)) }
                    if (shows.isEmpty()) item("empty") {
                        val name = if (podcasts) "shows" else collections[path]?.lowercase()
                        Nothing(page, if (name == null) "Your library is empty" else "No $name yet", if (name == null) "Like a song or save an album and it lands here." else if (podcasts) "Shows you save on YouTube Music land here." else "What you save on YouTube Music lands here.",
                            if (podcasts) null else Art.Bloom, if (podcasts) Modifier else Modifier.fillParentMaxHeight(), seed = 1) {
                            Action("Explore music", tone = Tone.MAIN) { host.open("/explore") }
                            if (vacant) Action("Try again", icon = Symbol.Refresh) { host.retry() }
                            if (path == "/library/playlists") Action("New playlist", icon = Symbol.Plus) { host.newPlaylist() }
                        }
                    }
                    if (path == SONGS && rows.isNotEmpty()) item("play") {
                        val play = rows.firstOrNull { it.playable != null }
                        val shuffle = page?.entries.orEmpty().flatMap { it.actions }.firstOrNull { it.title.contains("shuffle", true) }?.path ?: page?.rows.orEmpty().firstOrNull { it.shufflesAll }?.path
                        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
                            if (play != null) Action("Play", Modifier.weight(1f), Tone.MAIN, icon = Symbol.Play) { host.play(play.playable!!, play) }
                            Action("Shuffle", Modifier.weight(1f), icon = Symbol.Shuffle) {
                                if (shuffle != null) host.play(shuffle) else host.elsewhere("Shuffle your songs?", "They open on YouTube Music, where they can be shuffled.", SONGS)
                            }
                        }
                    }
                    if (path == SONGS && rows.isNotEmpty()) item("sort") { Box(Modifier.padding(start = Gutter, bottom = 4.dp)) { sort() } }
                    if (tiles) items(pairs, { it.first().id }) { pair ->
                        Pairs(pair, Modifier.animateItem().padding(bottom = 18.dp), 14) { entry, space -> CoverTile(entry, space) }
                    } else items(shows, { it.id }, { if (it.path.startsWith("/watch?")) "song" else "place" }) {
                        if (it.path.startsWith("/watch?")) SongRow(it, Modifier.animateItem())
                        else PlaceRow(it, Modifier.animateItem(), menu = !podcasts, round = it.person || path in people)
                    }
                    if (mixed && rows.isNotEmpty()) item("new") { NewPlaylist { host.newPlaylist() } }
                    foot(page, ended)
                }
            }
        }
    }
    LaunchedEffect(sure) { if (!sure) sorting.value = null }
    if (sure) PageSheet(sorting) { now ->
        SheetTitle("Sort by")
        fun row(value: String) = nameOf(value, path)
        ChoiceRow(row("Site order"), now == "Site order") { display("Site order", null); sorting.value = null }
        if (mixed) siteOrders.forEach { name -> ChoiceRow(name, false, "On YouTube Music") { sorting.value = null; host.elsewhere("Sort by “$name”?", "Your library opens on YouTube Music, with its own order button.", path) } }
        orders.drop(1).forEach { (value, _) -> ChoiceRow(row(value), value == now) { display(value, null); sorting.value = null } }
    }
}

/** Where a button will be whose value nobody knows yet. It says nothing and takes no press. */
@Composable private fun Unknown(wide: Int, high: Int = 36) = Box(Modifier.heightIn(min = if (high == 36) 44.dp else high.dp), Alignment.Center) {
    Spacer(Modifier.size(wide.dp, high.dp).background(card, Square))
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
        AnimatedContent(searching, transitionSpec = { Motion.still() }, label = "search") { open -> Box(Modifier.departing(open != searching || moving)) {
            if (open) {
                val focus = remember { FocusRequester() }
                val visit = remember { Stay() }
                FocusOnce(focus, visit, searching && !moving)
                Column {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = Gutter), verticalAlignment = Alignment.CenterVertically) {
                        Tool(Symbol.Back, "Close search") { searching = false; term = "" }
                        Field(term, { term = it }, "Search your history", Modifier.weight(1f), Symbol.Search, focus = focus, visit = visit) {
                            if (term.isNotEmpty()) Tool(Symbol.Close, "Clear", tint = muted) { term = "" }
                        }
                    }
                    Divider()
                }
            } else PageBar("History", { host.back() }) {
                if (rows.isNotEmpty()) Tool(Symbol.Search, "Search your history") { searching = true }
                if (rows.isNotEmpty() || page == null) Tool(Symbol.More, "History options") { host.local(Local.HistoryOptions) }
            }
        } }
        Swap(page != null || trouble.isNotEmpty(), Modifier.weight(1f)) { ready ->
            if (!ready) Loading { Bone(.24f, Modifier.padding(Gutter), 12); SongBones(9) }
            else if (page == null) Trouble(trouble, "History")
            else if (rows.isEmpty()) Nothing(page, "Nothing played yet", "Songs appear here as you play them.", Art.Orbit, Modifier.fillMaxHeight(), seed = 1) { Action("Find something", tone = Tone.MAIN, icon = Symbol.Search) { host.open("#search") } }
            else Rows(Modifier.fillMaxSize(), list) {
                if (term.isNotBlank()) {
                    item("count") { Eyebrow(if (found.size == 1) "1 song" else "${found.size} songs", Modifier.padding(start = Gutter, top = 16.dp, bottom = 8.dp)) }
                    items(found, { it.id }) { row ->
                        SongRow(row.copy(subtitle = listOf(row.subtitle, days[row.id].orEmpty().replaceFirstChar { it.lowercase() }).filter(String::isNotBlank).joinToString(" · ")), Modifier.animateItem())
                    }
                } else {
                    page.shelves.forEach { day ->
                        if (day.title.isNotBlank()) item("day:${day.key}") { Eyebrow(day.title, Modifier.padding(start = Gutter, top = 18.dp, bottom = 8.dp)) }
                        items(day.entries, { it.id }) { SongRow(it, Modifier.animateItem()) }
                    }
                }
                foot(page, ended)
            }
        }
    }
}
