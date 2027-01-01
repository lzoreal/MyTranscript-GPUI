package com.myt.cover.data

import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * 「已订阅播客更新日历」的纯规则：
 *
 * - **已发布**：带 `pubDateMs` 的单集按本地时区归到当天零点；
 * - **排期星期模型（优先）**：把发布时间换算成本地时间后回拨 [SCHEDULE_SHIFT_HOURS] 小时得到「排期坐标」，
 *   凌晨 0–5 点发布的单集算作前一晚的排期，同一天多次发布只记一次；回看最近 [RECENT_WINDOW_DAYS] 天
 *   （发布太少时退回最近若干次发布），统计每个星期几的发布次数，取「次数 ≥ 最大值一半且 ≥ 2」的星期为排期日
 *   （夹在已识别排期日之间、只出现过一次的星期一并补上，容忍历史还短）；
 *   再用「平均间隔 vs 星期密度（7 / 排期日数）」与「排期日覆盖占比」校验，避免把隔天更 / 不定期发布误判成星期排期；
 *   命中时下一次更新 = 上一集之后的第一个排期日，时刻取最近发布时刻的中位数；
 * - **平均间隔模型（兜底）**：中位间隔超过 [WEEKLY_MAX_MEDIAN_GAP] 天的低频节目或星期分布不成立时，
 *   取最近至多 [MAX_GAPS] 个有效间隔（≤ [MAX_GAP_DAYS] 天）的算术平均，四舍五入到天且至少 1 天；
 *   预计日期 = 上一集发布日 + 平均间隔；
 * - 有效间隔不足 [MIN_GAPS] 个（只发过一两集、或单集没有发布时间）时不给预测；
 * - 预计日期已经过去时**不回填今天**，只记 [Prediction.overdueDays]，由界面把「即将更新」与「已超期」分开呈现。
 */
object ReleaseCalendarRules {
    const val DAY_MS: Long = 24 * 60 * 60 * 1000L
    /** 参与平均的最近间隔数上限。 */
    const val MAX_GAPS: Int = 8
    /** 至少要有几个有效间隔才给出预测。 */
    const val MIN_GAPS: Int = 2
    /** 超过这个天数的间隔视为停更空档，不计入平均。 */
    const val MAX_GAP_DAYS: Int = 120

    /** 排期坐标：本地时间回拨的小时数，凌晨发布的单集归到前一晚。 */
    const val SCHEDULE_SHIFT_HOURS: Long = 5
    /** 推断排期时回看的最近天数。 */
    const val RECENT_WINDOW_DAYS: Long = 63
    /** 回看窗口里的发布不足这个数时，退回最近若干次发布。 */
    private const val RECENT_MIN_RELEASES: Int = 4
    private const val RECENT_FALLBACK_RELEASES: Int = 8
    /** 中位间隔超过这个天数，视为低频 / 不定期节目，不套星期排期。 */
    private const val WEEKLY_MAX_MEDIAN_GAP: Double = 10.0

    /** 某订阅节目的下集预测（按本地日精度）。 */
    data class Prediction(
        val showId: String,
        /** 预计下次更新的本地日期（零点毫秒）；已经超期时仍是推算出的那一天，不回填今天。 */
        val dueDayMs: Long,
        /** 上一集发布的本地日期（零点毫秒）。 */
        val lastDayMs: Long,
        /** 预计日期已经过去几天；0 表示今天或未来。 */
        val overdueDays: Int,
        /** 排期说明：「每周一、三更新」「工作日更新」「每天更新」或「平均 14 天一更」。 */
        val scheduleLabel: String,
        /** 参与统计的间隔数（最多 [MAX_GAPS]）。 */
        val gapCount: Int,
    )

    /** 整个日历页的规则结果（与界面状态解耦，便于单测）。 */
    data class Snapshot(
        /** 今天（本地零点毫秒）。 */
        val todayMs: Long,
        /** 日期（本地零点毫秒）→ 当天发布的单集（按发布时间升序）。 */
        val releasedByDay: Map<Long, List<Episode>>,
        /** 各订阅节目的预测，按预计日期升序。 */
        val predictions: List<Prediction>,
        /** 订阅节目总数。 */
        val subscribed: Int,
        /** 订阅节目里无法预测的数量（历史不足或没有发布时间）。 */
        val unpredicted: Int,
    )

