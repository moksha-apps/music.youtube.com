package applet

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** The exact playlist songs go to. Two playlists can share a name, never an [id]. */
@Immutable internal data class Destination(val id: String, val title: String)

/** How a change to a playlist ended. [stay] keeps what was typed on screen. */
@Immutable internal data class Answer(val text: String, val stay: Boolean = false)

/** Changes to playlists. Each one counts only after the site shows it, and stops at the first doubt. */
@Stable internal class PlaylistWork(private val desk: Desk, private val scope: CoroutineScope) {
    private val saves = Regex("(?i)(?:save|add) to (?:a )?playlist")
    private val good = Regex("(?i)^(?:added|saved)\\b")
    private val bad = Regex("(?i)\\b(?:not|error|couldn.t|can.t|failed|wrong)\\b")

    /** Songs picked in the queue, as they were when they were picked. */
    private class Selection(val rows: List<QueueRow>, val revision: String, val owner: String, val document: String, val player: String, val operation: Operation)
    private var selection: Selection? = null
    private var saving: Job? = null
    private var filling: Job? = null
    private var filler: Operation? = null

    /** The row that is being added now, and the ones the site has confirmed. */
    var adding by mutableStateOf<String?>(null)
        private set
    var added by mutableStateOf(emptySet<String>())
    /** The open editor. */
    var editor by mutableStateOf<Operation?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    // Adding songs

    private fun song(path: String) = android.net.Uri.parse(path).getQueryParameter("v").orEmpty()
    /** The same words the menus use for this change. */
    fun effect(item: String, list: String) = "add ${song(item).ifEmpty { "queue" }} $list"
    private fun place(list: String) = "/playlist?list=" + android.net.Uri.encode(list)

    private suspend fun lists(operation: Operation): Boolean {
        val save = operation.await { it.kind == "choice" && saves.matches(it.title) } ?: return false
        operation.until(1_000) { if (operation.busy) null else Unit }
        return operation.press(save) == true
    }
    private suspend fun spot(operation: Operation, list: Destination, limit: Long = 5_000) =
        operation.await(limit) { it.kind == "playlist" && it.target == list.id && it.section == "same" }

    /**
     * Presses one playlist and waits for proof: the site's own words that name it, or its own tick beside it.
     * Without either it reads the playlists of that song again. It never presses twice.
     */
    suspend fun pick(operation: Operation, spot: Choice, list: Destination): Outcome {
        val owner = desk.owner
        val key = effect(operation.item, list.id)
        if (spot.known && spot.on) { desk.ledger.clear(owner, key); return Outcome.CONFIRMED }
        // An earlier attempt is still open. "Not in it" does not say that it will not arrive any more.
        if (desk.ledger.has(owner, key)) return Outcome.UNKNOWN
        if (!desk.ledger.add(owner, key, "on")) return Outcome.REFUSED
        val taken = operation.press(spot)
        val end = if (taken == false) Outcome.REFUSED else operation.until(8_000) {
            val rows = operation.rows.orEmpty()
            val words = operation.heard?.takeIf { it.section == "tied" }?.title
            when {
                words != null && bad.containsMatchIn(words) -> Outcome.REFUSED
                words != null && good.containsMatchIn(words) -> Outcome.CONFIRMED
                rows.any { it.kind == "dialog" } -> Outcome.REFUSED
                rows.any { it.kind == "playlist" && it.target == list.id && it.section == "same" && it.known && it.on } -> Outcome.CONFIRMED
                else -> null
            }
        } ?: reread(operation, list)
        if (end != Outcome.UNKNOWN) desk.ledger.clear(owner, key)
        return end
    }

    /** Opens the same song's playlists afresh and reads whether it is in that one. */
    private suspend fun reread(operation: Operation, list: Destination): Outcome {
        val again = operation.again() ?: return Outcome.UNKNOWN
        try {
            val now = if (lists(again)) spot(again, list) else null
            // It can still be on its way, so "not in it" is no refusal.
            return if (now != null && now.known && now.on) Outcome.CONFIRMED else Outcome.UNKNOWN
        } finally { again.close() }
    }

