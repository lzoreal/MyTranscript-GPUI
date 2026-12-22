package com.myt.cover.feature.playback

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
        if (!state.on) return
        val pos = positionMs.coerceAtLeast(0L)
        this.positionMs = pos
        seekAnchorMs = pos
        seekEpoch++
    }

    /** 播放器状态更新：刷新位置快照；换集时静默停止（对齐桌面端 play_current 里的 live_stop_silent）。 */
    fun onPlaybackState(snapshot: PlaybackUiState) {
        positionMs = snapshot.positionMs.coerceAtLeast(0L)
        if (snapshot.durationMs > 0L) durationMs = snapshot.durationMs
        val live = state
        if (!live.on) return
        val mediaId = snapshot.currentMediaId ?: return
        if (mediaId == live.episodeId) {
            seenEpisode = true
            return
        }
        if (!seenEpisode && mediaId == previousMediaId) return
        stopSilent()
    }

    fun toggle() {
        if (state.on) {
            stop()
            return
        }
        if (!moduleOn()) {
            toast("实时识别模块已在设置里关闭")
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
            toast("实时识别需要本机语音模型：请先到 设置 → 本地模型 下载 Vosk 英文小模型（约 42 MB）")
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
        val seq = sessionSeq + 1
        sessionSeq = seq
        seenEpisode = snap.currentMediaId == ep.id && !wasPaused
        previousMediaId = snap.currentMediaId
        val startSeekEpoch = seekEpoch
        positionMs = (anchorSec * 1000.0).toLong().coerceAtLeast(0L)
        durationMs = (ep.durationSec * 1000.0).toLong().coerceAtLeast(0L)
        emit(
            LiveAsrState(
                on = true,
                episodeId = ep.id,
                err = false,
                text = "实时识别中…",
                lines = emptyList(),
                aheadSec = 0.0,
                progress = if (lead > 0) 0f else 1f,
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
                    durationMs = { durationMs },
                    leadSecs = { leadSecs() },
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
            return
        }
        val leadTxt = LiveAsrRules.leadLabel(lead)
        toast(
            if (wasPaused) "已开始播放并开启实时识别：$leadTxt，只显示本次结果"
            else "实时识别已开启：$leadTxt，只显示本次结果，不写回文字稿"
        )
    }

    /** 实时识别条上的「复制」：把本次会话识别出的全部行（带 [m:ss] 时间戳）写进剪贴板。 */
    fun copy() {
        val lines = state.lines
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
        runCatching { engine.stop() }
        positionMs = 0L
        durationMs = 0L
        emit(LiveAsrState())
    }

    fun release() = stopSilent()

    private fun handleBatch(seq: Long, atSec: Double, aheadSec: Double, text: String) {
        if (!state.on || seq != sessionSeq) return
        val lead = LiveAsrRules.clampLead(leadSecs())
        val ahead = aheadSec.coerceAtLeast(0.0)
        var next = state.copy(
            err = false,
            aheadSec = ahead,
            progress = LiveAsrRules.progressPct(ahead, lead),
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
        emit(
            state.copy(
                err = true,
                aheadSec = 0.0,
                progress = 0f,
                text = "实时识别不可用：$message",
            )
        )
    }
}