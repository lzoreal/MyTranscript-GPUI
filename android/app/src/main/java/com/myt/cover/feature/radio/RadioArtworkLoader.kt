package com.myt.cover.feature.radio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.myt.cover.data.BoundedHttp
import com.myt.cover.data.NetKind
import com.myt.cover.data.NetRoute
import com.myt.cover.data.RadioNowPlayingRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 电台正在播放封面加载与内存缓存（P2-4）：网络取图从 ui/RadioArtwork 收口到 feature 层。 */
internal object RadioArtworkLoader {
    private val cache = object : LruCache<String, ImageBitmap>(RadioArtworkSizing.MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            RadioArtworkSizing.bitmapBytes(value.width, value.height)
    }

    fun safeUrl(url: String?): String? = url?.takeIf { RadioNowPlayingRules.isHttpsUrl(it) }

    fun peek(url: String?): ImageBitmap? = safeUrl(url)?.let { cache.get(it) }

    suspend fun load(url: String?): ImageBitmap? {
        val safe = safeUrl(url) ?: return null
        cache.get(safe)?.let { return it }
        val bitmap = runCatching {
            withContext(Dispatchers.IO) {
                val conn = NetRoute.open(safe, NetKind.COVER).apply {
                    connectTimeout = 8_000
                    readTimeout = 12_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "MyTranscript-Android/0.1")
                }
                try {
                    if (conn.responseCode !in 200..299) return@withContext null
                    // 有界读取 + 先读 bounds 再按最长边 256 下采样，避免 3000px 原图 36MB 的 ARGB_8888 峰值。
                    val bytes = BoundedHttp.readBytes(conn, RadioArtworkSizing.MAX_INPUT_BYTES)
                    decodeBounded(bytes)
                } finally {
                    conn.disconnect()
                }
            }
        }.getOrNull() ?: return null
        val image = bitmap.asImageBitmap()
        cache.put(safe, image)
        return image
    }

    private fun decodeBounded(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = RadioArtworkSizing.sampleSize(bounds.outWidth, bounds.outHeight)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}