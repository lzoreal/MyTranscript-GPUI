package com.myt.cover.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.myt.cover.data.RadioStreamRules
import com.myt.cover.model.Episode
import com.myt.cover.model.Show

data class PlaybackUiState(
    val connected: Boolean = false,
    val currentMediaId: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1f,
    val ended: Boolean = false,
    val error: String? = null,
    /** ExoPlayer 处于 STATE_IDLE：被 stop（如系统通知栏点停止）/ 尚未 prepare / 出错后重置，区别于普通暂停（READY 且 playWhenReady=false）。 */
    val idle: Boolean = false,
)

private data class PendingPlay(
    val mediaId: String,
    val url: String,
    val title: String,
    val artist: String,
    val album: String?,
    val startMs: Long,
    val speed: Float,
    val isStream: Boolean = false,
    val artworkUri: String? = null,
    /** 可切换直播线路（主线路在前）；仅电台流使用，失败时按顺序自动切换。 */
    val urls: List<String> = listOf(url),
    val urlIndex: Int = 0,
    /** 回听等按段拼成播放列表的音频地址；为空时按单曲播放。 */
    val queue: List<String> = emptyList(),
)

/** 连接 PlaybackService 的 MediaController 封装；所有方法都在主线程调用。 */
class PlaybackController(
    private val context: Context,
    private val onState: (PlaybackUiState) -> Unit,
) {
    private var controller: MediaController? = null
    private var connecting = false
    private var pending: PendingPlay? = null
    private var currentRequest: PendingPlay? = null
    private var lastError: String? = null
    private var preferredSpeed = 1f
    /** 每次起播/停止自增：异步 HTML 探测回来时用它判断结果是否还属于当前这次播放。 */
    private var playGeneration = 0

    /** 明确的进度跳转（拖动进度条 / 跳句 / 广告跳过 / 循环回到开头）回调：新位置（毫秒）。 */
    var onSeek: ((Long) -> Unit)? = null
    /** 直播流线路自动切换回调：参数为切到的备用线路序号（0 基）与线路总数。 */
    var onStreamFallback: ((Int, Int) -> Unit)? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            publish()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT ||
                reason == Player.DISCONTINUITY_REASON_SKIP ||
                reason == Player.DISCONTINUITY_REASON_INTERNAL
            ) {
                onSeek?.invoke(newPosition.positionMs.coerceAtLeast(0L))
            }
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            publish()
        }

        override fun onPlayerError(error: PlaybackException) {
            val request = currentRequest
            // 直播流优先切下一条备用线路；全部线路都失败后才展示错误。
            if (request != null && request.isStream && switchToNextStreamRoute(request)) return
            val code = error.errorCodeName
            val raw = code + (error.message?.let { " · $it" } ?: "")
            lastError = PlaybackErrors.describe(code, isStream = request?.isStream == true) ?: raw
            publish()
            // 电台流返回的可能是 HTML 维护页：后台探测确认后把提示换成更明确的「打开是网页」。
            if (request != null && request.isStream && PlaybackErrors.mayBeHtmlResponse(code)) {
                probeHtmlInBackground(request, playGeneration)
            }
        }
    }

    /** 后台探测电台流地址是否返回 HTML 网页；确认后只在仍是同一次播放、仍处于出错态时更新提示。 */
    private fun probeHtmlInBackground(request: PendingPlay, generation: Int) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        Thread({
            if (!PlaybackErrors.probeHtml(request.url)) return@Thread
            mainExecutor.execute {
                if (generation != playGeneration) return@execute
                if (currentRequest?.url != request.url || lastError == null) return@execute
                lastError = PlaybackErrors.HTML_STREAM
                publish()
            }
        }, "playback-html-probe").apply { isDaemon = true }.start()
    }

    fun connect() {
        if (controller != null || connecting) return
        connecting = true
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            try {
                val c = future.get()
                controller = c
                c.addListener(listener)
                connecting = false
                val p = pending
                pending = null
                if (p != null) {
                    startInternal(p)
                } else {
                    publish()
                }
            } catch (t: Throwable) {
                connecting = false
                onState(PlaybackUiState(error = "无法连接播放服务：${t.message ?: t.javaClass.simpleName}"))
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun playEpisode(
        episode: Episode,
        show: Show?,
        startMs: Long,
        speed: Float,
        urlOverride: String? = null,
    ) {
        IcyMetadataBus.clear()
        val url = urlOverride?.takeIf { it.isNotBlank() } ?: episode.playableUrl ?: return
        val request = PendingPlay(
            mediaId = episode.id,
            url = url,
            title = episode.title,
            artist = show?.name.orEmpty(),
            album = show?.name,
            startMs = startMs,
            speed = speed,
            urls = listOf(url),
        )
        preferredSpeed = speed
        lastError = null
        val c = controller
        if (c == null) {
            pending = request
            connect()
            return
        }
        startInternal(request)
    }

    /** 直播电台：只给流地址与元数据，没有固定时长（直播流不可拖动到未缓冲位置）。 */
    fun playStream(
        id: String,
        url: String,
        title: String,
        subtitle: String,
        artworkUri: String? = null,
        altUrls: List<String> = emptyList(),
    ) {
        IcyMetadataBus.clear()
        val routes = RadioStreamRules.candidateUrls(url, altUrls).ifEmpty { listOf(url) }
        val request = PendingPlay(
            mediaId = id,
            url = routes.first(),
            title = title,
            artist = subtitle,
            album = subtitle.ifBlank { null },
            startMs = 0L,
            speed = 1f,
            isStream = true,
            artworkUri = artworkUri?.takeIf { it.isNotBlank() },
            urls = routes,
            urlIndex = 0,
        )
        preferredSpeed = 1f
        lastError = null
        val c = controller
        if (c == null) {
            pending = request
            connect()
            return
        }
        startInternal(request)
    }

    /** 回听：把接口返回的多段音频作为同一播放列表连续播放，支持进度拖动。 */
    fun playReplay(
        id: String,
        urls: List<String>,
        title: String,
        subtitle: String,
        artworkUri: String? = null,
    ) {
        IcyMetadataBus.clear()
        val queue = urls.filter { it.startsWith("https://") || it.startsWith("http://") }.distinct()
        if (queue.isEmpty()) return
        val request = PendingPlay(
            mediaId = id,
            url = queue.first(),
            title = title,
            artist = subtitle,
            album = subtitle.ifBlank { null },
            startMs = 0L,
            speed = 1f,
            isStream = false,
            artworkUri = artworkUri?.takeIf { it.isNotBlank() },
            urls = listOf(queue.first()),
            urlIndex = 0,
            queue = queue,
        )
        preferredSpeed = 1f
        lastError = null
        val c = controller
        if (c == null) {
            pending = request
            connect()
            return
        }
        startInternal(request)
    }

    /** 手动切换到下一条可用线路（直播）；返回 1-based 线路序号与总数，无法切换返回 null。 */
    fun cycleStreamRoute(): Pair<Int, Int>? {
        val req = (currentRequest ?: pending)?.takeIf { it.isStream && it.urls.size > 1 } ?: return null
        val next = (req.urlIndex + 1) % req.urls.size
        startInternal(req.copy(url = req.urls[next], urlIndex = next))
        return (next + 1) to req.urls.size
    }

    private fun switchToNextStreamRoute(request: PendingPlay): Boolean {
        val nextIndex = RadioStreamRules.nextRouteIndex(request.urlIndex, request.urls.size) ?: return false
        val next = request.copy(url = request.urls[nextIndex], urlIndex = nextIndex)
        onStreamFallback?.invoke(nextIndex, request.urls.size)
        startInternal(next)
        return true
    }

    private fun startInternal(request: PendingPlay) {
        val c = controller ?: return
        currentRequest = request
        playGeneration++
        lastError = null
        if (request.queue.size > 1) {
            val items = request.queue.mapIndexed { idx, url ->
                MediaItem.Builder()
                    .setUri(url)
                    .setMediaId("${request.mediaId}#$idx")
                    .setMediaMetadata(metadataFor(request))
                    .build()
            }
            c.setMediaItems(items, 0, request.startMs.coerceAtLeast(0L))
        } else {
            val item = MediaItem.Builder()
                .setUri(request.url)
                .setMediaId(request.mediaId)
                .setMediaMetadata(metadataFor(request))
                .build()
            c.setMediaItem(item, request.startMs.coerceAtLeast(0L))
        }
        c.prepare()
        c.setPlaybackSpeed(request.speed)
        c.play()
    }

    private fun metadataFor(request: PendingPlay): MediaMetadata {
        val builder = MediaMetadata.Builder()
            .setTitle(request.title)
            .setArtist(request.artist)
            .setAlbumTitle(request.album)
        request.artworkUri?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let {
            runCatching { builder.setArtworkUri(Uri.parse(it)) }
        }
        return builder.build()
    }

    /**
     * 台方曲目/封面变化时只替换 MediaItem 的 metadata（不重建播放源）：
     * 通知栏、锁屏与蓝牙 AVRCP 能跟随到当前歌曲封面，直播流不重连。
     */
    fun updateStreamMetadata(mediaId: String, title: String, artist: String, artworkUri: String?) {
        val req = currentRequest?.takeIf { it.isStream && it.mediaId == mediaId }
            ?: pending?.takeIf { it.isStream && it.mediaId == mediaId }
            ?: return
        val next = req.copy(
            title = title.ifBlank { req.title },
            artist = artist.ifBlank { req.artist },
            artworkUri = artworkUri?.takeIf { it.isNotBlank() },
        )
        if (next == req) return
        if (pending == req) pending = next
        if (currentRequest == req) currentRequest = next
        val c = controller ?: return
        val item = c.currentMediaItem ?: return
        if (item.mediaId != mediaId) return
        runCatching {
            c.replaceMediaItem(c.currentMediaItemIndex, item.buildUpon().setMediaMetadata(metadataFor(next)).build())
        }
    }

    fun toggle() {
        val c = controller ?: run {
            connect()
            return
        }
        if (c.isPlaying) {
            c.pause()
        } else {
            restartIfStopped(c)
            c.play()
        }
    }

    fun pause() {
        controller?.pause()
    }

    fun play() {
        val c = controller ?: return
        restartIfStopped(c)
        c.play()
    }

    /**
     * ExoPlayer 在播完（STATE_ENDED，例如直播流被服务端断开）或出错/被停（STATE_IDLE）后不会自动重新准备，
     * 这时直接 play() 播不起来（按钮像没响应）：ENDED 先回到开头重开，IDLE 有媒体就重新 prepare()。
     */
    private fun restartIfStopped(c: MediaController) {
        when (c.playbackState) {
            Player.STATE_ENDED -> {
                c.seekTo(0L)
                c.prepare()
            }
            Player.STATE_IDLE -> if (c.mediaItemCount > 0) c.prepare()
        }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
    }

    /** 停止播放并清空当前媒体（清空收听进度时避免后台继续把旧位置写回）。 */
    fun stopAndClear() {
        IcyMetadataBus.clear()
        currentRequest = null
        playGeneration++
        val c = controller ?: return
        c.stop()
        c.clearMediaItems()
    }

    fun seekBy(deltaMs: Long) {
        val c = controller ?: return
        val duration = c.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
        c.seekTo((c.currentPosition + deltaMs).coerceIn(0L, duration))
    }

    fun setSpeed(speed: Float) {
        preferredSpeed = speed
        controller?.setPlaybackSpeed(speed)
    }

    fun hasActiveMedia(): Boolean = controller?.currentMediaItem != null

    /** 供视频页 PlayerView 绑定同一 MediaController；只读引用，不转移播放控制权。 */
    fun player(): Player? = controller

    fun refresh() {
        if (controller != null) publish()
    }

    private fun publish() {
        val c = controller ?: return
        val duration = c.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        onState(
            PlaybackUiState(
                connected = true,
                currentMediaId = c.currentMediaItem?.mediaId,
                isPlaying = c.isPlaying,
                isBuffering = c.playbackState == Player.STATE_BUFFERING,
                positionMs = c.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                speed = if (c.playbackParameters.speed > 0f) c.playbackParameters.speed else preferredSpeed,
                ended = c.playbackState == Player.STATE_ENDED,
                error = lastError,
                idle = c.playbackState == Player.STATE_IDLE,
            )
        )
    }

    fun release() {
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        connecting = false
        pending = null
        currentRequest = null
        playGeneration++
    }
}
