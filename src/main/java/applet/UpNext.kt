package applet

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One line of Up next. [index] is the site's position; added songs have none. */
@Immutable internal data class QueueRow(val key: String, val title: String, val detail: String, val image: String, val index: Int = -1,
                                        val current: Boolean = false, val playable: Boolean = true, val options: Boolean = false, /** The site says that the button opens a menu. */ val opens: Boolean = false, val entry: Entry? = null,
                                        /** The song itself. Empty when the site does not say which one this is. */
                                        val path: String = entry?.path.orEmpty(), val added: Added? = null,
                                        /** The site's page this line was read from. */
                                        val revision: String = "",
                                        /** Whether it can be moved and removed right now. */
                                        val movable: Boolean = added != null)

@Immutable internal class QueueView(val rows: List<QueueRow> = emptyList(), val source: String = "", val chips: List<HeaderButton> = emptyList(),
                                    val autoplay: Boolean? = null, val save: Boolean = false, val ready: Boolean = false, val loading: Boolean = false,
                                    val page: Int = 0, val last: Int = 0, val changed: Boolean = false,
                                    /** False while the page shown can't change the order, for example because the current song is on another one. */
                                    val here: Boolean = true,
                                    /** The site stopped answering for the queue. */
                                    val stuck: Boolean = false,
                                    /** What this was made from, to tell later whether it is still the same queue. */
                                    val basis: Any? = null)

internal interface QueueDeck {
    fun play(row: QueueRow) {}
    fun menu(row: QueueRow) {}
    /** Puts [row] where [target] is. Both always belong to the same group. False when nothing moved. */
    fun move(row: QueueRow, target: QueueRow) = false
    fun remove(rows: List<QueueRow>) {}
    /** Opens the site's player, where songs can be saved to a playlist. */
    fun save() {}
    fun shuffle() {}
    /** Clears the queue that [shown] shows, if that is still the queue. */
    fun clear(shown: QueueView) {}
    fun restore() {}
    fun tune(chip: HeaderButton) {}
    /** Autoplay is a setting of the site's own player. */
    fun autoplay() {}
    fun find() {}
    fun turn(page: Int) {}
    fun retry() {}
    fun visit() {}
}

/** Names the queue, the place and song it has reached, the lines that can be changed, the order chosen here and the songs added here. */
internal fun Transport.basis(): List<Any?> = listOf(queue.revision, queue.order, queue.page, queue.current, track?.id, movable, queuePlan, waiting.map { it.key })

/** Joins the site's page of the queue with the songs added here and any order chosen here. */
internal fun Transport.queueView(): QueueView {
    val feed = queue
    val info = feed.summary
    val song = track
    val open = movable
    fun line(row: JSONObject) = QueueRow("site:${row.optInt("index")}:${feed.revision}", row.optString("title").ifBlank { "Unavailable song" },
        listOf(row.optString("artist"), row.optString("duration")).filter { it.isNotBlank() }.joinToString(" · "), row.optString("image"),
        row.optInt("index"), row.optBoolean("selected"), row.optBoolean("playable"), row.optBoolean("options"), row.optBoolean("opens"), path = row.optString("video").let { if (it.isEmpty()) "" else "/watch?v=$it" },
        revision = feed.revision, movable = open != null && row.optInt("index") in open)
    val current = feed.current
    val plan = planned
    val site = when {
        plan != null -> plan.order.dropWhile { current in plan.order && it != current }.filter { it != current }.mapNotNull(feed::row).map(::line)
        current / 25 == feed.page && current >= 0 -> feed.rows.filter { it.optInt("index") > current }.map(::line)
        else -> feed.rows.map(::line)
    }
    val head = feed.row(current)?.let(::line)?.copy(current = true)
        ?: song?.takeIf { !it.pauseOnly }?.let { QueueRow("now", it.title, it.artist, it.image, current = true, playable = false) }
    val chips = info?.optJSONArray("chips")
    return QueueView(listOfNotNull(head) + waiting.map { QueueRow("added:${it.key}", it.entry.title, if (it.tried && !launches(it)) "It didn’t start. Press to try again." else it.entry.subtitle, it.entry.image, entry = it.entry, added = it) } + site,
        info?.optString("source").orEmpty(),
        if (chips == null) emptyList() else (0 until chips.length()).mapNotNull { chips.optJSONObject(it) }.map { HeaderButton(it.optString("title"), it.optString("token"), it.optBoolean("on")) },
        when (info?.optString("autoplay")) { "true" -> true; "false" -> false; else -> null },
        info?.optString("save").orEmpty().isNotEmpty(), feed.ready, feed.rows.isEmpty() && !feed.empty && !feed.stuck, feed.page, feed.last, plan != null, open != null, feed.stuck, basis())
}

