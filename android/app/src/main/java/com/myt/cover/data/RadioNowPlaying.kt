package com.myt.cover.data

import org.json.JSONObject
import java.io.IOException

/** 电台「正在播放」的额外元数据来源（与节目单不同，只描述此刻在播的曲目/节目）。 */
enum class RadioNowPlayingProvider(val label: String) {
    SOMAFM("SomaFM"),
    RADIO_PARADISE("Radio Paradise"),
    SR("Sveriges Radio"),
    NONE(""),
}

/** 当前正在播放的曲目/节目：title 必填，artist/album/coverUrl 视数据源而定。 */
data class RadioNowPlaying(
    val stationId: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val coverUrl: String = "",
    val source: String = "",
    val raw: String = "",
    val fetchedAt: Long = 0L,
) {
    /** 副标题行：艺人 · 专辑（去重后拼接）。 */
    val secondary: String
        get() = listOf(artist, album)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" · ")
}

/** ICY StreamTitle 解析、台方 now_playing API 解析与合并规则（纯逻辑，JVM 单测直接覆盖）。 */
object RadioNowPlayingRules {

    private val SEPARATOR = Regex("\\s+[-–—]\\s+")
    private val VON = Regex("^(.{2,100}?)\\s+von\\s+(.{2,100})$", RegexOption.IGNORE_CASE)

    fun providerFor(station: RadioStation): RadioNowPlayingProvider {
        val hay = "${station.id} ${station.name} ${station.homepage} ${station.url}".lowercase()
        return when {
            hay.contains("somafm") -> RadioNowPlayingProvider.SOMAFM
            hay.contains("radioparadise") || hay.contains("radio paradise") -> RadioNowPlayingProvider.RADIO_PARADISE
            srChannelId(station) != null -> RadioNowPlayingProvider.SR
            else -> RadioNowPlayingProvider.NONE
        }
    }

    /** 是否有台方实时曲目来源：内置 3 个官方 API，或目录元数据带 now_playing 配置。 */
    fun supports(station: RadioStation): Boolean =
        providerFor(station) != RadioNowPlayingProvider.NONE || station.nowPlayingConfig.isNotBlank()

    fun pollIntervalMs(station: RadioStation): Long? =
        RadioNowPlayingConfigRules.pollIntervalMs(station.nowPlayingConfig)

    /**
     * SomaFM 频道 id：优先取内置 id / URL/主页里的挂载名，其次按常见台名归一化。
     * 频道 id 本身可能以数字结尾（sf1033 / groovesalad2），只有在 `.pls` 紧邻数字后缀（如 groovesalad2256.pls）时才剥离码率。
     */
    fun somafmChannelId(station: RadioStation): String? {
        if (providerFor(station) != RadioNowPlayingProvider.SOMAFM) return null
        val explicit = when {
            station.id.startsWith("builtin:somafm:") -> station.id.removePrefix("builtin:somafm:")
            station.id in SOMAFM_LEGACY_BUILTIN_IDS -> station.id.removePrefix("builtin:")
            else -> ""
        }
        if (explicit.isNotBlank() && Regex("[a-z0-9_]+").matches(explicit)) return explicit
        val hay = listOf(station.url, station.homepage).joinToString(" ").lowercase()
        val match = Regex("somafm\\.com/([a-z0-9_]+)").find(hay)
        if (match != null) {
            var id = match.groupValues[1]
            val after = hay.substring(match.range.last + 1)
            if (after.startsWith(".pls")) {
                for (bitrate in listOf("320", "256", "128", "64", "32")) {
                    if (id.endsWith(bitrate) && id.length > bitrate.length) {
                        id = id.removeSuffix(bitrate)
                        break
                    }
                }
            }
            if (id.isNotBlank()) return id
        }
        val name = station.name.lowercase()
            .replace("somafm", " ")
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        val compact = name.replace(" ", "")
        if (compact.isNotBlank()) return compact
        return null
    }

