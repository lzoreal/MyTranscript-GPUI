package com.myt.cover

import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.WordTime
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.Excerpts
import com.myt.cover.reader.Intensive
import com.myt.cover.reader.NoteItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExcerptsIntensiveTest {

    private fun line(index: Int, start: Double, end: Double, en: String, zh: String = "", words: List<WordTime> = emptyList()) =
        TranscriptLine(index, start, end, en, zh, words)

    private val lines = listOf(
        line(0, 0.0, 4.0, "First sentence."),
        line(1, 5.0, 9.0, "Second sentence."),
        line(2, 10.0, 14.0, "Third sentence."),
    )

    private fun excerpt(id: String = "dst-1-0001", ep: String = "ep1", text: String = "hello") = Excerpt(
        id = id,
        episodeId = ep,
        title = "Title",
        showName = "Show",
        start = 5.0,
        end = 9.0,
        text = text,
        at = 1_700_000_000_000L,
        clip = "",
    )

    @Test
    fun cueIndexAtHonoursHintAndFallsBackWhenOutOfRange() {
        assertEquals(0, Excerpts.cueIndexAt(lines, -0.04))
        assertNull(Excerpts.cueIndexAt(lines, -1.0))
        assertEquals(0, Excerpts.cueIndexAt(lines, 4.94))
        assertEquals(1, Excerpts.cueIndexAt(lines, 6.0))
        assertEquals(2, Excerpts.cueIndexAt(lines, 99.0))
        assertEquals(1, Excerpts.cueIndexAt(lines, 0.0, hint = 1))
        assertEquals(1, Excerpts.cueIndexAt(lines, 6.0, hint = 9))
        assertEquals(2, Excerpts.cueIndexAt(lines, 12.0, hint = 9))
    }

    @Test
    fun windowJoinsNeighboursAndCollapsesWhitespace() {
        val w = Excerpts.window(lines, 1)!!
        assertEquals("First sentence. Second sentence. Third sentence.", w.text)
        assertEquals(0.0, w.start, 0.001)
        assertEquals(14.0, w.end, 0.001)

        val first = Excerpts.window(lines, 0)!!
        assertEquals("First sentence. Second sentence.", first.text)
        assertEquals(0.0, first.start, 0.001)
        assertEquals(9.0, first.end, 0.001)
        assertNull(Excerpts.window(lines, 3))

        val messy = listOf(line(0, 0.0, 1.0, "  a   b\n c  "))
        assertEquals("a b c", Excerpts.window(messy, 0)!!.text)
    }

    @Test
    fun cueEndPrefersWordTailThenNextStartThenFourSeconds() {
        val withWords = listOf(
            line(0, 0.0, 4.0, "Hello world", words = listOf(WordTime("Hello", 0.0, 0.5), WordTime("world", 0.5, 1.25))),
            line(1, 5.0, 9.0, "Next"),
        )
        assertEquals(1.25, Excerpts.cueEnd(withWords, 0), 0.001)
        assertEquals(9.0, Excerpts.cueEnd(withWords, 1), 0.001)
        assertEquals(14.0, Excerpts.cueEnd(lines, 2), 0.001)
        // 词尾不晚于句首时退到下一句起点
        val noAdvance = listOf(
            line(0, 2.0, 4.0, "Hi", words = listOf(WordTime("Hi", 2.0, 2.0))),
            line(1, 5.0, 9.0, "Next"),
        )
        assertEquals(5.0, Excerpts.cueEnd(noAdvance, 0), 0.001)
    }

    @Test
    fun appendPutsNewestFirstAndCapsAtMax() {
        val items = (1..3).map { excerpt(id = "old$it") }
        val next = Excerpts.append(items, excerpt(id = "new"), max = 3)
        assertEquals(listOf("new", "old1", "old2"), next.map { it.id })

        val full = (1..Excerpts.EXCERPT_MAX).map { excerpt(id = "e$it") }
        val capped = Excerpts.append(full, excerpt(id = "fresh"))
        assertEquals(Excerpts.EXCERPT_MAX, capped.size)
        assertEquals("fresh", capped.first().id)
        assertFalse(capped.any { it.id == "e${Excerpts.EXCERPT_MAX}" })
    }

    @Test
    fun newIdHasExpectedShape() {
        val id = Excerpts.newId(1_700_000_000_000L, 0xABCDL)
        assertTrue(id.matches(Regex("^dst-[0-9a-z]+-[0-9a-f]{4}$")))
        assertTrue(id.endsWith("-abcd"))
    }

    @Test
    fun excerptEncodeDecodeRoundTripAndExportShape() {
        val items = listOf(excerpt(), excerpt(id = "dst-2-00ff", ep = "ep2", text = "second"))
        val decoded = Excerpts.decode(Excerpts.encode(items))
        assertEquals(items, decoded)

        val export = JSONObject(Excerpts.exportJson(items, 123456L))
        assertEquals(1, export.getInt("version"))
        assertEquals(123456L, export.getLong("exportedAt"))
        assertEquals(2, export.getJSONArray("cards").length())
        assertEquals("hello", export.getJSONArray("cards").getJSONObject(0).getString("text"))

        assertTrue(Excerpts.decode("not json").isEmpty())
        val partial = Excerpts.decode("""[{"id":"a","episodeId":"ep","text":"ok"},{"id":"b","episodeId":"ep"},{"id":"","episodeId":"ep","text":"x"}]""")
        assertEquals(1, partial.size)
        assertEquals("a", partial[0].id)
    }

    @Test
    fun intensiveStepsAndHintsMatchDesktopCopy() {
        var steps = Intensive.defaultSteps()
        assertEquals(4, steps.size)
        assertEquals(0, Intensive.nextStep(steps))
        assertEquals(Intensive.HINTS[0], Intensive.hint(steps))
        steps = Intensive.markStep(steps, 0)
        assertEquals(1, Intensive.doneCount(steps))
        assertEquals(Intensive.HINTS[1], Intensive.hint(steps))
        steps = Intensive.markStep(steps, 2)
        assertEquals(2, Intensive.doneCount(steps))
        // 下一个未完成仍是第 2 步（下标 1）
        assertEquals(1, Intensive.nextStep(steps))
        steps = Intensive.markStep(Intensive.markStep(steps, 1), 3)
        assertEquals(4, Intensive.doneCount(steps))
        assertNull(Intensive.nextStep(steps))
        assertEquals(Intensive.DONE_HINT, Intensive.hint(steps))
        assertEquals("这集四步都走完了。可以重来，或去下一集。", Intensive.DONE_HINT)
        assertEquals(listOf("盲听", "看稿", "跟读", "复述"), Intensive.NAMES)
        assertEquals(listOf(false, false, false, false), Intensive.normalizeSteps(null))
    }

    @Test
    fun intensiveProgressAndNotesCodecsRoundTrip() {
        val progress = mapOf(
            "ep1" to listOf(true, false, true, false),
            "ep2" to listOf(false, true, false, false),
        )
        assertEquals(progress, Intensive.decodeProgress(Intensive.encodeProgress(progress)))
        assertTrue(Intensive.decodeProgress("bad").isEmpty())
        assertTrue(Intensive.decodeProgress(Intensive.encodeProgress(mapOf("none" to listOf(false, false, false, false)))).isEmpty())

        val notes = listOf(
            NoteItem("ep1", "精听复述", "一句话复述", 100L),
            NoteItem("ep2", "精听复述", "另一句", 200L),
        )
        assertEquals(notes, Intensive.decodeNotes(Intensive.encodeNotes(notes)))
        assertEquals(1, Intensive.decodeNotes("""[{"episodeId":"ep","body":"ok"},{"episodeId":"ep","body":""}]""").size)
        assertTrue(Intensive.decodeNotes("bad").isEmpty())
    }

    @Test
    fun repeatTickLoopsThenClearsAndPauses() {
        val loop = com.myt.cover.playback.PlaybackRules.RepeatLoop(10.0, 14.0, 3)
        // 未到阈值：保持
        val early = com.myt.cover.playback.PlaybackRules.repeatTick(loop, 13.9)
        assertEquals(loop, early.loop)
        assertNull(early.seekToSec)
        assertFalse(early.pause)

        // 到达阈值且还剩多遍：回跳到句首，left-1
        val back = com.myt.cover.playback.PlaybackRules.repeatTick(loop, 13.95)
        assertEquals(2, back.loop?.left)
        assertEquals(10.0, back.seekToSec!!, 0.001)
        assertFalse(back.pause)

        // 最后一遍：清空并暂停
        val last = com.myt.cover.playback.PlaybackRules.repeatTick(loop.copy(left = 1), 13.95)
        assertNull(last.loop)
        assertNull(last.seekToSec)
        assertTrue(last.pause)

        val none = com.myt.cover.playback.PlaybackRules.repeatTick(null, 13.95)
        assertNull(none.loop)
        assertFalse(none.pause)
        assertNotNull(Intensive.hint(Intensive.defaultSteps()))
    }
}
