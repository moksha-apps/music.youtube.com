package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.window.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import computer.nirvana.moksha.runtime.MokshaSettings
import java.net.InetAddress
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/**
 * One visited page with its rows and where it was scrolled to. It keeps both for as long as Back can reach it, and draws them only while
 * the account is proven.
 */
@OptIn(ExperimentalFoundationApi::class) @Stable private class Screen(val place: Place) {
    val ahead = Ahead()
    val list = ahead.list
    val rows = Keys()
    val kind = Kind()
    var visit by mutableStateOf(Stay())
    /** Searching and typing show what this phone knows. Their rows are the ones of the page the site is on. */
    val local = place.path.startsWith("#search") || place.path.startsWith("#typing")
    /** What reads and shows this page. */
    var shown by mutableStateOf<Browser?>(null)
    val page get() = shown?.page
    /** The proof and the site's page under which it was last in front. */
    var proofs = 0
    var steps = 0
    /** It was on screen with a proof. */
    var met = false

    /** On screen, also while it moves. A covered page stays built and is neither placed nor found by touch or a screen reader. */
    var seen by mutableStateOf(false)
    /** False while the account is not proven. Then only the shapes of the page are drawn. */
    var open by mutableStateOf(false)
    var still by mutableStateOf(true)
    /** How far it is from its place, as a share of one step, and how much of it is there. */
    var far by mutableFloatStateOf(0f)
    var there by mutableFloatStateOf(1f)
    fun put(on: Boolean) { seen = on; far = 0f; there = 1f; still = true }

    /** What reads this page in [source]. The one for a newer document goes on with the rows that are here already. */
    fun reader(source: String, address: String, last: Browser?, make: (Browser?) -> Browser): Browser {
        val old = shown?.takeIf { !local && it.page != null || it.document == source && (!local || it.path == address) }
        if (old?.document == source) return old
        // The site is still on a page that was read before, so nothing of it has to come again.
        return (last?.takeIf { old == null && !local && it.document == source && it.path == address && it.page != null } ?: make(old)).also { shown = it }
    }
}

/** The pages of one person that are still built, the one in front last. */
@Stable private class Pile {
    val screens = HashMap<Long, Screen>()
    var built by mutableStateOf(emptyList<Screen>())
    var proofs = -1
    /** What the site was last read with, for a page that opens where the site still is. */
    var last: Browser? = null
}

/** The page in front and the two before it stay built. An older one keeps its rows and place, and is built again when Back reaches it. */
private const val BUILT = 3
/** How long a page stands before its shapes are built too. By then its next rows are ready. */
private const val SPARE = 1_500L

private val named = mapOf("/charts" to "Charts", "/new_releases" to "New releases", "/podcasts" to "Podcasts", "/explore" to "Explore")

private fun tabOf(path: String) = when {
    path.startsWith("#search") || path.startsWith("#typing") || path.startsWith("/search") -> Tab.SEARCH
    path.startsWith("/library") || path.startsWith("/history") -> Tab.LIBRARY
    path == "/" -> Tab.HOME
    path in named || path.startsWith("/moods_and_genres") || path.startsWith("#mood") -> Tab.EXPLORE
    else -> null
}

