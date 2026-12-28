package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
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
        path == "/playlist" -> {
            val id = uri.getQueryParameters("list").singleOrNull() ?: return null
            if (!id.matches(Regex("(?:PL|OLAK5uy_|RD)[A-Za-z0-9_-]{8,100}"))) return null
            "/playlist?list=$id"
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

internal val discovery = listOf("Charts" to "/charts", "New releases" to "/new_releases",
    "Moods" to "/moods_and_genres", "Podcasts" to "/podcasts", "History" to "/history")

// The activity owns this only while the same verified account browses native pages.
class CatalogMemory {
    val artwork = Artwork()
    var searching by mutableStateOf(false)
    var voiceNotice by mutableStateOf("")
    var phrase by mutableStateOf("")
    var recent by mutableStateOf(emptyList<String>())
    var order by mutableStateOf("Site order")
        private set
    var grid by mutableStateOf(false)
        private set
    var collection by mutableStateOf("/library")
        private set

    private var preferences: android.content.SharedPreferences? = null
    private var libraryKey: String? = null

    // Save only fixed display choices. Search terms and row contents stay
    // in this foreground catalog and are discarded when its owner changes.
    fun restoreLibrary(prefs: android.content.SharedPreferences, profile: String, scope: String) {
        val key = "library.$profile.$scope"
        if (key == libraryKey) return
        preferences = prefs
        libraryKey = key
        val saved = LibraryChoices(prefs.all[key], collections.keys)
        collection = saved.collection
        order = saved.order
        grid = saved.grid
    }

    fun display(route: String = collection, sort: String = order, asGrid: Boolean = grid) {
        if (route == collection && sort == order && asGrid == grid) return
        if (route != "/library" && route !in collections) return
        collection = route
        order = sort
        grid = asGrid
        val key = libraryKey ?: return
        preferences?.edit()?.putString(key, "$route|$sort|" + if (asGrid) "grid" else "list")?.apply()
    }

    val libraryFilter = mutableStateOf("")
    private val positions = LinkedHashMap<String, Pair<String, Int>>()
    fun position(path: String) = positions[path]
    fun rememberPosition(path: String, list: LazyListState) {
        val anchor = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
        val key = anchor?.key as? String ?: return
        positions.remove(path)
        positions[path] = key to list.firstVisibleItemScrollOffset
        if (positions.size > 24) positions.remove(positions.keys.first())
    }
}

@Composable fun Catalog(session: Session, canShare: (String?) -> Boolean, memory: CatalogMemory, path: String, document: String, problem: String, navigate: (String) -> Unit, mood: (String, String) -> Unit, play: (String) -> Unit,
                        visit: () -> Unit, accounts: () -> Unit, transport: Transport?, playing: Boolean, starting: Boolean, playerUi: PlayerUi, cancelStart: () -> Unit, expand: () -> Unit) {
    val artwork = memory.artwork
    val library = path == "/library" || path in collections
    val pageFilter = remember(path, document) { mutableStateOf("") }
    var filter by if (library) memory.libraryFilter else pageFilter
    var filtering by remember(path, document) { mutableStateOf(filter.isNotBlank()) }
    val heading = collections[path] ?: when (path) {
        "/library" -> "Library"
        "/" -> "Home"
        "/charts" -> "Charts"
        "/new_releases" -> "New releases"
        "/podcasts" -> "Podcasts"
        "/explore" -> "Explore"
        "/history" -> "History"
        "/moods_and_genres" -> "Moods & genres"
        else -> if (path.startsWith("/search?")) "Results" else "Music"
    }
    var partial by remember(document) { mutableStateOf(false) }
    var rows by remember(document, path) { mutableStateOf<List<Item<JSONObject>>>(emptyList()) }
    var message by remember(document, path) { mutableStateOf("Loading music…") }
    var term by memory::phrase
    var searching by memory::searching
    val playlist = path.startsWith("/playlist?")
    val results = path.startsWith("/search?")
    val browse = path == "/explore" || path == "/podcasts" || path == "/moods_and_genres" ||
        path == "/new_releases" || path.startsWith("/new_releases/")
    var choosingOrder by remember(path, document) { mutableStateOf(false) }
    var section by remember(path, document) { mutableStateOf("") }
    var sort by remember(path, document) { mutableStateOf("Site order") }
    val order = if (library) memory.order else sort
    if (library) SideEffect { memory.display(route = path) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val list = rememberLazyListState()
    // Keep the original scroll anchor untouched when indices refer to filtered rows.
    val filteredList = remember(path, document) { LazyListState() }
    val pageScope = rememberCoroutineScope()
    val first = rows.firstOrNull()?.value
    val batch = first?.optInt("batch") ?: 0
    var paging by remember(document) { mutableStateOf(false) }
    var pageNotice by remember(document) { mutableStateOf("") }
    val ready = first != null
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
    DisposableEffect(activity, searching, filtering, choosingOrder) {
        val back = object : androidx.activity.OnBackPressedCallback(searching || filtering || choosingOrder) {
            override fun handleOnBackPressed() {
                when {
                    searching -> searching = false
                    choosingOrder -> choosingOrder = false
                    else -> { filter = ""; filtering = false }
                }
            }
        }
        activity?.onBackPressedDispatcher?.addCallback(back)
        onDispose { back.remove() }
    }
    fun search() {
        if (term.isNotBlank()) {
            val query = term.trim()
            memory.recent = (listOf(query) + memory.recent.filterNot { it.equals(query, true) }).take(12)
            term = ""
            focus.clearFocus()
            searching = false
            navigate("/search?q=" + Uri.encode(query))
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
        catch (_: Exception) { rows = emptyList(); message = "Music is unavailable. Try the website." }
    }
    val episodes = remember(rows, playlist) {
        EpisodePage(rows.mapNotNull { row ->
            val episode = row.value.optJSONObject("episode") ?: return@mapNotNull null
            if (playlist && row.value.optString("section") != "In this playlist") return@mapNotNull null
            EpisodeEntry(row.id, episode.optString("state"), episode.optString("date"))
        })
    }
    var episodeState by remember(document, path) { mutableStateOf("") }
    var newest by remember(document, path) { mutableStateOf(false) }
    val episodeView = newest || episodeState.isNotEmpty()
    val sections = remember(rows, results) {
        if (!results) emptyList() else rows.map { it.value.optString("section") }.filter(String::isNotBlank).distinct()
    }
    LaunchedEffect(sections) { if (section !in sections) section = "" }
    val matching = remember(rows, filter, section, playlist, episodeState, newest) {
        val needle = filter.trim()
        if (!episodeView && needle.isEmpty() && section.isEmpty()) return@remember rows
        val candidates = if (episodeView) {
            val byId = rows.associateBy { it.id }
            episodes.orderedIds(episodeState, newest).mapNotNull(byId::get)
        } else rows
        candidates.filter { row ->
            val item = row.value
            val inSection = section.isBlank() || item.optString("section") == section
            val member = !playlist || needle.isEmpty() || item.optString("section") == "In this playlist"
            inSection && member && (needle.isEmpty() || item.optString("title").contains(needle, true) ||
                item.optString("subtitle").contains(needle, true))
        }
    }
    val shown = remember(matching, newest, order, playlist) {
        if (newest || order == "Site order") return@remember matching
        val byId = matching.associateBy { it.id }
        val entries = matching.map { row ->
            val group = row.value.optString("section")
            val fixed = row.id == "detail" || playlist && group != "In this playlist"
            OrderEntry(row.id, group, if (fixed) null else row.value.optString("title"))
        }
        orderPage(entries, order).map(byId::getValue)
    }
    LaunchedEffect(filter, section, batch, newest, episodeState) {
        if (episodeView || filter.isNotBlank() || section.isNotBlank()) filteredList.scrollToItem(0)
    }
    // Preserve occurrences. Only the first contiguous service group becomes a shelf.
    val picks = remember(shown, path, batch, episodeView) {
        if (episodeView || path !in setOf("/", "/explore", "/new_releases", "/podcasts") || batch != 0) emptyList()
        else {
            val section = shown.firstOrNull()?.value?.optString("section")
            shown.take(8).takeWhile { it.value.optString("section") == section }
                .takeIf { group -> group.count { it.value.optString("image").isNotBlank() } >= 2 }.orEmpty()
        }
    }
    val featured = remember(picks) { picks.map { it.value } }
    val selection by remember(transport) {
        derivedStateOf { transport?.track?.takeUnless { it.pauseOnly }?.let { Selection(it.id, it.playing) } }
    }
    val rest = remember(shown, picks) { shown.drop(picks.size) }
    val grid = library && !episodeView && memory.grid && rest.all { it.value.optString("path").startsWith("/") }
    val filtered = episodeView || filter.isNotBlank() || section.isNotBlank()
    LaunchedEffect(memory, path, batch, ready) {
        if (!ready) return@LaunchedEffect
        val saved = if (batch == 0) memory.position(path) else null
        val keys = buildList {
            if (path == "/library") add("history")
            if (first.has("playlistDialog")) add("playlistDialog")
            if (picks.isNotEmpty()) add("featured")
            if (grid) rest.chunked(2).forEach { add("grid:" + it.first().id) }
            else rest.forEach { add(it.id) }
        }
        val index = saved?.let { keys.indexOf(it.first) } ?: -1
        if (index >= 0) list.scrollToItem(index, saved?.second ?: 0) else list.scrollToItem(0)
    }
    DisposableEffect(memory, path, batch, ready) {
        onDispose {
            if (ready && batch == 0) memory.rememberPosition(path, list)
        }
    }
    Column(Modifier.fillMaxSize()) {
        MusicHeader(if (searching) "Search" else heading, accounts) {
            filter = ""
            filtering = false
            choosingOrder = false
            searching = !searching
        }
        if (searching) {
            SearchPanel(memory, rows, { search() }, { destination ->
                searching = false
                navigate(destination)
            }, {
                searching = false
                memory.libraryFilter.value = it
                term = ""
                if (library) filtering = true else navigate(memory.collection)
            }, library) { (activity as? MainActivity)?.voiceSearch() }
            PlayerStrip(artwork, session, transport, problem, starting, playing, playerUi, cancelStart, expand, play)
            return@Column
        }
        if (path == "/") first?.optJSONArray("filters")?.let { chips ->
            if (chips.length() > 0) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Gutter),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (index in 0 until chips.length()) {
                    val chip = chips.getJSONObject(index)
                    val name = chip.getString("title")
                    Category(name, chip.optBoolean("selected")) { mood(chip.getString("token"), name) }
                }
            }
        }
        if (path == "/charts") Action("Choose country on website", Modifier.fillMaxWidth(), Tone.PLAIN, action = visit)
        if (results) first?.optJSONArray("scopes")?.let { scopes ->
            if (scopes.length() > 0) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Gutter),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (index in 0 until scopes.length()) {
                    val scope = scopes.getJSONObject(index)
                    val destination = scope.getString("path")
                    val selected = first.getString("route") == destination
                    Category(scope.getString("title"), selected) { if (!selected) navigate(destination) }
                }
            }
        }
        if (sections.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Category("All", section.isEmpty()) { section = "" }
                sections.forEach { name -> Category(name, section == name) { section = name } }
            }
        }
        if (episodeView || episodes.dated || episodes.states.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Gutter),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Label("Episodes on this page", size = 13, color = muted)
                if (newest || episodes.dated) Category("Newest first", newest) { choosingOrder = false; newest = !newest }
                for (state in (episodes.states + episodeState).distinct().filter { it.isNotEmpty() }) {
                    Category(state, episodeState == state) { episodeState = if (episodeState == state) "" else state }
                }
                if (episodeView) Action("Show all", tone = Tone.PLAIN) { episodeState = ""; newest = false }
            }
        }
        if (library || playlist || browse || path == "/history") {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Category(if (filtering) "Clear search" else "Find on page", filtering) {
                    filtering = !filtering
                    filter = ""
                }
                if (!newest) Category("Sort · $order", order != "Site order" || choosingOrder) {
                    choosingOrder = !choosingOrder
                }
                if (library) {
                    if (!episodeView) Category(if (memory.grid) "List view" else "Grid view") { memory.display(asGrid = !memory.grid) }
                    if (memory.grid || order != "Site order" || path != "/library" || filtering || episodeView) {
                        Action("Reset library view", tone = Tone.PLAIN) {
                            filter = ""
                            filtering = false
                            newest = false
                            episodeState = ""
                            choosingOrder = false
                            memory.display(sort = "Site order", asGrid = false)
                            if (path != "/library") navigate("/library")
                            else pageScope.launch { list.scrollToItem(0) }
                        }
                    }
                }
                if (playlist || path == "/history") Action("Manage on website", tone = Tone.PLAIN, action = visit)
            }
        }
        if (choosingOrder) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Gutter),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (choice in listOf("Site order", "A to Z", "Z to A")) {
                    Category(choice, choice == order) {
                        choosingOrder = false
                        if (library) memory.display(sort = choice) else sort = choice
                        (if (filtered) filteredList else list).requestScrollToItem(0)
                    }
                }
            }
        }
        if (library) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                Category("All", path == "/library") { navigate("/library") }
                collections.forEach { (route, name) -> Category(name, route == path) { navigate(route) } }
                Action(if (path == "/library/playlists") "Manage playlists on site" else "Open library on site",
                    tone = Tone.PLAIN, action = visit)
            }
        } else if (!results && !playlist && path != "/history") Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            discovery.forEach { (label, destination) ->
                Category(label, path == destination) {
                    if (path != destination) navigate(destination)
                    else pageScope.launch { list.scrollToItem(0) }
                }
            }
        }
        if (filtering && !searching) {
            BasicTextField(filter, { filter = it.take(120) },
                Modifier.fillMaxWidth().semantics { contentDescription = "Filter loaded page" }.clip(RoundedCornerShape(Corner)).background(surface).padding(14.dp),
                singleLine = true, textStyle = TextStyle(color = ink, fontFamily = Display, fontSize = 17.sp),
                decorationBox = { field -> if (filter.isEmpty()) Label("Filter this page by title or artist", color = muted); field() })
        }
        val refresh = Modifier.pullRefresh(path) { navigate(path) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().then(refresh), state = if (filtered) filteredList else list,
            contentPadding = if (picks.isEmpty()) PaddingValues(14.dp) else PaddingValues(vertical = 14.dp)) {
            if (batch > 0) item(key = "previous") {
                Action("Previous page", Modifier.fillMaxWidth(), enabled = !paging) { turn("back") }
            }
            if (path == "/library" && batch == 0) item(key = "history") { Action("Listening history", Modifier.fillMaxWidth()) { navigate("/history") } }
            if (rows.isEmpty()) item {
                if (message == "Loading music…") PendingRows()
                else Label(message, Modifier.padding(vertical = 24.dp), color = muted)
                if (message != "Loading music…") {
                    Action("Retry", Modifier.fillMaxWidth(), tone = Tone.MAIN) { navigate(path) }
                    Action("Open on website", Modifier.fillMaxWidth(), tone = Tone.PLAIN, action = visit)
                }
            }
            if (first?.has("playlistDialog") == true && !filtered) item(key = "playlistDialog") {
                SiteMenu(first, session, canShare, visit, playing, playlistDialog = true)
            }
            if (rows.isNotEmpty() && shown.isEmpty()) item {
                Label("No matches on this page", Modifier.padding(vertical = 16.dp), color = muted)
                Action("Show all") { filter = ""; filtering = false; section = ""; newest = false; episodeState = "" }
            }
            if (picks.isNotEmpty()) item(key = "featured") {
                var selected by remember(picks) { mutableStateOf<JSONObject?>(null) }
                // A shelf action belongs to the section, even when another title sorts first.
                CatalogActions(matching.first().value, play)
                Highlights(artwork, featured, selection,
                    { selected = if (selected === it) null else it }) {
                    val route = it.getString("path")
                    if (route.startsWith("/watch?")) play(route) else navigate(route)
                }
                selected?.let { song ->
                    SiteMenu(song, session, canShare, visit, playing)
                    val link = shareAddress(song.getString("path"))
                    if (activity != null && link != null) key(link) { ShareLink(session,canShare,link,activity) }
                    song.optJSONArray("credits")?.let { credits ->
                        for (i in 0 until credits.length()) {
                            val credit = credits.getJSONObject(i)
                            Action(credit.getString("title"), Modifier.fillMaxWidth(), tone = Tone.PLAIN) {
                                navigate(credit.getString("path"))
                            }
                        }
                    }
                }
            }
            if (grid) {
                items(rest.chunked(2), key = { "grid:" + it.first().id }) { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        pair.forEach { entry ->
                            val item = entry.value
                            val target = item.getString("path")
                            Column(Modifier.weight(1f).clickable {
                                if (target.startsWith("/watch?")) play(target) else navigate(target)
                            }.padding(vertical = 10.dp)) {
                                artwork.Cover(item.optString("image"), Modifier.fillMaxWidth().aspectRatio(1f))
                                Label(item.optString("title"), Modifier.padding(top = 6.dp), weight = FontWeight.Bold, lines = 2)
                                Label(item.optString("subtitle"), color = muted, size = 13, lines = 2)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else itemsIndexed(rest, key = { _, row -> row.id }) { index, entry ->
                val item = entry.value
                if (entry.id == "empty") {
                    Blank(item.getString("title")) {
                        Action("Search", tone = Tone.MAIN) { searching = true }
                    }
                    return@itemsIndexed
                }
                if (entry.id == "empty-songs") {
                    Label("No songs saved yet", Modifier.padding(vertical = 24.dp), weight = FontWeight.SemiBold)
                    Action("Explore music", tone = Tone.MAIN) { navigate("/explore") }
                    return@itemsIndexed
                }
                if (entry.id == "detail") {
                    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        artwork.Cover(item.optString("image"), Modifier.size(116.dp)
                            .then(if (path.startsWith("/channel/") || path.startsWith("/@")) Modifier.clip(CircleShape) else Modifier))
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Label(item.optString("title"), size = 23, weight = FontWeight.Bold, lines = 3)
                            val summary = item.optString("subtitle")
                            if (summary.isNotBlank()) Label(summary, color = muted, size = 14, lines = 3)
                        }
                    }
                    val description = item.optString("description")
                    if (description.isNotBlank()) {
                        var full by remember(entry.id, description) { mutableStateOf(false) }
                        Label(description, Modifier.padding(bottom = 6.dp), color = muted,
                            lines = if (full) Int.MAX_VALUE else 3)
                        if (description.length > 100) Action(if (full) "Show less" else "Read more", tone = Tone.PLAIN) { full = !full }
                    }
                    CatalogActions(item, play)
                    val share = shareAddress(path)
                    if (share != null && activity != null) ShareLink(session, canShare, share, activity)
                    if (item.has("menu")) SiteMenu(item, session, canShare, visit, playing)
                    Action(if (path.startsWith("/playlist?")) "Open playlist on website" else "More on the website",
                        Modifier.fillMaxWidth().padding(bottom = 12.dp), action = visit)
                    return@itemsIndexed
                }
                val section = item.optString("section")
                if (index == 0 && picks.isNotEmpty() && section == picks[0].value.optString("section"))
                    Label("More picks", Modifier.padding(start=14.dp,top = 18.dp,bottom = 10.dp),21,weight=FontWeight.Bold)
                else if (section.isNotBlank() && rest.getOrNull(index - 1)?.value?.optString("section") != section)
                    Label(section, Modifier.semantics { heading() }.padding(start=if (picks.isEmpty()) 0.dp else 14.dp, top = 18.dp, bottom = 10.dp), 21, weight = FontWeight.Bold)
                CatalogActions(matching[index + picks.size].value, play)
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
                    item.has("episode") -> "Episode"
                    target.startsWith("/podcast") -> "Podcast"
                    target.startsWith("/playlist") -> "Playlist or show"
                    else -> "Open"
                }
                val credits = item.optJSONArray("credits")
                val link = remember(target) { shareAddress(target) }
                var expanded by remember(document, entry.id, target) { mutableStateOf(false) }
                Box(Modifier.padding(horizontal = if (picks.isEmpty()) 0.dp else 14.dp)) { MusicRow(item, artwork, kind, item.has("menu") || link != null || (credits != null && credits.length() > 0),
                    expanded, { expanded = !expanded }, matchesSong(item,selection)) {
                    if (target.startsWith("/watch?")) play(target) else navigate(target)
                } }
                item.optJSONObject("episode")?.optString("resume")?.takeIf { it.isNotBlank() }?.let { resume ->
                    Action("Resume episode", Modifier.semantics {
                        contentDescription = "Resume " + item.optString("title")
                    }, tone = Tone.PLAIN) { play(resume) }
                }
                if (expanded) SiteMenu(item, session, canShare, visit, playing)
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
                Action("More on the website", Modifier.fillMaxWidth(), action = visit)
            }
        }
        PlayerStrip(artwork, session, transport, problem, starting, playing, playerUi, cancelStart, expand, play)
    }
}

