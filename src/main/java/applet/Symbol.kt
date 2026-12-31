package applet

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** Line icons on a 24 by 24 grid. A solid icon uses its own [solid] outline, or fills [outline]. */
internal enum class Symbol(val outline: String, val solid: Boolean = false) {
    Home("M4 11l8-7 8 7v8.500a1 1 0 0 1-1 1h-4.500V14h-5v6.500H5a1 1 0 0 1-1-1z"),
    Explore("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M15 9l-1.700 4.300L9 15l1.700-4.300z"),
    Search("M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0M20 20l-4.2-4.2"),
    Library("M5 4.500v15M9.500 4.500v15M13.500 5l4.500 14.500"),
    Clock("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M12 7.500V12l3 2"),
    Cast("M4 9V6h16v12h-6M4 12.500a6 6 0 0 1 5.500 5.500M4 16a2.500 2.500 0 0 1 2 2"),
    More("M11.4 5.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0M11.4 12a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0M11.4 18.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0"),
    Pause("M8.500 5.500v13M15.500 5.500v13"),
    Play("M8 5.500v13l11-6.500z"),
    Next("M6 6v12l9-6zM18 6v12"),
    Previous("M18 6v12l-9-6zM6 6v12"),
    Dislike("M16 13l-3.500 7c-1.600 0-2.500-1-2.200-2.600L11 14H5.500A1.500 1.500 0 0 1 4 12.200l1.300-6.500a1.500 1.500 0 0 1 1.500-1.200H16M20 13h-4V4.500h4z"),
    Like("M8 11l3.500-7c1.600 0 2.500 1 2.200 2.600L13 10h5.500a1.500 1.500 0 0 1 1.500 1.800l-1.300 6.500a1.500 1.500 0 0 1-1.500 1.200H8M4 11h4v8.500H4z"),
    Mix("M10 12a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M7.500 16.500a6.400 6.400 0 0 1 0-9M16.500 7.500a6.400 6.400 0 0 1 0 9M4.700 19.300a10.400 10.400 0 0 1 0-14.600M19.300 4.700a10.400 10.400 0 0 1 0 14.600"),
    PlayNext("M4 6h16M4 11h16M4 16h8M16 14v6l4-3z"),
    Queue("M4 6h16M4 11h16M4 16h7M17 14v6M14 17h6"),
    Save("M12.500 4.500h-6V20L12 16l5.500 4v-8.500M18 3.500v6M15 6.500h6"),
    Saved("M6.500 4.500h11V20L12 16l-5.500 4z", true),
    Download("M12 4v11M8 11l4 4 4-4M5 19.500h14"),
    Album("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M9.8 12a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0"),
    Person("M8.2 8a3.8 3.8 0 1 0 7.6 0a3.8 3.8 0 1 0 -7.6 0M4.500 20c.700-4 3.500-6 7.500-6s6.800 2 7.500 6"),
    People("M5.7 8.5a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0 -6.6 0M3 19.500c.500-3.700 2.700-5.500 6-5.500s5.500 1.800 6 5.500M15.500 5.500a3.300 3.300 0 0 1 0 6M17.500 14.300c2 .700 3.200 2.500 3.500 5.200"),
    Hide("M6.4 8a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0M3.500 19.500c.600-3.800 3-5.500 6.500-5.500 1.500 0 2.800.300 3.900 1M16 15l4 4M20 15l-4 4"),
    Info("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M12 11v5M12 8v.010"),
    Pin("M9 4h6l-1 6 3 3H7l3-3zM12 13v7"),
    Share("M12 15V4M8 8l4-4 4 4M5 12v6.500A1.500 1.500 0 0 0 6.500 20h11a1.500 1.500 0 0 0 1.500-1.500V12"),
    Down("M6 9l6 6 6-6"),
    Right("M9 6l6 6-6 6"),
    Back("M19 12H5M11 6l-6 6 6 6"),
    Shuffle("M4 7h3l10 10h3M17 14l3 3-3 3M4 17h3l3-3M14 10l3-3h3M17 4l3 3-3 3"),
    Repeat("M5 11V8.500A1.500 1.500 0 0 1 6.500 7H18M15 4l3 3-3 3M19 13v2.500a1.500 1.500 0 0 1-1.500 1.500H6M9 20l-3-3 3-3"),
    RepeatOne("M5 11V8.500A1.500 1.500 0 0 1 6.500 7H18M15 4l3 3-3 3M19 13v2.500a1.500 1.500 0 0 1-1.500 1.500H6M9 20l-3-3 3-3M11 10.500l1.500-1V14"),
    Handle("M5 9.500h14M5 14.500h14"),
    Grid("M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z"),
    Rows("M8.500 6H20M8.500 12H20M8.500 18H20M4 6h.010M4 12h.010M4 18h.010"),
    Plus("M12 5v14M5 12h14"),
    Switch("M4 9h14M15 5.500 18.500 9 15 12.500M20 16H6M9 12.500 5.500 16 9 19.500"),
    General("M4 7h9M17 7h3M4 17h3M11 17h9M13 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M7 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0"),
    Playback("M8 5.500v13l11-6.500z"),
    Lock("M6 11h12v9H6zM8.500 11V8a3.500 3.500 0 0 1 7 0v3"),
    Spark("M12 4l1.800 6.200L20 12l-6.200 1.800L12 20l-1.800-6.200L4 12l6.200-1.800z"),
    Bell("M6 16.500V11a6 6 0 0 1 12 0v5.500l1.500 1.500h-15zM10 20.500h4"),
    Globe("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M4 12h16M12 4c-5 5-5 11 0 16M12 4c5 5 5 11 0 16"),
    Crown("M4 8l4 4 4-6 4 6 4-4-1.500 10.500h-13z"),
    Moon("M19.500 14A8 8 0 0 1 10 4.500a8 8 0 1 0 9.500 9.500z"),
    Help("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M9.700 9.700a2.300 2.300 0 1 1 3.300 2.200c-.700.400-1 .800-1 1.600M12 16v.010"),
    Note("M5 17a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0M14 15a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0M10 17V6l9-2v11"),
    Chart("M4 16l5-5 4 4 7-8M15 7h5v5"),
    Mood("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M8.500 14a4 4 0 0 0 7 0M9 9.500v.010M15 9.500v.010"),
    Podcast("M10 10a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M8 14a5.500 5.500 0 1 1 8 0M12 13v7M6 17a8.500 8.500 0 1 1 12 0"),
    Copy("M9.5 8h9A1.5 1.5 0 0 1 20 9.500v9a1.5 1.5 0 0 1-1.500 1.500h-9A1.5 1.5 0 0 1 8 18.500v-9A1.5 1.5 0 0 1 9.500 8zM16 8V5.500A1.500 1.500 0 0 0 14.500 4h-9A1.500 1.500 0 0 0 4 5.500v9A1.500 1.500 0 0 0 5.500 16H8"),
    Check("M5 12.500l4.500 4.500L19 7.500"),
    Site("M13 4h7v7M20 4l-9 9M18 14v6H4V6h6"),
    Settings("M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0M12 3.500v3M12 17.500v3M3.500 12h3M17.500 12h3M6 6l2.100 2.100M15.900 15.900 18 18M6 18l2.100-2.100M15.900 8.100 18 6"),
    Phone("M7 3h10v18H7zM10.500 18h3"),
    Speaker("M4 10v4h3.500L12 18V6L7.500 10zM15 9.500a4 4 0 0 1 0 5M17.500 7a7.500 7.500 0 0 1 0 10"),
    Flag("M6 21V4.500h11l-2 4 2 4H6"),
    Edit("M4 20l1-4L16.500 4.500l3 3L8 19zM14 7l3 3"),
    Minus("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M8.500 12h7"),
    Trash("M5 7h14M9.500 7V4.500h5V7M7 7l.800 13h8.400L17 7M10.500 10.500v6M13.500 10.500v6"),
    Refresh("M19 9a7.500 7.500 0 1 0 .500 5M19.500 4.500V9H15"),
    Warning("M12 4.500 21 19.500H3zM12 10v4.500M12 17v.010"),
    Close("M6 6l12 12M18 6 6 18"),
    Captions("M4 6h16v12H4zM10.500 10.500a2 2 0 1 0 0 3M17 10.500a2 2 0 1 0 0 3"),
    Full("M9 4H4v5M15 4h5v5M9 20H4v-5M15 20h5v-5"),
    MoveTop("M12 20V9M8 13l4-4 4 4M5 4.500h14"),
    Stats("M5 19.500V12M10 19.500V7M15 19.500v-5M20 19.500V4.500"),
    Rewind("M5 9a8 8 0 1 1-1 5M5 4.500V9h4.500M10 10.500V15M13 15h2.300a1.300 1.300 0 0 0 0-2.600H13v-1.900h3"),
    Forward("M19 9a8 8 0 1 0 1 5M19 4.500V9h-4.500M9 10.500V15M12 15h2.300a1.300 1.300 0 0 0 0-2.600H12v-1.900h3"),
    Send("M4 12 20 4.500 15 20l-3.500-6.500zM11.500 13.500 20 4.500"),
    Code("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2.500v2.500H14zM18 18h2v2h-2zM18 14h2M14 20h1"),
    Picture("M4 5h16v14H4zM4 16l5-5 4 4 2-2 5 4M14.3 9a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0 -2.4 0"),
    Microphone("M12 4a2.500 2.500 0 0 1 2.500 2.500v5a2.500 2.500 0 0 1-5 0v-5A2.500 2.500 0 0 1 12 4zM6.500 11.500a5.500 5.500 0 0 0 11 0M12 17v3.500")
}

