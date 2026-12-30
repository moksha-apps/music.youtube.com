package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

private const val HINT = "Songs, artists, albums, podcasts"
private val browse = listOf(Triple("Moods and genres", "/moods_and_genres", Art.Orbit), Triple("Charts", "/charts", Art.Waves),
    Triple("New releases", "/new_releases", Art.Arcs), Triple("Podcasts", "/podcasts", Art.Bloom))

/** The search field at rest. It opens the typing page and looks the same there. */
@Composable private fun Resting(text: String, modifier: Modifier = Modifier, press: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().heightIn(min = 46.dp).clip(Square).background(card).border(1.dp, edge, Square)
        .clickable(role = Role.Button, onClickLabel = "Search", onClick = press).padding(start = 12.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Mark(Symbol.Search, muted, 20)
        Label(text.ifEmpty { HINT }, Modifier.weight(1f).padding(vertical = 11.dp), color = if (text.isEmpty()) muted else ink, lines = 1)
        trailing()
    }

/** The Search tab: what was searched here before, and ways in without a word. */
@Composable internal fun SearchHome(memory: CatalogMemory, list: LazyListState, face: String, shown: Boolean, type: () -> Unit, search: (String) -> Unit) {
    val host = LocalHost.current
    val clearing = over<Question>()
    Column(Modifier.fillMaxSize()) {
        TopBar("Search", face, divider = false)
        Divider()
        Resting("", Modifier.padding(start = Gutter, end = Gutter, top = 12.dp, bottom = 8.dp), type) {
            if (!host.guest) Tool(Symbol.Microphone, "Search by voice", tint = muted) { host.voice() }
        }
        Rows(Modifier.weight(1f), list, PaddingValues(top = 8.dp, bottom = 24.dp)) {
            if (shown && memory.voiceNotice.isNotEmpty()) item("voice") {
                Note(memory.voiceNotice, Modifier.padding(horizontal = Gutter, vertical = 8.dp)) { TextLink("Type instead", action = type) }
            }
            if (shown && memory.recent.isNotEmpty()) {
                item("recent") {
                    Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Eyebrow("Recent", Modifier.weight(1f))
                        TextLink("Clear") {
                            clearing.value = Question("Clear recent searches here?", "This empties the list on this phone. Your search history on YouTube stays as it is.", "Clear") { memory.forget() }
                        }
                    }
                }
                items(memory.recent.take(6), { "recent:$it" }) { phrase ->
                    PhraseRow(phrase, Symbol.Clock, Modifier.animateItem(), Symbol.Close, "Remove $phrase", { memory.forget(phrase) }) { search(phrase) }
                }
            }
            if (shown && !host.guest) item("history") {
                SheetRow("YouTube’s search history", Symbol.Clock, value = "In Settings", divider = false) { host.local(Local.Settings) }
            }
            item("browse") { Heading("Browse", Modifier.padding(bottom = 4.dp)) }
            items(browse.chunked(2), { it.first().first }) { pair ->
                Pairs(pair, Modifier.padding(bottom = 8.dp), 8) { (name, path, art), space ->
                    Box(space.give { host.open(path) }.heightIn(min = 72.dp).height(IntrinsicSize.Min), Alignment.BottomStart) {
                        Illustration(art, Modifier.matchParentSize(), seed = name.length)
                        Spacer(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x22140b08), Color(0xb3140b08)))))
                        Label(name, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), 14, Color.White, FontWeight.Bold)
                    }
                }
            }
        }
    }
    PageQuestion(clearing)
}

@Composable private fun PhraseRow(phrase: String, icon: Symbol, modifier: Modifier, end: Symbol, label: String, also: () -> Unit, press: () -> Unit) =
    Column(modifier) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = press).heightIn(min = 46.dp).padding(start = Gutter, end = 4.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Mark(icon, muted, 20)
            Label(phrase, Modifier.weight(1f).padding(vertical = 8.dp), weight = FontWeight.Medium, lines = 2)
            Tool(end, label, tint = muted, press = also)
        }
        Divider()
    }

