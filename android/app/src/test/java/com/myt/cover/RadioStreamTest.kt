package com.myt.cover

import com.myt.cover.data.RadioStation
import com.myt.cover.data.RadioStreamRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioStreamTest {

    @Test fun cooltvHostsGetRefererAndBrowserUa() {
        val headers = RadioStreamRules.requestHeaders("https://cooltv.top/tv/kbs.php?id=kbs5")
        assertEquals("https://cooltv.top/", headers["Referer"])
        assertEquals("https://cooltv.top", headers["Origin"])
        assertTrue(headers["User-Agent"]!!.contains("Mozilla/5.0"))
        assertTrue(RadioStreamRules.requestHeaders("https://live.cooltv.top/a.m3u8").isNotEmpty())
        assertTrue(RadioStreamRules.requestHeaders("https://COOLTV.TOP/a").isNotEmpty())
    }

    @Test fun otherHostsDoNotLeakCoolReferer() {
        assertTrue(RadioStreamRules.requestHeaders("https://as-hls-ww-live.akamaized.net/x.m3u8").isEmpty())
        assertTrue(RadioStreamRules.requestHeaders("https://stream.example.com/live").isEmpty())
        assertTrue(RadioStreamRules.requestHeaders("not a url").isEmpty())
        assertFalse(RadioStreamRules.needsBrowserHeaders("cooltv.top.evil.com"))
        assertFalse(RadioStreamRules.needsBrowserHeaders("evilcooltv.top"))
    }

    @Test fun candidateUrlsKeepsOrderDedupesAndDropsBlanks() {
        val urls = RadioStreamRules.candidateUrls(
            " https://a.example/live ",
            listOf("https://b.example/live", "https://a.example/live", "  ", "https://c.example/live", "https://b.example/live"),
        )
        assertEquals(
            listOf("https://a.example/live", "https://b.example/live", "https://c.example/live"),
            urls,
        )
        assertEquals(listOf("https://a.example/live"), RadioStreamRules.candidateUrls("https://a.example/live", emptyList()))
    }

    @Test fun stationPlayableUrlsPlacesPrimaryFirstAndMatchesRuleList() {
        val station = RadioStation(
            id = "s",
            name = "Station",
            url = "https://primary.example/live",
            altUrls = listOf("https://backup.example/live", "https://primary.example/live", "https://backup2.example/live"),
        )
        assertEquals(
            listOf("https://primary.example/live", "https://backup.example/live", "https://backup2.example/live"),
            station.playableUrls,
        )
        assertEquals(station.playableUrls, RadioStreamRules.candidateUrls(station.url, station.altUrls))
    }

    @Test fun fallbackIndexAdvancesOnlyUntilLastRoute() {
        assertEquals(1, RadioStreamRules.nextRouteIndex(0, 3))
        assertEquals(2, RadioStreamRules.nextRouteIndex(1, 3))
        assertNull(RadioStreamRules.nextRouteIndex(2, 3))
        assertNull(RadioStreamRules.nextRouteIndex(0, 1))
    }
}