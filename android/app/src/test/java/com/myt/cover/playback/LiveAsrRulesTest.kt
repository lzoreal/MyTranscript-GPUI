package com.myt.cover.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveAsrRulesTest {
    @Test fun targetFollowsPlayheadWhenLeadIsZeroAndRunsAheadOtherwise() {
        assertEquals(100.0, LiveAsrRules.targetSec(100.0, 0, 0.0), 0.0001)
        assertEquals(160.0, LiveAsrRules.targetSec(100.0, 60, 0.0), 0.0001)
        // 不超过总时长
        assertEquals(590.0, LiveAsrRules.targetSec(560.0, 60, 590.0), 0.0001)
        // 未知时长不封顶
        assertEquals(660.0, LiveAsrRules.targetSec(600.0, 60, 0.0), 0.0001)
    }

    @Test fun batchWaitsUntilTargetWithTolerance() {
        assertFalse(LiveAsrRules.shouldProcessBatch(160.36, 160.0))
        assertTrue(LiveAsrRules.shouldProcessBatch(160.35, 160.0))
        assertTrue(LiveAsrRules.shouldProcessBatch(120.0, 160.0))
        assertFalse(LiveAsrRules.shouldProcessBatch(175.0, 160.0))
    }

    @Test fun staleBatchOnlyDroppedWhenRunningAhead() {
        // lead > 0 且批末尾落在播放头前 12 秒以上 → 丢弃
        assertTrue(LiveAsrRules.isStaleBatch(47.9, 60.0, 30))
        assertFalse(LiveAsrRules.isStaleBatch(48.1, 60.0, 30))
        // 跟随播放（lead=0）不丢批：本来就是追着播放头识别
        assertFalse(LiveAsrRules.isStaleBatch(10.0, 60.0, 0))
    }

    @Test fun rmsSeparatesSilenceFromSpeechLevel() {
        assertEquals(0.0, LiveAsrRules.rms(ShortArray(1000)), 0.0001)
        val quiet = ShortArray(1000) { 100 }
        assertEquals(100.0, LiveAsrRules.rms(quiet), 0.001)
        assertTrue(LiveAsrRules.rms(quiet) < LiveAsrRules.SILENCE_RMS)
        val loud = ShortArray(1000) { if (it % 2 == 0) 3000 else -3000 }
        assertEquals(3000.0, LiveAsrRules.rms(loud), 0.001)
        assertTrue(LiveAsrRules.rms(loud) >= LiveAsrRules.SILENCE_RMS)
    }

    @Test fun progressPctIsFullWhenFollowingAndClampsForLead() {
        assertEquals(1f, LiveAsrRules.progressPct(0.0, 0), 0.0001f)
        assertEquals(0f, LiveAsrRules.progressPct(0.0, 60), 0.0001f)
        assertEquals(0.5f, LiveAsrRules.progressPct(30.0, 60), 0.0001f)
        assertEquals(1f, LiveAsrRules.progressPct(120.0, 60), 0.0001f)
        // 负的领先（进度回落时短暂出现）按 0 处理
        assertEquals(0f, LiveAsrRules.progressPct(-4.0, 60), 0.0001f)
    }

    @Test fun pushLineTrimsSkipsDuplicatesAndGrowsPrefixInPlace() {
        val lines = mutableListOf<LiveLine>()
        assertFalse(LiveAsrRules.pushLine(lines, 1.0, "   "))
        assertTrue(LiveAsrRules.pushLine(lines, 5.0, "  hello world  "))
        assertEquals(listOf(LiveLine(5.0, "hello world")), lines)

        // 完全相同 → 跳过
        assertFalse(LiveAsrRules.pushLine(lines, 9.0, "hello world"))
        assertEquals(1, lines.size)

        // 新文本以上一行为前缀 → 就地覆盖为更长文本，时间戳保留
        assertTrue(LiveAsrRules.pushLine(lines, 12.0, "hello world today"))
        assertEquals(1, lines.size)
        assertEquals(LiveLine(5.0, "hello world today"), lines[0])

        // 不是前缀 → 追加新行
        assertTrue(LiveAsrRules.pushLine(lines, 18.0, "next sentence"))
        assertEquals(2, lines.size)
        assertEquals(LiveLine(18.0, "next sentence"), lines[1])
        assertEquals(5.0, lines[0].atSec, 0.0001)
    }

    @Test fun revisedUtteranceFromNextBatchReplacesLastLineInPlace() {
        val lines = mutableListOf<LiveLine>()
        val partial = "juliana did say a really great thing for so i love and the father says i got you were an assortment of"
        val revised = "juliana did say a really great thing for so i love on the father says i got you were an assortment of soft drinks and american pretzels american pretzels the heck"
        LiveAsrRules.pushLine(lines, 32 * 60 + 32.0, partial)
        // 下一批的最终文本改写了 and→on 并补全了后半句，不是严格前缀，但仍是同一句 → 就地覆盖，沿用原时间戳
        assertTrue(LiveAsrRules.pushLine(lines, 32 * 60 + 37.0, revised))
        assertEquals(1, lines.size)
        assertEquals(LiveLine(32 * 60 + 32.0, revised), lines.single())
        // 后续全新句子不误合并
        assertTrue(LiveAsrRules.pushLine(lines, 32 * 60 + 42.0, "and then but he says hockey players don't kiss"))
        assertEquals(2, lines.size)
    }

    @Test fun shortRepliesAndUnrelatedSentencesAreNeverFused() {
        assertFalse(LiveAsrRules.isRevisedUtterance("okay", "okay then"))
        assertFalse(LiveAsrRules.isRevisedUtterance("hello world today", "next sentence here"))
        assertFalse(LiveAsrRules.isRevisedUtterance("a b c", "x y z"))
        assertTrue(LiveAsrRules.isRevisedUtterance("a b c d", "a b c d e"))
        // 短句完全相同但仍走原来的 startsWith 规则
        val lines = mutableListOf<LiveLine>()
        LiveAsrRules.pushLine(lines, 1.0, "okay")
        assertFalse(LiveAsrRules.pushLine(lines, 2.0, "okay"))
        assertTrue(LiveAsrRules.pushLine(lines, 3.0, "okay then"))
        assertEquals(1, lines.size)
        assertEquals("okay then", lines.single().text)
    }

    @Test fun pushLineKeepsAtMost240LinesDroppingOldest() {
        val lines = mutableListOf<LiveLine>()
        for (i in 0 until 250) {
            assertTrue(LiveAsrRules.pushLine(lines, i.toDouble(), "line $i"))
        }
        assertEquals(LiveAsrRules.MAX_LINES, lines.size)
        assertEquals("line 10", lines.first().text)
        assertEquals("line 249", lines.last().text)
        assertEquals(10.0, lines.first().atSec, 0.0001)
    }

    @Test fun negativeStartTimeIsClampedToZero() {
        val lines = mutableListOf<LiveLine>()
        LiveAsrRules.pushLine(lines, -3.5, "hello")
        assertEquals(0.0, lines.single().atSec, 0.0001)
    }

    @Test fun formatClockAndCopyMatchDesktop() {
        assertEquals("0:00", LiveAsrRules.formatClock(0.0))
        assertEquals("0:05", LiveAsrRules.formatClock(5.9))
        assertEquals("1:05", LiveAsrRules.formatClock(65.2))
        assertEquals("12:00", LiveAsrRules.formatClock(720.0))
        assertEquals("0:00", LiveAsrRules.formatClock(-2.0))

        val copied = LiveAsrRules.formatCopy(
            listOf(LiveLine(5.0, "hello world"), LiveLine(65.0, "next sentence"))
        )
        assertEquals("[0:05] hello world\n[1:05] next sentence", copied)
    }

    @Test fun leadLabelAndClampMatchDesktopCopy() {
        assertEquals("跟随播放", LiveAsrRules.leadLabel(0))
        assertEquals("提前 60 秒预识别", LiveAsrRules.leadLabel(60))
        assertEquals(0, LiveAsrRules.clampLead(-5))
        assertEquals(600, LiveAsrRules.clampLead(9999))
        assertEquals(120, LiveAsrRules.clampLead(120))
    }
}