package com.myt.cover.theme.expressive

import com.myt.cover.model.WordTime

/** 句末之后再亮一小段时间的容差（同 Windows `reader_full.rs` / `words.rs` 口径）。 */
internal const val SPEECH_END_TOLERANCE_SEC = 0.35

/** 倍速限制在 0.25x..4x，避免异常倍速让帧间插值失真。 */
internal fun clampWordSpeed(speed: Float): Float = speed.coerceIn(0.25f, 4f)

/** 播放中用 500ms 桥接进度 + 帧间隔按倍速插值出的稿内时钟（秒）。 */
internal fun wordClockSec(baseMs: Long, elapsedMs: Double, speed: Float): Double =
    (baseMs + elapsedMs * clampWordSpeed(speed)) / 1000.0

/** 当前词 = 最后一个已开始（startSec <= clockSec）的词；未开始返回 -1。 */
internal fun activeWordIndex(words: List<WordTime>, clockSec: Double): Int {
    var idx = -1
    for (i in words.indices) {
        if (clockSec >= words[i].startSec) idx = i else break
    }
    return idx
}

/**
 * 整句词表视角的当前词（对齐 Windows `words::Words::index`）：
 * - 任一末词终点 > 0 视为有词级时间：取最后一个已开始的词（未开始返回 -1）；
 * - 无词级时间：按句内进度 `(clockSec - startSec) / (endSec - startSec)` 均匀落到第几个词上。
 * 空词表返回 -1。
 */
internal fun activeWordIndex(
    words: List<WordTime>,
    clockSec: Double,
    sentenceStartSec: Double,
    sentenceEndSec: Double,
): Int {
    if (words.isEmpty()) return -1
    if (words.any { it.endSec > 0.0 }) return activeWordIndex(words, clockSec)
    val span = (sentenceEndSec - sentenceStartSec).takeIf { it > 0.0 } ?: 1.0
    val frac = ((clockSec - sentenceStartSec) / span).coerceIn(0.0, 1.0)
    return ((frac * words.size).toInt()).coerceIn(0, words.size - 1)
}

/**
 * 当前句：最后一个 startSec <= posSec 的句子；
 * 句末 = 末词终点（> 0）否则下一句起点否则本句 endSec（> start）否则本句起点，超过句末 + 容差后不再点亮。
 * 句首之前返回 -1。
 */
internal fun activeTranscriptLineIndex(
    lines: List<ExTranscriptLine>,
    posSec: Double,
    toleranceSec: Double = SPEECH_END_TOLERANCE_SEC,
): Int {
    if (lines.isEmpty()) return 0
    var idx = -1
    for (i in lines.indices) {
        if (lines[i].startSec <= posSec) idx = i else break
    }
    if (idx < 0) return -1
    val line = lines[idx]
    val next = lines.getOrNull(idx + 1)?.startSec
    val lastWordEnd = line.words.lastOrNull()?.endSec?.takeIf { it > 0.0 }
    val speechEnd = lastWordEnd
        ?: next
        ?: line.endSec.takeIf { it > line.startSec }
        ?: line.startSec
    return if (posSec <= speechEnd + toleranceSec) idx else -1
}