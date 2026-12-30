package com.myt.cover.playback

import com.myt.cover.data.RadioLyricLine
import com.myt.cover.data.RadioLyricsRules
import com.myt.cover.data.RadioLyricsVersion
import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioStation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 电台在播歌曲的息屏歌词控制器：
 * - 仅在「模块开启 + 小米 HyperOS + 通知权限 + 电台播放中 + 有曲目元数据」时运行；
 * - 换歌时拉取一次 LRCLIB 歌词并缓存，按首次观测时间推进时间轴；
 * - 只在当前行 / 下一行变化时刷新 Focus 通知，暂停或离开电台即取消通知。
 */
class XiaomiFocusLyricController(
    private val scope: CoroutineScope,
    private val moduleEnabled: () -> Boolean,
    private val currentStation: () -> RadioStation?,
    private val currentNowPlaying: () -> RadioNowPlaying?,
    private val isPlaying: () -> Boolean,
    private val fetchVersions: (artist: String, title: String) -> List<RadioLyricsVersion>,
    private val sink: XiaomiFocusLyricSink,
    /** 当前展示的歌词帧（清空时为 null）；用于把歌词同步到系统媒体卡片（锁屏）。 */
    private val onFrame: (XiaomiFocusLyricFrame?) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val pollMs: Long = 500L,
) {
    private data class CachedLyrics(val lines: List<RadioLyricLine>, val synced: Boolean)

    private val lock = Any()
    private var job: Job? = null
    @Volatile private var generation = 0L
    private val cache = object : LinkedHashMap<String, CachedLyrics>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedLyrics>?): Boolean = size > 6
    }

    /** 播放状态 / 电台元数据 / 模块开关变化时调用；可重复调用，幂等。 */
    fun onStateChanged() {
        val station = currentStation()
        val np = currentNowPlaying()
        val shouldRun = moduleEnabled() && sink.isAvailable() &&
            station != null && np != null && np.title.isNotBlank()
        if (shouldRun) ensureRunning() else stop()
    }

    private fun ensureRunning() {
        synchronized(lock) {
            if (job?.isActive == true) return
            val gen = ++generation
            job = scope.launch(ioDispatcher) { runLoop(gen) }
        }
    }

    private fun stop() {
        val gen: Long
        val old: Job?
        synchronized(lock) {
            gen = ++generation
            old = job
            job = null
        }
        old?.cancel()
        scope.launch(ioDispatcher) {
            if (gen == generation) runCatching { sink.cancel() }
        }
    }

    private suspend fun runLoop(gen: Long) {
        var lastTrackKey: String? = null
        var anchorAt = 0L
        var lastSignature: String? = null
        var published = false
        var reportedFrame: XiaomiFocusLyricFrame? = null

        fun clearNotification() {
            if (published) runCatching { sink.cancel() }
            published = false
            lastSignature = null
            if (reportedFrame != null) {
                reportedFrame = null
                runCatching { onFrame(null) }
            }
        }

        while (currentCoroutineContext().isActive && gen == generation) {
            val station = currentStation()
            val np = currentNowPlaying()
            if (!moduleEnabled() || !sink.isAvailable() || station == null || np == null || np.title.isBlank()) {
                clearNotification()
                lastTrackKey = null
                delay(pollMs)
                continue
            }
            if (!isPlaying()) {
                clearNotification()
                delay(pollMs)
                continue
            }
            val trackKey = "${station.id}|${np.artist}|${np.title}"
            if (trackKey != lastTrackKey) {
                lastTrackKey = trackKey
                anchorAt = np.fetchedAt.takeIf { it > 0L } ?: now()
                clearNotification()
            }
            var entry = cache[trackKey]
            if (entry == null) {
                val versions = runCatching { fetchVersions(np.artist, np.title) }.getOrDefault(emptyList())
                val picked = versions.getOrNull(RadioLyricsRules.preferredVersionIndex(versions))?.lyrics
                entry = if (picked == null || picked.lines.isEmpty()) {
                    CachedLyrics(emptyList(), synced = true)
                } else {
                    CachedLyrics(picked.lines, picked.synced)
                }
                cache[trackKey] = entry
            }
            if (entry.lines.isEmpty()) {
                clearNotification()
                delay(pollMs)
                continue
            }
            val posMs = (now() - anchorAt).coerceAtLeast(0L) + station.lyricsOffsetMs
            val frame = XiaomiFocusLyricRules.frameFor(
                lines = entry.lines,
                synced = entry.synced,
                positionMs = posMs,
                trackTitle = np.title,
                artist = np.artist,
                stationName = station.name,
            )
            if (frame == null) {
                clearNotification()
                delay(pollMs)
                continue
            }
            val signature = listOf(
                frame.currentLine, frame.nextLine, frame.aodTitle, np.title, np.artist, station.name,
            ).joinToString("|")
            if (signature != lastSignature) {
                val ok = runCatching { sink.publish(frame) }.getOrDefault(false)
                published = ok
                lastSignature = if (ok) signature else null
                if (ok) {
                    reportedFrame = frame
                    runCatching { onFrame(frame) }
                }
            }
            delay(pollMs)
        }
    }
}