    private val SOMAFM_LEGACY_BUILTIN_IDS = setOf(
        "builtin:groovesalad",
        "builtin:lush",
        "builtin:deepspaceone",
        "builtin:dronezone",
    )

    /** Radio Paradise 频道号：主混音 0，其余按名称/流地址映射。 */
    fun radioParadiseChannel(station: RadioStation): Int? {
        if (providerFor(station) != RadioNowPlayingProvider.RADIO_PARADISE) return null
        val hay = "${station.name} ${station.url} ${station.homepage}".lowercase()
        return when {
            hay.contains("mellow") -> 1
            hay.contains("rock") -> 2
            hay.contains("global") -> 3
            else -> 0
        }
    }

    /** Sveriges Radio 频道 id（官方 API 的 channelid）。 */
    fun srChannelId(station: RadioStation): Int? {
        val hay = "${station.id} ${station.name} ${station.url} ${station.homepage}".lowercase()
        Regex("srapi/(\\d+)").find(hay)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return when {
            hay.contains("builtin:sr_p1") || hay.contains("sverigesradio.se/kanaler/p1") ||
                hay.contains("sveriges radio p1") || Regex("\\bsr p1\\b").containsMatchIn(hay) -> 132
            hay.contains("builtin:sr_p2") || hay.contains("sverigesradio.se/kanaler/p2") ||
                hay.contains("sveriges radio p2") || Regex("\\bsr p2\\b").containsMatchIn(hay) -> 163
            hay.contains("builtin:sr_p3") || hay.contains("sverigesradio.se/kanaler/p3") ||
                hay.contains("sveriges radio p3") || Regex("\\bsr p3\\b").containsMatchIn(hay) -> 164
            hay.contains("builtin:sr_p4") || hay.contains("p4-stockholm") ||
                hay.contains("sveriges radio p4 stockholm") || Regex("\\bsr p4\\b").containsMatchIn(hay) -> 701
            else -> null
        }
    }

