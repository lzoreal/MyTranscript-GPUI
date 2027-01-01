package com.myt.cover.feature.playback

import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptLine
import com.myt.cover.playback.PlaybackUiState
import com.myt.cover.reader.AdEdit
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.SkipLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun makeEp() = Episode(
    id = "ep1",
    showId = "show1",
    title = "第一集",
    dateLabel = "12-21",
    durationSec = 120,
    audioUrl = "https://example.com/ep1.mp3",
    )

class AdSkipControllerTest {
    private class FakePrefs : AdSkipPrefs {
        override var skipAds: Boolean = false
        override var skipLevel: String = SkipLevel.Ads.key
        override var adEditsJson: String = ""
    }

    private class Harness(
        prefs: FakePrefs = FakePrefs(),
    ) {
        val prefs = prefs
        val toasts = mutableListOf<String>()
        val jumps = mutableListOf<Pair<Episode, Long>>()
        val autoSkips = mutableListOf<Pair<String, Long>>()
        var lines: List<TranscriptLine> = emptyList()
        var aiRanges: List<AdRange> = emptyList()
        var elapsed = 3.0
        var now = 1_700_000_000_000L
        var clock = 1000L
        var playback = PlaybackUiState()
        var ep: Episode? = makeEp()
        val controller = AdSkipController(
            prefs = prefs,
            episodeById = { id -> ep?.takeIf { it.id == id } },
            currentEpisode = { ep },
            transcriptLines = { lines },
            elapsedSec = { elapsed },
            aiAdRanges = { aiRanges },
            playbackState = { playback },
            onJump = { e, ms -> jumps += e to ms },
            onAutoSkip = { id, ms -> autoSkips += id to ms },
            toast = { toasts += it },
            onChange = {},
            clock = { clock },
        )
    }

    private fun adLine() = TranscriptLine(0, 0.0, 10.0, "This episode is sponsored by Acme.", "", emptyList())
    private fun normalLine() = TranscriptLine(0, 0.0, 20.0, "Today we discuss compiler design.", "", emptyList())

    @Test fun applySkipAdsPersistsAndToggles() {
        val h = Harness()
        h.controller.applySkipAds(true)
        assertTrue(h.controller.state.skipAds)
        assertTrue(h.prefs.skipAds)
        assertTrue(h.toasts.last().contains("自动跳过已开启"))
        h.controller.applySkipAds(true)
        assertEquals(1, h.toasts.size)
        h.controller.toggleAutoSkip()
        assertFalse(h.controller.state.skipAds)
        assertFalse(h.prefs.skipAds)
        assertTrue(h.toasts.last().contains("自动跳过已关闭"))
    }

    @Test fun applySkipLevelPersists() {
        val h = Harness()
        h.controller.applySkipLevel(SkipLevel.All)
        assertEquals(SkipLevel.All, h.controller.state.skipLevel)
        assertEquals(SkipLevel.All.key, h.prefs.skipLevel)
        assertTrue(h.toasts.last().contains("跳过级别"))
    }

    @Test fun adRangesMergeAiAndManualEdits() {
        val h = Harness()
        h.lines = listOf(normalLine())
        assertTrue(h.controller.adRangesForLines(h.lines, "ep1").isEmpty())

        val ai = AdRange(2f, 4f, "ai", strong = true, ai = true)
        h.aiRanges = listOf(ai)
        assertEquals(1, h.controller.adRangesForLines(h.lines, "ep1").size)

        val edits = mapOf("ep1" to AdEdit(hidden = listOf(2f to 4f)))
        assertTrue(h.controller.adRangesForLines(h.lines, "ep1", edits).isEmpty())
    }

    @Test fun markBeginAndFinishAddsManualRange() {
        val h = Harness()
        h.lines = listOf(normalLine())
        h.elapsed = 3.0
        h.controller.markBegin()
        assertEquals("ep1" to 3.0f, h.controller.state.mark)
        h.elapsed = 5.0
        h.controller.markFinish()
        assertNull(h.controller.state.mark)
        val ranges = h.controller.adRangesForLines(h.lines, "ep1")
        assertEquals(1, ranges.size)
        assertEquals(3.0f, ranges[0].start)
        assertEquals(5.0f, ranges[0].end)
        assertTrue(AdScan.decodeEdits(h.prefs.adEditsJson).containsKey("ep1"))
        assertTrue(h.toasts.last().contains("已添加广告区间"))
    }

