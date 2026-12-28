package applet

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import computer.nirvana.moksha.sdk.Item
import org.json.JSONObject

@Composable
internal fun ColumnScope.SearchPanel(
    memory: CatalogMemory,
    rows: List<Item<JSONObject>>,
    submit: () -> Unit,
    browse: (String) -> Unit,
    filter: (String) -> Unit,
    library: Boolean,
    voice: () -> Unit,
) {
    val query = memory.phrase.trim()
    val index = remember(rows) {
        PageSuggestions(buildList {
            for (row in rows) {
                val item = row.value
                if (!item.optString("path").startsWith("/")) continue
                add(item.optString("title"))
                val credits = item.optJSONArray("credits") ?: continue
                for (i in 0 until credits.length()) add(credits.getJSONObject(i).optString("title"))
            }
        })
    }
    val recent = remember(query, index, memory.recent) { index.recentMatches(query, memory.recent) }
    val suggestions = remember(query, index, recent) { index.matching(query, recent) }
    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).clip(RoundedCornerShape(Corner)).background(surface).heightIn(min = 48.dp)
            .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Mark(Symbol.Search, muted, 20)
            BasicTextField(memory.phrase, { memory.phrase = it.take(180) },
                Modifier.weight(1f).semantics { contentDescription = "Search music" }.padding(start = 10.dp, top = 12.dp, bottom = 12.dp),
                singleLine = true, textStyle = TextStyle(color = ink, fontFamily = Display, fontSize = 17.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                decorationBox = { field ->
                    if (memory.phrase.isEmpty()) Label("Songs, artists, podcasts", color = muted)
                    field()
                })
        }
        Tool(Symbol.Microphone, "Voice search", press = voice)
        Action("Go", tone = Tone.MAIN, enabled = query.isNotEmpty(), action = submit)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(Gutter)) {
        if (query.isNotEmpty()) item {
            val label = if (library) "Search this library page" else "Search my last library page"
            Action(label, Modifier.fillMaxWidth()) { filter(query) }
        }
        if (memory.voiceNotice.isNotBlank()) item { Label(memory.voiceNotice, color = accent) }
        if (suggestions.isNotEmpty()) {
            item { Heading("On this page") }
            items(suggestions) { title ->
                Action(title, Modifier.fillMaxWidth(), Tone.PLAIN) { memory.phrase = title; submit() }
            }
        }
        if (recent.isNotEmpty()) {
            item {
                Row(Modifier.padding(top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Recent in this session", Modifier.weight(1f))
                    Action("Clear", tone = Tone.PLAIN) { memory.recent = emptyList(); memory.phrase = "" }
                }
            }
            items(recent, key = { it }) { phrase ->
                RecentRow(phrase,
                    search = { memory.phrase = phrase; submit() },
                    forget = {
                        memory.recent = memory.recent - phrase
                        if (query.equals(phrase, true)) memory.phrase = ""
                    })
            }
        }
        item { Label("Browse", Modifier.padding(top = 16.dp, bottom = 10.dp), 18, weight = FontWeight.Bold) }
        items(discovery.chunked(2)) { pair ->
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { (title, path) -> Destination(path, title, Modifier.weight(1f)) { browse(path) } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun GuestBrowser(open: (String) -> Unit, close: () -> Unit) {
    var query by remember { mutableStateOf("") }
    fun search() {
        if (query.isNotBlank()) open("/search?q=" + Uri.encode(query.trim()))
    }
    Eyebrow("Listen as a guest")
    Label("Browse without signing in", size = 24, weight = FontWeight.Bold)
    Label("Search and playback open on music.youtube.com. Your library and saved playlists need sign-in.", color = muted)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).clip(RoundedCornerShape(Corner)).background(surface).heightIn(min = 48.dp)
            .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Mark(Symbol.Search, muted, 20)
            BasicTextField(query, { query = it.take(180) },
                Modifier.weight(1f).semantics { contentDescription = "Guest search" }.padding(start = 10.dp, top = 12.dp, bottom = 12.dp),
                singleLine = true, textStyle = TextStyle(color = ink, fontFamily = Display, fontSize = 17.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                decorationBox = { field ->
                    if (query.isEmpty()) Label("Songs, artists, podcasts", color = muted)
                    field()
                })
        }
        Action("Go", tone = Tone.MAIN, enabled = query.isNotBlank()) { search() }
    }
    Action("Open YouTube Music", Modifier.fillMaxWidth()) { open("/") }
    Label("Discover", Modifier.padding(top = 4.dp, bottom = 2.dp), 18, weight = FontWeight.Bold)
    discovery.filterNot { it.second == "/history" }.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { (label, route) -> Destination(route, label, Modifier.weight(1f)) { open(route) } }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    Action("Back to profiles", Modifier.fillMaxWidth(), Tone.PLAIN, action = close)
}

/** A session search the visitor ran before: a clock, the phrase to run it again, and a way to forget it. */
@Composable
private fun RecentRow(phrase: String, search: () -> Unit, forget: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(Corner)).clickable(role = Role.Button, onClick = search)
                .heightIn(min = 52.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Mark(Symbol.Clock, muted, 20)
                Label(phrase, Modifier.weight(1f).padding(start = 14.dp), lines = 1)
            }
            Tool(Symbol.Close, "Forget $phrase", tint = muted, press = forget)
        }
        Divider()
    }
}

