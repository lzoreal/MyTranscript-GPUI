package com.myt.cover.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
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

    fun decodeStations(raw: String): List<RadioStation> = parseStations(raw)

    /** 外网不可用时的兜底台：全部为可播放的 HTTPS 直播流。 */
    fun fallbackStations(): List<RadioStation> = listOf(
        RadioStation("builtin:groovesalad", "SomaFM Groove Salad", "https://ice1.somafm.com/groovesalad-128-mp3", "music, ambient, electronic", "United States", "San Francisco", codec = "MP3", bitrate = 128, builtin = true),
        RadioStation("builtin:lush", "SomaFM Lush", "https://ice1.somafm.com/lush-128-mp3", "music, chill, vocal", "United States", "San Francisco", codec = "MP3", bitrate = 128, builtin = true),
        RadioStation("builtin:deepspaceone", "SomaFM Deep Space One", "https://ice1.somafm.com/deepspaceone-128-mp3", "music, ambient, space", "United States", "San Francisco", codec = "MP3", bitrate = 128, builtin = true),
        RadioStation("builtin:dronezone", "SomaFM Drone Zone", "https://ice1.somafm.com/dronezone-128-mp3", "music, ambient", "United States", "San Francisco", codec = "MP3", bitrate = 128, builtin = true),
        RadioStation("builtin:radioparadise", "Radio Paradise Main Mix", "https://stream.radioparadise.com/aac-320", "music, eclectic, rock", "United States", "Paradise", codec = "AAC", bitrate = 320, builtin = true),
        RadioStation("builtin:npo1", "NPO Radio 1", "https://icecast.omroep.nl/radio1-bb-mp3", "news, talk, sport", "Netherlands", "Hilversum", codec = "MP3", bitrate = 128, builtin = true),
        RadioStation("builtin:swr3", "SWR3", "https://liveradio.swr.de/sw282p3/swr3/play.mp3", "music, news, pop", "Germany", "Baden-Baden", codec = "MP3", bitrate = 128, builtin = true),
        RadioStation("builtin:dlf", "Deutschlandfunk", "https://st01.sslstream.dlf.de/dlf/01/128/mp3/stream.mp3?aggregator=web", "news, talk, culture", "Germany", "Cologne", codec = "MP3", bitrate = 128, builtin = true),
        RadioStation("builtin:cnr1", "CNR-1 中国之声", "https://lhttp.qtfm.cn/live/15318317/64k.mp3", "news, talk, 新闻", "China", "", codec = "MP3", bitrate = 64, builtin = true),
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
            stations to false
        }.getOrElse {
            val fallback = RadioParsing.fallbackStations().let { list ->
                if (category == "all") list else list.filter { s -> s.matches(category) }.ifEmpty { list }
            }
            fallback to true
        }
    }

    private fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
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
