package com.myt.cover.feature.playback

import com.myt.cover.model.Episode
import com.myt.cover.playback.PlaybackRules
import com.myt.cover.playback.PlaybackUiState

const val MUSIC_EPISODE_PREFIX = "music:"

data class SleepTimerState(
    val key: String = "off",
    val endsAtMs: Long? = null,
    val atEnd: Boolean = false,
)

/**
 * 播放流程收尾域：睡眠定时、播完自动下一集、最后 15 秒无缝接续与听完归档。
 * 迁自 AppViewModel#setSleep/checkSleepTimer/onPlaybackEnded/tickGapless。
 */
class PlaybackFlowController(
    private val playbackState: () -> PlaybackUiState,
    private val episodeById: (String) -> Episode?,
    private val episodesOf: (String) -> List<Episode>,
    private val liveStationActive: () -> Boolean,
    private val progress: () -> Map<String, Long>,
    private val onProgress: (Map<String, Long>) -> Unit,
    private val saveProgress: (Map<String, Long>) -> Unit,
    private val autoNext: () -> Boolean,
    private val gapless: () -> Boolean,
    private val onPause: () -> Unit,
    private val onPlayEpisode: (Episode) -> Unit,
    private val onChange: (SleepTimerState) -> Unit,
    private val toast: (String) -> Unit,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    initial: SleepTimerState = SleepTimerState(),
    private val queueIds: () -> List<String> = { emptyList() },
    private val onDequeue: (String) -> Unit = {},
    private val onFinished: (Episode) -> Unit = {},
    /** 音乐单集播完由音乐首页队列接管续播（顺序/随机/单曲循环由音乐自己决定，不受播客 autoNext 影响）。 */
    private val onMusicEnded: (Episode) -> Unit = {},
) {
    var sleep: SleepTimerState = initial
        private set

    fun setSleep(key: String) {
        update(
            SleepTimerState(
                key = key,
                endsAtMs = when (key) {
                    "15" -> nowMs() + 15 * 60_000L
                    "30" -> nowMs() + 30 * 60_000L
                    "60" -> nowMs() + 60 * 60_000L
                    else -> null
                },
                atEnd = key == "end",
            ),
        )
    }

    /** 睡眠剩余毫秒：仅倒计时模式（endsAtMs 非空）有效；未开启 / 播完本集返回 null。 */
    fun sleepRemainingMs(now: Long = nowMs()): Long? = sleep.endsAtMs?.let { (it - now).coerceAtLeast(0L) }

    /** 延长当前睡眠定时 N 分钟（仅倒计时模式；到点暂停前会继续淡出）。 */
    fun extendSleep(minutes: Int = 5): Boolean {
        val endsAt = sleep.endsAtMs ?: return false
        update(sleep.copy(endsAtMs = endsAt + minutes.coerceAtLeast(1) * 60_000L))
        toast("睡眠定时已延长 $minutes 分钟")
        return true
    }

    fun checkSleepTimer() {
        val endsAt = sleep.endsAtMs ?: return
        if (nowMs() >= endsAt) {
            update(SleepTimerState())
            onPause()
            toast("睡眠定时结束，已暂停播放")
        }
    }

    fun onPlaybackEnded() {
        val state = playbackState()
        val id = state.currentMediaId ?: return
        val ep = episodeById(id) ?: return
        val duration = if (state.durationMs > 0L) state.durationMs else ep.durationSec * 1000L
        val nextProgress = progress() + (ep.id to duration)
        onProgress(nextProgress)
        saveProgress(nextProgress)
        onFinished(ep)
        val sleepStopsHere = sleep.atEnd
        if (sleepStopsHere) {
            val wasEnd = sleep.key == "end"
            update(SleepTimerState(key = if (wasEnd) "off" else sleep.key, atEnd = false))
            if (wasEnd) toast("播完本集，睡眠定时结束")
        }
        // 音乐单集：播完交给音乐队列按当前播放模式续播；睡眠到点/podcast 自动下一集都不参与。
        if (ep.id.startsWith(MUSIC_EPISODE_PREFIX)) {
            if (!sleepStopsHere) onMusicEnded(ep)
            return
        }
        val queue = queueIds()
        val currentQueued = ep.id in queue
        if (currentQueued) onDequeue(ep.id)
        val queuedNext = if (sleepStopsHere) null else queue.asSequence()
            .filter { it != ep.id }
            .mapNotNull { episodeById(it) }
            .firstOrNull { it.hasAudio }
        val next = queuedNext ?: PlaybackRules.autoNextEpisode(
            episodes = episodesOf(ep.showId),
            currentId = ep.id,
            autoNext = autoNext(),
            sleepAtEnd = sleepStopsHere,
        )
        if (next != null) onPlayEpisode(next)
    }

    /** 无缝接续：在最后 15 秒提前把当前集记为听完并切到下一集；不等 ExoPlayer 播完。 */
    fun tickGapless() {
        if (!gapless()) return
        val state = playbackState()
        if (!state.isPlaying || state.ended) return
        val id = state.currentMediaId ?: return
        if (liveStationActive()) return
        val ep = episodeById(id) ?: return
        // 音乐直接等 ExoPlayer 播完走 onPlaybackEnded；在最后 15 秒抢跑会丢歌词尾部并打乱单曲循环。
        if (ep.id.startsWith(MUSIC_EPISODE_PREFIX)) return
        val duration = if (state.durationMs > 0L) state.durationMs else ep.durationSec * 1000L
        if (!PlaybackRules.shouldGaplessAdvance(gapless(), autoNext(), sleep.atEnd, state.positionMs, duration)) return
        val queue = queueIds()
        if (ep.id in queue) onDequeue(ep.id)
        val queuedNext = if (sleep.atEnd) null else queue.asSequence()
            .filter { it != ep.id }
            .mapNotNull { episodeById(it) }
            .firstOrNull { it.hasAudio }
        val next = queuedNext ?: PlaybackRules.autoNextEpisode(
            episodes = episodesOf(ep.showId),
            currentId = ep.id,
            autoNext = autoNext(),
            sleepAtEnd = sleep.atEnd,
        ) ?: return
        val nextProgress = progress() + (ep.id to duration)
        onProgress(nextProgress)
        saveProgress(nextProgress)
        toast("已无缝接续下一集")
        onPlayEpisode(next)
    }

    private fun update(next: SleepTimerState) {
        sleep = next
        onChange(next)
    }
}