    /** Puts one song in one playlist. The site has to name both, or nothing is pressed. */
    private suspend fun put(operation: Operation, list: Destination): Outcome {
        if (!lists(operation)) return Outcome.REFUSED
        val spot = spot(operation, list) ?: return Outcome.REFUSED
        return pick(operation, spot, list)
    }
    private fun asks(operation: Operation) = operation.rows.orEmpty().any { it.kind == "dialog" }

    fun add(row: Entry, list: Entry) {
        val id = android.net.Uri.parse(list.route).getQueryParameter("list").orEmpty()
        val page = desk.stage.pages.lastOrNull { it is Local.Add } ?: return
        if (adding != null || row.menu.isEmpty() || id.isEmpty()) return
        if (song(row.path).isEmpty()) return desk.refused("YouTube Music didn’t say which song this is.")
        adding = row.id
        val turn = desk.turn()
        // Leaving Add songs takes the permission away at once, before any effect or animation runs.
        val operation = desk.main.start(row.path, true, allowed = { desk.stage.pages.any { it === page } }, opener = desk.opener(row))
        filler = operation
        filling = scope.launch {
            try {
                val end = put(operation, Destination(id, list.title))
                ensureActive()
                if (!desk.still(turn)) return@launch
                val rows = operation.rows.orEmpty()
                when {
                    end == Outcome.CONFIRMED -> { added = added + row.path; operation.close() }
                    end == Outcome.UNKNOWN -> { operation.close(); desk.unclear("YouTube Music hasn’t confirmed “${row.title}”.", effect(row.path, id), place(id)) }
                    // The site is asking whether to add it again, or does not say which playlist is which. Then the person chooses.
                    operation.live && (asks(operation) || operation.heard == null && rows.any { it.kind == "playlist" }) -> desk.stage.show(Local.Menu(row), operation)
                    else -> { operation.close(); desk.refused("“${row.title}” wasn’t added.") }
                }
            } finally { if (filler === operation) adding = null }
        }
    }

    /** Add songs is gone. A change that was already sent stays in doubt until its playlists are read again. */
    fun leaveAdding() {
        filling?.cancel()
        filling = null
        val open = filler ?: return
        filler = null
        adding = null
        if (desk.stage.work === open) desk.stage.sheet = null else open.close()
    }

    // Saving songs from the queue

    private fun start(row: QueueRow, quiet: Boolean = false): Operation {
        val entry = row.entry
        return if (entry != null) desk.main.start(entry.path, quiet, opener = desk.opener(entry)) else desk.player.start(row.path, quiet, opener = desk.opener(row))
    }
    private fun holds(asked: Selection): Boolean {
        if (desk.owner != asked.owner || desk.document != asked.document || desk.playerDocument != asked.player) return false
        return asked.rows.all { it.entry != null } || desk.transport?.queue?.revision == asked.revision
    }

    /** Opens the site's playlists for the first song. The one that gets picked there takes all of them. */
    fun keep(rows: List<QueueRow>) {
        val first = rows.firstOrNull() ?: return
        val owner = desk.owner ?: return
        if (rows.any { it.path.isEmpty() }) return desk.byPlayer("YouTube Music didn’t say which songs these are.")
        val player = rows.any { it.entry == null }
        val turn = desk.turn(player)
        val operation = start(first)
        selection = Selection(rows, desk.transport?.queue?.revision.orEmpty(), owner, desk.document, desk.playerDocument, operation)
        desk.stage.show(Local.Menu(Entry("queue", if (rows.size == 1) first.title else "${rows.size} songs", if (rows.size == 1) first.detail else "", first.image), player = player), operation)
        scope.launch {
            if (!lists(operation) && desk.stage.work === operation && desk.still(turn)) { desk.stage.sheet = null; desk.refused("YouTube Music didn’t offer its playlists.", player) }
        }
    }

