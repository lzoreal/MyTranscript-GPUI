package com.myt.cover

import com.myt.cover.data.RadioSongArtworkRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioSongArtworkTest {

    @Test fun termJoinsArtistAndTitleAndAvoidsDuplicateArtist() {
        assertEquals("Miles Davis So What", RadioSongArtworkRules.term("Miles Davis", "So What"))
        assertEquals("So What", RadioSongArtworkRules.term("", " So What "))
        assertEquals("So What", RadioSongArtworkRules.term(null, "So What"))
        assertNull(RadioSongArtworkRules.term("Miles Davis", "   "))
        // ICY 标题本身已含艺人时不重复拼接
        assertEquals("Miles Davis - So What", RadioSongArtworkRules.term("Miles Davis", "Miles Davis - So What"))
    }

    @Test fun searchUrlEncodesQueryAndRejectsBlank() {
        assertNull(RadioSongArtworkRules.searchUrl("", " "))
        val url = RadioSongArtworkRules.searchUrl("周杰伦", "晴天")
        assertEquals(
            "https://itunes.apple.com/search?media=music&entity=song&limit=1&term=%E5%91%A8%E6%9D%B0%E4%BC%A6%20%E6%99%B4%E5%A4%A9",
            url,
        )
        assertEquals(
            "https://itunes.apple.com/search?media=music&entity=song&limit=1&term=Miles%20Davis%20So%20What",
            RadioSongArtworkRules.searchUrl("Miles Davis", "So What"),
        )
    }

    @Test fun parseArtworkUpgradesTo600AndRequiresHttps() {
        val raw = """{"resultCount":1,"results":[{"trackName":"So What","artworkUrl100":"https://is1.mzstatic.com/image/100x100bb.jpg","artworkUrl60":"https://is1.mzstatic.com/image/60x60bb.jpg"}]}"""
        assertEquals("https://is1.mzstatic.com/image/600x600bb.jpg", RadioSongArtworkRules.parseArtwork(raw))
        val fallback60 = """{"resultCount":1,"results":[{"artworkUrl60":"https://is1.mzstatic.com/image/60x60bb.jpg"}]}"""
        assertEquals("https://is1.mzstatic.com/image/600x600bb.jpg", RadioSongArtworkRules.parseArtwork(fallback60))
        assertNull(RadioSongArtworkRules.parseArtwork("""{"resultCount":0,"results":[]}"""))
        assertNull(RadioSongArtworkRules.parseArtwork("{}"))
        assertNull(RadioSongArtworkRules.parseArtwork("not json"))
        assertNull(RadioSongArtworkRules.parseArtwork("""{"results":[{"artworkUrl100":"http://is1.mzstatic.com/image/100x100bb.jpg"}]}"""))
        assertNull(RadioSongArtworkRules.upgradeArtwork(null))
    }
}