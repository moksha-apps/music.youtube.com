package applet

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What Back closes first inside a page, such as an open search field. The newest entry wins. */
internal val LocalBack = staticCompositionLocalOf<MutableList<() -> Unit>?> { null }

@Composable internal fun HoldBack(back: () -> Unit) {
    val held = LocalBack.current ?: return
    if (!LocalSeen.current()) return
    val now by rememberUpdatedState(back)
    DisposableEffect(held) {
        val close = { now() }
        held.add(close)
        onDispose { held.remove(close) }
    }
}

/** What the screens may ask of the applet. The activity checks the account before it does any of it. */
internal interface Host {
    /** The song in the player, or null while its owner is being checked. */
    val song: Playing? get() = null
    val guest: Boolean get() = false
    val casting: Boolean get() = false
    fun open(path: String, hint: Entry? = null) {}
    fun play(path: String, hint: Entry? = null) {}
    fun menu(entry: Entry) {}
    /** Opens the site, where an episode can go on the list for later. */
    fun later(entry: Entry) {}
    /** Shows [path] in place of this page, as a chip does. */
    fun turnTo(path: String, hint: Entry?) {}
    fun mood(entry: Entry) {}
    fun filter(filter: SiteFilter) {}
    /** The filter whose rows are on their way. */
    val awaited: String? get() = null
    /** Opens the site at this page, for Subscribe or Save to library. */
    fun header(entry: Entry, button: HeaderButton) {}
    fun more(shelf: Shelf) {}
    /** Opens one of the site's own drop-downs, such as the chart country, as a sheet. */
    fun choose(button: HeaderButton) {}
    fun share(entry: Entry) {}
    fun pageMenu(entry: Entry) {}
    fun newPlaylist() {}
    /** Asks to go on with something on the site, at [path], because only the site can do it. */
    fun elsewhere(title: String, detail: String, path: String) {}
    fun next() {}
    /** Brings the rows after the last one here. */
    fun rest() {}
    fun back() {}
    fun retry() {}
    fun visit() {}
    fun account() {}
    fun cast() {}
    fun local(place: Local) {}
    fun voice() {}
    fun signIn() {}
}

@Immutable data class Playing(val id: String, val moving: Boolean)

internal val LocalHost = staticCompositionLocalOf<Host> { object : Host {} }
internal val LocalArtwork = staticCompositionLocalOf { Artwork() }

@Composable internal fun Cover(address: String, modifier: Modifier, round: Boolean = false, size: CoverSize = CoverSize.ROW) =
    LocalArtwork.current.Cover(address, if (round) modifier.clip(CircleShape) else modifier, size)

/** Presses shrink a cover slightly from its own centre and answer on touch down. */
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun Modifier.give(label: String? = null, enabled: Boolean = true, hold: (() -> Unit)? = null, press: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (down) .97f else 1f, Motion.press(), label = "press")
    val touch = LocalHapticFeedback.current
    val presses = LocalPresses.current
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }.clip(Square)
        .combinedClickable(source, LocalIndication.current, enabled, role = Role.Button, onClickLabel = label,
            onLongClick = hold?.let { { if (presses?.stands != false) { touch.performHapticFeedback(HapticFeedbackType.LongPress); it() } } }, onClick = press)
}

/** Three bars over the cover of the current song. They move only while it plays and is on screen. */
@Composable internal fun Equaliser(moving: Boolean, modifier: Modifier = Modifier, tint: Color = Color.White) {
    val beat = if (moving && LocalSeen.current()) rememberInfiniteTransition(label = "beat").animateFloat(0f, 1f,
        infiniteRepeatable(tween(900, easing = LinearEasing)), label = "beat") else null
    Canvas(modifier.size(18.dp)) {
        val wide = size.width / 5f
        for (bar in 0..2) {
            val wave = beat?.let { kotlin.math.sin((it.value + bar * .31f) * 2 * Math.PI).toFloat() * .5f + .5f } ?: .3f
            val high = size.height * (.3f + .65f * wave)
            drawRect(tint, Offset(bar * wide * 2, size.height - high), Size(wide, high))
        }
    }
}

/** The row of the song in the player: the page's cream, or a lifted night. */
@Composable internal fun current() = if (darkTheme) surface else Cream

