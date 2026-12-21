package com.myt.cover

import com.myt.cover.data.RadioCatalogSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioCatalogSourcesTest {

    @Test
    fun fallbackIncludesCoreStationsAndAllSomafmChannels() {
        val all = RadioCatalogSources.fallbackStations()
        assertEquals(13 + 51, all.size)
        assertTrue(all.all { it.url.startsWith("https://") && it.name.isNotBlank() && it.builtin })
        assertTrue(all.all { it.homepage.isBlank() || com.myt.cover.data.RadioParsing.homepageUrl(it.homepage) != null })
        assertEquals(51, all.count { it.homepage.startsWith("https://somafm.com/") })
        assertEquals(51, all.count { it.id.startsWith("builtin:") && (it.homepage.startsWith("https://somafm.com/")) })
        listOf("builtin:groovesalad", "builtin:lush", "builtin:deepspaceone", "builtin:dronezone").forEach { id ->
            assertTrue("legacy id $id", all.any { it.id == id })
        }
        listOf("builtin:somafm:beatblender", "builtin:somafm:sf1033", "builtin:somafm:groovesalad2").forEach { id ->
            assertTrue("new soma id $id", all.any { it.id == id })
        }
        assertTrue(all.any { it.id == "builtin:swr3" })
        assertTrue(all.any { it.matches("news") })
        assertTrue(all.any { it.matches("music") })
        assertTrue(all.any { it.matches("talk") })
    }

    @Test
    fun parsesSomafmChannelsWithStreamUrlTagsAndLegacyIds() {
        val raw = """
            {"channels":[
              {"id":"beatblender","title":"Beat Blender","genre":"electronic","image":"https://api.somafm.com/logos/120/beatblender120.png"},
              {"id":"groovesalad","title":"Groove Salad","genre":"ambient|electronic"},
              {"id":"sfinsf","title":"SF in SF","genre":"spoken"},
              {"id":"scanner","title":"SF Police Scanner","genre":"live|news"},
              {"id":"bad id","title":"Bad","genre":"music"},
              {"id":"beatblender","title":"Dup","genre":"electronic"}
            ]}
        """.trimIndent()
        val stations = RadioCatalogSources.parseSomaFmStations(raw)
        assertEquals(4, stations.size)

        val beat = stations[0]
        assertEquals("builtin:somafm:beatblender", beat.id)
        assertEquals("SomaFM Beat Blender", beat.name)
        assertEquals("https://ice1.somafm.com/beatblender-128-mp3", beat.url)
        assertEquals("https://somafm.com/beatblender/", beat.homepage)
        assertEquals("https://api.somafm.com/logos/120/beatblender120.png", beat.favicon)
        assertEquals("MP3", beat.codec)
        assertEquals(128, beat.bitrate)
        assertTrue(beat.builtin)
        assertTrue(beat.tags.contains("electronic"))
        assertTrue(beat.matches("music"))

        val groove = stations[1]
        assertEquals("builtin:groovesalad", groove.id)
        assertTrue(groove.favicon.startsWith("https://api.somafm.com/logos/120/groovesalad120.png"))

        val spoken = stations[2]
        assertEquals("builtin:somafm:sfinsf", spoken.id)
        assertTrue(spoken.tags.contains("talk"))
        assertTrue(spoken.matches("talk"))
        assertFalse(spoken.matches("music"))

        val scanner = stations[3]
        assertTrue(scanner.matches("news"))
        assertFalse(scanner.matches("music"))
        assertTrue(RadioCatalogSources.parseSomaFmStations("not json").isEmpty())
        assertTrue(RadioCatalogSources.parseSomaFmStations("").isEmpty())
    }

    @Test
    fun parsesM3uHomepageGroupLogoAndSkipsInsecureOrDuplicateUrls() {
        val raw = "\uFEFF" + """
            #EXTM3U
            # Group: Test
            # Homepage: https://one.example/
            #EXTINF:-1,One, Radio
            https://stream.example/one/128k.mp3
            #EXTINF:-1 tvg-logo="http://insecure.example/logo.png" group-title="News;Talk",Two News
            https://stream.example/two
            #EXTINF:-1 tvg-logo="https://cdn.example/three.png" group-title="Jazz;Pop",Three HTTP
            http://stream.example/three
            #EXTINF:-1,Four
            https://stream.example/four.aac?token=1
            #EXTINF:-1,Duplicate
            https://stream.example/one/128k.mp3
        """.trimIndent()
        val stations = RadioCatalogSources.parseM3uStations(
            raw = raw,
            idPrefix = "t",
            defaultTags = "music",
            tagsFor = { group -> if (group.contains("News")) "news, talk" else "music, " + group.lowercase() },
            country = "TestLand",
        )
        assertEquals(3, stations.size)

        val one = stations[0]
        assertEquals("One, Radio", one.name)
        assertEquals("https://stream.example/one/128k.mp3", one.url)
        assertEquals("https://one.example/", one.homepage)
        assertEquals("music", one.tags)
        assertEquals("MP3", one.codec)
        assertEquals(128, one.bitrate)
        assertEquals("TestLand", one.country)
        assertFalse(one.builtin)
        assertTrue(one.id.startsWith("t:"))

        val two = stations[1]
        assertEquals("Two News", two.name)
        assertEquals("news, talk", two.tags)
        assertEquals("", two.favicon)
        assertEquals("", two.homepage)

        val four = stations[2]
        assertEquals("Four", four.name)
        assertEquals("AAC", four.codec)
        assertEquals(0, four.bitrate)
        assertEquals("music", four.tags)
    }

    @Test
    fun parsesDeroverdaWithGenreTagOverrides() {
        val allRaw = """
            #EXTM3U
            # Homepage: https://a.example/
            #EXTINF:-1,Alpha
            https://a.example/stream
            # Homepage: https://b.example/
            #EXTINF:-1,Beta
            https://b.example/stream
            #EXTINF:-1,Gamma HTTP
            http://g.example/stream
        """.trimIndent()
        val genres = mapOf(
            "electronic" to "#EXTINF:-1,Alpha\nhttps://a.example/stream",
            "news-spoken-word" to "#EXTINF:-1,Alpha\nhttps://a.example/stream\n#EXTINF:-1,Beta\nhttps://b.example/stream",
        )
        val stations = RadioCatalogSources.parseDeroverdaStations(allRaw, genres)
        assertEquals(2, stations.size)
        val alpha = stations.first { it.name == "Alpha" }
        assertEquals("https://a.example/", alpha.homepage)
        assertTrue(alpha.id.startsWith("deroverda:"))
        assertTrue(alpha.tags.contains("electronic"))
        assertTrue(alpha.tags.contains("news"))
        assertTrue(alpha.tags.contains("music"))
        assertTrue(alpha.matches("news"))
        assertTrue(alpha.matches("music"))

        val beta = stations.first { it.name == "Beta" }
        assertTrue(beta.tags.contains("news"))
        assertTrue(beta.tags.contains("talk"))
        assertFalse(beta.tags.contains("music"))
        assertEquals("unknown slug, music", RadioCatalogSources.deroverdaGenreTags("unknown-slug"))
    }

    @Test
    fun infersCodecAndBitrateFromStreamUrl() {
        assertEquals("HLS", RadioCatalogSources.inferCodec("https://stream.example/live/index.m3u8?x=1"))
        assertEquals("MP3", RadioCatalogSources.inferCodec("https://stream.example/live/64k.mp3"))
        assertEquals("", RadioCatalogSources.inferCodec("https://stream.example/live/icecast"))
        assertEquals(64, RadioCatalogSources.inferBitrate("https://stream.example/live/64k.mp3"))
        assertEquals(128, RadioCatalogSources.inferBitrate("https://stream.example/live/foo-128k"))
        assertEquals(0, RadioCatalogSources.inferBitrate("https://stream.example/live/10000"))
        assertNotNull(RadioCatalogSources.parseSomaFmStations("""[{"id":"lush","title":"Lush","genre":"electronic"}]""").firstOrNull())
    }
}