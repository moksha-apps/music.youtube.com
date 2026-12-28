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

    /** Songs picked in the queue, as they were when they were picked. */
    private class Selection(val rows: List<QueueRow>, val revision: String, val owner: String, val document: String, val player: String, val operation: Operation)
    private var selection: Selection? = null
    private var saving: Job? = null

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

    private suspend fun lists(operation: Operation): Boolean {
        val save = operation.await { it.kind == "choice" && saves.matches(it.title) } ?: return false
        operation.until(1_000) { if (operation.busy) null else Unit }
        return operation.press(save)
    }

    /** Presses one playlist and waits for proof: the site's own words, or its own tick beside that playlist. */
    private suspend fun pick(operation: Operation, spot: Choice, list: Destination): Boolean {
        if (spot.on) return true
        if (!operation.press(spot)) return false
        return operation.until(8_000) {
            val words = operation.heard?.title
            val rows = operation.rows.orEmpty()
            when {
                words != null -> good.containsMatchIn(words) && (words.contains(list.title, true) || words.contains("playlist", true))
                rows.any { it.kind == "dialog" } -> false
                rows.any { it.kind == "playlist" && it.target == list.id && it.section == "same" && it.on } -> true
                else -> null
            }
        } == true
    }

    /** Puts one song in one playlist. The site has to name both, or nothing is pressed. */
    private suspend fun put(operation: Operation, list: Destination): Boolean {
        if (!lists(operation)) return false
        if (operation.await { it.kind == "playlist" } == null) return false
        val spot = operation.await(2_500) { it.kind == "playlist" && it.target == list.id && it.section == "same" } ?: return false
        return pick(operation, spot, list)
    }

    fun add(row: Entry, list: Entry) {
        val id = android.net.Uri.parse(list.route).getQueryParameter("list").orEmpty()
        if (adding != null || row.menu.isEmpty() || id.isEmpty()) return
        adding = row.id
        val operation = desk.main.start(row.path, true, opener = desk.opener(row))
        scope.launch {
            try {
                val done = put(operation, Destination(id, list.title))
                if (operation.ended) return@launch
                if (done) { added = added + row.path; operation.close() }
                // The site is asking whether to add it again, or does not say which playlist is which. Then the person chooses.
                else if (operation.rows.orEmpty().any { it.kind == "dialog" } || operation.heard == null && operation.rows.orEmpty().any { it.kind == "playlist" }) desk.stage.show(Local.Menu(row), operation)
                else { operation.close(); desk.refused("YouTube Music hasn’t confirmed “${row.title}”.") }
            } finally { adding = null }
        }
    }

    // Saving songs from the queue

    private fun start(row: QueueRow, quiet: Boolean = false): Operation {
        val entry = row.entry
        return if (entry != null) desk.main.start(entry.path, quiet, opener = desk.opener(entry)) else desk.player.start("", quiet, opener = desk.opener(row))
    }
    private fun holds(asked: Selection): Boolean {
        if (desk.owner != asked.owner || desk.document != asked.document || desk.playerDocument != asked.player) return false
        return asked.rows.all { it.entry != null } || desk.transport?.queue?.revision == asked.revision
    }

    /** Opens the site's playlists for the first song. The one that gets picked there takes all of them. */
    fun keep(rows: List<QueueRow>) {
        val first = rows.firstOrNull() ?: return
        val owner = desk.owner ?: return
        val operation = start(first)
        selection = Selection(rows, desk.transport?.queue?.revision.orEmpty(), owner, desk.document, desk.playerDocument, operation)
        desk.stage.show(Local.Menu(Entry("queue", if (rows.size == 1) first.title else "${rows.size} songs", if (rows.size == 1) first.detail else "", first.image), player = first.entry == null), operation)
        scope.launch {
            if (!lists(operation) && desk.stage.work === operation) { desk.stage.sheet = null; desk.refused("YouTube Music didn’t offer its playlists.") }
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
        saving?.cancel()
        saving = scope.launch {
            var done = 0
            val all = asked.rows.size
            try {
                for ((index, row) in asked.rows.withIndex()) {
                    if (!holds(asked)) return@launch desk.refused("The queue changed. Saved $done of $all songs to ${list.title}.")
                    val work = if (index == 0) operation else start(row, true)
                    val saved = if (index == 0) pick(work, choice, list) else put(work, list)
                    val question = work.rows.orEmpty().any { it.kind == "dialog" }
                    work.close()
                    if (!saved || !holds(asked) && index < asked.rows.lastIndex) {
                        if (saved) done++
                        ensureActive()
                        return@launch desk.refused(if (question) "YouTube Music has a question about “${row.title}”. Saved $done of $all songs." else "Stopped at “${row.title}”. YouTube Music confirmed $done of $all songs.")
                    }
                    done++
                }
                desk.stage.messages.show(if (all == 1) "Saved to ${list.title}" else "Saved $all songs to ${list.title}")
            } catch (e: CancellationException) {
                desk.stage.messages.show("Saving stopped. YouTube Music confirmed $done of $all songs.", plain = true)
                throw e
            }
        }
        return true
    }

    // Making and editing

    /** Sends a new playlist once and waits until the site shows it. */
    fun create(operation: Operation, form: Choice, name: String, about: String, audience: String) {
        if (busy) return
        busy = true
        val before = desk.browser?.page?.rows.orEmpty().mapTo(HashSet()) { it.path }
        scope.launch {
            try {
                val taken = operation.submit(form, name, about, audience)
                if (operation.ended && taken != true) return@launch
                if (taken == false) return@launch desk.refused("The playlist wasn’t created. Check the name and who can see it.")
                val made = taken == true && operation.until(9_000) {
                    val words = operation.heard?.title
                    val page = desk.browser?.page
                    when {
                        words != null -> Regex("(?i)\\b(?:created|added|saved)\\b").containsMatchIn(words) && !Regex("(?i)\\b(?:not|error|couldn.t|can.t|failed)\\b").containsMatchIn(words)
                        page?.header?.let { it.title == name && "list=" in it.route && it.route !in before } == true && operation.rows.orEmpty().none { it.kind == "form" } -> true
                        page?.rows.orEmpty().any { it.title == name && "list=" in it.path && it.path !in before } -> true
                        operation.rows.orEmpty().any { it.kind == "playlist" && it.title == name && it.on } -> true
                        else -> null
                    }
                } == true
                val mine = desk.stage.work === operation
                if (mine) desk.stage.sheet = null
                if (!made) desk.refused("YouTube Music hasn’t confirmed “$name” yet. Look in your playlists before you make it again.")
                else if (operation.heard == null) desk.stage.messages.show("Playlist created")
            } finally { busy = false }
        }
    }

    /** Opens the site's own editor for a playlist. [known] is an operation that already shows its menu. */
    fun edit(entry: Entry, known: Pair<Operation, Choice>? = null) {
        editor?.close()
        unsure = false
        desk.local(Local.Edit(entry))
        val operation = known?.first ?: desk.main.start(entry.route, opener = desk.opener(entry, true))
        editor = operation
        scope.launch {
            val opened = if (known != null) operation.press(known.second) else openForm(operation)
            if (!opened && editor === operation && desk.stage.pages.lastOrNull() == Local.Edit(entry)) {
                desk.stage.pages.removeAll { it is Local.Edit }
                desk.refused("YouTube Music didn’t open its editor.")
            }
        }
    }
    private suspend fun openForm(operation: Operation): Boolean {
        val line = operation.await { it.kind == "choice" && it.title.equals("Edit playlist", true) } ?: return false
        return operation.press(line)
    }
    fun closeEditor() { editor?.close(); editor = null; unsure = false }
    /** Hands the open editor to the person on the site's own page. */
    fun leaveEditor() { editor?.leave(); editor = null }

    /** Saves the fields, reads them back from a fresh editor, and only then takes out songs one by one. */
    suspend fun save(entry: Entry, form: Choice, name: String, about: String, audience: String, out: List<Entry>): Answer {
        fun same(shown: Choice) = shown.title.trim() == name && shown.detail.trim() == about.trim() && shown.section == audience
        val waiting = Answer("YouTube Music hasn’t confirmed the playlist yet. Check it on the original page.", true)
        if (busy || unsure) return waiting
        busy = true
        try {
            if (!same(form)) {
                val operation = editor ?: return Answer("The editor closed. Open it again.", true)
                val taken = operation.submit(form, name, about, audience)
                if (taken == false) return Answer("The playlist wasn’t saved. Check the name and who can see it.", true)
                unsure = true
                if (operation.until(8_000) { if (operation.rows.orEmpty().none { it.kind == "form" }) Unit else null } == null) return waiting
                val check = desk.main.start(entry.route, opener = desk.opener(entry, true))
                editor = check
                val shown = if (openForm(check)) check.await(6_000) { it.kind == "form" } else null
                if (shown == null || !same(shown)) return waiting
                unsure = false
            }
            editor?.close()
            out.forEachIndexed { index, gone ->
                val left = Answer((if (same(form)) "" else "Details saved. ") + "${out.size - index} of ${out.size} songs may still be in the playlist.")
                if (!remove(entry, gone)) return left
            }
            return Answer("Playlist saved")
        } finally { busy = false }
    }

    private suspend fun remove(list: Entry, gone: Entry): Boolean {
        fun songs() = desk.browser?.page?.takeIf { page -> page.header?.route == list.route }?.rows.orEmpty().filter { it.member }
        fun there() = songs().count { it.path == gone.path }
        val row = songs().firstOrNull { it.id == gone.id && it.path == gone.path } ?: return false
        val before = there()
        val operation = desk.main.start(row.path, true, opener = desk.opener(row))
        try {
            val line = operation.await { it.kind == "choice" && Regex("(?i)remove from (?:this )?playlist").matches(it.title) } ?: return false
            if (!operation.press(line)) return false
            return operation.until(8_000) {
                val words = operation.heard?.title
                val page = desk.browser?.page
                when {
                    words != null -> Regex("(?i)^(?:\\d+ )?(?:songs? |tracks? )?removed\\b").containsMatchIn(words)
                    // Fewer of this song on the same loaded playlist. A page that is gone proves nothing.
                    page?.header?.route == list.route && there() < before && (songs().isNotEmpty() || page.empty != null) -> true
                    else -> null
                }
            } == true
        } finally { operation.close() }
    }

    fun stop() {
        saving?.cancel()
        saving = null
        selection = null
        editor = null
        unsure = false
    }
}
