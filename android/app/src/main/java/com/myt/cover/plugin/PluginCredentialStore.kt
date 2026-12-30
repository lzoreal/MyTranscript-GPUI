package com.myt.cover.plugin

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 插件凭据的 Android Keystore 保护器（AES-256-GCM，IV 前置，AAD 绑定插件+键名）。
 * 由 :plugin_host 进程内的 Rust 凭据模块通过 JNI 调用；主程序不直接接触密文明文。
 */
object PluginCredentialStore {
    private const val PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "myt_plugin_credentials_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12

    @JvmStatic
    fun encrypt(context: Context, alias: String, plainHex: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(alias.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(hexDecode(plainHex))
        return hexEncode(cipher.iv + ciphertext)
    }

    @JvmStatic
    fun decrypt(context: Context, alias: String, cipherHex: String): String {
        val raw = hexDecode(cipherHex)
        require(raw.size > IV_BYTES) { "凭据密文过短" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(128, raw.copyOfRange(0, IV_BYTES)),
        )
        cipher.updateAAD(alias.toByteArray(Charsets.UTF_8))
        return hexEncode(cipher.doFinal(raw.copyOfRange(IV_BYTES, raw.size)))
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun hexEncode(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            out.append("%02x".format(b.toInt() and 0xff))
        }
        return out.toString()
    }

    private fun hexDecode(text: String): ByteArray {
        require(text.length % 2 == 0) { "十六进制长度无效" }
        return ByteArray(text.length / 2) { i ->
            text.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}