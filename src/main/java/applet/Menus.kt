package applet

import androidx.compose.animation.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One line of a menu. It either runs here or presses the site's own button. */
@Immutable internal class MenuLine(val rank: Int, val text: String, val icon: Symbol, val danger: Boolean = false,
                                   val choice: Choice? = null, val run: (() -> Unit)? = null, val waiting: Boolean = false, val detail: String = "")

private class Known(pattern: String, val rank: Int, val icon: Symbol, val text: String? = null, val danger: Boolean = false) {
    val pattern = Regex("^(?:$pattern)$", RegexOption.IGNORE_CASE)
}

// The site's own names, in the order the menu shows them.
private val known = listOf(
    Known("start (?:radio|mix)", 0, Symbol.Mix, "Start mix"),
    Known("shuffle(?: play)?", 1, Symbol.Shuffle, "Shuffle"),
    Known("edit playlist", 5, Symbol.Edit, "Edit playlist"),
    Known("(?:save|add) to (?:a )?playlist", 6, Symbol.Queue, "Save to playlist"),
    Known("(?:save|add) .*to library", 7, Symbol.Save, "Save to library"),
    Known("remove .*from library", 7, Symbol.Saved, "Remove from library"),
    Known("(?:save|add) .*(?:for later|later)", 7, Symbol.Save, "Save to Episodes for later"),
    Known("remove .*(?:for later|later)", 7, Symbol.Saved, "Remove from Episodes for later"),
    Known("mark as (?:un)?played", 8, Symbol.Check),
    Known("go to album", 9, Symbol.Album, "Go to album"),
    Known("go to artist", 10, Symbol.Person, "Go to artist"),
    Known("go to (?:podcast|show)", 10, Symbol.Podcast, "Go to podcast"),
    Known("view (?:song )?credits", 11, Symbol.Info, "View song credits"),
    Known("pin to .*", 12, Symbol.Pin, "Pin to Listen again"),
    Known("unpin from .*", 12, Symbol.Pin, "Unpin from Listen again"),
    Known("collaborate|.*collaborat.*", 13, Symbol.People, "Work on it together"),
    Known("(?:stats|statistics) for nerds", 15, Symbol.Stats, "Stats for nerds"),
    Known("not interested|hide.*|don.t recommend.*", 16, Symbol.Hide),
    Known("remove from (?:this )?(?:playlist|liked .*)", 30, Symbol.Minus, null, true),
    Known("remove from (?:history|watch history)", 30, Symbol.Trash, "Remove from history", true),
    Known("delete playlist", 31, Symbol.Trash, "Delete playlist", true),
    Known("report.*", 32, Symbol.Flag, "Report"),
)
// These run here, or have no working counterpart on this phone.
private val left = Regex("^(?:play next|add to queue|share|download.*|remove download|add to liked songs|remove from liked songs|sleep timer)$", RegexOption.IGNORE_CASE)

internal fun menuLines(rows: List<Choice>, mine: List<MenuLine>): List<MenuLine> {
    val site = rows.filter { it.kind == "choice" && !left.matches(it.title) }.map { row ->
        val match = known.firstOrNull { it.pattern.matches(row.title) }
        MenuLine(match?.rank ?: 14, match?.text ?: row.title, match?.icon ?: Symbol.Right, match?.danger == true, row)
    }
    val names = mine.mapTo(HashSet()) { it.text }
    return (mine + site.filter { it.text !in names }).sortedBy { it.rank }
}

private val expected = listOf(MenuLine(0, "Start mix", Symbol.Mix, waiting = true), MenuLine(6, "Save to playlist", Symbol.Queue, waiting = true),
    MenuLine(9, "Go to album", Symbol.Album, waiting = true), MenuLine(10, "Go to artist", Symbol.Person, waiting = true))

@Composable private fun MenuRow(line: MenuLine, press: (Choice) -> Unit) {
    if (!line.waiting) SheetRow(line.text, line.icon, line.detail, value = if (line.choice?.section == "site") "Opens page" else "", danger = line.danger) { line.run?.invoke() ?: line.choice?.let(press) }
    else Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = Gutter, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Mark(line.icon, edge, 20)
            Bone(.42f)
        }
        Divider()
    }
}

/** The cover, name and thumbs above a song's menu. */
@Composable internal fun MenuHead(image: String, title: String, detail: String, round: Boolean = false, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 8.dp, top = 4.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Cover(image, Modifier.size(52.dp), round)
        Column(Modifier.weight(1f)) {
            Label(title, size = 17, weight = FontWeight.Bold, lines = 2)
            if (detail.isNotEmpty()) Label(detail, size = 13, color = muted, lines = 1)
        }
        trailing()
    }
    Divider()
}

/** One of the site's surfaces with the lines it had. An outgoing one keeps its own. */
@Immutable private class SheetState(val mode: String, val rows: List<Choice>)

