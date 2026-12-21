package com.myt.cover.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableSnapshotTest {
    private fun golden(): String = checkNotNull(javaClass.classLoader?.getResourceAsStream("portable-snapshot-v1.json"))
        .bufferedReader().use { it.readText() }

    @Test fun parsesSharedGoldenFixture() {
        val snap = PortableSnapshot.parse(golden())
        assertEquals(PortableSnapshot.SCHEMA_VERSION, snap.schemaVersion)
        assertEquals(1766188800000L, snap.exportedAt)
        assertEquals(180000L, snap.progress["ep-001"])
        assertEquals(setOf("show-a", "show-b"), snap.subscriptions)
        assertEquals(setOf("ep-001"), snap.favorites)
        assertEquals(1.25, snap.prefs.getDouble("speed"), 0.0001)
        assertEquals("ads", snap.prefs.getString("skipLevel"))
    }

    @Test fun roundTripPreservesFields() {
        val snap = PortableSnapshot.parse(golden())
        val again = PortableSnapshot.parse(snap.toJson())
        assertEquals(snap.schemaVersion, again.schemaVersion)
        assertEquals(snap.progress, again.progress)
        assertEquals(snap.subscriptions, again.subscriptions)
        assertEquals(snap.favorites, again.favorites)
        assertEquals(snap.prefs.toString(), again.prefs.toString())
    }

    @Test fun migratesLegacyV0Snapshot() {
        val legacy = """{"version":1,"exportedAt":10,"progress":{"ep":5},"subscriptions":["s"],"favorites":[],"prefs":{"speed":1.5}}"""
        val snap = PortableSnapshot.parse(legacy)
        assertEquals(1, snap.schemaVersion)
        assertEquals(1.5, snap.prefs.getDouble("speed"), 0.0001)
        assertEquals("ads", snap.prefs.getString("skipLevel"))
        assertEquals(false, snap.prefs.getBoolean("intensiveCollapsed"))
    }

    @Test fun migratesRootLevelPrefsWhenPrefsMissing() {
        val legacy = """{"exported_at":10,"progress":{},"subscriptions":[],"favorites":[],"speed":2.0}"""
        val snap = PortableSnapshot.parse(legacy)
        assertEquals(2.0, snap.prefs.getDouble("speed"), 0.0001)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsFutureSchema() {
        PortableSnapshot.parse("""{"schema_version":99,"exported_at":0,"progress":{},"subscriptions":[],"favorites":[],"prefs":{}}""")
    }

    @Test fun prefsSchemaMigrationAddsVersionAndDefaults() {
        val fresh = PrefsSchema.migrate(PrefsSchema.LEGACY, emptySet())
        assertEquals(PrefsSchema.CURRENT, fresh[PrefsSchema.KEY])
        assertEquals("tint", fresh["wallpaper"])
        val existing = PrefsSchema.migrate(PrefsSchema.LEGACY, setOf("wallpaper", "speed"))
        assertFalse(existing.containsKey("wallpaper"))
        assertEquals(PrefsSchema.CURRENT, existing[PrefsSchema.KEY])
        assertTrue(PrefsSchema.migrate(99, emptySet()).isEmpty())
    }
}