package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.text.BasicText

/** True for an address that is the same page for everyone: a release, an artist or a podcast. Playlists and mixes can be a person's own. */
internal fun catalogued(path: String): Boolean {
    val list = android.net.Uri.parse(path).sole("list").orEmpty()
    return path.startsWith("/podcast/") || path.startsWith("/channel/") || path.startsWith("/@") || path.startsWith("/browse/MPREb") || path.startsWith("/browse/MPSP") ||
        path.startsWith("/playlist") && (list.startsWith("OLAK5uy_") || list.startsWith("RDCLAK5uy_") || list.startsWith("MPSP"))
}

/** What kind of page an address opens, before the site has said anything. */
internal fun kindOf(path: String, header: Entry? = null): String {
    val list = android.net.Uri.parse(path).sole("list").orEmpty()
    val named = header?.kind?.ifBlank { null } ?: header?.subtitle?.substringBefore(" ·")?.trim()
    return when {
        path.startsWith("/podcast/") -> "Episode"
        path.startsWith("/channel/") || path.startsWith("/@") -> if (header?.kind == "Profile") "Profile" else "Artist"
        list == "LM" || list == "SE" || list == "RDPN" -> "Auto playlist"
        list.startsWith("RD") -> "Mix"
        list.startsWith("MPSP") || path.startsWith("/browse/MPSP") -> "Podcast"
        named in setOf("Album", "Single", "EP", "Podcast", "Playlist", "Audiobook") -> named.orEmpty()
        list.startsWith("OLAK5uy_") || path.startsWith("/browse/MPREb") -> "Album"
        path.startsWith("/playlist") -> "Playlist"
        else -> ""
    }
}

