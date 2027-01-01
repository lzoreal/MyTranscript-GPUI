package com.myt.cover.data

import com.myt.cover.model.Episode
import com.myt.cover.model.Show

/**
 * 节目详情「完整集数」映射：把节目 RSS 的全量条目并回内置目录的 20 集快照。
 *
 * - 与目录同 GUID 的集沿用目录里的 `id` / 文字稿资产 / 示例标记，进度、下载、收藏与历史不丢；
 * - 其余历史集用 `showId:guid` 生成稳定 id，可被 LibraryResolver 查到并正常播放、下载与加载章节；
 * - 保持 feed 原顺序（新 → 旧），UI 的「最早」芯片再倒序得到升序。
 */
object ShowFeedMapper {
    fun merge(
        show: Show,
        feed: RssFeed,
        existing: List<Episode>,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<Episode> {
        if (feed.items.isEmpty()) return existing
        val prefix = "${show.id}:"
        val existingByGuid = existing.associateBy { it.id.removePrefix(prefix) }
        val result = ArrayList<Episode>(feed.items.size + existing.size)
        val seen = HashSet<String>()

        feed.items.forEach { item ->
            val video = item.videoUrl?.takeIf { it.startsWith("http") }
            val audio = item.audioUrl?.takeIf { it.startsWith("http") } ?: video
            if (audio == null) return@forEach
            val guid = item.guid.trim().ifBlank {
                PodcastRss.stableHash("${item.title}|${item.pubDateMillis}", 12)
            }
            // 外部 RSS 的既有单集 id 由 (guid|title) 哈希而来，沿用同一规则，避免进度/下载记录断链。
            val key = if (show.external) {
                PodcastRss.stableHash("${item.guid}|${item.title}", 12)
            } else {
                guid
            }
            val id = "$prefix$key"
            if (!seen.add(id)) return@forEach
            val cached = existingByGuid[key]
            if (cached != null) {
                result.add(cached)
                return@forEach
            }
            val dateLabel = item.pubDateMillis
                ?.let { PodcastRss.relativeDateLabel(it, nowMillis) }
                ?: "RSS 单集"
            result.add(
                Episode(
                    id = id,
                    showId = show.id,
                    title = item.title.ifBlank { "未命名单集" },
                    dateLabel = dateLabel,
                    durationSec = item.durationSec.coerceAtLeast(0),
                    audioUrl = audio,
                    description = item.description,
                    transcriptUrl = item.transcriptUrl,
                    chapters = item.chapters,
                    chaptersUrl = item.chaptersUrl,
                    chaptersOrigin = if (item.chapters.isNotEmpty()) "节目 RSS" else "",
                    videoUrl = video,
                    external = show.external,
                    persons = item.persons,
                    alternates = item.alternates,
                    pubDateMs = item.pubDateMillis,
                    artworkUrl = item.artworkUrl,
                    explicit = item.explicit,
                    seasonNumber = item.seasonNumber,
                    episodeNumber = item.episodeNumber,
                    episodeType = item.episodeType,
                    link = item.link,
                    descriptionHtml = item.richDescriptionHtml,
                )
            )
        }
        // 目录里有但 feed 已滚掉的条目保留在末尾，避免旧记录突然消失。
        existing.forEach { ep ->
            if (seen.add(ep.id)) result.add(ep)
        }
        return if (result.isEmpty()) existing else result
    }
}