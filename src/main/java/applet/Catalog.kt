package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
import androidx.core.net.toUri
import computer.nirvana.moksha.contracts.*
import computer.nirvana.moksha.sdk.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import computer.nirvana.moksha.client.ClientFailure
import org.json.JSONObject

// Share only the item itself. Exclude queue context, search terms and tracking parameters.
private fun shareAddress(target: String): String? {
    val uri = Uri.parse(target)
    if (!uri.isRelative || uri.authority != null) return null
    val path = uri.encodedPath ?: return null
    val clean = when {
        path == "/watch" -> {
            val id = uri.getQueryParameters("v").singleOrNull() ?: return null
            if (!id.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
            "/watch?v=$id"
        }
        path.matches(Regex("/(?:channel/UC[A-Za-z0-9_-]{22}|podcast/[A-Za-z0-9_-]{11})")) -> path
        else -> return null
    }
    return "https://music.youtube.com$clean"
}

private val collections = linkedMapOf(
    "/library/playlists" to "Playlists",
    "/library/songs" to "Songs",
    "/library/albums" to "Albums",
    "/library/artists" to "Artists",
    "/library/podcasts" to "Podcasts",
    "/library/profiles" to "Profiles",
    "/library/subscriptions" to "Subscriptions",
    "/library/podcast_channels" to "Podcast channels",
)

private val discovery = listOf("Charts" to "/charts", "New releases" to "/new_releases",
    "Moods" to "/moods_and_genres", "Podcasts" to "/podcasts", "History" to "/history")

@Composable
private fun CollectionLinks(navigate: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        collections.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (route, label) ->
                    Action(label, Modifier.weight(1f)) { navigate(route) }
                }
            }
        }
        Action("Listening history", Modifier.fillMaxWidth(), tone = Tone.PLAIN) { navigate("/history") }
    }
}

// The activity owns this only while the same verified account browses native pages.
class CatalogMemory {
    val artwork = Artwork()
    private val positions = LinkedHashMap<String, Pair<Int, Int>>()
    fun position(path: String) = positions[path]
    fun rememberPosition(path: String, index: Int, offset: Int) {
        positions.remove(path)
        positions[path] = index to offset
        if (positions.size > 24) positions.remove(positions.keys.first())
    }
}