/** A song: cover or number, title, who made it, and its menu. */
@Composable internal fun SongRow(entry: Entry, modifier: Modifier = Modifier, cover: Boolean = true, side: Dp = 50.dp, options: Boolean = true, press: (() -> Unit)? = null) {
    val host = LocalHost.current
    val current = host.song?.takeIf { it.id.isNotEmpty() && it.id == entry.video }
    val tap = press ?: { entry.playable?.let { host.play(it, entry) } ?: if (entry.path.startsWith("/")) host.open(entry.path, entry) else Unit }
    Row(modifier.fillMaxWidth().then(if (current != null) Modifier.background(current()) else Modifier)
        .combined(entry, tap).heightIn(min = 60.dp).padding(start = if (entry.number.isEmpty()) Gutter else 8.dp, top = 7.dp, end = 2.dp, bottom = 7.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (entry.number.isNotEmpty()) Column(Modifier.widthIn(min = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (current != null && !cover) Equaliser(current.moving, tint = accent)
            else Label(entry.number, size = 14, color = muted, weight = FontWeight.Bold, lines = 1)
        }
        if (cover) Box(Modifier.size(side)) {
            Cover(entry.image, Modifier.fillMaxSize(), entry.person)
            if (current != null) Box(Modifier.fillMaxSize().clip(Square).background(Color(0x8c140b08)), Alignment.Center) { Equaliser(current.moving) }
        }
        Column(Modifier.weight(1f)) {
            Label(entry.title, color = if (current != null) accent else ink, weight = if (current != null) FontWeight.Bold else FontWeight.Medium, lines = 1)
            if (entry.subtitle.isNotEmpty()) Row(Modifier.padding(top = 1.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                if (entry.explicit) Explicit()
                Label(entry.subtitle, size = 13, color = muted, lines = 1)
            }
        }
        if (options && (entry.menu.isNotEmpty() || entry.watch)) Tool(Symbol.More, "Options for ${entry.title}", tint = muted) { host.menu(entry) }
        else Spacer(Modifier.width(12.dp))
    }
}

@Composable internal fun Explicit() = Box(Modifier.semantics { contentDescription = "Explicit" }.background(fog, Square).padding(horizontal = 4.dp), Alignment.Center) {
    Label("E", size = 10, color = muted, weight = FontWeight.Bold)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun Modifier.combined(entry: Entry, tap: () -> Unit): Modifier {
    val host = LocalHost.current
    val touch = LocalHapticFeedback.current
    val presses = LocalPresses.current
    return combinedClickable(role = Role.Button, onClick = tap, onLongClick = if (entry.menu.isEmpty() && !entry.watch) null else {
        // A finger that lies still sends nothing, so only this look finds out that the row is not the one it went down on.
        { if (presses?.stands != false) { touch.performHapticFeedback(HapticFeedbackType.LongPress); host.menu(entry) } }
    })
}

/** An album, artist or playlist in a list. */
@Composable internal fun PlaceRow(entry: Entry, modifier: Modifier = Modifier, round: Boolean = entry.person, chevron: Boolean = round, divider: Boolean = true, menu: Boolean = true, art: Art? = null) {
    val host = LocalHost.current
    Column(modifier.combined(entry) { entry.go(host) }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(start = Gutter, end = 2.dp, top = 7.dp, bottom = 7.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (art != null) Illustration(art, Modifier.size(54.dp), seed = 1) else Cover(entry.image, Modifier.size(if (round) 52.dp else 54.dp), round)
            Column(Modifier.weight(1f)) {
                Label(entry.title, weight = FontWeight.Medium, lines = 1)
                if (entry.subtitle.isNotEmpty()) Label(entry.subtitle, Modifier.padding(top = 1.dp), 13, muted, lines = 1)
            }
            if (chevron) Box(Modifier.size(44.dp), Alignment.Center) { Mark(Symbol.Right, muted, 20) }
            else if (menu && entry.menu.isNotEmpty()) Tool(Symbol.More, "Options for ${entry.title}", tint = muted) { host.menu(entry) }
        }
        if (divider) Divider()
    }
}

internal fun Entry.go(host: Host) {
    when {
        mood -> host.mood(this)
        path.startsWith("/watch?") -> host.play(path, this)
        path.startsWith("/") -> host.open(path, this)
    }
}

/** A cover with its name below, for shelves and grids. */
@Composable internal fun CoverTile(entry: Entry, modifier: Modifier) {
    val host = LocalHost.current
    val current = host.song?.takeIf { it.id.isNotEmpty() && it.id == entry.video }
    Column(modifier.give(hold = if (entry.menu.isEmpty() && !entry.watch) null else ({ host.menu(entry) })) { entry.go(host) },
        horizontalAlignment = if (entry.person) Alignment.CenterHorizontally else Alignment.Start) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (entry.wide) 16f / 9 else 1f)) {
            Cover(entry.image, Modifier.fillMaxSize(), entry.person, CoverSize.TILE)
            if (current != null) Box(Modifier.fillMaxSize().background(Color(0x8c140b08)), Alignment.Center) { Equaliser(current.moving, Modifier.size(24.dp)) }
        }
        Label(entry.title, 14.5f, Modifier.padding(top = 8.dp), weight = FontWeight.Bold, lines = if (entry.person) 1 else 2)
        if (entry.subtitle.isNotEmpty()) Label(entry.subtitle, 12.5f, Modifier.padding(top = 1.dp), muted, lines = 2)
    }
}

/** A cover that carries its own name over a dark foot, as in Listen again. */
@Composable internal fun NamedCover(entry: Entry, modifier: Modifier) {
    val host = LocalHost.current
    val current = host.song?.takeIf { it.id.isNotEmpty() && it.id == entry.video }
    Box(modifier.aspectRatio(1f).give(hold = { host.menu(entry) }) { entry.go(host) }) {
        Cover(entry.image, Modifier.fillMaxSize(), size = CoverSize.TILE)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.4f to Color.Transparent, 1f to Color(0xe622100c))))
        if (current != null) Equaliser(current.moving, Modifier.align(Alignment.Center))
        Label(entry.title, 12.5f, Modifier.align(Alignment.BottomStart).padding(start = 7.dp, end = 7.dp, bottom = 6.dp), Color.White, FontWeight.Bold, 2)
    }
}

