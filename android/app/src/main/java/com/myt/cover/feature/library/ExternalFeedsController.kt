package com.myt.cover.feature.library

import com.myt.cover.data.ExternalFeedEntry
import com.myt.cover.data.ExternalFeedMapper
import com.myt.cover.data.OpmlCodec
import com.myt.cover.data.OpmlFeed
import com.myt.cover.data.PodcastRss
import com.myt.cover.data.RssFeed
import com.myt.cover.model.Chapter
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

/** 外部 RSS 源加载态（设置页展示源名、集数、错误）。 */
data class ExternalFeedState(
    val url: String,
    val loading: Boolean = false,
    val error: String? = null,
    val showName: String = "",
    val episodeCount: Int = 0,
    val fetchedAt: Long = 0L,
)

/** 单集章节加载态（RSS 内联 / Podcast Chapters JSON / AI）。 */
data class ChapterLoadState(
    val chapters: List<Chapter> = emptyList(),
    val origin: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val checked: Boolean = false,
)

/** 外部 RSS 源、真实章节与 OPML 的完整状态。 */
data class ExternalFeedsState(
    val urls: List<String> = emptyList(),
    val feedStates: Map<String, ExternalFeedState> = emptyMap(),
    val shows: List<Show> = emptyList(),
    val episodesByShow: Map<String, List<Episode>> = emptyMap(),
    val episodesById: Map<String, Episode> = emptyMap(),
    val chapters: Map<String, ChapterLoadState> = emptyMap(),
)

interface ExternalFeedsPrefs {
    var externalFeeds: List<String>
    var subscriptions: Set<String>
}

/** 外部 RSS / 章节平台端口：仓库读写、封面遗忘与 SAF 文本文件。 */
interface ExternalFeedsGateway {
    fun loadFeed(url: String, force: Boolean): RssFeed
    fun buildEntry(url: String, feed: RssFeed): ExternalFeedEntry
    fun deleteFeed(url: String)
    fun forgetCover(show: Show)
    fun loadChapters(url: String): List<Chapter>
    fun invalidateFeed(url: String)
    fun invalidateChapters(url: String)
    fun readUri(uri: String): String?
    fun writeUri(uri: String, text: String)
}

/**
 * 外部 RSS 与章节控制器：
 * - 外部源增删/加载/刷新、章节按 RSS 或 Podcast Chapters JSON 懒加载、OPML 导入导出。
 * - 订阅集合与当前选中单集通过回调交还 VM；AI 章节由 aiChapters / resetGeneratedChapters 端口协作。
 */
