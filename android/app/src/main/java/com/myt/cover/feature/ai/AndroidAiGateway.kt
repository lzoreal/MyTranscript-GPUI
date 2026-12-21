package com.myt.cover.feature.ai

import android.content.Context
import com.myt.cover.data.AiSecretStore
import com.myt.cover.data.GeminiClient

/** AI 平台出口：Keystore 加密存密钥；网络走 GeminiClient（自带重试、体积上限与网络路由）。 */
class AndroidAiGateway(context: Context) : AiGateway {
    private val secretStore = AiSecretStore(context.applicationContext)

    override fun loadKey(): String? = secretStore.load()

    override fun saveKey(key: String): Boolean = secretStore.save(key)

    override fun clearKey() = secretStore.clear()

    override suspend fun generate(
        apiKey: String?,
        model: String,
        prompt: String,
        systemInstruction: String?,
        jsonMode: Boolean,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): String = GeminiClient { apiKey }.generate(
        model = model,
        prompt = prompt,
        systemInstruction = systemInstruction,
        jsonMode = jsonMode,
        connectTimeoutMs = connectTimeoutMs,
        readTimeoutMs = readTimeoutMs,
    )
}