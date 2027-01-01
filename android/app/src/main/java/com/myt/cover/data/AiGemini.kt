package com.myt.cover.data

import com.myt.cover.model.Chapter
import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.TAG_AD
import com.myt.cover.reader.TAG_FILLER
import com.myt.cover.reader.TAG_PROMO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/** Gemini API Key 的输入校验与界面掩码（任何界面都只展示末四位）。 */
object AiKeyRules {
    const val UNCONFIGURED_MASK = "未配置"

    fun normalize(raw: String): String? {
        val key = raw.trim()
        if (key.length < 12 || key.length > 256) return null
        if (key.any { it.code < 33 || it.code > 126 }) return null
        return key
    }

    /** 不可查看完整密钥：只显示「已配置 · …末四位」。 */
    fun mask(key: String?): String {
        if (key.isNullOrBlank()) return UNCONFIGURED_MASK
        return if (key.length >= 8) "已配置 · …${key.takeLast(4)}" else "已配置"
    }
}

class GeminiException(message: String) : Exception(message)

/** Gemini REST 协议、提示词与结果解析（纯逻辑，可 JVM 单测）。 */
object GeminiProtocol {
    const val DEFAULT_MODEL = "gemini-2.5-flash"
    val MODELS = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash")
    private val modelRegex = Regex("^[A-Za-z0-9._-]{3,64}$")

    fun normalizeModel(raw: String?): String {
        val text = raw?.trim().orEmpty()
        return if (modelRegex.matches(text)) text else DEFAULT_MODEL
    }

    fun endpoint(model: String): String =
        "https://generativelanguage.googleapis.com/v1beta/models/${normalizeModel(model)}:generateContent"

