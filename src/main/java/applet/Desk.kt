package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/** What a Back gesture can move. */
internal enum class Grip { NONE, PAGE, LOCAL, PLAYER, PANEL }

/** What is open above the current page. */
@Stable internal class Stage(private val scope: CoroutineScope, private val visit: () -> Int = { 0 }) {
    private var open by mutableStateOf<Local?>(null)
    /** What the open sheet reads from the site. It ends with the sheet, however that goes. */
    var work by mutableStateOf<Operation?>(null)
        private set
    var sheet: Local?
        get() = open
        set(value) { if (value !== open) detach()?.close(); if (value != null) risen = value; open = value }
    fun show(sheet: Local, operation: Operation) { val old = detach(); risen = sheet; open = sheet; work = operation; if (old !== operation) old?.close() }
    /** Takes the operation out of the sheet without ending it. */
    fun detach(): Operation? = work.also { work = null }
    val pages: SnapshotStateList<Local> = mutableStateListOf()
    /** Counts the times a page without an address was opened or closed. The same ones can be open again and mean nothing to a press from before. */
    var stack by mutableIntStateOf(0)
        private set
    fun push(page: Local) { pages.add(page); stack++ }
    private var asked by mutableStateOf<Question?>(null)
    var question: Question?
        get() = asked
        set(value) {
            val left = leaving.takeIf { value !== asked }
            if (left != null) leaving = null
            if (value != null) spoken = value
            asked = value
            left?.invoke()
        }
    /** What the open question took over from the sheet before it. It runs once when the question goes away without an answer that leads on. */
    private var leaving: (() -> Unit)? = null
    /** Leaves [cleanup] to the open question. */
    fun entrust(cleanup: () -> Unit) { if (asked == null) cleanup() else leaving = cleanup }
    /** The answer leads on. What the question held belongs to the next question it asks, and without one to where it leads. */
    fun accept(answer: () -> Unit) {
        val held = leaving
        leaving = null
        question = null
        answer()
        if (asked != null && leaving == null) leaving = held
    }
    /** The last question and the last sheet. Either can still fade out after it was closed. */
    private var spoken: Question? = null
    private var risen: Local? = null
    /** Counts sheets taken away with the account they showed something of. */
    var shut by mutableIntStateOf(0)
        private set
    /** Counts questions taken away with the account they named, so none of them fades out with its text. */
    var cut by mutableIntStateOf(0)
        private set
    val messages = Messages()
    val lift = Lift(scope)
    var panel by mutableStateOf<String?>(null)
    var playerSheet by mutableStateOf<PlayerSheet?>(null)
    var full by mutableStateOf(false)
    var video by mutableStateOf(false)
    val held: SnapshotStateList<() -> Unit> = mutableStateListOf()
    /** How far a Back gesture has pulled what it would close, from 0 to 1. */
    val pulled = Animatable(0f)
    /** Everything that can pass between a press and its end and leave the same things open. The page in front was left and came back, a page without an address was opened and closed, or something was withdrawn. */
    private data class Moment(val visit: Int, val stack: Int, val input: Int)
    private val moment get() = Moment(visit(), stack, input)
    /** The very thing a gesture took hold of, and how much was open then. */
    private data class Hold(val grip: Grip, val what: Any?, val depth: Int, val moment: Moment)
    /** What the gesture took hold of. It stays the same while that leaves, so nothing else moves with it. */
    private var hold by mutableStateOf(Hold(Grip.NONE, null, 0, Moment(0, 0, 0)))
    /** What Back would close now. A menu or a question has its own window, and nothing beneath it closes. */
    private fun top(place: Any?) = when {
        sheet != null || playerSheet != null || question != null -> Hold(Grip.NONE, this, 0, moment)
        full -> Hold(Grip.NONE, "full", 0, moment)
        held.isNotEmpty() -> Hold(Grip.NONE, held.last(), held.size, moment)
        panel != null -> Hold(Grip.PANEL, panel, 0, moment)
        lift.up -> Hold(Grip.PLAYER, null, 0, moment)
        pages.isNotEmpty() -> Hold(Grip.LOCAL, pages.last(), pages.size, moment)
        else -> Hold(Grip.PAGE, place, 0, moment)
    }

    val busy get() = full || held.isNotEmpty() || panel != null || lift.up || pages.isNotEmpty()

    /** Counts the times the account's proof was lost. What was drawn under an older one never comes back on its own. */
    var proofs by mutableIntStateOf(0)
        private set
    /** Counts the times the site was told to replace its page. What was read before that is never drawn again. */
    var steps by mutableIntStateOf(0)
        private set
    /** Grows whenever something that was on screen is withdrawn. A press that began before that means nothing any more. */
    var input by mutableIntStateOf(0)
        private set
    fun withdraw() { input++ }
    fun step() { steps++ }
    private data class Front(val moment: Moment, val place: Any?, val page: Local?, val sheet: Local?, val small: PlayerSheet?, val question: Question?, val full: Boolean)
    /** What a finger or a key would meet now. [place] is the page with an address that is open. */
    fun front(place: Any?): Any = Front(moment, place, pages.lastOrNull(), sheet, playerSheet, question, full)
    /** What the Back key went down on. */
    private var key: Hold? = null
    fun keyDown(place: Any?) { key = top(place) }
    /** False when Back would close something else now than it would have when the key went down. */
    fun keyUp(place: Any?): Boolean = (key == null || key == top(place)).also { key = null }
    /** Null when no gesture is running, false for one whose page was taken away. That one moves and closes nothing. */
    private var gesture: Boolean? = null

