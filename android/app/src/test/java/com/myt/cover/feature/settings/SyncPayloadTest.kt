package com.myt.cover.feature.settings

import com.myt.cover.data.SyncPrefs
import com.myt.cover.data.SyncSnapshot
import com.myt.cover.reader.SkipLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPayloadTest {
    @Test fun snapshotMapsAllFieldsToSyncPrefs() {
        val snap = buildSyncSnapshot(
            nowMs = 1234L,
            progress = mapOf("ep1" to 9000L),
            subscriptions = setOf("show1"),
            favorites = setOf("ep1"),
            speed = 1.5f,
            bilingual = true,
            autoNext = false,
            skipIntro = true,
            gapless = true,
            seekBackSec = 10,
            seekForwardSec = 20,
            readerFontSp = 18f,
            readerLead = 1.6f,
            readerParaDp = 32f,
            autoScroll = true,
            wallCols = 4,
            wallpaper = "tint",
            tintStrength = 0.5f,
            skipAds = true,
            skipLevel = SkipLevel.All,
            excerpts = emptyList(),
            adEdits = emptyMap(),
            intensiveSteps = mapOf("ep1" to listOf(true, false)),
            intensiveCollapsed = true,
            notes = emptyList(),
            expressiveTheme = "expressive",
            expressiveAppearance = "Light",
            expressivePlayerStyle = "Circle",
            expressiveTrLang = "Zh",
            expressiveMotion = false,
            expressiveDynamicColor = false,
        )
        assertEquals(1, snap.version)
        assertEquals(1234L, snap.exportedAt)
        assertEquals(9000L, snap.progress["ep1"])
        assertEquals("all", snap.prefs.skipLevel)
        assertEquals(18f, snap.prefs.readerFontSp)
        assertEquals(32f, snap.prefs.readerParaDp, 0.001f)
        assertTrue(snap.prefs.intensiveCollapsed)
        assertEquals(listOf(true, false), snap.prefs.intensiveProgress["ep1"])
        assertTrue(snap.prefs.adEdits.isEmpty() && snap.prefs.notes.isEmpty())
        // 表现力主题开关与外观偏好随主快照一起打包
        assertEquals("expressive", snap.prefs.expressiveTheme)
        assertEquals("Light", snap.prefs.expressiveAppearance)
        assertEquals("Circle", snap.prefs.expressivePlayerStyle)
        assertEquals("Zh", snap.prefs.expressiveTrLang)
        assertTrue(!snap.prefs.expressiveMotion && !snap.prefs.expressiveDynamicColor)
    }

    @Test fun codecRoundTripKeepsSnapshotFields() {
        val snap = SyncSnapshot(
            exportedAt = 77L,
            progress = mapOf("ep2" to 55L),
            subscriptions = setOf("show2"),
            favorites = setOf("ep2"),
            prefs = SyncPrefs(
                speed = 2.0f,
                skipLevel = "ads_promo",
                expressiveTheme = "expressive",
                expressiveAppearance = "System",
                expressivePlayerStyle = "Immersive",
                expressiveTrLang = "Zh",
                expressiveMotion = false,
                expressiveDynamicColor = false,
                readerParaDp = 28f,
            ),
        )
        val text = com.myt.cover.data.SyncCodec.encode(snap)
        val back = com.myt.cover.data.SyncCodec.decode(text)!!
        assertEquals(77L, back.exportedAt)
        assertEquals(2.0f, back.prefs.speed)
        assertEquals("ads_promo", back.prefs.skipLevel)
        assertEquals(setOf("show2"), back.subscriptions)
        assertEquals("expressive", back.prefs.expressiveTheme)
        assertEquals("System", back.prefs.expressiveAppearance)
        assertEquals("Immersive", back.prefs.expressivePlayerStyle)
        assertEquals("Zh", back.prefs.expressiveTrLang)
        assertTrue(!back.prefs.expressiveMotion && !back.prefs.expressiveDynamicColor)
        assertEquals(28f, back.prefs.readerParaDp, 0.001f)
    }
}
