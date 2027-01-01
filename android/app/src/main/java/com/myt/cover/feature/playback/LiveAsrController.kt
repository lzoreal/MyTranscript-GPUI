package com.myt.cover.feature.playback

import com.myt.cover.data.RadioStation
import com.myt.cover.model.Episode
import com.myt.cover.playback.LiveAsrRules
import com.myt.cover.playback.LiveLine
import com.myt.cover.playback.PlaybackUiState

/** 实时识别会话的 UI 状态（只在本次会话有效，不写回文字稿）。 */
data class LiveAsrState(
    val on: Boolean = false,
    val episodeId: String? = null,
    val err: Boolean = false,
    val text: String = "",
    val lines: List<LiveLine> = emptyList(),
    val aheadSec: Double = 0.0,
    val progress: Float = 0f,
    /** true = 直播电台会话：跟随直播音频输出识别，没有提前量，进度条恒满。 */
    val stream: Boolean = false,
    /** true = 单集直读音频失败后回退到播放器输出抽头：跟随当前播放，没有提前量。 */
    val tapped: Boolean = false,
)

/**
 * 实时识别会话编排（对齐桌面端 `live_toggle` / `live_copy` / `live_stop` / `dispatch.rs LiveAsr`）：
 * - 开启前校验模块开关、当前集、音频地址、本机模型；暂停或未起播时先起播再开采样；
 * - 识别线程回调经 [postToMain] 回主线程，丢弃旧会话 / 换集后的迟到结果；
 * - 换集（播放状态 currentMediaId 变化）自动静默停止并清理，不通知 UI；
 * - 不写回原文字稿：识别行只存在 [LiveAsrState.lines]。
 */
