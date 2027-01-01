package com.myt.cover.data

import java.io.File
import java.io.IOException
import java.io.Reader
import java.io.StringReader
import java.io.StringWriter
import java.io.Writer
import com.myt.cover.StartupTrace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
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
    /** 备用直播线路（primary url 之外的合法地址）；空列表时等价于只有 url。 */
    val altUrls: List<String> = emptyList(),
    /** COOL Radio 目录附带的 EPG 接口配置（压缩 JSON 字符串）；空表示走内置 provider 或暂无节目单。 */
    val epgConfig: String = "",
    /** COOL Radio 目录附带的在播曲目接口配置（压缩 JSON 字符串）。 */
    val nowPlayingConfig: String = "",
    /** COOL Radio 在播元数据解析模板类型（bbc / ajmide / triton / global 等）。 */
    val metaType: String = "",
    /** 歌词与歌曲开始时间的对齐偏移（毫秒）。 */
    val lyricsOffsetMs: Int = 0,
    /** 目录标注的高音质电台。 */
    val hq: Boolean = false,
    /** 标准化 ISO 3166-1 alpha-2 国家代码（P1 数据治理新增，缺失为空）。新增字段必须放末尾，保持既有位置参数兼容。 */
    val countryCode: String = "",
    /** 上游语言名称，小写逗号分隔（缺失为空）。 */
    val language: String = "",
    /** 去重合并时保留的原 stationuuid，用于收藏/旧 ID 迁移。 */
    val legacyIds: List<String> = emptyList(),
    /** 被清洗掉的异常 homepage 原值；非空时在线补全不得再回填 homepage。 */
    val homepageRaw: String = "",
) {
    /** 主线路优先、备用线路随后且去重；播放失败时按此顺序自动尝试。 */
    val playableUrls: List<String>
        get() {
            if (altUrls.isEmpty()) return listOf(url)
            val out = ArrayList<String>(altUrls.size + 1)
            out.add(url)
            for (alt in altUrls) if (alt.isNotBlank() && alt != url && alt !in out) out.add(alt)
            return out
        }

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
private val FALLBACK_LIST_POOL = java.util.concurrent.ConcurrentHashMap<List<String>, List<String>>()

private fun canonicalList(values: List<String>): List<String> {
    if (values.isEmpty()) return emptyList()
    FALLBACK_LIST_POOL[values]?.let { return it }
    val canonical = java.util.Collections.unmodifiableList(ArrayList(values))
    return FALLBACK_LIST_POOL.putIfAbsent(canonical, canonical) ?: canonical
}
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
    val orderedCats = canonicalList(FALLBACK_CAT_ORDER.filter { it in cats }.ifEmpty { cats.toList() })
    val orderedSubs = canonicalList(subs.toList().ifEmpty { listOf("variety") })
    val labels = orderedCats.mapNotNull { FALLBACK_CAT_LABELS[it] } +
        orderedSubs.mapNotNull { FALLBACK_SUB_LABELS[it] }
    val display = labels.distinct().take(4).joinToString(" · ").ifBlank { tags }
    return copy(tags = display, categories = orderedCats, subcategories = orderedSubs)
}

private fun RadioStation.ensureClassified(): RadioStation =
    if (categories.isEmpty() || subcategories.isEmpty() || tags.isBlank()) withInferredClassification() else this

/** 电台 JSON 解析/编码纯逻辑（不碰 Android / 网络），JVM 单测可直接验证。 */
object RadioParsing {

    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")

    fun parseStations(raw: String): List<RadioStation> =
        if (raw.isBlank()) emptyList() else parseStations(StringReader(raw))

    /** 流式解析，避免为 17MB 种子 / 16MB 缓存构建完整的 org.json DOM 树。 */
    fun parseStations(reader: Reader): List<RadioStation> {
        val source = JsonSource(reader)
        val pool = HashMap<String, String>(512)
        val listPool = HashMap<List<String>, List<String>>(256)
        val out = ArrayList<RadioStation>(4096)
        val seen = HashSet<String>(8192)
        source.skipWs()
        when (source.peek()) {
            '['.code -> parseStationArray(source, pool, listPool, out, seen, sparse = false)
            '{'.code -> parseWrapper(source, pool, listPool, out, seen, sparse = false)
            -1 -> return emptyList()
            else -> throw IllegalArgumentException("radio catalog must be a JSON array")
        }
        return out
    }

    /** 解析轻量更新时间文件；只接受 schema=1 且带非空 generatedAt。 */
    fun parseUpdateVersion(raw: String): String? = try {
        val obj = JSONObject(raw)
        if (obj.optInt("schema") == 1) obj.optString("generatedAt").trim().ifEmpty { null } else null
    } catch (_: Exception) {
        null
    }

    /** 远端更新时间与本地不一致才需要下载完整增量包。 */
    fun updateVersionDiffers(remote: String?, local: String): Boolean =
        !remote.isNullOrBlank() && remote != local

    data class RadioDeltaRef(val from: String, val to: String, val file: String)

    data class RadioDeltaMeta(val from: String, val to: String)

