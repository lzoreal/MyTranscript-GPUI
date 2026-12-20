package com.myt.cover

import com.myt.cover.data.BackgroundResumePolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundResumePolicyTest {
    @Test
    fun retriesOnlyPendingIncompleteTasksUnderAttemptCap() {
        assertTrue(BackgroundResumePolicy.shouldRetry(0, taskStillPending = true, targetReady = false))
        assertTrue(BackgroundResumePolicy.shouldRetry(1, taskStillPending = true, targetReady = false))
        assertTrue(BackgroundResumePolicy.shouldRetry(2, taskStillPending = true, targetReady = false))
        assertFalse(BackgroundResumePolicy.shouldRetry(3, taskStillPending = true, targetReady = false))
    }

    @Test
    fun stopsWhenTaskCancelledOrTargetAlreadyReady() {
        assertFalse(BackgroundResumePolicy.shouldRetry(0, taskStillPending = false, targetReady = false))
        assertFalse(BackgroundResumePolicy.shouldRetry(0, taskStillPending = true, targetReady = true))
    }
}