package com.myt.cover.theme.expressive

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * 底栏上层可移动玻璃（ExDock 专用）。
 *
 * 结构约定：
 * - 底层 [ExDockTrackLayer]：静态实底轨道，不随选中项变化，负责承托和裁切。
 * - 上层 [ExDockGlassLens]：整枚玻璃胶囊在轨道内滑动；位移、速度、拉伸、倾角、高光滞后、能量
 *   都来自同一套物理积分（[ExDockLensDynamics]），不依赖 Compose 的关键帧拼贴。
 * - 玻璃本体用 AGSL（API 33+）按 SDF 法线绘制：外部接触阴影 / 半透明玻璃体 / 折射壁 /
 *   上沿高光 / 底部焦散 / 随速度增强的边缘色散；低版本或着色器不可用时退回分层 Canvas 画法。
 *
 * 没有整页 backdrop：一级页外层 `LocalExBackdrop` 是 null，底栏若为了采样去录全屏图层会每帧白录一层。
 * 这里改为解析式折射（由 SDF 法线与深度计算壁厚、弯折高光、焦散偏移），观感是真实玻璃的材质分层，
 * 但每帧只有一块底栏大小的绘制，不触发离屏采样。
 */

/** 位移弹簧：ζ0.78 / k460 ≈ 2% 轻过冲，峰值约 200ms，收尾在 0.45s 内。比开关滑块略沉，保留玻璃惯性。 */
private val DOCK_POS_SPRING = androidx.compose.animation.core.spring<Float>(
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
            launch { stretchAnim.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.42f, stiffness = 430f)) }
            launch { tiltAnim.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.34f, stiffness = 330f)) }
            launch { lagAnim.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.36f, stiffness = 280f)) }
            launch { energyAnim.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.58f, stiffness = 240f)) }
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
                stretchAnim.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.42f, stiffness = 430f))
            }
            launch {
                // 倾角：沿运动方向轻倾（向右=顺时针），减速后钟摆式回正。
                tiltAnim.animateTo(tiltPeak, tween(72, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                tiltAnim.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.34f, stiffness = 330f))
            }
            launch {
                // 高光/焦散滞后：与运动反向，弹簧更慢，收尾最后安顿。
                lagAnim.animateTo(lagPeak, tween(92, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                lagAnim.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.36f, stiffness = 280f))
            }
            launch {
                // 能量：起跑抬起阴影和边缘色散，随后缓慢落回。
                energyAnim.animateTo(energyPeak, tween(82, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                energyAnim.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.58f, stiffness = 240f))
            }
        }
        slot.animateTo(target, DOCK_POS_SPRING)
    }
}

/** 底栏静态轨道层（底层）：不参与移动，只提供实底、圆角裁切和静态高光。 */
@Composable
internal fun ExDockTrackLayer(
    shape: RoundedCornerShape,
    palette: ExpressivePalette,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.exGlass(
            shape = shape,
            cornerRadius = 32.dp,
            fill = palette.surfaceLow,
            opaqueFill = true,
        )
    )
}

