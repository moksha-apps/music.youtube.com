package applet

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun PlayerPanel(
    session: Session, player: Transport, song: Track, name: String,
    close: () -> Unit, site: () -> Unit, play: (String) -> Unit,
) {
    val key = remember(session, song.id, name) { "${song.id}:$name:${UUID.randomUUID()}" }
    var entries by remember(key) { mutableStateOf(emptyList<JSONObject>()) }
    var delayed by remember(key) { mutableStateOf(false) }
    var failed by remember(key) { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shareIssue by remember(key) { mutableStateOf("") }
    var sharing by remember(key) { mutableStateOf(false) }

    LaunchedEffect(key) {
        delay(3500)
        delayed = true
    }
    LaunchedEffect(key) {
        val request = Query("player", "panel", mapOf("feedKey" to key), "account", emptyList(), "private")
        try {
            session.observeObjects(request, Bounds(0, 100)).use { watch ->
                watch.states.collect { state ->
                    failed = state is FeedState.Failed || state is FeedState.Closed
                    entries = if (state is FeedState.Rows && !state.cached)
                        state.items.map { it.value }.filter {
                            it.optString("id") == song.id && it.optString("name") == name
                        }
                    else emptyList()
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { entries = emptyList(); failed = true }
    }

    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    val current = entries.indices.singleOrNull { entries[it].optBoolean("current") }
    var follow by remember(key) { mutableStateOf(true) }
    LaunchedEffect(dragged) { if (dragged) follow = false }
    LaunchedEffect(current, follow) {
        if (follow && current != null) list.animateScrollToItem((current - 2).coerceAtLeast(0))
    }
    Column(Modifier.fillMaxSize().background(paper).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically) {
            Label(name, Modifier.weight(1f).semantics { heading() }, 22, weight = FontWeight.Bold)
            if (!follow && current != null) Action("Follow", tone = Tone.PLAIN) { follow = true }
            Action("Close", tone = Tone.PLAIN, action = close)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(Gutter)) {
            if (entries.isEmpty()) item {
                Label(when {
                    failed -> "Could not load this tab. Check the website player."
                    delayed -> "No visible content here. Check this tab on YouTube Music."
                    else -> "Loading $name…"
                }, color = muted)
            }
            itemsIndexed(entries) { index, row ->
                val text = row.getString("text")
                val detail = row.optString("detail")
                val path = row.optString("path")
                val selected = current == index
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (name == "Comments" && detail.isNotBlank()) Label(detail, size = 13, color = muted)
                        Label(text, size = if (name == "Lyrics") 20 else 16, color = if (selected) accent else ink,
                            weight = if (selected) FontWeight.Bold else FontWeight.Normal)
                        if (name == "Related" && detail.isNotBlank()) Label(detail, size = 13, color = muted)
                    }
                    val seconds = row.optLong("seconds", -1L)
                    if (name == "Details" && song.episode && seconds in 0L until song.duration) {
                        Tool(Symbol.Play, "Jump to ${timestamp(seconds)}") {
                            if (player.track?.id == song.id) player.command("seek", seconds)
                        }
                    }
                    if (path.startsWith("/watch?v=")) Tool(Symbol.Play, "Play $text") { play(path) }
                    if (name == "Lyrics") Action("Share", tone = Tone.PLAIN, enabled = !sharing) {
                        sharing = true
                        shareIssue = ""
                        scope.launch {
                            try {
                                val verified = player.canShare(song.id)
                                ensureActive()
                                if (verified && entries.getOrNull(index)?.optString("text") == text) {
                                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                                    context.startActivity(Intent.createChooser(send, "Share line"))
                                } else shareIssue = "The song changed. Check this line again."
                            } catch (_: ActivityNotFoundException) { shareIssue = "No sharing app available." }
                            finally { sharing = false }
                        }
                    }
                }
                if (name != "Lyrics") Divider()
            }
        }
        if (shareIssue.isNotEmpty()) Label(shareIssue, Modifier.padding(horizontal = Gutter), color = accent)
        Action(if (name == "Comments") "Sort or reply on website" else "Open $name on website",
            Modifier.fillMaxWidth(), tone = Tone.PLAIN, action = site)
        Row(Modifier.fillMaxWidth().background(card).padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically) {
            Label(song.title, Modifier.weight(1f), weight = FontWeight.Bold, lines = 2)
            Tool(if (song.playing) Symbol.Pause else Symbol.Play) {
                player.command(if (song.playing) "pause" else "play")
            }
            if ("next" in song.controls) Tool(Symbol.Next) { player.command("next") }
        }
    }
}