@Composable internal fun UpNextPage(view: QueueView, deck: QueueDeck, moving: Boolean, list: LazyListState = rememberLazyListState()) {
    var picked by remember { mutableStateOf<Set<String>?>(null) }
    val options = over<Boolean>()
    // The queue as it was when the question opened.
    val asking = over<Question>()
    val head = view.rows.firstOrNull { it.current }
    val rest = view.rows.filter { !it.current }
    // The order under the finger. It returns to the real one as soon as that changes.
    var order by remember(rest.map { it.key }) { mutableStateOf(rest) }
    var held by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val landings = remember { Landings(scope) }
    fun top(key: String?) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset
    val haptic = LocalHapticFeedback.current
    val byKey = rest.associateBy { it.key }
    val selecting = picked != null
    val open = view.ready && view.here
    // The site can only save its own order, so a changed one would save something else.
    val mixed = view.changed || view.rows.any { it.entry != null }
    if (selecting) HoldBack { picked = null }

    fun drag(row: QueueRow, delta: Float) {
        if (held != row.key) return
        offset += delta
        val items = list.layoutInfo.visibleItemsInfo
        val mine = items.firstOrNull { it.key == row.key } ?: return
        val middle = mine.offset + mine.size / 2 + offset
        val over = items.firstOrNull { it.key != row.key && byKey[it.key]?.let { other -> other.movable && (other.entry == null) == (row.entry == null) } == true &&
            middle.toInt() in it.offset..(it.offset + it.size) } ?: return
        val from = order.indexOfFirst { it.key == row.key }
        val to = order.indexOfFirst { it.key == over.key }
        if (from < 0 || to < 0) return
        order = order.toMutableList().apply { add(to, removeAt(from)) }
        offset += mine.offset - over.offset + if (to > from) mine.size - over.size else 0
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    /** Puts the rows back. Returns how much farther the one that was held has to go. */
    fun undo(key: String): Float {
        val now = top(key)
        val then = top(order.getOrNull(rest.indexOfFirst { it.key == key })?.key)
        order = rest
        return if (now != null && then != null) (now - then).toFloat() else 0f
    }
    // The gesture was taken away before the finger lifted. That chooses nothing.
    fun cancel(key: String) {
        if (held != key) return
        val left = offset + undo(key)
        held = null
        offset = 0f
        if (key in byKey) landings.start(key, left)
    }
    fun drop(key: String) {
        if (held != key) return
        val row = byKey[key]
        // The place it was let go in, which can be the one it started from.
        val to = order.indexOfFirst { it.key == key }
        val from = rest.indexOfFirst { it.key == key }
        // A song that can't be played has no place in the order, so the nearest one that has counts.
        val at = (if (to > from) to downTo from else to..from).firstNotNullOfOrNull { place -> rest.getOrNull(place)?.takeIf { it.movable } }
        var left = offset
        if (row != null && at != null && at.key != key && !deck.move(row, at)) left += undo(key)
        if (row != null) landings.start(key, left)
        held = null
        offset = 0f
    }
    // A running gesture keeps its first lambda, so it reaches the current ones through these.
    val move by rememberUpdatedState(::drag)
    val settle by rememberUpdatedState(::drop)
    val back by rememberUpdatedState(::cancel)

    Column(Modifier.fillMaxSize()) {
        AnimatedContent(selecting, transitionSpec = { Motion.still() }, label = "queue head") { on -> Box(Modifier.departing(on != selecting || moving)) {
            if (on) {
                val count = rest.count { it.key in picked.orEmpty() }
                Column {
                    Row(Modifier.fillMaxWidth().heightIn(min = 57.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tool(Symbol.Close, "Stop selecting") { picked = null }
                        Label("$count selected", Modifier.weight(1f).padding(start = 4.dp), 16, weight = FontWeight.Bold)
                        Tool(Symbol.Queue, "Save to playlist", enabled = count > 0, press = deck::save)
                        Tool(Symbol.Trash, "Remove from the queue", tint = alarm, enabled = rest.any { it.key in picked.orEmpty() } && rest.all { it.movable || it.key !in picked.orEmpty() }) {
                            deck.remove(rest.filter { it.key in picked.orEmpty() })
                            picked = null
                        }
                    }
                    Divider()
                }
            } else Column {
                Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 4.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Label("Playing from", 12.5f, color = muted)
                        Label(view.source.ifBlank { "Your queue" }, weight = FontWeight.Bold, lines = 1)
                    }
                    if (view.save && !mixed) Action("Save", icon = Symbol.Queue, enabled = view.ready, height = 44.dp, action = deck::save)
                    Tool(Symbol.More, "Queue options") { options.value = true }
                }
                if (view.chips.isNotEmpty()) ChipRow(Modifier.padding(vertical = 4.dp), view.chips.indexOfFirst { it.on }) {
                    items(view.chips, { it.title }) { chip -> Chip(chip.title, chip.on) { deck.tune(chip) } }
                }
            }
        } }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            if (head != null && !selecting) item("current") { Line(head, null, false, moving, view.ready, Modifier.animateItem(), {}, { deck.menu(head) }) }
            items(order, { it.key }) { stale ->
                val row = byKey[stale.key] ?: stale
                val lifted = held == row.key
                val rise = androidx.compose.animation.core.animateFloatAsState(if (lifted) 1f else 0f, Motion.press(), label = "lift")
                val place = if (lifted || row.key in landings) Modifier.zIndex(1f).graphicsLayer { translationY = if (lifted) offset else landings.left(row.key); scaleX = 1f + .02f * rise.value; scaleY = scaleX } else Modifier.animateItem()
                val loose = !selecting && row.movable
                // A row that is gone, scrolled away or fixed now can't be held any more.
                DisposableEffect(row.key, loose) { onDispose { back(row.key) } }
                val grip = if (!loose) null else Modifier.pointerInput(row.key) {
                    detectDragGestures({
                        // One row at a time. A second finger waits for the first.
                        if (held == null) { held = row.key; offset = landings.take(row.key); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                    }, { settle(row.key) }, { back(row.key) }) { change, by ->
                        change.consume()
                        move(row, by.y)
                    }
                }
                val at = order.indexOf(stale)
                fun shift(by: Int): Boolean {
                    val other = order.getOrNull(at + by)?.takeIf { it.movable && (it.entry == null) == (row.entry == null) } ?: return false
                    return deck.move(row, other)
                }
                Line(row, picked?.contains(row.key), lifted, moving, view.ready, place.semantics {
                    if (row.movable) customActions = listOf(CustomAccessibilityAction("Move up") { shift(-1) }, CustomAccessibilityAction("Move down") { shift(1) },
                        CustomAccessibilityAction("Remove") { deck.remove(listOf(row)); true })
                }, {
                    val set = picked
                    if (set == null) deck.play(row) else picked = if (row.key in set) set - row.key else set + row.key
                }, { deck.menu(row) }, grip) { picked = setOf(row.key) }
            }
            if (view.stuck) item("stuck") {
                Note("YouTube Music isn’t showing its queue right now.", Modifier.padding(Gutter, 16.dp)) {
                    TextLink("Retry", action = deck::retry)
                    TextLink("Open player", action = deck::visit)
                }
            }
            if (view.loading) item("bones") { Loading { SongBones(6) } }
            else if (!selecting && !view.stuck) {
                if (rest.isEmpty()) item("empty") {
                    Column(Modifier.padding(Gutter, 24.dp).animateItem()) {
                        Label("Nothing after this", size = 19, weight = FontWeight.Bold)
                        Label("Turn on autoplay to keep going with similar songs, or add your own.", Modifier.padding(top = 4.dp), 14, muted)
                    }
                }
                if (view.page < view.last && !view.changed) item("later") {
                    SheetRow("Later in the queue", Symbol.Down, enabled = view.ready) { deck.turn(view.page + 1) }
                }
                if (view.page > 0 && !view.changed) item("earlier") { SheetRow("Earlier in the queue", Symbol.MoveTop, enabled = view.ready) { deck.turn(view.page - 1) } }
                if (view.changed) item("restore") { SheetRow("Go back to YouTube Music’s order", Symbol.Refresh, enabled = view.ready) { deck.restore() } }
                if (view.autoplay != null) item("autoplay") {
                    Column(Modifier.padding(top = 8.dp).animateItem()) {
                        Divider()
                        SheetRow("Autoplay", detail = "Adds similar songs when the queue ends", value = if (view.autoplay) "On" else "Off",
                            trailing = { Mark(Symbol.Site, muted, 18) }, press = deck::autoplay)
                    }
                }
                if (rest.isEmpty()) item("find") { Box(Modifier.padding(Gutter)) { Action("Find songs", icon = Symbol.Search, action = deck::find) } }
            }
        }
    }
    PageSheet(options) {
        SheetTitle("Queue")
        if (view.save) SheetRow("Save queue as a playlist", Symbol.Queue, value = "Opens player") { options.value = null; deck.save() }
        if (view.save && mixed) SheetNote("YouTube Music saves its own order, without the changes made here.")
        SheetRow("Shuffle what’s next", Symbol.Shuffle, enabled = open && rest.size > 1) { options.value = null; deck.shuffle() }
        SheetRow("Select songs", Symbol.Check, enabled = rest.any { it.movable }) { options.value = null; picked = emptySet() }
        SheetRow("Clear queue", Symbol.Close, danger = true, enabled = open && rest.isNotEmpty()) { options.value = null;
            asking.value = Question("Clear the queue?", "This empties your own list. The current song keeps playing, and YouTube Music may go on with its own songs after it.", "Clear", danger = true) { deck.clear(view) }
        }
    }
    PageQuestion(asking)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun Line(row: QueueRow, checked: Boolean?, lifted: Boolean, moving: Boolean, ready: Boolean, modifier: Modifier, press: () -> Unit, menu: () -> Unit,
                             grip: Modifier? = null, hold: () -> Unit = {}) {
    val back by animateColorAsState(if (row.current) current() else if (lifted) card else Color.Transparent, Motion.press(), label = "row")
    val usable = if (checked != null) row.movable || checked else !row.current && ready && row.playable
    val haptic = LocalHapticFeedback.current
    val presses = LocalPresses.current
    Row(modifier.fillMaxWidth().background(back).combinedClickable(enabled = usable, role = if (checked == null) Role.Button else Role.Checkbox,
        onLongClick = if (!row.movable) null else ({ if (presses?.stands != false) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); hold() } }), onClick = press)
        .heightIn(min = 64.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (checked != null) Box(Modifier.size(46.dp), Alignment.Center) { CheckBox(checked) }
        else if (row.current) Spacer(Modifier.width(Gutter))
        else Box((grip ?: Modifier).size(54.dp, 48.dp).semantics { contentDescription = "Drag to reorder ${row.title}" }.graphicsLayer { alpha = if (grip == null) .4f else 1f }, Alignment.Center) {
            Mark(Symbol.Handle, muted, 20)
        }
        Box(Modifier.size(50.dp)) {
            Cover(row.image, Modifier.fillMaxSize())
            if (row.current) Box(Modifier.fillMaxSize().clip(Square).background(Color(0x8c140b08)), Alignment.Center) { Equaliser(moving) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp).graphicsLayer { alpha = if (row.playable || row.current) 1f else .5f }) {
            Label(row.title, color = if (row.current) accent else ink, weight = if (row.current) FontWeight.Bold else FontWeight.Medium, lines = 1)
            if (row.detail.isNotEmpty()) Label(row.detail, size = 13, color = muted, lines = 1)
        }
        if (checked == null && (row.options || row.entry != null)) Tool(Symbol.More, "Options for ${row.title}", tint = muted, enabled = ready || row.entry != null, press = menu)
    }
}
