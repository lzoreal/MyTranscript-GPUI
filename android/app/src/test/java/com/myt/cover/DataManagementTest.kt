package com.myt.cover

import com.myt.cover.data.BackupRules
import com.myt.cover.data.DataExports
import com.myt.cover.data.NetRoute
import com.myt.cover.data.PluginRules
import com.myt.cover.data.WebDavClient
import com.myt.cover.data.WebDavException
import com.myt.cover.data.WebDavRules
import com.myt.cover.playback.ListenDay
import com.myt.cover.playback.ListenLog
import com.myt.cover.reader.BookmarkItem
import com.myt.cover.reader.NoteItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.InetAddress
import java.security.KeyStore
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.TrustManagerFactory
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DataManagementTest {

    @After fun tearDown() {
        NetRoute.apply("direct", "")
    }

    // ---------- 插件清单 ----------

    @Test fun pluginManifestParsesValidJsonAndRejectsInvalid() {
        val ok = PluginRules.parse(
            """{"id":"demo.cards","name":"例句卡片","version":"1.2.0","author":"林","description":"演示插件","capabilities":["ui.page","transcript.read","transcript.read"]}""",
            nowMs = 123L,
        )
        assertTrue(ok is PluginRules.Result.Ok)
        val plugin = (ok as PluginRules.Result.Ok).plugin
        assertEquals("demo.cards", plugin.id)
        assertEquals("例句卡片", plugin.name)
        assertEquals("1.2.0", plugin.version)
        assertEquals(listOf("ui.page", "transcript.read"), plugin.capabilities)
        assertTrue(plugin.enabled)
        assertEquals(123L, plugin.installedAt)

        assertTrue(PluginRules.parse("{oops", 0L) is PluginRules.Result.Invalid)
        assertTrue(PluginRules.parse("""{"id":"Bad Id","name":"x","version":"1"}""", 0L) is PluginRules.Result.Invalid)
        assertTrue(PluginRules.parse("""{"id":"okid","name":"x","version":""}""", 0L) is PluginRules.Result.Invalid)
        val forbidden = PluginRules.parse(
            """{"id":"okid","name":"x","version":"1","capabilities":["secrets.read"]}""", 0L
        )
        assertTrue(forbidden is PluginRules.Result.Invalid)
        assertTrue((forbidden as PluginRules.Result.Invalid).message.contains("secrets.read"))
    }

    @Test fun pluginManifestAcceptsZipAndRejectsOversize() {
        val manifest = """{"id":"zip.plugin","name":"压缩包插件","version":"0.1","capabilities":["library.read"]}"""
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("demo/plugin.json"))
            zip.write(manifest.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        val res = PluginRules.parseBytes(out.toByteArray(), 9L)
        assertTrue(res is PluginRules.Result.Ok)
        assertEquals("zip.plugin", (res as PluginRules.Result.Ok).plugin.id)

        val noManifest = ByteArrayOutputStream()
        ZipOutputStream(noManifest).use { zip ->
            zip.putNextEntry(ZipEntry("readme.txt"))
            zip.write("hi".toByteArray())
            zip.closeEntry()
        }
        assertTrue(PluginRules.parseBytes(noManifest.toByteArray(), 0L) is PluginRules.Result.Invalid)
        assertTrue(PluginRules.parseBytes("x".repeat(PluginRules.MAX_MANIFEST_BYTES + 1).toByteArray(), 0L) is PluginRules.Result.Invalid)
        assertTrue(PluginRules.parseBytes(ByteArray(0), 0L) is PluginRules.Result.Invalid)
    }

    @Test fun installedPluginCodecRoundTripsAndFiltersInvalid() {
        val list = listOf(
            com.myt.cover.data.InstalledPlugin(
                id = "a.one", name = "One", version = "1", author = "me", description = "desc",
                capabilities = listOf("ui.page", "bogus.read"), enabled = false, installedAt = 7L,
            )
        )
        val decoded = PluginRules.decodeInstalled(PluginRules.encodeInstalled(list))
        assertEquals(1, decoded.size)
        assertEquals(listOf("ui.page"), decoded[0].capabilities)
        assertFalse(decoded[0].enabled)
        assertEquals("id: a.one", "id: " + decoded[0].id)
        assertTrue(PluginRules.decodeInstalled("not json").isEmpty())
        assertTrue(PluginRules.decodeInstalled("""[{"id":"BAD"},{"id":"okay","name":"Ok","version":"1"}]""").map { it.id } == listOf("okay"))
    }

    // ---------- 导出与备份 ----------

    @Test fun listenCsvExportsSortedDaysAndQuotes() {
        val log = ListenLog(
            days = mapOf(
                "2026-12-19" to ListenDay(
                    "2026-12-19", 305_000L,
                    mapOf("hwmym" to 200_000L, "daily" to 105_000L),
                    setOf("e1", "e2"),
                    mapOf("e1" to 200_000L, "e2" to 105_000L),
                ),
                "2026-12-20" to ListenDay("2026-12-20", 90_000L, mapOf("hwmym" to 90_000L), setOf("e3")),
            )
        )
        val csv = DataExports.listenCsv(log)
        val lines = csv.trim().split('\n')
        assertEquals("date,total_seconds,total_minutes,episodes,shows", lines[0])
        assertEquals("2026-12-19,305,5.1,2,hwmym:200.0;daily:105.0", lines[1])
        assertEquals("2026-12-20,90,1.5,1,hwmym:90.0", lines[2])
    }

    @Test fun notesMarkdownContainsBothSectionsAndEmptyFallback() {
        val notes = listOf(NoteItem("ep1", "精听复述", "第一行\n第二行", 1_700_000_000_000L))
        val marks = listOf(
            BookmarkItem("b1", "ep1", "Dropping the Mask", "Hidden Brain", "We couldn't be happier.", "我们开心极了。", 65.5, 1_700_000_100_000L)
        )
        val md = DataExports.notesMarkdown(notes, marks)
        assertTrue(md.startsWith("# MyTranscript 笔记与书签"))
        assertTrue(md.contains("## 笔记（1）"))
        assertTrue(md.contains("### 精听复述 · ep1"))
        assertTrue(md.contains("> 第一行\n> 第二行"))
        assertTrue(md.contains("## 书签（1）"))
        assertTrue(md.contains("### Dropping the Mask"))
        assertTrue(md.contains("- 位置：1:05（ep1）"))
        assertTrue(md.contains("- 原文：We couldn't be happier."))
        val empty = DataExports.notesMarkdown(emptyList(), emptyList())
        assertTrue(empty.contains("暂无笔记"))
        assertTrue(empty.contains("暂无书签"))
    }

    @Test fun backupRulesDailyAndKeepSeven() {
        val today = BackupRules.dateKey(1_700_000_000_000L, java.time.ZoneId.of("UTC"))
        assertEquals("2023-11-14", today)
        assertEquals("backup-2023-11-14.json", BackupRules.fileName(today))
        assertTrue(BackupRules.shouldRun(true, "", today))
        assertFalse(BackupRules.shouldRun(true, today, today))
        assertFalse(BackupRules.shouldRun(false, "", today))
        val names = (1..9).map { "backup-2026-12-%02d.json".format(it) } + "notes.txt" + "backup-bad.json"
        val prune = BackupRules.prune(names)
        assertEquals(listOf("backup-2026-12-01.json", "backup-2026-12-02.json"), prune)
        assertTrue(BackupRules.prune(names.take(7)).isEmpty())
    }

    // ---------- WebDAV ----------

    @Test fun webDavRulesNormalizeAndValidate() {
        assertNull(WebDavRules.normalizeBase(""))
        assertNull(WebDavRules.normalizeBase("ftp://dav.example.com/x"))
        assertNull(WebDavRules.normalizeBase("http://dav.example.com/x"))
        assertNull(WebDavRules.normalizeBase("https://user:pass@dav.example.com/x"))
        assertNull(WebDavRules.normalizeBase("https://user@dav.example.com/x"))
        assertNull(WebDavRules.normalizeBase("https://dav.example.com/x?token=1"))
        assertEquals("https://dav.example.com/dir/", WebDavRules.normalizeBase(" https://dav.example.com/dir "))
        assertEquals(
            "https://dav.example.com/dir/mytranscript-sync.json",
            WebDavRules.syncFileUrl("https://dav.example.com/dir/"),
        )
        assertEquals("dav.example.com:8443", WebDavRules.hostLabel("https://dav.example.com:8443/dir"))
        assertEquals("", WebDavRules.hostLabel("bad"))
        assertTrue(WebDavRules.sameOrigin("https://dav.example.com/a", "https://dav.example.com/b"))
        assertTrue(WebDavRules.sameOrigin("https://dav.example.com:8443/a", "https://dav.example.com:8443/b"))
        assertFalse(WebDavRules.sameOrigin("https://dav.example.com/a", "https://evil.example.com/b"))
        assertFalse(WebDavRules.sameOrigin("https://dav.example.com/a", "http://dav.example.com/b"))
        assertFalse(WebDavRules.sameOrigin("https://dav.example.com:8443/a", "https://dav.example.com:9443/b"))
        assertEquals("（无）", WebDavRules.maskUser(" "))
        assertEquals("u***", WebDavRules.maskUser("user@example.com"))
        assertEquals("**", WebDavRules.maskUser("ab"))
    }

    private fun createTestTls(): Triple<SSLContext, SSLContext, File> {
        val ks = File.createTempFile("myt-webdav-test-", ".p12").apply { delete() }
        val exe = File(System.getProperty("java.home"), "bin/keytool.exe")
        val noExt = File(System.getProperty("java.home"), "bin/keytool")
        val keytool = when {
            exe.exists() -> exe.absolutePath
            noExt.exists() -> noExt.absolutePath
            else -> "keytool"
        }
        val proc = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "test", "-keyalg", "RSA", "-keysize", "2048",
            "-dname", "CN=127.0.0.1", "-validity", "1", "-storetype", "PKCS12",
            "-keystore", ks.absolutePath, "-storepass", "changeit", "-keypass", "changeit", "-noprompt",
        ).redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader().use { it.readText() }
        assertTrue("keytool 生成测试证书失败：$output", proc.waitFor() == 0)
        val keyStore = KeyStore.getInstance("PKCS12").apply {
            FileInputStream(ks).use { load(it, "changeit".toCharArray()) }
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, "changeit".toCharArray())
        }
        val serverCtx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(keyStore) }
        val clientCtx = SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, null) }
        return Triple(serverCtx, clientCtx, ks)
    }

    @Test fun webDavClientRoundTripAuthAndSafeRedirects() {
        val stored = AtomicReference<String?>(null)
        val expectedAuth = "Basic " + java.util.Base64.getEncoder().encodeToString("user:pass".toByteArray())
        val (serverCtx, clientCtx, ksFile) = createTestTls()
        val oldFactory = HttpsURLConnection.getDefaultSSLSocketFactory()
        val oldVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
        HttpsURLConnection.setDefaultSSLSocketFactory(clientCtx.socketFactory)
        HttpsURLConnection.setDefaultHostnameVerifier { _, _ -> true }
        val server = serverCtx.serverSocketFactory.createServerSocket(0, 50, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
        val worker = Thread {
            while (!server.isClosed) {
                try {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
                        val requestLine = reader.readLine() ?: return@use
                        val headers = HashMap<String, String>()
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                            val idx = h.indexOf(':')
                            if (idx > 0) headers[h.substring(0, idx).trim().lowercase()] = h.substring(idx + 1).trim()
                        }
                        val len = headers["content-length"]?.toIntOrNull() ?: 0
                        val chars = CharArray(len)
                        var got = 0
                        while (got < len) {
                            val n = reader.read(chars, got, len - got)
                            if (n < 0) break
                            got += n
                        }
                        val body = String(chars, 0, got)
                        val method = requestLine.substringBefore(' ')
                        val target = requestLine.split(" ").getOrNull(1).orEmpty()
                        val authOk = headers["authorization"] == expectedAuth
                        val reply: Triple<Int, String, String> = when {
                            !authOk -> Triple(401, "unauthorized", "")
                            method == "GET" && target.startsWith("/dav/cross/") ->
                                Triple(302, "", "Location: https://evil.example/steal\r\n")
                            method == "GET" && target.startsWith("/dav/redirect/") ->
                                Triple(302, "", "Location: /dav/mytranscript-sync.json\r\n")
                            method == "GET" -> {
                                val cur = stored.get()
                                if (cur == null) Triple(404, "missing", "") else Triple(200, cur, "")
                            }
                            method == "PUT" -> {
                                stored.set(body)
                                Triple(201, "", "")
                            }
                            else -> Triple(405, "", "")
                        }
                        val (code, payload, extra) = reply
                        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
                        val head = "HTTP/1.1 $code X\r\n${extra}Content-Length: ${payloadBytes.size}\r\nConnection: close\r\n\r\n"
                        socket.getOutputStream().write(head.toByteArray() + payloadBytes)
                        socket.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                    if (server.isClosed) break
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            NetRoute.apply("direct", "")
            val base = "https://127.0.0.1:${server.localPort}/dav/"
            val client = WebDavClient(base, "user", "pass")
            assertNull(client.get())
            val payload = """{"app":"MyTranscript-Android","version":1,"progress":{"e1":42}}"""
            client.put(payload)
            assertEquals(payload, client.get())
            val bad = WebDavClient(base, "user", "wrong")
            val err = runCatching { bad.get() }.exceptionOrNull()
            assertNotNull(err)
            assertTrue(err is WebDavException)
            assertTrue(err!!.message!!.contains("认证失败"))

            // 同源重定向自动跟随且保留认证
            val redirectBase = "https://127.0.0.1:${server.localPort}/dav/redirect/"
            assertEquals(payload, WebDavClient(redirectBase, "user", "pass").get())

            // 跨源重定向直接拒绝，不向新主机发送 Authorization
            val crossBase = "https://127.0.0.1:${server.localPort}/dav/cross/"
            val crossErr = runCatching { WebDavClient(crossBase, "user", "pass").get() }.exceptionOrNull()
            assertNotNull(crossErr)
            assertTrue(crossErr is WebDavException)
            assertTrue(crossErr!!.message!!.contains("重定向被拒绝"))
        } finally {
            server.close()
            worker.join(1000)
            HttpsURLConnection.setDefaultSSLSocketFactory(oldFactory)
            HttpsURLConnection.setDefaultHostnameVerifier(oldVerifier)
            ksFile.delete()
        }
    }
}