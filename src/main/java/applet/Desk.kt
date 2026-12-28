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
    var sheet by mutableStateOf<Local?>(null)
    val pages: SnapshotStateList<Local> = mutableStateListOf()
    var question by mutableStateOf<Question?>(null)
    val messages = Messages()
    val lift = Lift(scope)
    var panel by mutableStateOf<String?>(null)
    var playerSheet by mutableStateOf<PlayerSheet?>(null)
    var full by mutableStateOf(false)
    var video by mutableStateOf(false)
    /** The place Add songs opened to look for songs, or -1. */
    var detour by mutableLongStateOf(-1)
    val held: SnapshotStateList<() -> Unit> = mutableStateListOf()
    /** How far a Back gesture has pulled the top page, from 0 to 1. */
    val pulled = Animatable(0f)

    val busy get() = full || held.isNotEmpty() || panel != null || lift.up || pages.isNotEmpty()

    fun drag(part: Float) { scope.launch { if (lift.up && panel == null && held.isEmpty()) lift.far.snapTo(1f - part * .12f) else pulled.snapTo(part) } }
    fun rest() { scope.launch { if (lift.up) lift.far.animateTo(1f, Motion.settle()) }; scope.launch { pulled.animateTo(0f, Motion.settle()) } }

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
        if (private) pages.removeAll { it.private } else pages.clear()
        if (!private) { panel = null; if (lift.up) lift.shut() }
    }

    fun closePlayer() { full = false; video = false; panel = null; playerSheet = null; if (lift.up) lift.shut() }
}

/** Turns what people press into one checked request each, and says what came of it. */
@Stable internal class Desk(private val app: MainActivity, val stage: Stage, private val session: Session, private val scope: CoroutineScope) : Host {
    val main = Remote(session, "main", scope, { app.document.takeIf { app.owner != null } }) { app.owner }
    val player = Remote(session, "player", scope, { app.playerDocument.takeIf { it.isNotEmpty() } }) { app.owner }
    val settings = Remote(session, "main", scope, { app.document.takeIf { app.owner != null } }) { app.owner }
    var browser by mutableStateOf<Browser?>(null)
    private val memory get() = app.catalogMemory
    private val transport get() = app.transport
    private val said get() = stage.messages

    override val song: Playing? get() = transport?.track?.takeIf { !it.pauseOnly }?.let { Playing(it.id, it.playing) }
    override val guest get() = app.owner == null && app.touring
    override val casting get() = false

