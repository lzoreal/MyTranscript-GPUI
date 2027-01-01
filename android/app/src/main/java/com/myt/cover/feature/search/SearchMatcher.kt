package com.myt.cover.feature.search

import com.myt.cover.data.RadioStation
import com.myt.cover.model.Episode
import com.myt.cover.model.Show

/** 本地检索命中（节目 / 单集 / 电台），与 UI 解耦，可在 JVM 单测直接验证。 */
data class LocalSearchResult(
    val shows: List<Show> = emptyList(),
    val episodes: List<Episode> = emptyList(),
    val stations: List<RadioStation> = emptyList(),
)

/**
 * 检索域纯函数：大小写不敏感匹配节目名/主播/分类、单集标题、电台名/标签/国家/城市。
 * 电台按「自建在前、共享目录在后」合并后检索，命中上限与旧 UI 内联实现保持一致。
 */
object SearchMatcher {
    const val EPISODE_LIMIT = 40
    const val RADIO_LIMIT = 40

    fun match(
        shows: List<Show>,
        episodesByShow: Map<String, List<Episode>>,
        radioStations: List<RadioStation>,
        query: String,
        episodeLimit: Int = EPISODE_LIMIT,
        radioLimit: Int = RADIO_LIMIT,
    ): LocalSearchResult {
        val q = query.trim()
        if (q.isEmpty()) return LocalSearchResult()

        val showHits = shows.filter {
            it.name.contains(q, true) || it.host.contains(q, true) || it.cat.contains(q, true)
        }

        val episodeHits = ArrayList<Episode>(episodeLimit.coerceAtLeast(0))
        if (episodeLimit > 0) {
            outer@ for (s in shows) {
                for (ep in episodesByShow[s.id].orEmpty()) {
                    if (ep.title.contains(q, true)) {
                        episodeHits.add(ep)
                        if (episodeHits.size >= episodeLimit) break@outer
                    }
                }
            }
        }

        val stationHits = ArrayList<RadioStation>(radioLimit.coerceAtLeast(0))
        if (radioLimit > 0) {
            val needle = q.lowercase()
            for (s in radioStations) {
                if (stationHits.size >= radioLimit) break
                val hay = "${s.name} ${s.tags} ${s.country} ${s.city}".lowercase()
                if (hay.contains(needle)) stationHits.add(s)
            }
        }
        return LocalSearchResult(showHits, episodeHits, stationHits)
    }
}