    /** 清理 StreamTitle 里的控制字符、首尾成对引号与多余空白。 */
    fun cleanText(raw: String): String {
        val text = raw
            .replace('\u0000', ' ')
            .replace(Regex("[\\p{Cntrl}&&[^\\n\\t]]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return unwrapQuotes(text)
    }

    private fun unwrapQuotes(text: String): String {
        if (text.length < 2) return text
        val pair = text.first() to text.last()
        return if (pair == '"' to '"' || pair == '\'' to '\'' || pair == '“' to '”' || pair == '‘' to '’') {
            text.substring(1, text.length - 1).trim()
        } else {
            text
        }
    }

    /** 去掉 NPO 等台在 StreamTitle 前拼的「台名 - 」前缀；返回清理后的文本与是否命中过前缀。 */
    fun stripStationPrefix(raw: String, stationName: String): Pair<String, Boolean> {
        val text = cleanText(raw)
        val names = listOf(
            cleanText(stationName),
            cleanText(stationName).replace(Regex("\\([^)]*\\)"), " ").replace(Regex("\\s+"), " ").trim(),
        ).filter { it.length >= 2 }.distinct()
        for (name in names) {
            if (!text.startsWith(name, ignoreCase = true)) continue
            var rest = text.substring(name.length).trimStart()
            if (rest.startsWith("-") || rest.startsWith("–") || rest.startsWith("—") ||
                rest.startsWith(":") || rest.startsWith("|")
            ) {
                rest = rest.drop(1).trimStart()
                return rest to true
            }
        }
        return text to false
    }

    data class TrackParts(val title: String, val artist: String = "")

    /** 从「Artist - Title」「Title von Artist」等常见 StreamTitle 格式拆出标题与艺人；不确定时保留整段。 */
    fun parseTrackParts(raw: String, hadStationPrefix: Boolean = false): TrackParts {
        val text = cleanText(raw)
        if (text.isBlank()) return TrackParts("")
        val von = VON.matchEntire(text)
        if (von != null) {
            return TrackParts(cleanText(von.groupValues[1]), cleanText(von.groupValues[2]))
        }
        val seps = SEPARATOR.findAll(text).toList()
        if (seps.size == 1 && !hadStationPrefix) {
            val m = seps.first()
            val left = cleanText(text.substring(0, m.range.first))
            val right = cleanText(text.substring(m.range.last + 1))
            if (left.length in 2..90 && right.length in 2..120) {
                return TrackParts(title = right, artist = left)
            }
        }
        return TrackParts(title = cleanText(text))
    }

    /** 把 ICY StreamTitle 转成可展示的正在播放；为空/仅台名/无法识别时返回 null。 */
    fun fromIcy(
        station: RadioStation,
        mediaTitle: String?,
        nowMs: Long = 0L,
    ): RadioNowPlaying? {
        val raw = cleanText(mediaTitle.orEmpty())
        if (raw.isBlank()) return null
        val (clean, hadPrefix) = stripStationPrefix(raw, station.name)
        val stationClean = cleanText(station.name)
        if (clean.isBlank() || clean.equals(stationClean, ignoreCase = true)) return null
        if (hadPrefix && clean.isBlank()) return null
        val parts = parseTrackParts(clean, hadPrefix)
        if (parts.title.isBlank() || parts.title.equals(stationClean, ignoreCase = true)) return null
        return RadioNowPlaying(
            stationId = station.id,
            title = parts.title.take(160),
            artist = parts.artist.take(120),
            source = "ICY 流内元数据",
            raw = raw,
            fetchedAt = nowMs,
        )
    }

    private val TRACK_PUNCT = Regex("[^\\p{L}\\p{N}]+")

    private fun trackText(raw: String): String = cleanText(raw).lowercase().replace(TRACK_PUNCT, "")

    /** 两条在播元数据是否描述同一首歌：标题归一后相同，艺人相同或一方暂缺/包含另一方。 */
    fun sameTrack(a: RadioNowPlaying, b: RadioNowPlaying): Boolean {
        val ta = trackText(a.title)
        val tb = trackText(b.title)
        if (ta.isEmpty() || ta != tb) return false
        val aa = trackText(a.artist)
        val ba = trackText(b.artist)
        return aa == ba || aa.isEmpty() || ba.isEmpty() || aa.contains(ba) || ba.contains(aa)
    }

    private fun earliestAnchor(a: Long, b: Long): Long = listOf(a, b).filter { it > 0L }.minOrNull() ?: 0L

    /**
     * 同一首歌被重复观测（轮询刷新 / ICY 再次回调 / API 与 ICY 合并）时保留最早的首次观测时刻，
     * 让歌词时间基准稳定前进；只有换歌或换台才采用新的观测时间。
     */
    fun withAnchor(previous: RadioNowPlaying?, incoming: RadioNowPlaying?): RadioNowPlaying? {
        if (incoming == null) return null
        if (previous == null || previous.stationId != incoming.stationId || !sameTrack(previous, incoming)) {
            return incoming
        }
        return incoming.copy(fetchedAt = earliestAnchor(previous.fetchedAt, incoming.fetchedAt))
    }

    /** 台方 API 与 ICY 合并：API 有结构化标题/专辑/封面时优先，ICY 只补缺失的艺人。 */
    fun merge(api: RadioNowPlaying?, icy: RadioNowPlaying?): RadioNowPlaying? {
        if (api == null) return icy
        if (icy == null) return api
        val same = sameTrack(api, icy)
        val anchor = if (same) earliestAnchor(api.fetchedAt, icy.fetchedAt) else api.fetchedAt.takeIf { it > 0L } ?: icy.fetchedAt
        return api.copy(
            artist = api.artist.ifBlank { icy.artist },
            raw = api.raw.ifBlank { icy.raw },
            fetchedAt = anchor,
        )
    }

    fun isHttpsUrl(raw: String): Boolean {
        val t = raw.trim()
        if (!t.startsWith("https://") || t.length <= 8) return false
        return t.none { it.isWhitespace() || it.code < 0x20 }
    }

    /** SomaFM 官方 channels.json：`channels[].lastPlaying`（Artist - Title）+ 台标图。 */
    fun parseSomaFm(raw: String, channelId: String, stationId: String, nowMs: Long = 0L): RadioNowPlaying? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val channels = root.optJSONArray("channels") ?: return null
        val target = channelId.trim().lowercase()
        for (i in 0 until channels.length()) {
            val o = channels.optJSONObject(i) ?: continue
            if (o.optString("id").trim().lowercase() != target) continue
            val last = cleanText(o.optString("lastPlaying"))
            if (last.isBlank()) return null
            val parts = parseTrackParts(last, hadStationPrefix = false)
            if (parts.title.isBlank()) return null
            val cover = listOf("largeimage", "image")
                .map { o.optString(it).trim() }
                .firstOrNull { isHttpsUrl(it) }
                .orEmpty()
            return RadioNowPlaying(
                stationId = stationId,
                title = parts.title.take(160),
                artist = parts.artist.take(120),
                coverUrl = cover,
                source = RadioNowPlayingProvider.SOMAFM.label,
                raw = last,
                fetchedAt = nowMs,
            )
        }
        return null
    }

    /** Radio Paradise 官方 now_playing：artist/title/album/cover。 */
    fun parseRadioParadise(raw: String, stationId: String, nowMs: Long = 0L): RadioNowPlaying? {
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val title = cleanText(o.optString("title"))
        if (title.isBlank()) return null
        val artist = cleanText(o.optString("artist"))
        val album = cleanText(o.optString("album"))
        val cover = listOf("cover", "cover_med", "cover_small")
            .map { o.optString(it).trim() }
            .firstOrNull { isHttpsUrl(it) }
            .orEmpty()
        return RadioNowPlaying(
            stationId = stationId,
            title = title.take(160),
            artist = artist.take(120),
            album = album.take(120),
            coverUrl = cover,
            source = RadioNowPlayingProvider.RADIO_PARADISE.label,
            raw = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" - "),
            fetchedAt = nowMs,
        )
    }

