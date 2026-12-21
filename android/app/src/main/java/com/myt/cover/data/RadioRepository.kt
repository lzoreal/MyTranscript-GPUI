package com.myt.cover.data

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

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
    val categories: List<String> = emptyList(),
    val subcategories: List<String> = emptyList(),
) {
    /** 共享种子增强后按一级/二级分类精确匹配；旧缓存或在线兜底仍按标签关键词匹配。 */
    fun matches(category: String): Boolean {
        if (category == "all") return true
        if (categories.isNotEmpty()) {
            return categories.contains(category) || subcategories.contains(category)
        }
        val t = "$tags ${name}".lowercase()
        return when (category) {
            "news" -> t.contains("news") || t.contains("新闻") || t.contains("talk")
            "music" -> t.contains("music") || t.contains("jazz") || t.contains("rock") || t.contains("pop") ||
                t.contains("音乐") || t.contains("classical") || t.contains("electronic")
            "talk" -> t.contains("talk") || t.contains("interview") || t.contains("podcast") || t.contains("谈话") ||
                t.contains("culture") || t.contains("documentary")
            "sports" -> t.contains("sport") || t.contains("体育") || t.contains("deporte")
            "culture" -> t.contains("culture") || t.contains("文化") || t.contains("art")
            "lifestyle" -> t.contains("lifestyle") || t.contains("生活") || t.contains("health")
            "religion" -> t.contains("religion") || t.contains("宗教") || t.contains("christian") || t.contains("gospel")
            "entertainment" -> t.contains("entertainment") || t.contains("娱乐") || t.contains("comedy")
            "kids" -> t.contains("kids") || t.contains("children") || t.contains("少儿") || t.contains("儿童")
            else -> subcategories.contains(category) || tags.split(',', '·', ' ').any { it.trim().equals(category, true) }
        }
    }
}

/** 共享种子未覆盖的新增在线结果、内置兜底台使用的轻量分类兜底，保证任何来源都带一级/二级分类与中文展示标签。 */
private val FALLBACK_CAT_ORDER = listOf("news", "music", "talk", "sports", "culture", "lifestyle", "religion", "entertainment", "kids")
private val FALLBACK_CAT_LABELS = mapOf(
    "news" to "新闻",
    "music" to "音乐",
    "talk" to "谈话",
    "sports" to "体育",
    "culture" to "文化",
    "lifestyle" to "生活",
    "religion" to "宗教",
    "entertainment" to "娱乐",
    "kids" to "少儿",
)
private val FALLBACK_SUB_LABELS = mapOf(
    "news" to "综合新闻",
    "variety" to "综合",
    "talk" to "谈话",
    "sports" to "体育",
    "culture" to "文化",
    "lifestyle" to "生活",
    "religion" to "宗教",
    "entertainment" to "娱乐",
    "kids" to "少儿",
    "jazz" to "爵士",
    "ambient" to "氛围",
    "electronic" to "电子",
    "classical" to "古典",
    "rock" to "摇滚",
    "pop" to "流行",
    "oldies" to "怀旧",
    "world" to "世界音乐",
    "latin" to "拉丁",
    "chillout" to "休闲",
    "dance" to "舞曲",
)

