package com.myt.cover.data

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId

/** 电台节目单数据源：按电台主页/名称匹配，每个源有各自的时区与官方页面。 */
enum class RadioScheduleProvider(
    val label: String,
    val zoneId: String,
    val url: String,
) {
    NPO1("NPO Radio 1", "Europe/Amsterdam", "https://www.nporadio1.nl/gids"),
    NPO3FM("NPO 3FM", "Europe/Amsterdam", "https://www.npo3fm.nl/gids"),
    NPO_KLASSIEK("NPO Klassiek", "Europe/Amsterdam", "https://www.npoklassiek.nl/gids"),
    DLF("Deutschlandfunk", "Europe/Berlin", "https://www.deutschlandfunk.de/programm"),
    DLF_KULTUR("Deutschlandfunk Kultur", "Europe/Berlin", "https://www.deutschlandfunkkultur.de/programm"),
    SWR3("SWR3", "Europe/Berlin", "https://www.swr3.de/sendungen/index.html"),
    SOMAFM_SPECIALS("SomaFM Specials", "America/Los_Angeles", "https://somafm.com/specials/index.html"),
    SR_P1("Sveriges Radio P1", "Europe/Stockholm", "https://api.sr.se/api/v2/scheduledepisodes?channelid=132&date={date}&format=json&pagination=false"),
    SR_P2("Sveriges Radio P2", "Europe/Stockholm", "https://api.sr.se/api/v2/scheduledepisodes?channelid=163&date={date}&format=json&pagination=false"),
    SR_P3("Sveriges Radio P3", "Europe/Stockholm", "https://api.sr.se/api/v2/scheduledepisodes?channelid=164&date={date}&format=json&pagination=false"),
    SR_P4_STOCKHOLM("Sveriges Radio P4 Stockholm", "Europe/Stockholm", "https://api.sr.se/api/v2/scheduledepisodes?channelid=701&date={date}&format=json&pagination=false"),
    NONE("", "", ""),
}

/** 一档节目：startMin/endMin 为电台当地时区从 00:00 起的分钟数；跨午夜或跨日节目 endMin 可超过 1440。 */
data class RadioProgram(
    val startMin: Int,
    val endMin: Int,
    val title: String,
    val presenter: String = "",
)

data class RadioSchedule(
    val providerId: String,
    val providerLabel: String,
    val zoneId: String,
    val day: String,
    val programs: List<RadioProgram>,
    val fetchedAt: Long,
)

data class RadioScheduleResult(
    val schedule: RadioSchedule,
    val fromCache: Boolean,
)

enum class ProgramTiming { PAST, CURRENT, UPCOMING }

/** 节目单解析、缓存编解码与时区/当前节目计算纯逻辑（JVM 单测直接覆盖）。 */
object RadioScheduleRules {

