package com.myt.cover.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextLayoutResult

/**
 * 文字稿「选词」统一口径（经典与表现力共用）：
 * - 字符下标 → 单词区间：字母为主，词内撇号 `'` / `’` 和连字符 `-` 保留（如 don't / well-known）；
 * - 触点 → 单词：先按字形边界框做命中测试（允许约 8dp 的手指容差，取最近词），
 *   点在行尾空白、行间缝隙或中文译文上不会误选邻近词。
 */
object WordSelection {
    private fun isWordLetter(c: Char): Boolean = c.isLetter()

    private fun isWordJoin(c: Char): Boolean = c == '\'' || c == '’' || c == '-'

    private fun canJoin(text: String, joinIndex: Int): Boolean {
        if (!isWordJoin(text[joinIndex])) return false
        if (joinIndex <= 0 || joinIndex >= text.length - 1) return false
        return isWordLetter(text[joinIndex - 1]) && isWordLetter(text[joinIndex + 1])
    }

    /** 字符下标 → 所在英文单词的区间；落在标点/空白上按旧行为回退到前一个字母。 */
    fun rangeAt(text: String, offset: Int): IntRange? {
        if (text.isEmpty()) return null
        var i = offset.coerceIn(0, text.length - 1)
        if (!isWordLetter(text[i]) && i > 0 && isWordLetter(text[i - 1])) i--
        while (i >= 0 && !isWordLetter(text[i])) i--
        if (i < 0) return null
        var l = i
        while (l > 0) {
            val p = l - 1
            val c = text[p]
            if (isWordLetter(c)) {
                l--
            } else if (canJoin(text, p) && isWordLetter(text[p - 1])) {
                l--
            } else {
                break
            }
        }
        var r = i
        while (r < text.length - 1) {
            val n = r + 1
            val c = text[n]
            if (isWordLetter(c)) {
                r++
            } else if (canJoin(text, n)) {
                r++
            } else {
                break
            }
        }
        return if (text.substring(l, r + 1).any { isWordLetter(it) }) l..r else null
    }

    /** 字符下标 → 单词文本；去掉首尾引号/连字符，不含字母返回 null。 */
    fun wordAt(text: String, offset: Int): String? {
        val range = rangeAt(text, offset) ?: return null
        return wordOf(text, range)
    }

    fun wordOf(text: String, range: IntRange): String? {
        val l = range.first.coerceIn(0, text.length)
        val r = (range.last + 1).coerceIn(l, text.length)
        return text.substring(l, r).trim('\'', '’', '-').takeIf { w -> w.any { it.isLetter() } }
    }

    /** 单词在文本布局中的字形边界框（跨行词取并集，用于画高亮块）。 */
    fun boundsOf(layout: TextLayoutResult, range: IntRange): Rect? {
        val rects = lineRects(layout, range)
        if (rects.isEmpty()) return null
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        for (rect in rects) {
            if (rect.left < l) l = rect.left
            if (rect.top < t) t = rect.top
            if (rect.right > r) r = rect.right
            if (rect.bottom > b) b = rect.bottom
        }
        return Rect(l, t, r, b).takeIf { it.width > 0f && it.height > 0f }
    }

    /** 按行拆出的字形框：横向取首尾字符的真实水平位置（caret 位置），纵向取该行行框。 */
    private fun lineRects(layout: TextLayoutResult, range: IntRange): List<Rect> {
        val length = layout.layoutInput.text.length
        val start = range.first.coerceIn(0, length)
        val end = (range.last + 1).coerceIn(start, length)
        if (end <= start) return emptyList()
        return buildList {
            val startLine = layout.getLineForOffset(start)
            val endLine = layout.getLineForOffset(end - 1)
            for (line in startLine..endLine) {
                val lineStart = layout.getLineStart(line)
                val lineEnd = layout.getLineEnd(line, visibleEnd = true)
                val s = maxOf(start, lineStart)
                val e = minOf(end, lineEnd)
                if (e <= s) continue
                val left = layout.getHorizontalPosition(s, usePrimaryDirection = false)
                val right = layout.getHorizontalPosition(e, usePrimaryDirection = false)
                val rect = Rect(
                    left = minOf(left, right),
                    top = layout.getLineTop(line).toFloat(),
                    right = maxOf(left, right),
                    bottom = layout.getLineBottom(line).toFloat(),
                )
                if (rect.width > 0f && rect.height > 0f) add(rect)
            }
        }
    }

