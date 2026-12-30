package applet

import android.content.*
import android.graphics.*
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.*

internal fun Shared.address(timed: Boolean) =
    if (!timed || seconds <= 0) link else link + (if ('?' in link) "&t=" else "?t=") + seconds

/** Copies a link, hands it to another app, or draws it. Nothing is sent from here. */
@Composable internal fun ShareSheet(item: Shared, said: (String) -> Unit, sure: () -> Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val artwork = LocalArtwork.current
    val scope = rememberCoroutineScope()
    var timed by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val link = item.address(timed)
    val copy = { context.copy(link); said("Link copied"); close() }
    SheetTitle("Share “${item.title}”")
    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Cover(item.image, Modifier.size(56.dp))
        Column(Modifier.weight(1f)) {
            // The end tells one link from another, so the middle gives way.
            Label(link.removePrefix("https://"), size = 14, lines = 1, cut = TextOverflow.MiddleEllipsis)
            if (item.detail.isNotEmpty()) Label(item.detail, size = 13, color = muted, lines = 1)
        }
        if (!large()) Action("Copy link", icon = Symbol.Copy, height = 43.dp, action = copy)
    }
    if (large()) Action("Copy link", Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, bottom = 12.dp), icon = Symbol.Copy, height = 43.dp, action = copy)
    Divider()
    if (item.seconds > 0) Column(Modifier.fillMaxWidth().toggleable(timed, role = Role.Checkbox) { timed = it }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = Gutter, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Label("Start at ${timestamp(item.seconds)}", Modifier.weight(1f), weight = FontWeight.Medium)
            CheckBox(timed)
        }
        Divider()
    }
    SheetRow("Send with another app", Symbol.Send) { if (context.send(link)) close() else said("No sharing app available.") }
    val squares = remember(link) { Qr.encode(link) }
    if (squares != null) {
        SheetRow(if (code) "Hide the QR code" else "Show as a QR code", Symbol.Code) { code = !code }
        AnimatedVisibility(code, enter = Motion.open, exit = Motion.close) {
            Box(Modifier.fillMaxWidth().padding(Gutter), Alignment.Center) {
                Canvas(Modifier.size(224.dp).background(Color.White).padding(16.dp).semantics { contentDescription = "QR code for $link" }) {
                    val step = size.width / squares.size
                    squares.forEachIndexed { row, cells -> cells.forEachIndexed { column, on ->
                        if (on) drawRect(Plate, Offset(column * step, row * step), Size(step + .5f, step + .5f))
                    } }
                }
            }
        }
    }
    if (Build.VERSION.SDK_INT >= 29) SheetRow(if (saving) "Saving the picture…" else "Save a picture with the cover", Symbol.Picture, enabled = !saving) {
        saving = true
        scope.launch {
            val cover = artwork.picture(item.image)
            val picture = withContext(Dispatchers.IO) { poster(context, cover, item.title, item.detail) }
            // The account can be gone by now. Then nothing is written outside the app.
            if (!sure()) return@launch
            val saved = withContext(Dispatchers.IO) { context.keep(picture, sure) }
            saving = false
            if (!sure()) return@launch
            said(if (saved != null) "Saved to Pictures" else "Couldn’t save the picture")
            if (saved != null) close()
        }
    }
}

internal fun Context.copy(text: String) =
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("YouTube Music", text))

internal fun Context.send(text: String): Boolean = try {
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    true
} catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }

internal fun Context.send(picture: android.net.Uri): Boolean = try {
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, picture)
        .apply { clipData = android.content.ClipData.newRawUri(null, picture) }
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    true
} catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }

/**
 * A private copy of one picture that only the chosen app may read. It never reaches the gallery.
 * An app can still be reading the copy it was given, so the older ones leave an hour later.
 */
internal fun Context.lend(picture: Bitmap): android.net.Uri? = try {
    sweepShared()
    // Android picks the name, so two pictures made at the same moment are still two files.
    val file = java.io.File.createTempFile("lyrics-", ".png", java.io.File(cacheDir, "shared").apply { mkdirs() })
    if (file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) })
        androidx.core.content.FileProvider.getUriForFile(this, "$packageName.shared", file)
    else { file.delete(); null }
} catch (_: Exception) { null }

// The name this app gives its copies, with the digits Android puts in the middle.
private val lent = Regex("lyrics-\\d+\\.png")

