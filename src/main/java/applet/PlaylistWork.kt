package applet

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** The exact playlist songs go to. Two playlists can share a name, never an [id]. */
@Immutable internal data class Destination(val id: String, val title: String)

/** How a change to a playlist ended. [stay] keeps what was typed on screen. */
@Immutable internal data class Answer(val text: String, val stay: Boolean = false)

/**
 * Changes that were sent and neither confirmed nor refused. Each belongs to one account and one exact thing.
 * It stays until the site was read again, or until the person has gone to look on the site.
 */
@Stable internal class Doubts {
    private val open = mutableStateMapOf<String, String>()
    private fun key(owner: String?, what: String) = "$owner\n$what"
    fun has(owner: String?, what: String) = key(owner, what) in open
    /** What was known when it was sent. */
    fun note(owner: String?, what: String) = open[key(owner, what)]
    fun add(owner: String?, what: String, note: String = "") { open[key(owner, what)] = note }
    fun clear(owner: String?, what: String) { open.remove(key(owner, what)) }
}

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
    /** True after a save the site has neither confirmed nor refused. Sending it again could do it twice. */
    var unsure by mutableStateOf(false)
        private set

    // Adding songs

    private fun song(path: String) = android.net.Uri.parse(path).getQueryParameter("v").orEmpty()
    private fun doubt(item: String, list: String) = "add ${song(item)} $list"
    /** True while nobody knows whether this song reached that playlist. */
    fun doubted(item: String, list: String) = song(item).isNotEmpty() && desk.doubts.has(desk.owner, doubt(item, list))
    fun checked(item: String, list: String) = desk.doubts.clear(desk.owner, doubt(item, list))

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
        val key = doubt(operation.item, list.id)
        if (spot.known && spot.on) { desk.doubts.clear(owner, key); return Outcome.CONFIRMED }
        // An earlier attempt is still open. Only a fresh and explicit "not in it" allows another one.
        if (desk.doubts.has(owner, key)) { if (spot.known) desk.doubts.clear(owner, key) else return Outcome.UNKNOWN }
        desk.doubts.add(owner, key)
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
        if (end != Outcome.UNKNOWN) desk.doubts.clear(owner, key)
        return end
    }

    /** Opens the same song's playlists afresh and reads whether it is in that one. */
    private suspend fun reread(operation: Operation, list: Destination): Outcome {
        val again = operation.again() ?: return Outcome.UNKNOWN
        try {
            val now = if (lists(again)) spot(again, list) else null
            return if (now == null || !now.known) Outcome.UNKNOWN else if (now.on) Outcome.CONFIRMED else Outcome.REFUSED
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
        val turn = desk.turn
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
                    end == Outcome.UNKNOWN -> { operation.close(); desk.unclear("YouTube Music hasn’t confirmed “${row.title}”.") { checked(row.path, id) } }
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
        val turn = desk.turn
        val operation = start(first)
        selection = Selection(rows, desk.transport?.queue?.revision.orEmpty(), owner, desk.document, desk.playerDocument, operation)
        desk.stage.show(Local.Menu(Entry("queue", if (rows.size == 1) first.title else "${rows.size} songs", if (rows.size == 1) first.detail else "", first.image), player = first.entry == null), operation)
        scope.launch {
            if (!lists(operation) && desk.stage.work === operation && desk.still(turn)) { desk.stage.sheet = null; desk.refused("YouTube Music didn’t offer its playlists.") }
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
        val turn = desk.turn
        saving?.cancel()
        saving = scope.launch {
            var done = 0
            val all = asked.rows.size
            var before = operation
            for ((index, row) in asked.rows.withIndex()) {
                if (!desk.still(turn)) return@launch
                if (!before.latest) return@launch desk.refused("Stopped, because something else was opened. Saved $done of $all songs to ${list.title}.")
                if (!holds(asked)) return@launch desk.refused("The queue changed. Saved $done of $all songs to ${list.title}.")
                val work = if (index == 0) operation else start(row, true)
                before = work
                val end: Outcome
                val question: Boolean
                try {
                    end = if (index == 0) pick(work, choice, list) else put(work, list)
                    question = asks(work)
                } finally { work.close() }
                ensureActive()
                if (!desk.still(turn)) return@launch
                if (end == Outcome.CONFIRMED) done++
                else return@launch when {
                    end == Outcome.UNKNOWN -> desk.unclear("YouTube Music hasn’t confirmed “${row.title}”. Saved $done of $all songs.") { checked(row.path, list.id) }
                    question -> desk.refused("YouTube Music has a question about “${row.title}”. Saved $done of $all songs.")
                    else -> desk.refused("“${row.title}” wasn’t saved. Saved $done of $all songs.")
                }
            }
            desk.stage.messages.show(if (all == 1) "Saved to ${list.title}" else "Saved $all songs to ${list.title}")
        }
        return true
    }

    // Making and editing

    /** Sends a new playlist once and waits until the site shows it. */
    fun create(operation: Operation, form: Choice, name: String, about: String, audience: String) {
        if (busy || !operation.live) return
        val owner = desk.owner
        val turn = desk.turn
        val key = "create $name"
        fun list(path: String) = android.net.Uri.parse(path).getQueryParameter("list").orEmpty()
        fun shown() = desk.browser?.page?.takeIf { it.newPlaylist != null }
        /** The playlist of that name on the page of playlists that was not there before. */
        fun fresh(before: Set<String>) = shown()?.rows.orEmpty().any { it.title == name && list(it.path).let { id -> id.isNotEmpty() && id !in before } }
        if (desk.doubts.has(owner, key)) {
            val before = desk.doubts.note(owner, key).orEmpty().split(' ').toSet()
            // The first attempt may have worked. It is never sent again before somebody has looked.
            if (before.size > 1 && fresh(before)) {
                desk.doubts.clear(owner, key)
                desk.stage.sheet = null
                desk.stage.messages.show("“$name” is already in your playlists")
            } else desk.unclear("YouTube Music hasn’t confirmed the first “$name” yet.") { desk.doubts.clear(owner, key) }
            return
        }
        busy = true
        val page = shown()
        val before = page?.rows.orEmpty().mapNotNullTo(HashSet()) { list(it.path).ifEmpty { null } }
        // A page that was only partly read cannot show what is new on it.
        val whole = page != null && !page.partial && !page.more && !page.continues
        making = scope.launch {
            try {
                desk.doubts.add(owner, key, if (whole) (before + "-" + "-end").joinToString(" ") else "")
                val taken = operation.submit(form, name, about, audience)
                if (taken == false) {
                    desk.doubts.clear(owner, key)
                    if (operation.live && desk.still(turn)) desk.refused("The playlist wasn’t created. Check the name and who can see it.")
                    return@launch
                }
                val made = operation.until(9_000) {
                    val words = operation.heard
                    when {
                        // The site's message links to the new playlist itself.
                        words != null && words.target.isNotEmpty() && words.target !in before && whole && !bad.containsMatchIn(words.title) -> true
                        whole && fresh(before) -> true
                        else -> null
                    }
                } == true
                if (made) desk.doubts.clear(owner, key)
                ensureActive()
                if (!operation.live && !operation.failed || !desk.still(turn)) return@launch
                if (desk.stage.work === operation) desk.stage.sheet = null
                if (!made) desk.unclear("YouTube Music hasn’t confirmed “$name” yet.") { desk.doubts.clear(owner, key) }
                else if (operation.heard == null) desk.stage.messages.show("Playlist created")
            } finally { busy = false }
        }
    }
    private var making: Job? = null

    /** Opens the site's own editor for a playlist. [known] is an operation that already shows its menu. */
    fun edit(entry: Entry, known: Pair<Operation, Choice>? = null) {
        if (known == null || editor !== known.first) editor?.close()
        unsure = false
        desk.local(Local.Edit(entry))
        val turn = desk.turn
        val operation = known?.first ?: desk.main.start(entry.route, opener = desk.opener(entry, true))
        editor = operation
        scope.launch {
            // The site may take the press and still never show its form.
            val pressed = if (known != null) operation.press(known.second) == true else openForm(operation)
            val form = if (pressed) operation.await(6_000) { it.kind == "form" } else null
            // The form has to start with this playlist's own name. Another one belongs to an earlier request.
            val opened = form != null && plain(form.title) == plain(entry.title)
            if (!opened && editor === operation && desk.still(turn) && desk.stage.pages.lastOrNull() == Local.Edit(entry)) {
                closeEditor()
                desk.stage.pages.removeAll { it is Local.Edit }
                desk.refused("YouTube Music didn’t open its editor.")
            }
        }
    }
    private fun plain(title: String) = title.trim().replace(Regex("\\s+"), " ")
    private suspend fun openForm(operation: Operation): Boolean {
        val line = operation.await { it.kind == "choice" && it.title.equals("Edit playlist", true) } ?: return false
        return operation.press(line) == true
    }
    fun closeEditor() { editor?.close(); editor = null; unsure = false }
    /** Hands the open editor to the person on the site's own page. */
    fun leaveEditor() { editor?.leave(); editor = null }

    /** The page's own menu button works once. This waits for a new one on the same playlist in the same document. */
    private suspend fun header(entry: Entry, document: String): Entry? = withTimeoutOrNull(6_000) {
        snapshotFlow { desk.browser?.takeIf { it.document == document && desk.document == document }?.page?.header?.takeIf { it.route == entry.route && it.menu.isNotEmpty() && it.menu != entry.menu } }.first { it != null }
    }

    /** Saves the fields, reads them back from a fresh editor, and only then takes out songs one by one. */
    suspend fun save(entry: Entry, form: Choice, name: String, about: String, audience: String, out: List<Entry>): Answer {
        fun same(shown: Choice) = shown.title.trim() == name && shown.detail.trim() == about.trim() && shown.section == audience
        val waiting = Answer("YouTube Music hasn’t confirmed the playlist yet. Check it on the original page.", true)
        if (busy || unsure) return waiting
        val turn = desk.turn
        val document = desk.document
        busy = true
        try {
            if (!same(form)) {
                val operation = editor?.takeIf { it.live } ?: return Answer("The editor closed. Open it again.", true)
                val taken = operation.submit(form, name, about, audience)
                if (taken == false) return Answer("The playlist wasn’t saved. Check the name and who can see it.", true)
                unsure = true
                if (operation.until(8_000) { if (operation.rows.orEmpty().none { it.kind == "form" }) Unit else null } == null || !desk.still(turn)) return waiting
                val now = header(entry, document) ?: return waiting
                val check = desk.main.start(now.route, true, opener = desk.opener(now, true))
                editor = check
                val shown = if (openForm(check)) check.await(6_000) { it.kind == "form" } else null
                if (shown == null || !same(shown) || !desk.still(turn)) return waiting
                unsure = false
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
        val key = "remove ${gone.path}"
        // Until the playlist was loaded again, this page cannot say whether an earlier press worked.
        if (desk.doubts.note(owner, key) == desk.document) return false
        desk.doubts.clear(owner, key)
        val operation = desk.main.start(row.path, true, opener = desk.opener(row))
        try {
            val line = operation.await { it.kind == "choice" && Regex("(?i)remove from (?:this )?playlist").matches(it.title) } ?: return false
            desk.doubts.add(owner, key, desk.document)
            if (operation.press(line) == false) { desk.doubts.clear(owner, key); return false }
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
            if (done != null) desk.doubts.clear(owner, key)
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
        unsure = false
    }
}
