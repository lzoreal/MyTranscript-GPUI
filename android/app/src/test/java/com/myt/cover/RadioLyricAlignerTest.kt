package com.myt.cover

import com.myt.cover.data.RadioLyricAligner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioLyricAlignerTest {
    private val lyrics = listOf(
        "Walking down the empty street tonight",
        "Every shadow turns into a light",
        "I can hear the city call my name",
        "Nothing ever feels the same",
        "And we sing until the morning comes",
        "Under neon skies and setting suns",
    )

    @Test fun matchesMiddleLineFromRecognizedSentence() {
        val m = RadioLyricAligner.match("hear the city call my name", lyrics)
        assertEquals(2, m?.lineIndex)
    }

    @Test fun partialSnapshotStillMatchesCurrentLine() {
        val m = RadioLyricAligner.match("nothing ever feels the", lyrics)
        assertEquals(3, m?.lineIndex)
    }

    @Test fun rejectsSingleWordOverlap() {
        assertNull(RadioLyricAligner.match("the light", listOf("the light", "another song")))
        assertNull(RadioLyricAligner.match("yeah", lyrics))
    }

    @Test fun forwardWindowAvoidsJumpingBackToEarlierChorus() {
        val lines = listOf(
            "We are never coming back again",
            "Some other verse in between",
            "Another different line here",
            "We are never coming back again",
        )
        val m = RadioLyricAligner.match("we are never coming back again", lines, activeHint = 1)
        assertEquals(3, m?.lineIndex)
    }

    @Test fun supportsCjkCharactersAsTokens() {
        val lines = listOf("今天天气很好", "我们一起去海边", "夜晚的星星很亮")
        val m = RadioLyricAligner.match("一起去海边", lines)
        assertEquals(1, m?.lineIndex)
    }
}