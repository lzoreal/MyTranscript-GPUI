package com.myt.cover.feature.charts

import androidx.compose.ui.graphics.ImageBitmap
import com.myt.cover.data.ChartEntry
import com.myt.cover.data.OnlinePodcastHit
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

class ChartsControllerTest {

    private val entry = ChartEntry(
        appleId = "123",
        name = "Test Show",
        artist = "Host",
        genre = "Tech",
        artworkUrl = "https://example.com/a.jpg",
        link = "https://example.com",
    )

    private val hit = OnlinePodcastHit(
        appleId = "456",
        name = "Online Show",
        artist = "Host",
        feedUrl = "https://example.com/online.xml",
        artworkUrl = "https://example.com/b.jpg",
        genre = "Tech",
    )

    private class FakeGateway : ChartsGateway {
        var fetched = listOf<ChartEntry>()
        var fetchError: Throwable? = null
        var lookup = "https://example.com/feed.xml"
        var lookupError: Throwable? = null
        val regions = mutableListOf<String>()
        val lookups = mutableListOf<String>()
        val queries = mutableListOf<String>()
        var onlineResults = listOf<OnlinePodcastHit>()
        var onlineError: Throwable? = null

        override suspend fun fetch(region: String, tab: String, force: Boolean): List<ChartEntry> {
            regions += "$region|$tab|$force"
            fetchError?.let { throw it }
            return fetched
        }
        override suspend fun lookupFeedUrl(appleId: String): String {
            lookups += appleId
            lookupError?.let { throw it }
            return lookup
        }
        override suspend fun searchOnline(term: String): List<OnlinePodcastHit> {
            queries += term
            onlineError?.let { throw it }
            return onlineResults
        }
        override suspend fun artwork(url: String): ImageBitmap? = null
    }

    private class FakePrefs : ChartsPrefs {
        override var chartFeedMap: Map<String, String> = emptyMap()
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
        val states = mutableListOf<ChartsState>()
        val registered = mutableListOf<String>()
        var registeredFeeds: Set<String> = emptySet()
        var registeredResult = true
        var subscribedName: String? = null
        val controller = ChartsController(
            scope = scope,
            gateway = gateway,
            prefs = prefs,
            isRegisteredFeed = { it in registeredFeeds },
            registerFeed = { feed ->
                registered += feed
                if (registeredResult) registeredFeeds = registeredFeeds + feed
                registeredResult
            },
            hasSubscribedShowNamed = { name -> subscribedName?.equals(name, ignoreCase = true) == true },
            toast = { toasts += it },
            onChange = { states += it },
        )
        fun close() = scope.cancel()
    }

    @Test fun restorePutsFeedMapIntoState() {
        val h = Harness()
        h.controller.restore(mapOf("123" to "https://feed"))
        assertEquals(mapOf("123" to "https://feed"), h.controller.state.feedMap)
        h.close()
    }

    @Test fun loadChartSuccessSetsEntriesAndClearsLoading() {
        val h = Harness()
        h.gateway.fetched = listOf(entry)
        h.controller.loadChart("中国大陆", "科技")
        assertEquals(listOf("中国大陆|科技|false"), h.gateway.regions)
        assertEquals(listOf(entry), h.controller.state.entries)
        assertEquals("中国大陆", h.controller.state.region)
        assertEquals("科技", h.controller.state.tab)
        assertFalse(h.controller.state.loading)
        assertNull(h.controller.state.error)
        assertTrue(h.states.any { it.loading })
        h.close()
    }

    @Test fun loadChartCachesSameRegionAndTabUntilForced() {
        val h = Harness()
        h.gateway.fetched = listOf(entry)
        h.controller.loadChart()
        h.controller.loadChart()
        assertEquals(1, h.gateway.regions.size)
        h.controller.loadChart(force = true)
        assertEquals(2, h.gateway.regions.size)
        h.controller.selectChartRegion("日本")
        h.controller.selectChartTab("总榜")
        assertEquals(3, h.gateway.regions.size)
        assertEquals("日本", h.controller.state.region)
        h.close()
    }

    @Test fun emptyChartReturnsError() {
        val h = Harness()
        h.gateway.fetched = emptyList()
        h.controller.loadChart()
        assertTrue(h.controller.state.entries.isEmpty())
        assertEquals("榜单返回为空", h.controller.state.error)
        assertFalse(h.controller.state.loading)
        h.close()
    }

    @Test fun chartFailureClearsEntriesAndShowsMessage() {
        val h = Harness()
        h.gateway.fetchError = IllegalStateException("offline")
        h.controller.loadChart()
        assertTrue(h.controller.state.entries.isEmpty())
        assertEquals("offline", h.controller.state.error)
        assertFalse(h.controller.state.loading)
        h.close()
    }

