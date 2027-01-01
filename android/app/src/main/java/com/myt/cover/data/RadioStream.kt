package com.myt.cover.data

import java.net.URI

/**
 * 电台流请求与线路规则：COOL Radio 的 relay/stream 地址需要网页同源的 Referer + 浏览器 UA，
 * 其它电台保持播放器默认请求头，避免把 cooltv 的 Referer 泄漏给第三方源。
 */
object RadioStreamRules {
    const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun hostOf(url: String): String = runCatching { URI(url.trim()).host.orEmpty() }.getOrDefault("")

    fun needsBrowserHeaders(host: String): Boolean {
        val h = host.trim().lowercase()
        return h == "cooltv.top" || h.endsWith(".cooltv.top")
    }

    /** 返回该流地址应附加的 HTTP 头；非 COOL 域名返回空 Map（使用默认 UA）。 */
    fun requestHeaders(url: String): Map<String, String> {
        val host = hostOf(url)
        if (!needsBrowserHeaders(host)) return emptyMap()
        return linkedMapOf(
            "Referer" to "https://cooltv.top/",
            "Origin" to "https://cooltv.top",
            "User-Agent" to BROWSER_UA,
            "Accept" to "*/*",
        )
    }

    /** 当前线路失败后下一条备用的序号；已是最后一条返回 null。 */
    fun nextRouteIndex(current: Int, total: Int): Int? {
        val next = current + 1
        return next.takeIf { it in 0 until total }
    }

    /** 线路列表：主线路去重后保留原顺序，过滤空白与非法地址。 */
    fun candidateUrls(primary: String, altUrls: List<String>): List<String> {
        val out = ArrayList<String>(altUrls.size + 1)
        val p = primary.trim()
        if (p.isNotBlank()) out.add(p)
        for (raw in altUrls) {
            val u = raw.trim()
            if (u.isNotBlank() && u !in out) out.add(u)
        }
        return out
    }
}