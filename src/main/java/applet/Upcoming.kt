package applet

import android.os.SystemClock
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/** The site's queue for one song, read page by page. Its rows carry the only buttons that may start another song. */
internal class QueueFeed(private val session: Session, private val player: Transport) {
    var rows by mutableStateOf<List<JSONObject>>(emptyList())
        private set
    var summary by mutableStateOf<JSONObject?>(null)
        private set
    var empty by mutableStateOf(false)
        private set
    var fresh by mutableStateOf(false)
        private set
    /** The page asked for; -1 follows the current song. */
    var requested by mutableIntStateOf(-1)
        private set

    /** True once the site gave no usable answer for a while. It is asked again only on request, or when the player comes back. */
    var stuck by mutableStateOf(false)
        private set

    /** The whole queue, which stays the same from page to page. */
    val order get() = rows.firstOrNull()?.optString("queue").orEmpty()
    val revision get() = rows.firstOrNull()?.optString("revision").orEmpty()
    val current get() = rows.firstOrNull()?.optInt("current", -1) ?: -1
    val page get() = rows.firstOrNull()?.optInt("page") ?: 0
    val last get() = rows.firstOrNull()?.optInt("last") ?: 0
    // The mark of the lines received last. The page answers yes only when it is the mark it sent last.
    private var stamp by mutableStateOf("")
    val ready get() = fresh && rows.isNotEmpty() && current != -2 && player.queueRequest == null
    fun row(index: Int) = rows.firstOrNull { it.optInt("index", -1) == index }

    fun reset(page: Int = -1) { rows = emptyList(); summary = null; empty = false; fresh = false; stuck = false; stamp = ""; requested = page }
    fun turn(to: Int) { if (to in 0..last || to >= 0 && rows.isEmpty()) { requested = to; fresh = false } }

    /** Asks for a page. True only when the lines on hand are the very ones the site shows now. */
    private suspend fun ask(id: String, page: Int) = withTimeoutOrNull(2_000) {
        try {
            session.control("player", "transport", JSONObject().put("action", "refreshQueue").put("id", id).put("page", page).put("held", stamp), Arguments) { it == "true" }
        } catch (_: ClientFailure) { false }
    } == true

    suspend fun follow(id: String) = coroutineScope {
        player.command("tab", tab = "Up next")
        launch {
            var misses = 0
            var good = SystemClock.elapsedRealtime()
            while (isActive) {
                val asked = requested
                val held = stamp
                var sure = ask(id, asked)
                // Newer lines were sent just now. Nothing can be pressed until they are here.
                if (!sure && withTimeoutOrNull(1_000) { snapshotFlow { stamp }.first { it != held && it.isNotEmpty() } } != null)
                    sure = asked == requested && ask(id, asked)
                if (asked != requested) continue
                fresh = sure
                if (fresh && (revision.isNotEmpty() || empty)) {
                    misses = 0
                    good = SystemClock.elapsedRealtime()
                    player.checkQueue(revision, current)
                    delay(1_500)
                    continue
                }
                if (++misses > 7 || SystemClock.elapsedRealtime() - good > 20_000) { fresh = false; stuck = true; break }
                // Half a second, then ever longer. About a quarter of a minute in all.
                delay(minOf(500L shl misses / 2, 4_000L))
            }
        }
        try {
            val query = Query("player", "queue", emptyMap(), "account", emptyList(), "private")
            session.observeObjects(query, Bounds(0, 25)).use { feed ->
                feed.states.collect { state ->
                    if (state is FeedState.Rows && state.cached) return@collect
                    val all = (state as? FeedState.Rows)?.items.orEmpty().map { it.value }
                    val found = all.filter { it.optString("id") == id && it.optInt("requested", -2) == requested }
                    // Between two pages of this song the old lines stay to look at, without working buttons. An empty queue is empty at once.
                    if (found.isNotEmpty() || all.none { it.optString("id") == id }) {
                        if (found.isEmpty()) fresh = false
                        stamp = found.firstOrNull()?.optString("stamp").orEmpty()
                        summary = found.firstOrNull()?.optJSONObject("summary")
                        empty = found.singleOrNull()?.optBoolean("empty") == true
                        rows = if (empty) emptyList() else found
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { rows = emptyList(); summary = null; fresh = false; stamp = "" }
    }
}