@Composable internal fun MainActivity.Dashboard() {
    val scope = rememberCoroutineScope()
    val stage = remember { Stage(scope) { visits } }
    DisposableEffect(stage) { this@Dashboard.stage = stage; onDispose { if (this@Dashboard.stage === stage) this@Dashboard.stage = null } }
    LaunchedEffect(stage) {
        val erased = Kept.erased ?: return@LaunchedEffect
        Kept.erased = null
        if (erased) stage.messages.show("The account is removed from this phone.", plain = true)
        else stage.messages.show("The account left the list, but its sign-in may still be on this phone. You can sign this phone out in the security settings of that Google Account.", plain = true)
    }
    hold?.let { why ->
        Box(Modifier.fillMaxSize()) {
            if (why == Hold.NEW) Welcome("", !changingProfile, false, { begin(First.SIGN_IN) }, { begin(First.LISTEN) }, { }) { MokshaSettings.show(this@Dashboard) }
            else HoldPage(why, accountList(), { pick(it.handle) }, { pick(null) }, { recreate() }, damaged, !changingProfile)
            MessageBar(stage.messages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
        key(stage.cut) { Confirm(stage.question, { stage.question === it }, stage::accept) { stage.question = null } }
        return
    }
    val session = client
    val desk = remember(session) { session?.let { Desk(this, stage, it, scope) } }
    DisposableEffect(desk) { this@Dashboard.desk = desk; onDispose { desk?.stop(); if (this@Dashboard.desk === desk) this@Dashboard.desk = null } }
    LaunchedEffect(problem) { if (problem.isNotEmpty()) { stage.messages.show(problem, plain = true); problem = "" } }
    val fresh = current in pending && !touring && owner == null && lastOwner == null
    val presses = remember(stage) { Presses { stage.front(place.serial) } }

    CompositionLocalProvider(LocalArtwork provides catalogMemory.artwork, LocalHost provides (desk ?: Idle), LocalBack provides stage.held, LocalProof provides stage.proofs, LocalPresses provides presses) {
        // What went wrong comes first, also for an account that nobody signed in to yet.
        val unloaded = fresh && mounted && pageFailed && !checking && !loading && !visiting
        val front = if (broken || late || unloaded) Front.OPENING else if (fresh) Front.WELCOME else if (desk == null) Front.OPENING else Front.APP
        Column(Modifier.fillMaxSize()) {
            AnimatedContent(front, Modifier.weight(1f).fillMaxWidth().guarded(presses), transitionSpec = { fadeIn(Motion.page()) togetherWith fadeOut(Motion.page()) }, label = "front") { shown ->
                val away = front != shown || moving
                if (shown == Front.APP) { if (desk != null) Box(Modifier.fillMaxSize().departing(away)) { Frame(desk) } }
                else Box(Modifier.fillMaxSize().departing(away)) {
                    Box(Modifier.fillMaxSize().hushed(stage.pages.isNotEmpty())) { if (shown == Front.OPENING) Opening(when { broken -> Trouble.FAILED; late -> Trouble.SLOW; unloaded -> Trouble.UNLOADED; else -> null }, current in pending,
                        slots.size > 1, { if (unloaded) reloadHome() else recreate() }, { stage.sheet = Local.Switcher }) { MokshaSettings.show(this@Dashboard) }
                    // An account that is proven has nothing to read here any more, also while this page is on its way out.
                    else Welcome(if (owner == null) status else "", mounted && !openingSite && !loading, slots.size > 1, ::visit,
                        if (signedOut) ({ tour() }) else null, { stage.sheet = Local.Switcher }) { MokshaSettings.show(this@Dashboard) } }
                    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                        if (desk != null) LocalPages(desk)
                        else if (stage.pages.lastOrNull() == Local.Accounts) Box(Modifier.fillMaxSize().background(paper).pointerInput(Unit) { detectTapGestures { } }) { Accounts(stage) { stage.back() } }
                    }
                    MessageBar(stage.messages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
                }
            }
            // Without the app's own page Stop still has its place. That happens only when nobody can tell whether the song is quiet.
            if (front != Front.APP && transport?.loud == true) StopSpot(true, Modifier.background(Night).navigationBarsPadding())
        }
        Layers(stage, desk)
    }
}

private object Idle : Host

/** What is in front: the first page of an account nobody signed in to, an account whose browser is still opening or didn’t open, or the app. */
private enum class Front { WELCOME, OPENING, APP }

@Composable private fun MainActivity.Accounts(stage: Stage, back: () -> Unit) = AccountsPage(accountList(), back,
    { stage.sheet = Local.AccountMenu(it.handle) }, { switchAccount(null) }, damaged, ordering) { account, to, done -> reorder(account.handle, to, done) }

/** True while something of an account may be on screen: its proof is live, or the guest looks around and there is none. */
private val MainActivity.open get() = owner != null || touring && lastOwner == null

/** The page, the mini player and the tabs, with the full player above them. */
@Composable private fun MainActivity.Frame(desk: Desk) {
    val stage = desk.stage
    val live = transport
    val listening = playing || starting
    val loud = live?.loud == true
    val bottom = listening || loud || resting != null
    var bar by remember { mutableStateOf(Rect.Zero) }
    var cover by remember { mutableStateOf(Rect.Zero) }
    LaunchedEffect(listening) { if (!listening) { stage.closePlayer(); placeVideo(null) } }
    LaunchedEffect(stage.panel, live?.track?.id) {
        live?.showQueue(stage.panel == "Up next")
        val name = stage.panel ?: return@LaunchedEffect
        if (name in live?.track?.tabs.orEmpty()) live?.command("tab", tab = name)
    }
    val now = desk.now()
    var front by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { repeatOnLifecycle(Lifecycle.State.STARTED) { front = true; try { awaitCancellation() } finally { front = false } } }
    // Keys go to the player as soon as it covers the page, and back to the page without the button they were on.
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(stage.lift.up) { focus.clearFocus() }
    Box(Modifier.fillMaxSize()) {
        // Under the open player the page is not drawn. Neither touch nor a screen reader finds it until the player is wholly gone.
        Column(Modifier.fillMaxSize().drawWithContent { if (stage.lift.far.value < 1f) drawContent() }.departing(stage.lift.there)) {
            Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) {
                Box(Modifier.fillMaxSize().hushed(stage.pages.isNotEmpty())) { Pages(desk) }
                LocalPages(desk)
                MessageBar(stage.messages, Modifier.align(Alignment.BottomCenter))
            }
            AnimatedVisibility(bottom, enter = expandVertically(Motion.page()) + fadeIn(Motion.quick()), exit = shrinkVertically(Motion.leave()) + fadeOut(Motion.quick())) {
                // Stop takes the place of the small player while the song could be heard. Its own Pause does the same.
                Box(Modifier.departing(!bottom).onGloballyPositioned { bar = it.boundsInRoot() }) {
                    if (loud) StopSpot(!stage.lift.there) else Mini(desk, now) { cover = it }
                }
            }
            AnimatedVisibility(place.path != "#typing",
                enter = expandVertically(Motion.page()), exit = shrinkVertically(Motion.leave())) {
                Column(Modifier.departing(place.path == "#typing" || moving).background(paper).navigationBarsPadding()) {
                    Tabs(tabOf(place.path) ?: tab) { next ->
                        stage.close()
                        val same = place.path == next.path || next == Tab.LIBRARY && place.path == catalogMemory.collection
                        if (same) top++ else go(if (next == Tab.LIBRARY) catalogMemory.collection else next.path, way = 0)
                    }
                }
            }
            if (place.path == "#typing" && bottom) Spacer(Modifier.navigationBarsPadding())
        }
        // Over the open player Stop stands below it, not on it.
        Column(Modifier.fillMaxSize()) {
            val under = loud && stage.lift.there
            Box(Modifier.weight(1f).fillMaxWidth().then(if (under) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)) {
                PlayerLayer(now, desk.deck, stage.lift, { cover }, { bar }, stage.panel, { stage.panel = it }, { placeVideo(it) }, { stage.pull(Grip.PANEL) }, { Mini(desk, now) }, front) { name ->
                    // What a panel opens over itself goes with the player's own proof and with the panel.
                    CompositionLocalProvider(LocalProof provides stage.losses, LocalFront provides (stage.lift.up && stage.panel == name)) {
                        val outer = LocalPresses.current
                        val presses = remember(outer) { Presses { listOf(outer?.mark(), stage.losses) } }
                        CompositionLocalProvider(LocalPresses provides presses) { Box(Modifier.fillMaxSize().guarded(presses)) { Panel(desk, name) } }
                    }
                }
                if (stage.lift.up) MessageBar(stage.messages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
            }
            if (under) StopSpot(true, Modifier.background(Night).navigationBarsPadding())
        }
    }
}

@Composable private fun MainActivity.StopSpot(front: Boolean, modifier: Modifier = Modifier) {
    val live = transport ?: return
    StopRow(front, { live.stopAt = it }, modifier) { live.command("pause") }
}

@Composable private fun MainActivity.Mini(desk: Desk, now: Now, modifier: Modifier = Modifier, found: (Rect) -> Unit = {}) =
    MiniPlayer(now.track, now.checking, now.stall.ifEmpty { now.notice }, false, { space ->
        Cover(now.track?.image.orEmpty(), space.onGloballyPositioned { found(it.boundsInRoot()) })
    }, { desk.expand() }, { if (it == "next") desk.deck.next() else desk.deck.send(it) }, desk::cast, { stopAll() }, modifier, now.coming)

@Composable private fun MainActivity.Panel(desk: Desk, name: String) {
    val live = transport ?: return
    val track = live.track ?: return
    val session = client ?: return
    val scope = rememberCoroutineScope()
    val artwork = LocalArtwork.current
    if (name == "Up next") return UpNextPage(live.queueView(), desk.line, track.playing)
    // The site has nothing to read behind a tab it dims.
    val view = if (name in track.dim) PanelView(late = true) else panel(session, track.id, name)
    fun open(path: String) = if (path.startsWith("/watch?")) desk.play(path) else desk.open(path)
    when (name) {
        "Lyrics" -> LyricsPage(view, track, { openPlayer() }) { lines, save, done ->
            val turn = desk.turn(player = true)
            scope.launch {
                val cover = artwork.picture(track.image)
                val picture = withContext(Dispatchers.IO) { lyricCard(this@Panel, cover, lines, track.title, track.artist) }
                // The account can be gone by the time the picture is drawn. Then nothing is written or leaves the app.
                if (!desk.still(turn)) return@launch done(false)
                val file = withContext(Dispatchers.IO) { if (save) keep(picture) { desk.still(turn) } else lend(picture) }
                if (!desk.still(turn)) return@launch done(false)
                val gone = file != null && (save || send(file))
                done(gone)
                if (save || !gone) desk.stage.messages.show(if (file == null) "Couldn’t make the picture." else if (gone) "Saved to Pictures" else "No app here can take a picture.")
            }
        }
        "Comments" -> CommentsPage(view, { openPlayer() }, ::open) { copy(it); desk.stage.messages.show("Copied") }
        "Related" -> RelatedPage(view) { openPlayer() }
        else -> NotesPage(view, track.episode, { openPlayer() }) { desk.deck.seek(it) }
    }
}

private val Unanswered = setOf("slow", "failed")

/** True while the site's name cannot be looked up. The page asks again by itself once it can. */
@Composable private fun MainActivity.cutOff(reason: String, retry: () -> Unit): Boolean {
    var cut by remember(reason) { mutableStateOf(false) }
    val again by rememberUpdatedState(retry)
    LaunchedEffect(reason) {
        // It asks less and less often, and stops after a few minutes. Coming back to the app starts over, and Retry always works.
        repeatOnLifecycle(Lifecycle.State.STARTED) {
            for (pause in listOf(4L, 6, 10, 15, 30, 30, 60, 60, 0)) {
                val found = withContext(Dispatchers.IO) { runCatching { InetAddress.getByName("music.youtube.com") }.isSuccess }
                if (found) { if (cut) { cut = false; again(); transport?.wake() }; break }
                cut = true
                delay(pause * 1_000)
            }
        }
    }
    return cut
}

/**
 * The pages with an address. Opening one covers the page before it, which stays built with its rows and its place, so Back shows exactly
 * that and needs nothing from the site. While the account is not proven, no page draws anything of it.
 */
@Composable private fun MainActivity.Pages(desk: Desk) {
    val pile = remember(lastOwner) { Pile() }
    // The first proof keeps what is drawn. Another person starts with pages nobody used.
    val seat = remember { arrayOf<Any?>(null, 0) }
    val person = remember(lastOwner) { if (seat[0] != null) seat[1] = seat[1] as Int + 1; seat[0] = lastOwner; seat[1] as Int }
    val kept = key(lastOwner) { rememberSaveableStateHolder() }
    val here = place
    val screen = pile.screens.getOrPut(here.serial) { Screen(here) }
    val proofs = desk.stage.proofs
    val steps = desk.stage.steps
    val moves = remember(pile, screen, proofs) {
        val before = pile.built.lastOrNull()
        // A new proof starts with pages that stand still, whatever moved when the last one ended.
        val quiet = before == null || before === screen || pile.proofs != proofs
        pile.proofs = proofs
        if (before !== screen) pile.built = (pile.built - screen + screen).takeLast(BUILT)
        if (quiet) pile.built.forEach { it.put(it === screen) }
        else {
            val side = if (way > 0) 1f else if (way < 0) -1 / 3f else if (tabOf(here.path).rank() >= tabOf(before.place.path).rank()) 3 / 8f else -3 / 8f
            if (!screen.seen) { screen.far = side; screen.there = 0f }
            screen.seen = true
            pile.built.forEach { it.still = false }
        }
        !quiet
    }
    // A covered page stays where the person left it, also when it was still gliding.
    LaunchedEffect(screen) { pile.built.forEach { if (it !== screen && it.list.isScrollInProgress) it.list.stopScroll(MutatePriority.PreventUserInput) } }
    LaunchedEffect(moves, screen, proofs) {
        if (moves) coroutineScope {
            val way = way
            for (page in pile.built) if (page === screen) launch {
                launch { animate(page.there, 1f, animationSpec = if (way == 0) tween(Motion.SMALL, 30, Motion.ease) else tween(220, 40, Motion.ease)) { now, _ -> page.there = now } }
                animate(page.far, 0f, animationSpec = if (way == 0) tween(Motion.SMALL + 40, easing = Motion.ease) else Motion.page()) { now, _ -> page.far = now }
            } else if (page.seen) launch {
                if (way != 0) launch { animate(page.far, if (way > 0) -1 / 3f else 1f, animationSpec = Motion.leave()) { now, _ -> page.far = now } }
                animate(page.there, 0f, animationSpec = tween(if (way == 0) 110 else 160, easing = if (way < 0) Motion.away else Motion.ease)) { now, _ -> page.there = now }
                page.seen = false
            }
        }
        pile.built.forEach { if (it !== screen) it.visit = Stay(); it.put(it === screen) }
        val known = history.mapTo(HashSet()) { it.serial } + place.serial
        if (pile.built.any { it.place.serial !in known }) pile.built = pile.built.filter { it.place.serial in known }
    }
    SideEffect {
        val known = history.mapTo(HashSet()) { it.serial } + place.serial
        pile.screens.keys.filter { it !in known }.forEach { pile.screens.remove(it); kept.removeState(it) }
        // An album without a song is no page to come back to.
        mooded = { pile.screens[it]?.page?.filters?.any { mood -> mood.selected } == true }
        keeps = { pile.screens[it]?.run { local || page?.let { rows -> rows.answered || !opensAlbum(place.path) } == true } == true }
    }

    val proven = !loading && !visiting && (owner != null || signedOut && touring)
    // Back does not move the site. It is read only while it is on the page in front.
    val stands = screen.local || if (here.path.startsWith("#mood")) path.startsWith("#mood") else here.path == path
    val address = if (screen.local) path else here.path
    val site = if (!proven || !stands) null else remember(client, owner, signedOut, document, screen, if (screen.local) path else "") {
        val source = document
        screen.reader(source, address, pile.last) { from -> Browser(client!!, source, address, owner == null, limit, from, renewing) { route -> arrived(here.serial, source, route) } }
    }
    // A page the site is still on can be asked for again. The time of the earlier request says nothing about this one.
    if (site != null && limit != 0L && opensAlbum(address) && site.page?.answered != true) SideEffect { site.due = limit }
    val page = screen.page
    SideEffect {
        if (site != null) pile.last = site
        desk.browser = if (proven) screen.shown else null
        desk.site = site
        if (proven) { screen.proofs = proofs; screen.steps = steps }
    }
    LaunchedEffect(site) { site?.follow { desk.stage.messages.show("This page could not be refreshed. Pull down to try again.") } }
    if (page != null && proven) LaunchedEffect(screen) { screen.ahead.fill(screen.rows) }
    LaunchedEffect(top) { if (top > 0) { if (screen.list.firstVisibleItemIndex > 12) screen.list.scrollToItem(12); screen.list.animateScrollToItem(0) } }
    val waiting = loading || checking || proven
    // The limit of an album also runs while the site opens the page and the account is checked.
    var spent by remember { mutableLongStateOf(0L) }
    LaunchedEffect(limit) { if (limit != 0L) { delay(limit - android.os.SystemClock.elapsedRealtime()); spent = limit } }
    val overdue = limit != 0L && spent == limit && page?.answered != true && opensAlbum(here.path)
    val reason = when {
        pageFailed -> "slow"
        site != null -> site.trouble.ifEmpty { if (overdue) "slow" else "" }
        !waiting && !visiting && !openingSite && mounted -> "account"
        overdue && !visiting -> "slow"
        else -> ""
    }
    val trouble = if (reason in Unanswered && (page == null || overdue) && cutOff(reason, ::reload)) "offline" else reason
    Box(Modifier.fillMaxSize()) {
        // They are composed in one lasting order and drawn in the order of the pile. A page that changes places while it is composed again
        // can miss what it reads next.
        for (shown in pile.built.sortedBy { it.place.serial }) key(shown.place.serial, person) {
            Layer(desk, shown, shown === screen, proven, if (shown === screen) trouble else "", kept, pile.built.indexOf(shown).toFloat())
        }
    }
}

/** One built page. */
@Composable private fun MainActivity.Layer(desk: Desk, shown: Screen, current: Boolean, proven: Boolean, trouble: String, kept: SaveableStateHolder, level: Float) {
    val stage = desk.stage
    // Rows that come while the page slides in are built once it stands.
    var ready by remember(shown) { mutableStateOf(shown.page != null || shown.local) }
    // The shapes, built out of sight before anything needs them.
    var spare by remember(shown) { mutableStateOf(false) }
    // The header of an album that brought no song in time is no album. It leaves for what went wrong.
    val page = shown.page?.takeIf { ready && (trouble.isEmpty() || it.answered || !opensAlbum(shown.place.path)) }
    // The account can be lost while the site replaces its page, and nothing tells the two apart. So the rows of a page that leaves are
    // gone from the moment the site is asked for the next one, and do not come back while it moves.
    val may = (if (shown.local) open else proven) && (current || shown.proofs == stage.proofs && shown.steps == stage.steps)
    // Before its first proof a page has nothing of an account. After that it can, also while it shows no rows: a word typed into it stays.
    val hidden = !may && (page != null || shown.local || shown.met)
    SideEffect { if (may) shown.met = true }
    shown.open = !hidden
    val stands = current && shown.still
    val expired = current && signedOut && touring && this@Layer.current !in pending
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { Motion.shift.toPx() }
    val seen = remember(shown) { { shown.seen && shown.open } }
    val live = remember(shown) { { place.serial == shown.place.serial && open } }
    // The very rows a finger rests on. They are let go when it leaves, when they are withdrawn and when another page comes to the front.
    val grip = remember(shown) { arrayOfNulls<Browser>(1) }
    fun rest(on: Boolean) {
        val under = if (on && current) shown.shown else null
        if (grip[0] !== under) { grip[0]?.held = false; grip[0] = under }
        under?.held = true
    }
    DisposableEffect(shown, current, stage.proofs, stage.steps) { onDispose { rest(false) } }
    // A covered page builds nothing. What it still needs is built when it comes back.
    val works by rememberUpdatedState(current && proven)
    LaunchedEffect(shown) {
        snapshotFlow { works && shown.seen && shown.still && shown.page != null }.first { it }
        ready = true
        if (shown.local) return@LaunchedEffect
        // Opening another page turns this one into its shapes, in the frame that also builds the new page and starts the slide. So they are
        // built before, while nothing moves.
        do { snapshotFlow { works && shown.seen }.first { it }; delay(SPARE) } while (!works || !shown.seen || !shown.still || shown.list.isScrollInProgress || shown.shown?.held == true)
        spare = true
    }
    // Only the page that Back would close follows the finger, not the one that comes after it.
    Column(Modifier.zIndex(level).fillMaxSize().layout { inside, room ->
        val whole = inside.measure(room)
        layout(whole.width, whole.height) { if (shown.seen) whole.place(0, 0) }
    }.graphicsLayer {
        val part = stage.pull(Grip.PAGE, shown.place.serial)
        translationX = shown.far * step + part * 24.dp.toPx(); scaleX = 1f - part * .04f; scaleY = scaleX
        alpha = shown.there
    }.departing(!stands).handled(::rest).background(paper)) {
        if (expired) Strip("Google signed this account out.", Symbol.Warning, "Sign in", desk::signIn)
        Pull({ if (current && proven) reload() }, Modifier.weight(1f)) {
            val front = stands && stage.pages.isEmpty() && !stage.lift.there
            val account = trouble == "account"
            // Words typed into a page are never kept out of sight. The other pages stay built under their shapes.
            if (!(hidden && shown.place.path == "#typing")) CompositionLocalProvider(LocalKeys provides shown.rows, LocalShapes provides (!current && page == null), LocalFront provides (front && !hidden), LocalSeen provides seen, LocalLive provides live) {
                Box(Modifier.fillMaxSize().layout { inside, room ->
                    val whole = inside.measure(room)
                    layout(whole.width, whole.height) { if (shown.open && !account) whole.place(0, 0) }
                }.hushed(hidden || account)) {
                    kept.SaveableStateProvider(shown.place.serial) { Body(desk, shown, page, if (account) "" else trouble, current && shown.shown.let { it?.ended == true || it?.own != true || it !== desk.site }) }
                }
            }
            if (account) Unproven(desk)
            else if (hidden || spare) CompositionLocalProvider(LocalKeys provides null, LocalShapes provides (!hidden || trouble.isEmpty()), LocalFront provides false) {
                Box(Modifier.fillMaxSize().layout { inside, room ->
                    val whole = inside.measure(room)
                    layout(whole.width, whole.height) { if (!shown.open) whole.place(0, 0) }
                }.hushed(!hidden)) { Body(desk, shown, null, if (hidden) trouble else "", false, remember { LazyListState() }, true) }
            }
        }
    }
}

private fun Tab?.rank() = this?.ordinal ?: 9

/** The account could not be checked. Nothing of it is shown until it can. */
@Composable private fun MainActivity.Unproven(desk: Desk) = Column(Modifier.fillMaxSize()) {
    TopBar(tabOf(place.path)?.name?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "YouTube Music")
    Blank("Couldn’t check your account", status, Art.Hills) {
        Action("Try again", tone = Tone.MAIN) { if (mounted) checkOwner() else recreate() }
        Action("Sign in", action = desk::signIn)
    }
}

/** With [bare] nothing of an account is drawn, only the shapes of the page and what is public about it. */
@Composable private fun MainActivity.Body(desk: Desk, screen: Screen, page: Page?, trouble: String, ended: Boolean, list: LazyListState = screen.list, bare: Boolean = false) {
    val place = screen.place
    val memory = catalogMemory
    val open = open && !bare
    val base = place.path.substringBefore('?')
    // A name or cover from the page before stays through the person's own step from or to a public page. What is the account's own waits for the proof.
    val hint = if (open) place.hint else place.hint?.takeIf { (carrying || bare) && catalogued(place.path) }?.public()
    if (base == "/library" || base in collections) {
        val seen = LocalSeen.current
        LaunchedEffect(page, open) { if (open && page != null) { snapshotFlow { seen() }.first { it }; memory.keep(base, page.rows) } }
    }
    when {
        base == "#search" -> SearchHome(memory, list, "", open, { desk.type() }, desk::search)
        base == "#typing" -> TypingPage(memory, if (open) page?.rows.orEmpty() else emptyList(), open, screen.visit, ::back, desk::search)
        base == "/" -> HomePage(page, trouble, list, ended)
        base == "/explore" -> ExplorePage(page, trouble, list, ended)
        base == "/moods_and_genres" -> MoodsPage(page, trouble, list, ended)
        base == "/history" -> HistoryPage(page, trouble, list, ended)
        base == "/search" -> {
            val phrase = android.net.Uri.parse(place.path).sole("q").orEmpty()
            val library = page?.scopes?.firstOrNull { it.title == "Library" }
            // The Library side was chosen before the site offered it. Until its own page answers, the public results don't stand in for it.
            val wanted = open && memory.mine && place.hint?.kind == LIBRARY_WANTED
            val follow = wanted && library != null && place === this@Body.place
            LaunchedEffect(follow) { if (follow) library?.let { go(it.path, Entry("", phrase, kind = LIBRARY_RESULTS), replace = true) } }
            var absent by remember(screen, wanted) { mutableStateOf(false) }
            // The site can also answer without a way to the library.
            LaunchedEffect(screen.shown, wanted, page != null) { absent = false; if (wanted && page != null) { delay(12_000); absent = true } }
            val own = open && (wanted || place.hint?.kind == LIBRARY_RESULTS)
            if (!bare) LaunchedEffect(page) { screen.kind.follow(page) }
            // Which side was searched is the account's own, so the shapes that stand in for the page are the same for both.
            ResultsPage(if (open) phrase else " ", page.takeIf { !wanted }, if (wanted && page != null) if (absent) "slow" else "" else trouble, list, own, { desk.type(phrase) }, { library ->
                memory.mine = library
                if (!library && !wanted) go(page?.scopes?.firstOrNull { it.title == "YouTube Music" }?.path ?: searchPath(phrase), Entry("", phrase), replace = true, way = 0)
            }, ended, if (open) screen.kind.name else screen.kind.shape, screen.kind::choose)
        }
        base == "/library" || base in collections -> {
            // A choice counts only during the visit it was made in, under the proof it was made under.
            val proof = desk.stage.proofs
            val turn = visits
            fun live() = this@Body.open && memory === catalogMemory && proof == desk.stage.proofs && turn == visits && place === this@Body.place
            /** A choice that could not be stored says so, whichever of the three it was. */
            fun told(saved: Boolean) { if (!saved) desk.stage.messages.show("This choice only lasts while you stay in the app. The saved ones can’t be read.", plain = true) }
            LibraryPage(base, page, trouble, list, if (bare) "Site order" else memory.order, !bare && memory.grid, { order, grid -> told(memory.display(order, grid, live = live() && screen.page != null)) },
                ended, known = open && memory.restored) { told(memory.display(route = it, live = live())) }
        }
        // The site keeps an artist's discography under a channel address, so this comes before the artist's own page.
        place.hint?.kind == ARTIST_SHELF -> (hint ?: Entry("", "", kind = ARTIST_SHELF)).let {
            if (base == "/playlist") ArtistSongsPage(it, page, trouble, list, ended)
            else ShelvesPage(place.path, it.title, page, trouble, list, ended, it)
        }
        base.startsWith("/podcast/") -> EpisodePageView(hint, page, trouble, list)
        base.startsWith("/channel/") || base.startsWith("/@") -> if (page != null && page.header == null) ShelvesPage(place.path, hint?.title.orEmpty(), page, trouble, list, ended)
            else ArtistPage(place.path, hint, page, trouble, list, ended)
        base in named -> ShelvesPage(place.path, named.getValue(base), page, trouble, list, ended)
        base.startsWith("#mood") -> ShelvesPage(place.path, hint?.title ?: "Mood", page, trouble, list, ended)
        base == "/playlist" || page?.header != null || place.hint?.image?.isNotEmpty() == true || kindOf(place.path).isNotEmpty() ->
            DetailPage(place.path, hint, page, trouble, list, ended, PageActions(desk::fill, desk::edit))
        else -> ShelvesPage(place.path, hint?.title.orEmpty(), page, trouble, list, ended)
    }
}

/** Pages without an address slide over the current one. */
@Composable private fun MainActivity.LocalPages(desk: Desk) {
    val stage = desk.stage
    val open = stage.pages.lastOrNull()
    val proven = this.open
    var depth by remember { mutableIntStateOf(0) }
    val before = depth
    SideEffect { depth = stage.pages.size }
    val deeper = stage.pages.size >= before
    val far = with(androidx.compose.ui.platform.LocalDensity.current) { Motion.shift.roundToPx() }
    AnimatedContent(open, Modifier.fillMaxSize(), transitionSpec = { if (deeper) Motion.push(far) else Motion.pop(far) }, label = "local") { local ->
        val born = remember { stage.proofs }
        // One that is sliding out does not come back with the next proof.
        val clear = local == open || born == stage.proofs
        if (local == null) Spacer(Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().graphicsLayer {
            val part = stage.pull(Grip.LOCAL, local)
            translationX = part * 24.dp.toPx()
            alpha = 1f - part * .15f
        }.departing(local != open || moving).background(paper).pointerInput(Unit) { detectTapGestures { } }) { if (clear && (!local.private || proven)) LocalPage(desk, local) { stage.back() } }
    }
    val settling = stage.pages.any { it is Local.Settings }
    LaunchedEffect(settling, owner) {
        if (settling && owner != null) desk.openSettings()
    }
    DisposableEffect(settling) { onDispose { if (settling) desk.closeSettings() } }
}

@Composable private fun MainActivity.LocalPage(desk: Desk, local: Local, back: () -> Unit) {
    val stage = desk.stage
    val remote = desk.settings
    fun nothing() = stage.messages.show("This phone has no screen for that.")
    when (local) {
        is Local.ShelfOf -> ShelfPage(local.shelf, back)
        Local.Settings -> SettingsPage(owner != null, accountList().firstOrNull { it.current }, slots.size, remote?.rows, remote?.lost == true, desk.attempts.count { !it.shelved }, desk.attempts.isNotEmpty(), back, { tab ->
            if (tab.on || desk.turnTo(tab)) desk.local(Local.Section(tab.title))
        }, { stage.sheet = Local.Switcher }, desk::visit, desk::local)
        is Local.Section -> SectionPage(local.title, remote?.rows, remote?.lost == true, back, desk::bySettings)
        Local.Accounts -> Accounts(stage, back)
        Local.Attempts -> AttemptsPage(desk.attempts, back, desk::look, desk.shelving, desk::shelve)
        Local.Clock -> ClockPage(this, transport?.track?.let { if (transport?.sleepsAfter == true) "End of song" else transport?.sleepMinutes?.takeIf { it > 0 }?.let { "$it min left" } ?: "Off" }.orEmpty(), back,
            { stage.playerSheet = PlayerSheet.SLEEP }, ::nothing)
        Local.Help -> HelpPage(this, back, desk::visit, { stage.close(); if (mounted) reloadHome() else recreate() }, ::nothing)
        Local.About -> AboutPage(this, back) { stage.messages.show(it) }
        Local.Appearance -> AppearancePage(classic, back, ::appearance)
        else -> Unit
    }
}

/** Sheets and questions, which close with their own movement and keep their content while they do. */
@Composable private fun MainActivity.Layers(stage: Stage, desk: Desk?) {
    val shut: () -> Unit = { stage.sheet = null }
    // A sheet on its way out keeps the lines of the operation that filled it.
    var last by remember { mutableStateOf<Operation?>(null) }
    stage.work?.let { last = it }
    val playerShown = transport?.track != null
    key(stage.gone, stage.shut) { Sheet(stage.sheet, shut, { stage.sheet === it }) { sheet ->
        if (sheet.private && !open || !playerShown && sheet.player) return@Sheet
        val work = last
        when (sheet) {
            Local.Switcher -> SwitcherSheet(accountList(), owner != null, { stage.sheet = null; if (!it.current) switchAccount(it.slot) }, { stage.sheet = null; switchAccount(null) },
                { stage.sheet = null; if (desk == null) stage.push(Local.Accounts) else desk.local(Local.Accounts) }, { stage.close(); visit() }, damaged) { desk?.local(Local.Settings) }
            is Local.AccountMenu -> accountList().firstOrNull { it.handle == sheet.handle }?.let { account ->
                AccountSheet(account, owner != null, { stage.sheet = null; switchAccount(account.slot) }, { stage.close(); visit() }, damaged) {
                    stage.sheet = null
                    val asked = asker()
                    stage.question = Question("Remove ${account.name}?", "It leaves this app now, with its sign-in and site data. The Google account and its playlists stay on YouTube.", "Remove", danger = true) { remove(account.handle, asked) }
                }
            }
            is Local.Share -> {
                val turn = remember(sheet, desk) { desk?.turn(sheet.player) }
                ShareSheet(sheet.item, { stage.messages.show(it) }, { turn != null && desk?.turn(sheet.player) == turn }, shut)
            }
            Local.HistoryOptions -> {
                SheetTitle("History")
                SheetRow("Pause history", Symbol.Pause, value = "In Settings") { desk?.local(Local.Settings) }
                SheetRow("Clear all", Symbol.Trash, value = "In Settings", danger = true) { desk?.local(Local.Settings) }
                SheetRow("Manage on Google", Symbol.Site, value = "Opens page") { desk?.visit() }
            }
            is Local.Menu -> if (desk != null) {
                val bare = sheet.entry.menu.isEmpty() && !sheet.player
                key(work) { SiteSheet(sheet.entry.title, sheet.entry.subtitle, sheet.entry.image, sheet.entry.person, if (bare) listOf(Choice("", "")) else work?.rows, work?.lost == true, work?.busy == true || work != null && desk.pressing === work,
                    if (sheet.entry.id == "queue") emptyList() else desk.mine(sheet), { if (work != null) desk.press(work, it) },
                    makers = desk.makers(sheet), open = { stage.sheet = null; desk.open(it.path, Entry(it.path, it.title, path = it.path)) }) { stage.sheet = null; if (sheet.player) openPlayer() else visit() } }
            }
            is Local.Options -> if (desk != null) {
                key(work) { SiteSheet(sheet.title, "", "", false, work?.rows, work?.lost == true, work?.busy == true || work != null && desk.pressing === work, emptyList(), { if (work != null) desk.press(work, it) }, sheet.find) { stage.sheet = null; visit() } }
            }
            else -> Unit
        }
    } }
    key(stage.gone) { Sheet(stage.playerSheet, { stage.playerSheet = null }, { stage.playerSheet === it }) { sheet ->
        if (!playerShown) return@Sheet
        val live = transport
        val track = live?.track
        when (sheet) {
            PlayerSheet.SLEEP -> {
                // The sheet belongs to the song and the player it was opened over.
                val song = remember { track?.id.orEmpty() }
                val run = remember { live?.run ?: 0 }
                SleepSheet(live?.sleepMinutes ?: 0, live?.sleepsAfter == true) { minutes ->
                    stage.playerSheet = null
                    fun told(set: Boolean) = stage.messages.show(if (!set) if (live?.track?.let { !it.pauseOnly && it.id != song } == true) "The song has changed, so the timer wasn’t set." else "The timer wasn’t set. Try again when a song plays."
                        else if (minutes < 0) "The music stops after this song" else if (minutes == 0) "Sleep timer is off" else "The music stops in $minutes minutes")
                    if (minutes < 0) lifecycleScope.launch { told(live?.sleepAfterSong(song, run) == true) } else told(live?.setSleepTimer(minutes, song, run) == true)
                }
            }
            PlayerSheet.SPEED -> if (track != null) SpeedSheet(track.speed) { live.command("speed", rate = it) }
            PlayerSheet.STATS -> if (track != null) StatsSheet(track, live.ahead) { copy(it); stage.messages.show("Copied") }
        }
    } }
    val still = desk?.still.orEmpty()
    LaunchedEffect(still) {
        // This build doesn't press the site's button. The song has ended, and the message says why.
        if (still.isEmpty() || desk == null || ALONE) return@LaunchedEffect
        val asked = Question("Still listening?", "The music paused after a few quiet hours.", "Keep playing", "Stop", refuse = desk::stopMusic, plain = true) { desk.goOn(still) }
        stage.question = asked
        // The site can take its question back, for example when playback goes on elsewhere.
        try { awaitCancellation() } finally { if (stage.question === asked) stage.question = null }
    }
    key(stage.cut) { Confirm(stage.question, { stage.question === it }, stage::accept) { stage.question = null } }
    // Full screen needs a song that is proven right now, like the small picture.
    val full = stage.full && desk?.now()?.video == true
    if (full) Dialog({ stage.full = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        PlainWindow()
        FullVideo(desk.now(), desk.deck, { stage.full = false; openPlayer() }, desk::quality) { stage.full = false }
    }
    LaunchedEffect(full) { fullVideo(full) }
}
