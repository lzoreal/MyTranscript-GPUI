package com.myt.cover.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** 通用 EPG 请求：由电台元数据中的 epg_config 生成，不依赖具体电台类型。 */
data class RadioEpgRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: String?,
)

/**
 * COOL Radio 目录里的 epg_api 是声明式配置：URL/表单模板、响应 JSON 路径、字段路径、时间格式与嵌套列表。
 * 这里只负责把配置翻译成请求与统一的 RadioSchedule，不伪造节目；无法识别时抛 IOException。
 */
object RadioEpgRules {

    private val compactDateTime = Regex("^(\\d{4})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})?$")
    private val dateOnly = Regex("(?<!\\d)(\\d{4})[-/]?(\\d{2})[-/]?(\\d{2})(?!\\d)")
    private val clockWithColon = Regex("(?i)(?<!\\d)(\\d{1,2}):(\\d{2})(?::\\d{2})?(?:\\s*([ap])\\.?m\\.?)?(?!\\d)")
    private val clockWithMeridiem = Regex("(?i)(?<!\\d)(\\d{1,2})(?::(\\d{2}))?\\s*([ap])m\\b")
    private val koreanWeekday = mapOf(
        1 to "월", 2 to "화", 3 to "수", 4 to "목", 5 to "금", 6 to "토", 7 to "일",
    )

    fun parseConfig(raw: String): JSONObject? =
        runCatching { JSONObject(raw.trim()) }.getOrNull()?.takeIf { it.optString("url").isNotBlank() }

    fun zoneId(config: JSONObject): ZoneId {
        val raw = config.optString("time_zone").trim().ifBlank { "Asia/Shanghai" }
        return runCatching { ZoneId.of(raw) }.getOrElse { ZoneOffset.UTC }
    }

    fun zoneIdFor(station: RadioStation): ZoneId? {
        if (station.epgConfig.isBlank()) return null
        val config = parseConfig(station.epgConfig) ?: return null
        return zoneId(config)
    }

