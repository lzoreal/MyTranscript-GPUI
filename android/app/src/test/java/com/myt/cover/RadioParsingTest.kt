package com.myt.cover

import com.myt.cover.data.RadioParsing
import com.myt.cover.data.RadioStation
import com.myt.cover.data.stationMono
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioParsingTest {

    @Test
    fun parsesHttpAndHttpsStationsAndSkipsBroken() {
        val raw = """
            [
              {"stationuuid":"a1","name":"News One","url_resolved":"https://stream.example/news","tags":"news,talk","country":"Germany","city":"Berlin","codec":"MP3","bitrate":128},
              {"stationuuid":"b2","name":"HTTP Only","url_resolved":"http://stream.example/live","tags":"music"},
              {"stationuuid":"c3","name":"Music FM","url":"https://stream.example/music.mp3","tags":"music,jazz","bitrate":192},
              {"stationuuid":"d4","name":"News One","url_resolved":"https://stream.example/news","tags":"news"},
              {"stationuuid":"e5","name":"","url_resolved":"https://stream.example/empty"},
              {"stationuuid":"f6","name":"Bad Host","url_resolved":"https:///no-host"},
              {"stationuuid":"f7","name":"FTP","url_resolved":"ftp://stream.example/live"}
            ]
        """.trimIndent()
        val stations = RadioParsing.parseStations(raw)
        assertEquals(3, stations.size)
        assertEquals("a1", stations[0].id)
        assertEquals("https://stream.example/news", stations[0].url)
        assertTrue(stations[0].matches("news"))
        assertFalse(stations[0].matches("music"))

        assertEquals("b2", stations[1].id)
        assertEquals("http://stream.example/live", stations[1].url)
        assertTrue(stations[1].matches("music"))

        assertEquals("c3", stations[2].id)
        assertTrue(stations[2].matches("music"))
        assertTrue(RadioParsing.parseStations("").isEmpty())
    }

    @Test
    fun prefersHttpsUrlWhenAvailableAndFallsBackToHttpOnly() {
        val raw = """
            [
              {"stationuuid":"h1","name":"Prefer HTTPS","url_resolved":"http://stream.example/live.mp3","url":"https://stream.example/live.mp3"},
              {"stationuuid":"h2","name":"Both HTTP","url_resolved":"http://stream.example/a","url":"http://stream.example/b"},
              {"stationuuid":"h3","name":"Resolved HTTPS","url_resolved":"https://stream.example/ok","url":"http://stream.example/old"},
              {"stationuuid":"h4","name":"Only Plain URL","url":"http://stream.example/only"}
            ]
        """.trimIndent()
        val stations = RadioParsing.parseStations(raw)
        assertEquals(4, stations.size)
        assertEquals("https://stream.example/live.mp3", stations[0].url)
        assertEquals("h2", stations[1].id)
        assertEquals("http://stream.example/a", stations[1].url)
        assertEquals("h3", stations[2].id)
        assertEquals("https://stream.example/ok", stations[2].url)
        assertEquals("h4", stations[3].id)
        assertEquals("http://stream.example/only", stations[3].url)
    }

    @Test
    fun encodeDecodePreservesStationsAndBuiltinFlag() {
        val input = listOf(
            RadioStation("x1", "Test Radio", "https://example.com/live", "music", "China", "Shanghai", codec = "AAC", bitrate = 64, homepage = "https://example.com/", builtin = true),
            RadioStation("x2", "Other Radio", "https://example.com/other", "news"),
        )
        val encoded = RadioParsing.encodeStations(input)
        val decoded = RadioParsing.decodeStations(encoded)
        assertEquals(input, decoded)
        assertTrue(decoded[0].builtin)
        assertFalse(decoded[1].builtin)
    }

    @Test
    fun encodeDecodePreservesRadioMetadataAndAltUrls() {
        val input = RadioStation(
            id = "cooltv:meta",
            name = "Meta FM",
            url = "https://example.com/live.m3u8",
            tags = "音乐 · 流行",
            country = "中国",
            countryCode = "CN",
            language = "chinese,english",
            legacyIds = listOf("iprd:old", "rb:old"),
            homepageRaw = "https://img.example/logo.png",
            city = "北京",
            altUrls = listOf("https://mirror.example/live.m3u8", "http://backup.example/live"),
            epgConfig = "{\"url\":\"https://epg.example/{date}\",\"list\":\"data\",\"title\":\"name\"}",
            nowPlayingConfig = "{\"url\":\"https://np.example\",\"title\":\"song\",\"artwork\":\"cover\"}",
            metaType = "ajmide",
            lyricsOffsetMs = 20000,
            hq = true,
        )
        val decoded = RadioParsing.decodeStations(RadioParsing.encodeStations(listOf(input))).single()
        assertEquals(input, decoded)
        assertEquals(listOf(input.url, "https://mirror.example/live.m3u8", "http://backup.example/live"), decoded.playableUrls)
        // 紧凑二进制缓存同样保留 P1 新增字段。
        val binary = RadioParsing.decodeBinary(RadioParsing.encodeBinary(listOf(input)))
        assertEquals(listOf(input), binary)
    }

    @Test
    fun parsesGovernanceFieldsAndDoesNotRefillCleanedHomepage() {
        val raw = """
            [{"stationuuid":"cooltv:new","name":"New FM","url_resolved":"https://new.example/live",
              "country":"中国","country_code":"CN","language":"Chinese,English",
              "legacy_ids":["iprd:old"],"homepage":"","homepage_raw":"https://img.example/logo.png",
              "categories":["music"],"subcategories":["pop"],"tags":"音乐"}]
        """.trimIndent()
        val parsed = RadioParsing.parseStations(raw).single()
        assertEquals("CN", parsed.countryCode)
        assertEquals("chinese,english", parsed.language)
        assertEquals(listOf("iprd:old"), parsed.legacyIds)
        assertEquals("https://img.example/logo.png", parsed.homepageRaw)
        // 在线补全试图回填 homepage 时，homepageRaw 非空应阻止。
        val online = RadioStation(
            id = "rb:new", name = "New FM Online", url = "https://new.example/live",
            homepage = "https://bad.example/logo.png", countryCode = "CN",
        )
        val merged = RadioParsing.mergeStations(listOf(parsed), listOf(online), "all")
        assertEquals(1, merged.size)
        assertTrue(merged.single().homepage.isBlank())
        assertEquals("CN", merged.single().countryCode)
        assertEquals(listOf("iprd:old"), merged.single().legacyIds)
    }

    @Test
    fun mergeStationsEnrichesOldCacheEntryWithSeedMetadataWithoutOverwritingExisting() {
        val oldCache = RadioStation(
            id = "cooltv:old",
            name = "Old FM",
            url = "https://old.example/live",
            tags = "音乐 · 流行",
            categories = listOf("music"),
            subcategories = listOf("pop"),
        )
        val seed = oldCache.copy(
            city = "上海",
            epgConfig = "{\"url\":\"https://epg.example\"}",
            altUrls = listOf("https://old.example/backup"),
            nowPlayingConfig = "{\"url\":\"https://np.example\"}",
            metaType = "ajmide",
            lyricsOffsetMs = 15000,
            hq = true,
        )
        val merged = RadioParsing.mergeStations(RadioParsing.fallbackStations(), listOf(oldCache) + seed, "all")
        val enriched = merged.first { it.url == "https://old.example/live" }
        assertEquals("上海", enriched.city)
        assertEquals("{\"url\":\"https://epg.example\"}", enriched.epgConfig)
        assertEquals(listOf("https://old.example/backup"), enriched.altUrls)
        assertEquals("{\"url\":\"https://np.example\"}", enriched.nowPlayingConfig)
        assertEquals("ajmide", enriched.metaType)
        assertEquals(15000, enriched.lyricsOffsetMs)
        assertTrue(enriched.hq)
        assertEquals(1, merged.count { it.url == "https://old.example/live" })
    }

    @Test
    fun writeStationsStreamsLargeCatalogInChunksWithoutBreakingJson() {
        val input = (0 until 600).map { i ->
            RadioStation(
                id = "chunk:$i",
                name = "Chunk Station $i ${"名称".repeat(8)}",
                url = "https://chunk.example/$i",
                tags = "music,news",
            )
        }
        val out = java.io.StringWriter(1024)
        RadioParsing.writeStations(out, input)
        val decoded = RadioParsing.parseStations(out.toString())
        assertEquals(input.size, decoded.size)
        assertEquals(input, decoded)
    }

    @Test
    fun fallbackStationsAreAllHttpsAndSupportCategories() {
        val all = RadioParsing.fallbackStations()
        assertTrue(all.size >= 8)
        assertTrue(all.all { it.url.startsWith("https://") && it.name.isNotBlank() && it.builtin })
        assertTrue(all.any { it.matches("news") })
        assertTrue(all.any { it.matches("music") })
        assertTrue(all.any { it.matches("talk") })
        assertTrue(all.any { RadioParsing.homepageUrl(it.homepage) != null })
        assertTrue(all.all { it.homepage.isBlank() || RadioParsing.homepageUrl(it.homepage) != null })
    }

    @Test
    fun homepageUrlAcceptsOnlyHttpLinksWithoutWhitespaceOrMissingHost() {
        assertEquals("https://somafm.com/groovesalad/", RadioParsing.homepageUrl("  https://somafm.com/groovesalad/  "))
        assertEquals("http://example.com/radio?x=1", RadioParsing.homepageUrl("http://example.com/radio?x=1"))
        assertEquals(null, RadioParsing.homepageUrl(""))
        assertEquals(null, RadioParsing.homepageUrl("javascript:alert(1)"))
        assertEquals(null, RadioParsing.homepageUrl("ftp://example.com/"))
        assertEquals(null, RadioParsing.homepageUrl("https:///no-host"))
        assertEquals(null, RadioParsing.homepageUrl("https://example.com/a b"))
    }

    @Test
    fun mergeStationsKeepsOnlineEntriesAndAddsMissingScheduleBuiltins() {
        val primary = listOf(
            RadioStation("online:swr3", "SWR3", "https://stream.example/swr3", homepage = "https://swr3.de/"),
            RadioStation("online:dlf", "Deutschlandfunk | DLF | MP3 128k", "https://stream.example/dlf", homepage = "https://www.deutschlandfunk.de/"),
        )
        val extras = RadioParsing.fallbackStations()
        val merged = RadioParsing.mergeStations(primary, extras, "all")
        assertEquals(extras.size, merged.size)
        assertEquals("online:swr3", merged.first { it.name == "SWR3" }.id)
        assertEquals("online:dlf", merged.first { it.name.startsWith("Deutschlandfunk |") }.id)
        assertTrue(merged.any { it.id == "builtin:sr_p1" })
        assertTrue(merged.any { it.id == "builtin:npo_klassiek" })
        assertTrue(merged.any { it.id == "builtin:dlf_kultur" })
        assertEquals(1, merged.count { it.homepage.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/') == "deutschlandfunk.de" })

        val news = RadioParsing.mergeStations(primary.filter { it.matches("news") }, extras, "news")
        assertTrue(news.all { it.matches("news") })
        assertTrue(news.any { it.id == "builtin:sr_p1" })
        assertFalse(news.any { it.id == "builtin:npo_klassiek" })
    }

    @Test
    fun mergeStationsDedupesByStreamUrlAcrossSources() {
        val primary = listOf(RadioStation("a", "Alpha FM", "https://stream.example/same", homepage = "https://a.example/"))
        val extras = listOf(
            RadioStation("b", "Alpha FM 128k", "https://stream.example/same", homepage = "https://other.example/"),
            RadioStation("c", "Beta FM", "https://stream.example/beta"),
        )
        val merged = RadioParsing.mergeStations(primary, extras, "all")
        assertEquals(2, merged.size)
        assertEquals("a", merged[0].id)
        assertEquals("c", merged[1].id)
    }

    @Test
    fun mergeStationsKeepsSameNameInOtherCountriesAndSharedGroupHomepage() {
        val primary = listOf(
            RadioStation("cn", "Radio 1", "https://stream.cn/1", country = "China"),
            RadioStation("flaix1", "Flaix 93.8", "https://stream.example/flaix1", homepage = "https://flaixandorra.com/", country = "Andorra"),
            RadioStation("flaix2", "Flaix BAC 93.8", "https://stream.example/flaix2", homepage = "https://flaixandorra.com/", country = "Andorra"),
        )
        val extras = listOf(
            RadioStation("uk", "Radio 1", "https://stream.uk/1", country = "United Kingdom"),
            RadioStation("flaix_dup", "Flaix 93.8", "https://mirror.example/flaix1", homepage = "https://www.flaixandorra.com", country = "Andorra"),
        )
        val merged = RadioParsing.mergeStations(primary, extras, "all")
        assertEquals(listOf("cn", "flaix1", "flaix2", "uk"), merged.map { it.id })
    }

    @Test
    fun mergeStationsCollapsesSomaFmBitrateVariants() {
        val primary = listOf(
            RadioStation(
                "builtin:somafm:beatblender", "SomaFM Beat Blender", "https://ice1.somafm.com/beatblender-128-mp3",
                homepage = "https://somafm.com/beatblender/",
            )
        )
        val extras = listOf(
            RadioStation(
                "rb:beatblender", "SomaFM Beat Blender (128k MP3)", "https://ice4.somafm.com/beatblender-128-mp3",
                homepage = "https://somafm.com/beatblender/", country = "The United States Of America",
            ),
            RadioStation(
                "dero:dronezone", "SomaFM - Drone Zone", "https://somafm.com/dronezone256.pls",
                homepage = "https://somafm.com/listen/",
            ),
            RadioStation(
                "rb:secret", "SomaFM Secret Agent", "https://ice4.somafm.com/secretagent-128-mp3",
                homepage = "https://somafm.com/secretagent/",
            ),
        )
        val withDrone = primary + RadioStation(
            "builtin:dronezone", "SomaFM Drone Zone", "https://ice1.somafm.com/dronezone-128-mp3",
            homepage = "https://somafm.com/dronezone/",
        )
        val merged = RadioParsing.mergeStations(withDrone, extras, "all")
        assertEquals(
            listOf("builtin:somafm:beatblender", "builtin:dronezone", "rb:secret"),
            merged.map { it.id },
        )
    }

    @Test
    fun parsesEnrichedCategoriesAndRoundTripsCacheEncoding() {
        val raw = """
            [
              {"stationuuid":"e1","name":"Flaix 93.8","url_resolved":"https://a.example/flaix","tags":"音乐 · 流行 · 热歌","source_tags":"Hits, Pop, Catalan","categories":["music"],"subcategories":["pop","hits"],"country":"Andorra"},
              {"stationuuid":"e2","name":"中国之声","url_resolved":"http://b.example/cnr","tags":"新闻 · 谈话","source_tags":"news, talk","categories":["news","talk"],"subcategories":["news","talk"],"country":"中国"}
            ]
        """.trimIndent()
        val stations = RadioParsing.parseStations(raw)
        assertEquals(2, stations.size)
        assertEquals(listOf("music"), stations[0].categories)
        assertEquals(listOf("pop", "hits"), stations[0].subcategories)
        assertTrue(stations[0].matches("pop"))
        assertTrue(stations[0].matches("jazz").not())
        assertTrue(stations[1].matches("news"))
        assertTrue(stations[1].matches("talk"))
        assertTrue(stations[1].matches("music").not())

        val encoded = RadioParsing.encodeStations(stations)
        val restored = RadioParsing.parseStations(encoded)
        assertEquals(stations.map { it.categories to it.subcategories }, restored.map { it.categories to it.subcategories })
        assertEquals(listOf("pop", "hits"), restored[0].subcategories)
        assertEquals("音乐 · 流行 · 热歌", restored[0].tags)
    }

    @Test
    fun mergesEnrichedTagsIntoHigherPriorityEntryWithSameIdentity() {
        val online = RadioStation(id = "rb:online", name = "Jazz FM", url = "https://jazz.example/live")
        val seed = RadioStation(
            id = "cooltv:jazz", name = "Jazz FM", url = "https://jazz.example/live",
            tags = "音乐 · 爵士", categories = listOf("music"), subcategories = listOf("jazz"),
        )
        val merged = RadioParsing.mergeStations(listOf(online), listOf(seed))
        assertEquals(1, merged.size)
        assertEquals("rb:online", merged[0].id)
        assertEquals("音乐 · 爵士", merged[0].tags)
        assertTrue(merged[0].matches("jazz"))
    }

    @Test
    fun infersClassificationForOnlineAndFallbackStationsMissingSeedMetadata() {
        val online = RadioStation(id = "rb:new", name = "Smooth Jazz Florida", url = "https://x.example/jazz", tags = "smooth jazz")
        val scanner = RadioStation(id = "builtin:somafm:scanner", name = "SomaFM SF Police Scanner", url = "https://ice1.somafm.com/scanner-128-mp3", tags = "live, news", homepage = "https://somafm.com/scanner/")
        val unknown = RadioStation(id = "x", name = "本地未知台", url = "https://x.example/u")
        val merged = RadioParsing.mergeStations(listOf(online), listOf(scanner, unknown))
        assertEquals(3, merged.size)
        assertEquals(listOf("music"), merged[0].categories)
        assertEquals(listOf("jazz"), merged[0].subcategories)
        assertEquals("音乐 · 爵士", merged[0].tags)
        assertTrue(merged[0].matches("jazz"))
        assertEquals(listOf("news"), merged[1].categories)
        assertEquals("新闻 · 综合新闻", merged[1].tags)
        assertTrue(merged[1].matches("news"))
        assertEquals(listOf("music"), merged[2].categories)
        assertEquals(listOf("variety"), merged[2].subcategories)
        assertEquals("音乐 · 综合", merged[2].tags)
    }

    @Test
    fun streamingParserHandlesWrappersEscapesNestedFieldsAndLegacyCsvCategories() {
        val raw = "\uFEFF{\"meta\":{\"v\":1},\"stations\":[" +
            "{\"stationuuid\":\"w1\",\"name\":\"Line\\n\\\"Quote\\\" 中\\u6587\",\"url_resolved\":\"https:\\/\\/stream.example\\/a?x=1\",\"tags\":\"news, talk\",\"bitrate\":\"128\",\"builtin\":true,\"categories\":\"news, talk\",\"subcategories\":[\"news\", \"talk\"],\"extra\":{\"nested\":[1,2,null]}}," +
            "{\"stationuuid\":\"w2\",\"name\":\"Null Media\",\"url_resolved\":null,\"url\":\"http://stream.example/b.mp3\",\"categories\":[\"music\", \"pop\"]}" +
            "],\"total\":2}"
        val stations = RadioParsing.parseStations(raw)
        assertEquals(2, stations.size)
        assertEquals("w1", stations[0].id)
        assertEquals("Line\n\"Quote\" 中文", stations[0].name)
        assertEquals("https://stream.example/a?x=1", stations[0].url)
        assertEquals(128, stations[0].bitrate)
        assertTrue(stations[0].builtin)
        assertEquals(listOf("news", "talk"), stations[0].categories)
        assertEquals(listOf("news", "talk"), stations[0].subcategories)
        assertEquals("w2", stations[1].id)
        assertEquals("http://stream.example/b.mp3", stations[1].url)
        assertEquals(listOf("music", "pop"), stations[1].categories)
        assertTrue(stations[1].subcategories.isEmpty())
    }

    @Test
    fun encodeStationsEscapesControlCharsAndSpecialCharactersForStreamingParser() {
        val input = RadioStation(
            id = "esc\\1",
            name = "A \"quoted\"\nline",
            url = "https://example.com/live?a=1&b=2",
            tags = "音乐 · 爵士\t\\",
            categories = listOf("music"),
            subcategories = listOf("jazz"),
        )
        val encoded = RadioParsing.encodeStations(listOf(input))
        assertFalse(encoded.contains("\n"))
        val decoded = RadioParsing.parseStations(encoded)
        assertEquals(listOf(input), decoded)
    }

    @Test
    fun parserSharesCategoryAndSubcategoryListsAcrossStationsSharingSameCombination() {
        val raw = """[
            {"stationuuid":"a","name":"A","url_resolved":"https://a.example/live","tags":"音乐 · 爵士","country":"China","codec":"MP3","categories":["music"],"subcategories":["jazz","chillout"]},
            {"stationuuid":"b","name":"B","url_resolved":"https://b.example/live","tags":"音乐 · 爵士","country":"China","codec":"MP3","categories":["music"],"subcategories":["jazz","chillout"]},
            {"stationuuid":"c","name":"C","url_resolved":"https://c.example/live","tags":"新闻","country":"France","codec":"AAC","categories":["news"],"subcategories":["news"]}
        ]""".trimIndent()
        val stations = RadioParsing.parseStations(raw)
        assertEquals(3, stations.size)
        // 37k 目录里高度重复的分类组合必须折叠为同一列表；内容相等但对象不同会放大常驻内存。
        assertSame(stations[0].categories, stations[1].categories)
        assertSame(stations[0].subcategories, stations[1].subcategories)
        assertSame(stations[0].tags, stations[1].tags)
        assertSame(stations[0].country, stations[1].country)
        assertSame(stations[0].codec, stations[1].codec)
        assertNotSame(stations[0].categories, stations[2].categories)
        assertEquals(listOf("music"), stations[0].categories)
        assertEquals(listOf("jazz", "chillout"), stations[0].subcategories)
    }

    @Test
    fun stationMonoNeverSplitsSurrogatePairs() {
        // 目录里存在 emoji 开头的台名；按 UTF-16 char 截断会留下孤立高代理项并让无障碍 XML 崩溃。
        assertEquals("RX", stationMono("📻Radio X"))
        assertEquals("RA", stationMono("📻Radio Antenne"))
        assertEquals("RC", stationMono("🎧 Radio Club"))
        assertEquals("SG", stationMono("SomaFM Groove Salad"))
        assertEquals("SU", stationMono("sun-tamil-radio"))
        assertEquals("AB", stationMono("Antenne Bayern"))
        assertEquals("中国", stationMono("中国之声"))
        // 纯 emoji 时保留完整 emoji（两个码点），不得截半。
        assertEquals("📻🎵", stationMono("📻🎵"))
        val mono = stationMono("📻Radio X")
        for (i in 0 until mono.length) {
            val c = mono[i]
            if (Character.isHighSurrogate(c)) assertTrue(Character.isLowSurrogate(mono[i + 1]))
        }
        assertFalse(mono.any { it == '\uFFFD' })
    }

    @Test
    fun deltaVersionAndPatchParsingRoundTrip() {
        val version = """{"schema":1,"generatedAt":"2026-12-31T00:00:00Z","file":"radio-catalog-full.json","deltas":[{"from":"2026-12-29T00:00:00Z","to":"2026-12-31T00:00:00Z","file":"radio-catalog-delta-a__b.json"}]}"""
        assertEquals("2026-12-31T00:00:00Z", RadioParsing.parseUpdateVersion(version))
        val refs = RadioParsing.parseDeltaRefs(version)
        assertEquals(1, refs.size)
        assertEquals("2026-12-29T00:00:00Z", refs[0].from)
        assertEquals("2026-12-31T00:00:00Z", refs[0].to)
        assertEquals("radio-catalog-delta-a__b.json", refs[0].file)

        val delta = """{"schema":1,"from":"2026-12-29T00:00:00Z","to":"2026-12-31T00:00:00Z","stations":[{"stationuuid":"a","name":"A New","url_resolved":"https://a.example/live","categories":["music"]}],"removed":["gone-1","gone-2"]}"""
        val stations = RadioParsing.parseStations(delta)
        assertEquals(1, stations.size)
        assertEquals("A New", stations[0].name)
        assertEquals("2026-12-29T00:00:00Z", RadioParsing.parseDeltaMeta(delta)?.from)
        assertEquals("2026-12-31T00:00:00Z", RadioParsing.parseDeltaMeta(delta)?.to)
        assertEquals(listOf("gone-1", "gone-2"), RadioParsing.parseDeltaRemoved(delta))
        assertNull(RadioParsing.parseDeltaMeta("""{"schema":2,"from":"a","to":"b"}"""))
    }
}
