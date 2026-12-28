package applet

import android.net.Uri
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

@Immutable data class Link(val title: String, val path: String)
@Immutable data class SiteFilter(val title: String, val token: String, val selected: Boolean)
/** A control the site shows in a page header, such as Subscribe. Pressing it needs the matching token. */
@Immutable data class HeaderButton(val title: String, val token: String, val on: Boolean, val busy: Boolean = false)

/** One row, cover or header the site published. */
@Immutable data class Entry(
    val id: String, val title: String, val subtitle: String = "", val image: String = "", val section: String = "",
    val path: String = "", val number: String = "", val description: String = "",
    val credits: List<Link> = emptyList(), val actions: List<Link> = emptyList(), val menu: String = "",
    val state: String = "", val date: String = "", val left: Int = 0, val progress: Int = 0, val resume: String = "",
    val episode: Boolean = false, val kind: String = "", val buttons: List<HeaderButton> = emptyList(),
    val route: String = "", val document: String = "", val wide: Boolean = false, val explicit: Boolean = false,
    val more: String = "",
) {
    /** In the opened playlist itself, not among the songs the site suggests below it. */
    val member get() = section == "In this playlist"
    val watch get() = path.startsWith("/watch?") || path.startsWith("/podcast/")
    val playable get() = path.takeIf { it.startsWith("/watch?") } ?: actions.firstOrNull { it.path.startsWith("/watch?") }?.path
    val person get() = path.startsWith("/channel/") || path.startsWith("/@")
    val mood get() = path.startsWith("mood:")
    val video get() = Uri.parse(path).takeIf { it.isHierarchical }?.getQueryParameter("v").orEmpty()
}

private fun <T> JSONArray?.each(read: (JSONObject) -> T): List<T> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }.map(read)

private fun links(array: JSONArray?) = array.each { Link(it.optString("title"), it.optString("path")) }

internal fun entry(id: String, row: JSONObject): Entry {
    val episode = row.optJSONObject("episode")
    // The site shows this badge after the names. Here it stands in front of them.
    val subtitle = row.optString("subtitle")
    val explicit = subtitle == "Explicit" || subtitle.endsWith("· Explicit")
    // The site writes "9 min left" beside the length. Without both there is no honest share to draw.
    val left = episode?.optString("progress").orEmpty().takeIf { it.endsWith(" left", true) }?.let(::minutes) ?: 0
    val whole = if (left == 0) 0 else row.optString("subtitle").split('·', '•').firstNotNullOfOrNull { part -> minutes(part).takeIf { it > 0 && !part.trim().endsWith(" left", true) } } ?: 0
    return Entry(id, row.optString("title"), if (explicit) subtitle.removeSuffix("Explicit").trimEnd(' ', '·', '•') else subtitle, row.optString("image"), row.optString("section"),
        row.optString("path"), row.optString("number"), row.optString("description"), links(row.optJSONArray("credits")),
        links(row.optJSONArray("actions")), row.optString("menu"), episode?.optString("state").orEmpty(),
        episode?.optString("date").orEmpty(), left, if (whole >= left && whole > 0) ((whole - left) * 100 / whole).coerceIn(1, 99) else 0, episode?.optString("resume").orEmpty(),
        episode != null, row.optString("kind"),
        row.optJSONArray("buttons").each { HeaderButton(it.optString("title"), it.optString("token"), it.optBoolean("on")) },
        row.optString("route"), row.optString("documentKey"), row.optBoolean("wide"), explicit,
        row.optString("sectionPath"))
}

/** The rows of one page, already checked against the document and address that asked for them. */
@Immutable class Page(val entries: List<Entry> = emptyList(), val filters: List<SiteFilter> = emptyList(),
                      val scopes: List<Link> = emptyList(), val batch: Int = 0, val more: Boolean = false,
                      val continues: Boolean = false, val partial: Boolean = false, val newPlaylist: Link? = null, val choosers: List<HeaderButton> = emptyList()) {
    internal fun with(changed: Entry) = Page(entries.map { if (it.id == changed.id) changed else it }, filters, scopes, batch, more, continues, partial, newPlaylist, choosers)
    /** Only the site can load further rows for a guest. */
    internal fun first() = Page(entries, filters, scopes, batch, false, false, partial, null, emptyList())
    val header = entries.firstOrNull { it.id == "detail" }
    val empty = entries.firstOrNull { it.id == "empty" || it.id == "empty-songs" }
    val rows = entries.filter { it !== header && it.id != "empty" && it.id != "empty-songs" }
    val shelves: List<Shelf> = buildList {
        for (row in rows) {
            val last = lastOrNull()
            if (last != null && last.title == row.section) set(lastIndex, Shelf(last.title, last.entries + row))
            else add(Shelf(row.section, listOf(row)))
        }
    }
}

@Immutable class Shelf(val title: String, val entries: List<Entry>) {
    val more get() = entries.firstOrNull { it.more.isNotEmpty() }?.more.orEmpty()
    /** Songs read as a list. Everything else reads as covers. */
    val songs get() = entries.count { it.path.startsWith("/watch?") && !it.wide } * 2 > entries.size
}

/** The site hands over fifty rows at a time. Earlier batches stay on screen above the newest one. */
internal fun page(items: List<Item<JSONObject>>, partial: Boolean, earlier: List<Entry> = emptyList()): Page {
    val first = items.firstOrNull()?.value ?: return Page()
    val dialog = first.optJSONObject("playlistDialog")
    val fresh = items.map { entry(it.id, it.value) }
    val known = fresh.mapTo(HashSet()) { it.id }
    return Page(earlier.filter { it.id !in known } + fresh,
        first.optJSONArray("filters").each { SiteFilter(it.optString("title"), it.optString("token"), it.optBoolean("selected")) },
        links(first.optJSONArray("scopes")), first.optInt("batch"), first.optBoolean("more"), first.optBoolean("continuation"), partial,
        dialog?.let { Link(it.optString("label"), it.optString("token")) },
        first.optJSONArray("choosers").each { HeaderButton(it.optString("title"), it.optString("token"), false) })
}

