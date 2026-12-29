package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val clock = Regex("""^(?:(\d{1,3}):)?(\d{1,2}):([0-5]\d)$""")
private val spoken = Regex("""(?i)(\d{1,3})\s*(h(?:rs?|ours?)?|m(?:in(?:ute)?s?)?|s(?:ec(?:ond)?s?)?)\b""")

/** Whole minutes in "26 min", "1 hr 3 min" or "12:34". Zero when the text is not a length. */
internal fun minutes(text: String): Int {
    val plain = text.trim().removeSuffix("left").trim()
    clock.find(plain)?.let { (hours, minutes, seconds) -> return hours.ifEmpty { "0" }.toInt() * 60 + minutes.toInt() + if (seconds.toInt() > 0) 1 else 0 }
    val parts = spoken.findAll(plain).toList()
    if (parts.isEmpty() || parts.joinToString("") { it.value }.filterNot(Char::isWhitespace) != plain.filterNot { it.isWhitespace() || it == ',' }) return 0
    val seconds = parts.sumOf { it.groupValues[1].toInt() * when (it.groupValues[2].first().lowercaseChar()) { 'h' -> 3600; 'm' -> 60; else -> 1 } }
    return (seconds + 59) / 60
}
private operator fun MatchResult.component1() = groupValues[1]
private operator fun MatchResult.component2() = groupValues[2]
private operator fun MatchResult.component3() = groupValues[3]

/** The site's own facts about an episode, such as "2 days ago" and "26 min". */
private val Entry.facts get() = subtitle.split(Regex("\\s*[·•]\\s*")).filter { it.isNotBlank() && !it.endsWith(" left", true) && !it.equals("played", true) && !it.equals("unplayed", true) }

private fun Entry.day(): String = try {
    val day = LocalDate.parse(date)
    day.format(DateTimeFormatter.ofPattern(if (day.year == LocalDate.now().year) "d MMMM" else "d MMMM yyyy", Locale.ENGLISH))
} catch (_: Exception) { facts.firstOrNull { it.any(Char::isDigit) && minutes(it) == 0 }.orEmpty() }

/** One line of a description that names a moment, such as "04:12 The lamp". */
@Immutable internal data class Chapter(val stamp: String, val title: String, val second: Long)
private val moment = Regex("""^\s*[(\[]?((?:(\d{1,2}):)?(\d{1,2}):([0-5]\d))[)\]]?\s*[-–—:|]?\s*(\S.*)$""")
internal fun chapters(text: String): List<Chapter> = text.lines().mapNotNull { line ->
    val (_, stamp, hours, minutes, seconds, title) = moment.find(line)?.groupValues ?: return@mapNotNull null
    Chapter(stamp, title.trim(), hours.ifEmpty { "0" }.toLong() * 3600 + minutes.toLong() * 60 + seconds.toLong())
}.takeIf { it.size > 1 }.orEmpty()
private operator fun List<String>.component6() = get(5)

@Composable private fun Heard(part: Int, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(2.dp)
    Box(modifier.fillMaxWidth().height(4.dp).clip(shape).background(fog).semantics { progressBarRangeInfo = ProgressBarRangeInfo(part / 100f, 0f..1f) }) {
        Box(Modifier.fillMaxWidth(part / 100f).fillMaxHeight().background(accent, shape))
    }
}

/** An episode of a show: its name, when it came out, how long it runs, and how much is left. */
@Composable internal fun EpisodeRow(entry: Entry, modifier: Modifier = Modifier, cover: Boolean = false) {
    val host = LocalHost.current
    val current = host.song?.takeIf { it.id.isNotEmpty() && it.id == entry.path.substringAfter("/podcast/", "") }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { if (entry.path.startsWith("/podcast/")) host.open(entry.path, entry) else entry.playable?.let { host.play(it, entry) } }
            .padding(start = Gutter, end = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            if (cover) Cover(entry.image, Modifier.padding(top = 9.dp, end = 8.dp, bottom = 9.dp).size(58.dp))
            Column(Modifier.weight(1f).padding(vertical = 11.dp)) {
                Label(entry.title, color = if (current != null) accent else ink, weight = if (current != null) FontWeight.Bold else FontWeight.Medium, lines = 2)
                // Among other shows its own show says more than how often it was played.
                val show = entry.credits.firstOrNull()?.title.takeIf { cover }
                val length = entry.facts.filter { minutes(it) > 0 }
                val facts = (if (show == null || length.isEmpty()) listOfNotNull(show) + entry.facts else listOf(show) + length) + listOfNotNull(if (entry.state == "Played") "played" else if (entry.left > 0 && entry.progress == 0) "${entry.left} min left" else null)
                if (facts.isNotEmpty()) Label(facts.joinToString(" · "), 13.5f, Modifier.padding(top = 1.dp), muted, lines = 2)
            }
            if (!host.guest && !cover) Tool(Symbol.Save, "Save ${entry.title} for later", tint = accent) { host.later(entry) }
            Tool(Symbol.More, "Options for ${entry.title}", tint = muted) { host.menu(entry) }
        }
        Divider()
        if (entry.progress in 1..99) Heard(entry.progress, Modifier.padding(horizontal = Gutter))
    }
}

