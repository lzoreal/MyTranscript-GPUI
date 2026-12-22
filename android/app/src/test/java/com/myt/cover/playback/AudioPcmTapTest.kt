package com.myt.cover.playback

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPcmTapTest {
    @After fun tearDown() {
        AudioPcmTap.stop()
    }

    @Test fun pushAndReadAcrossChunkBoundaries() {
        assertFalse(AudioPcmTap.isActive())
        AudioPcmTap.push(shortArrayOf(1, 2, 3))
        assertEquals(0, AudioPcmTap.read(ShortArray(8), 0, 8))
        assertEquals(0L, AudioPcmTap.bufferedSamples())

        AudioPcmTap.start()
        assertTrue(AudioPcmTap.isActive())
        AudioPcmTap.push(shortArrayOf(1, 2, 3))
        AudioPcmTap.push(shortArrayOf(4, 5))
        AudioPcmTap.push(shortArrayOf(6, 7, 8, 9))
        assertEquals(9L, AudioPcmTap.bufferedSamples())

        val first = ShortArray(4)
        assertEquals(4, AudioPcmTap.read(first, 0, 4))
        assertArrayEquals(shortArrayOf(1, 2, 3, 4), first)

        // 分两次读剩下的，起点 offset 生效，读到空返回 0
        val rest = ShortArray(8)
        assertEquals(5, AudioPcmTap.read(rest, 1, 8))
        assertArrayEquals(shortArrayOf(0, 5, 6, 7, 8, 9, 0, 0), rest)
        assertEquals(0, AudioPcmTap.read(rest, 0, 8))
        assertEquals(0L, AudioPcmTap.bufferedSamples())
    }

    @Test fun stopClearsAndIgnoresFurtherPushes() {
        AudioPcmTap.start()
        AudioPcmTap.push(shortArrayOf(1, 2, 3))
        AudioPcmTap.stop()
        assertFalse(AudioPcmTap.isActive())
        assertEquals(0L, AudioPcmTap.bufferedSamples())
        AudioPcmTap.push(shortArrayOf(9, 9, 9))
        assertEquals(0L, AudioPcmTap.bufferedSamples())
    }

    @Test fun restartDiscardsOldBufferedAudio() {
        AudioPcmTap.start()
        AudioPcmTap.push(shortArrayOf(1, 2, 3))
        AudioPcmTap.start()
        assertEquals(0L, AudioPcmTap.bufferedSamples())
        AudioPcmTap.push(shortArrayOf(7))
        val out = ShortArray(4)
        assertEquals(1, AudioPcmTap.read(out, 0, 4))
        assertArrayEquals(shortArrayOf(7, 0, 0, 0), out)
    }

    @Test fun backlogIsCappedByDroppingOldestAudio() {
        AudioPcmTap.start()
        // 每块 1 秒；推 130 秒，只应保留最近 120 秒
        val oneSecond = ShortArray(16_000) { i -> (i % 100).toShort() }
        for (s in 0 until 130) AudioPcmTap.push(oneSecond)
        assertEquals(AudioPcmTap.MAX_SAMPLES, AudioPcmTap.bufferedSamples())
        // 丢的是最旧 10 块 → 第一块读到的值应是第 10 秒那块的第一个采样（占位值 0），且按块顺序连续
        val out = ShortArray(16_000 * 2)
        assertEquals(out.size, AudioPcmTap.read(out, 0, out.size))
        assertArrayEquals(oneSecond, out.copyOfRange(0, 16_000))
        assertArrayEquals(oneSecond, out.copyOfRange(16_000, 32_000))
    }

    @Test fun dropStaleKeepsNewestWindowOnlyWhenBacklogExceedsThreshold() {
        AudioPcmTap.start()
        // 推 10 秒：未超过 12 秒阈值前不丢
        for (s in 0 until 10) {
            AudioPcmTap.push(ShortArray(16_000) { (s + 1).toShort() })
        }
        assertEquals(0L, AudioPcmTap.dropStale())
        assertEquals(10L * 16_000L, AudioPcmTap.bufferedSamples())
        // 再推到 15 秒（超过 12 秒阈值）：丢弃最旧，仅保留最新 5 秒（即第 11~15 秒的块）
        for (s in 10 until 15) {
            AudioPcmTap.push(ShortArray(16_000) { (s + 1).toShort() })
        }
        val dropped = AudioPcmTap.dropStale()
        assertEquals(10L * 16_000L, dropped)
        assertEquals(5L * 16_000L, AudioPcmTap.bufferedSamples())
        val out = ShortArray(16_000 * 5)
        assertEquals(out.size, AudioPcmTap.read(out, 0, out.size))
        for (i in 0 until 5) {
            assertEquals((11 + i).toShort(), out[i * 16_000])
        }
    }

    @Test fun oversizedSinglePushKeepsNewestTail() {
        AudioPcmTap.start()
        val big = ShortArray((AudioPcmTap.MAX_SAMPLES + 5_000L).toInt()) { i -> (i and 0xFF).toShort() }
        AudioPcmTap.push(big)
        assertEquals(AudioPcmTap.MAX_SAMPLES, AudioPcmTap.bufferedSamples())
        val out = ShortArray(4)
        assertEquals(4, AudioPcmTap.read(out, 0, 4))
        // 保留的是尾部 MAX_SAMPLES 个采样：起点索引 = 5000
        assertArrayEquals(
            shortArrayOf((5000 and 0xFF).toShort(), (5001 and 0xFF).toShort(), (5002 and 0xFF).toShort(), (5003 and 0xFF).toShort()),
            out,
        )
    }
}