    /** True when [choice] is the playlist a selection was waiting for. */
    fun takes(operation: Operation, choice: Choice): Boolean {
        val asked = selection?.takeIf { it.operation === operation && choice.kind == "playlist" } ?: return false
        selection = null
        desk.stage.detach()
        desk.stage.sheet = null
        if (choice.target.isEmpty() || choice.section != "same") {
            operation.close()
            desk.refused("YouTube Music didn’t say which playlist this is. Nothing was saved.")
            return true
        }
        val list = Destination(choice.target, choice.title)
        val player = asked.rows.any { it.entry == null }
        val page = desk.turn()
        val turn = desk.turn(player)
        saving?.cancel()
        saving = scope.launch {
            var done = 0
            val all = asked.rows.size
            var before = operation
            /** The player's account has to be proven again. The songs stay unnamed, but the person hears how far this came. */
            fun gone() { if (desk.still(page)) desk.stage.messages.show("Stopped while the player was checked again. Saved $done of $all.", plain = true) }
            for ((index, row) in asked.rows.withIndex()) {
                if (!desk.still(turn)) return@launch gone()
                if (!before.latest) return@launch desk.refused("Stopped, because something else was opened. Saved $done of $all songs to ${list.title}.", player)
                if (!holds(asked)) return@launch desk.refused("The queue changed. Saved $done of $all songs to ${list.title}.", player)
                val work = if (index == 0) operation else start(row, true)
                before = work
                val end: Outcome
                val question: Boolean
                try {
                    end = if (index == 0) pick(work, choice, list) else put(work, list)
                    question = asks(work)
                } finally { work.close() }
                ensureActive()
                if (end == Outcome.CONFIRMED) done++
                if (!desk.still(turn)) return@launch gone()
                if (end == Outcome.CONFIRMED) continue
                else return@launch when {
                    end == Outcome.UNKNOWN -> desk.unclear("YouTube Music hasn’t confirmed “${row.title}”. Saved $done of $all songs.", effect(row.path, list.id), place(list.id), player)
                    question -> desk.refused("YouTube Music has a question about “${row.title}”. Saved $done of $all songs.", player)
                    else -> desk.refused("“${row.title}” wasn’t saved. Saved $done of $all songs.", player)
                }
            }
            desk.stage.messages.show(if (all == 1) "Saved to ${list.title}" else "Saved $all songs to ${list.title}", player = player)
        }
        return true
    }

    // Making and editing

    /** Sends a new playlist once and waits until the site shows it. */
    fun create(operation: Operation, form: Choice, name: String, about: String, audience: String) {
        if (busy || !operation.live) return
        val owner = desk.owner
        val turn = desk.turn()
        // One new playlist at a time. Without its ID two of them could not be told apart.
        val key = "create"
        fun open() = desk.unclear("YouTube Music hasn’t confirmed your new playlist yet.", key, "/library/playlists")
        fun list(path: String) = android.net.Uri.parse(path).getQueryParameter("list").orEmpty()
        fun shown() = desk.browser?.page?.takeIf { it.newPlaylist != null }
        /** The single playlist on the page of playlists that was not there before. */
        fun fresh(before: Set<String>) = shown()?.rows.orEmpty().filter { list(it.path).let { id -> id.isNotEmpty() && id !in before } }.singleOrNull()?.title == name
        if (desk.ledger.has(owner, key)) return open()
        busy = true
        val page = shown()
        val before = page?.rows.orEmpty().mapNotNullTo(HashSet()) { list(it.path).ifEmpty { null } }
        // A page that was only partly read cannot show what is new on it.
        val whole = page != null && !page.partial && !page.more && !page.continues
        making = scope.launch {
            try {
                if (!desk.ledger.add(owner, key)) return@launch desk.refused("The playlist wasn’t created.")
                val taken = operation.submit(form, name, about, audience)
                if (taken == false) {
                    desk.ledger.clear(owner, key)
                    if (operation.live && desk.still(turn)) desk.refused("The playlist wasn’t created. Check the name and who can see it.")
                    return@launch
                }
                val made = operation.until(9_000) {
                    val words = operation.heard
                    when {
                        // The site's message names this song and one playlist.
                        words != null && words.section == "tied" && words.target.isNotEmpty() && good.containsMatchIn(words.title) -> true
                        // The form is gone, and a playlist nobody had before is there.
                        whole && operation.rows.orEmpty().none { it.kind == "form" } && fresh(before) -> true
                        else -> null
                    }
                } == true
                // Sent or not, the words are not needed a second time unless the site refused them.
                Kept.keep(owner, "new", null)
                if (made) desk.ledger.clear(owner, key)
                ensureActive()
                if (!operation.live && !operation.failed || !desk.still(turn)) return@launch
                if (desk.stage.work === operation) desk.stage.sheet = null
                if (!made) open()
                else if (operation.heard == null) desk.stage.messages.show("Playlist created")
            } finally { busy = false }
        }
    }
    private var making: Job? = null