/** One podcast episode with what is left, its text and its chapters. */
@Composable internal fun EpisodePageView(hint: Entry?, page: Page?, trouble: String, list: LazyListState) {
    val host = LocalHost.current
    val start = page?.entries?.firstOrNull { it.id == "episode" }
    val header = page?.entries?.firstOrNull { it.id == "detail" }
    // The row that was tapped knows the date and the progress. The page itself does not repeat them.
    val entry = when {
        header == null -> hint ?: start
        hint?.episode == true -> header.copy(date = hint.date, left = hint.left, progress = hint.progress, state = hint.state, subtitle = hint.subtitle.ifBlank { header.subtitle }, menu = header.menu.ifEmpty { hint.menu }, credits = header.credits.ifEmpty { hint.credits })
        else -> header
    }
    // Only an address of the site that says where to go on is Resume. The row that was tapped can carry it for this same episode.
    val resume = start?.takeIf { it.title.startsWith("Resume") }?.path
        ?: hint?.resume?.takeIf { header != null && it.startsWith("/watch?") && android.net.Uri.parse(it).sole("v") == header.path.substringAfter("/podcast/", "").substringBefore('?') }
    val play = resume ?: start?.path ?: header?.playable
    val text = header?.description.orEmpty()
    val marks = remember(text) { chapters(text) }
    Column(Modifier.fillMaxSize()) {
        PageBar("", { host.back() }) {
            if (header != null) { Tool(Symbol.Share, "Share this episode") { host.share(header) }; Tool(Symbol.More, "Options for this episode") { host.menu(entry!!) } }
        }
        if (entry == null && trouble.isNotEmpty()) { Trouble(trouble, "This episode"); return@Column }
        LazyColumn(Modifier.weight(1f), list) {
            item("header") {
                Column(Modifier.padding(start = Gutter, end = Gutter, top = 14.dp, bottom = 12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.spacedBy(14.dp)) {
                        Cover(entry?.image.orEmpty(), Modifier.size(104.dp), size = CoverSize.TILE)
                        Column(Modifier.weight(1f)) {
                            entry?.day()?.takeIf { it.isNotBlank() }?.let { Eyebrow(it) }
                            Label(entry?.title.orEmpty(), Modifier.padding(vertical = 6.dp).semantics { heading() }, 22, weight = FontWeight.Bold, tracking = (-.02).em)
                            val show = entry?.credits?.firstOrNull()
                            if (show != null) Label(show.title, 14.5f, Modifier.clip(Square).clickable(enabled = show.path.isNotEmpty(), role = Role.Button) {
                                host.open(show.path, Entry(show.path, show.title, path = show.path)) }, accent, FontWeight.Bold)
                        }
                    }
                    if (entry != null) {
                        val whole = entry.facts.firstNotNullOfOrNull { minutes(it).takeIf { found -> found > 0 } } ?: 0
                        if (entry.progress in 1..99) Heard(entry.progress)
                        val left = when {
                            entry.left > 0 && whole > 0 -> "${entry.left} min left of $whole"
                            entry.left > 0 -> "${entry.left} min left"
                            whole > 0 -> if (entry.state == "Played") "$whole min · played" else "$whole min"
                            else -> if (entry.state == "Played") "Played" else ""
                        }
                        if (left.isNotEmpty()) Label(left, Modifier.padding(top = if (entry.progress in 1..99) 6.dp else 0.dp), 13, muted)
                    }
                    if (play != null) Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
                        Action(if (resume != null) "Resume" else "Play", Modifier.weight(1f), Tone.MAIN, icon = Symbol.Play) { host.play(play, entry) }
                        if (entry != null && !host.guest) Action("Save for later", Modifier.weight(1f)) { host.later(entry) }
                    }
                }
            }
            when {
                page == null && trouble.isNotEmpty() -> item { Trouble(trouble, "This episode") }
                page == null -> item { Loading(Modifier.padding(Gutter)) { repeat(4) { Bone(.9f, Modifier.padding(bottom = 8.dp), 14) } } }
                else -> {
                    val words = if (marks.isEmpty()) text else text.lines().filterNot { moment.matches(it) }.joinToString("\n").trim()
                    if (words.isNotEmpty()) item("text") { Folded(words, Modifier.padding(horizontal = Gutter, vertical = 4.dp), 8, 15f, ink) }
                    if (marks.isNotEmpty() && play != null) {
                        item("chapters") { Label("Chapters", Modifier.padding(start = Gutter, end = Gutter, top = 12.dp).semantics { heading() }, 16, weight = FontWeight.Bold) }
                        items(marks, { "at${it.second}:${it.title}" }) { mark ->
                            Column(Modifier.clickable(role = Role.Button, onClickLabel = "Play from here") { host.play(play.at(mark.second), entry) }.padding(horizontal = Gutter)) {
                                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Label(mark.stamp, Modifier.widthIn(min = 56.dp), 12, alarm, mono = true)
                                    Label(mark.title, Modifier.weight(1f).padding(vertical = 8.dp), weight = FontWeight.Medium)
                                }
                                Divider()
                            }
                        }
                    }
                    page.shelves.mapNotNull { shelf -> shelf.entries.filter { it.id != "episode" }.takeIf { it.isNotEmpty() }?.let { Shelf(shelf.title, it) } }
                        .forEachIndexed { index, shelf -> shelf(shelf, "$index", host) }
                    item("foot") { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

/** The same address, starting at a chapter. */
private fun String.at(second: Long): String {
    val from = android.net.Uri.parse(this)
    val next = from.buildUpon().clearQuery()
    for (name in from.queryParameterNames) if (name != "t") from.getQueryParameters(name).forEach { next.appendQueryParameter(name, it) }
    return next.appendQueryParameter("t", second.toString()).build().toString()
}
