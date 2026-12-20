package com.myt.cover

import com.myt.cover.data.TranscriptParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TranscriptParserTest {

    private fun bundledJson(): String {
        val file = listOf(
            File("src/main/assets/transcripts/smartless_bill_hader.json"),
            File("app/src/main/assets/transcripts/smartless_bill_hader.json"),
        ).firstOrNull { it.exists() }
        requireNotNull(file) { "bundled transcript asset not found from ${File(".").absolutePath}" }
        return file.readText(Charsets.UTF_8)
    }

    @Test
    fun parsesBundledRealTranscript() {
        val lines = TranscriptParser.parseLines(bundledJson())
        assertEquals(1492, lines.size)
        val first = lines.first()
        assertTrue(first.en.startsWith("Are you prepared"))
        assertTrue(first.zh.startsWith("你准备好大开眼界"))
        assertTrue(first.startSec > 0.0)
        assertTrue(first.endSec > first.startSec)
        assertTrue(first.words.isNotEmpty())
        assertEquals(first.en.split(Regex("\\s+")).size, first.words.size)
        // 索引连续、时间单调不减
        lines.forEachIndexed { i, line -> assertEquals(i, line.index) }
        assertTrue(lines.zipWithNext().all { (a, b) -> b.startSec >= a.startSec })
    }

    @Test
    fun parsesSimpleArrayFormat() {
        val raw = """[{"t":1.5,"d":2.0,"en":"Hello world.","zh":"你好世界。"},{"startTime":3.5,"text":"Second line."}]"""
        val lines = TranscriptParser.parseLines(raw)
        assertEquals(2, lines.size)
        assertEquals("Hello world.", lines[0].en)
        assertEquals("你好世界。", lines[0].zh)
        assertEquals(2, lines[0].words.size)
        assertEquals(1.5, lines[0].words[0].startSec, 1e-6)
        assertEquals(1.0, lines[0].words[0].endSec - lines[0].words[0].startSec, 1e-6)
        assertEquals(3.5, lines[0].words[1].endSec, 1e-6)
        assertEquals("Second line.", lines[1].en)
        assertEquals(3.5, lines[1].startSec, 1e-6)
    }

    @Test
    fun parsesLinesArrayAndRejectsUnknownShape() {
        val fromLines = TranscriptParser.parseLines("""{"lines":[{"t":0,"d":1,"en":"one","zh":"一"}]}""")
        assertEquals(1, fromLines.size)
        assertTrue(TranscriptParser.parseLines("""{"segments":[]}""").isEmpty())
    }

    @Test
    fun sampleTranscriptIsUsableAndBilingual() {
        val lines = TranscriptParser.sampleLines()
        assertEquals(13, lines.size)
        assertTrue(lines.all { it.en.isNotBlank() && it.zh.isNotBlank() && it.words.isNotEmpty() })
        assertTrue(lines.zipWithNext().all { (a, b) -> b.startSec >= a.endSec })
        assertNotEquals(TranscriptParser.SAMPLE.note, "")
        assertFalse(TranscriptParser.SAMPLE.note.contains("真实"))
    }
}