    /** 站内主页/流地址/名称命中已适配的官方节目单源；其余返回 NONE（不伪造）。 */
    fun providerFor(station: RadioStation): RadioScheduleProvider {
        val name = station.name.trim().lowercase()
        val hay = "${station.id} ${station.homepage} ${station.url} ${station.name}".lowercase()
        return when {
            hay.contains("nporadio1.nl") || hay.contains("npo radio 1") -> RadioScheduleProvider.NPO1
            hay.contains("npo3fm.nl") || hay.contains("npo 3fm") || hay.contains("npo3fm") -> RadioScheduleProvider.NPO3FM
            hay.contains("npoklassiek.nl") || hay.contains("nporadio4.nl") || hay.contains("npo radio 4") ||
                hay.contains("npo klassiek") || hay.contains("npo4.nl") -> RadioScheduleProvider.NPO_KLASSIEK
            hay.contains("deutschlandfunkkultur.de") || hay.contains("deutschlandfunk kultur") ||
                hay.contains("dlf kultur") -> RadioScheduleProvider.DLF_KULTUR
            hay.contains("deutschlandfunk.de") || name == "deutschlandfunk" -> RadioScheduleProvider.DLF
            hay.contains("swr3.de") || hay.contains("swr3") -> RadioScheduleProvider.SWR3
            hay.contains("somafm.com/specials") || hay.contains("somafm specials") -> RadioScheduleProvider.SOMAFM_SPECIALS
            hay.contains("builtin:sr_p1") || hay.contains("sverigesradio.se/kanaler/p1") ||
                hay.contains("sr p1") || hay.contains("sveriges radio p1") -> RadioScheduleProvider.SR_P1
            hay.contains("builtin:sr_p2") || hay.contains("sverigesradio.se/kanaler/p2") ||
                hay.contains("sr p2") || hay.contains("sveriges radio p2") -> RadioScheduleProvider.SR_P2
            hay.contains("builtin:sr_p3") || hay.contains("sverigesradio.se/kanaler/p3") ||
                hay.contains("sr p3") || hay.contains("sveriges radio p3") -> RadioScheduleProvider.SR_P3
            hay.contains("builtin:sr_p4") || hay.contains("sverigesradio.se/nyheter/p4-stockholm") ||
                hay.contains("sverigesradio.se/kanaler/p4") || hay.contains("sr p4 stockholm") ||
                hay.contains("sveriges radio p4 stockholm") -> RadioScheduleProvider.SR_P4_STOCKHOLM
            else -> RadioScheduleProvider.NONE
        }
    }

    /** 是否有可用节目单来源：内置 11 个官方源，或目录元数据带 epg_config。 */
    fun supports(station: RadioStation): Boolean =
        providerFor(station) != RadioScheduleProvider.NONE || station.epgConfig.isNotBlank()

    fun zoneIdFor(station: RadioStation): ZoneId {
        RadioEpgRules.zoneIdFor(station)?.let { return it }
        val provider = providerFor(station)
        return if (provider != RadioScheduleProvider.NONE) zone(provider) else ZoneId.of("UTC")
    }

    fun zone(provider: RadioScheduleProvider): ZoneId = ZoneId.of(provider.zoneId)

