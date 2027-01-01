package com.myt.cover.playback

import java.net.ServerSocket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackErrorsTest {
    @Test fun describeMapsParsingErrorsDifferentlyForStreamAndEpisode() {
        val stream = PlaybackErrors.describe("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED", isStream = true)!!
        val episode = PlaybackErrors.describe("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED", isStream = false)!!
        assertTrue(stream.contains("换一个台"))
        assertFalse(stream.contains("ERROR_CODE"))
        assertTrue(episode.contains("无法识别"))
        assertFalse(stream == episode)
        // 清单类 / Content-Type 类解析错误与容器解析错误同一归因
        assertEquals(
            stream,
            PlaybackErrors.describe("ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE", isStream = true),
        )
        assertEquals(
            episode,
            PlaybackErrors.describe("ERROR_CODE_PARSING_MANIFEST_MALFORMED", isStream = false),
        )
    }

    @Test fun describeMapsNetworkDecodeDrmAndLeavesUnknownNull() {
        assertTrue(PlaybackErrors.describe("ERROR_CODE_IO_BAD_HTTP_STATUS", isStream = true)!!.contains("服务器返回错误"))
        assertTrue(PlaybackErrors.describe("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT", isStream = false)!!.contains("超时"))
        assertTrue(PlaybackErrors.describe("ERROR_CODE_DECODING_FAILED", isStream = false)!!.contains("解码失败"))
        assertTrue(PlaybackErrors.describe("ERROR_CODE_DRM_LICENSE_ERROR", isStream = false)!!.contains("DRM"))
        // 未覆盖的错误码交回调用方展示原始信息
        assertNull(PlaybackErrors.describe("ERROR_CODE_UNSPECIFIED", isStream = true))
        assertNull(PlaybackErrors.describe(null, isStream = true))
    }

    @Test fun mayBeHtmlResponseOnlyForParsingCodes() {
        assertTrue(PlaybackErrors.mayBeHtmlResponse("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED"))
        assertTrue(PlaybackErrors.mayBeHtmlResponse("ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED"))
        assertTrue(PlaybackErrors.mayBeHtmlResponse("ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE"))
        assertFalse(PlaybackErrors.mayBeHtmlResponse("ERROR_CODE_IO_BAD_HTTP_STATUS"))
        assertFalse(PlaybackErrors.mayBeHtmlResponse("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT"))
        assertFalse(PlaybackErrors.mayBeHtmlResponse(null))
    }

    @Test fun looksLikeHtmlByContentTypeOrBody() {
        assertTrue(PlaybackErrors.looksLikeHtml("text/html; charset=utf-8", null))
        assertTrue(PlaybackErrors.looksLikeHtml("Text/HTML", ByteArray(0)))
        assertTrue(PlaybackErrors.looksLikeHtml("application/xhtml+xml", null))
        // Content-Type 不靠谱时看正文开头（带 BOM 与前导空白也能识别）
        val doctype = "\uFEFF  \n<!DOCTYPE html><html lang=\"sv\">".toByteArray(Charsets.UTF_8)
        assertTrue(PlaybackErrors.looksLikeHtml("application/octet-stream", doctype, doctype.size))
        val html = "<html><head><title>Underhåll</title>".toByteArray(Charsets.UTF_8)
        assertTrue(PlaybackErrors.looksLikeHtml(null, html, html.size))
        // 真实音频数据不算网页
        val audio = byteArrayOf(0x49, 0x44, 0x33, 0x04, 0x00, 0x00, 0x00, 0x00) // "ID3..."
        assertFalse(PlaybackErrors.looksLikeHtml("audio/mpeg", audio, audio.size))
        assertFalse(PlaybackErrors.looksLikeHtml("application/vnd.apple.mpegurl", "#EXTM3U\n".toByteArray()))
        assertFalse(PlaybackErrors.looksLikeHtml(null, null))
        assertFalse(PlaybackErrors.looksLikeHtml("audio/aac", audio, 0))
    }

    @Test fun probeHtmlDetectsHtmlMaintenancePage() {
        val body = "<!DOCTYPE html><html><body>Just nu har vi störningar i våra digitala tjänster.</body></html>"
        withHttpServer("200 OK", "Content-Type: text/html; charset=utf-8", body.toByteArray(Charsets.UTF_8)) { port ->
            assertTrue(PlaybackErrors.probeHtml("http://127.0.0.1:$port/srapi/163.mp3", timeoutMs = 1500))
        }
    }

    @Test fun probeHtmlReturnsFalseForAudioStatusErrorAndUnreachableHost() {
        val audio = byteArrayOf(0x49, 0x44, 0x33, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        withHttpServer("200 OK", "Content-Type: audio/mpeg", audio) { port ->
            assertFalse(PlaybackErrors.probeHtml("http://127.0.0.1:$port/stream.mp3", timeoutMs = 1500))
        }
        val notFound = "<html><body>404</body></html>".toByteArray(Charsets.UTF_8)
        withHttpServer("404 Not Found", "Content-Type: text/html", notFound) { port ->
            // 4xx 不当作「返回网页」，交给 HTTP 状态类错误提示
            assertFalse(PlaybackErrors.probeHtml("http://127.0.0.1:$port/missing.mp3", timeoutMs = 1500))
        }
        assertFalse(PlaybackErrors.probeHtml("http://127.0.0.1:1/nothing.mp3", timeoutMs = 300))
        assertFalse(PlaybackErrors.probeHtml("not a url", timeoutMs = 300))
    }

    /** 起一个只应答一次的最小 HTTP 服务器（纯 ServerSocket，不依赖 jdk.httpserver）。 */
    private fun withHttpServer(statusLine: String, headers: String, body: ByteArray, block: (Int) -> Unit) {
        val server = ServerSocket(0)
        Thread({
            try {
                server.accept().use { sock ->
                    val reader = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val out = sock.getOutputStream()
                    val head = "HTTP/1.1 $statusLine\r\n$headers\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                    out.write(head.toByteArray(Charsets.ISO_8859_1))
                    out.write(body)
                    out.flush()
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { server.close() }
            }
        }, "test-http-server").apply { isDaemon = true }.start()
        try {
            block(server.localPort)
        } finally {
            runCatching { server.close() }
        }
    }
}