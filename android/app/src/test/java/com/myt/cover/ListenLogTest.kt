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
        assertEquals(setOf("e1", "e2"), day.episodes)
        assertEquals(50_000L, day.episodeMs["e1"])
        assertEquals(10_000L, day.episodeMs["e2"])
    }

    @Test
    fun dayDetailsSortByRealEpisodeTimeAndLegacyFallsBackByShow() {
        var log = ListenLog()
        log = play(log, "a", "e1", 12_000L, 12_000L, now = at("2026-12-20"))
        log = play(log, "a", "e2", 30_000L, 30_000L, now = at("2026-12-20", 11))
        log = play(log, "b", "e2", 5_000L, 35_000L, now = at("2026-12-20", 12))
        val details = ListenLogRules.dayDetails(log, "2026-12-20")
        assertEquals(listOf("e2", "e1"), details.map { it.episodeId })
        assertEquals(listOf(35_000L, 12_000L), details.map { it.totalMs })
        assertTrue(ListenLogRules.dayDetails(log, "2026-12-19").isEmpty())
        val legacy = ListenLogCodec.decode("""{"days":{"2026-10-05":{"total":90000,"shows":{"a":90000}}}}""")
        val legacyDetails = ListenLogRules.dayDetails(legacy, "2026-10-05")
        assertEquals(listOf("show:a" to 90_000L), legacyDetails.map { it.episodeId to it.totalMs })
    }

    @Test
    fun yearMonthsAggregateRealDaysDistinctEpisodesAndAverage() {
        var log = ListenLog()
        log = play(log, "a", "e1", 30_000L, 30_000L, now = at("2026-11-15"))
        log = play(log, "a", "e1", 30_000L, 60_000L, now = at("2026-11-16"))
        log = play(log, "b", "e3", 10_000L, 10_000L, now = at("2026-11-16", 11))
        log = play(log, "a", "e2", 10_000L, 10_000L, now = at("2026-12-20"))
        val overview = ListenLogRules.overview(log, at("2026-12-20"), mapOf("a" to "Alpha"), zone)
        assertEquals(2026, overview.year)
        assertEquals(12, overview.yearMonths.size)
        val nov = overview.yearMonths[10]
        assertEquals(11, nov.month)
        assertEquals(70_000L, nov.totalMs)
        assertEquals(2, nov.episodes) // e1 跨两天只算一集，另加 e3
        assertEquals(2, nov.activeDays)
        assertEquals(70_000L / 30, nov.averageDailyMs)
        val dec = overview.yearMonths[11]
        assertEquals(10_000L, dec.totalMs)
        assertEquals(1, dec.episodes)
        assertEquals(1, dec.activeDays)
        assertEquals(10_000L / 20, dec.averageDailyMs) // 当前月按已过 20 天均摊
        assertTrue(dec.current)
        assertTrue(!nov.current)
        assertTrue(overview.yearMonths.take(10).all { it.totalMs == 0L && it.episodes == 0 && it.averageDailyMs == 0L })
    }

    @Test
    fun legacyDayWithoutEpisodeIdsFallsBackToShowCount() {
        val legacy = ListenLogCodec.decode("""{"days":{"2026-10-05":{"total":90000,"shows":{"a":90000}}}}""")
        assertEquals(emptySet<String>(), legacy.days["2026-10-05"]!!.episodes)
        assertEquals(mapOf("show:a" to 90_000L), legacy.days["2026-10-05"]!!.episodeMs)
        val overview = ListenLogRules.overview(legacy, at("2026-12-20"), mapOf("a" to "Alpha"), zone)
        val oct = overview.yearMonths[9]
        assertEquals(90_000L, oct.totalMs)
        assertEquals(1, oct.episodes)
        assertEquals(1, oct.activeDays)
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
    fun pruneDropsDaysAndOrphanHistoryOutsideRetentionWindow() {
        val now = at("2026-12-20")
        val dayMs = 24L * 60L * 60L * 1000L
        val oldDate = LocalDate.ofInstant(java.time.Instant.ofEpochMilli(now), zone)
            .minusDays(ListenLog.RETENTION_DAYS + 5).toString()
        val recentDate = LocalDate.ofInstant(java.time.Instant.ofEpochMilli(now), zone)
            .minusDays(10).toString()
        var log = ListenLog()
        log = play(log, "a", "old-ep", 5_000L, 5_000L, now = now - 2 * dayMs)
        log = play(log, "a", "recent-ep", 6_000L, 6_000L, now = now - 10 * dayMs)
        val daysWithOld = log.days + (oldDate to (log.days[recentDate] ?: error("missing recent day")))
        val finishedWithOld = log.finished + ("old-fin" to now - (ListenLog.RETENTION_DAYS + 5) * dayMs)
        val readWithOld = log.read + ("old-read" to now - (ListenLog.RETENTION_DAYS + 5) * dayMs)
        val lastWithOld = log.last + ("old-ep" to log.last.getValue("old-ep").copy(atMs = now - (ListenLog.RETENTION_DAYS + 5) * dayMs))
        val stale = log.copy(days = daysWithOld, last = lastWithOld, finished = finishedWithOld, read = readWithOld)

        val pruned = stale.pruned(now, zone)

        assertTrue(oldDate !in pruned.days)
        assertTrue(recentDate in pruned.days)
        assertTrue("old-ep" !in pruned.last)
        assertTrue("recent-ep" in pruned.last)
        assertTrue("old-fin" !in pruned.finished)
        assertTrue("old-read" !in pruned.read)
        // 已干净的日志再次 prune 返回原对象，不产生额外复制。
        assertTrue(pruned.pruned(now, zone) === pruned)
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