/** An album, mix, playlist or show: cover beside the name, two ways to start, then its rows. */
@Composable internal fun DetailPage(path: String, hint: Entry?, page: Page?, trouble: String, list: LazyListState, ended: Boolean = false,
                                    actions: PageActions = PageActions()) {
    val host = LocalHost.current
    val header = page?.header ?: hint
    val kind = kindOf(path, page?.header)
    val album = kind in setOf("Album", "Single", "EP")
    val podcast = kind == "Podcast"
    val own = page?.header?.kind == "Your playlist"
    var searching by remember(path) { mutableStateOf(false) }
    var term by remember(path) { mutableStateOf("") }
    var order by remember(path) { mutableStateOf("") }
    val choosing = over<String>()
    var filter by remember(path) { mutableStateOf("") }
    val site = page?.choosers?.firstOrNull()
    val first = if (podcast) "Newest first" else "Manual order"
    val whole = isAlbum(path) || !page?.album.isNullOrEmpty()
    val tracks = remember(page) { page?.rows.orEmpty().filter { if (whole) it.track else it.section != "More from YouTube Music" && (it.watch || it.section == "In this playlist") } }
    val others = remember(page, tracks) { val own = tracks.toHashSet(); page?.shelves.orEmpty().filter { !whole || it.title.isNotEmpty() }.mapNotNull { shelf -> shelf.entries.filter { it !in own && !(whole && it.watch) }.takeIf { it.isNotEmpty() }?.let { Shelf(shelf.title, it, key = shelf.key) } } }
    // A missing label says nothing, so "Unplayed" is only offered where the site marks it.
    val states = remember(tracks) { EpisodePage(tracks.filter { it.episode }.map { EpisodeEntry(it.id, it.state, it.date) }).states }
    val heard = if ("Unplayed" in states) "Unplayed" else if ("Played" in states) "Hide played" else ""
    val shown = remember(tracks, term, order, filter) {
        val needle = term.trim()
        val found = tracks.filter { (needle.isEmpty() || it.title.contains(needle, true) || it.subtitle.contains(needle, true)) && (filter.isEmpty() || (if (filter == "Unplayed") it.state == filter else it.state != "Played")) }
        when (order) {
            "Title" -> found.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            "Artist" -> found.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.subtitle })
            "Oldest first" -> found.reversed()
            else -> found
        }
    }
    // The header can come a moment before the songs. Nobody is told that there are none until that moment has passed.
    var waited by remember(path) { mutableStateOf(false) }
    val bare = page != null && tracks.isEmpty() && page.empty == null
    LaunchedEffect(bare) { waited = false; if (bare) { kotlinx.coroutines.delay(3_000); waited = true } }
    Endless(list, page)
    if (searching) HoldBack { searching = false; term = "" }
    Column(Modifier.fillMaxSize()) {
        AnimatedContent(searching, transitionSpec = { Motion.still() }, label = "search") { open -> Box(Modifier.departing(open != searching || moving)) {
            if (open) {
                val focus = remember { FocusRequester() }
                val visit = remember { Stay() }
                FocusOnce(focus, visit, searching && !moving)
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = Gutter), verticalAlignment = Alignment.CenterVertically) {
                    Tool(Symbol.Back, "Close search") { searching = false; term = "" }
                    Field(term, { term = it }, if (podcast) "Search these episodes" else "Search these songs", Modifier.weight(1f), Symbol.Search, focus = focus, visit = visit) {
                        if (term.isNotEmpty()) Tool(Symbol.Close, "Clear", tint = muted) { term = "" }
                    }
                }
            } else Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Tool(Symbol.Back, "Back") { host.back() }
                val collapsed by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 } }
                val seen = animateFloatAsState(if (collapsed) 1f else 0f, Motion.quick(), label = "title")
                Label(header?.title.orEmpty(), Modifier.weight(1f).padding(horizontal = 4.dp).graphicsLayer { alpha = seen.value }.clearAndSetSemantics { }, 17, weight = FontWeight.Bold, lines = 1)
                if (tracks.isNotEmpty()) Tool(Symbol.Search, "Search in this list") { searching = true }
                if (own) Tool(Symbol.Edit, "Edit playlist") { actions.edit(page.header) }
                val library = page?.header?.buttons?.firstOrNull { "library" in it.title.lowercase() }
                if (library != null) Tool(if (library.on) Symbol.Saved else Symbol.Save, if (library.on) "Remove from library" else "Save to library", filled = library.on,
                    tint = if (library.on) accent else ink) { host.header(page.header, library) }
                if (page?.header != null) Tool(Symbol.More, "Options for ${page.header.title}") { host.pageMenu(page.header) }
            }
        } }
        if (page == null && trouble.isNotEmpty() && hint == null) { Trouble(trouble, "This page"); return@Column }
        Rows(Modifier.weight(1f).fillMaxWidth(), list) {
            item("header") { if (!searching) DetailHeader(header, kind, page?.header, tracks) }
            when {
                page == null && trouble.isNotEmpty() -> item("trouble") { Trouble(trouble, "This page") }
                page == null || bare && (whole || !waited) -> item("bones") { Loading { SongBones(8) } }
                else -> {
                    if (searching && term.isNotBlank()) item("count") {
                        Eyebrow("${shown.size} ${if (podcast) "episode" else "song"}${if (shown.size == 1) "" else "s"}", Modifier.padding(horizontal = Gutter, vertical = 10.dp))
                    }
                    if (tracks.size > 1 && !album && !searching && (kind != "Auto playlist" && kind != "Mix" || site != null || heard.isNotEmpty())) item("order") {
                        FlowRow(Modifier.fillMaxWidth().padding(horizontal = Gutter), Arrangement.SpaceBetween) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Chip(site?.title ?: order.ifBlank { first }, false, after = Symbol.Down) { if (site != null) host.choose(site) else choosing.value = order.ifBlank { first } }
                                if (heard.isNotEmpty()) Chip(heard, filter.isNotEmpty()) { filter = if (filter.isEmpty()) heard else "" }
                            }
                            if (own) TextLink("Add songs", icon = Symbol.Plus) { actions.add(page.header) }
                        }
                    }
                    if (tracks.isEmpty()) item("empty") {
                        Nothing(page, if (own || kind == "Auto playlist") "Nothing here yet" else if (podcast) "No episodes yet" else "No songs yet",
                            if (own) "Search for songs, or start from what you already like." else "The site lists nothing on this page.", if (own) null else Art.Bars) {
                            if (own) Action("Add songs", tone = Tone.MAIN, icon = Symbol.Plus) { actions.add(page.header) }
                        }
                    } else if (shown.isEmpty()) item("none") { Label(if (filter.isNotEmpty() && term.isBlank()) "Every episode here has been played." else "Nothing here matches “${term.trim()}”.", Modifier.padding(Gutter), color = muted) }
                    items(shown, { it.id }, { if (it.episode) "episode" else "song" }) { row ->
                        if (row.episode) EpisodeRow(row, Modifier.animateItem()) else SongRow(row, Modifier.animateItem(), cover = !album)
                    }
                    if (!searching) others.forEach { shelf(it, "other:${it.key}", host) }
                    foot(page, ended)
                }
            }
        }
    }
    PageSheet(choosing) { now ->
        SheetTitle(if (podcast) "Order" else "Sort songs", "This order is only for this visit.")
        // The page does not say when a song was added, so only the site can sort by it.
        for (choice in if (podcast) listOf(first, "Oldest first") else listOf(first, "Newest added first", "Oldest added first", "Title", "Artist")) {
            if (choice.contains("added")) ChoiceRow(choice, false, "On YouTube Music") { choosing.value = null; host.elsewhere("Sort by “$choice”?", "This playlist opens on YouTube Music, with its own order button.", page?.header?.route?.ifBlank { null } ?: path) }
            else ChoiceRow(choice, choice == now) { order = if (choice == first) "" else choice; choosing.value = null }
        }
    }
}

