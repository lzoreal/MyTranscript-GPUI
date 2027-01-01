package com.myt.cover.reader

import com.myt.cover.model.TranscriptLine
import com.myt.cover.rust.RustCore

enum class SearchField { EN, ZH }

/** 一处文字稿查找命中：所在行、字段与字符区间（左闭右开转成闭区间）。 */
data class SearchHit(
    val lineIndex: Int,
    val field: SearchField,
    val range: IntRange,
)

/** 文字稿内查找的纯规则：英文原文与中文译文都查，大小写不敏感，按出现顺序返回。 */
object TranscriptSearch {
    /** 先走共享 Rust 内核，不可用时回退 [findKotlin]。 */
    fun find(lines: List<TranscriptLine>, query: String): List<SearchHit> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        RustCore.transcriptSearch(lines, needle)?.let { hits ->
            return hits.map { SearchHit(it.lineIndex, it.field, it.range) }
        }
        return findKotlin(lines, needle)
    }

    /** 纯 Kotlin 查找（JVM 单测、回退路径与自检参照）。 */
    internal fun findKotlin(lines: List<TranscriptLine>, query: String): List<SearchHit> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        val hits = ArrayList<SearchHit>()
        lines.forEachIndexed { lineIndex, line ->
            collect(line.en, needle, lineIndex, SearchField.EN, hits)
            collect(line.zh, needle, lineIndex, SearchField.ZH, hits)
        }
        return hits
    }

    private fun collect(
        text: String,
        needle: String,
        lineIndex: Int,
        field: SearchField,
        out: MutableList<SearchHit>,
    ) {
        if (text.isEmpty()) return
        var from = 0
        while (from <= text.length - needle.length) {
            val at = text.indexOf(needle, from, ignoreCase = true)
            if (at < 0) break
            out += SearchHit(lineIndex, field, at until (at + needle.length))
            from = at + needle.length
        }
    }

    fun rangesByField(hits: List<SearchHit>, field: SearchField): Map<Int, List<IntRange>> {
        val result = LinkedHashMap<Int, MutableList<IntRange>>()
        hits.forEach { hit ->
            if (hit.field == field) {
                result.getOrPut(hit.lineIndex) { ArrayList() } += hit.range
            }
        }
        return result
    }

    /** 上一处 / 下一处循环切换；没有命中时返回 0。 */
    fun step(index: Int, total: Int, delta: Int): Int {
        if (total <= 0) return 0
        val current = index.coerceIn(0, total - 1)
        val next = (current + delta) % total
        return if (next < 0) next + total else next
    }
}
