package com.myt.cover.data

import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.net.URLEncoder

/** 网络路由模式：直连 / 跟随系统代理 / 自建镜像。 */
enum class NetMode(val key: String, val label: String) {
    DIRECT("direct", "直连"),
    SYSTEM("system", "走系统代理"),
    MIRROR("mirror", "自建镜像");

    companion object {
        fun fromKey(key: String?): NetMode =
            entries.firstOrNull { it.key == key } ?: DIRECT
    }
}

/**
 * 网络请求类型；只有公开内容类（`mirrorable = true`）允许改写为自建镜像，API/密钥/凭据请求永不进镜像。
 * `allowCleartext = false` 的凭据类请求在路由层强制 https，不受 Android 全局明文放行（公共 HTTP 电台流）影响。
 */
enum class NetKind(val mirrorable: Boolean, val allowCleartext: Boolean) {
    RSS(true, true),
    COVER(true, true),
    TRANSCRIPT(true, true),
    CATALOG(true, true),
    AUDIO(true, true),
    API(false, true),

    /** 携带 API Key / 账号密码的请求（Gemini、WebDAV）：只允许 https 且永不走镜像。 */
    CREDENTIAL(false, false),
}

/** 代理与镜像的纯规则：可在 JVM 单测直接覆盖。 */
object NetRouteRules {
    /**
     * 规范化镜像网关地址；仅接受 http/https 且带主机名，去掉首尾空白与末尾 `/`（占位符场景除外）。
     * 支持三种写法：
     * 1. `https://mirror.example.com/{url}`：`{url}` 替换为 URL 编码后的原始地址；
     * 2. `https://mirror.example.com/?url=`：末尾以 `=` 结尾时直接拼接 URL 编码后的原始地址；
     * 3. `https://mirror.example.com`：作为路径前缀，拼成 `base/原始地址`。
     */
    fun normalizeMirrorBase(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val probe = text.replace("{url}", "https://example.com/feed.xml")
        val parsed = runCatching { URL(probe) }.getOrNull() ?: return null
        if (parsed.protocol != "http" && parsed.protocol != "https") return null
        if (parsed.host.isNullOrBlank()) return null
        return if (text.endsWith("/") && !text.endsWith("?url=")) text.trimEnd('/') else text
    }

    fun mirrorUrl(base: String, original: String): String {
        val clean = base.trim()
        if (clean.isEmpty()) return original
        val encoded = URLEncoder.encode(original, "UTF-8")
        return when {
            clean.contains("{url}") -> clean.replace("{url}", encoded)
            clean.endsWith("?url=") || clean.endsWith("=") -> clean + encoded
            else -> clean.trimEnd('/') + "/" + original
        }
    }

    fun describe(modeKey: String, mirrorBase: String): String {
        val mode = NetMode.fromKey(modeKey)
        if (mode == NetMode.MIRROR && normalizeMirrorBase(mirrorBase) == null) return "自建镜像（未配置）"
        return mode.label
    }
}

/**
 * 全应用统一网络路由出口：RSS、Apple 榜单、电台目录、封面、在线文字稿与 Gemini 请求都经这里打开连接。
 * - 直连：显式 `Proxy.NO_PROXY`，忽略系统 Wi-Fi/移动网络代理；
 * - 走系统代理：`openConnection()` 使用 Android 系统代理（如 Clash 的 HTTP 代理）；
 * - 自建镜像：仅对公开内容类请求按 NetRouteRules 改写到镜像网关；API（Gemini/WebDAV/模型下载等）绝不改写。
 */
object NetRoute {
    @Volatile
    var mode: NetMode = NetMode.DIRECT
        private set

    @Volatile
    var mirrorBase: String = ""
        private set

    fun apply(modeKey: String, mirrorBaseRaw: String = mirrorBase) {
        val normalized = NetRouteRules.normalizeMirrorBase(mirrorBaseRaw)
        mirrorBase = normalized ?: mirrorBaseRaw.trim()
        mode = if (NetMode.fromKey(modeKey) == NetMode.MIRROR && normalized == null) {
            NetMode.DIRECT
        } else {
            NetMode.fromKey(modeKey)
        }
    }

    fun effectiveUrl(original: String, kind: NetKind = NetKind.API): String {
        if (mode != NetMode.MIRROR || !kind.mirrorable) return original
        val base = NetRouteRules.normalizeMirrorBase(mirrorBase) ?: return original
        return NetRouteRules.mirrorUrl(base, original)
    }

    fun open(originalUrl: String, kind: NetKind = NetKind.API): HttpURLConnection {
        val target = effectiveUrl(originalUrl, kind)
        val url = URL(target)
        if (!kind.allowCleartext && !url.protocol.equals("https", ignoreCase = true)) {
            throw java.io.IOException("凭据类请求只允许 HTTPS")
        }
        return when (mode) {
            NetMode.DIRECT, NetMode.MIRROR -> url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
            NetMode.SYSTEM -> url.openConnection(systemProxy()) as HttpURLConnection
        }
    }

    private fun systemProxy(): Proxy {
        val selector = runCatching { java.net.ProxySelector.getDefault() }.getOrNull() ?: return Proxy.NO_PROXY
        val proxies = runCatching {
            selector.select(java.net.URI.create("https://itunes.apple.com/"))
        }.getOrNull().orEmpty()
        val candidate = proxies.firstOrNull()
        if (candidate != null && candidate.type() != Proxy.Type.DIRECT && candidate.address() is InetSocketAddress) {
            return candidate
        }
        // Android 默认 ProxySelector 会读取系统代理；若没有系统代理则返回直连。
        return Proxy.NO_PROXY
    }
}