    /** 星期排期：排期日（ISO 1=周一…7=周日）+ 典型发布时间（排期坐标的当天秒数）。 */
    private data class WeekdaySchedule(val weekdays: Set<Int>, val secondOfDay: Int)

    private val WEEKDAY_NAMES = arrayOf("一", "二", "三", "四", "五", "六", "日")

    fun zone(): ZoneId = ZoneId.systemDefault()

    fun localDate(ms: Long, zone: ZoneId = zone()): LocalDate =
        Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    /** 毫秒时间戳所在本地日期的零点。 */
    fun dayStart(ms: Long, zone: ZoneId = zone()): Long =
        localDate(ms, zone).atStartOfDay(zone).toInstant().toEpochMilli()

    /** 单个节目的预测；有效间隔不足 [MIN_GAPS] 个时返回 null。 */
    fun predict(
        showId: String,
        episodes: List<Episode>,
        todayMs: Long,
        zone: ZoneId = zone(),
    ): Prediction? {
        val instants = episodes.mapNotNull { it.pubDateMs }.sorted()
        if (instants.isEmpty()) return null
        // 排期坐标下按天去重（同一天多集只记最晚一次）
        val bySchedDay = HashMap<LocalDate, LocalDateTime>()
        for (ms in instants) {
            val sched = toSchedule(ms, zone)
            val day = sched.toLocalDate()
            val prev = bySchedDay[day]
            if (prev == null || sched.isAfter(prev)) bySchedDay[day] = sched
        }
        val obs = bySchedDay.toSortedMap().values.toList()
        if (obs.size < MIN_GAPS + 1) return null
        val lastSched = obs.last()
        val lastDate = lastSched.toLocalDate()
        // 回看窗口：最近 63 天的发布；太少时退回最近 8 次
        var recent = obs.filter { ChronoUnit.DAYS.between(it.toLocalDate(), lastDate) < RECENT_WINDOW_DAYS }
        if (recent.size < RECENT_MIN_RELEASES) recent = obs.takeLast(minOf(obs.size, RECENT_FALLBACK_RELEASES))
        val gaps = ArrayList<Long>()
        for (i in 1 until recent.size) {
            val gap = ChronoUnit.DAYS.between(recent[i - 1].toLocalDate(), recent[i].toLocalDate())
            if (gap in 1..MAX_GAP_DAYS) gaps += gap
        }
        if (gaps.size < MIN_GAPS) return null
        val recentGaps = gaps.takeLast(MAX_GAPS)
        val avgGap = recentGaps.average()
        val schedule = weekdaySchedule(recent, recentGaps, avgGap)
        val dueDate: LocalDate
        val label: String
        if (schedule != null) {
            var d = lastDate.plusDays(1)
            var guard = 0
            while (d.dayOfWeek.value !in schedule.weekdays && guard < 40) {
                d = d.plusDays(1)
                guard++
            }
            val dueSched = d.atStartOfDay().plusSeconds(schedule.secondOfDay.toLong())
            dueDate = toLocalDate(dueSched)
            label = weekdayLabel(schedule, lastDate)
        } else {
            val interval = avgGap.roundToInt().coerceAtLeast(1)
            val dueSched = lastDate.plusDays(interval.toLong()).atTime(lastSched.toLocalTime())
            dueDate = toLocalDate(dueSched)
            label = "平均 $interval 天一更"
        }
        val today = localDate(todayMs, zone)
        val overdue = ChronoUnit.DAYS.between(dueDate, today).coerceAtLeast(0L).toInt()
        return Prediction(
            showId = showId,
            dueDayMs = dueDate.atStartOfDay(zone).toInstant().toEpochMilli(),
            lastDayMs = toLocalDate(lastSched).atStartOfDay(zone).toInstant().toEpochMilli(),
            overdueDays = overdue,
            scheduleLabel = label,
            gapCount = recentGaps.size,
        )
    }

    /** UTC 毫秒 → 排期坐标（本地时间回拨 [SCHEDULE_SHIFT_HOURS] 小时，无时区墙钟）。 */
    private fun toSchedule(ms: Long, zone: ZoneId): LocalDateTime =
        Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime().minusHours(SCHEDULE_SHIFT_HOURS)

    /** 排期坐标 → 实际本地日期（加回回拨的小时数）。 */
    private fun toLocalDate(sched: LocalDateTime): LocalDate =
        sched.plusHours(SCHEDULE_SHIFT_HOURS).toLocalDate()

