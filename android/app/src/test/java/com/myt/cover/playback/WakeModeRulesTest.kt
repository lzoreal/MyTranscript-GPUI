package com.myt.cover.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeModeRulesTest {
    @Test fun httpAndHttpsRequireNetworkWakeLock() {
        assertTrue(WakeModeRules.isNetworkStream("https://example.com/live.m3u8"))
        assertTrue(WakeModeRules.isNetworkStream(" HTTP://example.com/ep.mp3 "))
    }

    @Test fun localFilesUseLocalWakeMode() {
        assertFalse(WakeModeRules.isNetworkStream("file:///storage/emulated/0/Download/ep.mp3"))
        assertFalse(WakeModeRules.isNetworkStream("content://media/external/audio/media/1"))
        assertFalse(WakeModeRules.isNetworkStream("/data/user/0/com.myt.cover/files/local/a.m4a"))
        assertFalse(WakeModeRules.isNetworkStream("asset:///covers/demo.mp3"))
        assertFalse(WakeModeRules.isNetworkStream(null))
        assertFalse(WakeModeRules.isNetworkStream(""))
    }
}