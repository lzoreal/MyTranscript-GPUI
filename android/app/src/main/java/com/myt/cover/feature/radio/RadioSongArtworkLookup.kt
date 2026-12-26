package com.myt.cover.feature.radio

import com.myt.cover.data.BoundedHttp
import com.myt.cover.data.NetKind
import com.myt.cover.data.NetRoute
import com.myt.cover.data.RadioSongArtworkRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 在播歌曲封面在线匹配（iTunes Search）：
 * - 只对「台方没给 coverUrl」的歌曲调用；
 * - 内存缓存命中结果（含无结果，避免同一首歌每次轮询都联网）；
 * - 同词在飞去重；切歌竞态由调用方以 (艺人, 歌名) 作为 produceState key 自然丢弃旧结果。
 */
internal object RadioSongArtworkLookup {
    private const val MAX_CACHE = 96
    private val cache = ConcurrentHashMap<String, String>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** 返回 https 的 600×600 封面；未匹配到返回 null。 */
    suspend fun lookup(artist: String?, title: String?): String? {
        val url = RadioSongArtworkRules.searchUrl(artist, title) ?: return null
        cache[url]?.let { return it.ifEmpty { null } }
        val lock = locks.computeIfAbsent(url) { Mutex() }
        try {
            return lock.withLock {
                cache[url]?.let { return@withLock it.ifEmpty { null } }
                val found = runCatching { withContext(Dispatchers.IO) { fetch(url) } }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                if (found != null) {
                    if (cache.size >= MAX_CACHE) {
                        cache.keys.toList().take(cache.size - MAX_CACHE / 2).forEach { cache.remove(it) }
                    }
                    cache[url] = found
                }
                found?.ifEmpty { null }
            }
        } finally {
            if (!lock.isLocked) locks.remove(url, lock)
        }
    }

    private fun fetch(url: String): String? {
        val conn = NetRoute.open(url, NetKind.CATALOG)
        try {
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "MyTranscript-Android/0.1")
            conn.setRequestProperty("Accept", "application/json,*/*")
            if (conn.responseCode !in 200..299) return null
            val body = BoundedHttp.readText(conn, BoundedHttp.MAX_API_BYTES)
            return RadioSongArtworkRules.parseArtwork(body)
        } finally {
            runCatching { conn.disconnect() }
        }
    }
}