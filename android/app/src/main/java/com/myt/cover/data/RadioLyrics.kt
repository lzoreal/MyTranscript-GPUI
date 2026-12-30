package com.myt.cover.data

import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder

data class RadioLyricLine(val timeMs: Long, val text: String)
data class RadioLyrics(val synced: Boolean, val lines: List<RadioLyricLine>)

/** LRCLIB 返回的一条歌词版本（同名歌曲可能有多版：现场/专辑/翻唱/纯文本）。 */
data class RadioLyricsVersion(
    val id: String,
    val trackName: String,
    val artistName: String,
    val albumName: String,
    val durationSec: Long,
    val lyrics: RadioLyrics,
) {
    val title: String
        get() = listOf(trackName, artistName, albumName)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .ifBlank { "歌词版本" }
}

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

    /** 手动搜索歌词：按用户输入的自由关键词检索（歌名/艺人/片段均可）。 */
    fun querySearchUrl(query: String): String? {
        val q = query.trim()
        if (q.isBlank()) return null
        return "https://lrclib.net/api/search?q=" + enc(q)
    }

    /** 把 LRCLIB 搜索响应解析成完整版本列表（保留同步/纯文本与版本元信息）。 */
    fun parseVersions(raw: String): List<RadioLyricsVersion> {
        val root = runCatching { JSONTokener(raw.trim()).nextValue() }.getOrNull() as? org.json.JSONArray
            ?: return emptyList()
        val out = ArrayList<RadioLyricsVersion>(root.length())
        val seen = HashSet<String>()
        for (i in 0 until root.length()) {
            val obj = root.optJSONObject(i) ?: continue
            val track = optText(obj, "trackName")
            val artist = optText(obj, "artistName")
            val album = optText(obj, "albumName")
            val duration = obj.optLong("duration", 0L).coerceAtLeast(0L)
            // Android org.json 的 optString 会把 JSON 字面量 null 读成字符串 "null"；
            // LRCLIB 对纯音乐/无歌词曲目返回 syncedLyrics=null + plainLyrics=null，
            // 直接 optString 会造出一行歌词「null」。这里按真正的空值处理。
            val syncedRaw = optText(obj, "syncedLyrics")
            val plainRaw = optText(obj, "plainLyrics")
            val syncedLines = if (syncedRaw.isNotBlank()) parseLrc(syncedRaw) else emptyList()
            val lyrics = when {
                syncedLines.isNotEmpty() -> RadioLyrics(synced = true, lines = syncedLines)
                plainRaw.isNotBlank() -> RadioLyrics(
                    synced = false,
                    lines = plainRaw.lines().map { it.trim() }.filter { it.isNotBlank() }
                        .map { RadioLyricLine(0L, it) },
                )
                else -> continue
            }
            if (lyrics.lines.isEmpty()) continue
            val rawId = obj.opt("id")?.toString().orEmpty().trim()
            val id = rawId.ifBlank { "$track|$artist|$album|$duration|$i" }
            if (!seen.add(id)) continue
            out.add(RadioLyricsVersion(id, track, artist, album, duration, lyrics))
        }
        return out
    }

    fun parseSearch(raw: String): RadioLyrics? {
        val versions = parseVersions(raw)
        // 优先同步歌词；同分时保留接口返回顺序。
        return versions.firstOrNull { it.lyrics.synced }?.lyrics ?: versions.firstOrNull()?.lyrics
    }

    /** 默认选中第一条同步歌词版本；没有同步版则选第一条可用版本。 */
    fun preferredVersionIndex(versions: List<RadioLyricsVersion>): Int {
        if (versions.isEmpty()) return -1
        val synced = versions.indexOfFirst { it.lyrics.synced }
        return if (synced >= 0) synced else 0
    }

    /** 「换一版」：在所有版本间循环（1 条版本时仍返回 0，由 UI 决定是否提示）。 */
    fun nextVersionIndex(current: Int, size: Int): Int {
        if (size <= 0) return -1
        return ((current.coerceAtLeast(0)) + 1) % size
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

    private fun optText(obj: JSONObject, key: String): String =
        if (obj.isNull(key)) "" else obj.optString(key).trim()

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

data class RadioLyricMatch(val lineIndex: Int, val matchedTokens: Int, val score: Float)

/**
 * 电台直播歌词对齐：直播流拿不到已播秒数，歌曲播到中段才搜到官方歌词时默认时间轴会错位。
 * 用实时识别出的最新一句去匹配官方歌词行，找到「现在唱到哪句」的歌词锚点；
 * 只做保守匹配（至少 2 个实词、覆盖率 ≥ 50%），并在已定位行的后窗内继续找，避免同名句/副歌误跳回前面。
 */
object RadioLyricAligner {
    private val stopWords = setOf(
        "the", "a", "an", "and", "or", "but", "i", "you", "we", "they", "he", "she", "it",
        "to", "of", "in", "on", "at", "for", "with", "is", "are", "was", "were", "be", "been",
        "my", "your", "our", "me", "that", "this", "so", "just", "like", "if", "when", "do",
        "did", "got", "get", "can", "will", "not", "no", "oh", "yeah", "ooh", "ah", "la",
    )
    private val wordRegex = Regex("[\\p{L}\\p{N}']+")
    private const val FORWARD_WINDOW = 8

    fun tokens(text: String): List<String> {
        val out = ArrayList<String>()
        for (m in wordRegex.findAll(text.lowercase())) {
            val word = m.value
            val cjk = word.filter { it.code in 0x3400..0x9FFF }
            if (cjk.isNotEmpty()) {
                for (ch in cjk) out.add(ch.toString())
            } else {
                out.add(word)
            }
        }
        return out
    }

    private fun informative(words: List<String>): List<String> {
        val content = words.filter { it !in stopWords && it.isNotBlank() }
        return if (content.isNotEmpty()) content else words
    }

    private fun lcs(a: List<String>, b: List<String>): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        var prev = IntArray(b.size + 1)
        var cur = IntArray(b.size + 1)
        for (x in a) {
            for (j in b.indices) {
                cur[j + 1] = if (x == b[j]) prev[j] + 1 else maxOf(prev[j + 1], cur[j])
            }
            val tmp = prev
            prev = cur
            cur = tmp
            cur.fill(0)
        }
        return prev[b.size]
    }

    /**
     * @param activeHint 上一次定位到的歌词行；>=0 时只在 [hint, hint + 8] 内找下一句。
     */
    fun match(recognized: String, lyricLines: List<String>, activeHint: Int = -1): RadioLyricMatch? {
        if (recognized.trim().length < 3 || lyricLines.isEmpty()) return null
        val rec = informative(tokens(recognized))
        if (rec.isEmpty()) return null
        val start = if (activeHint in lyricLines.indices) activeHint else 0
        val end = if (activeHint in lyricLines.indices) {
            minOf(lyricLines.lastIndex, activeHint + FORWARD_WINDOW)
        } else {
            lyricLines.lastIndex
        }
        var best: RadioLyricMatch? = null
        for (i in start..end) {
            val line = informative(tokens(lyricLines[i]))
            if (line.isEmpty()) continue
            val matched = lcs(rec, line)
            val denom = minOf(rec.size, line.size)
            if (matched < 2 || denom <= 0) continue
            val ratio = matched.toFloat() / denom
            if (ratio < 0.5f) continue
            val score = matched + ratio
            val cur = best
            if (cur == null || score > cur.score + 1e-4f ||
                (kotlin.math.abs(score - cur.score) <= 1e-4f && i < cur.lineIndex)
            ) {
                best = RadioLyricMatch(i, matched, score)
            }
        }
        return best
    }
}

