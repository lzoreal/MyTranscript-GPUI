package com.myt.cover.feature.library

import com.myt.cover.data.ExternalFeedEntry
import com.myt.cover.model.Chapter
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.data.RssFeed
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class ExternalFeedsControllerTest {

    private val feed = RssFeed("", "", "", "", emptyList())

    private fun show(id: String, name: String, external: Boolean = false, feedUrl: String = "") = Show(
        id = id,
        slug = "slug-$id",
        name = name,
        host = "Host",
        freq = "Weekly",
        cat = "Tech",
        c1 = 1L,
        c2 = 2L,
        mono = "T",
        unread = 0,
        feedUrl = feedUrl,
        external = external,
    )

    private fun episode(id: String, showId: String, title: String = "Ep $id", chaptersUrl: String? = null) = Episode(
        id = id,
        showId = showId,
        title = title,
        dateLabel = "12-21",
        durationSec = 600,
        audioUrl = "https://example.com/$id.mp3",
        chaptersUrl = chaptersUrl,
    )

    private class FakeGateway : ExternalFeedsGateway {
        val feeds = mutableMapOf<String, RssFeed>()
        private val defaultFeed = RssFeed("", "", "", "", emptyList())
        val entries = mutableMapOf<String, ExternalFeedEntry>()
        var loadError: Throwable? = null
        var deleted = mutableListOf<String>()
        var forgotten = mutableListOf<String>()
        var chapters = listOf<Chapter>()
        val invalidatedFeeds = mutableListOf<String>()
        val invalidatedChapters = mutableListOf<String>()
        val chapterLoads = mutableListOf<String>()
        var uriText: String? = null
        val writes = mutableListOf<Pair<String, String>>()
        var loadCount = 0

        override fun loadFeed(url: String, force: Boolean): RssFeed {
            loadCount += 1
            loadError?.let { throw it }
            return feeds[url] ?: defaultFeed
        }
        override fun buildEntry(url: String, feed: RssFeed): ExternalFeedEntry =
            entries[url] ?: ExternalFeedEntry(url = url, show = null, episodes = emptyList())
        override fun deleteFeed(url: String) { deleted += url }
        override fun forgetCover(show: Show) { forgotten += show.id }
        override fun loadChapters(url: String): List<Chapter> {
            chapterLoads += url
            return chapters
        }
        override fun invalidateFeed(url: String) { invalidatedFeeds += url }
        override fun invalidateChapters(url: String) { invalidatedChapters += url }
        override fun readUri(uri: String): String? = uriText
        override fun writeUri(uri: String, text: String) { writes += uri to text }
    }

    private class FakePrefs : ExternalFeedsPrefs {
        override var externalFeeds: List<String> = emptyList()
        override var subscriptions: Set<String> = emptySet()
    }

    private class QueueDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        fun runAll() { while (queue.isNotEmpty()) queue.removeFirst().run() }
    }

    private class InlineDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    private class Harness(queued: Boolean = false) {
        val inline = InlineDispatcher()
        val queue = QueueDispatcher()
        val scope = CoroutineScope(SupervisorJob() + if (queued) queue else inline)
        val gateway = FakeGateway()
        val prefs = FakePrefs()
        val toasts = mutableListOf<String>()
        val states = mutableListOf<ExternalFeedsState>()
        val baseEpisodes = mutableMapOf<String, Episode>()
        var showLookup: (String) -> Show? = { null }
        var allShows: () -> List<Show> = { emptyList() }
        var subs: Set<String> = emptySet()
        var ai = mapOf<String, List<Chapter>>()
        val resetAi = mutableListOf<String>()
        val autoDownloaded = mutableListOf<String>()
        var resumed = 0
        val removedEpisodes = mutableListOf<Set<String>>()
        lateinit var controller: ExternalFeedsController

        init {
            controller = ExternalFeedsController(
                scope = scope,
                gateway = gateway,
                prefs = prefs,
                io = inline,
                baseEpisode = { baseEpisodes[it] },
                showOf = { showLookup(it) },
                shows = { allShows() },
                subscriptions = { subs },
                setSubscriptions = { subs = it },
                aiChapters = { ai },
                resetGeneratedChapters = { resetAi += it },
                onAutoDownloadLatest = { autoDownloaded += it.id },
                resumePendingDownloads = { resumed += 1 },
                onEpisodesRemoved = { removedEpisodes += it },
                toast = { toasts += it },
                onChange = { states += it },
            )
        }
        fun close() = scope.cancel()
    }

    @Test fun restoreSetsUrls() {
        val h = Harness()
        h.controller.restore(listOf("https://a/feed.xml"))
        assertEquals(listOf("https://a/feed.xml"), h.controller.state.urls)
        h.close()
    }

    @Test fun registerExternalFeedLoadsShowEpisodesSubscribesAndAutoDownloads() {
        val h = Harness()
        val s = show("ext:s1", "Ext Show", external = true, feedUrl = "https://a/feed.xml")
        val ep = episode("ext:s1:1", "ext:s1")
        h.gateway.entries["https://a/feed.xml"] = ExternalFeedEntry("https://a/feed.xml", s, listOf(ep), fetchedAt = 99L)
        assertTrue(h.controller.registerExternalFeed("https://a/feed.xml"))
        assertEquals(listOf("https://a/feed.xml"), h.controller.state.urls)
        assertEquals(listOf("https://a/feed.xml"), h.prefs.externalFeeds)
        assertEquals(listOf(s), h.controller.state.shows)
        assertEquals(listOf(ep), h.controller.state.episodesByShow["ext:s1"])
        assertEquals(ep, h.controller.state.episodesById[ep.id])
        val fs = h.controller.state.feedStates["https://a/feed.xml"]!!
        assertEquals("Ext Show", fs.showName)
        assertEquals(1, fs.episodeCount)
        assertEquals(99L, fs.fetchedAt)
        assertFalse(fs.loading)
        assertEquals(setOf("ext:s1"), h.subs)
        assertEquals(listOf(ep.id), h.autoDownloaded)
        assertEquals(1, h.resumed)
        assertTrue(h.controller.registerExternalFeed("https://a/feed.xml").not())
        assertEquals(1, h.controller.state.urls.size)
        h.close()
    }

    @Test fun loadFeedFailureSetsErrorAndNotifyToast() {
        val h = Harness()
        h.gateway.loadError = IllegalStateException("offline")
        h.controller.restore(listOf("https://a/feed.xml"))
        h.controller.loadFeed("https://a/feed.xml", force = true, notify = true)
        val fs = h.controller.state.feedStates["https://a/feed.xml"]!!
        assertFalse(fs.loading)
        assertEquals("offline", fs.error)
        assertEquals("刷新失败：offline", h.toasts.last())
        h.close()
    }

    @Test fun addExternalFeedValidatesAndNormalizes() {
        val h = Harness()
        assertFalse(h.controller.addExternalFeed("ftp://bad"))
        assertEquals("请输入有效的 RSS 地址（http/https）", h.toasts.last())
        assertTrue(h.controller.addExternalFeed("https://example.com/feed.xml"))
        assertEquals("已添加外部 RSS：example.com", h.toasts.last())
        assertTrue(h.controller.state.urls.contains("https://example.com/feed.xml"))
        assertFalse(h.controller.addExternalFeed("https://example.com/feed.xml"))
        assertEquals("这个 RSS 源已经在列表里了", h.toasts.last())
        h.close()
    }

    @Test fun removeExternalFeedClearsStateSubscriptionAndDeletesFiles() {
        val h = Harness()
        val url = "https://a/feed.xml"
        val showId = h.controller.externalShowId(url)
        val s = show(showId, "Ext Show", external = true, feedUrl = url)
        val ep = episode("$showId:1", showId)
        h.gateway.entries[url] = ExternalFeedEntry(url, s, listOf(ep))
        h.controller.registerExternalFeed(url)
        h.subs = h.subs + showId
        h.controller.removeExternalFeed(url)
        assertTrue(h.controller.state.urls.isEmpty())
        assertTrue(h.controller.state.shows.isEmpty())
        assertTrue(h.controller.state.episodesByShow.isEmpty())
        assertTrue(h.controller.state.feedStates.isEmpty())
        assertFalse(showId in h.subs)
        assertEquals(listOf(url), h.gateway.deleted)
        assertEquals(listOf(showId), h.gateway.forgotten)
        assertEquals(listOf(setOf(ep.id)), h.removedEpisodes)
        assertEquals("已移除外部 RSS：a", h.toasts.last())
        h.close()
    }

    @Test fun ensureChaptersPrefersInlineThenAiThenUrl() {
        val h = Harness()
        val inline = episode("e1", "s1").copy(chapters = listOf(Chapter("Intro", 0)), chaptersOrigin = "RSS")
        h.baseEpisodes["e1"] = inline
        h.controller.ensureChapters("e1")
        assertEquals(listOf("Intro"), h.controller.state.chapters["e1"]!!.chapters.map { it.title })
        assertEquals("RSS", h.controller.state.chapters["e1"]!!.origin)
        assertTrue(h.controller.chaptersChecked("e1"))

        h.baseEpisodes["e2"] = episode("e2", "s1")
        h.ai = mapOf("e2" to listOf(Chapter("AI", 5)))
        h.controller.ensureChapters("e2")
        assertEquals("Gemini 生成（AI 章节）", h.controller.state.chapters["e2"]!!.origin)
        assertEquals(listOf("AI"), h.controller.state.chapters["e2"]!!.chapters.map { it.title })
        h.close()
    }

    @Test fun ensureChaptersLoadsRemoteChaptersAndReportsError() {
        val h = Harness()
        h.baseEpisodes["e1"] = episode("e1", "s1", chaptersUrl = "https://a/chapters.json")
        h.gateway.chapters = listOf(Chapter("One", 0), Chapter("Two", 60))
        h.controller.ensureChapters("e1")
        assertEquals(listOf("https://a/chapters.json"), h.gateway.chapterLoads)
        assertEquals(2, h.controller.state.chapters["e1"]!!.chapters.size)
        assertFalse(h.controller.state.chapters["e1"]!!.loading)

        h.baseEpisodes["e2"] = episode("e2", "s1", chaptersUrl = "https://a/broken.json")
        val g = object : ExternalFeedsGateway by h.gateway {
            override fun loadChapters(url: String): List<Chapter> = throw IllegalStateException("bad json")
        }
        val c = ExternalFeedsController(
            scope = h.scope, gateway = g, prefs = h.prefs, io = h.inline,
            baseEpisode = { h.baseEpisodes[it] }, showOf = { null }, shows = { emptyList() },
            subscriptions = { h.subs }, setSubscriptions = { h.subs = it },
            aiChapters = { h.ai }, resetGeneratedChapters = {}, onAutoDownloadLatest = {},
            resumePendingDownloads = {}, onEpisodesRemoved = {}, toast = {}, onChange = {},
        )
        c.ensureChapters("e2")
        val st = c.state.chapters["e2"]!!
        assertEquals("章节加载失败", st.origin)
        assertEquals("bad json", st.error)
        assertTrue(st.checked)
        h.close()
    }

    @Test fun refreshChaptersResetsAiAndInvalidatesCaches() {
        val h = Harness()
        val base = episode("e1", "s1", chaptersUrl = "https://a/chapters.json")
        h.baseEpisodes["e1"] = base
        h.gateway.chapters = listOf(Chapter("Fresh", 0))
        h.controller.refreshChapters("e1")
        assertEquals(listOf("e1"), h.resetAi)
        assertEquals(listOf("https://a/chapters.json"), h.gateway.invalidatedChapters)
        assertEquals(listOf("Fresh"), h.controller.state.chapters["e1"]!!.chapters.map { it.title })
        h.close()
    }

    @Test fun exportOpmlFiltersSubscribedBuiltinFeeds() {
        val h = Harness()
        val builtin = show("s1", "Builtin", feedUrl = "https://builtin/feed.xml")
        val notSubscribed = show("s2", "Other", feedUrl = "https://other/feed.xml")
        val ext = show("ext:1", "Ext", external = true, feedUrl = "https://ext/feed.xml")
        h.allShows = { listOf(builtin, notSubscribed, ext) }
        h.subs = setOf("s1", "ext:1")
        val xml = h.controller.exportOpml()
        assertTrue(xml.contains("https://builtin/feed.xml"))
        assertTrue(xml.contains("https://ext/feed.xml"))
        assertFalse(xml.contains("https://other/feed.xml"))
        assertTrue(xml.contains("https://lzoreal.github.io/MyTranscript/"))
        h.close()
    }

    @Test fun applyImportedOpmlMatchesBuiltinAndRegistersExternal() {
        val h = Harness()
        val builtin = show("s1", "Builtin", feedUrl = "https://builtin/feed.xml")
        h.allShows = { listOf(builtin) }
        val xml = """
            <opml version="2.0"><head><title>T</title></head><body>
              <outline text="Builtin" title="Builtin" type="rss" xmlUrl="https://builtin/feed.xml" />
              <outline text="Ext" title="Ext" type="rss" xmlUrl="https://example.com/feed.xml" />
              <outline text="Bad" title="Bad" type="rss" xmlUrl="ftp://bad" />
            </body></opml>
        """.trimIndent()
        val msg = h.controller.applyImportedOpml(xml)
        assertEquals(setOf("s1"), h.subs)
        assertEquals(setOf("https://example.com/feed.xml"), h.controller.state.urls.toSet())
        assertTrue(msg.startsWith("OPML：3 个源，匹配 1 个内置节目，新增订阅 1 个"))
        assertTrue(msg.contains("1 个外部 RSS 已开始抓取"))
        h.close()
    }

    @Test fun applyImportedOpmlEmptyThrows() {
        val h = Harness()
        try {
            h.controller.applyImportedOpml("<opml><body/></opml>")
            throw AssertionError("expected failure")
        } catch (e: IllegalArgumentException) {
            assertEquals("没有找到带 xmlUrl 的订阅源", e.message)
        }
        h.close()
    }

    @Test fun opmlUriImportAndExportUseGateway() {
        val h = Harness()
        h.subs = setOf("s1")
        h.controller.exportOpmlToUri("content://out")
        assertEquals("content://out", h.gateway.writes.single().first)
        assertTrue(h.gateway.writes.single().second.contains("<opml"))
        assertEquals("已导出 OPML（1 个订阅）", h.toasts.last())

        h.gateway.uriText = null
        h.controller.importOpmlFromUri("content://in")
        assertEquals("OPML 导入失败：无法读取所选文件", h.toasts.last())

        h.gateway.uriText = "<opml><body/></opml>"
        h.controller.importOpmlFromUri("content://in")
        assertEquals("OPML 导入失败：没有找到带 xmlUrl 的订阅源", h.toasts.last())
        h.close()
    }

    @Test fun cancelAllStopsInflightFeedLoad() {
        val h = Harness(queued = true)
        h.controller.restore(listOf("https://a/feed.xml"))
        h.controller.loadFeed("https://a/feed.xml", force = true, notify = false)
        assertTrue(h.controller.state.feedStates["https://a/feed.xml"]!!.loading)
        h.controller.cancelAll()
        h.queue.runAll()
        assertEquals(0, h.gateway.loadCount)
        h.close()
    }
}