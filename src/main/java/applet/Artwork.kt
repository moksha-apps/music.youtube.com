package applet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class Artwork {
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val downloads = Semaphore(4)
    // Avoid retaining an unbounded table of locks or launching work beyond
    // the requesting composition. Recheck the cache after the previous load.
    private val gates = Array(32) { Mutex() }

    private suspend fun load(address: String, key: String, edge: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (address.isBlank()) return@withContext null
        gates[key.hashCode() and 31].withLock {
            cache.get(key) ?: fetch(address, key, edge)
        }
    }

    private suspend fun fetch(address: String, key: String, edge: Int): Bitmap? =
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
                val longest = maxOf(opts.outWidth, opts.outHeight)
                opts.inSampleSize = 1
                while (longest / (2 * opts.inSampleSize) >= edge) opts.inSampleSize *= 2
                val sampled = longest / opts.inSampleSize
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

    @Composable fun Cover(address: String, geometry: Modifier = Modifier.size(54.dp), expanded: Boolean = false) {
        val edge = if (expanded) with(androidx.compose.ui.platform.LocalDensity.current) {
            360.dp.roundToPx().coerceIn(512, 1024)
        } else 512
        val cacheKey = "$edge:$address"
        val bitmap by key(this, cacheKey) {
            produceState(cache.get(cacheKey)) {
                if (value == null) {
                    try { value = load(address, cacheKey, edge) } catch (_: java.io.IOException) { }
                }
            }
        }
        Box(geometry.clip(RoundedCornerShape(Corner)).background(fog), Alignment.Center) {
            // The picture fades over its placeholder, so a late cover never pops.
            androidx.compose.animation.Crossfade(bitmap, animationSpec = Motion.quick(), label = "cover") { cover ->
                if (cover != null) Image(cover.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}
