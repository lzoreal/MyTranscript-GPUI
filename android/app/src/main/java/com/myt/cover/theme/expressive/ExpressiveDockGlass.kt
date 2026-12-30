package com.myt.cover.theme.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * 底栏上层可移动玻璃指示器（ExDock 专用）。
 *
 * 结构约定：
 * - 底层 [ExDockTrackLayer]：清透玻璃轨道（exFloatingGlass，真实后景模糊 + 薄纱 + 细亮边），不铺实底。
 * - 上层 [ExDockGlassLens]：整枚选中胶囊在轨道内滑动；位移、速度、拉伸、倾角、高光滞后、能量
 *   都来自同一套物理积分（[ExDockLensDynamics]），不依赖 Compose 的关键帧拼贴。
 * - 指示器本体只是一层极淡的主题中性色叠加（亮色 5% 黑 / 暗色 9% 白），是纯平的半透明胶囊，不再有白色填色、
 *   果冻高光、厚壁或投影；换格时只靠位置弹簧、拉伸与轻倾表达惯性，与参考稿的扁平选中块一致。
 *
 * 一级页外层 `LocalExBackdrop` 由 [ExpressiveApp] 的底栏宿主录制页面内容；底栏轨道与迷你条/搜索钮
 * 共享该 backdrop。若关闭液态玻璃或环境不支持，[exFloatingGlass] 自动退回半透明表面。
 */

/** 位移弹簧：ζ0.78 / k460 ≈ 2% 轻过冲，峰值约 200ms，收尾在 0.45s 内。比开关滑块略沉，保留玻璃惯性。 */
private val DOCK_POS_SPRING = spring<Float>(
    dampingRatio = 0.78f,
    stiffness = 460f,
)

/** 形变/倾角/高光滞后/能量的柔量分配（按位移格数线性放大，并设上限保持克制）。 */
private const val DOCK_STRETCH_BASE = 0.038f
private const val DOCK_STRETCH_PER_SLOT = 0.026f
private const val DOCK_STRETCH_MAX = 0.096f
private const val DOCK_TILT_BASE = 1.15f
private const val DOCK_TILT_PER_SLOT = 0.55f
private const val DOCK_TILT_MAX = 2.3f
private const val DOCK_LAG_BASE = 0.14f
private const val DOCK_LAG_PER_SLOT = 0.10f
private const val DOCK_LAG_MAX = 0.38f
private const val DOCK_ENERGY_BASE = 0.28f
private const val DOCK_ENERGY_PER_SLOT = 0.18f
private const val DOCK_ENERGY_MAX = 0.62f

/**
 * Compose 侧物理驱动（全部由 Animatable 驱动，便于测试时钟与中断续接）：
 * - [slot]：位移弹簧（真实阻尼弹簧，不是关键帧）；
 * - [stretch]/[tilt]/[highlightLag]/[energy]：每次换格的冲量脉冲——先被位移速度带起，
 *   再各自以不同阻尼/频率回落到 0，产生横向拉伸、运动方向轻倾、内部高光滞后和阴影抬升。
 * 切格中断时 LaunchedEffect 取消旧脉冲，Animatable 保留当前位置与速度，新一段从当前状态续接。
 * 所有值只在 layout/draw 阶段读取，不触发重组。
 */
@Stable
internal class ExDockLensDynamics(initialSlot: Float = 0f, private val scope: kotlinx.coroutines.CoroutineScope) {
    private val slot = Animatable(initialSlot)
    private val stretchAnim = Animatable(0f)
    private val tiltAnim = Animatable(0f)
    private val lagAnim = Animatable(0f)
    private val energyAnim = Animatable(0f)
    private var pulseJob: kotlinx.coroutines.Job? = null

    // 按住拖动时接管位置与形变：直接跟手，松手后把状态交还给弹簧。
    private var dragActive by mutableStateOf(false)
    private var dragPosition by mutableFloatStateOf(initialSlot)
    private var dragVelocity by mutableFloatStateOf(0f)
    private var dragStretch by mutableFloatStateOf(0f)
    private var dragTilt by mutableFloatStateOf(0f)
    private var dragLag by mutableFloatStateOf(0f)
    private var dragEnergy by mutableFloatStateOf(0f)

