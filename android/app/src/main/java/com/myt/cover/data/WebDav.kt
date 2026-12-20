package com.myt.cover.data

import java.net.URL
import java.util.Base64

/** WebDAV 跨设备同步的纯规则：地址校验、同步文件定位。 */
object WebDavRules {
    const val SYNC_FILE_NAME = "mytranscript-sync.json"
    const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024

    /** 规范化 WebDAV 目录地址：仅接受 https 且带主机名，禁止 URL 内嵌账号/密码；去掉查询与片段，保证以 `/` 结尾。 */
    fun normalizeBase(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val parsed = runCatching { URL(text) }.getOrNull() ?: return null
        if (parsed.protocol != "https") return null
        if (parsed.host.isNullOrBlank()) return null
        if (!parsed.userInfo.isNullOrEmpty()) return null
        if (parsed.query != null || parsed.ref != null) return null
        return text.trimEnd('/') + "/"
    }

    /** 界面展示用用户名脱敏：只保留首字符，其余隐藏。 */
    fun maskUser(user: String): String {
        val text = user.trim()
        if (text.isEmpty()) return "（无）"
        return if (text.length <= 2) "**" else "${text.first()}***"
    }
    fun syncFileUrl(base: String): String {
        val normalized = normalizeBase(base) ?: error("WebDAV 地址无效")
        return normalized + SYNC_FILE_NAME
    }

    fun hostLabel(base: String): String {
        val normalized = normalizeBase(base) ?: return ""
        val parsed = runCatching { URL(normalized) }.getOrNull() ?: return ""
        return parsed.host + (if (parsed.port > 0) ":${parsed.port}" else "")
    }
}

class WebDavException(message: String) : Exception(message)

/**
 * 最小 WebDAV 客户端：只用 PUT / GET 一个同步文件（mytranscript-sync.json），
 * 经统一 NetRoute（直连 / 系统代理 / 自建镜像）发请求；Basic 认证头只在内存中临时拼接，不写日志。
 */
class WebDavClient(
    baseUrl: String,
    private val username: String,
    private val password: String,
) {
    private val fileUrl = WebDavRules.syncFileUrl(baseUrl)

    fun get(): String? {
        val conn = try {
            NetRoute.open(fileUrl, NetKind.API)
        } catch (e: Exception) {
            throw WebDavException("WebDAV 地址无法打开：${e.message ?: e.javaClass.simpleName}")
        }
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = true
            applyAuth(conn)
            val code = conn.responseCode
            if (code == 404) return null
            if (code == 401 || code == 403) throw WebDavException("WebDAV 认证失败（HTTP $code，请检查用户名与应用密码）")
            if (code !in 200..299) {
                val detail = readError(conn)
                throw WebDavException("WebDAV 下载失败（HTTP $code）${if (detail.isBlank()) "" else "：$detail"}")
            }
            val bytes = readBounded(conn.inputStream) ?: throw WebDavException("远端同步文件超过 2 MB，已拒绝读取")
            return bytes.toString(Charsets.UTF_8)
        } catch (e: WebDavException) {
            throw e
        } catch (e: Exception) {
            throw WebDavException("WebDAV 网络请求失败（请检查网络，或在 设置 → 订阅与 RSS → 代理与镜像 切换网络路由）：${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    fun put(json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        val conn = try {
            NetRoute.open(fileUrl, NetKind.API)
        } catch (e: Exception) {
            throw WebDavException("WebDAV 地址无法打开：${e.message ?: e.javaClass.simpleName}")
        }
        try {
            conn.requestMethod = "PUT"
            conn.doOutput = true
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            applyAuth(conn)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            if (code == 401 || code == 403) throw WebDavException("WebDAV 认证失败（HTTP $code，请检查用户名与应用密码）")
            if (code !in 200..299) {
                val detail = readError(conn)
                throw WebDavException("WebDAV 上传失败（HTTP $code）${if (detail.isBlank()) "" else "：$detail"}")
            }
        } catch (e: WebDavException) {
            throw e
        } catch (e: Exception) {
            throw WebDavException("WebDAV 网络请求失败（请检查网络，或在 设置 → 订阅与 RSS → 代理与镜像 切换网络路由）：${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    private fun applyAuth(conn: java.net.HttpURLConnection) {
        if (username.isEmpty() && password.isEmpty()) return
        val raw = "$username:$password".toByteArray(Charsets.UTF_8)
        conn.setRequestProperty("Authorization", "Basic " + Base64.getEncoder().encodeToString(raw))
    }

    private fun readError(conn: java.net.HttpURLConnection): String = runCatching {
        val err = conn.errorStream ?: return@runCatching ""
        val bytes = readBounded(err) ?: return@runCatching ""
        bytes.toString(Charsets.UTF_8).trim().take(200)
    }.getOrDefault("")

    private fun readBounded(input: java.io.InputStream): ByteArray? {
        return input.use { ins ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                if (out.size() + n > WebDavRules.MAX_RESPONSE_BYTES) return null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 30_000
    }
}
