package com.myt.cover

import com.myt.cover.model.WordTime
import com.myt.cover.reader.WordHighlight
import com.myt.cover.reader.WordPlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordHighlightTest {

    private val words = listOf(
        WordTime("Hello", 0.0, 0.4),
        WordTime("brave", 0.4, 0.8),
        WordTime("world", 0.9, 1.4),
    )

    @Test
    fun spansIncludeSpacesBetweenWords() {
        val layout = WordHighlight.layout(words, 0.5)
        assertEquals(3, layout.spans.size)
        assertEquals(0, layout.spans[0].start)
        assertEquals(5, layout.spans[0].end)
        assertEquals(6, layout.spans[1].start)
        assertEquals(11, layout.spans[1].end)
        assertEquals(12, layout.spans[2].start)
        assertEquals(17, layout.spans[2].end)
    }

    @Test
    fun beforeFirstWordNothingIsActive() {
        val layout = WordHighlight.layout(words, -0.1)
        assertTrue(layout.spans.all { it.state == WordPlaybackState.PENDING })
        assertNull(layout.activeSpan)
    }

    @Test
    fun activeWordSplitsPastAndPending() {
        val layout = WordHighlight.layout(words, 0.2)
        assertEquals(WordPlaybackState.ACTIVE, layout.spans[0].state)
        assertEquals(WordPlaybackState.PENDING, layout.spans[1].state)
        assertEquals(WordPlaybackState.PENDING, layout.spans[2].state)
        assertEquals(0, layout.activeSpan?.start)
        assertEquals(5, layout.activeSpan?.end)
    }

    @Test
    fun nextStartedWordTakesOverImmediately() {
        val layout = WordHighlight.layout(words, 0.5)
        assertEquals(WordPlaybackState.PAST, layout.spans[0].state)
        assertEquals(WordPlaybackState.ACTIVE, layout.spans[1].state)
        assertEquals(WordPlaybackState.PENDING, layout.spans[2].state)
        assertEquals(6, layout.activeSpan?.start)
        assertEquals(11, layout.activeSpan?.end)
    }

    @Test
    fun highlightStaysOnPreviousWordThroughSilentGap() {
        // 第二词 0.8s 结束，第三词 0.9s 才开始：0.85s 仍停在第二词，避免胶囊闪灭。
        val layout = WordHighlight.layout(words, 0.85)
        assertEquals(WordPlaybackState.PAST, layout.spans[0].state)
        assertEquals(WordPlaybackState.ACTIVE, layout.spans[1].state)
        assertEquals(WordPlaybackState.PENDING, layout.spans[2].state)
        assertEquals(6, layout.activeSpan?.start)
        assertEquals(11, layout.activeSpan?.end)
    }

    @Test
    fun afterLastWordStartLastWordStaysActive() {
        val layout = WordHighlight.layout(words, 5.0)
        assertEquals(WordPlaybackState.PAST, layout.spans[0].state)
        assertEquals(WordPlaybackState.PAST, layout.spans[1].state)
        assertEquals(WordPlaybackState.ACTIVE, layout.spans[2].state)
        assertEquals(12, layout.activeSpan?.start)
        assertEquals(17, layout.activeSpan?.end)
    }

    @Test
    fun emptyWordsProducesNoSpans() {
        val layout = WordHighlight.layout(emptyList(), 1.0)
        assertTrue(layout.spans.isEmpty())
        assertNull(layout.activeSpan)
    }
}