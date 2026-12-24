package com.myt.cover.playback

import com.myt.cover.model.Episode
import com.myt.cover.rust.RustCore

/** 播放结束时的纯规则，便于 JVM 单测；不依赖 Android / Media3。优先走共享 Rust 内核，失败回退 Kotlin。 */
object PlaybackRules {

    /** 逐句复读状态：在 `[startSec, endSec]` 内还剩 `left` 遍（含正在播的这遍）。 */
    data class RepeatLoop(
        val startSec: Double,
        val endSec: Double,
        val left: Int,
    )

    /** 复读单次判定结果：继续（loop 原样）、回跳并消耗一遍、或结束并暂停。 */
    data class RepeatTick(
        val loop: RepeatLoop?,
        val seekToSec: Double?,
        val pause: Boolean,
    )

    /**
     * 复读循环（对齐 MyTranscript `playRange(start,end,loops)`）：
     * 播到 `elapsedSec >= endSec - 0.06` 才触发；`left > 1` 时回跳到句首再播，否则清空循环并暂停在当前句。
     */
    fun repeatTick(loop: RepeatLoop?, elapsedSec: Double): RepeatTick =
        RustCore.playbackRepeatTick(loop, elapsedSec) ?: repeatTickKotlin(loop, elapsedSec)

    /** 纯 Kotlin 复读判定（回退与自检参照）。 */
    internal fun repeatTickKotlin(loop: RepeatLoop?, elapsedSec: Double): RepeatTick {
        if (loop == null) return RepeatTick(null, null, false)
        if (elapsedSec < loop.endSec - 0.06) return RepeatTick(loop, null, false)
        return if (loop.left > 1) {
            RepeatTick(loop.copy(left = loop.left - 1), loop.startSec.coerceAtLeast(0.0), false)
        } else {
            RepeatTick(null, null, true)
        }
    }

    /**
     * 播完当前集后应自动连播的下一集。
     * 关闭「自动连播下一集」、睡眠定时选中「播完本集」、已是最后一集或下一集没有音频时返回 null。
     */
    fun autoNextEpisode(
        episodes: List<Episode>,
        currentId: String,
        autoNext: Boolean,
        sleepAtEnd: Boolean,
    ): Episode? {
        val idx = RustCore.playbackAutoNext(episodes, currentId, autoNext, sleepAtEnd)
        if (idx != null) return if (idx >= 0) episodes.getOrNull(idx) else null
        return autoNextEpisodeKotlin(episodes, currentId, autoNext, sleepAtEnd)
    }

    /** 纯 Kotlin 自动连播选择（回退与自检参照）。 */
    internal fun autoNextEpisodeKotlin(
        episodes: List<Episode>,
        currentId: String,
        autoNext: Boolean,
        sleepAtEnd: Boolean,
    ): Episode? {
        if (!autoNext || sleepAtEnd) return null
        val index = episodes.indexOfFirst { it.id == currentId }
        if (index < 0) return null
        return episodes.getOrNull(index + 1)?.takeIf { it.hasAudio }
    }

    /** 无缝接续提前量：单集剩余不足 15 秒时切到下一集。 */
    const val GAPLESS_TAIL_MS = 15_000L

    /** 过短的单集不做提前切集，避免连 15 秒提前量都不够分。 */
    const val GAPLESS_MIN_DURATION_MS = 60_000L

    /**
     * 是否应在播完前提前接入下一集：需开启「无缝接续」与「自动连播」，
     * 非「播完本集」睡眠模式，单集不少于 60 秒且已进入最后 15 秒。
     */
    fun shouldGaplessAdvance(
        gapless: Boolean,
        autoNext: Boolean,
        sleepAtEnd: Boolean,
        positionMs: Long,
        durationMs: Long,
    ): Boolean {
        if (!gapless || !autoNext || sleepAtEnd) return false
        if (durationMs < GAPLESS_MIN_DURATION_MS) return false
        return positionMs >= durationMs - GAPLESS_TAIL_MS
    }

    /**
     * 决定从哪个位置开始播放一集（毫秒）。
     * 有未听完的进度时从上次位置续播；从头开始（首次、已听完或显式重播）时，
     * 若开启「跳过片头」且音频足够长，则跳到前 15 秒之后。
     */
    fun startPositionMs(
        savedMs: Long,
        durationMs: Long,
        fromBeginning: Boolean,
        skipIntro: Boolean,
        introMs: Long = 15_000L,
    ): Long = RustCore.playbackStartPosition(savedMs, durationMs, fromBeginning, skipIntro, introMs)
        ?: startPositionMsKotlin(savedMs, durationMs, fromBeginning, skipIntro, introMs)

    /** 纯 Kotlin 起播位置（回退与自检参照）。 */
    internal fun startPositionMsKotlin(
        savedMs: Long,
        durationMs: Long,
        fromBeginning: Boolean,
        skipIntro: Boolean,
        introMs: Long = 15_000L,
    ): Long {
        val duration = durationMs.coerceAtLeast(0L)
        val saved = savedMs.coerceIn(0L, duration)
        val restart = fromBeginning ||
            saved == 0L ||
            (duration > 0L && saved >= duration - 15_000L)
        if (!restart) return saved
        if (!skipIntro) return 0L
        return if (duration > introMs * 2) introMs else 0L
    }
}