    /**
     * 从最近发布里拟合「星期排期」；拟合不上（低频、不定期、样本不足）返回 null，交给平均间隔兜底。
     */
    private fun weekdaySchedule(
        recent: List<LocalDateTime>,
        gaps: List<Long>,
        avgGap: Double,
    ): WeekdaySchedule? {
        val sorted = gaps.sorted()
        val median = if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2].toDouble()
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }
        if (median > WEEKLY_MAX_MEDIAN_GAP) return null
        val counts = IntArray(8)
        for (t in recent) counts[t.dayOfWeek.value]++
        val maxCount = (1..7).maxOf { counts[it] }
        if (maxCount <= 0) return null
        val active = (1..7).filter { counts[it] >= 2 && counts[it] * 2 >= maxCount }.toMutableSet()
        if (active.size >= 2) {
            // 夹在两个已识别排期日之间、只出现过一次的星期（历史还短时常见）也补进排期
            val lo = active.min()
            val hi = active.max()
            for (d in lo + 1 until hi) {
                if (d !in active && counts[d] >= 1 && counts[d] * 2 >= maxCount) active += d
            }
        }
        if (active.isEmpty()) return null
        // 密度校验：星期排期的平均间隔应约等于 7 / 排期日数；覆盖校验：至少一半发布落在排期日上
        val expectedGap = 7.0 / active.size
        val ratio = avgGap / expectedGap
        if (ratio < 0.55 || ratio > 1.6) return null
        val activeCount = active.sumOf { counts[it] }
        if (activeCount * 2 < recent.size) return null
        val secs = recent.map { it.toLocalTime().toSecondOfDay() }.sorted()
        return WeekdaySchedule(active, secs[secs.size / 2])
    }

    /** 排期说明：把未来两周的排期换算回本地日期，按实际落在的本地星期生成文案。 */
    private fun weekdayLabel(schedule: WeekdaySchedule, lastDate: LocalDate): String {
        val localWeekdays = sortedSetOf<Int>()
        var d = lastDate
        repeat(14) {
            d = d.plusDays(1)
            if (d.dayOfWeek.value in schedule.weekdays) {
                val sched = d.atStartOfDay().plusSeconds(schedule.secondOfDay.toLong())
                localWeekdays += toLocalDate(sched).dayOfWeek.value
            }
        }
        val days = localWeekdays.toList()
        return when {
            days.size == 7 -> "每天更新"
            days == listOf(1, 2, 3, 4, 5) -> "工作日更新"
            days.size == 1 -> "每周${weekdayName(days[0])}更新"
            days.size >= 3 && days.last() - days.first() == days.size - 1 ->
                "每周${weekdayName(days.first())}至周${weekdayName(days.last())}更新"
            else -> "每周" + days.joinToString("、") { weekdayName(it) } + "更新"
        }
    }

    private fun weekdayName(isoDay: Int): String = WEEKDAY_NAMES[isoDay - 1]

    /**
     * 汇总已订阅节目的更新日历数据。
     *
     * @param subscribedShows 已订阅的节目
     * @param episodesOf 节目 id → 该节目已知单集（只有带 `pubDateMs` 的才会进日历）
     */
    fun snapshot(
        subscribedShows: List<Show>,
        episodesOf: (String) -> List<Episode>,
        nowMs: Long,
        zone: ZoneId = zone(),
    ): Snapshot {
        val today = dayStart(nowMs, zone)
        val released = HashMap<Long, MutableList<Pair<Long, Episode>>>()
        val predictions = ArrayList<Prediction>()
        var unpredicted = 0
        for (show in subscribedShows) {
            val eps = episodesOf(show.id)
            for (ep in eps) {
                val pub = ep.pubDateMs ?: continue
                released.getOrPut(dayStart(pub, zone)) { ArrayList() } += pub to ep
            }
            val p = predict(show.id, eps, nowMs, zone)
            if (p != null) predictions += p else unpredicted += 1
        }
        val byDay = released.mapValues { (_, list) ->
            list.sortedWith(compareBy({ it.first }, { it.second.id })).map { it.second }
        }
        predictions.sortWith(compareBy({ it.dueDayMs }, { -it.overdueDays }, { it.showId }))
        return Snapshot(
            todayMs = today,
            releasedByDay = byDay,
            predictions = predictions,
            subscribed = subscribedShows.size,
            unpredicted = unpredicted,
        )
    }
}