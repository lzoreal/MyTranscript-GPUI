package com.myt.cover

import com.myt.cover.data.RadioParsing
import java.io.File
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
        assertTrue(stations.count { it.id.startsWith("iprd:") } >= 19000)
        assertTrue(stations.any { it.country == "中国" })
        assertTrue(stations.count { it.matches("news") } >= 6500)
        assertTrue(stations.count { it.matches("music") } >= 22000)
        assertTrue(stations.count { it.matches("talk") } >= 4500)
    }
}