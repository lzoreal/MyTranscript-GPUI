package com.myt.cover

import com.myt.cover.data.AiClient
import com.myt.cover.data.GeminiException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * 用本机回环 HTTP 服务验证 AiClient 真实线上报文（请求头 / 路径 / 请求体 / 降级重试）。
 * 只绑定 127.0.0.1 的随机端口，不访问外网、不依赖 Android 运行时。
 */
class AiClientHttpTest {

    private data class Request(val method: String, val path: String, val headers: Map<String, String>, val body: String)

    private class LocalAiServer(replies: List<Pair<Int, String>>) : Closeable {
        private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val requests = CopyOnWriteArrayList<Request>()
        val port: Int get() = server.localPort

        private val worker = thread(isDaemon = true, name = "local-ai-server") {
            runCatching {
                for ((status, replyBody) in replies) {
                    server.accept().use { sock ->
                        sock.soTimeout = 5_000
                        val input = sock.getInputStream()
                        val head = ByteArrayOutputStream()
                        var state = 0
                        while (state < 4) {
                            val b = input.read()
                            if (b < 0) break
                            head.write(b)
                            state = when {
                                state == 0 && b == '\r'.code -> 1
                                state == 1 && b == '\n'.code -> 2
                                state == 2 && b == '\r'.code -> 3
                                state == 3 && b == '\n'.code -> 4
                                b == '\r'.code -> 1
                                else -> 0
                            }
                        }
                        val lines = head.toString("ISO-8859-1").split("\r\n")
                        val (method, path) = lines.first().split(" ").let { it[0] to it[1] }
                        val headers = linkedMapOf<String, String>()
                        for (line in lines.drop(1)) {
                            val idx = line.indexOf(':')
                            if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                        }
                        val length = headers["content-length"]?.toIntOrNull() ?: 0
                        val bodyBytes = ByteArray(length)
                        var read = 0
                        while (read < length) {
                            val n = input.read(bodyBytes, read, length - read)
                            if (n < 0) break
                            read += n
                        }
                        requests += Request(method, path, headers, String(bodyBytes, 0, read, Charsets.UTF_8))

                        val out = replyBody.toByteArray(Charsets.UTF_8)
                        val reason = when (status) {
                            200 -> "OK"
                            400 -> "Bad Request"
                            401 -> "Unauthorized"
                            429 -> "Too Many Requests"
                            else -> "Error"
                        }
                        val responseHead = "HTTP/1.1 $status $reason\r\n" +
                            "Content-Type: application/json; charset=utf-8\r\n" +
                            "Content-Length: ${out.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        sock.getOutputStream().apply {
                            write(responseHead.toByteArray(Charsets.ISO_8859_1))
                            write(out)
                            flush()
                        }
                    }
                }
            }
        }

        override fun close() {
            runCatching { server.close() }
            worker.join(1_000)
        }
    }

    @Test fun openAiRetryWithoutResponseFormatWhenCompatibleServerRejectsIt() {
        val error = """{"error":{"message":"response_format is not supported by this model","type":"invalid_request_error"}}"""
        val ok = """{"choices":[{"message":{"role":"assistant","content":"OK-FALLBACK"}}]}"""
        LocalAiServer(listOf(400 to error, 200 to ok)).use { srv ->
            val result = runBlocking {
                AiClient().generate(
                    providerId = "openai",
                    baseUrl = "http://127.0.0.1:${srv.port}/v1",
                    apiKey = "sk-secret-123456",
                    model = "gpt-4o-mini",
                    prompt = "只输出 JSON",
                    jsonMode = true,
                    connectTimeoutMs = 3_000,
                    readTimeoutMs = 3_000,
                )
            }
            assertEquals("OK-FALLBACK", result)
            assertEquals(2, srv.requests.size)
            val first = srv.requests[0]
            val second = srv.requests[1]
            assertEquals("POST", first.method)
            assertEquals("/v1/chat/completions", first.path)
            assertEquals("Bearer sk-secret-123456", first.headers["authorization"])
            assertTrue(first.body.contains("\"response_format\""))
            assertTrue(first.body.contains("\"gpt-4o-mini\""))
            assertFalse(second.body.contains("\"response_format\""))
            assertEquals("Bearer sk-secret-123456", second.headers["authorization"])
            assertTrue(second.body.contains("只输出 JSON"))
        }
    }

    @Test fun anthropicUsesApiKeyVersionHeadersAndMessagesEndpoint() {
        val ok = """{"content":[{"type":"text","text":"OK-ANTH"}]}"""
        LocalAiServer(listOf(200 to ok)).use { srv ->
            val result = runBlocking {
                AiClient().generate(
                    providerId = "claude",
                    baseUrl = "http://127.0.0.1:${srv.port}",
                    apiKey = "sk-ant-secret",
                    model = "claude-3-5-haiku-latest",
                    prompt = "hi",
                    systemInstruction = "be brief",
                    connectTimeoutMs = 3_000,
                    readTimeoutMs = 3_000,
                )
            }
            assertEquals("OK-ANTH", result)
            val req = srv.requests.single()
            assertEquals("/v1/messages", req.path)
            assertEquals("sk-ant-secret", req.headers["x-api-key"])
            assertEquals("2023-06-01", req.headers["anthropic-version"])
            assertFalse(req.headers.containsKey("authorization"))
            assertTrue(req.body.contains("\"claude-3-5-haiku-latest\""))
            assertTrue(req.body.contains("be brief"))
        }
    }

    @Test fun openAi401SurfacesScrubbedErrorWithoutLeakingKey() {
        val err = """{"error":{"message":"Incorrect API key provided: sk-secret-123456"}}"""
        LocalAiServer(listOf(401 to err)).use { srv ->
            val message = try {
                runBlocking {
                    AiClient().generate(
                        providerId = "openai",
                        baseUrl = "http://127.0.0.1:${srv.port}/v1",
                        apiKey = "sk-secret-123456",
                        model = "gpt-4o-mini",
                        prompt = "hi",
                        connectTimeoutMs = 3_000,
                        readTimeoutMs = 3_000,
                    )
                }
                ""
            } catch (e: GeminiException) {
                e.message.orEmpty()
            }
            assertTrue(message.startsWith("OpenAI API Key 无效或无权限（HTTP 401）"))
            assertFalse(message.contains("sk-secret-123456"))
            assertEquals(1, srv.requests.size)
        }
    }
}