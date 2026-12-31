package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.contracts.*
import computer.nirvana.moksha.sdk.*
import java.util.UUID
import kotlinx.coroutines.*

/** One line of Lyrics, Comments, Related or Details, as the site shows it. */
@Immutable internal data class PanelRow(val text: String, val detail: String = "", val image: String = "", val section: String = "", val count: String = "",
                                        val path: String = "", val seconds: Long = -1, val current: Boolean = false)

@Immutable internal class PanelView(val rows: List<PanelRow> = emptyList(), val late: Boolean = false, val failed: Boolean = false)

/** Follows one of the player's tabs for one song. Rows of another song or tab are ignored. */
@Composable internal fun panel(session: Session, id: String, name: String): PanelView {
    val key = remember(session, id, name) { "$id:$name:${UUID.randomUUID()}" }
    var view by remember(key) { mutableStateOf(PanelView()) }
    LaunchedEffect(key) { delay(3_500); view = PanelView(view.rows, true, view.failed) }
    LaunchedEffect(key) {
        try {
            session.observeObjects(Query("player", "panel", mapOf("feedKey" to key), "account", emptyList(), "private"), Bounds(0, 100)).use { feed ->
                feed.states.collect { state ->
                    val rows = if (state is FeedState.Rows && !state.cached) state.items.map { it.value }.filter { it.optString("id") == id && it.optString("name") == name && it.optString("text").isNotEmpty() }
                        .map { PanelRow(it.optString("text"), it.optString("detail"), it.optString("image"), it.optString("section"), it.optString("count"), it.optString("path"), it.optLong("seconds", -1), it.optBoolean("current")) }
                    else emptyList()
                    view = PanelView(rows, view.late, state is FeedState.Failed || state is FeedState.Closed)
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { view = PanelView(emptyList(), true, true) }
    }
    return view
}

@Composable private fun Missing(view: PanelView, title: String, detail: String, art: Art, visit: () -> Unit) {
    if (view.failed) Blank("Couldn’t load this", "Check your connection, or open the original page.", Art.Orbit) { Action("Open original page", action = visit) }
    else Blank(title, detail, art)
}

@Composable internal fun LyricsPage(view: PanelView, track: Track, visit: () -> Unit, share: (lines: List<String>, save: Boolean, done: (Boolean) -> Unit) -> Unit) {
    if (view.rows.isEmpty()) {
        if (!view.late && !view.failed) Loading(Modifier.padding(28.dp, 24.dp)) {
            repeat(8) { Bone(listOf(.6f, .8f, .5f, .7f)[it % 4], Modifier.padding(vertical = 13.dp), 18) }
        } else Missing(view, "No lyrics for this one", "The label hasn’t supplied any.", Art.Bottle, visit)
        return
    }
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    val current = view.rows.indices.singleOrNull { view.rows[it].current }
    var follow by remember(track.id) { mutableStateOf(true) }
    var picked by remember(track.id) { mutableStateOf<Set<Int>?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) { if (dragged) follow = false }
    LaunchedEffect(current, follow, picked == null) { if (follow && picked == null && current != null) list.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    if (picked != null) HoldBack { picked = null }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 24.dp, bottom = 40.dp)) {
                itemsIndexed(view.rows, { index, _ -> index }) { index, row ->
                    val chosen = picked?.contains(index)
                    val bright = chosen ?: row.current
                    val tone by animateColorAsState(if (bright) accent else muted, Motion.quick(), label = "line")
                    val grow = animateFloatAsState(if (row.current && picked == null) 1f else 0f, Motion.quick(), label = "line size")
                    Label(row.text, Modifier.fillMaxWidth().then(if (chosen == null) Modifier else Modifier.background(if (chosen) surface else Color.Transparent).clickable(role = Role.Checkbox) {
                        val set = picked.orEmpty()
                        picked = if (index in set) set - index else if (set.size < 5) set + index else set
                    }).padding(horizontal = 28.dp, vertical = 9.dp).graphicsLayer {
                        // Scaling keeps the lines below in place while the bright one changes.
                        transformOrigin = TransformOrigin(0f, .5f)
                        scaleX = 1f + .08f * grow.value
                        scaleY = scaleX
                    }.padding(end = 20.dp), 20, tone, FontWeight.Bold)
                }
            }
            androidx.compose.animation.AnimatedVisibility(!follow && current != null && picked == null, Modifier.align(Alignment.BottomCenter).padding(12.dp),
                enter = fadeIn(Motion.quick()) + slideInVertically(Motion.quick()) { it / 2 }, exit = fadeOut(Motion.press())) {
                Action("Follow the song", tone = Tone.MAIN, height = 44.dp) { follow = true }
            }
        }
        AnimatedContent(picked != null, transitionSpec = { Motion.still() using SizeTransform(false) { _, _ -> Motion.quick() } }, label = "lyrics foot") { choosing ->
            Column(Modifier.departing(choosing != (picked != null) || moving).fillMaxWidth().background(card)) {
                Divider()
                if (!choosing) Foot("Lyrics supplied by the site’s own provider") {
                    Action("Share a line", icon = Symbol.Share, enabled = !track.pauseOnly, height = 44.dp) { picked = setOf(current ?: list.firstVisibleItemIndex) }
                } else {
                    val lines = picked.orEmpty().sorted().mapNotNull { view.rows.getOrNull(it)?.text }
                    SheetTitle("Share a line") { Tool(Symbol.Close, "Stop choosing") { picked = null } }
                    // The picture as it will be sent: the cover, darkened, with the lines on it.
                    Box(Modifier.padding(Gutter, 8.dp).fillMaxWidth().heightIn(min = 190.dp).clip(Square).background(Night)) {
                        if (track.image.isNotEmpty()) {
                            Cover(track.image, Modifier.matchParentSize(), size = CoverSize.FULL)
                            Box(Modifier.matchParentSize().background(Color(LYRIC_SHADE)))
                        }
                        // Large text stops growing here, so that the lines above stay in reach.
                        val scale = LocalDensity.current
                        CompositionLocalProvider(LocalDensity provides Density(scale.density, minOf(scale.fontScale, 1.3f))) {
                            Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                                Label(lines.joinToString("\n").ifEmpty { "Choose a line" }, size = 20, color = Cream, weight = FontWeight.Bold, lines = 6)
                                Label("${track.title} · ${track.artist}", Modifier.padding(top = 8.dp), 13, Peach, lines = 1)
                            }
                        }
                    }
                    SheetNote("Up to 5 lines. Tap lines above to change the choice.")
                    SheetAction(if (busy) "Preparing…" else "Share picture", lines.isNotEmpty() && !busy) {
                        busy = true
                        share(lines, false) { sent -> busy = false; if (sent) picked = null }
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 29) SheetRow("Save picture to the gallery", Symbol.Picture, enabled = lines.isNotEmpty() && !busy, divider = false) {
                        busy = true
                        share(lines, true) { kept -> busy = false; if (kept) picked = null }
                    }
                }
            }
        }
    }
}

