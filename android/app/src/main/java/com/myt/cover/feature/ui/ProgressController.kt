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
) {
    private var lastProgressUiAt = 0L
    private var lastProgressSaveAt = 0L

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
                if (changed) onProgress(progress() + (id to pos))
            }
            if (t - lastProgressSaveAt >= 5_000L) {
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
            if ((current[id] ?: -1L) != pos) onProgress(current + (id to pos))
            if (save) {
                prefs.saveProgress(progress())
                persistListenLog()
            }
        }
    }
}