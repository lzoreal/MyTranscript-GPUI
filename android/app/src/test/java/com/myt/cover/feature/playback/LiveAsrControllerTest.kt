package com.myt.cover.feature.playback

import com.myt.cover.data.RadioStation
import com.myt.cover.model.Episode
import com.myt.cover.playback.LiveAsrRules
import com.myt.cover.playback.LiveLine
import com.myt.cover.playback.PlaybackUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveAsrControllerTest {
    private class FakeEngine(var ready: Boolean = true) : LiveAsrEngine {
        var starts = 0
        var stops = 0
        var lastRequest: LiveAsrRequest? = null
        var listener: LiveAsrListener? = null
        var startError: Throwable? = null
        override fun isModelReady(): Boolean = ready
        override fun start(request: LiveAsrRequest, listener: LiveAsrListener) {
            startError?.let { throw it }
            starts++
            lastRequest = request
            this.listener = listener
        }

        override fun stop() {
            stops++
            listener = null
        }
    }

    private class Harness {
        val engine = FakeEngine()
        val radioEngine = FakeEngine()
        var station: RadioStation? = null
        val stationsEnsured = mutableListOf<String>()
        var onStationEnsure: () -> Unit = {}
        val ep = Episode(
            id = "ep1", showId = "show1", title = "第一集", dateLabel = "12-22",
            durationSec = 600, audioUrl = "https://example.com/ep1.mp3",
        )
        val ep2 = ep.copy(id = "ep2", title = "第二集")
        var moduleOn = true
        var lead = 60
        var episode: Episode? = ep
        var url: String? = "https://example.com/ep1.mp3"
        var snapshot = PlaybackUiState(
            connected = true, currentMediaId = "ep1", isPlaying = true,
            positionMs = 42_000L, durationMs = 600_000L,
        )
        var ensureAnchor = 30.0
        val ensured = mutableListOf<String>()
        val toasts = mutableListOf<String>()
        var clipboard: String? = null
        var clipCount = 0
        val states = mutableListOf<LiveAsrState>()
        var onEnsure: () -> Unit = {}
        private val postQueue = ArrayDeque<() -> Unit>()
        var deferred = false

        val controller = LiveAsrController(
            engine = engine,
            currentEpisode = { episode },
            audioUrlFor = { url },
            playbackState = { snapshot },
            ensurePlayingAndAnchorSec = { ensuredEp ->
                ensured.add(ensuredEp.id)
                onEnsure()
                ensureAnchor
            },
            leadSecs = { lead },
            moduleOn = { moduleOn },
            copyToClipboard = { clipboard = it; clipCount++ },
            toast = { toasts.add(it) },
            postToMain = { block ->
                if (deferred) postQueue.addLast(block) else block()
            },
            onChange = { states.add(it) },
            radioEngine = radioEngine,
            currentStation = { station },
            radioMediaId = { "radio:${it.id}" },
            ensurePlayingForStation = { st ->
                stationsEnsured.add(st.id)
                onStationEnsure()
            },
            fallbackEngine = radioEngine,
        )

        fun drain() {
            while (postQueue.isNotEmpty()) postQueue.removeFirst()()
        }
    }

    @Test fun toggleWhenModuleOffRefusesWithoutStartingEngine() {
        val h = Harness()
        h.moduleOn = false
        h.controller.toggle()
        assertFalse(h.controller.state.on)
        assertEquals(0, h.engine.starts)
        assertEquals(listOf("实时识别模块已在设置里关闭"), h.toasts)
        assertTrue(h.states.isEmpty())
    }

    @Test fun toggleWithoutEpisodeOrAudioUrlRefuses() {
        val h = Harness()
        h.episode = null
        h.controller.toggle()
        assertEquals(listOf("先选一集，再开启实时识别。"), h.toasts)
        assertEquals(0, h.engine.starts)

        val h2 = Harness()
        h2.url = "  "
        h2.controller.toggle()
        assertEquals(listOf("这一集没有可采集的音频地址。"), h2.toasts)
        assertEquals(0, h2.engine.starts)
    }

    @Test fun toggleWithoutModelTellsWhereToDownload() {
        val h = Harness()
        h.engine.ready = false
        h.controller.toggle()
        assertFalse(h.controller.state.on)
        assertEquals(0, h.engine.starts)
        assertTrue(h.toasts.single().contains("设置 → 本地模型"))
        assertTrue(h.toasts.single().contains("42 MB"))
    }

    @Test fun toggleWhilePlayingSameEpisodeStartsAheadWithoutRestartingPlayback() {
        val h = Harness()
        h.controller.toggle()

        assertTrue(h.controller.state.on)
        assertEquals("ep1", h.controller.state.episodeId)
        assertFalse(h.controller.state.err)
        assertEquals("实时识别中…", h.controller.state.text)
        assertTrue(h.controller.state.lines.isEmpty())
        assertEquals(0.0, h.controller.state.aheadSec, 0.0001)
        assertEquals(0f, h.controller.state.progress, 0.0001f)
        assertEquals(1, h.engine.starts)
        assertTrue(h.ensured.isEmpty())
        assertEquals(
            "实时识别已开启：提前 60 秒预识别，只显示本次结果，不写回文字稿",
            h.toasts.last(),
        )
        val req = h.engine.lastRequest!!
        assertEquals("https://example.com/ep1.mp3", req.url)
        assertEquals(42.0, req.anchorSec, 0.0001)
        assertEquals(42_000L, req.positionMs())
        assertEquals(600_000L, req.durationMs())
        assertEquals(60, req.leadSecs())
    }

    @Test fun toggleWhenPausedStartsPlaybackFirstAndUsesAnchor() {
        val h = Harness()
        h.snapshot = h.snapshot.copy(isPlaying = false, positionMs = 10_000L)
        h.ensureAnchor = 17.5
        h.controller.toggle()

        assertEquals(listOf("ep1"), h.ensured)
        assertEquals(17.5, h.engine.lastRequest!!.anchorSec, 0.0001)
        assertEquals("已开始播放并开启实时识别：提前 60 秒预识别，只显示本次结果", h.toasts.last())
    }

    @Test fun toggleWhenDifferentEpisodePlayingStartsItAndLeadZeroIsFollowMode() {
        val h = Harness()
        h.snapshot = h.snapshot.copy(currentMediaId = "ep0", isPlaying = true)
        h.lead = 0
        h.ensureAnchor = 25.0
        h.controller.toggle()

        assertEquals(listOf("ep1"), h.ensured)
        assertEquals(0, h.engine.lastRequest!!.leadSecs())
        assertEquals(1f, h.controller.state.progress, 0.0001f)
        assertEquals("已开始播放并开启实时识别：跟随播放，只显示本次结果", h.toasts.last())
    }

    @Test fun toggleAgainStopsSessionAndResetsState() {
        val h = Harness()
        h.controller.toggle()
        h.controller.toggle()
        assertFalse(h.controller.state.on)
        assertEquals(1, h.engine.stops)
        assertNull(h.controller.state.episodeId)
        assertEquals("", h.controller.state.text)
        assertTrue(h.controller.state.lines.isEmpty())
        assertEquals(1, h.toasts.size)
    }

    @Test fun batchUpdatesAheadProgressAndLinesUsingDynamicLead() {
        val h = Harness()
        h.controller.toggle()

        // 静音批（text 为空）：只更新领先秒数与进度，文本保持「实时识别中…」
        h.engine.listener!!.onBatch(60.0, 30.0, "")
        assertEquals(30.0, h.controller.state.aheadSec, 0.0001)
        assertEquals(0.5f, h.controller.state.progress, 0.0001f)
        assertEquals("实时识别中…", h.controller.state.text)
        assertTrue(h.controller.state.lines.isEmpty())

        // 有文本：更新最新文本 + 追加识别行
        h.engine.listener!!.onBatch(60.0, 62.0, " hello world ")
        assertEquals("hello world", h.controller.state.text)
        assertEquals(listOf(LiveLine(60.0, "hello world")), h.controller.state.lines)
        assertEquals("hello world", h.controller.state.lines.single().text)
        // ahead 62 > lead 60 → 进度封顶 1
        assertEquals(1f, h.controller.state.progress, 0.0001f)

        // 提前量运行中改成 120 秒：下一批按新进度口径算；前缀增长就地覆盖同一行
        h.lead = 120
        h.engine.listener!!.onBatch(65.0, 60.0, "hello world today")
        assertEquals(1, h.controller.state.lines.size)
        assertEquals("hello world today", h.controller.state.lines.single().text)
        assertEquals("hello world today", h.controller.state.text)
        assertEquals(60.0, h.controller.state.lines.single().atSec, 0.0001)
        assertEquals(0.5f, h.controller.state.progress, 0.0001f)

        // 新句子 → 追加一行；负 ahead 夹到 0
        h.engine.listener!!.onBatch(70.0, -3.0, "next sentence")
        assertEquals(2, h.controller.state.lines.size)
        assertEquals("next sentence", h.controller.state.text)
        assertEquals(0.0, h.controller.state.aheadSec, 0.0001)
        assertEquals(0f, h.controller.state.progress, 0.0001f)
    }

    @Test fun directDecodeErrorFallsBackToTapEngineAndSecondErrorShowsUnavailable() {
        val h = Harness()
        h.controller.toggle()
        h.engine.listener!!.onBatch(60.0, 30.0, "hello")
        h.engine.listener!!.onError("音频地址 HTTP 403")

        // 直读失败 → 自动改用抽头引擎跟随播放，错误态不展示给用户
        val fallback = h.controller.state
        assertTrue(fallback.on)
        assertFalse(fallback.err)
        assertFalse(fallback.stream)
        assertTrue(fallback.tapped)
        assertEquals("ep1", fallback.episodeId)
        assertEquals("实时识别中…", fallback.text)
        assertEquals(1f, fallback.progress, 0.0001f)
        assertTrue(fallback.lines.isEmpty())
        assertEquals(1, h.engine.stops)
        assertEquals(1, h.radioEngine.starts)
        assertEquals("已切换为跟随播放识别", h.toasts.last())

        // 回退会话的批：跟随播放，无提前量；行时间戳照常追加
        h.radioEngine.listener!!.onBatch(5.0, 0.0, "fallback line")
        assertEquals("fallback line", h.controller.state.text)
        assertEquals(listOf(LiveLine(5.0, "fallback line")), h.controller.state.lines)
        assertEquals(1f, h.controller.state.progress, 0.0001f)

        // 回退会话也失败 → 才进入错误态
        h.radioEngine.listener!!.onError("decode failed")
        val st = h.controller.state
        assertTrue(st.on)
        assertTrue(st.err)
        assertTrue(st.tapped)
        assertEquals("实时识别不可用：decode failed", st.text)
        assertEquals(1, st.lines.size)
    }

    @Test fun directDecodeErrorWithoutUsableFallbackStillShowsUnavailable() {
        val h = Harness()
        h.radioEngine.ready = false
        h.controller.toggle()
        h.engine.listener!!.onError("decode failed")
        val st = h.controller.state
        assertTrue(st.on)
        assertTrue(st.err)
        assertFalse(st.tapped)
        assertEquals(0f, st.progress, 0.0001f)
        assertEquals(0.0, st.aheadSec, 0.0001)
        assertEquals("实时识别不可用：decode failed", st.text)
        assertEquals(0, h.radioEngine.starts)
    }

    @Test fun togglingAfterErrorRetriesInOneTap() {
        val h = Harness()
        h.radioEngine.ready = false
        h.controller.toggle()
        h.engine.listener!!.onError("first failure")
        assertTrue(h.controller.state.err)
        assertTrue(h.controller.state.on)

        h.controller.toggle()
        assertEquals(2, h.engine.starts)
        assertFalse(h.controller.state.err)
        assertEquals("实时识别中…", h.controller.state.text)
        assertTrue(h.controller.state.on)
    }

    @Test fun tapFallbackFollowsPlaybackPauseAndStopsOnEpisodeChange() {
        val h = Harness()
        h.controller.toggle()
        h.engine.listener!!.onError("音频地址 HTTP 404")
        assertTrue(h.controller.state.tapped)

        // 暂停保留回退会话；seek 不回锚抽头会话
        h.controller.onPlaybackState(h.snapshot.copy(isPlaying = false))
        assertTrue(h.controller.state.on)
        h.controller.onSeek(200_000L)
        assertEquals(0, h.radioEngine.stops)

        // 播放器播完 → 静默收尾
        h.controller.onPlaybackState(h.snapshot.copy(isPlaying = false, ended = true))
        assertFalse(h.controller.state.on)
        assertEquals(1, h.radioEngine.stops)
        assertTrue(h.controller.state.lines.isEmpty())
    }

    @Test fun staleCallbacksFromOldSessionAreIgnoredAfterStop() {
        val h = Harness()
        h.deferred = true
        h.controller.toggle()
        val oldListener = h.engine.listener!!
        oldListener.onBatch(60.0, 30.0, "old result")
        oldListener.onError("old error")
        // 还没派发回主线程时用户停止
        h.controller.stop()
        h.drain()
        assertFalse(h.controller.state.on)
        assertTrue(h.controller.state.lines.isEmpty())
        assertEquals("", h.controller.state.text) // 停止后回到干净默认态，旧会话结果未污染

        // 重新开启后，旧会话迟到的回调同样被 seq 丢弃
        h.deferred = false
        h.controller.toggle()
        oldListener.onBatch(60.0, 30.0, "late from old")
        assertEquals(0, h.controller.state.lines.size)
        assertEquals("实时识别中…", h.controller.state.text)
    }

    @Test fun copyWithNoLinesToastsAndCopyWithLinesUsesTimestampedFormat() {
        val h = Harness()
        h.controller.toggle()
        h.controller.copy()
        assertEquals("还没有识别出文字，等几秒再复制", h.toasts.last())
        assertEquals(0, h.clipCount)

        h.engine.listener!!.onBatch(5.0, 1.0, "hello world")
        h.engine.listener!!.onBatch(65.4, 1.0, "next sentence")
        // 只复制已经播到的行：42 秒位置只有 [0:05]；预识别到 1:05 的句子未播到不泄露。
        h.controller.copy()
        assertEquals("[0:05] hello world", h.clipboard)
        assertEquals("已复制 1 行实时识别文本", h.toasts.last())
        // 播到 1:06 后两行都已在播放头之前，可一起复制。
        h.controller.onPlaybackState(h.snapshot.copy(positionMs = 66_000L))
        h.controller.copy()
        assertEquals("[0:05] hello world\n[1:05] next sentence", h.clipboard)
        assertEquals(2, h.clipCount)
        assertEquals("已复制 2 行实时识别文本", h.toasts.last())
    }

    @Test fun switchingEpisodeSilentlyStopsLiveSession() {
        val h = Harness()
        h.controller.toggle()
        h.engine.listener!!.onBatch(60.0, 30.0, "hello")
        val toastCount = h.toasts.size

        // 播放器确认本集状态：会话继续
        h.controller.onPlaybackState(h.snapshot.copy(currentMediaId = "ep1"))
        assertTrue(h.controller.state.on)
        // 换到另一集 → 静默停止（无 toast）
        h.controller.onPlaybackState(h.snapshot.copy(currentMediaId = "ep2"))
        assertFalse(h.controller.state.on)
        assertEquals(1, h.engine.stops)
        assertEquals(toastCount, h.toasts.size)
        assertTrue(h.controller.state.lines.isEmpty())
    }

    @Test fun startingFromAnotherEpisodeIgnoresInFlightOldMediaStateUntilSeen() {
        val h = Harness()
        h.snapshot = h.snapshot.copy(currentMediaId = "ep0", isPlaying = true)
        h.controller.toggle()
        assertTrue(h.controller.state.on)
        // 旧事件（ep0）在真正切到 ep1 前到达，不能把新会话停掉
        h.controller.onPlaybackState(h.snapshot.copy(currentMediaId = "ep0"))
        assertTrue(h.controller.state.on)
        // null 媒体（播放器暂时空）同样忽略
        h.controller.onPlaybackState(h.snapshot.copy(currentMediaId = null))
        assertTrue(h.controller.state.on)
        h.controller.onPlaybackState(h.snapshot.copy(currentMediaId = "ep1"))
        assertTrue(h.controller.state.on)
        assertEquals(0, h.engine.stops)
        // 用户又切去了第三集（既不是旧媒体也不是本次识别集）→ 立刻静默停止
        h.controller.onPlaybackState(h.snapshot.copy(currentMediaId = "ep3"))
        assertFalse(h.controller.state.on)
        assertEquals(1, h.engine.stops)
    }

    @Test fun playbackTickSnapshotsPositionAndDurationForWorker() {
        val h = Harness()
        h.controller.toggle()
        h.controller.onPlaybackState(h.snapshot.copy(positionMs = 55_000L, durationMs = 700_000L))
        val req = h.engine.lastRequest!!
        assertEquals(55_000L, req.positionMs())
        assertEquals(700_000L, req.durationMs())
    }

    @Test fun engineStartFailureRollsBackStateAndToasts() {
        val h = Harness()
        h.engine.startError = IllegalThreadStateException("boom")
        h.controller.toggle()
        assertFalse(h.controller.state.on)
        assertTrue(h.controller.state.err)
        assertEquals("实时识别启动失败，请重试", h.controller.state.text)
        assertEquals("起后台识别线程失败，请重试", h.toasts.last())
        assertEquals(1, h.engine.stops)
    }

    @Test fun seekSignalAdvancesEpochAndAnchorForRunningSession() {
        val h = Harness()
        // 未开启时忽略 seek，不消耗信号
        h.controller.onSeek(500_000L)
        assertEquals(0L, h.engine.lastRequest?.seekEpoch?.invoke() ?: 0L)

        h.controller.toggle()
        val req = h.engine.lastRequest!!
        assertEquals(0L, req.initialSeekEpoch)
        val epochBefore = req.seekEpoch()
        h.controller.onSeek(120_000L)
        assertEquals(epochBefore + 1, req.seekEpoch())
        assertEquals(120_000L, req.seekAnchorMs())
        assertEquals(120_000L, req.positionMs())

        // 会话进行中再次跳转：继续自增
        h.controller.onSeek(360_000L)
        assertEquals(epochBefore + 2, req.seekEpoch())
        assertEquals(360_000L, req.seekAnchorMs())
    }

    @Test fun seekClearsPreRecognizedLinesSoSubtitlesDoNotCross() {
        val h = Harness()
        h.controller.toggle()
        h.engine.listener!!.onBatch(60.0, 30.0, "old position line")
        assertEquals(1, h.controller.state.lines.size)
        h.controller.onSeek(120_000L)
        val st = h.controller.state
        assertTrue(st.lines.isEmpty())
        assertEquals("实时识别中…", st.text)
        assertEquals(0.0, st.aheadSec, 0.0001)
        assertEquals(0f, st.progress, 0.0001f)
        assertTrue(st.on)
    }

    @Test fun liveVisibleLinesGateSubtitlesByPlayhead() {
        val h = Harness()
        h.controller.toggle()
        h.engine.listener!!.onBatch(5.0, 60.0, "line at five")
        h.engine.listener!!.onBatch(65.0, 60.0, "line at sixtyfive")
        // 只有播放头已经走过的行可见（42 秒 → 仅 5 秒那句）
        assertEquals(listOf("line at five"), LiveAsrRules.visibleLines(h.controller.state.lines, 42.0).map { it.text })
        // 到 65 秒后第二句才出现
        assertEquals(listOf("line at five", "line at sixtyfive"), LiveAsrRules.visibleLines(h.controller.state.lines, 65.0).map { it.text })
        // 还没播到第一句时不显示任何行
        assertTrue(LiveAsrRules.visibleLines(h.controller.state.lines, 4.9).isEmpty())
    }

    
    @Test fun newSessionCapturesCurrentSeekEpochAsBaseline() {
        val h = Harness()
        h.controller.toggle()
        h.controller.onSeek(120_000L)
        h.controller.stop()
        h.controller.toggle()
        val req = h.engine.lastRequest!!
        // 上次会话的 seek 已包含在基线里，不会被新会话误当成一次跳转
        assertEquals(req.seekEpoch(), req.initialSeekEpoch)
    }

    @Test fun stopSilentIsNoOpWhenNotOnAndReleaseStops() {
        val h = Harness()
        h.controller.stopSilent()
        assertEquals(0, h.engine.stops)
        h.controller.toggle()
        assertNotNull(h.engine.listener)
        h.controller.release()
        assertFalse(h.controller.state.on)
        assertEquals(1, h.engine.stops)
    }

    // ------------------------------------------------------------ 直播电台

    private fun Harness.withRadioPlaying(id: String = "s1", paused: Boolean = false): RadioStation {
        val st = RadioStation(id = id, name = "Test FM $id", url = "https://example.com/$id.mp3")
        station = st
        snapshot = PlaybackUiState(
            connected = true, currentMediaId = "radio:$id", isPlaying = !paused,
            positionMs = 0L, durationMs = 0L,
        )
        return st
    }

    @Test fun radioToggleUsesTapEngineFollowLiveAndIgnoresAdvanceSetting() {
        val h = Harness()
        val st = h.withRadioPlaying()
        h.lead = 60 // 设置里的「实时字幕提前量」对直播无效

        h.controller.toggle()

        val s = h.controller.state
        assertTrue(s.on)
        assertEquals("radio:${st.id}", s.episodeId)
        assertTrue(s.stream)
        assertEquals("实时识别中…", s.text)
        assertFalse(s.err)
        assertTrue(s.lines.isEmpty())
        assertEquals(0.0, s.aheadSec, 0.0001)
        assertEquals(1f, s.progress, 0.0001f)
        assertEquals(0, h.engine.starts) // 单集 URL 预解码引擎不启动
        assertEquals(1, h.radioEngine.starts)
        assertTrue(h.stationsEnsured.isEmpty())
        assertEquals(
            "实时识别已开启：跟随直播，只显示本次结果，不写回文字稿",
            h.toasts.last(),
        )
        val req = h.radioEngine.lastRequest!!
        assertEquals(st.url, req.url)
        assertEquals(0.0, req.anchorSec, 0.0001)
        assertEquals(0, req.leadSecs())
        assertEquals(0L, req.durationMs())

        // 直播批：ahead 恒为 0、进度条恒满，行照常追加；改设置里的提前量不影响直播会话
        h.lead = 120
        h.radioEngine.listener!!.onBatch(5.0, 0.0, "live radio line")
        assertEquals("live radio line", h.controller.state.text)
        assertEquals(listOf(LiveLine(5.0, "live radio line")), h.controller.state.lines)
        assertEquals(0.0, h.controller.state.aheadSec, 0.0001)
        assertEquals(1f, h.controller.state.progress, 0.0001f)

        h.controller.copy()
        assertEquals("[0:05] live radio line", h.clipboard)
        assertEquals("已复制 1 行实时识别文本", h.toasts.last())
    }

    @Test fun radioToggleWhenPausedOrOtherMediaStartsStationFirst() {
        // 同一电台只是暂停：ensurePlayingForStation 续播，toast 用「已开始播放并开启」
        val h = Harness()
        h.withRadioPlaying(paused = true)
        h.controller.toggle()
        assertEquals(listOf("s1"), h.stationsEnsured)
        assertEquals(
            "已开始播放并开启实时识别：跟随直播，只显示本次结果",
            h.toasts.last(),
        )
        assertTrue(h.controller.state.on)

        // 别的媒体在播：先切台，再起会话；起播瞬间迟到的旧媒体事件不算换台
        val h2 = Harness()
        h2.station = RadioStation(id = "s2", name = "Other FM", url = "https://example.com/s2.mp3")
        h2.onStationEnsure = {
            h2.snapshot = h2.snapshot.copy(currentMediaId = "radio:s2", isPlaying = true, durationMs = 0L)
        }
        h2.controller.toggle()
        assertEquals(listOf("s2"), h2.stationsEnsured)
        assertEquals(1, h2.radioEngine.starts)
        assertEquals("radio:s2", h2.controller.state.episodeId)
        assertTrue(h2.controller.state.on)
        // 起播瞬间旧的 ep1 状态事件迟到：忽略
        h2.controller.onPlaybackState(h2.snapshot.copy(currentMediaId = "ep1"))
        assertTrue(h2.controller.state.on)
        // 确认到达新电台：继续
        h2.controller.onPlaybackState(h2.snapshot.copy(currentMediaId = "radio:s2"))
        assertTrue(h2.controller.state.on)
        assertEquals(0, h2.radioEngine.stops)
    }

    @Test fun radioWithoutUrlOrModelRefusesWithoutStartingEngine() {
        val h = Harness()
        h.station = RadioStation(id = "s1", name = "No URL", url = "  ")
        h.controller.toggle()
        assertEquals(listOf("这个电台没有可用的直播流地址"), h.toasts)
        assertEquals(0, h.radioEngine.starts)
        assertTrue(h.stationsEnsured.isEmpty())

        val h2 = Harness()
        h2.withRadioPlaying()
        h2.radioEngine.ready = false
        h2.controller.toggle()
        assertFalse(h2.controller.state.on)
        assertEquals(0, h2.radioEngine.starts)
        assertTrue(h2.toasts.single().contains("设置 → 本地模型"))
        assertTrue(h2.toasts.single().contains("42 MB"))
    }

    @Test fun radioSessionIgnoresSeekAndStopsSilentlyOnSwitch() {
        val h = Harness()
        h.withRadioPlaying()
        h.controller.toggle()
        val req = h.radioEngine.lastRequest!!
        val epochBefore = req.seekEpoch()
        h.controller.onSeek(120_000L)
        assertEquals(epochBefore, req.seekEpoch()) // 直播会话不吃 seek 重锚信号

        // 切到另一个电台 → 静默停止（无新 toast）
        val toastCount = h.toasts.size
        h.controller.onPlaybackState(h.snapshot.copy(currentMediaId = "radio:s9"))
        assertFalse(h.controller.state.on)
        assertEquals(1, h.radioEngine.stops)
        assertEquals(0, h.engine.stops)
        assertEquals(toastCount, h.toasts.size)
        assertTrue(h.controller.state.lines.isEmpty())

        // 电台识别中直接切回单集 → 同样静默停止
        val h2 = Harness()
        h2.withRadioPlaying()
        h2.controller.toggle()
        h2.controller.onPlaybackState(h2.snapshot.copy(currentMediaId = "ep1"))
        assertFalse(h2.controller.state.on)
        assertEquals(1, h2.radioEngine.stops)
        assertEquals(0, h2.engine.stops)
    }

    @Test fun radioSessionEndsWithToastWhenStreamEndsOrErrors() {
        val h = Harness()
        h.withRadioPlaying()
        h.controller.toggle()
        h.radioEngine.listener!!.onBatch(5.0, 0.0, "line one")
        assertEquals(1, h.controller.state.lines.size)

        // 直播只是缓冲/短暂卡顿（未结束、无错误）：会话保持开启
        h.controller.onPlaybackState(h.snapshot.copy(isPlaying = false, isBuffering = true))
        assertTrue(h.controller.state.on)
        assertEquals(0, h.radioEngine.stops)

        // 普通暂停（手动暂停 / 睡眠定时到点 / 音频焦点暂失）：保留会话，继续播放后接着识别
        h.controller.onPlaybackState(h.snapshot.copy(isPlaying = false))
        assertTrue(h.controller.state.on)
        assertEquals(0, h.radioEngine.stops)
        assertEquals(1, h.controller.state.lines.size)

        // 直播流被服务端断开 → ENDED：结束识别、清空实时行并提示
        h.controller.onPlaybackState(h.snapshot.copy(isPlaying = false, ended = true))
        assertFalse(h.controller.state.on)
        assertEquals(1, h.radioEngine.stops)
        assertEquals(0, h.engine.stops)
        assertEquals("直播播放已中断，实时识别已停止", h.toasts.last())
        assertTrue(h.controller.state.lines.isEmpty())
        assertFalse(h.controller.state.stream)

        // 播放出错（error 非空）同样结束
        val h2 = Harness()
        h2.withRadioPlaying()
        h2.controller.toggle()
        h2.controller.onPlaybackState(
            h2.snapshot.copy(isPlaying = false, error = "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"),
        )
        assertFalse(h2.controller.state.on)
        assertEquals(1, h2.radioEngine.stops)
        assertEquals("直播播放已中断，实时识别已停止", h2.toasts.last())

        // 单集会话不受影响：单集的播完/出错仍由上层播完逻辑与原文字稿视图处理
        val h3 = Harness()
        h3.controller.toggle()
        h3.controller.onPlaybackState(h3.snapshot.copy(isPlaying = false, ended = true))
        assertTrue(h3.controller.state.on)
        assertEquals(0, h3.engine.stops)
    }

    @Test fun radioSessionStopsOnSystemStopIdleAndIgnoresStaleStoppedBeforeConfirmed() {
        // 系统停播（通知栏/媒体键 STOP → ExoPlayer STATE_IDLE，媒体 id 不变）：结束识别并提示
        val h = Harness()
        h.withRadioPlaying()
        h.controller.toggle()
        h.controller.onPlaybackState(h.snapshot.copy(isPlaying = false, idle = true))
        assertFalse(h.controller.state.on)
        assertEquals(1, h.radioEngine.stops)
        assertEquals("直播播放已中断，实时识别已停止", h.toasts.last())

        // 从停播/暂停态点实时识别：重新起播是异步的，确认本台真正进入缓冲/播放前，旧的 idle/ended 快照迟到不算中断
        val h2 = Harness()
        h2.withRadioPlaying(paused = true)
        h2.snapshot = h2.snapshot.copy(idle = true)
        h2.controller.toggle()
        assertEquals(listOf("s1"), h2.stationsEnsured)
        assertTrue(h2.controller.state.on)
        h2.controller.onPlaybackState(h2.snapshot.copy(isPlaying = false, idle = true, ended = true))
        assertTrue(h2.controller.state.on)
        assertEquals(0, h2.radioEngine.stops)

        // 播放器确认切回本台（缓冲中）
        h2.controller.onPlaybackState(h2.snapshot.copy(isPlaying = false, isBuffering = true, idle = false))
        assertTrue(h2.controller.state.on)
        // 之后系统停播 → 正常收尾
        h2.controller.onPlaybackState(h2.snapshot.copy(isPlaying = false, idle = true))
        assertFalse(h2.controller.state.on)
        assertEquals(1, h2.radioEngine.stops)
        assertEquals("直播播放已中断，实时识别已停止", h2.toasts.last())
    }

    @Test fun radioToggleAgainAndStartFailureStopTapEngine() {
        val h = Harness()
        h.withRadioPlaying()
        h.controller.toggle()
        h.controller.toggle()
        assertFalse(h.controller.state.on)
        assertEquals(1, h.radioEngine.stops)
        assertFalse(h.controller.state.stream)
        assertEquals(1, h.toasts.size)

        val h2 = Harness()
        h2.withRadioPlaying()
        h2.radioEngine.startError = IllegalThreadStateException("boom")
        h2.controller.toggle()
        assertFalse(h2.controller.state.on)
        assertTrue(h2.controller.state.err)
        assertEquals("实时识别启动失败，请重试", h2.controller.state.text)
        assertEquals("起后台识别线程失败，请重试", h2.toasts.last())
        assertEquals(1, h2.radioEngine.stops)
    }
}