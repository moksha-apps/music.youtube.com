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

/** One line of a menu, dialog, setting or message the site has open. */
@Immutable data class Choice(val kind: String, val title: String, val detail: String = "", val section: String = "",
                             val path: String = "", val token: String = "", val on: Boolean = false)

internal fun choice(row: JSONObject) = Choice(row.optString("kind"), row.optString("title"), row.optString("detail"),
    row.optString("section"), row.optString("path"), row.optString("token"), row.optBoolean("on"))

/**
 * Reads whatever the site opens on top of its page and presses single buttons in it.
 * A press names the exact button that was shown, so it can never land on another one.
 */
internal class Remote(private val session: Session, private val context: String, private val scope: CoroutineScope,
                      private val document: () -> String?, private val owner: () -> String?) {
    /** Null until the site has shown something. */
    var rows by mutableStateOf<List<Choice>?>(null)
        private set
    /** True when the site did not open what was asked for. */
    var lost by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    private var job: Job? = null
    private var told = ""
    private val name = if (context == "player") "playerPopup" else "popup"

    /** Starts reading, runs [start] and waits for its result. [said] receives the site's short messages. */
    fun open(said: (Choice) -> Unit = {}, start: suspend () -> Boolean) {
        job?.cancel()
        rows = null
        lost = false
        told = ""
        val expected = owner() ?: return run { lost = true }
        job = scope.launch {
            launch { follow(expected, said) }
            val opened = try { start() } catch (_: ClientFailure) { false }
            if (!opened) lost = true
            delay(5_000)
            if (rows == null) lost = true
        }
    }

    private suspend fun follow(expected: String, said: (Choice) -> Unit) {
        try {
            val query = Query(context, name, mapOf("feedKey" to "popup:${UUID.randomUUID()}"), "account", emptyList(), "private")
            session.observeObjects(query, Bounds(0, 100)).use { feed ->
                feed.states.collect { state ->
                    if (owner() != expected) { rows = null; lost = true; return@collect }
                    if (state is FeedState.Rows && !state.cached) {
                        val all = state.items.map { choice(it.value) }
                        val note = all.lastOrNull { it.kind == "notice" }
                        if (note == null) told = ""
                        else if (note.title != told) { told = note.title; said(note) }
                        val menu = all.filter { it.kind != "notice" }
                        if (menu.isNotEmpty() || rows != null) rows = menu
                        if (menu.isNotEmpty()) lost = false
                    } else if (state is FeedState.Failed || state is FeedState.Closed) lost = true
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { lost = true }
    }

    private suspend fun send(args: JSONObject): Boolean {
        val expected = owner() ?: return false
        val page = document() ?: return false
        return try {
            session.accountScope(context) == expected && owner() == expected && document() == page &&
                session.control(context, name, args.put("document", page), Arguments) { it == "true" }
        } catch (_: ClientFailure) { false }
    }

    /** Presses one shown line. The answer says whether the site took the press, not whether it finished the work. */
    fun press(choice: Choice, done: (Boolean) -> Unit = {}) {
        if (busy || choice.token.isEmpty()) return
        busy = true
        scope.launch {
            try { done(send(JSONObject().put("action", "press").put("token", choice.token).put("title", choice.title))) }
            finally { busy = false }
        }
    }

    /** Waits until the site shows a line that matches. */
    suspend fun await(limit: Long = 5_000, wanted: (Choice) -> Boolean): Choice? = withTimeoutOrNull(limit) {
        snapshotFlow { rows?.firstOrNull(wanted) }.first { it != null }
    }

    fun submit(form: Choice, name: String, about: String?, privacy: String?, done: (Boolean) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                done(send(JSONObject().put("action", "submit").put("token", form.token).put("title", form.title)
                    .put("name", name).apply { if (about != null) put("about", about); if (privacy != null) put("privacy", privacy) }))
            } finally { busy = false }
        }
    }

    /** Closes the site's own menu. Messages that follow a press are still read for a few seconds. */
    fun close(escape: Boolean = true) {
        val reading = job ?: return
        scope.launch {
            if (escape && !rows.isNullOrEmpty()) send(JSONObject().put("action", "close"))
            delay(4_000)
            reading.cancel()
        }
        job = null
    }

    fun stop() { job?.cancel(); job = null; rows = null; lost = false }
}