@Composable internal fun MusicTabs(path: String, navigate: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(paper).padding(vertical = 4.dp)) {
        for ((icon, route) in listOf(Symbol.Home to "/", Symbol.Explore to "/explore", Symbol.Search to "search", Symbol.Library to "/library")) {
            val active = route == path || route == "/library" && path.startsWith("/library/") ||
                route == "search" && path.startsWith("/search?")
            val color = if (active) accent else muted
            Column(Modifier.weight(1f).semantics { selected = active }
                .clickable(role = Role.Tab) { if (path != route) navigate(route) }
                .padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Mark(icon, color, 22)
                Label(icon.name, Modifier.padding(top = 3.dp), 12, color, weight = if (active) FontWeight.Bold else FontWeight.Medium)
            }
        }

    }
}

// Retain only the requested surface. Metadata, menu actions, queue entries and
// filters are rebuilt under fresh proof. Never persist this through recreation.
class PlayerUi {
    var expanded by mutableStateOf(false)
    var queue by mutableStateOf(false)
    var options by mutableStateOf(false)
    val open get() = expanded || queue || options
    fun close() { expanded = false; queue = false; options = false }
}

@Composable internal fun CheckingPlayer(ui: PlayerUi, pause: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = ui::close) {
        Column(Modifier.fillMaxWidth().background(card, RoundedCornerShape(Corner)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Label("Checking playback…", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 20)
            Action("Pause", Modifier.fillMaxWidth(), Tone.MAIN, action = pause)
            Action("Collapse player", Modifier.fillMaxWidth(), Tone.PLAIN, action = ui::close)
        }
    }
}