@Composable fun Catalog(session: Session, canShare: (String?) -> Boolean, memory: CatalogMemory, path: String, document: String, problem: String, navigate: (String) -> Unit, mood: (String, String) -> Unit, play: (String) -> Unit,
                        visit: () -> Unit, accounts: () -> Unit, transport: Transport?, playing: Boolean, starting: Boolean, cancelStart: () -> Unit, expand: () -> Unit) {
    val artwork = memory.artwork
    var filter by remember(path, document) { mutableStateOf("") }
    var filtering by remember(path, document) { mutableStateOf(false) }
    val library = path == "/library" || path in collections
    val heading = collections[path] ?: when (path) {
        "/library" -> "Library"
        "/explore" -> "Explore"
        "/history" -> "History"
        "/moods_and_genres" -> "Moods & genres"
        else -> if (path.startsWith("/search?")) "Results" else "Music"
    }
    var partial by remember(document) { mutableStateOf(false) }
    var rows by remember(document, path) { mutableStateOf<List<Item<JSONObject>>>(emptyList()) }
    var message by remember(document, path) { mutableStateOf("Loading music…") }
    var term by remember(path) { mutableStateOf(path.toUri().getQueryParameter("q").orEmpty()) }
    var searching by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    // Keep the original scroll anchor untouched when indices refer to filtered rows.
    val filteredList = remember(path, document) { LazyListState() }
    val pageScope = rememberCoroutineScope()
    val first = rows.firstOrNull()?.value
    val batch = first?.optInt("batch") ?: 0
    var paging by remember(document) { mutableStateOf(false) }
    var pageNotice by remember(document) { mutableStateOf("") }
    val ready = first != null
    LaunchedEffect(memory, path, batch, ready) {
        if (!ready) return@LaunchedEffect
        val restored = if (batch == 0) memory.position(path) else null
        val index = restored?.first ?: 0
        if (index < list.layoutInfo.totalItemsCount || index < rows.size) {
            list.scrollToItem(index, restored?.second ?: 0)
        } else list.scrollToItem(0)
    }
    DisposableEffect(memory, path, batch, ready) {
        onDispose {
            if (ready && batch == 0)
                memory.rememberPosition(path, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
    }
    fun turn(direction: String) {
        if (paging || first == null) return
        val args = JSONObject().put("document", document).put("route", first.optString("route"))
            .put("batch", batch).put("direction", direction)
        paging = true
        pageNotice = ""
        pageScope.launch {
            try {
                val previous = rows.lastOrNull()?.id
                val accepted = session.control("main", "pageCatalog", args, Arguments) { it == "true" }
                if (!accepted) pageNotice = "This list changed. Check the website for more."
                else {
                    val updated = kotlinx.coroutines.withTimeoutOrNull(4500) {
                        snapshotFlow { rows.lastOrNull()?.id }.first { it != null && it != previous }
                    }
                    if (updated == null) pageNotice = "No new entries appeared. Check the website for more."
                }
            } catch (_: ClientFailure) { pageNotice = "Could not load more entries." }
            finally { paging = false }
        }
    }
    val activity = androidx.compose.ui.platform.LocalContext.current as? androidx.activity.ComponentActivity
    DisposableEffect(activity, searching, filtering) {
        val back = object : androidx.activity.OnBackPressedCallback(searching || filtering) {
            override fun handleOnBackPressed() {
                if (searching) searching = false else { filter = ""; filtering = false }
            }
        }
        activity?.onBackPressedDispatcher?.addCallback(back)
        onDispose { back.remove() }
    }
    fun search() {
        if (term.isNotBlank()) {
            searching = false
            navigate("/search?q=" + Uri.encode(term.trim()))
        }
    }
    LaunchedEffect(document, path) {
        kotlinx.coroutines.delay(12000)
        if (rows.isEmpty() && message == "Loading music…") message = "This page is taking a while. Open it in YouTube Music or retry."
    }
    LaunchedEffect(session, document, path) {
        val requested = Uri.parse(path)
        fun matches(route: String): Boolean {
            if (route == path) return true
            val arrived = Uri.parse(route)
            if (requested.encodedPath != arrived.encodedPath) return false
            return requested.queryParameterNames.all {
                requested.getQueryParameters(it) == arrived.getQueryParameters(it)
            }
        }
        try {
            val query = Query("main", "catalog", emptyMap(), "account", emptyList(), "private")
            session.observeObjects(query, Bounds(0, 100)).use { sub ->
                sub.states.collect { state ->
                    when (state) {
                        is FeedState.Rows -> {
                            rows = state.items.filter {
                                !state.cached && it.value.optString("documentKey") == document &&
                                    matches(it.value.optString("route"))
                            }
                            partial = !state.complete || state.total > rows.size
                            message = "Open the website to see this selection."
                        }
                        is FeedState.Failed -> {
                            rows = emptyList()
                            message = "Could not load music. Try the website."
                        }
                        else -> rows = emptyList()
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "Music is unavailable. Try the website." }
    }
    val shown = remember(rows, filter) {
        val term = filter.trim()
        if (term.isEmpty()) rows else rows.filter {
            it.value.optString("title").contains(term, ignoreCase = true) ||
                it.value.optString("subtitle").contains(term, ignoreCase = true)
        }
    }
    LaunchedEffect(filter, batch) { if (filter.isNotBlank()) filteredList.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        MusicHeader(heading, accounts) {
            filter = ""
            filtering = false
            searching = !searching
        }
        if (searching) Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(term, { term = it.take(180) }, Modifier.weight(1f).background(surface).padding(14.dp),
                singleLine = true, textStyle = TextStyle(color = ink, fontSize = 17.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                decorationBox = { field -> if (term.isBlank()) Label("Songs, artists, podcasts", color = muted); field() })
            Action("Go", tone = Tone.MAIN) { search() }
        }
        if (library) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                if (path in collections && rows.isNotEmpty() && first?.optString("path") != "") {
                    Action(if (filtering) "Clear filter" else "Filter page") {
                        searching = false
                        filtering = !filtering
                        filter = ""
                    }
                }
                if (path != "/library") Action("All collections", tone = Tone.PLAIN) { navigate("/library") }
                if (path == "/library/artists") Action("Subscriptions") { navigate("/library/subscriptions") }
                if (path == "/library/podcasts") Action("Channels") { navigate("/library/podcast_channels") }
                Action(if (path == "/library/playlists") "Manage playlists on site" else "Open library on site",
                    tone = Tone.PLAIN, action = visit)
            }
        } else Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            discovery.forEach { (label, destination) ->
                Action(label, Modifier.semantics { selected = path == destination }, tone = if (path == destination) Tone.MAIN else Tone.SOFT) {
                    if (path != destination) navigate(destination)
                    else pageScope.launch { list.scrollToItem(0) }
                }
            }
        }
        if (filtering && !searching) {
            BasicTextField(filter, { filter = it.take(120) },
                Modifier.fillMaxWidth().semantics { contentDescription = "Filter loaded page" }.background(surface).padding(14.dp),
                singleLine = true, textStyle = TextStyle(color = ink, fontSize = 17.sp),
                decorationBox = { field -> if (filter.isEmpty()) Label("Filter this page by title or artist", color = muted); field() })
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = if (filter.isBlank()) list else filteredList,
            contentPadding = PaddingValues(14.dp)) {
            if (batch > 0) item(key = "previous") {
                Action("Previous page", Modifier.fillMaxWidth(), enabled = !paging) { turn("back") }
            }
            if (path == "/library" && batch == 0) item(key = "collections") { CollectionLinks(navigate) }
            if (rows.isEmpty() && (path != "/library" || message != "Open the website to see this selection.")) item {
                Label(message, Modifier.padding(vertical = 24.dp), color = muted)
                if (message != "Loading music…") {
                    Action("Open this page", Modifier.fillMaxWidth(), tone = Tone.MAIN, action = visit)
                    Action("Retry", Modifier.fillMaxWidth(), tone = Tone.PLAIN) { navigate(path) }
                }
            }
            if (rows.isNotEmpty() && shown.isEmpty()) item {
                Label("No matches on this page", Modifier.padding(vertical = 16.dp), color = muted)
                Action("Show all") { filter = ""; filtering = false }
            }
            if (path == "/" && batch == 0 && shown.size >= 3) item(key = "featured") {
                val picks = shown.map { it.value }.filter { it.optString("path").startsWith("/watch?") && it.optString("image").isNotBlank() }.take(8)
                if (picks.size >= 3) Highlights(artwork, picks) { play(it.getString("path")) }
            }
            itemsIndexed(shown, key = { _, row -> row.id }) { index, entry ->
                val item = entry.value
                if (entry.id == "empty-songs") {
                    Label("No songs saved yet", Modifier.padding(vertical = 24.dp), weight = FontWeight.SemiBold)
                    Action("Explore music", tone = Tone.MAIN) { navigate("/explore") }
                    return@itemsIndexed
                }
                if (entry.id == "detail") {
                    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        artwork.Cover(item.optString("image"))
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Label(item.optString("title"), size = 23, weight = FontWeight.Bold, lines = 3)
                            val summary = item.optString("subtitle")
                            if (summary.isNotBlank()) Label(summary, color = muted, size = 14, lines = 3)
                        }
                    }
                    Action(if (path.startsWith("/playlist?")) "Playlist options on site" else "More on YouTube Music",
                        Modifier.fillMaxWidth().padding(bottom = 12.dp), action = visit)
                    return@itemsIndexed
                }
                val section = item.optString("section")
                if (section.isNotBlank() && shown.getOrNull(index - 1)?.value?.optString("section") != section)
                    Label(section, Modifier.semantics { heading() }.padding(top = 18.dp, bottom = 10.dp), 21, weight = FontWeight.Bold)
                val target = item.getString("path")
                if (target.startsWith("mood:")) {
                    val label = item.getString("title")
                    Action(label, Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        mood(target.removePrefix("mood:"), label)
                    }
                    return@itemsIndexed
                }
                val kind = when {
                    target.startsWith("/watch?") -> "Play"
                    target.startsWith("/channel/") || target.startsWith("/@") -> "Artist or profile"
                    target.startsWith("/podcast") -> "Podcast"
                    target.startsWith("/playlist") -> "Playlist or show"
                    else -> "Open"
                }
                val credits = item.optJSONArray("credits")
                val link = remember(target) { shareAddress(target) }
                var expanded by remember(document, entry.id, target) { mutableStateOf(false) }
                MusicRow(item, artwork, kind, link != null || (credits != null && credits.length() > 0),
                    expanded, { expanded = !expanded }) {
                    if (target.startsWith("/watch?")) play(target) else navigate(target)
                }
                if (expanded && link != null && activity != null) {
                    key(entry.id, link) { ShareLink(session, canShare, link, activity) }
                }
                if (expanded && credits != null) {
                    for (i in 0 until credits.length()) {
                        val credit = credits.getJSONObject(i)
                        val destination = credit.getString("path")
                        val title = credit.getString("title")
                        Action(title, Modifier.fillMaxWidth(), tone = Tone.PLAIN) { navigate(destination) }
                    }
                }
            }
            if (partial && rows.isNotEmpty() && rows.first().id != "empty-songs") item(key = "continuation") {
                if (first?.optBoolean("more") == true) {
                    Action("Next page", Modifier.fillMaxWidth(), tone = Tone.MAIN, enabled = !paging) { turn("next") }
                } else if (first?.optBoolean("continuation") == true) {
                    Action("Load more", Modifier.fillMaxWidth(), tone = Tone.MAIN, enabled = !paging) { turn("more") }
                }
                Label(if (paging) "Loading…" else pageNotice.ifEmpty { "Showing the items loaded so far." },
                    Modifier.padding(vertical = 12.dp), color = muted)
                Action("More on YouTube Music", Modifier.fillMaxWidth(), action = visit)
            }
        }
        PlayerStrip(artwork, session, transport, problem, starting, playing, cancelStart, expand)
    }
}