@Composable internal fun CommentsPage(view: PanelView, visit: () -> Unit, open: (String) -> Unit, copy: (String) -> Unit) {
    val menu = over<PanelRow>()
    if (view.rows.isEmpty()) {
        if (!view.late && !view.failed) Loading { SongBones(6, 36.dp) }
        else Missing(view, "No comments to show", "This song may not have any yet, or its owner turned them off.", Art.Hills, visit)
        return
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp)) {
            itemsIndexed(view.rows, { index, _ -> index }) { _, row ->
                Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 4.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp)) {
                    Cover(row.image, Modifier.size(36.dp), true)
                    Column(Modifier.weight(1f)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Label(row.detail.ifBlank { "Someone" }, size = 13, weight = FontWeight.Bold)
                            if (row.section.isNotEmpty()) Label(row.section, size = 13, color = muted)
                        }
                        Folded(row.text)
                        if (row.count.isNotEmpty()) Row(Modifier.padding(top = 8.dp).semantics(true) { contentDescription = "${row.count} likes" }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                            Mark(Symbol.Like, muted, 16)
                            Label(row.count, size = 13, color = muted)
                        }
                    }
                    Tool(Symbol.More, "Options for this comment", tint = muted) { menu.value = row }
                }
            }
        }
        Column(Modifier.background(card)) {
            Divider()
            Foot("Writing, liking and sorting happen on the original page.") {
                Action("Open", icon = Symbol.Site, height = 44.dp, action = visit)
            }
        }
    }
    PageSheet(menu) { row ->
        SheetTitle("Comment by ${row.detail.ifBlank { "someone" }}")
        SheetRow("Copy text", Symbol.Copy) { menu.value = null; copy(row.text) }
        if (row.path.startsWith("/")) SheetRow("View profile", Symbol.Person) { menu.value = null; open(row.path) }
        SheetRow("Report on the original page", Symbol.Flag, danger = true) { menu.value = null; visit() }
    }
}

@Composable internal fun RelatedPage(view: PanelView, visit: () -> Unit) {
    if (view.rows.isEmpty()) {
        if (!view.late && !view.failed) Loading { SongBones(6) }
        else Missing(view, "Nothing related yet", "YouTube Music has no suggestions for this song.", Art.Bars, visit)
        return
    }
    val host = LocalHost.current
    val groups = remember(view.rows) { view.rows.filter { it.path.isNotEmpty() }.groupBy { it.section.ifEmpty { "You might also like" } }.map { (title, rows) ->
        Shelf(title, rows.mapIndexed { at, row -> Entry("$at:${row.path}", row.text, row.detail, row.image, title, row.path) })
    } }
    val about = view.rows.firstOrNull { it.section == "About the artist" && it.path.isEmpty() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)) {
        groups.forEachIndexed { at, group -> shelf(group, "related:$at", host, few = 40) }
        if (about != null) item("about") {
            Column {
                Heading("About the artist")
                Column(Modifier.padding(horizontal = Gutter)) { Folded(about.text) }
            }
        }
    }
}

@Composable internal fun NotesPage(view: PanelView, episode: Boolean, visit: () -> Unit, jump: (Long) -> Unit) {
    if (view.rows.isEmpty()) {
        if (!view.late && !view.failed) Loading(Modifier.padding(Gutter)) { repeat(8) { Bone(listOf(.9f, .8f, .5f)[it % 3], Modifier.padding(vertical = 6.dp)) } }
        else Missing(view, "No details", "The site shows nothing more about this one.", Art.Orbit, visit)
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp)) {
        itemsIndexed(view.rows, { index, _ -> index }) { _, row ->
            val time = episode && row.seconds >= 0
            Label(row.text, Modifier.fillMaxWidth().then(if (time) Modifier.clickable(role = Role.Button, onClickLabel = "Jump here") { jump(row.seconds) }.heightIn(min = 44.dp) else Modifier)
                .padding(Gutter, 7.dp), 15, if (time) accent else soft, if (time) FontWeight.Medium else FontWeight.Normal)
        }
    }
}

/** A note with its button beside it, or below it when the text is large. */
@Composable private fun Foot(text: String, action: @Composable () -> Unit) =
    if (large()) Column(Modifier.fillMaxWidth().padding(Gutter, 12.dp), Arrangement.spacedBy(10.dp)) { Label(text, size = 13, color = muted); action() }
    else Row(Modifier.fillMaxWidth().padding(Gutter, 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Label(text, Modifier.weight(1f), 13, muted); action() }
