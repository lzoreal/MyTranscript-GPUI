package com.myt.cover.feature.playback

import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.TranscriptUiState
import com.myt.cover.playback.PlaybackUiState
import com.myt.cover.subtitle.FloatingSubtitleBus
import com.myt.cover.subtitle.FloatingSubtitleText

/** 文字稿/悬浮字幕模块开关与悬浮窗服务状态。 */
data class FloatingSubtitleState(
    val transcriptModule: Boolean = true,
    val floatModule: Boolean = false,
    val serviceStarted: Boolean = false,
)

interface FloatingSubtitlePrefs {
    var moduleTranscript: Boolean
    var moduleFloat: Boolean
}

interface FloatingSubtitleGateway {
    fun canDrawOverlays(): Boolean
    fun startService()
    fun stopService()
}

class FloatingSubtitleController(
    private val gateway: FloatingSubtitleGateway,
    private val prefs: FloatingSubtitlePrefs,
    private val playbackState: () -> PlaybackUiState,
    private val episodeById: (String) -> Episode?,
    private val currentEpisode: () -> Episode?,
    private val showNameOf: (String) -> String,
    private val transcriptEpisodeId: () -> String?,
    private val transcriptState: () -> TranscriptUiState,
    private val transcriptLines: (String) -> List<TranscriptLine>,
    private val ensureTranscript: (String) -> Unit,
    private val elapsedSec: (Episode) -> Double,
    private val bilingual: () -> Boolean,
    private val toast: (String) -> Unit,
    private val onChange: (FloatingSubtitleState) -> Unit,
    initial: FloatingSubtitleState = FloatingSubtitleState(
        transcriptModule = prefs.moduleTranscript,
        floatModule = prefs.moduleFloat,
    ),
) {
    var state: FloatingSubtitleState = initial
        private set

    private fun emit(next: FloatingSubtitleState) {
        state = next
        onChange(next)
    }

    /** 供后台线程预先查询悬浮窗权限，避免主线程 binder IPC。 */
    fun canDrawOverlay(): Boolean = gateway.canDrawOverlays()

    /** 启动时校正：悬浮字幕需文字稿模块 + 悬浮窗权限，不满足则关掉并落盘。 */
    fun sanitizeOnBoot(overlayGranted: Boolean = gateway.canDrawOverlays()) {
        if (state.floatModule && (!state.transcriptModule || !overlayGranted)) {
            prefs.moduleFloat = false
            emit(state.copy(floatModule = false))
        }
    }

    fun applyTranscriptModule(value: Boolean) {
        prefs.moduleTranscript = value
        emit(state.copy(transcriptModule = value))
        if (!value && state.floatModule) {
            applyFloatModule(false)
            toast("文字稿与字幕已关闭，悬浮字幕也一并关闭")
        } else {
            toast(if (value) "文字稿与字幕已开启" else "文字稿与字幕已关闭，相关入口不再显示")
        }
    }

    /** 悬浮字幕开关：需文字稿模块 + 系统悬浮窗权限；开关立即启停前台服务，不落假开关。 */
    fun applyFloatModule(value: Boolean) {
        if (value) {
            if (!state.transcriptModule) {
                prefs.moduleFloat = false
                emit(state.copy(floatModule = false))
                toast("请先开启文字稿与字幕模块")
                return
            }
            if (!gateway.canDrawOverlays()) {
                prefs.moduleFloat = false
                emit(state.copy(floatModule = false))
                toast("未授予“显示在其他应用上层”权限，悬浮字幕未开启")
                return
            }
        }
        prefs.moduleFloat = value
        emit(state.copy(floatModule = value))
        if (value) {
            val playback = playbackState()
            if (playback.isPlaying && !playback.ended) {
                val ep = playback.currentMediaId?.let { episodeById(it) } ?: currentEpisode()
                if (ep != null && !(transcriptEpisodeId() == ep.id && transcriptState() is TranscriptUiState.Ready)) {
                    ensureTranscript(ep.id)
                }
            }
            syncService()
            if (state.serviceStarted) tick()
            toast("悬浮字幕已开启：开始播放后显示悬浮窗，暂停时自动收起")
        } else {
            emit(state.copy(serviceStarted = false))
            gateway.stopService()
            FloatingSubtitleBus.reset()
            toast("悬浮字幕已关闭")
        }
    }

    /** 悬浮字幕 FGS 仅在「开关开启 + 正在播放 + 有悬浮窗权限」时驻留；暂停/停止即关闭服务与悬浮窗。 */
    fun syncService() {
        val playing = playbackState().let { it.connected && it.isPlaying && !it.ended }
        val wanted = state.floatModule && state.transcriptModule && playing && gateway.canDrawOverlays()
        if (wanted) {
            if (!state.serviceStarted) {
                emit(state.copy(serviceStarted = true))
                gateway.startService()
            }
        } else if (state.serviceStarted) {
            emit(state.copy(serviceStarted = false))
            gateway.stopService()
            if (!state.floatModule) FloatingSubtitleBus.reset()
        }
    }

    fun tick() {
        if (!state.floatModule || !state.serviceStarted) return
        val playback = playbackState()
        val ep = playback.currentMediaId?.let { episodeById(it) } ?: currentEpisode()
        if (ep == null) {
            FloatingSubtitleBus.publish("", "还没有正在播放的单集", "", "")
            return
        }
        val showName = showNameOf(ep.showId)
        val header = listOf(showName, ep.title).filter { it.isNotBlank() }.joinToString(" · ")
        val sameEpisode = transcriptEpisodeId() == ep.id
        val lines = if (sameEpisode) transcriptLines(ep.id) else emptyList()
        if (lines.isEmpty()) {
            if (!sameEpisode) ensureTranscript(ep.id)
            val msg = when {
                sameEpisode && transcriptState() is TranscriptUiState.Loading -> "正在加载文字稿…"
                sameEpisode && transcriptState() is TranscriptUiState.Error -> "这一集文字稿加载失败"
                else -> "等待播放…"
            }
            val footer = if (playback.isPlaying && playback.currentMediaId == ep.id) "播放中" else ""
            FloatingSubtitleBus.publish(header, msg, "", footer)
            return
        }
        val timeSec = if (playback.currentMediaId == ep.id) playback.positionMs / 1000.0 else elapsedSec(ep)
        val composed = FloatingSubtitleText.compose(lines, timeSec, bilingual())
        if (composed == null) {
            FloatingSubtitleBus.publish(header, "等待播放…", "", "")
        } else {
            FloatingSubtitleBus.publish(header, composed.primary, composed.secondary, composed.footer)
        }
    }

    fun stopService() {
        if (state.serviceStarted) emit(state.copy(serviceStarted = false))
        runCatching { gateway.stopService() }
    }
}