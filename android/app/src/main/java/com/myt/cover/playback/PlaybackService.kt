package com.myt.cover.playback

import android.content.Context
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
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
        val mediaSourceFactory = DefaultMediaSourceFactory(routingFactory)
        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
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
        })
        mediaSession = MediaSession.Builder(this, player).build()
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
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
