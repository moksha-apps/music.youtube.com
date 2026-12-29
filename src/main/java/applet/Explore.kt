package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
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
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = 14.dp)) {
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

/** New releases, charts, podcasts and one mood: a title bar, the site's own filters and its shelves. */
@Composable internal fun ShelvesPage(path: String, title: String, page: Page?, trouble: String, list: LazyListState, ended: Boolean = false, artist: Entry? = null) {
    val host = LocalHost.current
    Endless(list, page)
    // The new-release and podcast pages keep one kind per shelf, so a chip can show just that kind.
    var only by remember(path) { mutableStateOf("") }
    val titles = page?.shelves.orEmpty().map { it.title }.filter(String::isNotBlank)
    val picks = if (path.startsWith("/new_releases") || path.startsWith("/podcasts")) titles.distinct() else emptyList()
    Column(Modifier.fillMaxSize()) {
        PageBar(title, { host.back() }, detail = artist?.subtitle.orEmpty())
        Swap(page != null || trouble.isNotEmpty(), Modifier.weight(1f)) { ready ->
            if (!ready) Loading { Row(Modifier.padding(Gutter), Arrangement.spacedBy(8.dp)) { repeat(3) { BoneShape(92.dp, 36.dp) } }; CoverBones(); SongBones(6) }
            else if (page == null) Trouble(trouble, title)
            else Pull({ host.retry() }) {
                LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = 8.dp)) {
                    if (page.choosers.isNotEmpty()) item("choosers") {
                        ChipRow { items(page.choosers, { it.token }) { Chip(it.title, false, icon = if (path == "/charts") Symbol.Globe else null, after = Symbol.Down) { host.choose(it) } } }
                    }
                    if (page.filters.isNotEmpty()) item("filters") {
                        ChipRow(chosen = page.filters.indexOfFirst { it.selected }) { items(page.filters, { it.title }) { Chip(it.title, it.selected) { host.filter(it) } } }
                    }
                    val parts = artist?.credits.orEmpty()
                    if (page.filters.isEmpty() && parts.size > 1) item("parts") {
                        ChipRow(chosen = parts.indexOfFirst { it.path == path }) {
                            items(parts, { it.path }) { Chip(it.title, it.path == path) { if (it.path != path) host.turnTo(it.path, artist) } }
                        }
                    }
                    if (picks.size > 1) item("picks") {
                        ChipRow {
                            item { Chip("All", only.isEmpty()) { only = "" } }
                            items(picks) { Chip(it, only == it) { only = if (only == it) "" else it } }
                        }
                    }
                    if (page.rows.isEmpty()) item("empty") { Nothing(page, page.empty?.title ?: "Nothing here yet", "The site has nothing in this section right now.") }
                    page.shelves.filter { only.isEmpty() || it.title == only }.forEach { shelf ->
                        val artists = path == "/charts" && shelf.entries.count { it.person } * 2 > shelf.entries.size
                        if (artists) {
                            item("${shelf.key}:title") { Heading(shelf.title.ifBlank { "Top artists" }) }
                            items(shelf.entries, { "${shelf.key}:${it.id}" }) { SongRow(it, press = { it.go(host) }, options = false) }
                        } else if (artist != null && !shelf.songs && shelf.entries.none { it.person }) {
                            if (page.shelves.size > 1 && shelf.title.isNotEmpty()) item("${shelf.key}:title") { Heading(shelf.title) }
                            items(shelf.entries.chunked(2), { "${shelf.key}:${it.first().id}" }) { pair ->
                                Pairs(pair, Modifier.padding(top = 8.dp, bottom = 10.dp), 12) { entry, space -> CoverTile(entry, space) }
                            }
                        } else shelf(shelf, shelf.key, host, few = if (only.isNotEmpty() || path == "/charts") 100 else 5)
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
            else LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 24.dp)) {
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
