package com.myt.cover

import com.myt.cover.data.AsrTranscriptCodec
import com.myt.cover.data.VoskResultParser
import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.TranscriptResult
import com.myt.cover.model.TranscriptSource
import com.myt.cover.model.WordTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoskResultParserTest {

    @Test
    fun parsesWordTimestampsFromVoskResultJson() {
        val json = """
            {
              "result": [
                {"conf": 0.99, "start": 0.36, "end": 0.66, "word": "hello"},
                {"conf": 0.95, "start": 0.66, "end": 1.02, "word": "world"},
                {"conf": 0.91, "start": 1.10, "end": 1.40, "word": "again"}
              ],
              "text": "hello world again"
            }
        """.trimIndent()
        val seg = VoskResultParser.parseSegment(json, fallbackStartSec = 0.0, fallbackEndSec = 2.0)
        assertNotNull(seg)
        seg!!
        assertEquals("hello world again", seg.text)
        assertEquals(0.36, seg.startSec, 0.0001)
        assertEquals(1.40, seg.endSec, 0.0001)
        assertEquals(listOf("hello", "world", "again"), seg.words.map { it.text })
        assertEquals(1.02, seg.words[1].endSec, 0.0001)
    }

    @Test
    fun fallsBackToTextWithDistributedTimestampsWhenWordsMissing() {
        val seg = VoskResultParser.parseSegment(
            json = """{"text": "one two three four"}""",
            fallbackStartSec = 10.0,
            fallbackEndSec = 14.0,
        )
        assertNotNull(seg)
        seg!!
        assertEquals("one two three four", seg.text)
        assertEquals(10.0, seg.startSec, 0.0001)
        assertEquals(14.0, seg.endSec, 0.0001)
        assertEquals(listOf("one", "two", "three", "four"), seg.words.map { it.text })
        assertEquals(4, seg.words.size)
        assertEquals(10.0, seg.words.first().startSec, 0.0001)
        assertEquals(14.0, seg.words.last().endSec, 0.0001)
        for (i in 1 until seg.words.size) {
            assertTrue(seg.words[i].startSec >= seg.words[i - 1].startSec)
        }
    }

    @Test
    fun returnsNullForEmptyOrInvalidOrTextlessJson() {
        assertNull(VoskResultParser.parseSegment(null))
        assertNull(VoskResultParser.parseSegment(""))
        assertNull(VoskResultParser.parseSegment("not json"))
        assertNull(VoskResultParser.parseSegment("{}"))
        assertNull(VoskResultParser.parseSegment("""{"text": "   "}"""))
        assertNull(VoskResultParser.parseSegment("""{"result": [{"word": "x"}]}"""))
    }

    @Test
    fun skipsWordsWithoutTimestampsWhenOtherTimedWordsExist() {
        val json = """
            {"result": [
              {"word": "untimed"},
              {"word": "timed", "start": 2.0, "end": 2.5}
            ]}
        """.trimIndent()
        val seg = VoskResultParser.parseSegment(json)
        assertNotNull(seg)
        assertEquals("timed", seg!!.text)
        assertEquals(2.0, seg.startSec, 0.0001)
        assertEquals(2.5, seg.endSec, 0.0001)
    }

    @Test
    fun asrTranscriptCodecRoundTripsLinesAndWords() {
        val original = TranscriptResult(
            lines = listOf(
                TranscriptLine(
                    index = 0,
                    startSec = 0.5,
                    endSec = 2.25,
                    en = "hello world",
                    zh = "",
                    words = listOf(
                        WordTime("hello", 0.5, 1.1),
                        WordTime("world", 1.1, 2.25),
                    ),
                ),
                TranscriptLine(
                    index = 1,
                    startSec = 3.0,
                    endSec = 4.5,
                    en = "second line",
                    zh = "",
                    words = listOf(
                        WordTime("second", 3.0, 3.6),
                        WordTime("line", 3.6, 4.5),
                    ),
                ),
            ),
            source = TranscriptSource.ASR,
            note = "离线 ASR · 测试",
        )
        val raw = AsrTranscriptCodec.encode(original)
        val decoded = AsrTranscriptCodec.decode(raw)
        assertNotNull(decoded)
        decoded!!
        assertEquals(TranscriptSource.ASR, decoded.source)
        assertEquals("离线 ASR · 测试", decoded.note)
        assertEquals(2, decoded.lines.size)
        assertEquals(listOf(0, 1), decoded.lines.map { it.index })
        assertEquals("hello world", decoded.lines[0].en)
        assertEquals(0.5, decoded.lines[0].startSec, 0.0001)
        assertEquals(2.25, decoded.lines[0].endSec, 0.0001)
        assertEquals(listOf("hello", "world"), decoded.lines[0].words.map { it.text })
        assertEquals(3.6, decoded.lines[1].words[0].endSec, 0.0001)
    }

    @Test
    fun asrTranscriptCodecRejectsInvalidOrEmptyPayloads() {
        assertNull(AsrTranscriptCodec.decode(""))
        assertNull(AsrTranscriptCodec.decode("not json"))
        assertNull(AsrTranscriptCodec.decode("""{"lines": []}"""))
        assertNull(AsrTranscriptCodec.decode("""{"lines": [{"en": "  "}]}"""))
    }
}
