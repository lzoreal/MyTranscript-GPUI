package com.myt.cover

import com.myt.cover.ui.formatClock
import com.myt.cover.ui.formatDurationLabel
import com.myt.cover.ui.formatRemaining
import com.myt.cover.ui.formatSpeed
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatUtilsTest {

    @Test
    fun formatsDurations() {
        assertEquals("0 分钟", formatDurationLabel(0))
        assertEquals("1 分钟", formatDurationLabel(20))
        assertEquals("2 分钟", formatDurationLabel(90))
        assertEquals("39 分钟", formatDurationLabel(39 * 60))
        assertEquals("1 小时", formatDurationLabel(60 * 60))
        assertEquals("1 小时 3 分", formatDurationLabel(63 * 60))
        assertEquals("1 小时 23 分", formatDurationLabel(83 * 60))
    }

    @Test
    fun formatsClockAndRemaining() {
        assertEquals("0:00", formatClock(0))
        assertEquals("0:09", formatClock(9))
        assertEquals("1:05", formatClock(65))
        assertEquals("1:02:03", formatClock(3723))
        assertEquals("0:00", formatClock(-5))
        assertEquals("-58:47", formatRemaining(281_000L, 3_808_000L))
        assertEquals("-0:00", formatRemaining(4_000_000L, 3_808_000L))
    }

    @Test
    fun formatsSpeed() {
        assertEquals("1×", formatSpeed(1.0f))
        assertEquals("1.5×", formatSpeed(1.5f))
        assertEquals("2×", formatSpeed(2.0f))
        assertEquals("0.8×", formatSpeed(0.8f))
    }
}