    private fun refused(what: String = "YouTube Music didn’t take that.") = said.show(what, "Open page", ::visit)
    private fun proven() = app.owner != null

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
    override fun local(place: Local) { if (place.page) { stage.sheet = null; if (stage.pages.lastOrNull() != place) stage.pages.add(place) } else stage.sheet = place }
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
        scope.launch {
            if (!page.press(button)) { if (browser === page) refused("YouTube Music didn’t confirm the change.") }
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
    private fun note(choice: Choice) {
        waitingFor = null
        val again = choice.path.isNotEmpty() || choice.token.isNotEmpty()
        said.show(choice.title, if (again) choice.detail else "") {
            if (choice.path.isNotEmpty()) open(choice.path) else (if (stage.lift.up) player else main).press(choice) { if (!it) refused() }
        }
    }
    override fun menu(entry: Entry) {
        stage.sheet = Local.Menu(entry)
        if (entry.menu.isEmpty()) main.stop() else main.open(::note) { ask("openRowMenu", place(entry)) }
    }
    override fun later(entry: Entry) {
        if (entry.menu.isEmpty()) return menu(entry)
        main.open(::note) { ask("openRowMenu", place(entry)) }
        scope.launch {
            val line = main.await { it.kind == "choice" && "later" in it.title.lowercase() }
            when {
                stage.sheet != null -> Unit
                line == null -> { main.close(); refused("YouTube Music didn’t offer to save this episode.") }
                line.title.startsWith("Remove", true) -> { main.close(); said.show("Already in Episodes for later") }
                else -> press(main, line)
            }
        }
    }
    /** Opens the site's own editor for a playlist and shows its fields here. */
    fun edit(entry: Entry) {
        local(Local.Edit(entry))
        main.open(::note) { ask("openRowMenu", place(entry).put("path", entry.route)) }
        scope.launch {
            val line = main.await { it.kind == "choice" && it.title.equals("Edit playlist", true) }
            if (stage.pages.lastOrNull() != Local.Edit(entry)) return@launch
            if (line == null) { stage.pages.removeAll { it is Local.Edit }; refused("YouTube Music didn’t open its editor.") }
            else main.press(line) { if (!it) refused() }
        }
    }
    override fun pageMenu(entry: Entry) {
        stage.sheet = Local.Menu(entry, whole = true)
        if (entry.menu.isEmpty()) main.stop() else main.open(::note) { ask("openRowMenu", place(entry).put("path", entry.route)) }
    }
    override fun choose(button: HeaderButton) {
        val route = browser?.page?.entries?.firstOrNull()?.route ?: return
        stage.sheet = Local.Options(button.title)
        main.open(::note) { ask("pagePress", JSONObject().put("document", app.document).put("route", route).put("token", button.token).put("title", button.title)) }
    }
    override fun newPlaylist() {
        val page = browser?.page ?: return
        val ask = page.newPlaylist
        if (ask == null) { open("/library/playlists"); return said.show("Press + in Playlists to make one.") }
        stage.sheet = Local.NewPlaylist
        main.open(::note) { ask("openPlaylistDialog", JSONObject().put("document", app.document).put("route", page.entries.first().route).put("token", ask.path).put("label", ask.title)) }
    }

    private val immediate = Regex("(?i)^(?:(?:save|add) .*(?:library|later)|remove .*|mark as .*|(?:un)?pin .*|not interested|hide.*|don.t recommend.*)$")
    private var waitingFor: String? = null

    /** Presses a line of a site menu. Lines that act at once close the sheet and wait for the site's own words. */
    fun press(remote: Remote, choice: Choice) {
        if (choice.path.isNotEmpty()) {
            stage.sheet = null
            remote.close()
            if (choice.path.startsWith("/watch?")) play(choice.path) else open(choice.path)
            return
        }
        val open = stage.sheet
        if (choice.kind == "playlist" && keeping.isNotEmpty()) {
            val rest = keeping
            keeping = emptyList()
            stage.sheet = null
            remote.press(choice) { taken -> if (!taken) refused() else scope.launch { keep(rest, choice.title) } }
            return
        }
        if (remote === main && open is Local.Menu && open.whole && choice.title.equals("Edit playlist", true)) {
            local(Local.Edit(open.entry))
            remote.press(choice) { if (!it) refused() }
            return
        }
        val quick = choice.kind == "choice" && immediate.matches(choice.title)
        remote.press(choice) { taken ->
            if (!taken) refused()
            else if (quick) {
                val title = choice.title
                waitingFor = title
                stage.sheet = null
                remote.close(false)
                scope.launch {
                    delay(4_000)
                    if (waitingFor == title) { waitingFor = null; said.show("YouTube Music hasn’t confirmed “$title” yet.", "Open page", ::visit) }
                }
            } else if (choice.kind == "button" && Regex("(?i)^(?:cancel|delete.*|close)$").matches(choice.title)) {
                stage.sheet = null
                remote.close()
            } else if (choice.kind == "choice" && stage.sheet is Local.Options) { stage.sheet = null; remote.close() }
        }
    }
    fun submit(remote: Remote, form: Choice, name: String, about: String, audience: String) = remote.submit(form, name, about, audience) { taken ->
        if (!taken) return@submit refused("The playlist wasn’t saved.")
        scope.launch {
            // The site closes its form once it has saved it. Until then the text stays here.
            val gone = withTimeoutOrNull(6_000) { snapshotFlow { remote.rows.orEmpty().none { it.kind == "form" } }.first { it } } != null
            if (!gone) refused("YouTube Music hasn’t confirmed the playlist yet.")
            else { stage.sheet = null; remote.close(false); if (said.current == null) said.show(if (form.on) "Playlist saved" else "Playlist created") }
        }
    }
    fun closeSheet() {
        val open = stage.sheet
        stage.sheet = null
        keeping = emptyList()
        if (open is Local.Menu && open.player) player.close() else if (open is Local.Menu || open is Local.NewPlaylist || open is Local.Options) main.close()
    }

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
        scope.launch {
            val link = track.shareLink()
            if (link == null || !live.canShare(track.id) || live.track?.id != track.id) said.show("Could not check this song. Try again.")
            else stage.sheet = Local.Share(Shared(track.title, track.artist, track.image, link, track.position))
        }
    }
    private fun queue(songs: List<Entry>, next: Boolean) {
        val live = transport
        stage.sheet = null
        main.close()
        if (live == null || !app.playing) return play(songs.first().path, songs.first()).also { songs.drop(1).forEach { song -> live?.enqueue(song, false) } }
        (if (next) songs.asReversed() else songs).forEach { live.enqueue(it, next) }
        val name = songs.first().title
        said.show(if (songs.size > 1) "${songs.size} songs added to the queue" else if (next) "“$name” plays next" else "Added to queue", "View") { stage.lift.open(); stage.panel = "Up next" }
    }

