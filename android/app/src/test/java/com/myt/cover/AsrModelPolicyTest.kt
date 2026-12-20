package com.myt.cover

import com.myt.cover.data.AsrModelPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrModelPolicyTest {

    @Test fun officialModelHashIsPinnedAndCaseInsensitive() {
        assertEquals(64, AsrModelPolicy.MODEL_SHA256.length)
        assertTrue(AsrModelPolicy.isExpectedSha256("30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"))
        assertTrue(AsrModelPolicy.isExpectedSha256(" 30F26242C4EB449F948E42CB302DD7A686CB29A3423A8367F99FF41780942498 "))
        assertFalse(AsrModelPolicy.isExpectedSha256("0".repeat(64)))
        assertFalse(AsrModelPolicy.isExpectedSha256(""))
    }

    @Test fun archiveCapsRejectOversizedOrTooManyEntries() {
        assertNull(AsrModelPolicy.validateArchive(20, 70_898_967L, 24_013_795L))
        assertNotNull(AsrModelPolicy.validateArchive(AsrModelPolicy.MAX_ENTRIES + 1, 1L, 1L))
        assertNotNull(AsrModelPolicy.validateArchive(1, AsrModelPolicy.MAX_UNCOMPRESSED_BYTES + 1L, 1L))
        assertNotNull(AsrModelPolicy.validateArchive(1, 1L, AsrModelPolicy.MAX_ENTRY_BYTES + 1L))
        assertTrue(AsrModelPolicy.MAX_MODEL_BYTES > 41_205_931L)
        assertTrue(AsrModelPolicy.MAX_MODEL_BYTES < 100L * 1024 * 1024)
    }
}