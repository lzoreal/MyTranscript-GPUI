package com.myt.nshhost

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostLyricRulesTest {
    @Test
    fun nonXiaomiDeviceGetsNoFocusProtocol() {
        val protocol = HostLyricRules.resolveFocusProtocol(
            manufacturer = "samsung",
            brand = "samsung",
            incremental = "UP1A",
            display = "UP1A.231005.007",
            osVersionName = "",
            protocolSetting = 2,
        )
        // protocolSetting > 0 still requires the Xiaomi vendor check first.
        assertEquals(XiaomiFocusProtocol.NONE, protocol)
    }

    @Test
    fun hyperOsOneUsesLegacyAndNewerUsesFocusV3() {
        val os1 = HostLyricRules.resolveFocusProtocol("Xiaomi", "Redmi", "", "", "OS1.0.8.0", 0)
        assertEquals(XiaomiFocusProtocol.LEGACY_REMOTE_VIEWS, os1)
        val v816 = HostLyricRules.resolveFocusProtocol("Xiaomi", "Xiaomi", "", "", "V816.0.4.0", 0)
        assertEquals(XiaomiFocusProtocol.LEGACY_REMOTE_VIEWS, v816)
        val os2 = HostLyricRules.resolveFocusProtocol("Xiaomi", "Xiaomi", "", "", "OS2.0.1.0", 0)
        assertEquals(XiaomiFocusProtocol.FOCUS_TEMPLATE_V3, os2)
        val settingOne = HostLyricRules.resolveFocusProtocol("Xiaomi", "Xiaomi", "", "", "OS2.0.1.0", 1)
        assertEquals(XiaomiFocusProtocol.LEGACY_REMOTE_VIEWS, settingOne)
        val settingTwo = HostLyricRules.resolveFocusProtocol("Xiaomi", "Xiaomi", "", "", "OS1.0", 2)
        assertEquals(XiaomiFocusProtocol.FOCUS_TEMPLATE_V3, settingTwo)
    }

    @Test
    fun hyperOsDetectionFallsBackToBuildFingerprint() {
        assertTrue(HostLyricRules.isHyperOsDevice("Xiaomi", "Xiaomi", "OS2.0.5.0", ""))
        assertTrue(HostLyricRules.isHyperOsDevice("Redmi", "Redmi", "", "HYPEROS build"))
        assertFalse(HostLyricRules.isHyperOsDevice("Xiaomi", "Xiaomi", "V14.0.1.0", "MIUI 14"))
        assertFalse(HostLyricRules.isHyperOsDevice("Google", "google", "OS2.0", ""))
    }

    @Test
    fun clipCleansControlCharactersAndSurrogates() {
        assertEquals("a b", HostLyricRules.cleanText("a\n\tb"))
        assertEquals("abc", HostLyricRules.clip("abc", 5))
        assertEquals("ab…", HostLyricRules.clip("abcdef", 3))
        val emoji = "ab\uD83C\uDFB5cd"
        val clipped = HostLyricRules.clip(emoji, 4)
        assertEquals("ab…", clipped)
        assertEquals("…", HostLyricRules.clip("abcdef", 1))
    }

    @Test
    fun activeIndexFindsLastLineAtOrBeforePosition() {
        val lines = listOf(
            LyricLineSpec(0, "zero"),
            LyricLineSpec(1500, "one"),
            LyricLineSpec(3000, "two"),
        )
        assertEquals(-1, HostLyricRules.activeIndex(lines, -1))
        assertEquals(0, HostLyricRules.activeIndex(lines, 0))
        assertEquals(0, HostLyricRules.activeIndex(lines, 1499))
        assertEquals(1, HostLyricRules.activeIndex(lines, 1500))
        assertEquals(2, HostLyricRules.activeIndex(lines, 99999))
        assertEquals(-1, HostLyricRules.activeIndex(emptyList(), 100))
    }

    @Test
    fun frameForBuildsCurrentNextAndAodTitle() {
        val lines = listOf(
            LyricLineSpec(0, "第一句 & <测试>"),
            LyricLineSpec(2000, "第二句"),
        )
        val frame = HostLyricRules.frameFor(lines, true, 2500, "夜航", "MyTranscript", "深夜爵士")
        assertNotNull(frame)
        frame!!
        assertEquals(1, frame.lineIndex)
        assertEquals("第二句", frame.currentLine)
        assertEquals("", frame.nextLine)
        assertEquals("第二句", frame.aodTitle)
        val first = HostLyricRules.frameFor(lines, true, 100, "夜航", "MyTranscript", "深夜爵士")!!
        assertEquals("第一句 & <测试>", first.currentLine)
        assertEquals("第二句", first.nextLine)
        assertEquals("第一句 & <测试>", first.aodTitle)

        val notSynced = HostLyricRules.frameFor(lines, false, 9999, "夜航", "", "深夜爵士")!!
        assertEquals(0, notSynced.lineIndex)
        assertNull(HostLyricRules.frameFor(emptyList(), true, 0, "夜航", "", "深夜爵士"))
    }

    @Test
    fun focusPayloadCarriesLyricLinesAndEscapesBaseInfoOnly() {
        val frame = LyricFrame(
            trackTitle = "夜航",
            artist = "MyTranscript",
            stationName = "深夜爵士",
            currentLine = "风 & 海",
            nextLine = "下一句",
            aodTitle = "风 & 海",
            smallText = "风 & 海",
            lineIndex = 1,
            synced = true,
        )
        val payload = JSONObject(HostLyricRules.buildFocusPayload(frame))
        assertEquals(HostLyricRules.FOCUS_V3_SERIAL_NAME, payload.getString("type"))
        val param = payload.getJSONObject("param_v2")
        assertEquals("custom_island", param.getString("business"))
        assertEquals("风 & 海", param.getString("aodTitle"))
        assertEquals("风 & 海", param.getString("ticker"))
        assertEquals("风 &amp; 海", param.getJSONObject("baseInfo").getString("title"))
        assertEquals("夜航", param.getJSONObject("baseInfo").getString("content"))
        assertEquals("MyTranscript", param.getJSONObject("baseInfo").getString("subTitle"))
        val island = param.getJSONObject("param_island")
        val big = island.getJSONObject("bigIslandArea")
        assertEquals("风 & 海", big.getJSONObject("imageTextInfoLeft").getJSONObject("textInfo").getString("title"))
        assertEquals("下一句", big.getJSONObject("textInfo").getString("title"))
        assertTrue(big.getJSONObject("textInfo").getBoolean("narrowFont"))
        val small = island.getJSONObject("smallIslandArea").getJSONObject("imageTextInfoRight")
        assertEquals("风 & 海", small.getJSONObject("textInfo").getString("title"))
    }

    @Test
    fun sessionStateRoundTripsThroughJsonAndSanitizesStatus() {
        val state = SessionState.fromMap(
            mapOf(
                "title" to "夜航",
                "artist" to "MyTranscript Studio",
                "status" to "playing",
                "isLive" to false,
                "durationMs" to 180000,
                "positionMs" to 12000,
                "canNext" to true,
                "canPrev" to false,
                "queueCount" to 3,
            ),
            nowMs = 42L,
        )
        assertTrue(state.hasTrack)
        assertTrue(state.isPlaying)
        val restored = SessionState.fromJson(state.toJson(), 0L)
        assertEquals("夜航", restored.title)
        assertEquals("playing", restored.status)
        assertEquals(180000L, restored.durationMs)
        assertTrue(restored.canNext)

        val idle = SessionState.fromMap(mapOf("title" to "x", "status" to "bogus"), 1L)
        assertEquals("idle", idle.status)
        assertFalse(idle.hasTrack)
        val loading = SessionState(status = "loading", title = "x")
        assertTrue(loading.isPlaying)
    }

    @Test
    fun lyricsSpecParsesLinesAndRejectsBlank() {
        val spec = LyricsSpec.fromMap(
            mapOf(
                "enabled" to true,
                "synced" to true,
                "trackTitle" to "夜航",
                "artist" to "MyTranscript",
                "positionMs" to 2300,
                "lines" to listOf(
                    mapOf("timeMs" to 0, "text" to "一"),
                    mapOf("timeMs" to 2000, "text" to " 二 "),
                    mapOf("timeMs" to 3000, "text" to "   "),
                ),
            )
        )
        assertTrue(spec.enabled)
        assertEquals(2, spec.lines.size)
        assertEquals("二", spec.lines[1].text)
        assertEquals(2000L, spec.lines[1].timeMs)
        val restored = LyricsSpec.fromJson(spec.toJson())
        assertEquals(2, restored.lines.size)
        assertEquals(2300L, restored.positionMs)
        assertFalse(LyricsSpec().enabled)
    }
}
