package com.myt.cover.ui

import android.provider.Settings as AndroidSettings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myt.cover.model.Screen

/**
 * 动效 token（2026-12-28 增帧：短转场整体放慢约 25%，在同样刷新率下多出 20%+ 的中间帧，避免快速位移「跳格」）。
 * 原地微交互约 150ms、浮层/换页约 280ms、列表逐项 400ms、错峰 16ms×最多 4 项；弹簧同步降低刚度、阻尼比不变，手感更连续且不过冲。
 */
object Motion {
    /** 按压 / 高亮即时反馈。 */
    const val PRESS = 140
    /** 原地微交互。 */
    const val FAST = 150
    /** 浮层 / 页内状态退场：比进场更快，避免拖住下一页。 */
    const val EXIT = 180
    /** 开关、滑块等控件状态切换。 */
    const val CONTROL = 200
    /** 原地内容变化：数字滚动、状态文案、Badge 计数进场。 */
    const val CONTENT = 220
    /** 浮层 / 换页进场。 */
    const val BASE = 280
    /** 骨架屏加载完成 → 真实内容的交叉淡入。 */
    const val REVEAL = 300
    /** 列表逐项进场。 */
    const val SLOW = 400
    /** 封面染色整屏换色（颜色大面变化可略慢于位移）。 */
    const val TINT = 460
    /** 进度 / 拖动平滑（线性跟随，非界面转场）。 */
    const val SEEK = 540
    /** 均衡器呼吸周期基值与逐条错峰。 */
    const val BREATH = 560
    const val BREATH_STEP = 140
    const val PAGE = 280
    const val STEP = 16
    const val MAX_STAGGER = 4
    /** 拖拽抬手后的静止判定延迟（取代散落的 260ms 魔法数）。 */
    const val REST_DELAY = 260
    /** 运动中玻璃节流录制间隔（THROTTLED 策略）。 */
    const val THROTTLE_MS = 48
    /** 墙面缩放档位落位（缩小方向旧比例 → 1，250ms decel）。 */
    const val SETTLE = 250
    /** 墙面惯性滑行的最小抬手速度（dp/s），低于此视为原地松手不启动惯性。 */
    const val FLING_MIN_VELOCITY_DP = 160f

    /** 空态进场（360ms 淡入 + 6dp 上移；退场沿用所在容器的不透明度退场）。 */
    const val EMPTY_IN = 360
    /** Toast 停留时长：给用户读完一次操作反馈（3–5s）。 */
    const val TOAST_HOLD = 3000
    /** 环境呼吸循环（骨架 / 思考点 / 跳动条）半周期；对称缓动避免来回速度不均。 */
    const val AMBIENT_LOOP = 1800
    /** 加载三点呼吸半周期与逐点错峰。 */
    const val DOT_LOOP = 620
    /** 连续波相位周期与唱片旋转周期，只用 Linear。 */
    const val WAVE_LOOP = 2400
    const val SPIN_LOOP = 48000
    /** 底栏光环加载转圈一周期。 */
    const val SPIN_FAST = 900
    /** 自定义主题特效循环相位周期。 */
    const val THEME_FX_LOOP = 3200
    /** 底栏换格惯性脉冲：拉伸 / 倾角 / 高光滞后 / 阴影能量起跑时长。 */
    const val DOCK_STRETCH_IN = 78
    const val DOCK_TILT_IN = 72
    const val DOCK_LAG_IN = 92
    const val DOCK_ENERGY_IN = 82

