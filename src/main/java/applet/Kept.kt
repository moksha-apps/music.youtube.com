package applet

import androidx.compose.runtime.*

/** What somebody typed in a playlist form and has not saved. [start] is what the site had in it at that time. */
@Immutable internal data class Draft(val start: Choice, val name: String, val about: String, val audience: String)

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
    private val drafts = mutableStateMapOf<String, Draft>()
    fun draft(owner: String?, key: String) = owner?.let { drafts["$it|$key"] }
    fun keep(owner: String?, key: String, draft: Draft?) {
        if (owner == null) return
        if (draft == null) drafts.remove("$owner|$key") else drafts["$owner|$key"] = draft
    }
    /** The addresses of the playlists with unsaved changes, and "new" for one that was never made. */
    fun open(owner: String?) = drafts.keys.filter { owner != null && it.startsWith("$owner|") }.map { it.substringAfter('|') }
    /** The one song to come back to. Another song takes its place, and Stop takes it away. */
    var spot by mutableStateOf<Spot?>(null)
    /** The search phrase as it was before the phone listened. */
    var phrase = ""
    fun forget(owner: String?) {
        phrase = ""
        if (owner == null || spot?.owner == owner) spot = null
        if (owner == null) drafts.clear() else drafts.keys.removeAll { it.startsWith("$owner|") }
    }
}

/** The drafts of the account on screen. */
@Stable internal class Drafts(private val owner: String?) {
    operator fun get(key: String) = Kept.draft(owner, key)
    operator fun set(key: String, draft: Draft?) = Kept.keep(owner, key, draft)
}
internal val LocalDrafts = compositionLocalOf { Drafts(null) }
