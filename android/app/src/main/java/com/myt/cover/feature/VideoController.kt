package com.myt.cover.feature

import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.playback.PlaybackController
import com.myt.cover.playback.PlaybackRules
import com.myt.cover.playback.PlaybackUiState

/**
 * 真实视频（RSS video enclosure）域：视频模式单集标记、视频/本地文件 URL 选择与起播。
 * 迁自 AppViewModel#isVideoActive/videoUrlFor/playVideo/toggleVideo/videoModeEpisodeId。
 */
class VideoController(
    private val playback: PlaybackController,
    private val playbackState: () -> PlaybackUiState,
    private val episodeById: (String) -> Episode?,
    private val showById: (String) -> Show?,
    private val progressOf: (String) -> Long,
    private val localDownloadFile: (String) -> java.io.File?,
    private val skipIntro: () -> Boolean,
    private val speed: () -> Float,
    private val stopRadio: () -> Unit,
    private val clearRepeat: () -> Unit,
    private val onSelectedEpisode: (String) -> Unit,
    private val saveLastEpisode: (String) -> Unit,
    private val clearError: () -> Unit,
    private val toast: (String) -> Unit,
) {
    var videoModeEpisodeId: String? = null
        private set

    fun clearMode() {
        videoModeEpisodeId = null
    }

    fun isActive(episodeId: String): Boolean =
        videoModeEpisodeId == episodeId && playbackState().currentMediaId == episodeId

    private fun videoUrlFor(episode: Episode): String? {
        val video = episode.videoUrl?.takeIf { it.isNotBlank() } ?: return null
        val local = localDownloadFile(episode.id)
        // 仅当本集下载的就是视频文件（纯视频源 audioUrl == videoUrl）时才优先本地文件。
        return if (local != null && episode.audioUrl == video) local.toURI().toString() else video
    }

    /** 用真实视频流起播；可继续使用已有进度与倍速。 */
    fun playVideo(episode: Episode, fromBeginning: Boolean = false) {
        val url = videoUrlFor(episode)
        if (url == null) {
            toast("该单集 RSS 未提供视频流")
            return
        }
        stopRadio()
        clearRepeat()
        onSelectedEpisode(episode.id)
        clearError()
        saveLastEpisode(episode.id)
        videoModeEpisodeId = episode.id
        val duration = episode.durationSec * 1000L
        val start = PlaybackRules.startPositionMs(
            savedMs = progressOf(episode.id),
            durationMs = duration,
            fromBeginning = fromBeginning,
            skipIntro = skipIntro(),
        )
        playback.playEpisode(episode, showById(episode.showId), start, speed(), url)
    }

    fun toggleVideo(episode: Episode) {
        if (!episode.hasVideo) {
            toast("该单集 RSS 未提供视频流")
            return
        }
        if (isActive(episode.id) && !playbackState().ended) {
            playback.toggle()
        } else {
            playVideo(episode)
        }
    }
}