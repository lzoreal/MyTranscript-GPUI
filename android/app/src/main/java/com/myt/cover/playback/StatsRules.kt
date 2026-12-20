package com.myt.cover.playback

import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.rust.RustCore

/** 收听统计的纯计算规则；不依赖 Android / Compose，便于 JVM 单测。优先走共享 Rust 内核，失败回退 Kotlin。 */
data class ShowListening(
    val showId: String,
    val showName: String,
    val listenedMs: Long,
    val episodesListened: Int,
)

data class ListeningSummary(
    val totalMs: Long,
    val listenedCount: Int,
    val finishedCount: Int,
    val topShows: List<ShowListening>,
)

object StatsRules {
    const val MIN_LISTENED_MS = 5_000L
    const val FINISH_MARGIN_MS = 15_000L

    fun summarize(
        shows: List<Show>,
        episodesByShow: Map<String, List<Episode>>,
        progress: Map<String, Long>,
    ): ListeningSummary = RustCore.statsSummarize(shows, episodesByShow, progress)
        ?: summarizeKotlin(shows, episodesByShow, progress)

    /** 纯 Kotlin 收听汇总（回退与自检参照）。 */
    internal fun summarizeKotlin(
        shows: List<Show>,
        episodesByShow: Map<String, List<Episode>>,
        progress: Map<String, Long>,
    ): ListeningSummary {
        var totalMs = 0L
        var listenedCount = 0
        var finishedCount = 0
        val perShow = ArrayList<ShowListening>()
        shows.forEach { show ->
            var showTotal = 0L
            var showCount = 0
            episodesByShow[show.id].orEmpty().forEach { ep ->
                val duration = ep.durationSec * 1000L
                val raw = progress[ep.id] ?: 0L
                val listened = raw.coerceIn(0L, duration.coerceAtLeast(0L))
                if (listened > 0L) totalMs += listened
                if (listened >= MIN_LISTENED_MS) {
                    listenedCount += 1
                    showCount += 1
                    showTotal += listened
                }
                if (duration > 0L && listened >= duration - FINISH_MARGIN_MS) {
                    finishedCount += 1
                }
            }
            if (showTotal > 0L) {
                perShow += ShowListening(show.id, show.name, showTotal, showCount)
            }
        }
        return ListeningSummary(
            totalMs = totalMs,
            listenedCount = listenedCount,
            finishedCount = finishedCount,
            topShows = perShow.sortedByDescending { it.listenedMs }.take(5),
        )
    }

    /** 汇总的收听时长文案：不足 1 小时显示分钟，以上显示小时 + 分钟。 */
    fun formatListened(totalMs: Long): String =
        RustCore.statsFormatListened(totalMs) ?: formatListenedKotlin(totalMs)

    /** 纯 Kotlin 时长文案（回退与自检参照）。 */
    internal fun formatListenedKotlin(totalMs: Long): String {
        val minutes = (totalMs.coerceAtLeast(0L) + 30_000L) / 60_000L
        if (minutes < 60L) return "$minutes 分钟"
        val hours = minutes / 60L
        val rem = minutes % 60L
        return if (rem == 0L) "$hours 小时" else "$hours 小时 $rem 分钟"
    }
}