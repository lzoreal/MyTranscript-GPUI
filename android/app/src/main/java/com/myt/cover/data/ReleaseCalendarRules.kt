package com.myt.cover.data

import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 「已订阅播客更新日历」的纯规则：
 *
 * - **已发布**：带 `pubDateMs` 的单集按本地时区归到当天零点；
 * - **下集预测**：把该节目的发布历史收成「发布日」序列（同一天多集/补发只算一次），
 *   取最近至多 [MAX_GAPS] 个相邻发布日的间隔（天数）做算术平均；
 *   预计日期 = 上一集发布日 + 平均间隔（四舍五入到天，至少 1 天）；
 * - 间隔口径：长停更空档（> [MAX_GAP_DAYS] 天）不计入平均，避免半年停更或跨年整理把均值拉歪；
 * - 有效间隔不足 [MIN_GAPS] 个（只发过一两集、或单集没有发布时间）时不给预测；
 * - 预计日期已经过去时仍显示在「今天」，并记 [Prediction.overdueDays]，含义是「按平均节奏已经该更新了」。
 */
object ReleaseCalendarRules {
    const val DAY_MS: Long = 24 * 60 * 60 * 1000L
    /** 参与平均的最近间隔数上限。 */
    const val MAX_GAPS: Int = 8
    /** 至少要有几个有效间隔才给出预测。 */
    const val MIN_GAPS: Int = 2
    /** 超过这个天数的间隔视为停更空档，不计入平均。 */
    const val MAX_GAP_DAYS: Int = 120

    /** 某订阅节目的下集预测（按日精度）。 */
    data class Prediction(
        val showId: String,
        /** 预计下次更新的日期（本地零点毫秒）；预计日期已过时取今天。 */
        val dueDayMs: Long,
        /** 按平均间隔直接推算出的预计日期（本地零点毫秒），不做「过期回填到今天」。 */
        val rawDueDayMs: Long,
        /** 平均发布间隔（毫秒，按天换算）。 */
        val avgIntervalMs: Long,
        /** 平均发布间隔（天，四舍五入且至少 1）。 */
        val intervalDays: Int,
        /** 上一集发布的日期（本地零点毫秒）。 */
        val lastDayMs: Long,
        /** 预计日期已经过去几天；0 表示今天或未来。 */
        val overdueDays: Int,
        /** 参与平均的间隔数。 */
        val gapCount: Int,
    )

    /** 整个日历页的规则结果（与界面状态解耦，便于单测）。 */
    data class Snapshot(
        /** 今天（本地零点毫秒）。 */
        val todayMs: Long,
        /** 日期（本地零点毫秒）→ 当天发布的单集（按发布时间升序）。 */
        val releasedByDay: Map<Long, List<Episode>>,
        /** 各订阅节目的预测，按预计日期升序、同日超期更久的在前。 */
        val predictions: List<Prediction>,
        /** 订阅节目总数。 */
        val subscribed: Int,
        /** 订阅节目里无法预测的数量（历史不足或没有发布时间）。 */
        val unpredicted: Int,
    )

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
        val days = episodes.mapNotNull { it.pubDateMs }.map { localDate(it, zone) }.distinct().sorted()
        if (days.size < MIN_GAPS + 1) return null
        val gaps = ArrayList<Long>(MAX_GAPS)
        for (i in days.size - 1 downTo 1) {
            val gap = ChronoUnit.DAYS.between(days[i - 1], days[i])
            if (gap <= 0L || gap > MAX_GAP_DAYS) continue
            gaps += gap
            if (gaps.size >= MAX_GAPS) break
        }
        if (gaps.size < MIN_GAPS) return null
        val avgDays = gaps.average()
        val intervalDays = avgDays.roundToInt().coerceAtLeast(1)
        val lastDate = days.last()
        val rawDueDate = lastDate.plusDays(intervalDays.toLong())
        val today = localDate(todayMs, zone)
        val overdue = ChronoUnit.DAYS.between(rawDueDate, today).coerceAtLeast(0L).toInt()
        val dueDate = if (overdue > 0) today else rawDueDate
        return Prediction(
            showId = showId,
            dueDayMs = dueDate.atStartOfDay(zone).toInstant().toEpochMilli(),
            rawDueDayMs = rawDueDate.atStartOfDay(zone).toInstant().toEpochMilli(),
            avgIntervalMs = (avgDays * DAY_MS).roundToLong(),
            intervalDays = intervalDays,
            lastDayMs = lastDate.atStartOfDay(zone).toInstant().toEpochMilli(),
            overdueDays = overdue,
            gapCount = gaps.size,
        )
    }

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