    fun buildRequest(prompt: String, systemInstruction: String? = null, jsonMode: Boolean = false): String {
        val root = JSONObject()
        root.put(
            "contents",
            JSONArray().put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            )
        )
        if (!systemInstruction.isNullOrBlank()) {
            root.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
            )
        }
        val generation = JSONObject().put("temperature", 0.2)
        if (jsonMode) generation.put("responseMimeType", "application/json")
        root.put("generationConfig", generation)
        return root.toString()
    }

    fun extractText(body: String): String {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return ""
        val candidates = root.optJSONArray("candidates") ?: return ""
        val first = candidates.optJSONObject(0) ?: return ""
        val parts = first.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        val out = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val text = part.optString("text", "")
            if (text.isBlank()) continue
            if (out.isNotEmpty()) out.append('\n')
            out.append(text.trim())
        }
        return out.toString().trim()
    }

    fun parseResponseBody(body: String): String {
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: throw GeminiException("Gemini 响应不是有效 JSON")
        val blocked = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
        if (blocked.isNotBlank()) throw GeminiException("Gemini 拒绝处理该请求：$blocked")
        val text = extractText(body)
        if (text.isNotBlank()) return text
        val candidate = root.optJSONArray("candidates")?.optJSONObject(0)
        val finish = candidate?.optString("finishReason").orEmpty()
        throw GeminiException(
            when {
                finish.isNotBlank() && finish != "STOP" -> "Gemini 未返回内容（$finish）"
                else -> "Gemini 返回了空内容"
            }
        )
    }

    fun stripFence(raw: String): String {
        var text = raw.trim()
        if (text.startsWith("```")) {
            val firstNl = text.indexOf('\n')
            if (firstNl >= 0) text = text.substring(firstNl + 1)
            if (text.endsWith("```")) text = text.dropLast(3)
        }
        return text.trim()
    }

    fun errorMessage(code: Int, body: String?): String {
        val head = when (code) {
            400 -> "Gemini 请求无效或 API Key 不正确（HTTP 400）"
            401, 403 -> "Gemini API Key 无效或无权限（HTTP $code）"
            404 -> "Gemini 模型不可用（HTTP 404），请在 AI 与转写里换一个模型"
            429 -> "Gemini 请求过于频繁或额度用尽（HTTP 429）"
            in 500..599 -> "Gemini 服务暂时不可用（HTTP $code）"
            else -> "Gemini 请求失败（HTTP $code）"
        }
        val detail = runCatching {
            JSONObject(body.orEmpty()).optJSONArray("error")
                ?.optJSONObject(0)?.optString("message").orEmpty()
        }.getOrNull().orEmpty().ifBlank {
            runCatching { JSONObject(body.orEmpty()).optJSONObject("error")?.optString("message").orEmpty() }
                .getOrNull().orEmpty()
        }.trim().replace(Regex("\\s+"), " ").take(120)
            .replace(Regex("AIza[0-9A-Za-z_\\-]{8,}"), "[已隐藏]")
        return if (detail.isBlank()) head else "$head：$detail"
    }

    /** 解析 m:ss / h:mm:ss / 纯数字秒。 */
    fun parseTime(value: Any?): Double? {
        return when (value) {
            is Number -> value.toDouble().takeIf { it.isFinite() }
            is String -> {
                val t = value.trim()
                t.toDoubleOrNull()?.takeIf { it.isFinite() } ?: run {
                    val parts = t.split(':').map { it.trim().toDoubleOrNull() ?: return null }
                    when (parts.size) {
                        2 -> parts[0] * 60 + parts[1]
                        3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                        else -> null
                    }
                }
            }
            else -> null
        }
    }

    fun parseChapters(raw: String, durationSec: Int): List<Chapter> {
        val root = runCatching { JSONObject(stripFence(raw)) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("chapters") ?: return emptyList()
        val out = ArrayList<Chapter>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title", "").trim().replace(Regex("\\s+"), " ").take(80)
            if (title.isEmpty()) continue
            val rawStart = obj.opt("startSec") ?: obj.opt("start") ?: continue
            val start = parseTime(rawStart) ?: continue
            var sec = floor(start.coerceAtLeast(0.0)).toInt()
            if (durationSec > 0) sec = sec.coerceAtMost(durationSec)
            out += Chapter(title = title, startSec = sec)
        }
        return out.distinctBy { it.startSec }.sortedBy { it.startSec }.take(40)
    }

    fun parseAdRanges(raw: String, durationSec: Int): List<AdRange> {
        val root = runCatching { JSONObject(stripFence(raw)) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("ads") ?: return emptyList()
        val out = ArrayList<AdRange>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val startRaw = obj.opt("startSec") ?: obj.opt("start") ?: continue
            val endRaw = obj.opt("endSec") ?: obj.opt("end") ?: continue
            val start = parseTime(startRaw) ?: continue
            var end = parseTime(endRaw) ?: continue
            var s = start.coerceAtLeast(0.0)
            if (s <= 0.0) s = 0.0
            if (durationSec > 0) end = end.coerceAtMost(durationSec.toDouble())
            if (end - start < 3.0) continue
            if (end <= 0.0) continue
            val kind = obj.optString("kind", "ad").trim().lowercase(Locale.ROOT)
            val tag = when {
                kind.contains("promo") || kind.contains("推广") -> TAG_PROMO
                kind.contains("filler") || kind.contains("intro") || kind.contains("寒暄") || kind.contains("闲聊") -> TAG_FILLER
                else -> TAG_AD
            }
            val reason = obj.optString("reason", "").trim().take(120).ifBlank { "AI 识别为广告/推广" }
            out += AdRange(
                start = s.toFloat(),
                end = end.toFloat(),
                why = reason,
                strong = false,
                ai = true,
                tag = tag,
            )
        }
        return out.sortedBy { it.start }.take(20)
    }

    fun parseWordDefinition(raw: String): String? {
        val text = stripFence(raw)
        val root = runCatching { JSONObject(text) }.getOrNull()
        val meaning = root?.optString("meaning", "").orEmpty().trim()
        val cleaned = meaning.ifBlank { if (root == null) text else "" }.trim().take(300)
        return cleaned.ifBlank { null }
    }
}

/** 提示词拼装：只把文字稿/原句交给模型，时间点以文字稿时间戳为唯一事实源。 */
object GeminiPrompts {
    const val TEST_SYSTEM = "你是连接测试助手，只回复 OK，不要输出其他内容。"
    const val TEST_PROMPT = "只回复 OK"

