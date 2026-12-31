package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val doors = listOf(Triple("New releases", "/new_releases", Symbol.Note), Triple("Charts", "/charts", Symbol.Chart),
    Triple("Moods and genres", "/moods_and_genres", Symbol.Mood), Triple("Podcasts", "/podcasts", Symbol.Podcast))

/** Rows of equal width that share one height, two to a row, or one when large text would break their names. */
@Composable internal fun <T> Pairs(items: List<T>, modifier: Modifier = Modifier, gap: Int = 10, tile: @Composable (T, Modifier) -> Unit) =
    Column(modifier.fillMaxWidth().padding(horizontal = Gutter), Arrangement.spacedBy(gap.dp)) {
        val across = if (LocalDensity.current.fontScale > 1.5f) 1 else 2
        items.chunked(across).forEach { pair ->
            Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(gap.dp)) {
                pair.forEach { key(it) { tile(it, Modifier.weight(1f).fillMaxHeight()) } }
                if (pair.size < across) Spacer(Modifier.weight(1f))
            }
        }
    }

@Composable internal fun ExplorePage(page: Page?, trouble: String, list: LazyListState, ended: Boolean = false, face: String = "") {
    val host = LocalHost.current
    Endless(list, page)
    val shelves = remember(page) {
        page?.shelves.orEmpty().filter { shelf -> shelf.entries.any { it.image.isNotEmpty() || it.watch } }
            .map { shelf -> Shelf(shelf.title, shelf.entries.filter { entry -> doors.none { it.second == entry.path } }, key = shelf.key) }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Explore", face)
        Pull({ host.retry() }, Modifier.weight(1f)) {
            Rows(Modifier.fillMaxSize(), list, PaddingValues(top = 14.dp)) {
                item("doors") {
                    Pairs(doors, Modifier.padding(bottom = 6.dp)) { (name, path, symbol), space ->
                        Row(space.give { host.open(path, Entry(path, name, path = path)) }.heightIn(min = 56.dp).background(card).border(1.dp, edge, Square)
                            .padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Mark(symbol, accent, 22)
                            Label(name, weight = FontWeight.Bold, lines = 2)
                        }
                    }
                }
                when {
                    page != null -> {
                        // The site repeats the four doors as links. They are already above.
                        shelves.forEach { shelf(it, it.key, host) }
                        if (page.rows.isEmpty()) item("empty") { Nothing(page, "Nothing here yet", "The site has nothing in this section right now.") }
                        foot(page, ended)
                    }
                    trouble.isNotEmpty() -> item("trouble") { Trouble(trouble, "Explore") }
                    else -> item("bones") { Loading { Bone(.5f, Modifier.padding(Gutter), 18); CoverBones(); Bone(.3f, Modifier.padding(Gutter), 18); SongBones(5) } }
                }
            }
        }
    }
}

private const val ALBUMS = "Albums"
private const val SINGLES = "Singles and EPs"
private const val VIDEOS = "Videos"
private val release = Regex("(?i)(album|single|ep)\\s*[·•]\\s*(.+)")

/** What the site calls this release in front of its artist. Empty when it says nothing this applet knows. */
private val Entry.type get() = when {
    wide || path.startsWith("/watch?") -> VIDEOS
    else -> when (release.matchEntire(subtitle)?.groupValues?.get(1)?.lowercase()) { "album" -> ALBUMS; "single", "ep" -> SINGLES; else -> "" }
}

/** New releases sorted by what they are. Null while the site names no kind, so the page keeps its shelves. */
private fun releases(page: Page): Map<String, List<Entry>>? {
    val sorted = page.rows.groupBy { it.type.ifEmpty { it.section.ifBlank { "Featured" } } }
    if (ALBUMS !in sorted && SINGLES !in sorted) return null
    val first = listOf(ALBUMS, SINGLES, VIDEOS).filter { it in sorted }
    return (first + (sorted.keys - first.toSet())).associateWith { name ->
        sorted.getValue(name).distinctBy { it.path }.map { row -> release.matchEntire(row.subtitle)?.let { row.copy(subtitle = it.groupValues[2]) } ?: row }
    }
}

