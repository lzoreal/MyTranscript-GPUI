package com.myt.cover

import com.myt.cover.data.RadioProgram
import com.myt.cover.data.RadioSchedule
import com.myt.cover.data.RadioScheduleLoader
import com.myt.cover.data.RadioScheduleProvider
import com.myt.cover.data.RadioScheduleResult
import com.myt.cover.data.RadioStation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RadioScheduleLoaderTest {

    private val fixedNow = Instant.parse("2026-12-21T10:00:00Z").toEpochMilli()

    private fun station(id: String, name: String, homepage: String) =
        RadioStation(id = id, name = name, url = "", homepage = homepage)

    private fun schedule(provider: RadioScheduleProvider, title: String) = RadioSchedule(
        providerId = provider.name,
        providerLabel = provider.label,
        zoneId = provider.zoneId,
        day = "2026-12-21",
        programs = listOf(RadioProgram(0, 60, title)),
        fetchedAt = 123L,
    )

    @Test fun switchingStationClearsPreviousScheduleWhileNewStationLoads() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val stationA = station("a", "NPO Radio 1", "https://www.nporadio1.nl/")
            val stationB = station("b", "NPO 3FM", "https://www.npo3fm.nl/")
            val scheduleA = schedule(RadioScheduleProvider.NPO1, "A 节目")
            val scheduleB = schedule(RadioScheduleProvider.NPO3FM, "B 节目")
            val gateA = CompletableDeferred<RadioScheduleResult>()
            val gateB = CompletableDeferred<RadioScheduleResult>()
            val loader = RadioScheduleLoader(
                scope = scope,
                fetch = { s, _, _ -> if (s.id == "a") gateA.await() else gateB.await() },
                now = { fixedNow },
            )

            loader.load(stationA)
            assertTrue(loader.state.loading)
            gateA.complete(RadioScheduleResult(scheduleA, fromCache = false))
            assertEquals(scheduleA, loader.state.schedule)
            assertFalse(loader.state.loading)

            loader.load(stationB)
            assertEquals("b", loader.state.stationId)
            assertNull(loader.state.schedule)
            assertFalse(loader.state.fromCache)
            assertTrue(loader.state.loading)

            gateB.complete(RadioScheduleResult(scheduleB, fromCache = true))
            assertEquals(scheduleB, loader.state.schedule)
            assertTrue(loader.state.fromCache)
            assertFalse(loader.state.loading)
        } finally {
            scope.cancel()
        }
    }

    @Test fun sameStationForcedRetryDoesNotApplyCancelledOldRequest() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val stationA = station("a", "NPO Radio 1", "https://www.nporadio1.nl/")
            val old = schedule(RadioScheduleProvider.NPO1, "旧请求")
            val fresh = schedule(RadioScheduleProvider.NPO1, "新请求")
            val oldGate = CompletableDeferred<RadioScheduleResult>()
            val newGate = CompletableDeferred<RadioScheduleResult>()
            var calls = 0
            val loader = RadioScheduleLoader(
                scope = scope,
                fetch = { _, _, _ ->
                    calls++
                    if (calls == 1) withContext(NonCancellable) { oldGate.await() } else newGate.await()
                },
                now = { fixedNow },
            )

            loader.load(stationA, force = true)
            loader.load(stationA, force = true)
            assertTrue(loader.state.loading)
            assertNull(loader.state.error)

            // 旧请求在被取消后才返回：不能覆盖新请求的加载态与结果。
            oldGate.complete(RadioScheduleResult(old, fromCache = true))
            assertTrue(loader.state.loading)
            assertNull(loader.state.error)
            assertNull(loader.state.schedule)

            newGate.complete(RadioScheduleResult(fresh, fromCache = false))
            assertEquals(fresh, loader.state.schedule)
            assertFalse(loader.state.loading)
            assertNull(loader.state.error)
        } finally {
            scope.cancel()
        }
    }

    @Test fun cancellationExceptionDoesNotBecomeErrorState() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val stationA = station("a", "NPO Radio 1", "https://www.nporadio1.nl/")
            val loader = RadioScheduleLoader(
                scope = scope,
                fetch = { _, _, _ -> throw CancellationException("cancelled") },
                now = { fixedNow },
            )
            loader.load(stationA, force = true)
            assertTrue(loader.state.loading)
            assertNull(loader.state.error)
        } finally {
            scope.cancel()
        }
    }

    @Test fun stationWithEpgConfigUsesGenericScheduleInsteadOfUnsupported() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val cool = RadioStation(
                id = "cooltv:cnr1",
                name = "中国之声",
                url = "https://example.com/live",
                epgConfig = """{"url":"https://ytapi.radio.cn/list","time_zone":"Asia/Shanghai"}""",
            )
            val generic = RadioSchedule(
                providerId = "epg:cooltv:cnr1",
                providerLabel = "中国之声",
                zoneId = "Asia/Shanghai",
                day = "2026-12-21",
                programs = listOf(RadioProgram(0, 60, "节目")),
                fetchedAt = 123L,
            )
            var called = 0
            val loader = RadioScheduleLoader(
                scope = scope,
                fetch = { _, _, _ ->
                    called++
                    RadioScheduleResult(generic, fromCache = false)
                },
                now = { fixedNow },
            )
            loader.load(cool)
            assertEquals(1, called)
            assertFalse(loader.state.unsupported)
            assertEquals(generic, loader.state.schedule)
            assertFalse(loader.state.loading)
        } finally {
            scope.cancel()
        }
    }
}