    /**
     * 触点 → 单词区间：只在真实字形附近命中（默认 8dp 容差），多个候选时取离触点最近的词。
     * 行尾大片空白、行间空隙和译文区域都会返回 null，避免把「点空白」算成选中最后一个词。
     */
    fun rangeAtPoint(
        layout: TextLayoutResult,
        text: String,
        point: Offset,
        slopPx: Float = 8f,
    ): IntRange? {
        if (text.isEmpty() || layout.size.width <= 0 || layout.size.height <= 0) return null
        if (point.y < -slopPx || point.y > layout.size.height + slopPx) return null
        return rangeAtPointWith(
            text = text,
            point = point,
            slopPx = slopPx,
            offsetAt = { p -> layout.getOffsetForPosition(p) },
            rectsOf = { range -> lineRects(layout, range) },
        )
    }

    /** 触点命中核心：offsetAt / rectsOf 注入，便于单测脱离真实字体排版几何。 */
    internal fun rangeAtPointWith(
        text: String,
        point: Offset,
        slopPx: Float,
        offsetAt: (Offset) -> Int,
        rectsOf: (IntRange) -> List<Rect>,
    ): IntRange? {
        if (text.isEmpty()) return null
        val offset = offsetAt(point).coerceIn(0, text.length)
        // getOffsetForPosition 对行尾右侧空白也会返回末尾下标；
        // 候选仍要经过下方字形框容差过滤，不会把远处空白当成最后一个词。
        val candidates = LinkedHashSet<IntRange>()
        if (offset < text.length) rangeAt(text, offset)?.let { candidates.add(it) }
        var l = offset.coerceAtMost(text.length - 1)
        while (l >= 0 && !isWordLetter(text[l])) l--
        if (l >= 0) rangeAt(text, l)?.let { candidates.add(it) }
        var r = offset.coerceAtMost(text.length - 1)
        while (r < text.length && !isWordLetter(text[r])) r++
        if (r < text.length) rangeAt(text, r)?.let { candidates.add(it) }
        if (candidates.isEmpty()) return null
        var best: IntRange? = null
        var bestDist = Float.MAX_VALUE
        for (range in candidates) {
            for (b in rectsOf(range)) {
                val dx = when {
                    point.x < b.left -> b.left - point.x
                    point.x > b.right -> point.x - b.right
                    else -> 0f
                }
                val dy = when {
                    point.y < b.top -> b.top - point.y
                    point.y > b.bottom -> point.y - b.bottom
                    else -> 0f
                }
                if (dx > slopPx || dy > slopPx) continue
                val dist = dx * dx + dy * dy
                if (dist < bestDist) {
                    bestDist = dist
                    best = range
                }
            }
        }
        return best
    }

    fun wordAtPoint(
        layout: TextLayoutResult,
        text: String,
        point: Offset,
        slopPx: Float = 8f,
    ): String? = rangeAtPoint(layout, text, point, slopPx)?.let { wordOf(text, it) }

    /** 句内可查词序列（供连续查词/测试使用）。 */
    fun wordsIn(sentence: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < sentence.length) {
            if (!isWordLetter(sentence[i])) {
                i++
                continue
            }
            var end = i
            while (end + 1 < sentence.length) {
                val next = end + 1
                if (isWordLetter(sentence[next]) || canJoin(sentence, next)) end++ else break
            }
            wordOf(sentence, i..end)?.let { out.add(it) }
            i = end + 1
        }
        return out
    }
}