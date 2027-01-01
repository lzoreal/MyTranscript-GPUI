package com.myt.cover

import com.myt.cover.data.NetKind
import com.myt.cover.data.NetMode
import com.myt.cover.data.NetRoute
import com.myt.cover.data.NetRouteRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket

class NetRouteTest {

    @Test fun modeParsingFallsBackToDirect() {
        assertEquals(NetMode.DIRECT, NetMode.fromKey("direct"))
        assertEquals(NetMode.SYSTEM, NetMode.fromKey("system"))
        assertEquals(NetMode.MIRROR, NetMode.fromKey("mirror"))
        assertEquals(NetMode.DIRECT, NetMode.fromKey(null))
        assertEquals(NetMode.DIRECT, NetMode.fromKey("unknown"))
        assertEquals("直连", NetRouteRules.describe("direct", ""))
        assertEquals("走系统代理", NetRouteRules.describe("system", ""))
        assertEquals("自建镜像（未配置）", NetRouteRules.describe("mirror", ""))
        assertEquals("自建镜像", NetRouteRules.describe("mirror", "https://m.example.com"))
    }

    @Test fun normalizeMirrorBaseRejectsInvalid() {
        assertNull(NetRouteRules.normalizeMirrorBase(""))
        assertNull(NetRouteRules.normalizeMirrorBase("   "))
        assertNull(NetRouteRules.normalizeMirrorBase("ftp://mirror.example.com"))
        assertNull(NetRouteRules.normalizeMirrorBase("not a url"))
        assertNull(NetRouteRules.normalizeMirrorBase("https://"))
        assertEquals("https://mirror.example.com", NetRouteRules.normalizeMirrorBase(" https://mirror.example.com/ "))
        assertEquals(
            "https://mirror.example.com/{url}",
            NetRouteRules.normalizeMirrorBase("https://mirror.example.com/{url}/"),
        )
        assertEquals(
            "https://mirror.example.com/?url=",
            NetRouteRules.normalizeMirrorBase("https://mirror.example.com/?url="),
        )
    }

    @Test fun mirrorUrlSupportsPlaceholderQueryAndPrefix() {
        val original = "https://itunes.apple.com/us/rss/toppodcasts/limit=50/json"
        val encoded = java.net.URLEncoder.encode(original, "UTF-8")
        assertEquals(
            "https://m.example.com/fetch?u=$encoded",
            NetRouteRules.mirrorUrl("https://m.example.com/fetch?u={url}", original),
        )
        assertEquals(
            "https://m.example.com/raw?url=$encoded",
            NetRouteRules.mirrorUrl("https://m.example.com/raw?url=", original),
        )
        assertEquals(
            "https://m.example.com/$original",
            NetRouteRules.mirrorUrl("https://m.example.com/", original),
        )
        assertEquals(original, NetRouteRules.mirrorUrl("", original))
    }

    @Test fun applySwitchesEffectiveUrlAndGuardUnconfiguredMirror() {
        NetRoute.apply("system", "")
        assertEquals(NetMode.SYSTEM, NetRoute.mode)
        assertEquals("https://example.com/a", NetRoute.effectiveUrl("https://example.com/a"))

        NetRoute.apply("mirror", "")
        assertEquals(NetMode.DIRECT, NetRoute.mode)

        NetRoute.apply("mirror", "https://m.example.com/{url}")
        assertEquals(NetMode.MIRROR, NetRoute.mode)
        val encoded = java.net.URLEncoder.encode("https://example.com/a", "UTF-8")
        assertEquals("https://m.example.com/$encoded", NetRoute.effectiveUrl("https://example.com/a", NetKind.RSS))
        assertEquals("https://m.example.com/$encoded", NetRoute.effectiveUrl("https://example.com/a", NetKind.COVER))
        assertEquals("https://m.example.com/$encoded", NetRoute.effectiveUrl("https://example.com/a", NetKind.TRANSCRIPT))
        assertEquals("https://m.example.com/$encoded", NetRoute.effectiveUrl("https://example.com/a", NetKind.CATALOG))
        // API（Gemini / WebDAV / 模型下载 / 音频）带密钥或凭据，镜像模式也绝不改写
        assertEquals("https://example.com/a", NetRoute.effectiveUrl("https://example.com/a", NetKind.API))
        assertEquals("https://example.com/a", NetRoute.effectiveUrl("https://example.com/a"))

        NetRoute.apply("direct", "")
        assertEquals(NetMode.DIRECT, NetRoute.mode)
        assertEquals("https://example.com/a", NetRoute.effectiveUrl("https://example.com/a"))
    }

    @Test fun credentialRequestsRefuseCleartextEvenWithGlobalHttpAllowed() {
        NetRoute.apply("direct", "")
        try {
            NetRoute.open("http://example.com/gemini", NetKind.CREDENTIAL)
            org.junit.Assert.fail("credential request must refuse http")
        } catch (e: java.io.IOException) {
            assertTrue(e.message!!.contains("HTTPS"))
        }
        // https 凭据请求在创建连接阶段不抛错（不发起网络）
        val conn = NetRoute.open("https://generativelanguage.googleapis.com/v1beta/models/x:generateContent", NetKind.CREDENTIAL)
        assertTrue(conn is javax.net.ssl.HttpsURLConnection)
        conn.disconnect()

        // 镜像模式也不会改写凭据请求
        NetRoute.apply("mirror", "http://127.0.0.1:1/?url=")
        assertEquals(
            "https://example.com/a",
            NetRoute.effectiveUrl("https://example.com/a", NetKind.CREDENTIAL),
        )
        NetRoute.apply("direct", "")
    }

    @Test fun openRoutesRealRequestsThroughMirrorGateway() {
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val worker = Thread {
            while (!server.isClosed) {
                try {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        val requestLine = reader.readLine() ?: return@use
                        while (true) {
                            val header = reader.readLine()
                            if (header.isNullOrEmpty()) break
                        }
                        val target = requestLine.split(" ").getOrNull(1).orEmpty()
                        val body = "uri=$target"
                        val response = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n" +
                            "Content-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                        socket.getOutputStream().write(response.toByteArray())
                        socket.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                    if (server.isClosed) break
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        try {
            val port = server.localPort
            NetRoute.apply("direct", "")
            val direct = NetRoute.open("http://127.0.0.1:$port/direct", NetKind.RSS)
                .inputStream.bufferedReader().use { it.readText() }
            assertEquals("uri=/direct", direct)

            NetRoute.apply("mirror", "http://127.0.0.1:$port/fetch?url=")
            val mirrored = NetRoute.open("https://example.com/feed.xml", NetKind.RSS)
                .inputStream.bufferedReader().use { it.readText() }
            assertTrue(mirrored, mirrored.startsWith("uri=/fetch?url="))
            assertTrue(mirrored, mirrored.contains("example.com"))

            NetRoute.apply("mirror", "http://127.0.0.1:$port/mirror/{url}")
            val placeholder = NetRoute.open("https://example.com/feed.xml", NetKind.COVER)
                .inputStream.bufferedReader().use { it.readText() }
            assertTrue(placeholder, placeholder.contains("/mirror/"))
            assertTrue(placeholder, placeholder.contains("example.com"))

            // 镜像模式下 API 仍直连原地址，不经过镜像网关
            val apiDirect = NetRoute.open("http://127.0.0.1:$port/gemini/v1", NetKind.API)
                .inputStream.bufferedReader().use { it.readText() }
            assertEquals("uri=/gemini/v1", apiDirect)
        } finally {
            NetRoute.apply("direct", "")
            server.close()
            worker.join(1000)
        }
    }
}