    @Test fun markFinishRejectsTooShortAndEpisodeSwitch() {
        val h = Harness()
        h.elapsed = 3.0
        h.controller.markBegin()
        h.elapsed = 3.5
        h.controller.markFinish()
        assertTrue(h.toasts.last().contains("区间太短"))
        assertNotNull(h.controller.state.mark)

        h.ep = makeEp().copy(id = "ep2")
        h.controller.markFinish()
        assertNull(h.controller.state.mark)
        assertTrue(h.toasts.last().contains("已换集"))
        h.controller.markBegin()
        assertTrue(h.controller.state.mark != null)
        h.controller.markCancel()
        assertNull(h.controller.state.mark)
    }

    @Test fun removeRangeHandlesManualAndHidden() {
        val h = Harness()
        h.lines = listOf(normalLine())
        h.elapsed = 3.0
        h.controller.markBegin()
        h.elapsed = 5.0
        h.controller.markFinish()
        h.controller.removeRange("ep1", 0)
        assertTrue(h.controller.adRangesForLines(h.lines, "ep1").isEmpty())
        assertTrue(h.toasts.last().contains("已删除手动标记"))

        h.lines = listOf(adLine())
        val auto = h.controller.adRangesForLines(h.lines, "ep1")
        assertTrue(auto.isNotEmpty())
        h.controller.removeRange("ep1", 0)
        assertTrue(h.controller.adRangesForLines(h.lines, "ep1").isEmpty())
        assertTrue(h.toasts.last().contains("已忽略"))
    }

    @Test fun skipAndJumpRangeComputeTargets() {
        val h = Harness()
        h.lines = listOf(adLine())
        val range = h.controller.adRangesForLines(h.lines, "ep1").first()
        h.controller.skipRange("ep1", 0)
        assertEquals(((range.end + 0.2f) * 1000f).toLong(), h.jumps.last().second)
        h.controller.jumpRange("ep1", 0)
        assertEquals((((range.start - 1f).coerceAtLeast(0f)) * 1000f).toLong(), h.jumps.last().second)

        h.controller.skipRange("ep1", 99)
        assertEquals(2, h.jumps.size)
        h.ep = makeEp().copy(audioUrl = "", videoUrl = null)
        h.controller.skipRange("ep1", 0)
        assertTrue("toasts=${h.toasts}", h.toasts.any { it.contains("没有可播放") })
    }

    @Test fun tickAutoSkipRespectsThrottleAndActiveRange() {
        val h = Harness()
        h.lines = listOf(adLine())
        val range = h.controller.adRangesForLines(h.lines, "ep1").first()
        h.controller.applySkipAds(true)
        h.playback = PlaybackUiState(currentMediaId = "ep1", isPlaying = true, positionMs = ((range.start + 0.5f) * 1000f).toLong())
        h.controller.tickAutoSkip()
        assertEquals(1, h.autoSkips.size)
        assertEquals("ep1", h.autoSkips.single().first)
        assertEquals(((range.end + 0.2f) * 1000f).toLong(), h.autoSkips.single().second)
        assertTrue(h.toasts.last().contains("已跳过"))

        // 1 秒节流内不再触发
        h.clock += 500L
        h.controller.tickAutoSkip()
        assertEquals(1, h.autoSkips.size)

        // 已跳过的区间不再重复触发
        h.clock += 1500L
        h.controller.tickAutoSkip()
        assertEquals(1, h.autoSkips.size)
    }

    @Test fun tickAutoSkipNoopWhenDisabledOrNotPlaying() {
        val h = Harness()
        h.lines = listOf(adLine())
        h.playback = PlaybackUiState(currentMediaId = "ep1", isPlaying = true, positionMs = 1000L)
        h.controller.tickAutoSkip()
        assertTrue(h.autoSkips.isEmpty())
        h.controller.applySkipAds(true)
        h.playback = h.playback.copy(isPlaying = false)
        h.controller.tickAutoSkip()
        assertTrue(h.autoSkips.isEmpty())
    }

    @Test fun restoreAndImportedSync() {
        val h = Harness()
        val edit = AdEdit(added = listOf(AdRange(1f, 2f, "manual", strong = true)))
        h.controller.restore(mapOf("ep1" to edit))
        assertEquals(edit, h.controller.state.edits["ep1"])

        h.controller.applyImportedSync(
            skipAds = true,
            skipLevel = SkipLevel.AdsPromo.key,
            edits = emptyMap(),
        )
        assertTrue(h.controller.state.skipAds)
        assertEquals(SkipLevel.AdsPromo, h.controller.state.skipLevel)
        assertTrue(h.controller.state.edits.isEmpty())
        assertTrue(h.prefs.skipAds)
        assertEquals(SkipLevel.AdsPromo.key, h.prefs.skipLevel)
        assertTrue(AdScan.decodeEdits(h.prefs.adEditsJson).isEmpty())
    }
}