@Composable internal fun MusicTabs(path: String, navigate: (String) -> Unit, visit: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().background(paper).padding(vertical = 4.dp)) {
        for ((icon, route) in listOf(Symbol.Home to "/", Symbol.Explore to "/explore", Symbol.Library to "/library")) {
            val active = route == path || route == "/library" && path.startsWith("/library/")
            val color = if (active) ink else muted
            Column(Modifier.weight(1f).semantics { selected = active }
                .clickable(role = Role.Tab) { if (path != route) navigate(route) }
                .padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Mark(icon, if (active) accent else color, 22)
                Label(icon.name, Modifier.padding(top = 3.dp), 12, color, weight = FontWeight.Medium)
            }
        }
        if (visit != null) Tool(Symbol.Site, "Open website", tint = muted, press = visit)
    }
}

@Composable private fun PlayerStrip(
    artwork: Artwork, session: Session, transport: Transport?, problem: String, starting: Boolean, playing: Boolean,
    cancelStart: () -> Unit, expand: () -> Unit,
) {
    var queueOpen by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val active = transport?.track
    var options by remember(active?.id) { mutableStateOf(false) }
    val notice = transport?.error?.takeIf { it.isNotBlank() } ?: problem
    if (notice.isNotBlank()) Label(notice, Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(12.dp), color = accent)
    if (starting) {
        Row(Modifier.fillMaxWidth().background(card).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("Starting playback…", Modifier.weight(1f))
            Action("Cancel", tone = Tone.PLAIN, action = cancelStart)
        }
    } else if (playing && active != null && !active.pauseOnly) {
        CompactPlayer(artwork, active, { expanded = true }, { queueOpen = true }) {
            transport.command(if (active.playing) "pause" else "play")
        }
        if (expanded) androidx.compose.ui.window.Dialog(onDismissRequest = { expanded = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false)) {
            PlayingScreen(artwork, active, notice, { expanded = false }, { queueOpen = true }, { options = true },
                { expanded = false; expand() }, { transport.command(it) },
                { if (transport.track?.id == active.id) transport.command("seek", it) },
                { tab -> transport.command("tab", tab = tab, onAccepted = { expanded = false; expand() }) })
        }
        if (options) androidx.compose.ui.window.Dialog(onDismissRequest = { options = false }) {
            PlaybackOptions(active, transport, { options = false }, { options = false; expanded = false; expand() })
        }
        if (queueOpen) androidx.compose.ui.window.Dialog(onDismissRequest = { queueOpen = false }) {
            UpNext(session, active.id, transport, { queueOpen = false }, { queueOpen = false; expanded = false; expand() })
        }
    } else if (playing) {
        Row(Modifier.fillMaxWidth().background(card).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Action(if (active?.ad == true) "Ad controls on website" else "Open website player", Modifier.weight(1f), action = expand)
            Action("Stop", tone = Tone.PLAIN, action = cancelStart)
        }
    } else LaunchedEffect(Unit) { expanded = false; queueOpen = false; options = false }
}

