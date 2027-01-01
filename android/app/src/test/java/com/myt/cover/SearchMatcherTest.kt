package com.myt.cover

import com.myt.cover.data.RadioStation
import com.myt.cover.feature.search.SearchMatcher
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMatcherTest {
    private fun show(id: String, name: String, host: String = "Host", cat: String = "科技") =
        Show(
            id = id, slug = id, name = name, host = host, freq = "每周", cat = cat,
            c1 = 0L, c2 = 0L, mono = "SH", unread = 0,
            description = "", latestDurationSec = null, feedUrl = "",
        )

    private fun ep(id: String, showId: String, title: String) =
        Episode(
            id = id, showId = showId, title = title, dateLabel = "今天",
            durationSec = 600, audioUrl = null, description = "", chapters = emptyList(),
        )

    private fun station(id: String, name: String, tags: String = "", city: String = "") =
        RadioStation(
            id = id, name = name, url = "https://example.com/$id",
            country = "中国", tags = tags, city = city,
        )

    @Test
    fun matchIsCaseInsensitiveAcrossShowEpisodeAndStation() {
        val shows = listOf(show("s1", "Tech Talk", host = "Alice"), show("s2", "Other"))
        val eps = mapOf(
            "s1" to listOf(ep("e1", "s1", "The Future of TECHNOLOGY"), ep("e2", "s1", "Unrelated")),
            "s2" to listOf(ep("e3", "s2", "tech in daily life")),
        )
        val stations = listOf(station("r1", "Tech Radio", tags = "科技,科技", city = "广州"))
        val r = SearchMatcher.match(shows, eps, stations, "  tech ")
        assertEquals(listOf("s1"), r.shows.map { it.id })
        assertEquals(listOf("e1", "e3"), r.episodes.map { it.id })
        assertEquals(listOf("r1"), r.stations.map { it.id })
    }

    @Test
    fun stationMatchesNameTagsCountryCity() {
        val stations = listOf(
            station("a", "Alpha", tags = "jazz", city = "北京"),
            station("b", "Beta", tags = "news", city = "上海"),
            station("c", "Gamma", tags = "JAZZ, fusion", city = "广州"),
        )
        assertEquals(listOf("a", "c"), SearchMatcher.match(emptyList(), emptyMap(), stations, "jazz").stations.map { it.id })
        assertEquals(listOf("b"), SearchMatcher.match(emptyList(), emptyMap(), stations, "上海").stations.map { it.id })
    }

    @Test
    fun limitsCapEpisodesAndStations() {
        val shows = listOf(show("s", "Show"))
        val eps = mapOf("s" to (1..10).map { ep("e$it", "s", "keyword $it") })
        val stations = (1..10).map { station("r$it", "keyword $it") }
        val r = SearchMatcher.match(shows, eps, stations, "keyword", episodeLimit = 3, radioLimit = 2)
        assertEquals(3, r.episodes.size)
        assertEquals(2, r.stations.size)
    }

    @Test
    fun stressLargeCatalogStillCapsAndStaysFast() {
        val shows = (1..800).map { show("s$it", "Show $it") }
        val eps = shows.associate { s ->
            s.id to (1..30).map { i -> ep("${s.id}:e$i", s.id, if (i % 10 == 0) "needle $i" else "other $i") }
        }
        val stations = (1..20_000).map { station("r$it", if (it % 50 == 0) "Needle Radio $it" else "Radio $it") }
        val start = System.nanoTime()
        val result = SearchMatcher.match(shows, eps, stations, "needle")
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertEquals(SearchMatcher.EPISODE_LIMIT, result.episodes.size)
        assertEquals(SearchMatcher.RADIO_LIMIT, result.stations.size)
        assertTrue("20k 电台检索耗时异常: ${elapsedMs}ms", elapsedMs < 2_000)
    }

    @Test
    fun absurdlyLongQueryDoesNotThrow() {
        val query = "x".repeat(10_000) + " tech"
        val r = SearchMatcher.match(listOf(show("s1", "Tech Talk")), emptyMap(), emptyList(), query)
        assertTrue(r.shows.isEmpty())
    }

    @Test
    fun blankQueryReturnsEmptyAndPreservesInputOrder() {
        val shows = listOf(show("s1", "Design"), show("s2", "Design Weekly"))
        assertTrue(SearchMatcher.match(shows, emptyMap(), emptyList(), "   ").shows.isEmpty())
        val r = SearchMatcher.match(shows, emptyMap(), emptyList(), "design")
        assertEquals(listOf("s1", "s2"), r.shows.map { it.id })
    }
}