@Composable private fun PlayerStrip(
    artwork: Artwork, session: Session, transport: Transport?, problem: String, starting: Boolean, playing: Boolean,
    ui: PlayerUi, cancelStart: () -> Unit, expand: () -> Unit, play: (String) -> Unit,
) {
    var queueOpen by ui::queue
    var expanded by ui::expanded
    var options by ui::options
    val active = transport?.track
    val notice = transport?.error?.takeIf { it.isNotBlank() } ?: problem
    if (notice.isNotBlank()) Label(notice, Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(12.dp), color = accent)
    if (starting) {
        Row(Modifier.fillMaxWidth().background(card).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("Starting playback…", Modifier.weight(1f))
            if (playing) Tool(Symbol.Pause) { transport?.command("pause") }
            Action("Cancel", tone = Tone.PLAIN, action = cancelStart)
        }
    } else if (playing && active != null && !active.pauseOnly) {
        if (notice.isNotBlank()) Action("Open website player", Modifier.fillMaxWidth(), Tone.PLAIN, action = expand)
        CompactPlayer(artwork, active, { expanded = true }, { queueOpen = true }) {
            transport.command(if (active.playing) "pause" else "play")
        }
        var panel by remember(active.id, expanded) { mutableStateOf<String?>(null) }
        if (expanded) androidx.compose.ui.window.Dialog(onDismissRequest = {
            if (panel != null) panel = null else expanded = false
        },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false)) {
            Themed(Classic) {
                val tabName = panel
                if (tabName != null) {
                    key(active.id, tabName) {
                        PlayerPanel(session, transport, active, tabName, { panel = null },
                            { panel = null; expanded = false; expand() }, play)
                    }
                } else PlayingScreen(artwork, active, notice, { expanded = false }, { queueOpen = true }, { options = true },
                    { tab -> transport.command("tab", tab = tab, onAccepted = { panel = tab }) },
                    { transport.command(it) },
                    { if (transport.track?.id == active.id) transport.command("seek", it) })
            }
        }
        if (options) androidx.compose.ui.window.Dialog(onDismissRequest = { options = false }) {
            PlaybackOptions(active, transport, { options = false }, { options = false; expanded = false; expand() })
        }
        if (queueOpen) androidx.compose.ui.window.Dialog(onDismissRequest = { queueOpen = false }) {
            UpNext(artwork, session, active.id, transport, { queueOpen = false }, { queueOpen = false; expanded = false; expand() })
        }
    } else if (playing) {
        if (active?.ad == true || active?.failed == true) LaunchedEffect(ui) { ui.close() }
        else if (ui.open) CheckingPlayer(ui) { transport?.command("pause") }
        Row(Modifier.fillMaxWidth().background(card).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (active?.ad == true) Column(Modifier.weight(1f)) {
                val promo = active.promo
                val label = promo?.sequence.orEmpty().ifBlank { "Advertisement" }
                Label(label, weight = FontWeight.Bold, lines = 1)
                if (promo != null && promo.sponsor.isNotBlank()) Label(promo.sponsor, color = muted, size = 13, lines = 1)
                if (promo != null && promo.countdown.isNotBlank()) Label(promo.countdown, size = 13)
                if (!promo?.token.isNullOrEmpty()) Action("Skip ad") { transport.command("skipAd") }
                Action("Ad controls on website", tone = Tone.PLAIN, action = expand)
            } else Column(Modifier.weight(1f)) {
                Label(if (active?.failed == true) "Playback failed" else "Checking playback…", color = muted)
                if (notice.isNotBlank() || active?.failed == true) Action("Open website player", tone = Tone.PLAIN, action = expand)
            }
            Tool(Symbol.Pause) { transport?.command("pause") }
            Action("Stop", tone = Tone.PLAIN, action = cancelStart)
        }
    }
}

