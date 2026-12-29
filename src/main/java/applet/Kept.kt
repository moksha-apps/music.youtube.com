package applet

import androidx.compose.runtime.*

/** A song and its position, to come back to. It never starts by itself. */
@Immutable internal data class Spot(val owner: String, val id: String, val path: String, val second: Long = 0, val length: Long = 0,
                                    val title: String = "", val artist: String = "", val image: String = "") {
    companion object {
        /** Reads the five texts that an earlier build kept in Android's saved state. */
        fun of(saved: Array<String>?): Spot? {
            if (saved?.size != 5 || saved[0].isEmpty() || !Regex("[A-Za-z0-9_-]{11}").matches(saved[1]) || !saved[2].startsWith("/watch?")) return null
            return Spot(saved[0], saved[1], saved[2], saved[3].toLongOrNull()?.coerceAtLeast(0) ?: 0, saved[4].toLongOrNull()?.coerceAtLeast(0) ?: 0)
        }
    }
}

/** Things that outlive a screen, but not the app's process. Each belongs to one account and is only shown to that account. */
internal object Kept {
    /** The last position that was really heard, by browser profile and account. */
    val spots = mutableStateMapOf<String, Spot>()
    /** Browser profiles made while this process runs, and the ones that may have been used. No failed write changes this. */
    val made = mutableSetOf<String>()
    val used = mutableSetOf<String>()
    /** Whether the removal just now erased everything, to say once the screen is back. Null when there was none. */
    var erased: Boolean? = null
    /** The account chosen while damaged records keep every choice from being stored, with the sign-in that led to it. */
    var aside: Pair<String, SignIn?>? = null
    /** The search phrase as it was before the phone listened. */
    var phrase = ""
    fun forget(handle: String) {
        phrase = ""
        spots.keys.filter { it.startsWith("$handle.") }.forEach(spots::remove)
    }
}

/**
 * Where each account last was in its music. Another song takes the place only once it plays, and Stop takes it away.
 * The phone's storage gets the song's ID, its address and the position, never a title or a picture.
 */
internal class Resume(private val saved: android.content.SharedPreferences) {
    private var written = 0L to ""

    init {
        saved.all.forEach { (name, value) ->
            val key = name.removePrefix(PREFIX)
            if (key != name && key !in Kept.spots) read(key.substringAfter('.'), value)?.let { Kept.spots[key] = it }
        }
    }

    fun of(handle: String, owner: String?): Spot? = if (owner == null) null else Kept.spots["$handle.$owner"]

    private fun read(owner: String, value: Any?): Spot? {
        val parts = (value as? String).orEmpty().split('|', limit = 4)
        if (parts.size != 4 || !Regex("[A-Za-z0-9_-]{11}").matches(parts[0]) || !parts[3].startsWith("/watch?")) return null
        return Spot(owner, parts[0], parts[3], parts[1].toLongOrNull()?.coerceAtLeast(0) ?: 0, parts[2].toLongOrNull()?.coerceAtLeast(0) ?: 0)
    }

    /** [now] writes at once. Otherwise a running song is written every ten seconds. */
    fun keep(handle: String, spot: Spot, now: Boolean) {
        Kept.spots["$handle.${spot.owner}"] = spot
        val name = "$PREFIX$handle.${spot.owner}"
        if (!now && written.second == name + spot.id && kotlin.math.abs(spot.second - written.first) < 10) return
        written = spot.second to name + spot.id
        saved.edit().putString(name, "${spot.id}|${spot.second}|${spot.length}|${spot.path}").apply()
    }

    fun retire(handle: String, owner: String?) {
        if (owner == null) return
        Kept.spots.remove("$handle.$owner")
        saved.edit().remove("$PREFIX$handle.$owner").apply()
    }

    companion object { const val PREFIX = "resume." }
}
