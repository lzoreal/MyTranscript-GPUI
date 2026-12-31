package com.myt.cover.playback

import android.content.Context
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.myt.cover.data.RadioStreamRules

/**
 * 原生 Media3 播放服务：ExoPlayer 走平台 MediaCodec 解码，MediaSession 接系统媒体键/通知，
 * 前台服务类型 mediaPlayback 让熄屏播放不被进程回收。
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var player: ExoPlayer? = null
    private var loudness: LoudnessEnhancer? = null
    private var loudnessSessionId: Int = 0

    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .setUsage(C.USAGE_MEDIA)
            .build()
        // 音频输出包一层 TapAudioSink：直播电台实时识别从播放器解码出的 PCM 抽头，不另开网络连接。
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink? {
                val sink = super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
                return if (sink == null) null else TapAudioSink(sink)
            }
        }
        // 流请求按主机路由请求头：cooltv.top 的中转流必须带网页 Referer + 浏览器 UA，其余源保持默认头。
        val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
        val routingFactory = ResolvingDataSource.Factory(httpFactory) { dataSpec ->
            val headers = RadioStreamRules.requestHeaders(dataSpec.uri.toString())
            if (headers.isEmpty()) dataSpec else dataSpec.withRequestHeaders(headers)
        }
        // 按 scheme 分流：http/https 走可定制请求头的 HttpDataSource，file/content 等本地源走 FileDataSource/ContentDataSource；
        // 直接拿 ResolvingDataSource 包 HttpDataSource 会把已下载单集的 file: 地址误送进 HttpURLConnection。
        val dataSourceFactory = DefaultDataSource.Factory(this, routingFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        // 播客是语音内容：把起播所需缓冲从默认 2.5s 降到 1s（重缓冲 2.5s），
        // 慢网下不必先攒满整段再开口，同时保留 15s 稳态最低缓冲、50s 上限。纯规则改动便于单测。
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                PlaybackStartupRule.MIN_BUFFER_MS,
                PlaybackStartupRule.MAX_BUFFER_MS,
                PlaybackStartupRule.BUFFER_FOR_PLAYBACK_MS,
                PlaybackStartupRule.BUFFER_FOR_REBUFFER_MS,
            )
            .build()
        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // 按播放源动态切唤醒模式：网络流才持网络锁，本地/下载单集不保持 WiFi 常亮。
                player.setWakeMode(
                    if (WakeModeRules.isNetworkStream(mediaItem?.localConfiguration?.uri?.toString())) {
                        C.WAKE_MODE_NETWORK
                    } else {
                        C.WAKE_MODE_LOCAL
                    }
                )
                IcyMetadataBus.clear()
            }

            override fun onMetadata(metadata: Metadata) {
                val mediaId = player.currentMediaItem?.mediaId
                for (i in 0 until metadata.length()) {
                    val entry = metadata.get(i)
                    if (entry is IcyInfo && !entry.title.isNullOrBlank()) {
                        IcyMetadataBus.publish(mediaId, entry.title)
                        break
                    }
                }
            }

            // 同进程内把真实音频会话号透出给表现力主题的低音包络（Visualizer 只能挂在服务里的 ExoPlayer 会话上）。
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                PlaybackService.audioSessionId = audioSessionId
                applyAudioPrefs()
            }
        })
        runCatching { audioSessionId = player.audioSessionId }
        this.player = player
        instance = this
        applyAudioPrefs()
        mediaSession = MediaSession.Builder(this, QueueForwardingPlayer(player)).build()
    }

    /** 从本机偏好读取静音跳过 / 响度增强并套到服务内 ExoPlayer（同进程直连，无需重建会话）。 */
    private fun applyAudioPrefs() {
        val p = getSharedPreferences("myt_cover_prefs", Context.MODE_PRIVATE)
        applyAudioEnhancements(
            skipSilence = p.getBoolean("skip_silence", false),
            loudnessBoost = p.getBoolean("loudness_boost", false),
        )
    }

    private fun applyAudioEnhancements(skipSilence: Boolean, loudnessBoost: Boolean) {
        val exo = player ?: return
        runCatching { exo.skipSilenceEnabled = skipSilence }
        val sid = audioSessionId
        if (loudnessBoost && sid > 0) {
            runCatching {
                if (loudness == null || loudnessSessionId != sid) {
                    loudness?.release()
                    loudness = LoudnessEnhancer(sid).also { loudnessSessionId = sid }
                }
                loudness?.setTargetGain(LOUDNESS_GAIN_MB)
                loudness?.enabled = true
            }
        } else {
            runCatching { loudness?.enabled = false }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        runCatching { loudness?.release() }
        loudness = null
        loudnessSessionId = 0
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        this.player = null
        instance = null
        audioSessionId = 0
        super.onDestroy()
    }

    companion object {
        /** 响度增强目标增益：+3.5dB（约 1.5× 听感响度，不削波）。 */
        private const val LOUDNESS_GAIN_MB = 350

        /** 服务内 ExoPlayer 当前的音频会话号（0 = 未知/未起播）；只读快照，供低音包络挂 Visualizer。 */
        @Volatile
        var audioSessionId: Int = 0
            private set

        @Volatile
        private var instance: PlaybackService? = null

        /** 偏好改动后即时同步到正在运行的服务（未运行时下次 onCreate 会按偏好初始化）。 */
        fun syncAudioEnhancements(context: Context) {
            instance?.applyAudioPrefs()
        }

        /**
         * 宿主注入的上一首/下一首处理（delta=+1 下一首，-1 上一首）。
         * ExoPlayer 始终只持有当前单个 MediaItem，系统通知/蓝牙会因「没有下一项」把切歌键置灰；
         * 由 [QueueForwardingPlayer] 对这些命令宣告可用并转交给宿主自己的播放队列。
         */
        @Volatile
        var transportSkipHandler: ((Int) -> Unit)? = null
    }

    /**
     * 把系统媒体会话的「上一首/下一首」命令桥接到宿主播放编排：
     * 不改变 ExoPlayer 单 MediaItem 播放方式，只补全命令可用性并转交 skip 回调，
     * 让通知栏、锁屏与蓝牙的切歌键保持点亮可用。
     */
    private class QueueForwardingPlayer(private val exo: ExoPlayer) : ForwardingPlayer(exo) {
        private fun hostCanSkip(): Boolean =
            exo.currentMediaItem != null && transportSkipHandler != null

        override fun getAvailableCommands(): Player.Commands {
            val base = super.getAvailableCommands()
            if (!hostCanSkip()) return base
            return base.buildUpon()
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            if (command == Player.COMMAND_SEEK_TO_NEXT ||
                command == Player.COMMAND_SEEK_TO_PREVIOUS ||
                command == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ||
                command == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
            ) {
                return hostCanSkip()
            }
            return super.isCommandAvailable(command)
        }

        override fun hasNextMediaItem(): Boolean = hostCanSkip() || super.hasNextMediaItem()

        override fun hasPreviousMediaItem(): Boolean = hostCanSkip() || super.hasPreviousMediaItem()

        override fun seekToNext() {
            transportSkipHandler?.invoke(1)
        }

        override fun seekToPrevious() {
            transportSkipHandler?.invoke(-1)
        }

        override fun seekToNextMediaItem() {
            transportSkipHandler?.invoke(1)
        }

        override fun seekToPreviousMediaItem() {
            transportSkipHandler?.invoke(-1)
        }
    }
}
