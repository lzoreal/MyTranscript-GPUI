package com.myt.cover.feature.musichome

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.myt.cover.data.BoundedHttp
import com.myt.cover.data.NetKind
import com.myt.cover.data.NetRoute
import com.myt.cover.feature.radio.RadioArtworkSizing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * 音乐首页封面加载：内存 LruCache + 磁盘按 URL 哈希缓存。
 * 歌单封面最大显示约 160dp（xxhdpi 约 480px），按最长边 512px 下采样，避免整张 1200px 原图常驻内存。
 */
internal object MusicArtworkLoader {
    private const val MAX_EDGE_PX = 512
    private const val MAX_INPUT_BYTES = 4L * 1024 * 1024
    private const val MAX_CACHE_BYTES = 16 * 1024 * 1024
    private const val MAX_DISK_FILES = 360
    private const val DISK_FILE_PREFIX = "music-art-"
    private const val FAILURE_TTL_MS = 10 * 60 * 1000L
    private const val MAX_FAILURES = 512
    private val networkGate = Semaphore(6)
    private val failures = ConcurrentHashMap<String, Long>()

    private val cache = object : LruCache<String, ImageBitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            RadioArtworkSizing.bitmapBytes(value.width, value.height)
    }

    @Volatile
    private var diskDir: File? = null

    fun initDisk(dir: File) {
        val target = File(dir, "music-artwork")
        runCatching {
            if (!target.exists()) target.mkdirs()
        }
        diskDir = target.takeIf { it.isDirectory && it.canWrite() }
        runCatching { pruneDisk(target) }
    }

    fun safeUrl(url: String?): String? {
        val text = url?.trim().orEmpty()
        return text.takeIf { it.startsWith("https://") && it.length in 9..2048 }
    }

    fun peek(url: String?): ImageBitmap? = safeUrl(url)?.let { cache.get(it) }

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
                        if (safe.contains("y.qq.com/") || safe.contains("gtimg.cn/")) {
                            setRequestProperty("Referer", "https://y.qq.com/")
                        } else if (safe.contains("music.126.net/") || safe.contains("126.net/")) {
                            setRequestProperty("Referer", "https://music.163.com/")
                        }
                    }
                    try {
                        if (conn.responseCode !in 200..299) return@withPermit null
                        val bytes = BoundedHttp.readBytes(conn, MAX_INPUT_BYTES)
                        writeDisk(safe, bytes)
                        decodeBounded(bytes)
                    } finally {
                        runCatching { conn.disconnect() }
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
        if (!file.isFile || file.length() <= 0L || file.length() > MAX_INPUT_BYTES) return null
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
            inSampleSize = RadioArtworkSizing.sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE_PX)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}
