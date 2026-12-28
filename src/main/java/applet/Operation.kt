package applet

import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/**
 * One line of a menu, dialog, setting or message the site has open. [target] is the playlist a line stands for.
 * [on] counts only when it is [known]. A switch the site says nothing about is neither on nor off.
 */
@Immutable data class Choice(val kind: String, val title: String, val detail: String = "", val section: String = "",
                             val path: String = "", val token: String = "", val on: Boolean = false, val target: String = "", val known: Boolean = true)

internal fun choice(row: JSONObject) = Choice(row.optString("kind"), row.optString("title"), row.optString("detail"),
    row.optString("section"), row.optString("path"), row.optString("token"), row.optBoolean("on"), row.optString("target"), row.has("on"))

/** How a change ended. Unknown is not refused: the site may have done it, so nothing sends it again before the site was read again. */
internal enum class Outcome { CONFIRMED, REFUSED, UNKNOWN }

/** One of the site's two pages. Only one operation at a time has a menu or dialog open on it. */
internal class Lane(val session: Session, val context: String, val scope: CoroutineScope, val document: () -> String?, val owner: () -> String?) {
    private val open = LinkedHashSet<Operation>()
    private var last: Operation? = null

    /**
     * Runs [opener] for one [item] once whatever was open before is gone. [said] gets the site's words about this operation only.
     * It may press something only while [allowed].
     */
    fun start(item: String = "", quiet: Boolean = false, queue: Boolean = false, allowed: () -> Boolean = { true }, said: (Operation, Choice) -> Unit = { _, _ -> }, opener: suspend () -> Boolean): Operation {
        last?.close()
        return Operation(this, item, queue, allowed, said, opener).also { last = it; open.add(it); it.open(quiet) }
    }
    internal fun forget(operation: Operation) { open.remove(operation); if (last === operation) last = null }
    /** True while nobody opened anything else after [operation]. Work in the background never takes a menu away from a person. */
    fun free(operation: Operation) = last == null || last === operation
    /** Drops everything at once, because the account or the page is no longer the one it was meant for. */
    fun stop() { open.toList().forEach { it.cancel() } }
}

/**
 * One thing a person asked the site to do. Its account, loaded page and [item] are fixed when it is made, and it ends with any of them.
 * Every press names the exact line that was shown. The site taking a press is not yet a result; its answer or its changed lines are.
 */
@Stable internal class Operation(private val lane: Lane, val item: String, private val queue: Boolean, private val allowed: () -> Boolean, private val said: (Operation, Choice) -> Unit, private val opener: suspend () -> Boolean) {
    private val id = UUID.randomUUID().toString()
    private val name = if (lane.context == "player") "playerPopup" else "popup"
    private val owner = lane.owner()
    private val document = lane.document()
    private var job: Job? = null
    private var told: Choice? = null
    /** What the site showed before its opener had answered. */
    private var early: List<Choice>? = null
    private var opened = false
    /** The playlist the last press was about. Words about another one, or about none, are not its answer. */
    var expected = ""
        private set

    /** Null until the site has opened this item and shown something for it. */
    var rows by mutableStateOf<List<Choice>?>(null)
        private set
    /** True when the site did not open what was asked for, or stopped answering. */
    var lost by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    /** What the site said since the last press. */
    var heard by mutableStateOf<Choice?>(null)
        private set
    /** Ends at the moment of closing, whatever the cleanup still has to do. */
    private var open = true
    private val writes get() = open && allowed()
    private var dropped = false
    val player get() = lane.context == "player"
    var ended by mutableStateOf(false)
        private set
    private val proven get() = owner != null && document != null && owner == lane.owner() && document == lane.document()
    /** Nobody closed it and its account and page are still the same. Only then may it say anything. */
    val live get() = !ended && !dropped && proven
    /** It ended because of the site, not because somebody closed it. */
    val failed get() = lost && proven

    internal fun open(quiet: Boolean) {
        if (!live) return fail()
        job = lane.scope.launch {
            // Another menu may still be closing, or a dialog may still be on its way.
            val ready = withTimeoutOrNull(9_000) {
                while (live && writes && send("begin") { put("item", item).put("quiet", quiet).put("queue", queue) } != true) delay(150)
                live && writes
            } == true
            if (!ready) return@launch fail()
            launch { follow() }
            val done = try { live && writes && opener() } catch (_: ClientFailure) { false }
            if (!done || !live || !writes) return@launch fail()
            opened = true
            early?.takeIf { it.isNotEmpty() }?.let { rows = it }
            early = null
            delay(5_000)
            if (rows == null) fail()
        }
    }

