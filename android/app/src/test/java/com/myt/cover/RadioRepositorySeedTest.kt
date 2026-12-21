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
            val repo = RadioRepository(dir) {
                seedLoads++
                seed
            }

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
        } finally {
            dir.deleteRecursively()
        }
    }
}