@Composable private fun ShareLink(session: Session, canShare: (String?) -> Boolean, address: String, activity: androidx.activity.ComponentActivity) {
    val scope = rememberCoroutineScope()
    var notice by remember(address) { mutableStateOf("") }
    var checking by remember(address) { mutableStateOf(false) }
    Action("Share link…", Modifier.fillMaxWidth(), enabled = !checking) {
        notice = ""
        checking = true
        scope.launch {
            try {
                val owner = session.accountScope("main")
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (!canShare(owner) || !activity.hasWindowFocus()) {
                    notice = "Check the active account and try again."
                    return@launch
                }
                val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, address)
                activity.startActivity(android.content.Intent.createChooser(send, "Share music link"))
            } catch (_: ClientFailure) {
                notice = "Could not verify this account."
            } catch (_: android.content.ActivityNotFoundException) {
                notice = "No sharing apps available."
            } finally { checking = false }
        }
    }
    if (notice.isNotEmpty()) Label(notice, color = muted)
}

@Composable internal fun MusicHeader(heading: String, accounts: () -> Unit, search: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).background(Color(0xffff2244), CircleShape), Alignment.Center) {
            Box(Modifier.size(21.dp).border(1.dp,Color.White,CircleShape), Alignment.Center) {
                Mark(Symbol.Play, Color.White, 14)
            }
        }
        Label(heading, Modifier.weight(1f).padding(start = 9.dp), if (heading.length > 9) 19 else 25, weight = FontWeight.Bold, lines = 2)
        Tool(Symbol.Search, press = search)
        Tool(Symbol.Accounts, press = accounts)
    }
}

