package com.myt.cover

import com.myt.cover.data.TranscriptParser
import com.myt.cover.reader.ReaderStyle
import com.myt.cover.rust.RustCore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM 单测里没有 libmt_mobile_jni.so：RustCore 必须安全降级为「不可用」，
 * 所有 RustCore 方法返回 null，公开 API 自动回退纯 Kotlin 实现，结果与之前一致。
 */
class RustCoreTest {

    @Test
    fun jvmUnitTestsRunWithoutNativeLibraryAndDegradeGracefully() {
        assertFalse("JVM 单测环境不应加载到 Android .so", RustCore.available)
        assertEquals(-1, RustCore.abiVersion)
        assertNull(RustCore.transcriptParse("""[{"t":0,"d":1,"en":"hi","zh":"嗨"}]"""))
        assertNull(RustCore.transcriptSample())
        assertNull(RustCore.readerMetrics(20f, 1.45f))
        assertNull(RustCore.transcriptSearch(emptyList(), "hi"))
    }

    @Test
    fun publicApiFallsBackToKotlinWhenRustKernelIsUnavailable() {
        val lines = TranscriptParser.parseLines("""[{"t":0,"d":2,"en":"Hello world.","zh":"你好世界。"}]""")
        assertEquals(1, lines.size)
        assertEquals("Hello world.", lines[0].en)
        assertEquals(2, lines[0].words.size)

        val sample = TranscriptParser.sampleLines()
        assertEquals(13, sample.size)
        assertTrue(sample.all { it.en.isNotBlank() && it.zh.isNotBlank() })

        val metrics = ReaderStyle.metrics(20f, 1.45f)
        assertNotNull(metrics)
        assertEquals(20f, metrics.normalEnSp, 0.001f)
        assertEquals(24f, metrics.currentEnSp, 0.001f)
    }
}