/**
 * 底栏可移动玻璃层（上层）：位置来自 [dynamics.position]，形变/倾角/高光滞后都由同一物理状态在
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
    val glowColor = lerp(palette.primary, palette.glowA, 0.35f)
    // 玻璃体取当前主题表面色阶，顶部略提亮、底部压回 surfaceHigh；高光不再用纯白，
    // 而是掺入主题强调色（深色 30% / 浅色 14%），让玻璃和当前主题同一色温。
    val tintTop = if (palette.dark) {
        lerp(lerp(palette.surfaceTop, palette.surfaceHigh, 0.32f), glowColor, 0.09f)
    } else {
        lerp(palette.surfaceTop, Color.White, 0.42f)
    }
    val tintBottom = if (palette.dark) {
        lerp(lerp(palette.surfaceLow, palette.surfaceHigh, 0.62f), glowColor, 0.05f)
    } else {
        lerp(palette.surfaceTop, palette.surfaceHigh, 0.34f)
    }
    val specColor = lerp(Color.White, glowColor, if (palette.dark) 0.30f else 0.14f)
    val shadowColor = if (palette.dark) lerp(Color.Black, palette.surfaceLow, 0.25f) else Color(0.06f, 0.07f, 0.10f)
    val baseAlpha = if (palette.dark) 0.64f else 0.78f

    // wrapContentSize(unbounded=true) 让阴影绘制区（56+2×10dp）不被轨道 64dp 高度约束裁掉；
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
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.5f)
                alpha = presence.value
                clip = false
            },
    ) {
        ExDockLensCanvas(
            modifier = Modifier.matchParentSize(),
            dynamics = dynamics,
            tintTop = tintTop,
            tintBottom = tintBottom,
            glowColor = glowColor,
            specColor = specColor,
            shadowColor = shadowColor,
            baseAlpha = baseAlpha,
            dark = palette.dark,
            padPx = padPx,
        )
        // 语义与测试锚点：单独的本体尺寸盒，落在玻璃层中心，不把 10dp 阴影画布算进宽度。
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(slotWidth)
                .height(lensHeight)
                .testTag("ex-dock-indicator"),
        )
    }
}

@Composable
private fun ExDockLensCanvas(
    dynamics: ExDockLensDynamics,
    tintTop: Color,
    tintBottom: Color,
    glowColor: Color,
    specColor: Color,
    shadowColor: Color,
    baseAlpha: Float,
    dark: Boolean,
    padPx: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val motion = (dynamics.velocity / 10f).coerceIn(-1f, 1f)
        val energy = dynamics.energy.coerceIn(0f, 1f)
        val highlight = dynamics.highlightLag.coerceIn(-0.6f, 0.6f)
        val drawnByShader = Build.VERSION.SDK_INT >= 33 && exDockLensRenderer().draw(
            canvas = drawContext.canvas.nativeCanvas,
            width = size.width,
            height = size.height,
            padPx = padPx,
            paletteDark = dark,
            baseAlpha = baseAlpha,
            motion = motion,
            energy = energy,
            highlight = highlight,
            tintTop = tintTop,
            tintBottom = tintBottom,
            glowColor = glowColor,
            specColor = specColor,
            shadowColor = shadowColor,
        )
        if (!drawnByShader) {
            drawExDockLensFallback(
                tintTop = tintTop,
                tintBottom = tintBottom,
                glowColor = glowColor,
                specColor = specColor,
                shadowColor = shadowColor,
                dark = dark,
                baseAlpha = baseAlpha,
                motion = motion,
                energy = energy,
                highlight = highlight,
                padPx = padPx,
            )
        }
    }
}

/**
 * AGSL 玻璃着色器（API 33+）。
 * 输入坐标系：整块画布（含阴影留白）左上角为 (0,0)，玻璃本体居中，半径 = 本体高 / 2。
 * 输出为预乘 alpha 的 RGBA。布局：
 * 1) 外部接触阴影：随能量和速度偏移、放大；
 * 2) 半透明玻璃体：上下渐变 + 顶部体积光 + 高光椭圆（随 highlight 滞后）；
 * 3) 折射壁：SDF 法线计算上下左右壁厚，暗化侧/底壁、弯折内部高光与底部焦散；
 * 4) 边缘色散：仅侧壁、随运动增强，冷/暖细边；
 * 5) 上沿硬高光与内阴影，让玻璃有真实倒角厚度。
 */