/** What an own playlist adds to its page. */
@Immutable internal class PageActions(val add: (Entry) -> Unit = {}, val edit: (Entry) -> Unit = {})

@Composable private fun DetailHeader(header: Entry?, kind: String, proven: Entry?, tracks: List<Entry>) {
    val host = LocalHost.current
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 4.dp, bottom = 14.dp), Arrangement.spacedBy(16.dp), Alignment.Bottom) {
            Cover(header?.image.orEmpty(), Modifier.size(144.dp), size = CoverSize.TILE)
            Column(Modifier.weight(1f)) {
                if (kind.isNotEmpty()) Eyebrow(listOf(kind, header?.date.orEmpty()).filter(String::isNotBlank).joinToString(" · "))
                Label(header?.title.orEmpty(), Modifier.padding(top = 6.dp, bottom = 5.dp).semantics { heading() }, 23, weight = FontWeight.Bold, lines = 4, tracking = (-.02).em)
                val makers = proven?.credits.orEmpty()
                if (makers.isNotEmpty()) FlowRow {
                    makers.take(3).forEachIndexed { index, maker ->
                        if (index > 0) Label(", ", 14.5f, color = muted)
                        Label(maker.title, 14.5f, Modifier.clip(Square).clickable(enabled = maker.path.isNotEmpty(), role = Role.Button) { host.open(maker.path, Entry(maker.path, maker.title, path = maker.path)) },
                            accent, FontWeight.Bold)
                    }
                }
                val facts = proven?.subtitle?.ifBlank { null } ?: header?.subtitle.orEmpty()
                if (facts.isNotEmpty()) Label(facts, Modifier.padding(top = 2.dp), 13, muted, lines = 3)
            }
        }
        if (proven?.description?.isNotBlank() == true) Folded(proven.description, Modifier.padding(start = Gutter, end = Gutter, bottom = 10.dp))
        if (proven == null) return@Column
        // An album's own Play counts only for one of its songs. Otherwise its first song starts it.
        val play = proven.starts?.takeIf { start -> tracks.none { it.track } || android.net.Uri.parse(start).sole("v").let { video -> tracks.any { it.video == video } } }
            ?: tracks.firstOrNull()?.playable
        val shuffle = proven.actions.firstOrNull { it.title.contains("shuffle", true) }?.path
        val mix = proven.actions.firstOrNull { it.title.contains("mix", true) || it.title.contains("radio", true) }?.path
        // An empty playlist keeps its two buttons in place, but there is nothing for them to start.
        if (play == null && tracks.isEmpty() && kind.endsWith("playlist", true)) Row(Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 4.dp, bottom = 12.dp), Arrangement.spacedBy(10.dp)) {
            Action("Play", Modifier.weight(1f), Tone.MAIN, false, Symbol.Play) { }
            Action("Shuffle", Modifier.weight(1f), enabled = false, icon = Symbol.Shuffle) { }
        }
        if (play != null) Row(Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 4.dp, bottom = 12.dp), Arrangement.spacedBy(10.dp)) {
            Action("Play", Modifier.weight(1f), Tone.MAIN, icon = Symbol.Play) { host.play(play, tracks.firstOrNull() ?: proven) }
            if (shuffle != null) Action("Shuffle", Modifier.weight(1f), icon = Symbol.Shuffle) { host.play(shuffle, proven) }
            else if (mix != null) Action("Mix", Modifier.weight(1f), icon = Symbol.Mix) { host.play(mix, proven) }
        }
    }
}

/** Two lines of a long text that open in place. */
@Composable internal fun Folded(text: String, modifier: Modifier = Modifier, lines: Int = 2, size: Float = 14f, color: Color = soft) {
    var open by remember(text) { mutableStateOf(false) }
    var long by remember(text) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().animateContentSize(Motion.quick()).then(if (long || open) Modifier.clip(Square).clickable(role = Role.Button) { open = !open } else Modifier)) {
        BasicText(text, style = TextStyle(color = color, fontFamily = Display, fontSize = size.sp, lineHeight = (size * if (size > 14f) 1.6f else 1.45f).sp),
            maxLines = if (open) Int.MAX_VALUE else lines, overflow = TextOverflow.Ellipsis, onTextLayout = { if (!open) long = it.hasVisualOverflow })
        if (long || open) Label(if (open) "Less" else "More", Modifier.padding(top = 2.dp), 13, accent, FontWeight.Bold)
    }
}
