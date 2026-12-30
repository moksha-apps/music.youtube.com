package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val Whole = Modifier.fillMaxHeight()

/** What a page shows when the site has not answered with rows. */
@Composable internal fun Trouble(kind: String, name: String) {
    // A page that fades out has no trouble of its own.
    if (kind.isEmpty()) return
    val host = LocalHost.current
    when (kind) {
        "offline" -> Blank("You’re offline", "Pages need a connection. They come back when your phone does.", Art.Hills, Whole) {
            Action("Retry", tone = Tone.MAIN, icon = Symbol.Refresh) { host.retry() }
            Action("Open original page") { host.visit() }
        }
        "slow" -> Blank("$name is taking a while", "YouTube Music has not answered yet. You can wait, or look at the page itself.", Art.Bars, Whole) {
            Action("Try again", tone = Tone.MAIN, icon = Symbol.Refresh) { host.retry() }
            Action("Open original page") { host.visit() }
        }
        "region" -> Blank("Not available here", "YouTube Music says it doesn’t offer its catalogue in your current location.", Art.Hills, Whole) {
            Action("Open original page", tone = Tone.MAIN) { host.visit() }
            Action("Try again", icon = Symbol.Refresh) { host.retry() }
        }
        "changed" -> Blank("YouTube Music changed", "This page no longer matches the applet. Carry on in the original page, or look for a newer applet in Moksha.", Art.Peaks, Whole) {
            Action("Open original page", tone = Tone.MAIN) { host.visit() }
            Action("Try again", icon = Symbol.Refresh) { host.retry() }
        }
        "moved" -> Blank("Another page opened", "YouTube Music answered with a different page, so nothing of it is shown here.", Art.Peaks, Whole) {
            Action("Try again", tone = Tone.MAIN, icon = Symbol.Refresh) { host.retry() }
            Action("Open original page") { host.visit() }
        }
        "album" -> Blank("This album didn’t open properly", "YouTube Music opened a page that doesn’t name this album as its own, so nothing of it is shown here.", Art.Peaks, Whole) {
            Action("Try again", tone = Tone.MAIN, icon = Symbol.Refresh) { host.retry() }
            Action("Open on YouTube Music") { host.visit() }
        }
        "quiet" -> Blank("Nothing to show", "YouTube Music finished loading this page and left it empty.", Art.Bars, Whole) {
            Action("Try again", tone = Tone.MAIN, icon = Symbol.Refresh) { host.retry() }
            Action("Open original page") { host.visit() }
        }
        else -> Blank("$name didn’t load", "YouTube Music answered with an error. Your library still works.", Art.Hills, Whole) {
            Action("Try again", tone = Tone.MAIN, icon = Symbol.Refresh) { host.retry() }
            Action("Open original page") { host.visit() }
        }
    }
}

/** A page without rows: the site's own message when there is one, or else [title] and [detail]. */
@Composable internal fun Nothing(page: Page?, title: String, detail: String, art: Art? = Art.Orbit, modifier: Modifier = Modifier, seed: Int = 0,
                                 actions: @Composable FlowRowScope.() -> Unit = {}) {
    val said = page?.notice
    Blank(said?.title ?: title, if (said == null) detail else said.subtitle, art, modifier, seed, actions)
}