/** New releases, charts, podcasts and one mood: a title bar, the site's own filters and its shelves. */
@Composable internal fun ShelvesPage(path: String, title: String, page: Page?, trouble: String, list: LazyListState, ended: Boolean = false, artist: Entry? = null) {
    val host = LocalHost.current
    Endless(list, page)
    // A chosen chip survives a visit to another page, and stays chosen when more of the page arrives.
    var only by rememberSaveable(path) { mutableStateOf("") }
    val kinds = remember(page) { if (page != null && path.startsWith("/new_releases")) releases(page) else null }
    // The shelves can arrive one after the other. A chosen kind that isn't there yet stays chosen, and the first one stands in for it.
    if (kinds != null && only.isEmpty()) SideEffect { only = kinds.keys.first() }
    val kind = kinds?.let { if (only in it) only else it.keys.first() }
    val podcasts = path == "/podcasts"
    // The site leads the shelves for everyone to a page of their own. The ones without are its topics.
    val picks = remember(page) {
        page?.shelves.orEmpty().filter { it.title.isNotBlank() && (!podcasts || it.more.isEmpty()) }.map { it.title }.distinct()
            .takeIf { podcasts || path.startsWith("/new_releases") }.orEmpty()
    }
    Column(Modifier.fillMaxSize()) {
        PageBar(title, { host.back() }, detail = artist?.subtitle.orEmpty())
        Swap(page != null || trouble.isNotEmpty(), Modifier.weight(1f)) { ready ->
            if (!ready) Loading { Row(Modifier.padding(Gutter), Arrangement.spacedBy(8.dp)) { repeat(3) { BoneShape(92.dp, 36.dp) } }; CoverBones(); SongBones(6) }
            else if (page == null) Trouble(trouble, title)
            else Pull({ host.retry() }) {
                Rows(Modifier.fillMaxSize(), list, PaddingValues(top = 8.dp)) {
                    if (page.choosers.isNotEmpty()) item("choosers") {
                        ChipRow { items(page.choosers, { it.token }) { Chip(it.title, false, icon = if (path == "/charts") Symbol.Globe else null, after = Symbol.Down) { host.choose(it) } } }
                    }
                    if (page.filters.isNotEmpty()) item("filters") {
                        ChipRow(chosen = page.filters.indexOfFirst { it.selected }) { items(page.filters, { it.title }) { Chip(it.title, it.selected, waiting = it.title == host.awaited) { host.filter(it) } } }
                    }
                    val parts = artist?.credits.orEmpty()
                    if (page.filters.isEmpty() && parts.size > 1) item("parts") {
                        ChipRow(chosen = parts.indexOfFirst { it.path == path }) {
                            items(parts, { it.path }) { Chip(it.title, it.path == path) { if (it.path != path) host.turnTo(it.path, artist) } }
                        }
                    }
                    if (kinds != null) {
                        if (kinds.size > 1) item("kinds") {
                            ChipRow(chosen = kinds.keys.indexOf(kind)) { items(kinds.keys.toList(), { it }) { Chip(it, it == kind) { only = it } } }
                        }
                        val chosen = kinds[kind].orEmpty()
                        items(chosen.chunked(2), { "$kind:${it.first().id}" }, { "pair" }) { pair ->
                            Pairs(pair, Modifier.padding(top = 8.dp, bottom = 10.dp), 12) { entry, space -> CoverTile(entry, space) }
                        }
                        // The site keeps the full list of each kind on a page of its own.
                        val rest = page.shelves.firstOrNull { shelf -> shelf.more.isNotEmpty() && shelf.more != path && shelf.entries.any { it.type == kind } }
                        if (rest != null) item("rest") { TextLink("More from ${rest.title}", Modifier.padding(start = Gutter - 8.dp)) { host.more(rest) } }
                        foot(page, ended)
                        return@Rows
                    }
                    if (picks.size > 1) item("picks") {
                        ChipRow(chosen = if (only.isEmpty()) 0 else picks.indexOf(only) + 1) {
                            item { Chip(if (podcasts) "For you" else "All", only.isEmpty()) { only = "" } }
                            items(picks) { Chip(it, only == it) { only = if (only == it) "" else it } }
                        }
                    }
                    if (page.rows.isEmpty()) item("empty") { Nothing(page, page.empty?.title ?: "Nothing here yet", "The site has nothing in this section right now.") }
                    page.shelves.filter { only.isEmpty() || only !in picks || it.title == only }.forEach { shelf ->
                        val artists = path == "/charts" && shelf.entries.count { it.person } * 2 > shelf.entries.size
                        if (artists) {
                            item("${shelf.key}:title") { Heading(shelf.title.ifBlank { "Top artists" }) }
                            items(shelf.entries, { "${shelf.key}:${it.id}" }) { SongRow(it, press = { it.go(host) }, options = false) }
                        } else if (artist != null && !shelf.songs && shelf.entries.none { it.person }) {
                            if (page.shelves.size > 1 && shelf.title.isNotEmpty()) item("${shelf.key}:title") { Heading(shelf.title) }
                            items(shelf.entries.chunked(2), { "${shelf.key}:${it.first().id}" }) { pair ->
                                Pairs(pair, Modifier.padding(top = 8.dp, bottom = 10.dp), 12) { entry, space -> CoverTile(entry, space) }
                            }
                        } else shelf(shelf, shelf.key, host, few = if (only.isNotEmpty() || path == "/charts") 100 else if (podcasts) 3 else 5)
                    }
                    foot(page, ended)
                }
            }
        }
    }
}

