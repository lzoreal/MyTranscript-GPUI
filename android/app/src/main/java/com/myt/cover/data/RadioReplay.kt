package com.myt.cover.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 一期可回听节目（来自节目单或 COOL /api/replay/day）。 */
data class RadioReplayProgram(
    val title: String,
    val startSec: Long,
    val endSec: Long,
    val desc: String = "",
    val coverUrl: String = "",
)

/** `/api/replay` 返回的回听音频。 */
data class RadioReplayTrack(
    val urls: List<String>,
    val durationSec: Long = 0L,
    val title: String = "",
    val subtitle: String = "",
    val coverUrl: String = "",
)

object RadioReplayRules {
    fun baseUrl(station: RadioStation): String? {
        val raw = station.replayApi.trim()
        if (raw.isBlank()) return null
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        val path = if (raw.startsWith("/")) raw else "/$raw"
        return "https://cooltv.top$path"
    }

    /** 目录 id 形如 `cooltv:<sid>_<urlHash>`；去掉 hash 后缀还原 COOL 的 sid。 */
    fun sidOf(station: RadioStation): String {
        val id = station.id.trim()
        val bare = if (id.startsWith("cooltv:")) id.removePrefix("cooltv:") else id
        if (!id.startsWith("cooltv:")) return bare
        val suffix = "_" + Integer.toHexString(station.url.hashCode())
        return if (bare.endsWith(suffix)) bare.removeSuffix(suffix) else bare
    }

    /** 把当天节目单的分钟区间换算成 epoch 秒（跨零点结束按次日）。 */
    fun epochRange(schedule: RadioSchedule, program: RadioProgram, zone: ZoneId): Pair<Long, Long>? {
        val date = runCatching { java.time.LocalDate.parse(schedule.day) }.getOrNull() ?: return null
        val base = date.atStartOfDay(zone).toEpochSecond()
        val start = base + program.startMin * 60L
        var end = base + program.endMin * 60L
        if (end <= start) end += 86_400L
        return start to end
    }

    fun programOf(schedule: RadioSchedule, program: RadioProgram, zone: ZoneId): RadioReplayProgram? {
        val (start, end) = epochRange(schedule, program, zone) ?: return null
        return RadioReplayProgram(title = program.title, startSec = start, endSec = end, desc = program.presenter)
    }

    fun replayUrl(station: RadioStation, startSec: Long, endSec: Long): String? {
        val base = baseUrl(station) ?: return null
        val sid = URLEncoder.encode(sidOf(station), "UTF-8").replace("+", "%20")
        val sep = if (base.contains('?')) '&' else '?'
        return "$base${sep}sid=$sid&s=$startSec&e=$endSec"
    }

    fun dayUrl(station: RadioStation, day: String): String? {
        val base = baseUrl(station) ?: return null
        val prefix = base.removeSuffix("/")
        val sid = URLEncoder.encode(sidOf(station), "UTF-8").replace("+", "%20")
        return "$prefix/day?sid=$sid&d=$day"
    }

