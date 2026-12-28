package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/** What is open above the current page. */
@Stable internal class Stage(private val scope: CoroutineScope) {
    private var open by mutableStateOf<Local?>(null)
    /** What the open sheet reads from the site. It ends with the sheet, however that goes. */
    var work by mutableStateOf<Operation?>(null)
        private set
    var sheet: Local?
        get() = open
        set(value) { if (value !== open) detach()?.close(); open = value }
    fun show(sheet: Local, operation: Operation) { val old = detach(); open = sheet; work = operation; if (old !== operation) old?.close() }
    /** Takes the operation out of the sheet without ending it. */
    fun detach(): Operation? = work.also { work = null }
    val pages: SnapshotStateList<Local> = mutableStateListOf()
    var question by mutableStateOf<Question?>(null)
    /** Counts questions taken away with the account they named, so none of them fades out with its text. */
    var cut by mutableIntStateOf(0)
        private set
    val messages = Messages()
    val lift = Lift(scope)
    var panel by mutableStateOf<String?>(null)
    var playerSheet by mutableStateOf<PlayerSheet?>(null)
    var full by mutableStateOf(false)
    var video by mutableStateOf(false)
    /** The account Add songs was opened for. */
    var filler: String? = null
    /** The place Add songs opened to look for songs, or -1. */
    var detour by mutableLongStateOf(-1)
    val held: SnapshotStateList<() -> Unit> = mutableStateListOf()
    /** How far a Back gesture has pulled the top page, from 0 to 1. */
    val pulled = Animatable(0f)

    val busy get() = full || held.isNotEmpty() || panel != null || lift.up || pages.isNotEmpty()

    /** Counts the times the account's proof was lost. What was drawn under an older one never comes back on its own. */
    var proofs by mutableIntStateOf(0)
        private set
    /** Null when no gesture is running, false for one whose page was taken away. That one moves and closes nothing. */
    private var gesture: Boolean? = null

    /** Ends a half-finished Back gesture with the page it was holding. */
    fun drop() {
        proofs++
        if (gesture != true) return
        gesture = false
        scope.launch { pulled.snapTo(0f); if (lift.up) lift.far.snapTo(1f) }
    }
    fun grab() { gesture = true; drag(0f) }
    /** False when the gesture had lost its page, so letting go does nothing. */
    fun letGo(): Boolean = (gesture != false).also { gesture = null }
    fun drag(part: Float) { if (gesture == true) scope.launch { if (gesture != true) return@launch; if (lift.up && panel == null && held.isEmpty()) lift.far.snapTo(1f - part * .12f) else pulled.snapTo(part) } }
    fun rest() { gesture = null; scope.launch { if (lift.up) lift.far.animateTo(1f, Motion.settle()) }; scope.launch { pulled.animateTo(0f, Motion.settle()) } }

    /** Takes away the menus and sheets of what is playing. An open panel stays, empty until the player proves itself again. */
    fun hidePlayer() {
        // A sheet on its way out still shows its last lines. Unless another one took its place, that ends here as well.
        if (sheet?.player != false) { sheet = null; gone++ }
        playerSheet = null
        full = false
        messages.discardPlayer()
    }
    /** Counts the times the player's sheets were taken away, so none of them slides out with its content. */
    var gone by mutableIntStateOf(0)
        private set

    /** Closes the topmost thing. False when only the page itself is left. */
    fun back(): Boolean {
        scope.launch { pulled.animateTo(0f, Motion.quick()) }
        when {
            full -> full = false
            held.isNotEmpty() -> held.last()()
            panel != null -> panel = null
            lift.up -> lift.shut()
            pages.isNotEmpty() -> pages.removeAt(pages.lastIndex)
            else -> return false
        }
        return true
    }

    fun close(private: Boolean = false) {
        if (!private || sheet?.private == true) sheet = null
        if (private) {
            pages.removeAll { it.private && !it.stays }
            if (question != null && question?.plain != true) { question = null; cut++ }
            messages.discard()
        } else pages.clear()
        if (!private) { panel = null; if (lift.up) lift.shut() }
    }

    fun closePlayer() { full = false; video = false; panel = null; playerSheet = null; if (lift.up) lift.shut() }
}

/** Turns what people press into one checked request each, and says what came of it. */
@Stable internal class Desk(private val app: MainActivity, val stage: Stage, private val session: Session, private val scope: CoroutineScope) : Host {
    val main = Lane(session, "main", scope, { app.document.takeIf { app.owner != null } }) { app.owner }
    val player = Lane(session, "player", scope, { app.playerDocument.takeIf { it.isNotEmpty() } }) { app.owner }
    /** Shared with everything else that changes the account, and kept when this desk is made again. */
    val ledger = app.ledger
    val lists = PlaylistWork(this, scope)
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
    var browser by mutableStateOf<Browser?>(null)
    private val memory get() = app.catalogMemory
    val transport get() = app.transport
    val owner get() = app.owner
    val document get() = app.document
    val playerDocument get() = app.playerDocument
    private val said get() = stage.messages

