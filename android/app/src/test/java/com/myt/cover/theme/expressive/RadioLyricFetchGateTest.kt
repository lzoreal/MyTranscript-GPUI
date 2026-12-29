package com.myt.cover.theme.expressive

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioLyricFetchGateTest {
    @Test
    fun sameKeyStillLoadingMustStartNewRequestAfterCancellation() {
        val gate = RadioLyricFetchGate()
        val key = "blondshell|violins"
        val loading = ExRadioLyrics(key = key, loading = true)

        // 上一次 LaunchedEffect 被取消后桥接停在 loading=true；再次进入必须重新发起请求。
        val first = gate.begin(loading, key)
        assertNotNull(first)
        val second = gate.begin(loading, key)
        assertNotNull(second)
        assertNotEquals(first, second)
        assertFalse(gate.isCurrent(first!!, loading, key))
        assertTrue(gate.isCurrent(second!!, loading, key))
    }

    @Test
    fun fetchedKeyIsSkippedAndInvalidateDropsInFlightRequest() {
        val gate = RadioLyricFetchGate()
        val key = "blondshell|violins"
        val fetched = ExRadioLyrics(key = key, fetched = true)
        assertNull(gate.begin(fetched, key))

        val loading = ExRadioLyrics(key = key, loading = true)
        val token = gate.begin(loading, key)!!
        assertTrue(gate.isCurrent(token, loading, key))
        gate.invalidate()
        assertFalse(gate.isCurrent(token, loading, key))
    }
}