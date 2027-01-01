package com.myt.cover.feature.ai

import android.content.Context
import com.myt.cover.data.AiClient
import com.myt.cover.data.AiSecretStore

/** AI 平台出口：Keystore 加密按服务商存密钥；网络走 AiClient（自带重试、体积上限与网络路由）。 */
class AndroidAiGateway(context: Context) : AiGateway {
    private val secretStore = AiSecretStore(context.applicationContext)
    private val client = AiClient()

    override fun loadKey(provider: String): String? = secretStore.load(provider)

    override fun saveKey(provider: String, key: String): Boolean = secretStore.save(provider, key)

    override fun clearKey(provider: String) = secretStore.clear(provider)

    override fun clearAllKeys() = secretStore.clearAll()

    override suspend fun generate(
        provider: String,
        baseUrl: String,
        apiKey: String?,
        model: String,
        prompt: String,
        systemInstruction: String?,
        jsonMode: Boolean,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): String = client.generate(
        providerId = provider,
        baseUrl = baseUrl,
        apiKey = apiKey,
        model = model,
        prompt = prompt,
        systemInstruction = systemInstruction,
        jsonMode = jsonMode,
        connectTimeoutMs = connectTimeoutMs,
        readTimeoutMs = readTimeoutMs,
    )
}
