package com.myt.cover.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * 电台目录的内置台与可信外部源解析（纯逻辑，JVM 单测直接覆盖）：
 * - 核心公共电台 13 个（原有 SWR3 / NPO / DLF / Sveriges Radio / CNR 等，保留官方节目单适配）；
 * - SomaFM 官方 channels.json 全 51 个频道（离线静态种子 + 在线刷新同源解析）；
 * - deroverda/recommended-radio-streams（GitHub，CC0-1.0）M3U 播放列表与 16 个分类标签；
 * - COOL Radio 公开聚合目录 radio_public.json（优先取 HTTPS，缺失时回退 HTTP 直播流，按已有去重规则合并）。
 */
object RadioCatalogSources {

    const val DEROVERDA_BASE_PATH = "gh/deroverda/recommended-radio-streams@main/playlists/"

    val DEROVERDA_GENRE_SLUGS = listOf(
        "ambient-lo-fi-chill",
        "campus-public-radio",
        "christmas-holiday",
        "classical-opera",
        "decades-oldies-nostalgia",
        "electronic",
        "experimental-nerdy-scanners",
        "funk-soul-hip-hop-disco",
        "global-independent-online-communities",
        "jazz-blues",
        "metal-heavy",
        "news-spoken-word",
        "reggae-dub",
        "rock-indie-alternative-country-folk",
        "video-game-chiptune-soundtracks",
        "world-regional",
    )

