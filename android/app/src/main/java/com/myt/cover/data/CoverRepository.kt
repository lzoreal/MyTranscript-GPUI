package com.myt.cover.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 本地封面解码与缓存：15 张 400×400 JPEG 一次解码约 9.6 MB，LruCache 只保留最近用到的封面。
 * 全部在 IO 线程解码，避免封面墙拖动时在主线程读盘。
 */
class CoverRepository(private val context: Context) {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    fun peek(id: String): ImageBitmap? = cache.get(id)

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
