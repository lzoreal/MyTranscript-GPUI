package com.myt.cover.feature.radio

import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioScheduleResult
import com.myt.cover.data.RadioStation
import com.myt.cover.playback.IcyMetadataBus
import com.myt.cover.playback.PlaybackUiState
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.suspendCancellableCoroutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume

class RadioControllerTest {
    private class FakeGateway : RadioGateway {
        var stations = listOf(station("s1"))
        var fallback = false
        var fail: Throwable? = null
        var fetchCount = 0
        var lastCategory = ""
        var lastForce = false
        var nowPlaying: RadioNowPlaying? = null
        var nowPlayingCalls = 0
        var clearCount = 0
        override fun clearMemory() {
            clearCount++
        }
        var fetchHandler: (suspend (String, Boolean) -> Pair<List<RadioStation>, Boolean>)? = null
        override suspend fun fetchStations(category: String, force: Boolean): Pair<List<RadioStation>, Boolean> {
            fetchCount++
            lastCategory = category
            lastForce = force
            fetchHandler?.let { return it(category, force) }
            fail?.let { throw it }
            return stations to fallback
        }
        override suspend fun fetchSchedule(station: RadioStation, nowMs: Long, force: Boolean): RadioScheduleResult =
            error("unexpected schedule fetch")
        override suspend fun fetchNowPlaying(station: RadioStation): RadioNowPlaying? {
            nowPlayingCalls++
            return nowPlaying
        }
    }

    private class FakePrefs : RadioPrefs {
        override var radioFavoritesJson: String = ""
        override var radioCustomStationsJson: String = ""
    }