    /** Ends a half-finished Back gesture with the page it was holding. */
    fun drop() {
        proofs++
        if (gesture != true) return
        gesture = false
        scope.launch { pulled.snapTo(0f); if (lift.up) lift.far.snapTo(1f) }
    }
    /** [place] is the page with an address that is open now. */
    fun grab(place: Any?) {
        gesture = true
        hold = top(place)
        drag(0f)
    }
    /** How far [part] is pulled. With [what], only while the gesture holds that very one. */
    fun pull(part: Grip, what: Any? = null) = if (hold.grip == part && (what == null || hold.what == what)) pulled.value else 0f
    /** False when what the gesture held is not what would close now, so letting go does nothing. */
    fun letGo(place: Any?): Boolean = (gesture == null || gesture == true && hold == top(place)).also { gesture = null }
    fun drag(part: Float) { if (gesture == true) scope.launch { if (gesture != true) return@launch; if (hold.grip == Grip.PLAYER) lift.far.snapTo(1f - part * .12f) else pulled.snapTo(part) } }
    fun rest() { gesture = null; scope.launch { if (lift.up) lift.far.animateTo(1f, Motion.settle()) }; scope.launch { pulled.animateTo(0f, Motion.settle()) } }

    /** Takes away the menus and sheets of what is playing. An open panel stays, empty until the player proves itself again. */
    fun hidePlayer() {
        // A sheet on its way out still shows its last lines. Unless another one took its place, that ends here as well.
        if (sheet?.player != false) { sheet = null; gone++ }
        playerSheet = null
        full = false
        messages.discardPlayer()
        losses++
    }
    /** Counts the times the player's own account was lost, like [proofs] does for the pages. */
    var losses by mutableIntStateOf(0)
        private set
    /** Counts the times the site's picture was covered. It comes back only when the player is drawn again after that. */
    var covers by mutableIntStateOf(0)
    /** Counts the times the player's sheets were taken away, so none of them slides out with its content. */
    var gone by mutableIntStateOf(0)
        private set

    /** Closes the topmost thing. False when only the page itself is left. */
    fun back(): Boolean {
        // What leaves keeps the way it was pulled, or it would move back while it goes. Afterwards nothing is pulled.
        scope.launch { pulled.animateTo(0f, androidx.compose.animation.core.snap(Motion.LEAVE + 60)) }
        when {
            full -> full = false
            held.isNotEmpty() -> held.last()()
            panel != null -> panel = null
            lift.up -> lift.shut()
            pages.isNotEmpty() -> { pages.removeAt(pages.lastIndex); stack++ }
            else -> return false
        }
        return true
    }

    fun close(private: Boolean = false) {
        if (private && risen?.private == true) { risen = null; shut++ }
        if (!private || sheet?.private == true) sheet = null
        if (private) {
            if (pages.removeAll { it.private }) stack++
            // One that was answered a moment ago still fades out, and its text goes as well.
            if (spoken?.plain == false) { spoken = null; question = null; cut++ }
            messages.discard()
        } else if (pages.isNotEmpty()) { pages.clear(); stack++ }
        if (!private) { panel = null; if (lift.up) lift.shut() }
    }

    fun closePlayer() { full = false; video = false; panel = null; playerSheet = null; if (lift.up) lift.shut() }
}


/** Turns what people press into one checked request each, and says what came of it. */
@Stable internal class Desk(private val app: MainActivity, val stage: Stage, private val session: Session, private val scope: CoroutineScope) : Host {
    val main = Lane(session, "main", scope, { app.document.takeIf { app.owner != null } }, { app.owner }) {
        if (app.renew()) said.show("YouTube Music had something else open, so this page loads again.", plain = true)
    }
    // The player is never loaded again for a menu, because the music would stop.
    val player = Lane(session, "player", scope, { app.playerDocument.takeIf { it.isNotEmpty() } }, { app.owner }) {
        stage.sheet = null
        said.show("YouTube Music’s player still has a menu open. Close it there first.", "Open player", player = true) { app.openPlayer() }
    }
    /** Shared with everything else that changes the account, and kept when this desk is made again. */
    val ledger = app.ledger
    /** Grows whenever everything in progress is dropped. A job from before may not say anything any more. */
    private var turns = 0
    /** The same for the player, whose account has a proof of its own. */
    private var playerTurns = 0
    /** The proof a job started under. [player] is empty for a job that uses nothing of the player. */
    data class Turn(val page: Int, val player: Int?)
    fun turn(player: Boolean = false) = Turn(turns, if (player) playerTurns else null)
    fun still(turn: Turn) = turn.page == turns && (turn.player == null || turn.player == playerTurns) && app.owner != null
    /** The site's settings, open for as long as one of their pages is. */
    var settings by mutableStateOf<Operation?>(null)
        private set
    /** The rows of the page in front. */
    var browser by mutableStateOf<Browser?>(null)
    /** What the site shows right now, if it is on the page in front. After Back the site can be on another one. */
    var site by mutableStateOf<Browser?>(null)
    private val standing get() = site != null && site === browser && site?.own == true
    /** One visit to the page in front, by one person. Whatever was chosen there ends with it, also when the same page comes back later. */
    private inner class Visit {
        private val turn = app.visits
        private val serial = app.place.serial
        private val who = app.owner
        private val above = stage.stack
        /** Also true while the account of that person is being checked again. */
        val stands get() = turn == app.visits && serial == app.place.serial && above == stage.stack && app.foreground && !app.visiting &&
            who != null && (app.owner ?: app.lastOwner) == who
    }
    /** Brings the site back to the page in front when it is elsewhere, and says what it shows there. Null when it didn't, or when the [visit] ended. */
    private suspend fun there(visit: Visit): Page? {
        site?.live?.let { return it }
        if (!standing) {
            app.reload(renew = false)
            withTimeoutOrNull(20_000) { snapshotFlow { !visit.stands || app.owner != null && site?.live != null }.first { it } }
            if (!visit.stands) return null
            site?.live?.takeIf { app.owner != null }?.let { return it }
        }
        late()
        return null
    }
    /** Starts at once, before anything else can be pressed. */
    private fun now(work: suspend CoroutineScope.() -> Unit) = scope.launch(start = CoroutineStart.UNDISPATCHED, block = work)
    private fun late() = said.show("YouTube Music didn’t answer. Pull down to load this page again.")
    /** Presses can only name a row the site still has. */
    private fun live(entry: Entry) = entry.menu.isNotEmpty() && entry.document == app.document && standing
    private val memory get() = app.catalogMemory
    val transport get() = app.transport
    val owner get() = app.owner
    val document get() = app.document
    val playerDocument get() = app.playerDocument
    private val said get() = stage.messages