private fun RadioStation.withInferredClassification(): RadioStation {
    if (categories.isNotEmpty() && subcategories.isNotEmpty() && tags.isNotBlank()) return this
    val t = "$tags $name $homepage".lowercase()
    fun has(vararg words: String) = words.any { t.contains(it) }
    val cats = LinkedHashSet<String>()
    val subs = LinkedHashSet<String>()
    if (has("news", "noticias", "新闻", "notícias", "notizie")) {
        cats += "news"
        subs += "news"
    }
    if (has("talk", "spoken", "谈话", "interview", "podcast")) {
        cats += "talk"
        subs += "talk"
    }
    if (has("sport", "体育", "deporte")) {
        cats += "sports"
        subs += "sports"
    }
    if (has("relig", "gospel", "christian", "宗教", "quran", "bible")) {
        cats += "religion"
        subs += "religion"
    }
    if (has("kids", "children", "少儿", "儿童")) {
        cats += "kids"
        subs += "kids"
    }
    if (has("entertain", "comedy", "娱乐")) {
        cats += "entertainment"
        subs += "entertainment"
    }
    if (has("culture", "文化", "documentary", "art")) {
        cats += "culture"
        subs += "culture"
    }
    if (has("lifestyle", "生活", "health")) {
        cats += "lifestyle"
        subs += "lifestyle"
    }
    var music = false
    fun musicSub(id: String, vararg words: String) {
        if (has(*words)) {
            music = true
            subs += id
        }
    }
    musicSub("jazz", "jazz", "爵士")
    musicSub("ambient", "ambient", "drone", "氛围")
    musicSub("electronic", "electronic", "electro", "synth", "电子")
    musicSub("classical", "classical", "opera", "古典", "交响")
    musicSub("rock", "rock", "metal", "摇滚")
    musicSub("pop", "pop", "流行")
    musicSub("oldies", "oldies", "retro", "怀旧")
    musicSub("world", "world", "tiki", "民族", "世界")
    musicSub("latin", "bossa", "latin", "拉丁")
    musicSub("chillout", "chill", "lounge", "休闲")
    musicSub("dance", "dance", "house", "techno", "trance", "edm", "舞曲")
    if (has("music", "音乐", "音樂", "musique", "musik", "música", "musica")) music = true
    if (music) cats += "music"
    if (cats.isEmpty()) {
        cats += "music"
        subs += "variety"
    }
    val orderedCats = FALLBACK_CAT_ORDER.filter { it in cats }.ifEmpty { cats.toList() }
    val orderedSubs = subs.toList().ifEmpty { listOf("variety") }
    val labels = orderedCats.mapNotNull { FALLBACK_CAT_LABELS[it] } +
        orderedSubs.mapNotNull { FALLBACK_SUB_LABELS[it] }
    val display = labels.distinct().take(4).joinToString(" · ").ifBlank { tags }
    return copy(tags = display, categories = orderedCats, subcategories = orderedSubs)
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
            val candidates = listOf(obj.optString("url_resolved").trim(), obj.optString("url").trim())
                .filter { it.isNotEmpty() }
            val url = candidates.firstOrNull { it.startsWith("https://", ignoreCase = true) && homepageUrl(it) != null }
                ?: candidates.firstOrNull { homepageUrl(it) != null }
                ?: continue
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
                    categories = parseStringList(obj, "categories"),
                    subcategories = parseStringList(obj, "subcategories"),
                )
            )
        }
        return out
    }

    private fun parseStringList(obj: JSONObject, key: String): List<String> {
        val arr = obj.optJSONArray(key)
        if (arr != null) {
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val v = arr.optString(i).trim()
                if (v.isNotEmpty()) out.add(v)
            }
            return out
        }
        // 兼容旧缓存/旧种子逗号分隔字符串。
        val raw = obj.optString(key).trim()
        if (raw.isEmpty()) return emptyList()
        return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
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
                    .put("categories", JSONArray(s.categories))
                    .put("subcategories", JSONArray(s.subcategories))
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

    /** 合并目录：primary 优先保留，再按直播流 URL、主页+台名根、台名根+国家去重补入 extras，保证多目录不重复也不误伤同名异地台。 */
    fun mergeStations(primary: List<RadioStation>, extras: List<RadioStation>, category: String = "all"): List<RadioStation> {
        val extrasReady = extras.map { s ->
            if (s.categories.isEmpty() || s.subcategories.isEmpty() || s.tags.isBlank()) {
                s.withInferredClassification()
            } else {
                s
            }
        }
        val byKey = HashMap<String, RadioStation>()
        for (s in extrasReady) {
            for (k in stationKeys(s)) byKey.putIfAbsent(k, s)
        }
        // 在线结果/缓存/内置兜底优先级更高但可能缺分类；命中同一台时把共享种子的分类与展示标签补回来。
        val out = primary.map { s ->
            if (s.categories.isNotEmpty()) s
            else stationKeys(s).firstNotNullOfOrNull { byKey[it] }?.let { enriched ->
                if (enriched.categories.isEmpty()) s
                else s.copy(tags = enriched.tags, categories = enriched.categories, subcategories = enriched.subcategories)
            } ?: s
        }.toMutableList()
        val keys = HashSet<String>()
        primary.forEach { keys.addAll(stationKeys(it)) }
        extrasReady.filter { category == "all" || it.matches(category) }.forEach { s ->
            val k = stationKeys(s)
            if (k.none { it in keys }) {
                out.add(s)
                keys.addAll(k)
            }
        }
        return out.map { s ->
            if (s.categories.isEmpty() || s.subcategories.isEmpty() || s.tags.isBlank()) {
                s.withInferredClassification()
            } else {
                s
            }
        }
    }

    private fun stationKeys(s: RadioStation): List<String> {
        val keys = ArrayList<String>(3)
        val url = s.url.trim().lowercase()
        if (url.isNotBlank()) keys.add("url:$url")
        val home = s.homepage.trim().lowercase()
            .removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')
        // 展示名可能带“ | DLF | MP3 128k”等后缀，取首段归一化，避免同名后缀导致跨源去重漏网。
        val nameRoot = s.name.substringBefore('|').trim().lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        val country = s.country.trim().lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        // 不能只用裸台名或裸主页：不同地区的 “Radio 1” 会撞名，同一广播集团多个台也会共用官网。
        if (home.isNotBlank() && nameRoot.isNotBlank()) keys.add("hn:$home|$nameRoot")
        if (nameRoot.isNotBlank() && country.isNotBlank()) keys.add("nc:$nameRoot|$country")
        // SomaFM 同频道有不同码率/格式的镜像台（如 “SomaFM Beat Blender (128k MP3)”），按官方频道页归并到内置台。
        somaChannelKey(s.homepage)?.let { keys.add("soma:$it") }
        // deroverda 等目录的 “SomaFM - Drone Zone” 不带频道页，仅有通用 /listen/ 主页；用归一化台名兜底。
        if (nameRoot.startsWith("somafm ")) keys.add("somaname:$nameRoot")
        return keys
    }

    private fun somaChannelKey(homepage: String): String? {
        val h = homepage.trim().lowercase()
            .removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')
        if (!h.startsWith("somafm.com/")) return null
        val channel = h.removePrefix("somafm.com/").substringBefore('/').substringBefore('?')
        if (channel.isBlank() || channel == "listen") return null
        return channel
    }

    /** 外网不可用时的兜底台：核心公共台 + SomaFM 全 51 频道，全部为 HTTPS 直播流。 */
    fun fallbackStations(): List<RadioStation> = RadioCatalogSources.fallbackStations()
}

