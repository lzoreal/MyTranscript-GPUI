package com.myt.cover.plugin

import android.content.Context
import com.myt.cover.data.AudioFieldMap
import com.myt.cover.data.AudioPluginRules
import com.myt.cover.data.AudioQuerySpec
import com.myt.cover.data.AudioSourceSpec
import com.myt.cover.data.AudioTrack
import com.myt.cover.data.AudioWork
import com.myt.cover.data.InstalledPlugin
import org.json.JSONArray
import org.json.JSONObject

/**
 * 插件平台 JS 音源到 Android 音源页模型的适配层。
 *
 * 已启用且授予 audio.music / audio.audiobook 的插件由 [cached] 映射为合成的
 * [InstalledPlugin]（audioSource.search.url 固定为标记地址）；搜索 / 详情 / 取直链
 * 通过 [PluginHostClient] 请求 :plugin_host 进程内的共享 QuickJS 插件平台。
 */
object PluginPlatformAudio {
    const val MARKER_URL = "https://plugin.invalid/search"
    private const val DETAIL_MARKER_URL = "https://plugin.invalid/detail"

    @Volatile
    private var cachedPlugins: List<InstalledPlugin> = emptyList()

    fun cached(): List<InstalledPlugin> = cachedPlugins

    fun isPlatform(plugin: InstalledPlugin): Boolean =
        plugin.audioSource?.search?.url == MARKER_URL

    /** 在 IO 线程调用：从插件宿主拉取已启用音源并更新缓存。 */
    fun refresh(context: Context) {
        val client = PluginHostClient.shared(context)
        val list = callValue(client, "list") ?: return
        if (list !is JSONArray) return
        val out = ArrayList<InstalledPlugin>()
        for (i in 0 until list.length()) {
            val obj = list.optJSONObject(i) ?: continue
            val plugin = parsePlugin(obj) ?: continue
            if (out.size < 20) out.add(plugin)
        }
        cachedPlugins = out
    }

    private fun parsePlugin(obj: JSONObject): InstalledPlugin? {
        if (!obj.optBoolean("enabled")) return null
        val provides = obj.optJSONArray("provides")
        if (provides != null && provides.length() > 0) return null
        val id = obj.optString("id").trim()
        if (id.isEmpty()) return null
        val granted = obj.optJSONArray("grantedPermissions").strings()
        val media = when {
            granted.contains("audio.music") -> AudioPluginRules.MEDIA_MUSIC
            granted.contains("audio.audiobook") -> AudioPluginRules.MEDIA_AUDIOBOOK
            else -> return null
        }
        val capabilities = buildList {
            add(if (media == AudioPluginRules.MEDIA_MUSIC) AudioPluginRules.CAP_MUSIC else AudioPluginRules.CAP_AUDIOBOOK)
            if (granted.contains("network.http")) add("network.fetch")
        }
        val query = { url: String ->
            AudioQuerySpec(
                url = url,
                items = "",
                filter = null,
                map = AudioFieldMap(id = "", title = ""),
            )
        }
        return InstalledPlugin(
            id = id,
            name = obj.optString("name", id),
            version = obj.optString("version"),
            author = obj.optString("author"),
            description = obj.optString("description"),
            capabilities = capabilities,
            audioSource = AudioSourceSpec(
                media = media,
                search = query(MARKER_URL),
                detail = query(DETAIL_MARKER_URL),
            ),
            enabled = true,
        )
    }

    /**
     * 直接选择 `.js` 导入洛雪自定义源：安装后立即按清单权限启用，供音乐首页取播放直链。
     * 返回启用后的插件摘要（含 name / id）。
     */
    fun installLxScriptAndEnable(context: Context, path: String): JSONObject {
        val client = PluginHostClient.shared(context)
        val res = client.call("installLxScript", JSONObject().put("path", path), 30_000)
        if (!res.optBoolean("ok")) error(res.optString("error", "导入失败"))
        val summary = res.optJSONObject("value") ?: error("插件返回为空")
        val id = summary.optString("id").trim().ifEmpty { error("插件缺少 id") }
        val permissions = summary.optJSONArray("permissions") ?: JSONArray()
        val enable = client.call(
            "enable",
            JSONObject().put("id", id).put("permissions", permissions),
        )
        if (!enable.optBoolean("ok")) error(enable.optString("error", "启用失败"))
        return summary
    }