    fun buildRequest(config: JSONObject, nowMs: Long): RadioEpgRequest {
        val zone = zoneId(config)
        val zdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        val date = zdt.toLocalDate().toString()
        val nextDate = zdt.toLocalDate().plusDays(1).toString()
        val ymd = zdt.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val year = zdt.year.toString()
        val month = "%02d".format(zdt.monthValue)
        val day = "%02d".format(zdt.dayOfMonth)
        val weekdayNum = zdt.dayOfWeek.value.toString()
        val weekday2 = zdt.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH).uppercase(Locale.ENGLISH)
        val dayStart = zdt.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = zdt.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val replacements = mapOf(
            "{date}" to date,
            "{next_date}" to nextDate,
            "{date_ymd}" to ymd,
            "{year}" to year,
            "{month}" to month,
            "{day}" to day,
            "{weekday_num}" to weekdayNum,
            "{weekday2}" to weekday2,
            "{day_start_ms}" to dayStart.toString(),
            "{day_end_ms}" to dayEnd.toString(),
            "{ts}" to nowMs.toString(),
        )
        val method = config.optString("method", "GET").trim().uppercase().ifBlank { "GET" }
        val rawUrl = config.optString("url").trim()
        val url = replaceTokens(rawUrl, replacements, urlEncode = true)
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
        return RadioEpgRequest(method = method, url = url, headers = headers, body = body)
    }

    fun parse(
        config: JSONObject,
        raw: String,
        nowMs: Long,
        stationId: String,
        stationLabel: String,
    ): RadioSchedule {
        val zone = zoneId(config)
        val targetDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val weekdayNum = targetDate.dayOfWeek.value
        val format = config.optString("format").trim().lowercase()
        val rawItems: List<RawItem> = if (format == "xml") {
            parseXmlItems(config, raw)
        } else {
            parseJsonItems(config, raw, weekdayNum)
        }
        val datePath = config.optString("date_path").trim()
        val weekdayKey = config.optString("weekday_key").trim()
        val filterKey = config.optString("filter_key").trim()
        val filterValue = config.optString("filter_value").trim()
        val titlePath = config.optString("title").trim()
        val subtitlePath = config.optString("subtitle").trim()
        val startPath = config.optString("start").trim()
        val stopPath = config.optString("stop").trim()
        val slotPath = config.optString("time_slot").trim()
        val durationPath = config.optString("duration").trim()
        val durationUnit = config.optLong("duration_unit", 0L)

        val drafts = ArrayList<Draft>()
        for (item in rawItems) {
            if (filterKey.isNotBlank() && filterValue.isNotBlank()) {
                val actual = item.text(filterKey)
                if (actual.isNotBlank() && actual != filterValue) continue
            }
            if (weekdayKey.isNotBlank()) {
                val days = item.text(weekdayKey)
                val todayChar = koreanWeekday[weekdayNum]
                if (days.isNotBlank() && todayChar != null && !days.contains(todayChar)) continue
            }
            if (datePath.isNotBlank()) {
                val rawDate = item.text(datePath).ifBlank { item.parentDate.orEmpty() }
                val normalized = normalizeDate(rawDate)
                if (normalized != null && normalized != targetDate.toString()) continue
            } else if (item.parentDate != null) {
                val normalized = normalizeDate(item.parentDate)
                if (normalized != null && normalized != targetDate.toString()) continue
            }
            val title = cleanText(item.text(titlePath).ifBlank { item.text("title") }).take(100)
            if (title.isBlank()) continue
            val presenter = cleanText(item.text(subtitlePath)).take(80)

            var startMin: Int? = null
            var endMin: Int? = null
            var missingEnd = false
            val startParsed = if (startPath.isNotBlank()) parseTimeValue(item.value(startPath), zone, targetDate) else null
            val stopParsed = if (stopPath.isNotBlank()) parseTimeValue(item.value(stopPath), zone, targetDate) else null
            val durationMin = if (durationPath.isNotBlank()) {
                val rawDuration = item.text(durationPath).toDoubleOrNull()
                if (rawDuration != null && rawDuration > 0) {
                    val seconds = if (durationUnit > 0) rawDuration * durationUnit else rawDuration
                    (seconds / 60.0 + 1e-9).toInt().coerceAtLeast(1)
                } else null
            } else null

            if (startParsed != null) {
                if (startParsed.absMs != null || stopParsed?.absMs != null) {
                    val sAbs = minutesFromAbs(startParsed.absMs ?: stopParsed?.absMs ?: 0L, zone, targetDate)
                    val eAbs = stopParsed?.absMs?.let { minutesFromAbs(it, zone, targetDate) }
                        ?: if (durationMin != null && startParsed.absMs != null) sAbs?.plus(durationMin) else null
                    if (sAbs != null && eAbs != null) {
                        if (eAbs > 0 && sAbs < 1440) {
                            val clampedStart = sAbs.coerceAtLeast(0)
                            val clampedEnd = eAbs.coerceAtMost(1440)
                            if (clampedEnd > clampedStart) {
                                startMin = clampedStart
                                endMin = clampedEnd
                            }
                        }
                    } else if (sAbs != null && sAbs in 0 until 1440) {
                        startMin = sAbs
                        missingEnd = true
                    }
                } else {
                    val s = startParsed.min
                    val e = stopParsed?.min ?: if (durationMin != null && s != null) s + durationMin else null
                    if (s != null) {
                        if (e != null) {
                            startMin = s
                            endMin = if (e <= s) e + 1440 else e
                        } else {
                            startMin = s
                            missingEnd = true
                        }
                    }
                }
            } else if (slotPath.isNotBlank()) {
                val slot = item.text(slotPath)
                val range = parseSlotRange(slot)
                if (range != null) {
                    startMin = range.first
                    endMin = if (range.second <= range.first) range.second + 1440 else range.second
                }
            }
            if (startMin == null) continue
            if (missingEnd) {
                drafts.add(Draft(startMin, -1, title, presenter))
            } else if (endMin != null) {
                drafts.add(Draft(startMin, endMin, title, presenter))
            }
        }
        if (drafts.isEmpty()) throw IOException("节目单数据里没有可识别的节目")
        val sorted = drafts.sortedWith(compareBy({ it.startMin }, { it.title }))
        val filled = ArrayList<Draft>(sorted.size)
        for (i in sorted.indices) {
            val cur = sorted[i]
            if (cur.endMin > cur.startMin) {
                filled.add(cur)
            } else {
                val nextStart = sorted.drop(i + 1).firstOrNull { it.startMin > cur.startMin }?.startMin
                val end = nextStart ?: (cur.startMin + 60).coerceAtMost(1440)
                if (end > cur.startMin) filled.add(cur.copy(endMin = end))
            }
        }
        val programs = filled
            .filter { it.title.isNotBlank() && it.endMin > it.startMin }
            .distinctBy { it.startMin to it.title }
            .sortedBy { it.startMin }
            .map { RadioProgram(it.startMin, it.endMin, it.title, it.presenter) }
        if (programs.isEmpty()) throw IOException("节目单数据里没有可识别的节目")
        return RadioSchedule(
            providerId = "epg:${stationId}",
            providerLabel = stationLabel.ifBlank { "节目单" },
            zoneId = zone.id,
            day = targetDate.toString(),
            programs = programs,
            fetchedAt = nowMs,
        )
    }

    private data class Draft(val startMin: Int, val endMin: Int, val title: String, val presenter: String)

    private class RawItem(
        val obj: JSONObject?,
        val xml: Map<String, String>?,
        val parentDate: String? = null,
    ) {
        fun value(path: String): Any? {
            if (path.isBlank()) return null
            obj?.let { return getPath(it, path) }
            xml?.let { return lookupXml(it, path) }
            return null
        }

        fun text(path: String): String {
            val v = value(path) ?: return ""
            return when (v) {
                is String -> v
                is Number, is Boolean -> v.toString()
                else -> ""
            }
        }
    }

    private fun parseJsonItems(config: JSONObject, raw: String, weekdayNum: Int): List<RawItem> {
        val root = parseJsonLenient(raw) ?: return emptyList()
        val listPath = config.optString("list", "").trim().replace("{weekday_num}", weekdayNum.toString())
        val nestedName = config.optString("nested_list").trim()
        val findKey = config.optString("find_key").trim()
        val parentDatePath = config.optString("parent_date").trim()
        val filterKey = config.optString("filter_key").trim()
        val filterValue = config.optString("filter_value").trim()
        val out = ArrayList<RawItem>()

        if (findKey.isNotBlank() && listPath.isBlank() && nestedName.isBlank()) {
            val found = ArrayList<JSONObject>()
            collectByKey(root, findKey, found, filterKey, filterValue)
            for (o in found) {
                if (filterKey.isNotBlank() && filterValue.isNotBlank()) {
                    val actual = optTextPath(o, filterKey)
                    if (actual.isNotBlank() && actual != filterValue) continue
                }
                out.add(RawItem(o, null))
            }
            return out
        }

        val base: Any? = if (listPath.isBlank()) root else getPath(root, listPath)
        val parents = asObjectList(base)
        if (nestedName.isNotBlank()) {
            for (parent in parents) {
                if (filterKey.isNotBlank() && filterValue.isNotBlank()) {
                    val actual = optTextPath(parent, filterKey)
                    if (actual.isNotBlank() && actual != filterValue) continue
                }
                val parentDate = parentDatePath.takeIf { it.isNotBlank() }?.let { optTextPath(parent, it) }
                val nested = getPath(parent, nestedName)
                for (child in asObjectList(nested)) {
                    out.add(RawItem(child, null, parentDate?.takeIf { it.isNotBlank() }))
                }
            }
        } else {
            for (o in parents) out.add(RawItem(o, null))
        }
        return out
    }

    private fun parseJsonLenient(raw: String): Any? {
        var s = raw.trim().removePrefix("\uFEFF")
        if (s.isEmpty()) return null
        val start = s.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return null
        val lastObj = s.lastIndexOf('}')
        val lastArr = s.lastIndexOf(']')
        val end = maxOf(lastObj, lastArr)
        if (end <= start) return null
        s = s.substring(start, end + 1)
        return runCatching { JSONTokener(s).nextValue() }.getOrNull()
    }

    private fun asObjectList(value: Any?): List<JSONObject> = when (value) {
        null -> emptyList()
        is JSONObject -> listOf(value)
        is JSONArray -> (0 until value.length()).mapNotNull { i -> value.opt(i) as? JSONObject }
        else -> emptyList()
    }

    private fun collectByKey(
        node: Any?,
        key: String,
        out: MutableList<JSONObject>,
        filterKey: String = "",
        filterValue: String = "",
    ) {
        when (node) {
            is JSONObject -> {
                if (filterKey.isNotBlank() && filterValue.isNotBlank() && node.has(filterKey) && !node.isNull(filterKey)) {
                    val actual = optTextPath(node, filterKey)
                    if (actual.isNotBlank() && actual != filterValue) return
                }
                if (node.has(key) && !node.isNull(key)) out.add(node)
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k == key) continue
                    collectByKey(node.opt(k), key, out, filterKey, filterValue)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) collectByKey(node.opt(i), key, out, filterKey, filterValue)
            }
        }
    }

    private fun getPath(root: Any?, path: String): Any? {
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
                else -> null
            }
        }
        return cur
    }

    private fun optTextPath(obj: JSONObject, path: String): String {
        val v = getPath(obj, path) ?: return ""
        return when (v) {
            is String -> v
            is Number, is Boolean -> v.toString()
            else -> ""
        }
    }

    private fun parseXmlItems(config: JSONObject, raw: String): List<RawItem> {
        val itemTag = config.optString("item_tag").trim().ifBlank { "item" }
        val blocks = Regex(
            "(?is)<" + Regex.escape(itemTag) + "(?:\\s[^>]*)?>(.*?)</" + Regex.escape(itemTag) + ">"
        ).findAll(raw)
        val out = ArrayList<RawItem>()
        for (block in blocks) {
            val body = block.groupValues[1]
            val map = HashMap<String, String>()
            val tags = Regex("(?is)<([A-Za-z_][\\w:.-]*)(?:\\s[^>]*)?>(.*?)</\\1>").findAll(body)
            for (t in tags) {
                val name = t.groupValues[1].lowercase(Locale.ROOT)
                val value = cleanText(t.groupValues[2])
                if (name.isNotBlank() && value.isNotBlank()) map[name] = value
            }
            if (map.isNotEmpty()) out.add(RawItem(null, map))
        }
        return out
    }

    private fun lookupXml(map: Map<String, String>, path: String): String? {
        val key = path.trim().substringAfterLast('.').lowercase(Locale.ROOT)
        return map[key]
    }

    private sealed class ParsedTime {
        data class Absolute(val ms: Long) : ParsedTime()
        data class Minutes(val min: Int) : ParsedTime()
    }

    private val ParsedTime.absMs: Long? get() = (this as? ParsedTime.Absolute)?.ms
    private val ParsedTime.min: Int? get() = (this as? ParsedTime.Minutes)?.min

    private fun parseTimeValue(raw: Any?, zone: ZoneId, targetDate: LocalDate): ParsedTime? {
        return when (raw) {
            null -> null
            is Number -> parseNumericTime(raw.toLong())
            is String -> parseStringTime(raw, zone, targetDate)
            else -> null
        }
    }

    private fun parseNumericTime(value: Long): ParsedTime? {
        if (value <= 0) return null
        return when {
            value >= 100_000_000_000L -> ParsedTime.Absolute(value)
            value >= 100_000_000L -> ParsedTime.Absolute(value * 1000L)
            value in 0..2400 -> {
                val h = (value / 100).toInt()
                val m = (value % 100).toInt()
                if (h in 0..24 && m in 0..59) ParsedTime.Minutes(h * 60 + m) else null
            }
            else -> null
        }
    }

    private fun parseStringTime(input: String, zone: ZoneId, targetDate: LocalDate): ParsedTime? {
        val s = input.trim().removeSurrounding("\"")
        if (s.isEmpty()) return null
        // 纯数字：HHmm / epoch 秒或毫秒。
        if (s.all { it.isDigit() }) {
            if (s.length <= 4) {
                val value = s.toIntOrNull() ?: return null
                val n = parseNumericTime(value.toLong()) as? ParsedTime.Minutes
                if (n != null) return n
                // "0000" 被 parseNumericTime 的 value<=0 过滤，单独处理。
                if (s.length == 4) {
                    val h = s.substring(0, 2).toIntOrNull() ?: return null
                    val m = s.substring(2, 4).toIntOrNull() ?: return null
                    if (h in 0..24 && m in 0..59) return ParsedTime.Minutes(h * 60 + m)
                }
                return null
            }
            if (s.length == 6) {
                val h = s.substring(0, 2).toIntOrNull() ?: return null
                val m = s.substring(2, 4).toIntOrNull() ?: return null
                if (h in 0..24 && m in 0..59) return ParsedTime.Minutes(h * 60 + m)
            }
            val value = s.toLongOrNull() ?: return null
            return parseNumericTime(value)
        }
        // ISO 8601 带偏移或 Z。
        if (s.contains('T')) {
            val offsetParsed = runCatching { OffsetDateTime.parse(s) }.getOrNull()
            if (offsetParsed != null) return ParsedTime.Absolute(offsetParsed.toInstant().toEpochMilli())
            val instant = runCatching { Instant.parse(s) }.getOrNull()
            if (instant != null) return ParsedTime.Absolute(instant.toEpochMilli())
            val local = runCatching { LocalDateTime.parse(s.substringBefore('.').trim()) }.getOrNull()
            if (local != null) return ParsedTime.Absolute(local.atZone(zone).toInstant().toEpochMilli())
        }
        // 紧凑时间戳 YYYYMMDDHHmmss。
        compactDateTime.matchEntire(s)?.let { m ->
            return runCatching {
                val year = m.groupValues[1].toInt()
                val month = m.groupValues[2].toInt()
                val day = m.groupValues[3].toInt()
                val hour = m.groupValues[4].toInt()
                val minute = m.groupValues[5].toInt()
                val second = m.groupValues[6].ifBlank { "0" }.toInt()
                val ldt = LocalDateTime.of(year, month, day, hour, minute, second)
                ParsedTime.Absolute(ldt.atZone(zone).toInstant().toEpochMilli())
            }.getOrNull()
        }
        // 带日期的时间：yyyy-MM-dd HH:mm(:ss) 或带偏移。
        val dateTimeMatch = Regex("^(\\d{4}[-/]\\d{1,2}[-/]\\d{1,2})[ T](.+)$").matchEntire(s)
        if (dateTimeMatch != null) {
            val datePart = dateTimeMatch.groupValues[1].replace('/', '-')
            val timePart = dateTimeMatch.groupValues[2].trim()
            runCatching { OffsetDateTime.parse(s.replace(' ', 'T')) }.getOrNull()?.let {
                return ParsedTime.Absolute(it.toInstant().toEpochMilli())
            }
            val localDate = runCatching { LocalDate.parse(datePart) }.getOrNull()
            val mins = parseClockText(timePart)
            if (localDate != null && mins != null) {
                val ldt = localDate.atStartOfDay().plusMinutes(mins.toLong())
                return ParsedTime.Absolute(ldt.atZone(zone).toInstant().toEpochMilli())
            }
        }
        // 纯 HH:mm(:ss) 或 12 小时制。
        parseClockText(s)?.let { return ParsedTime.Minutes(it) }
        // 其它字符串里提取第一个时间。
        val first = extractClockTokens(s).firstOrNull()
        return first?.let { ParsedTime.Minutes(it) }
    }

    private fun parseClockText(raw: String): Int? {
        val s = raw.trim().lowercase(Locale.ROOT)
        if (s.isEmpty()) return null
        val meridiem = Regex("^(\\d{1,2})(?::(\\d{2}))?\\s*([ap])\\.?m\\.?$").matchEntire(s)
        if (meridiem != null) {
            var h = meridiem.groupValues[1].toInt()
            val m = meridiem.groupValues[2].ifBlank { "0" }.toInt()
            if (h !in 1..12 || m !in 0..59) return null
            val pm = meridiem.groupValues[3] == "p"
            if (pm && h < 12) h += 12
            if (!pm && h == 12) h = 0
            return h * 60 + m
        }
        val colon = Regex("^(\\d{1,2}):(\\d{2})(?::\\d{2})?$").matchEntire(s) ?: return null
        val h = colon.groupValues[1].toInt()
        val m = colon.groupValues[2].toInt()
        if (h !in 0..24 || m !in 0..59) return null
        if (h == 24 && m != 0) return null
        return h * 60 + m
    }

    private fun extractClockTokens(raw: String): List<Int> {
        val out = ArrayList<Int>()
        for (m in clockWithColon.findAll(raw)) {
            var h = m.groupValues[1].toIntOrNull() ?: continue
            val min = m.groupValues[2].toIntOrNull() ?: continue
            val meridiem = m.groupValues[3].lowercase(Locale.ROOT)
            if (meridiem == "p" && h < 12) h += 12
            if (meridiem == "a" && h == 12) h = 0
            if (h in 0..24 && min in 0..59 && !(h == 24 && min != 0)) out.add(h * 60 + min)
        }
        if (out.isEmpty()) {
            for (m in clockWithMeridiem.findAll(raw)) {
                var h = m.groupValues[1].toIntOrNull() ?: continue
                val min = m.groupValues[2].ifBlank { "0" }.toIntOrNull() ?: continue
                val pm = m.groupValues[3].lowercase(Locale.ROOT) == "p"
                if (h !in 1..12 || min !in 0..59) continue
                if (pm && h < 12) h += 12
                if (!pm && h == 12) h = 0
                out.add(h * 60 + min)
            }
        }
        return out
    }

    private fun parseSlotRange(raw: String): Pair<Int, Int>? {
        val tokens = extractClockTokens(raw)
        if (tokens.size < 2) return null
        return tokens[0] to tokens[1]
    }

    private fun minutesFromAbs(ms: Long, zone: ZoneId, targetDate: LocalDate): Int? {
        val zdt = Instant.ofEpochMilli(ms).atZone(zone)
        val diff = ChronoUnit.DAYS.between(targetDate, zdt.toLocalDate())
        if (diff < -2 || diff > 2) return null
        return (diff * 1440L + zdt.hour * 60L + zdt.minute).toInt()
    }

    private fun normalizeDate(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty() || s.all { it.isDigit() } && s.length in 9..14) return null
        val m = dateOnly.find(s) ?: return null
        return runCatching {
            LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()).toString()
        }.getOrNull()
    }

    private fun cleanText(raw: String): String {
        val noCdata = raw.replace("<![CDATA[", " ").replace("]]>", " ")
        return RadioScheduleRules.stripTags(noCdata).replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim()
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