    @Test fun isChartSubscribedUsesFeedMappingOrExternalShowName() {
        val h = Harness()
        h.controller.restore(mapOf("123" to "https://feed"))
        assertFalse(h.controller.isChartSubscribed(entry))
        h.registeredFeeds = setOf("https://feed")
        assertTrue(h.controller.isChartSubscribed(entry))
        h.registeredFeeds = emptySet()
        h.subscribedName = "test show"
        assertTrue(h.controller.isChartSubscribed(entry))
        h.close()
    }

    @Test fun subscribeAlreadyRegisteredShowsToastWithoutLookup() {
        val h = Harness()
        h.controller.restore(mapOf("123" to "https://feed"))
        h.registeredFeeds = setOf("https://feed")
        h.controller.subscribeChartEntry(entry)
        assertTrue(h.gateway.lookups.isEmpty())
        assertEquals(listOf("已订阅：Test Show"), h.toasts)
        h.close()
    }

    @Test fun subscribeLookupSuccessRegistersAndPersistsMap() {
        val h = Harness()
        h.gateway.lookup = "https://example.com/feed.xml"
        h.controller.subscribeChartEntry(entry)
        assertEquals(listOf("123"), h.gateway.lookups)
        assertEquals(listOf("https://example.com/feed.xml"), h.registered)
        assertEquals(mapOf("123" to "https://example.com/feed.xml"), h.prefs.chartFeedMap)
        assertEquals("https://example.com/feed.xml", h.controller.state.feedMap["123"])
        assertEquals(listOf("已订阅：Test Show"), h.toasts)
        assertNull(h.controller.state.subscribingId)
        h.close()
    }

    @Test fun subscribeAlreadyInExternalListShowsExistingToast() {
        val h = Harness()
        h.registeredResult = false
        h.controller.subscribeChartEntry(entry)
        assertEquals(listOf("已在订阅列表：Test Show"), h.toasts)
        h.close()
    }

    @Test fun subscribeLookupEmptyOrFailureShowsErrorToast() {
        val h = Harness()
        h.gateway.lookup = ""
        h.controller.subscribeChartEntry(entry)
        assertEquals("未找到该节目的 RSS 地址", h.toasts.last())
        h.gateway.lookupError = IllegalStateException("boom")
        h.controller.subscribeChartEntry(entry)
        assertEquals("查询 RSS 失败：boom", h.toasts.last())
        assertTrue(h.registered.isEmpty())
        h.close()
    }

    @Test fun onlineSearchTrimsQueryStoresHitsAndAllowsResubmit() {
        val h = Harness()
        h.gateway.onlineResults = listOf(hit)
        h.controller.searchOnline("  tech  ")
        assertEquals(listOf("tech"), h.gateway.queries)
        assertEquals("tech", h.controller.state.onlineQuery)
        assertEquals(listOf(hit), h.controller.state.onlineHits)
        assertFalse(h.controller.state.onlineLoading)
        assertNull(h.controller.state.onlineError)
        h.controller.searchOnline("tech")
        assertEquals(2, h.gateway.queries.size)
        h.close()
    }

    @Test fun onlineSearchBlankShowsToastAndSkipsNetwork() {
        val h = Harness()
        h.controller.searchOnline("   ")
        assertTrue(h.gateway.queries.isEmpty())
        assertEquals(listOf("先输入关键词"), h.toasts)
        h.close()
    }

    @Test fun onlineSearchFailureClearsHitsAndShowsError() {
        val h = Harness()
        h.gateway.onlineResults = listOf(hit)
        h.controller.searchOnline("tech")
        h.gateway.onlineError = IllegalStateException("offline")
        h.controller.searchOnline("design")
        assertTrue(h.controller.state.onlineHits.isEmpty())
        assertEquals("offline", h.controller.state.onlineError)
        assertFalse(h.controller.state.onlineLoading)
        h.close()
    }

    @Test fun subscribeOnlineHitRegistersFeedAndMarksSubscribed() {
        val h = Harness()
        assertFalse(h.controller.isOnlineHitSubscribed(hit))
        h.controller.subscribeOnlineHit(hit)
        assertEquals(listOf("https://example.com/online.xml"), h.registered)
        assertEquals(listOf("已订阅：Online Show"), h.toasts)
        assertNull(h.controller.state.onlineSubscribingKey)
        assertTrue(h.controller.isOnlineHitSubscribed(hit))
        h.close()
    }

    @Test fun subscribeOnlineHitAlreadyRegisteredShowsToastWithoutDuplicate() {
        val h = Harness()
        h.registeredFeeds = setOf("https://example.com/online.xml")
        h.controller.subscribeOnlineHit(hit)
        assertTrue(h.registered.isEmpty())
        assertEquals(listOf("已订阅：Online Show"), h.toasts)
        h.close()
    }

    @Test fun duplicateSubscribeWhileInflightIsIgnored() {
        val h = Harness(queued = true)
        h.controller.subscribeChartEntry(entry)
        assertEquals("123", h.controller.state.subscribingId)
        h.controller.subscribeChartEntry(entry)
        h.queue.runAll()
        assertEquals(1, h.gateway.lookups.size)
        assertNull(h.controller.state.subscribingId)
        h.close()
    }
}