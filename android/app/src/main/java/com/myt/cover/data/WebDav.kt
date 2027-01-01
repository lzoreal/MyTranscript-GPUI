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

    /** 两个 URL 是否同源（scheme + host + 有效端口）；用于限制 WebDAV 重定向不跨主机外发凭据。 */
    fun sameOrigin(a: String, b: String): Boolean {
        val ua = runCatching { URL(a) }.getOrNull() ?: return false
        val ub = runCatching { URL(b) }.getOrNull() ?: return false
        if (!ua.protocol.equals(ub.protocol, ignoreCase = true)) return false
        if (!ua.host.equals(ub.host, ignoreCase = true)) return false
        val pa = if (ua.port > 0) ua.port else ua.defaultPort
        val pb = if (ub.port > 0) ub.port else ub.defaultPort
        return pa == pb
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
        val conn = openWithSafeRedirects("GET", null)
        try {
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
        val conn = openWithSafeRedirects("PUT", bytes)
        try {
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

    /**
     * 手动跟随重定向（关闭 HttpURLConnection 自动跟随）：最多 3 次，只允许同源（scheme + host + 有效端口），
     * 跨源直接拒绝，Authorization 绝不转发到其他主机；上传不接受会改变方法的 301/302/303。
     */
    private fun openWithSafeRedirects(method: String, body: ByteArray?): java.net.HttpURLConnection {
        var current = try {
            URL(fileUrl)
        } catch (_: Exception) {
            throw WebDavException("WebDAV 地址无效：仅支持 https 且不能内嵌账号密码")
        }
        for (hop in 0..MAX_REDIRECTS) {
            val conn = try {
                NetRoute.open(current.toString(), NetKind.CREDENTIAL)
            } catch (e: Exception) {
                throw WebDavException("WebDAV 地址无法打开：${e.message ?: e.javaClass.simpleName}")
            }
            var handedOff = false
            try {
                conn.requestMethod = method
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.instanceFollowRedirects = false
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.setFixedLengthStreamingMode(body.size)
                }
                applyAuth(conn)
                if (body != null) conn.outputStream.use { it.write(body) }
                val code = conn.responseCode
                if (code in REDIRECT_CODES) {
                    if (method != "GET" && code in METHOD_CHANGING_REDIRECTS) {
                        throw WebDavException("WebDAV 上传重定向被拒绝（HTTP $code 会改变请求方法）")
                    }
                    val location = conn.getHeaderField("Location")
                    if (location.isNullOrBlank()) throw WebDavException("WebDAV 重定向缺少 Location")
                    val next = try {
                        URL(current, location)
                    } catch (_: Exception) {
                        null
                    } ?: throw WebDavException("WebDAV 重定向地址无效")
                    if (!WebDavRules.sameOrigin(current.toString(), next.toString())) {
                        throw WebDavException("WebDAV 重定向被拒绝：不允许跨主机转发凭据")
                    }
                    if (hop >= MAX_REDIRECTS) throw WebDavException("WebDAV 重定向次数过多")
                    current = next
                    continue
                }
                handedOff = true
                return conn
            } catch (e: WebDavException) {
                throw e
            } catch (e: Exception) {
                throw WebDavException("WebDAV 网络请求失败（请检查网络，或在 设置 → 订阅与 RSS → 代理与镜像 切换网络路由）：${e.message ?: e.javaClass.simpleName}")
            } finally {
                if (!handedOff) conn.disconnect()
            }
        }
        throw WebDavException("WebDAV 重定向次数过多")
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
        private const val MAX_REDIRECTS = 3
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val METHOD_CHANGING_REDIRECTS = setOf(301, 302, 303)
    }
}