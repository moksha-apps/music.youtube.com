package applet

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One change that was sent and never got an answer. [line] is its whole stored text, so it can't be taken for a later one. */
@Immutable internal class Attempt(val handle: String, val line: String) {
    private val parts = line.split('|', limit = 3)
    val owner get() = parts[0]
    private val what = parts.getOrElse(2) { "" }.split(' ')
    private val item get() = what.getOrElse(1) { "" }
    private val list get() = what.getOrElse(2) { "" }
    private val song get() = Regex("[A-Za-z0-9_-]{11}").matches(item)

    val title get() = when (what[0]) {
        "rate" -> "Rating of a song"
        "add" -> if (song) "Song added to a playlist" else "Queue saved to a playlist"
        "remove" -> "Song removed from a playlist"
        "library" -> "Library change"
        "subscribe" -> "Subscription change"
        "later" -> "Episodes for later"
        "create" -> "New playlist"
        "edit" -> "Playlist details"
        "delete" -> "Playlist deleted"
        "setting" -> "YouTube Music setting"
        else -> "Change from a menu"
    }
    /** The ID tells two changes of one kind apart. Titles are never stored. */
    val detail get() = if (item.isEmpty() || what[0] == "setting") "" else if (song) "Song ID $item" else "ID $item"
    /** Where the result shows. Empty for the site's front page. */
    val path get() = when {
        what[0] == "setting" || what[0] == "create" -> ""
        else -> address(list).ifEmpty { address(item) }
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
 * Changes that were sent and have no result yet, each under one account. They outlive the screen and the app.
 *
 * Only the person ends one, from the list in Settings. Nothing the site says later is taken for its answer.
 * Only account digests, IDs and the kind of change are stored.
 */
@Stable internal class Ledger(private val saved: SharedPreferences) {
    private val open = mutableStateListOf<Attempt>()

    init {
        saved.all.filterKeys { it.startsWith(PREFIX) }.toSortedMap().forEach { (name, lines) ->
            (lines as? Set<*>).orEmpty().filterIsInstance<String>().sorted().forEach { line ->
                if (line.count { it == '|' } >= 2) open += Attempt(name.removePrefix(PREFIX), line)
            }
        }
    }

    fun of(owner: String?) = open.filter { it.owner == owner }
    /** Ends exactly this attempt. False when that could not be stored, and then it stays. */
    fun settle(attempt: Attempt): Boolean {
        if (attempt !in open) return true
        val name = PREFIX + attempt.handle
        val before = open.filter { it.handle == attempt.handle }.map { it.line }.toSet()
        fun write(lines: Set<String>) = saved.edit().run { if (lines.isEmpty()) remove(name) else putStringSet(name, lines) }.commit()
        if (!write(before - attempt.line)) { write(before); return false }
        open.remove(attempt)
        return true
    }
    /** Takes away everything about a removed account. Its stored lines go in the same step as the rest of it. */
    fun forget(handle: String) { open.removeAll { it.handle == handle } }

    companion object { const val PREFIX = "attempts." }
}

/** Every change of this account that has no answer. The person looks on the site and says how each one ended. */
@Composable internal fun AttemptsPage(attempts: List<Attempt>, back: () -> Unit, look: (Attempt) -> Unit, settle: (Attempt) -> Unit) = Column(Modifier.fillMaxSize()) {
    PageBar("Changes to check", back)
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("top") {
            SheetNote(if (attempts.isEmpty()) "Nothing is waiting for a check."
                else "YouTube Music never confirmed these changes. Look at each one there, then say how it ended. Your answer only clears this list.")
        }
        items(attempts, { it.handle + it.line }) { attempt ->
            Column(Modifier.animateItem()) {
                SheetRow(attempt.title, detail = attempt.detail, value = "Check", trailing = { Mark(Symbol.Site, muted, 18) }) { look(attempt) }
                Row(Modifier.padding(horizontal = Gutter), Arrangement.spacedBy(20.dp)) {
                    TextLink("It happened") { settle(attempt) }
                    TextLink("It didn’t") { settle(attempt) }
                }
                Divider()
            }
        }
    }
}
