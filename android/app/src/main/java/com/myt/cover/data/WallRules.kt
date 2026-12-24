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

    /**
     * 手指速度 → 墙面偏移速度。墙面绘制为 translation = base - offset，offset 与内容位移方向相反，
     * 因此惯性初速度必须取反，否则抬手后内容会朝滑动反方向跑。
     */
    fun offsetFlingVelocity(fingerVelocity: Float): Float = -fingerVelocity

    /** 松手后是否启动惯性滑行：抬手速度向量模长超过阈值（阈值由调用方按 dp/s 换算成 px/s）。 */
    fun shouldFling(velocityX: Float, velocityY: Float, minVelocityPx: Float): Boolean =
        velocityX * velocityX + velocityY * velocityY > minVelocityPx * minVelocityPx

    /**
     * 缩放档位切换的落位初值：新布局按 newPitch 排版，先用 oldPitch/newPitch 缩回旧观感再收敛到 1。
     * 结果 >1 表示缩小（栏数变多，格子变小，放大画不露边）；<1 表示放大（栏数变少）。
     */
    fun zoomSettleStartScale(oldPitch: Float, newPitch: Float): Float =
        if (oldPitch <= 0f || newPitch <= 0f) 1f else (oldPitch / newPitch).coerceIn(0.25f, 4f)

    /** 缩放落位方向：缩放 <1 时直接以图形放大旧→新会在四周露出背景，需改用轻弹吸附。 */
    fun zoomSettleNeedsPop(s0: Float): Boolean = s0 < 0.999f

    /** 每行实际格子数（把 2 格宽的块算作 1 格）：一行行累计铺排，负行号也能连续轮转。 */
    val ROW_CELL_COUNTS = intArrayOf(4, 3, 3, 3, 4, 2, 3, 3, 4, 3)
    private val ROW_CELL_PREFIX = IntArray(ROW_CELL_COUNTS.size + 1).also { prefix ->
        for (i in ROW_CELL_COUNTS.indices) prefix[i + 1] = prefix[i] + ROW_CELL_COUNTS[i]
    }
    private const val ROW_CYCLE_CELLS = 32

    fun cellsBeforeRow(r: Int): Int {
        val cycle = Math.floorDiv(r, ROW_CELL_COUNTS.size)
        val inside = mod(r, ROW_CELL_COUNTS.size)
        return cycle * ROW_CYCLE_CELLS + ROW_CELL_PREFIX[inside]
    }

    /** 电台墙专用均匀 4 栏行模板（每行 4 个等宽 1 格瓦片，不再穿插 2 格大块，对齐密排电台墙样张）。 */
    val RADIO_ROW = intArrayOf(1, 1, 1, 1)

    /** 电台墙无限循环取台：每行恒为 4 格，按行优先顺序铺排核心台。 */
    fun radioUniformIndex(n: Int, r: Int, b: Int, k: Int): Int {
        if (n <= 0) return 0
        return mod(r * BLOCK_COLS + b * BLOCK_COLS + k, n)
    }

    /**
     * 无限墙按 (r, 块组 b, 行内序号 k) 取池内电台。
     * 与首页封面墙一致按行顺序铺排：目录扩到近千台后，顶部仍是核心台与热门台，
     * 不再因模运算步长把第 2 个台散到一百多行之外，负坐标同样有效。
     */
    fun radioContentIndex(n: Int, r: Int, b: Int, k: Int, rowLen: Int): Int {
        if (n <= 0) return 0
        return mod(cellsBeforeRow(r) + b * rowLen + k, n)
    }

    private fun mod(a: Int, n: Int): Int = ((a % n) + n) % n
}
