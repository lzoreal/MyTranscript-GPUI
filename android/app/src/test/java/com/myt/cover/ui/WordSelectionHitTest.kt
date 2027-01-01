package com.myt.cover.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 触点命中核心（合成等宽字形框，脱离真实字体排版）：
 * 只认字形附近，行尾空白/行下空白不误选，词间缝隙取最近词。
 */
class WordSelectionHitTest {
    private val text = "Don't stop well-known things."
    private val cell = 10f
    private val lineTop = 0f
    private val lineBottom = 20f
    private val slop = 8f

    /** 模拟 getOffsetForPosition：按等宽字符夹到最近字符起点。 */
    private val offsetAt: (Offset) -> Int = { p ->
        (p.x / cell).toInt().coerceIn(0, text.length)
    }

    /** 每个字母/符号占一个 10px 单元；空格也给框，方便验证缝隙取最近词。 */
    private val rectsOf: (IntRange) -> List<Rect> = { range ->
        val l = range.first.coerceIn(0, text.length)
        val r = (range.last + 1).coerceIn(l, text.length)
        if (r <= l) emptyList() else listOf(Rect(l * cell, lineTop, r * cell, lineBottom))
    }

    private fun hit(point: Offset, slopPx: Float = slop): IntRange? =
        WordSelection.rangeAtPointWith(text, point, slopPx, offsetAt, rectsOf)

    @Test
    fun hits_word_under_pointer_with_hyphen_kept() {
        val range = WordSelection.rangeAt(text, text.indexOf("well"))!!
        val center = Offset((range.first + range.last + 1) * cell / 2f, 10f)
        val hit = hit(center)
        assertEquals(range, hit)
        assertEquals("well-known", WordSelection.wordOf(text, hit!!))
    }

    @Test
    fun rejects_trailing_blank_and_area_below_text() {
        // 行尾很远处的空白：offsetAt 会返回句末，被字形框距离过滤掉。
        assertNull(hit(Offset(560f, 10f)))
        // 空白位于最后词右侧 40px（超过 8px 容差）。
        assertNull(hit(Offset(text.length * cell + 40f, 10f)))
        // 文本下方很远（相邻行/译文区域）。
        assertNull(hit(Offset(60f, 120f)))
        // 文本上方很远。
        assertNull(hit(Offset(60f, -40f)))
        // 刚好在容差内：最后一个词右缘 + 6px 仍可命中。
        val lastWord = WordSelection.rangeAt(text, text.length - 1)!!
        val edge = Offset((lastWord.last + 1) * cell + 6f, 10f)
        assertEquals(lastWord, hit(edge))
    }

    @Test
    fun gap_between_words_picks_nearest_word() {
        val first = WordSelection.rangeAt(text, 0)!!
        val second = WordSelection.rangeAt(text, text.indexOf("stop"))!!
        // "Don't" 右缘 = 5*10 = 50；"stop" 左缘 = 6*10 = 60；中点 55 两侧等距。
        val mid = hit(Offset(55f, 10f))
        assertTrue("缝隙命中应为相邻词，实际 ${mid?.let { WordSelection.wordOf(text, it) }}", mid == first || mid == second)
        // 偏向 "stop" 一侧（离 Don't 7px，离 stop 3px）取 stop。
        assertEquals(second, hit(Offset(57f, 10f)))
        // 偏向 "Don't" 一侧（离 Don't 3px，离 stop 7px）取 Don't。
        assertEquals(first, hit(Offset(53f, 10f)))
        // 离两侧都超过 8px 的宽空白（若文本有连续空格）不命中。
        val spaced = "a    b"
        val spacedRects: (IntRange) -> List<Rect> = { r ->
            val l = r.first.coerceIn(0, spaced.length)
            val e = (r.last + 1).coerceIn(l, spaced.length)
            if (e <= l) emptyList() else listOf(Rect(l * cell, lineTop, e * cell, lineBottom))
        }
        val spacedHit = WordSelection.rangeAtPointWith(
            spaced,
            Offset(27f, 10f), // a:0..10, 空格 10..50, b:50..60；离两侧 17/23px
            slopPx = slop,
            offsetAt = { p -> (p.x / cell).toInt().coerceIn(0, spaced.length) },
            rectsOf = spacedRects,
        )
        assertNull(spacedHit)
    }
}