    /** 版本文件中的增量链：客户端从本机 generatedAt 沿 from→to 走到远端版本。 */
    fun parseDeltaRefs(raw: String): List<RadioDeltaRef> = try {
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("deltas") ?: return emptyList()
        val out = ArrayList<RadioDeltaRef>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val from = item.optString("from").trim()
            val to = item.optString("to").trim()
            val file = item.optString("file").trim()
            if (from.isNotEmpty() && to.isNotEmpty() && file.isNotEmpty()) {
                out.add(RadioDeltaRef(from, to, file))
            }
        }
        out
    } catch (_: Exception) {
        emptyList()
    }

    fun parseDeltaMeta(raw: String): RadioDeltaMeta? = try {
        val obj = JSONObject(raw)
        if (obj.optInt("schema") == 1) {
            val from = obj.optString("from").trim()
            val to = obj.optString("to").trim()
            if (from.isNotEmpty() && to.isNotEmpty()) RadioDeltaMeta(from, to) else null
        } else null
    } catch (_: Exception) {
        null
    }

    fun parseDeltaRemoved(raw: String): List<String> = try {
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("removed") ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val id = arr.optString(i).trim()
            if (id.isNotEmpty()) out.add(id)
        }
        out
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * 解析 GitHub Pages 下发的字段补全增量。
     * 条目只需要 `stationuuid` 与要补的字段，不要求 name/url；合并时仅作为补全来源，不会新增电台。
     */
    fun parseOverrides(raw: String): List<RadioStation> =
        if (raw.isBlank()) emptyList() else parseOverrides(StringReader(raw))

    fun parseOverrides(reader: Reader): List<RadioStation> {
        val source = JsonSource(reader)
        val pool = HashMap<String, String>(256)
        val listPool = HashMap<List<String>, List<String>>(64)
        val out = ArrayList<RadioStation>(1024)
        val seen = HashSet<String>(1024)
        source.skipWs()
        when (source.peek()) {
            '['.code -> parseStationArray(source, pool, listPool, out, seen, sparse = true)
            '{'.code -> parseWrapper(source, pool, listPool, out, seen, sparse = true)
            -1 -> return emptyList()
            else -> throw IllegalArgumentException("radio overrides must be a JSON object or array")
        }
        return out
    }

    private fun parseWrapper(
        source: JsonSource,
        pool: HashMap<String, String>,
        listPool: HashMap<List<String>, List<String>>,
        out: ArrayList<RadioStation>,
        seen: HashSet<String>,
        sparse: Boolean,
    ) {
        source.skipWs()
        if (source.next() != '{'.code) throw IllegalArgumentException("expected '{'")
        source.skipWs()
        if (source.peek() == '}'.code) {
            source.next()
            return
        }
        while (true) {
            source.skipWs()
            val key = source.readString()
            source.skipWs()
            if (source.next() != ':'.code) throw IllegalArgumentException("expected ':'")
            source.skipWs()
            if (key == "stations" && source.peek() == '['.code) {
                parseStationArray(source, pool, listPool, out, seen, sparse)
                return
            }
            source.skipValue()
            source.skipWs()
            when (source.next()) {
                ','.code -> Unit
                '}'.code -> return
                else -> throw IllegalArgumentException("expected ',' or '}'")
            }
        }
    }

    private fun parseStationArray(
        source: JsonSource,
        pool: HashMap<String, String>,
        listPool: HashMap<List<String>, List<String>>,
        out: ArrayList<RadioStation>,
        seen: HashSet<String>,
        sparse: Boolean,
    ) {
        source.skipWs()
        if (source.next() != '['.code) throw IllegalArgumentException("expected '['")
        source.skipWs()
        if (source.peek() == ']'.code) {
            source.next()
            return
        }
        while (true) {
            source.skipWs()
            if (source.peek() == '{'.code) {
                val station = parseStationObject(source, pool, listPool, sparse)
                val dedupeKey = if (station != null) {
                    if (sparse) "id:${station.id}" else station.url
                } else ""
                if (station != null && seen.add(dedupeKey)) out.add(station)
            } else {
                source.skipValue()
            }
            source.skipWs()
            when (source.next()) {
                ','.code -> Unit
                ']'.code -> return
                else -> throw IllegalArgumentException("expected ',' or ']'")
            }
        }
    }

    private fun parseStationObject(
        source: JsonSource,
        pool: HashMap<String, String>,
        listPool: HashMap<List<String>, List<String>>,
        sparse: Boolean,
    ): RadioStation? {
        source.skipWs()
        if (source.next() != '{'.code) throw IllegalArgumentException("expected '{'")
        source.skipWs()
        if (source.peek() == '}'.code) {
            source.next()
            return null
        }
        var id = ""
        var name = ""
        var urlResolved = ""
        var urlPlain = ""
        var tags = ""
        var country = ""
        var countryCode = ""
        var language = ""
        var legacyIds: List<String> = emptyList()
        var city = ""
        var favicon = ""
        var codec = ""
        var bitrate = 0
        var homepage = ""
        var homepageRaw = ""
        var builtin = false
        var categories: List<String> = emptyList()
        var subcategories: List<String> = emptyList()
        var altUrls: List<String> = emptyList()
        var epgConfig = ""
        var nowPlayingConfig = ""
        var metaType = ""
        var lyricsOffsetMs = 0
        var hq = false
        while (true) {
            source.skipWs()
            val key = source.readString()
            source.skipWs()
            if (source.next() != ':'.code) throw IllegalArgumentException("expected ':'")
            when (key) {
                "stationuuid" -> id = source.readScalar().trim()
                "name" -> name = source.readScalar().trim()
                "url_resolved" -> urlResolved = source.readScalar().trim()
                "url" -> urlPlain = source.readScalar().trim()
                "tags" -> tags = pool.canonical(source.readScalar().trim())
                "country" -> country = pool.canonical(source.readScalar().trim())
                "country_code" -> countryCode = pool.canonical(source.readScalar().trim().uppercase())
                "language" -> language = pool.canonical(source.readScalar().trim().lowercase())
                "legacy_ids" -> legacyIds = readPooledArray(source, pool, listPool)
                "city" -> city = pool.canonical(source.readScalar().trim())
                "favicon" -> favicon = pool.canonical(source.readScalar().trim())
                "codec" -> codec = pool.canonical(source.readScalar().trim())
                "bitrate" -> bitrate = source.readInt()
                "homepage" -> homepage = pool.canonical(source.readScalar().trim())
                "homepage_raw" -> homepageRaw = pool.canonical(source.readScalar().trim())
                "builtin" -> builtin = source.readBoolean()
                "categories" -> categories = readPooledArray(source, pool, listPool)
                "subcategories" -> subcategories = readPooledArray(source, pool, listPool)
                "alt_urls" -> altUrls = poolStrings(source.readStringArray(), pool)
                "epg_config" -> epgConfig = source.readScalar().trim()
                "now_playing_config" -> nowPlayingConfig = source.readScalar().trim()
                "meta_type" -> metaType = source.readScalar().trim()
                "lyrics_offset_ms" -> lyricsOffsetMs = source.readInt()
                "hq" -> hq = source.readBoolean()
                else -> source.skipValue()
            }
            source.skipWs()
            when (source.next()) {
                ','.code -> Unit
                '}'.code -> break
                else -> throw IllegalArgumentException("expected ',' or '}'")
            }
        }
        if (sparse) {
            if (id.isBlank()) return null
            val sparseUrl = urlResolved.ifBlank { urlPlain }
            return RadioStation(
                id = id,
                name = name,
                url = sparseUrl,
                tags = tags,
                country = country,
                countryCode = countryCode,
                language = language,
                legacyIds = legacyIds,
                city = city,
                favicon = favicon,
                codec = codec,
                bitrate = bitrate,
                homepage = homepage,
                homepageRaw = homepageRaw,
                builtin = builtin,
                categories = categories,
                subcategories = subcategories,
                altUrls = altUrls.distinct(),
                epgConfig = epgConfig,
                nowPlayingConfig = nowPlayingConfig,
                metaType = metaType,
                lyricsOffsetMs = lyricsOffsetMs.coerceAtLeast(0),
                hq = hq,
            )
        }
        if (name.isBlank()) return null
        val candidates = ArrayList<String>(2)
        if (urlResolved.isNotEmpty()) candidates.add(urlResolved)
        if (urlPlain.isNotEmpty() && urlPlain != urlResolved) candidates.add(urlPlain)
        val url = candidates.firstOrNull { it.startsWith("https://", ignoreCase = true) && homepageUrl(it) != null }
            ?: candidates.firstOrNull { homepageUrl(it) != null }
            ?: return null
        val stationId = id.ifBlank { "st-${url.hashCode()}" }
        return RadioStation(
            id = stationId,
            name = name,
            url = url,
            tags = tags,
            country = country,
            countryCode = countryCode,
            language = language,
            legacyIds = legacyIds,
            city = city,
            favicon = favicon,
            codec = codec,
            bitrate = bitrate,
            homepage = homepage,
            homepageRaw = homepageRaw,
            builtin = builtin,
            categories = categories,
            subcategories = subcategories,
            altUrls = altUrls.filter { it != url && homepageUrl(it) != null }.distinct(),
            epgConfig = epgConfig,
            nowPlayingConfig = nowPlayingConfig,
            metaType = metaType,
            lyricsOffsetMs = lyricsOffsetMs.coerceAtLeast(0),
            hq = hq,
        )
    }

    private fun poolStrings(raw: List<String>, pool: HashMap<String, String>): List<String> {
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<String>(raw.size)
        for (item in raw) out.add(pool.canonical(item))
        return out
    }

    /**
     * 分类组合高度重复（全表通常只有几百种），解析时把相同组合折叠为同一不可变列表。
     * 37k 台目录可省下数万个小 ArrayList 及其数组，同时降低缓存反序列化后的常驻内存。
     */
    private fun readPooledArray(
        source: JsonSource,
        pool: HashMap<String, String>,
        listPool: HashMap<List<String>, List<String>>,
    ): List<String> {
        val raw = source.readStringArray()
        if (raw.isEmpty()) return emptyList()
        val pooled = ArrayList<String>(raw.size)
        for (item in raw) pooled.add(pool.canonical(item))
        val existing = listPool[pooled]
        if (existing != null) return existing
        val canonical = java.util.Collections.unmodifiableList(pooled)
        listPool[canonical] = canonical
        return canonical
    }

    // ---- 紧凑二进制目录缓存：替代 16MB JSON 的流式解析，读盘从 ~350ms 降到几十毫秒 ----
    // 结构：magic/version/count + 每台 [12 个字符串, bitrate, lyricsOffsetMs, flags, 3 个字符串列表]。
    // 解码时与 JSON 解析走同一套字符串池/列表池，保证两种来源得到的对象等价（单测覆盖往返）。
    private const val BIN_MAGIC = 0x4D595443 // "MYTC"
    private const val BIN_VERSION = 2

    private fun pooledStringList(
        raw: List<String>,
        pool: HashMap<String, String>,
        listPool: HashMap<List<String>, List<String>>,
    ): List<String> {
        if (raw.isEmpty()) return emptyList()
        val pooled = ArrayList<String>(raw.size)
        for (item in raw) pooled.add(pool.canonical(item))
        val existing = listPool[pooled]
        if (existing != null) return existing
        val canonical = java.util.Collections.unmodifiableList(pooled)
        listPool[canonical] = canonical
        return canonical
    }

    fun encodeBinary(stations: List<RadioStation>): ByteArray {
        val out = ByteSink((stations.size * 250).coerceIn(1024, 64 * 1024 * 1024))
        out.writeInt(BIN_MAGIC)
        out.writeInt(BIN_VERSION)
        out.writeInt(stations.size)
        for (s in stations) {
            out.writeString(s.id)
            out.writeString(s.name)
            out.writeString(s.url)
            out.writeString(s.tags)
            out.writeString(s.country)
            out.writeString(s.countryCode)
            out.writeString(s.language)
            out.writeStringList(s.legacyIds)
            out.writeString(s.city)
            out.writeString(s.favicon)
            out.writeString(s.codec)
            out.writeString(s.homepage)
            out.writeString(s.homepageRaw)
            out.writeString(s.epgConfig)
            out.writeString(s.nowPlayingConfig)
            out.writeString(s.metaType)
            out.writeInt(s.bitrate)
            out.writeInt(s.lyricsOffsetMs)
            out.writeByte((if (s.builtin) 1 else 0) or (if (s.hq) 2 else 0))
            out.writeStringList(s.categories)
            out.writeStringList(s.subcategories)
            out.writeStringList(s.altUrls)
        }
        return out.toByteArray()
    }

    /** 解析失败（截断/版本不符/非本格式）返回 null，由调用方回退到旧版 JSON 或种子。 */
    fun decodeBinary(bytes: ByteArray): List<RadioStation>? {
        val src = ByteSource(bytes)
        return try {
            if (src.readInt() != BIN_MAGIC || src.readInt() != BIN_VERSION) return null
            val count = src.readInt()
            if (count < 0 || count > 500_000) return null
            val pool = HashMap<String, String>(1024)
            val listPool = HashMap<List<String>, List<String>>(512)
            val out = ArrayList<RadioStation>(count)
            repeat(count) {
                val id = src.readString()
                val name = src.readString()
                val url = src.readString()
                val tags = pool.canonical(src.readString())
                val country = pool.canonical(src.readString())
                val countryCode = pool.canonical(src.readString())
                val language = pool.canonical(src.readString())
                val legacyIds = src.readStringList(pool)
                val city = pool.canonical(src.readString())
                val favicon = pool.canonical(src.readString())
                val codec = pool.canonical(src.readString())
                val homepage = pool.canonical(src.readString())
                val homepageRaw = pool.canonical(src.readString())
                val epgConfig = src.readString()
                val nowPlayingConfig = src.readString()
                val metaType = pool.canonical(src.readString())
                val bitrate = src.readInt()
                val lyricsOffsetMs = src.readInt()
                val flags = src.readByte()
                val categories = pooledStringList(src.readStringList(pool), pool, listPool)
                val subcategories = pooledStringList(src.readStringList(pool), pool, listPool)
                val altUrls = src.readStringList(pool).let { raw ->
                    if (raw.isEmpty()) emptyList()
                    else raw.filter { it != url && homepageUrl(it) != null }.distinct()
                }
                out.add(
                    RadioStation(
                        id = id,
                        name = name,
                        url = url,
                        tags = tags,
                        country = country,
                        countryCode = countryCode,
                        language = language,
                        legacyIds = legacyIds,
                        city = city,
                        favicon = favicon,
                        codec = codec,
                        bitrate = bitrate,
                        homepage = homepage,
                        homepageRaw = homepageRaw,
                        builtin = flags and 1 != 0,
                        categories = categories,
                        subcategories = subcategories,
                        altUrls = altUrls,
                        epgConfig = epgConfig,
                        nowPlayingConfig = nowPlayingConfig,
                        metaType = metaType,
                        lyricsOffsetMs = lyricsOffsetMs.coerceAtLeast(0),
                        hq = flags and 2 != 0,
                    ),
                )
            }
            out
        } catch (_: IndexOutOfBoundsException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private class ByteSink(capacity: Int) {
        private var buf = ByteArray(capacity.coerceAtLeast(64))
        private var size = 0

        private fun ensure(extra: Int) {
            val need = size + extra
            if (need <= buf.size) return
            var next = buf.size * 2
            while (next < need) next *= 2
            buf = buf.copyOf(next)
        }

        fun writeByte(value: Int) {
            ensure(1)
            buf[size++] = value.toByte()
        }

        fun writeInt(value: Int) {
            ensure(4)
            buf[size++] = (value ushr 24).toByte()
            buf[size++] = (value ushr 16).toByte()
            buf[size++] = (value ushr 8).toByte()
            buf[size++] = value.toByte()
        }

        private fun writeVarInt(value: Int) {
            var v = value
            ensure(5)
            while (true) {
                if (v and 0x7F.inv() == 0) {
                    buf[size++] = v.toByte()
                    return
                }
                buf[size++] = ((v and 0x7F) or 0x80).toByte()
                v = v ushr 7
            }
        }

        /** ASCII 走直写快路径（绝大多数标签/URL 都是 ASCII），其余按 UTF-8 编码。 */
        fun writeString(value: String) {
            val n = value.length
            if (n == 0) {
                writeByte(0)
                return
            }
            var ascii = true
            for (i in 0 until n) {
                if (value[i].code >= 0x80) {
                    ascii = false
                    break
                }
            }
            if (ascii) {
                writeVarInt(n)
                ensure(n)
                for (i in 0 until n) buf[size++] = value[i].code.toByte()
            } else {
                val bytes = value.toByteArray(Charsets.UTF_8)
                writeVarInt(bytes.size)
                ensure(bytes.size)
                System.arraycopy(bytes, 0, buf, size, bytes.size)
                size += bytes.size
            }
        }

        fun writeStringList(values: List<String>) {
            writeVarInt(values.size)
            for (v in values) writeString(v)
        }

        fun toByteArray(): ByteArray = buf.copyOf(size)
    }

    private class ByteSource(private val buf: ByteArray) {
        private var pos = 0

        fun readByte(): Int {
            if (pos >= buf.size) throw IndexOutOfBoundsException("eof")
            return buf[pos++].toInt() and 0xFF
        }

        fun readInt(): Int {
            if (pos + 4 > buf.size) throw IndexOutOfBoundsException("eof")
            val v = ((buf[pos].toInt() and 0xFF) shl 24) or
                ((buf[pos + 1].toInt() and 0xFF) shl 16) or
                ((buf[pos + 2].toInt() and 0xFF) shl 8) or
                (buf[pos + 3].toInt() and 0xFF)
            pos += 4
            return v
        }

        private fun readVarInt(): Int {
            var result = 0
            var shift = 0
            while (true) {
                val b = readByte()
                result = result or ((b and 0x7F) shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                if (shift > 28) throw IllegalArgumentException("bad varint")
            }
        }

        fun readString(): String {
            val len = readVarInt()
            if (len < 0 || pos + len > buf.size) throw IndexOutOfBoundsException("eof")
            if (len == 0) return ""
            val s = String(buf, pos, len, Charsets.UTF_8)
            pos += len
            return s
        }

        fun readStringList(pool: HashMap<String, String>): List<String> {
            val n = readVarInt()
            if (n < 0 || n > 10_000) throw IllegalArgumentException("bad list")
            if (n == 0) return emptyList()
            val out = ArrayList<String>(n)
            for (i in 0 until n) out.add(pool.canonical(readString()))
            return out
        }
    }

    fun encodeStations(stations: List<RadioStation>): String {
        val writer = StringWriter(stations.size * 160 + 2)
        writeStations(writer, stations)
        return writer.toString()
    }

    /** 流式写入 JSON 数组，避免为 16MB 缓存再分配整份 CharSequence。 */
    fun writeStations(writer: Writer, stations: List<RadioStation>) {
        val sb = StringBuilder(32 * 1024)
        sb.append('[')
        var first = true
        for (s in stations) {
            if (!first) sb.append(',')
            first = false
            sb.append("{\"stationuuid\":")
            appendJsonString(sb, s.id)
            sb.append(",\"name\":")
            appendJsonString(sb, s.name)
            sb.append(",\"url_resolved\":")
            appendJsonString(sb, s.url)
            sb.append(",\"tags\":")
            appendJsonString(sb, s.tags)
            sb.append(",\"country\":")
            appendJsonString(sb, s.country)
            if (s.countryCode.isNotBlank()) {
                sb.append(",\"country_code\":")
                appendJsonString(sb, s.countryCode)
            }
            if (s.language.isNotBlank()) {
                sb.append(",\"language\":")
                appendJsonString(sb, s.language)
            }
            if (s.legacyIds.isNotEmpty()) {
                sb.append(",\"legacy_ids\":")
                appendJsonStringArray(sb, s.legacyIds)
            }
            sb.append(",\"city\":")
            appendJsonString(sb, s.city)
            sb.append(",\"favicon\":")
            appendJsonString(sb, s.favicon)
            sb.append(",\"codec\":")
            appendJsonString(sb, s.codec)
            sb.append(",\"bitrate\":").append(s.bitrate)
            sb.append(",\"homepage\":")
            appendJsonString(sb, s.homepage)
            if (s.homepageRaw.isNotBlank()) {
                sb.append(",\"homepage_raw\":")
                appendJsonString(sb, s.homepageRaw)
            }
            sb.append(",\"builtin\":").append(s.builtin)
            sb.append(",\"categories\":")
            appendJsonStringArray(sb, s.categories)
            sb.append(",\"subcategories\":")
            appendJsonStringArray(sb, s.subcategories)
            if (s.altUrls.isNotEmpty()) {
                sb.append(",\"alt_urls\":")
                appendJsonStringArray(sb, s.altUrls)
            }
            if (s.epgConfig.isNotBlank()) {
                sb.append(",\"epg_config\":")
                appendJsonString(sb, s.epgConfig)
            }
            if (s.nowPlayingConfig.isNotBlank()) {
                sb.append(",\"now_playing_config\":")
                appendJsonString(sb, s.nowPlayingConfig)
            }
            if (s.metaType.isNotBlank()) {
                sb.append(",\"meta_type\":")
                appendJsonString(sb, s.metaType)
            }
            if (s.lyricsOffsetMs != 0) sb.append(",\"lyrics_offset_ms\":").append(s.lyricsOffsetMs)
            if (s.hq) sb.append(",\"hq\":true")
            sb.append('}')
            if (sb.length >= 32 * 1024) {
                writer.write(sb.toString())
                sb.setLength(0)
            }
        }
        sb.append(']')
        if (sb.isNotEmpty()) writer.write(sb.toString())
    }

    private fun appendJsonStringArray(sb: StringBuilder, values: List<String>) {
        sb.append('[')
        for ((index, value) in values.withIndex()) {
            if (index > 0) sb.append(',')
            appendJsonString(sb, value)
        }
        sb.append(']')
    }

    private fun appendJsonString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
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
        if (extras.isEmpty()) {
            return primary.map { it.ensureClassified() }
        }
        val extrasReady = extras.map { if (it.url.isBlank() || it.name.isBlank()) it else it.ensureClassified() }
        val extrasKeys = ArrayList<List<String>>(extrasReady.size)
        val byKey = HashMap<String, RadioStation>(extrasReady.size * 2)
        val enrichByKey = HashMap<String, RadioStation>(extrasReady.size)
        val byId = HashMap<String, RadioStation>(extrasReady.size)
        val enrichById = HashMap<String, RadioStation>(extrasReady.size)
        for (s in extrasReady) {
            val keys = stationKeys(s)
            extrasKeys.add(keys)
            for (k in keys) {
                byKey.putIfAbsent(k, s)
                if (s.hasRadioMetadata()) enrichByKey.putIfAbsent(k, s)
            }
            if (s.id.isNotBlank()) {
                byId.putIfAbsent(s.id, s)
                if (s.hasRadioMetadata()) enrichById.putIfAbsent(s.id, s)
            }
        }
        val out = ArrayList<RadioStation>(primary.size + extrasReady.size)
        val usedKeys = HashSet<String>(primary.size * 3 + extrasReady.size)
        val usedIds = HashSet<String>(primary.size + extrasReady.size)
        for (s in primary) {
            val sourceKeys = stationKeys(s)
            val match = byId[s.id] ?: sourceKeys.firstNotNullOfOrNull { byKey[it] }
            val enrich = enrichById[s.id]
                ?: sourceKeys.firstNotNullOfOrNull { enrichByKey[it] }
                ?: match
            out.add(s.enrichFrom(enrich).ensureClassified())
            usedKeys.addAll(sourceKeys)
            if (s.id.isNotBlank()) usedIds.add(s.id)
        }
        for (i in extrasReady.indices) {
            val s = extrasReady[i]
            // 稀疏补全条目没有可播放地址 / 台名，只用于 enrich 已有电台，不能作为新台追加。
            if (s.url.isBlank() || s.name.isBlank()) continue
            if (s.id.isNotBlank() && s.id in usedIds) continue
            if (category != "all" && !s.matches(category)) continue
            val keys = extrasKeys[i]
            var duplicate = false
            for (k in keys) {
                if (k in usedKeys) {
                    duplicate = true
                    break
                }
            }
            if (!duplicate) {
                val enrich = enrichById[s.id]
                    ?: keys.firstNotNullOfOrNull { enrichByKey[it] }
                out.add(s.enrichFrom(enrich).ensureClassified())
                usedKeys.addAll(keys)
                if (s.id.isNotBlank()) usedIds.add(s.id)
            }
        }
        return out
    }

    /** 在线/旧缓存缺少元数据时，用同台的种子/在线结果补全；已有字段不覆盖。 */
    private fun RadioStation.hasRadioMetadata(): Boolean =
        favicon.isNotBlank() || homepage.isNotBlank() || country.isNotBlank() ||
            countryCode.isNotBlank() || language.isNotBlank() || legacyIds.isNotEmpty() ||
            codec.isNotBlank() || bitrate > 0 ||
            altUrls.isNotEmpty() || epgConfig.isNotBlank() || nowPlayingConfig.isNotBlank() ||
            metaType.isNotBlank() || city.isNotBlank() || lyricsOffsetMs != 0 || hq

    private fun RadioStation.enrichFrom(seed: RadioStation?): RadioStation {
        if (seed == null || seed === this) return this
        val needClass = categories.isEmpty() && seed.categories.isNotEmpty()
        val needMeta = (!hasRadioMetadata() && seed.hasRadioMetadata()) ||
            (favicon.isBlank() && seed.favicon.isNotBlank()) ||
            (homepage.isBlank() && homepageRaw.isBlank() && seed.homepage.isNotBlank()) ||
            (country.isBlank() && seed.country.isNotBlank()) ||
            (countryCode.isBlank() && seed.countryCode.isNotBlank()) ||
            (language.isBlank() && seed.language.isNotBlank()) ||
            seed.legacyIds.any { it !in legacyIds } ||
            (codec.isBlank() && seed.codec.isNotBlank()) ||
            (bitrate == 0 && seed.bitrate > 0) ||
            (altUrls.isEmpty() && seed.altUrls.isNotEmpty()) ||
            (epgConfig.isBlank() && seed.epgConfig.isNotBlank()) ||
            (nowPlayingConfig.isBlank() && seed.nowPlayingConfig.isNotBlank()) ||
            (metaType.isBlank() && seed.metaType.isNotBlank()) ||
            (city.isBlank() && seed.city.isNotBlank()) ||
            (lyricsOffsetMs == 0 && seed.lyricsOffsetMs != 0) ||
            (!hq && seed.hq)
        if (!needClass && !needMeta) return this
        return copy(
            favicon = if (favicon.isBlank()) seed.favicon else favicon,
            homepage = if (homepage.isBlank() && homepageRaw.isBlank()) seed.homepage else homepage,
            country = if (country.isBlank()) seed.country else country,
            countryCode = if (countryCode.isBlank()) seed.countryCode else countryCode,
            language = if (language.isBlank()) seed.language else language,
            legacyIds = (legacyIds + seed.legacyIds).distinct(),
            codec = if (codec.isBlank()) seed.codec else codec,
            bitrate = if (bitrate == 0) seed.bitrate else bitrate,
            tags = if (needClass) seed.tags else tags,
            categories = if (needClass) seed.categories else categories,
            subcategories = if (needClass) seed.subcategories else subcategories,
            city = if (city.isBlank()) seed.city else city,
            altUrls = if (altUrls.isEmpty()) seed.altUrls else altUrls,
            epgConfig = if (epgConfig.isBlank()) seed.epgConfig else epgConfig,
            nowPlayingConfig = if (nowPlayingConfig.isBlank()) seed.nowPlayingConfig else nowPlayingConfig,
            metaType = if (metaType.isBlank()) seed.metaType else metaType,
            lyricsOffsetMs = if (lyricsOffsetMs == 0) seed.lyricsOffsetMs else lyricsOffsetMs,
            hq = hq || seed.hq,
        )
    }

    private fun stationKeys(s: RadioStation): List<String> {
        val keys = ArrayList<String>(3)
        val url = s.url.trim().lowercase()
        if (url.isNotBlank()) keys.add("url:$url")
        val home = s.homepage.trim().lowercase()
            .removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')
        // 展示名可能带“ | DLF | MP3 128k”等后缀，取首段归一化，避免同名后缀导致跨源去重漏网。
        val nameRoot = normalizeKeyPart(s.name.substringBefore('|'))
        val country = normalizeKeyPart(s.country)
        // 不能只用裸台名或裸主页：不同地区的 “Radio 1” 会撞名，同一广播集团多个台也会共用官网。
        if (home.isNotBlank() && nameRoot.isNotBlank()) keys.add("hn:$home|$nameRoot")
        if (nameRoot.isNotBlank() && country.isNotBlank()) keys.add("nc:$nameRoot|$country")
        // SomaFM 同频道有不同码率/格式的镜像台（如 “SomaFM Beat Blender (128k MP3)”），按官方频道页归并到内置台。
        somaChannelKey(s.homepage)?.let { keys.add("soma:$it") }
        // deroverda 等目录的 “SomaFM - Drone Zone” 不带频道页，仅有通用 /listen/ 主页；用归一化台名兜底。
        if (nameRoot.startsWith("somafm ")) keys.add("somaname:$nameRoot")
        return keys
    }

    private fun normalizeKeyPart(raw: String): String =
        raw.trim().lowercase().replace(NON_ALNUM, " ").trim()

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

private fun HashMap<String, String>.canonical(value: String): String {
    if (value.isEmpty()) return value
    return get(value) ?: value.also { put(value, it) }
}

/** 轻量 JSON 流式读取器：只解析电台目录需要的字段，避免 org.json 整文件 DOM 解析带来的内存峰值。 */
private class JsonSource(private val reader: Reader) {
    private val buffer = CharArray(64 * 1024)
    private var length = 0
    private var position = 0
    private var eof = false

    private fun refill() {
        if (eof) return
        val n = reader.read(buffer)
        if (n <= 0) {
            eof = true
            length = 0
            position = 0
        } else {
            length = n
            position = 0
        }
    }

    fun peek(): Int {
        if (position >= length) {
            refill()
            if (position >= length) return -1
        }
        return buffer[position].code
    }

    fun next(): Int {
        val c = peek()
        if (c >= 0) position++
        return c
    }

    fun skipWs() {
        while (true) {
            val c = peek()
            if (c == 32 || c == 10 || c == 13 || c == 9 || c == 0xFEFF) position++ else return
        }
    }

    fun readString(): String {
        skipWs()
        if (next() != '"'.code) throw IllegalArgumentException("expected JSON string")
        val sb = StringBuilder(32)
        while (true) {
            val c = next()
            if (c < 0) throw IllegalArgumentException("unterminated JSON string")
            if (c == '"'.code) return sb.toString()
            if (c == '\\'.code) {
                when (val escaped = next()) {
                    '"'.code -> sb.append('"')
                    '\\'.code -> sb.append('\\')
                    '/'.code -> sb.append('/')
                    'b'.code -> sb.append('\b')
                    'f'.code -> sb.append('\u000C')
                    'n'.code -> sb.append('\n')
                    'r'.code -> sb.append('\r')
                    't'.code -> sb.append('\t')
                    'u'.code -> {
                        var code = 0
                        repeat(4) { code = (code shl 4) or hex(next()) }
                        sb.append(code.toChar())
                    }
                    else -> throw IllegalArgumentException("unsupported JSON escape \\${escaped.toChar()}")
                }
            } else {
                sb.append(c.toChar())
            }
        }
    }

    private fun hex(c: Int): Int = when (c) {
        in '0'.code..'9'.code -> c - '0'.code
        in 'a'.code..'f'.code -> c - 'a'.code + 10
        in 'A'.code..'F'.code -> c - 'A'.code + 10
        else -> throw IllegalArgumentException("invalid unicode escape")
    }

    fun readScalar(): String {
        skipWs()
        val first = peek()
        if (first < 0) return ""
        if (first == '"'.code) return readString()
        if (first == '{'.code || first == '['.code) {
            skipValue()
            return ""
        }
        val sb = StringBuilder(16)
        while (true) {
            val c = peek()
            if (
                c < 0 || c == ','.code || c == '}'.code || c == ']'.code || c == ':'.code ||
                c == '['.code || c == '{'.code || c == 32 || c == 10 || c == 13 || c == 9
            ) break
            sb.append(next().toChar())
        }
        val token = sb.toString()
        return if (token == "null") "" else token
    }

    fun readInt(): Int {
        val raw = readScalar().trim()
        return raw.toIntOrNull() ?: raw.toDoubleOrNull()?.toInt() ?: 0
    }

    fun readBoolean(): Boolean = readScalar().trim().equals("true", ignoreCase = true)

    fun readStringArray(): List<String> {
        skipWs()
        val first = peek()
        if (first == '['.code) {
            next()
            val out = ArrayList<String>(2)
            skipWs()
            if (peek() == ']'.code) {
                next()
                return out
            }
            while (true) {
                skipWs()
                val value = if (peek() == '"'.code) readString() else readScalar()
                val trimmed = value.trim()
                if (trimmed.isNotEmpty()) out.add(trimmed)
                skipWs()
                when (next()) {
                    ','.code -> Unit
                    ']'.code -> return out
                    else -> throw IllegalArgumentException("expected ',' or ']' in string array")
                }
            }
        }
        if (first == '"'.code) {
            val raw = readString()
            if (raw.isBlank()) return emptyList()
            return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }
        if (first == '{'.code) {
            skipValue()
            return emptyList()
        }
        readScalar()
        return emptyList()
    }

    fun skipValue() = skipValue(0)

    private fun skipValue(depth: Int) {
        if (depth > MAX_NESTING_DEPTH) throw IllegalArgumentException("JSON 嵌套过深")
        skipWs()
        when (peek()) {
            '"'.code -> {
                readString()
                return
            }
            '{'.code -> {
                next()
                skipWs()
                if (peek() == '}'.code) {
                    next()
                    return
                }
                while (true) {
                    skipWs()
                    readString()
                    skipWs()
                    if (next() != ':'.code) throw IllegalArgumentException("expected ':'")
                    skipValue(depth + 1)
                    skipWs()
                    when (next()) {
                        ','.code -> Unit
                        '}'.code -> return
                        else -> throw IllegalArgumentException("expected ',' or '}'")
                    }
                }
            }
            '['.code -> {
                next()
                skipWs()
                if (peek() == ']'.code) {
                    next()
                    return
                }
                while (true) {
                    skipValue(depth + 1)
                    skipWs()
                    when (next()) {
                        ','.code -> Unit
                        ']'.code -> return
                        else -> throw IllegalArgumentException("expected ',' or ']'")
                    }
                }
            }
            -1 -> return
            else -> readScalar()
        }
    }

    private companion object {
        const val MAX_NESTING_DEPTH = 32
    }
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
 *
 * 性能约定：
 * - 磁盘缓存带 `catalog.meta.json`，记录 schema 与种子版本；命中且版本一致时直接流式读缓存返回，
 *   完全不解析 17MB 内置种子；种子版本变化时只做一次合并并重写缓存。
 * - 内存缓存按完整目录复用；多协程并发 fetch 用 Mutex single-flight，避免重复解析种子/缓存。
 */
class RadioRepository(
    private val cacheRoot: File? = null,
    private val seedLoader: (() -> String?)? = null,
    private val seedVersion: String? = null,
    private val backgroundScope: CoroutineScope? = null,
    /** 流式种子读取器：测试或本地注入用；正式 App 不内置目录，种子为空时走线上完整目录。 */
    private val seedReaderLoader: (() -> java.io.Reader?)? = null,
) {

    private val hasInjectedSeed: Boolean get() = seedLoader != null || seedReaderLoader != null

    private data class Loaded(val stations: List<RadioStation>, val fallback: Boolean)

    private data class OnlineFetch(val stations: List<RadioStation>, val hostedAt: String? = null)

    private data class HostedUpdate(val stations: List<RadioStation>, val generatedAt: String? = null)

    private val loadMutex = Mutex()
    /** 在线源并发上限：~38 路 HTTP 请求同时发出会打满移动网络连接/唤醒射频，限 6 路并发即可。 */
    private val fetchGate = Semaphore(NETWORK_FETCH_CONCURRENCY)

    @Volatile
    private var refreshing = false

    @Volatile
    private var memoryStations: List<RadioStation>? = null

    @Volatile
    private var memoryAt: Long = 0L

    @Volatile
    private var memoryFallback: Boolean = false

    /** 内存代次：clearMemory 后递增，让清理前启动的后台刷新不再把 37k 目录写回内存。 */
    @Volatile
    private var memoryEpoch: Int = 0

    /** 在途的后台在线刷新任务：宿主释放内存时一并取消，避免它把旧目录与合并结果一直握到全部在线源返回。 */
    private var refreshJob: Job? = null

    /**
     * 释放完整目录（37k 台）的内存缓存：进程退后台 / 系统内存吃紧时由宿主调用，
     * 目录本身可从磁盘缓存（catalog.json）或种子重建，下次进入电台页再读。
     */
    fun clearMemory() {
        memoryEpoch++
        memoryStations = null
        memoryAt = 0L
        memoryFallback = false
        refreshJob?.cancel()
        refreshJob = null
        refreshing = false
    }

    suspend fun fetch(category: String = "all", force: Boolean = false): Pair<List<RadioStation>, Boolean> {
        if (!force) {
            memoryFastPath()?.let { return filterCategory(it.stations, category) to it.fallback }
        }
        val loaded = loadMutex.withLock {
            if (!force) {
                memoryFastPath()?.let { return@withLock it }
            }
            loadCatalogLocked(force)
        }
        return filterCategory(loaded.stations, category) to loaded.fallback
    }

    /**
     * 进入电台页时调用：先读版本文件，仅当远端版本与本地缓存不一致时沿增量链更新；
     * 增量链缺失或损坏才回退整份目录。无更新返回 null。
     */
    suspend fun checkForUpdates(): List<RadioStation>? {
        val localAt = cacheMetaHostedAt()
        if (localAt.isBlank()) return null
        val base = memoryStations?.takeIf { it.isNotEmpty() }
            ?: withContext(Dispatchers.IO) { readCache()?.takeIf { it.isNotEmpty() } }
            ?: return null
        val epoch = memoryEpoch
        val hosted = withContext(Dispatchers.IO) {
            runCatching { fetchCatalogUpdate(localAt, base) }.getOrNull()
        } ?: return null
        if (hosted.stations.isEmpty() || hosted.generatedAt.isNullOrBlank()) return null
        return loadMutex.withLock {
            if (memoryEpoch != epoch) return@withLock null
            val merged = RadioParsing.mergeStations(RadioCatalogSources.fallbackStations(), hosted.stations, "all")
            writeCache(merged, "online", hosted.generatedAt)
            remember(merged, false)
            merged
        }
    }

    private fun memoryFastPath(): Loaded? {
        val memory = memoryStations ?: return null
        val age = System.currentTimeMillis() - memoryAt
        if (memory.isEmpty() || age !in 0..CACHE_TTL_MS) return null
        return Loaded(memory, memoryFallback)
    }

    private suspend fun loadCatalogLocked(force: Boolean): Loaded {
        val fallback = RadioCatalogSources.fallbackStations()
        val readStart = System.nanoTime()
        val cached = if (!force) readCache() else null
        if (!force) {
            StartupTrace.mark("repo.readCache(n=${cached?.size ?: -1}) ${(System.nanoTime() - readStart) / 1_000_000}ms")
        }
        val metaMatches = cacheMetaMatches()
        val cacheIsFresh = cacheFresh()
        val cachedSource = cacheMetaSource()

        // 1) 快速路径：命中缓存且种子版本未漂移时，只流式读缓存；离线种子缓存带 fallback 标记。
        if (!force && cacheIsFresh && metaMatches && cached != null && cached.isNotEmpty()) {
            val offlineOnly = cachedSource == "offline"
            // 在线缓存也做一次轻量版本探测：版本文件一致就只读几 KB，不同才后台下载完整目录。
            if (!hasInjectedSeed && (offlineOnly || backgroundScope != null)) scheduleBackgroundRefresh(cached)
            remember(cached, offlineOnly)
            return Loaded(cached, offlineOnly)
        }

        // 2) 强制刷新：同步抓在线源（用户主动点重试）；成功则合并当前共享种子并写 online 缓存。
        if (force) {
            val online = fetchOnline()
            if (online.stations.isNotEmpty()) {
                // hosted 包未变化时会跳过下载，此时以已有缓存为底保留上轮补全字段。
                val base = if (online.hostedAt == null) {
                    readCache()?.takeIf { it.isNotEmpty() } ?: loadSeedStations()
                } else {
                    emptyList()
                }
                val merged = RadioParsing.mergeStations(fallback, online.stations + base, "all")
                writeCache(merged, "online", online.hostedAt)
                remember(merged, false)
                return Loaded(merged, false)
            }
            val stale = readCache()?.takeIf { it.isNotEmpty() }
            if (stale != null) {
                if (metaMatches) {
                    // 版本一致（没有新目录）且本地缓存正常：强制刷新仍算在线可用，不切回离线提示。
                    remember(stale, false)
                    return Loaded(stale, false)
                }
                val merged = RadioParsing.mergeStations(fallback, stale + loadSeedStations(), "all")
                remember(merged, true)
                return Loaded(merged, true)
            }
            val offline = RadioParsing.mergeStations(fallback, loadSeedStations(), "all")
            remember(offline, true)
            return Loaded(offline, true)
        }

        // 3) 非强制且缓存存在（过期、版本漂移或旧版无 meta）：先用本地目录秒开，在线刷新放后台。
        if (cached != null && cached.isNotEmpty()) {
            val offlineOnly = metaMatches && cachedSource == "offline"
            val merged = if (metaMatches) {
                cached
            } else {
                // 种子版本变化：用新种子补一轮分类，同时保留旧缓存里的在线长尾。
                RadioParsing.mergeStations(fallback, cached + loadSeedStations(), "all")
            }
            if (!metaMatches || !cacheIsFresh) {
                val source = when {
                    !metaMatches -> "online"
                    offlineOnly -> "offline"
                    else -> cachedSource.ifBlank { "online" }
                }
                writeCache(merged, source)
            }
            if (!metaMatches || !cacheIsFresh || offlineOnly) scheduleBackgroundRefresh(merged)
            val useFallback = !cacheIsFresh || offlineOnly
            remember(merged, useFallback)
            return Loaded(merged, useFallback)
        }

        // 4) 首次冷启动（无缓存）：
        // 正式 App 不内置种子 -> 同步拉取线上完整目录（离线/失败时退回内置小兜底并后台重试）；
        // 测试/本地注入种子 -> 直接以种子构建离线目录并后台刷新。
        if (!hasInjectedSeed) {
            val full = runCatching {
                withContext(Dispatchers.IO) { fetchCatalogUpdate("", emptyList()) }
            }.getOrNull()
            if (full != null && full.stations.isNotEmpty()) {
                val merged = RadioParsing.mergeStations(fallback, full.stations, "all")
                writeCache(merged, "online", full.generatedAt)
                remember(merged, false)
                return Loaded(merged, false)
            }
        }
        val offline = RadioParsing.mergeStations(fallback, loadSeedStations(), "all")
        writeCache(offline, "offline")
        remember(offline, true)
        if (backgroundScope != null && !hasInjectedSeed) scheduleBackgroundRefresh(offline)
        return Loaded(offline, true)
    }

    /**
     * 后台刷新在线增量：不阻塞首屏、不重新解析 17MB 种子（以当前离线/缓存目录作为长尾基础），
     * 成功后写回 online 缓存与内存，下次启动直接命中版本化缓存。
     */
    private fun scheduleBackgroundRefresh(base: List<RadioStation>) {
        val scope = backgroundScope ?: return
        if (refreshing) return
        refreshing = true
        val epoch = memoryEpoch
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val online = fetchOnline()
                if (online.stations.isEmpty()) return@launch
                loadMutex.withLock {
                    // 宿主已释放内存（退后台 / 内存吃紧）后，在线刷新直接放弃合并与落盘：
                    // 合并 37k+ 在线源要再分配 ~20MB 堆并写 16MB 缓存，正是后台最不该做的事。
                    if (memoryEpoch != epoch) return@withLock
                    val fallback = RadioCatalogSources.fallbackStations()
                    val merged = if (online.hostedAt != null) {
                        // 增量/整份下载都返回完整目录；不能再把旧目录拼回去，否则已删除条目会复活。
                        RadioParsing.mergeStations(fallback, online.stations, "all")
                    } else {
                        RadioParsing.mergeStations(fallback, online.stations + base, "all")
                    }
                    writeCache(merged, "online", online.hostedAt)
                    remember(merged, false)
                }
            } catch (_: CancellationException) {
                // 进程退出/作用域取消/宿主释放内存：保留离线缓存，下次进电台页再刷新。
            } catch (_: Exception) {
                // 后台刷新失败不打扰用户；离线目录继续可用，banner 可手动重试。
            } finally {
                // 只有自己仍是当前刷新任务时才复位：clearMemory 取消旧任务后可能已启动新任务。
                if (refreshJob === coroutineContext[Job]) {
                    refreshing = false
                    refreshJob = null
                }
            }
        }
        refreshJob = job
        job.start()
    }

    private fun loadSeedStations(): List<RadioStation> {
        val t0 = System.nanoTime()
        val loaded = runCatching {
            if (seedReaderLoader != null) {
                seedReaderLoader()?.use { reader -> RadioParsing.parseStations(reader) } ?: emptyList()
            } else {
                seedLoader?.invoke()?.let { RadioParsing.parseStations(it) } ?: emptyList()
            }
        }.getOrDefault(emptyList())
        StartupTrace.mark("repo.loadSeed(n=${loaded.size}) ${(System.nanoTime() - t0) / 1_000_000}ms")
        return loaded
    }

    private fun remember(stations: List<RadioStation>, fallback: Boolean) {
        memoryStations = stations
        memoryAt = System.currentTimeMillis()
        memoryFallback = fallback
    }

    private suspend fun fetchOnline(): OnlineFetch = coroutineScope {
        // 完整目录已包含所有来源与字段补全；先读版本文件，不同才走增量链，链缺失才回退整份。
        val hosted = withContext(Dispatchers.IO) {
            val localAt = cacheMetaHostedAt()
            val base = memoryStations?.takeIf { it.isNotEmpty() }
                ?: readCache()?.takeIf { it.isNotEmpty() }
                ?: emptyList()
            runCatching { fetchCatalogUpdate(localAt, base) }.getOrNull()
                ?: HostedUpdate(emptyList(), null)
        }
        OnlineFetch(hosted.stations, hosted.generatedAt)
    }

    /** 先读轻量更新时间：与本地不一致时优先沿 from→to 增量链更新，链不可用才整份下载。 */
    private fun fetchCatalogUpdate(localAt: String, base: List<RadioStation>): HostedUpdate = try {
        val versionRaw = runCatching { get(RADIO_FULL_VERSION_URL, "application/json,*/*;q=0.8") }.getOrNull()
        val remoteAt = versionRaw?.let { RadioParsing.parseUpdateVersion(it) }
        if (remoteAt != null) {
            if (!RadioParsing.updateVersionDiffers(remoteAt, localAt)) {
                HostedUpdate(emptyList(), null)
            } else {
                val patched = if (localAt.isNotBlank() && base.isNotEmpty()) {
                    runCatching { applyDeltaChain(base, localAt, versionRaw, remoteAt) }.getOrNull()
                } else null
                if (patched != null && patched.isNotEmpty()) {
                    HostedUpdate(patched, remoteAt)
                } else {
                    val stations = getStationsStreaming(RADIO_FULL_URL)
                    if (stations.isEmpty()) HostedUpdate(emptyList(), null)
                    else HostedUpdate(stations, remoteAt)
                }
            }
        } else if (localAt.isNotBlank()) {
            // 版本文件暂不可用且本地已有目录：不反复拉 19MB，保留本地。
            HostedUpdate(emptyList(), null)
        } else {
            val stations = getStationsStreaming(RADIO_FULL_URL)
            HostedUpdate(stations, null)
        }
    } catch (_: Exception) {
        HostedUpdate(emptyList(), null)
    }

    private fun radioDataUrl(file: String): String {
        if (file.startsWith("https://", ignoreCase = true) || file.startsWith("http://", ignoreCase = true)) return file
        val base = RADIO_FULL_URL.substringBeforeLast('/')
        return "$base/${file.trimStart('/')}"
    }

    /** 沿版本文件的 deltas 链把本地完整目录推到远端版本；任一步缺失/损坏返回 null 由调用方整份下载。 */
    private fun applyDeltaChain(
        base: List<RadioStation>,
        localAt: String,
        versionRaw: String,
        remoteAt: String,
    ): List<RadioStation>? {
        val refs = RadioParsing.parseDeltaRefs(versionRaw)
        if (refs.isEmpty()) return null
        val byFrom = HashMap<String, RadioParsing.RadioDeltaRef>(refs.size * 2)
        refs.forEach { byFrom.putIfAbsent(it.from, it) }
        val byId = LinkedHashMap<String, RadioStation>(base.size * 2)
        base.forEach { byId[it.id] = it }
        var current = localAt
        var steps = 0
        while (current != remoteAt) {
            if (++steps > 32) return null
            val ref = byFrom[current] ?: return null
            if (ref.to == current) return null
            val raw = get(radioDataUrl(ref.file), "application/json,*/*;q=0.8", readTimeoutMs = 20_000)
            val meta = RadioParsing.parseDeltaMeta(raw) ?: return null
            if (meta.from != current || meta.to != ref.to) return null
            val changed = RadioParsing.parseStations(raw)
            val removed = RadioParsing.parseDeltaRemoved(raw)
            for (station in changed) byId[station.id] = station
            for (id in removed) byId.remove(id)
            current = ref.to
        }
        return byId.values.toList()
    }

    /** 流式解析完整目录数组，不把 19MB 原文常驻为 String。 */
    private fun getStationsStreaming(url: String): List<RadioStation> {
        val conn = NetRoute.open(url, NetKind.CATALOG).apply {
            connectTimeout = 6_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", DEFAULT_USER_AGENT)
            setRequestProperty("Accept", "application/json,*/*;q=0.8")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                RadioParsing.parseStations(reader)
            }
        } finally {
            conn.disconnect()
        }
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
        withContext(Dispatchers.IO) { fetchGate.withPermit { getJsDelivr(path) } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun <T> safeList(block: () -> List<T>): List<T> = try {
        withContext(Dispatchers.IO) { fetchGate.withPermit { block() } }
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
        readTimeoutMs: Int = 8_000,
    ): String {
        val conn = NetRoute.open(url, NetKind.CATALOG).apply {
            connectTimeout = 4_000
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", accept)
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return BoundedHttp.readText(conn, BoundedHttp.MAX_CATALOG_BYTES)
        } finally {
            conn.disconnect()
        }
    }

    private fun filterCategory(stations: List<RadioStation>, category: String): List<RadioStation> =
        if (category == "all") stations else stations.filter { it.matches(category) }

    private fun cacheFile(): File? {
        val dir = cacheRoot ?: return null
        runCatching { dir.mkdirs() }
        return File(dir, CACHE_BIN_NAME)
    }

    /** 旧版（schema ≤ 3）的 JSON 缓存文件，仅用于升级后首次读取与清理。 */
    private fun legacyCacheFile(): File? {
        val dir = cacheRoot ?: return null
        return File(dir, LEGACY_CACHE_NAME)
    }

    private fun metaFile(): File? = cacheRoot?.let { File(it, CACHE_META_NAME) }

    private fun readCache(): List<RadioStation>? {
        val f = cacheFile() ?: return null
        val fromBinary = runCatching {
            if (!f.isFile || f.length() <= 16) null
            else RadioParsing.decodeBinary(f.readBytes())?.takeIf { it.isNotEmpty() }
        }.getOrNull()
        if (fromBinary != null) return fromBinary
        // 兼容旧版 JSON 缓存：读到后下次写盘会换成二进制并删除旧文件。
        val legacy = legacyCacheFile() ?: return null
        return runCatching {
            if (!legacy.isFile || legacy.length() <= 2) null
            else legacy.bufferedReader(Charsets.UTF_8).use { RadioParsing.parseStations(it) }.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun cacheAgeMs(): Long {
        val primary = cacheFile() ?: return Long.MAX_VALUE
        val legacy = legacyCacheFile()
        // 刚升级、尚未重写成二进制时，旧版 JSON 缓存的新鲜度仍按它自己的修改时间算。
        val f = when {
            primary.isFile -> primary
            legacy != null && legacy.isFile -> legacy
            else -> return Long.MAX_VALUE
        }
        return System.currentTimeMillis() - f.lastModified()
    }

    private fun cacheFresh(): Boolean {
        val age = cacheAgeMs()
        return age in 0..CACHE_TTL_MS
    }

    private fun readMeta(): JSONObject? {
        val f = metaFile() ?: return null
        if (!f.isFile) return null
        return runCatching { JSONObject(f.readText(Charsets.UTF_8)) }.getOrNull()
    }

    private fun cacheMetaSource(): String = readMeta()?.optString("source").orEmpty()

    private fun cacheMetaHostedAt(): String = readMeta()?.optString("hosted_at").orEmpty()

    private fun cacheMetaMatches(): Boolean {
        val meta = readMeta() ?: return false
        return runCatching {
            meta.optInt("schema") == CACHE_SCHEMA &&
                meta.optString("seed_version") == (seedVersion ?: "") &&
                meta.optInt("count") > 0
        }.getOrDefault(false)
    }

    private fun writeCache(stations: List<RadioStation>, source: String, hostedAt: String? = null) {
        val target = cacheFile() ?: return
        runCatching {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeBytes(RadioParsing.encodeBinary(stations))
            AtomicFiles.replace(tmp, target)
            legacyCacheFile()?.let { legacy -> if (legacy.isFile) legacy.delete() }
        }
        val meta = metaFile() ?: return
        val previousHostedAt = cacheMetaHostedAt()
        runCatching {
            val tmp = File(meta.parentFile, "${meta.name}.tmp")
            val doc = JSONObject()
                .put("schema", CACHE_SCHEMA)
                .put("seed_version", seedVersion ?: "")
                .put("source", source)
                .put("count", stations.size)
                .put("saved_at", System.currentTimeMillis())
            val effectiveHostedAt = hostedAt?.trim().orEmpty().ifEmpty { previousHostedAt }
            if (effectiveHostedAt.isNotBlank()) doc.put("hosted_at", effectiveHostedAt)
            tmp.writeText(doc.toString(), Charsets.UTF_8)
            AtomicFiles.replace(tmp, meta)
        }
    }

    private fun radioBrowserUrl(query: String): String =
        "https://de1.api.radio-browser.info/json/stations/search?limit=100&$query&hidebroken=true&order=clickcount&reverse=true"

    companion object {
        /** 电台在线刷新时同时在飞的 HTTP 请求上限。 */
        const val NETWORK_FETCH_CONCURRENCY = 6
        const val CACHE_TTL_MS = 12 * 60 * 60 * 1000L
        const val CACHE_SCHEMA = 6
        /** 紧凑二进制缓存文件；[CACHE_SCHEMA] 变化时旧文件由 meta 校验或格式头自然失效并重建。 */
        const val CACHE_BIN_NAME = "catalog.bin"
        const val LEGACY_CACHE_NAME = "catalog.json"
        const val CACHE_META_NAME = "catalog.meta.json"
        const val COOLTV_CATALOG_URL = "https://cooltv.top/radio_public.json"
        /** GitHub Pages 托管的在线补全包（旧版稀疏增量，保留给解析测试/兼容）。 */
        const val RADIO_UPDATE_URL = "https://lzoreal.github.io/MyTranscript-GPUI/data/radio-catalog-update.json"
        const val RADIO_UPDATE_VERSION_URL = "https://lzoreal.github.io/MyTranscript-GPUI/data/radio-catalog-version.json"
        /** 完整电台目录：App 不再内置种子，首次启动或版本变化时下载整份并写入磁盘缓存。 */
        const val RADIO_FULL_URL = "https://lzoreal.github.io/MyTranscript-GPUI/data/radio-catalog-full.json"
        const val RADIO_FULL_VERSION_URL = "https://lzoreal.github.io/MyTranscript-GPUI/data/radio-catalog-full-version.json"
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