package com.myt.cover.feature.yearend

import org.json.JSONArray
import org.json.JSONObject

/**
 * 年度榜单档案（纯数据模型 / 解析 / 筛选），与 Windows `crates/mt-core/src/year_end.rs` 1:1 同口径。
 * 数据快照由 `D:\gpui-probe\data\year-end-lists.json` 构建，Android 随包内置 `assets/year-end-lists.json`。
 * 这里不做网络与文件 IO：只负责 schema 校验、兼容读取与筛选。
 */
object YearEndSchema {
    const val VERSION = 1
}

data class YearEndCoverage(
    val collected: Int = 0,
    val total: Int = 0,
)

data class YearEndEntry(
    val rank: Int? = null,
    val name: String = "",
    val subtitle: String = "",
    val showId: String = "",
    /** 作品型条目：`episode` / `live_recording` / `guest` / `soundtrack`；普通节目条目为 `show`。 */
    val entryType: String = "show",
) {
    val isPiece: Boolean get() = entryType.isNotEmpty() && entryType != "show"
    val entryTypeLabel: String get() = entryTypeLabel(entryType)
}

data class YearEndSection(
    val name: String = "",
    val title: String = "",
    val ranked: Boolean = false,
    val entries: List<YearEndEntry> = emptyList(),
) {
    val displayTitle: String?
        get() = if (name == "overall" || title.trim().isEmpty()) null else title
}

data class YearEndList(
    val id: String = "",
    val outlet: String = "",
    val year: Int = 0,
    val title: String = "",
    val url: String = "",
    val language: String = "",
    /** 榜单对象：`show`（默认）/ `episode` / `channel`。 */
    val subject: String = "show",
    /** `ranked` / `unranked` / `alphabetical` */
    val kind: String = "",
    /** `editorial` / `industry_award` / `platform_chart` / `audience_metric` / `audience_choice` / `genre_selection` */
    val sourceType: String = "",
    /** `complete` / `partial` */
    val completeness: String = "",
    val coverage: YearEndCoverage = YearEndCoverage(),
    val note: String = "",
    val sections: List<YearEndSection> = emptyList(),
) {
    val entryCount: Int get() = sections.sumOf { it.entries.size }

    /** 与 Windows `YearList::coverage_text` 同口径：完整收录只报条数；部分收录补「已收录 / 原榜」。 */
    fun coverageText(): String {
        val n = entryCount
        if (completeness == "partial" || (coverage.total > coverage.collected && coverage.total > 0)) {
            val total = if (coverage.total > 0) coverage.total else n
            return "${coverage.collected} / $total 条"
        }
        return "$n 条"
    }

    /** 聚焦区口径：已收录条数至少为实际条目数（原榜分榜未编号时 coverage 可能偏小）。 */
    val coveredCount: Int get() = coverage.collected.coerceAtLeast(entryCount)
    val totalCount: Int get() = if (coverage.total > 0) coverage.total else entryCount
    val partial: Boolean get() = coveredCount < totalCount || completeness == "partial"

    val kindLabel: String get() = kindLabel(kind)
    val languageLabel: String get() = languageLabel(language)
    val sourceTypeLabel: String get() = sourceTypeLabel(sourceType)
    val subjectLabel: String get() = subjectLabel(subject)
    val isShowList: Boolean get() = subject.isEmpty() || subject == "show"
    val subjectKey: String get() = subject.ifEmpty { "show" }
}