class LiveAsrController(
    private val engine: LiveAsrEngine,
    private val currentEpisode: () -> Episode?,
    private val audioUrlFor: (Episode) -> String?,
    private val playbackState: () -> PlaybackUiState,
    /** 切集或暂停态开启时：确保开始/继续播放当前集，并返回本次识别的时间轴锚点（秒）。 */
    private val ensurePlayingAndAnchorSec: (Episode) -> Double,
    private val leadSecs: () -> Int,
    private val moduleOn: () -> Boolean,
    private val copyToClipboard: (String) -> Unit,
    private val toast: (String) -> Unit,
    private val postToMain: (() -> Unit) -> Unit,
    private val onChange: (LiveAsrState) -> Unit,
    initial: LiveAsrState = LiveAsrState(),
    // —— 直播电台：当前有活动电台时优先识别电台；音频来自播放器输出抽头（[radioEngine]），无提前量 ——
    private val radioEngine: LiveAsrEngine? = null,
    private val currentStation: () -> RadioStation? = { null },
    private val radioMediaId: (RadioStation) -> String = { "radio:${it.id}" },
    private val ensurePlayingForStation: (RadioStation) -> Unit = {},
    // —— 单集直读失败（HLS / 音频地址被拒 / 不支持格式等）时回退到播放器输出抽头（与电台共用 [radioEngine]）——
    private val fallbackEngine: LiveAsrEngine? = null,
) {
    var state: LiveAsrState = initial
        private set

    /** 识别线程按 ~120ms 轮询的位置/时长快照（只在主线程写入）。 */
    @Volatile private var positionMs: Long = 0L
    @Volatile private var durationMs: Long = 0L
    /** 明确的进度跳转信号：每次 seek 自增 + 记录跳转目标；识别线程发现变化就重锚解码与识别器。 */
    @Volatile private var seekEpoch: Long = 0L
    @Volatile private var seekAnchorMs: Long = 0L
    @Volatile private var sessionSeq: Long = 0L
    /** 当前会话实际使用的引擎（单集预解码 / 直播抽头），停止时只停它。 */
    private var activeEngine: LiveAsrEngine? = null
    /** 本次会话是否已经看到播放器真正切到本集（过滤起播瞬间的旧状态事件）。 */
    private var seenEpisode = false
    /** 开启会话那一刻播放器挂着的媒体 id：切集起播后，这个 id 的迟到状态事件不算「换集」。 */
    private var previousMediaId: String? = null

    private fun emit(next: LiveAsrState) {
        state = next
        onChange(next)
    }

    /** 播放器上报了一次明确跳转（拖动进度条 / 跳句 / 广告跳过 / 循环）：进行中的会话重锚到新位置。 */
    fun onSeek(positionMs: Long) {
        if (!state.on || state.stream || state.tapped) return
        val pos = positionMs.coerceAtLeast(0L)
        this.positionMs = pos
        seekAnchorMs = pos
        seekEpoch++
        // 跳转后识别线程会从新位置重置解码与识别器；旧位置的预识别行作废，避免同步显示时串句。
        if (state.lines.isNotEmpty()) {
            emit(state.copy(lines = emptyList(), aheadSec = 0.0, progress = 0f, text = "实时识别中…"))
        }
    }

    /** 播放器状态更新：刷新位置快照；换集时静默停止（对齐桌面端 play_current 里的 live_stop_silent）。 */
    fun onPlaybackState(snapshot: PlaybackUiState) {
        positionMs = snapshot.positionMs.coerceAtLeast(0L)
        if (snapshot.durationMs > 0L) durationMs = snapshot.durationMs
        val live = state
        if (!live.on) return
        val mediaId = snapshot.currentMediaId ?: return
        if (mediaId == live.episodeId) {
            if (live.stream && seenEpisode && (snapshot.ended || snapshot.error != null || snapshot.idle)) {
                // 直播流被服务端断开（EOF → ENDED）、播放出错，或被系统停播（通知栏/媒体键 STOP → IDLE）：
                // 播放器不再产出音频，抽头收不到新 PCM，本次识别到此结束（停引擎、清空实时行），
                // 避免识别条停在旧行还装作「实时识别中…」。普通暂停（READY 且 playWhenReady=false，含睡眠定时/
                // 音频焦点暂失）不在此列：暂停保留会话，继续播放后接着识别。
                stopSilent()
                toast("直播播放已中断，实时识别已停止")
                return
            }
            seenEpisode = true
            if (live.tapped && seenEpisode && (snapshot.ended || snapshot.error != null || snapshot.idle)) {
                // 单集回退会话在播放器播完/出错/被系统停播时收尾，避免停在「实时识别中…」。
                stopSilent()
                return
            }
            return
        }
        if (!seenEpisode && mediaId == previousMediaId) return
        stopSilent()
    }

    fun toggle() {
        if (state.on) {
            // 出错后直接再点一次等于重试（先清掉错误态再重新建立会话）。
            if (!state.err) {
                stop()
                return
            }
            stopSilent()
        }
        if (!moduleOn()) {
            toast("实时识别模块已在设置里关闭")
            return
        }
        val station = currentStation()
        if (station != null) {
            toggleStation(station)
            return
        }
        val ep = currentEpisode()
        if (ep == null) {
            toast("先选一集，再开启实时识别。")
            return
        }
        val url = audioUrlFor(ep)?.trim().orEmpty()
        if (url.isEmpty()) {
            toast("这一集没有可采集的音频地址。")
            return
        }
        if (!engine.isModelReady()) {
            toast(MODEL_MISSING)
            return
        }
        val snap = playbackState()
        val playingSame = snap.currentMediaId == ep.id && snap.isPlaying && !snap.ended
        val wasPaused = !playingSame
        val anchorSec = if (playingSame) {
            snap.positionMs.coerceAtLeast(0L) / 1000.0
        } else {
            // 先起播再开采样：暂停时解码不会推进，实时识别会一直停在「实时识别中…」。
            ensurePlayingAndAnchorSec(ep)
        }
        val lead = LiveAsrRules.clampLead(leadSecs())
        val started = startSession(
            targetId = ep.id, engine = engine, url = url, stream = false,
            anchorSec = anchorSec, durationMs = (ep.durationSec * 1000.0).toLong().coerceAtLeast(0L),
            initialPositionMs = (anchorSec * 1000.0).toLong().coerceAtLeast(0L),
            lead = lead, snap = snap, alreadyPlaying = !wasPaused,
        )
        if (!started) return
        val leadTxt = LiveAsrRules.leadLabel(lead)
        toast(
            if (wasPaused) "已开始播放并开启实时识别：$leadTxt，只显示本次结果"
            else "实时识别已开启：$leadTxt，只显示本次结果，不写回文字稿"
        )
    }

    /** 直播电台分支：用播放器音频输出抽头引擎，跟随直播（无提前量）；暂停或别的媒体在播时先起播电台。 */
    private fun toggleStation(station: RadioStation) {
        val radio = radioEngine ?: engine
        val url = station.url.trim()
        if (url.isEmpty()) {
            toast("这个电台没有可用的直播流地址")
            return
        }
        if (!radio.isModelReady()) {
            toast(MODEL_MISSING)
            return
        }
        val snap = playbackState()
        val mediaId = radioMediaId(station)
        val playingSame = snap.currentMediaId == mediaId && snap.isPlaying && !snap.ended
        val wasPaused = !playingSame
        if (wasPaused) ensurePlayingForStation(station)
        val started = startSession(
            targetId = mediaId, engine = radio, url = url, stream = true,
            anchorSec = 0.0, durationMs = 0L, initialPositionMs = 0L,
            lead = 0, snap = snap, alreadyPlaying = !wasPaused,
        )
        if (!started) return
        toast(
            if (wasPaused) "已开始播放并开启实时识别：跟随直播，只显示本次结果"
            else "实时识别已开启：跟随直播，只显示本次结果，不写回文字稿"
        )
    }

    /** 建立一次会话并启动引擎；返回 false 表示引擎启动失败（状态已回滚并 toast）。 */
    private fun startSession(
        targetId: String,
        engine: LiveAsrEngine,
        url: String,
        stream: Boolean,
        anchorSec: Double,
        durationMs: Long,
        initialPositionMs: Long,
        lead: Int,
        snap: PlaybackUiState,
        alreadyPlaying: Boolean,
        tapped: Boolean = false,
    ): Boolean {
        val seq = sessionSeq + 1
        sessionSeq = seq
        activeEngine = engine
        seenEpisode = snap.currentMediaId == targetId && alreadyPlaying
        previousMediaId = snap.currentMediaId
        val startSeekEpoch = seekEpoch
        positionMs = initialPositionMs.coerceAtLeast(0L)
        this.durationMs = durationMs
        emit(
            LiveAsrState(
                on = true,
                episodeId = targetId,
                err = false,
                text = "实时识别中…",
                lines = emptyList(),
                aheadSec = 0.0,
                progress = if (stream || tapped || lead <= 0) 1f else 0f,
                stream = stream,
                tapped = tapped,
            )
        )
        val listener = object : LiveAsrListener {
            override fun onBatch(atSec: Double, aheadSec: Double, text: String) {
                postToMain { handleBatch(seq, atSec, aheadSec, text) }
            }

            override fun onError(message: String) {
                postToMain { handleError(seq, message) }
            }
        }
        try {
            engine.start(
                LiveAsrRequest(
                    url = url,
                    anchorSec = anchorSec,
                    positionMs = { positionMs },
                    durationMs = { this.durationMs },
                    leadSecs = { if (stream) 0 else leadSecs() },
                    seekEpoch = { seekEpoch },
                    seekAnchorMs = { seekAnchorMs },
                    initialSeekEpoch = startSeekEpoch,
                ),
                listener,
            )
        } catch (t: Throwable) {
            stopSilent()
            emit(
                state.copy(
                    on = false,
                    err = true,
                    text = "实时识别启动失败，请重试",
                )
            )
            toast("起后台识别线程失败，请重试")
            return false
        }
        return true
    }

    /** 实时识别条上的「复制」：把本次会话识别出的全部行（带 [m:ss] 时间戳）写进剪贴板。 */
    fun copy() {
        val st = state
        // 只复制已经播到的识别行，预识别缓存里未播出的句子不提前泄露。
        val lines = if (st.stream || st.tapped) st.lines else LiveAsrRules.visibleLines(st.lines, positionMs / 1000.0)
        if (lines.isEmpty()) {
            toast("还没有识别出文字，等几秒再复制")
            return
        }
        copyToClipboard(LiveAsrRules.formatCopy(lines))
        toast("已复制 ${lines.size} 行实时识别文本")
    }

    /** 停止并恢复原文字稿（实时识别条上的「停止」/「关闭」）。 */
    fun stop() {
        if (!state.on) return
        stopSilent()
    }

    /** 不通知 UI 的停止（换集 / 模块关闭 / 清空数据时调用）。 */
    fun stopSilent() {
        if (!state.on) return
        sessionSeq++
        seenEpisode = false
        previousMediaId = null
        val used = activeEngine ?: engine
        activeEngine = null
        runCatching { used.stop() }
        positionMs = 0L
        durationMs = 0L
        emit(LiveAsrState())
    }

    fun release() = stopSilent()

    private fun handleBatch(seq: Long, atSec: Double, aheadSec: Double, text: String) {
        if (!state.on || seq != sessionSeq) return
        val st = state
        val follow = st.stream || st.tapped
        val lead = if (follow) 0 else LiveAsrRules.clampLead(leadSecs())
        val ahead = if (follow) 0.0 else aheadSec.coerceAtLeast(0.0)
        var next = st.copy(
            err = false,
            aheadSec = ahead,
            progress = if (st.tapped) 1f else LiveAsrRules.progressPct(ahead, lead),
        )
        if (text.isNotBlank()) {
            val lines = state.lines.toMutableList()
            if (LiveAsrRules.pushLine(lines, atSec, text)) {
                next = next.copy(lines = lines, text = text.trim())
            }
        }
        emit(next)
    }

    private fun handleError(seq: Long, message: String) {
        if (!state.on || seq != sessionSeq) return
        val current = state
        // 单集直读失败（网络地址、重定向、容器/解码器不支持等），但播放器本身能出声：
        // 自动改用播放器输出抽头继续识别（跟随播放、无提前量），不再把「实时识别不可用」甩给用户。
        if (!current.stream && !current.tapped && switchToTapFallback()) return
        emit(
            current.copy(
                err = true,
                aheadSec = 0.0,
                progress = 0f,
                text = "实时识别不可用：$message",
            )
        )
    }

    private fun switchToTapFallback(): Boolean {
        val tap = fallbackEngine ?: return false
        if (!tap.isModelReady()) return false
        val live = state
        val targetId = live.episodeId ?: return false
        val ep = currentEpisode()?.takeIf { it.id == targetId } ?: return false
        val active = activeEngine
        if (active != null) runCatching { active.stop() }
        activeEngine = null
        // 目标单集若已不在播（暂停 / 被切走），先重新起播再由抽头接管。
        val snap = playbackState()
        val sameMedia = snap.currentMediaId == targetId
        val playing = sameMedia && snap.isPlaying && !snap.ended
        if (!playing) runCatching { ensurePlayingAndAnchorSec(ep) }
        val seq = sessionSeq + 1
        sessionSeq = seq
        activeEngine = tap
        seenEpisode = playing
        previousMediaId = snap.currentMediaId
        positionMs = snap.positionMs.coerceAtLeast(0L)
        emit(
            LiveAsrState(
                on = true,
                episodeId = targetId,
                err = false,
                text = "实时识别中…",
                lines = emptyList(),
                aheadSec = 0.0,
                progress = 1f,
                stream = false,
                tapped = true,
            )
        )
        val listener = object : LiveAsrListener {
            override fun onBatch(atSec: Double, aheadSec: Double, text: String) {
                postToMain { handleBatch(seq, atSec, aheadSec, text) }
            }

            override fun onError(message: String) {
                postToMain { handleError(seq, message) }
            }
        }
        try {
            tap.start(
                LiveAsrRequest(
                    url = "",
                    anchorSec = 0.0,
                    positionMs = { positionMs },
                    durationMs = { this.durationMs },
                    leadSecs = { 0 },
                    seekEpoch = { 0L },
                    seekAnchorMs = { 0L },
                    initialSeekEpoch = 0L,
                ),
                listener,
            )
        } catch (t: Throwable) {
            stopSilent()
            emit(state.copy(on = false, err = true, tapped = false, text = "实时识别不可用：$t"))
            return true
        }
        toast("已切换为跟随播放识别")
        // 旧会话的后续回调已被新的 sessionSeq 过滤。
        return true
    }

    companion object {
        private const val MODEL_MISSING =
            "实时识别需要本机语音模型：请先到 设置 → 本地模型 下载 Vosk 英文小模型（约 42 MB）"
    }
}