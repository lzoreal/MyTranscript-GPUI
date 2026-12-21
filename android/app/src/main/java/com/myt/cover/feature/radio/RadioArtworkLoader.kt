package com.myt.cover.feature.radio

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.myt.cover.data.NetKind
import com.myt.cover.data.NetRoute
import com.myt.cover.data.RadioNowPlayingRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 电台正在播放封面加载与内存缓存（P2-4）：网络取图从 ui/RadioArtwork 收口到 feature 层。 */
internal object RadioArtworkLoader {
    private val cache = LruCache<String, ImageBitmap>(6)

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
                    conn.inputStream.use { BitmapFactory.decodeStream(it) }
                } finally {
                    conn.disconnect()
                }
            }
        }.getOrNull() ?: return null
        val image = bitmap.asImageBitmap()
        cache.put(safe, image)
        return image
    }
}