data class YearEndShow(
    val id: String = "",
    val name: String = "",
    val language: String = "",
    val aliases: List<String> = emptyList(),
    val feedUrl: String? = null,
    val artwork: String? = null,
    val author: String? = null,
    val genre: String? = null,
    val episodeCount: Int = 0,
    val appleId: Long? = null,
    val appleName: String? = null,
    val appleUrl: String? = null,
    val resolution: String = "",
    val resolutionNote: String = "",
    val feedStatus: String = "",
    val feedStatusNote: String = "",
) {
    val hasHttpFeed: Boolean
        get() = feedUrl?.let { it.startsWith("http://") || it.startsWith("https://") } == true

    /** 旧快照没有 feedStatus：有 http feed 视为 available，否则 unresolved。 */
    val effectiveFeedStatus: String
        get() = feedStatus.ifEmpty { if (hasHttpFeed) "available" else "unresolved" }

    val subscribable: Boolean
        get() = hasHttpFeed && effectiveFeedStatus == "available"

    val feedStatusLabel: String get() = feedStatusLabel(effectiveFeedStatus)
}

data class YearEndArchive(
    val schemaVersion: Int = YearEndSchema.VERSION,
    val generatedAt: String = "",
    val lists: List<YearEndList> = emptyList(),
    val shows: List<YearEndShow> = emptyList(),
) {
    private val showIndex: Map<String, YearEndShow> by lazy { shows.associateBy { it.id } }

    fun show(id: String): YearEndShow? = showIndex[id]

    /** 去重后的年份，从新到旧（保持快照中首次出现顺序后再降序）。 */
    fun years(): List<Int> {
        val seen = LinkedHashSet<Int>()
        lists.forEach { seen += it.year }
        return seen.sortedDescending()
    }

    /** 按榜单出现顺序去重后的来源名称。 */
    fun outlets(): List<String> {
        val seen = LinkedHashSet<String>()
        lists.forEach { seen += it.outlet }
        return seen.toList()
    }

    val entryCount: Int get() = lists.sumOf { it.entryCount }

    val unresolvedShows: Int get() = shows.count { !it.subscribable }

    /** 来源类型筛选条：固定顺序，仅列出当前快照里真实出现的类型。 */
    fun presentSourceTypes(): List<String> =
        SOURCE_TYPE_ORDER.filter { key -> lists.any { it.sourceType == key } }

    /** 数量口径：按年 / 语言 / 类型 / 对象统计（与 Windows 年份条附带的榜数一致）。 */
    fun countForYear(year: Int, language: String = "", sourceType: String = "", subject: String = ""): Int =
        lists.count { it.year == year && matchesFilters(it, language, sourceType, subject) }

    fun countFor(language: String = "", sourceType: String = "", subject: String = ""): Int =
        lists.count { matchesFilters(it, language, sourceType, subject) }

    /**
     * 节目上榜记录（最多 3 条），口径同 Windows `open_podcast_detail`：
     * 有名次 → 「媒体 年份 · 第 N 名」；分榜有标题 → 「媒体 年份 · 小标题」；否则「媒体 年份 收录」。
     */
    fun ranksFor(showId: String, limit: Int = 3): List<String> {
        val out = ArrayList<String>(limit)
        for (list in lists) {
            if (out.size >= limit) break
            for (section in list.sections) {
                val entry = section.entries.firstOrNull { it.showId.isNotEmpty() && it.showId == showId } ?: continue
                val label = when {
                    entry.rank != null -> "${list.outlet} ${list.year} · 第 ${entry.rank} 名"
                    section.displayTitle != null -> "${list.outlet} ${list.year} · ${section.displayTitle}"
                    else -> "${list.outlet} ${list.year} 收录"
                }
                if (label !in out) out += label
                break
            }
        }
        return out
    }

    companion object {
        /** 只接受 `1..=SCHEMA_VERSION`；缺省按当前版本兼容读取，更高版本 / 损坏返回 null 交内置快照兜底。 */
        fun parse(text: String): YearEndArchive? = runCatching {
            val root = JSONObject(text)
            val version = if (root.has("schemaVersion") && !root.isNull("schemaVersion")) {
                root.optInt("schemaVersion", YearEndSchema.VERSION)
            } else {
                YearEndSchema.VERSION
            }
            if (version == 0 || version > YearEndSchema.VERSION) return null
            YearEndArchive(
                schemaVersion = version,
                generatedAt = root.str("generatedAt"),
                lists = root.optJSONArray("lists").objects().map { it.toYearList() },
                shows = root.optJSONArray("shows").objects().map { it.toShow() },
            )
        }.getOrNull()
    }
}

