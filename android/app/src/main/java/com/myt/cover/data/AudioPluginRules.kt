package com.myt.cover.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder

/**
 * 声明式音源插件协议：清单解析 / 校验、HTTPS 模板渲染、JSON 字段路径映射。
 *
 * 对齐 Windows `crates/mt-core/src/audio_plugins.rs` 与 `assets/audio-plugins/` 共享清单：
 * 只声明接口与字段，不执行第三方 JS；参考 MusicFree / LX Music 自定义音源的
 * 「搜索 → 作品 → 音轨」能力模型，由宿主统一抓取与解析。
 */
data class AudioSourceSpec(
    val media: String,
    val search: AudioQuerySpec,
    val detail: AudioQuerySpec? = null,
)

data class AudioQuerySpec(
    val url: String,
    val items: String,
    val filter: AudioFilterSpec? = null,
    val map: AudioFieldMap,
)

data class AudioFilterSpec(
    val path: String,
    val equals: String? = null,
    val endsWith: String? = null,
    val contains: String? = null,
)

data class AudioFieldMap(
    val id: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val cover: String? = null,
    val stream: String? = null,
    val durationSeconds: String? = null,
)

data class AudioWork(
    val pluginId: String,
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val cover: String = "",
    val stream: String = "",
    val durationSeconds: Int? = null,
)

data class AudioTrack(
    val pluginId: String,
    val workId: String,
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val cover: String = "",
    val stream: String,
    val durationSeconds: Int? = null,
)

object AudioPluginRules {
    const val MEDIA_MUSIC = "music"
    const val MEDIA_AUDIOBOOK = "audiobook"
    const val CAP_MUSIC = "audio.music"
    const val CAP_AUDIOBOOK = "audio.audiobook"

    const val MAX_WORKS = 60
    const val MAX_TRACKS = 300
    const val MAX_TEXT = 4000
    const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024

    private val PATH_RE = Regex("^[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)*$")
    private val TEMPLATE_RE = Regex("\\{([A-Za-z0-9_]+)\\}")

    fun parseSpec(obj: JSONObject?): AudioSourceSpec? {
        if (obj == null) return null
        val media = obj.optString("media").trim()
        val searchObj = obj.optJSONObject("search") ?: throw IllegalArgumentException("audioSource.search 不能为空")
        val detailObj = obj.optJSONObject("detail")
        return AudioSourceSpec(
            media = media,
            search = parseQuery(searchObj),
            detail = detailObj?.let { parseQuery(it) },
        )
    }

