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
 * One line of a menu, credit list or setting the site has open. Only a line that shows something has a [token].
 * [on] counts only when it is [known]. A switch the site says nothing about is neither on nor off.
 */
@Immutable data class Choice(val kind: String, val title: String, val detail: String = "", val section: String = "",
                             val path: String = "", val token: String = "", val on: Boolean = false, val known: Boolean = true)

internal fun choice(row: JSONObject) = Choice(row.optString("kind"), row.optString("title"), row.optString("detail"),
    row.optString("section"), row.optString("path"), row.optString("token"), row.optBoolean("on"), row.has("on"))

/** One of the site's two pages. Only one operation at a time has a menu or dialog open on it. */
internal class Lane(val session: Session, val context: String, val scope: CoroutineScope, val document: () -> String?, val owner: () -> String?,
                    /** The site has something open that nobody here can answer for. */
                    val retire: () -> Unit) {
    private val open = LinkedHashSet<Operation>()
    private var last: Operation? = null

    /** Runs [opener] for one [item] once whatever was open before is gone. */
    fun start(item: String = "", opener: suspend () -> Boolean): Operation {
        last?.close()
        return Operation(this, item, opener).also { last = it; open.add(it); it.open() }
    }
    internal fun forget(operation: Operation) { open.remove(operation); if (last === operation) last = null }
    /** Drops everything at once, because the account or the page is no longer the one it was meant for. */
    fun stop() { open.toList().forEach { it.withdraw() } }
}

/**
 * One menu, credit list or settings page a person opened on the site. Its account, loaded page and [item] are fixed when it is made,
 * and it ends with any of them. It only reads: a press names the exact line that was shown, and never one that changes anything.
 */
@Stable internal class Operation(private val lane: Lane, val item: String, private val opener: suspend () -> Boolean) {
    private val id = UUID.randomUUID().toString()
    private val name = if (lane.context == "player") "playerPopup" else "popup"
    private val owner = lane.owner()
    private val document = lane.document()
    private var job: Job? = null
    /** What the site showed before its opener had answered. */
    private var early: List<Choice>? = null
    private var opened = false
    /** Null until the site has opened this item and shown something for it. */
    var rows by mutableStateOf<List<Choice>?>(null)
        private set
    /** True when the site did not open what was asked for, or stopped answering. */
    var lost by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    /** Ends at the moment of closing, whatever the cleanup still has to do. */
    private var open = true
    private var dropped = false
    val player get() = lane.context == "player"
    var ended by mutableStateOf(false)
        private set
    private val proven get() = owner != null && document != null && owner == lane.owner() && document == lane.document()
    /** Nobody closed it and its account and page are still the same. Only then may it say anything. */
    val live get() = !ended && !dropped && proven
    /** It ended because of the site, not because somebody closed it. */
    val failed get() = lost && proven

    internal fun open() {
        if (!live) return fail()
        job = lane.scope.launch {
            // Another menu may still be closing, or a dialog may still be on its way.
            var tries = 0
            val ready = withTimeoutOrNull(9_000) {
                while (live && send("begin") { put("item", item) } != true) {
                    // Nothing here closes a menu of the player. One that the site doesn't close itself by now stays.
                    if (player && ++tries > 9 && send("blocked") == true) return@withTimeoutOrNull false
                    delay(150)
                }
                live
            } == true
            if (!ready) {
                // What is in the way was not opened from here, so it is not closed from here either.
                if (live && send("blocked") == true && live) { this@Operation.cancel(); lost = true; return@launch lane.retire() }
                return@launch fail()
            }
            launch { follow() }
            val done = try { live && opener() } catch (_: ClientFailure) { false }
            if (!done || !live) return@launch fail()
            opened = true
            early?.takeIf { it.isNotEmpty() }?.let { rows = it }
            early = null
            delay(5_000)
            if (rows == null) fail()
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
                        // A sheet that is leaving keeps its last lines until it is gone.
                        if (!open) return@collect
                        val menu = all.filter { it.kind != "notice" }
                        if (!opened) early = menu
                        else if (menu.isNotEmpty() || rows != null) rows = menu
                    } else if (state is FeedState.Failed || state is FeedState.Closed) fail()
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { fail() }
    }

    /** Null when nobody can tell whether the site took it, or when it was never asked. */
    private suspend fun send(action: String, fill: JSONObject.() -> Unit = {}): Boolean? {
        if (!live || !open || !checked()) return null
        // The person may have closed it while the account was being checked.
        return if (live && open) tell(action, fill) else null
    }
    private suspend fun checked() = try { lane.session.accountScope(lane.context) == owner } catch (_: ClientFailure) { false }
    private suspend fun tell(action: String, fill: JSONObject.() -> Unit = {}): Boolean? =
        try { lane.session.tell(lane.context, name, JSONObject().put("action", action).put("document", document).put("operation", id).apply(fill)) }
        catch (_: ClientFailure) { null }

    /** Presses one shown line. True only says that the site took the press. Null when nobody can tell. */
    suspend fun press(choice: Choice): Boolean? {
        if (busy || choice.token.isEmpty() || !open) return false
        busy = true
        return try { send("press") { put("token", choice.token).put("kind", choice.kind).put("title", choice.title).put("section", choice.section) } }
        finally { busy = false }
    }

    /** Waits until [read] finds something. */
    suspend fun <T : Any> until(limit: Long, read: () -> T?): T? = withTimeoutOrNull(limit) {
        snapshotFlow { if (ended) Unit to null else null to read() }.first { it.first != null || it.second != null }.second
    }

    /** The site did not open it, or stopped answering. What it showed is no longer true. */
    private fun fail() {
        if (ended) return
        val tell = !dropped
        cancel()
        lost = tell
        clear("end")
    }

    /** Closes what the site has open and ends. Safe to call twice. A sheet that is leaving keeps its last lines. */
    fun close() { cancel(false); clear() }

    /** The account or page is not certain any more. */
    internal fun withdraw() { cancel(); clear() }

    /** The site's menu may still have to be closed for this one. */
    private var owed = true
    /**
     * Has the site close what it has open for this, once, however often and in whichever way this ends. It waits for the very same account
     * and page. The page closes only what was opened for this, and says no when something else is there.
     */
    private fun clear(action: String = "close") {
        if (!owed) return
        owed = false
        lane.scope.launch {
            withTimeoutOrNull(30_000) {
                while (true) {
                    snapshotFlow { proven }.first { it }
                    if (checked() && proven) break
                    delay(150)
                }
                if (tell(action) == false && proven) lane.retire()
            }
        }
    }

    /** Ends without closing anything on the site, so its menu is still there for the person who goes to look. */
    fun cancel(clear: Boolean = true) {
        open = false
        dropped = true
        if (ended) return
        ended = true
        job?.cancel()
        lane.forget(this)
        if (clear) { rows = null; early = null }
    }
}