/** 与 Windows `ArchiveFilter` 同口径；空串 / null 表示不限。 */
data class YearEndFilter(
    val year: Int? = null,
    val outlet: String? = null,
    val language: String? = null,
    val sourceType: String? = null,
    val subject: String? = null,
) {
    fun matches(list: YearEndList): Boolean =
        (year == null || list.year == year) &&
            (outlet == null || list.outlet == outlet) &&
            (language == null || list.language == language) &&
            (sourceType == null || list.sourceType == sourceType) &&
            (subject == null || subject.isEmpty() || list.subjectKey == subject)
}

fun filterYearEndLists(archive: YearEndArchive, filter: YearEndFilter): List<YearEndList> =
    archive.lists.filter { filter.matches(it) }

fun filterYearEndLists(
    archive: YearEndArchive,
    year: Int?,
    language: String = "",
    sourceType: String = "",
    subject: String = "",
): List<YearEndList> = archive.lists.filter {
    (year == null || it.year == year) && matchesFilters(it, language, sourceType, subject)
}

private fun matchesFilters(list: YearEndList, language: String, sourceType: String, subject: String): Boolean =
    (language.isEmpty() || list.language == language) &&
        (sourceType.isEmpty() || list.sourceType == sourceType) &&
        (subject.isEmpty() || list.subjectKey == subject)

val SOURCE_TYPE_ORDER: List<String> = listOf(
    "editorial",
    "platform_chart",
    "audience_metric",
    "audience_choice",
    "industry_award",
    "genre_selection",
)

fun kindLabel(kind: String): String = when (kind) {
    "ranked" -> "排名"
    "alphabetical" -> "字母序"
    "unranked" -> "不排名"
    else -> "原榜"
}

fun languageLabel(lang: String): String = when (lang) {
    "zh" -> "中文"
    "en" -> "英文"
    "" -> "未标注"
    else -> "其他"
}

fun sourceTypeLabel(sourceType: String): String = when (sourceType) {
    "editorial", "" -> "媒体评选"
    "industry_award" -> "行业奖项"
    "platform_chart" -> "平台榜单"
    "audience_metric" -> "受众数据"
    "audience_choice" -> "听众选择"
    "genre_selection" -> "类型精选"
    else -> "其他"
}

fun subjectLabel(subject: String): String = when (subject) {
    "episode" -> "单集"
    "channel" -> "频道"
    else -> "节目"
}

fun feedStatusLabel(status: String): String = when (status) {
    "available" -> "订阅"
    "private" -> "私有源"
    "platform_only" -> "平台限定"
    "feed_missing" -> "待查找"
    "feed_broken" -> "源失效"
    "unresolved" -> "待匹配"
    "non_show" -> "作品条目"
    "discontinued" -> "已停止更新"
    else -> "待匹配"
}

fun entryTypeLabel(entryType: String): String = when (entryType) {
    "episode" -> "单集作品"
    "live_recording" -> "现场录音"
    "guest" -> "嘉宾作品"
    "soundtrack" -> "原创配乐"
    "" , "show" -> ""
    else -> "其他作品"
}

/** 原榜里排名的展示文本；不排名 / 字母序返回占位符（Windows `rank_label`）。 */
fun yearEndRankLabel(entry: YearEndEntry, section: YearEndSection, list: YearEndList): String =
    when {
        entry.rank != null -> entry.rank.toString()
        list.kind == "alphabetical" -> "·"
        section.ranked -> "–"
        else -> "·"
    }

/** 卡片名次：有名次补两位数字；字母序「·」；排名分榜缺号「–」；不排名用全局序号。 */
fun yearEndCardRank(entry: YearEndEntry, section: YearEndSection, list: YearEndList, globalIndex: Int): String =
    when {
        entry.rank != null -> "%02d".format(entry.rank)
        list.kind == "alphabetical" -> "·"
        section.ranked -> "–"
        else -> "%02d".format(globalIndex + 1)
    }

