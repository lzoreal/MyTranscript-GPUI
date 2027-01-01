package com.myt.cover

import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.SearchField
import com.myt.cover.reader.TranscriptSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptSearchTest {

    private fun line(index: Int, en: String, zh: String = "") = TranscriptLine(
        index = index,
        startSec = index * 4.0,
        endSec = index * 4.0 + 3.0,
        en = en,
        zh = zh,
        words = emptyList(),
    )

    @Test
    fun findsCaseInsensitiveEnglishMatchesInOrder() {
        val lines = listOf(
            line(0, "Hello world, hello again."),
            line(1, "Nothing here."),
            line(2, "HELLO from the other line."),
        )
        val hits = TranscriptSearch.find(lines, "hello")
        assertEquals(3, hits.size)
        assertTrue(hits.all { it.field == SearchField.EN })
        assertEquals(listOf(0, 0, 2), hits.map { it.lineIndex })
        assertEquals(0..4, hits[0].range)
        assertEquals(13..17, hits[1].range)
        assertEquals(0..4, hits[2].range)
    }

    @Test
    fun findsChineseSubstringInTranslation() {
        val lines = listOf(
            line(0, "Hello", "你好，世界。你好！"),
            line(1, "Bye", "再见"),
        )
        val hits = TranscriptSearch.find(lines, "你好")
        assertEquals(2, hits.size)
        assertTrue(hits.all { it.field == SearchField.ZH && it.lineIndex == 0 })
        assertEquals(0..1, hits[0].range)
        assertEquals(6..7, hits[1].range)
    }

    @Test
    fun blankQueryOrNoMatchReturnsEmpty() {
        val lines = listOf(line(0, "Hello world."))
        assertTrue(TranscriptSearch.find(lines, "").isEmpty())
        assertTrue(TranscriptSearch.find(lines, "   ").isEmpty())
        assertTrue(TranscriptSearch.find(lines, "missing").isEmpty())
    }

    @Test
    fun matchesAreNonOverlappingAndGroupedByField() {
        val lines = listOf(
            line(0, "aaaa", "aaaaa"),
            line(1, "aa", "无"),
        )
        val hits = TranscriptSearch.find(lines, "aa")
        assertEquals(5, hits.size)
        val en = TranscriptSearch.rangesByField(hits, SearchField.EN)
        val zh = TranscriptSearch.rangesByField(hits, SearchField.ZH)
        assertEquals(listOf(0..1, 2..3), en[0])
        assertEquals(listOf(0..1), en[1])
        assertEquals(listOf(0..1, 2..3), zh[0])
        assertFalse(zh.containsKey(1))
    }

    @Test
    fun stepWrapsAroundBothDirections() {
        assertEquals(1, TranscriptSearch.step(0, 3, 1))
        assertEquals(2, TranscriptSearch.step(0, 3, -1))
        assertEquals(0, TranscriptSearch.step(2, 3, 1))
        assertEquals(2, TranscriptSearch.step(9, 3, 0))
        assertEquals(0, TranscriptSearch.step(5, 0, 1))
    }
}
