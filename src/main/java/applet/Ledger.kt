package applet

import android.content.SharedPreferences
import androidx.compose.runtime.*

/**
 * Changes that were sent and have no result yet. Each belongs to one account and one exact effect, whoever sent it: the player, a menu,
 * the settings or a playlist. It is written down before the change is sent and outlives the screen and the app.
 *
 * An attempt ends by a result tied to it, by the site showing what it asked for, or by the person who has looked at it on the site.
 * Only account digests, IDs and the kind of change are stored.
 */
@Stable internal class Ledger(private val saved: SharedPreferences, private val handle: () -> String) {
    private class Attempt(val handle: String, val wanted: String)
    private val open = mutableStateMapOf<String, Attempt>()
    private fun key(owner: String, what: String) = "$owner|$what"

    init {
        saved.all.filterKeys { it.startsWith(PREFIX) }.forEach { (name, lines) ->
            (lines as? Set<*>).orEmpty().filterIsInstance<String>().forEach { line ->
                val parts = line.split('|', limit = 3)
                if (parts.size == 3) open[key(parts[0], parts[2])] = Attempt(name.removePrefix(PREFIX), parts[1])
            }
        }
    }

    fun has(owner: String?, what: String) = owner != null && key(owner, what) in open
    /** The state the open attempt asked for, or null when there is none. */
    fun wanted(owner: String?, what: String) = if (owner == null) null else open[key(owner, what)]?.wanted

    /** False when it could not be written down. Then nothing may be sent. */
    fun add(owner: String?, what: String, wanted: String = ""): Boolean {
        if (owner == null || has(owner, what)) return false
        val slot = handle()
        open[key(owner, what)] = Attempt(slot, wanted)
        if (store(slot)) return true
        open.remove(key(owner, what))
        store(slot)
        return false
    }
    fun clear(owner: String?, what: String) { if (owner != null) open.remove(key(owner, what))?.let { store(it.handle) } }
    /** Takes away everything about a removed account. Its stored lines go in the same step as the rest of it. */
    fun forget(handle: String) { open.filterValues { it.handle == handle }.keys.toList().forEach(open::remove) }

    private fun store(handle: String): Boolean {
        val lines = open.filterValues { it.handle == handle }.map { (key, attempt) -> key.substringBefore('|') + "|" + attempt.wanted + "|" + key.substringAfter('|') }.toSet()
        val edit = saved.edit()
        return (if (lines.isEmpty()) edit.remove(PREFIX + handle) else edit.putStringSet(PREFIX + handle, lines)).commit()
    }

    companion object { const val PREFIX = "attempts." }
}

/** A look at one uncertain change on the site. [seen] only once the site was really on screen at [path]. */
@Immutable internal data class Review(val owner: String, val what: String, val path: String, val seen: Boolean = false)

/** The ID in an address: a song, or else a playlist, album or artist. */
internal fun idOf(path: String): String {
    val at = android.net.Uri.parse(path)
    return at.getQueryParameter("v") ?: at.getQueryParameter("list") ?: at.lastPathSegment.orEmpty()
}
