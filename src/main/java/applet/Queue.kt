package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.contracts.*
import computer.nirvana.moksha.sdk.*
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

@Composable
fun UpNext(session: Session, id: String, player: Transport, close: () -> Unit, openPlayer: () -> Unit) {
    var rows by remember(session, id) { mutableStateOf<List<JSONObject>>(emptyList()) }
    LaunchedEffect(session, id) {
        val query = Query("player", "queue", emptyMap(), "account", emptyList(), "private")
        try {
            session.observeObjects(query, Bounds(0, 100)).use { subscription ->
                subscription.states.collect { state ->
                    rows = if (state is FeedState.Rows && !state.cached)
                        state.items.map { it.value }.filter { it.optString("id") == id }
                    else emptyList()
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { rows = emptyList() }
    }
    // Only inspect queue rows while this item’s sheet is visible.
    LaunchedEffect(session, id) {
        val args = JSONObject().put("action", "refreshQueue").put("id", id)
        while (true) {
            try {
                session.control("player", "transport", args, Arguments) { it == "true" }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { rows = emptyList() }
            kotlinx.coroutines.delay(1500)
        }
    }
    Column(Modifier.fillMaxWidth().fillMaxHeight(.76f).background(paper, RoundedCornerShape(24.dp)).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Label("Up next", Modifier.weight(1f), 22, weight = FontWeight.Bold)
            Action("Close", tone = Tone.PLAIN, action = close)
        }
        LazyColumn(Modifier.weight(1f)) {
            if (rows.isEmpty()) item {
                Label("Open the player to see the queue for this item.", Modifier.padding(vertical = 18.dp), color = muted)
            }
            itemsIndexed(rows, key = { _, row -> row.getString("token") }) { index, row ->
                val selected = row.optBoolean("selected")
                val tap = if (row.optBoolean("playable")) Modifier.clickable(onClickLabel = "Play this entry") {
                    player.command("queuePlay", entry = row)
                } else Modifier
                Column(Modifier.fillMaxWidth().then(tap).padding(vertical = 10.dp)) {
                    Label(if (selected) "Now playing" else (index + 1).toString(), color = if (selected) accent else muted, size = 12)
                    Label(row.optString("title"), weight = FontWeight.SemiBold, lines = 2)
                    Label(listOf(row.optString("artist"), row.optString("duration"))
                        .filter { it.isNotBlank() }.joinToString(" · "), size = 13, color = muted, lines = 1)
                }
                if (row.optBoolean("options")) Action("Options for item ${index + 1}", tone = Tone.PLAIN) {
                    player.command("queueMenu", entry = row, onAccepted = openPlayer)
                }
            }
        }
        if (player.error.isNotBlank()) Label(player.error, color = accent)
        if (player.track?.tabs?.contains("Up next") == true) {
            Action("Manage queue on site", Modifier.fillMaxWidth(), tone = Tone.MAIN) {
                player.command("tab", tab = "Up next", onAccepted = openPlayer)
            }
        } else Action("Open player", Modifier.fillMaxWidth(), tone = Tone.MAIN, action = openPlayer)
    }
}
