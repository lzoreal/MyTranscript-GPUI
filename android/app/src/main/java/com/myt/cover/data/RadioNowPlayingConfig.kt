package com.myt.cover.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 一次 now_playing 请求（含 prepare 阶段），纯数据；网络与缓存由仓库负责。 */
data class NowPlayingRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: String?,
)

/** prepare 阶段解析结果：模板变量与可选过期时间。 */
data class NowPlayingPrepared(
    val vars: Map<String, String>,
    val expiresAtMs: Long?,
)

/**
 * COOL Radio 目录里的 now_playing 是声明式配置：URL 模板、prepare、JSON/XML 字段路径、
 * 条件筛选、时间窗口与 artwork 变换。这里只做纯解析，网络请求在 RadioNowPlayingRepository。
 */
object RadioNowPlayingConfigRules {

    private val compactDateTime = Regex("^(\\d{4})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})?$")

    fun parseConfig(raw: String): JSONObject? =
        runCatching { JSONObject(raw.trim()) }.getOrNull()?.takeIf {
            it.optString("url").isNotBlank() || it.has("prepare")
        }

    fun pollIntervalMs(rawConfig: String): Long? {
        val cfg = parseConfig(rawConfig) ?: return null
        val sec = cfg.optLong("interval", 0L)
        if (sec <= 0) return null
        return (sec * 1000L).coerceIn(15_000L, 60_000L)
    }

