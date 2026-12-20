package com.myt.cover

import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.TranscriptExport
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptExportTest {
    private val lines = listOf(
        TranscriptLine(index = 0, startSec = 1.04, endSec = 14.38, en = "Hello there.", zh = "你好。", words = emptyList()),
        TranscriptLine(index = 1, startSec = 14.58, endSec = 17.92, en = "Welcome back.", zh = "欢迎回来。", words = emptyList()),
        TranscriptLine(index = 2, startSec = 3661.5, endSec = 3661.5, en = "Last line.", zh = "", words = emptyList()),
    )

    @Test fun plainJoinsLinesAndOptionalChinese() {
        assertEquals(
            "Hello there.\n你好。\n\nWelcome back.\n欢迎回来。\n\nLast line.",
            TranscriptExport.plain(lines, bilingual = true),
        )
        assertEquals(
            "Hello there.\n\nWelcome back.\n\nLast line.",
            TranscriptExport.plain(lines, bilingual = false),
        )
    }

    @Test fun srtUsesStandardCueNumberingAndMilliseconds() {
        val srt = TranscriptExport.srt(lines.take(2), bilingual = true)
        val expected = "1\n00:00:01,040 --> 00:00:14,380\nHello there.\n你好。\n\n" +
            "2\n00:00:14,580 --> 00:00:17,920\nWelcome back.\n欢迎回来。\n"
        assertEquals(expected, srt)
        assertFalse(TranscriptExport.srt(lines, bilingual = false).contains("你好"))
        assertTrue(TranscriptExport.srt(lines, bilingual = false).contains("01:01:01,500 --> 01:01:01,501\nLast line."))
    }

    @Test fun jsonRoundTripsLinesAndOmitChineseWhenMonolingual() {
        val bilingual = JSONObject(TranscriptExport.json(lines.take(2), bilingual = true))
        assertEquals(1, bilingual.getInt("version"))
        assertTrue(bilingual.getBoolean("bilingual"))
        val arr = bilingual.getJSONArray("lines")
        assertEquals(2, arr.length())
        val first = arr.getJSONObject(0)
        assertEquals(0, first.getInt("index"))
        assertEquals(1.04, first.getDouble("start"), 0.0001)
        assertEquals(14.38, first.getDouble("end"), 0.0001)
        assertEquals("Hello there.", first.getString("text"))
        assertEquals("你好。", first.getString("translation"))

        val mono = JSONObject(TranscriptExport.json(lines.take(2), bilingual = false))
        assertFalse(mono.getBoolean("bilingual"))
        assertFalse(mono.getJSONArray("lines").getJSONObject(0).has("translation"))
    }
}