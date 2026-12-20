package com.myt.cover

import com.myt.cover.data.LocalAudio
import com.myt.cover.data.LocalFilesCodec
import com.myt.cover.data.LocalFilesRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalFilesTest {
    @Test
    fun codecRoundTripsAndSkipsBrokenEntries() {
        val items = listOf(
            LocalAudio("local-1", "访谈 第一集.wav", "/files/local_audio/local-1.wav", 185_000L, false, "", 100L),
            LocalAudio("local-2", "已转写.mp3", "/files/local_audio/local-2.mp3", 95_000L, true, "/files/local_tx/local-2.json", 200L),
        )
        assertEquals(items, LocalFilesCodec.decode(LocalFilesCodec.encode(items)))
        assertEquals(emptyList<LocalAudio>(), LocalFilesCodec.decode(null))
        assertEquals(emptyList<LocalAudio>(), LocalFilesCodec.decode("not-json"))
        val mixed = LocalFilesCodec.decode("""[{"id":"","path":"/a"},{"id":"x"},{"id":"ok","path":"/p","dur":-5},{"id":"ok","path":"/dup"},null]""")
        assertEquals(1, mixed.size)
        assertEquals(0L, mixed[0].durationMs)
        assertEquals("未命名音频", mixed[0].name)
    }

    @Test
    fun nameAndExtensionNormalization() {
        assertEquals("未命名音频", LocalFilesRules.normalizeName("   "))
        assertEquals("访谈 第一集", LocalFilesRules.normalizeName("  访谈\n第一集  "))
        assertEquals("wav", LocalFilesRules.extensionOf("访谈.WAV"))
        assertEquals("m4a", LocalFilesRules.extensionOf("a.b.m4a"))
        assertEquals("audio", LocalFilesRules.extensionOf("noext"))
        assertEquals("audio", LocalFilesRules.extensionOf("bad.ext!@#"))
        assertEquals("audio", LocalFilesRules.extensionOf("trailing."))
        assertEquals(120, LocalFilesRules.normalizeName("x".repeat(300)).length)
    }

    @Test
    fun nextIdAvoidsCollisionsAndPendingSkipsDoneOrMissing() {
        assertEquals("local-10", LocalFilesRules.nextId(listOf("local-9"), 10L))
        assertEquals("local-10-1", LocalFilesRules.nextId(listOf("local-10"), 10L))
        assertEquals("local-10-2", LocalFilesRules.nextId(listOf("local-10", "local-10-1"), 10L))
        val items = listOf(
            LocalAudio("a", "a.wav", "/a", done = false),
            LocalAudio("b", "b.wav", "/b", done = true),
            LocalAudio("c", "c.wav", "/c", done = false),
        )
        val pending = LocalFilesRules.pending(items) { it.id != "c" }
        assertEquals(listOf("a"), pending.map { it.id })
        assertTrue(LocalFilesRules.pending(items) { false }.isEmpty())
    }
}