package applet

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val LIKED = "/playlist?list=LM"
private const val PLAYED = "/history"

/**
 * [open] is false while the account it was opened for is not certain. Then nothing typed, found or added is on screen.
 * Fills an own playlist from what the site suggests, liked songs, recent plays or a search.
 * [source] is the page the songs come from; empty stands for the playlist itself.
 */
@Composable internal fun AddPage(open: Boolean, name: String, source: String, page: Page?, trouble: String, adding: String?, added: Set<String>, close: () -> Unit,
                                 show: (String) -> Unit, retry: () -> Unit, add: (Entry) -> Unit) {
    var term by remember { mutableStateOf("") }
    val songs = remember(page, source) {
        page?.rows.orEmpty().filter { it.path.startsWith("/watch?") && it.menu.isNotEmpty() && (source.isNotEmpty() || it.section != "In this playlist") }.distinctBy { it.path }
    }
    // A playlist without suggestions starts with the liked songs.
    var offered by remember { mutableStateOf(source.isEmpty()) }
    LaunchedEffect(page != null) { if (source.isEmpty() && page != null && page.header != null && songs.isEmpty()) { offered = false; show(LIKED) } }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageBar(if (name.isEmpty()) "Add songs" else "Add to $name", close, close = true) { TextLink("Done", action = close) }
        Field(if (open) term else "", { if (open) term = it }, "Search songs", Modifier.padding(start = Gutter, end = Gutter, top = 12.dp, bottom = 6.dp), Symbol.Search, limit = 180,
            done = { if (open && term.isNotBlank()) show("/search?q=" + android.net.Uri.encode(term.trim())) }) {
            if (open && term.isNotEmpty()) Tool(Symbol.Close, "Clear", tint = muted) { term = ""; if (source.startsWith("/search")) show(LIKED) }
        }
        if (open) ChipRow(Modifier.padding(vertical = 6.dp)) {
            fun pick(address: String) { term = ""; if (address != source) show(address) }
            if (offered) item { Chip("Suggested", source.isEmpty()) { pick("") } }
            item { Chip("Liked", source == LIKED) { pick(LIKED) } }
            item { Chip("Recently played", source == PLAYED) { pick(PLAYED) } }
            if (source.startsWith("/search")) item { Chip("Results", true) { } }
        }
        Swap(page != null || trouble.isNotEmpty(), Modifier.weight(1f)) { ready ->
            if (!ready) Loading { SongBones(8) }
            else if (page == null) Note("These songs didn’t load.", Modifier.padding(Gutter)) { TextLink("Try again", action = retry) }
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (songs.isEmpty()) item("none") {
                    Label("No songs here. Try a search.", Modifier.padding(Gutter), color = muted)
                }
                items(songs, { it.id }) { song ->
                    val done = song.path in added
                    val busy = adding == song.id
                    Row(Modifier.animateItem().fillMaxWidth().clickable(enabled = open && !done && adding == null, onClickLabel = "Add", role = Role.Button) { add(song) }
                        .semantics { stateDescription = if (done) "Added" else if (busy) "Adding" else "Not added" }
                        .heightIn(min = 60.dp).padding(start = Gutter, top = 7.dp, bottom = 7.dp, end = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Cover(song.image, Modifier.size(50.dp))
                        Column(Modifier.weight(1f)) {
                            Label(song.title, weight = FontWeight.Medium, lines = 1)
                            if (song.subtitle.isNotEmpty()) Label(song.subtitle, Modifier.padding(top = 1.dp), 13, muted, lines = 1)
                        }
                        AnimatedContent(if (done) Symbol.Check else Symbol.Plus, transitionSpec = {
                            (fadeIn(Motion.quick()) + scaleIn(Motion.quick(), .7f)) togetherWith fadeOut(Motion.press())
                        }, label = "added") { mark -> Box(Modifier.size(48.dp), Alignment.Center) { Mark(mark, if (busy) edge else accent, 20) } }
                    }
                }
            }
        }
    }
}
