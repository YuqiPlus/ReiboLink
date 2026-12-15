package dev.linkcatch.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import dev.linkcatch.app.extract.RemoteMedia
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Short-lived, memory-only thumbnails. No preview is published or added to download history. */
internal class PreviewLoader(session: OkHttpClient) {
    private val client = session.newBuilder()
        .dispatcher(Dispatcher())
        .followRedirects(false)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()
    @Volatile private var closed = false
    private val cache = object : LruCache<Pair<String, Int>, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: Pair<String, Int>, value: Bitmap) = value.allocationByteCount
    }

    fun load(media: RemoteMedia, maxSide: Int): Bitmap? {
        if (closed || media.isVideo) return null
        val side = maxSide.coerceIn(96, 1600)
        val key = media.url to side
        cache.get(key)?.let { return it }
        val thumbnail = media.thumbnailUrl?.takeIf { side <= 600 }
        for (url in (listOfNotNull(thumbnail) + media.urls).distinct()) {
            if (closed || Thread.currentThread().isInterrupted) break
            val result = try {
                read(media, url, side)
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            if (result != null && !closed) {
                cache.put(key, result)
                return result
            }
        }
        return null
    }

    private fun read(media: RemoteMedia, raw: String, side: Int): Bitmap? {
        val url = raw.toHttpUrlOrNull() ?: return null
        val request = Request.Builder().url(url).apply {
            media.headers.forEach { (name, value) -> header(name, value) }
        }.build()
        client.newCall(request).execute().use { response ->
            val body = response.body ?: return null
            if (!response.isSuccessful || body.contentLength() > LIMIT) return null
            val source = body.source()
            if (source.request(LIMIT + 1) || closed) return null
            val bytes = source.readByteArray()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val largest = maxOf(bounds.outWidth, bounds.outHeight)
            if (largest !in 1..65536 || closed) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = 1
                while (largest / inSampleSize > side * 3 / 2) inSampleSize *= 2
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }
    }

    fun close() {
        closed = true
        client.dispatcher.cancelAll()
        cache.evictAll()
    }

    private companion object { const val LIMIT = 8L * 1024 * 1024 }
}
