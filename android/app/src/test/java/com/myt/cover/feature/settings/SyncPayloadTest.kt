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
        )
        assertEquals(1, snap.version)
        assertEquals(1234L, snap.exportedAt)
        assertEquals(9000L, snap.progress["ep1"])
        assertEquals("all", snap.prefs.skipLevel)
        assertEquals(18f, snap.prefs.readerFontSp)
        assertTrue(snap.prefs.intensiveCollapsed)
        assertEquals(listOf(true, false), snap.prefs.intensiveProgress["ep1"])
        assertTrue(snap.prefs.adEdits.isEmpty() && snap.prefs.notes.isEmpty())
    }

    @Test fun codecRoundTripKeepsSnapshotFields() {
        val snap = SyncSnapshot(
            exportedAt = 77L,
            progress = mapOf("ep2" to 55L),
            subscriptions = setOf("show2"),
            favorites = setOf("ep2"),
            prefs = SyncPrefs(speed = 2.0f, skipLevel = "ads_promo"),
        )
        val text = com.myt.cover.data.SyncCodec.encode(snap)
        val back = com.myt.cover.data.SyncCodec.decode(text)!!
        assertEquals(77L, back.exportedAt)
        assertEquals(2.0f, back.prefs.speed)
        assertEquals("ads_promo", back.prefs.skipLevel)
        assertEquals(setOf("show2"), back.subscriptions)
    }
}
