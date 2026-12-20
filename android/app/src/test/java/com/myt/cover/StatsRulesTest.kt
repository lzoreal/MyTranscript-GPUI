package com.myt.cover

import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.playback.StatsRules
import org.junit.Assert.assertEquals
import org.junit.Test

class StatsRulesTest {

    private fun show(id: String, name: String) = Show(
        id = id, slug = null, name = name, host = "Host", freq = "Weekly", cat = "Talk",
        c1 = 0xFF112233L, c2 = 0xFF445566L, mono = "XX", unread = 0,
    )

    private fun episode(id: String, showId: String, durationSec: Int) = Episode(
        id = id, showId = showId, title = "Ep $id", dateLabel = "2026-01-01",
        durationSec = durationSec, audioUrl = "https://example.com/$id.mp3",
    )

    @Test
    fun summarizeCountsListenersFinishesAndTopShows() {
        val shows = listOf(show("a", "Alpha"), show("b", "Beta"), show("c", "Gamma"))
        val eps = mapOf(
            "a" to listOf(episode("a1", "a", 100), episode("a2", "a", 60)),
            "b" to listOf(episode("b1", "b", 120)),
            "c" to listOf(episode("c1", "c", 200)),
        )
        val progress = mapOf(
            "a1" to 90_000L, // listened, near finished (100-15=85)
            "a2" to 4_000L,  // below MIN_LISTENED but still counted in total
            "b1" to 120_000L, // finished
            "c1" to 5_000L,  // exactly min listened
            "unknown" to 99_000L,
        )
        val summary = StatsRules.summarize(shows, eps, progress)
        assertEquals(90_000L + 4_000L + 120_000L + 5_000L, summary.totalMs)
        assertEquals(3, summary.listenedCount)
        assertEquals(2, summary.finishedCount)
        assertEquals(listOf("b", "a", "c"), summary.topShows.map { it.showId })
        assertEquals(1, summary.topShows[0].episodesListened)
        assertEquals(90_000L, summary.topShows[1].listenedMs)
        assertEquals(1, summary.topShows[1].episodesListened)
    }

    @Test
    fun listenedIsClampedToEpisodeDuration() {
        val shows = listOf(show("a", "Alpha"))
        val eps = mapOf("a" to listOf(episode("a1", "a", 30)))
        val summary = StatsRules.summarize(shows, eps, mapOf("a1" to 999_000L))
        assertEquals(30_000L, summary.totalMs)
        assertEquals(1, summary.listenedCount)
        assertEquals(1, summary.finishedCount)
    }

    @Test
    fun topShowsAreCappedAtFive() {
        val shows = (1..7).map { show("s$it", "Show $it") }
        val eps = shows.associate { s ->
            s.id to listOf(episode("${s.id}-ep", s.id, 100))
        }
        val progress = shows.associate { s -> "${s.id}-ep" to (s.id.removePrefix("s").toLong() * 10_000L) }
        val summary = StatsRules.summarize(shows, eps, progress)
        assertEquals(5, summary.topShows.size)
        assertEquals("s7", summary.topShows.first().showId)
        assertEquals("s3", summary.topShows.last().showId)
    }

    @Test
    fun formatsMinutesAndHours() {
        assertEquals("0 分钟", StatsRules.formatListened(0L))
        assertEquals("1 分钟", StatsRules.formatListened(40_000L))
        assertEquals("59 分钟", StatsRules.formatListened(59 * 60_000L))
        assertEquals("1 小时", StatsRules.formatListened(60 * 60_000L))
        assertEquals("2 小时 5 分钟", StatsRules.formatListened(125 * 60_000L))
    }
}
