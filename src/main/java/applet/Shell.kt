package applet

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import computer.nirvana.moksha.runtime.MokshaSettings
import java.net.InetAddress
import kotlinx.coroutines.*

/** One visited page: where it was scrolled to and, while it slides away, what it last showed. */
@Stable private class Screen(val place: Place) {
    val list = LazyListState()
    var last by mutableStateOf<Page?>(null)
    /** The proof [last] was read under. */
    var proofs = 0
    var spot = 0 to 0
}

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
    val stage = remember { Stage(scope) }
    DisposableEffect(stage) { this@Dashboard.stage = stage; onDispose { if (this@Dashboard.stage === stage) this@Dashboard.stage = null } }
    val session = client
    val desk = remember(session) { session?.let { Desk(this, stage, it, scope) } }
    DisposableEffect(desk) { this@Dashboard.desk = desk; onDispose { desk?.stop(); if (this@Dashboard.desk === desk) this@Dashboard.desk = null } }
    // Back from looking at an uncertain change. The question waits until the account has proved itself again.
    LaunchedEffect(review, owner, visiting, desk) {
        val seen = review?.takeIf { it.seen } ?: return@LaunchedEffect
        if (visiting || owner == null || desk == null) return@LaunchedEffect
        review = null
        desk.reviewed(seen)
    }
    // Something typed before the account had to prove itself again is offered once it has.
    LaunchedEffect(owner, desk) {
        if (owner == null || desk == null || stage.pages.any { it is Local.Edit }) return@LaunchedEffect
        val left = Kept.open(owner).firstOrNull() ?: return@LaunchedEffect
        stage.messages.show(if (left == "new") "Your new playlist isn’t saved yet." else "Your playlist changes aren’t saved yet.", "Go on") {
            if (left == "new") desk.newPlaylist() else desk.open(left)
        }
    }
    LaunchedEffect(problem) { if (problem.isNotEmpty()) { stage.messages.show(problem, plain = true); problem = "" } }
    val fresh = slots[selected] in pending && !touring && owner == null

    CompositionLocalProvider(LocalArtwork provides catalogMemory.artwork, LocalHost provides (desk ?: Idle), LocalBack provides stage.held, LocalProof provides stage.proofs, LocalDrafts provides remember(owner) { Drafts(owner) }) {
        Crossfade(fresh || desk == null, Modifier.fillMaxSize(), Motion.page(), "welcome") { welcome ->
            if (welcome) Box(Modifier.fillMaxSize()) {
                Welcome(status, mounted && !openingSite && !loading, slots.size > 1, ::visit,
                    if (signedOut) ({ tour() }) else null, { stage.sheet = Local.Switcher }) { MokshaSettings.show(this@Dashboard) }
                MessageBar(stage.messages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
            } else if (desk != null) Frame(desk)
        }
        Layers(stage, desk)
    }
}

private object Idle : Host

/** True while something of an account may be on screen: its proof is live, or the guest looks around and there is none. */
private val MainActivity.open get() = owner != null || touring && lastOwner == null