    /** Opens the site's own editor for a playlist. [known] is an operation that already shows its menu. */
    fun edit(entry: Entry, known: Pair<Operation, Choice>? = null) {
        if (known == null || editor !== known.first) editor?.close()
        desk.local(Local.Edit(entry))
        val turn = desk.turn()
        val operation = known?.first ?: desk.main.start(entry.route, opener = desk.opener(entry, true))
        editor = operation
        scope.launch {
            // The site may take the press and still never show its form.
            val pressed = if (known != null) operation.press(known.second) == true else openForm(operation)
            val form = if (pressed) operation.await(6_000) { it.kind == "form" } else null
            // The form itself has to carry this playlist's ID. Its name could be another one's too.
            val opened = form != null && form.token.isNotEmpty() && form.target.isNotEmpty() && form.target == idOf(entry.route)
            if (!opened && editor === operation && desk.still(turn) && desk.stage.pages.lastOrNull() == Local.Edit(entry)) {
                closeEditor()
                desk.stage.pages.removeAll { it is Local.Edit }
                desk.stage.messages.show("This playlist can’t be edited here right now.", "Edit on YouTube Music") { desk.finish(entry.route) }
            }
        }
    }
    private suspend fun openForm(operation: Operation): Boolean {
        val line = operation.await { it.kind == "choice" && it.title.equals("Edit playlist", true) } ?: return false
        if (line.section != "edit") return false
        return operation.press(line) == true
    }
    fun closeEditor() { editor?.close(); editor = null }
    fun takeEditor(): Operation? = editor.also { editor = null }
    private fun editing(entry: Entry) = "edit " + idOf(entry.route)
    /** True after a save the site has neither confirmed nor refused. Sending it again could do it twice. */
    fun unsure(entry: Entry) = desk.ledger.has(desk.owner, editing(entry))
    fun check(entry: Entry) = desk.unclear("YouTube Music hasn’t confirmed your changes yet.", editing(entry), entry.route)

    /** The page's own menu button works once. This waits for a new one on the same playlist in the same document. */
    private suspend fun header(entry: Entry, document: String): Entry? = withTimeoutOrNull(6_000) {
        snapshotFlow { desk.browser?.takeIf { it.document == document && desk.document == document }?.page?.header?.takeIf { it.route == entry.route && it.menu.isNotEmpty() && it.menu != entry.menu } }.first { it != null }
    }