    fun clock(sec: Double): String {
        val total = floor(sec.coerceAtLeast(0.0)).toLong()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    /** 均匀抽样到字符预算内，保留开头、过程与结尾，避免长单集直接把首尾裁掉。 */
    fun formatTranscript(lines: List<TranscriptLine>, maxChars: Int = 16000): String {
        val formatted = lines.mapNotNull { line ->
            val text = line.en.trim().replace(Regex("\\s+"), " ").take(320)
            if (text.isEmpty()) null else "[${clock(line.startSec)}] $text"
        }
        if (formatted.isEmpty()) return ""
        val total = formatted.sumOf { it.length + 1 }
        if (total <= maxChars) return formatted.joinToString("\n")
        val step = ceil(total.toDouble() / maxChars).toInt().coerceAtLeast(1)
        val picked = ArrayList<String>()
        var budget = 0
        var i = 0
        while (i < formatted.size) {
            val line = formatted[i]
            if (budget + line.length + 1 > maxChars) break
            picked += line
            budget += line.length + 1
            i += step
        }
        val last = formatted.last()
        if (picked.lastOrNull() != last) {
            while (picked.size > 1 && budget + last.length + 1 > maxChars) {
                budget -= picked.removeAt(picked.lastIndex).length + 1
            }
            if (budget + last.length + 1 <= maxChars) picked += last
        }
        return picked.joinToString("\n")
    }

    fun adScan(episodeTitle: String, durationSec: Int, lines: List<TranscriptLine>): String {
        val transcript = formatTranscript(lines)
        return """
你是播客广告区间识别助手。根据带时间戳的英文文字稿找出真正的商业广告、赞助口播、优惠码推广、自我推广（Patreon/订阅/周边/巡演等）以及明显的开场寒暄跑题。
要求：
1. 只返回 JSON，不要任何解释，格式：{"ads":[{"startSec":整数秒,"endSec":整数秒,"kind":"ad|promo|filler","reason":"中文简短理由"}]}。
2. 时间必须落在对应文字片段的开始与结束之间，不要编造文字稿之外的内容；没有找到就返回 {"ads":[]}。
3. kind 只能是 ad（商业广告/赞助）、promo（自我推广/订阅/周边）、filler（寒暄/跑题）。
4. 每段至少 3 秒，最多 8 段，按开始时间升序。

单集：$episodeTitle
时长：${clock(durationSec.toDouble())}
文字稿：
$transcript
""".trim()
    }

    fun chapters(episodeTitle: String, durationSec: Int, lines: List<TranscriptLine>): String {
        val transcript = formatTranscript(lines)
        return """
你是播客章节编辑。根据带时间戳的文字稿为这一集划分 4–12 个章节，每个章节标题用简洁中文概括该段主题（不超过 16 个字），不要写时间点进标题。
要求：
1. 只返回 JSON，不要任何解释，格式：{"chapters":[{"title":"章节标题","startSec":整数秒}]}。
2. 第一章 startSec 必须为 0；之后每个 startSec 必须来自文字稿时间戳附近，严格递增；不要编造文字稿里没有的主题。
3. 章节要覆盖整集，最多 12 章。

单集：$episodeTitle
时长：${clock(durationSec.toDouble())}
文字稿：
$transcript
""".trim()
    }

    fun wordDefinition(word: String, sentenceEn: String, sentenceZh: String): String {
        return """
你是英语学习词典助手。请解释单词在给定句子里的含义，用简体中文，包含词性和本句语境义，不超过 60 个字；只返回 JSON：{"meaning":"词性 + 中文释义（结合本句）"}，不要编造词典里不存在的义项。

单词：$word
原句：$sentenceEn
${if (sentenceZh.isNotBlank()) "参考译文：$sentenceZh" else ""}
""".trim()
    }
}

/** 429/5xx 的有限指数退避策略（纯逻辑，可单测）；不重试 4xx 鉴权/参数错误，避免无意义重放。 */
object GeminiRetry {
    const val MAX_RETRIES = 2
    const val BASE_DELAY_MS = 1_000L
    const val MAX_DELAY_MS = 10_000L

    fun shouldRetry(code: Int): Boolean = code == 429 || code in 500..599

    fun parseRetryAfter(header: String?): Long? {
        val raw = header?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return raw.toLongOrNull()?.takeIf { it > 0L }
    }