    /** Sveriges Radio 官方 playlists/rightnow：只取当前 `song`，不把 `previoussong` 当作正在播放。 */
    fun parseSrRightNow(raw: String, stationId: String, nowMs: Long = 0L): RadioNowPlaying? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val playlist = root.optJSONObject("playlist") ?: return null
        val song = playlist.optJSONObject("song") ?: return null
        val title = cleanText(song.optString("title"))
        if (title.isBlank()) return null
        val artist = cleanText(song.optString("artist").ifBlank { song.optString("composer") })
        val album = cleanText(song.optString("albumname"))
        return RadioNowPlaying(
            stationId = stationId,
            title = title.take(160),
            artist = artist.take(120),
            album = album.take(120),
            source = RadioNowPlayingProvider.SR.label,
            raw = cleanText(song.optString("description")),
            fetchedAt = nowMs,
        )
    }
}

/** 台方 now-playing API 仓库：目录 now_playing 配置优先，内置 SomaFM / Radio Paradise / Sveriges Radio 兜底；失败返回 null。 */
class RadioNowPlayingRepository {
    private data class PreparedCache(
        val prepared: NowPlayingPrepared,
        val fetchedAt: Long,
        val ttlMs: Long,
    )

    private val preparedCache = java.util.concurrent.ConcurrentHashMap<String, PreparedCache>()

