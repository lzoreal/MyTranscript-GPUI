package com.myt.cover.feature.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalPathForAudioUrlTest {
    @Test fun fileUriMapsToAbsolutePath() {
        assertEquals(
            "/data/user/0/com.myt.cover/files/downloads/ep1.audio",
            localPathForAudioUrl("file:/data/user/0/com.myt.cover/files/downloads/ep1.audio"),
        )
        assertEquals(
            "/data/user/0/com.myt.cover/files/downloads/ep 1.audio",
            localPathForAudioUrl("file:///data/user/0/com.myt.cover/files/downloads/ep%201.audio"),
        )
    }

    @Test fun plainAbsolutePathAndBlankInputs() {
        assertEquals("/storage/emulated/0/a.mp3", localPathForAudioUrl("/storage/emulated/0/a.mp3"))
        assertNull(localPathForAudioUrl(""))
        assertNull(localPathForAudioUrl("   "))
    }

    @Test fun remoteUrlsAreNotTreatedAsLocalFiles() {
        assertNull(localPathForAudioUrl("https://example.com/ep1.mp3"))
        assertNull(localPathForAudioUrl("http://example.com/ep1.mp3"))
        assertNull(localPathForAudioUrl("content://media/external/audio/1"))
    }
}