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

internal enum class First { SIGN_IN, LISTEN }

/** The account a person chose on this very screen, with the sign-in that led to it. It lasts while the screen is built again for that
 * choice, or turned, and ends with the screen. A new launch never finds it. */
internal class Visit : androidx.lifecycle.ViewModel() { var choice: Pair<String, SignIn?>? = null }

/** Things that outlive a screen, but not the app's process. Each belongs to one account and is only shown to that account. */
internal object Kept {
    /** The last position that was really heard, by browser profile and account. */
    val spots = mutableStateMapOf<String, Spot>()
    /** Browser profiles made while this process runs, and the ones that may have been used. No failed write changes this. */
    val made = mutableSetOf<String>()
    val used = mutableSetOf<String>()
    /** Whether the removal just now erased everything, to say once the screen is back. Null when there was none. */
    var erased: Boolean? = null
    /** What the person pressed on the first page of a new app, before there was a browser for it. */
    var first: First? = null
    /** True while a failed write leaves it open what the phone's storage holds. No change of the accounts is stored before that is known. */
    var unsettled = false
    /** The search phrase as it was before the phone listened. */
    var phrase = ""
    fun forget(handle: String) {
        phrase = ""
        spots.keys.filter { it.startsWith("$handle.") }.forEach(spots::remove)
    }
}

/**
 * Where each account last was in its music. Another song takes the place only once it plays, and Stop takes it away.
 * The phone's storage gets the song's ID, its address, the position and what names it: title, artist and the address of its cover.
 * All of it is one text, so removing the account or pressing Stop takes it away as a whole.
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
        // An earlier build wrote the first four parts only.
        val parts = (value as? String).orEmpty().split('|')
        if (parts.size != 4 && parts.size != 7 || !Regex("[A-Za-z0-9_-]{11}").matches(parts[0]) || !parts[3].startsWith("/watch?")) return null
        return Spot(owner, parts[0], parts[3], parts[1].toLongOrNull()?.coerceAtLeast(0) ?: 0, parts[2].toLongOrNull()?.coerceAtLeast(0) ?: 0,
            words(parts, 4), words(parts, 5), words(parts, 6))
    }

    private fun words(parts: List<String>, at: Int) = android.net.Uri.decode(parts.getOrNull(at).orEmpty()).orEmpty()

    /** [now] writes at once. Otherwise a running song is written every ten seconds. */
    fun keep(handle: String, spot: Spot, now: Boolean) {
        Kept.spots["$handle.${spot.owner}"] = spot
        val name = "$PREFIX$handle.${spot.owner}"
        val about = listOf(spot.title, spot.artist, spot.image).joinToString("|") { android.net.Uri.encode(it) }
        if (!now && written.second == name + spot.id + about && kotlin.math.abs(spot.second - written.first) < 10) return
        written = spot.second to name + spot.id + about
        saved.edit().putString(name, "${spot.id}|${spot.second}|${spot.length}|${spot.path.replace("|", "%7C")}|$about").apply()
    }

    fun retire(handle: String, owner: String?) {
        if (owner == null) return
        Kept.spots.remove("$handle.$owner")
        saved.edit().remove("$PREFIX$handle.$owner").apply()
    }

    companion object { const val PREFIX = "resume." }
}
