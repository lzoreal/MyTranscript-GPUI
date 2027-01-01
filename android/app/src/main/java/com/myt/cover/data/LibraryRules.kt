package com.myt.cover.data

import com.myt.cover.model.Show
import java.text.Collator
import java.util.Locale

/**
 * 播客库（原型 libraryScreen）的纯规则：
 * - 固定视图 wall / grid / list；
 * - 4 个 chip：全部 / 最近更新 / 有未读 / 按分类；
 * - 搜索范围对齐原型：节目名 + 主播（大小写不敏感）。
 */
object LibraryRules {
    val VIEWS = listOf("wall", "grid", "list")
    val CHIPS = listOf("all", "recent", "unread", "cat")

    /** 首次安装不预置订阅：用户从发现/搜索/全部节目中自行订阅。 */
    val DEFAULT_SUBSCRIPTIONS = emptySet<String>()

    /** 旧版本首次安装写过的原型演示订阅；升级时由 ViewModel 一次性清掉。 */
    val LEGACY_DEFAULT_SUBSCRIPTIONS = setOf("hwmym", "99pi", "daily", "office", "hidden")

    fun normalizeView(raw: String?): String =
        raw?.takeIf { it in VIEWS } ?: "wall"

    fun normalizeChip(raw: String?): String =
        raw?.takeIf { it in CHIPS } ?: "all"

    /**
     * 按订阅、chip 与搜索词过滤/排序。保持输入顺序作为次级排序，避免同一墙格在操作之间跳位。
     */
    fun apply(
        shows: List<Show>,
        subscribedIds: Set<String>,
        chip: String,
        query: String,
        unreadIds: Set<String>? = null,
        pinnedIds: Set<String> = emptySet(),
        latestPublishedMs: (String) -> Long = { 0L },
        episodeCount: (String) -> Int,
    ): List<Show> {
        val q = query.trim().lowercase(Locale.ROOT)
        var list = shows.filter { it.id in subscribedIds }
        when (normalizeChip(chip)) {
            "unread" -> list = if (unreadIds != null) list.filter { it.id in unreadIds } else list.filter { it.unread > 0 }
            // 最近更新：按该节目最新一集的发布时间倒序；无日期的节目（0）保持输入顺序排在后面。
            "recent" -> list = list.sortedByDescending { latestPublishedMs(it.id) }
            "cat" -> {
                val collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE)
                list = list.sortedWith(compareBy(collator) { it.cat + it.name })
            }
        }
        if (q.isNotEmpty()) {
            list = list.filter {
                it.name.lowercase(Locale.ROOT).contains(q) || it.host.lowercase(Locale.ROOT).contains(q)
            }
        }
        // 置顶节目永远排在当前排序结果之前，其余保持既有相对顺序。
        if (pinnedIds.isNotEmpty()) {
            val (pinned, rest) = list.partition { it.id in pinnedIds }
            list = pinned + rest
        }
        return list
    }
}