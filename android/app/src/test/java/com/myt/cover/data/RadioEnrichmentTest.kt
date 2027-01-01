package com.myt.cover.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioEnrichmentTest {

    @Test
    fun parsesVersionFileAndOnlyUpdatesWhenGeneratedAtDiffers() {
        val version = """{"schema":1,"generatedAt":"2026-12-29T20:08:45Z","file":"radio-catalog-update.json"}"""
        assertEquals("2026-12-29T20:08:45Z", RadioParsing.parseUpdateVersion(version))
        assertNull(RadioParsing.parseUpdateVersion("""{"schema":2,"generatedAt":"2026-12-29T20:08:45Z"}"""))
        assertNull(RadioParsing.parseUpdateVersion("""{"schema":1,"generatedAt":""}"""))
        assertNull(RadioParsing.parseUpdateVersion("not json"))
        assertFalse(RadioParsing.updateVersionDiffers("2026-12-29T20:08:45Z", "2026-12-29T20:08:45Z"))
        assertTrue(RadioParsing.updateVersionDiffers("2026-12-30T00:00:00Z", "2026-12-29T20:08:45Z"))
        assertTrue(RadioParsing.updateVersionDiffers("2026-12-29T20:08:45Z", ""))
        assertFalse(RadioParsing.updateVersionDiffers(null, "2026-12-29T20:08:45Z"))
    }

    @Test
    fun parsesSparseGithubPagesOverridesWithoutNameOrUrl() {
        val raw = """
            {
              "schema": 1,
              "generatedAt": "2026-12-30T00:00:00Z",
              "total": 2,
              "enriched": 2,
              "stations": [
                {
                  "stationuuid": "uuid-1",
                  "favicon": "https://cdn.example.com/one.png",
                  "homepage": "https://one.example.com/",
                  "city": "广州",
                  "codec": "AAC",
                  "bitrate": 128,
                  "alt_urls": ["https://alt.example.com/stream"],
                  "epg_config": "{\"url\":\"https://epg.example.com\"}",
                  "now_playing_config": "{\"url\":\"https://np.example.com\"}",
                  "meta_type": "cool"
                },
                {
                  "stationuuid": "uuid-2",
                  "hq": true,
                  "lyrics_offset_ms": 500
                }
              ]
            }
        """.trimIndent()
        val list = RadioParsing.parseOverrides(raw)
        assertEquals(2, list.size)
        val first = list[0]
        assertEquals("uuid-1", first.id)
        assertEquals("", first.url)
        assertEquals("", first.name)
        assertEquals("https://cdn.example.com/one.png", first.favicon)
        assertEquals("广州", first.city)
        assertEquals("AAC", first.codec)
        assertEquals(128, first.bitrate)
        assertEquals(listOf("https://alt.example.com/stream"), first.altUrls)
        assertEquals("{\"url\":\"https://epg.example.com\"}", first.epgConfig)
        assertEquals("{\"url\":\"https://np.example.com\"}", first.nowPlayingConfig)
        assertEquals("cool", first.metaType)
        assertTrue(list[1].hq)
        assertEquals(500, list[1].lyricsOffsetMs)
    }

    @Test
    fun mergeAppliesOverridesByIdAndDoesNotCreateSparseStations() {
        val seed = RadioStation(
            id = "uuid-1",
            name = "Seed FM",
            url = "https://stream.example.com/live",
            country = "China",
            city = "",
            favicon = "",
            codec = "",
            bitrate = 0,
            homepage = "",
        )
        val override = RadioStation(
            id = "uuid-1",
            name = "",
            url = "",
            favicon = "https://cdn.example.com/seed.png",
            homepage = "https://seed.example.com/",
            city = "广州",
            codec = "MP3",
            bitrate = 192,
        )
        val unmatched = RadioStation(
            id = "uuid-missing",
            name = "",
            url = "",
            favicon = "https://cdn.example.com/missing.png",
        )
        val merged = RadioParsing.mergeStations(
            primary = emptyList(),
            extras = listOf(override, unpack(override), seed, unmatched),
        )
        assertEquals(1, merged.size)
        val station = merged[0]
        assertEquals("Seed FM", station.name)
        assertEquals("https://stream.example.com/live", station.url)
        assertEquals("https://cdn.example.com/seed.png", station.favicon)
        assertEquals("https://seed.example.com/", station.homepage)
        assertEquals("广州", station.city)
        assertEquals("MP3", station.codec)
        assertEquals(192, station.bitrate)
        assertEquals("China", station.country)
    }

    @Test
    fun mergeKeepsExistingNonBlankValuesAndOnlyFillsMissing() {
        val seed = RadioStation(
            id = "uuid-1",
            name = "Seed FM",
            url = "https://stream.example.com/live",
            favicon = "https://already.example.com/logo.png",
            homepage = "https://already.example.com/",
            codec = "HLS",
            bitrate = 320,
            city = "上海",
        )
        val override = RadioStation(
            id = "uuid-1",
            name = "",
            url = "",
            favicon = "https://new.example.com/logo.png",
            homepage = "https://new.example.com/",
            codec = "MP3",
            bitrate = 64,
            city = "广州",
        )
        val merged = RadioParsing.mergeStations(emptyList(), listOf(override, seed))
        assertEquals(1, merged.size)
        val station = merged[0]
        assertEquals("https://already.example.com/logo.png", station.favicon)
        assertEquals("https://already.example.com/", station.homepage)
        assertEquals("HLS", station.codec)
        assertEquals(320, station.bitrate)
        assertEquals("上海", station.city)
    }

    @Test
    fun mergeCanMatchOverrideByUrlWhenIdDiffers() {
        val seed = RadioStation(
            id = "cooltv:foo_1",
            name = "Cool FM",
            url = "https://stream.example.com/cool",
            favicon = "",
        )
        val hosted = RadioStation(
            id = "another-id",
            name = "Cool FM",
            url = "https://stream.example.com/cool",
            favicon = "https://cdn.example.com/cool.png",
        )
        val merged = RadioParsing.mergeStations(listOf(seed), listOf(hosted))
        assertEquals(1, merged.size)
        assertEquals("https://cdn.example.com/cool.png", merged[0].favicon)
        assertEquals("cooltv:foo_1", merged[0].id)
    }

    private fun unpack(s: RadioStation): RadioStation = s.copy(name = "", url = "")
}