package com.myt.cover.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AI API Key 的静态加密：AES-256-GCM 密钥保存在 Android Keystore（不可导出），
 * 偏好里只写 IV + 密文的 Base64；任何界面都不回显完整密钥。
 * 按服务商分别保存：Gemini 沿用旧版单槽 aiKeyCipher（升级不丢已存的 Key），
 * 其他服务商存进 aiProviderKeysCipher JSON 表。
 */
class AiSecretStore(context: Context) {
    private val prefs = PrefsStore(context.applicationContext)

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(raw: String): String? {
        if (raw.isBlank()) return null
        return runCatching {
            val bytes = Base64.decode(raw, Base64.NO_WRAP)
            if (bytes.size <= IV_BYTES) return null
            val iv = bytes.copyOfRange(0, IV_BYTES)
            val body = bytes.copyOfRange(IV_BYTES, bytes.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        }.getOrNull()
    }

    /** 写入指定服务商的加密密钥；失败返回 false（绝不以明文回退落盘）。 */
    fun save(providerId: String, plain: String): Boolean {
        val provider = AiProviders.normalizeId(providerId)
        if (plain.isBlank()) return false
        val cipher = encrypt(plain) ?: return false
        if (provider == AiProviders.DEFAULT_ID) {
            prefs.aiKeyCipher = cipher
        } else {
            prefs.aiProviderKeysCipher = AiProviderCipherCodec.put(prefs.aiProviderKeysCipher, provider, cipher)
        }
        return true
    }

    fun load(providerId: String): String? {
        val provider = AiProviders.normalizeId(providerId)
        return if (provider == AiProviders.DEFAULT_ID) {
            decrypt(prefs.aiKeyCipher)
        } else {
            decrypt(AiProviderCipherCodec.get(prefs.aiProviderKeysCipher, provider))
        }
    }

    /** 清空指定服务商的密文；所有槽都空时再删 Keystore 别名，避免留下密钥材料。 */
    fun clear(providerId: String) {
        val provider = AiProviders.normalizeId(providerId)
        if (provider == AiProviders.DEFAULT_ID) {
            prefs.aiKeyCipher = ""
        } else {
            prefs.aiProviderKeysCipher = AiProviderCipherCodec.put(prefs.aiProviderKeysCipher, provider, "")
        }
        val noKeysLeft = prefs.aiKeyCipher.isBlank() && AiProviderCipherCodec.isEmpty(prefs.aiProviderKeysCipher)
        if (noKeysLeft) deleteKeystoreAlias()
    }

    /** 清空全部服务商密文并删除 Keystore 别名（清除本机数据时调用）。 */
    fun clearAll() {
        prefs.aiKeyCipher = ""
        prefs.aiProviderKeysCipher = ""
        deleteKeystoreAlias()
    }

    private fun deleteKeystoreAlias() {
        runCatching {
            val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS)
        }
    }

    // 旧版无参方法保留，等价于 Gemini 单槽。
    fun save(plain: String): Boolean = save(AiProviders.DEFAULT_ID, plain)
    fun load(): String? = load(AiProviders.DEFAULT_ID)
    fun clear() = clear(AiProviders.DEFAULT_ID)

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "myt_cover_gemini_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
    }
}

/** 服务商密文表编解码（JSON 字符串 map；坏数据回落空表）。 */
object AiProviderCipherCodec {
    fun isEmpty(json: String?): Boolean {
        val raw = json?.trim().orEmpty()
        if (raw.isEmpty()) return true
        val root = runCatching { org.json.JSONObject(raw) }.getOrNull() ?: return false
        return root.length() == 0
    }

    fun get(json: String?, key: String): String {
        if (json.isNullOrBlank()) return ""
        val root = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return ""
        return root.optString(key, "")
    }

    fun put(json: String?, key: String, value: String): String {
        val root = runCatching { org.json.JSONObject(json.orEmpty()) }.getOrNull() ?: org.json.JSONObject()
        if (value.isBlank()) root.remove(key) else root.put(key, value)
        return if (root.length() == 0) "{}" else root.toString()
    }
}
