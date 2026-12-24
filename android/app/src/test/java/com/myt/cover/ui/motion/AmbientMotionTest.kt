package com.myt.cover.ui.motion

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientMotionTest {
    @Test
    fun startsInactiveWithoutClock() {
        val motion = AmbientMotion()
        assertFalse(motion.active)
        assertNull(motion.equalizer)
        assertNull(motion.skeleton)
    }

    @Test
    fun refCountKeepsClockAliveUntilLastUserReleases() {
        val motion = AmbientMotion()
        motion.acquire()
        assertTrue(motion.active)
        motion.acquire()
        motion.release()
        assertTrue(motion.active)
        motion.release()
        assertFalse(motion.active)
    }

    @Test
    fun extraReleaseDoesNotGoNegative() {
        val motion = AmbientMotion()
        motion.release()
        motion.release()
        assertFalse(motion.active)
        motion.acquire()
        assertTrue(motion.active)
        motion.release()
        assertFalse(motion.active)
    }

    @Test
    fun reAcquireAfterIdleReactivates() {
        val motion = AmbientMotion()
        motion.acquire()
        motion.release()
        assertFalse(motion.active)
        motion.acquire()
        assertTrue(motion.active)
    }

    @Test
    fun bindExposesSharedBarsAndSkeleton() {
        val bars: Array<State<Float>> = Array(3) { mutableStateOf(0.5f) }
        val skeleton: State<Float> = mutableStateOf(0.6f)
        val clock = AmbientClock(bars, skeleton)
        val motion = AmbientMotion()
        motion.bind(clock)
        assertSame(bars, motion.equalizer)
        assertSame(clock.skeleton, motion.skeleton)
        motion.bind(null)
        assertNull(motion.equalizer)
        assertNull(motion.skeleton)
    }

    @Test
    fun clockEqualityIsByStateIdentity() {
        val bars: Array<State<Float>> = Array(3) { mutableStateOf(0.5f) }
        val skeleton: State<Float> = mutableStateOf(0.6f)
        assertEquals(AmbientClock(bars, skeleton), AmbientClock(bars, skeleton))
        val otherBars: Array<State<Float>> = Array(3) { mutableStateOf(0.5f) }
        assertFalse(AmbientClock(bars, skeleton) == AmbientClock(otherBars, skeleton))
    }
}