    private class QueueDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        fun runAll() {
            var guard = 0
            while (queue.isNotEmpty() && guard++ < 1000) queue.removeFirst().run()
        }
    }

    private class Harness(gateway: FakeGateway = FakeGateway(), prefs: FakePrefs = FakePrefs()) {
        val gateway = gateway
        val prefs = prefs
        val queue = QueueDispatcher()
        val toasts = mutableListOf<String>()
        var nowMs = 1_700_000_000_000L
        val controller = RadioController(
            scope = CoroutineScope(SupervisorJob() + queue),
            gateway = gateway,
            prefs = prefs,
            io = queue,
            toast = { toasts += it },
            onChange = {},
            now = { nowMs },
            pollMs = 30_000L,
        )
    }

    @Test fun loadSuccessUpdatesStationsAndCacheSkip() {
        val h = Harness()
        h.gateway.stations = listOf(station("s1"), station("s2"))
        h.gateway.fallback = true
        h.controller.load("all")
        h.queue.runAll()
        assertEquals(2, h.controller.state.stations.size)
        assertEquals(2, h.controller.state.totalCount)
        assertTrue(h.controller.state.fallback)
        assertFalse(h.controller.state.loading)
        assertNull(h.controller.state.error)
        assertEquals(1, h.gateway.fetchCount)

        h.controller.load("all")
        assertEquals(1, h.gateway.fetchCount)
        h.controller.load("all", force = true)
        h.queue.runAll()
        assertEquals(2, h.gateway.fetchCount)
        assertTrue(h.gateway.lastForce)
    }

    @Test fun loadFailureAndFavoriteCategoryIgnored() {
        val h = Harness()
        h.gateway.fail = IllegalStateException("boom")
        h.controller.load("jazz")
        h.queue.runAll()
        assertEquals("boom", h.controller.state.error)
        assertFalse(h.controller.state.loading)
        val calls = h.gateway.fetchCount
        h.controller.load("fav")
        h.queue.runAll()
        assertEquals(calls, h.gateway.fetchCount)
    }

    @Test fun toggleFavoritePersistsAndRemoves() {
        val h = Harness()
        val s = station("s1")
        h.controller.toggleFavorite(s)
        assertTrue(h.controller.isFavorite("s1"))
        assertEquals(1, h.controller.state.favorites.size)
        assertTrue(h.prefs.radioFavoritesJson.contains("\"s1\""))
        assertEquals("已收藏电台：Station s1", h.toasts.last())
        h.controller.toggleFavorite(s)
        assertFalse(h.controller.isFavorite("s1"))
        assertTrue(h.controller.state.favorites.isEmpty())
        assertEquals("已取消收藏电台", h.toasts.last())
    }

    @Test fun restoreFavorites() {
        val h = Harness()
        h.controller.restoreFavorites(listOf(station("a"), station("b")))
        assertTrue(h.controller.isFavorite("a"))
        assertTrue(h.controller.isFavorite("b"))
    }

    @Test fun unsupportedScheduleIsMarked() {
        val h = Harness()
        val s = station("plain")
        h.controller.loadSchedule(s)
        assertTrue(h.controller.state.scheduleUnsupported)
        assertEquals("plain", h.controller.state.scheduleStationId)
    }

    @Test fun activateAndStopSessionForUnsupportedProvider() {
        val h = Harness()
        val s = station("plain")
        h.controller.activate(s)
        assertEquals(s, h.controller.liveStation())
        assertNull(h.controller.state.apiNowPlaying)
        h.controller.stopSession()
        assertNull(h.controller.liveStation())
        assertNull(h.controller.state.icyNowPlaying)
    }

    @Test fun nowPlayingForRequiresActiveStation() {
        val h = Harness()
        val s = station("s1")
        assertNull(h.controller.nowPlayingFor(s))
        h.controller.activate(s)
        assertNull(h.controller.nowPlayingFor(s))
        assertNull(h.controller.nowPlayingFor(station("s2")))
    }

    @Test fun syncIcyMetadataClearsWhenNotOnRadio() {
        val h = Harness()
        val active = PlaybackUiState(currentMediaId = "ep1")
        h.controller.syncIcyMetadata(active, active)
        assertNull(h.controller.state.icyNowPlaying)
    }

    @Test fun syncIcyMetadataAnchorsLyricClockAndKeepsItForSameTrack() {
        val h = Harness()
        val s = station("s1")
        h.controller.activate(s)
        val mediaId = h.controller.mediaId(s)
        val playback = PlaybackUiState(currentMediaId = mediaId)
        try {
            IcyMetadataBus.publish(mediaId, "Artist - First Song")
            h.controller.syncIcyMetadata(playback, playback)
            val first = h.controller.state.icyNowPlaying
            assertNotNull(first)
            assertEquals(h.nowMs, first?.fetchedAt)

            // 同一首歌的再次回调（分隔符不同但解析为同曲）保留首次观测时间。
            h.nowMs += 7_000L
            IcyMetadataBus.publish(mediaId, "Artist – First Song")
            h.controller.syncIcyMetadata(playback, playback)
            assertEquals(first?.fetchedAt, h.controller.state.icyNowPlaying?.fetchedAt)

            // 换歌后采用新的观测时间。
            h.nowMs += 30_000L
            IcyMetadataBus.publish(mediaId, "Artist - Second Song")
            h.controller.syncIcyMetadata(playback, playback)
            assertEquals(h.nowMs, h.controller.state.icyNowPlaying?.fetchedAt)
        } finally {
            IcyMetadataBus.clear()
        }
    }

    @Test fun cancelAllCancelsInFlightLoad() {
        val h = Harness()
        h.controller.load("all")
        h.controller.cancelAll()
        h.queue.runAll()
        assertTrue(h.controller.state.stations.isEmpty())
        assertTrue(h.controller.state.loading)
    }

    @Test fun categorySwitchesFilterLoadedCatalogLocallyWithoutRefetch() {
        val h = Harness()
        h.gateway.stations = listOf(
            RadioStation("n1", "News One", "https://example.com/n1", country = "US", tags = "news"),
            RadioStation("m1", "Jazz One", "https://example.com/m1", country = "US", tags = "jazz"),
        )
        h.controller.load("all")
        h.queue.runAll()
        assertEquals(2, h.controller.state.stations.size)
        assertEquals("all", h.gateway.lastCategory)
        assertEquals(1, h.gateway.fetchCount)

        h.controller.load("news")
        h.queue.runAll()
        assertEquals(1, h.gateway.fetchCount)
        assertFalse(h.controller.state.loading)
        assertEquals(listOf("n1"), h.controller.state.stations.map { it.id })
        assertEquals(2, h.controller.state.totalCount)

        h.controller.load("all")
        h.queue.runAll()
        assertEquals(2, h.controller.state.stations.size)
        assertEquals(1, h.gateway.fetchCount)
        // 已过滤过的分类命中内存缓存，不需要再跑第二次过滤。
        h.controller.load("news")
        assertEquals(listOf("n1"), h.controller.state.stations.map { it.id })
        assertEquals(1, h.gateway.fetchCount)
    }

    @Test fun rapidCategorySwitchDuringBackgroundFilterUsesLatestChip() {
        val h = Harness()
        h.gateway.stations = listOf(
            RadioStation("n1", "News One", "https://example.com/n1", country = "US", tags = "news"),
            RadioStation("m1", "Jazz One", "https://example.com/m1", country = "US", tags = "jazz"),
        )
        h.controller.load("all")
        h.queue.runAll()
        assertEquals(2, h.controller.state.stations.size)

        // 先切 news 触发后台过滤，未等完成又切回 all：不应被迟到的 news 结果覆盖。
        h.controller.load("news")
        h.controller.load("all")
        h.queue.runAll()
        assertEquals(listOf("n1", "m1"), h.controller.state.stations.map { it.id })
        assertEquals(2, h.controller.state.totalCount)
        assertEquals(1, h.gateway.fetchCount)
    }

    @Test fun categoryChangeWhileLoadingIsCoalescedAndUsesLatestCategory() {
        val h = Harness()
        h.gateway.stations = listOf(
            RadioStation("n1", "News One", "https://example.com/n1", country = "US", tags = "news"),
            RadioStation("m1", "Jazz One", "https://example.com/m1", country = "US", tags = "jazz"),
        )
        h.controller.load("all")
        h.controller.load("jazz")
        h.queue.runAll()
        assertEquals(1, h.gateway.fetchCount)
        assertEquals("all", h.gateway.lastCategory)
        assertEquals(listOf("m1"), h.controller.state.stations.map { it.id })
        assertEquals(2, h.controller.state.totalCount)
    }

    @Test fun forceReloadCancelsInFlightLoadAndStartsFreshFetch() {
        val h = Harness()
        val pending = mutableListOf<CancellableContinuation<Pair<List<RadioStation>, Boolean>>>()
        h.gateway.fetchHandler = { _, _ ->
            suspendCancellableCoroutine { cont -> pending += cont }
        }
        h.controller.load("all")
        h.queue.runAll()
        assertEquals(1, h.gateway.fetchCount)
        assertTrue(h.controller.state.loading)

        // 首次加载仍在飞时显式 force：应取消旧任务并真的再发一次请求（旧实现直接 return 吞掉）。
        h.controller.load("all", force = true)
        h.queue.runAll()
        assertEquals(2, h.gateway.fetchCount)
        assertTrue(h.gateway.lastForce)
        assertTrue(h.controller.state.loading)

        pending[1].resume(listOf(station("fresh")) to false)
        h.queue.runAll()
        assertEquals(listOf("fresh"), h.controller.state.stations.map { it.id })
        assertFalse(h.controller.state.loading)
        assertNull(h.controller.state.error)
    }

    @Test fun customStationAddValidatesPersistsAndFeedsSearchSnapshot() {
        val h = Harness()
        h.controller.restoreCustom(emptyList())
        assertFalse(h.controller.addCustomStation("", "https://a.example/live"))
        assertFalse(h.controller.addCustomStation("My", "ftp://a.example/live"))
        assertTrue(h.toasts.any { it.contains("直播流地址") })
        assertTrue(h.controller.addCustomStation("My FM", "https://a.example/live.m3u8"))
        assertEquals(1, h.controller.state.customStations.size)
        assertEquals("HLS", h.controller.state.customStations.single().codec)
        assertTrue(h.prefs.radioCustomStationsJson.contains("My FM"))
        // 同 URL 不允许重复添加
        assertFalse(h.controller.addCustomStation("Duplicate", "https://a.example/live.m3u8"))
        // 目录为空时也能从快照里搜到自建台
        assertTrue(h.controller.catalogSnapshot().any { it.name == "My FM" })
    }

    @Test fun removeCustomStationAlsoDropsFavoriteAndUpdatesPrefs() {
        val h = Harness()
        assertTrue(h.controller.addCustomStation("My FM", "https://a.example/live"))
        val custom = h.controller.state.customStations.single()
        h.controller.toggleFavorite(custom)
        assertEquals(1, h.controller.state.favorites.size)
        h.controller.removeCustomStation(custom.id)
        assertTrue(h.controller.state.customStations.isEmpty())
        assertTrue(h.controller.state.favorites.isEmpty())
        assertEquals("[]", h.prefs.radioCustomStationsJson)
        assertEquals("[]", h.prefs.radioFavoritesJson)
    }

    @Test fun mergedLegacyFavoriteIdMigratesToSurvivor() {
        val h = Harness()
        h.controller.restoreFavorites(
            listOf(RadioStation("iprd:old", "Old FM", "https://old.example/live", tags = "music"))
        )
        h.gateway.stations = listOf(
            RadioStation(
                "cooltv:new", "New FM", "https://new.example/live", tags = "music",
                legacyIds = listOf("iprd:old"),
            )
        )
        h.controller.load("all")
        h.queue.runAll()
        assertEquals(listOf("cooltv:new"), h.controller.state.favorites.map { it.id })
        assertTrue(h.controller.isFavorite("iprd:old"))
        assertTrue(h.controller.isFavorite("cooltv:new"))
        assertTrue(h.prefs.radioFavoritesJson.contains("cooltv:new"))
        // 收藏页对旧 ID 也能正确取消收藏。
        h.controller.toggleFavorite(RadioStation("cooltv:new", "New FM", "https://new.example/live", legacyIds = listOf("iprd:old")))
        assertTrue(h.controller.state.favorites.isEmpty())
    }

    @Test fun trimMemoryReleasesCatalogAndMarksForReloadThenLoadsAgain() {
        val h = Harness()
        h.gateway.stations = listOf(station("s1"), station("s2"))
        h.controller.load("all")
        h.queue.runAll()
        assertEquals(2, h.controller.state.stations.size)
        assertFalse(h.controller.state.catalogReleased)

        h.controller.trimMemory(keepPlayingCatalog = true)
        assertTrue(h.controller.state.stations.isEmpty())
        assertEquals(0, h.controller.state.totalCount)
        assertTrue(h.controller.state.loading.not())
        assertTrue(h.controller.state.catalogReleased)
        assertTrue(h.gateway.clearCount >= 1)

        // 回到电台页触发 load：重新向网关拉取（磁盘缓存热，不联网），并清掉「已释放」标记
        h.controller.load("all")
        h.queue.runAll()
        assertEquals(2, h.controller.state.stations.size)
        assertFalse(h.controller.state.catalogReleased)
        assertEquals(2, h.gateway.fetchCount)

        // 空目录再次 trim 是幂等空操作：状态保持不变，也不会打上「已释放」标记
        val h2 = Harness()
        val before = h2.controller.state
        h2.controller.trimMemory()
        assertEquals(before, h2.controller.state)
        assertFalse(h2.controller.state.catalogReleased)
    }

    @Test fun trimMemoryKeepsCatalogWhilePlayingAndDropsUnderLowMemory() {
        val h = Harness()
        h.gateway.stations = listOf(station("s1"))
        h.controller.load("all")
        h.queue.runAll()
        h.controller.restoreFavorites(listOf(station("s1")))
        h.controller.activate(station("s1"))
        // 正常退后台且正在播：保留目录，回前台即用
        h.controller.trimMemory(keepPlayingCatalog = true)
        assertEquals(1, h.controller.state.stations.size)
        assertFalse(h.controller.state.catalogReleased)
        // 低内存压力：即便在播也释放目录；活动台与收藏保留
        h.controller.trimMemory(keepPlayingCatalog = false)
        assertTrue(h.controller.state.stations.isEmpty())
        assertTrue(h.controller.state.catalogReleased)
        assertEquals("s1", h.controller.state.activeStation?.id)
        assertEquals(1, h.controller.state.favorites.size)
    }

    @Test fun filterByCountryAndLanguageIntersectsCategoryAndBuildsFacets() {
        val h = Harness()
        h.gateway.stations = listOf(
            RadioStation(
                "us-en", "US English", "https://example.com/a", tags = "news",
                country = "United States", countryCode = "US", language = "english",
            ),
            RadioStation(
                "us-es", "US Spanish", "https://example.com/b", tags = "jazz",
                country = "United States", countryCode = "US", language = "english, spanish",
            ),
            RadioStation(
                "de-de", "DE German", "https://example.com/c", tags = "jazz",
                country = "Germany", countryCode = "DE", language = "german",
            ),
            RadioStation(
                "cn-en", "CN Bilingual", "https://example.com/d", tags = "news",
                country = "China", countryCode = "CN", language = "chinese,english",
            ),
        )
        h.controller.load("all")
        h.queue.runAll()
        assertEquals(listOf("US", "CN", "DE"), h.controller.state.countryFacets.map { it.value })
        assertEquals(2, h.controller.state.countryFacets.first { it.value == "US" }.count)
        assertEquals("english", h.controller.state.languageFacets.first().value)
        assertEquals(3, h.controller.state.languageFacets.first().count)

        h.controller.setFilter("us", "")
        h.queue.runAll()
        assertEquals(listOf("us-en", "us-es"), h.controller.state.stations.map { it.id })
        assertEquals("US", h.controller.state.countryCode)
        assertEquals(4, h.controller.state.totalCount)

        h.controller.setFilter("us", "spanish")
        h.queue.runAll()
        assertEquals(listOf("us-es"), h.controller.state.stations.map { it.id })
        assertEquals("spanish", h.controller.state.language)

        // 分类与筛选取交集；清空筛选后回到分类全集，全程不重新拉取目录。
        h.controller.load("jazz")
        h.queue.runAll()
        assertEquals(listOf("us-es"), h.controller.state.stations.map { it.id })
        h.controller.setFilter("", "")
        h.queue.runAll()
        assertEquals(listOf("us-es", "de-de"), h.controller.state.stations.map { it.id })
        assertEquals(1, h.gateway.fetchCount)
        // 筛选选项始终描述完整目录，不随筛选结果收缩。
        assertEquals(2, h.controller.state.countryFacets.first { it.value == "US" }.count)
    }

    @Test fun filterSelectedBeforeCatalogArrivesAppliesToFirstLoad() {
        val pending = mutableListOf<CancellableContinuation<Pair<List<RadioStation>, Boolean>>>()
        val h = Harness()
        h.gateway.fetchHandler = { _, _ -> suspendCancellableCoroutine { cont -> pending += cont } }
        h.controller.load("all")
        h.queue.runAll()
        h.controller.setFilter("de", "german")
        assertEquals("DE", h.controller.state.countryCode)
        assertEquals("german", h.controller.state.language)
        pending.single().resume(
            listOf(
                RadioStation("a", "A", "https://example.com/a", countryCode = "US", language = "english"),
                RadioStation("b", "B", "https://example.com/b", countryCode = "DE", language = "german"),
            ) to false,
        )
        h.queue.runAll()
        assertEquals(listOf("b"), h.controller.state.stations.map { it.id })
        assertEquals(2, h.controller.state.totalCount)
        assertEquals(listOf("DE", "US"), h.controller.state.countryFacets.map { it.value })
    }

    @Test fun trimMemoryPreservesFilterSelectionAndFacetsForReload() {
        val h = Harness()
        h.gateway.stations = listOf(
            RadioStation("a", "A", "https://example.com/a", countryCode = "US", language = "english"),
            RadioStation("b", "B", "https://example.com/b", countryCode = "DE", language = "german"),
        )
        h.controller.load("all")
        h.queue.runAll()
        h.controller.setFilter("DE", "")
        h.queue.runAll()
        assertEquals(listOf("b"), h.controller.state.stations.map { it.id })

        h.controller.trimMemory(keepPlayingCatalog = false)
        assertTrue(h.controller.state.stations.isEmpty())
        assertEquals("DE", h.controller.state.countryCode)
        assertEquals(2, h.controller.state.countryFacets.size)

        h.controller.load("all")
        h.queue.runAll()
        assertEquals(listOf("b"), h.controller.state.stations.map { it.id })
        assertEquals("DE", h.controller.state.countryCode)
        assertEquals(2, h.gateway.fetchCount)
    }

    @Test fun filterLabelsUseChineseNamesWithRawFallback() {
        assertEquals("全部", RadioFilterLabels.country(""))
        assertEquals("全部", RadioFilterLabels.language("  "))
        assertEquals("美国", RadioFilterLabels.country("US"))
        assertEquals("英语", RadioFilterLabels.language("english"))
        assertEquals("卡斯蒂利亚西班牙语", RadioFilterLabels.language("castellano. español"))
        assertEquals("Klingon", RadioFilterLabels.language("klingon"))
    }

    companion object {
        private fun station(id: String) = RadioStation(
            id = id,
            name = "Station $id",
            url = "https://example.com/$id",
            country = "US",
            tags = "jazz",
        )
    }
}