package com.myt.cover.data

import org.json.JSONObject

/** 三种线上协议：Gemini 原生、OpenAI 兼容（主流厂商大多兼容）、Anthropic Messages。 */
enum class AiWire { GEMINI, OPENAI, ANTHROPIC }

/**
 * 一家在线模型服务商：协议、默认端点、默认模型与可选模型清单。
 * 同一协议下换服务商只变端点 / 请求头 / 模型。
 */
data class AiProvider(
    val id: String,
    val label: String,
    val wire: AiWire,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val models: List<String>,
    /** 本地 / 自建服务允许不填密钥（如 Ollama）。 */
    val keyOptional: Boolean = false,
    /** 是否允许在「接口地址」里填写自定义 Base URL。 */
    val editableBaseUrl: Boolean = false,
    /** 是否允许手填模型名（聚合平台 / 火山方舟 / 本地模型）。 */
    val customModel: Boolean = false,
    val hint: String = "",
)

/** 主流 AI 服务商表与端点 / 模型规则（纯逻辑，可 JVM 单测）。 */
object AiProviders {
    const val DEFAULT_ID = "gemini"

    val ALL: List<AiProvider> = listOf(
        AiProvider(
            id = "gemini", label = "Gemini", wire = AiWire.GEMINI,
            defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
            defaultModel = GeminiProtocol.DEFAULT_MODEL,
            models = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash"),
            hint = "Google AI Studio",
        ),
        AiProvider(
            id = "openai", label = "OpenAI", wire = AiWire.OPENAI,
            defaultBaseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-4o-mini",
            models = listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini", "gpt-4.1", "o4-mini"),
            editableBaseUrl = true, customModel = true,
            hint = "platform.openai.com",
        ),
        AiProvider(
            id = "claude", label = "Claude", wire = AiWire.ANTHROPIC,
            defaultBaseUrl = "https://api.anthropic.com/v1/messages",
            defaultModel = "claude-sonnet-4-5",
            models = listOf("claude-sonnet-4-5", "claude-haiku-4-5", "claude-opus-4-1", "claude-3-5-sonnet-latest"),
            editableBaseUrl = true, customModel = true,
            hint = "console.anthropic.com",
        ),
        AiProvider(
            id = "deepseek", label = "DeepSeek", wire = AiWire.OPENAI,
            defaultBaseUrl = "https://api.deepseek.com/v1",
            defaultModel = "deepseek-chat",
            models = listOf("deepseek-chat", "deepseek-reasoner"),
            customModel = true,
            hint = "platform.deepseek.com",
        ),
        AiProvider(
            id = "qwen", label = "通义千问", wire = AiWire.OPENAI,
            defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            defaultModel = "qwen-plus",
            models = listOf("qwen-plus", "qwen-max", "qwen-turbo", "qwen3-max"),
            customModel = true,
            hint = "DashScope 兼容模式",
        ),
        AiProvider(
            id = "kimi", label = "Kimi", wire = AiWire.OPENAI,
            defaultBaseUrl = "https://api.moonshot.cn/v1",
            defaultModel = "kimi-k2-0905-preview",
            models = listOf("kimi-k2-0905-preview", "kimi-latest", "moonshot-v1-8k", "moonshot-v1-32k"),
            customModel = true,
            hint = "platform.moonshot.cn",
        ),
        AiProvider(
            id = "glm", label = "智谱 GLM", wire = AiWire.OPENAI,
            defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
            defaultModel = "glm-4-plus",
            models = listOf("glm-4-plus", "glm-4-air", "glm-4-flash", "glm-4.5"),
            customModel = true,
            hint = "open.bigmodel.cn",
        ),
        AiProvider(
            id = "doubao", label = "豆包", wire = AiWire.OPENAI,
            defaultBaseUrl = "https://ark.cn-beijing.volces.com/api/v3",
            defaultModel = "doubao-seed-1-6-250615",
            models = listOf("doubao-seed-1-6-250615", "doubao-1-5-pro-32k-250115", "doubao-1-5-lite-32k-250115"),
            editableBaseUrl = true, customModel = true,
            hint = "火山方舟（可填接入点 ID）",
        ),
        AiProvider(
            id = "openrouter", label = "OpenRouter", wire = AiWire.OPENAI,
            defaultBaseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "openai/gpt-4o-mini",
            models = listOf("openai/gpt-4o-mini", "anthropic/claude-sonnet-4", "google/gemini-2.5-flash", "deepseek/deepseek-chat"),
            editableBaseUrl = true, customModel = true,
            hint = "openrouter.ai",
        ),
        AiProvider(
            id = "groq", label = "Groq", wire = AiWire.OPENAI,
            defaultBaseUrl = "https://api.groq.com/openai/v1",
            defaultModel = "llama-3.3-70b-versatile",
            models = listOf("llama-3.3-70b-versatile", "qwen/qwen3-32b", "openai/gpt-oss-120b"),
            customModel = true,
            hint = "console.groq.com",
        ),
        AiProvider(
            id = "ollama", label = "Ollama 本地", wire = AiWire.OPENAI,
            defaultBaseUrl = "http://127.0.0.1:11434/v1",
            defaultModel = "qwen3",
            models = listOf("qwen3", "llama3.2", "gemma3", "deepseek-r1"),
            keyOptional = true, editableBaseUrl = true, customModel = true,
            hint = "本机 Ollama / LM Studio，无需密钥",
        ),
        AiProvider(
            id = "custom", label = "自定义", wire = AiWire.OPENAI,
            defaultBaseUrl = "",
            defaultModel = "",
            models = emptyList(),
            keyOptional = true, editableBaseUrl = true, customModel = true,
            hint = "OpenAI 兼容接口",
        ),
    )

