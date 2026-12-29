package applet

import android.net.Uri
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

@Immutable data class Link(val title: String, val path: String)
/** [known] is false when the site doesn't say whether it is on. That is not the same as off. */
@Immutable data class SiteFilter(val title: String, val token: String, val selected: Boolean, val known: Boolean = true)
/** A control the site shows in a page header, such as Subscribe. Pressing it needs the matching token. */
@Immutable data class HeaderButton(val title: String, val token: String, val on: Boolean,
                                   /** False for a control the site does not show to be a drop-down. It is left to the person, on the site. */
                                   val opens: Boolean = true)

/** One row, cover or header the site published. */
@Immutable data class Entry(
    val id: String, val title: String, val subtitle: String = "", val image: String = "", val section: String = "",
    val path: String = "", val number: String = "", val description: String = "",
    val credits: List<Link> = emptyList(), val actions: List<Link> = emptyList(), val menu: String = "",
    val state: String = "", val date: String = "", val left: Int = 0, val progress: Int = 0, val resume: String = "",
    val episode: Boolean = false, val kind: String = "", val buttons: List<HeaderButton> = emptyList(),
    val route: String = "", val document: String = "", val wide: Boolean = false, val explicit: Boolean = false,
    val more: String = "",
    /** A song that names the opened album as its own. */
    val track: Boolean = false,
) {
    /** In the opened playlist itself, not among the songs the site suggests below it. */
    val member get() = section == "In this playlist"
    val watch get() = path.startsWith("/watch?") || path.startsWith("/podcast/")
    /** What a tap plays. The first line of a shelf also carries the buttons of that shelf, and those never stand in for the line. */
    val playable get() = path.takeIf { it.startsWith("/watch?") } ?: starts.takeIf { id == "detail" }
    /** What the site's own Play button plays. A radio, a mix or a shuffle never stands in for it. */
    val starts get() = actions.firstOrNull { (it.title.equals("Play", true) || it.title.equals("Play all", true)) && it.path.startsWith("/watch?") }?.path
    /** An artist in the library has a page of its own, with the songs that were saved. */
    val person get() = path.startsWith("/channel/") || path.startsWith("/@") || path.startsWith("/browse/MPLAUC")
    /** The name and cover of a page that is the same for everyone. The site may write anything about a person into the line below, so that
     * line stays behind, with every control. */
    fun public() = Entry(id, title, image = image, path = path, episode = episode, kind = kind)
    /** The line above the saved songs that plays them in a mixed order. */
    val shufflesAll get() = title == "Shuffle all" && path.startsWith("/watch?")
    val mood get() = path.startsWith("mood:")
    /** Rows ask for this whenever the song in the player changes, so the address is read only once. */
    val video by lazy(LazyThreadSafetyMode.PUBLICATION) { Uri.parse(path).takeIf { it.isHierarchical }?.sole("v").orEmpty() }
}

/** What [name] stands for in this address. An address that gives it twice gives nothing, because nobody can tell which one is meant. */
internal fun Uri.sole(name: String): String? = getQueryParameters(name).singleOrNull()

/** Whether an address names two songs or two lists. Such an address is never opened, played or handed on. */
internal fun unclear(path: String): Boolean {
    if (!path.startsWith("/")) return false
    val uri = Uri.parse(path)
    return uri.getQueryParameters("v").size > 1 || uri.getQueryParameters("list").size > 1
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
        links(row.optJSONArray("actions")), if (row.optBoolean("opens")) row.optString("menu") else "", episode?.optString("state").orEmpty(),
        episode?.optString("date").orEmpty(), left, if (whole >= left && whole > 0) ((whole - left) * 100 / whole).coerceIn(1, 99) else 0, episode?.optString("resume").orEmpty(),
        episode != null, row.optString("kind"),
        row.optJSONArray("buttons").each { HeaderButton(it.optString("title"), it.optString("token"), it.optBoolean("on")) },
        row.optString("route"), row.optString("documentKey"), row.optBoolean("wide"), explicit,
        row.optString("sectionPath"), row.optBoolean("track"))
}