@Composable private fun SiteMenu(item: JSONObject, session: Session, current: (String?) -> Boolean, visit: () -> Unit, playing: Boolean, playlistDialog: Boolean = false) {
    val dialog = if (playlistDialog) item.optJSONObject("playlistDialog") else null
    val token = (dialog?.optString("token") ?: item.optString("menu")).takeIf { it.isNotBlank() } ?: return
    val scope = rememberCoroutineScope()
    var busy by remember(token) { mutableStateOf(false) }
    var failed by remember(token) { mutableStateOf(false) }
    if (playing) Label("Opening the website stops playback.", color = muted, size = 13)
    val label = dialog?.optString("label")
    if (dialog != null) Label("Review privacy and collaboration before saving.", size = 13, color = muted)
    val actionLabel = when {
        label != null -> "$label on website"
        item.optString("path") == item.optString("route") -> "Playlist options on website"
        else -> "Open item menu on website"
    }
    Action(actionLabel, Modifier.fillMaxWidth(), enabled = !busy) {
        busy = true
        scope.launch {
            try {
                val owner = session.accountScope("main")
                if (!current(owner)) return@launch
                val args = JSONObject().put("document", item.getString("documentKey")).put("route", item.getString("route"))
                    .put("path", item.getString("path")).put("title", item.getString("title")).put("token", token)
                if (label != null) args.put("label", label)
                val action = if (dialog == null) "openRowMenu" else "openPlaylistDialog"
                val accepted = session.control("main", action, args, Arguments) { it == "true" }
                if (accepted && current(owner)) visit() else failed = true
            } catch (_: ClientFailure) {
                failed = true
            } finally { busy = false }
        }
    }
    if (failed) Label("This item changed. Refresh the page to check its menu.", color = accent)
}

