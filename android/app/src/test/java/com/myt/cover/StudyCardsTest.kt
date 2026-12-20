package com.myt.cover

import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.StudyCards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyCardsTest {

    private fun line(index: Int, en: String = "Sentence $index", zh: String = "句子 $index") =
        TranscriptLine(index, index * 10.0, index * 10.0 + 9.0, en, zh, emptyList())

    @Test
    fun picksFourSpreadCardsFromManyLines() {
        val lines = (0 until 40).map { line(it) }
        val cards = StudyCards.pick(lines, 4)
        assertEquals(4, cards.size)
        assertEquals(0, cards.first().index)
        assertEquals(39, cards.last().index)
        assertEquals(cards.size, cards.map { it.index }.distinct().size)
        assertTrue(cards.all { it.en.isNotBlank() && it.zh.isNotBlank() })
    }

    @Test
    fun skipsLinesMissingTranslations() {
        val lines = listOf(
            line(0, en = "Only English", zh = ""),
            line(1),
            line(2, en = "", zh = "只有中文"),
            line(3),
            line(4),
        )
        val cards = StudyCards.pick(lines, 4)
        assertEquals(listOf(1, 3, 4), cards.map { it.index })
    }

    @Test
    fun returnsEmptyWhenNothingUsableOrCountNotPositive() {
        val lines = (0 until 10).map { line(it) }
        assertTrue(StudyCards.pick(lines, 0).isEmpty())
        assertTrue(StudyCards.pick(listOf(line(0, en = "x", zh = "")), 4).isEmpty())
        assertTrue(StudyCards.pick(emptyList(), 4).isEmpty())
    }

    @Test
    fun fewerLinesThanRequestedReturnsAll() {
        val lines = (0 until 2).map { line(it) }
        assertEquals(listOf(0, 1), StudyCards.pick(lines, 4).map { it.index })
    }
}
