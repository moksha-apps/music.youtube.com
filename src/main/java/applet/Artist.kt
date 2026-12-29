package applet

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

/** Marks a page that was opened from "More" beside a shelf of an artist. */
internal const val ARTIST_SHELF = "artist shelf"

/** Gives each shelf the name of its artist, and the albums and singles the way to each other. */
private fun Page.byArtist(artist: String): List<Shelf> {
    val records = shelves.filter { it.more.isNotEmpty() && Regex("albums|singles.*|live.*", RegexOption.IGNORE_CASE).matches(it.title) }.map { Link(it.title, it.more) }
    return shelves.map { shelf ->
        val record = records.any { it.path == shelf.more }
        Shelf(shelf.title, shelf.entries, Entry("", artist, if (record) if (records.size > 1) "Discography" else shelf.title else if (shelf.title == "Top songs") "Songs" else shelf.title,
            kind = ARTIST_SHELF, credits = if (record) records else emptyList()), shelf.key)
    }
}

/** Every song of an artist, which the site keeps as a playlist. */
@Composable internal fun ArtistSongsPage(artist: Entry, page: Page?, trouble: String, list: LazyListState, ended: Boolean = false) {
    val host = LocalHost.current
    Endless(list, page)
    Column(Modifier.fillMaxSize()) {
        PageBar(artist.title, { host.back() }, detail = artist.subtitle)
        Swap(page != null || trouble.isNotEmpty(), Modifier.weight(1f)) { ready ->
            if (!ready) Loading { SongBones(8) }
            else if (page == null) Trouble(trouble, "This page")
            else LazyColumn(Modifier.fillMaxSize(), list) {
                val ways = page.header?.actions.orEmpty()
                val shuffle = ways.firstOrNull { it.title.contains("shuffle", true) }?.path
                val first = page.rows.firstOrNull { it.playable != null }
                val play = ways.firstOrNull { !it.title.contains("shuffle", true) && !it.title.contains("mix", true) && !it.title.contains("radio", true) }?.path ?: first?.playable
                if (play != null) item("ways") {
                    Row(Modifier.fillMaxWidth().padding(Gutter, 12.dp), Arrangement.spacedBy(10.dp)) {
                        Action("Play", Modifier.weight(1f), Tone.MAIN, icon = Symbol.Play) { host.play(play, first) }
                        if (shuffle != null) Action("Shuffle", Modifier.weight(1f), icon = Symbol.Shuffle) { host.play(shuffle, page.header) }
                    }
                }
                if (page.rows.isEmpty()) item("empty") { Nothing(page, "No songs yet", "The site lists nothing on this page.", Art.Bars) }
                items(page.rows, { it.id }) { if (it.path.startsWith("/watch?")) SongRow(it, Modifier.animateItem()) else PlaceRow(it, Modifier.animateItem()) }
                foot(page, ended)
            }
        }
    }
}