/**
 * 电台聚合目录仓库（多源并发 + 12h 磁盘缓存 + 离线种子/兜底）：
 * - COOL Radio 公开聚合目录（多源汇总，优先 HTTPS，回退 HTTP 直播流）；
 * - radio-browser：19 个切片（全球热门 2 页、9 个国家/地区、6 个标签、中文/英文）各 100 条；
 * - GitHub deroverda/recommended-radio-streams（CC0-1.0）：all-stations.m3u + 16 个分类播放列表；
 * - SomaFM 官方 channels.json：51 个频道（离线种子兜底，在线刷新）；
 * - 内置 catalog_seed.json 大目录种子（离线可用，覆盖 HTTP/HTTPS 直播流，在线刷新后作为长尾补齐）；
 * - 核心内置公共台（保留官方节目单与 now_playing 适配）。
 * 合并优先级：核心内置 → 在线结果（或磁盘缓存）→ 内置大目录种子；按 URL / 主页 / 台名去重。
 */
class RadioRepository(
    private val cacheRoot: File? = null,
    seedLoader: () -> String? = { null },
) {

    private val seedStations: List<RadioStation> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        runCatching { seedLoader()?.let { RadioParsing.parseStations(it) } ?: emptyList() }
            .getOrDefault(emptyList())
    }

    @Volatile
    private var memoryStations: List<RadioStation>? = null

    @Volatile
    private var memoryAt: Long = 0L

    suspend fun fetch(category: String = "all", force: Boolean = false): Pair<List<RadioStation>, Boolean> {
        if (!force) {
            val memory = memoryStations
            val age = System.currentTimeMillis() - memoryAt
            if (memory != null && memory.isNotEmpty() && age in 0..CACHE_TTL_MS) {
                return filterCategory(memory, category) to false
            }
        }
        val fallback = RadioCatalogSources.fallbackStations()
        val seed = seedStations
        val offline = RadioParsing.mergeStations(fallback, seed, "all")
        val cached = readCache()?.let {
            RadioParsing.mergeStations(RadioParsing.mergeStations(fallback, it, "all"), seed, "all")
        }
        if (!force && cached != null && cacheFresh()) {
            remember(cached)
            return filterCategory(cached, category) to false
        }
        val online = fetchOnline()
        if (online.isNotEmpty()) {
            val merged = RadioParsing.mergeStations(RadioParsing.mergeStations(fallback, online, "all"), seed, "all")
            writeCache(merged)
            remember(merged)
            return filterCategory(merged, category) to false
        }
        if (cached != null) return filterCategory(cached, category) to true
        return filterCategory(offline, category) to true
    }

    private fun remember(stations: List<RadioStation>) {
        memoryStations = stations
        memoryAt = System.currentTimeMillis()
    }

    private suspend fun fetchOnline(): List<RadioStation> = coroutineScope {
        // 全部并发启动，慢源不阻塞其他来源；单个源失败只丢该源，全部失败才走兜底。
        val coolTvJob = async {
            safeList {
                RadioCatalogSources.parseCoolTvStations(
                    get(
                        url = COOLTV_CATALOG_URL,
                        accept = "application/json,*/*;q=0.8",
                        headers = mapOf("Referer" to "https://cooltv.top/", "Origin" to "https://cooltv.top"),
                        userAgent = BROWSER_USER_AGENT,
                    )
                )
            }
        }
        val rbJobs = RADIO_BROWSER_QUERIES.map { query ->
            async { safeList { RadioParsing.parseStations(get(radioBrowserUrl(query), "application/json,*/*;q=0.8")) } }
        }
        val deroJob = async { fetchDeroverda() }
        val somaJob = async {
            safeList {
                RadioCatalogSources.parseSomaFmStations(
                    get("https://api.somafm.com/channels.json", "application/json,*/*;q=0.8")
                )
            }
        }
        val coolTv = coolTvJob.await()
        val rb = rbJobs.awaitAll().flatten()
        val dero = deroJob.await()
        val soma = somaJob.await()
        coolTv + rb + dero + soma
    }

    private suspend fun fetchDeroverda(): List<RadioStation> = coroutineScope {
        val allJob = async { jsDelivrOrNull(RadioCatalogSources.DEROVERDA_BASE_PATH + "all-stations.m3u") }
        val genreJobs = RadioCatalogSources.DEROVERDA_GENRE_SLUGS.map { slug ->
            async { slug to jsDelivrOrNull(RadioCatalogSources.DEROVERDA_BASE_PATH + "$slug.m3u") }
        }
        val genreRaws = genreJobs.awaitAll()
            .mapNotNull { (slug, raw) -> raw?.let { slug to it } }
            .toMap()
        val allRaw = allJob.await() ?: return@coroutineScope emptyList()
        RadioCatalogSources.parseDeroverdaStations(allRaw, genreRaws)
    }

    private suspend fun jsDelivrOrNull(path: String): String? = try {
        withContext(Dispatchers.IO) { getJsDelivr(path) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun <T> safeList(block: () -> List<T>): List<T> = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    private fun getJsDelivr(path: String): String {
        var last: Exception? = null
        for (host in JSDELIVR_HOSTS) {
            try {
                return get(host + path, "*/*")
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("CDN 不可用")
    }

    private fun get(
        url: String,
        accept: String,
        headers: Map<String, String> = emptyMap(),
        userAgent: String = DEFAULT_USER_AGENT,
    ): String {
        val conn = NetRoute.open(url, NetKind.CATALOG).apply {
            connectTimeout = 8_000
            readTimeout = 14_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", accept)
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun filterCategory(stations: List<RadioStation>, category: String): List<RadioStation> =
        if (category == "all") stations else stations.filter { it.matches(category) }

    private fun cacheFile(): File? {
        val dir = cacheRoot ?: return null
        runCatching { dir.mkdirs() }
        return File(dir, "catalog.json")
    }

    private fun readCache(): List<RadioStation>? {
        val f = cacheFile() ?: return null
        return runCatching {
            if (!f.isFile || f.length() <= 2) null
            else RadioParsing.decodeStations(f.readText(Charsets.UTF_8)).takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun cacheFresh(): Boolean {
        val f = cacheFile() ?: return false
        if (!f.isFile) return false
        val age = System.currentTimeMillis() - f.lastModified()
        return age in 0..CACHE_TTL_MS
    }

    private fun writeCache(stations: List<RadioStation>) {
        val target = cacheFile() ?: return
        runCatching {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(RadioParsing.encodeStations(stations), Charsets.UTF_8)
            AtomicFiles.replace(tmp, target)
        }
    }

    private fun radioBrowserUrl(query: String): String =
        "https://de1.api.radio-browser.info/json/stations/search?limit=100&$query&hidebroken=true&order=clickcount&reverse=true"

    companion object {
        const val CACHE_TTL_MS = 12 * 60 * 60 * 1000L
        const val COOLTV_CATALOG_URL = "https://cooltv.top/radio_public.json"
        private const val DEFAULT_USER_AGENT = "MyTranscript-Android/0.1"
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        private val JSDELIVR_HOSTS = listOf("https://cdn.jsdelivr.net/", "https://fastly.jsdelivr.net/")
        private val RADIO_BROWSER_QUERIES = listOf(
            "offset=0",
            "offset=100",
            "countrycode=CN",
            "countrycode=US",
            "countrycode=GB",
            "countrycode=DE",
            "countrycode=FR",
            "countrycode=JP",
            "countrycode=KR",
            "countrycode=TW",
            "countrycode=HK",
            "tag=news",
            "tag=talk",
            "tag=jazz",
            "tag=classical",
            "tag=rock",
            "tag=electronic",
            "language=chinese",
            "language=english",
        )
    }
}