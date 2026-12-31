package com.myt.cover.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.myt.cover.model.Show
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection

/**
 * 封面解码、缓存与自动取色。
 * - 内置节目：读 assets/covers/<id>.jpg；
 * - 外部 RSS 节目：按 show.imageUrl 联网下载一次并落到 files/covers/remote-<hash>.img，离线复用；
 * 全部在 IO 线程解码，LruCache 只保留最近用到的封面，避免封面墙拖动时在主线程读盘。
 */
class CoverRepository(private val context: Context) {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }
    // 封面染色缓存有上限：键包含外部源封面 URL，刷新换图会产生新键，不能只增不减。
    private val tintLock = Any()
    private val tintCache = object : LinkedHashMap<String, TintPair>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TintPair>?): Boolean =
            size > MAX_TINT_ENTRIES
    }

    private fun cachedTint(key: String): TintPair? = synchronized(tintLock) { tintCache[key] }

    private fun putTint(key: String, pair: TintPair) {
        synchronized(tintLock) { tintCache[key] = pair }
    }

    private fun removeTint(key: String) {
        synchronized(tintLock) { tintCache.remove(key) }
    }

    private fun clearTintCache() {
        synchronized(tintLock) { tintCache.clear() }
    }

    private val remoteDir: File = File(context.filesDir, "covers")

    /** 目录惰性创建：首次真正写远程封面时才触发磁盘 IO，冷启动构造不做 mkdirs。 */
    private fun ensureRemoteDir() {
        if (!remoteDir.isDirectory) runCatching { remoteDir.mkdirs() }
    }

    fun peek(id: String): ImageBitmap? = cache.get(id)

    fun peek(show: Show): ImageBitmap? = cache.get(coverKey(show))

    /** 外部节目按「节目 id + 封面地址」缓存：同一节目/歌手换封面时不能命中旧图。 */
    private fun coverKey(show: Show): String =
        if (show.external) "${show.id}|${show.imageUrl.trim()}" else show.id

    /** 内置节目直接用原型校色值，不读位图也不采样：换 ROM 取色不会漂移，首帧就有色。 */
    private fun pinnedTint(show: Show): TintPair? =
        if (!show.external && show.c1 != 0L && show.c2 != 0L) {
            CoverTint.ensureReadable(TintPair(show.c1, show.c2))
        } else {
            null
        }

    /** 已算好的封面染色（同步读，供首帧避免闪烁）；外部源把封面 URL 纳入键，换图后不复用旧色。 */
    fun peekTint(show: Show): TintPair? = pinnedTint(show) ?: cachedTint(tintKey(show))

    fun peekTint(id: String): TintPair? = cachedTint(id)

    private fun tintKey(show: Show): String =
        if (show.external) "${show.id}|${show.imageUrl.trim()}" else show.id

    suspend fun load(id: String): ImageBitmap? {
        cache.get(id)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.get(id)?.let { return@withContext it }
            val bitmap = runCatching {
                context.assets.open("covers/$id.jpg").use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull() ?: return@withContext null
            putCover(id, bitmap)
        }
    }

    suspend fun load(show: Show): ImageBitmap? {
        val key = coverKey(show)
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.get(key)?.let { return@withContext it }
            val bitmap = decodeCover(show, null) ?: return@withContext null
            putCover(key, bitmap)
        }
    }

    /** 外部节目从封面缩略图自动取色；内置节目直接返回原型校色值（不阻塞 IO / 不解码封面）。 */
    suspend fun tint(show: Show): TintPair? {
        pinnedTint(show)?.let { return it }
        val key = tintKey(show)
        cachedTint(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            cachedTint(key)?.let { return@withContext it }
            val pair = runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                val bitmap = decodeCover(show, opts) ?: return@runCatching null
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
            putTint(key, pair)
            pair
        }
    }

    /** 兼容仅按 id 调用（内置资产封面）；外部节目请用 tint(Show)。 */
    suspend fun tint(id: String): TintPair? {
        cachedTint(id)?.let { return it }
        return withContext(Dispatchers.IO) {
            cachedTint(id)?.let { return@withContext it }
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
            putTint(id, pair)
            pair
        }
    }

    /** 移除外部 RSS 时清掉对应封面缓存与内存。 */
    fun forgetRemote(show: Show) {
        cache.remove(coverKey(show))
        cache.remove(show.id)
        removeTint(tintKey(show))
        removeTint(show.id)
        remoteCoverFile(show.imageUrl)?.let { runCatching { it.delete() } }
    }

    /** 远程封面临时文件占用（files/covers/remote-*.img）。 */
    fun remoteCacheInfo(): CacheInfo {
        var files = 0
        var bytes = 0L
        remoteDir.listFiles()?.filter { it.isFile && it.name.startsWith("remote-") && !it.name.endsWith(".tmp") }?.forEach {
            files += 1
            bytes += it.length()
        }
        return CacheInfo(files, bytes)
    }

    /** 系统内存压力：只释放位图缓存，保留磁盘缓存与廉价取色表；再次显示时按需重解。 */
    fun trimMemory() {
        cache.evictAll()
    }

    /** 清空远程封面临时文件与内存缓存；下次显示外部节目时按需重新下载。 */
    fun clearRemoteCovers() {
        cache.evictAll()
        clearTintCache()
        remoteDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
    }

    private fun putCover(id: String, bitmap: Bitmap): ImageBitmap {
        val image = bitmap.asImageBitmap()
        cache.put(id, image)
        return image
    }

    private fun decodeCover(show: Show, opts: BitmapFactory.Options?): Bitmap? {
        val asset = runCatching {
            context.assets.open("covers/${show.id}.jpg").use { stream ->
                if (opts != null) BitmapFactory.decodeStream(stream, null, opts) else BitmapFactory.decodeStream(stream)
            }
        }.getOrNull()
        if (asset != null) return asset
        if (!show.external) return null
        val file = ensureRemoteCover(show) ?: return null
        return runCatching {
            // 远程封面原图可能数千像素；按最长边 512 下采样解码，避免整张全分辨率位图常驻堆。
            val opts = opts ?: sampledDecodeOptions(file, COVER_MAX_DECODE_EDGE)
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    private fun sampledDecodeOptions(file: File, maxEdge: Int): BitmapFactory.Options {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w > 0 && h > 0) {
            while (w / sample > maxEdge || h / sample > maxEdge) sample *= 2
        }
        return BitmapFactory.Options().apply {
            inSampleSize = sample
        }
    }

    private fun remoteCoverFile(url: String): File? {
        val clean = url.trim()
        if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) return null
        return File(remoteDir, "remote-${PodcastRss.stableHash(clean, 20)}.img")
    }

    @Synchronized
    private fun ensureRemoteCover(show: Show): File? {
        val file = remoteCoverFile(show.imageUrl) ?: return null
        if (file.isFile && file.length() > 0L) return file
        ensureRemoteDir()
        var conn: HttpURLConnection? = null
        val tmp = File(remoteDir, file.name + ".tmp")
        return try {
            conn = NetRoute.open(show.imageUrl.trim(), NetKind.COVER).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) MyTranscript/0.1")
                setRequestProperty("Accept", "image/avif,image/webp,image/*,*/*;q=0.8")
                // 网易云 / QQ 音乐封面图床做防盗链校验：带来源站 Referer 提高直连成功率（与音乐列表封面加载一致）。
                val host = runCatching { java.net.URI(show.imageUrl.trim()).host.orEmpty().lowercase() }.getOrDefault("")
                when {
                    host.contains("126.net") || host.contains("163.com") ->
                        setRequestProperty("Referer", "https://music.163.com/")
                    host.contains("qq.com") || host.contains("qpic.cn") ->
                        setRequestProperty("Referer", "https://y.qq.com/")
                }
            }
            if (conn.responseCode !in 200..299) return null
            var total = 0L
            conn.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedException("已取消")
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_COVER_BYTES) return null
                        out.write(buf, 0, n)
                    }
                }
            }
            if (total <= 0L) return null
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            file.takeIf { it.isFile && it.length() > 0L }
        } catch (t: Throwable) {
            if (t is InterruptedException) throw t
            null
        } finally {
            runCatching { if (tmp.exists()) tmp.delete() }
            conn?.disconnect()
        }
    }

    companion object {
        /** 远程封面单张上限，避免误抓大图或非图片响应。 */
        const val MAX_TINT_ENTRIES = 512
        const val MAX_COVER_BYTES: Long = 8L * 1024 * 1024
        private const val COVER_MAX_DECODE_EDGE = 512
    }
}
