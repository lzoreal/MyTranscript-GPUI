package com.myt.cover.feature.library

import android.os.SystemClock
import com.myt.cover.model.Episode
import com.myt.cover.playback.LastPlayed
import com.myt.cover.playback.ListenLog
import com.myt.cover.playback.ListenLogCodec
import com.myt.cover.playback.ListenLogRules
import com.myt.cover.playback.PlaybackUiState

interface ListenStatsPrefs {
    var listenLogJson: String
    /** 可选异步编码落盘；返回 true 表示实现已接管，调用方无需在主线程编码。 */
    fun saveListenLogAsync(log: ListenLog): Boolean = false
}

/**
 * 收听统计域：按 500ms tick 聚合真实播放时长，每 1s 或切集/暂停时贴回 ListenLog 状态并落盘。
 * 迁自 AppViewModel#tickListenLog/flushListenLogPending/persistListenLog，时钟可注入便于单测。
 */
class ListenStatsController(
    private val prefs: ListenStatsPrefs,
    private val episodeById: (String) -> Episode?,
    private val showNameOf: (String) -> String,
    private val playbackState: () -> PlaybackUiState,
    private val onChange: (ListenLog) -> Unit,
    initial: ListenLog = ListenLog(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val elapsed: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private var log: ListenLog = initial
    private var lastListenTickAt = 0L
    private var dirty = false
    private var pendingMs = 0L
    private var pendingShowId = ""
    private var pendingShowName = ""
    private var pendingEpId = ""
    private var pendingEpTitle = ""
    private var pendingPosMs = 0L
    private var pendingDurMs = 0L
    private var logUiAt = 0L
    private var pruneDay = ""

    fun restore(value: ListenLog) {
        log = value
        emit()
    }

    fun markRead(episodeId: String) {
        log = log.recordRead(episodeId, nowMs())
        dirty = true
        persist()
    }

    /** 真实播放时长按 500ms tick 累加到待写缓冲，每 1s 或切集/暂停时再贴回 ListenLog 状态。 */
    fun tick() {
        val state = playbackState()
        val now = elapsed()
        val ep = state.currentMediaId?.let(episodeById)
        if (state.connected && state.isPlaying && !state.ended && ep != null) {
            val delta = if (lastListenTickAt > 0L) (now - lastListenTickAt).coerceIn(0L, 1_200L) else 0L
            lastListenTickAt = now
            val duration = (state.durationMs.takeIf { it > 0L } ?: (ep.durationSec * 1000L)).coerceAtLeast(0L)
            val pos = (if (state.ended) duration else state.positionMs).coerceIn(0L, duration)
            if (pendingEpId.isNotEmpty() && pendingEpId != ep.id) flush(nowMs())
            pendingMs += delta
            pendingShowId = ep.showId
            pendingShowName = showNameOf(ep.showId)
            pendingEpId = ep.id
            pendingEpTitle = ep.title
            pendingPosMs = pos
            pendingDurMs = duration
            if (now - logUiAt >= 1_000L || delta <= 0L) flush(nowMs())
        } else {
            lastListenTickAt = 0L
        }
    }

    fun resetTickClock() {
        lastListenTickAt = 0L
    }

    fun flush(nowMs: Long) {
        if (pendingEpId.isEmpty()) return
        val wallNow = if (nowMs > 0L) nowMs else nowMs()
        val dayKey = ListenLogRules.dateKey(wallNow)
        if (dayKey != pruneDay) {
            pruneDay = dayKey
            val pruned = log.pruned(wallNow)
            if (pruned !== log) {
                log = pruned
                emit()
            }
        }
        log = log.recordPlay(
            showId = pendingShowId,
            showName = pendingShowName,
            episodeId = pendingEpId,
            episodeTitle = pendingEpTitle,
            deltaMs = pendingMs,
            positionMs = pendingPosMs,
            durationMs = pendingDurMs,
            nowMs = wallNow,
        )
        emit()
        if (pendingMs > 0L) dirty = true
        pendingMs = 0L
        logUiAt = elapsed()
    }

    /** 手动「标为已听 / 未听」：同步 finished 集合与历史记录位置；进度 Map 由调用方同口径写入 / 清除。 */
    fun setFinished(episode: Episode, played: Boolean) {
        flush(nowMs())
        val wall = nowMs()
        log = if (played) {
            val dur = (episode.durationSec * 1000L).coerceAtLeast(0L)
            val prev = log.last[episode.id]
            log.copy(
                finished = log.finished + (episode.id to wall),
                last = log.last + (
                    episode.id to LastPlayed(
                        episodeId = episode.id,
                        episodeTitle = episode.title.ifBlank { prev?.episodeTitle ?: "" },
                        showId = episode.showId,
                        showName = prev?.showName ?: showNameOf(episode.showId),
                        positionMs = dur,
                        durationMs = dur,
                        atMs = wall,
                    )
                ),
            )
        } else {
            log.copy(
                finished = log.finished - episode.id,
                last = log.last - episode.id,
            )
        }
        dirty = true
        emit()
        persist()
    }

    fun persist() {
        flush(nowMs())
        if (!dirty) return
        dirty = false
        val snapshot = log
        if (!prefs.saveListenLogAsync(snapshot)) prefs.listenLogJson = ListenLogCodec.encode(snapshot)
    }

    fun reset() {
        log = ListenLog()
        dirty = false
        pendingMs = 0L
        pendingEpId = ""
        logUiAt = 0L
        lastListenTickAt = 0L
        pruneDay = ""
        prefs.listenLogJson = ""
        emit()
    }

    private fun emit() = onChange(log)
}