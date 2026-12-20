package com.myt.cover.playback

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** 某一天的收听合计：总时长、按节目拆分的时长（毫秒）与当天听过的单集 id。 */
data class ListenDay(
    val date: String,
    val totalMs: Long,
    val showMs: Map<String, Long>,
    val episodes: Set<String> = emptySet(),
    val episodeMs: Map<String, Long> = emptyMap(),
)

/** 某天某一集的真实收听时长（旧日志缺逐集数据时以 `show:<id>` 按节目兜底）。 */
data class DayEpisodeUse(
    val episodeId: String,
    val totalMs: Long,
)

/** 年度回顾里某个月的一张卡片。 */
data class ListenMonthCard(
    val month: Int,
    val totalMs: Long,
    val episodes: Int,
    val activeDays: Int,
    val averageDailyMs: Long,
    val current: Boolean,
)

/** 单集最近一次收听位置（用于收听历史）。 */
data class LastPlayed(
    val episodeId: String,
    val episodeTitle: String,
    val showId: String,
    val showName: String,
    val positionMs: Long,
    val durationMs: Long,
    val atMs: Long,
)

/** 本周 7 天柱状图的一根柱（今天在最右）。 */
data class ListenDayBar(
    val date: String,
    val label: String,
    val dayOfMonth: Int,
    val totalMs: Long,
    val on: Boolean,
    val today: Boolean,
)

/** 本月/本周收听概览，对应原型「我的 · 本月收听」与统计页头部。 */
data class ListenOverview(
    val monthTotalMs: Long,
    val monthFinished: Int,
    val monthRead: Int,
    val streakDays: Int,
    val weekBars: List<ListenDayBar>,
    val topShows: List<ShowListening>,
    val year: Int = 0,
    val yearMonths: List<ListenMonthCard> = emptyList(),
)

/**
 * 本机收听日志：按天累计真实播放时长、记录收听历史/听完/读过文字稿时间。
 * 纯数据不可变结构，编解码与聚合都不依赖 Android，可在 JVM 单测覆盖。
 */