    /** 核心内置台（不含 SomaFM，避免与下方全频段清单重复）。 */
    fun coreStations(): List<RadioStation> = listOf(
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

    /** 51 个 SomaFM 官方频道的紧凑元数据种子（id/title/genre），用于离线兜底；在线 channels.json 用同一解析器。 */
    private const val SOMAFM_SEED_JSON = """[{"id":"beatblender","title":"Beat Blender","genre":"electronic"},{"id":"brfm","title":"Black Rock FM","genre":"eclectic"},{"id":"bootliquor","title":"Boot Liquor","genre":"americana"},{"id":"bossa","title":"Bossa Beyond","genre":"bossanova|world"},{"id":"chillits","title":"Chillits Radio","genre":"chill|live"},{"id":"christmas","title":"Christmas Lounge","genre":"holiday"},{"id":"xmasrocks","title":"Christmas Rocks!","genre":"holiday"},{"id":"cliqhop","title":"cliqhop idm","genre":"electronic"},{"id":"covers","title":"Covers","genre":"eclectic"},{"id":"darkzone","title":"The Dark Zone","genre":"ambient"},{"id":"deepspaceone","title":"Deep Space One","genre":"ambient"},{"id":"defcon","title":"DEF CON Radio","genre":"electronic|specials"},{"id":"deptstore","title":"Department Store Christmas","genre":"holiday"},{"id":"digitalis","title":"Digitalis","genre":"electronic|alternative"},{"id":"doomed","title":"Doomed","genre":"ambient|industrial"},{"id":"dronezone","title":"Drone Zone","genre":"ambient"},{"id":"dz2","title":"Drone Zone 2","genre":"ambient"},{"id":"dubstep","title":"Dub Step Beyond","genre":"electronic"},{"id":"fluid","title":"Fluid","genre":"electronic|hiphop"},{"id":"folkfwd","title":"Folk Forward","genre":"folk|alternative"},{"id":"groovesalad","title":"Groove Salad","genre":"ambient|electronic"},{"id":"groovesalad2","title":"Groove Salad 2","genre":"ambient|electronic"},{"id":"gsclassic","title":"Groove Salad Classic","genre":"ambient|electronic"},{"id":"reggae","title":"Heavyweight Reggae","genre":"reggae"},{"id":"illstreet","title":"Illinois Street Lounge","genre":"lounge"},{"id":"insound","title":"The In-Sound","genre":"oldies"},{"id":"indiepop","title":"Indie Pop Rocks!","genre":"alternative|rock"},{"id":"jollysoul","title":"Jolly Ol' Soul","genre":"holiday"},{"id":"seventies","title":"Left Coast 70s","genre":"70s|rock"},{"id":"lush","title":"Lush","genre":"electronic"},{"id":"metal","title":"Metal Detector","genre":"metal"},{"id":"missioncontrol","title":"Mission Control","genre":"ambient|electronic"},{"id":"n5md","title":"n5MD Radio","genre":"specials"},{"id":"poptron","title":"PopTron","genre":"alternative"},{"id":"secretagent","title":"Secret Agent","genre":"lounge"},{"id":"7soul","title":"Seven Inch Soul","genre":"oldies"},{"id":"sf1033","title":"SF 10-33","genre":"ambient|news"},{"id":"sfinsf","title":"SF in SF","genre":"spoken"},{"id":"scanner","title":"SF Police Scanner","genre":"live|news"},{"id":"live","title":"SomaFM Live","genre":"live|specials"},{"id":"specials","title":"SomaFM Specials","genre":"specials"},{"id":"sonicuniverse","title":"Sonic Universe","genre":"jazz"},{"id":"spacestation","title":"Space Station Soma","genre":"electronic"},{"id":"suburbsofgoa","title":"Suburbs of Goa","genre":"world"},{"id":"synphaera","title":"Synphaera Radio","genre":"ambient|electronic"},{"id":"thistle","title":"ThistleRadio","genre":"celtic|world"},{"id":"tikitime","title":"Tiki Time","genre":"tiki|world"},{"id":"thetrip","title":"The Trip","genre":"electronic"},{"id":"u80s","title":"Underground 80s","genre":"alternative|electronic"},{"id":"vaporwaves","title":"Vaporwaves","genre":"electronic"},{"id":"xmasinfrisko","title":"Xmas in Frisko","genre":"holiday"}]"""

    /** 保留旧版内置台 id，保证收藏与现有单测稳定。 */
    private val SOMAFM_LEGACY_IDS = mapOf(
        "groovesalad" to "builtin:groovesalad",
        "lush" to "builtin:lush",
        "deepspaceone" to "builtin:deepspaceone",
        "dronezone" to "builtin:dronezone",
    )

    private val MUSIC_TOKENS = setOf(
        "music", "jazz", "rock", "pop", "classical", "electronic", "ambient", "chill", "idm",
        "industrial", "dubstep", "metal", "alternative", "indie", "folk", "funk", "soul",
        "hiphop", "hip-hop", "hip hop", "disco", "reggae", "lounge", "oldies", "holiday",
        "christmas", "eclectic", "americana", "bossa", "bossanova", "world", "celtic", "tiki",
        "70s", "80s", "90s", "specials",
    )

    private val DEROVERDA_GENRE_TAGS = mapOf(
        "news-spoken-word" to "news, talk, spoken word",
        "campus-public-radio" to "talk, news, culture, public radio",
        "jazz-blues" to "music, jazz, blues",
        "classical-opera" to "music, classical, opera",
        "electronic" to "music, electronic",
        "ambient-lo-fi-chill" to "music, ambient, lo-fi, chill",
        "rock-indie-alternative-country-folk" to "music, rock, indie, alternative, country, folk",
        "world-regional" to "music, world, regional",
        "experimental-nerdy-scanners" to "music, experimental",
        "funk-soul-hip-hop-disco" to "music, funk, soul, hip hop, disco",
        "metal-heavy" to "music, metal, heavy",
        "reggae-dub" to "music, reggae, dub",
        "video-game-chiptune-soundtracks" to "music, chiptune, soundtrack",
        "decades-oldies-nostalgia" to "music, oldies, decades",
        "christmas-holiday" to "music, holiday, christmas",
        "global-independent-online-communities" to "music, independent, community",
    )

    /** 离线兜底目录：核心公共台 + SomaFM 全 51 频道。 */
    fun fallbackStations(): List<RadioStation> = coreStations() + somaFmStations()

    /** 从 channels.json（或同结构的种子数组）解析 SomaFM 全频道；直播流统一取官方 128k MP3 直达地址。 */
    fun parseSomaFmStations(raw: String): List<RadioStation> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val array = if (trimmed.startsWith("[")) {
            runCatching { JSONArray(trimmed) }.getOrNull()
        } else {
            runCatching { JSONObject(trimmed).optJSONArray("channels") }.getOrNull()
        } ?: return emptyList()
        val out = ArrayList<RadioStation>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val station = somaFmStation(o) ?: continue
            if (seen.add(station.url)) out.add(station)
        }
        return out
    }

    fun somaFmStations(): List<RadioStation> = parseSomaFmStations(SOMAFM_SEED_JSON)

    private fun somaFmStation(o: JSONObject): RadioStation? {
        val id = o.optString("id").trim().lowercase(Locale.ROOT)
        if (id.isEmpty() || !Regex("[a-z0-9_]+").matches(id)) return null
        val title = cleanText(o.optString("title")).ifBlank { id }
        val genre = o.optString("genre").trim()
        val stationId = SOMAFM_LEGACY_IDS[id] ?: "builtin:somafm:$id"
        val image = o.optString("image").trim()
        val favicon = if (isSafeHttpsUrl(image)) image else "https://api.somafm.com/logos/120/${id}120.png"
        return RadioStation(
            id = stationId,
            name = "SomaFM $title",
            url = "https://ice1.somafm.com/$id-128-mp3",
            tags = somaFmTags(genre),
            country = "United States",
            city = "San Francisco",
            favicon = favicon,
            codec = "MP3",
            bitrate = 128,
            homepage = "https://somafm.com/$id/",
            builtin = true,
        )
    }

    /** SomaFM genre（如 ambient|electronic / live|news / spoken）转成 App 三分类可匹配的 tags。 */
    fun somaFmTags(genre: String): String {
        val tokens = genre.split('|', ';', ',')
            .map { cleanText(it) }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }
        val lower = tokens.map { it.lowercase(Locale.ROOT) }
        val out = tokens.toMutableList()
        val hasNews = "news" in lower
        val hasTalk = "spoken" in lower || "talk" in lower || "culture" in lower || "documentary" in lower
        val hasMusic = lower.any { it in MUSIC_TOKENS }
        if (hasNews) out.add("news")
        if (hasTalk) out.add("talk")
        if (hasMusic || (!hasNews && !hasTalk)) out.add("music")
        return out.distinctBy { it.lowercase(Locale.ROOT) }.joinToString(", ")
    }

    private val COOLTV_MUSIC_HINT = Regex(
        "音乐|流行|摇滚|爵士|电子|舞曲|古典|轻音乐|氛围|世界|怀旧|节日|乡村|嘻哈|说唱|节奏布鲁斯|另类|独立|拉丁|泰语|儿童|金曲"
    )

    /** 解析 COOL Radio 公开聚合目录（顶层 data[]）：台名、优先 HTTPS 否则 HTTP 的直播流、台标与分类 tags，保持离线可用。 */
    fun parseCoolTvStations(raw: String): List<RadioStation> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val data = runCatching { JSONObject(trimmed).optJSONArray("data") }.getOrNull() ?: return emptyList()
        val out = ArrayList<RadioStation>(data.length())
        val seen = HashSet<String>()
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val name = cleanText(o.optString("name")).take(120)
            if (name.isBlank()) continue
            val validStreams = o.optString("stream_url")
                .split(';')
                .map { resolveCoolTvStream(it) }
                .filter { it.isNotEmpty() }
                .distinct()
            val url = validStreams.firstOrNull { isSafeHttpsUrl(it) }
                ?: validStreams.firstOrNull { isHttpUrl(it) }
                ?: continue
            if (!seen.add(url.lowercase(Locale.ROOT))) continue
            val altUrls = validStreams.filter { it != url }.take(6)
            val sidClean = cleanText(o.optString("sid"))
                .replace(Regex("[^A-Za-z0-9_.-]"), "_")
                .trim('_')
                .take(32)
            val urlHash = Integer.toHexString(url.hashCode())
            val idPart = if (sidClean.isEmpty()) "h$urlHash" else "${sidClean}_$urlHash"
            val ext = o.optString("stream_exts").substringBefore(';').trim().lowercase(Locale.ROOT)
            val codec = inferCodec(url).ifBlank {
                when (ext) {
                    "m3u8" -> "HLS"
                    "mp3" -> "MP3"
                    "aac" -> "AAC"
                    "ogg" -> "OGG"
                    "flac" -> "FLAC"
                    else -> ""
                }
            }
            val logo = o.optString("logo").trim()
            val location = cleanText(o.optString("location").ifBlank { o.optString("city") }).take(40)
            val replay = o.opt("replay_api").let { value ->
                when (value) {
                    is String -> value.trim()
                    is JSONObject -> value.toString()
                    else -> ""
                }
            }
            out.add(
                RadioStation(
                    id = "cooltv:$idPart",
                    name = name,
                    url = url,
                    tags = coolTvTags(o.optString("category")),
                    country = cleanText(o.optString("country")),
                    city = location,
                    favicon = if (isSafeHttpsUrl(logo)) logo else "",
                    codec = codec,
                    bitrate = inferBitrate(url),
                    homepage = "",
                    builtin = false,
                    altUrls = altUrls,
                    epgConfig = cleanConfig(o.opt("epg_api")),
                    nowPlayingConfig = cleanConfig(o.opt("now_playing")),
                    replayApi = replay.take(500),
                    metaType = cleanText(o.optString("meta_type")).take(40),
                    lyricsOffsetMs = o.optInt("lyrics_offset_ms", 0).coerceAtLeast(0),
                    hq = o.optBoolean("hq", false),
                )
            )
        }
        return out
    }

    /** COOL Radio 中文分类 → App 的 news / music / talk 可匹配 tags，并保留原始分类便于后续筛选。 */
    fun coolTvTags(category: String): String {
        val c = cleanText(category)
        if (c.isBlank()) return "music"
        val out = ArrayList<String>(4)
        when {
            c.contains("新闻") || c.contains("财经") || c.contains("体育") -> {
                out.add("news")
                out.add("talk")
            }
            c == "综合" || c == "交通" || c == "电视" || c == "网络" -> {
                out.add("talk")
                out.add("music")
            }
        }
        if (COOLTV_MUSIC_HINT.containsMatchIn(c) || out.isEmpty()) out.add("music")
        out.add(c)
        return normalizeTags(out.joinToString(", "))
    }

    fun deroverdaGenreTags(slug: String): String =
        DEROVERDA_GENRE_TAGS[slug] ?: (slug.replace('-', ' ') + ", music")

    /**
     * 解析通用 M3U：支持 `# Homepage:`、`#EXTINF` 中的 `group-title` / `tvg-logo` 与带逗号的台名；
     * 接受 HTTP/HTTPS 合法直链，跳过非法主机、无台名与重复 URL，id 用 URL 哈希保证刷新后收藏稳定。
     */
    fun parseM3uStations(
        raw: String,
        idPrefix: String,
        defaultTags: String = "music",
        tagsFor: (String) -> String = { defaultTags },
        country: String = "",
        builtin: Boolean = false,
    ): List<RadioStation> {
        val out = ArrayList<RadioStation>()
        val seen = HashSet<String>()
        var pendingName = ""
        var pendingHome = ""
        var pendingGroup = ""
        var pendingLogo = ""
        fun reset() {
            pendingName = ""
            pendingHome = ""
            pendingGroup = ""
            pendingLogo = ""
        }
        for (lineRaw in raw.lineSequence()) {
            val line = lineRaw.trim().removePrefix("\uFEFF")
            if (line.isEmpty() || line.startsWith("##")) continue
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingName = cleanText(line.substringAfter(',', "")).take(120)
                    pendingGroup = Regex("group-title=\"([^\"]*)\"").find(line)?.groupValues?.get(1)?.trim().orEmpty()
                    val logo = Regex("tvg-logo=\"([^\"]*)\"").find(line)?.groupValues?.get(1)?.trim().orEmpty()
                    pendingLogo = if (isSafeHttpsUrl(logo)) logo else ""
                }
                line.startsWith("# Homepage:", ignoreCase = true) -> {
                    pendingHome = line.substringAfter(':').trim()
                }
                line.startsWith("https://", ignoreCase = true) || line.startsWith("http://", ignoreCase = true) -> {
                    val url = line
                    if (pendingName.isNotBlank() && isHttpUrl(url) && seen.add(url)) {
                        val tags = if (pendingGroup.isNotBlank()) tagsFor(pendingGroup) else defaultTags
                        out.add(
                            RadioStation(
                                id = "$idPrefix:${Integer.toHexString(url.hashCode())}",
                                name = pendingName,
                                url = url,
                                tags = normalizeTags(tags),
                                country = country,
                                favicon = pendingLogo,
                                codec = inferCodec(url),
                                bitrate = inferBitrate(url),
                                homepage = if (isHttpUrl(pendingHome)) pendingHome else "",
                                builtin = builtin,
                            )
                        )
                    }
                    reset()
                }
            }
        }
        return out
    }

    /**
     * deroverda all-stations.m3u + 16 个分类播放列表 → 带分类 tags 的电台列表。
     * 分类播放列表里的 URL 集合用于补标签；all-stations 里未命中的按 music 处理。
     */
    fun parseDeroverdaStations(allRaw: String, genreRaws: Map<String, String>): List<RadioStation> {
        val tagByUrl = HashMap<String, MutableList<String>>()
        for ((slug, raw) in genreRaws) {
            val slugTags = deroverdaGenreTags(slug)
            val members = parseM3uStations(raw, "deroverda-tag", defaultTags = slugTags, tagsFor = { slugTags })
            for (s in members) {
                val list = tagByUrl.getOrPut(s.url) { ArrayList() }
                list.add(slugTags)
            }
        }
        val all = parseM3uStations(allRaw, "deroverda", defaultTags = "music", tagsFor = { "music" })
        return all.map { s ->
            val tags = tagByUrl[s.url]
            if (tags.isNullOrEmpty()) s else s.copy(tags = normalizeTags(tags.joinToString(", ")))
        }
    }

    fun inferCodec(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        return when {
            path.endsWith(".m3u8") || path.contains(".m3u8") -> "HLS"
            path.endsWith(".mp3") || path.contains(".mp3") -> "MP3"
            path.endsWith(".aac") || path.contains(".aac") -> "AAC"
            path.endsWith(".ogg") || path.contains(".ogg") -> "OGG"
            path.endsWith(".flac") || path.contains(".flac") -> "FLAC"
            else -> ""
        }
    }

    fun inferBitrate(url: String): Int {
        val m = Regex("(?:^|[^0-9])(\\d{2,3})k(?:[^0-9]|$)", RegexOption.IGNORE_CASE).find(url) ?: return 0
        val n = m.groupValues[1].toIntOrNull() ?: return 0
        return if (n in 16..640) n else 0
    }

    fun normalizeTags(raw: String): String =
        raw.split(',', ';')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .joinToString(", ")

    /** COOL 目录里部分港台/大陆台只给站内相对代理地址（/proxy/…、/api/stream/…），统一补全到 cooltv.top。 */
    private fun resolveCoolTvStream(raw: String): String {
        val t = raw.trim()
        if (isSafeHttpsUrl(t) || isHttpUrl(t)) return t
        if (t.length > 1 && t.startsWith("/") && !t.startsWith("//") &&
            t.none { it.isWhitespace() || it.code < 0x20 }
        ) return "https://cooltv.top$t"
        return ""
    }

    private fun cleanConfig(value: Any?): String = when (value) {
        is JSONObject -> if (value.length() == 0) "" else value.toString()
        is JSONArray -> if (value.length() == 0) "" else value.toString()
        is String -> value.trim().let { if (it.startsWith("{") || it.startsWith("[")) it else "" }
        else -> ""
    }

    private fun cleanText(raw: String): String =
        raw.replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim()

    private fun isHttpUrl(raw: String): Boolean {
        val t = raw.trim()
        val lower = t.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (t.length <= 8 || t.any { it.isWhitespace() || it.code < 0x20 }) return false
        val rest = t.substringAfter("://")
        val host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        return host.isNotBlank() && !host.startsWith(":") && !host.startsWith("@")
    }

    private fun isSafeHttpsUrl(raw: String): Boolean {
        val t = raw.trim()
        if (!t.startsWith("https://", ignoreCase = true) || t.length <= 8) return false
        if (t.any { it.isWhitespace() || it.code < 0x20 }) return false
        val host = t.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        return host.isNotBlank() && !host.startsWith(":") && !host.startsWith("@")
    }
}