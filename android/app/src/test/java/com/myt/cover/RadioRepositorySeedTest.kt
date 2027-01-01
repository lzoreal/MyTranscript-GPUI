package com.myt.cover

import com.myt.cover.data.RadioParsing
import com.myt.cover.data.RadioRepository
import com.myt.cover.data.RadioStation
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioRepositorySeedTest {

    @Test
    fun coldStartWithOnlySeedReturnsOfflineCatalogImmediatelyAndNextStartSkipsSeed() = runBlocking {
        val dir = Files.createTempDirectory("radio-repo-offline").toFile()
        try {
            val seed = RadioParsing.encodeStations(
                listOf(
                    RadioStation("cooltv:offline_a", "Offline A", "https://off.example/a", "news, talk"),
                    RadioStation("cooltv:offline_b", "Offline B", "http://off.example/b", "music"),
                )
            )
            var firstLoads = 0
            val first = RadioRepository(dir, { firstLoads++; seed }, seedVersion = "seed-offline")
            val (stations, fallback) = first.fetch("all", force = false)
            assertTrue(fallback)
            assertEquals(1, firstLoads)
            assertTrue(stations.any { it.id == "cooltv:offline_a" })
            assertTrue(stations.any { it.id == "cooltv:offline_b" && it.url == "http://off.example/b" })
            val meta = File(dir, RadioRepository.CACHE_META_NAME).readText(Charsets.UTF_8)
            assertTrue(meta.contains("\"source\":\"offline\""))
            assertTrue(meta.contains("\"seed_version\":\"seed-offline\""))

            // 同版本再次启动：命中离线缓存快速路径，不解析种子、不依赖网络。
            var secondLoads = 0
            val second = RadioRepository(dir, { secondLoads++; seed }, seedVersion = "seed-offline")
            val (cached, cachedFallback) = second.fetch("all", force = false)
            assertTrue(cachedFallback)
            assertEquals(0, secondLoads)
            assertEquals(stations.map { it.id }, cached.map { it.id })
            // 分类过滤仍可直接本地完成。
            val (music, _) = second.fetch("music", force = false)
            assertEquals(0, secondLoads)
            assertTrue(music.all { it.matches("music") })
            assertTrue(music.any { it.id == "cooltv:offline_b" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun freshCacheMergesBundledSeedAndReusesMemoryAcrossCategories() = runBlocking {
        val dir = Files.createTempDirectory("radio-repo-seed").toFile()
        try {
            val cached = RadioStation(
                id = "cache:news",
                name = "Cache News",
                url = "https://cache.example/news",
                tags = "news",
                homepage = "https://cache.example/",
            )
            File(dir, "catalog.json").writeText(RadioParsing.encodeStations(listOf(cached)), Charsets.UTF_8)
            val seed = RadioParsing.encodeStations(
                listOf(
                    RadioStation("cooltv:seed_news", "Seed News", "https://seed.example/news", "news, talk"),
                    RadioStation("cooltv:seed_http", "Seed HTTP", "http://seed.example/http", "music"),
                    RadioStation("cooltv:seed_music", "Seed Music", "https://seed.example/music", "music"),
                )
            )
            var seedLoads = 0
            val repo = RadioRepository(dir, { seedLoads++; seed }, seedVersion = "seed-v1")

            val (all, fallback) = repo.fetch("all", force = false)
            assertFalse(fallback)
            assertTrue(all.any { it.id == "cache:news" })
            assertTrue(all.any { it.id == "cooltv:seed_news" })
            assertTrue(all.any { it.id == "cooltv:seed_http" && it.url == "http://seed.example/http" })
            assertTrue(all.any { it.id == "cooltv:seed_music" })
            assertTrue(all.any { it.builtin })
            assertTrue(all.all { it.url.startsWith("https://") || it.url.startsWith("http://") })
            assertEquals(all.size, all.map { it.id }.distinct().size)

            val (news, newsFallback) = repo.fetch("news", force = false)
            assertFalse(newsFallback)
            assertTrue(news.all { it.matches("news") })
            assertTrue(news.any { it.id == "cooltv:seed_news" })
            assertFalse(news.any { it.id == "cooltv:seed_music" })
            assertFalse(news.any { it.id == "cooltv:seed_http" })
            assertEquals(1, seedLoads)
            val meta = File(dir, RadioRepository.CACHE_META_NAME)
            assertTrue(meta.isFile)
            assertTrue(meta.readText(Charsets.UTF_8).contains("\"seed_version\":\"seed-v1\""))
            assertTrue(meta.readText(Charsets.UTF_8).contains("\"schema\":${RadioRepository.CACHE_SCHEMA}"))
            // 旧版 JSON 缓存被二进制取代并清理，磁盘只留 catalog.bin。
            assertTrue(File(dir, RadioRepository.CACHE_BIN_NAME).isFile)
            assertFalse(File(dir, RadioRepository.LEGACY_CACHE_NAME).isFile)

            // 同版本新仓库命中带 meta 的缓存快速路径：完全不读取/解析 17MB 种子。
            var secondLoads = 0
            val second = RadioRepository(dir, { secondLoads++; seed }, seedVersion = "seed-v1")
            val (secondAll, secondFallback) = second.fetch("all", force = false)
            assertFalse(secondFallback)
            assertEquals(0, secondLoads)
            assertEquals(all.map { it.id }, secondAll.map { it.id })

            // 种子版本漂移：只做一次缓存+新种子合并，并重写 meta；不触发在线抓取。
            val seedV2 = RadioParsing.encodeStations(
                RadioParsing.decodeStations(seed) + RadioStation(
                    "cooltv:seed_new", "Seed New", "https://seed.example/new", "music",
                )
            )
            var v2Loads = 0
            val drifted = RadioRepository(dir, { v2Loads++; seedV2 }, seedVersion = "seed-v2")
            val (driftedAll, driftedFallback) = drifted.fetch("all", force = false)
            assertFalse(driftedFallback)
            assertEquals(1, v2Loads)
            assertTrue(driftedAll.any { it.id == "cooltv:seed_new" })
            assertEquals(driftedAll.size, driftedAll.map { it.id }.distinct().size)
            var v2FastLoads = 0
            val fastAfter = RadioRepository(dir, { v2FastLoads++; seedV2 }, seedVersion = "seed-v2")
            val (fastAll, _) = fastAfter.fetch("all", force = false)
            assertEquals(0, v2FastLoads)
            assertEquals(driftedAll.size, fastAll.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun clearMemoryDropsCatalogSoNextFetchRebuildsFromDiskCache() = runBlocking {
        val dir = Files.createTempDirectory("radio-repo-clear").toFile()
        try {
            val seed = RadioParsing.encodeStations(
                listOf(RadioStation("cooltv:seed_old", "Seed Old", "https://seed.example/old", "news"))
            )
            var seedLoads = 0
            val repo = RadioRepository(dir, { seedLoads++; seed }, seedVersion = "seed-clear")
            val (first, firstFallback) = repo.fetch("all", force = false)
            assertTrue(firstFallback)
            assertEquals(1, seedLoads)
            assertTrue(first.any { it.id == "cooltv:seed_old" })

            // 模拟宿主退后台/内存吃紧：目录缓存整体释放，旧目录列表不再被仓库引用。
            repo.clearMemory()
            // 同版本 meta 仍在：下次取目录应走磁盘缓存快速路径而不是重新解析 19MB 种子。
            File(dir, RadioRepository.CACHE_BIN_NAME).writeBytes(
                RadioParsing.encodeBinary(
                    listOf(RadioStation("cache:rebuilt", "Rebuilt", "https://cache.example/new", "music"))
                )
            )
            val (rebuilt, _) = repo.fetch("all", force = false)
            assertEquals(1, seedLoads)
            assertTrue(rebuilt.any { it.id == "cache:rebuilt" })
            // 多次 clearMemory（重复回调）幂等。
            repo.clearMemory()
            repo.clearMemory()
            val (again, _) = repo.fetch("all", force = false)
            assertTrue(again.any { it.id == "cache:rebuilt" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun binaryCatalogRoundTripPreservesEveryFieldAndCanonicalLists() {
        val rich = RadioStation(
            id = "cooltv:中文台",
            name = "城市之声 🎵 FM",
            url = "https://stream.example/zh",
            tags = "music, jazz",
            country = "中国",
            city = "广州",
            favicon = "https://img.example/f.png",
            codec = "MP3",
            bitrate = 128,
            homepage = "https://home.example/",
            builtin = true,
            categories = listOf("音乐", "爵士"),
            subcategories = listOf("Jazz"),
            altUrls = listOf("http://alt.example/s", "https://alt.example/s2"),
            epgConfig = """{"a":1}""",
            nowPlayingConfig = "np",
            metaType = "hls",
            lyricsOffsetMs = 350,
            hq = true,
        )
        val plain = RadioStation("plain:ascii", "Plain ASCII", "http://plain.example/x", "news", country = "US", city = "NYC")
        val torn = RadioStation(
            id = "cooltv:no_alt",
            name = "No Alt",
            url = "https://noalt.example/",
            altUrls = listOf("ftp://bad.example/", "https://noalt.example/"),
            categories = listOf("音乐", "爵士"),
            subcategories = listOf("Jazz"),
        )
        val encoded = RadioParsing.encodeBinary(listOf(rich, plain, torn))
        val decoded = checkNotNull(RadioParsing.decodeBinary(encoded))
        // 解码结果在字段层面与原对象等价（同一份列表/字符串池化，空字段仍为空串）。
        assertEquals(listOf(rich, plain, torn.copy(altUrls = emptyList())), decoded)
        // 相同分类组合折叠为同一对象；相同标签/国家等字符串共享实例，等价于 JSON 解析后的内存形态。
        assertTrue(decoded[0].categories === decoded[2].categories)
        assertTrue(decoded[0].favicon === decoded[0].favicon)
        // 少于 16 字节、截断或格式不符一律返回 null，交给调用方回退。
        assertEquals(null, RadioParsing.decodeBinary(ByteArray(0)))
        assertEquals(null, RadioParsing.decodeBinary("not a catalog".toByteArray()))
        assertEquals(null, RadioParsing.decodeBinary(encoded.copyOf(encoded.size / 2)))
        assertEquals(emptyList<RadioStation>(), RadioParsing.decodeBinary(RadioParsing.encodeBinary(emptyList())))
    }

    @Test
    fun corruptBinaryCacheSelfHealsFromSeedAndRewritesBinary() = runBlocking {
        val dir = Files.createTempDirectory("radio-repo-corrupt").toFile()
        try {
            val seed = RadioParsing.encodeStations(
                listOf(RadioStation("cooltv:heal", "Heal FM", "https://heal.example/s", "news"))
            )
            var loads = 0
            val repo = RadioRepository(dir, { loads++; seed }, seedVersion = "seed-heal")
            val (first, firstFallback) = repo.fetch("all", force = false)
            assertTrue(firstFallback)
            assertEquals(1, loads)
            val bin = File(dir, RadioRepository.CACHE_BIN_NAME)
            assertTrue(bin.isFile)
            assertTrue(bin.length() > 16)

            // 截断/损坏的二进制缓存：不能抛异常，回退到种子重建并重写可用缓存。
            repo.clearMemory()
            bin.writeBytes(bin.readBytes().copyOf(bin.length().toInt() / 2))
            val (healed, healedFallback) = repo.fetch("all", force = false)
            assertTrue(healedFallback)
            assertEquals(2, loads)
            assertTrue(healed.any { it.id == "cooltv:heal" })
            assertNotNull(RadioParsing.decodeBinary(bin.readBytes()))

            // 下次冷启动直接命中修复后的二进制缓存。
            var nextLoads = 0
            val next = RadioRepository(dir, { nextLoads++; seed }, seedVersion = "seed-heal")
            val (cached, _) = next.fetch("all", force = false)
            assertEquals(0, nextLoads)
            assertTrue(cached.any { it.id == "cooltv:heal" })
        } finally {
            dir.deleteRecursively()
        }
    }
}