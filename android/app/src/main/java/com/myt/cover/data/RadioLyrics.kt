package com.myt.cover.data

import org.json.JSONTokener
import java.net.URLEncoder
import java.util.Locale

data class RadioLyricLine(val timeMs: Long, val text: String)
data class RadioLyrics(val synced: Boolean, val lines: List<RadioLyricLine>)

/**
 * 在播歌曲歌词：COOL Radio 服务端会为当前曲目附带歌词，客户端用公开 LRCLIB 搜索接口补齐，
 * 只取与「艺人 + 歌名」匹配的同步歌词（LRC），解析为时间轴。
 */
object RadioLyricsRules {
    private val timeTag = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val offsetTag = Regex("\\[offset:([+-]?\\d+)]")

    fun searchUrl(artist: String, title: String): String? {
        val t = title.trim()
        if (t.isBlank()) return null
        val a = artist.trim()
        val q = listOf(a, t).filter { it.isNotBlank() }.joinToString(" ")
        val sb = StringBuilder("https://lrclib.net/api/search?track_name=").append(enc(t))
        if (a.isNotBlank()) sb.append("&artist_name=").append(enc(cleanArtist(a)))
        if (q.isNotBlank()) sb.append("&q=").append(enc(q))
        return sb.toString()
    }

    private fun cleanArtist(raw: String): String =
        raw.substringBefore(" · ").substringBefore(" - ").trim()

    fun parseSearch(raw: String): RadioLyrics? {
        val root = runCatching { JSONTokener(raw.trim()).nextValue() }.getOrNull() as? org.json.JSONArray ?: return null
        // 优先同步歌词；同分时取时长更接近（不强制），保持接口返回顺序。
        var best: RadioLyrics? = null
        for (i in 0 until root.length()) {
            val obj = root.optJSONObject(i) ?: continue
            val synced = obj.optString("syncedLyrics").trim()
            if (synced.isNotBlank()) {
                val lines = parseLrc(synced)
                if (lines.size >= 2) {
                    best = RadioLyrics(synced = true, lines = lines)
                    break
                }
            }
            if (best == null) {
                val plain = obj.optString("plainLyrics").trim()
                if (plain.isNotBlank()) {
                    val lines = plain.lines().map { it.trim() }.filter { it.isNotBlank() }
                        .map { RadioLyricLine(0L, it) }
                    if (lines.isNotEmpty()) best = RadioLyrics(synced = false, lines = lines)
                }
            }
        }
        return best
    }

    fun parseLrc(lrc: String): List<RadioLyricLine> {
        val offsetMs = offsetTag.find(lrc)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        val out = ArrayList<RadioLyricLine>()
        for (rawLine in lrc.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val times = timeTag.findAll(line).mapNotNull { m ->
                val min = m.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val sec = m.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                val fracRaw = m.groupValues[3]
                val frac = when (fracRaw.length) {
                    0 -> 0L
                    1 -> fracRaw.toLong() * 100
                    2 -> fracRaw.toLong() * 10
                    else -> fracRaw.take(3).toLong()
                }
                val ms = min * 60_000L + sec * 1000L + frac - offsetMs
                ms.coerceAtLeast(0L)
            }.toList()
            if (times.isEmpty()) continue
            val text = timeTag.replace(line, "").trim()
            if (text.isBlank()) continue
            for (t in times) out.add(RadioLyricLine(t, text))
        }
        return out.sortedBy { it.timeMs }
    }

    fun activeIndex(lines: List<RadioLyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

class RadioLyricsRepository {
    fun fetch(artist: String, title: String): RadioLyrics? {
        val url = RadioLyricsRules.searchUrl(artist, title) ?: return null
        return runCatching {
            val conn = NetRoute.open(url, NetKind.API).apply {
                connectTimeout = 8_000
                readTimeout = 12_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MyTranscript-Android/0.1 (radio lyrics client)")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val raw = BoundedHttp.readText(conn, BoundedHttp.MAX_API_BYTES)
                RadioLyricsRules.parseSearch(raw)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}