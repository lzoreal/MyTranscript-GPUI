package com.myt.cover

import com.myt.cover.data.SafeNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeNamesTest {
    @Test
    fun keepsSimpleIdsAndDisambiguatesSpecialIds() {
        assertEquals("guid-123_abc", SafeNames.stem("guid-123_abc"))
        val a = SafeNames.stem("https://cdn.example/ep?id=1")
        val b = SafeNames.stem("https://cdn.example/ep?id=2")
        assertNotEquals(a, b)
        assertTrue(a.length <= 48)
        assertTrue(a.contains('~'))
        assertFalse(a.contains('/'))
        assertFalse(a.contains(':'))
        assertNotEquals(SafeNames.stem(""), SafeNames.stem("a"))
    }
}