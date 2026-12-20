package com.myt.cover

import com.myt.cover.data.RadioParsing
import com.myt.cover.data.RadioStation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioParsingTest {

    @Test
    fun parsesHttpsStationsAndSkipsInsecureOrBroken() {
        val raw = """
            [
              {"stationuuid":"a1","name":"News One","url_resolved":"https://stream.example/news","tags":"news,talk","country":"Germany","city":"Berlin","codec":"MP3","bitrate":128},
              {"stationuuid":"b2","name":"HTTP Only","url_resolved":"http://stream.example/live","tags":"music"},
              {"stationuuid":"c3","name":"Music FM","url":"https://stream.example/music.mp3","tags":"music,jazz","bitrate":192},
              {"stationuuid":"d4","name":"News One","url_resolved":"https://stream.example/news","tags":"news"},
              {"stationuuid":"e5","name":"","url_resolved":"https://stream.example/empty"}
            ]
        """.trimIndent()
        val stations = RadioParsing.parseStations(raw)
        assertEquals(2, stations.size)
        assertEquals("a1", stations[0].id)
        assertEquals("https://stream.example/news", stations[0].url)
        assertTrue(stations[0].matches("news"))
        assertFalse(stations[0].matches("music"))
        assertEquals("c3", stations[1].id)
        assertTrue(stations[1].matches("music"))
        assertTrue(RadioParsing.parseStations("").isEmpty())
    }

    @Test
    fun encodeDecodePreservesStationsAndBuiltinFlag() {
        val input = listOf(
            RadioStation("x1", "Test Radio", "https://example.com/live", "music", "China", "Shanghai", codec = "AAC", bitrate = 64, builtin = true),
            RadioStation("x2", "Other Radio", "https://example.com/other", "news"),
        )
        val encoded = RadioParsing.encodeStations(input)
        val decoded = RadioParsing.decodeStations(encoded)
        assertEquals(input, decoded)
        assertTrue(decoded[0].builtin)
        assertFalse(decoded[1].builtin)
    }

    @Test
    fun fallbackStationsAreAllHttpsAndSupportCategories() {
        val all = RadioParsing.fallbackStations()
        assertTrue(all.size >= 8)
        assertTrue(all.all { it.url.startsWith("https://") && it.name.isNotBlank() && it.builtin })
        assertTrue(all.any { it.matches("news") })
        assertTrue(all.any { it.matches("music") })
        assertTrue(all.any { it.matches("talk") })
    }
}
