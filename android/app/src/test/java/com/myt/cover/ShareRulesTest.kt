package com.myt.cover

import com.myt.cover.data.ShareRules
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareRulesTest {
    private val show = Show(
        id = "show-1",
        slug = "smartless",
        name = "SmartLess",
        host = "Jason Bateman",
        freq = "每周一",
        cat = "喜剧",
        c1 = 0xFF7C3AEDL,
        c2 = 0xFF1E293BL,
        mono = "S",
        unread = 0,
        feedUrl = "https://example.com/feed.xml",
    )

    private fun ep(audio: String?) = Episode(
        id = "ep-1",
        showId = "show-1",
        title = "Episode One",
        dateLabel = "4 天前",
        durationSec = 3600,
        audioUrl = audio,
    )

    @Test
    fun linkUsesAudioUrlFirstThenFeedThenTitle() {
        assertEquals("https://cdn.example.com/a.mp3", ShareRules.episodeLink(ep("https://cdn.example.com/a.mp3"), show))
        assertEquals("https://example.com/feed.xml", ShareRules.episodeLink(ep(null), show))
        assertEquals(
            "SmartLess — Episode One",
            ShareRules.episodeLink(ep("file:///local.audio"), show.copy(feedUrl = "")),
        )
    }

    @Test
    fun linkAtAppendsQueryParamOrTextStamp() {
        assertEquals(
            "https://cdn.example.com/a.mp3?t=125",
            ShareRules.linkAt(ep("https://cdn.example.com/a.mp3"), show, 125),
        )
        assertEquals(
            "https://cdn.example.com/a.mp3?id=1&t=59",
            ShareRules.linkAt(ep("https://cdn.example.com/a.mp3?id=1"), show, 59),
        )
        assertEquals(
            "SmartLess — Episode One · 2:05",
            ShareRules.linkAt(ep(null), show.copy(feedUrl = ""), 125),
        )
    }

    @Test
    fun formattingClampsNegativeAndSanitizesCardName() {
        assertEquals("0:00", ShareRules.fmt(-9))
        assertEquals("61:05", ShareRules.fmt(3665))
        val name = ShareRules.shareCardFileName("../a b/c:d?.mp3")
        assertTrue(name.startsWith("share-"))
        assertTrue(name.endsWith(".png"))
        assertTrue('/' !in name && ' ' !in name && '?' !in name)
    }
}