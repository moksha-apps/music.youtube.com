package applet

import androidx.activity.ComponentDialog
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

// Isolated artwork and typography sample. No Session, profile or live player.
@Composable internal fun SampleCover(address: String, modifier: Modifier) {
    val hue = listOf(0xff274588, 0xffee684d, 0xff865dba, 0xff197161, 0xffcc9b41)[address.last().digitToIntOrNull()?.rem(5) ?: 0]
    Canvas(modifier.clip(RoundedCornerShape(6.dp)).background(Color(hue))) {
        val unit = size.width
        val offset = Offset(unit * .65f, unit * .4f)
        drawCircle(Color(0xffffd3a8), unit * .27f, offset)
        repeat(8) { i ->
            drawLine(Color(0xff16172a), Offset(0f, unit * (.27f + i * .1f)),
                Offset(unit, unit * (.69f + i * .035f)), unit * .032f)
        }
    }
}

internal fun previewMusic(host: MainActivity, large: Boolean = true) {
    val sample = ComponentDialog(host, android.R.style.Theme_Material_NoActionBar)
    val view = ComposeView(sample.context)
    fun render(name: String) {
        view.postDelayed({
            if (!sample.isShowing || view.width == 0) return@postDelayed
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            val out = java.io.File(host.cacheDir, "fiction-$name.png")
            kotlin.concurrent.thread {
                try { out.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
                catch (_: java.io.IOException) { }
                finally { bitmap.recycle() }
            }
        }, 800)
    }
    view.setContent {
        val density = androidx.compose.ui.platform.LocalDensity.current
        CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
            androidx.compose.ui.unit.Density(density.density, if (large) 1.45f else 1f)) {
        Themed(Night) {
            val artwork = remember { Artwork() }
            val rows = remember {
                listOf("Night Crossing", "Daylight Radio", "Nocturne for a Rainy Morning", "Colour Theory",
                    "Far from Here", "All the Small Hours", "Low Light").mapIndexed { index, title ->
                    JSONObject().put("path","/watch?v=example123$index").put("title", title).put("image", "sample:$index")
                        .put("subtitle", listOf("North Quay", "August Echo", "Mira Park")[index % 3])
                }
            }
            var expanded by remember { mutableStateOf(false) }
            val song = Track("example1230","Night Crossing","North Quay",large,106,257,false,false,
                setOf("next","previous","audio","video"),"audio",listOf("Lyrics","Related"),60,false,"Repeat one","Shuffle on","sample:0")
            LaunchedEffect(expanded) { render(if (expanded) "playing" else "music") }
            if (expanded) PlayingScreen(artwork,song,"",{expanded=false},{},{},{},{})
            else Column(Modifier.fillMaxSize().background(paper).safeDrawingPadding()) {
                MusicHeader("Music", { sample.dismiss() }) {}
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (name in listOf("Charts", "New releases", "Moods", "Podcasts", "History")) Category(name) {}
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=14.dp)) {
                    Highlights(artwork, rows.take(3),song,{}) { expanded = true }
                    Column(Modifier.padding(horizontal=14.dp)) {
                    Label("Quick picks", Modifier.padding(top = 18.dp, bottom = 10.dp), 21, weight = FontWeight.Bold)
                    rows.drop(3).forEach { MusicRow(it, artwork, "Play", true, false, {}) {} }
                    }
                }
                CompactPlayer(artwork,song,{expanded=true},{},{})
                MusicTabs("/", {})
            }
        }
    }
    }
    sample.setContentView(view)
    sample.show()
}
