package com.myt.cover.feature.yearend

import kotlin.random.Random

/** 发现页「年度榜单」一次展示的随机播客数量。 */
const val DISCOVER_YEAR_END_COUNT = 5

/**
 * 从年度榜单档案里为发现页抽取一批随机节目：
 * 只取有封面且有名字的节目，并优先排除上一轮已经展示过的 id，保证每次进入发现页都是新面孔；
 * 当未展示过的候选不足时再从全部合格节目里补齐，至少保证能排满 [count] 张卡。
 */
fun pickDiscoverYearEndShows(
    archive: YearEndArchive,
    previousIds: List<String>,
    count: Int = DISCOVER_YEAR_END_COUNT,
    random: Random = Random.Default,
): List<String> {
    if (count <= 0) return emptyList()
    val eligible = archive.shows.filter { !it.artwork.isNullOrBlank() && it.name.isNotBlank() }
    if (eligible.isEmpty()) return emptyList()
    val previous = previousIds.toSet()
    val fresh = eligible.filterNot { it.id in previous }.shuffled(random)
    val picked = fresh.take(count).toMutableList()
    if (picked.size < count) {
        val pickedIds = picked.map { it.id }.toSet()
        val rest = eligible.filterNot { it.id in pickedIds }.shuffled(random)
        picked += rest.take(count - picked.size)
    }
    return picked.take(count).map { it.id }
}