/** What a search place is: the library's own results, or the way to them. The site offers the library only beside its public results. */
internal const val LIBRARY_RESULTS = "library"
internal const val LIBRARY_WANTED = "library wanted"

/** Typing. The bars step aside, and what is already on this phone answers first. With Library chosen, only rows from the library do. */
@Composable internal fun TypingPage(memory: CatalogMemory, around: List<Entry>, shown: Boolean, visit: Stay, close: () -> Unit, search: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    FocusOnce(focus, visit, shown)
    // Typed words belong to the account they were typed for. They wait, unseen, until it is certain again.
    val typed = if (shown) memory.phrase else ""
    val own = memory.mine && !LocalHost.current.guest
    val saved = if (shown) memory.saved else emptyList()
    val known = remember(around, saved, own) { if (own) saved else (around + saved).distinctBy { it.path } }
    val index = remember(known) { PageSuggestions(known.filter { it.path.startsWith("/") }.map { it.title } + known.flatMap { it.credits }.map { it.title }) }
    val query = typed.trim()
    val recent = if (shown) index.recentMatches(query, memory.recent) else emptyList()
    val found = if (shown) index.matching(query, recent) else emptyList()
    val direct = remember(known, query) {
        if (query.length < 2) emptyList() else known.filter { it.path.startsWith("/") && it.title.contains(query, true) }.distinctBy { it.path }.sortedBy { !it.person }.take(6)
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = Gutter, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Tool(Symbol.Back, "Back", press = close)
            Field(typed, { if (shown) memory.phrase = it }, HINT, Modifier.weight(1f), Symbol.Search, limit = 180, focus = focus, visit = visit,
                done = { if (query.isNotEmpty()) search(query) }) {
                if (typed.isNotEmpty()) Tool(Symbol.Close, "Clear", tint = muted) { memory.phrase = "" }
            }
        }
        if (shown && !LocalHost.current.guest) Scopes(memory.mine) { memory.mine = it }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            val lines = recent.take(if (query.isEmpty()) 10 else 3).map { it to Symbol.Clock } + found.map { it to Symbol.Search }
            items(lines, { "${it.second}:${it.first}" }) { (phrase, icon) ->
                PhraseRow(phrase, icon, Modifier.animateItem(), Symbol.MoveTop, "Put $phrase in the field", { memory.phrase = "$phrase " }) { search(phrase) }
            }
            if (direct.isNotEmpty()) {
                item("here") { Eyebrow(if (own) "In your library" else "Already on this phone", Modifier.padding(start = Gutter, top = 18.dp, bottom = 6.dp)) }
                items(direct, { "here:${it.path}" }) { if (it.path.startsWith("/watch?")) SongRow(it, Modifier.animateItem()) else PlaceRow(it, Modifier.animateItem()) }
            }
            if (lines.isEmpty() && query.isEmpty()) item("hint") {
                Label(if (own) "Type a song, an album or a person you saved." else "Type a song, a person or a line you remember.", Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 40.dp), 14, muted, align = TextAlign.Center)
            } else if (query.isNotEmpty()) item("go") {
                PhraseRow(if (own) "Search your library for “$query”" else "Search for “$query”", Symbol.Search, Modifier, Symbol.Right, "Search", { search(query) }) { search(query) }
            }
        }
    }
}

@Composable private fun Scopes(mine: Boolean, pick: (Boolean) -> Unit) = Column {
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        listOf(false to "YouTube Music", true to "Library").forEach { (own, name) ->
            val on = own == mine
            val tint = accent
            val level = androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "scope")
            Box(Modifier.weight(1f).selectable(on, role = Role.Tab) { pick(own) }.heightIn(min = 44.dp).drawBehind {
                val high = 2.dp.toPx()
                drawRect(tint, androidx.compose.ui.geometry.Offset(size.width * (1 - level.value) / 2, size.height - high),
                    androidx.compose.ui.geometry.Size(size.width * level.value, high))
            }, Alignment.Center) { Label(name, size = 14, color = if (on) accent else muted, weight = if (on) FontWeight.Bold else FontWeight.Medium, lines = 1) }
        }
    }
    Divider()
}

