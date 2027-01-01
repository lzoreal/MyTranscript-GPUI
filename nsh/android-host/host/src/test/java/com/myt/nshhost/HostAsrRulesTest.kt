package com.myt.nshhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

class HostAsrRulesTest {
    @Test
    fun parsesVoskResultWithWordTimings() {
        val json = """{"result":[{"conf":1.0,"start":0.24,"end":0.60,"word":"hello"},{"conf":0.9,"start":0.72,"end":1.10,"word":"world"}],"text":"hello world"}"""
        val seg = HostAsrRules.parseVoskResult(json, fallbackStartSecs = 0.0, fallbackEndSecs = 2.0)
        assertEquals("hello world", seg?.text)
        assertEquals(0.24, seg!!.startSecs, 1e-9)
        assertEquals(1.10, seg.endSecs, 1e-9)
    }

    @Test
    fun voskResultWithoutWordsFallsBackAndEmptyIsNull() {
        val seg = HostAsrRules.parseVoskResult("""{"text":"only text"}""", 1.5, 3.0)
        assertEquals("only text", seg?.text)
        assertEquals(1.5, seg!!.startSecs, 1e-9)
        assertEquals(3.0, seg.endSecs, 1e-9)
        assertNull(HostAsrRules.parseVoskResult("""{"text":""}""", 0.0, 1.0))
        assertNull(HostAsrRules.parseVoskResult("", 0.0, 1.0))
        assertNull(HostAsrRules.parseVoskResult("not json", 0.0, 1.0))
        // end <= start gets repaired to fallbackEnd
        val repaired = HostAsrRules.parseVoskResult("""{"text":"x","result":[{"start":5.0,"end":4.0}]}""", 0.0, 6.0)
        assertEquals(5.0, repaired!!.startSecs, 1e-9)
        assertEquals(6.0, repaired.endSecs, 1e-9)
    }

    @Test
    fun speechErrorCodesMapToStructuredFailures() {
        val network = HostAsrRules.speechError(2)
        assertEquals("network_unavailable", network.first)
        assertTrue(network.second.contains("网络"))
        assertEquals("no_speech", HostAsrRules.speechError(6).first)
        assertEquals("no_speech", HostAsrRules.speechError(7).first)
        assertEquals("engine_busy", HostAsrRules.speechError(8).first)
        assertEquals("permission_denied", HostAsrRules.speechError(9).first)
        assertEquals("language_unavailable", HostAsrRules.speechError(12).first)
        assertEquals("language_unavailable", HostAsrRules.speechError(13).first)
        assertEquals("speech_error", HostAsrRules.speechError(99).first)
    }

    @Test
    fun truncatesWav16kToMaxSecsAndRewritesHeader() {
        val raw = ByteArray(32000 * 3) { (it % 251).toByte() } // 3 seconds of PCM
        val file = File.createTempFile("host-asr-test", ".wav")
        try {
            RandomAccessFile(file, "rw").use { raf ->
                raf.write(HostMediaRules.wavHeader(raw.size, 16000, 1, 16))
                raf.write(raw)
            }
            assertEquals(3.0, (file.length() - 44) / 32000.0, 1e-9)
            // No truncation needed when maxSecs covers the whole file.
            assertNull(HostAsrRules.truncateWav16k(file, 5.0))
            val newDuration = HostAsrRules.truncateWav16k(file, 1.5)
            assertEquals(1.5, newDuration!!, 1e-9)
            assertEquals(44L + 48000L, file.length())
            val bytes = file.readBytes()
            assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
            val dataSize = (bytes[40].toInt() and 0xff) or ((bytes[41].toInt() and 0xff) shl 8) or
                ((bytes[42].toInt() and 0xff) shl 16) or ((bytes[43].toInt() and 0xff) shl 24)
            assertEquals(48000, dataSize)
        } finally {
            file.delete()
        }
    }
}
