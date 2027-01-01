package com.myt.cover

import com.myt.cover.data.AiClient
import com.myt.cover.data.AiPrefsCodec
import com.myt.cover.data.AiProviderCipherCodec
import com.myt.cover.data.AiProtocol
import com.myt.cover.data.AiProviders
import com.myt.cover.data.AiWire
import com.myt.cover.data.GeminiException
import com.myt.cover.data.GeminiProtocol
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AiProvidersTest {

    private fun providersOf(wire: AiWire) = AiProviders.ALL.filter { it.wire == wire }

    @Test fun catalogHasDistinctIdsValidModelsAndGeminiAsDefault() {
        val ids = AiProviders.ALL.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        assertEquals("gemini", AiProviders.DEFAULT_ID)
        assertEquals("gemini-2.5-flash", AiProviders.byId(null).defaultModel)
        assertTrue(AiProviders.ALL.size >= 11)
        AiProviders.ALL.forEach { p ->
            assertTrue(p.label.isNotBlank())
            assertTrue("models of ${p.id}", p.models.all { AiProviders.isValidModelName(it) })
            if (p.defaultModel.isNotBlank()) assertTrue("default model of ${p.id}", AiProviders.isValidModelName(p.defaultModel))
            if (p.keyOptional) assertTrue("optional provider ${p.id} should be editable", p.editableBaseUrl)
        }
        // 主流服务商全部在列
        listOf("gemini", "openai", "claude", "deepseek", "qwen", "kimi", "glm", "doubao", "openrouter", "groq", "ollama", "custom")
            .forEach { id -> assertEquals(id, AiProviders.byId(id).id) }
    }

    @Test fun legacyAliasesAndUnknownIdsNormalize() {
        assertEquals("gemini", AiProviders.normalizeId("google"))
        assertEquals("gemini", AiProviders.normalizeId(""))
        assertEquals("gemini", AiProviders.normalizeId("unknown-provider"))
        assertEquals("claude", AiProviders.normalizeId("Anthropic"))
        assertEquals("qwen", AiProviders.normalizeId("tongyi"))
        assertEquals("qwen", AiProviders.normalizeId("dashscope"))
        assertEquals("kimi", AiProviders.normalizeId("moonshot"))
        assertEquals("glm", AiProviders.normalizeId("zhipu"))
        assertEquals("glm", AiProviders.normalizeId("bigmodel"))
        assertEquals("doubao", AiProviders.normalizeId("ark"))
        assertEquals("doubao", AiProviders.normalizeId("volcengine"))
        assertEquals("ollama", AiProviders.normalizeId("local"))
        assertEquals("ollama", AiProviders.normalizeId("lmstudio"))
        assertEquals("custom", AiProviders.normalizeId("openai-compatible"))
        assertEquals("openai", AiProviders.normalizeId(" OpenAI "))
    }

    @Test fun openAiCompatibleEndpointsJoinChatCompletions() {
        val openai = AiProviders.byId("openai")
        assertEquals("https://api.openai.com/v1/chat/completions", AiProviders.endpoint(openai, "", "gpt-4o-mini"))
        assertEquals("https://api.openai.com/v1/chat/completions", AiProviders.endpoint(openai, null, "gpt-4.1"))
        assertEquals("https://proxy.example.com/v1/chat/completions", AiProviders.endpoint(openai, "https://proxy.example.com/v1/", "gpt-4o"))
        assertEquals("https://api.openai.com/v1/chat/completions", AiProviders.endpoint(openai, "https://api.openai.com/v1/chat/completions", "gpt-4o-mini"))

        val deepseek = AiProviders.byId("deepseek")
        assertEquals("https://api.deepseek.com/v1/chat/completions", AiProviders.endpoint(deepseek, "", "deepseek-chat"))
        val qwen = AiProviders.byId("qwen")
        assertEquals("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", AiProviders.endpoint(qwen, "", "qwen-plus"))
        val kimi = AiProviders.byId("kimi")
        assertEquals("https://api.moonshot.cn/v1/chat/completions", AiProviders.endpoint(kimi, "", "kimi-k2-0905-preview"))
        val glm = AiProviders.byId("glm")
        assertEquals("https://open.bigmodel.cn/api/paas/v4/chat/completions", AiProviders.endpoint(glm, "", "glm-4-plus"))
        val doubao = AiProviders.byId("doubao")
        assertEquals("https://ark.cn-beijing.volces.com/api/v3/chat/completions", AiProviders.endpoint(doubao, "", "doubao-seed-1-6-250615"))
        val groq = AiProviders.byId("groq")
        assertEquals("https://api.groq.com/openai/v1/chat/completions", AiProviders.endpoint(groq, "", "llama-3.3-70b-versatile"))
        val openrouter = AiProviders.byId("openrouter")
        assertEquals("https://openrouter.ai/api/v1/chat/completions", AiProviders.endpoint(openrouter, "", "openai/gpt-4o-mini"))
        val ollama = AiProviders.byId("ollama")
        assertEquals("http://127.0.0.1:11434/v1/chat/completions", AiProviders.endpoint(ollama, "", "qwen3"))
        val custom = AiProviders.byId("custom")
        assertEquals("https://my-llm.example.com/v1/chat/completions", AiProviders.endpoint(custom, "https://my-llm.example.com/v1", "my-model"))
        assertEquals("", custom.defaultBaseUrl)
    }

    @Test fun anthropicMessagesEndpointAcceptsFullOrBaseUrl() {
        val claude = AiProviders.byId("claude")
        assertEquals("https://api.anthropic.com/v1/messages", AiProviders.endpoint(claude, "", "claude-sonnet-4-5"))
        assertEquals("https://api.anthropic.com/v1/messages", AiProviders.endpoint(claude, "https://api.anthropic.com", "claude-sonnet-4-5"))
        assertEquals("https://api.anthropic.com/v1/messages", AiProviders.endpoint(claude, "https://api.anthropic.com/v1", "claude-sonnet-4-5"))
        assertEquals("https://api.anthropic.com/v1/messages", AiProviders.endpoint(claude, "https://api.anthropic.com/v1/messages", "claude-sonnet-4-5"))
        assertEquals("https://proxy.example.com/v1/messages", AiProviders.endpoint(claude, "https://proxy.example.com", "claude-haiku-4-5"))
    }

    @Test fun geminiEndpointMatchesLegacyDefault() {
        val gemini = AiProviders.byId("gemini")
        assertEquals(GeminiProtocol.endpoint("gemini-2.5-pro"), AiProviders.endpoint(gemini, "", "gemini-2.5-pro"))
        assertEquals(GeminiProtocol.endpoint("gemini-2.5-flash"), AiProviders.endpoint(gemini, "   ", "unknown-model"))
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent",
            AiProviders.endpoint(gemini, "https://generativelanguage.googleapis.com/v1beta", "gemini-2.0-flash"),
        )
    }

    @Test fun baseUrlAllowsHttpsAndLocalhostHttpOnly() {
        assertNull(AiProviders.validateBaseUrl("https://api.openai.com/v1"))
        assertNull(AiProviders.validateBaseUrl("https://api.openai.com"))
        assertNull(AiProviders.validateBaseUrl("http://127.0.0.1:11434/v1"))
        assertNull(AiProviders.validateBaseUrl("http://localhost:11434/v1"))
        assertNull(AiProviders.validateBaseUrl("http://[::1]:11434/v1"))
        assertNotNull(AiProviders.validateBaseUrl(""))
        assertNotNull(AiProviders.validateBaseUrl("ftp://example.com"))
        assertNotNull(AiProviders.validateBaseUrl("http://api.example.com/v1"))
        assertNotNull(AiProviders.validateBaseUrl("http://127.0.0.1.evil.com/v1"))
        assertNotNull(AiProviders.validateBaseUrl("http://localhost.evil.com/v1"))
        assertNotNull(AiProviders.validateBaseUrl("https://"))
        assertNotNull(AiProviders.validateBaseUrl("https://api.example.com/v1 bad"))
        // 明文 http 远程地址在拼端点时被拦截
        try {
            AiProviders.endpoint(AiProviders.byId("custom"), "http://api.example.com/v1", "m")
            fail("should reject remote http")
        } catch (e: GeminiException) {
            assertTrue(e.message!!.contains("https://"))
        }
    }

    @Test fun modelNamesPreserveProviderPrefixesAndRejectCommas() {
        val openrouter = AiProviders.byId("openrouter")
        assertEquals("openai/gpt-4o-mini", AiProviders.normalizeModel(openrouter, "openai/gpt-4o-mini"))
        assertEquals("anthropic/claude-3.7-sonnet", AiProviders.normalizeModel(openrouter, " anthropic/claude-3.7-sonnet "))
        assertEquals("badmodelname", AiProviders.normalizeModel(openrouter, "bad model, name"))
        assertFalse(AiProviders.normalizeModel(openrouter, "bad model, name").contains(" "))
        assertEquals("ft:gpt-4o-mini:org:name", AiProviders.normalizeModel(AiProviders.byId("openai"), "ft:gpt-4o-mini:org:name"))
        assertEquals("", AiProviders.normalizeModel(AiProviders.byId("custom"), "   "))
        assertEquals("unknown-model", AiProviders.normalizeModel(AiProviders.byId("deepseek"), "unknown-model"))
        assertEquals("gemini-2.5-pro", AiProviders.normalizeModel(AiProviders.byId("gemini"), "gemini-2.5-pro"))
        assertEquals("gemini-2.5-flash", AiProviders.normalizeModel(AiProviders.byId("gemini"), "deepseek-chat"))
        assertEquals("a".repeat(96), AiProviders.sanitizeModelInput("a".repeat(120)))
        assertTrue(AiProviders.isValidModelName("qwen3-max"))
        assertFalse(AiProviders.isValidModelName("bad model"))
        assertFalse(AiProviders.isValidModelName(""))
    }

    @Test fun prefsCodecStoresPerProviderValuesAndTolerantOfBadJson() {
        var json = "{}"
        json = AiPrefsCodec.put(json, "openai", "gpt-4.1")
        json = AiPrefsCodec.put(json, "openai", "  ")
        assertEquals("", AiPrefsCodec.get(json, "openai"))
        json = AiPrefsCodec.put(json, "deepseek", "deepseek-reasoner")
        assertEquals("deepseek-reasoner", AiPrefsCodec.get(json, "deepseek"))
        assertEquals("", AiPrefsCodec.get("not json", "deepseek"))
        assertEquals("", AiPrefsCodec.get(null, "deepseek"))
        assertEquals("{}", AiPrefsCodec.put("{}", "x", ""))
    }

    @Test fun openAiRequestContainsMessagesTemperatureAndJsonMode() {
        val openai = AiProviders.byId("openai")
        val plain = JSONObject(AiProtocol.buildRequest(openai, "gpt-4o-mini", "hello", "be nice", jsonMode = false))
        assertEquals("gpt-4o-mini", plain.getString("model"))
        assertEquals(0.2, plain.getDouble("temperature"), 0.0001)
        assertFalse(plain.has("response_format"))
        val msgs = plain.getJSONArray("messages")
        assertEquals(2, msgs.length())
        assertEquals("system", msgs.getJSONObject(0).getString("role"))
        assertEquals("be nice", msgs.getJSONObject(0).getString("content"))
        assertEquals("user", msgs.getJSONObject(1).getString("role"))
        assertEquals("hello", msgs.getJSONObject(1).getString("content"))

        val json = JSONObject(AiProtocol.buildRequest(openai, "gpt-4o-mini", "return json", null, jsonMode = true))
        assertEquals("json_object", json.getJSONObject("response_format").getString("type"))
        assertEquals(1, json.getJSONArray("messages").length())

        // o 系列推理模型不带 temperature
        val o = JSONObject(AiProtocol.buildRequest(openai, "o4-mini", "hi"))
        assertFalse(o.has("temperature"))
        val oLike = JSONObject(AiProtocol.buildRequest(openai, "O3-mini", "hi"))
        assertFalse(oLike.has("temperature"))
    }

    @Test fun anthropicRequestUsesMessagesMaxTokensAndSystemBlocks() {
        val claude = AiProviders.byId("claude")
        val plain = JSONObject(AiProtocol.buildRequest(claude, "claude-sonnet-4-5", "hello", "be nice", jsonMode = false))
        assertEquals("claude-sonnet-4-5", plain.getString("model"))
        assertEquals(4096, plain.getInt("max_tokens"))
        assertEquals("be nice", plain.getString("system"))
        assertEquals(1, plain.getJSONArray("messages").length())
        assertEquals("user", plain.getJSONArray("messages").getJSONObject(0).getString("role"))

        val json = JSONObject(AiProtocol.buildRequest(claude, "claude-haiku-4-5", "hello", null, jsonMode = true))
        assertTrue(json.getString("system").contains("JSON"))
        val jsonWithSystem = JSONObject(AiProtocol.buildRequest(claude, "claude-haiku-4-5", "hello", "be nice", jsonMode = true))
        assertTrue(jsonWithSystem.getString("system").startsWith("be nice"))
        assertTrue(jsonWithSystem.getString("system").contains("JSON"))
        val none = JSONObject(AiProtocol.buildRequest(claude, "claude-haiku-4-5", "hello"))
        assertFalse(none.has("system"))
    }

    @Test fun geminiRequestDelegatesToLegacyProtocol() {
        val gemini = AiProviders.byId("gemini")
        val body = AiProtocol.buildRequest(gemini, "gemini-2.5-flash", "hello", "sys", jsonMode = true)
        assertEquals(GeminiProtocol.buildRequest("hello", "sys", true), body)
    }

    @Test fun openAiResponseParsesStringAndArrayParts() {
        val openai = AiProviders.byId("openai")
        assertEquals("hi there", AiProtocol.parseResponseBody(openai, """{"choices":[{"message":{"role":"assistant","content":"  hi there  "}}]}"""))
        assertEquals("hello world", AiProtocol.parseResponseBody(openai, """{"choices":[{"message":{"content":[{"type":"text","text":"hello "},{"type":"text","text":"world"}]}}]}"""))
        assertEquals("fallback", AiProtocol.parseResponseBody(openai, """{"choices":[{"text":"fallback"}]}"""))
        try {
            AiProtocol.parseResponseBody(openai, """{"choices":[{"message":{"content":""},"finish_reason":"length"}]}""")
            fail("empty should fail")
        } catch (e: GeminiException) {
            assertTrue(e.message!!.contains("OpenAI 未返回内容（length）"))
        }
        try {
            AiProtocol.parseResponseBody(openai, """{"choices":[]}""")
            fail("empty should fail")
        } catch (e: GeminiException) {
            assertTrue(e.message!!.contains("OpenAI 返回了空内容"))
        }
        try {
            AiProtocol.parseResponseBody(openai, "not json")
            fail("bad json should fail")
        } catch (e: GeminiException) {
            assertTrue(e.message!!.contains("OpenAI 响应不是有效 JSON"))
        }
    }

    @Test fun anthropicResponseJoinsTextBlocksAndSkipsOtherTypes() {
        val claude = AiProviders.byId("claude")
        val body = """{"content":[{"type":"thinking","thinking":"hidden"},{"type":"text","text":"第一段"},{"type":"text","text":" 第二段 "}]}"""
        assertEquals("第一段\n第二段", AiProtocol.parseResponseBody(claude, body))
        try {
            AiProtocol.parseResponseBody(claude, """{"content":[],"stop_reason":"max_tokens"}""")
            fail("empty should fail")
        } catch (e: GeminiException) {
            assertTrue(e.message!!.contains("Claude 未返回内容（max_tokens）"))
        }
    }

    @Test fun errorMessagesIncludeProviderLabelAndScrubSecrets() {
        val openai = AiProviders.byId("openai")
        val auth = AiProtocol.errorMessage(openai, 401, """{"error":{"message":"Incorrect API key provided: sk-abcdefghijklmnop"}}""")
        assertTrue(auth.startsWith("OpenAI API Key 无效或无权限（HTTP 401）"))
        assertFalse(auth.contains("sk-abcdefghijklmnop"))
        assertTrue(auth.contains("[已隐藏]"))
        assertTrue(AiProtocol.errorMessage(openai, 404, "").contains("OpenAI 模型不可用（HTTP 404）"))
        assertTrue(AiProtocol.errorMessage(openai, 429, "").contains("OpenAI 请求过于频繁"))
        assertTrue(AiProtocol.errorMessage(openai, 503, "upstream").contains("OpenAI 服务暂时不可用（HTTP 503）"))
        val claude = AiProviders.byId("claude")
        val err = AiProtocol.errorMessage(claude, 400, """{"error":{"type":"invalid_request_error","message":"bad model"}}""")
        assertTrue(err.startsWith("Claude 请求无效或 API Key 不正确（HTTP 400）"))
        assertTrue(err.contains("bad model"))
        // Gemini 保持旧文案口径
        assertEquals(
            GeminiProtocol.errorMessage(401, "{}"),
            AiProtocol.errorMessage(AiProviders.byId("gemini"), 401, "{}"),
        )
        val scrubbed = AiProtocol.scrubSecrets("AIzaSyABCDEFGH1234567890 sk-1234567890abcdef gsk_1234567890abcdef Bearer abcdefghijklmnop")
        assertFalse(scrubbed.contains("AIzaSy"))
        assertFalse(scrubbed.contains("sk-1234567890"))
        assertFalse(scrubbed.contains("gsk_123456"))
        assertFalse(scrubbed.contains("Bearer abcdef"))
    }

    @Test fun clientFailsBeforeNetworkOnMissingKeyOrInvalidCustomConfig() = runBlocking {
        try {
            AiClient().generate(providerId = "openai", baseUrl = "", apiKey = "", model = "gpt-4o-mini", prompt = "hi")
            fail("should fail without key")
        } catch (e: GeminiException) {
            assertTrue(e.message!!.contains("未配置 OpenAI API Key"))
        }
        try {
            AiClient().generate(providerId = "custom", baseUrl = "https://api.example.com/v1", apiKey = null, model = "", prompt = "hi")
            fail("should fail without model")
        } catch (e: GeminiException) {
            assertTrue(e.message!!.contains("模型"))
        }
        try {
            AiClient().generate(providerId = "custom", baseUrl = "http://api.example.com/v1", apiKey = null, model = "m", prompt = "hi")
            fail("should fail on remote http")
        } catch (e: GeminiException) {
            assertTrue(e.message!!.contains("https://"))
        }
    }

    @Test fun jsonModeRejectionRecognizesCompatibleErrorsOnlyForBadRequest() {
        assertTrue(AiProtocol.jsonModeRejected(400, """{"error":{"message":"response_format is not supported"}}"""))
        assertTrue(AiProtocol.jsonModeRejected(400, """{"detail":"response_format json_object unsupported"}"""))
        assertTrue(AiProtocol.jsonModeRejected(400, """{"error":"json mode is not supported by model"}"""))
        assertFalse(AiProtocol.jsonModeRejected(400, """{"error":"model not found"}"""))
        assertFalse(AiProtocol.jsonModeRejected(401, """{"error":"response_format unsupported"}"""))
        assertFalse(AiProtocol.jsonModeRejected(500, """{"error":"json unsupported"}"""))
    }

    @Test fun providerCipherCodecTreatsBlankAndEmptyObjectAsEmpty() {
        assertTrue(AiProviderCipherCodec.isEmpty(null))
        assertTrue(AiProviderCipherCodec.isEmpty(""))
        assertTrue(AiProviderCipherCodec.isEmpty("  {}  "))
        assertFalse(AiProviderCipherCodec.isEmpty("""{"openai":"cipher"}"""))
        assertFalse(AiProviderCipherCodec.isEmpty("not json"))
    }
}
