package com.myt.cover

import com.myt.cover.ui.motion.DISMISS_FOLLOW_FRACTION
import com.myt.cover.ui.motion.dismissFollowScale
import com.myt.cover.ui.motion.dismissFollowShouldDismiss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DismissFollowTest {
    @Test
    fun dismissThresholdUsesProgressAndVelocity() {
        val vTh = 2700f
        assertTrue(dismissFollowShouldDismiss(DISMISS_FOLLOW_FRACTION + 0.01f, 0f, vTh))
        assertFalse(dismissFollowShouldDismiss(DISMISS_FOLLOW_FRACTION, 0f, vTh))
        assertTrue(dismissFollowShouldDismiss(0.05f, vTh + 1f, vTh))
        assertFalse(dismissFollowShouldDismiss(0.24f, 100f, vTh))
    }

    @Test
    fun followScaleCompressesLinearlyAndClamps() {
        assertEquals(1f, dismissFollowScale(0f), 0.0001f)
        assertEquals(0.98f, dismissFollowScale(0.5f), 0.0001f)
        assertEquals(0.96f, dismissFollowScale(1f), 0.0001f)
        assertEquals(0.96f, dismissFollowScale(3f), 0.0001f)
        assertEquals(1f, dismissFollowScale(-2f), 0.0001f)
    }
}