    // Player

    fun now(): Now {
        val live = transport
        val track = live?.track
        return Now(track, live?.rating.orEmpty(), live?.links.orEmpty(), live?.error.orEmpty(), live?.sleepAt ?: 0,
            track != null && live.sleepAtEnd == track.id, track == null, stage.video)
    }
    fun stopMusic() = app.stopAll()
    val still get() = transport?.still.orEmpty()
    fun goOn(token: String) { transport?.command("still", press = token, onRefused = { said.show("The music didn’t go on. Press play.") }) }
    private suspend fun sent(action: String, menu: String? = null, entry: JSONObject? = null): Boolean {
        val answer = CompletableDeferred<Boolean>()
        transport?.command(action, menu = menu, entry = entry, onRefused = { answer.complete(false) }, onAccepted = { answer.complete(true) }) ?: return false
        return withTimeoutOrNull(4_000) { answer.await() } == true
    }
    val deck = object : Deck {
        override fun send(action: String) {
            val live = transport ?: return
            when (action) {
                "next" -> next()
                "skipFailed" -> live.waiting.firstOrNull()?.let { live.waiting = live.waiting.drop(1); app.play(it.path, true) } ?: stopMusic()
                "repeat" -> live.command(action, onRefused = { said.show("The player didn’t change.") }, onAccepted = {
                    scope.launch { if (withTimeoutOrNull(2_000) { snapshotFlow { one(live.track?.repeatLabel.orEmpty()) }.first { it } } == true) said.show("Repeating this song") }
                })
                "shuffle", "skipAd" -> live.command(action, onRefused = { said.show("The player didn’t change.") })
                else -> live.command(action)
            }
        }
        override fun next() { transport?.next() }
        override fun seek(second: Long) { transport?.command("seek", seconds = second) }
        override fun rate(like: Boolean, refused: () -> Unit) {
            val live = transport ?: return refused()
            val from = live.rating.ifEmpty { "none" }
            val title = live.track?.title.orEmpty()
            live.command("rate", menu = if (like) "like" else "dislike", from = from, onRefused = { refused(); said.show("YouTube Music didn’t save that.") }, onAccepted = {
                val now = if (like) "liked" else "disliked"
                if (from != now) {
                    val id = live.track?.id
                    // Undo presses the same thumb again, or the other one when it was set before.
                    said.show(if (like) "Added to Liked music" else "You won’t hear “$title” in mixes", "Undo") {
                        if (live.track?.id == id && live.rating == now) live.command("rate", menu = if (from == "liked") "like" else if (from == "disliked") "dislike" else if (like) "like" else "dislike",
                            from = now, onRefused = { said.show("YouTube Music didn’t undo that.") })
                    }
                }
            })
        }
        override fun mode(video: Boolean) {
            if (!video) { stage.video = false; stage.full = false; scope.launch { sent("stage", "off"); sent("audio") }; return }
            scope.launch {
                val shown = sent("video") or (transport?.track?.controls?.contains("audio") == true)
                if (shown && sent("stage", "on")) stage.video = true else said.show("The video opens on the original page.", "Open") { visit() }
            }
        }
        override fun menu() {
            val track = transport?.track ?: return
            stage.sheet = Local.Menu(Entry("player", track.title, track.artist, track.image, path = "/watch?v=${track.id}"), player = true)
            this@Desk.player.open(::note) { sent("songMenu", track.songMenu) }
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
        stage.sheet = Local.Options("Video quality")
        player.open(::note) { sent("videoMenu", transport?.track?.videoMenu) }
    }

    val line = object : QueueDeck {
        private fun plan(change: QueuePlan.() -> QueuePlan) {
            val live = transport ?: return
            val feed = live.queue
            val start = live.queuePlan ?: QueuePlan.start(feed.revision, feed.page,
                // It starts at the current song, which the site itself never marks as playable. Without that song there is nothing to follow from.
                if (feed.row(feed.current) == null) return else listOf(feed.current) + feed.rows.filter { it.optBoolean("playable") }.map { it.optInt("index") }.filter { it > feed.current }) ?: return
            live.queuePlan = start.change()
        }
        override fun play(row: QueueRow) {
            val live = transport ?: return
            if (row.entry != null) { live.waiting = live.waiting - row.entry; this@Desk.play(row.entry.path, row.entry) }
            else live.queue.row(row.index)?.let(live::playEntry)
        }
        override fun menu(row: QueueRow) {
            if (row.entry != null) return this@Desk.menu(row.entry)
            val live = transport ?: return
            val site = live.queue.row(row.index) ?: return
            stage.sheet = Local.Menu(Entry("queue", row.title, row.detail, row.image), player = true)
            player.open(::note) { sent("queueMenu", entry = site) }
        }
        override fun move(row: QueueRow, target: QueueRow) {
            val live = transport ?: return
            if (row.entry != null && target.entry != null) live.waiting = live.waiting.toMutableList().apply { val to = indexOf(target.entry); if (remove(row.entry)) add(to.coerceIn(0, size), row.entry) }
            else if (row.index >= 0 && target.index >= 0) plan { move(row.index, order.indexOf(target.index)) }
        }
        override fun remove(rows: List<QueueRow>) {
            val live = transport ?: return
            val before = live.waiting
            val old = live.queuePlan
            live.waiting = before - rows.mapNotNull { it.entry }.toSet()
            val site = rows.filter { it.entry == null && it.index >= 0 }
            if (site.isNotEmpty()) plan { site.fold(this) { next, row -> next.remove(row.index) } }
            said.show(if (rows.size == 1) "Removed from the queue" else "${rows.size} songs removed", "Undo") { live.waiting = before; live.queuePlan = old }
        }
        override fun keep(rows: List<QueueRow>) {
            keeping = rows.drop(1)
            rows.firstOrNull()?.let(::menu)
            val sheet = stage.sheet
            val remote = if (rows.firstOrNull()?.entry == null) player else main
            scope.launch {
                val save = remote.await { it.kind == "choice" && saves.matches(it.title) }
                if (stage.sheet !== sheet) return@launch
                if (save == null) { keeping = emptyList(); refused("YouTube Music didn’t offer its playlists.") } else remote.press(save) { if (!it) refused() }
            }
        }
        override fun shuffle() { val live = transport ?: return; live.waiting = live.waiting.shuffled(); plan { shuffle(live.queue.current) } }
        override fun clear() {
            val live = transport ?: return
            val before = live.waiting
            val old = live.queuePlan
            live.waiting = emptyList()
            plan { end(live.queue.current) }
            said.show("Queue cleared", "Undo") { live.waiting = before; live.queuePlan = old }
        }
        override fun restore() { transport?.queuePlan = null }
        override fun tune(chip: HeaderButton) { transport?.command("tune", menu = chip.title, press = chip.token, onRefused = { said.show("The mix didn’t change. Try again.") }) }
        override fun autoplay(on: Boolean) { transport?.command("autoplay", from = (!on).toString(), onRefused = { said.show("Autoplay didn’t change. Try again.") }) }
        override fun save() {
            stage.sheet = Local.Menu(Entry("queue", "Save queue"), player = true)
            val feed = transport?.queue ?: return
            player.open(::note) { sent("saveQueueMenu", feed.summary?.optString("save"), feed.row(feed.current) ?: feed.rows.firstOrNull()) }
        }
        override fun find() = open("#search")
        override fun turn(page: Int) { transport?.queue?.turn(page) }
    }

    // Settings and editing

    fun openSettings() = settings.open(::note) {
        fun menu(section: String) = JSONObject().put("document", app.document).put("section", section)
        if (!ask("accountMenu", menu("profile"))) return@open false
        var open = false
        repeat(8) { if (!open) { delay(300); open = ask("accountMenu", menu("settings")) } }
        open
    }

    /** Saves the name first, then takes out the chosen songs one by one. Returns what went wrong, or null. */
    suspend fun edit(form: Choice, name: String, about: String, audience: String, out: List<Entry>): String? {
        val answer = CompletableDeferred<Boolean>()
        main.submit(form, name, about, audience) { answer.complete(it) }
        if (withTimeoutOrNull(5_000) { answer.await() } != true) return "The playlist wasn’t saved."
        if (withTimeoutOrNull(6_000) { snapshotFlow { main.rows.orEmpty().none { it.kind == "form" } }.first { it } } == null) return "YouTube Music hasn’t confirmed the playlist yet."
        out.forEachIndexed { index, gone ->
            val left = "Saved, but ${out.size - index} of ${out.size} songs are still in the playlist."
            val row = browser?.page?.rows?.firstOrNull { it.id == gone.id && it.path == gone.path } ?: return left
            main.open { ask("openRowMenu", place(row)) }
            val take = main.await { it.kind == "choice" && it.title.startsWith("Remove from", true) && "library" !in it.title.lowercase() } ?: return left
            val pressed = CompletableDeferred<Boolean>()
            main.press(take) { pressed.complete(it) }
            if (withTimeoutOrNull(4_000) { pressed.await() } != true) return left
            withTimeoutOrNull(8_000) { snapshotFlow { browser?.page?.rows?.any { it.id == gone.id && it.path == gone.path } }.first { it == false } } ?: return left
        }
        return null
    }

    // Saving to one known playlist

    private val saves = Regex("(?i)(?:save|add) to (?:a )?playlist")
    private var keeping = emptyList<QueueRow>()
    /** The row that is being added now, and the ones the site has confirmed. */
    var adding by mutableStateOf<String?>(null)
        private set
    var added by mutableStateOf(emptySet<String>())

    /** Opens one song's menu, then its playlists, and picks [list]. True once the site has said so. */
    private suspend fun put(remote: Remote, list: String, start: suspend () -> Boolean): Boolean {
        val heard = CompletableDeferred<Unit>()
        var pressed = false
        remote.open({
            if (heard.isCompleted) note(it)
            else if (pressed) { if (Regex("(?i)^(?:added|saved)\\b").containsMatchIn(it.title)) heard.complete(Unit) else heard.cancel() }
        }, start)
        try {
            val save = remote.await { it.kind == "choice" && saves.matches(it.title) } ?: return false
            remote.press(save)
            remote.await { it.kind == "playlist" && it.title == list } ?: return false
            // Two playlists can share a name. Only the person knows which one is meant.
            val spot = remote.rows.orEmpty().filter { it.kind == "playlist" && it.title == list }.singleOrNull() ?: return false
            snapshotFlow { remote.busy }.first { !it }
            pressed = true
            remote.press(spot) { if (!it) heard.cancel() }
            // The site may ask something first, such as whether to add a song twice.
            val asked = scope.launch { if (remote.await(6_000) { it.kind == "dialog" } != null) heard.cancel() }
            val done = withTimeoutOrNull(6_000) { runCatching { heard.await() }.isSuccess } == true
            asked.cancel()
            if (done) remote.close(false)
            return done
        } finally { heard.cancel() }
    }
    fun add(row: Entry, list: Entry) {
        if (adding != null || row.menu.isEmpty()) return
        adding = row.id
        scope.launch {
            try {
                if (put(main, list.title) { ask("openRowMenu", place(row)) }) added = added + row.path
                // The site is still asking which playlist, or whether to add the song again.
                else if (main.rows.orEmpty().any { it.kind == "playlist" || it.kind == "dialog" }) stage.sheet = Local.Menu(row)
                else { main.close(); refused("YouTube Music hasn’t confirmed “${row.title}”.") }
            } finally { adding = null }
        }
    }
    private suspend fun keep(rows: List<QueueRow>, list: String) {
        delay(1_200)
        rows.forEachIndexed { index, row ->
            val entry = row.entry
            val remote = if (entry == null) player else main
            val done = put(remote, list) {
                if (entry != null) ask("openRowMenu", place(entry)) else transport?.queue?.row(row.index)?.let { sent("queueMenu", entry = it) } == true
            }
            if (!done) { remote.close(); return refused("Saved ${index + 1} of ${rows.size + 1} songs to $list.") }
        }
        said.show("Saved ${rows.size + 1} songs to $list")
    }
    fun stop() { main.stop(); player.stop(); settings.stop() }
}
