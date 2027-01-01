package com.myt.cover.feature.library

import com.myt.cover.model.AppData
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.playback.PlaybackUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryResolverTest {
    private val show = Show("s1","s1","节目一","主持","", "", 0L, 0L, "", 0, feedUrl="https://example.com/rss")
    private val ep1 = Episode("e1","s1","第一集","12-21",100,"https://example.com/e1.mp3")
    private val ep2 = Episode("e2","s1","第二集","12-21",100,"https://example.com/e2.mp3")
    private val data = AppData(
        shows = listOf(show),
        episodesByShow = mapOf("s1" to listOf(ep1, ep2)),
        episodesById = mapOf("e1" to ep1, "e2" to ep2),
        showsById = mapOf("s1" to show),
    )

    private class Harness(val data: AppData, val ep1: Episode) {
        var playback = PlaybackUiState()
        var selected: String? = "e1"
        var progress = mapOf("e1" to 20_000L)
        var subs = setOf("s1")
        var favs = setOf("e1")
        val resolver = LibraryResolver(
            data = { data },
            externalShows = { emptyList() },
            externalEpisodesById = { emptyMap() },
            externalEpisodesByShow = { emptyMap() },
            chapterStates = { emptyMap() },
            aiChapters = { emptyMap() },
            selectedEpisodeId = { selected },
            playbackState = { playback },
            progress = { progress },
            subscriptions = { subs },
            favorites = { favs },
            externalFeedUrls = { listOf("https://example.com/rss") },
        )
    }

    @Test fun showAndEpisodeLookupAndLists() {
        val h = Harness(data, ep1)
        assertEquals(show, h.resolver.show("s1"))
        assertEquals(ep1, h.resolver.episode("e1"))
        assertEquals(listOf(ep1, ep2), h.resolver.episodesOf("s1"))
        assertNull(h.resolver.show("missing"))
        assertNull(h.resolver.episode("missing"))
        assertTrue(h.resolver.episodesOf("missing").isEmpty())
    }

    @Test fun currentEpisodeAndShowFollowSelection() {
        val h = Harness(data, ep1)
        assertEquals(ep1, h.resolver.currentEpisode())
        assertEquals(show, h.resolver.currentShow())
        h.selected = null
        assertNull(h.resolver.currentEpisode())
        assertNull(h.resolver.currentShow())
    }

    @Test fun progressUsesLivePlaybackWhenCurrentEpisodeMatches() {
        val h = Harness(data, ep1)
        assertEquals(20_000L, h.resolver.progressMs(ep1))
        h.playback = PlaybackUiState(currentMediaId = "e1", connected = true, durationMs = 100_000L, positionMs = 40_000L)
        assertEquals(40_000L, h.resolver.progressMs(ep1))
        assertEquals(0.4f, h.resolver.progressFraction(ep1), 0.0001f)
        h.playback = h.playback.copy(positionMs = 999_999L)
        assertEquals(100_000L, h.resolver.progressMs(ep1))
        h.playback = h.playback.copy(ended = true, positionMs = 0L)
        assertEquals(100_000L, h.resolver.progressMs(ep1))
        assertEquals(1f, h.resolver.progressFraction(ep1), 0.0001f)
    }

    @Test fun playingAndMembershipFlags() {
        val h = Harness(data, ep1)
        assertTrue(h.resolver.isSubscribed("s1"))
        assertTrue(h.resolver.isFavorite("e1"))
        assertFalse(h.resolver.isFavorite("e2"))
        assertTrue(h.resolver.isExternalFeed("https://example.com/rss"))
        assertFalse(h.resolver.isEpisodePlaying("e1"))
        h.playback = PlaybackUiState(currentMediaId = "e1", connected = true, isPlaying = true)
        assertTrue(h.resolver.isEpisodePlaying("e1"))
        assertFalse(h.resolver.isEpisodePlaying("e2"))
    }
}
