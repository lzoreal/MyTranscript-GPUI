package com.myt.cover.playback

import com.myt.cover.data.RadioLyricLine
import com.myt.cover.data.RadioLyrics
import com.myt.cover.data.RadioLyricsVersion
import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioStation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class XiaomiFocusLyricControllerTest {
    private class FakeSink(var available: Boolean = true) : XiaomiFocusLyricSink {
        val published = CopyOnWriteArrayList<XiaomiFocusLyricFrame>()
        val cancels = AtomicInteger(0)
        override fun isAvailable(): Boolean = available
        override fun publish(frame: XiaomiFocusLyricFrame): Boolean {
            published += frame
            return true
        }
        override fun cancel() {
            cancels.incrementAndGet()
        }
    }

    private fun awaitUntil(timeoutMs: Long = 2_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("condition not met within ${timeoutMs}ms", condition())
    }

    @Test fun followsSyncedLyricsAndCancelsOnPauseOrDisable() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sink = FakeSink()
        val station = RadioStation(id = "s1", name = "Jazz FM", url = "https://example.com/stream")
        var np: RadioNowPlaying? = RadioNowPlaying(
            stationId = "s1", title = "Song", artist = "Artist", fetchedAt = 1_000L,
        )
        var playing = true
        var enabled = true
        var now = 1_000L
        var fetchCalls = 0
        val versions = listOf(
            RadioLyricsVersion(
                id = "v1",
                trackName = "Song",
                artistName = "Artist",
                albumName = "",
                durationSec = 200L,
                lyrics = RadioLyrics(
                    synced = true,
                    lines = listOf(
                        RadioLyricLine(0L, "Line A"),
                        RadioLyricLine(2_000L, "Line B"),
                        RadioLyricLine(4_000L, "Line C"),
                    ),
                ),
            )
        )
        val controller = XiaomiFocusLyricController(
            scope = scope,
            moduleEnabled = { enabled },
            currentStation = { station },
            currentNowPlaying = { np },
            isPlaying = { playing },
            fetchVersions = { _, _ ->
                fetchCalls += 1
                versions
            },
            sink = sink,
            now = { now },
            ioDispatcher = Dispatchers.Unconfined,
            pollMs = 10L,
        )
        try {
            controller.onStateChanged()
            awaitUntil { sink.published.isNotEmpty() }
            assertEquals("Line A", sink.published.last().currentLine)
            assertEquals("Line B", sink.published.last().nextLine)
            assertEquals(1, fetchCalls)

            now = 3_000L
            awaitUntil { sink.published.lastOrNull()?.currentLine == "Line B" }
            assertEquals("Line C", sink.published.last().nextLine)

            val cancelsBeforePause = sink.cancels.get()
            playing = false
            awaitUntil { sink.cancels.get() > cancelsBeforePause }
            val countWhilePaused = sink.published.size
            Thread.sleep(40)
            assertEquals(countWhilePaused, sink.published.size)

            playing = true
            awaitUntil { sink.published.size > countWhilePaused }
            assertEquals("Line B", sink.published.last().currentLine)
            assertEquals("fetched lyrics should be reused after pause/resume", 1, fetchCalls)

            val cancelsBeforeDisable = sink.cancels.get()
            enabled = false
            controller.onStateChanged()
            awaitUntil { sink.cancels.get() > cancelsBeforeDisable }
            val countAfterDisable = sink.published.size
            Thread.sleep(40)
            assertEquals(countAfterDisable, sink.published.size)
        } finally {
            scope.cancel()
        }
    }

    @Test fun staysIdleWhenSinkUnavailableOrNotPlaying() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sink = FakeSink(available = false)
        var fetchCalls = 0
        val station = RadioStation(id = "s1", name = "N", url = "https://example.com/s")
        val np = RadioNowPlaying(stationId = "s1", title = "Song", fetchedAt = 1L)
        fun controller(playing: Boolean) = XiaomiFocusLyricController(
            scope = scope,
            moduleEnabled = { true },
            currentStation = { station },
            currentNowPlaying = { np },
            isPlaying = { playing },
            fetchVersions = { _, _ ->
                fetchCalls += 1
                emptyList()
            },
            sink = sink,
            ioDispatcher = Dispatchers.Unconfined,
            pollMs = 10L,
        )
        try {
            controller(playing = true).onStateChanged()
            Thread.sleep(30)
            assertTrue(sink.published.isEmpty())
            assertEquals(0, fetchCalls)

            sink.available = true
            controller(playing = false).onStateChanged()
            Thread.sleep(30)
            assertTrue(sink.published.isEmpty())
            assertEquals(0, fetchCalls)
        } finally {
            scope.cancel()
        }
    }
}