@Composable internal fun MoodsPage(page: Page?, trouble: String, list: LazyListState, ended: Boolean = false) {
    val host = LocalHost.current
    Endless(list, page)
    Column(Modifier.fillMaxSize()) {
        PageBar("Moods and genres", { host.back() })
        Swap(page != null || trouble.isNotEmpty(), Modifier.weight(1f)) { ready ->
            if (!ready) Loading {
                Bone(.4f, Modifier.padding(Gutter), 12)
                Pairs(List(12) { it }, gap = 8) { _, space -> BoneShape(0.dp, 0.dp, space.heightIn(min = 54.dp)) }
            } else if (page == null) Trouble(trouble, "Moods and genres")
            else Rows(Modifier.fillMaxSize(), list, PaddingValues(bottom = 24.dp)) {
                page.shelves.forEachIndexed { index, shelf ->
                    if (shelf.title.isNotEmpty()) item("$index") { Eyebrow(shelf.title, Modifier.padding(start = Gutter, top = 20.dp, bottom = 10.dp)) }
                    items(shelf.entries.chunked(2), { it.first().id }) { pair ->
                        Pairs(pair, Modifier.padding(bottom = 8.dp), 8) { mood, space -> MoodTile(mood.title, space) { host.mood(mood) } }
                    }
                }
                foot(page, ended)
            }
        }
    }
}

@Composable internal fun MoodTile(title: String, modifier: Modifier, press: () -> Unit) {
    val seed = remember(title) { title.fold(7) { sum, letter -> sum * 31 + letter.code } and 0xffff }
    Row(modifier.give(press = press).heightIn(min = 54.dp).background(card).border(1.dp, edge, Square), verticalAlignment = Alignment.CenterVertically) {
        Illustration(Art.entries[seed % Art.entries.size], Modifier.padding(1.dp).width(40.dp).fillMaxHeight().heightIn(min = 52.dp), seed = seed / 7)
        Label(title, Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp), 14, weight = FontWeight.Bold, lines = 2)
    }
}