fun yearEndIsNumericRank(label: String): Boolean = label.isNotEmpty() && label.all { it.isDigit() }

/** 原榜 URL 的展示域名（去掉协议与 www.，同 Windows `ye_focus`）。 */
fun yearEndDomain(url: String): String {
    val after = url.substringAfter("://", "")
    if (after.isEmpty()) return ""
    return after.substringBefore('/').removePrefix("www.")
}

/** 卡片 meta：作品条目 / 未关联档案优先给出明确状态，其余沿用节目资料。 */
fun yearEndEntryMeta(show: YearEndShow?, entry: YearEndEntry): String {
    if (entry.isPiece) return "未关联节目档案"
    if (show == null) return "未关联节目档案"
    return yearEndShowMeta(show)
}

/** 卡片 meta：类型 · N 集 · 作者；全空时「暂无节目资料」。 */
fun yearEndShowMeta(show: YearEndShow?): String {
    if (show == null) return "暂无节目资料"
    val parts = ArrayList<String>(3)
    show.genre?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += it }
    if (show.episodeCount > 0) parts += "${show.episodeCount} 集"
    show.author?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += it }
    return if (parts.isEmpty()) "暂无节目资料" else parts.joinToString(" · ")
}

private fun JSONObject.str(key: String): String = if (!has(key) || isNull(key)) "" else optString(key, "")

private fun JSONObject.strOrNull(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key, "").takeIf { it.isNotEmpty() }

private fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    val out = ArrayList<JSONObject>(length())
    for (i in 0 until length()) optJSONObject(i)?.let { out += it }
    return out
}

private fun JSONArray?.strings(): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) {
        if (!isNull(i)) out += optString(i, "")
    }
    return out
}

private fun JSONObject.toYearList(): YearEndList {
    val cov = optJSONObject("coverage")
    return YearEndList(
        id = str("id"),
        outlet = str("outlet"),
        year = optInt("year", 0),
        title = str("title"),
        url = str("url"),
        language = str("language"),
        subject = str("subject").ifEmpty { "show" },
        kind = str("kind"),
        sourceType = str("sourceType"),
        completeness = str("completeness"),
        coverage = YearEndCoverage(
            collected = cov?.optInt("collected", 0) ?: 0,
            total = cov?.optInt("total", 0) ?: 0,
        ),
        note = str("note"),
        sections = optJSONArray("sections").objects().map { it.toSection() },
    )
}

private fun JSONObject.toSection(): YearEndSection = YearEndSection(
    name = str("name"),
    title = str("title"),
    ranked = optBoolean("ranked", false),
    entries = optJSONArray("entries").objects().map { it.toEntry() },
)

private fun JSONObject.toEntry(): YearEndEntry {
    val rank = if (has("rank") && !isNull("rank")) optInt("rank") else null
    return YearEndEntry(
        rank = rank,
        name = str("name"),
        subtitle = str("subtitle"),
        showId = str("showId"),
        entryType = str("entryType").ifEmpty { "show" },
    )
}

private fun JSONObject.toShow(): YearEndShow = YearEndShow(
    id = str("id"),
    name = str("name"),
    language = str("language"),
    aliases = optJSONArray("aliases").strings(),
    feedUrl = strOrNull("feedUrl"),
    artwork = strOrNull("artwork"),
    author = strOrNull("author"),
    genre = strOrNull("genre"),
    episodeCount = optInt("episodeCount", 0),
    appleId = if (has("appleId") && !isNull("appleId")) optLong("appleId") else null,
    appleName = strOrNull("appleName"),
    appleUrl = strOrNull("appleUrl"),
    resolution = str("resolution"),
    resolutionNote = str("resolutionNote"),
    feedStatus = str("feedStatus"),
    feedStatusNote = str("feedStatusNote"),
)