    fun fetch(station: RadioStation, nowMs: Long = System.currentTimeMillis()): RadioNowPlaying? {
        if (station.nowPlayingConfig.isNotBlank()) {
            val config = RadioNowPlayingConfigRules.parseConfig(station.nowPlayingConfig)
            if (config != null) {
                val configured = runCatching { fetchConfigured(station, config, nowMs) }.getOrNull()
                if (configured != null) return configured
                // 配置存在但当前没有有效曲目时不伪造；仅当同时命中内置源时继续走内置兜底。
                if (RadioNowPlayingRules.providerFor(station) == RadioNowPlayingProvider.NONE) return null
            }
        }
        return when (RadioNowPlayingRules.providerFor(station)) {
            RadioNowPlayingProvider.SOMAFM -> {
                val channel = RadioNowPlayingRules.somafmChannelId(station) ?: return null
                runCatching {
                    RadioNowPlayingRules.parseSomaFm(
                        execute(NowPlayingRequest("GET", "https://api.somafm.com/channels.json", emptyMap(), null)),
                        channel,
                        station.id,
                        nowMs,
                    )
                }.getOrNull()
            }
            RadioNowPlayingProvider.RADIO_PARADISE -> {
                val channel = RadioNowPlayingRules.radioParadiseChannel(station) ?: 0
                runCatching {
                    RadioNowPlayingRules.parseRadioParadise(
                        execute(NowPlayingRequest("GET", "https://api.radioparadise.com/api/now_playing?chan=$channel", emptyMap(), null)),
                        station.id,
                        nowMs,
                    )
                }.getOrNull()
            }
            RadioNowPlayingProvider.SR -> {
                val channel = RadioNowPlayingRules.srChannelId(station) ?: return null
                runCatching {
                    RadioNowPlayingRules.parseSrRightNow(
                        execute(NowPlayingRequest("GET", "https://api.sr.se/api/v2/playlists/rightnow?channelid=$channel&format=json", emptyMap(), null)),
                        station.id,
                        nowMs,
                    )
                }.getOrNull()
            }
            RadioNowPlayingProvider.NONE -> null
        }
    }

    private fun fetchConfigured(station: RadioStation, config: JSONObject, nowMs: Long): RadioNowPlaying? {
        var vars: Map<String, String> = emptyMap()
        val prepare = config.optJSONObject("prepare")
        if (prepare != null) {
            val ttlMs = RadioNowPlayingConfigRules.prepareTtlMs(prepare)
            val cached = preparedCache[station.id]
            val reusable = cached != null &&
                nowMs - cached.fetchedAt in 0 until cached.ttlMs &&
                (cached.prepared.expiresAtMs == null || nowMs < cached.prepared.expiresAtMs)
            val prepared = if (reusable && cached != null) {
                cached.prepared
            } else {
                val prepReq = RadioNowPlayingConfigRules.buildRequest(prepare, emptyMap(), nowMs)
                val raw = execute(prepReq)
                val parsed = RadioNowPlayingConfigRules.parsePrepared(prepare, raw, nowMs)
                if (parsed.vars.isNotEmpty() || prepare.optJSONObject("extract") == null) {
                    preparedCache[station.id] = PreparedCache(parsed, nowMs, ttlMs)
                }
                parsed
            }
            if (prepared.vars.isEmpty() && prepare.optJSONObject("extract") != null) return null
            vars = prepared.vars
        }
        val request = RadioNowPlayingConfigRules.buildRequest(config, vars, nowMs)
        val raw = execute(request)
        return RadioNowPlayingConfigRules.parseResponse(
            config = config,
            raw = raw,
            stationId = station.id,
            nowMs = nowMs,
            source = sourceLabel(station),
            vars = vars,
            requestUrl = request.url,
        )
    }

    private fun sourceLabel(station: RadioStation): String {
        val type = station.metaType.trim().lowercase()
        return when (type) {
            "ajmide" -> "阿基米德"
            "triton" -> "Triton"
            "bbc" -> "BBC"
            "kbs" -> "KBS"
            "iheart" -> "iHeart"
            "rte" -> "RTÉ"
            "azuracast" -> "AzuraCast"
            "apple" -> "Apple Music"
            "global" -> "Global Player"
            "" -> "电台实时元数据"
            else -> station.metaType.trim()
        }
    }

    private fun execute(request: NowPlayingRequest): String {
        val bytes = request.body?.toByteArray(Charsets.UTF_8)
        val conn = NetRoute.open(request.url, NetKind.API).apply {
            connectTimeout = 10_000
            readTimeout = 14_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) MyTranscript-Android/0.1")
            setRequestProperty("Accept", "application/json,application/xml,text/xml,text/html;q=0.9,*/*;q=0.8")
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
}