package applet

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One line of a menu. It either runs here or presses the site's own button. */
@Immutable internal class MenuLine(val rank: Int, val text: String, val icon: Symbol, val danger: Boolean = false,
                                   val choice: Choice? = null, val run: (() -> Unit)? = null, val waiting: Boolean = false)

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
    Known("remove from (?:this )?(?:playlist|liked .*)", 30, Symbol.Trash, null, true),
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
    if (!line.waiting) SheetRow(line.text, line.icon, value = if (line.choice?.section == "site") "Opens page" else "", danger = line.danger) { line.run?.invoke() ?: line.choice?.let(press) }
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

/**
 * Everything the site can open for one item: its menu, the playlists to save to, credits, a playlist form or a question.
 * The surface stays while its content changes, so one task reads as one sheet.
 */
@Composable internal fun SiteSheet(title: String, detail: String, image: String, round: Boolean, rows: List<Choice>?, lost: Boolean, busy: Boolean,
                                   mine: List<MenuLine>, press: (Choice) -> Unit, submit: (Choice, String, String, String) -> Unit, visit: () -> Unit, close: () -> Unit,
                                   byHand: () -> Unit = visit) {
    val all = rows.orEmpty()
    // The question lies on top of whatever it is about, so it comes before the playlists behind it.
    val mode = when {
        all.any { it.kind == "form" } -> "form"
        all.any { it.kind == "dialog" } -> "dialog"
        all.any { it.kind == "playlist" } -> "playlist"
        all.any { it.kind == "credit" && it.section != "rating" } -> "credits"
        else -> "menu"
    }
    // While a sheet leaves, or between two of the site's surfaces, the last lines stay readable. They cannot be pressed.
    var last by remember { mutableStateOf(SheetState("menu", emptyList())) }
    val now = remember(mode, all) { SheetState(mode, all) }
    if (lost) { if (last.rows.isNotEmpty()) last = SheetState("menu", emptyList()) } else if (all.isNotEmpty()) last = now
    AnimatedContent(last, Modifier.fillMaxWidth(), transitionSpec = {
        (fadeIn(Motion.quick()) togetherWith fadeOut(Motion.press())) using SizeTransform(false) { _, _ -> Motion.page() }
    }, contentKey = { it.mode }, label = "sheet") { shown ->
        val last = shown.rows
        val off = busy || all.isEmpty() || shown.mode != mode
        val press: (Choice) -> Unit = { if (!off) press(it) }
        Column {
            when (shown.mode) {
                "form" -> last.firstOrNull { it.kind == "form" }?.let { form -> PlaylistForm(form, off, byHand) { name, about, audience -> if (!off) submit(form, name, about, audience) } }
                "playlist" -> SaveList(last.filter { it.kind == "playlist" }, last.firstOrNull { it.kind == "button" && it.title == "New playlist" }, off, press, byHand, close)
                "dialog" -> {
                    val ask = last.first { it.kind == "dialog" }
                    SheetTitle(ask.title)
                    if (ask.detail.isNotEmpty()) Label(ask.detail, Modifier.padding(horizontal = Gutter, vertical = 12.dp), 14, soft)
                    FlowRow(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 8.dp), Arrangement.spacedBy(8.dp, Alignment.End)) {
                        val buttons = last.filter { it.kind == "button" && it.title != "New playlist" }
                        buttons.forEachIndexed { index, button ->
                            Action(if (button.section == "site") "Finish on YouTube Music" else button.title, tone = if (index < buttons.lastIndex) Tone.PLAIN else if (button.title.contains("delete", true)) Tone.DANGER else Tone.MAIN,
                                enabled = !off, height = 44.dp) { press(button) }
                        }
                    }
                }
                "credits" -> {
                    SheetTitle("Song credits", title)
                    last.filter { it.kind == "credit" && it.section != "rating" }.forEach { part ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 10.dp)) {
                            if (part.section.isNotEmpty()) Label(part.section, size = 13, color = muted)
                            Label(part.title, weight = FontWeight.Medium)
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
                                tint = if (thumb.on) accent else ink, filled = thumb.on, enabled = !off && thumb.known) { press(thumb) }
                        }
                    } else if (title.isNotEmpty()) SheetTitle(title)
                    val plain = mine.isEmpty() && image.isEmpty()
                    if (plain) {
                        if (all.isEmpty() && !lost) repeat(5) { SheetBone(it) }
                        last.filter { it.kind == "choice" }.forEach { ChoiceRow(it.title, it.on, enabled = !off) { press(it) } }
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

@Composable private fun SaveList(lists: List<Choice>, create: Choice?, off: Boolean, press: (Choice) -> Unit, byHand: () -> Unit, close: () -> Unit) {
    var term by remember { mutableStateOf("") }
    SheetTitle("Save to playlist")
    Field(term, { term = it }, "Find a playlist", Modifier.padding(horizontal = Gutter, vertical = 10.dp), Symbol.Search)
    val found = lists.filter { it.title.contains(term.trim(), true) }
    found.forEach { list -> ChoiceRow(list.title, list.known && list.on, list.detail, many = true, enabled = !off && list.token.isNotEmpty()) { press(list) } }
    if (lists.any { it.token.isNotEmpty() && !it.known }) SheetNote("YouTube Music doesn’t say here which of these already have it.")
    if (lists.none { it.token.isNotEmpty() }) SheetNote("YouTube Music didn’t say which songs these playlists are for.")
    if (lists.none { it.token.isNotEmpty() }) SheetRow("Choose there", Symbol.Site, value = "Opens page", press = byHand)
    if (found.isEmpty()) SheetNote("No playlist with that name.")
    if (create != null) SheetRow("New playlist", Symbol.Plus, value = if (create.section == "site") "Opens page" else "") { if (!off) press(create) }
    SheetAction("Done", press = close)
}

/** The name, description and audience of a playlist. */
@Composable internal fun PlaylistForm(form: Choice, busy: Boolean, byHand: () -> Unit, button: String = if (form.on) "Save" else "Create", save: (String, String, String) -> Unit) {
    // What was typed belongs to this form. One for another playlist, or a new one, starts afresh.
    val start = form.on
    val drafts = LocalDrafts.current
    val draft = remember(start) { if (start) null else drafts["new"] }
    var name by remember(start) { mutableStateOf(draft?.name ?: if (start) form.title else "") }
    var about by remember(start) { mutableStateOf(draft?.about ?: form.detail) }
    var audience by remember(start, form.section.isEmpty()) { mutableStateOf(draft?.audience ?: form.section) }
    LaunchedEffect(name, about, audience) { if (!start && (name.isNotEmpty() || about.isNotEmpty())) drafts["new"] = Draft(form, name, about, audience) }
    SheetTitle(if (form.on) "Edit playlist" else "New playlist")
    if (form.section.isEmpty() || form.token.isEmpty()) return Unclear(byHand)
    PlaylistFields(name, { name = it }, about, { about = it })
    Audience(audience, "On your profile and in search") { audience = it }
    SheetAction(if (busy) "Saving…" else button, name.isNotBlank() && !busy) { save(name.trim(), about, audience) }
}

/** The site's form did not say which playlist it is for or who can see it, so nothing is offered here. */
@Composable internal fun Unclear(byHand: () -> Unit) {
    Label("YouTube Music didn’t say enough about this playlist to change it here.", Modifier.padding(horizontal = Gutter, vertical = 12.dp), 14, soft)
    SheetAction("Open YouTube Music", press = byHand)
}

@Composable internal fun PlaylistFields(name: String, setName: (String) -> Unit, about: String, setAbout: (String) -> Unit) {
    Counted("Name", name.length, "150")
    Field(name, setName, "Name", Modifier.padding(horizontal = Gutter), limit = 150, fill = paper)
    Counted("Description", about.length, "5,000")
    Field(about, setAbout, "Description", Modifier.padding(horizontal = Gutter), lines = 3, limit = 5000, fill = paper)
    Spacer(Modifier.height(10.dp))
}

@Composable internal fun Counted(name: String, count: Int, limit: String) =
    Row(Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 12.dp, bottom = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Label(name, size = 13, weight = FontWeight.Bold)
        Label("%,d/%s".format(count, limit), size = 13, color = muted)
    }

/** The site's word for each audience, its name and who that is. */
internal val audiences = listOf(Triple("private", "Private", "Only you"), Triple("unlisted", "Unlisted", "Anyone with the link"),
    Triple("public", "Public", "On your profile and in search"))

@Composable internal fun Audience(value: String, public: String, pick: (String) -> Unit) {
    audiences.map { if (it.first == "public") it.copy(third = public) else it }.forEach { (key, name, detail) -> ChoiceRow(name, value == key, detail) { pick(key) } }
}
