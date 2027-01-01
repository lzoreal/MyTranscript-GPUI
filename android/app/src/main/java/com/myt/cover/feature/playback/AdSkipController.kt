package com.myt.cover.feature.playback

import android.os.SystemClock
import com.myt.cover.reader.AdEdit
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.EpisodeAsk
import com.myt.cover.reader.TAG_AD
import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptLine
import com.myt.cover.playback.PlaybackUiState
import com.myt.cover.reader.SkipLevel
import kotlin.math.abs

/** 自动跳过广告与手动修正区间。 */
data class AdSkipState(
    val skipAds: Boolean = false,
    val skipLevel: SkipLevel = SkipLevel.Ads,
    val edits: Map<String, AdEdit> = emptyMap(),
    val mark: Pair<String, Float>? = null,
)

interface AdSkipPrefs {
    var skipAds: Boolean
    var skipLevel: String
    var adEditsJson: String
}

/**
 * 广告区间控制器：按字幕文本 + AI 广告段生成区间，叠加手动修正，驱动自动跳过与手动标记。
 * 播放跳转与进度写回通过回调交回 VM。
 */
class AdSkipController(
    private val prefs: AdSkipPrefs,
    private val episodeById: (String) -> Episode?,
    private val currentEpisode: () -> Episode?,
    private val transcriptLines: (String) -> List<TranscriptLine>,
    private val elapsedSec: (Episode) -> Double,
    private val aiAdRanges: (String) -> List<AdRange>,
    private val playbackState: () -> PlaybackUiState,
    private val onJump: (Episode, Long) -> Unit,
    private val onAutoSkip: (String, Long) -> Unit,
    private val toast: (String) -> Unit,
    private val onChange: (AdSkipState) -> Unit,
    initial: AdSkipState = AdSkipState(
        skipAds = prefs.skipAds,
        skipLevel = SkipLevel.fromKey(prefs.skipLevel),
    ),
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    var state: AdSkipState = initial
        private set

    private var lastSkippedAd: Pair<String, Pair<Float, Float>>? = null
    private var nextAdTickAt = 0L

    private fun emit(next: AdSkipState) {
        state = next
        onChange(next)
    }

    fun restore(edits: Map<String, AdEdit>) {
        emit(state.copy(edits = edits))
    }

    fun applyImportedSync(skipAds: Boolean, skipLevel: String, edits: Map<String, AdEdit>) {
        val level = SkipLevel.fromKey(skipLevel)
        prefs.skipAds = skipAds
        prefs.skipLevel = level.key
        prefs.adEditsJson = AdScan.encodeEdits(edits)
        lastSkippedAd = null
        emit(state.copy(skipAds = skipAds, skipLevel = level, edits = edits))
    }

    /** 当前集字幕的疑似广告/推广/寒暄区间，套用按集保存的手动修正。 */
    fun adRangesForLines(
        lines: List<TranscriptLine>,
        episodeId: String,
        edits: Map<String, AdEdit> = state.edits,
    ): List<AdRange> {
        if (lines.isEmpty()) return emptyList()
        val base = AdScan.analyzeLines(lines)
        val ai = aiAdRanges(episodeId)
        val auto = if (ai.isNotEmpty()) AdScan.mergeAdRanges(base, ai) else base
        val edit = edits[episodeId]
        return if (edit != null && !edit.isEmpty()) AdScan.applyAdEdits(auto, edit.hidden, edit.added) else auto
    }

    private fun saveEdits(next: Map<String, AdEdit>) {
        prefs.adEditsJson = AdScan.encodeEdits(next)
        emit(state.copy(edits = next))
    }

    fun applySkipAds(value: Boolean) {
        if (state.skipAds == value) return
        prefs.skipAds = value
        lastSkippedAd = null
        emit(state.copy(skipAds = value))
        toast(if (value) "自动跳过已开启（仅本集播放时）" else "自动跳过已关闭")
    }

    fun toggleAutoSkip() = applySkipAds(!state.skipAds)

    fun applySkipLevel(level: SkipLevel) {
        prefs.skipLevel = level.key
        lastSkippedAd = null
        emit(state.copy(skipLevel = level))
        toast("跳过级别：${level.label}")
    }

    fun markBegin() {
        val ep = currentEpisode()
        if (ep == null) {
            toast("先播放这一集。")
            return
        }
        val at = elapsedSec(ep).toFloat()
        emit(state.copy(mark = ep.id to at))
        toast("已记广告起点 ${EpisodeAsk.clockLabel(at.toDouble())}；播到结束处点「到此为止」")
    }

    fun markCancel() {
        if (state.mark != null) emit(state.copy(mark = null))
    }

    fun markFinish() {
        val mark = state.mark ?: return
        val (id, start) = mark
        val ep = currentEpisode()
        if (ep == null || ep.id != id) {
            emit(state.copy(mark = null))
            toast("已换集，手动标记作废。")
            return
        }
        var end = elapsedSec(ep).toFloat()
        if (ep.durationSec > 0) end = minOf(end, ep.durationSec.toFloat())
        if (end - start < 1f) {
            toast("区间太短（至少 1 秒），等播到广告结束处再点。")
            return
        }
        val range = AdRange(start, end, "手动标记", strong = true, ai = false, tag = TAG_AD)
        val old = state.edits[id] ?: AdEdit()
        val hidden = old.hidden.filterNot { (s, e) -> abs(range.start - s) <= 1.0f && abs(range.end - e) <= 1.5f }
        saveEdits(state.edits + (id to AdEdit(added = old.added + range, hidden = hidden)))
        emit(state.copy(mark = null))
        toast(
            "已添加广告区间 ${EpisodeAsk.clockLabel(start.toDouble())}–${EpisodeAsk.clockLabel(end.toDouble())}，自动跳过会认它"
        )
    }

    fun removeRange(episodeId: String, index: Int) {
        val ep = episodeById(episodeId) ?: return
        val ranges = adRangesForLines(transcriptLines(ep.id), ep.id)
        val r = ranges.getOrNull(index) ?: return
        val old = state.edits[ep.id] ?: AdEdit()
        var manual = false
        val added = old.added.toMutableList()
        val pos = added.indexOfFirst { abs(it.start - r.start) < 0.05f && abs(it.end - r.end) < 0.05f }
        val hidden = old.hidden.toMutableList()
        if (pos >= 0) {
            added.removeAt(pos)
            manual = true
        } else {
            hidden.add(r.start to r.end)
        }
        val edit = AdEdit(added = added, hidden = hidden)
        saveEdits(if (edit.isEmpty()) state.edits - ep.id else state.edits + (ep.id to edit))
        toast(
            if (manual) "已删除手动标记的广告区间"
            else "已忽略 ${EpisodeAsk.clockLabel(r.start.toDouble())}–${EpisodeAsk.clockLabel(r.end.toDouble())} 这段"
        )
    }

    private fun jumpToAdPoint(ep: Episode, sec: Float) {
        if (!ep.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        val target = (sec * 1000f).toLong().coerceAtLeast(0L)
        onJump(ep, target)
    }

    fun skipRange(episodeId: String, index: Int) {
        val ep = episodeById(episodeId) ?: return
        val r = adRangesForLines(transcriptLines(ep.id), ep.id).getOrNull(index) ?: return
        jumpToAdPoint(ep, r.end + 0.2f)
        val len = (r.end - r.start).coerceAtLeast(0f)
        toast("已跳过 ${EpisodeAsk.clockLabel(len.toDouble())} 的疑似广告")
    }

    fun jumpRange(episodeId: String, index: Int) {
        val ep = episodeById(episodeId) ?: return
        val r = adRangesForLines(transcriptLines(ep.id), ep.id).getOrNull(index) ?: return
        jumpToAdPoint(ep, (r.start - 1f).coerceAtLeast(0f))
        toast("已跳到广告开头前 1 秒（${EpisodeAsk.clockLabel(r.start.toDouble())}）")
    }

    /** 每 1 秒一次的自动跳过（对齐真壳 `ad_auto_tick`）。 */
    fun tickAutoSkip() {
        if (!state.skipAds) return
        val nowMs = clock()
        if (nowMs < nextAdTickAt) return
        nextAdTickAt = nowMs + 1000L
        val playback = playbackState()
        if (!playback.isPlaying) return
        val id = playback.currentMediaId ?: return
        val ep = episodeById(id) ?: return
        val lines = transcriptLines(id)
        if (lines.isEmpty()) return
        val t = playback.positionMs / 1000f
        var skipped = lastSkippedAd?.takeIf { it.first == id }?.second
        if (skipped != null) {
            if (t >= skipped.first && t < skipped.second) return
            if (t >= skipped.second) {
                lastSkippedAd = null
                skipped = null
            }
        }
        val ranges = adRangesForLines(lines, id)
        val target = AdScan.autoSkipTarget(t, ranges, state.skipLevel, skipped) ?: return
        val toMs = ((target.end + 0.2f) * 1000f).toLong().coerceAtLeast(0L)
        onAutoSkip(id, toMs)
        lastSkippedAd = id to (target.start to target.end)
        toast(
            "已跳过${AdScan.tagLabel(target.tagName())} " +
                "${EpisodeAsk.clockLabel(target.start.toDouble())}–${EpisodeAsk.clockLabel(target.end.toDouble())}"
        )
    }
}