    val position: Float get() = if (dragActive) dragPosition else slot.value
    val velocity: Float get() = if (dragActive) dragVelocity else slot.velocity
    val stretch: Float get() = if (dragActive) dragStretch else stretchAnim.value
    val tilt: Float get() = if (dragActive) dragTilt else tiltAnim.value
    val highlightLag: Float get() = if (dragActive) dragLag else lagAnim.value
    val energy: Float get() = if (dragActive) dragEnergy else energyAnim.value

    suspend fun snapTo(slotValue: Float) {
        pulseJob?.cancel()
        dragActive = false
        slot.snapTo(slotValue)
        stretchAnim.snapTo(0f)
        tiltAnim.snapTo(0f)
        lagAnim.snapTo(0f)
        energyAnim.snapTo(0f)
    }

    /** 开始按住拖动：截断当前脉冲并从玻璃当前所在位置起拖，避免按下瞬间跳位。 */
    fun startDrag(): Float {
        pulseJob?.cancel()
        dragPosition = slot.value
        dragVelocity = 0f
        dragStretch = stretchAnim.value
        dragTilt = tiltAnim.value
        dragLag = lagAnim.value
        dragEnergy = energyAnim.value
        dragActive = true
        return dragPosition
    }

    /** 拖动中：位置直接跟手；拉伸/倾角/高光滞后/能量由拖动速度实时驱动，停住时自然回落。 */
    fun dragMove(position: Float, velocitySlotsPerSec: Float) {
        if (!dragActive) return
        dragPosition = position
        dragVelocity = dragVelocity * 0.55f + velocitySlotsPerSec * 0.45f
        val speed = abs(velocitySlotsPerSec)
        val dir = if (velocitySlotsPerSec >= 0f) 1f else -1f
        dragStretch = (speed * 0.0075f).coerceIn(0f, DOCK_STRETCH_MAX)
        dragTilt = dir * (speed * 0.20f).coerceIn(0f, DOCK_TILT_MAX)
        dragLag = -dir * (speed * 0.032f).coerceIn(0f, DOCK_LAG_MAX)
        dragEnergy = (speed / 16f).coerceIn(0.08f, DOCK_ENERGY_MAX)
    }