    override val song: Playing? get() = transport?.track?.takeIf { !it.pauseOnly }?.let { Playing(it.id, it.playing) }
    override val guest get() = app.owner == null && app.touring
    override val casting get() = false

    fun refused(what: String = "YouTube Music didn’t take that.", player: Boolean = false) = said.show(what, "Open page", player = player, run = ::visit)
    /** For a change nobody can vouch for. It stays open until the person has seen [path] on the site and says so. */
    fun unclear(what: String, effect: String = "", path: String = "", player: Boolean = false) {
        val expected = app.owner
        said.show(what, "Check on YouTube Music", player = player) {
            if (effect.isEmpty() || expected == null) visit() else { stage.close(); app.review(Review(expected, effect, path)) }
        }
    }
    /** Asks for the result once the person is back from the site. Only their yes ends the attempt. */
    fun reviewed(review: Review) {
        if (review.owner != app.owner) return
        ask("Did you see the result?", "You were on YouTube Music to check a change that had no answer. If you saw how it ended, you can use that button again.", "I saw it", "Not yet") { ledger.clear(review.owner, review.what) }
    }
    /** The page where a person can finish something about [item] themselves. A song in a playlist is found in that playlist. */
    fun siteOf(item: String): String {
        val list = android.net.Uri.parse(item).getQueryParameter("list").orEmpty()
        return when {
            list.isNotEmpty() -> "/playlist?list=" + android.net.Uri.encode(list)
            item.startsWith("/watch") || item.isEmpty() -> ""
            else -> item
        }
    }
    /** Leaves a change to the person, on the site's own page of the same item. Whatever the site had open for it is closed first. */
    fun finishThere(operation: Operation?) {
        val item = operation?.item.orEmpty()
        val player = operation?.player == true
        operation?.close()
        stage.close()
        if (player) app.openPlayer() else app.visitPlace(siteOf(item))
    }
    /** The same for a page whose address is known. */
    fun finish(route: String) { stage.close(); app.visitPlace(route) }
    /** For what only the site's own player can do. */
    fun byPlayer(what: String) = said.show(what, "Open player") { app.openPlayer() }

    // Pages

    override fun open(path: String, hint: Entry?) {
        if (path.startsWith("#") || path.startsWith("/") && !path.startsWith("//")) { stage.close(); app.go(path, hint) }
    }
    override fun play(path: String, hint: Entry?) {
        stage.sheet = null
        if (guest) { ask("Play on YouTube Music?", "Without an account, music plays on the original page. Sign in to play it here.", "Open page") { app.visitDestination(path) }; return }
        if (path.startsWith("/podcast/")) return open(path, hint)
        stage.video = false
        app.play(path)
    }
    override fun back() { app.back() }
    override fun retry() { app.reload() }
    override fun visit() { stage.close(); app.visit() }
    override fun account() { stage.sheet = Local.Switcher }
    override fun signIn() = visit()
    override fun voice() = app.voiceSearch()
    override fun local(place: Local) { if (place is Local.Add) { stage.filler = app.owner; lists.added = emptySet() }
        if (place.page) { stage.sheet = null; if (stage.pages.lastOrNull() != place) stage.pages.add(place) } else stage.sheet = place }
    override fun next() { val page = browser ?: return; scope.launch { page.turn() } }
    override fun more(shelf: Shelf) { if (shelf.more.isNotEmpty()) open(shelf.more, Entry("", shelf.title)) else local(Local.ShelfOf(shelf)) }
    override fun mood(entry: Entry) {
        if (guest) return ask("Open ${entry.title} on YouTube Music?", "Sign in to browse moods here.", "Open page") { visit() }
        app.choose(entry.path.removePrefix("mood:"), entry.title, true) { if (!it) refused("This mood changed. Pull down to refresh the page.") }
    }
    override fun filter(filter: SiteFilter) {
        if (guest) return ask("Sign in for ${filter.title}?", "The filters work once you sign in.", "Sign in") { signIn() }
        app.choose(filter.token, filter.title, false) { if (!it) refused("That filter changed. Try it again.") }
    }
    override fun cast() {
        val shown = android.os.Build.VERSION.SDK_INT >= 34 && runCatching { android.media.MediaRouter2.getInstance(app).showSystemOutputSwitcher() }.getOrDefault(false)
        if (!shown && !app.system(android.content.Intent(android.provider.Settings.ACTION_SOUND_SETTINGS))) said.show("Choose the speaker in Android’s settings.")
    }
    fun ask(title: String, detail: String, yes: String, no: String = "Cancel", danger: Boolean = false, answer: () -> Unit) {
        stage.question = Question(title, detail, yes, no, danger, answer = answer)
    }
    fun type(phrase: String = "", mine: Boolean = memory.mine) {
        memory.phrase = phrase
        memory.mine = mine
        app.go("#typing")
    }
    fun search(phrase: String) {
        val query = phrase.trim().take(180)
        if (query.isEmpty()) return
        memory.remember(query)
        memory.voiceNotice = ""
        app.go("/search?q=" + android.net.Uri.encode(query), replace = app.place.path == "#typing")
    }

