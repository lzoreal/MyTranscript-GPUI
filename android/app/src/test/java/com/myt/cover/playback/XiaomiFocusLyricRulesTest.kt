package com.myt.cover.playback

import com.myt.cover.data.RadioLyricLine
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XiaomiFocusLyricRulesTest {
    private val lines = listOf(
        RadioLyricLine(1_000L, "First line"),
        RadioLyricLine(5_000L, "Second & <line>"),
        RadioLyricLine(9_000L, "Third line"),
    )

    @Test fun hyperOsDetectionRequiresXiaomiVendorAndHyperOsBuild() {
        assertTrue(XiaomiFocusLyricRules.isHyperOsDevice("Xiaomi", "Xiaomi", "V816.0.1.0", "V816", "OS3.0.1.0"))
        assertTrue(XiaomiFocusLyricRules.isHyperOsDevice("Xiaomi", "Redmi", "OS2.0.1.0.ABC", "OS2.0", ""))
        assertTrue(XiaomiFocusLyricRules.isHyperOsDevice("Xiaomi", "POCO", "V816", "HYPEROS_3", ""))

        assertFalse(XiaomiFocusLyricRules.isHyperOsDevice("Xiaomi", "Xiaomi", "V816.0.1.0", "V816", ""))
        assertFalse(XiaomiFocusLyricRules.isHyperOsDevice("Google", "google", "OS3.0", "HYPEROS", "OS3.0"))
        assertFalse(XiaomiFocusLyricRules.isHyperOsDevice("samsung", "samsung", "OS3.0", "OS3.0", "OS3.0"))
    }

    @Test fun cleanTextCollapsesWhitespaceAndControlCharacters() {
        assertEquals("Hello World", XiaomiFocusLyricRules.cleanText("  Hello\n\tWorld\u0001  "))
        assertEquals("", XiaomiFocusLyricRules.cleanText(" \n\t "))
    }

    @Test fun clipKeepsSurrogatePairsIntact() {
        assertEquals("a…", XiaomiFocusLyricRules.clip("a😀b", 3))
        assertEquals("😀…", XiaomiFocusLyricRules.clip("😀😀😀", 3))
        assertEquals("abc", XiaomiFocusLyricRules.clip("abc", 3))
        assertEquals("…", XiaomiFocusLyricRules.clip("abc", 1))
        assertEquals("", XiaomiFocusLyricRules.clip("abc", 0))
    }

    @Test fun frameBeforeFirstLineShowsTrackAndNextLine() {
        val frame = XiaomiFocusLyricRules.frameFor(
            lines = lines,
            synced = true,
            positionMs = 0L,
            trackTitle = "Song Title",
            artist = "Artist",
            stationName = "Station",
        )
        assertNotNull(frame)
        frame!!
        assertEquals("Song Title", frame.currentLine)
        assertEquals("First line", frame.nextLine)
        assertEquals("Song Title", frame.aodTitle)
        assertEquals(-1, frame.lineIndex)
        assertTrue(frame.synced)
    }

    @Test fun frameAtActiveLineShowsCurrentAndNext() {
        val frame = XiaomiFocusLyricRules.frameFor(
            lines = lines,
            synced = true,
            positionMs = 5_500L,
            trackTitle = "Song Title",
            artist = "Artist",
            stationName = "Station",
        )!!
        assertEquals("Second & <line>", frame.currentLine)
        assertEquals("Third line", frame.nextLine)
        assertEquals("Second & <line>", frame.aodTitle)
        assertEquals("Second & <l…", frame.smallText)
        assertEquals(1, frame.lineIndex)
    }

    @Test fun frameLastLineHasNoNextLine() {
        val frame = XiaomiFocusLyricRules.frameFor(lines, true, 20_000L, "T", "A", "S")!!
        assertEquals("Third line", frame.currentLine)
        assertEquals("", frame.nextLine)
        assertEquals(2, frame.lineIndex)
    }

    @Test fun frameUnsyncedUsesFirstLineOnly() {
        val frame = XiaomiFocusLyricRules.frameFor(lines, false, 99_000L, "T", "A", "S")!!
        assertEquals("First line", frame.currentLine)
        assertEquals("", frame.nextLine)
        assertEquals(0, frame.lineIndex)
        assertFalse(frame.synced)
    }

    @Test fun frameWithoutLinesReturnsNull() {
        assertNull(XiaomiFocusLyricRules.frameFor(emptyList(), true, 0L, "T", "A", "S"))
    }

    @Test fun payloadCarriesAodTitleIslandAreasAndEscapesBaseInfo() {
        val frame = XiaomiFocusLyricRules.frameFor(lines, true, 5_500L, "Song & <Title>", "Artist", "Station")!!
        val root = JSONObject(XiaomiFocusLyricRules.buildFocusPayload(frame))
        assertEquals(XiaomiFocusLyricRules.FOCUS_V3_SERIAL_NAME, root.getString("type"))
        val v2 = root.getJSONObject("param_v2")
        assertEquals(1, v2.getInt("protocol"))
        assertEquals(XiaomiFocusLyricRules.BUSINESS_NAME, v2.getString("business"))
        assertEquals("Second & <line>", v2.getString("aodTitle"))
        assertEquals(XiaomiFocusLyricRules.LOGO_KEY, v2.getString("aodPic"))
        assertEquals("Second & <line>", v2.getString("ticker"))
        assertTrue(v2.getBoolean("updatable"))
        assertEquals("close", v2.getString("reopen"))

        val base = v2.getJSONObject("baseInfo")
        assertEquals("Second &amp; &lt;line&gt;", base.getString("title"))
        assertEquals("Song &amp; &lt;Title&gt;", base.getString("content"))
        assertEquals("Artist", base.getString("subTitle"))
        assertTrue(base.getBoolean("showDivider"))

        val island = v2.getJSONObject("param_island")
        assertEquals(1, island.getInt("islandProperty"))
        val big = island.getJSONObject("bigIslandArea")
        val left = big.getJSONObject("imageTextInfoLeft")
        assertEquals("Second & <line>", left.getJSONObject("textInfo").getString("title"))
        assertEquals(XiaomiFocusLyricRules.PRIMARY_IMAGE_KEY, left.getJSONObject("picInfo").getString("pic"))
        assertEquals("Third line", big.getJSONObject("textInfo").getString("title"))
        val small = island.getJSONObject("smallIslandArea").getJSONObject("imageTextInfoRight")
        assertEquals("Second & <l…", small.getJSONObject("textInfo").getString("title"))
    }

    @Test fun payloadOmitsNextLineWhenAbsent() {
        val frame = XiaomiFocusLyricRules.frameFor(lines, true, 20_000L, "T", "A", "S")!!
        val big = JSONObject(XiaomiFocusLyricRules.buildFocusPayload(frame))
            .getJSONObject("param_v2")
            .getJSONObject("param_island")
            .getJSONObject("bigIslandArea")
        assertFalse(big.has("textInfo"))
    }

    @Test fun payloadStaysWithinHyperOsFocusParameterBudget() {
        val longLine = "这是一句非常非常长的歌词用来测试截断与字节预算😀😀😀😀😀😀😀😀"
        val frame = XiaomiFocusLyricRules.frameFor(
            lines = listOf(RadioLyricLine(0L, longLine), RadioLyricLine(1_000L, longLine.reversed())),
            synced = true,
            positionMs = 0L,
            trackTitle = longLine,
            artist = longLine,
            stationName = longLine,
        )!!
        val payload = XiaomiFocusLyricRules.buildFocusPayload(frame)
        assertTrue(payload.toByteArray(Charsets.UTF_8).size <= XiaomiFocusLyricRules.MAX_PAYLOAD_BYTES)
        assertEquals(XiaomiFocusLyricRules.AOD_MAX_CHARS, frame.aodTitle.length)
        assertEquals(XiaomiFocusLyricRules.LINE_MAX_CHARS, frame.currentLine.length)
    }

    @Test fun resolvesHyperOs1ToLegacyRemoteViewsProtocol() {
        assertEquals(
            XiaomiFocusProtocol.LEGACY_REMOTE_VIEWS,
            XiaomiFocusLyricRules.resolveFocusProtocol(
                manufacturer = "Xiaomi",
                brand = "Redmi",
                incremental = "V816.0.23.11.27.DEV",
                display = "UKQ1.230804.001",
                osVersionName = "OS1.0",
                protocolSetting = 1,
            ),
        )
        assertEquals(
            XiaomiFocusProtocol.LEGACY_REMOTE_VIEWS,
            XiaomiFocusLyricRules.resolveFocusProtocol("Xiaomi", "Redmi", "", "", "OS1.0", 0),
        )
    }

    @Test fun resolvesHyperOs2And3ToFocusTemplateV3() {
        assertEquals(
            XiaomiFocusProtocol.FOCUS_TEMPLATE_V3,
            XiaomiFocusLyricRules.resolveFocusProtocol("Xiaomi", "Xiaomi", "", "", "OS2.0", 2),
        )
        assertEquals(
            XiaomiFocusProtocol.FOCUS_TEMPLATE_V3,
            XiaomiFocusLyricRules.resolveFocusProtocol("Xiaomi", "POCO", "", "", "OS3.0", 3),
        )
    }

    @Test fun nonXiaomiOrMiuiWithoutHyperOsIsUnsupported() {
        assertEquals(
            XiaomiFocusProtocol.NONE,
            XiaomiFocusLyricRules.resolveFocusProtocol("samsung", "samsung", "OS3.0", "OS3.0", "OS3.0", 3),
        )
        assertEquals(
            XiaomiFocusProtocol.NONE,
            XiaomiFocusLyricRules.resolveFocusProtocol("Xiaomi", "Xiaomi", "V816", "MIUI", "", 0),
        )
    }

    @Test fun legacyTextsFallbackToStationAndClip() {
        val frame = XiaomiFocusLyricRules.frameFor(lines, true, 5_500L, "", "Artist", "Station")!!
        assertEquals("Station", XiaomiFocusLyricRules.legacyTitleText(frame))
        assertEquals("Artist", XiaomiFocusLyricRules.legacySubtitleText(frame))
        assertEquals("Station", XiaomiFocusLyricRules.frameFor(lines, true, 0L, "", "", "Station")!!.trackTitle)
    }
}