@Composable private fun ShareLink(session: Session, canShare: (String?) -> Boolean, address: String, activity: androidx.activity.ComponentActivity) {
    val scope = rememberCoroutineScope()
    var notice by remember(address) { mutableStateOf("") }
    var checking by remember(address) { mutableStateOf(false) }
    if (address.contains("/playlist?list=PL")) {
        Label("Anyone with the link can open an unlisted playlist.", Modifier.padding(horizontal = Gutter), size = 13, color = muted)
    }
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

@Composable private fun CatalogActions(item: JSONObject, play: (String) -> Unit) {
    val actions = item.optJSONArray("actions") ?: return
    if (actions.length() == 0) return
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (index in 0 until actions.length()) {
            val action = actions.getJSONObject(index)
            Action(action.getString("title"), tone = if (index == 0) Tone.MAIN else Tone.SOFT) {
                play(action.getString("path"))
            }
        }
    }
}

@Composable internal fun MusicRow(item: JSONObject, artwork: Artwork, kind: String, links: Boolean,
    expanded: Boolean, toggle: () -> Unit, current: Boolean = false, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().combinedClickable(onClickLabel = kind, onClick = choose,
        onLongClick = if (links) toggle else null, onLongClickLabel = if (links) "Show options" else null).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val number = item.optString("number")
        if (number.isNotEmpty()) Label(number, Modifier.widthIn(min = 26.dp).padding(end = 6.dp), color = muted, size = 13, mono = true)
        artwork.Cover(item.optString("image"),Modifier.size(54.dp).then(if (kind == "Artist or profile") Modifier.clip(CircleShape) else Modifier))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Label(item.optString("title"), color = if (current) accent else ink, weight = FontWeight.SemiBold, lines = 2)
            val episode = item.optJSONObject("episode")
            val progress = episode?.optString("progress").orEmpty()
            val subtitle = item.optString("subtitle")
            val detail = if (progress.isBlank()) subtitle else subtitle.split(" · ")
                .filterNot { it.equals(progress, true) }.joinToString(" · ")
            Label(if (kind == "Play") detail.ifBlank { "Song" } else listOf(kind, detail).filter { it.isNotBlank() }.joinToString(" · "),
                size = 13, color = muted, lines = 1)
            if (episode != null) {
                val status = progress.ifBlank { episode.optString("state") }
                val info = listOf(status, episode.optString("date")).filter(String::isNotBlank)
                if (info.isNotEmpty()) Label(info.joinToString(" · "), size = 13, color = accent)
            }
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

private data class Selection(val id: String, val playing: Boolean)

private fun matchesSong(item: JSONObject, song: Selection?): Boolean {
    if (song == null) return false
    val path = item.optString("path")
    return path.startsWith("/watch?") && Uri.parse(path).getQueryParameter("v") == song.id
}

@Composable internal fun Category(name: String, current: Boolean = false, onGradient: Boolean = false, action: () -> Unit) {
    val shape = RoundedCornerShape(Corner)
    Box(Modifier.heightIn(min = 48.dp).semantics { selected = current }.clickable(role = Role.Button,onClick = action),
        contentAlignment = Alignment.Center) {
        Label(name,Modifier.clip(shape).background(if (current) accent else if (onGradient) line else surface)
            .then(if (current || onGradient) Modifier else Modifier.border(1.dp, line, shape))
            .padding(horizontal = 14.dp,vertical = 8.dp),14,if (current) onAccent else ink, FontWeight.Medium)
    }
}

@Composable internal fun PendingRows() {
    // Verification and catalog loads can last seconds. Keep placeholders still
    // while the renderer is doing the work, even when the tab changes twice.
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)
        .clearAndSetSemantics { contentDescription = "Loading music" }) {
        repeat(5) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                BoneShape(54.dp,54.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Bone(.7f)
                    Bone(.42f,size = 13)
                }
            }
        }
    }
}