    // The page header and the site's menus

    override fun header(entry: Entry, button: HeaderButton) {
        val page = browser ?: return
        val owner = app.owner ?: return refused()
        val word = button.title.lowercase()
        val what = (if ("library" in word) "library " else if ("subscri" in word) "subscribe " else return refused()) + idOf(entry.route)
        val goal = if (button.on) "off" else "on"
        // The page already shows what the open attempt asked for.
        if (ledger.wanted(owner, what).let { it != null && it != goal }) ledger.clear(owner, what)
        if (waits(what, button.title, entry.route)) return
        if (!ledger.add(owner, what, goal)) return unsaved()
        scope.launch {
            val done = page.press(button)
            if (done == true || done == null) ledger.clear(owner, what)
            if (done == null) return@launch
            if (!done) { if (browser === page) unclear("YouTube Music hasn’t confirmed the change.", what, entry.route) }
            else said.show(when {
                "library" in button.title.lowercase() -> if (button.on) "Removed from your library" else "Saved to your library"
                button.title.startsWith("Subscri", true) -> if (button.on) "Unsubscribed" else "Subscribed"
                else -> button.title
            })
        }
    }
    private fun place(entry: Entry) = JSONObject().put("document", app.document).put("route", entry.route).put("path", entry.path).put("title", entry.title).put("token", entry.menu)
    private suspend fun ask(name: String, args: JSONObject): Boolean {
        val expected = app.owner ?: return false
        return try { session.accountScope("main") == expected && app.owner == expected && session.control("main", name, args, Arguments) { it == "true" } }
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
            site != null && site.optString("video").let { it.isNotEmpty() && row.path == "/watch?v=$it" } && sent("queueMenu", entry = site) == true
        }
    }
    /** Shows the site's own words about one operation. Undo goes back to that same operation. */
    private fun note(operation: Operation, choice: Choice) {
        if (!operation.live) return
        val again = choice.path.isNotEmpty() || choice.token.isNotEmpty()
        said.show(choice.title, if (again) choice.detail else "", player = operation.player) {
            if (choice.path.isNotEmpty()) open(choice.path) else scope.launch {
                val turn = turn(operation.player)
                if (operation.press(choice) != true && still(turn)) unclear("YouTube Music hasn’t confirmed that.", player = operation.player)
            }
        }
    }
    override fun menu(entry: Entry) {
        if (entry.menu.isEmpty()) stage.sheet = Local.Menu(entry) else stage.show(Local.Menu(entry), main.start(entry.path, said = ::note, opener = opener(entry)))
    }
    override fun later(entry: Entry) {
        if (entry.menu.isEmpty()) return menu(entry)
        val operation = main.start(entry.path, said = ::note, opener = opener(entry))
        scope.launch {
            val line = operation.await { it.kind == "choice" && "later" in it.title.lowercase() }
            when {
                !operation.live && !operation.failed -> Unit
                line == null -> { operation.close(); refused("YouTube Music didn’t offer to save this episode.") }
                line.title.startsWith("Remove", true) -> { operation.close(); said.show("Already in Episodes for later") }
                else -> settle(operation, line)
            }
        }
    }
    override fun pageMenu(entry: Entry) {
        if (entry.menu.isEmpty()) stage.sheet = Local.Menu(entry, whole = true)
        else stage.show(Local.Menu(entry, whole = true), main.start(entry.route, said = ::note, opener = opener(entry, true)))
    }
    override fun choose(button: HeaderButton) {
        val route = browser?.page?.entries?.firstOrNull()?.route ?: return
        stage.show(Local.Options(button.title), main.start(said = ::note) { ask("pagePress", JSONObject().put("document", app.document).put("route", route).put("token", button.token).put("title", button.title)) })
    }
    override fun newPlaylist() {
        val page = browser?.page ?: return
        val ask = page.newPlaylist
        if (ask == null) { open("/library/playlists"); return said.show("Press + in Playlists to make one.", plain = true) }
        stage.show(Local.NewPlaylist, main.start(said = ::note) { ask("openPlaylistDialog", JSONObject().put("document", app.document).put("route", page.entries.first().route).put("token", ask.path).put("label", ask.title)) })
    }

    private val immediate = Regex("(?i)^(?:(?:save|add) .*(?:library|later)|remove .*|mark as .*|(?:un)?pin .*|not interested|hide.*|don.t recommend.*)$")

    /** What a line would change, by ID and kind. Every place that offers the same change gets the same words. */
    private fun effect(operation: Operation, choice: Choice): String {
        val id = idOf(operation.item).ifEmpty { "queue" }
        val word = choice.title.lowercase()
        return when {
            choice.kind == "rate" -> "rate $id"
            choice.kind == "playlist" -> "add $id ${choice.target}"
            choice.kind == "button" -> "${choice.section.ifEmpty { "answer" }} $id ${choice.target.ifEmpty { operation.expected }}"
            "library" in word -> "library $id"
            "later" in word -> "later $id"
            "pin " in word -> "pin $id"
            "played" in word -> "played $id"
            "playlist" in word -> "remove $id ${android.net.Uri.parse(operation.item).getQueryParameter("list").orEmpty()}"
            "history" in word -> "history $id"
            "queue" in word -> "queue $id"
            else -> "hide $id"
        }
    }
    /** Where a line leads: on or off. Empty for a change that cannot be read back. */
    private fun wanted(choice: Choice) = when {
        choice.kind == "rate" -> if (choice.on) "none" else choice.title + "d"
        Regex("(?i)^(?:save|add) .*(?:library|later)|^pin .*|^mark as played").containsMatchIn(choice.title) -> "on"
        Regex("(?i)^remove .*(?:library|later)|^unpin .*|^mark as unplayed").containsMatchIn(choice.title) -> "off"
        else -> ""
    }
    /** Asks for a look on the site instead of sending something twice. True when there is such an attempt. */
    private fun waits(what: String, title: String, item: String, player: Boolean = false): Boolean {
        if (!ledger.has(app.owner, what)) return false
        unclear("YouTube Music hasn’t confirmed “$title” yet.", what, siteOf(item), player)
        return true
    }
    private fun unsaved() = said.show("This change couldn’t be written down on this phone, so it wasn’t sent.")

    /** Presses a line that acts at once. Only words about this very item, or the opposite line in its menu, say that it worked. */
    private suspend fun settle(operation: Operation, choice: Choice) {
        val owner = app.owner
        val turn = turn(operation.player)
        val what = effect(operation, choice)
        val goal = wanted(choice)
        // The menu now offers the way back from the open attempt, so that one worked.
        if (goal.isNotEmpty() && ledger.wanted(owner, what).let { it != null && it.isNotEmpty() && it != goal }) ledger.clear(owner, what)
        if (waits(what, choice.title, operation.item, operation.player)) return operation.close()
        if (!ledger.add(owner, what, goal)) { operation.close(); return unsaved() }
        if (operation.press(choice) == false) {
            ledger.clear(owner, what)
            val tell = operation.live && still(turn)
            operation.close()
            if (tell) refused()
            return
        }
        operation.release()
        val words = operation.until(6_000) { operation.heard }
        if (words?.section == "tied") return ledger.clear(owner, what)
        if (goal.isNotEmpty() && still(turn)) {
            val again = operation.again()
            try {
                if (again?.until(9_000) { again.rows?.firstOrNull { row -> row.kind == "choice" && wanted(row).let { it.isNotEmpty() && it != goal } && effect(again, row) == what } } != null) {
                    ledger.clear(owner, what)
                    if (words == null && still(turn)) said.show("Done")
                    return
                }
            } finally { again?.close() }
        }
        // The site's own words are already on screen. The attempt stays open, and pressing it again offers the check.
        if (words == null && still(turn) && (operation.live || operation.failed)) unclear("YouTube Music hasn’t confirmed “${choice.title}” yet.", what, siteOf(operation.item), operation.player)
    }

    /** What the site says about a song's rating in a menu: liked, disliked or none. */
    private fun rating(rows: List<Choice>?): String? {
        val thumbs = rows.orEmpty().filter { it.kind == "rate" && it.known }
        return thumbs.firstOrNull { it.on }?.let { it.title + "d" } ?: if (thumbs.size == 2) "none" else null
    }

    /** Presses a thumb in a menu and reads the thumb back, from the same menu or from a fresh one. */
    private suspend fun thumb(operation: Operation, choice: Choice) {
        val owner = app.owner
        val turn = turn(operation.player)
        val what = effect(operation, choice)
        val goal = wanted(choice)
        ledger.wanted(owner, what)?.let { if (it == rating(operation.rows)) ledger.clear(owner, what) }
        if (ledger.has(owner, what)) { if (stage.work === operation) stage.sheet = null; waits(what, "your rating", operation.item, operation.player); return }
        if (!ledger.add(owner, what, goal)) return unsaved()
        val taken = operation.press(choice)
        val done = taken != false && (operation.until(5_000) { if (rating(operation.rows) == goal) Unit else null } != null || run {
            val again = operation.again()
            try { again?.until(9_000) { if (rating(again.rows) == goal) Unit else null } != null } finally { again?.close() }
        })
        if (done || taken == false) ledger.clear(owner, what)
        if (!still(turn)) return
        if (done) { if (!operation.live && stage.work === operation) stage.sheet = null; return }
        if (stage.work === operation) stage.sheet = null else return
        if (taken == false) refused() else unclear("YouTube Music hasn’t confirmed your rating yet.", what, siteOf(operation.item), operation.player)
    }

    /** Presses a line of a site menu for the operation that showed it. */
    fun press(operation: Operation, choice: Choice) {
        if (choice.section == "site") return finishThere(stage.detach() ?: operation)
        if (choice.path.isNotEmpty()) {
            stage.sheet = null
            if (choice.path.startsWith("/watch?")) play(choice.path) else open(choice.path)
            return
        }
        if (operation.busy || !operation.live || pressing === operation || lists.takes(operation, choice)) return
        val open = stage.sheet
        if (open is Local.Menu && open.whole && choice.title.equals("Edit playlist", true)) {
            stage.detach()
            return lists.edit(open.entry, operation to choice)
        }
        if (choice.kind == "choice" && immediate.matches(choice.title)) {
            stage.detach()
            stage.sheet = null
            scope.launch { settle(operation, choice) }
            return
        }
        if (choice.kind == "playlist" && choice.section != "same") return
        val turn = turn(operation.player)
        pressing = operation
        scope.launch {
            fun leave(quiet: Boolean = true) { if (stage.work === operation) { if (quiet) stage.detach()?.release(); stage.sheet = null } }
            /** Nobody closed it and the account is the same, so its result may be said. */
            fun mine() = still(turn) && stage.work === operation
            try {
                if (choice.kind == "rate") return@launch thumb(operation, choice)
                if (choice.kind == "playlist") {
                    val list = Destination(choice.target, choice.title)
                    val end = lists.pick(operation, choice, list)
                    if (!mine()) return@launch
                    val asks = operation.live && operation.rows.orEmpty().any { it.kind == "dialog" }
                    when (end) {
                        Outcome.CONFIRMED -> { val told = operation.heard?.section == "tied"; leave(); if (!told) said.show("Saved to ${list.title}", player = operation.player) }
                        Outcome.REFUSED -> if (!asks) { leave(false); refused("YouTube Music didn’t save it to ${list.title}.", operation.player) }
                        Outcome.UNKNOWN -> { leave(false); unclear("YouTube Music hasn’t confirmed “${list.title}” yet.", lists.effect(operation.item, list.id), "/playlist?list=" + list.id, operation.player) }
                    }
                    return@launch
                }
                val answer = choice.kind == "button" && choice.title != "New playlist" && !Regex("(?i)^(?:cancel|close|no)$").matches(choice.title)
                val owner = app.owner
                // The question names the playlist, the button only says yes.
                val about = operation.rows.orEmpty().firstOrNull { it.kind == "dialog" }
                val what = effect(operation, choice.copy(section = about?.section.orEmpty(), target = about?.target.orEmpty()))
                if (answer) {
                    if (waits(what, choice.title, operation.item, operation.player)) return@launch leave(false)
                    if (!ledger.add(owner, what)) { leave(false); return@launch unsaved() }
                }
                val taken = operation.press(choice)
                if (answer && taken == false) ledger.clear(owner, what)
                if (!mine()) return@launch
                if (taken == false) { if (operation.live || operation.failed) refused(); return@launch }
                when {
                    choice.kind == "button" && Regex("(?i)^(?:cancel|close|no)$").matches(choice.title) -> leave(false)
                    answer -> {
                        leave()
                        // An answer has to name the same item. Other words are shown, and the attempt stays open.
                        if (operation.until(6_000) { operation.heard?.takeIf { it.section == "tied" } } != null) ledger.clear(owner, what)
                        else if (still(turn) && (operation.live || operation.failed)) unclear("YouTube Music hasn’t confirmed “${choice.title}” yet.", what, siteOf(operation.item), operation.player)
                    }
                    choice.kind == "choice" && stage.sheet is Local.Options -> leave(false)
                    taken == null -> { leave(false); unclear("YouTube Music hasn’t confirmed “${choice.title}” yet.", player = operation.player) }
                    // The menu goes away and something else should follow. If nothing does, the sheet does not stay empty.
                    choice.kind == "choice" -> scope.launch {
                        delay(800)
                        if (operation.until(6_000) { if (operation.rows.isNullOrEmpty() && operation.heard == null) null else Unit } == null && mine()) {
                            leave(false)
                            unclear("YouTube Music didn’t show anything for “${choice.title}”.", player = operation.player)
                        }
                    }
                }
            } finally { if (pressing === operation) pressing = null }
        }
    }
    /** The operation whose last press has no result yet. Its sheet takes no other press. */
    var pressing by mutableStateOf<Operation?>(null)
        private set
    /** Goes to the item on the site's own page, for a choice that cannot be read here. */
    fun byHand() = finishThere(stage.detach() ?: lists.takeEditor())

    /** What this phone adds to the site's menu. */
    fun mine(menu: Local.Menu): List<MenuLine> = buildList {
        val entry = menu.entry
        val songs = if (menu.whole) browser?.page?.rows.orEmpty().filter { it.path.startsWith("/watch?") } else listOfNotNull(entry.takeIf { it.path.startsWith("/watch?") })
        if (songs.isNotEmpty() && !menu.player && !guest) {
            add(MenuLine(2, "Play next", Symbol.PlayNext, run = { queue(songs, true) }))
            add(MenuLine(3, "Add to queue", Symbol.Queue, run = { queue(songs, false) }))
        }
        val made = entry.credits.ifEmpty { if (menu.player) transport?.links.orEmpty() else emptyList() }
        made.firstOrNull { it.path.startsWith("/browse/MPRE") || "list=OLAK" in it.path }?.let { add(MenuLine(9, "Go to album", Symbol.Album, run = { open(it.path) })) }
        made.firstOrNull { it.path.startsWith("/channel/") }?.let { add(MenuLine(10, "Go to artist", Symbol.Person, run = { open(it.path) })) }
        if (menu.player) {
            add(MenuLine(14, "Sleep timer", Symbol.Moon, run = { stage.sheet = null; stage.playerSheet = PlayerSheet.SLEEP }))
            add(MenuLine(15, "Stats for nerds", Symbol.Stats, run = { stage.sheet = null; stage.playerSheet = PlayerSheet.STATS }))
        }
        if (menu.player || shareAddress(entry.path.ifEmpty { entry.route }) != null) add(MenuLine(20, "Share", Symbol.Share, run = { if (menu.player) shareSong() else share(entry) }))
    }

    override fun share(entry: Entry) {
        val link = shareAddress(entry.path.ifEmpty { entry.route }) ?: return said.show("This page has no public link.")
        val expected = app.owner
        scope.launch {
            val verified = expected == null || try { session.accountScope("main") == expected } catch (_: ClientFailure) { false }
            if (!verified || app.owner != expected) said.show("Could not check this item. Try again.")
            else stage.sheet = Local.Share(Shared(entry.title, entry.subtitle, entry.image, link))
        }
    }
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
    private fun queue(songs: List<Entry>, next: Boolean) {
        val live = transport
        stage.sheet = null
        val quiet = live == null || !app.playing
        if (quiet) play(songs.first().path, songs.first())
        // Without an account or a player nothing can wait here.
        if (live == null || guest) return
        val wanted = if (quiet) songs.drop(1) else songs
        if (wanted.isEmpty()) return
        val count = live.enqueue(wanted, next && !quiet)
        val name = songs.first().title
        said.show(when {
            count == 0 -> "The queue is full. $MOST added songs can wait."
            count < wanted.size -> "Only $count of ${wanted.size} songs added. $MOST can wait."
            count > 1 -> "$count songs added to the queue"
            next && !quiet -> "“$name” plays next"
            else -> "Added to queue"
        }, "View") { stage.lift.open(); stage.panel = "Up next" }
    }

    // Player

    fun now(): Now {
        val live = transport
        val track = live?.track
        if (track == null) app.resting?.let { return Now(resting(it)) }
        return Now(track, live?.rating.orEmpty(), live?.links.orEmpty(), live?.error.orEmpty(), live?.sleepAt ?: 0,
            track != null && live.sleepAtEnd == track.id, track == null, stage.video)
    }
    /** A song that waits without a player. It has a Play button and nothing that would need one. */
    private fun resting(spot: Spot) = Track(spot.id, spot.title.ifEmpty { "Your last song" }, spot.artist.ifEmpty { "Paused at ${timestamp(spot.second)}" }, false, spot.second, spot.length, false, false,
        emptySet(), "resting", emptyList(), 0, false, "", "", spot.image, 1f, 0, 0, null, false, "", "")
    /** Opens the full player. A song that waits has none yet. */
    fun expand() { if (transport?.track != null) stage.lift.open() else if (app.resting != null) said.show("Press play to go on with this song.") }
    fun stopMusic() = app.stopAll()
    val still get() = transport?.still.orEmpty()
    fun goOn(token: String) { transport?.command("still", press = token, onRefused = { said.show("The music didn’t go on. Press play.") }) }
    /** Null when nobody can tell whether the player took it. */
    private suspend fun sent(action: String, menu: String? = null, entry: JSONObject? = null, from: String? = null): Boolean? {
        val answer = CompletableDeferred<Boolean>()
        transport?.command(action, menu = menu, from = from, entry = entry, onRefused = { answer.complete(false) }, onAccepted = { answer.complete(true) }) ?: return false
        return withTimeoutOrNull(4_000) { answer.await() }
    }
    val deck = object : Deck {
        override fun send(action: String) {
            if (action == "play") app.resting?.let { return app.goOn(it) }
            val live = transport ?: return
            when (action) {
                "next" -> next()
                "skipFailed" -> if (!live.skipFailed()) stopMusic()
                "repeat" -> live.command(action, onRefused = { said.show("The player didn’t change.") }, onAccepted = {
                    scope.launch { if (withTimeoutOrNull(2_000) { snapshotFlow { one(live.track?.repeatLabel.orEmpty()) }.first { it } } == true) said.show("Repeating this song") }
                })
                "shuffle", "skipAd" -> live.command(action, onRefused = { said.show("The player didn’t change.") })
                else -> live.command(action)
            }
        }
        override fun next() { transport?.next() }
        override fun seek(second: Long) { transport?.command("seek", seconds = second) }
        /** Sends one press and waits until the player of that same song shows [wanted]. */
        private suspend fun rated(id: String, like: Boolean, from: String, wanted: String): Outcome {
            val live = transport ?: return Outcome.REFUSED
            val owner = app.owner
            if (live.track?.id != id) return Outcome.REFUSED
            if (!ledger.add(owner, "rate $id", wanted)) return Outcome.REFUSED
            val taken = sent("rate", if (like) "like" else "dislike", from = from)
            val end = if (taken == false) Outcome.REFUSED
                else if (withTimeoutOrNull(4_500) { snapshotFlow { live.track?.id to live.rating }.first { it.first != id || it.second == wanted } } == id to wanted) Outcome.CONFIRMED
                else Outcome.UNKNOWN
            if (end != Outcome.UNKNOWN) ledger.clear(owner, "rate $id")
            return end
        }
        /** Liked songs is the one page that shows a like for certain. */
        private fun unrated(id: String, what: String) = unclear(what, "rate $id", "/playlist?list=LM", player = true)
        override fun rate(like: Boolean, refused: () -> Unit) {
            val live = transport ?: return refused()
            val id = live.track?.id ?: return refused()
            val title = live.track?.title.orEmpty()
            val from = live.rating.ifEmpty { "none" }
            val now = if (like) "liked" else "disliked"
            val wanted = if (from == now) "none" else now
            // The player shows what the last press asked for, so that one worked.
            if (ledger.wanted(app.owner, "rate $id") == from) ledger.clear(app.owner, "rate $id")
            // It has no answer yet. Another press could take it back.
            if (ledger.has(app.owner, "rate $id")) { refused(); return unrated(id, "YouTube Music hasn’t confirmed your rating yet.") }
            val turn = turn(player = true)
            scope.launch {
                val end = rated(id, like, from, wanted)
                if (!still(turn)) return@launch
                if (end != Outcome.CONFIRMED) {
                    refused()
                    // A song that ended in the meantime cannot answer any more.
                    if (live.track?.id == id) { if (end == Outcome.UNKNOWN) unrated(id, "YouTube Music hasn’t confirmed that.") else said.show("YouTube Music didn’t take that.") }
                    return@launch
                }
                if (wanted == "none") return@launch
                // Undo presses the same thumb again, or the other one when it was set before.
                said.show(if (like) "Added to Liked music" else "You won’t hear “$title” in mixes", "Undo", player = true) {
                    scope.launch {
                        val back = if (from == "none") like else from == "liked"
                        if (rated(id, back, now, from) != Outcome.CONFIRMED && still(turn)) unrated(id, "YouTube Music hasn’t undone that.")
                    }
                }
            }
        }
        override fun mode(video: Boolean) {
            if (!video) { stage.video = false; stage.full = false; scope.launch { sent("stage", "off"); sent("audio") }; return }
            scope.launch {
                val shown = sent("video") == true || (transport?.track?.controls?.contains("audio") == true)
                if (shown && sent("stage", "on") == true) stage.video = true else said.show("The video opens on the original page.", "Open") { visit() }
            }
        }
        override fun menu() {
            val track = transport?.track ?: return
            stage.show(Local.Menu(Entry("player", track.title, track.artist, track.image, path = "/watch?v=${track.id}"), player = true),
                this@Desk.player.start("/watch?v=${track.id}", said = ::note) { transport?.track?.let { it.id == track.id && sent("songMenu", it.songMenu) == true } == true })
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
        stage.show(Local.Options("Video quality", player = true), player.start(said = ::note) { sent("videoMenu", transport?.track?.videoMenu) == true })
    }

    val line = object : QueueDeck {
        private fun plan(change: QueuePlan.() -> QueuePlan) {
            val live = transport ?: return
            val feed = live.queue
            val start = live.queuePlan ?: QueuePlan.start(feed.revision, feed.page,
                // It starts at the current song, which the site itself never marks as playable. Without that song there is nothing to follow from.
                if (feed.row(feed.current) == null) return else listOf(feed.current) + feed.rows.filter { it.optBoolean("playable") }.map { it.optInt("index") }.filter { it > feed.current }) ?: return
            live.arrange(start.change())
        }
        override fun play(row: QueueRow) {
            val live = transport ?: return
            if (row.entry != null) { stage.sheet = null; stage.video = false; row.added?.let(live::playAdded) }
            else live.queue.row(row.index)?.let(live::playEntry)
        }
        override fun menu(row: QueueRow) {
            if (row.entry != null) return this@Desk.menu(row.entry)
            // Without the song itself nothing can tell its menu from another one.
            if (row.path.isEmpty()) return byPlayer("YouTube Music didn’t say which song this is.")
            stage.show(Local.Menu(Entry("queue", row.title, row.detail, row.image), player = true), player.start(row.path, said = ::note, opener = opener(row)))
        }
        override fun move(row: QueueRow, target: QueueRow) {
            val live = transport ?: return
            if (row.added != null && target.added != null) live.waiting = live.waiting.toMutableList().apply { val to = indexOf(target.added); if (to >= 0 && remove(row.added)) add(to.coerceIn(0, size), row.added) }
            else if (row.index >= 0 && target.index >= 0) plan { move(row.index, order.indexOf(target.index)) }
        }
        override fun remove(rows: List<QueueRow>) {
            val live = transport ?: return
            val before = live.waiting
            val old = live.queuePlan
            val gone = rows.mapNotNull { it.added }.toSet()
            live.waiting = before - gone
            val site = rows.filter { it.entry == null && it.index >= 0 }
            if (site.isNotEmpty()) plan { site.fold(this) { next, row -> next.remove(row.index) } }
            said.show(if (rows.size == 1) "Removed from the queue" else "${rows.size} songs removed", "Undo") { live.putBack(before, gone); live.arrange(old) }
        }
        override fun keep(rows: List<QueueRow>) = lists.keep(rows)
        override fun shuffle() { val live = transport ?: return; live.waiting = live.waiting.shuffled(); plan { shuffle(live.queue.current) } }
        override fun clear() {
            val live = transport ?: return
            val before = live.waiting
            val old = live.queuePlan
            live.waiting = emptyList()
            plan { end(live.queue.current) }
            said.show("Queue cleared", "Undo") { live.putBack(before, before.toSet()); live.arrange(old) }
        }
        override fun restore() { transport?.arrange(null) }
        override fun tune(chip: HeaderButton) { transport?.command("tune", menu = chip.title, press = chip.token, onRefused = { said.show("The mix didn’t change. Try again.") }) }
        override fun autoplay(on: Boolean) { transport?.command("autoplay", from = (!on).toString(), onRefused = { said.show("Autoplay didn’t change. Try again.") }) }
        override fun save() {
            val feed = transport?.queue ?: return
            stage.show(Local.Menu(Entry("queue", "Save queue"), player = true),
                player.start(queue = true, said = ::note) { sent("saveQueueMenu", feed.summary?.optString("save"), feed.row(feed.current) ?: feed.rows.firstOrNull()) == true })
        }
        override fun find() = open("#search")
        override fun turn(page: Int) { transport?.queue?.turn(page) }
        override fun retry() { transport?.retryQueue() }
        override fun visit() = app.openPlayer()
    }

    // Settings and editing

    fun openSettings() {
        settings?.close()
        settings = main.start(said = ::note) {
            fun menu(section: String) = JSONObject().put("document", app.document).put("section", section)
            if (!ask("accountMenu", menu("profile"))) return@start false
            var open = false
            repeat(8) { if (!open) { delay(300); open = ask("accountMenu", menu("settings")) } }
            open
        }
    }
    /** Settings have no IDs. Their own fixed name stands for them, shortened so that nothing readable is stored. */
    private fun setting(choice: Choice) = "setting " + Integer.toHexString((choice.section + "/" + choice.title).hashCode())
    /** True while nobody knows whether the last press on this switch worked. */
    fun open(choice: Choice) = choice.kind == "setting" && ledger.has(app.owner, setting(choice))
    /** Presses one line of the settings. A switch counts only once the site shows it the other way. */
    fun change(operation: Operation?, choice: Choice) {
        if (choice.section == "site") return visit()
        if (operation == null || operation.busy || choice.kind == "setting" && !choice.known) return
        val turn = turn(operation.player)
        val owner = app.owner
        val what = setting(choice)
        val goal = if (choice.on) "off" else "on"
        val counts = choice.kind == "setting" || choice.kind == "button" && !Regex("(?i)^(?:cancel|close|no)$").matches(choice.title)
        if (counts) {
            if (choice.kind == "setting" && ledger.wanted(owner, what).let { it != null && it != goal }) ledger.clear(owner, what)
            if (waits(what, choice.title, "")) return
            if (!ledger.add(owner, what, goal)) return unsaved()
        }
        scope.launch {
            val taken = operation.press(choice)
            val done = when {
                taken == false -> false
                !counts -> taken
                choice.kind == "button" -> if (operation.until(6_000) { operation.heard?.takeIf { it.section == "tied" } } != null) true else null
                else -> if (operation.until(6_000) { operation.rows?.firstOrNull { it.kind == "setting" && it.title == choice.title && it.known }?.takeIf { it.on != choice.on } } != null) true else null
            }
            if (counts && done != null) ledger.clear(owner, what)
            if (done == true || !still(turn) || !operation.live && !operation.failed) return@launch
            if (done == false) said.show("YouTube Music didn’t take that.") else if (counts) unclear("YouTube Music hasn’t confirmed “${choice.title}” yet.", what)
            else unclear("YouTube Music hasn’t confirmed “${choice.title}” yet.")
        }
    }
    fun closeSettings() { settings?.close(); settings = null }

    /** Ends everything that belonged to the account or page that is gone, and takes its content off the screen. */
    fun lost() {
        stop()
        stage.close(private = true)
        stage.drop()
    }
    fun stop() { turns++; playerTurns++; pressing = null; lists.stop(); settings = null; main.stop(); player.stop() }
    /** The player's account is no longer certain. What it showed goes at once, and no job that used it says anything more. The catalogue has its own proof. */
    fun playerLost() { playerTurns++; player.stop(); stage.hidePlayer() }
}