@Composable internal fun MusicRow(item: JSONObject, artwork: Artwork, kind: String, links: Boolean,
    expanded: Boolean, toggle: () -> Unit, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = kind, onClick = choose).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        artwork.Cover(item.optString("image"))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Label(item.optString("title"), weight = FontWeight.SemiBold, lines = 2)
            val detail = item.optString("subtitle")
            Label(if (kind == "Play") detail.ifBlank { "Song" } else listOf(kind, detail).filter { it.isNotBlank() }.joinToString(" · "),
                size = 13, color = muted, lines = 1)
        }
        if (links) {
            // This action is always enabled and has no selection animation.
            Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .semantics {
                    contentDescription = "Links for " + item.optString("title")
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                }
                .clickable(role = Role.Button) { toggle() }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center) {
                Mark(if (expanded) Symbol.Collapse else Symbol.More)
            }
        }
    }
}

@Composable internal fun Highlights(artwork: Artwork, picks: List<JSONObject>, select: (JSONObject) -> Unit) {
    Label("Listen now", Modifier.semantics { heading() }.padding(bottom = 12.dp), 23, weight = FontWeight.Bold)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(picks) { song ->
            Column(Modifier.width(154.dp).clickable(onClickLabel = "Play") { select(song) }) {
                Box {
                    artwork.Cover(song.optString("image"), Modifier.size(154.dp))
                    Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(36.dp)
                        .background(Color.Black.copy(alpha = .74f), CircleShape), Alignment.Center) { Mark(Symbol.Play, Color.White, 20) }
                }
                Label(song.optString("title"), Modifier.padding(top = 7.dp), 15, weight = FontWeight.SemiBold, lines = 2)
                Label(song.optString("subtitle"), size = 13, color = muted, lines = 1)
            }
        }
    }
}