    fun dayKey(nowMs: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toString()

    fun dayKeyFor(station: RadioStation, nowMs: Long): String =
        dayKey(nowMs, zoneIdFor(station))

    fun minutesOfDay(nowMs: Long, zone: ZoneId): Int {
        val t = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalTime()
        return t.hour * 60 + t.minute
    }

    fun formatClock(min: Int): String {
        val m = ((min % 1440) + 1440) % 1440
        return "%02d:%02d".format(m / 60, m % 60)
    }

    /** 解析官方页面为节目单；无法识别出节目时抛 IOException，由仓库决定是否回退缓存。 */
    fun parse(provider: RadioScheduleProvider, raw: String, nowMs: Long): RadioSchedule {
        val zone = zone(provider)
        val day = dayKey(nowMs, zone)
        val programs = when (provider) {
            RadioScheduleProvider.NPO1,
            RadioScheduleProvider.NPO3FM,
            RadioScheduleProvider.NPO_KLASSIEK -> parseNpo(raw)
            RadioScheduleProvider.DLF,
            RadioScheduleProvider.DLF_KULTUR -> parseDlf(raw)
            RadioScheduleProvider.SWR3 -> parseSwr3(raw)
            RadioScheduleProvider.SOMAFM_SPECIALS -> parseSomaFmSpecials(raw)
            RadioScheduleProvider.SR_P1,
            RadioScheduleProvider.SR_P2,
            RadioScheduleProvider.SR_P3,
            RadioScheduleProvider.SR_P4_STOCKHOLM -> parseSr(raw, zone)
            RadioScheduleProvider.NONE -> emptyList()
        }
        if (programs.isEmpty()) throw IOException("页面里没有可识别的节目时间")
        return RadioSchedule(
            providerId = provider.name,
            providerLabel = provider.label,
            zoneId = provider.zoneId,
            day = day,
            programs = programs,
            fetchedAt = nowMs,
        )
    }

    /** NPO Radio 1 导播页：`<script id="__NEXT_DATA__">` 里 props.pageProps.programmes。 */
    fun parseNpo(raw: String): List<RadioProgram> {
        val m = Regex("(?s)<script[^>]*id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>").find(raw) ?: return emptyList()
        val root = runCatching { JSONObject(m.groupValues[1]) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONObject("props")
            ?.optJSONObject("pageProps")
            ?.optJSONArray("programmes") ?: return emptyList()
        val range = Regex("(\\d{1,2}):(\\d{2})\\s*[-–]\\s*(\\d{1,2}):(\\d{2})")
        val out = ArrayList<RadioProgram>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = stripTags(optText(o, "name"))
            if (title.isBlank()) continue
            val r = range.find(optText(o, "fromToTime")) ?: continue
            val start = r.groupValues[1].toInt() * 60 + r.groupValues[2].toInt()
            var end = r.groupValues[3].toInt() * 60 + r.groupValues[4].toInt()
            if (end <= start) end += 1440
            out.add(
                RadioProgram(
                    startMin = start,
                    endMin = end,
                    title = title,
                    presenter = stripTags(optText(o, "presenters")).take(80),
                )
            )
        }
        return normalize(out)
    }

    /** Deutschlandfunk 节目页：每档节目是 `<script class="js-client-queries" data-json="…">` 里的 BroadcastLines。 */
    fun parseDlf(raw: String): List<RadioProgram> {
        val out = ArrayList<Pair<String, RadioProgram>>()
        val regex = Regex("(?s)<script[^>]*class=\"[^\"]*js-client-queries[^\"]*\"[^>]*data-json=\"([^\"]*)\"[^>]*>")
        for (m in regex.findAll(raw)) {
            val decoded = decodeEntities(m.groupValues[1])
            val value = runCatching { JSONObject(decoded).optJSONObject("value") }.getOrNull() ?: continue
            if (optText(value, "__typename") != "BroadcastLines") continue
            val startRaw = optText(value, "startDateRaw")
            val endRaw = optText(value, "endDateRaw")
            if (startRaw.length < 16 || endRaw.length < 16) continue
            val title = stripTags(optText(value, "title"))
            if (title.isBlank()) continue
            val day = startRaw.substring(0, 10)
            val start = parseHHmm(optText(value, "startTime")) ?: parseHHmm(startRaw.substring(11, 16)) ?: continue
            var end = parseHHmm(endRaw.substring(11, 16)) ?: continue
            if (end <= start) end += 1440
            val short = stripTags(optText(value, "shortText"))
            val presenter = short.removePrefix("Am Mikrofon:").trim().take(80)
            out.add(day to RadioProgram(start, end, title.take(100), presenter))
        }
        if (out.isEmpty()) return emptyList()
        // 默认页只取节目最多的那一天，避免把相邻日期的条目混进今天。
        val mainDay = out.groupingBy { it.first }.eachCount().maxByOrNull { it.value }?.key ?: return emptyList()
        return normalize(out.filter { it.first == mainDay }.map { it.second })
    }

    /** SWR3 导播计划页：服务端渲染的 `<li class="episodes-list-item episode">` 卡片。 */
    fun parseSwr3(raw: String): List<RadioProgram> {
        val items = ArrayList<Pair<String, RadioProgram>>()
        val blocks = Regex("(?s)<li class=\"episodes-list-item[^\"]*\"[^>]*>(.*?)</li>").findAll(raw)
        val timeRe = Regex("class=\"episode-time\"[^>]*datetime=\"(\\d{4}-\\d{2}-\\d{2})T(\\d{2}):(\\d{2})\"")
        val titleRe = Regex("(?s)<h2[^>]*class=\"episode-title\"[^>]*>(.*?)</h2>")
        val presenterRe = Regex("(?s)<dd[^>]*class=\"episode-presenter\"[^>]*>(.*?)</dd>")
        for (b in blocks) {
            val body = b.groupValues[1]
            val t = timeRe.find(body) ?: continue
            val title = stripTags(titleRe.find(body)?.groupValues?.get(1).orEmpty())
            if (title.isBlank()) continue
            val day = t.groupValues[1]
            val start = t.groupValues[2].toInt() * 60 + t.groupValues[3].toInt()
            val presenter = stripTags(presenterRe.find(body)?.groupValues?.get(1).orEmpty()).take(80)
            items.add(day to RadioProgram(start, start, title.take(100), presenter))
        }
        if (items.isEmpty()) return emptyList()
        val day = items.first().first
        val todays = items.filter { it.first == day }.map { it.second }.sortedBy { it.startMin }.toMutableList()
        for (i in todays.indices) {
            val nextStart = if (i + 1 < todays.size) todays[i + 1].startMin else 1440
            todays[i] = todays[i].copy(endMin = if (nextStart > todays[i].startMin) nextStart else todays[i].startMin + 60)
        }
        return normalize(todays)
    }

    /** SomaFM Specials 首页的 Current Schedule 表格（12 小时制，太平洋时间）。 */
    fun parseSomaFmSpecials(raw: String): List<RadioProgram> {
        val idx = raw.indexOf("Current Schedule", ignoreCase = true)
        if (idx < 0) return emptyList()
        val table = Regex("(?s)<table[^>]*>(.*?)</table>").find(raw, idx)?.groupValues?.get(1) ?: return emptyList()
        val out = ArrayList<RadioProgram>()
        var prevStart = -1
        for (row in Regex("(?s)<tr[^>]*>(.*?)</tr>").findAll(table)) {
            val cells = Regex("(?s)<td[^>]*>(.*?)</td>").findAll(row.groupValues[1])
                .map { stripTags(it.groupValues[1]) }.toList()
            if (cells.size < 2) continue
            val bounds = cells[0].split('-', '–', '—')
            if (bounds.size != 2) continue
            var start = parse12h(bounds[0]) ?: continue
            var end = parse12h(bounds[1]) ?: continue
            if (end <= start) end += 1440
            if (prevStart >= 0 && start < prevStart) {
                start += 1440
                end += 1440
            }
            prevStart = start
            out.add(RadioProgram(start, end, cells[1].take(100)))
        }
        return normalize(out)
    }

    /** Sveriges Radio 官方开放 API：`scheduledepisodes?channelid=…&date=YYYY-MM-DD`，时间为 `/Date(epochMs)/` UTC。 */
    fun parseSr(raw: String, zoneId: ZoneId = ZoneId.of("Europe/Stockholm")): List<RadioProgram> {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("schedule") ?: return emptyList()
        val out = ArrayList<RadioProgram>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = stripTags(optText(o, "title").ifBlank { o.optJSONObject("program")?.let { optText(it, "name") }.orEmpty() })
            if (title.isBlank()) continue
            val startMs = parseSrTimestamp(optText(o, "starttimeutc")) ?: continue
            val endMs = parseSrTimestamp(optText(o, "endtimeutc")) ?: continue
            if (endMs <= startMs) continue
            val s = Instant.ofEpochMilli(startMs).atZone(zoneId).toLocalTime()
            val e = Instant.ofEpochMilli(endMs).atZone(zoneId).toLocalTime()
            val start = s.hour * 60 + s.minute
            var end = e.hour * 60 + e.minute
            if (end <= start) end += 1440
            out.add(RadioProgram(start, end, title.take(100)))
        }
        return normalize(out)
    }