class ExternalFeedsController(
    private val scope: CoroutineScope,
    private val gateway: ExternalFeedsGateway,
    private val prefs: ExternalFeedsPrefs,
    private val io: CoroutineDispatcher,
    private val baseEpisode: (String) -> Episode?,
    private val showOf: (String) -> Show?,
    private val shows: () -> List<Show>,
    private val subscriptions: () -> Set<String>,
    private val setSubscriptions: (Set<String>) -> Unit,
    private val aiChapters: () -> Map<String, List<Chapter>>,
    private val resetGeneratedChapters: (String) -> Unit,
    private val onAutoDownloadLatest: (Episode) -> Unit,
    private val resumePendingDownloads: suspend () -> Unit,
    private val onEpisodesRemoved: (Set<String>) -> Unit,
    private val toast: (String) -> Unit,
    private val onChange: (ExternalFeedsState) -> Unit,
    initial: ExternalFeedsState = ExternalFeedsState(),
    /** 刷新发现该节目此前没有的新单集（首次加载不算）；用于新单集通知。 */
    private val onNewEpisodes: (Show, List<Episode>) -> Unit = { _, _ -> },
) {
    var state: ExternalFeedsState = initial
        private set
    private val feedJobs = HashMap<String, Job>()
    private val chapterJobs = HashMap<String, Job>()

    private fun emit(next: ExternalFeedsState) {
        state = next
        onChange(next)
    }

    /** 启动 IO 阶段读完偏好后贴入已保存的外部源列表。 */
    fun restore(urls: List<String>) {
        emit(state.copy(urls = urls))
    }

    fun externalShowId(url: String): String = "ext:${PodcastRss.stableHash(url, 10)}"

    fun refreshExternalFeed(url: String) {
        loadFeed(url, force = true, notify = true)
    }

    fun registerExternalFeed(normalized: String): Boolean {
        if (normalized in state.urls) return false
        emit(state.copy(urls = state.urls + normalized))
        prefs.externalFeeds = state.urls
        loadFeed(normalized, force = false, notify = false)
        return true
    }

    fun addExternalFeed(raw: String): Boolean {
        val normalized = ExternalFeedMapper.normalizeUrl(raw)
        if (normalized == null) {
            toast("请输入有效的 RSS 地址（http/https）")
            return false
        }
        if (!registerExternalFeed(normalized)) {
            toast("这个 RSS 源已经在列表里了")
            return false
        }
        toast("已添加外部 RSS：${PodcastRss.hostOf(normalized)}")
        return true
    }

    fun removeExternalFeed(url: String) {
        feedJobs.remove(url)?.cancel()
        val showId = externalShowId(url)
        val removedShow = state.shows.firstOrNull { it.id == showId }
        scope.launch {
            withContext(io) {
                gateway.deleteFeed(url)
                removedShow?.let { gateway.forgetCover(it) }
            }
        }
        val removedEps = state.episodesByShow[showId].orEmpty().map { it.id }.toSet()
        emit(
            state.copy(
                shows = state.shows.filterNot { it.id == showId },
                episodesByShow = state.episodesByShow - showId,
                episodesById = state.episodesById.filterKeys { it !in removedEps },
                chapters = state.chapters.filterKeys { it !in removedEps },
                feedStates = state.feedStates - url,
                urls = state.urls - url,
            )
        )
        prefs.externalFeeds = state.urls
        if (showId in subscriptions()) {
            setSubscriptions(subscriptions() - showId)
            prefs.subscriptions = subscriptions()
        }
        if (removedEps.isNotEmpty()) onEpisodesRemoved(removedEps)
        toast("已移除外部 RSS：${PodcastRss.hostOf(url)}")
    }

    fun loadFeed(url: String, force: Boolean, notify: Boolean) {
        val current = state.feedStates[url] ?: ExternalFeedState(url)
        if (!notify && current.loading) return
        emit(state.copy(feedStates = state.feedStates + (url to current.copy(loading = true, error = null))))
        feedJobs[url]?.cancel()
        val job = scope.launch {
            val result = runCatching {
                withContext(io) {
                    val feed = gateway.loadFeed(url, force)
                    val entry = gateway.buildEntry(url, feed)
                    if (entry.episodes.isEmpty()) throw IOException("RSS 中未找到可播放的音频或视频单集")
                    entry
                }
            }
            result.onSuccess { entry ->
                val show = entry.show ?: return@onSuccess
                val eps = entry.episodes
                val oldIds = state.episodesById.keys.filter { it.startsWith("${show.id}:") }.toSet()
                val previousEps = state.episodesByShow[show.id]
                val previousIds = previousEps?.map { it.id }?.toSet().orEmpty()
                emit(
                    state.copy(
                        shows = state.shows.filterNot { it.id == show.id } + show,
                        episodesByShow = state.episodesByShow + (show.id to eps),
                        episodesById = state.episodesById.filterKeys { it !in oldIds } + eps.associateBy { it.id },
                        chapters = state.chapters.filterKeys { it !in oldIds },
                        feedStates = state.feedStates + (url to ExternalFeedState(
                            url = url,
                            loading = false,
                            error = null,
                            showName = show.name,
                            episodeCount = eps.size,
                            fetchedAt = entry.fetchedAt,
                        )),
                    )
                )
                if (show.id !in subscriptions()) {
                    setSubscriptions(subscriptions() + show.id)
                    prefs.subscriptions = subscriptions()
                }
                if (notify) toast("已刷新：${show.name} · ${eps.size} 集")
                if (previousEps != null) {
                    val fresh = eps.filter { it.id !in previousIds }
                    if (fresh.isNotEmpty()) onNewEpisodes(show, fresh)
                }
                eps.firstOrNull()?.let { onAutoDownloadLatest(it) }
                resumePendingDownloads()
            }.onFailure { error ->
                if (error is CancellationException) return@onFailure
                val message = error.message ?: error.javaClass.simpleName
                emit(
                    state.copy(
                        feedStates = state.feedStates + (url to current.copy(loading = false, error = message)),
                    )
                )
                if (notify) toast("刷新失败：$message")
            }
        }
        feedJobs[url] = job
    }

    // ---------- 章节 ----------
    fun chaptersLoading(episodeId: String): Boolean = state.chapters[episodeId]?.loading == true

    fun chaptersChecked(episodeId: String): Boolean = state.chapters[episodeId]?.checked == true

    fun chapterError(episodeId: String): String? = state.chapters[episodeId]?.error

    /** AI 生成章节成功后写入同一章节状态表。 */
    fun putChapters(episodeId: String, loadState: ChapterLoadState) {
        emit(state.copy(chapters = state.chapters + (episodeId to loadState)))
    }

    /** AI 生成章节前取消该集 RSS 章节加载任务。 */
    fun cancelChapterLoad(episodeId: String) {
        chapterJobs.remove(episodeId)?.cancel()
    }

    fun refreshChapters(episodeId: String) {
        chapterJobs.remove(episodeId)?.cancel()
        resetGeneratedChapters(episodeId)
        val base = baseEpisode(episodeId) ?: return
        emit(state.copy(chapters = state.chapters - episodeId))
        val shown = showOf(base.showId)
        val feedUrlToInvalidate = shown?.feedUrl?.takeIf { base.chaptersUrl.isNullOrBlank() && it.isNotBlank() }
        val chaptersUrlToInvalidate = base.chaptersUrl?.takeIf { it.isNotBlank() }
        if (feedUrlToInvalidate != null || chaptersUrlToInvalidate != null) {
            scope.launch {
                withContext(io) {
                    if (feedUrlToInvalidate != null) gateway.invalidateFeed(feedUrlToInvalidate)
                    if (chaptersUrlToInvalidate != null) gateway.invalidateChapters(chaptersUrlToInvalidate)
                }
                ensureChapters(episodeId)
            }
        } else {
            ensureChapters(episodeId)
        }
    }

    fun ensureChapters(episodeId: String) {
        val base = baseEpisode(episodeId) ?: return
        val load = state.chapters[episodeId]
        if (load?.checked == true || load?.loading == true) return
        val savedAi = aiChapters()[episodeId]
        if (!savedAi.isNullOrEmpty()) {
            putChapters(
                episodeId,
                ChapterLoadState(
                    chapters = savedAi,
                    origin = "Gemini 生成（AI 章节）",
                    checked = true,
                )
            )
            return
        }
        if (base.chapters.isNotEmpty()) {
            putChapters(
                episodeId,
                ChapterLoadState(
                    chapters = base.chapters,
                    origin = base.chaptersOrigin.ifBlank { "节目 RSS 内联章节" },
                    checked = true,
                )
            )
            return
        }
        val shown = showOf(base.showId)
        val chaptersUrl = base.chaptersUrl
        if (chaptersUrl.isNullOrBlank() && (shown == null || shown.feedUrl.isBlank())) {
            putChapters(
                episodeId,
                ChapterLoadState(
                    origin = "该单集没有 RSS 章节来源",
                    checked = true,
                )
            )
            return
        }
        putChapters(episodeId, ChapterLoadState(loading = true))
        val job = scope.launch {
            val result = runCatching {
                withContext(io) {
                    if (!chaptersUrl.isNullOrBlank()) {
                        val list = gateway.loadChapters(chaptersUrl)
                        ChapterLoadState(
                            chapters = list,
                            origin = "Podcast Chapters JSON（RSS 链接）",
                            checked = true,
                        )
                    } else {
                        val feed = gateway.loadFeed(shown!!.feedUrl, false)
                        val item = matchFeedItem(base, feed)
                            ?: throw IOException("节目 RSS 中未找到本集（可能已滚出 feed 或标题有改动）")
                        when {
                            item.chapters.isNotEmpty() -> ChapterLoadState(
                                chapters = item.chapters,
                                origin = "节目 RSS 内联章节（psc:chapter）",
                                checked = true,
                            )
                            !item.chaptersUrl.isNullOrBlank() -> {
                                val list = gateway.loadChapters(item.chaptersUrl!!)
                                ChapterLoadState(
                                    chapters = list,
                                    origin = "Podcast Chapters JSON（RSS 链接）",
                                    checked = true,
                                )
                            }
                            else -> ChapterLoadState(
                                chapters = emptyList(),
                                origin = "该集 RSS 未提供章节数据",
                                checked = true,
                            )
                        }
                    }
                }
            }
            if (state.chapters[episodeId]?.loading != true) return@launch
            result.onSuccess { putChapters(episodeId, it) }
                .onFailure { error ->
                    if (error is CancellationException) return@onFailure
                    putChapters(
                        episodeId,
                        ChapterLoadState(
                            origin = "章节加载失败",
                            error = error.message ?: error.javaClass.simpleName,
                            checked = true,
                        )
                    )
                }
        }
        chapterJobs[episodeId] = job
    }

    private fun matchFeedItem(base: Episode, feed: RssFeed): com.myt.cover.data.RssItem? {
        val catalogId = base.id.removePrefix("${base.showId}:")
        feed.items.firstOrNull { it.guid == catalogId }?.let { return it }
        val wanted = normalizeTitle(base.title)
        return feed.items.firstOrNull { normalizeTitle(it.title) == wanted }
    }

    private fun normalizeTitle(text: String): String =
        text.lowercase(Locale.US).replace(Regex("[^a-z0-9\\u4e00-\\u9fff]+"), "")

    // ---------- OPML ----------
    fun exportOpml(): String {
        val feeds = shows().filter { it.id in subscriptions() && it.feedUrl.isNotBlank() }
            .map {
                OpmlFeed(
                    title = it.name,
                    xmlUrl = it.feedUrl,
                    htmlUrl = if (it.external) "" else "https://lzoreal.github.io/MyTranscript/",
                )
            }
        return OpmlCodec.build("MyTranscript 订阅", feeds)
    }

    fun applyImportedOpml(xml: String): String {
        val feeds = OpmlCodec.parse(xml)
        if (feeds.isEmpty()) throw IllegalArgumentException("没有找到带 xmlUrl 的订阅源")
        fun matchedShow(feed: OpmlFeed) = shows().firstOrNull { s ->
            !s.external && (
                (s.feedUrl.isNotBlank() && feed.xmlUrl.equals(s.feedUrl, ignoreCase = true)) ||
                    feed.title.equals(s.name, ignoreCase = true) ||
                    (s.slug != null && feed.xmlUrl.contains("/${s.slug}/feed.xml", ignoreCase = true))
                )
        }
        val matchedIds = feeds.mapNotNull { matchedShow(it)?.id }.toSet()
        val added = matchedIds - subscriptions()
        setSubscriptions(subscriptions() + matchedIds)
        prefs.subscriptions = subscriptions()
        var externalAdded = 0
        var invalid = 0
        feeds.filter { matchedShow(it) == null }.forEach { feed ->
            val normalized = ExternalFeedMapper.normalizeUrl(feed.xmlUrl)
            if (normalized == null) {
                invalid++
            } else if (registerExternalFeed(normalized)) {
                externalAdded++
            }
        }
        return "OPML：${feeds.size} 个源，匹配 ${matchedIds.size} 个内置节目，新增订阅 ${added.size} 个" +
            if (externalAdded > 0) " · $externalAdded 个外部 RSS 已开始抓取" else "" +
                if (invalid > 0) " · $invalid 个无效地址已跳过" else ""
    }

    fun exportOpmlToUri(uri: String) {
        scope.launch {
            val ok = withContext(io) {
                runCatching {
                    val payload = exportOpml()
                    gateway.writeUri(uri, payload)
                }.isSuccess
            }
            toast(if (ok) "已导出 OPML（${subscriptions().size} 个订阅）" else "OPML 导出失败")
        }
    }

    fun importOpmlFromUri(uri: String) {
        scope.launch {
            val text = withContext(io) { runCatching { gateway.readUri(uri) }.getOrNull() }
            if (text == null) {
                toast("OPML 导入失败：无法读取所选文件")
                return@launch
            }
            runCatching { applyImportedOpml(text) }
                .onSuccess { toast(it) }
                .onFailure { toast("OPML 导入失败：${it.message ?: "文件格式不正确"}") }
        }
    }

    fun cancelAll() {
        feedJobs.values.forEach { it.cancel() }
        feedJobs.clear()
        chapterJobs.values.forEach { it.cancel() }
        chapterJobs.clear()
    }
}