/** Drops shared copies nobody needs any more. Files with any other name are not this app's to delete. */
internal fun Context.sweepShared() {
    val old = System.currentTimeMillis() - 3_600_000
    java.io.File(cacheDir, "shared").listFiles()?.forEach { if (lent.matches(it.name) && it.isFile && it.lastModified() < old) it.delete() }
}

/**
 * Writes one picture to the gallery. Android 10 and later need no permission for that.
 * Android hides it from other apps until it is finished. Without [sure] at that moment it is deleted instead.
 */
internal suspend fun Context.keep(picture: Bitmap, sure: () -> Boolean): android.net.Uri? {
    if (Build.VERSION.SDK_INT < 29) return null
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "youtube-music-${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/YouTube Music")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    var target: android.net.Uri? = null
    var finished = false
    try {
        target = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        val written = contentResolver.openOutputStream(target)?.use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } == true
        // Asking, finishing and noting it are one step on the main thread. The account can't change in between, and a Stop that comes
        // on the way back can't delete a picture that other apps already see.
        if (written) withContext(Dispatchers.Main) {
            if (sure()) finished = contentResolver.update(target, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) > 0
        }
    } catch (stopped: CancellationException) { throw stopped }
    catch (_: Exception) {}
    finally { if (!finished) target?.let { runCatching { contentResolver.delete(it, null, null) } } }
    return target.takeIf { finished }
}

private const val POSTER = 1080
/** Dark enough that cream words stay readable on a white cover. */
internal const val LYRIC_SHADE = 0xc4231a1d

private fun paint(context: Context, font: Int, size: Float, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = ResourcesCompat.getFont(context, font)
    textSize = size
    this.color = color
}
private fun block(text: String, paint: TextPaint, width: Int, lines: Int) =
    StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setMaxLines(lines).setEllipsize(android.text.TextUtils.TruncateAt.END)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.2f).build()
private fun Canvas.put(layout: StaticLayout, x: Float, y: Float) { save(); translate(x, y); layout.draw(this); restore() }

/** The cover on warm paper with the name below it. */
internal fun poster(context: Context, cover: Bitmap?, title: String, detail: String): Bitmap {
    val name = block(title, paint(context, applet.android.R.font.zen_maru_bold, 62f, 0xff22100c.toInt()), POSTER - 160, 2)
    val by = block(detail, paint(context, applet.android.R.font.zen_maru_regular, 40f, 0xff65585e.toInt()), POSTER - 160, 1)
    val result = Bitmap.createBitmap(POSTER, 80 + 920 + 56 + name.height + 16 + by.height + 80, Bitmap.Config.ARGB_8888)
    Canvas(result).apply {
        drawColor(0xfff7f1e6.toInt())
        val frame = Rect(80, 80, 1000, 1000)
        if (cover != null) {
            val edge = minOf(cover.width, cover.height)
            val x = (cover.width - edge) / 2
            val y = (cover.height - edge) / 2
            drawBitmap(cover, Rect(x, y, x + edge, y + edge), frame, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        } else drawRect(frame, Paint().apply { color = 0xffe9e1d1.toInt() })
        put(name, 80f, 1056f)
        put(by, 80f, 1056f + name.height + 16)
    }
    return result
}

/** Up to five lyric lines set large on the darkened cover, with the song named below. */
internal fun lyricCard(context: Context, cover: Bitmap?, lines: List<String>, title: String, artist: String): Bitmap {
    val words = block(lines.joinToString("\n"), paint(context, applet.android.R.font.zen_maru_bold, 68f, 0xfff7f1e6.toInt()), POSTER - 192, 14)
    val by = block("$title · $artist", paint(context, applet.android.R.font.zen_maru_regular, 36f, 0xffecc6a0.toInt()), POSTER - 192, 1)
    val height = maxOf(POSTER, words.height + by.height + 280)
    val result = Bitmap.createBitmap(POSTER, height, Bitmap.Config.ARGB_8888)
    Canvas(result).apply {
        drawColor(0xff231a1d.toInt())
        if (cover != null) {
            // Text longer than a square makes the picture taller. The cover fills it from the middle.
            val scale = maxOf(POSTER / cover.width.toFloat(), height / cover.height.toFloat())
            val wide = cover.width * scale
            val high = cover.height * scale
            drawBitmap(cover, null, RectF((POSTER - wide) / 2, (height - high) / 2, (POSTER + wide) / 2, (height + high) / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            drawColor(LYRIC_SHADE.toInt())
        }
        put(words, 96f, height - 96f - by.height - 40f - words.height)
        put(by, 96f, height - 96f - by.height)
    }
    return result
}