    private fun parseSrTimestamp(raw: String): Long? {
        val m = Regex("/Date\\((-?\\d+)").find(raw) ?: return raw.trim().toLongOrNull()
        return m.groupValues[1].toLongOrNull()
    }

    private fun optText(o: JSONObject, key: String): String = if (o.isNull(key)) "" else o.optString(key, "")

    private fun normalize(list: List<RadioProgram>): List<RadioProgram> =
        list.filter { it.title.isNotBlank() && it.endMin > it.startMin }
            .distinctBy { it.startMin to it.title }
            .sortedBy { it.startMin }

    /** 节目单日期跨过当地 00:00 时，把 nowMin 折算进延续段（如 SomaFM 的 27:00 档）。 */
    fun effectiveNow(schedule: RadioSchedule, nowMin: Int): Int {
        val first = schedule.programs.firstOrNull()?.startMin ?: return nowMin
        return if (nowMin < first) nowMin + 1440 else nowMin
    }

    fun currentProgram(schedule: RadioSchedule, nowMin: Int): RadioProgram? {
        val eff = effectiveNow(schedule, nowMin)
        return schedule.programs.lastOrNull { eff >= it.startMin && eff < it.endMin }
    }

    fun nextProgram(schedule: RadioSchedule, nowMin: Int): RadioProgram? {
        val current = currentProgram(schedule, nowMin)
        if (current != null) {
            val i = schedule.programs.indexOf(current)
            if (i >= 0 && i + 1 < schedule.programs.size) return schedule.programs[i + 1]
            return null
        }
        return schedule.programs.firstOrNull { it.startMin > nowMin }
    }

