package com.myt.cover.playback

import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStartupRuleTest {
    @Test
    fun startup_buffer_is_lower_than_media3_default_with_valid_exoplayer_bounds() {
        // Media3 默认：起播 2500ms / 重缓冲 5000ms / 最低缓冲 50000ms；播客应更快开口。
        assertTrue(PlaybackStartupRule.BUFFER_FOR_PLAYBACK_MS in 1..1_000)
        assertTrue(PlaybackStartupRule.BUFFER_FOR_REBUFFER_MS >= PlaybackStartupRule.BUFFER_FOR_PLAYBACK_MS)
        assertTrue(PlaybackStartupRule.BUFFER_FOR_PLAYBACK_MS <= PlaybackStartupRule.MIN_BUFFER_MS)
        assertTrue(PlaybackStartupRule.MIN_BUFFER_MS <= PlaybackStartupRule.MAX_BUFFER_MS)
    }
}