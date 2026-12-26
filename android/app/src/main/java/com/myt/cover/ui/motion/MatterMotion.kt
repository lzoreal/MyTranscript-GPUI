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
 * - 每个实体只存一个深度标量 z（单位：层/档，0 为焦点），偏移、缩放、倾斜、透明度全部由 z 派生；
 * - 功能层（导航、列表、状态反馈）的时长仍在 [com.myt.cover.ui.Motion]，这里只给封面、转盘、浮层顶条这类展示层用；
 * - 全部是纯函数，便于单测，不依赖 Compose 运行时。
 */
object Matter {
    /** 展示层弹簧：出现、抬升、展开（ζ0.67 / 180，约 560ms，一次轻微过冲）。 */
    val Enter: SpringSpec<Float> = spring(dampingRatio = 0.67f, stiffness = 180f)

    /** 落位、吸附（ζ0.73 / 320）。 */
    val Settle: SpringSpec<Float> = spring(dampingRatio = 0.73f, stiffness = 320f)

    /** 拖拽跟手、松手回位（ζ0.55 / 160，调用时必须带 initialVelocity）。 */
    val Drag: SpringSpec<Float> = spring(dampingRatio = 0.55f, stiffness = 160f)

    /** 视场角（度）：决定 [cameraDistance] 的透视强弱。 */
    const val FOV_DEG = 78f

    /** 转盘（Reel）：相邻盘横向跨度（dp）、压缩系数、最大侧转（度）、拖拽换一档的盘径比例。 */
    const val REEL_SPAN_DP = 156f
    const val REEL_K = 1.35f
    const val REEL_TILT_DEG = 52f
    const val REEL_TILT_PER_LEVEL_DEG = 44f
    const val REEL_DRAG_STEP_RATIO = 0.62f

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

    /** 收纳（Tuck）浮层顶条从 Dock 锚点长出时的变换；progress 0 在锚点、1 为原位。 */
    data class TuckFrame(
        val scaleX: Float,
        val scaleY: Float,
        val translationY: Float,
        val alpha: Float,
    )

    /**
     * 浮层收纳投影：起点是 Dock 图标所在高度 [anchorY]（根坐标），终点是浮层底边 [sheetBottom]。
     * 水平方向的枢轴由调用方按锚点 x 比例给出（TransformOrigin），这里只算缩放、纵向提升与淡入。
     */
    fun tuckFrame(progress: Float, anchorY: Float, sheetBottom: Float): TuckFrame {
        val p = progress
        return TuckFrame(
            scaleX = 0.08f + 0.92f * p,
            scaleY = 0.05f + 0.95f * p,
            translationY = (anchorY - sheetBottom) * (1f - p),
            alpha = (p / 0.35f).coerceIn(0f, 1f),
        )
    }
}

/** 把一条浮点弹簧搬到别的状态类型（如共享封面的 Rect 边界）上，保证速度层与展示层物理一致。 */
fun <T> SpringSpec<Float>.typed(): SpringSpec<T> = spring(dampingRatio = dampingRatio, stiffness = stiffness)

/** 转盘（Reel）单盘投影，delta 为相对焦点的档位差（负为左侧）。 */
data class ReelFrame(
    /** 横向偏移（dp），左负右正。 */
    val offsetX: Float,
    /** 缩放。 */
    val scale: Float,
    /** 绕 Y 轴侧转（度），让两侧盘面向圆心。 */
    val rotationY: Float,
    /** 不透明度，下限 0.40。 */
    val alpha: Float,
)

/** 转盘的深度投影：横向指数衰减 + 反比缩放 + 绕 Y 轴侧转，两侧盘面向圆心。 */
fun reelFrame(delta: Float): ReelFrame {
    val a = abs(delta)
    val sign = if (delta < 0f) -1f else 1f
    return ReelFrame(
        offsetX = sign * Matter.REEL_SPAN_DP * (1f - exp(-a * Matter.REEL_K)),
        scale = 1f / (1f + 0.30f * a),
        rotationY = sign * min(Matter.REEL_TILT_DEG, Matter.REEL_TILT_PER_LEVEL_DEG * a),
        alpha = (1f - 0.18f * a).coerceAtLeast(0.40f),
    )
}