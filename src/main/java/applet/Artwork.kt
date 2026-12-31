package applet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** How large a cover is drawn. A picture is decoded no larger than that. */
enum class CoverSize { ROW, TILE, FULL }

class Artwork {
    // Room for a few screens of covers, so scrolling back does not load them again.
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).coerceIn(12L * 1024 * 1024, 32L * 1024 * 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val downloads = Semaphore(4)
    // Avoid retaining an unbounded table of locks or launching work beyond
    // the requesting composition. Recheck the cache after the previous load.
    private val gates = Array(32) { Mutex() }

    private suspend fun load(address: String, key: String, edge: Int, whole: Boolean = true): Bitmap? = withContext(Dispatchers.IO) {
        if (address.isBlank()) return@withContext null
        gates[key.hashCode() and 31].withLock {
            cache.get(key) ?: fetch(address, key, edge, whole)
        }
    }

    private suspend fun fetch(address: String, key: String, edge: Int, whole: Boolean): Bitmap? =
        downloads.withPermit {
            val url = URL(address)
            if (url.protocol != "https" || url.port != -1 || url.userInfo != null ||
                url.host !in setOf("lh3.googleusercontent.com", "yt3.googleusercontent.com", "i.ytimg.com", "i9.ytimg.com", "yt3.ggpht.com")) return@withPermit null
            val http = url.openConnection() as HttpsURLConnection
            try {
                http.instanceFollowRedirects = false
                http.useCaches = false
                http.connectTimeout = 4000
                http.readTimeout = 4000
                if (http.responseCode != 200 || http.contentType?.startsWith("image/") != true) return@withPermit null
                val limit = 512 * 1024
                var buffer = ByteArray(16 * 1024)
                var count = 0
                http.inputStream.use { stream ->
                    while (count < limit) {
                        if (count == buffer.size) buffer = buffer.copyOf(buffer.size * 2)
                        currentCoroutineContext().ensureActive()
                        val n = stream.read(buffer, count, buffer.size - count)
                        if (n < 0) break
                        count += n
                    }
                }
                if (count == limit) return@withPermit null
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(buffer, 0, count, opts)
                if (opts.outWidth !in 1..4096 || opts.outHeight !in 1..4096) return@withPermit null
                opts.inJustDecodeBounds = false
                // Rows and tiles crop a wide picture to its shorter side, so that side has to stay sharp.
                val side = if (whole) maxOf(opts.outWidth, opts.outHeight) else minOf(opts.outWidth, opts.outHeight)
                opts.inSampleSize = 1
                while (side / (2 * opts.inSampleSize) >= edge) opts.inSampleSize *= 2
                val sampled = side / opts.inSampleSize
                if (sampled > edge) {
                    opts.inScaled = true
                    opts.inDensity = sampled
                    opts.inTargetDensity = edge
                }
                val image = BitmapFactory.decodeByteArray(buffer, 0, count, opts)
                currentCoroutineContext().ensureActive()
                image?.also { it.prepareToDraw(); cache.put(key, it) }
            } finally { http.disconnect() }
        }

    /** The large cover, for a picture the person asked to save. */
    internal suspend fun picture(address: String): Bitmap? =
        try { load(address, "1024:$address", 1024) } catch (_: java.io.IOException) { null }

    /** The picture at this size, or a larger one that is already here. */
    private fun kept(address: String, size: CoverSize) = CoverSize.entries.drop(size.ordinal).firstNotNullOfOrNull { cache.get("$it:$address") }

    @Composable fun Cover(address: String, geometry: Modifier = Modifier.size(54.dp), size: CoverSize = CoverSize.ROW) {
        val edge = with(androidx.compose.ui.platform.LocalDensity.current) {
            when (size) {
                CoverSize.ROW -> 56.dp.roundToPx().coerceAtLeast(96)
                CoverSize.TILE -> 180.dp.roundToPx().coerceIn(256, 720)
                CoverSize.FULL -> 360.dp.roundToPx().coerceIn(512, 1024)
            }
        }
        // A picture of a covered page waits until the page is seen again. One that is here already is drawn at once.
        val seen = LocalSeen.current
        val bitmap by key(this, address, size) {
            produceState(kept(address, size)) {
                if (value == null) {
                    snapshotFlow { seen() }.first { it }
                    try { value = load(address, "$size:$address", edge, size == CoverSize.FULL) } catch (_: java.io.IOException) { }
                }
            }
        }
        Box(geometry.clip(Square).background(fog), Alignment.Center) {
            // The picture fades over its placeholder, so a late cover never pops. Only the large one fades from song to song.
            if (size == CoverSize.FULL) androidx.compose.animation.Crossfade(bitmap, animationSpec = Motion.quick(), label = "cover") { Picture(it) { 1f } }
            else {
                val level = remember(address) { Animatable(if (bitmap == null) 0f else 1f) }
                LaunchedEffect(level, bitmap != null) { if (bitmap != null && level.value < 1f) { snapshotFlow { seen() }.first { it }; level.animateTo(1f, Motion.quick()) } }
                Picture(bitmap) { level.value }
            }
        }
    }

    @Composable private fun Picture(bitmap: Bitmap?, level: () -> Float) {
        val image = remember(bitmap) { bitmap?.asImageBitmap() } ?: return
        Image(image, null, Modifier.fillMaxSize().graphicsLayer { alpha = level(); compositingStrategy = CompositingStrategy.ModulateAlpha }, contentScale = ContentScale.Crop)
    }
}