data class ListenLog(
    val days: Map<String, ListenDay> = emptyMap(),
    val last: Map<String, LastPlayed> = emptyMap(),
    val finished: Map<String, Long> = emptyMap(),
    val read: Map<String, Long> = emptyMap(),
) {
    fun recordPlay(
        showId: String,
        showName: String,
        episodeId: String,
        episodeTitle: String,
        deltaMs: Long,
        positionMs: Long,
        durationMs: Long,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ListenLog {
        val add = deltaMs.coerceAtLeast(0L)
        val dayKey = LocalDate.ofInstant(Instant.ofEpochMilli(nowMs), zone).toString()
        val prevDay = days[dayKey] ?: ListenDay(dayKey, 0L, emptyMap(), emptySet(), emptyMap())
        val nextDay = if (add > 0L) {
            val nextShow = if (showId.isNotEmpty()) {
                prevDay.showMs + (showId to ((prevDay.showMs[showId] ?: 0L) + add))
            } else prevDay.showMs
            val nextEpisodes = if (episodeId.isNotEmpty()) prevDay.episodes + episodeId else prevDay.episodes
            val prevEpMs = prevDay.episodeMs
            val nextEpMs = if (episodeId.isNotEmpty()) {
                prevEpMs + (episodeId to ((prevEpMs[episodeId] ?: 0L) + add))
            } else prevEpMs
            prevDay.copy(totalMs = prevDay.totalMs + add, showMs = nextShow, episodes = nextEpisodes, episodeMs = nextEpMs)
        } else prevDay
        val nextDays = if (add > 0L) days + (dayKey to nextDay) else days
        val prevLast = last[episodeId]
        val nextLast = LastPlayed(
            episodeId = episodeId,
            episodeTitle = episodeTitle.ifBlank { prevLast?.episodeTitle ?: "" },
            showId = showId.ifBlank { prevLast?.showId ?: "" },
            showName = showName.ifBlank { prevLast?.showName ?: "" },
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            atMs = nowMs,
        )
        val justFinished = durationMs > 0L &&
            positionMs >= durationMs - FINISH_MARGIN_MS &&
            !finished.containsKey(episodeId)
        val nextFinished = if (justFinished) finished + (episodeId to nowMs) else finished
        return copy(
            days = nextDays,
            last = last + (episodeId to nextLast),
            finished = nextFinished,
        )
    }

    fun recordRead(episodeId: String, nowMs: Long): ListenLog =
        copy(read = read + (episodeId to nowMs))

    /**
     * 保留窗口：只留最近 [RETENTION_DAYS] 天（约 13 个月）的按天统计与听完/读过记录，
     * 收听历史只留窗口内最近收听过的单集（清理孤儿 last）；无变化时返回原对象避免无谓复制。
     */
    fun pruned(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): ListenLog {
        val today = LocalDate.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        val cutoffDate = today.minusDays(RETENTION_DAYS).toString()
        val cutoffMs = nowMs - RETENTION_DAYS * 24L * 60L * 60L * 1000L
        val nextDays = days.filterKeys { it >= cutoffDate }
        val nextLast = last.filterValues { it.atMs >= cutoffMs }
        val nextFinished = finished.filterValues { it >= cutoffMs }
        val nextRead = read.filterValues { it >= cutoffMs }
        return if (nextDays.size == days.size && nextLast.size == last.size &&
            nextFinished.size == finished.size && nextRead.size == read.size
        ) this else copy(days = nextDays, last = nextLast, finished = nextFinished, read = nextRead)
    }

    companion object {
        const val FINISH_MARGIN_MS = 15_000L
        const val RETENTION_DAYS: Long = 400L
    }
}

object ListenLogRules {
    private val WEEK_LABELS = charArrayOf('日', '一', '二', '三', '四', '五', '六')

    fun dateKey(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        LocalDate.ofInstant(Instant.ofEpochMilli(nowMs), zone).toString()

    fun monthKey(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        YearMonth.from(LocalDate.ofInstant(Instant.ofEpochMilli(nowMs), zone)).toString()

    fun weekBars(log: ListenLog, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): List<ListenDayBar> {
        val today = LocalDate.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        return (6 downTo 0).map { back ->
            val day = today.minusDays(back.toLong())
            val key = day.toString()
            val ms = log.days[key]?.totalMs ?: 0L
            ListenDayBar(
                date = key,
                label = WEEK_LABELS[day.dayOfWeek.value % 7].toString(),
                dayOfMonth = day.dayOfMonth,
                totalMs = ms,
                on = ms > 0L,
                today = back == 0,
            )
        }
    }

    fun streakDays(log: ListenLog, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        val today = LocalDate.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        var cursor = if ((log.days[today.toString()]?.totalMs ?: 0L) > 0L) today else today.minusDays(1)
        var streak = 0
        while ((log.days[cursor.toString()]?.totalMs ?: 0L) > 0L) {
            streak += 1
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    fun overview(
        log: ListenLog,
        nowMs: Long,
        showNames: Map<String, String>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ListenOverview {
        val month = monthKey(nowMs, zone)
        var monthTotal = 0L
        val perShow = HashMap<String, Long>()
        log.days.values.filter { it.date.startsWith(month) }.forEach { day ->
            monthTotal += day.totalMs
            day.showMs.forEach { (showId, ms) -> perShow[showId] = (perShow[showId] ?: 0L) + ms }
        }
        val top = perShow.entries
            .filter { it.value > 0L }
            .sortedByDescending { it.value }
            .take(5)
            .map { (showId, ms) ->
                ShowListening(showId, showNames[showId] ?: showId, ms, 0)
            }
        val monthFinished = log.finished.values.count { epoch ->
            LocalDate.ofInstant(Instant.ofEpochMilli(epoch), zone).toString().startsWith(month)
        }
        val monthRead = log.read.values.count { epoch ->
            LocalDate.ofInstant(Instant.ofEpochMilli(epoch), zone).toString().startsWith(month)
        }
        val today = LocalDate.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        val year = today.year
        val yearMonths = (1..12).map { month ->
            val prefix = "%04d-%02d".format(year, month)
            val monthDays = log.days.values.filter { it.date.startsWith(prefix) && it.totalMs > 0L }
            val total = monthDays.sumOf { it.totalMs }
            val episodes = if (monthDays.any { it.episodes.isNotEmpty() }) {
                monthDays.flatMap { day ->
                    if (day.episodes.isNotEmpty()) day.episodes else day.showMs.keys
                }.toSet().size
            } else {
                monthDays.flatMap { it.showMs.keys }.toSet().size
            }
            val daysInMonth = YearMonth.of(year, month).lengthOfMonth()
            val divisor = if (month == today.monthValue) today.dayOfMonth.coerceAtLeast(1) else daysInMonth
            ListenMonthCard(
                month = month,
                totalMs = total,
                episodes = episodes,
                activeDays = monthDays.size,
                averageDailyMs = if (monthDays.isEmpty()) 0L else total / divisor,
                current = month == today.monthValue,
            )
        }
        return ListenOverview(
            monthTotalMs = monthTotal,
            monthFinished = monthFinished,
            monthRead = monthRead,
            streakDays = streakDays(log, nowMs, zone),
            weekBars = weekBars(log, nowMs, zone),
            topShows = top,
            year = year,
            yearMonths = yearMonths,
        )
    }

    /** 点柱后的逐集明细：按当天真实收听毫秒倒序。 */
    fun dayDetails(log: ListenLog, date: String): List<DayEpisodeUse> =
        (log.days[date]?.episodeMs ?: emptyMap()).entries
            .filter { it.value > 0L }
            .sortedByDescending { it.value }
            .map { DayEpisodeUse(it.key, it.value) }

    /** 收听历史：按最近收听时间倒序，只保留听过 5 秒以上的记录。 */
    fun history(log: ListenLog): List<LastPlayed> = log.last.values
        .filter { it.atMs > 0L && (it.positionMs >= MIN_HISTORY_MS || it.durationMs <= 0L) }
        .sortedByDescending { it.atMs }

    const val MIN_HISTORY_MS = 5_000L
}

/** ListenLog 的 JSON 编解码；损坏条目忽略，旧档缺字段按空。 */
object ListenLogCodec {
    fun encode(log: ListenLog): String {
        val root = JSONObject()
        val days = JSONObject()
        log.days.forEach { (date, day) ->
            val obj = JSONObject()
            obj.put("total", day.totalMs)
            val shows = JSONObject()
            day.showMs.forEach { (id, ms) -> shows.put(id, ms) }
            obj.put("shows", shows)
            if (day.episodes.isNotEmpty()) {
                obj.put("eps", org.json.JSONArray(day.episodes.toList()))
            }
            if (day.episodeMs.isNotEmpty()) {
                val epms = JSONObject()
                day.episodeMs.forEach { (id, ms) -> epms.put(id, ms) }
                obj.put("epms", epms)
            }
            days.put(date, obj)
        }
        root.put("days", days)
        val last = JSONObject()
        log.last.forEach { (id, entry) ->
            last.put(id, JSONObject().apply {
                put("title", entry.episodeTitle)
                put("showId", entry.showId)
                put("showName", entry.showName)
                put("pos", entry.positionMs)
                put("dur", entry.durationMs)
                put("at", entry.atMs)
            })
        }
        root.put("last", last)
        root.put("finished", JSONObject(log.finished.mapValues { it.value as Any }))
        root.put("read", JSONObject(log.read.mapValues { it.value as Any }))
        return root.toString()
    }

    fun decode(raw: String?): ListenLog {
        if (raw.isNullOrBlank()) return ListenLog()
        return runCatching {
            val root = JSONObject(raw)
            val days = HashMap<String, ListenDay>()
            root.optJSONObject("days")?.let { obj ->
                obj.keys().forEach { date ->
                    val d = obj.optJSONObject(date) ?: return@forEach
                    val total = d.optLong("total", 0L).coerceAtLeast(0L)
                    val shows = HashMap<String, Long>()
                    d.optJSONObject("shows")?.let { s ->
                        s.keys().forEach { id ->
                            val ms = s.optLong(id, 0L)
                            if (ms > 0L) shows[id] = ms
                        }
                    }
                    val eps = HashSet<String>()
                    d.optJSONArray("eps")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val id = arr.optString(i, "")
                            if (id.isNotBlank()) eps.add(id)
                        }
                    }
                    val epms = HashMap<String, Long>()
                    d.optJSONObject("epms")?.let { m ->
                        m.keys().forEach { id ->
                            val ms = m.optLong(id, 0L)
                            if (ms > 0L) epms[id] = ms
                        }
                    }
                    if (epms.isEmpty()) {
                        // 旧档只有按节目时长：以 show:<id> 兜底展示，不伪造具体单集。
                        shows.forEach { (showId, ms) -> epms["show:$showId"] = ms }
                    }
                    if (total > 0L) days[date] = ListenDay(date, total, shows, eps, epms)
                }
            }
            val last = HashMap<String, LastPlayed>()
            root.optJSONObject("last")?.let { obj ->
                obj.keys().forEach { id ->
                    val e = obj.optJSONObject(id) ?: return@forEach
                    val at = e.optLong("at", 0L)
                    if (at <= 0L) return@forEach
                    last[id] = LastPlayed(
                        episodeId = id,
                        episodeTitle = e.optString("title", ""),
                        showId = e.optString("showId", ""),
                        showName = e.optString("showName", ""),
                        positionMs = e.optLong("pos", 0L).coerceAtLeast(0L),
                        durationMs = e.optLong("dur", 0L).coerceAtLeast(0L),
                        atMs = at,
                    )
                }
            }
            fun readLongMap(key: String): Map<String, Long> {
                val out = HashMap<String, Long>()
                root.optJSONObject(key)?.let { obj ->
                    obj.keys().forEach { id ->
                        val v = obj.optLong(id, 0L)
                        if (v > 0L) out[id] = v
                    }
                }
                return out
            }
            ListenLog(days = days, last = last, finished = readLongMap("finished"), read = readLongMap("read"))
        }.getOrDefault(ListenLog())
    }
}