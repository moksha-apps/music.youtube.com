package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val Whole = Modifier.fillMaxHeight()

/** What a page shows when the site has not answered with rows. */
@Composable internal fun Trouble(kind: String, name: String) {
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
        else -> Blank("$name didn’t load", "YouTube Music answered with an error. Your library still works.", Art.Hills, Whole) {
            Action("Try again", tone = Tone.MAIN, icon = Symbol.Refresh) { host.retry() }
            Action("Open original page") { host.visit() }
        }
    }
}

/** Asks for the next rows a little before the end, so the list keeps going under the finger. */
@Composable internal fun Endless(list: LazyListState, page: Page?) {
    val host = LocalHost.current
    val going = page != null && (page.more || page.continues)
    val near by remember(list) {
        derivedStateOf { list.layoutInfo.run { totalItemsCount > 0 && (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - 6 } }
    }
    LaunchedEffect(near, going, page?.entries?.size) { if (near && going) host.next() }
}

internal fun LazyListScope.foot(page: Page?, ended: Boolean) {
    if (page == null || !page.more && !page.continues) { item("foot") { Spacer(Modifier.height(24.dp)) }; return }
    item("foot") {
        val host = LocalHost.current
        if (ended) Note("The rest of this page did not arrive.", Modifier.padding(Gutter)) {
            TextLink("Try again") { host.next() }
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
                LazyColumn(Modifier.fillMaxSize(), list) {
                    if (page.filters.isNotEmpty()) item("moods") {
                        LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp), chips, PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(page.filters, { it.title }) { Chip(it.title, it.selected) { host.filter(it) } }
                        }
                    }
                    page.shelves.forEachIndexed { index, shelf ->
                        if (shelf.title == "Listen again" && shelf.entries.size >= 3) {
                            item("$index:title", "title") { Heading(shelf.title, more = "More") { host.more(shelf) } }
                            val shown = shelf.entries.take(if (shelf.entries.size >= 6) 6 else 3)
                            item("$index:covers", "named") {
                                Column(Modifier.padding(horizontal = Gutter).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                                    shown.chunked(3).forEach { three ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            three.forEach { NamedCover(it, Modifier.weight(1f)) }
                                            repeat(3 - three.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                            }
                        } else shelf(shelf, "$index", host)
                    }
                    foot(page, ended)
                }
            }
        }
    }
}

/** Placeholders give way to the page they stand for in one short cross-fade. */
@Composable internal fun Swap(ready: Boolean, modifier: Modifier = Modifier, content: @Composable (Boolean) -> Unit) =
    androidx.compose.animation.Crossfade(ready, modifier.fillMaxWidth(), Motion.quick(), "ready") { shown ->
        Column(Modifier.fillMaxSize()) { content(shown) }
    }

@Composable internal fun ColumnScope.HomeBones() {
    Row(Modifier.padding(start = Gutter, top = 12.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp)) { listOf(64, 84, 72, 90).forEach { BoneShape(it.dp, 36.dp) } }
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
        if (shelf.songs) LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(shelf.entries, { it.id }) { SongRow(it) }
        } else {
            LazyVerticalGrid(if (named) GridCells.Fixed(3) else GridCells.Adaptive(150.dp), Modifier.weight(1f), contentPadding = PaddingValues(Gutter),
                horizontalArrangement = Arrangement.spacedBy(if (named) 10.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                items(shelf.entries, { it.id }) { CoverTile(it, Modifier) }
            }
        }
    }
}
