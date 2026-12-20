package com.myt.cover.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 本地封面解码与缓存：15 张 400×400 JPEG 一次解码约 9.6 MB，LruCache 只保留最近用到的封面。
 * 全部在 IO 线程解码，避免封面墙拖动时在主线程读盘。
 */
class CoverRepository(private val context: Context) {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    private val tintCache = ConcurrentHashMap<String, TintPair>()

    fun peek(id: String): ImageBitmap? = cache.get(id)

    /** 已算好的封面染色（同步读，供首帧避免闪烁）。 */
    fun peekTint(id: String): TintPair? = tintCache[id]

    /** 从封面缩略图自动取色；无封面或不适合取色时返回 null，由调用方回退静态色。 */
    suspend fun tint(id: String): TintPair? {
        tintCache[id]?.let { return it }
        return withContext(Dispatchers.IO) {
            tintCache[id]?.let { return@withContext it }
            val pair = runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                val bitmap = context.assets.open("covers/$id.jpg").use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                } ?: return@runCatching null
                try {
                    val w = bitmap.width
                    val h = bitmap.height
                    if (w <= 0 || h <= 0) return@runCatching null
                    val pixels = IntArray(w * h)
                    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                    CoverTint.extract(pixels, w, h)
                } finally {
                    bitmap.recycle()
                }
            }.getOrNull() ?: return@withContext null
            tintCache[id] = pair
            pair
        }
    }

    suspend fun load(id: String): ImageBitmap? {
        cache.get(id)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.get(id)?.let { return@withContext it }
            val bitmap = runCatching {
                context.assets.open("covers/$id.jpg").use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull() ?: return@withContext null
            val image = bitmap.asImageBitmap()
            cache.put(id, image)
            image
        }
    }
}