private const val EX_DOCK_LENS_AGSL = """
uniform float2 size;
uniform float pad;
uniform float radius;
uniform float dark;
uniform float baseAlpha;
uniform float motion;
uniform float energy;
uniform float highlight;
uniform float3 tintTop;
uniform float3 tintBottom;
uniform float3 glowColor;
uniform float3 specColor;
uniform float3 shadowColor;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float sq(float x) {
    return x * x;
}

half4 main(float2 coord) {
    float2 center = size * 0.5;
    float2 p = coord - center;
    float2 halfSize = max(center - float2(pad, pad), float2(1.0, 1.0));
    float r = min(radius, halfSize.y);
    float d = sdRoundBox(p, halfSize, r);
    float inside = 1.0 - smoothstep(-0.75, 0.75, d);
    float depth = max(-d, 0.0);

    // SDF 法线：指向外；圆角胶囊的左右两端会平滑过渡到水平法线。
    float e = 1.1;
    float2 grad = float2(
        sdRoundBox(p + float2(e, 0.0), halfSize, r) - sdRoundBox(p - float2(e, 0.0), halfSize, r),
        sdRoundBox(p + float2(0.0, e), halfSize, r) - sdRoundBox(p - float2(0.0, e), halfSize, r)
    );
    float2 nrm = normalize(grad + float2(1e-4, 1e-4));

    // 画布边缘衰减，让外阴影在 10dp 留白内自然消失，不出现硬切边。
    float edgeFade = smoothstep(0.0, pad * 0.55, min(min(coord.x, size.x - coord.x), min(coord.y, size.y - coord.y)));

    // 1) 外部阴影：速度拖出一点偏移，能量越大越浮、越扩散。
    float2 shOff = float2(clamp(motion, -1.0, 1.0) * (1.5 + 2.0 * energy), 1.8 + 2.8 * energy);
    float sdAmb = sdRoundBox(p - shOff, halfSize - float2(0.8, 0.8), r);
    float blurAmb = 6.0 + 5.0 * energy + pad * 0.18;
    float shAmb = exp(-max(sdAmb, 0.0) / blurAmb) * mix(0.26, 0.40, dark);
    float sdCon = sdRoundBox(p - float2(shOff.x * 0.5, 1.0 + 1.4 * energy), halfSize - float2(1.2, 1.2), r);
    float shCon = exp(-max(sdCon, 0.0) / (2.2 + 1.8 * energy)) * mix(0.18, 0.32, dark);
    float shadowA = (1.0 - (1.0 - shAmb) * (1.0 - shCon)) * edgeFade;

    if (inside <= 0.001 && shadowA <= 0.001) {
        return half4(0.0);
    }

    float2 n = p / halfSize;
    float yN = clamp(n.y, -1.0, 1.0);
    float topness = 1.0 - smoothstep(-1.0, 1.0, yN);
    float up = clamp(-nrm.y, 0.0, 1.0);
    float down = clamp(nrm.y, 0.0, 1.0);
    float side = abs(nrm.x);
    float hx = clamp(highlight, -0.6, 0.6);

    // 2) 玻璃体：底材取主题色，顶部偏亮、底部偏深；顶部再叠一层体积漫射。
    float3 body = mix(tintBottom, tintTop, topness);
    float topWash = 1.0 - smoothstep(-1.0, 0.15, yN);
    body += mix(specColor, float3(1.0), 0.35) * topWash * mix(0.045, 0.032, dark);

    // 折射壁：越靠边越像进入厚玻璃的侧壁，偏暗并带主题色弯折光。
    float wallPx = clamp(radius * 0.26, 2.4, 7.0);
    float tWall = clamp(depth / wallPx, 0.0, 1.0);
    float wallFall = 1.0 - tWall;
    float wallSq = wallFall * wallFall;
    float wallShade = wallSq * (0.20 + 0.50 * down + 0.30 * side);
    body *= 1.0 - clamp(wallShade * mix(0.22, 0.34, dark), 0.0, 0.50);

    // 左右壁内侧的弯月折射带：让玻璃体不是一块平面色，而是有厚度的弧面。
    float meniscus = exp(-sq((abs(n.x) - 0.80) / 0.10)) * exp(-sq(yN * 0.65));
    body += specColor * meniscus * (0.026 + 0.026 * energy);
    body += glowColor * meniscus * 0.035;

    // 椭圆高光：主高光 + 细长条；随 highlight 横向滞后，移动时像内部反射追不上玻璃体。
    float2 gq = (n - float2(0.14 + hx * 0.95, -0.56)) / float2(0.58, 0.26);
    float glint = exp(-dot(gq, gq) * 1.7);
    float2 sq2 = (n - float2(0.10 + hx * 1.18, -0.74)) / float2(0.43, 0.075);
    float streak = exp(-dot(sq2, sq2) * 2.0);
    body += specColor * glint * (0.105 + 0.05 * energy);
    body += mix(specColor, float3(1.0), 0.25) * streak * (0.12 + 0.045 * energy);

    // 底部焦散：光从下壁弯折回来的一团有色亮斑，随高光同向滞后。
    float2 bq = (n - float2(0.02 + hx * 0.70, 0.80)) / float2(0.62, 0.12);
    float bounce = exp(-dot(bq, bq) * 1.8);
    body += glowColor * bounce * (0.17 + 0.065 * energy);
    body += specColor * bounce * 0.045;

    // 内壁焦散线：贴着底/侧壁的一条窄亮边，交代壁厚。
    float causticBand = exp(-sq((tWall - 0.30) / 0.22));
    float causticMask = causticBand * clamp(down * 0.85 + side * 0.55, 0.0, 1.0);
    body += glowColor * causticMask * (0.18 + 0.055 * energy);
    body += specColor * causticMask * 0.03;

    // 边缘色散：只在侧壁明显，速度越快越可见；暖左冷右，幅度克制不出现彩虹边。
    float disp = (0.25 + 0.75 * energy) * (0.45 + 0.55 * abs(motion));
    float3 fringeCol = mix(mix(glowColor, float3(1.0), 0.35), mix(tintTop, float3(1.0), 0.20), clamp(nrm.x * 0.5 + 0.5, 0.0, 1.0));
    float fringe = side * side * wallSq * disp;
    body = mix(body, fringeCol, clamp(fringe * 0.16, 0.0, 0.18));

    // 顶部倒角内侧阴影：紧贴亮边下方压一道暗线，玻璃边缘才会“厚”。
    float topInnerShade = up * exp(-sq((depth - 2.4) / 1.4));
    body *= 1.0 - mix(0.09, 0.12, 1.0 - dark) * topInnerShade;

    // 4) 上沿与侧沿高光。
    float rim = 1.0 - smoothstep(0.0, 1.7, depth);
    float topBevel = up * exp(-depth / 1.35);
    float rimLight = rim * (0.36 * up + 0.15 * side + 0.035);
    float topGlowWide = up * exp(-depth / (wallPx * 0.55)) * 0.12;

    // 玻璃厚边 alpha 稍高，内部稍透，能透出底轨的色阶。
    float bodyAlpha = clamp(baseAlpha + wallSq * 0.09 + rim * 0.10, 0.0, 0.94) * inside;
    float3 col = clamp(body, 0.0, 1.0);
    float3 premul = col * bodyAlpha;
    float a = bodyAlpha;

    float specA = clamp(rimLight + topGlowWide + topBevel * 0.22 + glint * 0.20 + streak * 0.18, 0.0, 0.90) * inside;
    premul = mix(specColor, float3(1.0), 0.22) * specA + premul * (1.0 - specA);
    a = specA + a * (1.0 - specA);

    // 5) 合成到外部阴影上。
    float3 outRGB = premul + shadowColor * shadowA * (1.0 - a);
    float outA = a + shadowA * (1.0 - a);
    outRGB = min(outRGB, float3(1.0, 1.0, 1.0));
    outA = clamp(outA, 0.0, 1.0);
    return half4(outRGB.x, outRGB.y, outRGB.z, outA);
}
"""

