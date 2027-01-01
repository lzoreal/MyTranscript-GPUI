package com.myt.cover.data

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BoundedHttpTest {

    @Test fun readTextStripsBomAndDecodesUtf8() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "电台".toByteArray(Charsets.UTF_8)
        assertEquals("电台", BoundedHttp.readText(ByteArrayInputStream(bytes), 64))
    }

    @Test fun readBytesAcceptsExactLimitAndRejectsOversize() {
        val payload = ByteArray(16) { it.toByte() }
        assertTrue(BoundedHttp.readBytes(ByteArrayInputStream(payload), 16).contentEquals(payload))
        try {
            BoundedHttp.readBytes(ByteArrayInputStream(payload), 15)
            fail("should reject")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("超过"))
        }
    }

    @Test fun declaredContentLengthOverLimitFailsBeforeReadingBody() {
        val conn = object : HttpURLConnection(URL("https://example.com/catalog")) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy(): Boolean = false
            override fun getContentLengthLong(): Long = 9L * 1024 * 1024
            override fun getInputStream(): InputStream = ByteArrayInputStream(ByteArray(8))
        }
        try {
            BoundedHttp.readText(conn, BoundedHttp.MAX_CATALOG_BYTES)
            fail("should reject")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("8 MB"))
        }
    }

    @Test fun radioParserRejectsDeeplyNestedUnknownValue() {
        val deep = "[".repeat(40) + "]".repeat(40)
        val raw = """[{"name":"X","url":"https://a.example/s","extra":$deep}]"""
        try {
            RadioParsing.parseStations(raw)
            fail("should reject deep nesting")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("嵌套"))
        }
    }

    @Test fun radioParserStillAcceptsShallowNestedValues() {
        val raw = """[{"name":"X","url":"https://a.example/s","extra":{"a":[1,2]}}]"""
        val stations = RadioParsing.parseStations(raw)
        assertEquals(1, stations.size)
        assertEquals("X", stations.single().name)
    }
}