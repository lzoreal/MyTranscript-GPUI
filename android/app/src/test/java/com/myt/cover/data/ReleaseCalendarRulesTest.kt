package com.myt.cover.data

import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReleaseCalendarRulesTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    /** 发布时刻（带具体钟点，默认 08:00）。 */
    private fun at(y: Int, m: Int, d: Int, h: Int = 8, min: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    /** 日历日期的本地零点。 */
    private fun day(y: Int, m: Int, d: Int): Long =
        LocalDateTime.of(y, m, d, 0, 0).atZone(zone).toInstant().toEpochMilli()

    private fun ep(id: String, showId: String = "s", pub: Long? = null) = Episode(
        id = id, showId = showId, title = "Ep $id", dateLabel = "", durationSec = 60,
        audioUrl = null, isSample = true, pubDateMs = pub,
    )

    private fun show(id: String) = Show(
        id = id, slug = id, name = "Show $id", host = "", freq = "", cat = "", c1 = 0L, c2 = 0L,
        mono = "S", unread = 0,
    )

    @Test
    fun predict_uses_average_of_recent_intervals() {
        val eps = listOf(
            ep("1", pub = at(2026, 11, 1)),
            ep("2", pub = at(2026, 11, 8)),
            ep("3", pub = at(2026, 11, 15)),
            ep("4", pub = at(2026, 11, 22)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 11, 25), zone = zone)!!
        assertEquals("s", p.showId)
        assertEquals(7, p.intervalDays)
        assertEquals(7 * ReleaseCalendarRules.DAY_MS, p.avgIntervalMs)
        assertEquals(3, p.gapCount)
        assertEquals(day(2026, 11, 22), p.lastDayMs)
        assertEquals(day(2026, 11, 29), p.rawDueDayMs)
        assertEquals(day(2026, 11, 29), p.dueDayMs)
        assertEquals(0, p.overdueDays)
    }

    @Test
    fun predict_ignores_same_day_reposts_and_long_hiatus() {
        // 01-01 → 07-20 是 200 天停更空档；07-20 当天两集只算一个发布日
        val eps = listOf(
            ep("1", pub = at(2026, 1, 1)),
            ep("2", pub = at(2026, 7, 20, 8)),
            ep("3", pub = at(2026, 7, 20, 22)),
            ep("4", pub = at(2026, 7, 27, 8)),
            ep("5", pub = at(2026, 8, 3, 8)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 8, 4), zone = zone)!!
        assertEquals(2, p.gapCount)
        assertEquals(7, p.intervalDays)
        assertEquals(day(2026, 8, 10), p.rawDueDayMs)
        assertEquals(day(2026, 8, 10), p.dueDayMs)
        assertEquals(0, p.overdueDays)
    }

    @Test
    fun predict_overdue_rolls_to_today_and_counts_days() {
        val eps = listOf(
            ep("1", pub = at(2026, 11, 17)),
            ep("2", pub = at(2026, 11, 24)),
            ep("3", pub = at(2026, 12, 1)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 12, 20, 15), zone = zone)!!
        assertEquals(day(2026, 12, 8), p.rawDueDayMs)
        assertEquals(day(2026, 12, 20), p.dueDayMs)
        assertEquals(12, p.overdueDays)
        assertEquals(7, p.intervalDays)
    }

    @Test
    fun predict_due_today_is_not_overdue() {
        val weekly = listOf(
            ep("1", pub = at(2026, 11, 17)),
            ep("2", pub = at(2026, 11, 24)),
            ep("3", pub = at(2026, 12, 1)),
        )
        val p = ReleaseCalendarRules.predict("s", weekly, todayMs = at(2026, 12, 8, 9), zone = zone)!!
        assertEquals(day(2026, 12, 8), p.dueDayMs)
        assertEquals(0, p.overdueDays)
    }

    @Test
    fun predict_needs_two_valid_gaps() {
        assertNull(ReleaseCalendarRules.predict("s", emptyList(), at(2026, 12, 20), zone))
        assertNull(ReleaseCalendarRules.predict("s", listOf(ep("1", pub = at(2026, 12, 1))), at(2026, 12, 20), zone))
        // 两集只有一个间隔
        assertNull(
            ReleaseCalendarRules.predict(
                "s",
                listOf(ep("1", pub = at(2026, 12, 1)), ep("2", pub = at(2026, 12, 8))),
                at(2026, 12, 20), zone,
            ),
        )
        // 同一天连发三集：只有一个发布日
        assertNull(
            ReleaseCalendarRules.predict(
                "s",
                listOf(ep("1", pub = at(2026, 12, 1, 8)), ep("2", pub = at(2026, 12, 1, 9)), ep("3", pub = at(2026, 12, 1, 10))),
                at(2026, 12, 20), zone,
            ),
        )
        // 只有一次 200 天停更间隔被过滤后，剩 1 个有效间隔
        assertNull(
            ReleaseCalendarRules.predict(
                "s",
                listOf(ep("1", pub = at(2026, 1, 1)), ep("2", pub = at(2026, 7, 20)), ep("3", pub = at(2026, 7, 21))),
                at(2026, 12, 20), zone,
            ),
        )
        // 没有时间戳
        assertNull(
            ReleaseCalendarRules.predict(
                "s",
                listOf(ep("1"), ep("2", pub = at(2026, 12, 1))),
                at(2026, 12, 20), zone,
            ),
        )
    }

    @Test
    fun predict_uses_only_recent_max_gaps() {
        val eps = ArrayList<Episode>()
        var t = at(2026, 1, 1)
        eps += ep("0", pub = t)
        repeat(10) { i -> t += ReleaseCalendarRules.DAY_MS; eps += ep("a$i", pub = t) } // 旧节奏：日更
        repeat(8) { i -> t += 7 * ReleaseCalendarRules.DAY_MS; eps += ep("b$i", pub = t) } // 新节奏：周更
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = t, zone = zone)!!
        assertEquals(ReleaseCalendarRules.MAX_GAPS, p.gapCount)
        assertEquals(7, p.intervalDays)
        assertEquals(ReleaseCalendarRules.dayStart(t, zone) + 7 * ReleaseCalendarRules.DAY_MS, p.rawDueDayMs)
    }

    @Test
    fun predict_rounds_fractional_interval_to_nearest_day() {
        // 间隔 5 天与 6 天 → 平均 5.5 天 → 6 天
        val eps = listOf(
            ep("1", pub = at(2026, 11, 1)),
            ep("2", pub = at(2026, 11, 6)),
            ep("3", pub = at(2026, 11, 12)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 11, 13), zone = zone)!!
        assertEquals(6, p.intervalDays)
        assertEquals((5.5 * ReleaseCalendarRules.DAY_MS).toLong(), p.avgIntervalMs)
        assertEquals(day(2026, 11, 18), p.rawDueDayMs)
        assertEquals(day(2026, 11, 18), p.dueDayMs)
    }

    @Test
    fun snapshot_groups_by_local_day_and_sorts_predictions() {
        // 节目 A：周更，最后一集 12-01 → 预计 12-08（已过 → 回填今天 12-20，超期 12 天）
        val a = listOf(
            ep("a1", "A", at(2026, 11, 17)),
            ep("a2", "A", at(2026, 11, 24)),
            ep("a3", "A", at(2026, 12, 1)),
            ep("a0", "A", null), // 无发布时间：不进日历也不进预测
        )
        // 节目 B：双周更，最后一集 12-10 → 预计 12-24（未来）
        val b = listOf(
            ep("b1", "B", at(2026, 11, 12)),
            ep("b2", "B", at(2026, 11, 26)),
            ep("b3", "B", at(2026, 12, 10)),
        )
        // 节目 C：只有一集 → 不可预测，但发布记录仍进日历
        val c = listOf(ep("c1", "C", at(2026, 12, 1, 23, 30)))
        val map = mapOf("A" to a, "B" to b, "C" to c)
        val snap = ReleaseCalendarRules.snapshot(
            subscribedShows = listOf(show("A"), show("B"), show("C"), show("D")),
            episodesOf = { map[it].orEmpty() },
            nowMs = at(2026, 12, 20, 10),
            zone = zone,
        )
        assertEquals(day(2026, 12, 20), snap.todayMs)
        assertEquals(4, snap.subscribed)
        assertEquals(2, snap.unpredicted)
        // 超期的 A 回填到今天，排在未来才更新的 B 前面
        assertEquals(listOf("A", "B"), snap.predictions.map { it.showId })
        assertEquals(day(2026, 12, 20), snap.predictions[0].dueDayMs)
        assertEquals(12, snap.predictions[0].overdueDays)
        assertEquals(day(2026, 12, 24), snap.predictions[1].dueDayMs)
        assertEquals(0, snap.predictions[1].overdueDays)
        // 12-01 当天按发布时刻升序：a3 在 08:00，c1 在 23:30（23:30 仍归当天，不漂到 12-02）
        assertEquals(listOf("a3", "c1"), snap.releasedByDay[day(2026, 12, 1)]!!.map { it.id })
        assertTrue(snap.releasedByDay.values.flatten().none { it.id == "a0" })
    }
}