    /** 松手：把拖动位置交还给位移弹簧并吸附到目标格；形变用各自阻尼弹簧回正。 */
    suspend fun endDrag(target: Float, animate: Boolean) {
        if (!dragActive) return
        val p = dragPosition
        val curStretch = dragStretch
        val curTilt = dragTilt
        val curLag = dragLag
        val curEnergy = dragEnergy
        slot.snapTo(p)
        stretchAnim.snapTo(curStretch)
        tiltAnim.snapTo(curTilt)
        lagAnim.snapTo(curLag)
        energyAnim.snapTo(curEnergy)
        dragActive = false
        if (!animate) {
            slot.snapTo(target)
            stretchAnim.snapTo(0f)
            tiltAnim.snapTo(0f)
            lagAnim.snapTo(0f)
            energyAnim.snapTo(0f)
            return
        }
        pulseJob?.cancel()
        pulseJob = scope.launch {
            launch { stretchAnim.animateTo(0f, spring(dampingRatio = 0.42f, stiffness = 430f)) }
            launch { tiltAnim.animateTo(0f, spring(dampingRatio = 0.34f, stiffness = 330f)) }
            launch { lagAnim.animateTo(0f, spring(dampingRatio = 0.36f, stiffness = 280f)) }
            launch { energyAnim.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 240f)) }
        }
        slot.animateTo(target, DOCK_POS_SPRING)
    }

    /**
     * 驱动到目标格：只挂起等待位移弹簧（约 0.4s 内落位）；四个形变脉冲挂在独立 scope 上并随下一次换格取消，
     * 允许位移落位后高光/倾角继续做收尾回摆，不阻塞 LaunchedEffect 的切换与测试时钟。
     */
    suspend fun animateTo(target: Float) {
        dragActive = false
        val from = slot.value
        val dist = abs(target - from)
        if (dist < 0.001f) {
            pulseJob?.cancel()
            slot.animateTo(target, DOCK_POS_SPRING)
            return
        }
        val dir = if (target >= from) 1f else -1f
        val stretchPeak = (DOCK_STRETCH_BASE + DOCK_STRETCH_PER_SLOT * dist).coerceAtMost(DOCK_STRETCH_MAX)
        val tiltPeak = dir * (DOCK_TILT_BASE + DOCK_TILT_PER_SLOT * dist).coerceAtMost(DOCK_TILT_MAX)
        val lagPeak = -dir * (DOCK_LAG_BASE + DOCK_LAG_PER_SLOT * dist).coerceAtMost(DOCK_LAG_MAX)
        val energyPeak = (DOCK_ENERGY_BASE + DOCK_ENERGY_PER_SLOT * dist).coerceAtMost(DOCK_ENERGY_MAX)
        pulseJob?.cancel()
        pulseJob = scope.launch {
            launch {
                // 形变：起跑被速度拉长变矮，停下后以低阻尼弹簧回弹 1–2 次回到原比例。
                stretchAnim.animateTo(stretchPeak, tween(78, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                stretchAnim.animateTo(0f, spring(dampingRatio = 0.42f, stiffness = 430f))
            }
            launch {
                // 倾角：沿运动方向轻倾（向右=顺时针），减速后钟摆式回正。
                tiltAnim.animateTo(tiltPeak, tween(72, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                tiltAnim.animateTo(0f, spring(dampingRatio = 0.34f, stiffness = 330f))
            }
            launch {
                // 高光/焦散滞后：与运动反向，弹簧更慢，收尾最后安顿。
                lagAnim.animateTo(lagPeak, tween(92, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                lagAnim.animateTo(0f, spring(dampingRatio = 0.36f, stiffness = 280f))
            }
            launch {
                // 能量：起跑抬起阴影和边缘色散，随后缓慢落回。
                energyAnim.animateTo(energyPeak, tween(82, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                energyAnim.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 240f))
            }
        }
        slot.animateTo(target, DOCK_POS_SPRING)
    }
}

/** 底栏静态轨道层：按轨道自身轮廓裁切的清透玻璃胶囊，无外投影、无亮边、无实底。 */
@Composable
internal fun ExDockTrackLayer(
    shape: RoundedCornerShape,
    palette: ExpressivePalette,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.exFloatingGlass(
            shape = shape,
        )
    )
}

/**
 * 底栏可移动选中指示器：位置来自 [dynamics.position]，形变/倾角/高光滞后都由同一物理状态在
 * graphicsLayer / draw 阶段直接读取，不触发重组。testTag 留在本体尺寸盒上，语义宽度始终等于一格。
 */
@Composable
internal fun ExDockGlassLens(
    dynamics: ExDockLensDynamics,
    presence: Animatable<Float, AnimationVector1D>,
    slotWidth: Dp,
    palette: ExpressivePalette,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val pad = 10.dp
    val padPx = with(density) { pad.toPx() }
    val slotWidthPx = with(density) { slotWidth.toPx() }
    val lensHeight = 56.dp
    // 选中胶囊只做一层克制的主题中性色叠加（亮色压暗 5% / 暗色提亮 9%），不铺白色填色、不做高光渐变。
    val tint = if (palette.dark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.05f)
    // wrapContentSize(unbounded=true) 让移动层的偏移/形变不被轨道 64dp 高度约束裁掉；
    // 布局仍居中对齐，本体 56dp 正好落在轨道 4dp 上下留白内。
    Box(
        modifier = modifier
            .offset {
                IntOffset(
                    x = (slotWidthPx * dynamics.position).roundToInt() - padPx.roundToInt(),
                    y = 0,
                )
            }
            .wrapContentSize(Alignment.Center, unbounded = true)
            .size(width = slotWidth + pad * 2, height = lensHeight + pad * 2)
            .graphicsLayer {
                val st = dynamics.stretch
                scaleX = 1f + st
                scaleY = 1f - st * 0.42f
                rotationZ = dynamics.tilt
                translationY = -dynamics.energy * 0.7.dp.toPx()
                transformOrigin = TransformOrigin(0.5f, 0.5f)
                alpha = presence.value
                clip = false
            },
    ) {
        Canvas(Modifier.align(Alignment.Center).width(slotWidth).height(lensHeight)) {
            val radius = size.height / 2f
            drawRoundRect(color = tint, cornerRadius = CornerRadius(radius, radius))
        }
        // 语义与测试锚点：单独的本体尺寸盒，落在指示器层中心，不把 10dp 形变留白算进宽度。
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(slotWidth)
                .height(lensHeight)
                .testTag("ex-dock-indicator"),
        )
    }
}