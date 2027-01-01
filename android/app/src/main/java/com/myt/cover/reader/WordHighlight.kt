package com.myt.cover.reader

import com.myt.cover.model.WordTime

enum class WordPlaybackState { PAST, ACTIVE, PENDING }

/** 单个词在拼接后英文文本里的字符区间与播放状态。 */
data class WordSpan(
    val start: Int,
    val end: Int,
    val state: WordPlaybackState,
)

data class WordHighlightLayout(val spans: List<WordSpan>) {
    val activeSpan: WordSpan? get() = spans.firstOrNull { it.state == WordPlaybackState.ACTIVE }
}

/**
 * 逐词高亮（Apple Podcasts 风格）的纯文本布局规则。
 * 当前词取「最后一个已开始」的词：词间停顿或尾静音时胶囊停在刚说过的词上，
 * 直到下一个词开始再平滑移动，不会在停顿处闪灭。
 */
object WordHighlight {
    fun layout(words: List<WordTime>, tSec: Double): WordHighlightLayout {
        if (words.isEmpty()) return WordHighlightLayout(emptyList())
        var activeIndex = -1
        for (i in words.indices) {
            if (tSec >= words[i].startSec) activeIndex = i
        }
        var cursor = 0
        val spans = ArrayList<WordSpan>(words.size)
        words.forEachIndexed { i, word ->
            if (i > 0) cursor += 1 // 词与词之间用一个空格拼接
            val start = cursor
            cursor += word.text.length
            val state = when {
                activeIndex < 0 || i > activeIndex -> WordPlaybackState.PENDING
                i == activeIndex -> WordPlaybackState.ACTIVE
                else -> WordPlaybackState.PAST
            }
            spans += WordSpan(start, cursor, state)
        }
        return WordHighlightLayout(spans)
    }
}