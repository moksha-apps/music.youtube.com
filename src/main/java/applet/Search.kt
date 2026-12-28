package applet

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    val suggestions = remember(query, rows, memory.recent) {
        if (query.isEmpty()) emptyList() else rows.asSequence().map { it.value.optString("title") }
            .filter { it.contains(query, true) && it !in memory.recent }.distinct().take(5).toList()
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(memory.phrase, { memory.phrase = it.take(180) },
            Modifier.weight(1f).semantics { contentDescription = "Search music" }.background(surface).padding(14.dp),
            singleLine = true, textStyle = TextStyle(color = ink, fontSize = 17.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            decorationBox = { field ->
                if (memory.phrase.isEmpty()) Label("Songs, artists, podcasts", color = muted)
                field()
            })
        Tool(Symbol.Microphone, "Voice search", press = voice)
        Action("Go", tone = Tone.MAIN, enabled = query.isNotEmpty(), action = submit)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(Gutter)) {
        if (query.isNotEmpty()) item {
            val label = if (library) "Search this library page" else "Search my last library page"
            Action(label, Modifier.fillMaxWidth()) { filter(query) }
        }
        if (memory.voiceNotice.isNotBlank()) item { Label(memory.voiceNotice, color = accent) }
        if (memory.recent.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Recent in this session", Modifier.weight(1f), weight = FontWeight.Bold)
                    Action("Clear", tone = Tone.PLAIN) { memory.recent = emptyList(); memory.phrase = "" }
                }
            }
            items(memory.recent.filter { it.contains(query, true) }, key = { it }) { phrase ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(phrase, Modifier.weight(1f).clickable {
                        memory.phrase = phrase
                        submit()
                    }.heightIn(min = 48.dp).padding(vertical = 12.dp))
                    Tool(Symbol.Close, "Forget $phrase") {
                        memory.recent = memory.recent - phrase
                        if (query.equals(phrase, true)) memory.phrase = ""
                    }
                }
            }
        }
        if (suggestions.isNotEmpty()) {
            item { Heading("On this page") }
            items(suggestions) { title ->
                Action(title, Modifier.fillMaxWidth(), Tone.PLAIN) { memory.phrase = title; submit() }
            }
        }
        item { Label("Browse", Modifier.padding(vertical = 12.dp), 18, weight = FontWeight.Bold) }
        items(discovery) { (title, path) ->
            Action(title, Modifier.fillMaxWidth().padding(vertical = 3.dp)) { browse(path) }
        }
    }
}

@Composable
internal fun GuestBrowser(open: (String) -> Unit, close: () -> Unit) {
    var query by remember { mutableStateOf("") }
    fun search() {
        if (query.isNotBlank()) open("/search?q=" + Uri.encode(query.trim()))
    }
    Label("Listen without an account", size = 22, weight = FontWeight.Bold)
    Label("Search and playback open on YouTube Music. Your library and saved playlists require sign-in.", color = muted)
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(query, { query = it.take(180) },
            Modifier.weight(1f).semantics { contentDescription = "Guest search" }.background(surface).padding(14.dp),
            singleLine = true, textStyle = TextStyle(color = ink, fontSize = 17.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            decorationBox = { field ->
                if (query.isEmpty()) Label("Songs, artists, podcasts", color = muted)
                field()
            })
        Action("Search", tone = Tone.MAIN, enabled = query.isNotBlank()) { search() }
    }
    Action("Open YouTube Music", Modifier.fillMaxWidth()) { open("/") }
    discovery.filterNot { it.second == "/history" }.forEach { (label, route) ->
        Action(label, Modifier.fillMaxWidth()) { open(route) }
    }
    Action("Back to profiles", Modifier.fillMaxWidth(), Tone.PLAIN, action = close)
}
