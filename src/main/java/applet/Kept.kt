package applet

import androidx.compose.runtime.*

/** A song and its position, to come back to. It never starts by itself. */
@Immutable internal data class Spot(val owner: String, val id: String, val path: String, val second: Long = 0, val length: Long = 0,
                                    val title: String = "", val artist: String = "", val image: String = "") {
    /** What Android may keep when it ends the app: no title and no picture. */
    fun saved() = arrayOf(owner, id, path, "$second", "$length")
    companion object {
        fun of(saved: Array<String>?): Spot? = saved?.takeIf { it.size == 5 && it[0].isNotEmpty() && Regex("[A-Za-z0-9_-]{11}").matches(it[1]) && it[2].startsWith("/watch?") }
            ?.let { Spot(it[0], it[1], it[2], it[3].toLongOrNull()?.coerceAtLeast(0) ?: 0, it[4].toLongOrNull()?.coerceAtLeast(0) ?: 0) }
    }
}

/** Things that outlive a screen, but not the app's process. Each belongs to one account and is only shown to that account. */
internal object Kept {
    /** The one song to come back to. Another song takes its place, and Stop takes it away. */
    var spot by mutableStateOf<Spot?>(null)
    /** Browser profiles made while this process runs, and the ones that may have been used. No failed write changes this. */
    val made = mutableSetOf<String>()
    val used = mutableSetOf<String>()
    /** The search phrase as it was before the phone listened. */
    var phrase = ""
    fun forget(owner: String?) {
        phrase = ""
        if (owner == null || spot?.owner == owner) spot = null
    }
}