private val exDockLensRenderers = ThreadLocal<ExDockLensRenderer>()

@RequiresApi(33)
private fun exDockLensRenderer(): ExDockLensRenderer {
    var renderer = exDockLensRenderers.get()
    if (renderer == null) {
        renderer = ExDockLensRenderer()
        exDockLensRenderers.set(renderer)
    }
    return renderer
}

@RequiresApi(33)
private class ExDockLensRenderer {
    private val shader: RuntimeShader? = runCatching { RuntimeShader(EX_DOCK_LENS_AGSL) }
        .onFailure { Log.w("ExDockGlass", "AGSL 编译失败，退回 Canvas 分层玻璃", it) }
        .getOrNull()
    private val paint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        padPx: Float,
        paletteDark: Boolean,
        baseAlpha: Float,
        motion: Float,
        energy: Float,
        highlight: Float,
        tintTop: Color,
        tintBottom: Color,
        glowColor: Color,
        specColor: Color,
        shadowColor: Color,
    ): Boolean {
        val s = shader ?: return false
        if (width <= 0f || height <= 0f) return false
        s.setFloatUniform("size", width, height)
        s.setFloatUniform("pad", padPx)
        s.setFloatUniform("radius", (height - padPx * 2f) * 0.5f)
        s.setFloatUniform("dark", if (paletteDark) 1f else 0f)
        s.setFloatUniform("baseAlpha", baseAlpha)
        s.setFloatUniform("motion", motion)
        s.setFloatUniform("energy", energy)
        s.setFloatUniform("highlight", highlight)
        s.setFloatUniform("tintTop", tintTop.red, tintTop.green, tintTop.blue)
        s.setFloatUniform("tintBottom", tintBottom.red, tintBottom.green, tintBottom.blue)
        s.setFloatUniform("glowColor", glowColor.red, glowColor.green, glowColor.blue)
        s.setFloatUniform("specColor", specColor.red, specColor.green, specColor.blue)
        s.setFloatUniform("shadowColor", shadowColor.red, shadowColor.green, shadowColor.blue)
        paint.shader = s
        canvas.drawRect(0f, 0f, width, height, paint)
        return true
    }
}

