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
    /** 展示层弹簧：克制优先，全部接近临界阻尼、不过冲或只留极轻的尾巴。 */
    /** 出现、展开（ζ0.86 / 190，柔和收尾；降低刚度以拉长收尾段、增加中间帧）。 */
    val Enter: SpringSpec<Float> = spring(dampingRatio = 0.86f, stiffness = 190f)

    /** 落位、吸附（ζ0.92 / 270，不回弹）。 */
    val Settle: SpringSpec<Float> = spring(dampingRatio = 0.92f, stiffness = 270f)

    /** 拖拽松手回位（ζ0.80 / 210，一次轻缓冲，不抖动）。 */
    val Drag: SpringSpec<Float> = spring(dampingRatio = 0.80f, stiffness = 210f)

    /** 视场角（度）：决定 [cameraDistance] 的透视强弱；窄视场让侧转只留一点纵深。 */
    const val FOV_DEG = 52f

    /** 转盘（Reel）：相邻盘横向跨度（dp）、压缩系数、侧转上限与每档侧转（度）、拖拽换一档的盘径比例。 */
    const val REEL_SPAN_DP = 156f
    const val REEL_K = 1.35f
    const val REEL_TILT_DEG = 20f
    const val REEL_TILT_PER_LEVEL_DEG = 14f
    const val REEL_DRAG_STEP_RATIO = 0.62f
    /** 每档缩放衰减、每档透明度衰减与透明度下限：只做轻微层次，不把人眼拽过去。 */
    const val REEL_SCALE_DECAY = 0.16f
    const val REEL_ALPHA_DECAY = 0.10f
    const val REEL_ALPHA_FLOOR = 0.55f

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
     * 克制版只做三件轻微的事：以锚点为枢轴放大 3–5%、沿锚点方向抬升最多 48dp、前 30% 淡入；
     * 不做整块从小长到大的夸张缩放。水平枢轴由调用方按锚点 x 比例给出（TransformOrigin）。
     */
    fun tuckFrame(progress: Float, anchorY: Float, sheetBottom: Float): TuckFrame {
        val p = progress
        val shift = ((anchorY - sheetBottom) * 0.16f).coerceIn(-48f, 0f)
        return TuckFrame(
            scaleX = 0.97f + 0.03f * p,
            scaleY = 0.95f + 0.05f * p,
            translationY = shift * (1f - p),
            alpha = (p / 0.30f).coerceIn(0f, 1f),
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
    /** 绕 Y 轴侧转（度），只留一点纵深。 */
    val rotationY: Float,
    /** 不透明度，下限 [Matter.REEL_ALPHA_FLOOR]。 */
    val alpha: Float,
)

/** 转盘的纵深投影：横向指数偏移 + 轻微缩小、侧转与淡化，读起来是「同一平面上的邻居」而不是 3D 扇面。 */
fun reelFrame(delta: Float): ReelFrame {
    val a = abs(delta)
    val sign = if (delta < 0f) -1f else 1f
    return ReelFrame(
        offsetX = sign * Matter.REEL_SPAN_DP * (1f - exp(-a * Matter.REEL_K)),
        scale = 1f / (1f + Matter.REEL_SCALE_DECAY * a),
        rotationY = sign * min(Matter.REEL_TILT_DEG, Matter.REEL_TILT_PER_LEVEL_DEG * a),
        alpha = (1f - Matter.REEL_ALPHA_DECAY * a).coerceAtLeast(Matter.REEL_ALPHA_FLOOR),
    )
}