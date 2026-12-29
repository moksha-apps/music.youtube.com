package applet

import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.*

/** Shares only the item itself. Queue context, search terms and tracking parameters stay out. */
internal fun shareAddress(target: String): String? {
    val uri = Uri.parse(target)
    if (!uri.isRelative || uri.authority != null) return null
    val path = uri.encodedPath ?: return null
    val clean = when {
        path == "/watch" -> {
            val id = uri.getQueryParameters("v").singleOrNull() ?: return null
            if (!id.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
            "/watch?v=$id"
        }
        path == "/playlist" -> {
            val id = uri.getQueryParameters("list").singleOrNull() ?: return null
            if (!id.matches(Regex("(?:PL|OLAK5uy_|RD)[A-Za-z0-9_-]{8,100}"))) return null
            "/playlist?list=$id"
        }
        path.matches(Regex("/(?:channel/UC[A-Za-z0-9_-]{22}|podcast/[A-Za-z0-9_-]{11})")) -> path
        else -> return null
    }
    return "https://music.youtube.com$clean"
}

/** What one account has typed and chosen while the applet is open. A change of owner starts a new one. */
internal class CatalogMemory {
    val artwork = Artwork()
    var voiceNotice by mutableStateOf("")
    var phrase by mutableStateOf("")
    var recent by mutableStateOf(emptyList<String>())
        private set
    /** Search the account's own library rather than all of YouTube Music. */
    var mine by mutableStateOf(false)
    var order by mutableStateOf("Site order")
        private set
    var grid by mutableStateOf(false)
        private set
    var collection by mutableStateOf("/library")
        private set
    private var preferences: SharedPreferences? = null
    private var libraryKey: String? = null
    /** False when the stored choices can't be read. They then stay exactly as they are, and new ones count until the app closes. */
    private var saves = false
    /** True once it is known what this account chose, if anything. Until then no choice is shown and none is written. */
    var restored by mutableStateOf(false)
        private set

    /** What the library pages showed since the app opened, by page. It is never written down, and a page seen again replaces what it said before. */
    private val shelves = mutableStateMapOf<String, List<Entry>>()
    val saved by derivedStateOf { shelves.values.flatten().distinctBy { it.path } }

    fun keep(route: String, rows: List<Entry>) {
        // Menus and header buttons belong to the document the row came from, and that one is gone by now.
        shelves[route] = rows.filter { it.path.startsWith("/") && !it.shufflesAll }.take(400).map { if (it.menu.isEmpty() && it.buttons.isEmpty()) it else it.copy(menu = "", buttons = emptyList()) }
    }

    fun remember(query: String) { recent = (listOf(query) + recent.filterNot { it.equals(query, true) }).take(12) }
    fun forget(query: String? = null) { recent = if (query == null) emptyList() else recent - query }

    /** Only these display choices are saved. Search terms and rows are never written down. */
    fun restoreLibrary(prefs: SharedPreferences, profile: String, scope: String) {
        val key = "library.$profile.$scope"
        if (key == libraryKey) return
        preferences = prefs
        libraryKey = key
        val saved = try { LibraryChoices(prefs.all[key], collections.keys) } catch (_: RuntimeException) { null }
        saves = saved?.readable == true
        collection = saved?.collection ?: "/library"
        order = saved?.order ?: "Site order"
        grid = saved?.grid == true
        restored = true
    }

    /**
     * Changes the one choice the person just made and leaves the others as they are. [live] is false when the page it was made on is no
     * longer the proven one in front. False when the choice only holds until the person leaves the app.
     */
    fun display(sort: String? = null, asGrid: Boolean? = null, route: String? = null, live: Boolean): Boolean {
        val key = libraryKey
        if (key == null || !restored || !live) return true
        if (route != null && route != "/library" && route !in collections) return true
        if ((route ?: collection) == collection && (sort ?: order) == order && (asGrid ?: grid) == grid) return true
        route?.let { collection = it }
        sort?.let { order = it }
        asGrid?.let { grid = it }
        if (saves) preferences?.edit()?.putString(key, "$collection|$order|" + if (grid) "grid" else "list")?.apply()
        return saves
    }
}