    /** 屏内位移 / 控件状态：ease-in-out。 */
    val Std = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    /** 进场：ease-out（标准减速曲线，60Hz 首帧位移 ≤ 40%、无前置跳格）；退场见 [Accel]：ease-in 且更短。 */
    val Decel = CubicBezierEasing(0f, 0f, 0.2f, 1f)
    val Accel = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    /** 循环呼吸：对称 ease-in-out（避免往返一头快一头慢）。 */
    val Breathe = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)
    /** 菜单/气泡类容器进场（吸收 DockOverlays 里两处重复定义）。 */
    val Emphasized = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    /** 底栏换格脉冲起跑（原 FastOutSlowInEasing，保留玻璃惯性起跑曲线）。 */
    val DockPulse = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
    /** 连续进度 / 波相位 / 旋转（LinearEasing 的命名别名，只用于持续运行，不用于进出场）。 */
    val Linear = LinearEasing

    /**
     * 物理弹簧（Motion 3.0 四个角色；dampingRatio ζ / stiffness，参数与闭环时间见方案 §3.2）。
     * 浮点弹簧，供 Animatable<Float>.animateTo 使用。
     */
    object Spring {
        /** ζ0.78 / 500：开关滑块、指示器、按压回弹（≈190ms，过冲约 2%）。 */
        val Snappy = spring<Float>(dampingRatio = 0.78f, stiffness = 500f)
        /** ζ0.86 / 300：浮层/容器落位（≈300ms，无过冲但保留速度连续性）。 */
        val Settle = spring<Float>(dampingRatio = 0.86f, stiffness = 300f)
        /** ζ1.0 / 300：拖拽松手回位（临界阻尼，必须带 initialVelocity）。 */
        val Drag = spring<Float>(dampingRatio = 1f, stiffness = 300f)
        /** ζ0.60 / 400：选中回弹、成功正反馈（≈340ms，过冲约 9%）。 */
        val Bouncy = spring<Float>(dampingRatio = 0.60f, stiffness = 400f)
        /** 容器尺寸生长（animateContentSize 用 IntSize 版本，参数同 [Settle]）。 */
        val SettleSize = spring<androidx.compose.ui.unit.IntSize>(dampingRatio = 0.86f, stiffness = 300f)
        /** Dp 属性（滑块拇指尺寸等 animateDpAsState 场景）版本，参数同 [Snappy]。 */
        val SnappyDp = spring<Dp>(dampingRatio = 0.78f, stiffness = 500f)
        /** 底栏玻璃指示器位移（ζ0.78 / 460，略沉于开关滑块，保留玻璃惯性）。 */
        val DockPos = spring<Float>(dampingRatio = 0.78f, stiffness = 460f)
        /** 底栏玻璃换格后的横向拉伸回正。 */
        val DockStretch = spring<Float>(dampingRatio = 0.42f, stiffness = 430f)
        /** 底栏玻璃运动方向轻倾后的钟摆回正。 */
        val DockTilt = spring<Float>(dampingRatio = 0.34f, stiffness = 330f)
        /** 底栏玻璃内部高光滞后回正。 */
        val DockLag = spring<Float>(dampingRatio = 0.36f, stiffness = 280f)
        /** 底栏玻璃阴影 / 边缘能量回落。 */
        val DockEnergy = spring<Float>(dampingRatio = 0.58f, stiffness = 240f)
    }

    /** 皮肤分层伴随动画时长：由皮肤 scene 声明；关闭动效时归零，缺省回落到 [REVEAL]。 */
    fun skinSwingDuration(motionOn: Boolean, durationMs: Int?): Int =
        if (motionOn) (durationMs ?: REVEAL).coerceAtLeast(0) else 0

    /**
     * 系统关闭动画（开发者选项动画缩放 0 / 无障碍减弱动效）时保留状态变化、去掉位移与回弹。
     * 主题也可通过 [LocalMotionEnabled] 细化为自己的「界面动效」开关（如表现力主题），
     * 关闭后按压反馈等 Motion 驱动的微动效同步回退为无动画。
     */
    @Composable
    fun enabled(): Boolean {
        val themeOverride = LocalMotionEnabled.current
        val context = LocalContext.current
        return remember(context, themeOverride) {
            if (themeOverride != null) {
                themeOverride
            } else {
                runCatching {
                    AndroidSettings.Global.getFloat(
                        context.contentResolver,
                        AndroidSettings.Global.ANIMATOR_DURATION_SCALE,
                        1f,
                    ) > 0f
                }.getOrDefault(true)
            }
        }
    }
}

/** 主题级「界面动效」覆盖：非空时优先于系统动画缩放；未设置的主题沿用系统判断。 */
val LocalMotionEnabled = staticCompositionLocalOf<Boolean?> { null }

/** 路由深度对齐原型 motion.js（tab=0，一级=1，详情=2，阅读/视频=3）。 */
fun Screen.motionDepth(): Int = when (this) {
    Screen.Wall, Screen.Radio -> 0
    is Screen.ShowDetail, is Screen.EpisodeDetail -> 2
    is Screen.Reader, is Screen.Video -> 3
    else -> 1
}

/**
 * 列表前 4 项逐项进场（Motion 3.0 S9）：14ms 错峰 + 320ms decel 淡入上移 12dp；第 5 项起直接呈现。
 * 错峰交给 tween 的 delayMillis，动画本身由 Animatable 驱动、只在 graphicsLayer 里读值 → 0 重组；
 * 旧实现每次还要跑一个 delay 协程并写一次 started 状态。
 */
fun Modifier.fadeUpEnter(
    index: Int = 0,
    key: Any? = Unit,
    lift: Dp = 12.dp,
): Modifier = composed {
    val motionOn = Motion.enabled()
    val active = motionOn && index in 0 until Motion.MAX_STAGGER
    val progress = remember(key, active) { Animatable(if (active) 0f else 1f) }
    LaunchedEffect(key, active) {
        if (active) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = Motion.SLOW,
                    delayMillis = index * Motion.STEP,
                    easing = Motion.Decel,
                ),
            )
        } else {
            progress.snapTo(1f)
        }
    }
    val liftPx = with(LocalDensity.current) { lift.toPx() }
    graphicsLayer {
        alpha = progress.value
        translationY = liftPx * (1f - progress.value)
    }
}

/**
 * 页面预测性返回跟手的位移/透明度映射（Motion 3.0 S3，纯函数便于单测）。
 * outgoing：当前页右移 0.10×宽、淡到 0.65（不淡没，保留底层可见）；
 * incoming：下层页从 -0.04×宽滑入、透明度 0.85→1。
 */
data class PageBackFrame(
    val outgoingTx: Float,
    val outgoingAlpha: Float,
    val incomingTx: Float,
    val incomingAlpha: Float,
)

fun pageBackFrame(progress: Float, widthPx: Float): PageBackFrame {
    val p = progress.coerceIn(0f, 1f)
    return PageBackFrame(
        outgoingTx = widthPx * 0.10f * p,
        outgoingAlpha = 1f - 0.35f * p,
        incomingTx = -widthPx * 0.04f * (1f - p),
        incomingAlpha = 0.85f + 0.15f * p,
    )
}

/** 选中瞬间回弹（scale .88 → 1，Motion.Spring.Bouncy ζ0.60/500 ≈300ms），替代颜色硬切；首帧默认选中不触发。 */
fun Modifier.popWhenSelected(selected: Boolean): Modifier = composed {
    val motionOn = Motion.enabled()
    val scale = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(selected) {
        if (first) {
            first = false
        } else if (motionOn) {
            if (selected) {
                scale.snapTo(0.88f)
                scale.animateTo(1f, Motion.Spring.Bouncy)
            } else if (scale.value != 1f) {
                scale.animateTo(1f, Motion.Spring.Snappy)
            }
        }
    }
    graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}