    // The song moves on several times a second. Rows hear of it only when another one starts, or when it stops or goes on.
    override val song: Playing? by derivedStateOf(structuralEqualityPolicy()) { transport?.track?.takeIf { !it.pauseOnly }?.let { Playing(it.id, it.playing) } }
    override val guest get() = app.owner == null && app.touring
    override val casting get() = false

    fun refused(what: String = "YouTube Music didn’t take that.", player: Boolean = false) = said.show(what, "Open page", player = player, run = ::visit)
    /** The changes without an answer of this account in this browser profile. */
    val attempts get() = ledger.of(app.current, app.owner)
    private fun mine(attempt: Attempt) = app.owner != null && attempt.owner == app.owner && attempt.handle == app.current
    /** True while one is being put aside. No other can be until that is stored. */
    var shelving by mutableStateOf(false)
        private set
    fun shelve(attempt: Attempt) {
        if (!mine(attempt) || shelving) return
        shelving = true
        scope.launch {
            val saved = ledger.shelve(attempt)
            shelving = false
            if (!saved && mine(attempt)) said.show("Could not save that. The change stays in the list.")
        }
    }
    fun look(attempt: Attempt) {
        if (!mine(attempt)) return
        if (attempt.path.isNotEmpty()) finish(attempt.path)
        else ask("Look for it yourself?", "This phone doesn’t know which page shows this change. YouTube Music opens at its front page.", "Open page") { finish("/") }
    }
    /** Says that a button leads to the site before it does. Nothing here changes the account yet. */
    private fun handoff(title: String, detail: String, player: Boolean = false, go: () -> Unit) =
        ask(title, "This can’t be done here yet. $detail", if (player) "Open player" else "Open page", answer = go)
    /** The same for a line of the menu [operation] has open. The menu stays open for a yes and closes when the question goes away without one. */
    private fun handoff(title: String, detail: String, operation: Operation) {
        stage.detach()
        stage.sheet = null
        handoff(title, detail, operation.player) { finishThere(operation) }
        stage.entrust(operation::close)
    }
    /** Opens the site where [operation] was. The site's own menu or settings page stays open there, at the same item. */
    private fun finishThere(operation: Operation) {
        operation.cancel()
        if (settings === operation) settings = null
        stage.close()
        if (operation.player) app.openPlayer() else visit()
    }
    /** The same for a page whose address is known. */
    private fun finish(route: String) { stage.close(); app.visitPlace(route) }

    // Pages

