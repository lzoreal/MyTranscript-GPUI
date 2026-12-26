package com.myt.cover.ui.motion

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * 实体动效语言（Matter Motion）的展示层 token 与深度投影纯函数。
 *
 * - 每个实体只存一个深度标量 z（单位：层，0 为焦点），位置、缩放、倾斜、模糊、透明度、影长全部由 z 派生；
 * - 功能层（导航、列表、状态反馈）的时长仍在 [com.myt.cover.ui.Motion]，这里只给封面、圆盘、榜单这类展示层用；
 * - 全部是纯函数，便于单测，不依赖 Compose 运行时。
 */
object Matter {
    /** 展示层弹簧：出现、抬升、展开（ζ0.67 / 180，约 560ms，一次轻微过冲）。 */
    val Enter: SpringSpec<Float> = spring(dampingRatio = 0.67f, stiffness = 180f)

    /** 落位、吸附（ζ0.73 / 320）。 */
    val Settle: SpringSpec<Float> = spring(dampingRatio = 0.73f, stiffness = 320f)

    /** 列表跟随（每个实体按索引取 [followDampingRatio] 与 [followDelayMs]）。 */
    val Follow: SpringSpec<Float> = spring(dampingRatio = 0.71f, stiffness = 240f)

    /** 拖拽跟手、松手回位（ζ0.55 / 160，调用时必须带 initialVelocity）。 */
    val Drag: SpringSpec<Float> = spring(dampingRatio = 0.55f, stiffness = 160f)

    /** 错峰步长（毫秒）与最多参与错峰的实体数。 */
    const val FOLLOW_STEP_MS = 12
    const val FOLLOW_MAX = 8

    /** 景深模糊上限（dp）、透明度下限、倾斜上限（度）、视场角（度）。 */
    const val MAX_BLUR_DP = 12f
    const val MIN_ALPHA = 0.35f
    const val MAX_TILT_DEG = 72f
    const val FOV_DEG = 78f

    /** 硬币堆：纵向跨度（dp）、压缩系数、每层模糊（dp）、每层倾斜角（度）。 */
    const val STACK_SPAN_DP = 150f
    const val STACK_K = 0.85f
    const val BLUR_DP_PER_LEVEL = 1.4f
    const val TILT_PER_LEVEL_DEG = 48f

    /** 错峰延迟：索引 i 的实体晚 i × step 毫秒出发，超过 [FOLLOW_MAX] 不再延迟。 */
    fun followDelayMs(index: Int, stepMs: Int = FOLLOW_STEP_MS): Int =
        index.coerceIn(0, FOLLOW_MAX) * stepMs

    /** 跟随阻尼：每深一层速度衰减 6%（0.94 的 i 次方），越靠后尾巴越长。 */
    fun followDampingRatio(index: Int, base: Float = 0.71f, decay: Float = 0.94f): Float {
        var r = base
        repeat(index.coerceAtLeast(0)) { r *= decay }
        return r.coerceAtLeast(0.30f)
    }

    /** 拖拽中的浮点焦点：起点 + 位移 / 每层步长，夹在 [0, count - 1]。 */
    fun focusAfterDrag(startFocus: Int, dragDp: Float, stepDp: Float, count: Int): Float {
        if (count <= 1 || stepDp <= 0f) return 0f
        return (startFocus + dragDp / stepDp).coerceIn(0f, (count - 1).toFloat())
    }

    /** 松手落位：四舍五入到最近一层并夹住。 */
    fun settleIndex(raw: Float, count: Int): Int {
        if (count <= 1) return 0
        return raw.roundToInt().coerceIn(0, count - 1)
    }

    /** 焦点附近的可见窗口（只组合窗口内的实体，避免整列组合）。 */
    fun visibleWindow(focus: Int, count: Int, radius: Int): IntRange {
        if (count <= 0) return IntRange.EMPTY
        val f = focus.coerceIn(0, count - 1)
        return (f - radius).coerceAtLeast(0)..(f + radius).coerceAtMost(count - 1)
    }

    /**
     * 视场角 [FOV_DEG] 对应的相机距离（Compose graphicsLayer.cameraDistance 单位，与 dp 同量纲）。
     * 相机到画面中心的距离 = (画面高 / 2) / tan(FOV / 2)。
     */
    fun cameraDistance(viewportHeightDp: Float): Float =
        (viewportHeightDp / 2f) / tan(Math.toRadians(FOV_DEG.toDouble() / 2.0)).toFloat()

    /**
     * 硬币堆单层投影，delta 为相对焦点的层数（负为上方）。
     * 所有输出都由 |delta| 单调派生，保证远近层次一致。
     */
    data class CoinFrame(
        /** 纵向偏移（dp），上方为负。 */
        val offsetY: Float,
        /** 缩放。 */
        val scale: Float,
        /** 绕 X 轴倾斜（度），让上下层露出盘面。 */
        val tiltX: Float,
        /** 景深模糊半径（dp），上限 [MAX_BLUR_DP]。 */
        val blurDp: Float,
        /** 不透明度，下限 [MIN_ALPHA]。 */
        val alpha: Float,
        /** 接触阴影扩散（dp），随深度变软。 */
        val shadowDp: Float,
        /** 绘制层级：焦点最高。 */
        val zIndex: Float,
    )

    fun coinFrame(delta: Float): CoinFrame {
        val a = abs(delta)
        val sign = if (delta < 0f) -1f else 1f
        val scale = 1f / (1f + 0.26f * a)
        val offsetY = sign * STACK_SPAN_DP * (1f - exp(-a * STACK_K))
        val tiltX = sign * min(MAX_TILT_DEG, a * TILT_PER_LEVEL_DEG)
        val blur = min(MAX_BLUR_DP, BLUR_DP_PER_LEVEL * a)
        val alpha = (1f - 0.10f * a).coerceAtLeast(MIN_ALPHA)
        val shadow = 8f + 2f * min(a, 6f)
        return CoinFrame(
            offsetY = offsetY,
            scale = scale,
            tiltX = tiltX,
            blurDp = blur,
            alpha = alpha,
            shadowDp = shadow,
            zIndex = -a,
        )
    }
}