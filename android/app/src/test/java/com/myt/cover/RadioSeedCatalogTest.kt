package com.myt.cover

import com.myt.cover.data.RadioParsing
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioSeedCatalogTest {

    @Test
    fun bundledSeedCatalogIsValidUniqueAndCoversBothStreamSchemes() {
        val candidates = listOf(
            File("../../assets/radio/catalog_seed.json"),
            File("../assets/radio/catalog_seed.json"),
            File("assets/radio/catalog_seed.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("shared catalog_seed.json not found, cwd=${File(".").absolutePath}")
        val stations = RadioParsing.parseStations(file.readText(Charsets.UTF_8))
        assertTrue("seed size=${stations.size}", stations.size >= 36000)
        assertEquals(stations.size, stations.map { it.url.lowercase() }.distinct().size)
        assertEquals(stations.size, stations.map { it.id }.distinct().size)
        assertTrue(stations.all { (it.url.startsWith("https://") || it.url.startsWith("http://")) && it.name.isNotBlank() })
        val httpCount = stations.count { it.url.startsWith("http://") }
        assertTrue("http count=$httpCount", httpCount >= 13000)
        assertTrue("https count=${stations.size - httpCount}", stations.size - httpCount >= 21000)
        assertTrue(stations.all { it.homepage.isBlank() || RadioParsing.homepageUrl(it.homepage) != null })
        assertTrue(stations.any { it.id.startsWith("cooltv:") })
        assertTrue(stations.any { it.id.startsWith("deroverda:") })
        // iprd 直连源：目录扩到 7.9 万（Radio Browser 全量）后占比下降，从 1.9 万降到约 1.18 万。
        assertTrue(stations.count { it.id.startsWith("iprd:") } >= 10_000)
        assertTrue(stations.any { it.country == "中国" })
        assertTrue("all stations need categories", stations.all { it.categories.isNotEmpty() })
        assertTrue("all stations need subcategories", stations.all { it.subcategories.isNotEmpty() })
        assertTrue("all stations need display tags", stations.all { it.tags.isNotBlank() })
        assertTrue(stations.count { it.matches("news") } >= 6500)
        assertTrue(stations.count { it.matches("music") } >= 22000)
        assertTrue(stations.count { it.matches("talk") } >= 4500)
        assertTrue(stations.count { it.matches("sports") } >= 800)
        assertTrue(stations.count { it.matches("culture") } >= 900)
        assertTrue(stations.count { it.matches("lifestyle") } >= 450)
        assertTrue(stations.count { it.matches("religion") } >= 2000)
        assertTrue(stations.count { it.matches("entertainment") } >= 700)
        assertTrue(stations.count { it.matches("kids") } >= 120)
        assertTrue(stations.count { it.matches("jazz") } >= 900)
        assertTrue(stations.count { it.matches("classical") } >= 1000)
        assertTrue(stations.any { it.tags.contains("·") })

        val taxonomyFile = listOf(
            File("../../assets/radio/taxonomy.json"),
            File("../assets/radio/taxonomy.json"),
            File("assets/radio/taxonomy.json"),
        ).firstOrNull { it.isFile } ?: error("shared taxonomy.json not found")
        val taxonomy = JSONObject(taxonomyFile.readText(Charsets.UTF_8))
        assertEquals("myt-radio-semantic-v1", taxonomy.getString("classifier"))
        assertEquals(stations.size, taxonomy.getInt("seed_count"))
        assertEquals(file.length(), taxonomy.getLong("seed_bytes"))
        val sha = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
        assertEquals(sha, taxonomy.getString("seed_sha256"))
        assertTrue(taxonomy.getJSONArray("categories").length() >= 9)
    }
}