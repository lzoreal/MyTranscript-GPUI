package com.myt.cover.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 三家线上协议的请求体 / 响应解析 / 错误文案（纯逻辑，可 JVM 单测）。 */
object AiProtocol {
    fun buildRequest(
        provider: AiProvider,
        model: String,
        prompt: String,
        systemInstruction: String? = null,
        jsonMode: Boolean = false,
    ): String = when (provider.wire) {
        AiWire.GEMINI -> GeminiProtocol.buildRequest(prompt, systemInstruction, jsonMode)
        AiWire.OPENAI -> buildOpenAiRequest(model, prompt, systemInstruction, jsonMode)
        AiWire.ANTHROPIC -> buildAnthropicRequest(model, prompt, systemInstruction, jsonMode)
    }

    private fun buildOpenAiRequest(model: String, prompt: String, system: String?, jsonMode: Boolean): String {
        val messages = JSONArray()
        if (!system.isNullOrBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", system))
        }
        messages.put(JSONObject().put("role", "user").put("content", prompt))
        val root = JSONObject().put("model", model).put("messages", messages)
        // o 系列推理模型不接受自定义 temperature；其余统一低温保证结构化输出稳定。
        if (!Regex("^o[0-9]", RegexOption.IGNORE_CASE).containsMatchIn(model)) {
            root.put("temperature", 0.2)
        }
        if (jsonMode) root.put("response_format", JSONObject().put("type", "json_object"))
        return root.toString()
    }

    private fun buildAnthropicRequest(model: String, prompt: String, system: String?, jsonMode: Boolean): String {
        val root = JSONObject()
            .put("model", model)
            .put("max_tokens", 4096)
            .put("temperature", 0.2)
            .put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", prompt)),
            )
        val sys = listOfNotNull(
            system?.trim()?.takeIf { it.isNotEmpty() },
            if (jsonMode) "只输出合法 JSON，不要输出 Markdown 代码块或额外解释。" else null,
        ).joinToString("\n")
        if (sys.isNotBlank()) root.put("system", sys)
        return root.toString()
    }

    fun extractText(provider: AiProvider, body: String): String = when (provider.wire) {
        AiWire.GEMINI -> GeminiProtocol.extractText(body)
        AiWire.OPENAI -> extractOpenAiText(body)
        AiWire.ANTHROPIC -> extractAnthropicText(body)
    }

    private fun extractOpenAiText(body: String): String {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return ""
        val choice = root.optJSONArray("choices")?.optJSONObject(0) ?: return ""
        val message = choice.optJSONObject("message")
        val out = StringBuilder()
        val content = message?.opt("content")
        when (content) {
            is String -> out.append(content)
            is JSONArray -> for (i in 0 until content.length()) {
                val part = content.opt(i)
                if (part is JSONObject) {
                    val t = part.optString("text", "").ifBlank { part.optString("content", "") }
                    if (t.isNotBlank()) out.append(t)
                } else if (part is String) out.append(part)
            }
        }
        if (out.isBlank()) out.append(choice.optString("text", ""))
        return out.toString().trim()
    }

    private fun extractAnthropicText(body: String): String {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return ""
        val arr = root.optJSONArray("content") ?: return ""
        val out = StringBuilder()
        for (i in 0 until arr.length()) {
            val part = arr.optJSONObject(i) ?: continue
            if (part.optString("type", "text") != "text") continue
            val text = part.optString("text", "").trim()
            if (text.isEmpty()) continue
            if (out.isNotEmpty()) out.append('\n')
            out.append(text)
        }
        return out.toString().trim()
    }

    fun parseResponseBody(provider: AiProvider, body: String): String {
        if (provider.wire == AiWire.GEMINI) return GeminiProtocol.parseResponseBody(body)
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: throw GeminiException("${provider.label} 响应不是有效 JSON")
        val text = extractText(provider, body)
        if (text.isNotBlank()) return text
        val reason = when (provider.wire) {
            AiWire.OPENAI -> root.optJSONArray("choices")?.optJSONObject(0)?.optString("finish_reason").orEmpty()
            AiWire.ANTHROPIC -> root.optString("stop_reason", "").orEmpty()
            AiWire.GEMINI -> ""
        }
        throw GeminiException(
            if (reason.isNotBlank() && reason != "stop" && reason != "end_turn") {
                "${provider.label} 未返回内容（$reason）"
            } else "${provider.label} 返回了空内容"
        )
    }

    fun errorMessage(provider: AiProvider, code: Int, body: String?): String {
        if (provider.wire == AiWire.GEMINI) return GeminiProtocol.errorMessage(code, body)
        val label = provider.label
        val head = when (code) {
            400 -> "$label 请求无效或 API Key 不正确（HTTP 400）"
            401, 403 -> "$label API Key 无效或无权限（HTTP $code）"
            404 -> "$label 模型不可用（HTTP 404），请在 AI 与转写里换一个模型"
            429 -> "$label 请求过于频繁或额度用尽（HTTP 429）"
            in 500..599 -> "$label 服务暂时不可用（HTTP $code）"
            else -> "$label 请求失败（HTTP $code）"
        }
        val detail = extractErrorDetail(body)
        return if (detail.isBlank()) head else "$head：$detail"
    }

    private fun extractErrorDetail(body: String?): String {
        val raw = body.orEmpty()
        if (raw.isBlank()) return ""
        val parsed = runCatching {
            val root = JSONObject(raw)
            when (val err = root.opt("error")) {
                is JSONObject -> err.optString("message", "")
                is String -> err
                else -> root.optString("message", "")
            }
        }.getOrNull().orEmpty().ifBlank {
            runCatching {
                JSONObject(raw).optJSONArray("error")?.optJSONObject(0)?.optString("message").orEmpty()
            }.getOrNull().orEmpty()
        }.trim().replace(Regex("\\s+"), " ").take(160)
        return scrubSecrets(parsed)
    }

    /** 部分 OpenAI 兼容服务不支持 response_format.json_object 时返回 400；据此降级重试一次。 */
    fun jsonModeRejected(code: Int, body: String?): Boolean {
        if (code != 400) return false
        val text = body.orEmpty().lowercase()
        if (text.contains("response_format")) return true
        if (!text.contains("json")) return false
        return listOf("unsupported", "not support", "unknown", "unrecognized", "invalid").any { it in text }
    }

    /** 错误详情不允许回显任何常见格式的密钥。 */
    fun scrubSecrets(text: String): String = text
        .replace(Regex("AIza[0-9A-Za-z_\\-]{8,}"), "[已隐藏]")
        .replace(Regex("sk-[A-Za-z0-9_\\-]{8,}"), "[已隐藏]")
        .replace(Regex("gsk_[A-Za-z0-9_\\-]{8,}"), "[已隐藏]")
        .replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._\\-]{8,}"), "[已隐藏]")
}