    override fun open(path: String, hint: Entry?) {
        if (path.startsWith("#") || path.startsWith("/") && !path.startsWith("//")) { stage.close(); app.go(path, hint) }
    }
    override fun play(path: String, hint: Entry?) {
        stage.sheet = null
        if (guest) { ask("Play on YouTube Music?", "Without an account, music plays on the original page. Sign in to play it here.", "Open page") { app.visitDestination(path) }; return }
        if (path.startsWith("/podcast/")) return open(path, hint)
        // A tap that can't be followed yet is answered all the same.
        if (app.owner == null) return said.show("Still checking your account. Try again in a moment.")
        stage.video = false
        if (!app.play(path, title = hint?.title.orEmpty(), artist = hint?.credits?.firstOrNull()?.title ?: hint?.subtitle.orEmpty(), image = hint?.image.orEmpty())) {
            note("press", "not taken")
            said.show(if (app.starting) "Another song is starting. Pause it first." else "This song can’t be played here.")
        }
    }
    override fun back() { app.back() }
    override fun retry() { app.reload() }
    override fun visit() {
        stage.close()
        val at = app.place.path
        if (standing || !at.startsWith("/")) app.visit() else if (guest) app.visitDestination(at) else app.visitPlace(at)
    }
    override fun account() { stage.sheet = Local.Switcher }
    override fun signIn() { stage.close(); app.visit() }
    override fun voice() = app.voiceSearch()
    override fun local(place: Local) {
        if (place.page) { stage.sheet = null; if (stage.pages.lastOrNull() != place) stage.push(place) } else stage.sheet = place
    }
    /** Later rows that somebody asked for. Another choice ends the reading of them. */
    private var reading: Job? = null
    override fun next() {
        val source = site ?: return
        if (!standing || reading?.isActive == true) return
        val visit = Visit()
        reading = scope.launch {
            snapshotFlow { awaited }.first { it == null }
            val found = source.rest { site === source && app.owner != null }
            if (found == Rest.Changed && visit.stands) changed(visit)
        }
    }
    private fun changed(visit: Visit) = said.show("This page changed on YouTube Music. Refresh it to see the rest.", "Refresh") { if (visit.stands) app.reload() }
    private fun waiting() = awaited?.also { said.show("The rows for $it are still on their way. Try again in a moment.") } != null
    override fun rest() {
        if (browser?.page == null || reading?.isActive == true || waiting()) return
        val visit = Visit()
        reading = scope.launch {
            // The site can be elsewhere. Then it opens this page again and goes through the rows that are here.
            if (site?.live == null) app.reload(renew = false)
            withTimeoutOrNull(20_000) { snapshotFlow { !visit.stands || app.owner != null && site?.live != null }.first { it } }
            val source = site
            val found = source?.rest { visit.stands && app.owner != null && site === source }
            if (visit.stands) when (found) {
                Rest.More -> Unit
                Rest.Changed -> changed(visit)
                Rest.End -> said.show("YouTube Music has no more rows here.")
                else -> late()
            }
        }
    }
    override fun more(shelf: Shelf) { if (shelf.more.isNotEmpty()) open(shelf.more, shelf.by ?: Entry("", shelf.title)) else local(Local.ShelfOf(shelf)) }
    override fun turnTo(path: String, hint: Entry?) = app.go(path, hint, replace = true, way = 0)
    override fun mood(entry: Entry) {
        if (guest) return ask("Open ${entry.title} on YouTube Music?", "Sign in to browse moods here.", "Open page") { visit() }
        if (busyPage()) return
        val visit = Visit()
        now {
            val page = there(visit) ?: return@now
            val moods = page.rows.filter { it.path.startsWith("mood:") && it.title == entry.title && it.section == entry.section }
            // The very button, while its page is still open. A name leads to another one only when nothing else has it.
            val now = moods.firstOrNull { it.path == entry.path } ?: moods.singleOrNull() ?: return@now refused("This mood changed. Pull down to refresh the page.")
            app.choose(now.path.removePrefix("mood:"), now.title, true, null, visit::stands) { if (it == null) late() else if (!it) refused("This mood changed. Pull down to refresh the page.") }
        }
    }
    /** Says so when the page is still on its way or follows another press. */
    private fun busyPage() = (app.owner == null || app.changingPage).also { if (it) said.show("This page is still loading. Try again in a moment.") }
    /** The filter that was pressed last, from the tap until its rows are here or it is clear that they don't come. */
    override var awaited by mutableStateOf<String?>(null)
        private set
    override fun filter(filter: SiteFilter) {
        if (guest) return ask("Sign in for ${filter.title}?", "The filters work once you sign in.", "Sign in") { signIn() }
        if (waiting() || busyPage()) return
        val unsure = "YouTube Music doesn’t say whether ${filter.title} is on. Choose it on the page."
        if (!filter.known) return refused(unsure)
        val on = !filter.selected
        reading?.cancel()
        val visit = Visit()
        now {
            awaited = filter.title
            try {
                val page = there(visit) ?: return@now
                val source = site ?: return@now late()
                val named = page.filters.filter { it.title == filter.title }
                val now = named.firstOrNull { it.token == filter.token } ?: named.singleOrNull() ?: return@now refused("That filter changed. Pull down to refresh the page.")
                if (!now.known) return@now refused(unsure)
                source.stay()
                // What to say when the site didn't take the press.
                var no by mutableStateOf<(() -> Unit)?>(null)
                if (now.selected != on) app.choose(now.token, now.title, false, on, visit::stands) {
                    if (it == null) no = { late() } else if (!it) no = { refused("That filter changed. Pull down to refresh the page.") }
                }
                val came = source.answer(now.title, on) { no == null && visit.stands && site === source && app.owner != null }
                if (!came && visit.stands) no?.invoke() ?: said.show("YouTube Music hasn’t confirmed ${now.title}. These are the rows from before.", "Refresh") { if (visit.stands) app.reload() }
            } finally { awaited = null }
        }
    }
    override fun cast() {
        val shown = android.os.Build.VERSION.SDK_INT >= 34 && runCatching { android.media.MediaRouter2.getInstance(app).showSystemOutputSwitcher() }.getOrDefault(false)
        if (!shown && !app.system(android.content.Intent(android.provider.Settings.ACTION_SOUND_SETTINGS))) said.show("Choose the speaker in Android’s settings.")
    }
    fun ask(title: String, detail: String, yes: String, no: String = "Cancel", danger: Boolean = false, refuse: (() -> Unit)? = null, answer: () -> Unit) {
        // What leads to the site says in the same breath that the sleep timer ends there.
        val ends = yes.startsWith("Open") && app.timed
        stage.question = Question(title, if (ends) "$detail Your sleep timer turns off." else detail, yes, no, danger, refuse) { if (ends) app.warned(answer) else answer() }
    }
    fun type(phrase: String = "", mine: Boolean = memory.mine) {
        memory.phrase = phrase
        memory.mine = mine
        app.go("#typing")
    }
    fun search(phrase: String) {
        // A cut in the middle of an emoji leaves half of it.
        val query = phrase.trim().take(180).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }.trimEnd()
        if (query.isEmpty()) return
        memory.remember(query)
        memory.voiceNotice = ""
        app.go(searchPath(query), Entry("", query, kind = if (memory.mine && !guest) LIBRARY_WANTED else ""), replace = app.place.path == "#typing")
    }

    // The page header and the site's menus

    override fun header(entry: Entry, button: HeaderButton) {
        val library = "library" in button.title.lowercase()
        handoff(if (library) if (button.on) "Remove this from your library?" else "Save this to your library?" else if (button.on) "Unsubscribe from ${entry.title}?" else "Subscribe to ${entry.title}?",
            "Its page opens on YouTube Music, with the same button.") { finish(entry.route) }
    }
    fun edit(entry: Entry) = handoff("Edit this playlist?", "It opens on YouTube Music, where Edit is in its menu.") { finish(entry.route) }
    fun fill(entry: Entry) = handoff("Add songs to this playlist?", "It opens on YouTube Music. Every song there has Save to playlist in its menu.") { finish(entry.route) }
    private fun place(entry: Entry) = JSONObject().put("document", app.document).put("route", entry.route).put("path", entry.path).put("title", entry.title).put("token", entry.menu).put("opens", true)
    private suspend fun ask(name: String, args: JSONObject): Boolean {
        val expected = app.owner ?: return false
        return try { session.accountScope("main") == expected && app.owner == expected && session.tell("main", name, args) }
        catch (_: ClientFailure) { false }
    }
    /** Opens the menu of one row, or of the whole page. The page checks the row, its address and its button again. */
    fun opener(entry: Entry, whole: Boolean = false): suspend () -> Boolean =
        { ask("openRowMenu", place(entry).apply { if (whole) put("path", entry.route) }) }
    /** The queue renews its buttons after each one. The row has to be the same one in the same queue. */
    fun opener(row: QueueRow): suspend () -> Boolean {
        val feed = transport?.queue
        val revision = feed?.revision
        return {
            val site = if (feed == null || revision.isNullOrEmpty()) null else withTimeoutOrNull(4_000) {
                snapshotFlow { feed.row(row.index)?.takeIf { feed.ready && feed.revision == revision && it.optString("title") == row.title } }.first { it != null }
            }
            site != null && site.optString("video").let { it.isNotEmpty() && row.path == "/watch?v=$it" } && sent("queueMenu", entry = site)
        }
    }
    override fun menu(entry: Entry) {
        if (!live(entry)) stage.sheet = Local.Menu(entry.copy(menu = "")) else stage.show(Local.Menu(entry), main.start(entry.path, opener(entry)))
    }
    override fun later(entry: Entry) = handoff("Save this episode for later?", if (entry.path.startsWith("/podcast/")) "It opens on YouTube Music, with the same choice in its menu." else "The page that lists it opens on YouTube Music. Choose it in the menu of its line there.") {
        finish(entry.path.takeIf { it.startsWith("/podcast/") } ?: entry.route)
    }
    override fun pageMenu(entry: Entry) {
        if (!live(entry)) stage.sheet = Local.Menu(entry.copy(menu = ""), whole = true)
        else stage.show(Local.Menu(entry, whole = true), main.start(entry.route, opener(entry, true)))
    }
    override fun choose(button: HeaderButton) {
        val route = browser?.page?.entries?.firstOrNull()?.route ?: return
        if (!button.opens) return handoff("Change “${button.title}”?", "This page opens on YouTube Music, with the same button.") { finish(route) }
        val old = browser?.page ?: return
        reading?.cancel()
        val visit = Visit()
        now {
            val page = there(visit) ?: return@now
            val named = page.choosers.filter { it.title == button.title && it.opens }
            val now = (named.firstOrNull { it.token == button.token } ?: named.singleOrNull())?.takeIf { page.extends(old) } ?: return@now refused("That list changed. Pull down to refresh the page.")
            stage.show(if (route.substringBefore('?') == "/charts") Local.Options("Charts for", find = "Find a country") else Local.Options(now.title), main.start { ask("pagePress", JSONObject().put("document", app.document).put("route", route).put("token", now.token).put("title", now.title)) })
        }
    }
    override fun elsewhere(title: String, detail: String, path: String) = handoff(title, detail) { finish(path) }
    override fun newPlaylist() = handoff("Make a playlist?", "Your playlists open on YouTube Music, with New playlist at the top.") { finish("/library/playlists") }

    /** Follows a line of a site menu. One that changes something is left to the person, in that same menu on the site. */
    fun press(operation: Operation, choice: Choice) {
        if (choice.path.isNotEmpty()) {
            stage.sheet = null
            if (choice.path.startsWith("/watch?")) play(choice.path) else open(choice.path)
            return
        }
        if (choice.kind == "rate") {
            return handoff("Rate this song?", if (operation.player) "The player opens on YouTube Music, with the same thumbs." else "The page that lists it opens on YouTube Music. The thumbs are in the menu of its line.", operation)
        }
        if (choice.token.isEmpty() || !Gate.looks(choice.kind, choice.section, choice.title)) {
            return handoff("${choice.title}?", if (operation.player) "The player opens on YouTube Music. Choose it in the same menu there." else "The page that lists it opens on YouTube Music. Choose it in the same menu there.", operation)
        }
        if (operation.busy || !operation.live || pressing === operation) return
        val turn = turn(operation.player)
        pressing = operation
        scope.launch {
            /** Nobody closed it and the account is the same, so its result may be said. */
            fun mine() = still(turn) && stage.work === operation
            try {
                // Another order or country makes another list. One that is on already changes nothing.
                val other = stage.sheet is Local.Options && !operation.player && !choice.on
                if (other) site?.stay()
                val taken = operation.press(choice)
                if (!mine()) return@launch
                if (taken != true) { stage.sheet = null; return@launch refused(player = operation.player) }
                if (stage.sheet is Local.Options) {
                    stage.sheet = null
                    // Nothing on the page says which rows belong to the new list. So the rows, and the name above them, stay as they are here.
                    if (other) said.show("“${choice.title}” opens on the original page. The rows here are the ones from before.", "Open page", run = ::visit)
                    return@launch
                }
                // The menu goes away and the credits should follow. If they don't, the sheet does not stay empty.
                if (operation.until(6_000) { operation.rows?.firstOrNull { it.kind == "credit" } } == null && mine()) { stage.sheet = null; refused("YouTube Music didn’t show the credits.", operation.player) }
            } finally { if (pressing === operation) pressing = null }
        }
    }
    /** The operation whose last press has no result yet. Its sheet takes no other press. */
    var pressing by mutableStateOf<Operation?>(null)
        private set

    /** The songs that belong to a playlist or album. An album's own songs say so themselves. What the site suggests below them is not part of it, and other pages have no songs of their own. */
    private fun members(entry: Entry): List<Entry> {
        val page = browser?.page?.takeIf { it.header?.route == entry.route } ?: return emptyList()
        val songs = page.rows.filter { it.path.startsWith("/watch?") }
        return songs.filter { if (page.album.isNotEmpty()) it.track else it.member }
    }

    /** The artists and the album that the song itself links to. */
    fun makers(menu: Local.Menu) = menu.entry.credits.ifEmpty { if (menu.player) transport?.links.orEmpty() else emptyList() }

    /** What this phone adds to the site's menu. */
    fun mine(menu: Local.Menu): List<MenuLine> = buildList {
        val entry = menu.entry
        val songs = if (menu.whole) members(menu.entry) else listOfNotNull(entry.takeIf { it.path.startsWith("/watch?") })
        if (songs.isNotEmpty() && !menu.player && !guest) {
            add(MenuLine(2, "Play next", Symbol.PlayNext, run = { queue(songs, true) }))
            add(MenuLine(3, "Add to queue", Symbol.Queue, run = { queue(songs, false) }))
        }
        val made = makers(menu)
        // The name is known, so the next page can show it at once.
        made.firstOrNull { it.path.startsWith("/browse/MPRE") || "list=OLAK" in it.path }?.let { add(MenuLine(9, "Go to album", Symbol.Album, run = { open(it.path, Entry(it.path, it.title, path = it.path)) })) }
        made.firstOrNull { it.path.startsWith("/channel/") }?.let { add(MenuLine(10, "Go to artist", Symbol.Person, run = { open(it.path, Entry(it.path, it.title, path = it.path)) })) }
        if (menu.player) {
            add(MenuLine(14, "Sleep timer", Symbol.Moon, run = { stage.sheet = null; stage.playerSheet = PlayerSheet.SLEEP }))
            add(MenuLine(15, "Stats for nerds", Symbol.Stats, run = { stage.sheet = null; stage.playerSheet = PlayerSheet.STATS }))
        }
        // Only your own playlist can be put in another order.
        val list = browser?.page?.header?.takeIf { entry.member && !menu.whole && !menu.player && !guest && it.kind == "Your playlist" }
        if (list != null) add(MenuLine(29, "Move to the top", Symbol.MoveTop, run = {
            stage.sheet = null
            handoff("Move “${entry.title}” to the top?", "“${list.title}” opens on YouTube Music, where you can change its order.") { finish(list.route) }
        }))
        // The site has no button here that surely opens its menu, so the rest is on its page.
        if (!menu.player && !guest && entry.menu.isEmpty() && entry.route.isNotEmpty())
            add(MenuLine(30, "More options", Symbol.Site, run = { stage.sheet = null; handoff("See all options of “${entry.title}”?", "This list opens on YouTube Music, with its own menu for each line.") { finish(entry.route) } }))
        val channel = Regex("/channel/UC[A-Za-z0-9_-]{22}").matchEntire(entry.path.ifEmpty { entry.route }.substringBefore('?'))?.value
        if (menu.whole && channel != null) {
            add(MenuLine(18, "Open channel on YouTube", Symbol.Site, run = {
                stage.sheet = null
                if (!app.system(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com$channel")))) said.show("No app on this phone can open it.")
            }, detail = "Opens your YouTube app or browser"))
            add(MenuLine(19, "Copy link", Symbol.Copy, run = { stage.sheet = null; app.copy("https://music.youtube.com$channel"); said.show("Copied") }))
        }
        if (menu.player || shareAddress(entry.path.ifEmpty { entry.route }) != null) add(MenuLine(20, "Share", Symbol.Share, run = { if (menu.player) shareSong() else share(entry) }))
    }

    override fun share(entry: Entry) {
        val link = shareAddress(entry.path.ifEmpty { entry.route }) ?: return said.show("This page has no public link.")
        val expected = app.owner
        scope.launch {
            val verified = expected == null || try { session.accountScope("main") == expected } catch (_: ClientFailure) { false }
            if (!verified || app.owner != expected) said.show("Could not check this item. Try again.")
            else stage.sheet = Local.Share(Shared(entry.title, entry.subtitle, entry.image, link, playedTo(entry)))
        }
    }
    /** How far the player is in this song, or 0 when it has another one. */
    private fun playedTo(entry: Entry) = transport?.track?.takeIf { entry.watch && !it.pauseOnly && it.id == entry.video }?.position ?: 0
    private fun shareSong() {
        val live = transport ?: return
        val track = live.track ?: return
        val turn = turn(player = true)
        scope.launch {
            val link = track.shareLink()
            val shown = live.canShare(track.id)
            // Without the proof it started under, nothing of the song comes back on screen.
            if (!still(turn)) return@launch
            if (link == null || !shown || live.track?.id != track.id) said.show("Could not check this song. Try again.")
            else stage.sheet = Local.Share(Shared(track.title, track.artist, track.image, link, track.position), player = true)
        }
    }
    /** Puts songs in the list this phone keeps. It never starts or stops the music, also when nothing plays. */
    private fun queue(songs: List<Entry>, next: Boolean) {
        val live = transport
        stage.sheet = null
        val idle = live?.track == null
        val count = live?.enqueue(songs, next)
        val name = songs.first().title
        val text = when {
            count == null -> "Could not check the account, so nothing was added. Try again."
            count == 0 -> "The queue is full. $MOST added songs can wait."
            count < songs.size -> "Only $count of ${songs.size} songs added. $MOST can wait."
            idle && count == 1 -> "“$name” waits. It plays after the next song you start."
            idle -> "$count songs wait. They play after the next song you start."
            count > 1 -> "$count songs added to the queue"
            next -> "“$name” plays next"
            else -> "Added to queue"
        }
        // The queue is part of the player, so without one there is nothing to look at yet.
        if (idle) said.show(text) else said.show(text, "View") { stage.lift.open(); stage.panel = "Up next" }
    }

    // Player

    fun now(): Now {
        val live = transport
        val track = live?.track?.let { row ->
            // The page doesn't always name its song. A press can, but only the song it was for, not another one the site opened.
            val song = app.pressed?.takeIf { row.title.isBlank() && !row.ad && it.title.isNotEmpty() && it.id == row.id && it.owner == app.owner && (live.coming || live.stall != null) }
            if (song == null) row else row.copy(title = song.title, artist = song.artist, image = song.image)
        }
        if (track == null) app.resting?.let { return Now(resting(it)) }
        return Now(track, live?.rating.orEmpty(), live?.links.orEmpty(), live?.error.orEmpty(), live?.sleepAt ?: 0,
            track != null && live.sleepsAfter && live.sleepAtEnd == track.id, track == null,
            // Without a song that is proven right now there is no picture either.
            stage.video && track != null && track.id.isNotBlank() && !track.failed, live?.failure, live?.stays == true, stage.covers, stalled(live), app.starting || live?.coming == true, live?.startable == true && !app.starting,
            when (live?.stall) { Transport.Stall.OTHER -> "Play this one"; Transport.Stall.SAME -> "Go on with it"; else -> "Start it" })
    }
    /** What the music waits for, in words. Empty while nothing holds it up. */
    private fun stalled(live: Transport?): String {
        val track = live?.track
        return when (live?.stall) {
            null -> if (live?.slow != true) "" else if (track?.ad == true) "This ad is taking longer than usual." else "This song is taking longer than usual."
            Transport.Stall.START -> "This song didn’t start."
            Transport.Stall.LOST -> "Playback couldn’t be confirmed."
            Transport.Stall.SAME -> "The song didn’t change, so the music is paused."
            Transport.Stall.OTHER -> "YouTube Music opened a different song, so it is paused."
            Transport.Stall.AD -> "An ad is in the way. It can only go on in YouTube Music’s own player."
        }
    }
    /** A song that waits without a player. It has a Play button and nothing that would need one. */
    private fun resting(spot: Spot) = Track(spot.id, spot.title, spot.artist, false, spot.second, spot.length, false, false,
        emptySet(), "resting", emptyList(), 0, false, "", "", spot.image, 1f, 0, 0, null, false, "", "")
    /** Opens the full player. A song that waits has none yet. */
    fun expand() { if (transport?.track != null || app.playing || app.starting) stage.lift.open() else if (app.resting != null) said.show("Press play to go on with this song.") }
    fun stopMusic() = app.stopAll()
    val still get() = transport?.still.orEmpty()
    fun goOn(token: String) { transport?.command("still", press = token, onRefused = { said.show("The music didn’t go on. Press play.") }) }
    /** True once the player took it. */
    private suspend fun sent(action: String, menu: String? = null, entry: JSONObject? = null): Boolean {
        val answer = CompletableDeferred<Boolean>()
        transport?.command(action, menu = menu, entry = entry, onRefused = { answer.complete(false) }, onAccepted = { answer.complete(true) }) ?: return false
        return withTimeoutOrNull(4_000) { answer.await() } == true
    }
    val deck = object : Deck {
        override fun send(action: String) {
            if (action == "play") app.resting?.let { return app.goOn(it) }
            val live = transport ?: return
            when (action) {
                "next" -> next()
                "repeat" -> live.command(action, onRefused = { said.show("The player didn’t change.") }, onAccepted = {
                    scope.launch { if (withTimeoutOrNull(2_000) { snapshotFlow { one(live.track?.repeatLabel.orEmpty()) }.first { it } } == true) said.show("Repeating this song") }
                })
                "shuffle", "skipAd" -> live.command(action, onRefused = { said.show("The player didn’t change.") })
                else -> live.command(action)
            }
        }
        override val mark get() = if (ALONE) null else transport?.mark
        override fun skip(failure: Failure, since: Int?) {
            val live = transport ?: return
            if (since != null && (ALONE || live.stays || !live.goesOn(since))) return
            // Five seconds may have passed. Another song, account or player is not the one that failed.
            if (live.failure == failure && !live.skipFailed()) app.stopFailed()
        }
        override fun stay(failure: Failure) { transport?.stay(failure) }
        override fun next() { transport?.next() }
        override fun seek(second: Long) { transport?.command("seek", seconds = second) }
        override fun rate() = handoff("Rate this song?", "The player opens on YouTube Music, with the same thumbs.", true) { app.openPlayer() }
        override fun mode(video: Boolean) {
            if (!video) { stage.video = false; stage.full = false; scope.launch { sent("stage", "off"); sent("audio") }; return }
            scope.launch {
                val shown = sent("video") || (transport?.track?.controls?.contains("audio") == true)
                if (shown && sent("stage", "on")) stage.video = true else said.show("The video opens on the original page.", "Open") { visit() }
            }
        }
        override fun menu() {
            val track = transport?.track ?: return
            stage.show(Local.Menu(Entry("player", track.title, track.artist, track.image, path = "/watch?v=${track.id}"), player = true),
                this@Desk.player.start("/watch?v=${track.id}") { transport?.track?.let { it.id == track.id && sent("songMenu", it.songMenu) } == true })
        }
        override fun speed() { stage.playerSheet = PlayerSheet.SPEED }
        override fun sleep() { stage.playerSheet = PlayerSheet.SLEEP }
        override fun advertiser() = visit()
        override fun cast() = this@Desk.cast()
        override fun full() { stage.full = true }
        override fun stop() = stopMusic()
        override fun visit() = app.openPlayer()
    }
    fun quality() {
        stage.show(Local.Options("Video quality", player = true), player.start { sent("videoMenu", transport?.track?.videoMenu) })
    }

    val line = object : QueueDeck {
        private fun stale() { said.show("The queue has changed, so nothing was done. Try again.", player = true) }
        /** The songs of the site's queue among [rows] that are still in the place they were shown in. */
        private fun places(live: Transport, rows: List<QueueRow>): List<Int> {
            val open = live.movable.orEmpty()
            return rows.filter { it.entry == null && it.index in open && it.revision == live.queue.revision }.map { it.index }
        }
        /** Offers Undo, and says so when not everything could go back. */
        private fun undoable(text: String, live: Transport, taken: Transport.Taken) = said.show(text, "Undo", player = true) {
            val back = live.giveBack(taken)
            if (back < taken.all || taken.changed && live.queuePlan === taken.made) said.show(if (back == 0) "That can’t be undone any more. The queue has changed." else "$back of ${taken.all} songs are back. The queue has changed since.", player = true)
        }
        override fun play(row: QueueRow) {
            val live = transport ?: return
            if (row.entry != null) { stage.sheet = null; stage.video = false; row.added?.let(live::playAdded) }
            else live.queue.row(row.index)?.let(live::playEntry)
        }
        override fun menu(row: QueueRow) {
            if (row.entry != null) return this@Desk.menu(row.entry)
            if (!row.opens) return handoff("Open the options of “${row.title}”?", "The player opens on YouTube Music, with the same button in its queue.", true) { app.openPlayer() }
            // Without the song itself nothing can tell its menu from another one.
            if (row.path.isEmpty()) return said.show("YouTube Music didn’t say which song this is.", "Open player") { app.openPlayer() }
            stage.show(Local.Menu(Entry("queue", row.title, row.detail, row.image), player = true), player.start(row.path, opener(row)))
        }
        override fun move(row: QueueRow, target: QueueRow): Boolean {
            val live = transport ?: return false
            val done = if (row.added != null && target.added != null) live.move(row.added, target.added)
                else places(live, listOf(row, target)).size == 2 && live.alter { move(row.index, order.indexOf(target.index)) }?.second == true
            if (!done) stale()
            return done
        }
        override fun remove(rows: List<QueueRow>) {
            val live = transport ?: return
            val site = places(live, rows)
            val taken = live.take(rows.mapNotNull { it.added }, if (site.isEmpty()) null else ({ site.fold(this) { next, index -> next.remove(index) } }))
            when {
                taken.all == 0 -> stale()
                taken.all < rows.size -> undoable("Only ${taken.all} of ${rows.size} songs removed. The queue has changed.", live, taken)
                else -> undoable(if (rows.size == 1) "Removed from the queue" else "${rows.size} songs removed", live, taken)
            }
        }
        override fun shuffle() {
            val live = transport ?: return
            if (live.alter { shuffle(live.queue.current) } == null) return stale()
            live.mixWaiting()
        }
        override fun clear(shown: QueueView) {
            val live = transport ?: return
            val at = live.queue.current
            // The question was about the queue on screen when it opened.
            if (live.movable == null || shown.basis != live.basis()) return stale()
            undoable("Your list is cleared", live, live.take(live.waiting) { end(at) })
        }
        override fun restore() { transport?.arrange(null) }
        override fun tune(chip: HeaderButton) { transport?.command("tune", menu = chip.title, press = chip.token, onRefused = { said.show("The mix didn’t change. Try again.") }) }
        override fun autoplay() = handoff("Change autoplay?", "The switch is in the queue of YouTube Music’s own player.", true) { app.openPlayer() }
        override fun save() = handoff("Save songs from the queue?", "The player opens on YouTube Music. Its queue has Save, and every song there has Save to playlist in its menu.", true) { app.openPlayer() }
        override fun find() = open("#search")
        override fun turn(page: Int) { transport?.queue?.turn(page) }
        override fun retry() { transport?.retryQueue() }
        override fun visit() = app.openPlayer()
    }

    // Settings

    fun openSettings() {
        settings?.close()
        settings = main.start {
            fun menu(section: String) = JSONObject().put("document", app.document).put("section", section).put("opens", true)
            if (!ask("accountMenu", menu("profile"))) return@start false
            var open = false
            repeat(4) { if (!open) { delay(300); open = ask("accountMenu", menu("settings")) } }
            open
        }
    }
    /** Opens one page of the settings. False when it can't be opened from here. */
    fun turnTo(tab: Choice): Boolean {
        val operation = settings ?: return false
        // Without a token this phone can't open the page, so the person does.
        if (tab.token.isEmpty()) {
            handoff("Open “${tab.title}”?", "The settings open on YouTube Music, with this page in their list.") { bySettings() }
            return false
        }
        val turn = turn()
        scope.launch { if (operation.press(tab) != true && still(turn) && settings === operation) refused() }
        return true
    }
    /** Leaves the settings to the person, on the page of the site that is open now. */
    fun bySettings() { settings?.let(::finishThere) ?: visit() }
    fun closeSettings() { settings?.close(); settings = null }

    /**
     * Ends everything that belonged to the account or page that is gone, and takes its content off the screen. On the way to a page the
     * person asked for, with [moving], the page before still slides away, but only as its shapes and what is public about it.
     */
    fun lost(moving: Boolean = false, had: Boolean = true) {
        stop()
        if (had) stage.withdraw()
        stage.close(private = true)
        if (moving) stage.step() else stage.drop()
    }
    fun stop() { turns++; playerTurns++; pressing = null; settings = null; main.stop(); player.stop() }
    /** The player's account is no longer certain. What it showed goes at once, and no job that used it says anything more. The catalogue has its own proof. */
    fun playerLost() { app.placeVideo(null); stage.covers++; playerTurns++; player.stop(); stage.hidePlayer() }
}
