package applet

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * One change that was sent and never got an answer. [line] is its whole stored text, so it can't be taken for a later one.
 * [shelved] means that the person put it aside. That says nothing about how it ended, so it stays in the list as not confirmed.
 */
@Immutable internal class Attempt(val handle: String, val line: String, val shelved: Boolean = false) {
    private val parts = line.split('|', limit = 3)
    val owner get() = parts[0]
    private val what = parts.getOrElse(2) { "" }.split(' ')
    private val item get() = what.getOrElse(1) { "" }
    private val list get() = what.getOrElse(2) { "" }
    private val on get() = when (parts.getOrElse(1) { "" }) { "on" -> true; "off" -> false; else -> null }
    private fun either(yes: String, no: String, unknown: String) = when (on) { true -> yes; false -> no; null -> unknown }

    /** What was sent and which way it went. Where no direction was stored, it says so. */
    val title get() = when (what[0]) {
        "rate" -> when (parts[1]) { "liked" -> "Like a song"; "disliked" -> "Dislike a song"; "none" -> "Take back a rating"; else -> "Rate a song, direction not stored" }
        "add" -> if (item == "queue") "Save the queue to a playlist" else "Add to a playlist"
        "remove" -> "Remove from a playlist"
        "library" -> either("Save to the library", "Remove from the library", "Library change, direction not stored")
        "subscribe" -> either("Subscribe", "Unsubscribe", "Subscription change, direction not stored")
        "later" -> either("Save to Episodes for later", "Remove from Episodes for later", "Episodes for later, direction not stored")
        "pin" -> either("Pin to Listen again", "Unpin from Listen again", "Pin or unpin, direction not stored")
        "played" -> either("Mark as played", "Mark as unplayed", "Played mark, direction not stored")
        "history" -> "Remove from history"
        "hide" -> "Hide a suggestion"
        "create" -> "Make a playlist"
        "edit" -> "Edit a playlist’s details"
        "delete" -> "Delete a playlist"
        "setting" -> either("Turn a setting on", "Turn a setting off", "Setting, direction not stored")
        else -> "Change from a menu"
    }
    /** What it was about. The IDs tell two changes of one kind apart, because titles are never stored. */
    val detail get() = when {
        what[0] == "setting" -> "The setting’s name wasn’t stored. Its code is $item."
        else -> listOf(name(item), name(list).let { if (it.isEmpty()) "" else if (what[0] == "remove") "from $it" else "to $it" }).filter { it.isNotEmpty() }.joinToString(" ")
            .ifEmpty { "Which item it was wasn’t stored." }
    }
    /** Where the result shows. Empty when what was stored doesn't lead to one page. */
    val path get() = if (what[0] == "create") "/library/playlists" else address(list).ifEmpty { address(item) }

    private fun name(id: String) = when {
        id.isEmpty() -> ""
        id == "queue" -> "The queue"
        address(id).startsWith("/watch") -> "Song ID $id"
        address(id).startsWith("/playlist") -> "playlist ID $id"
        else -> "ID $id"
    }

    private fun address(id: String) = when {
        !Regex("[A-Za-z0-9_-]+").matches(id) || id == "queue" -> ""
        Regex("[A-Za-z0-9_-]{11}").matches(id) -> "/watch?v=$id"
        id.startsWith("UC") -> "/channel/$id"
        id.startsWith("MPRE") -> "/browse/$id"
        Regex("(PL|OLAK5uy_|RD|LM|SE|VL).*").matches(id) -> "/playlist?list=" + id.removePrefix("VL")
        else -> ""
    }
}

/**
 * Changes that were sent and have no result yet, each under one browser profile and account. They outlive the screen and the app.
 *
 * The person can put one aside. It then stays as not confirmed: no answer here is proof, and none lets anything be sent again.
 * Only account digests, IDs, the kind of change and its direction are stored.
 */
@Stable internal class Ledger(saved: SharedPreferences, private val change: suspend (then: () -> Unit, next: () -> Map<String, Any?>?) -> Boolean) {
    private val open = mutableStateListOf<Attempt>()

    init {
        for (prefix in listOf(PREFIX, SHELVED)) saved.all.filterKeys { it.startsWith(prefix) }.toSortedMap().forEach { (name, lines) ->
            (lines as? Set<*>).orEmpty().filterIsInstance<String>().sorted().forEach { line ->
                if (line.count { it == '|' } >= 2) open += Attempt(name.removePrefix(prefix), line, prefix == SHELVED)
            }
        }
    }

    /** Those of this very account in this very browser profile, the ones put aside last. */
    fun of(handle: String, owner: String?) = open.filter { it.handle == handle && it.owner == owner }.sortedBy { it.shelved }
    /** Puts exactly this attempt aside, in one step. False when that could not be stored, and then nothing changes. */
    suspend fun shelve(attempt: Attempt): Boolean {
        fun lines(shelved: Boolean) = open.filter { it.handle == attempt.handle && it.shelved == shelved }.map { it.line }.toSet()
        if (attempt.shelved || attempt !in open) return true
        return change({
            if (attempt.line !in lines(true)) open += Attempt(attempt.handle, attempt.line, true)
            open.remove(attempt)
        }) {
            if (attempt !in open) null
            else mapOf(PREFIX + attempt.handle to (lines(false) - attempt.line).ifEmpty { null }, SHELVED + attempt.handle to lines(true) + attempt.line)
        }
    }
    /** Takes away everything about a removed account. Its stored lines go in the same step as the rest of it. */
    fun forget(handle: String) { open.removeAll { it.handle == handle } }

    companion object {
        private const val PREFIX = "attempts."
        private const val SHELVED = "unconfirmed."
        /** The names under which one browser profile's attempts are stored. */
        fun names(handle: String) = listOf(PREFIX + handle, SHELVED + handle)
        fun holds(name: String) = name.startsWith(PREFIX) || name.startsWith(SHELVED)
    }
}

/** Every change of this account that has no answer. The person looks on the site, and can put one aside. */
@Composable internal fun AttemptsPage(attempts: List<Attempt>, back: () -> Unit, look: (Attempt) -> Unit, busy: Boolean = false, shelve: (Attempt) -> Unit) = Column(Modifier.fillMaxSize()) {
    PageBar("Changes to check", back)
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("top") {
            SheetNote(if (attempts.isEmpty()) "Nothing is waiting for a check."
                else "YouTube Music never confirmed these changes. Look at each one there before you make it again. Putting one aside doesn’t confirm it.")
        }
        items(attempts, { "${it.shelved}${it.handle}${it.line}" }) { attempt ->
            Column(Modifier.animateItem()) {
                SheetRow(attempt.title, detail = attempt.detail, value = if (attempt.shelved) "Not confirmed" else "Check", trailing = { Mark(Symbol.Site, muted, 18) }) { look(attempt) }
                if (!attempt.shelved) Row(Modifier.padding(horizontal = Gutter)) { TextLink("Put aside", Modifier.semantics { if (busy) disabled() }) { if (!busy) shelve(attempt) } }
                Divider()
            }
        }
    }
}