/** 多服务商 AI 网络客户端：按协议组包/鉴权，429/5xx 有限退避，限制响应体积，密钥不进 URL / 日志。 */
class AiClient {
    suspend fun generate(
        providerId: String,
        baseUrl: String,
        apiKey: String?,
        model: String,
        prompt: String,
        systemInstruction: String? = null,
        jsonMode: Boolean = false,
        connectTimeoutMs: Int = 10_000,
        readTimeoutMs: Int = 60_000,
    ): String = withContext(Dispatchers.IO) {
        val provider = AiProviders.byId(providerId)
        val key = apiKey?.trim().orEmpty()
        if (!provider.keyOptional && key.isEmpty()) {
            throw GeminiException("未配置 ${provider.label} API Key，请到 设置 → AI 与转写 配置")
        }
        if (key.any { it == '\r' || it == '\n' }) throw GeminiException("API Key 格式无效")
        val modelName = AiProviders.normalizeModel(provider, model)
        val url = AiProviders.endpoint(provider, baseUrl, modelName)
        var effectiveJsonMode = jsonMode
        var jsonFallbackTried = false
        var lastError: GeminiException? = null
        var attempt = 0
        while (attempt <= GeminiRetry.MAX_RETRIES) {
            val body = AiProtocol.buildRequest(provider, modelName, prompt, systemInstruction, effectiveJsonMode)
                .toByteArray(Charsets.UTF_8)
            val conn = try {
                NetRoute.open(url, if (AiProviders.isLoopbackHttp(url)) NetKind.API else NetKind.CREDENTIAL)
            } catch (t: Throwable) {
                throw GeminiException("${provider.label} 网络地址无效：${t.message ?: "未知错误"}")
            }
            var retryDelayMs: Long? = null
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.doOutput = true
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                when (provider.wire) {
                    AiWire.GEMINI -> conn.setRequestProperty("x-goog-api-key", key)
                    AiWire.OPENAI -> if (key.isNotEmpty()) conn.setRequestProperty("Authorization", "Bearer $key")
                    AiWire.ANTHROPIC -> {
                        conn.setRequestProperty("x-api-key", key)
                        conn.setRequestProperty("anthropic-version", "2023-06-01")
                    }
                }
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { it.write(body) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val bytes = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = input.read(bytes)
                        if (n < 0) break
                        total += n
                        if (total > MAX_RESPONSE_BYTES) throw GeminiException("${provider.label} 响应过大")
                        out.write(bytes, 0, n)
                    }
                    out.toString("UTF-8")
                }.orEmpty()
                if (code !in 200..299) {
                    // 该兼容服务不认 response_format：去掉 jsonMode 立即重试一次（提示词里仍要求 JSON）。
                    if (provider.wire == AiWire.OPENAI && effectiveJsonMode && !jsonFallbackTried &&
                        AiProtocol.jsonModeRejected(code, text)
                    ) {
                        effectiveJsonMode = false
                        jsonFallbackTried = true
                        continue
                    }
                    val error = GeminiException(AiProtocol.errorMessage(provider, code, text))
                    if (GeminiRetry.shouldRetry(code) && attempt < GeminiRetry.MAX_RETRIES) {
                        lastError = error
                        retryDelayMs = GeminiRetry.backoffMs(
                            attempt,
                            GeminiRetry.parseRetryAfter(conn.getHeaderField("Retry-After")),
                        )
                    } else {
                        throw error
                    }
                } else {
                    return@withContext AiProtocol.parseResponseBody(provider, text)
                }
            } catch (e: GeminiException) {
                throw e
            } catch (t: Throwable) {
                throw GeminiException(
                    "${provider.label} 网络请求失败（请检查网络，或在 设置 → 订阅与 RSS → 代理与镜像 切换网络路由）：" +
                        (t.message ?: t.javaClass.simpleName)
                )
            } finally {
                runCatching { conn.disconnect() }
            }
            attempt += 1
            retryDelayMs?.let { delay(it) }
        }
        throw lastError ?: GeminiException("${provider.label} 请求失败")
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    }
}
