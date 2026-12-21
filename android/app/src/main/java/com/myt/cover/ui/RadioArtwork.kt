package com.myt.cover.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.myt.cover.data.NetKind
import com.myt.cover.data.NetRoute
import com.myt.cover.data.RadioNowPlayingRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 电台正在播放封面（Radio Paradise 专辑图 / SomaFM 台标）的轻量内存缓存与加载。 */
internal object RadioArtworkCache {
    private val cache = LruCache<String, ImageBitmap>(6)

    fun peek(url: String?): ImageBitmap? = url
        ?.takeIf { RadioNowPlayingRules.isHttpsUrl(it) }
        ?.let { cache.get(it) }

    suspend fun load(url: String?): ImageBitmap? {
        val safe = url?.takeIf { RadioNowPlayingRules.isHttpsUrl(it) } ?: return null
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

@Composable
internal fun rememberRadioArtwork(url: String?): ImageBitmap? {
    val key = url?.takeIf { RadioNowPlayingRules.isHttpsUrl(it) }
    val bitmap by produceState<ImageBitmap?>(initialValue = RadioArtworkCache.peek(key), key1 = key) {
        if (value == null && key != null) value = RadioArtworkCache.load(key)
    }
    return bitmap
}