/** Draws an icon. [filled] crosses from the line to a tinted or solid body and is read while drawing. */
@Composable internal fun Mark(symbol: Symbol, color: Color = ink, side: Int = 24, filled: () -> Float = { 0f }, body: Float = 1f) =
    Mark(symbol, { color }, side, filled, body)

/** The same icon with a [tint] that is read while drawing, so a color can cross without building anything again. */
@Composable internal fun Mark(symbol: Symbol, tint: () -> Color, side: Int, filled: () -> Float, body: Float) {
    val path = remember(symbol) { androidx.core.graphics.PathParser.createPathFromPathData(symbol.outline).asComposePath() }
    Canvas(Modifier.size(side.dp)) {
        scale(size.width / 24f, size.height / 24f, androidx.compose.ui.geometry.Offset.Zero) {
            val color = tint()
            val level = if (symbol.solid) 1f else filled()
            if (level > 0f) drawPath(path, color, alpha = level * (if (symbol.solid) 1f else body))
            drawPath(path, color, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** An icon button. It gives a little under the finger and answers on touch down. */
@Composable internal fun Tool(symbol: Symbol, label: String = symbol.name, modifier: Modifier = Modifier, tint: Color = ink,
                               side: Int = 22, enabled: Boolean = true, filled: Boolean = false, press: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (down) .88f else 1f, Motion.press(), label = "press")
    val fill = animateFloatAsState(if (filled) 1f else 0f, Motion.quick(), label = "fill")
    Box(modifier.size(44.dp).clip(CircleShape).semantics { contentDescription = label }
        .clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = press)
        .graphicsLayer { alpha = if (enabled) 1f else .4f; scaleX = scale.value; scaleY = scale.value }, Alignment.Center) {
        Mark(symbol, tint, side, { fill.value })
    }
}
