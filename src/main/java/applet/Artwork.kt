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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class Artwork {
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val downloads = Semaphore(4)
    private suspend fun load(address: String): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(address)?.let { return@withContext it }
        if (address.isBlank()) return@withContext null
        downloads.withPermit {
            cache.get(address)?.let { return@withPermit it }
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
                        ensureActive()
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
                while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 512)
                    opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
                val image = BitmapFactory.decodeByteArray(buffer, 0, count, opts)
                ensureActive()
                image?.also { it.prepareToDraw(); cache.put(address, it) }
            } finally { http.disconnect() }
        }
    }

    @Composable fun Cover(address: String, geometry: Modifier = Modifier.size(54.dp)) {
        if (address.startsWith("sample:")) {
            SampleCover(address, geometry)
            return
        }
        val bitmap by key(this, address) {
            produceState(cache.get(address)) {
                if (value == null) {
                    try { value = load(address) } catch (_: java.io.IOException) { }
                }
            }
        }
        Box(geometry.clip(RoundedCornerShape(8.dp)).background(surface), Alignment.Center) {
            val cover = bitmap
            if (cover == null) Label("♪", size = 24, color = accent)
            else Image(cover.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