class RadioLyricsRepository {
    private fun getJson(url: String): String? = runCatching {
        val conn = NetRoute.open(url, NetKind.API).apply {
            connectTimeout = 8_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MyTranscript-Android/0.1 (radio lyrics client)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            BoundedHttp.readText(conn, BoundedHttp.MAX_API_BYTES)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    /** 自动匹配：按「艺人 + 歌名」搜索并返回全部可用版本。 */
    fun fetchVersions(artist: String, title: String): List<RadioLyricsVersion> {
        val url = RadioLyricsRules.searchUrl(artist, title) ?: return emptyList()
        val raw = getJson(url) ?: return emptyList()
        return RadioLyricsRules.parseVersions(raw)
    }

    /** 手动搜索：用户输入关键词换一版歌词。 */
    fun searchVersions(query: String): List<RadioLyricsVersion> {
        val url = RadioLyricsRules.querySearchUrl(query) ?: return emptyList()
        val raw = getJson(url) ?: return emptyList()
        return RadioLyricsRules.parseVersions(raw)
    }

    /** 兼容旧调用：优先同步歌词，否则第一条可用版本。 */
    fun fetch(artist: String, title: String): RadioLyrics? {
        val versions = fetchVersions(artist, title)
        return versions.firstOrNull { it.lyrics.synced }?.lyrics ?: versions.firstOrNull()?.lyrics
    }
}