    private fun parseQuery(obj: JSONObject): AudioQuerySpec {
        val url = obj.optString("url").trim()
        val items = obj.optString("items").trim()
        val mapObj = obj.optJSONObject("map") ?: throw IllegalArgumentException("audioSource.map 不能为空")
        val filterObj = obj.optJSONObject("filter")
        val filter = filterObj?.let {
            AudioFilterSpec(
                path = it.optString("path").trim(),
                equals = it.optStringOrNull("equals"),
                endsWith = it.optStringOrNull("endsWith"),
                contains = it.optStringOrNull("contains"),
            )
        }
        return AudioQuerySpec(
            url = url,
            items = items,
            filter = filter,
            map = AudioFieldMap(
                id = mapObj.optString("id").trim(),
                title = mapObj.optString("title").trim(),
                artist = mapObj.optStringOrNull("artist"),
                album = mapObj.optStringOrNull("album"),
                cover = mapObj.optStringOrNull("cover"),
                stream = mapObj.optStringOrNull("stream"),
                durationSeconds = mapObj.optStringOrNull("durationSeconds"),
            ),
        )
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).trim().takeIf { it.isNotEmpty() }
    }

    fun encodeSpec(spec: AudioSourceSpec): JSONObject = JSONObject()
        .put("media", spec.media)
        .put("search", encodeQuery(spec.search))
        .apply { spec.detail?.let { put("detail", encodeQuery(it)) } }

    private fun encodeQuery(q: AudioQuerySpec): JSONObject {
        val map = JSONObject().put("id", q.map.id).put("title", q.map.title)
        q.map.artist?.let { map.put("artist", it) }
        q.map.album?.let { map.put("album", it) }
        q.map.cover?.let { map.put("cover", it) }
        q.map.stream?.let { map.put("stream", it) }
        q.map.durationSeconds?.let { map.put("durationSeconds", it) }
        val out = JSONObject().put("url", q.url).put("items", q.items).put("map", map)
        q.filter?.let { f ->
            val fo = JSONObject().put("path", f.path)
            f.equals?.let { fo.put("equals", it) }
            f.endsWith?.let { fo.put("endsWith", it) }
            f.contains?.let { fo.put("contains", it) }
            out.put("filter", fo)
        }
        return out
    }

    /** 校验 `audioSource` 与插件能力一致；返回 null 表示通过。 */
    fun validateSpec(spec: AudioSourceSpec, capabilities: List<String>): String? {
        if (spec.media != MEDIA_MUSIC && spec.media != MEDIA_AUDIOBOOK) {
            return "audioSource.media 只能是 music 或 audiobook"
        }
        val need = if (spec.media == MEDIA_MUSIC) CAP_MUSIC else CAP_AUDIOBOOK
        if (need !in capabilities) return "音源插件需声明 $need 能力"
        validateQuery(spec.search, false)?.let { return it }
        spec.detail?.let { validateQuery(it, true)?.let { err -> return err } }
        return null
    }

    private fun validateQuery(q: AudioQuerySpec, detail: Boolean): String? {
        val urlLabel = if (detail) "audioSource.detail.url" else "audioSource.search.url"
        validateHttpsTemplate(q.url, urlLabel)?.let { return it }
        if (!validPath(q.items)) return "audioSource.items 需为点分隔的字段名或数组下标"
        if (q.items.length > 120) return "audioSource.items 路径过长"
        q.filter?.let { f ->
            if (!validPath(f.path)) return "audioSource.filter.path 不是合法的字段路径"
            if (f.path.length > 120) return "audioSource.filter.path 路径过长"
            if (f.equals == null && f.endsWith == null && f.contains == null) {
                return "audioSource.filter 至少需要 equals / endsWith / contains 之一"
            }
            listOfNotNull(f.equals, f.endsWith, f.contains).forEach {
                if (it.length > 120) return "audioSource.filter 条件过长"
            }
        }
        val map = q.map
        if (!validPath(map.id)) return "audioSource.map.id 不是合法的字段路径"
        if (!validPath(map.title)) return "audioSource.map.title 不是合法的字段路径"
        listOf(
            "artist" to map.artist,
            "album" to map.album,
            "cover" to map.cover,
            "stream" to map.stream,
            "durationSeconds" to map.durationSeconds,
        ).forEach { (name, value) ->
            if (value != null) {
                if (value.length > 200) return "audioSource.map.$name 过长"
                val template = name == "stream" && value.contains('{')
                if (!template && !validPath(value)) return "audioSource.map.$name 不是合法的字段路径"
            }
        }
        return null
    }

    private fun validateHttpsTemplate(url: String, what: String): String? {
        if (url.isEmpty()) return "$what 不能为空"
        if (url.length > 600) return "$what 过长"
        if (!url.startsWith("https://")) return "$what 必须使用 https://"
        if (url.any { it.isWhitespace() || it.isISOControl() }) return "$what 不能包含空白或控制字符"
        val host = url.removePrefix("https://").substringBefore('/').substringBefore('?').substringBefore('#')
        if (host.isBlank()) return "$what 缺少主机名"
        return null
    }

    private fun validPath(path: String): Boolean = PATH_RE.matches(path)

    fun parseJson(raw: String): Any {
        val cleaned = raw.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) throw IllegalArgumentException("音源响应为空")
        return JSONTokener(cleaned).nextValue() ?: throw IllegalArgumentException("音源响应不是有效的 JSON")
    }

    fun resolvePath(root: Any?, path: String): Any? {
        var cur: Any? = root
        for (seg in path.split('.')) {
            if (seg.isEmpty()) return null
            cur = when (val node = cur) {
                is JSONObject -> if (node.has(seg) && !node.isNull(seg)) node.opt(seg) else return null
                is JSONArray -> {
                    val idx = seg.toIntOrNull() ?: return null
                    if (idx in 0 until node.length()) node.opt(idx) else return null
                }
                else -> return null
            }
            if (cur == null || cur == JSONObject.NULL) return null
        }
        return cur
    }

    private fun scalarString(v: Any?): String = when (v) {
        is String -> v.trim()
        is Number, is Boolean -> v.toString()
        else -> ""
    }.take(MAX_TEXT)

    fun fieldString(item: Any?, path: String?): String {
        if (path == null) return ""
        return scalarString(resolvePath(item, path))
    }

    fun encodeComponent(s: String): String =
        URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("*", "%2A")

    fun renderTemplate(tpl: String, vars: Map<String, String>, encode: Boolean): String =
        TEMPLATE_RE.replace(tpl) { m ->
            val key = m.groupValues[1]
            val value = vars[key] ?: return@replace m.value
            if (encode) encodeComponent(value) else value
        }

    fun searchUrl(spec: AudioSourceSpec, query: String): String =
        spec.search.url.replace("{query}", encodeComponent(query.trim()))

    fun detailUrl(spec: AudioSourceSpec, work: AudioWork): String? {
        val d = spec.detail ?: return null
        val vars = workVars(work)
        return renderTemplate(d.url, vars, encode = true)
    }

    private fun workVars(work: AudioWork): Map<String, String> = mapOf(
        "workId" to work.id,
        "id" to work.id,
        "workTitle" to work.title,
        "workArtist" to work.artist,
        "workCover" to work.cover,
    )

    private fun itemVars(item: Any?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val obj = item as? JSONObject ?: return out
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.opt(k)
            if (v is String || v is Number || v is Boolean) out[k] = scalarString(v)
        }
        return out
    }

    private fun mapField(item: Any?, spec: String, vars: Map<String, String>, template: Boolean): String {
        if (template && spec.contains('{')) {
            val all = LinkedHashMap<String, String>()
            all.putAll(vars)
            all.putAll(itemVars(item))
            return renderTemplate(spec, all, encode = true)
        }
        val raw = fieldString(item, spec)
        if (template && raw.contains('{')) {
            val all = LinkedHashMap<String, String>()
            all.putAll(vars)
            all.putAll(itemVars(item))
            return renderTemplate(raw, all, encode = true)
        }
        return raw
    }

    private fun httpsOrEmpty(v: String): String {
        val s = v.trim()
        return if (s.startsWith("https://") && s.none { it.isWhitespace() || it.isISOControl() }) s else ""
    }

    private fun parseDuration(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (s.contains(':')) {
            var total = 0.0
            val parts = s.split(':')
            if (parts.size < 2) return null
            for (seg in parts) {
                val n = seg.trim().toDoubleOrNull() ?: return null
                if (!n.isFinite() || n < 0.0) return null
                total = total * 60.0 + n
            }
            if (total < 86_400.0 * 30.0) return Math.round(total).toInt()
            return null
        }
        val n = s.toDoubleOrNull() ?: return null
        if (!n.isFinite() || n < 0.0 || n >= 86_400.0 * 30.0) return null
        return Math.round(n).toInt()
    }

    private fun filterPass(filter: AudioFilterSpec?, item: Any?): Boolean {
        if (filter == null) return true
        val value = fieldString(item, filter.path)
        filter.equals?.let { if (value != it) return false }
        filter.endsWith?.let { if (!value.endsWith(it)) return false }
        filter.contains?.let { if (!value.contains(it)) return false }
        return true
    }

    private fun arrayAt(root: Any?, path: String): JSONArray {
        val node = resolvePath(root, path)
            ?: throw IllegalArgumentException("响应里没有找到条目路径")
        return node as? JSONArray ?: throw IllegalArgumentException("响应里的条目路径不是数组")
    }

    fun parseWorks(pluginId: String, spec: AudioSourceSpec, root: Any?): List<AudioWork> {
        val arr = arrayAt(root, spec.search.items)
        val out = ArrayList<AudioWork>()
        val seen = HashSet<String>()
        val map = spec.search.map
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_WORKS) break
            val item = arr.opt(i) as? JSONObject ?: continue
            if (!filterPass(spec.search.filter, item)) continue
            val id = fieldString(item, map.id)
            val title = fieldString(item, map.title)
            if (id.isEmpty() || title.isEmpty() || !seen.add(id)) continue
            val stream = httpsOrEmpty(mapField(item, map.stream.orEmpty(), emptyMap(), template = true))
            val cover = httpsOrEmpty(fieldString(item, map.cover))
            out.add(
                AudioWork(
                    pluginId = pluginId,
                    id = id,
                    title = title,
                    artist = fieldString(item, map.artist),
                    album = fieldString(item, map.album),
                    cover = cover,
                    stream = stream,
                    durationSeconds = map.durationSeconds?.let { parseDuration(fieldString(item, it)) },
                )
            )
        }
        return out
    }

    fun parseTracks(pluginId: String, spec: AudioSourceSpec, work: AudioWork, root: Any?): List<AudioTrack> {
        val detail = spec.detail ?: throw IllegalArgumentException("该音源没有声明详情接口")
        val arr = arrayAt(root, detail.items)
        val out = ArrayList<AudioTrack>()
        val seen = HashSet<String>()
        val vars = workVars(work)
        val map = detail.map
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_TRACKS) break
            val item = arr.opt(i) as? JSONObject ?: continue
            if (!filterPass(detail.filter, item)) continue
            val id = fieldString(item, map.id)
            if (id.isEmpty() || !seen.add(id)) continue
            val title = fieldString(item, map.title).ifEmpty { id }
            val stream = httpsOrEmpty(mapField(item, map.stream.orEmpty(), vars, template = true))
            if (stream.isEmpty()) continue
            val cover = httpsOrEmpty(fieldString(item, map.cover))
            val artist = fieldString(item, map.artist).ifEmpty { work.artist }
            val album = fieldString(item, map.album).ifEmpty { work.title }
            out.add(
                AudioTrack(
                    pluginId = pluginId,
                    workId = work.id,
                    id = id,
                    title = title,
                    artist = artist,
                    album = album,
                    cover = cover.ifEmpty { work.cover },
                    stream = stream,
                    durationSeconds = map.durationSeconds?.let { parseDuration(fieldString(item, it)) },
                )
            )
        }
        return out
    }
}