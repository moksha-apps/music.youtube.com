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

/** One line of a menu, dialog, setting or message the site has open. [target] is the playlist a line stands for. */
@Immutable data class Choice(val kind: String, val title: String, val detail: String = "", val section: String = "",
                             val path: String = "", val token: String = "", val on: Boolean = false, val target: String = "")

internal fun choice(row: JSONObject) = Choice(row.optString("kind"), row.optString("title"), row.optString("detail"),
    row.optString("section"), row.optString("path"), row.optString("token"), row.optBoolean("on"), row.optString("target"))

/** One of the site's two pages. Only one operation at a time has a menu or dialog open on it. */
internal class Lane(val session: Session, val context: String, val scope: CoroutineScope, val document: () -> String?, val owner: () -> String?) {
    private val open = LinkedHashSet<Operation>()
    private var last: Operation? = null

    /** Runs [opener] for one [item] once whatever was open before is gone. [said] gets the site's words about this operation only. */
    fun start(item: String = "", quiet: Boolean = false, said: (Operation, Choice) -> Unit = { _, _ -> }, opener: suspend () -> Boolean): Operation {
        last?.close()
        return Operation(this, item, said).also { last = it; open.add(it); it.open(quiet, opener) }
    }
    internal fun forget(operation: Operation) { open.remove(operation); if (last === operation) last = null }
    /** Drops everything at once, because the account or the page is no longer the one it was meant for. */
    fun stop() { open.toList().forEach { it.cancel() } }
}

/**
 * One thing a person asked the site to do. It belongs to one proven account, one loaded page and one item, and ends with any of them.
 * Every press names the exact line that was shown. The site taking a press is not yet a result; its answer or its changed lines are.
 */
@Stable internal class Operation(private val lane: Lane, private val item: String, private val said: (Operation, Choice) -> Unit) {
    private val id = UUID.randomUUID().toString()
    private val name = if (lane.context == "player") "playerPopup" else "popup"
    private val owner = lane.owner()
    private val document = lane.document()
    private var job: Job? = null
    private var told: Choice? = null

    /** Null until the site has shown something for this item. */
    var rows by mutableStateOf<List<Choice>?>(null)
        private set
    /** True when the site did not open what was asked for. */
    var lost by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    /** What the site said since the last press. */
    var heard by mutableStateOf<Choice?>(null)
        private set
    private var closing = false
    var ended by mutableStateOf(false)
        private set
    val live get() = !ended && owner != null && document != null && owner == lane.owner() && document == lane.document()

    internal fun open(quiet: Boolean, opener: suspend () -> Boolean) {
        if (!live) { lost = true; ended = true; lane.forget(this); return }
        job = lane.scope.launch {
            // Another menu may still be closing, or a dialog may still be on its way.
            val ready = withTimeoutOrNull(9_000) {
                while (live && send("begin") { put("item", item).put("quiet", quiet) } != true) delay(150)
                live
            } == true
            if (!ready) { lost = true; return@launch }
            val reader = launch { follow() }
            val opened = try { live && opener() } catch (_: ClientFailure) { false }
            if (!opened) {
                reader.cancel()
                send("end")
                lost = true
                return@launch
            }
            delay(5_000)
            if (rows == null) lost = true
        }
    }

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
                            if (note != null) { heard = note; said(this, note) }
                        }
                        // A sheet that is leaving keeps its last lines until it is gone.
                        if (closing) return@collect
                        val menu = all.filter { it.kind != "notice" }
                        if (menu.isNotEmpty() || rows != null) rows = menu
                        if (menu.isNotEmpty()) lost = false
                    } else if (state is FeedState.Failed || state is FeedState.Closed) lost = true
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { lost = true }
    }

    /** Null when nobody can tell whether the site took it. */
    private suspend fun send(action: String, fill: JSONObject.() -> Unit = {}): Boolean? {
        if (!live) return false
        return try {
            if (lane.session.accountScope(lane.context) != owner || !live) false
            else lane.session.control(lane.context, name, JSONObject().put("action", action).put("document", document).put("operation", id).apply(fill), Arguments) { it == "true" }
        } catch (_: ClientFailure) { null }
    }

    /** Presses one shown line. The answer says whether the site took the press, not whether it finished the work. */
    suspend fun press(choice: Choice): Boolean {
        if (busy || choice.token.isEmpty()) return false
        busy = true
        heard = null
        return try { send("press") { put("token", choice.token).put("title", choice.title); if (choice.target.isNotEmpty()) put("target", choice.target) } == true }
        finally { busy = false }
    }

    /** Sends a playlist form once. Null when nobody can tell whether the site took it. */
    suspend fun submit(form: Choice, name: String, about: String, privacy: String): Boolean? {
        if (busy) return false
        busy = true
        heard = null
        return try { send("submit") { put("token", form.token).put("title", form.title).put("name", name).put("about", about).put("privacy", privacy) } }
        finally { busy = false }
    }

    /** Waits until the site shows a line that matches. */
    suspend fun await(limit: Long = 5_000, wanted: (Choice) -> Boolean): Choice? = until(limit) { rows?.firstOrNull(wanted) }
    suspend fun <T : Any> until(limit: Long, read: () -> T?): T? = withTimeoutOrNull(limit) {
        snapshotFlow { if (ended || lost && rows == null) Unit to null else null to read() }.first { it.first != null || it.second != null }.second
    }

    /** Takes back a question the site asked, without ending the operation. */
    fun escape() { lane.scope.launch { send("close") } }

    /** Closes what the site has open and ends. Safe to call twice. */
    fun close() {
        if (closing) return
        closing = true
        lane.scope.launch { try { send("close") } finally { cancel(false) } }
    }

    /** Lets the surface go but keeps listening for the answer to the last press, and for its Undo. */
    fun release() {
        if (closing) return
        closing = true
        lane.scope.launch { try { until(8_000) { heard }; delay(6_000) } finally { cancel(false) } }
    }

    /** Leaves the site's own surface open, for a person to finish it there. */
    fun leave() { closing = true; cancel(false) }

    fun cancel(clear: Boolean = true) {
        if (ended) return
        ended = true
        job?.cancel()
        lane.forget(this)
        if (clear) { rows = null; heard = null; lost = true }
    }
}
