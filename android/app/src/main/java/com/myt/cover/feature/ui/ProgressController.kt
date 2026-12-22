package com.myt.cover.feature.ui

import android.os.SystemClock
import com.myt.cover.model.Episode
import com.myt.cover.playback.PlaybackUiState

interface ProgressPrefs {
    fun saveProgress(progress: Map<String, Long>)
}

/**
 * 播放进度持久化域：每 1s 刷新 UI、每 5s 落盘，暂停/切集时立即保存；同时触发收听日志落盘。
 * 迁自 AppViewModel#tickProgress/updateProgressFromPlayback，时钟与状态读写均注入。
 */
class ProgressController(
    private val prefs: ProgressPrefs,
    private val episodeById: (String) -> Episode?,
    private val playbackState: () -> PlaybackUiState,
    private val progress: () -> Map<String, Long>,
    private val onProgress: (Map<String, Long>) -> Unit,
    private val persistListenLog: () -> Unit,
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
    /** 增量更新单个单集进度，避免每秒复制整份历史进度 Map。 */
    private val onProgressEntry: ((String, Long) -> Unit)? = null,
) {
    private var lastProgressUiAt = 0L
    private var lastProgressSaveAt = 0L
    private var lastSavedId = ""
    private var lastSavedPos = -1L

    private fun publishProgress(id: String, pos: Long) {
        val entry = onProgressEntry
        if (entry != null) entry(id, pos) else onProgress(progress() + (id to pos))
    }

    /** 仅当切集、或进度变化 ≥1s（含播完夹到全长）时才落盘。 */
    private fun shouldPersist(id: String, pos: Long, duration: Long): Boolean {
        if (id != lastSavedId) return true
        if (pos == lastSavedPos) return false
        return kotlin.math.abs(pos - lastSavedPos) >= PROGRESS_SAVE_MIN_DELTA_MS || pos == duration
    }

    fun tick() {
        val state = playbackState()
        if (!state.connected) return
        val id = state.currentMediaId ?: return
        val ep = episodeById(id) ?: return
        val duration = if (state.durationMs > 0L) state.durationMs else ep.durationSec * 1000L
        val pos = (if (state.ended) duration else state.positionMs).coerceIn(0L, duration)
        if (pos <= 0L) return
        val t = now()
        val changed = (progress()[id] ?: -1L) != pos
        if (state.isPlaying || state.ended) {
            if (t - lastProgressUiAt >= 1_000L) {
                lastProgressUiAt = t
                if (changed) publishProgress(id, pos)
            }
            if (lastProgressSaveAt == 0L) lastProgressSaveAt = t
            if (t - lastProgressSaveAt >= PROGRESS_SAVE_INTERVAL_MS) {
                lastProgressSaveAt = t
                updateFromPlayback(save = true)
            }
        } else if (changed) {
            updateFromPlayback(save = true)
        }
    }

    fun updateFromPlayback(save: Boolean) {
        val state = playbackState()
        val id = state.currentMediaId ?: return
        val ep = episodeById(id) ?: return
        val duration = if (state.durationMs > 0L) state.durationMs else ep.durationSec * 1000L
        val pos = (if (state.ended) duration else state.positionMs).coerceIn(0L, duration)
        if (pos > 0L) {
            val current = progress()
            if ((current[id] ?: -1L) != pos) publishProgress(id, pos)
            if (save && shouldPersist(id, pos, duration)) {
                lastSavedId = id
                lastSavedPos = pos
                prefs.saveProgress(progress())
                persistListenLog()
            }
        }
    }

    companion object {
        /** 播放中进度落盘节流间隔（暂停/切集仍立即写）。 */
        const val PROGRESS_SAVE_INTERVAL_MS = 15_000L
        const val PROGRESS_SAVE_MIN_DELTA_MS = 1_000L
    }
}