/** The page, the mini player and the tabs, with the full player above them. */
@Composable private fun MainActivity.Frame(desk: Desk) {
    val stage = desk.stage
    val live = transport
    val listening = playing || starting
    val bottom = listening || resting != null
    var bar by remember { mutableStateOf(Rect.Zero) }
    var cover by remember { mutableStateOf(Rect.Zero) }
    LaunchedEffect(listening) { if (!listening) { stage.closePlayer(); placeVideo(null) } }
    LaunchedEffect(stage.panel, live?.track?.id) {
        live?.showQueue(stage.panel == "Up next")
        val name = stage.panel ?: return@LaunchedEffect
        if (name in live?.track?.tabs.orEmpty()) live?.command("tab", tab = name)
    }
    val now = desk.now()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) {
                Pages(desk)
                LocalPages(desk)
                MessageBar(stage.messages, Modifier.align(Alignment.BottomCenter))
            }
            AnimatedVisibility(bottom, enter = expandVertically(Motion.page()) + fadeIn(Motion.quick()), exit = shrinkVertically(Motion.leave()) + fadeOut(Motion.quick())) {
                Mini(desk, now, Modifier.onGloballyPositioned { bar = it.boundsInRoot() }) { cover = it }
            }
            AnimatedVisibility(place.path != "#typing" && stage.pages.none { it is Local.Edit || it is Local.Add },
                enter = expandVertically(Motion.page()), exit = shrinkVertically(Motion.leave())) {
                Column(Modifier.background(paper).navigationBarsPadding()) {
                    Tabs(tabOf(place.path) ?: tab) { next ->
                        stage.close()
                        val same = place.path == next.path || next == Tab.LIBRARY && place.path == catalogMemory.collection
                        if (same) top++ else go(if (next == Tab.LIBRARY) catalogMemory.collection else next.path, way = 0)
                    }
                }
            }
            if (place.path == "#typing" && bottom) Spacer(Modifier.navigationBarsPadding())
        }
        PlayerLayer(now, desk.deck, stage.lift, { cover }, { bar }, stage.panel, { stage.panel = it }, { placeVideo(it) }, { Mini(desk, now) }) { name -> Panel(desk, name) }
        if (stage.lift.up) MessageBar(stage.messages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

@Composable private fun MainActivity.Mini(desk: Desk, now: Now, modifier: Modifier = Modifier, found: (Rect) -> Unit = {}) =
    MiniPlayer(now.track, now.checking, now.notice, false, { space ->
        Cover(now.track?.image.orEmpty(), space.onGloballyPositioned { found(it.boundsInRoot()) })
    }, { desk.expand() }, { if (it == "next") desk.deck.next() else desk.deck.send(it) }, desk::cast, { stopAll() }, modifier)

@Composable private fun MainActivity.Panel(desk: Desk, name: String) {
    val live = transport ?: return
    val track = live.track ?: return
    val session = client ?: return
    val scope = rememberCoroutineScope()
    if (name == "Up next") return UpNextPage(live.queueView(), desk.line, track.playing)
    val view = panel(session, track.id, name)
    fun open(path: String) = if (path.startsWith("/watch?")) desk.play(path) else desk.open(path)
    when (name) {
        "Lyrics" -> LyricsPage(view, track, { openPlayer() }) { lines, save, done ->
            val turn = desk.turn(player = true)
            scope.launch {
                val file = withContext(Dispatchers.IO) {
                    val picture = lyricCard(this@Panel, lines, track.title, track.artist)
                    if (save) keep(picture) else lend(picture)
                }
                // The account can be gone by the time the picture is drawn. Then nothing leaves the app.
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

/** The pages with an address. The one that leaves keeps its last content until it is gone, never longer. */
@Composable private fun MainActivity.Pages(desk: Desk) {
    val screens = remember(lastOwner) { HashMap<Long, Screen>() }
    val screen = screens.getOrPut(place.serial) { Screen(place) }
    SideEffect { val known = history.mapTo(HashSet()) { it.serial } + place.serial; screens.keys.retainAll(known) }
    val proven = !loading && !visiting && (owner != null || signedOut && touring)
    val here = place
    val browser = if (!proven) null else remember(client, owner, signedOut, document, here.serial) {
        val source = document
        Browser(client!!, source, if (here.path.startsWith("#mood")) here.path else if (here.path.startsWith("#")) path else here.path, owner == null) { route -> arrived(here.serial, source, route) }
    }
    SideEffect { desk.browser = browser }
    LaunchedEffect(browser) { browser?.follow() }
    val page = browser?.page
    SideEffect { screen.last = page; screen.proofs = desk.stage.proofs }
    // Coming back finds the page where it was left, once its rows are there again.
    LaunchedEffect(screen, page != null) {
        if (page != null && screen.spot.first > screen.list.firstVisibleItemIndex) screen.list.scrollToItem(screen.spot.first, screen.spot.second)
        if (page != null) snapshotFlow { screen.list.firstVisibleItemIndex to screen.list.firstVisibleItemScrollOffset }.collect { screen.spot = it }
    }
    LaunchedEffect(top) { if (top > 0) { if (screen.list.firstVisibleItemIndex > 12) screen.list.scrollToItem(12); screen.list.animateScrollToItem(0) } }
    val waiting = loading || checking || proven
    val reason = when {
        pageFailed -> "slow"
        browser != null -> browser.trouble
        !waiting && !visiting && !openingSite && mounted -> "account"
        else -> ""
    }
    val trouble = if (reason in Unanswered && cutOff(reason, ::reload)) "offline" else reason
    val expired = signedOut && touring && slots[selected] !in pending
    val far = with(androidx.compose.ui.platform.LocalDensity.current) { Motion.shift.roundToPx() }
    val near = far * 3 / 8
    // A new proof starts with a new transition. Pages keep where they were scrolled to, and nothing else.
    val proofs = desk.stage.proofs
    key(proofs) { AnimatedContent(screen, Modifier.fillMaxSize().graphicsLayer {
        val part = if (desk.stage.pages.isEmpty() && !desk.stage.lift.up) desk.stage.pulled.value else 0f
        translationX = part * 24.dp.toPx(); scaleX = 1f - part * .04f; scaleY = scaleX
    }, transitionSpec = {
        when { way > 0 -> Motion.push(far); way < 0 -> Motion.pop(far); else -> Motion.swap(if (tabOf(targetState.place.path).rank() >= tabOf(initialState.place.path).rank()) near else -near) }
    }, contentKey = { it.place.serial }, label = "page") { shown ->
        val current = shown === screen
        // A page on its way out shows nothing of an account that is no longer proven.
        val clear = current || proven || touring && lastOwner == null
        DisposableEffect(shown) { onDispose { if (shown !== screen) shown.last = null } }
        Column(Modifier.fillMaxSize().background(paper)) {
            if (!clear) return@Column
            if (current && expired) Strip("Google signed this account out.", Symbol.Warning, "Sign in", desk::signIn)
            if (current && trouble == "account") Unproven(desk)
            else Pull({ if (current && proven) reload() }, Modifier.weight(1f)) {
                Body(desk, shown, if (current) page else shown.last?.takeIf { shown.proofs == proofs }, if (current) trouble else "", current && browser?.ended == true)
            }
        }
    } }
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

@Composable private fun MainActivity.Body(desk: Desk, screen: Screen, page: Page?, trouble: String, ended: Boolean) {
    val place = screen.place
    val memory = catalogMemory
    val list = screen.list
    val base = place.path.substringBefore('?')
    // A name or cover carried over from the page before is the account's too. It waits for the proof.
    val hint = place.hint.takeIf { open }
    when {
        base == "#search" -> SearchHome(memory, list, "", open, { desk.type() }, desk::search)
        base == "#typing" -> TypingPage(memory, if (open) page?.rows.orEmpty() else emptyList(), open, ::back, desk::search)
        base == "/" -> HomePage(page, trouble, list, ended)
        base == "/explore" -> ExplorePage(page, trouble, list, ended)
        base == "/moods_and_genres" -> MoodsPage(page, trouble, list, ended)
        base == "/history" -> HistoryPage(page, trouble, list, ended)
        base == "/search" -> {
            val phrase = android.net.Uri.parse(place.path).getQueryParameter("q").orEmpty()
            val library = page?.scopes?.firstOrNull { it.title == "Library" }
            // The Library side was chosen before the site offered it. Follow it as soon as it does.
            LaunchedEffect(library != null) { if (memory.mine && library != null && place === this@Body.place && place.hint?.kind != "library") go(library.path, Entry("", phrase, kind = "library"), replace = true) }
            ResultsPage(if (open) phrase else " ", page, trouble, list, memory.mine, { desk.type(phrase) }, { own ->
                memory.mine = own
                page?.scopes?.firstOrNull { it.title == if (own) "Library" else "YouTube Music" }?.let { go(it.path, Entry("", phrase, kind = if (own) "library" else ""), replace = true, way = 0) }
            }, ended)
        }
        base == "/library" || base in collections -> LibraryPage(base, page, trouble, list, memory.order, memory.grid, { order, grid -> memory.display(base, order, grid) }, ended)
        base.startsWith("/podcast/") -> EpisodePageView(hint, page, trouble, list)
        base.startsWith("/channel/") || base.startsWith("/@") -> if (page != null && page.header == null) ShelvesPage(place.path, hint?.title.orEmpty(), page, trouble, list, ended)
            else ArtistPage(place.path, hint, page, trouble, list, ended)
        base in named -> ShelvesPage(place.path, named.getValue(base), page, trouble, list, ended)
        base.startsWith("#mood") -> ShelvesPage(place.path, hint?.title ?: "Mood", page, trouble, list, ended)
        base == "/playlist" || page?.header != null || place.hint?.image?.isNotEmpty() == true || kindOf(place.path).isNotEmpty() ->
            DetailPage(place.path, hint, page, trouble, list, ended, PageActions({ desk.local(Local.Add(it)) }, { desk.lists.edit(it) }))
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
    AnimatedContent(open, Modifier.fillMaxSize().graphicsLayer {
        val part = if (stage.lift.up) 0f else stage.pulled.value
        if (stage.pages.isNotEmpty()) { translationX = part * 48.dp.toPx(); alpha = 1f - part * .15f }
    }, transitionSpec = { if (deeper) Motion.push(far) else Motion.pop(far) }, label = "local") { local ->
        val born = remember { stage.proofs }
        // One that is sliding out does not come back with the next proof.
        val clear = local == open || born == stage.proofs
        if (local == null) Spacer(Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().background(paper).pointerInput(Unit) { detectTapGestures { } }) { if (clear && (!local.private || local.stays || proven)) LocalPage(desk, local) { stage.back() } }
    }
    val settling = stage.pages.any { it is Local.Settings }
    LaunchedEffect(settling, owner) {
        if (settling && owner != null) desk.openSettings()
    }
    DisposableEffect(settling) { onDispose { if (settling) desk.closeSettings() } }
    val filling = stage.pages.any { it is Local.Add }
    // Songs are looked for on pages of their own. Afterwards the playlist comes back, with what was added.
    DisposableEffect(filling) { onDispose { if (filling) {
        desk.lists.leaveAdding()
        val changed = desk.lists.added.isNotEmpty()
        desk.lists.added = emptySet()
        if (place.serial == stage.detour) retreat() else if (changed && owner != null) reload()
        stage.detour = -1
    } } }
    // Add songs waits out a new proof of the same account. For any other account, or none, it closes.
    LaunchedEffect(owner, signedOut) {
        if (filling && (signedOut || owner != null && owner != stage.filler)) {
            stage.detour = -1
            desk.lists.leaveAdding()
            desk.lists.added = emptySet()
            stage.pages.removeAll { it is Local.Add }
        }
    }
    val editing = stage.pages.any { it is Local.Edit }
    DisposableEffect(editing) { onDispose { if (editing) desk.lists.closeEditor() } }
}

@Composable private fun MainActivity.LocalPage(desk: Desk, local: Local, back: () -> Unit) {
    val stage = desk.stage
    val remote = desk.settings
    val lists = desk.lists
    fun press(choice: Choice) = desk.change(remote, choice)
    fun nothing() = stage.messages.show("This phone has no screen for that.")
    when (local) {
        is Local.ShelfOf -> ShelfPage(local.shelf, back)
        Local.Settings -> SettingsPage(owner != null, accountList().firstOrNull { it.current }, slots.size, remote?.rows, remote?.lost == true, back, { tab ->
            if (!tab.on) press(tab)
            desk.local(Local.Section(tab.title))
        }, { stage.sheet = Local.Switcher }, desk::visit, desk::local)
        is Local.Section -> SectionPage(local.title, remote?.rows, remote?.lost == true, remote?.busy == true, back, ::press, desk::visit) { desk.open(it) }
        Local.Accounts -> AccountsPage(accountList(), if (deleting.isNotEmpty()) "An account’s data is still being erased. It finishes the next time the app opens." else "", back,
            { stage.sheet = Local.AccountMenu(it.slot) }, { switchAccount(null) }) { account, to -> reorder(account.handle, to) }
        Local.Clock -> ClockPage(this, transport?.track?.let { if (transport?.sleepAtEnd?.isNotEmpty() == true) "End of song" else transport?.sleepMinutes?.takeIf { it > 0 }?.let { "$it min left" } ?: "Off" }.orEmpty(), back,
            { stage.playerSheet = PlayerSheet.SLEEP }, ::nothing)
        Local.Help -> HelpPage(this, back, desk::visit, { stage.close(); if (mounted) reloadHome() else recreate() }, ::nothing)
        Local.About -> AboutPage(this, back) { stage.messages.show(it) }
        Local.Appearance -> AppearancePage(classic, back, ::appearance)
        is Local.Add -> {
            val away = place.serial == stage.detour
            fun mine() = owner != null && owner == stage.filler
            val mine = mine()
            AddPage(mine, if (mine) local.entry.title else "", if (away) place.path else "", if (!mine) null else if (away) desk.browser?.takeIf { it.path == place.path }?.page else desk.browser?.page,
                if (!mine) "" else if (pageFailed) "slow" else desk.browser?.trouble.orEmpty(), lists.adding, if (mine) lists.added else emptySet(), { lists.leaveAdding(); back() }, { address ->
                    if (!mine()) Unit
                    else if (address.isEmpty()) { if (away) { stage.detour = -1; retreat() } }
                    else { go(address, replace = away); stage.detour = place.serial }
                }, ::reload) { if (mine()) lists.add(it, local.entry) }
        }
        is Local.Edit -> EditPage(local.entry, lists.editor?.rows?.firstOrNull { it.kind == "form" }, lists.editor?.lost != false, lists.unsure(local.entry),
            desk.browser?.page?.rows.orEmpty().filter { it.member && it.path.startsWith("/watch?") }, desk::visit,
            { stage.question = it }, { stage.pages.remove(local) }, { if (lists.unsure(local.entry)) lists.check(local.entry) else desk.byHand() }, { form, name, about, audience, out -> lists.save(local.entry, form, name, about, audience, out) }) { answer ->
            if (!answer.stay) stage.pages.remove(local)
            stage.messages.show(answer.text)
        }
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
    key(stage.gone) { Sheet(stage.sheet, shut) { sheet ->
        if (sheet.private && !open || !playerShown && sheet.player) return@Sheet
        val work = last
        when (sheet) {
            Local.Switcher -> SwitcherSheet(accountList(), owner != null, { stage.sheet = null; if (!it.current) switchAccount(it.slot) }, { stage.sheet = null; switchAccount(null) },
                { stage.sheet = null; if (desk == null) stage.pages.add(Local.Accounts) else desk.local(Local.Accounts) }, { stage.close(); visit() }) { desk?.local(Local.Settings) }
            is Local.AccountMenu -> accountList().firstOrNull { it.slot == sheet.slot }?.let { account ->
                AccountSheet(account, { stage.sheet = null; switchAccount(account.slot) }, { stage.close(); visit() }) {
                    stage.sheet = null
                    stage.question = Question("Remove ${account.name}?", "Its sign-in and site data leave this phone. The Google account and its playlists stay on YouTube.", "Remove", danger = true, plain = true) { forgetCurrent() }
                }
            }
            is Local.Share -> ShareSheet(sheet.item, { stage.messages.show(it) }, shut)
            Local.HistoryOptions -> {
                SheetTitle("Watch history")
                SheetRow("Pause or clear history", Symbol.Pause, value = "In Settings") { desk?.local(Local.Settings) }
                SheetRow("Manage on Google", Symbol.Site, value = "Opens page") { desk?.visit() }
            }
            is Local.Menu -> if (desk != null) {
                val bare = sheet.entry.menu.isEmpty() && !sheet.player
                key(work) { SiteSheet(sheet.entry.title, sheet.entry.subtitle, sheet.entry.image, sheet.entry.person, if (bare) listOf(Choice("", "")) else work?.rows, work?.lost == true, work?.busy == true || work != null && desk.pressing === work || desk.lists.busy,
                    if (sheet.entry.id == "queue") emptyList() else desk.mine(sheet), { if (work != null) desk.press(work, it) }, { form, name, about, audience -> if (work != null) desk.lists.create(work, form, name, about, audience) },
                    { stage.sheet = null; if (sheet.player) openPlayer() else visit() }, shut, desk::byHand) }
            }
            is Local.Options, Local.NewPlaylist -> if (desk != null) {
                key(work) { SiteSheet((sheet as? Local.Options)?.title ?: "New playlist", "", "", false, work?.rows, work?.lost == true, work?.busy == true || work != null && desk.pressing === work || desk.lists.busy, emptyList(), { if (work != null) desk.press(work, it) },
                    { form, name, about, audience -> if (work != null) desk.lists.create(work, form, name, about, audience) }, { stage.sheet = null; visit() }, shut, desk::byHand) }
            }
            else -> Unit
        }
    } }
    // A setting can answer with a list to choose from, or with a question before it clears or pauses anything.
    val settings = desk?.settings
    val answers = settings?.rows?.let { rows ->
        if (rows.any { it.kind == "dialog" }) rows.filter { it.kind == "dialog" || it.kind == "button" } else rows.filter { it.kind == "choice" }
    }?.takeIf { it.isNotEmpty() && stage.pages.lastOrNull() is Local.Section }
    Sheet(answers, { settings?.escape() }) { choices ->
        if (!open) return@Sheet
        fun press(choice: Choice) { desk?.change(settings, choice) }
        if (choices.any { it.kind == "dialog" }) SiteSheet("", "", "", false, choices, false, settings?.busy != false, emptyList(), ::press, { _, _, _, _ -> }, { visit() }, { settings?.escape() })
        else {
            SheetTitle("Choose one")
            choices.forEach { choice -> ChoiceRow(choice.title, choice.on, choice.detail, enabled = settings?.busy == false) { press(choice) } }
        }
    }
    key(stage.gone) { Sheet(stage.playerSheet, { stage.playerSheet = null }) { sheet ->
        if (!playerShown) return@Sheet
        val live = transport
        val track = live?.track
        when (sheet) {
            PlayerSheet.SLEEP -> SleepSheet(live?.sleepMinutes ?: 0, live?.sleepAtEnd?.isNotEmpty() == true) { minutes ->
                if (minutes < 0) live?.sleepAfterSong() else live?.setSleepTimer(minutes)
                stage.playerSheet = null
                stage.messages.show(if (minutes < 0) "The music stops after this song" else if (minutes == 0) "Sleep timer is off" else "The music stops in $minutes minutes")
            }
            PlayerSheet.SPEED -> if (track != null) SpeedSheet(track.speed) { live.command("speed", rate = it) }
            PlayerSheet.STATS -> if (track != null) StatsSheet(track, live.ahead) { copy(it); stage.messages.show("Copied") }
        }
    } }
    val still = desk?.still.orEmpty()
    LaunchedEffect(still) {
        if (still.isEmpty() || desk == null) return@LaunchedEffect
        val asked = Question("Still listening?", "The music paused after a few quiet hours.", "Keep playing", "Stop", refuse = desk::stopMusic, plain = true) { desk.goOn(still) }
        stage.question = asked
        // The site can take its question back, for example when playback goes on elsewhere.
        try { awaitCancellation() } finally { if (stage.question === asked) stage.question = null }
    }
    key(stage.cut) { Confirm(stage.question) { stage.question = null } }
    if (stage.full && desk != null) Dialog({ stage.full = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        PlainWindow()
        FullVideo(desk.now(), desk.deck, { stage.full = false; openPlayer() }, desk::quality) { stage.full = false }
    }
    LaunchedEffect(stage.full) { fullVideo(stage.full) }
}