/** The kind of results a search shows, by the names that stand there while it loads. It outlasts the rows, which can be taken back at any time. */
@Stable internal class Kind {
    var name by mutableStateOf(KINDS.first())
        private set
    private var waiting = true
    /** The name to show without a certain account. A kind that only the library has would tell which side was searched. */
    val shape get() = name.ifEmpty { KINDS.first() }
    /** A kind without a place in the strip lights none of its chips. */
    fun choose(title: String) { name = KINDS.firstOrNull { it.equals(title, true) }.orEmpty() }
    /** What the site shows decides. The page before can still answer right after a press, so none chosen counts only for a page that was
     * away. The first rows can come before the kinds do, and they say nothing about what is chosen. */
    fun follow(page: Page?) {
        if (page == null) { waiting = true; return }
        if (page.filters.isEmpty()) return
        val chosen = page.filters.firstOrNull { it.selected }
        if (chosen != null) choose(chosen.title) else if (waiting) name = KINDS.first()
        waiting = false
    }
}

private val KINDS = listOf("All", "Songs", "Videos", "Artists", "Albums")

/** The kinds before the site shows its own. It takes no touch, and the chosen one stands where it can be read, also with large letters. */
@Composable private fun KindStrip(kind: String) = Layout({ KINDS.forEach { Chip(it, it == kind, press = null) } },
    Modifier.fillMaxWidth().padding(vertical = 6.dp).hushed(true).clipToBounds()) { chips, room ->
    val edge = Gutter.roundToPx()
    val gap = 8.dp.roundToPx()
    val placed = chips.map { it.measure(Constraints(maxHeight = room.maxHeight)) }
    val starts = placed.runningFold(edge) { at, chip -> at + chip.width + gap }
    val width = room.maxWidth
    val chosen = KINDS.indexOf(kind)
    // The same place the site's own strip slides to: far enough for the chosen one, and never past the last.
    val past = if (chosen < 0 || starts[chosen] + placed[chosen].width <= width - edge) 0
        else (starts[chosen] - edge).coerceAtMost((starts.last() - gap + edge - width).coerceAtLeast(0))
    layout(width, placed.maxOf { it.height }) { placed.forEachIndexed { at, chip -> chip.placeRelative(starts[at] - past, 0) } }
}

/** Results as the site groups them: the best match on a card, then a few of each kind. */
@Composable internal fun ResultBones() {
    repeat(8) { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 10.dp), Arrangement.spacedBy(12.dp)) {
            BoneShape(40.dp, 40.dp, shape = androidx.compose.foundation.shape.CircleShape)
            Column(Modifier.weight(1f)) { listOf(.4f + row % 3 * .1f, .85f, .6f).forEach { Bone(it, size = 11) } }
        }
        Divider()
    }
}