/** The rows of one page, already checked against the document and address that asked for them. */
@Immutable class Page(val entries: List<Entry> = emptyList(), val filters: List<SiteFilter> = emptyList(),
                      val scopes: List<Link> = emptyList(), val batch: Int = 0, val more: Boolean = false,
                      val continues: Boolean = false, val partial: Boolean = false, val choosers: List<HeaderButton> = emptyList(),
                      /** The list of the album that this page proved to be. */ val album: String = "") {
    /** Only the site can load further rows for a guest. */
    internal fun first() = Page(entries, filters, scopes, batch, false, false, partial, emptyList(), album)
    val header = entries.firstOrNull { it.id == "detail" }
    val empty = entries.firstOrNull { it.id == "empty" || it.id == "empty-songs" || it.id == "notice" }
    /** What the site says instead of rows, when this applet has no words of its own for it. */
    val notice get() = empty?.takeIf { it.id == "notice" }
    val rows = entries.filter { it !== header && it !== empty }
    val shelves: List<Shelf> = buildList {
        var start = 0
        val seen = HashMap<String, Int>()
        for (end in 1..rows.size) if (end == rows.size || rows[end].section != rows[start].section) {
            val title = rows[start].section
            // A shelf that arrives above keeps its neighbours where they were, because no key counts places.
            val turn = (seen[title] ?: 0) + 1
            seen[title] = turn
            add(Shelf(title, rows.subList(start, end).toList(), key = "$title#$turn"))
            start = end
        }
    }

    /** True when drawing [other] would change nothing. The site often publishes the same page again. */
    internal fun same(other: Page) = batch == other.batch && more == other.more && continues == other.continues && partial == other.partial &&
        filters == other.filters && scopes == other.scopes && choosers == other.choosers && album == other.album && entries == other.entries

    /** True when this page starts with every row of [other], so it can take its place and nothing moves. */
    internal fun covers(other: Page) = entries.size >= other.entries.size && agrees(other)
    /** True when both show the same rows in the same order under the same filter, as far as the shorter one goes. */
    internal fun agrees(other: Page) = filters.states() == other.filters.states() &&
        (0 until minOf(entries.size, other.entries.size)).all { at -> entries[at].let { it.id == other.entries[at].id && it.title == other.entries[at].title && it.path == other.entries[at].path && it.section == other.entries[at].section } }
}

/** [by] says whose shelf it is, for the heading of the page behind "More". */
@Immutable class Shelf(val title: String, val entries: List<Entry>, val by: Entry? = null, val key: String = title) {
    val wide = entries.count { it.wide } * 2 > entries.size
    val more = entries.firstOrNull { it.more.isNotEmpty() }?.more.orEmpty()
    /** Songs read as a list. Everything else reads as covers. */
    val songs = entries.count { it.path.startsWith("/watch?") && !it.wide } * 2 > entries.size
    /** Episodes read as a list too, whatever the shelf is called. */
    val episodes = entries.count { it.episode } * 2 > entries.size

    /**
     * The first song, played from the list that holds this whole shelf. The site says which list that is: with a Play all of its own, with
     * the page behind the title, or by naming the same list in every line. Without that nothing here would play them all.
     */
    val all: String? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val first = entries.firstOrNull()?.path?.takeIf { songs && entries.size > 1 && !unclear(it) }
        val list = first?.let(::listIn)
        entries.firstNotNullOfOrNull { row -> row.actions.firstOrNull { it.title.equals("Play all", true) && !unclear(it.path) && listIn(it.path) != null } }?.path?.takeIf { songs }
            ?: first?.takeIf { list != null && (list == listIn(more) || entries.all { listIn(it.path) == list }) }
    }
}

/** The list an address plays or shows. */
private fun listIn(path: String): String? {
    if (path.startsWith("/browse/VL")) return path.removePrefix("/browse/VL").substringBefore('?').ifEmpty { null }
    if (!path.startsWith("/watch?") && !path.startsWith("/playlist?")) return null
    return Uri.parse(path).sole("list")?.ifEmpty { null }
}

/** Keeps the shelves named in [seen] in the order the person already saw. What came later stands below them, not above. */
internal fun settled(fresh: List<Entry>, seen: List<String>): List<Entry> {
    val now = runs(fresh)
    val place = seen.withIndex().associate { it.value to it.index }
    if (now.keys.none { it in place }) return fresh
    return now.entries.sortedBy { place[it.key] ?: Int.MAX_VALUE }.flatMap { it.value }
}

/** [seen] with the shelves of [fresh] that it doesn't name yet. One that is only missing for now keeps its place. */
private fun noted(fresh: List<Entry>, seen: List<String>) = seen + runs(fresh).keys.filter { it !in seen }