/**
 * One shelf of a page: songs and episodes as rows, everything else as covers that scroll sideways. The heading plays them all where the site
 * says how, and leads to the rest otherwise. With both, the rest stands below the rows.
 */
internal fun LazyListScope.shelf(shelf: Shelf, key: String, host: Host, title: Boolean = true, few: Int = 5) {
    val lines = shelf.songs || shelf.episodes
    val long = lines && shelf.entries.size > few
    val rest = long || shelf.more.isNotEmpty() || !lines && shelf.entries.size > 4
    val named = title && shelf.title.isNotEmpty()
    val play = shelf.all.takeIf { named }
    if (named) item("$key:title", "title") {
        if (play != null) Heading(shelf.title, more = "Play all") { host.play(play, shelf.entries.first()) }
        else Heading(shelf.title, more = if (rest) "More" else null) { host.more(shelf) }
    }
    val shown = if (long) shelf.entries.take(few) else shelf.entries
    if (shelf.episodes) items(shown, { "$key:${it.id}" }, { "episode" }) { EpisodeRow(it, Modifier.animateItem(), cover = true) }
    else if (shelf.songs) items(shown, { "$key:${it.id}" }, { "song" }) { SongRow(it, Modifier.animateItem()) }
    else item("$key:covers", "covers") {
        LazyRow(contentPadding = PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(bottom = 8.dp)) {
            items(shelf.entries, { it.id }) { CoverTile(it, Modifier.width(if (shelf.wide) 230.dp else if (it.person) 108.dp else 144.dp)) }
        }
    }
    if (play != null && rest) item("$key:more", "more") { TextLink("More from ${shelf.title}", Modifier.padding(start = Gutter - 8.dp)) { host.more(shelf) } }
}

// ---- Places being filled ---------------------------------------------------

@Composable internal fun SongBones(count: Int = 8, side: Dp = 50.dp) = repeat(count) { index ->
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Gutter), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        BoneShape(side, side)
        Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
            Bone(if (index % 2 == 0) .62f else .48f, size = 13)
            Bone(if (index % 3 == 0) .4f else .34f, size = 11)
        }
    }
}

@Composable internal fun CoverBones(count: Int = 3, side: Dp = 144.dp) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(), false).padding(horizontal = Gutter), Arrangement.spacedBy(12.dp)) {
        repeat(count) {
            Column(Modifier.width(side), Arrangement.spacedBy(8.dp)) {
                BoneShape(side, side)
                Bone(.8f, size = 13)
                Bone(.55f, size = 11)
            }
        }
    }