@Composable internal fun ResultsPage(phrase: String, page: Page?, trouble: String, list: LazyListState, mine: Boolean, edit: () -> Unit,
                                     scope: (Boolean) -> Unit, ended: Boolean = false, kind: String = KINDS.first(), choose: (String) -> Unit = {}) {
    val host = LocalHost.current
    Endless(list, page)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = Gutter, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Tool(Symbol.Back, "Back") { host.back() }
            Resting(phrase, Modifier.weight(1f), edit)
        }
        Divider()
        if (mine) Scopes(true, scope)
        Swap(page != null || trouble.isNotEmpty(), Modifier.weight(1f)) { ready ->
            if (!ready) {
                // The labels are the same for every search, so they stand there from the start and take no touch. The library has others.
                if (!mine) KindStrip(kind)
                Loading { ResultBones() }
            } else if (page == null) Trouble(trouble, "Search")
            else if (page.rows.isEmpty()) Nothing(page, "Nothing for “$phrase”", "Check the spelling, or try fewer words.", Art.Bottle, Modifier.fillMaxHeight()) {
                Action("Change search", tone = Tone.MAIN, action = edit)
            } else Rows(Modifier.fillMaxSize(), list, PaddingValues(bottom = 24.dp)) {
                if (page.filters.isNotEmpty()) item("kinds") {
                    val chosen = page.filters.firstOrNull { it.selected }
                    val all = page.filters.none { it.title.equals("All", true) }
                    ChipRow(Modifier.padding(vertical = 6.dp), page.filters.indexOf(chosen) + if (all) 1 else 0) {
                        // The site has no "All" of its own. The search as it was first opened, without a kind, is certain to show everything.
                        if (all) item("all") { Chip("All", chosen == null && page.filters.all { it.known }) { if (chosen != null) { choose("All"); host.retry() } } }
                        items(page.filters, { it.token.ifEmpty { it.title } }) { Chip(it.title, it.selected, waiting = it.title == host.awaited) { if (!it.selected) { choose(it.title); host.filter(it) } } }
                    }
                }
                page.shelves.forEach { shelf ->
                    val best = shelf.title.equals("Top result", true)
                    if (shelf.title.isNotEmpty()) item("${shelf.key}:title") {
                        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(start = Gutter, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Eyebrow(shelf.title, Modifier.weight(1f))
                            if (shelf.more.isNotEmpty()) TextLink("Show all") { host.more(shelf) }
                        }
                    }
                    if (best) item("${shelf.key}:best") { Best(shelf.entries.first()) }
                    items(if (best) shelf.entries.drop(1) else shelf.entries, { it.id }) {
                        if (it.path.startsWith("/watch?")) SongRow(it, Modifier.animateItem()) else PlaceRow(it, Modifier.animateItem())
                    }
                }
                foot(page, ended)
            }
        }
    }
}

@Composable private fun Best(entry: Entry) {
    val host = LocalHost.current
    val ways = entry.actions.filter { it.path.startsWith("/watch?") }.distinctBy { it.path }.let { found ->
        // Shuffle and Mix where the site offers them. Otherwise whatever plays this first.
        val mix = found.firstOrNull { it.title.contains("radio", true) || it.title.contains("mix", true) }
        listOfNotNull(found.firstOrNull { it.title.contains("shuffle", true) } ?: found.firstOrNull { it.path == entry.starts }, mix)
    }
    Row(Modifier.padding(horizontal = Gutter, vertical = 2.dp).fillMaxWidth().give(hold = { host.menu(entry) }) { entry.go(host) }
        .background(card).border(1.dp, edge, Square).padding(start = 14.dp, top = 14.dp, bottom = 14.dp, end = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Cover(entry.image, Modifier.size(84.dp), entry.person, CoverSize.TILE)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label(entry.title, size = 19, weight = FontWeight.Bold, lines = 2, tracking = (-.015).em)
                    if (entry.subtitle.isNotEmpty()) Label(entry.subtitle, 13.5f, Modifier.padding(top = 1.dp), muted, lines = 2)
                }
                if (entry.menu.isNotEmpty() || entry.watch) Tool(Symbol.More, "Options for ${entry.title}", tint = muted) { host.menu(entry) }
            }
            if (ways.isNotEmpty()) FlowRow(Modifier.padding(top = 10.dp, end = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                ways.forEachIndexed { index, way ->
                    val mix = way.title.contains("radio", true) || way.title.contains("mix", true)
                    Action(if (mix) "Mix" else if (way.title.contains("shuffle", true)) "Shuffle" else way.title.ifEmpty { "Play" }, Modifier, if (index == 0) Tone.MAIN else Tone.OUTLINE, height = 43.dp,
                        icon = if (mix) Symbol.Mix else if (way.title.contains("shuffle", true)) Symbol.Shuffle else Symbol.Play) { host.play(way.path, entry) }
                }
            }
        }
    }
}
