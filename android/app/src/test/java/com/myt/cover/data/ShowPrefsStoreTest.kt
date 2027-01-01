package com.myt.cover.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowPrefsStoreTest {
    @Test fun encodeDecodeRoundTripsAndDropsDefaults() {
        val map = mapOf(
            "s1" to ShowPrefs(pinned = true, speed = 1.35f, autoDownload = true, queueFirst = false),
            "s2" to ShowPrefs(notifyNew = true),
            "s3" to ShowPrefs(),
        )
        val json = ShowPrefsStore.encode(map)
        val decoded = ShowPrefsStore.decode(json)
        assertEquals(setOf("s1", "s2"), decoded.keys)
        val a = decoded.getValue("s1")
        assertTrue(a.pinned)
        assertEquals(1.4f, a.speed!!, 0.001f)
        assertEquals(true, a.autoDownload)
        assertEquals(false, a.queueFirst)
        assertTrue(decoded.getValue("s2").notifyNew == true)
    }

    @Test fun decodeToleratesLegacyAndGarbage() {
        assertTrue(ShowPrefsStore.decode(null).isEmpty())
        assertTrue(ShowPrefsStore.decode("not-json").isEmpty())
        val decoded = ShowPrefsStore.decode("{\"s1\":{\"pinned\":true,\"speed\":9.0,\"unknown\":1},\"bad\":42}")
        assertTrue(decoded.getValue("s1").pinned)
        // 超出 0.5–3.0 的旧倍速视为无效，回落跟随全局
        assertEquals(null, decoded.getValue("s1").speed)
        assertFalse(decoded.containsKey("bad"))
    }

    @Test fun speedLabelTrimsTrailingZero() {
        assertEquals("1×", ShowPrefsStore.speedLabel(1f))
        assertEquals("1.5×", ShowPrefsStore.speedLabel(1.5f))
        assertEquals("2×", ShowPrefsStore.speedLabel(2f))
    }
}
