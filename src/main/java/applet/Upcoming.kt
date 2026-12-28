package applet

import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.*
import kotlinx.coroutines.*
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

    val revision get() = rows.firstOrNull()?.optString("revision").orEmpty()
    val current get() = rows.firstOrNull()?.optInt("current", -1) ?: -1
    val page get() = rows.firstOrNull()?.optInt("page") ?: 0
    val last get() = rows.firstOrNull()?.optInt("last") ?: 0
    val ready get() = fresh && rows.isNotEmpty() && current != -2 && player.queueRequest == null
    fun row(index: Int) = rows.firstOrNull { it.optInt("index", -1) == index }

    fun reset() { rows = emptyList(); summary = null; empty = false; fresh = false; requested = -1 }
    fun turn(to: Int) { if (to in 0..last) { requested = to; fresh = false } }

    suspend fun follow(id: String) = coroutineScope {
        reset()
        requested = player.queuePlan?.page ?: -1
        player.command("tab", tab = "Up next")
        launch {
            while (isActive) {
                val asked = requested
                val accepted = try {
                    session.control("player", "transport", JSONObject().put("action", "refreshQueue").put("id", id).put("page", asked), Arguments) { it == "true" }
                } catch (_: ClientFailure) { false }
                if (asked == requested) fresh = accepted
                if (fresh && (revision.isNotEmpty() || empty)) player.checkQueue(revision, current)
                delay(if (fresh) 1_500 else 500)
            }
        }
        try {
            val query = Query("player", "queue", emptyMap(), "account", emptyList(), "private")
            session.observeObjects(query, Bounds(0, 25)).use { feed ->
                feed.states.collect { state ->
                    val found = if (state is FeedState.Rows && !state.cached)
                        state.items.map { it.value }.filter { it.optString("id") == id && it.optInt("requested", -2) == requested }
                    else emptyList()
                    // Between two pages the old lines stay until the new ones arrive.
                    if (found.isNotEmpty() || state !is FeedState.Rows) {
                        summary = found.firstOrNull()?.optJSONObject("summary")
                        empty = found.singleOrNull()?.optBoolean("empty") == true
                        rows = if (empty) emptyList() else found
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { rows = emptyList(); summary = null; fresh = false }
    }
}