@Composable private fun Highlights(artwork: Artwork, picks: List<JSONObject>, active: Selection?,
    links: (JSONObject) -> Unit, select: (JSONObject) -> Unit) {
    Label(picks.first().optString("section").ifBlank { "Listen now" }, Modifier.semantics { heading() }
        .padding(start = 14.dp, bottom = 12.dp), 23, weight = FontWeight.Bold)
    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(picks) { song ->
            val current = matchesSong(song,active)
            val playable = song.optString("path").startsWith("/watch?")
            val edge = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f) 168.dp else 160.dp
            Column(Modifier.width(edge).combinedClickable(onClickLabel = if (playable) "Play" else "Open",
                onClick = { select(song) }, onLongClick = if (playable) ({ links(song) }) else null)) {
                Box {
                    artwork.Cover(song.optString("image"), Modifier.size(edge))
                    if (playable) Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(36.dp)
                        .background(Color.Black.copy(alpha = .74f), CircleShape), Alignment.Center) {
                        if (current && active?.playing == true) Mark(Symbol.Playing, accent, 22) else Mark(Symbol.Play, Color.White, 20)
                    }
                }
                Row(Modifier.padding(top = 7.dp),verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Label(song.optString("title"), size = 15, color = if (current) accent else ink, weight = FontWeight.SemiBold, lines = 2)
                        Label(song.optString("subtitle"), size = 13, color = muted, lines = 1)
                    }
                    if (song.has("menu") || shareAddress(song.optString("path")) != null || (song.optJSONArray("credits")?.length() ?: 0) > 0)
                        Tool(Symbol.More,"Links for " + song.optString("title")) { links(song) }
                }
            }
        }
    }
}