    fun upcomingPrograms(schedule: RadioSchedule, nowMin: Int, limit: Int = 3): List<RadioProgram> {
        val current = currentProgram(schedule, nowMin)
        val list = if (current != null) {
            val i = schedule.programs.indexOf(current)
            if (i >= 0) schedule.programs.drop(i + 1) else emptyList()
        } else {
            schedule.programs.filter { it.startMin > nowMin }
        }
        return list.take(limit.coerceAtLeast(0))
    }

    fun remainingMinutes(schedule: RadioSchedule, program: RadioProgram, nowMin: Int): Int =
        (program.endMin - effectiveNow(schedule, nowMin)).coerceAtLeast(0)

    fun timing(schedule: RadioSchedule, program: RadioProgram, nowMin: Int): ProgramTiming {
        val eff = effectiveNow(schedule, nowMin)
        return when {
            eff >= program.startMin && eff < program.endMin -> ProgramTiming.CURRENT
            eff >= program.endMin -> ProgramTiming.PAST
            else -> ProgramTiming.UPCOMING
        }
    }

    /** 与原型 `.mp-chap-time` 一致：正在播出 / 已播出 / 未来档显示 `– HH:mm`。 */
    fun statusText(schedule: RadioSchedule, program: RadioProgram, nowMin: Int): String = when (timing(schedule, program, nowMin)) {
        ProgramTiming.CURRENT -> "正在播出"
        ProgramTiming.PAST -> "已播出"
        ProgramTiming.UPCOMING -> "– ${formatClock(program.endMin)}"
    }

    fun zoneLabel(zoneId: String): String = when (zoneId) {
        "Europe/Amsterdam" -> "荷兰时间"
        "Europe/Berlin" -> "德国时间"
        "Europe/Stockholm" -> "瑞典时间"
        "Europe/London" -> "英国时间"
        "America/Los_Angeles" -> "太平洋时间"
        "America/New_York" -> "纽约时间"
        "America/Vancouver" -> "温哥华时间"
        "Asia/Shanghai" -> "北京时间"
        "Asia/Hong_Kong" -> "香港时间"
        "Asia/Macau" -> "澳门时间"
        "Asia/Taipei" -> "台北时间"
        "Asia/Seoul" -> "首尔时间"
        "Asia/Singapore" -> "新加坡时间"
        "Asia/Kuala_Lumpur" -> "吉隆坡时间"
        "Australia/Sydney" -> "悉尼时间"
        else -> zoneId
    }

    fun encodeSchedule(schedule: RadioSchedule): String {
        val arr = JSONArray()
        schedule.programs.forEach { p ->
            arr.put(
                JSONObject()
                    .put("start", p.startMin)
                    .put("end", p.endMin)
                    .put("title", p.title)
                    .put("presenter", p.presenter)
            )
        }
        return JSONObject()
            .put("providerId", schedule.providerId)
            .put("providerLabel", schedule.providerLabel)
            .put("zoneId", schedule.zoneId)
            .put("day", schedule.day)
            .put("fetchedAt", schedule.fetchedAt)
            .put("programs", arr)
            .toString()
    }