    /** True while nothing else was opened after it. */
    val latest get() = lane.free(this)
    /** Asks for the same item again, to read what the site shows now. Null when somebody closed it, opened something else, or the account or page changed. */
    fun again(): Operation? = if (latest && (live || failed)) lane.start(item, true, queue, allowed, opener = opener) else null

    private suspend fun follow() {
        try {
            val query = Query(lane.context, name, mapOf("feedKey" to "popup:$id"), "account", emptyList(), "private")
            lane.session.observeObjects(query, Bounds(0, 100)).use { feed ->
                feed.states.collect { state ->
                    if (!live) return@collect cancel()
                    if (state is FeedState.Rows && !state.cached) {
                        val all = state.items.map { choice(it.value) }
                        val note = all.lastOrNull { it.kind == "notice" }
                        if (note != told) {
                            told = note
                            if (note != null) { heard = note; if (expected.isEmpty() || note.section == "tied") said(this, note) }
                        }
                        // A sheet that is leaving keeps its last lines until it is gone.
                        if (!writes) return@collect
                        val menu = all.filter { it.kind != "notice" }
                        if (!opened) early = menu
                        else if (menu.isNotEmpty() || rows != null) rows = menu
                    } else if (state is FeedState.Failed || state is FeedState.Closed) fail()
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { fail() }
    }

    /** Null when nobody can tell whether the site took it. */
    private suspend fun send(action: String, after: Boolean = false, fill: JSONObject.() -> Unit = {}): Boolean? {
        val tidying = action == "close" || action == "end"
        fun may() = proven && (tidying || live && (writes || after))
        if (!may()) return false
        try { if (lane.session.accountScope(lane.context) != owner) return false } catch (_: ClientFailure) { return false }
        // The person may have closed it while the account was being checked.
        if (!may()) return false
        return try { lane.session.control(lane.context, name, JSONObject().put("action", action).put("document", document).put("operation", id).apply(fill), Arguments) { it == "true" } }
        catch (_: ClientFailure) { null }
    }

    /** Presses one shown line. True only says that the site took the press, not that it finished the work. Null when nobody can tell. */
    suspend fun press(choice: Choice): Boolean? {
        val notice = choice.kind == "notice"
        if (busy || choice.token.isEmpty() || !writes && !notice) return false
        busy = true
        heard = null
        if (choice.kind == "playlist") expected = choice.target
        // The button in the site's own message belongs to a change that was already made. It outlives the sheet.
        return try {
            send("press", notice) {
                put("token", choice.token).put("title", choice.title).put("section", choice.section)
                if (choice.target.isNotEmpty()) put("target", choice.target)
                if (choice.known) put("on", choice.on)
            }
        } finally { busy = false }
    }

    /** Sends a playlist form once. Null when nobody can tell whether the site took it. */
    suspend fun submit(form: Choice, name: String, about: String, privacy: String): Boolean? {
        if (busy || !writes) return false
        busy = true
        heard = null
        return try { send("submit") { put("token", form.token).put("title", form.title).put("section", form.section).put("name", name).put("about", about).put("privacy", privacy)
            // What the person saw in the form. The page writes nothing over anything else.
            .put("wasName", if (form.on) form.title else "").put("wasAbout", form.detail) } }
        finally { busy = false }
    }

    /** Waits until the site shows a line that matches. */
    suspend fun await(limit: Long = 5_000, wanted: (Choice) -> Boolean): Choice? = until(limit) { rows?.firstOrNull(wanted) }
    suspend fun <T : Any> until(limit: Long, read: () -> T?): T? = withTimeoutOrNull(limit) {
        snapshotFlow { if (ended) Unit to null else null to read() }.first { it.first != null || it.second != null }.second
    }

    /** The site did not open it, or stopped answering. What it showed is no longer true. */
    private fun fail() {
        if (ended) return
        val tell = !dropped
        lane.scope.launch { send("end") }
        cancel()
        lost = tell
    }

    /** Takes back a question the site asked, without ending the operation. */
    fun escape() { lane.scope.launch { send("escape") } }

    /** Closes what the site has open and ends. Safe to call twice. */
    fun close() {
        if (!open) return
        open = false
        dropped = true
        lane.scope.launch { try { withContext(NonCancellable) { withTimeoutOrNull(4_000) { send("close") } } } finally { cancel(false) } }
    }

    /** Lets the surface go and presses nothing more, but keeps listening for the answer to the last press, and for its Undo. */
    fun release() {
        if (!open) return
        open = false
        lane.scope.launch { try { until(8_000) { heard }; delay(6_000) } finally { cancel(false) } }
    }

    fun cancel(clear: Boolean = true) {
        open = false
        dropped = true
        if (ended) return
        ended = true
        job?.cancel()
        lane.forget(this)
        if (clear) { rows = null; early = null; heard = null }
    }
}
