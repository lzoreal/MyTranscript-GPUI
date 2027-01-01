package com.myt.cover.feature.library

import com.myt.cover.model.AppData
import com.myt.cover.model.Chapter
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.playback.PlaybackUiState

/**
 * 目录读取与进度派生：内置目录 + 外部 RSS 源合并、章节覆盖（真实章节优先于 AI 章节）、
 * 单集进度与正在播放判定。纯读模型，缓存合并后的 shows 列表。
 */
class LibraryResolver(
    private val data: () -> AppData?,
    private val externalShows: () -> List<Show>,
    private val externalEpisodesById: () -> Map<String, Episode>,
    private val externalEpisodesByShow: () -> Map<String, List<Episode>>,
    private val chapterStates: () -> Map<String, ChapterLoadState>,
    private val aiChapters: () -> Map<String, List<Chapter>>,
    private val selectedEpisodeId: () -> String?,
    private val playbackState: () -> PlaybackUiState,
    private val progress: () -> Map<String, Long>,
    private val subscriptions: () -> Set<String>,
    private val favorites: () -> Set<String>,
    private val externalFeedUrls: () -> List<String>,
    /** 节目详情按需拉取的完整 RSS 集数（只在打开过详情的节目上存在，优先于目录快照）。 */
    private val fullFeedEpisodesByShow: () -> Map<String, List<Episode>> = { emptyMap() },
    private val fullFeedEpisodesById: () -> Map<String, Episode> = { emptyMap() },
    /** 插件化音源当前会话的合成节目/单集：只按 id 查询，不并入 [shows] 列表。 */
    private val audioPluginShows: () -> List<Show> = { emptyList() },
    private val audioPluginEpisodesById: () -> Map<String, Episode> = { emptyMap() },
    private val audioPluginEpisodesByShow: () -> Map<String, List<Episode>> = { emptyMap() },
) {
    private var showsCacheData: AppData? = null
    private var showsCacheExternal: List<Show>? = null
    private var showsCache: List<Show> = emptyList()

    /** 内置目录 + 外部源合并列表；按底层状态引用缓存，状态未变时反复读取不再每次拼新 List。 */
    val shows: List<Show>
        get() {
            val d = data()
            val ext = externalShows()
            if (d === showsCacheData && ext === showsCacheExternal) return showsCache
            val merged = if (ext.isEmpty()) d?.shows.orEmpty() else d?.shows.orEmpty() + ext
            showsCacheData = d
            showsCacheExternal = ext
            showsCache = merged
            return merged
        }

    fun show(id: String): Show? =
        data()?.showsById?.get(id)
            ?: externalShows().firstOrNull { it.id == id }
            ?: audioPluginShows().firstOrNull { it.id == id }

    fun episodeOrNull(id: String): Episode? =
        data()?.episodesById?.get(id) ?: externalEpisodesById()[id] ?: fullFeedEpisodesById()[id]
            ?: audioPluginEpisodesById()[id]

    fun episode(id: String): Episode? {
        val base = episodeOrNull(id) ?: return null
        val info = chapterStates()[id]
        if (info != null) {
            return base.copy(
                chapters = info.chapters,
                chaptersOrigin = info.origin.ifBlank { base.chaptersOrigin },
            )
        }
        val ai = aiChapters()[id]
        if (!ai.isNullOrEmpty()) {
            return base.copy(
                chapters = ai,
                chaptersOrigin = "Gemini 生成（AI 章节）",
            )
        }
        return base
    }

    fun episodesOf(showId: String): List<Episode> =
        // 内置目录只随包 20 集；打开过详情并拉到完整 RSS 后以完整列表为准。
        fullFeedEpisodesByShow()[showId]
            ?: (data()?.episodesByShow?.get(showId) ?: externalEpisodesByShow()[showId].orEmpty())
            .ifEmpty { audioPluginEpisodesByShow()[showId].orEmpty() }

    fun currentEpisode(): Episode? = selectedEpisodeId()?.let(::episode)
    fun currentShow(): Show? = currentEpisode()?.let { show(it.showId) }
    fun isSubscribed(showId: String): Boolean = showId in subscriptions()
    fun isFavorite(episodeId: String): Boolean = episodeId in favorites()
    fun isExternalFeed(url: String): Boolean = url in externalFeedUrls()

    fun progressMs(episode: Episode): Long {
        val saved = progress()[episode.id] ?: 0L
        val state = playbackState()
        val live = state.currentMediaId == episode.id
        val duration = episode.durationSec * 1000L
        return if (live) {
            when {
                state.ended -> duration
                state.durationMs > 0L -> state.positionMs.coerceIn(0L, duration)
                else -> state.positionMs.coerceIn(0L, duration)
            }
        } else {
            saved.coerceIn(0L, duration)
        }
    }

    fun progressFraction(episode: Episode): Float {
        val duration = episode.durationSec * 1000L
        if (duration <= 0L) return 0f
        return (progressMs(episode).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

    fun isEpisodePlaying(episodeId: String): Boolean {
        val state = playbackState()
        return selectedEpisodeId() == episodeId && state.currentMediaId == episodeId && state.isPlaying
    }
}