/** A place in the applet. The hint is what the person tapped, so the next page can draw its title and cover at once. */
@Immutable data class Place(val path: String, val hint: Entry? = null, val serial: Long = 0)

internal fun samePage(wanted: String, arrived: String): Boolean {
    if (wanted == arrived) return true
    val from = Uri.parse(wanted)
    val to = Uri.parse(arrived)
    return from.encodedPath == to.encodedPath && from.queryParameterNames.all {
        from.getQueryParameters(it) == to.getQueryParameters(it)
    }
}

/** Follows the catalogue of the current document and drops anything another page published. */
internal class Browser(private val session: Session, val document: String, val path: String, private val guest: Boolean = false,
                       private val arrived: (String) -> Unit = {}) {
    // A mood has no address until the site opens it. Its page is the first one without mood buttons.
    private val opening = path.startsWith("#mood")
    private fun mine(items: List<Item<JSONObject>>): List<Item<JSONObject>> {
        val rows = items.filter { it.value.optString("documentKey") == document }
        if (!opening) return rows.filter { samePage(path, it.value.optString("route")) }
        return if (rows.any { it.value.optString("path").startsWith("mood:") }) emptyList() else rows
    }
    private var read by mutableStateOf<Page?>(null)
    // A header switch shows its new state at once and keeps it only if the site's own button follows.
    private var flip by mutableStateOf<HeaderButton?>(null)
    val page: Page? by derivedStateOf {
        val now = read
        val change = flip
        if (now?.header == null || change == null) now else now.with(now.header.copy(buttons = now.header.buttons.map { if (same(it, change)) it.copy(on = change.on, busy = true) else it }))
    }
    private fun same(a: HeaderButton, b: HeaderButton) = kind(a.title) == kind(b.title)
    private fun kind(title: String) = title.lowercase().let { if ("library" in it) "library" else if ("subscri" in it) "subscribe" else it }

    /** Presses a switch in the page header. False when the site refused it or never showed the new state, null while another press waits. */
    suspend fun press(button: HeaderButton): Boolean? {
        if (flip != null) return null
        val header = read?.header ?: return false
        val route = header.route
        flip = button.copy(on = !button.on)
        return try {
            session.control("main", "pagePress", JSONObject().put("document", document).put("route", route).put("token", button.token)
                .put("title", button.title).put("on", button.on), Arguments) { it == "true" } && withTimeoutOrNull(6_000) {
                snapshotFlow { read?.header?.takeIf { it.route == route && it.title == header.title }?.buttons?.firstOrNull { same(it, button) }?.on }.first { it == !button.on }
            } != null
        } catch (_: ClientFailure) { false }
        finally { flip = null }
    }

    /** "slow" while the site takes long, "failed" when its feed ended, "region" or "changed" when the loaded page says so. */
    var trouble by mutableStateOf("")
        private set
    var turning by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set

    private val batches = HashMap<Int, List<Entry>>()

    suspend fun follow() = coroutineScope {
        fun wait() = launch { delay(12_000); if (read == null) trouble = "slow" }
        var slow = wait()
        // A page that is stored, empty or for another address says nothing about this one.
        fun clear() { if (read != null) { read = null; batches.clear(); slow.cancel(); slow = wait() } }
        val query = if (guest) Query("main", "guestCatalog", emptyMap(), "memory", emptyList(), "memory")
            else Query("main", "catalog", emptyMap(), "account", emptyList(), "private")
        try {
            session.observeObjects(query, Bounds(0, 100)).use { feed ->
                feed.states.collect { state ->
                    if (state is FeedState.Rows) {
                        val rows = if (state.cached) emptyList() else mine(state.items)
                        val reason = rows.singleOrNull()?.takeIf { it.id == "trouble" }?.value?.optString("title").orEmpty()
                        if (reason.isNotEmpty()) {
                            slow.cancel()
                            read = null
                            trouble = reason
                        } else if (rows.isNotEmpty()) {
                            slow.cancel()
                            trouble = ""
                            if (opening) arrived(rows.first().value.optString("route"))
                            val batch = rows.first().value.optInt("batch")
                            if (batch == 0) batches.clear()
                            val before = (0 until batch).flatMap { batches[it].orEmpty() }
                            batches[batch] = rows.map { entry(it.id, it.value) }
                            read = page(rows, !state.complete || state.total > rows.size, before).let { if (guest) it.first() else it }
                        } else clear()
                    } else if (state is FeedState.Failed || state is FeedState.Closed) {
                        slow.cancel()
                        read = null
                        batches.clear()
                        trouble = "failed"
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { slow.cancel(); read = null; trouble = "failed" }
    }

    /** Asks the site for its next or longer batch and waits until new rows are visible. */
    suspend fun turn(): Boolean {
        val now = page ?: return false
        if (turning) return false
        val direction = if (now.more) "next" else if (now.continues) "more" else return false
        turning = true
        return try {
            val last = now.entries.lastOrNull()?.id
            val args = JSONObject().put("document", document).put("route", now.entries.last().route)
                .put("batch", now.batch).put("direction", direction)
            val moved = session.control("main", "pageCatalog", args, Arguments) { it == "true" } && withTimeoutOrNull(4500) {
                snapshotFlow { page?.entries?.lastOrNull()?.id }.first { it != null && it != last }
            } != null
            ended = !moved
            moved
        } catch (_: ClientFailure) { ended = true; false }
        finally { turning = false }
    }
}
