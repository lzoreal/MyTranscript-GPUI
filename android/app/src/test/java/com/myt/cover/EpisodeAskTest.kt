package com.myt.cover

import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.AskCue
import com.myt.cover.reader.EpisodeAsk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeAskTest {

    private fun line(index: Int, start: Double, end: Double, en: String, zh: String = "") = TranscriptLine(
        index = index,
        startSec = start,
        endSec = end,
        en = en,
        zh = zh,
        words = emptyList(),
    )

    @Test
    fun queryTermsSplitsEnglishAndDedupesChineseExpansions() {
        val en = EpisodeAsk.queryTerms("  Hello, WORLD! ")
        assertEquals("hello, world!", en.first)
        assertEquals(listOf("hello", "world"), en.second)

        val zh = EpisodeAsk.queryTerms("动作电影")
        assertEquals("动作电影", zh.first)
        assertEquals("动作电影", zh.second.first())
        assertTrue(zh.second.contains("动作"))
        assertTrue(zh.second.contains("电影"))
        assertEquals(zh.second.size, zh.second.toSet().size)

        val mixed = EpisodeAsk.queryTerms("这集里提到的工具")
        assertTrue(mixed.second.contains("工具"))
        assertFalse(mixed.second.contains("这集"))
        assertFalse(mixed.second.contains("提到"))
        assertTrue(EpisodeAsk.hasCjk("工具"))
        assertFalse(EpisodeAsk.hasCjk("tool"))
    }

    @Test
    fun searchScoresPhraseTermsAndOrdersByScoreThenTime() {
        val cues = listOf(
            AskCue(30.0, 35.0, "Kotlin is great"),
            AskCue(10.0, 15.0, "We talk about Kotlin and Rust"),
            AskCue(50.0, 55.0, "Unrelated", "这里提到 Kotlin 编译器"),
        )
        val hits = EpisodeAsk.search(cues, "Kotlin")
        assertEquals(3, hits.size)
        // 三句同为整句命中 +100、词全命中 +12、覆盖 6、全命中加分 12 = 130，按时间升序
        assertTrue(hits.all { it.score == 130 })
        assertEquals(listOf(10.0, 30.0, 50.0), hits.map { it.start })

        val none = EpisodeAsk.search(cues, "Python")
        assertTrue(none.isEmpty())

        val partial = EpisodeAsk.search(cues, "Kotlin Rust")
        assertTrue(partial.isNotEmpty())
        // cue[1] 同时含两个词，分数高于只含 Kotlin 的 cue[0]
        assertEquals(10.0, partial.first().start, 0.001)
        assertTrue(partial.first().score > partial[1].score)
    }

    @Test
    fun pickContextAppendsNextCueAndCollapsesWhitespace() {
        val cues = listOf(
            AskCue(0.0, 4.0, "First line"),
            AskCue(5.0, 9.0, "Second   line"),
            AskCue(10.0, 14.0, "Third\nline"),
            AskCue(15.0, 19.0, "Fourth"),
        )
        val picked = EpisodeAsk.pickContext(cues, "second")
        assertEquals(1, picked.size)
        assertEquals("Second line Third line", picked[0].text)
        assertEquals(5.0, picked[0].start, 0.001)
        assertEquals(2, EpisodeAsk.pickContext(cues, "line", limit = 2).size)
    }

    @Test
    fun buildPromptMatchesSystemFormat() {
        val cues = listOf(
            AskCue(5.0, 9.0, "Alpha"),
            AskCue(65.0, 70.0, "Beta"),
        )
        val hits = EpisodeAsk.search(cues, "alpha")
        val prompt = EpisodeAsk.buildPrompt("what is alpha?", hits)
        assertTrue(prompt.startsWith("<片段>\n"))
        assertTrue(prompt.contains("[0:05] Alpha"))
        assertTrue(prompt.endsWith("</片段>\n\n问题：what is alpha?"))
        assertTrue(EpisodeAsk.ASK_SYSTEM.contains("<片段>"))
        assertEquals(6, EpisodeAsk.HIT_ROWS)
        assertEquals(8, EpisodeAsk.ASK_TOP)
    }

    @Test
    fun clockLabelAndParseClockRoundTrip() {
        assertEquals("0:00", EpisodeAsk.clockLabel(0.0))
        assertEquals("1:05", EpisodeAsk.clockLabel(65.9))
        assertEquals("1:00:05", EpisodeAsk.clockLabel(3605.0))
        assertEquals("0:00", EpisodeAsk.clockLabel(-5.0))
        assertEquals(65.0, EpisodeAsk.parseClock("1:05")!!, 0.001)
        assertEquals(3605.0, EpisodeAsk.parseClock("1:00:05")!!, 0.001)
        assertNull(EpisodeAsk.parseClock("bad"))
        assertNull(EpisodeAsk.parseClock("1:2:3:4"))
    }

    @Test
    fun splitCitationsSeparatesTextAndTimestamps() {
        val parts = EpisodeAsk.splitCitations("See [0:05] and [1:00:05].")
        assertEquals(
            listOf(
                "See " to null,
                "0:05" to 5.0,
                " and " to null,
                "1:00:05" to 3605.0,
                "." to null,
            ),
            parts,
        )
        val plain = EpisodeAsk.splitCitations("没有引用 [abc] 和 [1:x]")
        assertEquals(listOf("没有引用 [abc] 和 [1:x]" to null), plain)
    }

    @Test
    fun highlightRangesFindsAllCaseInsensitiveOccurrences() {
        assertEquals(
            listOf(0..5, 11..16),
            EpisodeAsk.highlightRanges("Kotlin and kotlin", "kotlin"),
        )
        assertEquals(listOf(0..1, 2..3), EpisodeAsk.highlightRanges("aaaa", "aa"))
        assertTrue(EpisodeAsk.highlightRanges("text", "  ").isEmpty())
        assertTrue(EpisodeAsk.highlightRanges("", "kotlin").isEmpty())
    }

    @Test
    fun searchLinesUsesTranscriptTimingsAndZh() {
        val lines = listOf(
            line(0, 0.0, 4.0, "Welcome back"),
            line(1, 5.0, 9.0, "We use Kotlin daily", "我们每天用 Kotlin"),
        )
        val hits = EpisodeAsk.searchLines(lines, "kotlin")
        assertEquals(1, hits.size)
        assertEquals(5.0, hits[0].start, 0.001)
        assertEquals("我们每天用 Kotlin", hits[0].zh)
        assertEquals(1, EpisodeAsk.searchLines(lines, "每天用").size)
    }
}
