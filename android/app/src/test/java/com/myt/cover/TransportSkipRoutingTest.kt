package com.myt.cover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportSkipRoutingTest {
    @Test
    fun expressiveResolverTakesPrecedenceOverFallback() {
        val calls = mutableListOf<Int>()
        var fallbackCalls = 0
        val handled = resolveTransportSkip(
            delta = 1,
            expressive = { delta ->
                calls += delta
                true
            },
            fallback = { fallbackCalls++ },
        )
        assertTrue(handled)
        assertEquals(listOf(1), calls)
        assertEquals(0, fallbackCalls)
    }

    @Test
    fun fallbackRunsWhenResolverMissingOrDeclines() {
        var fallbackDelta: Int? = null
        val handledMissing = resolveTransportSkip(-1, null) { fallbackDelta = it }
        assertFalse(handledMissing)
        assertEquals(-1, fallbackDelta)

        var declinedFallback: Int? = null
        val handledDeclined = resolveTransportSkip(1, { false }) { declinedFallback = it }
        assertFalse(handledDeclined)
        assertEquals(1, declinedFallback)
    }
}
