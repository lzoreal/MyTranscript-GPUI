package com.myt.cover.data

import kotlin.math.abs

/** 封面墙/电台墙共用的镜头档位、信息密度与内容轮转规则（纯逻辑，JVM 可测）。 */
object WallRules {
    /** 与原型 cover-tint-2026 相同的 6 档镜头：8/6/5/4/3/2 栏。 */
    val ZOOM_LEVELS = intArrayOf(8, 6, 5, 4, 3, 2)
    /** 拼贴永远按 4 栏块设计；镜头只缩放格子边长，不改变拼贴块宽度。 */
    const val BLOCK_COLS = 4
    const val BASE_GAP_SLOTS = BLOCK_COLS - 1

    /** 格子密度：tiny=6/8 栏、mid=4/5 栏、big=2/3 栏（阈值按原型 74pt / 118pt）。 */
    enum class Density { Tiny, Mid, Big }

    /** 与原型 geo()/pitchOf() 一致：cell = (W - 3gap) / 4 * (4 / cols)，缝不随镜头缩放。 */
    fun cellPx(widthPx: Float, gapPx: Float, cols: Int): Float {
        val c = cols.coerceIn(2, 8)
        val base = (widthPx - gapPx * BASE_GAP_SLOTS) / BLOCK_COLS
        return (base * (BLOCK_COLS.toFloat() / c)).coerceAtLeast(1f)
    }

    fun pitchPx(widthPx: Float, gapPx: Float, cols: Int): Float =
        cellPx(widthPx, gapPx, cols) + gapPx

    fun nearestCols(raw: Float): Int {
        val target = raw.coerceIn(2f, 8f)
        return ZOOM_LEVELS.minByOrNull { abs(it - target) } ?: 4
    }

    fun densityForCell(cellDp: Float): Density = when {
        cellDp <= 74f -> Density.Tiny
        cellDp >= 118f -> Density.Big
        else -> Density.Mid
    }

    /** 以墙内 anchor 为锚换算新档位下的平移量，保证锚点下的格子缩放前后不换。 */
    fun anchoredOffset(offset: Float, oldPitch: Float, newPitch: Float, anchor: Float): Float {
        if (oldPitch <= 0f || newPitch <= 0f) return offset
        return (anchor + offset) * (newPitch / oldPitch) - anchor
    }

    /** 与原型 stepOf 一致：3/5/7/1 中第一个与池大小互质的步长，防止重复格很快撞车。 */
    fun stepOf(n: Int): Int {
        if (n <= 1) return 1
        return intArrayOf(3, 5, 7, 1).firstOrNull { gcd(it, n) == 1 } ?: 1
    }

    /** 无限墙按 (r, 块组 b, 行内序号 k) 取池内节目/电台，负坐标同样有效。 */
    fun radioContentIndex(n: Int, r: Int, b: Int, k: Int, rowLen: Int): Int {
        if (n <= 0) return 0
        return mod(r * 5 + stepOf(n) * (b * rowLen + k), n)
    }

    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    private fun mod(a: Int, n: Int): Int = ((a % n) + n) % n
}