/** A menu the site opened for one item, or the credits of a song. The surface stays while its content changes. */
@Composable internal fun SiteSheet(title: String, detail: String, image: String, round: Boolean, rows: List<Choice>?, lost: Boolean, busy: Boolean,
                                   mine: List<MenuLine>, press: (Choice) -> Unit, find: String = "", makers: List<Link> = emptyList(), open: (Link) -> Unit = {}, visit: () -> Unit) {
    val all = rows.orEmpty()
    val mode = if (all.any { it.kind == "credit" }) "credits" else "menu"
    // While a sheet leaves, or between two of the site's surfaces, the last lines stay readable. They cannot be pressed.
    var last by remember { mutableStateOf(SheetState("menu", emptyList())) }
    val now = remember(mode, all) { SheetState(mode, all) }
    if (lost) { if (last.rows.isNotEmpty()) last = SheetState("menu", emptyList()) } else if (all.isNotEmpty()) last = now
    val current = last.mode
    AnimatedContent(last, Modifier.fillMaxWidth(), transitionSpec = {
        (fadeIn(Motion.quick()) togetherWith fadeOut(Motion.press())) using SizeTransform(false) { _, _ -> Motion.page() }
    }, contentKey = { it.mode }, label = "sheet") { shown ->
        val last = shown.rows
        val off = busy || all.isEmpty() || shown.mode != mode
        val press: (Choice) -> Unit = { if (!off) press(it) }
        Column(Modifier.departing(shown.mode != current || moving)) {
            when (shown.mode) {
                "credits" -> {
                    SheetTitle(title.ifEmpty { "Song credits" })
                    last.filter { it.kind == "credit" }.forEach { part ->
                        // Only a line that names one of the song's own artists, and nobody else, leads to that artist.
                        val maker = makers.singleOrNull { it.path.startsWith("/channel/") && it.title == part.title }
                        Row(Modifier.fillMaxWidth().then(if (maker == null) Modifier else Modifier.clickable(role = Role.Button) { open(maker) })
                            .padding(horizontal = Gutter, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                if (part.section.isNotEmpty()) Label(part.section, weight = FontWeight.Medium)
                                Label(part.title, Modifier.padding(top = 2.dp), 14, muted)
                            }
                            if (maker != null) Mark(Symbol.Right, muted, 20)
                        }
                        Divider()
                    }
                    SheetNote("Credits come from the music’s distributor.")
                }
                else -> {
                    if (title.isNotEmpty() && (image.isNotEmpty() || detail.isNotEmpty())) MenuHead(image, title, detail, round) {
                        last.filter { it.kind == "rate" }.sortedBy { it.title != "dislike" }.forEach { thumb ->
                            val like = thumb.title == "like"
                            Tool(if (like) Symbol.Like else Symbol.Dislike, if (like) if (thumb.on) "Remove like" else "Like" else if (thumb.on) "Remove dislike" else "Dislike",
                                tint = if (thumb.on) accent else ink, filled = thumb.on, enabled = !off) { press(thumb) }
                        }
                    } else if (title.isNotEmpty()) SheetTitle(title)
                    val plain = mine.isEmpty() && image.isEmpty()
                    if (plain) Column(if (find.isNotEmpty() && last.count { it.kind == "choice" } > 8) Modifier.heightIn(min = 480.dp) else Modifier) {
                        if (all.isEmpty() && !lost) repeat(5) { SheetBone(it) }
                        val choices = last.filter { it.kind == "choice" }
                        var typed by remember { mutableStateOf("") }
                        val long = find.isNotEmpty() && choices.size > 8
                        if (long) Field(typed, { typed = it }, find, Modifier.padding(horizontal = Gutter, vertical = 12.dp), Symbol.Search, limit = 60)
                        // This only narrows the lines the site sent. The chosen one is still pressed on the site by its own name.
                        val wanted = searchKey(typed)
                        val fitting = if (!long || wanted.isEmpty()) choices else choices.filter { wanted in searchKey(it.title) }
                        if (long && fitting.isEmpty()) SheetNote("Nothing in this list is called “${typed.trim()}”.")
                        fitting.forEach { ChoiceRow(it.title, it.on, enabled = !off) { press(it) } }
                    } else {
                        val lines = if (last.isEmpty() && !lost) (mine + expected.filter { e -> mine.none { it.text == e.text } }).sortedBy { it.rank } else menuLines(last, mine)
                        lines.forEach { line -> MenuRow(line, press) }
                    }
                    if (lost && last.isEmpty()) Note("YouTube Music didn’t open its own options for this.", Modifier.padding(Gutter)) { TextLink("Open original page", action = visit) }
                }
            }
        }
    }
}

@Composable internal fun SheetBone(index: Int) = Column {
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = Gutter), Alignment.CenterStart) { Bone(listOf(.5f, .36f, .62f, .44f, .55f)[index % 5]) }
    Divider()
}
