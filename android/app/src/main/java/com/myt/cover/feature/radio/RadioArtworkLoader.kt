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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** 电台正在播放封面加载：内存 LruCache + 磁盘按 URL 哈希缓存，网络取图从 ui/RadioArtwork 收口到 feature 层。 */
internal object RadioArtworkLoader {
    private const val MAX_DISK_FILES = 240
    private const val DISK_FILE_PREFIX = "radio-art-"
    /** 失败台标在内存中记住 10 分钟，避免列表滚动 / 重组时对同一失效地址反复发请求。 */
    private const val FAILURE_TTL_MS = 10 * 60 * 1000L
    private const val MAX_FAILURES = 512
    /** 电台宫格滚动时会同时请求多张台标；限制并发避免挤占在播封面与接口请求。 */
    private val networkGate = Semaphore(6)
    private val failures = ConcurrentHashMap<String, Long>()

    private val cache = object : LruCache<String, ImageBitmap>(RadioArtworkSizing.MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            RadioArtworkSizing.bitmapBytes(value.width, value.height)
    }

    @Volatile
    private var diskDir: File? = null

    /** 由 AppViewModel 在进程启动时调用；目录不可写时静默退回纯内存缓存。 */
    fun initDisk(dir: File) {
        val target = File(dir, "radio-artwork")
        runCatching {
            if (!target.exists()) target.mkdirs()
        }
        diskDir = target.takeIf { it.isDirectory && it.canWrite() }
        runCatching { pruneDisk(target) }
    }

    fun safeUrl(url: String?): String? = url?.takeIf { RadioNowPlayingRules.isHttpsUrl(it) }

    fun peek(url: String?): ImageBitmap? = safeUrl(url)?.let { cache.get(it) }

    /** 系统内存压力时释放内存位图，磁盘缓存保留。 */
    fun trimMemory() {
        cache.evictAll()
    }

    suspend fun load(url: String?): ImageBitmap? {
        val safe = safeUrl(url) ?: return null
        cache.get(safe)?.let { return it }
        if (recentlyFailed(safe)) return null
        val bitmap = try {
            withContext(Dispatchers.IO) {
                networkGate.withPermit {
                    val cached = readDisk(safe)
                    if (cached != null) return@withPermit cached
                    val conn = NetRoute.open(safe, NetKind.COVER).apply {
                        connectTimeout = 8_000
                        readTimeout = 12_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "MyTranscript-Android/0.1")
                        setRequestProperty("Accept", "image/*,*/*;q=0.8")
                        if (safe.contains("cooltv.top")) {
                            setRequestProperty("Referer", "https://cooltv.top/")
                        }
                    }
                    try {
                        if (conn.responseCode !in 200..299) return@withPermit null
                        // 有界读取 + 先读 bounds 再按最长边 256 下采样，避免 3000px 原图 36MB 的 ARGB_8888 峰值。
                        val bytes = BoundedHttp.readBytes(conn, RadioArtworkSizing.MAX_INPUT_BYTES)
                        writeDisk(safe, bytes)
                        decodeBounded(bytes)
                    } finally {
                        conn.disconnect()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        if (bitmap == null) {
            markFailed(safe)
            return null
        }
        failures.remove(safe)
        val image = bitmap.asImageBitmap()
        cache.put(safe, image)
        return image
    }

    private fun recentlyFailed(url: String): Boolean {
        val at = failures[url] ?: return false
        if (System.currentTimeMillis() - at < FAILURE_TTL_MS) return true
        failures.remove(url, at)
        return false
    }

    private fun markFailed(url: String) {
        val now = System.currentTimeMillis()
        failures[url] = now
        if (failures.size > MAX_FAILURES) {
            failures.entries.removeIf { now - it.value >= FAILURE_TTL_MS }
            if (failures.size > MAX_FAILURES) {
                failures.keys.take(failures.size - MAX_FAILURES).forEach { failures.remove(it) }
            }
        }
    }

    private fun diskFile(url: String): File? {
        val dir = diskDir ?: return null
        val digest = runCatching {
            MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        }.getOrNull() ?: return null
        val name = DISK_FILE_PREFIX + digest.joinToString("") { "%02x".format(it) }.take(40) + ".img"
        return File(dir, name)
    }

    private fun readDisk(url: String): Bitmap? {
        val file = diskFile(url) ?: return null
        if (!file.isFile || file.length() <= 0L || file.length() > RadioArtworkSizing.MAX_INPUT_BYTES) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        runCatching { file.setLastModified(System.currentTimeMillis()) }
        return decodeBounded(bytes)
    }

    private fun writeDisk(url: String, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val file = diskFile(url) ?: return
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeBytes(bytes)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeBytes(bytes)
                tmp.delete()
            }
            pruneDisk(file.parentFile ?: return)
        }
    }

    private fun pruneDisk(dir: File) {
        val files = dir.listFiles { f -> f.isFile && (f.name.startsWith(DISK_FILE_PREFIX) || f.name.endsWith(".tmp")) }
            ?.sortedBy { it.lastModified() } ?: return
        if (files.size <= MAX_DISK_FILES) return
        files.take(files.size - MAX_DISK_FILES).forEach { runCatching { it.delete() } }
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