/** An artist or a profile. */
@Composable internal fun ArtistPage(path: String, hint: Entry?, page: Page?, trouble: String, list: LazyListState, ended: Boolean = false) {
    val host = LocalHost.current
    val header = page?.header ?: hint
    val shelves = remember(page, header?.title) { page?.byArtist(header?.title.orEmpty()).orEmpty() }
    Endless(list, page)
    if (kindOf(path, page?.header) == "Profile") { ProfilePage(page!!, list, ended); return }
    if (page == null && trouble.isNotEmpty() && hint == null) {
        Column(Modifier.fillMaxSize()) { PageBar("Artist", { host.back() }); Trouble(trouble, "This artist") }
        return
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list) {
            item("header") {
                Box(Modifier.fillMaxWidth().height(290.dp).clipToBounds()) {
                    // The picture trails the page a little and stretches no layout.
                    Cover(header?.image.orEmpty(), Modifier.fillMaxSize().graphicsLayer {
                        translationY = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset * .4f else 0f
                    }, size = CoverSize.FULL)
                    Spacer(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x80221008), .4f to Color(0x0d221008), 1f to Color(0xd9221008))))
                    Label(header?.title.orEmpty(), Modifier.align(Alignment.BottomStart).padding(start = Gutter, end = Gutter, bottom = 14.dp).semantics { heading() },
                        34, Cream, FontWeight.Bold, 3, tracking = (-.025).em)
                }
            }
            val proven = page?.header
            if (proven != null) item("actions") {
                val shuffle = proven.actions.firstOrNull { it.title.contains("shuffle", true) }?.path
                val mix = proven.actions.firstOrNull { it.title.contains("mix", true) || it.title.contains("radio", true) }?.path
                val follow = proven.buttons.firstOrNull { it.title.startsWith("Subscri", true) }
                Column(Modifier.padding(start = Gutter, end = Gutter, top = 14.dp)) {
                    // Large text needs the room the pictures take.
                    val roomy = LocalDensity.current.fontScale < 1.15f
                    if (shuffle != null || mix != null || follow != null) FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) {
                        if (shuffle != null) Action("Shuffle", Modifier.weight(1f), Tone.MAIN, icon = Symbol.Shuffle.takeIf { roomy }) { host.play(shuffle, proven) }
                        if (mix != null) Action("Mix", Modifier.weight(1f), icon = Symbol.Mix.takeIf { roomy }) { host.play(mix, proven) }
                        if (follow != null) Action(if (follow.on) "Subscribed" else "Subscribe", Modifier.weight(1f), if (follow.on) Tone.SOFT else Tone.OUTLINE,
                            height = 46.dp) { host.header(proven, follow) }
                    }
                    if (proven.subtitle.isNotBlank()) Label(proven.subtitle, 13.5f, Modifier.padding(top = 10.dp), muted)
                }
            }
            when {
                page != null -> {
                    shelves.forEach { shelf(it, it.key, host) }
                    if (proven?.description?.isNotBlank() == true) item("about") {
                        Column(Modifier.padding(horizontal = Gutter, vertical = 20.dp)) {
                            Label("About", Modifier.padding(bottom = 8.dp).semantics { heading() }, 18, weight = FontWeight.Bold)
                            Folded(proven.description, lines = 4)
                        }
                    }
                    foot(page, ended)
                }
                trouble.isNotEmpty() -> item("trouble") { Trouble(trouble, "This artist") }
                else -> item("bones") {
                    Loading {
                        Row(Modifier.padding(Gutter), Arrangement.spacedBy(10.dp)) { repeat(3) { BoneShape(0.dp, 46.dp, Modifier.weight(1f).height(46.dp)) } }
                        SongBones(5)
                    }
                }
            }
        }
        // The bar starts clear over the picture and turns to paper once the picture has passed.
        val solid = remember(list) { derivedStateOf { if (list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / 520f - .6f).coerceIn(0f, .4f) / .4f } }
        val fill = paper; val base = ink
        Column(Modifier.drawBehind { drawRect(fill, alpha = solid.value) }) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val dark by remember { derivedStateOf { solid.value > .5f } }
                val tint by animateColorAsState(if (dark) base else Cream, Motion.quick(), label = "bar")
                Tool(Symbol.Back, "Back", tint = tint) { host.back() }
                Label(header?.title.orEmpty(), Modifier.weight(1f).padding(horizontal = 4.dp).graphicsLayer { alpha = solid.value }.clearAndSetSemantics { }, 17, weight = FontWeight.Bold, lines = 1)
                if (page?.header != null) {
                    Tool(Symbol.Share, "Share ${page.header.title}", tint = tint) { host.share(page.header) }
                    Tool(Symbol.More, "Options for ${page.header.title}", tint = tint) { host.pageMenu(page.header) }
                }
            }
        }
    }
}

@Composable private fun ProfilePage(page: Page, list: LazyListState, ended: Boolean) {
    val host = LocalHost.current
    val header = page.header ?: return
    Column(Modifier.fillMaxSize()) {
        PageBar("", { host.back() }) {
            Tool(Symbol.Share, "Share ${header.title}") { host.share(header) }
            Tool(Symbol.More, "Options for ${header.title}") { host.pageMenu(header) }
        }
        LazyColumn(Modifier.weight(1f), list) {
            item("header") {
                Row(Modifier.fillMaxWidth().padding(Gutter), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Face(header.image, 84)
                    Column(Modifier.weight(1f)) {
                        Label(header.title, Modifier.semantics { heading() }, 22, weight = FontWeight.Bold)
                        if (header.subtitle.isNotBlank()) Label(header.subtitle, size = 13, color = muted)
                    }
                }
            }
            // The site offers Subscribe on every profile but your own.
            if (header.buttons.none { it.title.startsWith("Subscri", true) }) item("public") { Strip("Only public playlists show here.", Symbol.Globe, "Privacy") { host.local(Local.Settings) } }
            page.shelves.forEach { shelf ->
                if (shelf.songs || shelf.entries.any { it.person }) shelf(shelf, shelf.key, host)
                else {
                    if (shelf.title.isNotEmpty()) item("${shelf.key}:title") { Heading(shelf.title, more = "More".takeIf { shelf.more.isNotEmpty() }) { host.more(shelf) } }
                    items(shelf.entries.chunked(2), { "${shelf.key}:${it.first().id}" }) { pair ->
                        Pairs(pair, Modifier.padding(top = 4.dp, bottom = 12.dp), 12) { entry, space -> CoverTile(entry, space) }
                    }
                }
            }
            if (page.rows.isEmpty()) item("empty") { Label(page.notice?.title ?: "No public playlists.", Modifier.padding(Gutter), color = muted) }
            foot(page, ended)
        }
    }
}