    fun decodeSchedule(raw: String): RadioSchedule? = runCatching {
        val o = JSONObject(raw)
        val arr = o.optJSONArray("programs") ?: return null
        val list = ArrayList<RadioProgram>(arr.length())
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            val title = p.optString("title").trim()
            if (title.isEmpty()) continue
            val start = p.optInt("start", -1)
            val end = p.optInt("end", -1)
            if (start < 0 || end <= start) continue
            list.add(RadioProgram(start, end, title, p.optString("presenter").trim()))
        }
        if (list.isEmpty()) return null
        RadioSchedule(
            providerId = o.optString("providerId"),
            providerLabel = o.optString("providerLabel"),
            zoneId = o.optString("zoneId"),
            day = o.optString("day"),
            programs = normalize(list),
            fetchedAt = o.optLong("fetchedAt", 0L),
        )
    }.getOrNull()

    private fun parseHHmm(raw: String): Int? {
        val m = Regex("(\\d{1,2}):(\\d{2})").find(raw) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        if (h !in 0..24 || min !in 0..59) return null
        return h * 60 + min
    }

    private fun parse12h(raw: String): Int? {
        val s = raw.trim().lowercase().replace(".", "")
        if (s == "noon" || s == "midday") return 720
        if (s == "midnight") return 0
        val m = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?").matchEntire(s) ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].ifBlank { "0" }.toInt()
        val ampm = m.groupValues[3]
        if (ampm == "pm" && h < 12) h += 12
        if (ampm == "am" && h == 12) h = 0
        if (h !in 0..24 || min !in 0..59) return null
        return h * 60 + min
    }

    fun stripTags(raw: String): String =
        decodeEntities(raw.replace(Regex("(?s)<[^>]+>"), " "))
            .replace('\u00a0', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()

    fun decodeEntities(raw: String): String {
        if (!raw.contains('&')) return raw
        var s = raw
        s = Regex("&#x([0-9a-fA-F]+);").replace(s) { m ->
            runCatching { String(Character.toChars(m.groupValues[1].toInt(16))) }.getOrDefault(m.value)
        }
        s = Regex("&#(\\d+);").replace(s) { m ->
            runCatching { String(Character.toChars(m.groupValues[1].toInt())) }.getOrDefault(m.value)
        }
        val named = mapOf(
            "&quot;" to "\"", "&amp;" to "&", "&apos;" to "'", "&#39;" to "'",
            "&lt;" to "<", "&gt;" to ">", "&nbsp;" to " ",
            "&ndash;" to "–", "&mdash;" to "—", "&hellip;" to "…",
            "&lsquo;" to "‘", "&rsquo;" to "’", "&ldquo;" to "“", "&rdquo;" to "”",
            "&auml;" to "ä", "&ouml;" to "ö", "&uuml;" to "ü",
            "&Auml;" to "Ä", "&Ouml;" to "Ö", "&Uuml;" to "Ü", "&szlig;" to "ß",
        )
        for ((k, v) in named) s = s.replace(k, v)
        return s
    }
}

/** 真实节目单仓库：从官方页面拉取当天节目；按天缓存，失败时同一天缓存可离线兜底。 */
class RadioScheduleRepository(private val cacheRoot: File?) {