    fun search(pluginId: String, query: String): List<AudioWork> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val result = invoke(pluginId, "sources.search", JSONObject().put("query", q).put("options", JSONObject().put("page", 1)))
        return parseWorks(pluginId, result).take(AudioPluginRules.MAX_WORKS)
    }

    fun detail(pluginId: String, work: AudioWork): List<AudioTrack> {
        val params = JSONObject()
            .put("workId", work.id)
            .put("page", JSONObject().put("offset", 0).put("limit", 100))
        val result = runCatching { invoke(pluginId, "sources.getTracks", params) }.getOrElse { error ->
            invoke(pluginId, "sources.getDetail", JSONObject().put("workId", work.id).put("id", work.id))
        }
        return parseTracks(pluginId, work, result).take(AudioPluginRules.MAX_TRACKS)
    }

    /** 解析可播放 HTTPS 直链；失败抛出带可读文案的异常。 */
    fun resolveStream(context: Context, pluginId: String, work: AudioWork, track: AudioTrack): String {
        if (track.stream.startsWith("https://")) return track.stream
        val payload = JSONObject()
            .put("id", track.id)
            .put("title", track.title)
            .put("artist", track.artist)
            .put("album", track.album)
            .put("coverUrl", track.cover)
            .put("workId", work.id)
            .put("work", JSONObject().put("id", work.id).put("title", work.title).put("artist", work.artist).put("coverUrl", work.cover))
        val args = JSONObject()
            .put("id", pluginId)
            .put("method", "sources.getStream")
            .put("params", JSONObject().put("track", payload).put("quality", "standard"))
        val value = callValue(PluginHostClient.shared(context), "invoke", args) as? JSONObject
            ?: error("音源没有返回可播放地址")
        val url = value.optString("url", value.optString("streamUrl")).trim()
        if (url.isEmpty()) error("音源没有返回可播放地址")
        if (!url.startsWith("https://")) error("音源返回的播放地址必须使用 HTTPS")
        return url
    }

    private fun invoke(pluginId: String, method: String, params: JSONObject): JSONObject {
        val context = PluginPlatformAudio.context ?: error("插件平台尚未初始化")
        val args = JSONObject()
            .put("id", pluginId)
            .put("method", method)
            .put("params", params)
        val value = callValue(PluginHostClient.shared(context), "invoke", args) as? JSONObject
            ?: error("插件返回为空")
        return value
    }

    @Volatile
    private var context: Context? = null

    fun attach(context: Context) {
        this.context = context.applicationContext
    }

    private fun callValue(client: PluginHostClient, method: String, args: JSONObject = JSONObject()): Any? {
        val res = client.call(method, args)
        if (!res.optBoolean("ok")) {
            error(res.optString("error", "插件调用失败"))
        }
        return res.opt("value")
    }

    private fun parseWorks(pluginId: String, result: JSONObject): List<AudioWork> {
        val items = result.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<AudioWork>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val id = item.str("id")
            if (id.isEmpty()) continue
            out.add(
                AudioWork(
                    pluginId = pluginId,
                    id = id,
                    title = item.str("title", "name").ifEmpty { id },
                    artist = item.str("artist", "creator", "author"),
                    album = item.str("album", "collection"),
                    cover = item.str("coverUrl", "cover", "cover_url", "thumbnail"),
                    stream = item.str("stream", "streamUrl", "url"),
                    durationSeconds = item.durationSeconds(),
                ),
            )
        }
        return out
    }

    private fun parseTracks(pluginId: String, work: AudioWork, result: JSONObject): List<AudioTrack> {
        val items = result.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<AudioTrack>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val id = item.str("id")
            if (id.isEmpty()) continue
            out.add(
                AudioTrack(
                    pluginId = pluginId,
                    workId = work.id,
                    id = id,
                    title = item.str("title", "name").ifEmpty { work.title },
                    artist = item.str("artist", "creator", "author").ifEmpty { work.artist },
                    album = item.str("album").ifEmpty { work.album },
                    cover = item.str("coverUrl", "cover", "cover_url").ifEmpty { work.cover },
                    stream = item.str("stream", "streamUrl", "url"),
                    durationSeconds = item.durationSeconds(),
                ),
            )
        }
        return out
    }

    private fun JSONArray?.strings(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { runCatching { getString(it) }.getOrNull() }
    }

    private fun JSONObject.str(vararg keys: String): String {
        for (key in keys) {
            val value = optString(key)
            if (value.isNotBlank() && value != "null") return value.trim()
        }
        return ""
    }

    private fun JSONObject.durationSeconds(): Int? {
        if (has("duration")) {
            val raw = opt("duration")
            if (raw is Number) return raw.toDouble().takeIf { it > 0 }?.let { Math.round(it).toInt() }
            raw?.toString()?.toDoubleOrNull()?.takeIf { it > 0 }?.let { return Math.round(it).toInt() }
        }
        if (has("durationSeconds")) {
            val raw = opt("durationSeconds")
            if (raw is Number) return raw.toDouble().takeIf { it > 0 }?.let { Math.round(it).toInt() }
        }
        return null
    }
}