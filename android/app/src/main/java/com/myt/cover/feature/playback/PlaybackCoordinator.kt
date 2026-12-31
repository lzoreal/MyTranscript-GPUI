package com.myt.cover.feature.playback

import com.myt.cover.feature.media.isMediaId
import com.myt.cover.model.Episode
import com.myt.cover.data.RadioStation
import com.myt.cover.model.Show
import com.myt.cover.playback.PlaybackController
import com.myt.cover.playback.PlaybackRules
import com.myt.cover.playback.PlaybackUiState

/** 播放器命令面：Coordinator 只依赖该接口，Android 实现由 AndroidPlaybackCommands 适配。 */
interface PlaybackCommands {
    fun playEpisode(episode: Episode, show: Show?, startMs: Long, speed: Float, url: String?)
    fun playStream(id: String, url: String, title: String, subtitle: String, altUrls: List<String> = emptyList())
    fun toggle()
    fun pause()
}

class AndroidPlaybackCommands(private val playback: PlaybackController) : PlaybackCommands {
    override fun playEpisode(episode: Episode, show: Show?, startMs: Long, speed: Float, url: String?) =
        playback.playEpisode(episode, show, startMs, speed, url)
    override fun playStream(id: String, url: String, title: String, subtitle: String, altUrls: List<String>) =
        playback.playStream(id, url, title, subtitle, altUrls = altUrls)
    override fun toggle() = playback.toggle()
    override fun pause() = playback.pause()
}

/**
 * 播放动作编排域：起播/切集/重试/拖动定位与播放状态回调分发。
 * 迁自 AppViewModel 的 playEpisode/onEpisodePlayClicked/playShowLatest/togglePlay/retryPlayback/pausePlayback/playAndSeek。
 */
class PlaybackCoordinator(
    private val playback: PlaybackCommands,
    private val playbackState: () -> PlaybackUiState,
    private val currentEpisode: () -> Episode?,
    private val episodeById: (String) -> Episode?,
    private val showById: (String) -> Show?,
    private val episodesOf: (String) -> List<Episode>,
    private val liveStation: () -> RadioStation?,
    private val radioMediaId: (RadioStation) -> String,
    private val progressOf: (Episode) -> Long,
    private val mediaUrlFor: (Episode) -> String?,
    private val speed: () -> Float,
    private val skipIntro: () -> Boolean,
    /** 按节目覆盖倍速：null / 未提供时回落全局 [speed]。 */
    private val speedForEpisode: (Episode) -> Float = { speed() },
    private val selectedEpisodeId: () -> String?,
    private val onSelectEpisode: (String) -> Unit,
    private val clearVideoMode: () -> Unit,
    private val clearRepeat: () -> Unit,
    private val stopRadioSession: () -> Unit,
    private val saveLastEpisode: (String) -> Unit,
    private val clearError: () -> Unit,
    private val toast: (String) -> Unit,
) {
    fun playEpisode(episode: Episode, fromBeginning: Boolean = false) {
        if (!episode.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        val show = showById(episode.showId)
        stopRadioSession()
        clearVideoMode()
        clearRepeat()
        onSelectEpisode(episode.id)
        clearError()
        saveLastEpisode(episode.id)
        val duration = episode.durationSec * 1000L
        // 音乐单集（含单曲循环/重新点播）一律从头播：不续接历史进度，也不套用播客「跳过片头」。
        val start = if (isMediaId(episode.id)) {
            0L
        } else {
            PlaybackRules.startPositionMs(
                savedMs = progressOf(episode),
                durationMs = duration,
                fromBeginning = fromBeginning,
                skipIntro = skipIntro(),
            )
        }
        playback.playEpisode(episode, show, start, speedForEpisode(episode), mediaUrlFor(episode))
    }

    fun onEpisodePlayClicked(episode: Episode) {
        val state = playbackState()
        if (selectedEpisodeId() == episode.id && state.currentMediaId == episode.id && !state.ended) {
            togglePlay()
        } else {
            playEpisode(episode)
        }
    }

    fun playShowLatest(showId: String) {
        val latest = episodesOf(showId).firstOrNull()
        if (latest == null) {
            toast("这个节目还没有单集")
            return
        }
        playEpisode(latest)
    }

    fun togglePlay() {
        if (liveStation() != null) {
            playback.toggle()
            return
        }
        val ep = currentEpisode() ?: return
        if (!ep.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        val state = playbackState()
        if (state.currentMediaId == ep.id && !state.ended) {
            playback.toggle()
        } else {
            playEpisode(ep)
        }
    }

    fun retryPlayback() {
        val live = liveStation()
        if (live != null) {
            clearError()
            val subtitle = listOf(live.country, live.tags).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "网络电台 · 直播" }
            playback.playStream(radioMediaId(live), live.url, live.name, subtitle, altUrls = live.playableUrls.drop(1))
            return
        }
        val ep = currentEpisode() ?: return
        clearError()
        if (ep.hasAudio) playAndSeek(ep, progressOf(ep))
    }

    fun pausePlayback() = playback.pause()

    fun playAndSeek(episode: Episode, positionMs: Long) {
        if (!episode.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        stopRadioSession()
        clearVideoMode()
        clearRepeat()
        onSelectEpisode(episode.id)
        clearError()
        saveLastEpisode(episode.id)
        val max = episode.durationSec * 1000L
        playback.playEpisode(episode, showById(episode.showId), positionMs.coerceIn(0L, max), speedForEpisode(episode), mediaUrlFor(episode))
    }
}

class PlaybackEventHandler(
    private val onChangeState: (PlaybackUiState) -> Unit,
    private val syncRadioIcyMetadata: (PlaybackUiState, PlaybackUiState) -> Unit,
    private val onError: (String) -> Unit,
    private val saveProgressNow: () -> Unit,
    private val onEnded: () -> Unit,
    private val syncFloatingSubtitle: () -> Unit,
    private val current: () -> PlaybackUiState,
) {
    private var lastShownError: String? = null

    fun onPlaybackState(state: PlaybackUiState) {
        val old = current()
        if (state != old) onChangeState(state)
        syncRadioIcyMetadata(state, old)
        if (state.error != null && state.error != lastShownError) {
            lastShownError = state.error
            onError("播放失败：${state.error.take(90)}")
        }
        if (old.isPlaying && !state.isPlaying) {
            saveProgressNow()
        } else if (
            state.connected && !state.isPlaying && !state.ended && old.currentMediaId == state.currentMediaId &&
            old.positionMs != state.positionMs
        ) {
            // 暂停态拖动进度条：由 MediaController 事件驱动，立刻落盘（原 500ms tick 在暂停态已停）。
            saveProgressNow()
        }
        if (state.ended && !old.ended) onEnded()
        syncFloatingSubtitle()
    }

    fun clearError() {
        lastShownError = null
    }
}