/** The shelves of a page by their title and how often it came before. The header comes first. */
private fun runs(rows: List<Entry>): Map<String, List<Entry>> {
    val found = LinkedHashMap<String, List<Entry>>()
    val seen = HashMap<String, Int>()
    var start = 0
    for (end in 1..rows.size) if (end == rows.size || rows[end].section != rows[start].section || rows[start].id == "detail") {
        val title = rows[start].section
        found[if (rows[start].id == "detail") "" else "$title#${(seen[title] ?: 0).also { seen[title] = it + 1 }}"] = rows.subList(start, end)
        start = end
    }
    return found
}

internal fun filters(items: List<Item<JSONObject>>) = items.firstOrNull()?.value?.optJSONArray("filters")
    .each { SiteFilter(it.optString("title"), it.optString("token"), it.optBoolean("selected"), it.optBoolean("known", true)) }

/** What a list of filters says, without the marks that only name their buttons. */
internal fun List<SiteFilter>.states() = map { Triple(it.title, it.selected, it.known) }

/** The site hands over fifty rows at a time. Earlier batches stay on screen above the newest one. */
internal fun page(items: List<Item<JSONObject>>, partial: Boolean, earlier: List<Entry> = emptyList(),
                  fresh: List<Entry> = items.map { entry(it.id, it.value) }, filters: List<SiteFilter> = filters(items)): Page {
    val first = items.firstOrNull()?.value ?: return Page()
    val known = fresh.mapTo(HashSet()) { it.id }
    return Page(earlier.filter { it.id !in known } + fresh,
        filters, links(first.optJSONArray("scopes")), first.optInt("batch"), first.optBoolean("more"), first.optBoolean("continuation"), partial,
        first.optJSONArray("choosers").each { HeaderButton(it.optString("title"), it.optString("token"), false, it.optBoolean("opens")) }, first.optString("album"))
}

/** A place in the applet. The hint is what the person tapped, so the next page can draw its title and cover at once. */
@Immutable data class Place(val path: String, val hint: Entry? = null, val serial: Long = 0)

/** The page every mood is chosen on. */
internal const val MOODS = "/moods_and_genres"

internal fun samePage(wanted: String, arrived: String): Boolean {
    if (wanted == arrived) return true
    val from = Uri.parse(wanted)
    val to = Uri.parse(arrived)
    if (from.encodedPath != to.encodedPath || unclear(arrived)) return false
    // Every mood shares one address and differs only in what follows it. So there an extra part means another page.
    if (wanted.startsWith(MOODS) && from.queryParameterNames != to.queryParameterNames) return false
    return from.queryParameterNames.all { from.getQueryParameters(it) == to.getQueryParameters(it) }
}

private val ALBUM = Regex("/browse/MPREb_[A-Za-z0-9_-]+")
private val LIST = Regex("OLAK5uy_[A-Za-z0-9_-]+")

/** Whether [path] is an album's own page, which answers with the address of a list. */
internal fun isAlbum(path: String) = ALBUM.matches(path.substringBefore('?'))

/**
 * Whether [route] is the site's own address for the page that was asked for as [wanted]. A playlist and a channel keep their ID in both, a
 * channel can also answer by its handle, and an album answers with the one list that its page named as [album]. Any other address is another
 * page: a part of the library, for example, never answers for another part.
 */
internal fun answers(wanted: String, route: String, album: String): Boolean {
    if (!route.startsWith("/") || unclear(route)) return false
    val from = wanted.substringBefore('?')
    val to = Uri.parse(route)
    val at = to.path.orEmpty().trimEnd('/')
    val list = if (at == "/playlist") to.getQueryParameters("list").singleOrNull().orEmpty() else ""
    val id = from.substringAfter("/browse/", "")
    return when {
        isAlbum(wanted) -> LIST.matches(album) && list == album
        id.startsWith("VL") -> list.isNotEmpty() && list == id.drop(2)
        id.startsWith("MPSP") -> list.isNotEmpty() && list == id.drop(4)
        id.startsWith("UC") -> at == "/channel/$id" || at.startsWith("/@")
        from.startsWith("/channel/UC") -> at.startsWith("/@") && from.count { it == '/' } == 2 && at.count { it == '/' } == 1
        else -> false
    }
}

/** Whether [path] opens an album, by its own address or by one of its list. */
internal fun opensAlbum(path: String) = isAlbum(path) || path.startsWith("/playlist?") && LIST.matches(Uri.parse(path).sole("list").orEmpty()) ||
    path.startsWith("/browse/VL") && LIST.matches(path.substringBefore('?').removePrefix("/browse/VL"))

/** How long an album may take from the tap to its first song. */
internal const val ALBUM_LIMIT = 12_000L