    fun parseTrack(raw: String, nowMs: Long = System.currentTimeMillis()): RadioReplayTrack? {
        val root = parseLenient(raw) as? JSONObject ?: return null
        if (!root.optBoolean("ok", false)) return null
        val urls = ArrayList<String>()
        val arr = root.optJSONArray("urls")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val u = arr.optString(i).trim()
                if (u.startsWith("http://") || u.startsWith("https://")) urls.add(u)
            }
        } else {
            root.optString("url").split(',').map { it.trim() }.filter {
                it.startsWith("http://") || it.startsWith("https://")
            }.forEach { urls.add(it) }
        }
        if (urls.isEmpty()) return null
        val dur = root.optLong("dur", 0L).coerceAtLeast(0L)
        return RadioReplayTrack(
            urls = urls.distinct(),
            durationSec = dur,
            title = root.optString("title").trim(),
            subtitle = root.optString("subtitle").trim(),
        )
    }

    /** `/api/replay/day` rows：`[start,end,title,icon,presenterIcon,desc]`。 */
    fun parseDayRows(raw: String, zone: ZoneId = ZoneId.of("Asia/Shanghai")): List<RadioReplayProgram> {
        val root = parseLenient(raw) as? JSONObject ?: return emptyList()
        if (!root.optBoolean("ok", true)) return emptyList()
        val rows = root.optJSONArray("rows") ?: return emptyList()
        val out = ArrayList<RadioReplayProgram>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONArray(i) ?: continue
            val start = parseTimeSec(row.opt(0), zone) ?: continue
            val end = parseTimeSec(row.opt(1), zone) ?: continue
            if (end <= start) continue
            val title = row.optString(2).trim()
            val cover = row.optString(3).ifBlank { row.optString(4) }.trim()
            out.add(
                RadioReplayProgram(
                    title = title.ifBlank { "未知节目" },
                    startSec = start,
                    endSec = end,
                    desc = row.optString(5).trim(),
                    coverUrl = if (RadioNowPlayingRules.isHttpsUrl(cover)) cover else "",
                )
            )
        }
        return out.sortedBy { it.startSec }
    }

    private fun parseLenient(raw: String): Any? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        val start = s.indexOfFirst { it == '{' || it == '[' }
        if (start > 0) s = s.substring(start)
        return runCatching { JSONTokener(s).nextValue() }.getOrNull()
    }

    private fun parseTimeSec(value: Any?, zone: ZoneId): Long? {
        if (value == null || value == JSONObject.NULL) return null
        return when (value) {
            is Number -> value.toLong().let { if (it > 100_000_000_000L) it / 1000 else it }
            is String -> {
                val s = value.trim()
                val digits = s.toLongOrNull()
                if (digits != null) {
                    if (digits > 100_000_000_000L) digits / 1000 else digits
                } else {
                    val iso = runCatching { OffsetDateTime.parse(s).toEpochSecond() }.getOrNull()
                        ?: runCatching { Instant.parse(s).epochSecond }.getOrNull()
                        ?: runCatching {
                            LocalDateTime.parse(s.replace('/', '-'), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                                .atZone(zone).toEpochSecond()
                        }.getOrNull()
                        ?: runCatching {
                            LocalDateTime.parse(s.replace('/', '-'), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                                .atZone(zone).toEpochSecond()
                        }.getOrNull()
                    iso
                }
            }
            else -> null
        }
    }
}

class RadioReplayRepository {
    fun fetchTrack(station: RadioStation, program: RadioReplayProgram): RadioReplayTrack? {
        val url = RadioReplayRules.replayUrl(station, program.startSec, program.endSec) ?: return null
        return runCatching {
            val conn = NetRoute.open(url, NetKind.API).apply {
                connectTimeout = 10_000
                readTimeout = 14_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", RadioStreamRules.BROWSER_UA)
                setRequestProperty("Accept", "application/json,*/*;q=0.8")
                setRequestProperty("Referer", "https://cooltv.top/")
                setRequestProperty("Origin", "https://cooltv.top")
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val raw = BoundedHttp.readText(conn, BoundedHttp.MAX_API_BYTES)
                RadioReplayRules.parseTrack(raw)?.copy(title = program.title, coverUrl = program.coverUrl)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    fun fetchDay(station: RadioStation, zone: ZoneId, nowMs: Long = System.currentTimeMillis()): List<RadioReplayProgram> {
        val day = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE)
        val url = RadioReplayRules.dayUrl(station, day) ?: return emptyList()
        return runCatching {
            val conn = NetRoute.open(url, NetKind.API).apply {
                connectTimeout = 10_000
                readTimeout = 14_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", RadioStreamRules.BROWSER_UA)
                setRequestProperty("Accept", "application/json,*/*;q=0.8")
                setRequestProperty("Referer", "https://cooltv.top/")
                setRequestProperty("Origin", "https://cooltv.top")
            }
            try {
                if (conn.responseCode !in 200..299) return emptyList()
                RadioReplayRules.parseDayRows(BoundedHttp.readText(conn, BoundedHttp.MAX_API_BYTES), zone)
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(emptyList())
    }
}