/** Asks for the next rows a little before the end, so the list keeps going under the finger. */
@Composable internal fun Endless(list: LazyListState, page: Page?) {
    val host = LocalHost.current
    val going = page != null && (page.more || page.continues)
    val near by remember(list) {
        derivedStateOf { list.layoutInfo.run { totalItemsCount > 0 && (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - 6 } }
    }
    // Only the page in front may ask. One that is covered keeps its place in the list and would ask for rows of another page.
    val front = LocalFront.current
    val seen = LocalSeen.current
    // The same rows from a newer document can be asked for more, which the ones before them could not.
    LaunchedEffect(near, going, front, page?.entries?.size, page?.entries?.lastOrNull()?.document) { if (near && going && front && seen()) host.next() }
}

internal fun LazyListScope.foot(page: Page?, ended: Boolean) {
    if (page == null || !page.more && !page.continues) { item("foot") { Spacer(Modifier.height(24.dp)) }; return }
    item("foot") {
        val host = LocalHost.current
        if (ended) Note("There is more on this page.", Modifier.padding(Gutter)) {
            TextLink("Load the rest") { host.rest() }
            TextLink("Open original page") { host.visit() }
        } else Loading { SongBones(3) }
    }
}

@Composable internal fun HomePage(page: Page?, trouble: String, list: LazyListState, ended: Boolean = false, face: String = "") {
    val host = LocalHost.current
    Column(Modifier.fillMaxSize()) {
        TopBar("Music", face)
        val chips = rememberLazyListState()
        Swap(page != null || trouble.isNotEmpty(), Modifier.weight(1f)) { ready ->
            if (!ready) Loading { HomeBones() }
            else if (page == null) Trouble(trouble, "Home")
            else Pull({ host.retry() }) {
                Endless(list, page)
                Rows(Modifier.fillMaxSize(), list) {
                    if (page.rows.isEmpty()) item("empty") { Nothing(page, "Nothing here yet", "The site has nothing for Home right now.") }
                    if (page.filters.isNotEmpty()) item("moods") {
                        LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp), chips, PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(page.filters, { it.token.ifEmpty { it.title } }) { Chip(it.title, it.selected, waiting = it.title == host.awaited) { host.filter(it) } }
                        }
                    }
                    page.shelves.forEach { shelf ->
                        if (shelf.title == "Listen again" && shelf.entries.size >= 3) {
                            item("${shelf.key}:title", "title") { Heading(shelf.title, more = "More") { host.more(shelf) } }
                            val shown = shelf.entries.take(if (shelf.entries.size >= 6) 6 else 3)
                            // Each line of three is drawn on its own, so none waits for covers below the screen.
                            for (line in shown.indices step 3) item("${shelf.key}:covers$line", "named") {
                                val three = shown.subList(line, minOf(line + 3, shown.size))
                                Row(Modifier.padding(horizontal = Gutter).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                                    three.forEach { key(it.id) { NamedCover(it, Modifier.weight(1f)) } }
                                    repeat(3 - three.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        } else shelf(shelf, shelf.key, host)
                    }
                    foot(page, ended)
                }
            }
        }
    }
}

/** Placeholders give way to the page they stand for in one short cross-fade. */
@Composable internal fun Swap(ready: Boolean, modifier: Modifier = Modifier, content: @Composable (Boolean) -> Unit) =
    if (LocalShapes.current) Column(modifier.fillMaxSize()) { content(false) }
    else androidx.compose.animation.Crossfade(ready, modifier.fillMaxWidth(), Motion.quick(), "ready") { shown ->
        Column(Modifier.fillMaxSize()) { content(shown) }
    }

/** Moods the site gives everyone. The ones an account really has are never drawn while Home loads. */
private val moods = listOf("Relax", "Energize", "Focus", "Commute", "Workout", "Sleep", "Feel good", "Party", "Romance", "Sad", "Podcasts")

@Composable internal fun ColumnScope.HomeBones() {
    // The names stand where the chips will be. They take no taps yet, so they keep the quieter ink and a screen reader skips them.
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(), false).padding(start = Gutter, top = 12.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
        moods.take(6).forEach {
            Box(Modifier.heightIn(min = 36.dp).background(card, Square).border(1.dp, edge, Square).padding(horizontal = 13.dp, vertical = 6.dp), androidx.compose.ui.Alignment.Center) {
                Label(it, size = 14, color = muted, weight = androidx.compose.ui.text.font.FontWeight.Medium, lines = 1)
            }
        }
    }
    repeat(2) {
        Row(Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 16.dp), Arrangement.spacedBy(12.dp)) {
            repeat(2) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                    BoneShape(0.dp, 0.dp, Modifier.fillMaxWidth().aspectRatio(1f))
                    Bone(.8f, size = 13)
                    Bone(.55f, size = 11)
                }
            }
        }
    }
}

/** Everything of one shelf the site has sent, as covers or songs. */
@Composable internal fun ShelfPage(shelf: Shelf, back: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        val host = LocalHost.current
        val named = shelf.title == "Listen again"
        PageBar(shelf.by?.title ?: shelf.title, back, detail = if (shelf.by == null) "" else shelf.title) {
            if (named && !host.guest) Tool(Symbol.Clock, "History") { host.open("/history") }
        }
        if (shelf.songs || shelf.episodes) LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(shelf.entries, { it.id }) { if (shelf.episodes) EpisodeRow(it, cover = true) else SongRow(it) }
        } else {
            LazyVerticalGrid(if (named) GridCells.Fixed(3) else GridCells.Adaptive(150.dp), Modifier.weight(1f), contentPadding = PaddingValues(Gutter),
                horizontalArrangement = Arrangement.spacedBy(if (named) 10.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                items(shelf.entries, { it.id }) { CoverTile(it, Modifier) }
            }
        }
    }
}
