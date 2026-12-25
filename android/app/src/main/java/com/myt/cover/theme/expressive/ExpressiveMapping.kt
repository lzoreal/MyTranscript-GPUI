package com.myt.cover.theme.expressive

import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.model.TranscriptLine

/**
 * 领域模型 → 表现力主题状态 的纯映射（桥接层与单测共用；不碰 Android、不碰 ViewModel）。
 * 迁移时这一层决定"既有数据如何变成主题要的形状"：全部是纯函数，可单测、可回退。
 */
object ExpressiveMapping {
    private val HASH_NO = Regex("""#(\d{1,4})""")
    private val EPISODE_NO = Regex("""Episode\s+(\d{1,4})""", RegexOption.IGNORE_CASE)
    private val LEAD_NO = Regex("""^(\d{1,4})\.\s""")

    /** 期号标签：`#269` / `Episode 312` / `723. 标题` → `#312` / `#723`；无期号返回空串。 */
    fun episodeNumberLabel(title: String): String {
        HASH_NO.find(title)?.groupValues?.get(1)?.let { return "#$it" }
        EPISODE_NO.find(title)?.groupValues?.get(1)?.let { return "#$it" }
        LEAD_NO.find(title)?.groupValues?.get(1)?.let { return "#$it" }
        return ""
    }

    /**
     * 单集 → 主题条目。
     * `isNew`：该集是收件箱里的未读新单集（与首页「新」角标同源，取 `AppViewModel.inboxItems()` − `inboxReadIds`），
     * 不再是静态 `Show.unread` 种子字段。
     */
    fun toExEpisode(
        show: Show,
        episode: Episode,
        isFavorite: Boolean,
        isDownloaded: Boolean,
        isNew: Boolean = false,
    ): ExEpisode = ExEpisode(
        show = show,
        episode = episode,
        numberLabel = episodeNumberLabel(episode.title),
        isNew = isNew,
        isFavorite = isFavorite,
        isDownloaded = isDownloaded,
        chapters = episode.chapters,
    )

    /** 全部节目 × 全部单集 → 主题条目列表（保持原顺序；收藏 / 下载 / 未读新集取自主设置里的实时集合）。 */
    fun episodes(
        shows: List<Show>,
        episodesOf: (String) -> List<Episode>,
        favorites: Set<String>,
        downloaded: Set<String>,
        newIds: Set<String> = emptySet(),
    ): List<ExEpisode> = shows.flatMap { show ->
        episodesOf(show.id).map { ep ->
            toExEpisode(show, ep, ep.id in favorites, ep.id in downloaded, ep.id in newIds)
        }
    }

    /** App 的睡眠 key（off / 15 / 30 / 60 / end）→ 主题显示文案；`off` 与未知值返回 null（未开启）。 */
    fun sleepLabelFromKey(key: String): String? = when (key) {
        "15" -> "15 分钟"
        "30" -> "30 分钟"
        "60" -> "1 小时"
        "end" -> "播完本集"
        else -> null
    }

    /** 主题的「睡眠定时」按钮按 App 真实档位循环：off → 15 → 30 → 60 → end → off。 */
    fun nextSleepKey(current: String): String = when (current) {
        "off", "" -> "15"
        "15" -> "30"
        "30" -> "60"
        "60" -> "end"
        else -> "off"
    }

    /**
     * 队列里的相邻可播集：当前集在 [ids] 中时，沿 [delta]（+1 下一集 / -1 上一集）找最近一个 [playable] 的条目；
     * 当前集不在队列里、队列到头或方向上没有可播条目时返回 null（调用方退回本节目内切集）。
     */
    fun queueNeighbor(
        ids: List<String>,
        currentId: String?,
        delta: Int,
        playable: (String) -> Boolean = { true },
    ): String? {
        if (currentId == null || delta == 0) return null
        val start = ids.indexOf(currentId)
        if (start < 0) return null
        var i = start + delta
        while (i in ids.indices) {
            val id = ids[i]
            if (id != currentId && playable(id)) return id
            i += delta
        }
        return null
    }

    /** 倍速在 App 的档位表里循环，当前值不在表内时回落到第一档。 */
    fun nextSpeedIn(options: List<Float>, current: Float): Float {
        if (options.isEmpty()) return current
        val i = options.indexOfFirst { kotlin.math.abs(it - current) < 0.005f }
        return options[(i + 1) % options.size]
    }

    /** 领域文字稿行 → 主题行。领域模型暂无拼音（ro）字段，留空后 UI 自动不渲染该行。 */
    fun transcript(lines: List<TranscriptLine>): List<ExTranscriptLine> = lines.map {
        ExTranscriptLine(
            startSec = it.startSec,
            endSec = it.endSec,
            en = it.en,
            zh = it.zh,
            words = it.words,
        )
    }
}