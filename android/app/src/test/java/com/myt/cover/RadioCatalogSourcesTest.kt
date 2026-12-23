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
    fun parsesM3uHomepageGroupLogoAndBothStreamSchemes() {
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
            #EXTINF:-1,Bad Host
            https:///no-host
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
        assertEquals(4, stations.size)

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

        val three = stations[2]
        assertEquals("Three HTTP", three.name)
        assertEquals("http://stream.example/three", three.url)
        assertEquals("https://cdn.example/three.png", three.favicon)
        assertEquals("music, jazz, pop", three.tags)
        assertEquals("", three.codec)
        assertEquals(0, three.bitrate)

        val four = stations[3]
        assertEquals("Four", four.name)
        assertEquals("https://stream.example/four.aac?token=1", four.url)
        assertEquals("AAC", four.codec)
        assertEquals(0, four.bitrate)
        assertEquals("music", four.tags)
        assertTrue(stations.none { it.url.contains("no-host") })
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
        assertEquals(3, stations.size)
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
        val gamma = stations.first { it.name == "Gamma HTTP" }
        assertEquals("http://g.example/stream", gamma.url)
        assertEquals("music", gamma.tags)
        assertTrue(gamma.id.startsWith("deroverda:"))
        assertEquals("unknown slug, music", RadioCatalogSources.deroverdaGenreTags("unknown-slug"))
    }

    @Test
    fun parsesCoolTvAggregatorWithHttpsPreferenceHttpFallbackAndStableIds() {
        val raw = """
            {"total":6,"data":[
              {"sid":"name:cnr1","name":" 央广中国之声 ","stream_url":"http://a.example/http.mp3;https://a.example/cnr1/64k.mp3","stream_exts":"mp3;hls","category":"新闻谈话","country":"中国","location":"北京","logo":"https://cooltv.top/logo/1.webp","epg_api":{"url":"https://epg.example/list","method":"POST","body":"date={date}","list":"data","title":"name"},"now_playing":{"url":"https://np.example/now","title":"song","artwork":"cover"},"replay_api":"/api/replay","meta_type":"ajmide","lyrics_offset_ms":20000,"hq":true},
              {"sid":"music:fm","name":"Music FM","stream_url":"https://a.example/music/128k.mp3","category":"欧美流行","country":"France","logo":"http://insecure.example/logo.png"},
              {"sid":"live:hls","name":"HLS Live","stream_url":"https://a.example/live/index.m3u8","stream_exts":"hls","category":"综合","country":"Germany","logo":"https://cooltv.top/logo/3.webp"},
              {"sid":"bad","name":"HTTP Only","stream_url":"http://a.example/only.mp3","category":"音乐"},
              {"sid":"name:cnr1","name":"Duplicate URL","stream_url":"https://a.example/cnr1/64k.mp3","category":"音乐"},
              {"sid":"proxy","name":"Relative Proxy","stream_url":"/proxy/foo;/api/stream/bar","category":"音乐"},
              {"sid":"dup-sid","name":"Same Sid Other Stream","stream_url":"https://a.example/other","category":"音乐"},
              {"sid":"dup-sid","name":"Same Sid Another Stream","stream_url":"https://a.example/another","stream_exts":"m3u8","category":"   "},
              {"sid":"","name":"No Sid","stream_url":"https://a.example/nosid","stream_exts":"m3u8","category":""}
            ]}
        """.trimIndent()
        val stations = RadioCatalogSources.parseCoolTvStations(raw)
        assertEquals(8, stations.size)
        assertEquals(stations.size, stations.map { it.id }.distinct().size)
        assertEquals(stations.size, stations.map { it.url }.distinct().size)

        val cnr = stations[0]
        val cnrUrl = "https://a.example/cnr1/64k.mp3"
        assertEquals("cooltv:name_cnr1_${Integer.toHexString(cnrUrl.hashCode())}", cnr.id)
        assertEquals("央广中国之声", cnr.name)
        assertEquals(cnrUrl, cnr.url)
        assertEquals("https://cooltv.top/logo/1.webp", cnr.favicon)
        assertEquals("中国", cnr.country)
        assertEquals("北京", cnr.city)
        assertEquals("MP3", cnr.codec)
        assertEquals(64, cnr.bitrate)
        assertEquals(listOf("http://a.example/http.mp3"), cnr.altUrls)
        assertEquals(listOf(cnrUrl, "http://a.example/http.mp3"), cnr.playableUrls)
        assertTrue(cnr.epgConfig.contains("\"url\":\"https://epg.example/list\""))
        assertTrue(cnr.nowPlayingConfig.contains("\"title\":\"song\""))
        assertEquals("/api/replay", cnr.replayApi)
        assertEquals("ajmide", cnr.metaType)
        assertEquals(20000, cnr.lyricsOffsetMs)
        assertTrue(cnr.hq)
        assertTrue(cnr.tags.contains("news"))
        assertTrue(cnr.tags.contains("talk"))
        assertTrue(cnr.matches("news"))
        assertFalse(cnr.matches("music"))
        assertFalse(cnr.builtin)

        val music = stations[1]
        assertEquals("", music.favicon)
        assertEquals("MP3", music.codec)
        assertEquals(128, music.bitrate)
        assertTrue(music.tags.contains("欧美流行"))
        assertTrue(music.matches("music"))
        assertFalse(music.matches("news"))

        val hls = stations[2]
        assertEquals("HLS", hls.codec)
        assertTrue(hls.tags.contains("talk"))
        assertTrue(hls.tags.contains("music"))
        assertTrue(hls.matches("talk"))

        val httpOnly = stations[3]
        val httpUrl = "http://a.example/only.mp3"
        assertEquals("HTTP Only", httpOnly.name)
        assertEquals(httpUrl, httpOnly.url)
        assertEquals("cooltv:bad_${Integer.toHexString(httpUrl.hashCode())}", httpOnly.id)
        assertEquals("MP3", httpOnly.codec)
        assertEquals("music, 音乐", httpOnly.tags)
        assertTrue(httpOnly.matches("music"))

        val proxy = stations[4]
        assertEquals("Relative Proxy", proxy.name)
        assertEquals("https://cooltv.top/proxy/foo", proxy.url)
        assertEquals(listOf("https://cooltv.top/api/stream/bar"), proxy.altUrls)
        assertTrue(proxy.matches("music"))

        val sameSid1 = stations[5]
        val sameSid2 = stations[6]
        assertTrue(sameSid1.id.startsWith("cooltv:dup-sid_"))
        assertTrue(sameSid2.id.startsWith("cooltv:dup-sid_"))
        assertTrue(sameSid1.id != sameSid2.id)
        assertEquals("HLS", sameSid2.codec)
        assertEquals("music", sameSid2.tags)

        val noSid = stations[7]
        assertTrue(noSid.id.startsWith("cooltv:h"))
        assertEquals("HLS", noSid.codec)
        assertEquals("music", noSid.tags)
        assertTrue(stations.none { it.name == "Proxy Reject" })

        assertTrue(RadioCatalogSources.parseCoolTvStations("not json").isEmpty())
        assertTrue(RadioCatalogSources.parseCoolTvStations("""{"data":[]}""").isEmpty())
        assertTrue(RadioCatalogSources.parseCoolTvStations("").isEmpty())
    }

    @Test
    fun mapsCoolTvCategoriesToFilterableTags() {
        assertEquals("music", RadioCatalogSources.coolTvTags(""))
        assertTrue(RadioCatalogSources.coolTvTags("音乐").contains("music"))
        assertTrue(RadioCatalogSources.coolTvTags("音乐").contains("音乐"))
        assertTrue(RadioCatalogSources.coolTvTags("交通").contains("talk"))
        assertTrue(RadioCatalogSources.coolTvTags("交通").contains("music"))
        assertTrue(RadioCatalogSources.coolTvTags("财经").contains("news"))
        assertFalse(RadioCatalogSources.coolTvTags("财经").contains("music"))
        assertTrue(RadioCatalogSources.coolTvTags("英语新闻谈话").contains("news"))
        assertTrue(RadioCatalogSources.coolTvTags("儿童节目").contains("music"))
        assertTrue(RadioCatalogSources.coolTvTags("古典音乐").contains("古典音乐"))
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