/** Whether this page of an album shows a song of it, or says that there is none. */
internal val Page.answered get() = empty != null || rows.any { it.track }

/** What a page publishes instead of its content. */
private val Said = setOf("trouble", "notice", "empty", "empty-songs")

/** Follows the catalogue of the current document and drops anything another page published. */
internal class Browser(private val session: Session, val document: String, val path: String, private val guest: Boolean = false,
                       /** The shelves in the order they were shown, for each part of the page. */ internal val orders: MutableMap<Int, List<String>> = HashMap(),
                       /** When an album asked for with this page has to show a song, on the clock that runs since the phone started. */ limit: Long = 0, private val arrived: (String) -> Unit = {}) {
    // A mood has no address until the site opens it. The first page of that mood without mood buttons settles it once,
    // and from then on only that very address counts. The site can also keep the address of the buttons. That one belongs to no mood.
    private val opening = path.startsWith("#mood")
    private var bound = if (opening) "" else path
    /** The list this album answered with. Every later batch has to name the same one. */
    private var list = ""
    private fun mine(items: List<Item<JSONObject>>): List<Item<JSONObject>> {
        val rows = items.filter { it.value.optString("documentKey") == document }
        // Every row of a page names the same address, so each address is compared once.
        val routes = HashMap<String, Boolean>()
        // The page names the address this document was opened with for as long as nothing in it was pressed.
        val asked = rows.firstOrNull()?.value?.optString("asked").orEmpty()
        val kept = asked.isNotEmpty() && bound.isNotEmpty() && samePage(bound, asked)
        val album = rows.firstOrNull()?.value?.optString("album").orEmpty().takeIf { list.isEmpty() || it == list }.orEmpty()
        // An album's page counts only while it says which list is the album, at its first address as well. What the page says without
        // rows, such as a notice, needs no more than the address.
        val bare = isAlbum(bound) && rows.all { it.id in Said }
        if (isAlbum(bound) && album.isEmpty() && !bare) return emptyList()
        if (bound.isNotEmpty()) return rows.filter { row ->
            routes.getOrPut(row.value.optString("route")) { row.value.optString("route").let { samePage(bound, it) || kept && (bare || answers(bound, it, album)) } }
        }.also { if (it.isNotEmpty() && album.isNotEmpty()) list = album }
        val route = rows.map { it.value.optString("route") }.distinct().singleOrNull().orEmpty()
        // The page says which mood was pressed in it, and only on a page of moods.
        val named = rows.firstOrNull()?.value?.optString("mood") == path.substringAfter(':')
        return if (!route.startsWith(MOODS) || !named || unclear(route) || rows.any { it.value.optString("path").startsWith("mood:") }) emptyList() else rows
    }
    var page by mutableStateOf<Page?>(null)
        private set

    /** "slow" while the site takes long, "failed" when its feed ended, "moved" when the site shows another page, "album" when nothing says that it is the album, and "region", "changed" or
     *  "quiet" when the loaded page says so. */
    var trouble by mutableStateOf("")
        private set
    var turning by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set

    private val batches = HashMap<Int, List<Entry>>()
    /** The filters of the page on screen. They hold for every later part of the same list. */
    private var drawn = emptyList<SiteFilter>()
    /** Whether a finger is on the page. */
    var held by mutableStateOf(false)
    /** Another request for the same page of the site starts its own time. */
    var due by mutableLongStateOf(limit)

    /** Reads for as long as it runs. It can start again under a new proof of the same document, and then goes on with the rows it has. */
    suspend fun follow() = coroutineScope {
        trouble = ""
        // Until this proof brought rows of its own, an empty answer says nothing about the ones that are here.
        var read = false
        fun wait() = launch { delay(12_000); if (page == null && trouble.isEmpty()) trouble = "slow" }
        var slow = wait()
        // An album without a song is no answer. Its limit belongs to the tap that asked for it. Neither more rows nor another address,
        // document or proof moves it.
        var late = false
        var heard = false
        fun answered() = page?.answered == true
        if (opensAlbum(bound)) launch { snapshotFlow { due }.collectLatest { due ->
            late = false
            delay(if (due == 0L) ALBUM_LIMIT else due - android.os.SystemClock.elapsedRealtime())
            late = true
            if (!answered()) { slow.cancel(); page = null; batches.clear(); if (trouble.isEmpty()) trouble = if (heard) "album" else "slow" }
        } }
        // A page that is stored, empty or for another address says nothing about this one.
        fun clear() { if (page != null && read) { page = null; batches.clear(); slow.cancel(); slow = wait() } }
        val query = if (guest) Query("main", "guestCatalog", emptyMap(), "memory", emptyList(), "memory")
            else Query("main", "catalog", emptyMap(), "account", emptyList(), "private")
        try {
            session.observeObjects(query, Bounds(0, 100)).use { feed ->
                feed.states.collect { state ->
                    if (state is FeedState.Rows) {
                        // Reading a page takes longer than one frame, so it never happens on the main thread.
                        val rows = if (state.cached) emptyList() else withContext(Dispatchers.Default) { mine(state.items) }
                        if (!state.cached && state.items.any { it.value.optString("documentKey") == document }) heard = true
                        // After the limit only the album itself takes the message away.
                        if (late && rows.isNotEmpty() && rows.none { it.id in Said || it.value.optBoolean("track") } &&
                            (rows.first().value.optInt("batch") == 0 || !answered())) {
                            slow.cancel(); page = null; batches.clear()
                            if (trouble.isEmpty()) trouble = "album"
                            return@collect
                        }
                        val reason = rows.singleOrNull()?.takeIf { it.id == "trouble" }?.value?.optString("title").orEmpty()
                        if (reason.isNotEmpty()) {
                            slow.cancel()
                            // Rows from before the trouble must not come back above the ones after it.
                            page = null
                            batches.clear()
                            trouble = reason
                        } else if (rows.isNotEmpty()) {
                            read = true
                            slow.cancel()
                            if (bound.isEmpty()) rows.first().value.optString("route").takeIf { it != MOODS }?.let { bound = it; arrived(it) }
                            val batch = rows.first().value.optInt("batch")
                            val told = filters(rows)
                            // Later rows of another filter follow nothing that is here. The site starts that list again from its first row.
                            if (batch > 0 && page != null && told.isNotEmpty() && told.filter { it.selected }.map { it.title } != drawn.filter { it.selected }.map { it.title }) return@collect
                            val filters = if (batch > 0 && told.isEmpty()) drawn else told
                            if (batch == 0) batches.clear()
                            val parts = (0 until batch).map { batches[it].orEmpty() }
                            val old = page
                            // The site fills its first page in pieces. Another filter makes it another page.
                            val other = filters.states() != drawn.states()
                            val filling = old == null || old.batch == batch && !other
                            if (old != null && other) orders.clear()
                            drawn = filters
                            // The order outlives this page, so coming back shows the shelves where they were left.
                            val seen = orders[batch].orEmpty()
                            val (fresh, next) = withContext(Dispatchers.Default) {
                                val before = parts.flatten()
                                val fresh = rows.map { entry(it.id, it.value) }.let { if (filling) settled(it, seen) else it }
                                val next = page(rows, !state.complete || state.total > rows.size, before, fresh, filters).let { if (guest) it.first() else it }
                                fresh to if (old != null && old.same(next)) old else next
                            }
                            val order = withContext(Dispatchers.Default) { noted(fresh, seen) }
                            // Nothing moves under a finger, however long it rests there and whatever has come. Nothing may wait between
                            // this look and the change itself.
                            if (old != null && next !== old) while (held) snapshotFlow { held }.first { !it }
                            // Reading took time, and the limit can have passed meanwhile.
                            if (late && !next.answered) { page = null; batches.clear(); if (trouble.isEmpty()) trouble = "album"; return@collect }
                            orders[batch] = order
                            batches[batch] = fresh
                            trouble = ""
                            page = next
                        } else {
                            clear()
                            // This document shows something, only not what was asked for. Waiting longer would not change that.
                            if ((read || page == null) && !state.cached && state.items.any { it.value.optString("documentKey") == document && (bound.isNotEmpty() || !it.value.optString("route").startsWith(MOODS)) }) { slow.cancel(); trouble = if (isAlbum(bound)) "album" else "moved" }
                        }
                    } else if (state is FeedState.Failed || state is FeedState.Closed) {
                        slow.cancel()
                        page = null
                        batches.clear()
                        trouble = "failed"
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { slow.cancel(); page = null; batches.clear(); trouble = "failed" }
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
            val moved = session.tell("main", "pageCatalog", args) && withTimeoutOrNull(4500) {
                snapshotFlow { page?.entries?.lastOrNull()?.id }.first { it != null && it != last }
            } != null
            ended = !moved
            moved
        } catch (_: ClientFailure) { ended = true; false }
        finally { turning = false }
    }
}
