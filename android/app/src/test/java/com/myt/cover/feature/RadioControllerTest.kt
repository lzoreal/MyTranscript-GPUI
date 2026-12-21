package com.myt.cover.feature

import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioScheduleResult
import com.myt.cover.data.RadioStation
import com.myt.cover.playback.PlaybackUiState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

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
        override suspend fun fetchStations(category: String, force: Boolean): Pair<List<RadioStation>, Boolean> {
            fetchCount++
            lastCategory = category
            lastForce = force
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
        val controller = RadioController(
            scope = CoroutineScope(SupervisorJob() + queue),
            gateway = gateway,
            prefs = prefs,
            io = queue,
            toast = { toasts += it },
            onChange = {},
            now = { 1_700_000_000_000L },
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

    @Test fun cancelAllCancelsInFlightLoad() {
        val h = Harness()
        h.controller.load("all")
        h.controller.cancelAll()
        h.queue.runAll()
        assertTrue(h.controller.state.stations.isEmpty())
        assertTrue(h.controller.state.loading)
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