    /** Saves the fields, reads them back from a fresh editor, and only then takes out songs one by one. */
    suspend fun save(entry: Entry, form: Choice, name: String, about: String, audience: String, out: List<Entry>): Answer {
        fun same(shown: Choice) = shown.title.trim() == name && shown.detail.trim() == about.trim() && shown.section == audience
        val waiting = Answer("YouTube Music hasn’t confirmed the playlist yet. Check it on the original page.", true)
        if (busy) return waiting
        if (unsure(entry)) { check(entry); return waiting }
        val owner = desk.owner
        val key = editing(entry)
        val turn = desk.turn()
        val document = desk.document
        busy = true
        try {
            if (!same(form)) {
                val operation = editor?.takeIf { it.live } ?: return Answer("The editor closed. Open it again.", true)
                if (!desk.ledger.add(owner, key)) return Answer("The playlist wasn’t saved. Try again.", true)
                if (operation.submit(form, name, about, audience) == false) {
                    desk.ledger.clear(owner, key)
                    return Answer("The playlist wasn’t saved. Check the name and who can see it.", true)
                }
                if (operation.until(8_000) { if (operation.rows.orEmpty().none { it.kind == "form" }) Unit else null } == null || !desk.still(turn)) return waiting
                val now = header(entry, document) ?: return waiting
                val check = desk.main.start(now.route, true, opener = desk.opener(now, true))
                editor = check
                val shown = if (openForm(check)) check.await(6_000) { it.kind == "form" } else null
                if (shown == null || shown.target != idOf(entry.route) || !same(shown) || !desk.still(turn)) return waiting
                desk.ledger.clear(owner, key)
            }
            editor?.close()
            out.forEachIndexed { index, gone ->
                val left = Answer((if (same(form)) "" else "Details saved. ") + "${out.size - index} of ${out.size} songs may still be in the playlist.")
                if (!desk.still(turn) || !remove(entry, gone)) return left
            }
            return Answer("Playlist saved")
        } finally { busy = false }
    }

    private suspend fun remove(list: Entry, gone: Entry): Boolean {
        fun songs() = desk.browser?.page?.takeIf { page -> page.header?.route == list.route }?.rows.orEmpty().filter { it.member }
        fun there() = songs().count { it.path == gone.path }
        val row = songs().firstOrNull { it.id == gone.id && it.path == gone.path } ?: return false
        val before = there()
        val owner = desk.owner
        val key = "remove ${song(gone.path)} ${idOf(list.route)}"
        // "Still there" does not say that an earlier press will not work any more. A person has to look.
        if (desk.ledger.has(owner, key)) { desk.unclear("YouTube Music hasn’t confirmed an earlier removal yet.", key, list.route); return false }
        val operation = desk.main.start(row.path, true, opener = desk.opener(row))
        try {
            val line = operation.await { it.kind == "choice" && Regex("(?i)remove from (?:this )?playlist").matches(it.title) } ?: return false
            // The line has to take out this row of this playlist. Otherwise the person does it there.
            if (line.section != "remove") { desk.stage.messages.show("“${gone.title}” can’t be removed here.", "Remove on YouTube Music") { desk.finish(list.route) }; return false }
            if (!desk.ledger.add(owner, key, "off")) return false
            if (operation.press(line) == false) { desk.ledger.clear(owner, key); return false }
            val done = operation.until(8_000) {
                val words = operation.heard?.takeIf { it.section == "tied" }?.title
                val page = desk.browser?.page
                when {
                    words != null && bad.containsMatchIn(words) -> false
                    words != null && Regex("(?i)^(?:\\d+ )?(?:songs? |tracks? )?removed\\b").containsMatchIn(words) -> true
                    // Fewer of this song on the same loaded playlist. A page that is gone proves nothing.
                    page?.header?.route == list.route && there() < before && (songs().isNotEmpty() || page.empty != null) -> true
                    else -> null
                }
            }
            if (done != null) desk.ledger.clear(owner, key) else desk.unclear("YouTube Music hasn’t confirmed that “${gone.title}” is out.", key, list.route)
            return done == true
        } finally { operation.close() }
    }

    fun stop() {
        saving?.cancel()
        saving = null
        making?.cancel()
        making = null
        leaveAdding()
        selection = null
        editor = null
    }
}