    /** 兼容旧别名与大小写：google→gemini、anthropic→claude、openai-compatible→custom；未知回落 gemini。 */
    fun normalizeId(raw: String?): String {
        val id = raw?.trim()?.lowercase().orEmpty()
        val mapped = when (id) {
            "", "google" -> DEFAULT_ID
            "anthropic" -> "claude"
            "openai-compatible" -> "custom"
            "tongyi", "dashscope" -> "qwen"
            "moonshot" -> "kimi"
            "zhipu", "bigmodel" -> "glm"
            "ark", "volcengine" -> "doubao"
            "local", "lmstudio" -> "ollama"
            else -> id
        }
        return if (ALL.any { it.id == mapped }) mapped else DEFAULT_ID
    }

    fun byId(raw: String?): AiProvider {
        val id = normalizeId(raw)
        return ALL.firstOrNull { it.id == id } ?: ALL.first()
    }

    private val modelRegex = Regex("^[A-Za-z0-9._:/-]{1,96}$")
    private val modelAllowedChars = "._:/-"

    /** 输入框逐字过滤：保留常见模型名字符（含厂商前缀斜杠），去掉空白与控制字符。 */
    fun sanitizeModelInput(raw: String?): String =
        raw.orEmpty().trim().take(96).filter { it.isLetterOrDigit() || it in modelAllowedChars }

    fun isValidModelName(raw: String?): Boolean = modelRegex.matches(raw?.trim().orEmpty())

    fun normalizeModel(provider: AiProvider, raw: String?): String {
        val cleaned = sanitizeModelInput(raw)
        if (provider.customModel) return cleaned
        return if (cleaned in provider.models) cleaned else provider.defaultModel
    }

    /** 接口地址只允许 https，或本机回环 http（Ollama / LM Studio），避免把密钥明文发上公网。 */
    fun validateBaseUrl(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return "请先填写接口地址"
        if (s.any { it.isWhitespace() || it.code < 32 }) return "接口地址不能包含空白或控制字符"
        val lower = s.lowercase()
        if (lower.startsWith("https://")) {
            val host = lower.removePrefix("https://").substringBefore('/').substringBefore('?').substringBefore('#')
            if (host.isNotEmpty() && !host.startsWith(":")) return null
        } else if (lower.startsWith("http://")) {
            val rest = lower.removePrefix("http://")
            for (host in listOf("127.0.0.1", "localhost", "[::1]")) {
                if (rest.startsWith(host)) {
                    val after = rest.removePrefix(host)
                    if (after.isEmpty() || after.startsWith(":") || after.startsWith("/") || after.startsWith("?") || after.startsWith("#")) return null
                }
            }
        }
        return "接口地址只允许 https://，或本机 http://localhost / http://127.0.0.1 / http://[::1]"
    }

    /** 仅本机回环 http（已由 validateBaseUrl 放行）可走明文路由；其余 AI 请求一律 https 凭据通道且不走镜像。 */
    fun isLoopbackHttp(url: String?): Boolean = url?.trim()?.lowercase()?.startsWith("http://") == true

    fun effectiveBaseUrl(provider: AiProvider, saved: String?): String =
        saved?.trim().orEmpty().ifEmpty { provider.defaultBaseUrl }

    /** 按协议拼接生成接口地址；最后一道校验（含空模型 / 非法 URL / 明文远程 http）。 */
    fun endpoint(provider: AiProvider, savedBaseUrl: String?, model: String?): String {
        val modelName = normalizeModel(provider, model)
        if (modelName.isEmpty()) throw GeminiException("请先在 AI 与转写填写模型名称")
        if (!isValidModelName(modelName)) throw GeminiException("模型名称格式无效：只能包含字母、数字和 . _ : / -")
        val base = effectiveBaseUrl(provider, savedBaseUrl).trimEnd('/')
        validateBaseUrl(base)?.let { throw GeminiException(it) }
        return when (provider.wire) {
            AiWire.OPENAI ->
                if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
            AiWire.ANTHROPIC -> when {
                base.endsWith("/messages") -> base
                base.endsWith("/v1") -> "$base/messages"
                else -> "$base/v1/messages"
            }
            AiWire.GEMINI -> when {
                base.contains(":generateContent") -> base.replace("{model}", modelName)
                base.contains("{model}") -> base.replace("{model}", modelName)
                base.contains("/models/") -> "$base:generateContent"
                base.endsWith("/models") -> "$base/$modelName:generateContent"
                else -> "$base/models/$modelName:generateContent"
            }
        }
    }
}

/** 按服务商维度保存模型 / 接口地址的轻量 JSON map 编解码（坏数据回落空 map）。 */
object AiPrefsCodec {
    fun get(json: String?, key: String): String {
        if (json.isNullOrBlank()) return ""
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return ""
        return root.optString(key, "").trim()
    }

    fun put(json: String?, key: String, value: String): String {
        val root = runCatching { JSONObject(json.orEmpty()) }.getOrNull() ?: JSONObject()
        if (value.isBlank()) root.remove(key) else root.put(key, value.trim())
        return root.toString()
    }
}
