package com.myt.cover

import com.myt.cover.playback.ListenLog
import com.myt.cover.playback.ListenLogCodec
import com.myt.cover.playback.ListenLogRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ListenLogTest {
    private val zone = ZoneId.of("UTC")

    private fun at(date: String, hour: Int = 10): Long =
        LocalDate.parse(date).atStartOfDay(zone).plusHours(hour.toLong()).toInstant().toEpochMilli()

    private fun play(
        log: ListenLog,
        show: String,
        ep: String,
        delta: Long,
        pos: Long,
        dur: Long = 600_000L,
        now: Long,
    ) = log.recordPlay(show, "Show $show", ep, "Episode $ep", delta, pos, dur, now, zone)

    @Test
    fun recordPlayAccumulatesDayAndShowTotals() {
        val t = at("2026-12-20")
        var log = ListenLog()
        log = play(log, "a", "e1", 30_000L, 30_000L, now = t)
        log = play(log, "a", "e1", 20_000L, 50_000L, now = t + 500)
        log = play(log, "b", "e2", 10_000L, 10_000L, now = t + 1_000)
        log = play(log, "b", "e2", -5_000L, 10_000L, now = t + 1_500)
        val day = log.days["2026-12-20"]!!
        assertEquals(60_000L, day.totalMs)
        assertEquals(50_000L, day.showMs["a"])
        assertEquals(10_000L, day.showMs["b"])
    }

    @Test
    fun finishedAndReadOnlyCountInTheirMonth() {
        var log = ListenLog()
        log = play(log, "a", "e1", 1_000L, 590_000L, dur = 600_000L, now = at("2026-11-30"))
        log = play(log, "a", "e2", 1_000L, 600_000L, dur = 600_000L, now = at("2026-12-01"))
        log = play(log, "a", "e2", 1_000L, 600_000L, dur = 600_000L, now = at("2026-12-02"))
        log = log.recordRead("e2", at("2026-12-03"))
        log = log.recordRead("e1", at("2026-11-20"))
        val overview = ListenLogRules.overview(log, at("2026-12-20"), mapOf("a" to "Alpha"), zone)
        assertEquals(1, overview.monthFinished)
        assertEquals(1, overview.monthRead)
    }

    @Test
    fun weekBarsUseRealWeekdayLabelsAndTodayLast() {
        var log = ListenLog()
        log = play(log, "a", "e1", 15_000L, 15_000L, now = at("2026-12-18"))
        log = play(log, "a", "e1", 5_000L, 20_000L, now = at("2026-12-20"))
        val bars = ListenLogRules.weekBars(log, at("2026-12-20"), zone)
        assertEquals(7, bars.size)
        assertEquals("2026-12-14", bars.first().date)
        assertEquals(14, bars.first().dayOfMonth)
        assertEquals("2026-12-20", bars.last().date)
        assertEquals(20, bars.last().dayOfMonth)
        assertEquals("日", bars.last().label)
        assertTrue(bars.last().today)
        assertTrue(bars.last().on)
        assertEquals(5_000L, bars.last().totalMs)
        assertEquals("五", bars[4].label) // 2026-12-18 是周五
        assertEquals(15_000L, bars[4].totalMs)
        assertTrue(!bars[5].on && bars[5].totalMs == 0L)
    }

    @Test
    fun streakCountsBackFromTodayOrYesterday() {
        var log = ListenLog()
        log = play(log, "a", "e1", 1_000L, 1_000L, now = at("2026-12-18"))
        log = play(log, "a", "e1", 1_000L, 2_000L, now = at("2026-12-19"))
        assertEquals(2, ListenLogRules.streakDays(log, at("2026-12-20"), zone))
        log = play(log, "a", "e1", 1_000L, 3_000L, now = at("2026-12-20"))
        assertEquals(3, ListenLogRules.streakDays(log, at("2026-12-20"), zone))
        assertEquals(0, ListenLogRules.streakDays(ListenLog(), at("2026-12-20"), zone))
    }

    @Test
    fun overviewRanksTopShowsWithinCurrentMonth() {
        var log = ListenLog()
        log = play(log, "old", "oe", 999_000L, 999_000L, now = at("2026-11-15"))
        log = play(log, "a", "ae", 20_000L, 20_000L, now = at("2026-12-05"))
        log = play(log, "b", "be", 80_000L, 80_000L, now = at("2026-12-06"))
        log = play(log, "c", "ce", 50_000L, 50_000L, now = at("2026-12-07"))
        val overview = ListenLogRules.overview(
            log, at("2026-12-20"), mapOf("a" to "Alpha", "b" to "Beta", "c" to "Gamma"), zone,
        )
        assertEquals(150_000L, overview.monthTotalMs)
        assertEquals(listOf("b", "c", "a"), overview.topShows.map { it.showId })
        assertEquals("Beta", overview.topShows.first().showName)
    }

    @Test
    fun historySortsByRecentTimeAndSkipsShortListens() {
        var log = ListenLog()
        log = play(log, "a", "e1", 2_000L, 2_000L, now = at("2026-12-19"))
        log = play(log, "a", "e2", 8_000L, 8_000L, now = at("2026-12-20"))
        val history = ListenLogRules.history(log)
        assertEquals(listOf("e2"), history.map { it.episodeId })
        assertEquals(listOf("e2", "e1"), log.last.values.sortedByDescending { it.atMs }.map { it.episodeId })
    }

    @Test
    fun codecRoundTripsAndIgnoresCorruptData() {
        var log = ListenLog()
        log = play(log, "a", "e1", 12_345L, 12_345L, dur = 600_000L, now = at("2026-12-20"))
        log = log.recordRead("e1", at("2026-12-20", 11))
        val decoded = ListenLogCodec.decode(ListenLogCodec.encode(log))
        assertEquals(log, decoded)
        assertEquals(ListenLog(), ListenLogCodec.decode("not-json"))
        assertEquals(ListenLog(), ListenLogCodec.decode(null))
        val broken = ListenLogCodec.decode("""{"days":{"2026-12-20":{"total":0}},"last":{"x":{"at":0}}}""")
        assertEquals(0, broken.days.size)
        assertEquals(0, broken.last.size)
    }
}