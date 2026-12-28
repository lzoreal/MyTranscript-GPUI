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
    fun predict_weekly_schedule_uses_weekday_phase() {
        val eps = listOf(
            ep("1", pub = at(2026, 11, 1)),
            ep("2", pub = at(2026, 11, 8)),
            ep("3", pub = at(2026, 11, 15)),
            ep("4", pub = at(2026, 11, 22)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 11, 25), zone = zone)!!
        assertEquals("s", p.showId)
        assertEquals("每周日更新", p.scheduleLabel)
        assertEquals(3, p.gapCount)
        assertEquals(day(2026, 11, 22), p.lastDayMs)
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
        assertEquals("每周一更新", p.scheduleLabel)
        assertEquals(day(2026, 8, 10), p.dueDayMs)
        assertEquals(0, p.overdueDays)
    }

    @Test
    fun predict_bonus_episodes_do_not_skew_weekly_cadence() {
        // 回归：每周一正片 + 周四/周三加更（bonus/预告）混在一起，平均间隔会被拉低到 5 天；
        // 按排期星期应识别为「每周一更新」，下集 11-16，超期按原推算日算 42 天而不是把日期挪到今天。
        val eps = listOf(
            ep("1", pub = at(2026, 9, 28)),
            ep("2", pub = at(2026, 10, 5)),
            ep("3", pub = at(2026, 10, 12)),
            ep("4", pub = at(2026, 10, 19)),
            ep("5", pub = at(2026, 10, 22)), // 周四加更
            ep("6", pub = at(2026, 10, 26)),
            ep("7", pub = at(2026, 11, 2)),
            ep("8", pub = at(2026, 11, 4)), // 周三预告
            ep("9", pub = at(2026, 11, 9)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 12, 28, 10), zone = zone)!!
        assertEquals("每周一更新", p.scheduleLabel)
        assertEquals(day(2026, 11, 9), p.lastDayMs)
        assertEquals(day(2026, 11, 16), p.dueDayMs)
        assertEquals(42, p.overdueDays)
        assertEquals(ReleaseCalendarRules.MAX_GAPS, p.gapCount)
    }

    @Test
    fun predict_twice_weekly_keeps_weekday_phase_and_label() {
        // 回归：Office Ladies 式「周一 + 周三」双更（夹一条周五宣传）；
        // 平均间隔会算出 3 天、落在 11-14（周六），按排期星期应回到 11-16（周一）。
        val eps = listOf(
            ep("1", pub = at(2026, 9, 14, 16)),
            ep("2", pub = at(2026, 9, 16, 16)),
            ep("3", pub = at(2026, 9, 21, 16)),
            ep("4", pub = at(2026, 9, 23, 16)),
            ep("5", pub = at(2026, 9, 28, 16)),
            ep("6", pub = at(2026, 9, 30, 16)),
            ep("7", pub = at(2026, 10, 5, 16)),
            ep("8", pub = at(2026, 10, 7, 16)),
            ep("9", pub = at(2026, 10, 12, 16)),
            ep("10", pub = at(2026, 10, 14, 16)),
            ep("11", pub = at(2026, 10, 19, 16)),
            ep("12", pub = at(2026, 10, 21, 16)),
            ep("13", pub = at(2026, 10, 26, 16)),
            ep("14", pub = at(2026, 10, 28, 16)),
            ep("15", pub = at(2026, 11, 2, 16)),
            ep("16", pub = at(2026, 11, 4, 16)),
            ep("17", pub = at(2026, 11, 6, 16)), // 周五宣传
            ep("18", pub = at(2026, 11, 9, 16)),
            ep("19", pub = at(2026, 11, 11, 16)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 11, 12, 10), zone = zone)!!
        assertEquals("每周一、三更新", p.scheduleLabel)
        assertEquals(day(2026, 11, 11), p.lastDayMs)
        assertEquals(day(2026, 11, 16), p.dueDayMs)
        assertEquals(0, p.overdueDays)
    }

    @Test
    fun predict_weekday_daily_handles_weekend_gap() {
        // 回归：工作日每日更新（声动早咖啡式），周五→周一 3 天空档把平均拉到 1.5 天，
        // 四舍五入成 2 天后下集被推到 12-30；按排期星期应识别为「工作日更新」，下集 12-29（周二）。
        val eps = listOf(
            ep("1", pub = at(2026, 12, 16, 7)),
            ep("2", pub = at(2026, 12, 17, 7)),
            ep("3", pub = at(2026, 12, 18, 7)),
            ep("4", pub = at(2026, 12, 21, 7)),
            ep("5", pub = at(2026, 12, 22, 7)),
            ep("6", pub = at(2026, 12, 23, 7)),
            ep("7", pub = at(2026, 12, 24, 7)),
            ep("8", pub = at(2026, 12, 25, 7)),
            ep("9", pub = at(2026, 12, 28, 7)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 12, 28, 12), zone = zone)!!
        assertEquals("工作日更新", p.scheduleLabel)
        assertEquals(day(2026, 12, 28), p.lastDayMs)
        assertEquals(day(2026, 12, 29), p.dueDayMs)
        assertEquals(0, p.overdueDays)
    }

    @Test
    fun predict_early_morning_release_stays_on_same_weekday() {
        // 回归：周一 23:00 与周二 00:04/01:35 混发（同一档期跨本地午夜），不能拆成周一 + 周二双更
        val eps = listOf(
            ep("1", pub = at(2026, 9, 21, 23, 21)),
            ep("2", pub = at(2026, 9, 28, 22, 0)),
            ep("3", pub = at(2026, 10, 6, 3, 0)),
            ep("4", pub = at(2026, 10, 13, 1, 35)),
            ep("5", pub = at(2026, 10, 20, 0, 4)),
            ep("6", pub = at(2026, 10, 26, 22, 0)),
            ep("7", pub = at(2026, 11, 2, 23, 0)),
            ep("8", pub = at(2026, 11, 9, 23, 0)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 11, 10, 10), zone = zone)!!
        assertEquals("每周一更新", p.scheduleLabel)
        assertEquals(day(2026, 11, 9), p.lastDayMs)
        assertEquals(day(2026, 11, 16), p.dueDayMs)
        assertEquals(0, p.overdueDays)
    }

    @Test
    fun predict_overdue_keeps_raw_due_date_and_counts_days() {
        val eps = listOf(
            ep("1", pub = at(2026, 11, 17)),
            ep("2", pub = at(2026, 11, 24)),
            ep("3", pub = at(2026, 12, 1)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 12, 20, 15), zone = zone)!!
        assertEquals("每周二更新", p.scheduleLabel)
        assertEquals(day(2026, 12, 8), p.dueDayMs)
        assertEquals(12, p.overdueDays)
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
    fun predict_uses_recent_cadence_over_old_daily_run() {
        val eps = ArrayList<Episode>()
        var t = at(2026, 1, 1)
        eps += ep("0", pub = t)
        repeat(10) { i -> t += ReleaseCalendarRules.DAY_MS; eps += ep("a$i", pub = t) } // 旧节奏：日更
        repeat(8) { i -> t += 7 * ReleaseCalendarRules.DAY_MS; eps += ep("b$i", pub = t) } // 新节奏：周更
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = t, zone = zone)!!
        assertEquals(ReleaseCalendarRules.MAX_GAPS, p.gapCount)
        assertEquals(day(2026, 3, 15), p.dueDayMs)
        assertEquals(7 * ReleaseCalendarRules.DAY_MS, p.dueDayMs - ReleaseCalendarRules.dayStart(t, zone))
    }

    @Test
    fun predict_falls_back_to_interval_when_no_weekday_pattern() {
        // 5 天与 6 天交替 → 星期分布不成立，退回平均间隔 5.5 天 → 四舍五入 6 天
        val eps = listOf(
            ep("1", pub = at(2026, 11, 1)),
            ep("2", pub = at(2026, 11, 6)),
            ep("3", pub = at(2026, 11, 12)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 11, 13), zone = zone)!!
        assertEquals("平均 6 天一更", p.scheduleLabel)
        assertEquals(day(2026, 11, 18), p.dueDayMs)
        assertEquals(0, p.overdueDays)
    }

    @Test
    fun predict_biweekly_uses_average_interval() {
        val eps = listOf(
            ep("1", pub = at(2026, 11, 12)),
            ep("2", pub = at(2026, 11, 26)),
            ep("3", pub = at(2026, 12, 10)),
        )
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 12, 11), zone = zone)!!
        assertEquals("平均 14 天一更", p.scheduleLabel)
        assertEquals(day(2026, 12, 24), p.dueDayMs)
        assertEquals(0, p.overdueDays)
    }

    @Test
    fun predict_irregular_three_day_cadence_falls_back_to_interval() {
        // 每 3 天一次、星期在轮转：不能被误判成每天更新
        val eps = ArrayList<Episode>()
        var d = LocalDateTime.of(2026, 11, 1, 8, 0)
        repeat(12) { i ->
            eps += ep("r$i", pub = d.atZone(zone).toInstant().toEpochMilli())
            d = d.plusDays(3)
        }
        val lastMs = d.minusDays(3).atZone(zone).toInstant().toEpochMilli()
        val p = ReleaseCalendarRules.predict("s", eps, todayMs = at(2026, 12, 7, 9), zone = zone)!!
        assertEquals("平均 3 天一更", p.scheduleLabel)
        assertEquals(
            ReleaseCalendarRules.dayStart(lastMs, zone) + 3 * ReleaseCalendarRules.DAY_MS,
            p.dueDayMs,
        )
        assertEquals(0, p.overdueDays)
    }

    @Test
    fun snapshot_groups_by_local_day_and_sorts_predictions() {
        // 节目 A：周更周二，最后一集 12-01 → 预计 12-08（已过，超期 12 天，日期不回填今天）
        val a = listOf(
            ep("a1", "A", at(2026, 11, 17)),
            ep("a2", "A", at(2026, 11, 24)),
            ep("a3", "A", at(2026, 12, 1)),
            ep("a0", "A", null), // 无发布时间：不进日历也不进预测
        )
        // 节目 B：双周更，最后一集 12-10 → 平均间隔 14 天 → 预计 12-24（未来）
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
        // 按预计日期升序：A 的预计日 12-08 早于 B 的 12-24
        assertEquals(listOf("A", "B"), snap.predictions.map { it.showId })
        assertEquals(day(2026, 12, 8), snap.predictions[0].dueDayMs)
        assertEquals(12, snap.predictions[0].overdueDays)
        assertEquals("每周二更新", snap.predictions[0].scheduleLabel)
        assertEquals(day(2026, 12, 24), snap.predictions[1].dueDayMs)
        assertEquals(0, snap.predictions[1].overdueDays)
        assertEquals("平均 14 天一更", snap.predictions[1].scheduleLabel)
        // 12-01 当天按发布时刻升序：a3 在 08:00，c1 在 23:30（23:30 仍归当天，不漂到 12-02）
        assertEquals(listOf("a3", "c1"), snap.releasedByDay[day(2026, 12, 1)]!!.map { it.id })
        assertTrue(snap.releasedByDay.values.flatten().none { it.id == "a0" })
    }
}