/** A warm, handcrafted browse tile — native-drawn cover art with a destination label. No real artwork
 *  ships in the app, so these stand in as recognisable, decorative entries to each site section. */
@Composable
private fun Destination(route: String, label: String, modifier: Modifier = Modifier, open: () -> Unit) {
    val cover = covers[route] ?: covers.getValue("/charts")
    Box(modifier.clip(RoundedCornerShape(Corner))
        .clickable(role = Role.Button, onClick = open)) {
        // Keep the illustration's usual proportions, but grow with large type.
        Spacer(Modifier.fillMaxWidth().aspectRatio(2.05f))
        Canvas(Modifier.matchParentSize().clipToBounds()) {
            val w = size.width; val h = size.height
            drawRect(Brush.verticalGradient(0f to cover.first(), 1f to cover.last()))
            if (route == "/podcasts" || route == "/history") {
                // Stacked warm waves — a sound-like motion for listening sections.
                cover.forEachIndexed { i, band ->
                    val y = h * (0.1f + i * 0.2f)
                    val amp = h * 0.16f
                    val path = Path().apply {
                        moveTo(0f, y)
                        cubicTo(w * .3f, y - amp, w * .52f, y + amp, w * .74f, y)
                        cubicTo(w * .88f, y - amp * .7f, w * .96f, y - amp, w, y - amp * .4f)
                        lineTo(w, h); lineTo(0f, h); close()
                    }
                    drawPath(path, band)
                }
            } else {
                // Horizontal bands behind a soft orbit — the applet's welcome motif, shrunk to a tile.
                val n = cover.size
                cover.forEachIndexed { i, band ->
                    drawRect(band, topLeft = Offset(0f, h * i / n), size = Size(w, h / n + 1f))
                }
                drawCircle(Color.White.copy(alpha = .18f), radius = h * .62f, center = Offset(w * .62f, h * .46f))
                drawCircle(Color(0x33140b08), radius = h * .62f, center = Offset(w * .62f, h * .46f), style = Stroke(width = h * .02f))
            }
            // A gentle floor grounds the art; the label carries its own scrim for contrast.
            drawRect(Brush.verticalGradient(.5f to Color.Transparent, 1f to Color(0x66140b08)))
        }
        // Place the scrim behind the text even when the label wraps.
        Label(label, Modifier.align(Alignment.BottomStart).padding(10.dp).clip(RoundedCornerShape(Corner))
            .background(Brush.verticalGradient(listOf(Color(0x9e140b08), Color(0xdb140b08))))
            .padding(horizontal = 9.dp, vertical = 5.dp),
            15, Color.White, FontWeight.Bold)
    }
}

// Handcrafted warm cover palettes, one per browse destination. Band order runs top to bottom.
private val covers = mapOf(
    "/charts" to listOf(Color(0xff8a5324), Color(0xffb5672e), Color(0xff5a1530), Color(0xffc9824a), Color(0xff7a3b1e)),
    "/new_releases" to listOf(Color(0xffa9825e), Color(0xffd8b58c), Color(0xffeedcc2), Color(0xffc49a72), Color(0xff8a5f3e)),
    "/moods_and_genres" to listOf(Color(0xff8f6a1c), Color(0xffb98a2e), Color(0xffd7b45e), Color(0xffa5722f), Color(0xff5c3a16)),
    "/podcasts" to listOf(Color(0xff7a2420), Color(0xffb14a26), Color(0xffd77a34), Color(0xff8e2f52), Color(0xffc0592a)),
    "/history" to listOf(Color(0xff4e2c3a), Color(0xff86504e), Color(0xffb57a5e), Color(0xff6a3540), Color(0xffa96a52)),
)