    /** 第 attempt 次失败后的等待时间（attempt 从 0 起）：1s、2s；服务端给了 Retry-After 时优先采用并夹在 0.5–10s。 */
    fun backoffMs(attempt: Int, retryAfterSec: Long? = null): Long {
        if (retryAfterSec != null && retryAfterSec > 0L) {
            return (retryAfterSec * 1000L).coerceIn(500L, MAX_DELAY_MS)
        }
        return (BASE_DELAY_MS shl attempt.coerceIn(0, 4)).coerceAtMost(MAX_DELAY_MS)
    }
}

/** Gemini REST 调用；密钥只放在 x-goog-api-key 请求头，不进 URL、不进日志。 */
class GeminiClient(private val keyProvider: () -> String?) {
    suspend fun generate(
        model: String,
        prompt: String,
        systemInstruction: String? = null,
        jsonMode: Boolean = false,
        connectTimeoutMs: Int = 10_000,
        readTimeoutMs: Int = 60_000,
    ): String = withContext(Dispatchers.IO) {
        val key = keyProvider()?.trim().orEmpty()
        if (key.isEmpty()) throw GeminiException("未配置 Gemini API Key，请到 设置 → AI 与转写 配置")
        val body = GeminiProtocol.buildRequest(prompt, systemInstruction, jsonMode).toByteArray(Charsets.UTF_8)
        var lastError: GeminiException? = null
        for (attempt in 0..GeminiRetry.MAX_RETRIES) {
            val conn = try {
                NetRoute.open(GeminiProtocol.endpoint(model), NetKind.CREDENTIAL)
            } catch (t: Throwable) {
                throw GeminiException("Gemini 网络地址无效：${t.message ?: "未知错误"}")
            }
            var retryDelayMs: Long? = null
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.doOutput = true
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("x-goog-api-key", key)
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
                        if (total > MAX_RESPONSE_BYTES) throw GeminiException("Gemini 响应过大")
                        out.write(bytes, 0, n)
                    }
                    out.toString("UTF-8")
                }.orEmpty()
                if (code !in 200..299) {
                    val error = GeminiException(GeminiProtocol.errorMessage(code, text))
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
                    return@withContext GeminiProtocol.parseResponseBody(text)
                }
            } catch (e: GeminiException) {
                throw e
            } catch (t: Throwable) {
                throw GeminiException(
                    "Gemini 网络请求失败（请检查网络，或在 设置 → 订阅与 RSS → 代理与镜像 切换网络路由）：" +
                        (t.message ?: t.javaClass.simpleName)
                )
            } finally {
                runCatching { conn.disconnect() }
            }
            retryDelayMs?.let { delay(it) }
        }
        throw lastError ?: GeminiException("Gemini 请求失败")
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    }
}

/** AI 生成章节的落盘编解码（按单集 id → 章节列表）。 */
object AiChapterCodec {
    fun encode(map: Map<String, List<Chapter>>): String {
        val root = JSONObject()
        map.forEach { (id, chapters) ->
            if (chapters.isEmpty() || id.isBlank()) return@forEach
            val arr = JSONArray()
            chapters.forEach { ch ->
                arr.put(JSONObject().put("title", ch.title).put("startSec", ch.startSec))
            }
            root.put(id, arr)
        }
        return root.toString()
    }

    fun decode(raw: String?): Map<String, List<Chapter>> {
        if (raw.isNullOrBlank()) return emptyMap()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, List<Chapter>>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val arr = root.optJSONArray(id) ?: continue
            val list = ArrayList<Chapter>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title", "").trim()
                val start = obj.optInt("startSec", -1)
                if (title.isNotEmpty() && start >= 0) list += Chapter(title.take(80), start)
            }
            val cleaned = list.distinctBy { it.startSec }.sortedBy { it.startSec }.take(40)
            if (cleaned.isNotEmpty()) out[id] = cleaned
        }
        return out
    }
}

/** 供 UI 读取的 AI 问答状态。 */
data class AiAnswerState(
    val episodeId: String,
    val question: String,
    val loading: Boolean = false,
    val answer: String = "",
    val error: String = "",
)