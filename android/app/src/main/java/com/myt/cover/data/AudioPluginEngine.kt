package com.myt.cover.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 历史声明式音源插件的网络出口：请求统一 HTTPS、超时与响应体上限（BoundedHttp）。
 * 应用不再内置任何音源清单；音源全部来自插件管理。
 */
object AudioPluginEngine {
    fun search(plugin: InstalledPlugin, query: String): List<AudioWork> {
        val spec = plugin.audioSource ?: throw IllegalArgumentException("插件未声明音源")
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val url = AudioPluginRules.searchUrl(spec, q)
        val root = getJson(url)
        return AudioPluginRules.parseWorks(plugin.id, spec, root)
    }

    fun detail(plugin: InstalledPlugin, work: AudioWork): List<AudioTrack> {
        val spec = plugin.audioSource ?: throw IllegalArgumentException("插件未声明音源")
        val url = AudioPluginRules.detailUrl(spec, work) ?: throw IllegalArgumentException("该音源没有声明详情接口")
        val root = getJson(url)
        return AudioPluginRules.parseTracks(plugin.id, spec, work, root)
    }

    private fun getJson(url: String): Any {
        require(url.startsWith("https://") && url.length <= 2048) { "音源接口必须使用 HTTPS" }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 9_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MyTranscript/1.0 (audio-plugin)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            if (!conn.url.toString().startsWith("https://")) throw IOException("音源接口重定向到非 HTTPS 地址")
            val raw = BoundedHttp.readText(conn, AudioPluginRules.MAX_RESPONSE_BYTES.toLong())
            return AudioPluginRules.parseJson(raw)
        } finally {
            conn.disconnect()
        }
    }
}