/** 低版本 / Shader 不可用时的分层 Canvas 玻璃：同样保留外部阴影、体渐变、顶部高光、底部焦散和亮边。 */
private fun DrawScope.drawExDockLensFallback(
    tintTop: Color,
    tintBottom: Color,
    glowColor: Color,
    specColor: Color,
    shadowColor: Color,
    dark: Boolean,
    baseAlpha: Float,
    motion: Float,
    energy: Float,
    highlight: Float,
    padPx: Float,
) {
    val left = padPx
    val top = padPx
    val lensW = size.width - padPx * 2f
    val lensH = size.height - padPx * 2f
    if (lensW <= 0f || lensH <= 0f) return
    val r = lensH / 2f
    val cr = CornerRadius(r, r)
    val lensTopLeft = Offset(left, top)
    val lensSize = Size(lensW, lensH)
    val path = Path().apply { addRoundRect(RoundRect(Rect(lensTopLeft, lensSize), cr)) }
    val shiftX = motion.coerceIn(-1f, 1f) * (1.5f + 2.5f * energy) * density
    val shadowBoost = if (dark) 1f else 0.85f

    // 外部阴影：3 层由深到浅的扩张圆角矩形，近似软阴影。
    for (i in 3 downTo 1) {
        val grow = (i * (1.2f + energy * 1.0f)) * density
        drawRoundRect(
            color = shadowColor.copy(alpha = (0.11f - i * 0.02f) * shadowBoost),
            topLeft = Offset(left - grow + shiftX, top - grow + (1.2f + 2.2f * energy) * density),
            size = Size(lensW + grow * 2f, lensH + grow * 2f),
            cornerRadius = CornerRadius(r + grow, r + grow),
        )
    }

    // 玻璃体：上下渐变、半透明，能透出底轨色阶。
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(tintTop.copy(alpha = baseAlpha), tintBottom.copy(alpha = baseAlpha)),
            startY = top,
            endY = top + lensH,
        ),
        topLeft = lensTopLeft,
        size = lensSize,
        cornerRadius = cr,
    )

    clipPath(path) {
        val topWash = if (dark) 0.08f else 0.20f
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(specColor.copy(alpha = topWash), Color.Transparent),
                startY = top,
                endY = top + lensH * 0.62f,
            ),
            topLeft = Offset(left, top),
            size = Size(lensW, lensH * 0.62f),
        )

        // 顶部主高光：横向椭圆，中心随 highlight 滞后。
        val glintW = lensW * 0.40f
        val glintX = left + lensW * (0.34f + highlight * 0.42f)
        drawOval(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    specColor.copy(alpha = (0.24f + energy * 0.09f).coerceAtMost(0.42f)),
                    Color.Transparent,
                ),
                startX = glintX - glintW / 2f,
                endX = glintX + glintW / 2f,
            ),
            topLeft = Offset(glintX - glintW / 2f, top + lensH * 0.08f),
            size = Size(glintW, lensH * 0.14f),
        )

        // 底部焦散：主题色暖光贴着底壁反弹。
        val bounceW = lensW * 0.52f
        val bounceX = left + lensW * (0.52f + highlight * 0.35f)
        drawOval(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    glowColor.copy(alpha = (0.24f + energy * 0.08f).coerceAtMost(0.4f)),
                    Color.Transparent,
                ),
                startX = bounceX - bounceW / 2f,
                endX = bounceX + bounceW / 2f,
            ),
            topLeft = Offset(bounceX - bounceW / 2f, top + lensH * 0.78f),
            size = Size(bounceW, lensH * 0.12f),
        )

        // 底部内侧阴影，交代壁厚。
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, shadowColor.copy(alpha = if (dark) 0.18f else 0.10f)),
                startY = top + lensH * 0.72f,
                endY = top + lensH,
            ),
            topLeft = Offset(left, top + lensH * 0.72f),
            size = Size(lensW, lensH * 0.28f),
        )
    }

    // 外沿亮边：顶部亮、底部弱；Canvas 兜底用整圈细描边 + 顶部亮弧即可读成玻璃边。
    drawRoundRect(
        color = specColor.copy(alpha = if (dark) 0.30f else 0.55f),
        topLeft = lensTopLeft,
        size = lensSize,
        cornerRadius = cr,
        style = Stroke(width = 1.05.dp.toPx()),
    )
    val arcInset = 2.2f * density
    clipPath(
        Path().apply {
            addRoundRect(
                RoundRect(
                    Rect(
                        left + arcInset,
                        top + arcInset,
                        left + lensW - arcInset,
                        top + lensH * 0.52f + arcInset,
                    ),
                    CornerRadius(r - arcInset, r - arcInset),
                )
            )
        }
    ) {
        drawRoundRect(
            color = specColor.copy(alpha = if (dark) 0.34f else 0.62f),
            topLeft = Offset(left + arcInset, top + arcInset),
            size = Size(lensW - arcInset * 2f, lensH * 0.52f),
            cornerRadius = CornerRadius(r - arcInset, r - arcInset),
            style = Stroke(width = 1.35.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}