    fun buildRequest(
        config: JSONObject,
        vars: Map<String, String>,
        nowMs: Long,
        zoneOverride: ZoneId? = null,
    ): NowPlayingRequest {
        val zone = zoneOverride ?: zoneId(config)
        val zdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        val date = zdt.toLocalDate().toString()
        val dateKst = Instant.ofEpochMilli(nowMs).atZone(ZoneId.of("Asia/Seoul"))
            .format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val replacements = LinkedHashMap<String, String>()
        for ((key, value) in vars) {
            val token = if (key.startsWith("{")) key else "{$key}"
            replacements[token] = value
        }
        replacements["{ts}"] = nowMs.toString()
        replacements["{date}"] = date
        replacements["{date_kst}"] = dateKst
        val method = config.optString("method", "GET").trim().uppercase().ifBlank { "GET" }
        val url = replaceTokens(config.optString("url").trim(), replacements, urlEncode = true)
        val headers = LinkedHashMap<String, String>()
        config.optJSONObject("headers")?.let { h ->
            val keys = h.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = h.opt(key)?.toString().orEmpty()
                if (key.isNotBlank() && value.isNotBlank()) headers[key] = value
            }
        }
        val body = if (method == "POST" || config.has("body")) {
            config.optString("body").takeIf { it.isNotBlank() }?.let { replaceTokens(it, replacements, urlEncode = false) }
        } else {
            null
        }
        return NowPlayingRequest(method = method, url = url, headers = headers, body = body)
    }

    /** prepare 阶段：从节目单/当前节目接口抽取 {phid}、{program_code}、base_ts 等模板变量。 */
    fun parsePrepared(prepare: JSONObject, raw: String, nowMs: Long): NowPlayingPrepared {
        val root = parseJsonLenient(raw) ?: return NowPlayingPrepared(emptyMap(), null)
        val listPath = prepare.optString("list", "").trim()
        val findKey = prepare.optString("find_key", "").trim()
        val base: Any? = if (listPath.isBlank()) root else resolvePath(root, listPath)
        var items: List<Any?> = asList(base)
        if (findKey.isNotBlank()) {
            val found = ArrayList<JSONObject>()
            collectByKey(root, findKey, found)
            items = found
        }
        val pick = prepare.optJSONObject("pick")
        val chosen: Any? = if (pick != null) items.firstOrNull { conditionMatches(pick, it) } else items.firstOrNull()
        if (chosen == null) return NowPlayingPrepared(emptyMap(), null)
        val vars = LinkedHashMap<String, String>()
        prepare.optJSONObject("extract")?.let { ex ->
            val keys = ex.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                val path = ex.optString(name).trim()
                val value = textAt(chosen, path)
                if (value.isNotBlank()) vars[name] = value
            }
        }
        val expireAt = prepare.optString("expire_at").trim().takeIf { it.isNotBlank() }
            ?.let { textAt(chosen, it) }
            ?.let { parseTimeMs(it, zoneId(prepare)) }
        return NowPlayingPrepared(vars, expireAt)
    }

    fun prepareTtlMs(prepare: JSONObject): Long {
        val ttl = prepare.optLong("ttl", 300L)
        return (ttl.coerceAtLeast(30L)) * 1000L
    }

    fun parseResponse(
        config: JSONObject,
        raw: String,
        stationId: String,
        nowMs: Long,
        source: String,
        vars: Map<String, String>,
        requestUrl: String,
    ): RadioNowPlaying? {
        val zone = zoneId(config)
        val format = config.optString("format").trim().lowercase()
        val root: Any? = if (format == "xml") parseXmlFlat(raw) else parseJsonLenient(raw)
        if (root == null) return null
        val listPath = config.optString("list", "").trim()
        val findKey = config.optString("find_key", "").trim()
        var items: List<Any?> = if (listPath.isBlank()) asList(root) else asList(resolvePath(root, listPath))
        if (findKey.isNotBlank()) {
            val found = ArrayList<JSONObject>()
            collectByKey(root, findKey, found)
            items = found
        }
        if (items.isEmpty()) return null

        val whenCond = config.optJSONObject("when")
        if (whenCond != null) {
            val path = whenCond.optString("path")
            val onRoot = path.isNotBlank() && resolvePath(root, path) != null
            if (onRoot) {
                if (!conditionMatches(whenCond, root)) return null
            } else {
                items = items.filter { conditionMatches(whenCond, it) }
                if (items.isEmpty()) return null
            }
        }
        val pick = config.optJSONObject("pick")
        if (pick != null) {
            val matched = items.firstOrNull { conditionMatches(pick, it) } ?: return null
            items = listOf(matched)
        }

        val expireAfterEndMs = if (config.has("expire_after_end")) {
            config.optLong("expire_after_end", 0L).coerceAtLeast(0L) * 1000L
        } else null
        val pickWindow = config.optBoolean("pick_window", false)
        val sortDescPath = config.optString("sort_desc").trim()
        val startOffsetPath = config.optString("start_offset").trim()
        val baseTimeVar = config.optString("base_time_var").trim()
        val baseMs = if (baseTimeVar.isNotBlank()) parseTimeMs(vars[baseTimeVar], zone) else null

        var ordered = items
        if (sortDescPath.isNotBlank()) {
            ordered = items.sortedByDescending { numericAt(it, sortDescPath) ?: Double.NEGATIVE_INFINITY }
        }
        val chosen: Any?
        if (startOffsetPath.isNotBlank() && baseMs != null) {
            chosen = ordered.firstOrNull { item ->
                val off = numericAt(item, startOffsetPath) ?: return@firstOrNull false
                val offMs = if (off >= 1_000_000_000.0) off.toLong() else (off * 1000.0).toLong()
                baseMs + offMs <= nowMs
            }
        } else if (pickWindow) {
            chosen = pickWindowItem(config, ordered, nowMs, zone)
        } else {
            chosen = ordered.firstOrNull()
        }
        if (chosen == null) return null

        val titlePath = config.optString("title", "title").trim()
        val artistPath = config.optString("artist", "artist").trim()
        val title = cleanText(textAt(chosen, titlePath)).take(160)
        if (title.isBlank()) return null
        val artist = cleanText(textAt(chosen, artistPath)).take(120)

        // 绝对时间 + expire_after_end：超过曲目结束后的宽限期视为旧数据，交给 ICY/节目单兜底。
        if (expireAfterEndMs != null) {
            val startedMs = startedAtMs(config, chosen, zone)
            val endsMs = endsAtMs(config, chosen, startedMs, zone)
            if (endsMs != null && nowMs > endsMs + expireAfterEndMs) return null
        }

        val cover = extractArtwork(config, chosen, requestUrl)
        return RadioNowPlaying(
            stationId = stationId,
            title = title,
            artist = artist,
            coverUrl = cover,
            source = source.ifBlank { "电台实时元数据" },
            raw = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" - "),
            fetchedAt = nowMs,
        )
    }

    private fun pickWindowItem(config: JSONObject, items: List<Any?>, nowMs: Long, zone: ZoneId): Any? {
        val withTime = items.mapNotNull { item ->
            val started = startedAtMs(config, item, zone) ?: return@mapNotNull null
            val ends = endsAtMs(config, item, started, zone) ?: Long.MAX_VALUE
            Triple(item, started, ends)
        }
        if (withTime.isEmpty()) return items.firstOrNull()
        val expireMs = config.optLong("expire_after_end", 0L).coerceAtLeast(0L) * 1000L
        val active = withTime.filter { it.second <= nowMs && nowMs <= it.third + expireMs }
        if (active.isNotEmpty()) return active.maxByOrNull { it.second }?.first
        // 节目单式列表在曲目间隙可能没有严格 active 项：取最近一个已开始且未超过宽限期的条目。
        return withTime.filter { it.second <= nowMs && nowMs <= it.third + expireMs.coerceAtLeast(60_000L) }
            .maxByOrNull { it.second }?.first
            ?: withTime.filter { it.second <= nowMs }.maxByOrNull { it.second }?.first
    }

    private fun startedAtMs(config: JSONObject, item: Any?, zone: ZoneId): Long? {
        val path = config.optString("started_at").trim().ifBlank { "timestamp" }
        return parseTimeMs(valueAt(item, path), zone)
    }

    private fun endsAtMs(config: JSONObject, item: Any?, startedMs: Long?, zone: ZoneId): Long? {
        val endsPath = config.optString("ends_at").trim()
        if (endsPath.isNotBlank()) {
            parseTimeMs(valueAt(item, endsPath), zone)?.let { return it }
        }
        val durationPath = config.optString("duration").trim()
        if (durationPath.isNotBlank()) {
            val dur = numericAt(item, durationPath)
            if (dur != null && dur > 0) {
                val durMs = if (dur >= 100_000.0) dur.toLong() else (dur * 1000.0).toLong()
                if (startedMs != null) return startedMs + durMs
                return null
            }
        }
        return null
    }

    private fun extractArtwork(config: JSONObject, item: Any?, requestUrl: String): String {
        if (!config.has("artwork") || config.isNull("artwork")) return ""
        val art = config.opt("artwork")
        var raw = when (art) {
            is String -> textAt(item, art.trim())
            is JSONObject -> extractArtworkObject(art, item)
            else -> ""
        }.trim()
        if (raw.isBlank()) return ""
        if (raw.startsWith("//")) raw = "https:$raw"
        if (raw.startsWith("/")) {
            runCatching {
                val uri = java.net.URI(requestUrl)
                raw = "${uri.scheme}://${uri.authority}$raw"
            }
        }
        raw = raw.replace(" ", "%20")
        return raw.takeIf { RadioNowPlayingRules.isHttpsUrl(it) }.orEmpty()
    }

    private fun extractArtworkObject(obj: JSONObject, item: Any?): String {
        val path = obj.optString("path").trim()
        var url = if (path.isBlank()) "" else textAt(item, path).trim()
        if (url.isBlank()) return ""
        obj.optJSONArray("ignore")?.let { arr ->
            for (i in 0 until arr.length()) {
                val token = arr.optString(i).trim()
                if (token.isNotBlank() && url.contains(token)) return ""
            }
        }
        obj.optJSONObject("regex_replace")?.let { rr ->
            val pattern = rr.optString("pattern")
            val replacement = rr.optString("replacement")
            if (pattern.isNotBlank()) url = applyRegexReplace(url, pattern, replacement)
        }
        obj.optJSONObject("replace")?.let { rep ->
            val keys = rep.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = rep.optString(k)
                if (k.isNotBlank()) url = url.replace(k, v)
            }
        }
        if (obj.has("iheart_size")) {
            val size = obj.optInt("iheart_size", 0)
            if (size > 0) {
                url = if (Regex("([?&](?:width|w)=)\\d+").containsMatchIn(url)) {
                    Regex("([?&](?:width|w)=)\\d+").replace(url, "$1$size")
                } else if (url.contains('?')) {
                    "$url&width=$size"
                } else {
                    "$url?width=$size"
                }
            }
        }
        if (obj.optBoolean("upgrade_https", false) && url.startsWith("http://")) {
            url = "https://" + url.removePrefix("http://")
        }
        return url
    }

    private fun applyRegexReplace(input: String, pattern: String, replacement: String): String {
        val regex = runCatching { Regex(pattern) }.getOrNull() ?: return input
        return regex.replace(input) { m ->
            expandReplacement(m, replacement)
        }
    }

    private fun expandReplacement(match: MatchResult, replacement: String): String {
        val groupCount = match.groupValues.size - 1
        val out = StringBuilder()
        var i = 0
        while (i < replacement.length) {
            val c = replacement[i]
            if (c == '$' && i + 1 < replacement.length && replacement[i + 1].isDigit()) {
                var j = i + 1
                while (j < replacement.length && replacement[j].isDigit()) j++
                var digits = replacement.substring(i + 1, j)
                var consumed = digits.length
                var num = digits.toIntOrNull() ?: 0
                // Java/JS 语义：正则替换里 $1 后紧跟数字时，优先回退到已存在的捕获组。
                while (consumed > 1 && num > groupCount) {
                    consumed--
                    digits = digits.substring(0, consumed)
                    num = digits.toIntOrNull() ?: 0
                }
                if (num in 1..groupCount) {
                    out.append(match.groupValues[num])
                    out.append(replacement.substring(i + 1 + consumed, j))
                } else {
                    out.append(replacement.substring(i, j))
                }
                i = j
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private fun conditionMatches(cond: JSONObject, target: Any?): Boolean {
        val path = cond.optString("path").trim()
        val actual = if (path.isBlank()) null else valueAt(target, path)
        if (cond.has("equals")) return valuesEqual(actual, cond.opt("equals"))
        if (cond.has("not_equals")) return !valuesEqual(actual, cond.opt("not_equals"))
        return true
    }

    private fun valuesEqual(actual: Any?, expected: Any?): Boolean {
        val a = if (actual == null || actual == JSONObject.NULL) null else actual
        val e = if (expected == null || expected == JSONObject.NULL) null else expected
        if (a == null || e == null) return a == e
        if (a is Number && e is Number) return a.toDouble() == e.toDouble()
        if (a is Boolean || e is Boolean) return a.toString() == e.toString()
        return a.toString() == e.toString()
    }

    private fun numericAt(item: Any?, path: String): Double? {
        val v = valueAt(item, path) ?: return null
        return when (v) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> null
        }
    }

    private fun textAt(item: Any?, path: String): String {
        if (path.isBlank()) return ""
        val v = valueAt(item, path) ?: return ""
        return when (v) {
            is String -> v
            is Number, is Boolean -> v.toString()
            else -> ""
        }
    }

    private fun valueAt(item: Any?, path: String): Any? {
        if (path.isBlank()) return null
        if (item is Map<*, *>) return item[path.trim().substringAfterLast('.').lowercase(Locale.ROOT)]
        return resolvePath(item, path)
    }

    private fun asList(value: Any?): List<Any?> = when (value) {
        null -> emptyList()
        is JSONArray -> (0 until value.length()).map { value.opt(it) }
        is JSONObject -> listOf(value)
        is List<*> -> value
        is Map<*, *> -> listOf(value)
        else -> listOf(value)
    }

    private fun resolvePath(root: Any?, path: String): Any? {
        if (path.isBlank()) return root
        var cur: Any? = root
        for (rawPart in path.split(".")) {
            val part = rawPart.trim()
            if (part.isEmpty() || cur == null) return null
            cur = when (cur) {
                is JSONObject -> if (cur.has(part) && !cur.isNull(part)) cur.opt(part) else null
                is JSONArray -> {
                    val index = part.toIntOrNull() ?: return null
                    if (index in 0 until cur.length()) cur.opt(index) else null
                }
                is Map<*, *> -> cur[part.lowercase(Locale.ROOT)]
                else -> null
            }
        }
        return cur
    }

    private fun collectByKey(node: Any?, key: String, out: MutableList<JSONObject>) {
        when (node) {
            is JSONObject -> {
                if (node.has(key) && !node.isNull(key)) out.add(node)
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k == key) continue
                    collectByKey(node.opt(k), key, out)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) collectByKey(node.opt(i), key, out)
        }
    }

    private fun parseXmlFlat(raw: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (m in Regex("(?is)<([A-Za-z_][\\w:.-]*)(?:\\s[^>]*)?>([^<]*)</\\1>").findAll(raw)) {
            val key = m.groupValues[1].lowercase(Locale.ROOT)
            val value = cleanText(RadioScheduleRules.decodeEntities(m.groupValues[2]))
            if (key.isNotBlank() && value.isNotBlank()) out[key] = value
        }
        return out
    }

    private fun parseJsonLenient(raw: String): Any? {
        var s = raw.trim().removePrefix("\uFEFF")
        if (s.isEmpty()) return null
        val start = s.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return null
        val end = maxOf(s.lastIndexOf('}'), s.lastIndexOf(']'))
        if (end <= start) return null
        s = s.substring(start, end + 1)
        return runCatching { JSONTokener(s).nextValue() }.getOrNull()
    }

    private fun parseTimeMs(raw: Any?, zone: ZoneId): Long? {
        if (raw == null || raw == JSONObject.NULL) return null
        return when (raw) {
            is Number -> epochNumberToMs(raw.toLong())
            is String -> parseStringTimeMs(raw, zone)
            else -> null
        }
    }

    private fun epochNumberToMs(value: Long): Long? {
        if (value <= 0) return null
        return when {
            value >= 100_000_000_000L -> value
            value >= 100_000_000L -> value * 1000L
            else -> null
        }
    }

    private fun parseStringTimeMs(raw: String, zone: ZoneId): Long? {
        val s = raw.trim().removeSurrounding("\"")
        if (s.isEmpty()) return null
        if (s.all { it.isDigit() }) return s.toLongOrNull()?.let { epochNumberToMs(it) }
        if (s.contains('T')) {
            runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
            runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()?.let { return it }
            runCatching {
                LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
            }.getOrNull()?.let { return it }
        }
        val dateTime = Regex("^(\\d{4}[-/]\\d{1,2}[-/]\\d{1,2})[ T](\\d{1,2}):(\\d{2})(?::(\\d{2}))?$").matchEntire(s)
        if (dateTime != null) {
            return runCatching {
                val d = LocalDate.parse(dateTime.groupValues[1].replace('/', '-'))
                val ldt = d.atTime(
                    dateTime.groupValues[2].toInt(),
                    dateTime.groupValues[3].toInt(),
                    dateTime.groupValues[4].ifBlank { "0" }.toInt(),
                )
                ldt.atZone(zone).toInstant().toEpochMilli()
            }.getOrNull()
        }
        compactDateTime.matchEntire(s)?.let { m ->
            return runCatching {
                LocalDateTime.of(
                    m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(),
                    m.groupValues[4].toInt(), m.groupValues[5].toInt(), m.groupValues[6].ifBlank { "0" }.toInt(),
                ).atZone(zone).toInstant().toEpochMilli()
            }.getOrNull()
        }
        return null
    }

    private fun cleanText(raw: String): String =
        RadioNowPlayingRules.cleanText(raw.replace(Regex("(?s)<[^>]+>"), " "))

    private fun zoneId(config: JSONObject): ZoneId {
        val raw = config.optString("time_zone").trim().ifBlank { "UTC" }
        return runCatching { ZoneId.of(raw) }.getOrElse { ZoneOffset.UTC }
    }

    private fun replaceTokens(template: String, replacements: Map<String, String>, urlEncode: Boolean): String {
        var out = template
        for ((key, value) in replacements) {
            val replacement = if (urlEncode) URLEncoder.encode(value, "UTF-8").replace("+", "%20") else value
            out = out.replace(key, replacement)
        }
        return out
    }
}