package com.myt.nshhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class HostMediaRulesTest {
    @Test
    fun containerAndMimeNamesAreNormalized() {
        assertEquals("mp4", HostMediaRules.containerFor("clip.MP4"))
        assertEquals("m4a", HostMediaRules.containerFor("episode.m4b"))
        assertEquals("ogg", HostMediaRules.containerFor("radio.opus"))
        assertEquals("bin", HostMediaRules.containerFor("noext"))
        assertEquals("bin", HostMediaRules.containerFor("weird.bad ext!"))
        assertEquals("webm", HostMediaRules.containerFor("video.webm"))
        assertEquals("video/mp4", HostMediaRules.mimeForContainer("mp4", true))
        assertEquals("audio/mp4", HostMediaRules.mimeForContainer("mp4", false))
        assertEquals("audio/mp4", HostMediaRules.mimeForContainer("m4a", false))
        assertEquals("video/webm", HostMediaRules.mimeForContainer("webm", true))
        assertEquals("audio/webm", HostMediaRules.mimeForContainer("webm", false))
        assertEquals("application/octet-stream", HostMediaRules.mimeForContainer("bin", true))
    }

    @Test
    fun codecNamesFollowAndroidMimeTypes() {
        assertEquals("h264", HostMediaRules.codecName("video/avc"))
        assertEquals("hevc", HostMediaRules.codecName("video/hevc"))
        assertEquals("vp9", HostMediaRules.codecName("video/vp9"))
        assertEquals("av1", HostMediaRules.codecName("video/av01"))
        assertEquals("aac", HostMediaRules.codecName("audio/mp4a-latm"))
        assertEquals("mp3", HostMediaRules.codecName("audio/mpeg"))
        assertEquals("opus", HostMediaRules.codecName("audio/opus"))
        assertEquals("vorbis", HostMediaRules.codecName("audio/vorbis"))
        assertEquals("flac", HostMediaRules.codecName("audio/flac"))
        assertEquals("custom", HostMediaRules.codecName("audio/custom"))
    }

    @Test
    fun wavHeaderDescribesPcm16Mono16k() {
        val header = HostMediaRules.wavHeader(dataBytes = 32000, sampleRate = 16000, channels = 1, bitsPerSample = 16)
        assertEquals(44, header.size)
        assertEquals("RIFF", String(header, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(header, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(header, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(header, 36, 4, Charsets.US_ASCII))
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(36 + 32000, buf.getInt(4))
        assertEquals(1, buf.getShort(20).toInt())
        assertEquals(1, buf.getShort(22).toInt())
        assertEquals(16000, buf.getInt(24))
        assertEquals(32000, buf.getInt(28))
        assertEquals(2, buf.getShort(32).toInt())
        assertEquals(16, buf.getShort(34).toInt())
        assertEquals(32000, buf.getInt(40))
    }

    @Test
    fun orientedVideoSizeAppliesContainerRotation() {
        assertEquals(1080 to 1920, HostMediaRules.orientedVideoSize(1920, 1080, 90))
        assertEquals(1080 to 1920, HostMediaRules.orientedVideoSize(1920, 1080, 270))
        assertEquals(1080 to 1920, HostMediaRules.orientedVideoSize(1920, 1080, -90))
        assertEquals(1920 to 1080, HostMediaRules.orientedVideoSize(1920, 1080, 0))
        assertEquals(1920 to 1080, HostMediaRules.orientedVideoSize(1920, 1080, 180))
        assertEquals(0 to 1080, HostMediaRules.orientedVideoSize(0, 1080, 90))
    }

    @Test
    fun clampsMatchTsDefaults() {
        assertEquals(640, HostMediaRules.clampFrameWidth(0))
        assertEquals(64, HostMediaRules.clampFrameWidth(1))
        assertEquals(4096, HostMediaRules.clampFrameWidth(99999))
        assertEquals(50, HostMediaRules.clampBucketMs(0))
        assertEquals(10, HostMediaRules.clampBucketMs(1))
        assertEquals(2000, HostMediaRules.clampBucketMs(5000))
    }

    @Test
    fun silencesRequireMinimumLengthAndLowRms() {
        val peaks = listOf(
            0.2f, 0.2f,
            0.001f, 0.001f, 0.001f, // 3 buckets * 0.5s = 1.5s -> silence
            0.2f,
            0.001f, 0.001f, // 1.0s -> too short
            0.3f,
        )
        val silences = HostMediaRules.silencesFromPeaks(peaks, stepSecs = 0.5)
        assertEquals(1, silences.size)
        assertEquals(1.0, silences[0].first, 1e-6)
        assertEquals(2.5, silences[0].second, 1e-6)
    }

    @Test
    fun resamplerHalves32000HzTo16000HzAndTracksPeak() {
        val collected = ArrayList<Short>()
        val resampler = MonoResampler(16000)
        resampler.sink = { chunk, count -> for (i in 0 until count) collected.add(chunk[i]) }
        val total = 32000
        for (i in 0 until total) {
            val v = (0.5 * sin(2.0 * PI * 440.0 * i / 32000.0)).toFloat()
            resampler.accept(v, 32000)
        }
        resampler.finish()
        assertEquals(16000L, resampler.samples)
        assertEquals(16000, collected.size)
        assertTrue(resampler.peak in 0.45..0.51)
        val maxSample = collected.maxOf { abs(it.toInt()) }
        assertTrue(maxSample in 14000..17000)
    }

    @Test
    fun resamplerPasses16kThroughAndMixesConstant() {
        val collected = ArrayList<Short>()
        val resampler = MonoResampler(16000)
        resampler.sink = { chunk, count -> for (i in 0 until count) collected.add(chunk[i]) }
        for (i in 0 until 1600) resampler.accept(0.25f, 16000)
        resampler.finish()
        assertEquals(1600L, resampler.samples)
        assertEquals(1600, collected.size)
        val expected = (0.25f * 32767f).roundToInt().toShort()
        assertEquals(expected, collected[0])
        assertEquals(expected, collected[1599])
        assertEquals(0.25, resampler.peak, 1e-3)
    }
}
