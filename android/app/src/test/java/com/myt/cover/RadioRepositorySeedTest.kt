package com.myt.cover

import com.myt.cover.data.RadioParsing
import com.myt.cover.data.RadioRepository
import com.myt.cover.data.RadioStation
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            File(dir, "catalog.json").writeText(
                RadioParsing.encodeStations(
                    listOf(RadioStation("cache:rebuilt", "Rebuilt", "https://cache.example/new", "music"))
                ),
                Charsets.UTF_8,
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
}