package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

internal enum class Symbol(val outline: String, val fill: Boolean = false) {
    Home("M3 10L12 3L21 10V21H15V14H9V21H3Z"),
    Explore("M22 12A10 10 0 1 1 2 12A10 10 0 1 1 22 12 M16 8L13.5 13.5L8 16L10.5 10.5Z"),
    Library("M4 4V20 M9 4V20 M14 5L17 4L21 19L18 20Z"),
    Settings("M10 2H14L15 5L17 6L20 5L22 9L20 11V13L22 15L20 19L17 18L15 19L14 22H10L9 19L7 18L4 19L2 15L4 13V11L2 9L4 5L7 6L9 5Z M15.5 12A3.5 3.5 0 1 1 8.5 12A3.5 3.5 0 1 1 15.5 12"),
    Microphone("M9 5A3 3 0 0 1 15 5V11A3 3 0 0 1 9 11Z M5 10V11A7 7 0 0 0 19 11V10 M12 18V22 M9 22H15"),
    Close("M5 5L19 19 M19 5L5 19"),
    Search("M18 10A8 8 0 1 1 2 10A8 8 0 1 1 18 10 M16 16L22 22"),
    Accounts("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12 M15 9A3 3 0 1 1 9 9A3 3 0 1 1 15 9 M6 18Q12 11 18 18"),
    Play("M6 3V21L21 12Z", true),
    Pause("M5 4H10V20H5Z M14 4H19V20H14Z",true),
    Next("M4 4V20L17 12Z M17 4H20V20H17Z",true),
    Previous("M20 4V20L7 12Z M7 4H4V20H7Z",true),
    Collapse("M4 9L12 17L20 9"),
    More("M12 5V5.3 M12 12V12.3 M12 19V19.3"),
    Queue("M3 5H20 M3 11H13 M3 17H11 M16 11V21L22 16Z"),
    Shuffle("M3 6H6C12 6 12 18 18 18H21 M18 15L21 18L18 21 M3 18Q7 18 9 15 M14 9Q16 6 19 6H21 M18 3L21 6L18 9"),
    Playing("M5 10V17 M10 5V20 M15 8V16 M20 11V19"),
    RepeatOne("M4 11V9Q4 6 7 6H20L17 3 M20 6L17 9 M20 13V15Q20 18 17 18H4L7 21 M4 18L7 15 M10.5 11L12.5 9.5V14.5"),
    Repeat("M4 11V9Q4 6 7 6H20L17 3 M20 6L17 9 M20 13V15Q20 18 17 18H4L7 21 M4 18L7 15"),
    Site("M12 5H4V20H19V12 M14 3H21V10 M21 3L11 13"),
    Clock("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12 M12 7V12L15.5 14")
}

@Composable internal fun Mark(symbol: Symbol, color: Color = ink, side: Int = 24) {
    val path = remember(symbol) { androidx.core.graphics.PathParser.createPathFromPathData(symbol.outline).asComposePath() }
    Canvas(Modifier.size(side.dp)) {
        scale(size.width / 24f, size.height / 24f, androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path, color, style = if (symbol.fill) Fill else Stroke(
                width = if (symbol == Symbol.More) 3.6f else 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable internal fun Tool(symbol: Symbol, label: String = symbol.name, large: Boolean = false,
                               tint: Color = ink, press: () -> Unit) {
    // The one large control on a screen — the play button — reads as a warm filled key, dark glyph on peach.
    Box(Modifier.size(if (large) 70.dp else 48.dp).clip(if (large) RoundedCornerShape(Corner) else CircleShape)
        .then(if (large) Modifier.background(Peach) else Modifier)
        .semantics { contentDescription = label }.clickable(role = Role.Button, onClick = press), Alignment.Center) {
        Mark(symbol, if (large) Color(0xff231a1d) else tint, if (large) 32 else 24)
    }
}