    fun fetch(station: RadioStation, nowMs: Long = System.currentTimeMillis(), force: Boolean = false): RadioScheduleResult {
        if (station.epgConfig.isNotBlank()) {
            val config = RadioEpgRules.parseConfig(station.epgConfig)
            if (config != null) return fetchGeneric(station, config, nowMs, force)
        }
        val provider = RadioScheduleRules.providerFor(station)
        if (provider == RadioScheduleProvider.NONE) throw IOException("该电台没有已适配的公开节目单")
        val zone = RadioScheduleRules.zone(provider)
        val today = RadioScheduleRules.dayKey(nowMs, zone)
        val key = "provider_${provider.name.lowercase()}"
        val cached = readCache(key, provider.name)?.takeIf { it.day == today }
        if (!force && cached != null && nowMs - cached.fetchedAt in 0..CACHE_TTL_MS) {
            return RadioScheduleResult(cached, fromCache = true)
        }
        return try {
            val raw = execute(
                RadioEpgRequest(
                    method = "GET",
                    url = provider.url.replace("{date}", today),
                    headers = emptyMap(),
                    body = null,
                )
            )
            val schedule = RadioScheduleRules.parse(provider, raw, nowMs)
            writeCache(key, schedule)
            RadioScheduleResult(schedule, fromCache = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (cached != null) return RadioScheduleResult(cached, fromCache = true)
            throw IOException(readableError(e))
        }
    }

    private fun fetchGeneric(
        station: RadioStation,
        config: JSONObject,
        nowMs: Long,
        force: Boolean,
    ): RadioScheduleResult {
        val zone = RadioEpgRules.zoneId(config)
        val today = RadioScheduleRules.dayKey(nowMs, zone)
        val providerId = "epg:${station.id}"
        val key = "epg_${hashKey(station.id)}"
        val cached = readCache(key, providerId)?.takeIf { it.day == today }
        if (!force && cached != null && nowMs - cached.fetchedAt in 0..CACHE_TTL_MS) {
            return RadioScheduleResult(cached, fromCache = true)
        }
        return try {
            val request = RadioEpgRules.buildRequest(config, nowMs)
            val raw = execute(request)
            val schedule = RadioEpgRules.parse(config, raw, nowMs, station.id, station.name)
            writeCache(key, schedule)
            RadioScheduleResult(schedule, fromCache = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (cached != null) return RadioScheduleResult(cached, fromCache = true)
            throw IOException(readableError(e))
        }
    }

    private fun readableError(e: Exception): String {
        val msg = e.message?.trim().orEmpty()
        return when {
            msg.startsWith("HTTP ") -> msg
            msg.contains("timed out", true) || msg.contains("timeout", true) -> "连接超时，请检查网络"
            msg.contains("Unable to resolve host", true) || msg.contains("UnknownHost", true) -> "域名无法解析，请检查网络"
            msg.isNotBlank() -> msg
            else -> "网络不可用"
        }
    }

    private fun hashKey(raw: String): String = runCatching {
        MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(24)
    }.getOrElse { Integer.toHexString(raw.hashCode()) }

    private fun cacheFile(key: String): File? {
        val dir = cacheRoot ?: return null
        runCatching { dir.mkdirs() }
        return File(dir, "$key.json")
    }

    private fun readCache(key: String, expectedProviderId: String): RadioSchedule? {
        val f = cacheFile(key) ?: return null
        val decoded = runCatching { if (f.isFile) RadioScheduleRules.decodeSchedule(f.readText(Charsets.UTF_8)) else null }.getOrNull()
        return decoded?.takeIf { it.providerId == expectedProviderId }
    }

    private fun writeCache(key: String, schedule: RadioSchedule) {
        val f = cacheFile(key) ?: return
        runCatching {
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(RadioScheduleRules.encodeSchedule(schedule), Charsets.UTF_8)
            if (f.exists()) f.delete()
            tmp.renameTo(f)
        }
    }

    private fun execute(request: RadioEpgRequest): String {
        val bytes = request.body?.toByteArray(Charsets.UTF_8)
        val conn = NetRoute.open(request.url, NetKind.CATALOG).apply {
            connectTimeout = 12_000
            readTimeout = 18_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) MyTranscript-Android/0.1")
            setRequestProperty("Accept", "application/json,text/xml,text/html;q=0.9,*/*;q=0.8")
            setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en,de,nl;q=0.7")
            for ((key, value) in request.headers) {
                val lower = key.lowercase()
                if (lower == "content-length" || lower == "host") continue
                setRequestProperty(key, value)
            }
        }
        val method = request.method.ifBlank { "GET" }.uppercase()
        try {
            if (method == "POST") {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.outputStream.use { it.write(bytes ?: ByteArray(0)) }
            } else {
                conn.requestMethod = method
            }
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return BoundedHttp.readText(conn, BoundedHttp.MAX_API_BYTES)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
    }
}