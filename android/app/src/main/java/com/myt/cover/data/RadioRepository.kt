package com.myt.cover.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URLEncoder

/** 一个网络电台：id、名称、直播流 URL 与展示元数据。 */
data class RadioStation(
    val id: String,
    val name: String,
    val url: String,
    val tags: String = "",
    val country: String = "",
    val city: String = "",
    val favicon: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val homepage: String = "",
    val builtin: Boolean = false,
) {
    fun matches(category: String): Boolean {
        if (category == "all") return true
        val t = "$tags ${name}".lowercase()
        return when (category) {
            "news" -> t.contains("news") || t.contains("新闻") || t.contains("talk")
            "music" -> t.contains("music") || t.contains("jazz") || t.contains("rock") || t.contains("pop") ||
                t.contains("音乐") || t.contains("classical") || t.contains("electronic")
            "talk" -> t.contains("talk") || t.contains("interview") || t.contains("podcast") || t.contains("谈话") ||
                t.contains("culture") || t.contains("documentary")
            else -> true
        }
    }
}

/** 电台 JSON 解析/编码纯逻辑（不碰 Android / 网络），JVM 单测可直接验证。 */
object RadioParsing {

    fun parseStations(raw: String): List<RadioStation> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val array = if (trimmed.startsWith("[")) JSONArray(trimmed) else {
            JSONObject(trimmed).optJSONArray("stations") ?: JSONArray()
        }
        val out = ArrayList<RadioStation>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val url = obj.optString("url_resolved").ifBlank { obj.optString("url") }.trim()
            if (!url.startsWith("https://")) continue
            val name = obj.optString("name").trim().ifBlank { continue }
            val id = obj.optString("stationuuid").ifBlank { "st-${url.hashCode()}" }
            if (!seen.add(url)) continue
            out.add(
                RadioStation(
                    id = id,
                    name = name,
                    url = url,
                    tags = obj.optString("tags").trim(),
                    country = obj.optString("country").trim(),
                    city = obj.optString("city").trim(),
                    favicon = obj.optString("favicon").trim(),
                    codec = obj.optString("codec").trim(),
                    bitrate = obj.optInt("bitrate", 0),
                    homepage = obj.optString("homepage").trim(),
                    builtin = obj.optBoolean("builtin", false),
                )
            )
        }
        return out
    }

    fun encodeStations(stations: List<RadioStation>): String {
        val array = JSONArray()
        stations.forEach { s ->
            array.put(
                JSONObject()
                    .put("stationuuid", s.id)
                    .put("name", s.name)
                    .put("url_resolved", s.url)
                    .put("tags", s.tags)
                    .put("country", s.country)
                    .put("city", s.city)
                    .put("favicon", s.favicon)
                    .put("codec", s.codec)
                    .put("bitrate", s.bitrate)
                    .put("homepage", s.homepage)
                    .put("builtin", s.builtin)
            )
        }
        return array.toString()
    }

    /** 校验电台主页链接：只接受 http/https，拒绝空串、空白与控制字符，避免把非法值交给系统 Intent。 */
    fun homepageUrl(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() || it.code < 0x20 }) return null
        val lower = t.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        val rest = t.substringAfter("://")
        val host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (host.isBlank() || host.startsWith(":") || host.startsWith("@")) return null
        return t
    }

    fun decodeStations(raw: String): List<RadioStation> = parseStations(raw)

    /** 内置台合并：在线目录保留原条目，再按主页/台名去重补入缺失的内置台，保证可适配节目单的电台始终在场。 */
    fun mergeStations(primary: List<RadioStation>, extras: List<RadioStation>, category: String = "all"): List<RadioStation> {
        val out = primary.toMutableList()
        val keys = HashSet<String>()
        primary.forEach { keys.addAll(stationKeys(it)) }
        extras.filter { category == "all" || it.matches(category) }.forEach { s ->
            val k = stationKeys(s)
            if (k.none { it in keys }) {
                out.add(s)
                keys.addAll(k)
            }
        }
        return out
    }

    private fun stationKeys(s: RadioStation): List<String> {
        val list = ArrayList<String>(2)
        val home = s.homepage.trim().lowercase()
            .removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')
        if (home.isNotBlank()) list.add("home:$home")
        val name = s.name.trim().lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        if (name.isNotBlank()) list.add("name:$name")
        return list
    }

    /** 外网不可用时的兜底台：全部为可播放的 HTTPS 直播流。 */
    fun fallbackStations(): List<RadioStation> = listOf(
        RadioStation("builtin:groovesalad", "SomaFM Groove Salad", "https://ice1.somafm.com/groovesalad-128-mp3", "music, ambient, electronic", "United States", "San Francisco", codec = "MP3", bitrate = 128, homepage = "https://somafm.com/groovesalad/", builtin = true),
        RadioStation("builtin:lush", "SomaFM Lush", "https://ice1.somafm.com/lush-128-mp3", "music, chill, vocal", "United States", "San Francisco", codec = "MP3", bitrate = 128, homepage = "https://somafm.com/lush/", builtin = true),
        RadioStation("builtin:deepspaceone", "SomaFM Deep Space One", "https://ice1.somafm.com/deepspaceone-128-mp3", "music, ambient, space", "United States", "San Francisco", codec = "MP3", bitrate = 128, homepage = "https://somafm.com/deepspaceone/", builtin = true),
        RadioStation("builtin:dronezone", "SomaFM Drone Zone", "https://ice1.somafm.com/dronezone-128-mp3", "music, ambient", "United States", "San Francisco", codec = "MP3", bitrate = 128, homepage = "https://somafm.com/dronezone/", builtin = true),
        RadioStation("builtin:radioparadise", "Radio Paradise Main Mix", "https://stream.radioparadise.com/aac-320", "music, eclectic, rock", "United States", "Paradise", codec = "AAC", bitrate = 320, homepage = "https://radioparadise.com/", builtin = true),
        RadioStation("builtin:npo1", "NPO Radio 1", "https://icecast.omroep.nl/radio1-bb-mp3", "news, talk, sport", "Netherlands", "Hilversum", codec = "MP3", bitrate = 128, homepage = "https://www.nporadio1.nl/", builtin = true),
        RadioStation("builtin:swr3", "SWR3", "https://liveradio.swr.de/sw282p3/swr3/play.mp3", "music, news, pop", "Germany", "Baden-Baden", codec = "MP3", bitrate = 128, homepage = "https://www.swr3.de/", builtin = true),
        RadioStation("builtin:dlf", "Deutschlandfunk", "https://st01.sslstream.dlf.de/dlf/01/128/mp3/stream.mp3?aggregator=web", "news, talk, culture", "Germany", "Cologne", codec = "MP3", bitrate = 128, homepage = "https://www.deutschlandfunk.de/", builtin = true),
        RadioStation("builtin:npo3fm", "NPO 3FM", "https://icecast.omroep.nl/3fm-bb-mp3", "music, pop, news", "Netherlands", "Hilversum", codec = "MP3", bitrate = 128, homepage = "https://www.npo3fm.nl/", builtin = true),
        RadioStation("builtin:npo_klassiek", "NPO Klassiek", "https://icecast.omroep.nl/radio4-bb-mp3", "music, classical", "Netherlands", "Hilversum", codec = "MP3", bitrate = 128, homepage = "https://www.npoklassiek.nl/", builtin = true),
        RadioStation("builtin:dlf_kultur", "Deutschlandfunk Kultur", "https://st02.sslstream.dlf.de/dlf/02/128/mp3/stream.mp3", "news, talk, culture", "Germany", "Berlin", codec = "MP3", bitrate = 128, homepage = "https://www.deutschlandfunkkultur.de/", builtin = true),
        RadioStation("builtin:sr_p1", "Sveriges Radio P1", "https://www.sverigesradio.se/topsy/direkt/srapi/132.mp3", "news, talk, culture", "Sweden", "Stockholm", codec = "MP3", bitrate = 96, homepage = "https://www.sverigesradio.se/kanaler/p1", builtin = true),
        RadioStation("builtin:sr_p2", "Sveriges Radio P2", "https://www.sverigesradio.se/topsy/direkt/srapi/163.mp3", "music, classical, culture", "Sweden", "Stockholm", codec = "MP3", bitrate = 96, homepage = "https://www.sverigesradio.se/kanaler/p2", builtin = true),
        RadioStation("builtin:sr_p3", "Sveriges Radio P3", "https://www.sverigesradio.se/topsy/direkt/srapi/164.mp3", "music, pop, news", "Sweden", "Stockholm", codec = "MP3", bitrate = 96, homepage = "https://www.sverigesradio.se/kanaler/p3", builtin = true),
        RadioStation("builtin:sr_p4_stockholm", "Sveriges Radio P4 Stockholm", "https://www.sverigesradio.se/topsy/direkt/srapi/701.mp3", "news, local, talk", "Sweden", "Stockholm", codec = "MP3", bitrate = 96, homepage = "https://www.sverigesradio.se/nyheter/p4-stockholm", builtin = true),
        RadioStation("builtin:cnr1", "CNR-1 中国之声", "https://lhttp.qtfm.cn/live/15318317/64k.mp3", "news, talk, 新闻", "China", "", codec = "MP3", bitrate = 64, homepage = "https://www.cnr.cn/", builtin = true),
        RadioStation("builtin:worldnews", "国际新闻", "https://lhttp.qtfm.cn/live/20500172/64k.mp3", "news, talk, 新闻", "China", "", codec = "MP3", bitrate = 64, builtin = true),
    )
}

/** 在线电台目录（radio-browser），失败回退内置 HTTPS 直播流。 */
class RadioRepository {

    fun fetch(category: String): Pair<List<RadioStation>, Boolean> {
        val tag = when (category) {
            "news" -> "news"
            "music" -> "music"
            "talk" -> "talk"
            else -> null
        }
        return runCatching {
            val query = buildString {
                append("https://de1.api.radio-browser.info/json/stations/search?limit=24")
                append("&hidebroken=true&is_https=true&order=clickcount&reverse=true")
                if (tag != null) append("&tag=").append(URLEncoder.encode(tag, "UTF-8"))
            }
            val raw = get(query)
            val stations = RadioParsing.parseStations(raw)
            if (stations.isEmpty()) throw IOException("目录为空")
            RadioParsing.mergeStations(stations, RadioParsing.fallbackStations(), category) to false
        }.getOrElse {
            val fallback = RadioParsing.fallbackStations().let { list ->
                if (category == "all") list else list.filter { s -> s.matches(category) }.ifEmpty { list }
            }
            fallback to true
        }
    }

    private fun get(url: String): String {
        val conn = NetRoute.open(url, NetKind.CATALOG).apply {
            connectTimeout = 12_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MyTranscript-Android/0.1")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
