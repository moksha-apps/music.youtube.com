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
internal fun Uri.sole(name: String): String? = all(name).singleOrNull()

/**
 * Everything [name] stands for in this address. The site writes a space as "+", and Android reads that as a plus here. A plus that is meant
 * is always "%2B".
 */
internal fun Uri.all(name: String): List<String> =
    (if (encodedQuery?.contains('+') == true) buildUpon().encodedQuery(encodedQuery?.replace("+", "%20")).build() else this).getQueryParameters(name)

/** The address of a search in one form, so that the site's own links and what is typed here name the same place. */
internal fun searchPath(phrase: String) = "/search?q=" + Uri.encode(phrase)
/** An address of the site as this app writes it. Only a search holds words. */
internal fun written(address: String): String {
    if (!address.startsWith("/search?")) return address
    val uri = Uri.parse(address)
    return "/search?" + uri.queryParameterNames.joinToString("&") { name -> uri.all(name).joinToString("&") { Uri.encode(name) + "=" + Uri.encode(it) } }
}

/** Whether an address names two songs or two lists. Such an address is never opened, played or handed on. */
internal fun unclear(path: String): Boolean {
    if (!path.startsWith("/")) return false
    val uri = Uri.parse(path)
    return uri.all("v").size > 1 || uri.all("list").size > 1 || uri.all("q").size > 1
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
                      /** The list of the album that this page proved to be. */ val album: String = "",
                      /** The site handed over these rows together with the marks of [filters], after the last press. */ val answers: Boolean = false,
                      /** All newest rows stand in the very list that carries the marks of [filters]. */ val tied: Boolean = false) {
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
        filters == other.filters && scopes == other.scopes && choosers == other.choosers && album == other.album && answers == other.answers && tied == other.tied && entries == other.entries

    /**
     * True when this page shows every row of [old] in the same order and under the same filter, and at most more between and below them.
     * A heading can arrive after its rows. A list without any filter in sight can't say that it is still the same one, and the filters of
     * a document may arrive after its rows as well. Another name on a drop-down, such as another country, means another list.
     * Once the rows under a filter were known to be its own, all that follow have to be as well.
     */
    internal fun extends(old: Page) = (if (old.filters.isEmpty()) filters.none { it.selected } || document == old.document else filters.isNotEmpty() && filters.marks() == old.filters.marks()) &&
        (tied || !old.sure) && (old.album.isEmpty() || album == old.album) && (choosers.isEmpty() || old.choosers.isEmpty() || choosers.map { it.title } == old.choosers.map { it.title }) &&
        old.rows.within(rows)
    private val document get() = entries.firstOrNull()?.document
    /** The rows of a filter that is on, and known to be the ones that belong to it. */
    private val sure get() = tied && filters.any { it.selected }
    /** True when a part with [marks] that isn't [tied] says nothing about these rows, because they are known to stand under the same ones. */
    internal fun outranks(marks: List<SiteFilter>, tied: Boolean) = sure && !tied && marks.marks() == filters.marks()
    /** True when the site says that these are the rows with the filter [title] turned [on], or off. */
    internal fun answers(title: String, on: Boolean) = answers && filters.filter { it.title == title }.singleOrNull()?.let { it.known && it.selected == on } == true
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

/** The filters that are on, or that don't say so. They tell one list from another. The tokens only name buttons. */
private fun List<SiteFilter>.marks() = filter { it.selected || !it.known }.map { it.title to it.known }

/** True when all these rows are in [other], in the same order. */
private fun List<Entry>.within(other: List<Entry>): Boolean {
    var at = 0
    for (row in other) if (at < size && this[at].let { it.id == row.id && it.title == row.title && it.path == row.path && (it.section == row.section || it.section.isEmpty()) }) at++
    return at == size
}

/** The site hands over fifty rows at a time. Earlier batches stay on screen above the newest one. */
internal fun page(items: List<Item<JSONObject>>, partial: Boolean, earlier: List<Entry> = emptyList(),
                  fresh: List<Entry> = items.map { entry(it.id, it.value) }, filters: List<SiteFilter> = filters(items)): Page {
    val first = items.firstOrNull()?.value ?: return Page()
    val known = fresh.mapTo(HashSet()) { it.id }
    return Page(earlier.filter { it.id !in known } + fresh,
        filters, links(first.optJSONArray("scopes")), first.optInt("batch"), first.optBoolean("more"), first.optBoolean("continuation"), partial,
        first.optJSONArray("choosers").each { HeaderButton(it.optString("title"), it.optString("token"), false, it.optBoolean("opens")) }, first.optString("album"),
        first.optBoolean("answers"), first.optBoolean("tied"))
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
    return from.queryParameterNames.all { from.all(it) == to.all(it) }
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
    val list = if (at == "/playlist") to.sole("list").orEmpty() else ""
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

/** How long the site may take to show the rows of a filter. */
private const val FILTER = 8_000L
/** How long the site may take for all the later rows that are needed at once, and for each part of them. */
private const val REST = 30_000L
private const val PART = 4_500L
/** How long a refresh waits for more than the first rows. */
private const val RENEW = 1_500L

/** Whether a finger is on a page. The next reader of the same page takes it over. */
@Stable internal class Finger { var on by mutableStateOf(false) }

/** What came of asking for later rows. */
internal enum class Rest { More, Changed, End, Late }

/**
 * Follows the catalogue of the current document and drops anything another page published. This is the only place that decides which
 * rows are shown. [page] is what a person sees, and it never changes by itself. What the site shows is only a candidate, [live]. It takes
 * the place of [page] when it extends it, or when it is the answer to the latest choice: a filter, later rows or a refresh. Anything
 * else leaves the rows and the position alone. A reader for a newer document starts with the page [from] the one before.
 */
internal class Browser(private val session: Session, val document: String, val path: String, private val guest: Boolean = false,
                       /** When an album asked for with this page has to show a song, on the clock that runs since the phone started. */ limit: Long = 0,
                       from: Browser? = null, /** The person asked for the page again. */ renew: Boolean = false, private val arrived: (String) -> Unit = {}) {
    /** The shelves in the order they were shown, for each part of the page. */
    private val orders: MutableMap<Int, List<String>> = if (from?.page == null || renew) HashMap() else HashMap(from.orders)
    private var renew = renew && from?.page != null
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
    var page: Page? by mutableStateOf(from?.page)
        private set
    /** What the site shows now. */
    var live by mutableStateOf<Page?>(null)
        private set
    /** True once [page] came from this very document. */
    var own by mutableStateOf(false)
        private set
    /** What a choice was settled with. It was read in time, and it alone is shown for it, however long a finger rests on the page. */
    private class Decision(val page: Page, val free: Boolean, val stands: () -> Boolean)
    private var decision: Decision? = null

    /** "slow" while the site takes long, "failed" when its feed ended, "moved" when the site shows another page, "album" when nothing says that it is the album, and "region", "changed" or
     *  "quiet" when the loaded page says so. */
    val trouble get() = if (page == null) fault else ""
    private var fault by mutableStateOf("")
    var turning by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set

    private val batches = HashMap<Int, List<Entry>>()
    /** The names of those rows, in the order of the site. */
    private val names = HashMap<Int, List<String>>()
    /** The site's list changed above its newest part, so that part doesn't follow the rows that are here. */
    private var gap by mutableStateOf(false)
    /** The last part that came was passed over, because its rows belong to more than one list. */
    private var foreign = false
    /** The last filters this document showed. */
    private var drawn = emptyList<SiteFilter>()
    private val hold: Finger = from?.hold ?: Finger()
    /** Whether a finger is on the page. */
    var held by hold::on
    /** Another request for the same page of the site starts its own time. */
    var due by mutableLongStateOf(limit)

    /** There are rows to protect. A header alone, a notice or an album without a song is no page yet. */
    private val solid get() = page?.let { it.rows.isNotEmpty() && (!opensAlbum(bound) || it.answered) } == true

    /** Nothing moves under a finger. Nothing may wait between that look and the change itself. */
    private fun settle() {
        if (held) return
        decision?.let {
            decision = null
            val now = page
            if (it.stands() && (it.free || now == null || it.page.extends(now))) show(it.page)
        }
        live?.let { next -> if (!solid || page?.let(next::extends) == true) show(next) }
    }
    private fun show(next: Page) { own = true; if (page?.same(next) != true) page = next }
    private fun lose(why: String) {
        live = null
        batches.clear()
        names.clear()
        fault = why
        // A page on screen stays. It is as good as before, and the site has nothing to put in its place.
        if (!solid) page = null
    }

    /** Reads for as long as it runs. It can start again under a new proof of the same document, and then goes on with the rows it has. [failed] hears that a refresh brought nothing. */
    suspend fun follow(failed: () -> Unit) = coroutineScope {
        fault = ""
        // Until this proof brought rows of its own, an empty answer says nothing about the ones that are here.
        var read = false
        fun wait() = launch { delay(12_000); if (live == null && fault.isEmpty()) fault = "slow" }
        var slow = wait()
        launch { snapshotFlow { held }.collect { settle() } }
        if (renew) launch { refresh(failed) }
        // An album without a song is no answer. Its limit belongs to the tap that asked for it. Neither more rows nor another address,
        // document or proof moves it.
        var late = false
        var heard = false
        fun over(why: String) { slow.cancel(); lose(fault.ifEmpty { why }) }
        if (opensAlbum(bound)) launch { snapshotFlow { due }.collectLatest { due ->
            late = false
            delay(if (due == 0L) ALBUM_LIMIT else due - android.os.SystemClock.elapsedRealtime())
            late = true
            if (live?.answered != true) over(if (heard) "album" else "slow")
        } }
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
                            (rows.first().value.optInt("batch") == 0 || live?.answered != true)) return@collect over("album")
                        val reason = rows.singleOrNull()?.takeIf { it.id == "trouble" }?.value?.optString("title").orEmpty()
                        if (reason.isNotEmpty()) {
                            slow.cancel()
                            lose(reason)
                        } else if (rows.isNotEmpty() && !renew && (decision?.page ?: page)?.outranks(filters(rows), rows.first().value.optBoolean("tied")) == true) {
                            // Something of another list stands between these rows. The next read may have them alone.
                            foreign = true
                        } else if (rows.isNotEmpty()) {
                            read = true
                            foreign = false
                            slow.cancel()
                            if (bound.isEmpty()) rows.first().value.optString("route").takeIf { it != MOODS }?.let { bound = it; arrived(it) }
                            val batch = rows.first().value.optInt("batch")
                            val filters = filters(rows)
                            // While the strip is out of sight nobody knows whose rows these are.
                            if (filters.isEmpty() && drawn.isNotEmpty()) return@collect
                            if (drawn.isNotEmpty() && filters.marks() != drawn.marks()) {
                                // Later rows count only under the filter of the first ones.
                                if (batch > 0) return@collect
                                orders.clear()
                            }
                            drawn = filters
                            val before = rows.first().value.optJSONArray("skipped")
                            gap = batch > 0 && (0 until batch).flatMap { names[it].orEmpty() } != List(before?.length() ?: 0) { before?.optString(it) }
                            if (gap) return@collect
                            if (batch == 0) { batches.clear(); names.clear() }
                            names[batch] = rows.map { it.id }.filter { it != "detail" && it != "episode" }
                            val parts = (0 until batch).map { batches[it].orEmpty() }
                            // The site fills its first page in pieces. The order outlives this page, so coming back shows the shelves where they were left.
                            val seen = orders[batch].orEmpty()
                            val old = live
                            val (fresh, next) = withContext(Dispatchers.Default) {
                                val fresh = settled(rows.map { entry(it.id, it.value) }, seen)
                                val next = page(rows, !state.complete || state.total > rows.size, parts.flatten(), fresh, filters).let { if (guest) it.first() else it }
                                fresh to if (old != null && old.same(next)) old else next
                            }
                            val order = withContext(Dispatchers.Default) { noted(fresh, seen) }
                            // Reading took time, and the limit can have passed meanwhile.
                            if (late && !next.answered) return@collect over("album")
                            orders[batch] = order
                            batches[batch] = fresh
                            fault = ""
                            live = next
                            settle()
                        } else {
                            // A page that is stored, empty or for another address says nothing about this one.
                            if (page != null && read && !solid) { lose(""); slow.cancel(); slow = wait() }
                            // This document shows something, only not what was asked for. Waiting longer would not change that.
                            if (live == null && !state.cached && state.items.any { it.value.optString("documentKey") == document && (bound.isNotEmpty() || !it.value.optString("route").startsWith(MOODS)) }) { slow.cancel(); fault = if (isAlbum(bound)) "album" else "moved" }
                        }
                    } else if (state is FeedState.Failed || state is FeedState.Closed) {
                        slow.cancel()
                        lose("failed")
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { slow.cancel(); lose("failed") }
    }

    /** The person asked for the page again, so what is there takes over in one step, once it is not just the first lines. */
    private suspend fun refresh(failed: () -> Unit) {
        val old = page ?: return
        fun lost() = live == null && fault in setOf("slow", "failed", "album", "moved")
        // An album with songs stays until the new one has a song of its own as well. The first lines alone are no album yet.
        fun ready() = live?.let { it.answered || !opensAlbum(bound) || !old.answered } == true || fault.isNotEmpty() && !lost()
        snapshotFlow { ready() || lost() }.first { it }
        withTimeoutOrNull(RENEW) { snapshotFlow { fault.isNotEmpty() || (live?.entries?.size ?: 0) >= minOf(old.entries.size, 20) }.first { it } }
        if (lost()) failed()
        snapshotFlow { !held && ready() }.first { it }
        // Another choice came after it.
        if (!renew) return
        renew = false
        val next = live
        if (next == null) page = null else { decision = Decision(next, true) { true }; settle() }
    }

    /** Another choice came. A refresh or an answer from before it no longer changes the rows. */
    fun stay() { renew = false; decision = null }

    /**
     * Waits until the site hands over the rows with the filter [title] turned [on], or off. Time alone never makes other rows the answer.
     * False when they don't come, and then the rows on screen stay.
     */
    suspend fun answer(title: String, on: Boolean, stands: () -> Boolean): Boolean {
        stay()
        val answer = withTimeoutOrNull(FILTER) { snapshotFlow { stands() to live?.takeIf { it.answers(title, on) } }.first { (here, found) -> !here || found != null }.second }
        if (answer == null || !stands()) return false
        ended = false
        decision = Decision(answer, true, stands)
        settle()
        return true
    }

    /** Reads on until there are rows below the ones on screen. The site may have to go through those first. */
    suspend fun rest(stands: () -> Boolean): Rest? {
        val old = page ?: return null
        if (turning) return null
        turning = true
        var changed = false
        try {
            // Only a part that was already passed over before this press counts as one that stays so.
            val again = foreign
            val more = withTimeoutOrNull(REST) {
                snapshotFlow { live != null || !stands() }.first { it }
                var found: Page? = null
                while (stands()) {
                    if (gap) { changed = true; break }
                    val now = live ?: break
                    if (now.extends(old)) { if (now.rows.size > old.rows.size) { found = now; break } }
                    else if (!old.extends(now)) { changed = true; break }
                    // The same rows again, or none, and it would never end.
                    if (!turn(now) || !gap && (live?.entries?.size ?: 0) <= now.entries.size) break
                }
                found
            }
            if (!stands()) return null
            ended = more == null
            if (more != null) { decision = Decision(more, false, stands); settle(); return Rest.More }
            return if (changed || again && foreign) Rest.Changed else if (live?.let { !it.more && !it.continues } == true) Rest.End else Rest.Late
        } finally { turning = false }
    }

    /** Asks the site for what follows [now], the next part or a longer one, and waits until it is there. */
    private suspend fun turn(now: Page): Boolean {
        val direction = if (foreign) "again" else if (now.more) "next" else if (now.continues) "more" else return false
        return try {
            val last = now.entries.lastOrNull() ?: return false
            val args = JSONObject().put("document", document).put("route", last.route).put("batch", now.batch).put("direction", direction)
            session.tell("main", "pageCatalog", args) && withTimeoutOrNull(PART) { snapshotFlow { gap to live?.entries?.lastOrNull()?.id }.first { (gap, id) -> gap || id != null && id != last.id } } != null
        } catch (_: ClientFailure) { false }
    }
}
