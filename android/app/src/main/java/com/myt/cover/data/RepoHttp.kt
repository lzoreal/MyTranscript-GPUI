package com.myt.cover.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 插件仓库 / 主题仓库共用的只读 HTTPS 取数：按镜像顺序尝试，统一超时、重定向、UA 与响应体上限。
 * 镜像全部失败时抛出最后一个异常；调用方按仓库类型给出自己的兜底错误文案。
 */
internal object RepoHttp {
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 12_000
    private const val USER_AGENT = "MyTranscript-Android"
    private const val ACCEPT = "*/*"

    suspend fun fetchFromMirrors(
        mirrors: List<String>,
        path: String,
        maxBytes: Long,
        fallbackError: String,
    ): ByteArray = withContext(Dispatchers.IO) {
        var last: Throwable? = null
        for (base in mirrors) {
            val url = base.trimEnd('/') + "/" + path.trimStart('/')
            try {
                return@withContext get(url, maxBytes)
            } catch (t: Throwable) {
                last = t
            }
        }
        throw last ?: IOException(fallbackError)
    }

    private fun get(rawUrl: String, maxBytes: Long): ByteArray {
        val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", ACCEPT)
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return BoundedHttp.readBytes(conn, maxBytes)
        } finally {
            runCatching { conn.disconnect() }
        }
    }
}
