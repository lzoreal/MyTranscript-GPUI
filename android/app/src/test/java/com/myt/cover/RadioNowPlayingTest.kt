package com.myt.cover

import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioNowPlayingProvider
import com.myt.cover.data.RadioNowPlayingRules
import com.myt.cover.data.RadioParsing
import com.myt.cover.data.RadioStation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioNowPlayingTest {

    private fun station(name: String, homepage: String = "", url: String = "", id: String = "t") =
        RadioStation(id = id, name = name, url = url, homepage = homepage)

    @Test fun providerMatchesOnlyStationsWithKnownNowPlayingApi() {
        val builtins = RadioParsing.fallbackStations().associateBy { it.id }
        assertEquals(RadioNowPlayingProvider.SOMAFM, RadioNowPlayingRules.providerFor(builtins.getValue("builtin:groovesalad")))
        assertEquals(RadioNowPlayingProvider.SOMAFM, RadioNowPlayingRules.providerFor(builtins.getValue("builtin:lush")))
        assertEquals(RadioNowPlayingProvider.RADIO_PARADISE, RadioNowPlayingRules.providerFor(builtins.getValue("builtin:radioparadise")))
        assertEquals(RadioNowPlayingProvider.SR, RadioNowPlayingRules.providerFor(builtins.getValue("builtin:sr_p1")))
        assertEquals(RadioNowPlayingProvider.SR, RadioNowPlayingRules.providerFor(builtins.getValue("builtin:sr_p2")))
        assertEquals(RadioNowPlayingProvider.SR, RadioNowPlayingRules.providerFor(builtins.getValue("builtin:sr_p3")))
        assertEquals(RadioNowPlayingProvider.SR, RadioNowPlayingRules.providerFor(builtins.getValue("builtin:sr_p4_stockholm")))
        assertEquals(RadioNowPlayingProvider.NONE, RadioNowPlayingRules.providerFor(builtins.getValue("builtin:npo1")))
        assertEquals(RadioNowPlayingProvider.NONE, RadioNowPlayingRules.providerFor(builtins.getValue("builtin:swr3")))
        assertEquals(RadioNowPlayingProvider.NONE, RadioNowPlayingRules.providerFor(station("KRAL FM", "https://www.kralmuzik.com.tr/")))
    }

    @Test fun channelIdsComeFromUrlHomepageOrKnownNames() {
        assertEquals("groovesalad", RadioNowPlayingRules.somafmChannelId(
            station("SomaFM Groove Salad", "https://somafm.com/groovesalad/", "https://ice1.somafm.com/groovesalad-128-mp3")
        ))
        assertEquals("deepspaceone", RadioNowPlayingRules.somafmChannelId(
            station("SomaFM Deep Space One (128k MP3)", "https://somafm.com/deepspaceone/")
        ))
        assertEquals("specials", RadioNowPlayingRules.somafmChannelId(
            station("SomaFM Specials", "https://somafm.com/specials/")
        ))
        assertEquals("sf1033", RadioNowPlayingRules.somafmChannelId(
            station("SomaFM SF 10-33", "https://somafm.com/sf1033/", "https://ice1.somafm.com/sf1033-128-mp3")
        ))
        assertEquals("groovesalad2", RadioNowPlayingRules.somafmChannelId(
            station("SomaFM Groove Salad 2", "https://somafm.com/groovesalad2/", "https://ice1.somafm.com/groovesalad2-128-mp3")
        ))
        assertEquals("groovesalad2", RadioNowPlayingRules.somafmChannelId(
            station("Weird", url = "https://api.somafm.com/groovesalad2256.pls")
        ))
        assertEquals("sf1033", RadioNowPlayingRules.somafmChannelId(
            station("X", id = "builtin:somafm:sf1033")
        ))
        val beat = RadioParsing.fallbackStations().first { it.id == "builtin:somafm:beatblender" }
        assertEquals(RadioNowPlayingProvider.SOMAFM, RadioNowPlayingRules.providerFor(beat))
        assertEquals("beatblender", RadioNowPlayingRules.somafmChannelId(beat))
        assertEquals(0, RadioNowPlayingRules.radioParadiseChannel(
            station("Radio Paradise Main Mix", "https://radioparadise.com/", "https://stream.radioparadise.com/aac-320")
        ))
        assertEquals(1, RadioNowPlayingRules.radioParadiseChannel(station("Radio Paradise Mellow Mix")))
        assertEquals(2, RadioNowPlayingRules.radioParadiseChannel(station("Radio Paradise Rock Mix")))
        assertEquals(132, RadioNowPlayingRules.srChannelId(
            station("Sveriges Radio P1", "https://www.sverigesradio.se/topsy/direkt/srapi/132.mp3")
        ))
        assertEquals(163, RadioNowPlayingRules.srChannelId(station("Sveriges Radio P2", id = "builtin:sr_p2")))
        assertEquals(701, RadioNowPlayingRules.srChannelId(station("Sveriges Radio P4 Stockholm")))
        assertNull(RadioNowPlayingRules.srChannelId(station("Sveriges Radio P5")))
    }

    @Test fun icyParsesArtistTitleAndGermanVonFormat() {
        val soma = RadioNowPlayingRules.fromIcy(
            station("SomaFM Groove Salad"),
            "Eastern Sun - Gravity",
        )
        assertEquals("Gravity", soma?.title)
        assertEquals("Eastern Sun", soma?.artist)
        assertEquals("ICY 流内元数据", soma?.source)

        val rp = RadioNowPlayingRules.fromIcy(
            station("Radio Paradise Main Mix"),
            "Mark–Almond - The City",
        )
        assertEquals("The City", rp?.title)
        assertEquals("Mark–Almond", rp?.artist)

        val heart = RadioNowPlayingRules.fromIcy(station("Heart 80s"), "Kajagoogoo - Too Shy")
        assertEquals("Too Shy", heart?.title)
        assertEquals("Kajagoogoo", heart?.artist)

        val dlf = RadioNowPlayingRules.fromIcy(
            station("Deutschlandfunk Kultur"),
            "Back To Black von Amy Winehouse",
        )
        assertEquals("Back To Black", dlf?.title)
        assertEquals("Amy Winehouse", dlf?.artist)

        val armisa = RadioNowPlayingRules.fromIcy(
            station("Radio Armisa"),
            "Giovanni Mordini, Giuseppe Mordini, Michele Mordini - Vecchi Passati",
        )
        assertEquals("Vecchi Passati", armisa?.title)
        assertEquals("Giovanni Mordini, Giuseppe Mordini, Michele Mordini", armisa?.artist)
    }

    @Test fun icyStripsStationPrefixWithoutMisreadingNpoShowTitles() {
        val npo1 = RadioNowPlayingRules.fromIcy(
            station("NPO Radio 1"),
            "NPO Radio 1 - NOS Radio 1 Journaal - NOS",
        )
        assertEquals("NOS Radio 1 Journaal - NOS", npo1?.title)
        assertEquals("", npo1?.artist)

        val npo3 = RadioNowPlayingRules.fromIcy(
            station("NPO 3FM"),
            "NPO 3FM - 3FM Serious Request - BNNVARA",
        )
        assertEquals("3FM Serious Request - BNNVARA", npo3?.title)

        val npoKlassiek = RadioNowPlayingRules.fromIcy(
            station("NPO Klassiek"),
            "NPO Klassiek - De Ochtend - KRO-NCRV",
        )
        assertEquals("De Ochtend - KRO-NCRV", npoKlassiek?.title)

        val classical = RadioNowPlayingRules.fromIcy(
            station("NPO Klassiek"),
            "Britten, Benjamin - A boy was born, op.3 - Variatie nr.3, \"Jesu, as thou art our saviour\"",
        )
        assertEquals(
            "Britten, Benjamin - A boy was born, op.3 - Variatie nr.3, \"Jesu, as thou art our saviour\"",
            classical?.title,
        )
    }

    @Test fun icyRejectsEmptyStationNameOnlyAndControlNoise() {
        val dlf = station("Deutschlandfunk")
        assertNull(RadioNowPlayingRules.fromIcy(dlf, null))
        assertNull(RadioNowPlayingRules.fromIcy(dlf, "   \u0000  "))
        assertNull(RadioNowPlayingRules.fromIcy(dlf, "Deutschlandfunk"))
        assertNull(RadioNowPlayingRules.fromIcy(dlf, "deutschlandfunk"))
        assertNull(RadioNowPlayingRules.fromIcy(station("NPO Radio 1"), "NPO Radio 1 - "))
        val cleaned = RadioNowPlayingRules.fromIcy(dlf, "  \u0001Deutschlandfunk Kultur\u0000 - \"Live\"  ")
        assertEquals("Live", cleaned?.title)
    }

    @Test fun parseSomaFmMatchesChannelAndUsesLargeImage() {
        val raw = """
            {"channels":[
              {"id":"lush","title":"Lush","lastPlaying":"Moby - Porcelain","largeimage":"https://api.somafm.com/logos/256/lush256.png","image":"https://api.somafm.com/logos/120/lush120.png"},
              {"id":"groovesalad","title":"Groove Salad","lastPlaying":"Northcape - Arrive Ruttledge Col","largeimage":"https://api.somafm.com/logos/256/groovesalad256.png"}
            ]}
        """.trimIndent()
        val n = RadioNowPlayingRules.parseSomaFm(raw, "groovesalad", "builtin:groovesalad", 123L)
        assertNotNull(n)
        assertEquals("Arrive Ruttledge Col", n?.title)
        assertEquals("Northcape", n?.artist)
        assertEquals("https://api.somafm.com/logos/256/groovesalad256.png", n?.coverUrl)
        assertEquals("SomaFM", n?.source)
        assertEquals(123L, n?.fetchedAt)
        assertNull(RadioNowPlayingRules.parseSomaFm(raw, "missing", "x"))
    }

    @Test fun parseSomaFmReturnsNullWhenLastPlayingMissing() {
        val raw = """{"channels":[{"id":"lush","title":"Lush","lastPlaying":""}]}"""
        assertNull(RadioNowPlayingRules.parseSomaFm(raw, "lush", "x"))
        assertNull(RadioNowPlayingRules.parseSomaFm("not json", "lush", "x"))
    }

    @Test fun parseRadioParadiseReadsAlbumAndCoverWithHttpsFallback() {
        val raw = """
            {"time":100,"artist":"Mark\u2013Almond","title":"The City","album":"The Best of Mark-Almond","year":"1971",
             "cover":"https://img.radioparadise.com/covers/l/7160.jpg",
             "cover_med":"http://insecure.example.com/med.jpg"}
        """.trimIndent()
        val n = RadioNowPlayingRules.parseRadioParadise(raw, "builtin:radioparadise", 456L)
        assertEquals("The City", n?.title)
        assertEquals("Mark–Almond", n?.artist)
        assertEquals("The Best of Mark-Almond", n?.album)
        assertEquals("Mark–Almond · The Best of Mark-Almond", n?.secondary)
        assertEquals("https://img.radioparadise.com/covers/l/7160.jpg", n?.coverUrl)
        assertEquals("Radio Paradise", n?.source)

        val fallback = RadioNowPlayingRules.parseRadioParadise(
            """{"artist":"A","title":"B","cover":"","cover_med":"https://img.example.com/med.jpg"}""",
            "s",
        )
        assertEquals("https://img.example.com/med.jpg", fallback?.coverUrl)
        assertNull(RadioNowPlayingRules.parseRadioParadise("""{"artist":"A","title":""}""", "s"))
        assertNull(RadioNowPlayingRules.parseRadioParadise("{bad", "s"))
    }

    @Test fun parseSrUsesOnlyCurrentSongAndIgnoresPreviousSong() {
        val withCurrent = """
            {"playlist":{"previoussong":{"title":"Animal","artist":"Katseye","albumname":"Old"},
             "song":{"title":"Come Whatever, Come What May","artist":"My Marianne & Jonathan Johansson",
                     "albumname":"Songs","description":"My Marianne & Jonathan Johansson - Come Whatever, Come What May"},
             "channel":{"id":164,"name":"P3"}}}
        """.trimIndent()
        val n = RadioNowPlayingRules.parseSrRightNow(withCurrent, "builtin:sr_p3", 789L)
        assertEquals("Come Whatever, Come What May", n?.title)
        assertEquals("My Marianne & Jonathan Johansson", n?.artist)
        assertEquals("Songs", n?.album)
        assertEquals("Sveriges Radio", n?.source)
        assertEquals(789L, n?.fetchedAt)

        val previousOnly = """
            {"playlist":{"previoussong":{"title":"Animal","artist":"Katseye"},"channel":{"id":132,"name":"P1"}}}
        """.trimIndent()
        assertNull(RadioNowPlayingRules.parseSrRightNow(previousOnly, "builtin:sr_p1"))

        val composerFallback = """
            {"playlist":{"song":{"title":"Sonata","artist":"","composer":"Henry Eccles","albumname":"Attached"}}}
        """.trimIndent()
        assertEquals("Henry Eccles", RadioNowPlayingRules.parseSrRightNow(composerFallback, "s")?.artist)
    }

    @Test fun mergePrefersApiAndUsesIcyForMissingArtist() {
        val api = RadioNowPlaying("s", "The City", "", "The Best of Mark-Almond", "https://img/c.jpg", "Radio Paradise")
        val icy = RadioNowPlaying("s", "The City", "Mark–Almond", "", "", "ICY 流内元数据")
        val merged = RadioNowPlayingRules.merge(api, icy)
        assertEquals("Radio Paradise", merged?.source)
        assertEquals("Mark–Almond", merged?.artist)
        assertEquals("The Best of Mark-Almond", merged?.album)
        assertEquals("https://img/c.jpg", merged?.coverUrl)

        assertEquals(icy, RadioNowPlayingRules.merge(null, icy))
        assertEquals(api, RadioNowPlayingRules.merge(api, null))
        assertNull(RadioNowPlayingRules.merge(null, null))
    }

    @Test fun repeatedPollKeepsFirstObservedAnchorForSameTrack() {
        val first = RadioNowPlaying("s", "The City", "Mark–Almond", fetchedAt = 1_000L)
        val second = RadioNowPlaying("s", "The City", "Mark–Almond", fetchedAt = 31_000L)
        assertEquals(1_000L, RadioNowPlayingRules.withAnchor(first, second)?.fetchedAt)

        // 只有一方带观测时间时沿用有效锚点；换歌才使用新的观测时刻。
        val noAnchor = first.copy(fetchedAt = 0L)
        assertEquals(1_000L, RadioNowPlayingRules.withAnchor(first, noAnchor)?.fetchedAt)
        assertEquals(1_000L, RadioNowPlayingRules.withAnchor(noAnchor, first)?.fetchedAt)
        val nextSong = RadioNowPlaying("s", "Another Song", "Mark–Almond", fetchedAt = 61_000L)
        assertEquals(61_000L, RadioNowPlayingRules.withAnchor(first, nextSong)?.fetchedAt)
        assertNull(RadioNowPlayingRules.withAnchor(first, null))
    }

    @Test fun sameTrackAllowsArtistFilledLaterButRejectsDifferentArtist() {
        val api = RadioNowPlaying("s", "The City", "", fetchedAt = 1_000L)
        val icy = RadioNowPlaying("s", "The City", "Mark–Almond", fetchedAt = 2_000L)
        assertTrue(RadioNowPlayingRules.sameTrack(api, icy))
        // API 与 ICY 是同一首歌时用更早的观测时间，合并后仍保留 ICY 补全的艺人。
        val merged = RadioNowPlayingRules.merge(api, icy)
        assertEquals(1_000L, merged?.fetchedAt)
        assertEquals("Mark–Almond", merged?.artist)

        val otherArtist = RadioNowPlaying("s", "The City", "Someone Else", fetchedAt = 5_000L)
        assertFalse(RadioNowPlayingRules.sameTrack(icy, otherArtist))
        assertEquals(5_000L, RadioNowPlayingRules.withAnchor(icy, otherArtist)?.fetchedAt)
    }

    @Test fun httpsUrlValidationRejectsInsecureAndWhitespace() {
        assertTrue(RadioNowPlayingRules.isHttpsUrl("https://img.example.com/a.jpg"))
        assertFalse(RadioNowPlayingRules.isHttpsUrl("http://img.example.com/a.jpg"))
        assertFalse(RadioNowPlayingRules.isHttpsUrl("https://img.example.com/a b.jpg"))
        assertFalse(RadioNowPlayingRules.isHttpsUrl(""))
    }
}