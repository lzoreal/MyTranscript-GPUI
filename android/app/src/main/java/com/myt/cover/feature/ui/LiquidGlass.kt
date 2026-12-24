package com.myt.cover.feature.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Android 13+ 前景玻璃材质，对齐 cover-tint-2026 原型 `.ct-glass` / `.mt-ib`：
 * 白 10% 底 + 上沿 1dp 白 22% bevel 高光 + 按压极轻提亮。
 * 不再叠深色 tint、边缘折射 spec/rim 或环境光，避免与真实后景模糊叠加后发灰发脏。
 * 低于 API 33 时直接返回原 Modifier，沿用调用方的半透明底色兜底。
 *
 * 性能约定（见架构与性能评审 P1-2）：
 * - RuntimeShader/Paint 按绘制线程缓存复用，不在 drawWithCache 缓存块里反复创建/编译；
 * - press 传入 State<Float> 且只在 onDrawBehind 读取，按压动画只触发重绘，不会让缓存块失效或重组。
 */
fun Modifier.liquidGlassSurface(
    cornerRadius: Dp = 16.dp,
    circle: Boolean = false,
    fill: Color = Color.White.copy(alpha = 0.10f),
    bevelAlpha: Float = 0.22f,
    press: State<Float>? = null,
    quality: GlassQuality = GlassQuality.AUTO,
): Modifier {
    val effective = resolveGlassQuality(quality)
    if (effective == GlassQuality.OFF || Build.VERSION.SDK_INT < 33) return this
    return this.drawWithCache {
        val radiusPx = cornerRadius.toPx()
        val bevelPx = 1.dp.toPx()
        val fr = fill.red
        val fg = fill.green
        val fb = fill.blue
        val fa = fill.alpha.coerceIn(0f, 1f)
        val bevel = bevelAlpha.coerceIn(0f, 1f)
        onDrawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@onDrawBehind
            val r = if (circle) min(w, h) / 2f else radiusPx.coerceAtMost(min(w, h) / 2f)
            drawIntoCanvas { canvas ->
                liquidGlassRenderer().draw(
                    canvas = canvas.nativeCanvas,
                    width = w,
                    height = h,
                    radius = r,
                    fr = fr,
                    fg = fg,
                    fb = fb,
                    alpha = fa,
                    bevel = bevel,
                    bevelPx = bevelPx,
                    press = press?.value?.coerceIn(0f, 1f) ?: 0f,
                )
            }
        }
    }
}

@RequiresApi(33)
private class GlassRenderer {
    private val shader = RuntimeShader(LIQUID_GLASS_AGSL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = this@GlassRenderer.shader }

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        radius: Float,
        fr: Float,
        fg: Float,
        fb: Float,
        alpha: Float,
        bevel: Float,
        bevelPx: Float,
        press: Float,
    ) {
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("fillColor", fr, fg, fb)
        shader.setFloatUniform("fillAlpha", alpha)
        shader.setFloatUniform("bevelAlpha", bevel)
        shader.setFloatUniform("bevelPx", bevelPx)
        shader.setFloatUniform("press", press)
        paint.shader = shader
        canvas.drawRoundRect(0f, 0f, width, height, radius, radius, paint)
    }
}

private val glassRenderers = ThreadLocal<GlassRenderer>()

@RequiresApi(33)
private fun liquidGlassRenderer(): GlassRenderer {
    var renderer = glassRenderers.get()
    if (renderer == null) {
        renderer = GlassRenderer()
        glassRenderers.set(renderer)
    }
    return renderer
}

private const val LIQUID_GLASS_AGSL = """
uniform float2 size;
uniform float radius;
uniform float3 fillColor;
uniform float fillAlpha;
uniform float bevelAlpha;
uniform float bevelPx;
uniform float press;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - halfSize;
    float d = sdRoundBox(p, halfSize, radius);
    float mask = 1.0 - smoothstep(-0.75, 0.75, d);
    if (mask <= 0.001) {
        return half4(0.0);
    }

    // 底：纯色半透明（默认白 10%），不加任何深色 tint。
    float baseA = clamp(fillAlpha + press * 0.04, 0.0, 1.0);

    // 上沿 1dp 内高光（原型 --ct-bevel: inset 0 1px 0 rgba(255,255,255,.22)）：
    // 用 SDF 梯度取朝上的边缘，圆钮/圆角矩形都只在上沿弧线亮，不污染底部与左右边。
    float e = 1.0;
    float2 g = float2(
        sdRoundBox(p + float2(e, 0.0), halfSize, radius) - sdRoundBox(p - float2(e, 0.0), halfSize, radius),
        sdRoundBox(p + float2(0.0, e), halfSize, radius) - sdRoundBox(p - float2(0.0, e), halfSize, radius)
    );
    float2 n = normalize(g + float2(1e-5));
    float up = clamp(-n.y, 0.0, 1.0);
    float depthIn = max(-d, 0.0);
    float band = 1.0 - smoothstep(0.0, bevelPx * 1.35, depthIn);
    float bevelA = clamp(bevelAlpha * band * pow(up, 1.35) * mask + press * 0.03 * band, 0.0, 1.0);

    // 合成：底色之上叠白色高光（预乘 alpha 输出）。
    float outA = baseA + bevelA * (1.0 - baseA);
    float3 premul = fillColor * baseA + float3(1.0) * bevelA * (1.0 - baseA);
    return half4(clamp(premul, 0.0, 1.0), clamp(outA, 0.0, 1.0)) * mask;
}
"""

/**
 * 根页面后景捕获闸门（Motion 3.0 P0-1 修订）：
 * - [shouldRecord]：空闲检测（FROZEN 默认策略）。连续快速重绘（动画/滚动）期间不录整页离屏层，
 *   只有"两次绘制之间出现 ≥idleGapNanos 的空档"才视为已静止并录制；尝试时间戳每帧刷新，这是空闲检测的必要条件。
 * - [shouldRecordThrottled]：节流策略（THROTTLED）。连续运动中仍按 minGapNanos 节拍录制，"上次成功录制"时间戳只在成功时推进。
 * - [noteAttempt] / [isDrawing]：记录与查询最近一次绘制时间，用于暂停期间维持空闲计时和运动结束后的单次补录判定。
 * 纯时间判定，不依赖 Android 类，便于单测。
 */
class BackdropFrameGate(
    private val idleGapNanos: Long = IDLE_GAP_NANOS,
) {
    private var lastAttemptNanos: Long? = null
    private var lastRecordNanos: Long? = null

    /** 记录"当前帧发生了绘制"。被暂停或被模态遮挡而不录制的帧也必须调用，以维持空闲计时。 */
    fun noteAttempt(nowNanos: Long) {
        lastAttemptNanos = nowNanos
    }

    /** 空闲检测：距上次绘制 ≥ idleGapNanos 才允许录制。每帧都会刷新"尝试时间戳"（原始语义保留）。 */
    fun shouldRecord(nowNanos: Long): Boolean {
        val last = lastAttemptNanos
        lastAttemptNanos = nowNanos
        if (last != null && nowNanos - last < idleGapNanos) return false
        lastRecordNanos = nowNanos
        return true
    }

    /** 节流录制：连续运动中按 minGapNanos 节拍录制；距上次成功录制不足一节拍时跳过。 */
    fun shouldRecordThrottled(nowNanos: Long, minGapNanos: Long): Boolean {
        lastAttemptNanos = nowNanos
        val last = lastRecordNanos
        if (last != null && nowNanos - last < minGapNanos) return false
        lastRecordNanos = nowNanos
        return true
    }

    /** 距最近一次绘制是否在 withinNanos 之内（判定"仍在连续绘制"）。 */
    fun isDrawing(nowNanos: Long, withinNanos: Long = idleGapNanos): Boolean {
        val last = lastAttemptNanos ?: return false
        return nowNanos - last < withinNanos
    }

    /** 模态遮挡 / 玻璃关闭后重置，确保恢复时首帧必定重新录制。 */
    fun reset() {
        lastAttemptNanos = null
        lastRecordNanos = null
    }

    companion object {
        /** 空闲阈值：相邻两次绘制间隔 ≥56ms 视为"已静止"。 */
        const val IDLE_GAP_NANOS = 56_000_000L
    }
}

/**
 * 运动中玻璃后景策略（用户 2026-12-25 决策：FROZEN / THROTTLED 两档都实现，按实测定默认）。
 * - [BackdropMotionMode.FROZEN]（默认）：连续重绘期间不录制，玻璃沿用上一张真实快照——运动开始瞬间材质不再从玻璃硬切成纯色；
 *   新增帧成本为 0。
 * - [BackdropMotionMode.THROTTLED]：连续重绘期间每 [MotionBackdrop.throttleMs] 毫秒录制一次，背景跟随运动；
 *   必须先通过帧预算实测（录制帧总耗时 ≤10ms@60Hz）才可设为默认。
 * Debug 包可用 `adb shell am start -n com.myt.cover/.MainActivity --es myt_backdrop_mode throttled` 做 A/B 实测。
 */
enum class BackdropMotionMode { FROZEN, THROTTLED }

object MotionBackdrop {
    @Volatile
    var mode: BackdropMotionMode = BackdropMotionMode.FROZEN

    @Volatile
    var throttleMs: Int = 48

    val throttleGapNanos: Long get() = throttleMs.coerceAtLeast(1) * 1_000_000L
}

/**
 * 运动结束后的"单次补录"调度器：短延迟轮询只做时间判定（不触发绘制）；确认页面已静止后才回调一次 onIdle 失效绘制，
 * 让下一帧重新录制。替代旧实现"每跳一帧就 delay(80)+tick++"的永久重绘循环：运动期间不再产生任何额外帧。
 * 纯时间判定，不依赖 Android 类，便于单测。
 */
class BackdropRefreshScheduler(
    private val delayMs: Long = 80L,
    private val idleGapNanos: Long = BackdropFrameGate.IDLE_GAP_NANOS,
) {
    private var job: Job? = null

    fun schedule(scope: CoroutineScope, gate: BackdropFrameGate, onIdle: () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch {
            while (true) {
                delay(delayMs)
                if (!gate.isDrawing(System.nanoTime(), idleGapNanos)) break
            }
            onIdle()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}

/** 根页面捕获层句柄：由 MainActivity 提供，底栏玻璃可采样页面区域做真实背景模糊与折射。 */
class GlassBackdropHost {
    var layer: androidx.compose.ui.graphics.layer.GraphicsLayer? = null

    /**
     * 是否存在可供玻璃采样的真实页面快照。
     * Motion 3.0 P0-1 起语义变更：运动中的连续帧不再把 active 置 false（旧快照继续用于模糊），
     * 仅在模态浮层打开 / 玻璃关闭 / 首帧尚未录制时为 false。
     */
    var active: Boolean = false

    /** 当前显示的是否为运动中沿用的旧快照（诊断用，不影响采样）。 */
    var frozen: Boolean = false

    /** 是否已有至少一帧可用的页面快照。 */
    var hasSnapshot: Boolean = false

    /** 当前打开的 GlassSheet 数量：>0 时主捕获层冻结上一帧页面，供 Sheet 真实后景采样。 */
    var openSheetCount by mutableIntStateOf(0)
}

val LocalGlassBackdrop = androidx.compose.runtime.staticCompositionLocalOf<GlassBackdropHost?> { null }

/**
 * 页面子树内部的 GlassSheet 专用句柄：页面记录的根捕获层对页面内玻璃不可见（避免递归），
 * Sheet 打开时主捕获层停止录制并冻结上一帧作为背景快照，Sheet 通过本句柄安全采样。
 */
val LocalGlassSheetHost = androidx.compose.runtime.staticCompositionLocalOf<GlassBackdropHost?> { null }

/**
 * 封面墙拖动期间置 true：本帧不录制新的页面快照（避免拖动时每帧做全屏离屏录制），
 * 玻璃沿用上一张快照继续模糊（FROZEN）；抬手静止后由 [BackdropRefreshScheduler] 触发一次补录。
 */
val LocalBackdropPause = androidx.compose.runtime.compositionLocalOf { androidx.compose.runtime.mutableStateOf(false) }

/**
 * 集中记录节点在根坐标系中的位置。玻璃后景采样需要该位置构造采样偏移；
 * 统一收敛在此处，避免各调用点重复挂 onGloballyPositioned + positionInRoot。
 */
fun Modifier.trackRootPosition(onPositioned: (Offset) -> Unit): Modifier =
    this.onGloballyPositioned { onPositioned(it.positionInRoot()) }

/**
 * 真实后景采样：把根页面已录制的 GraphicsLayer 按玻璃在根坐标系的位置偏移采样到玻璃下方。
 * API 33+ 走「内层高斯模糊 + 外层 AGSL 边缘位移/色散」的 RenderEffect 链，模拟玻璃边缘折射；
 * API 31-32 仅做高斯模糊；API 31 以下直接跳过，保留原有半透明兜底材质。
 */
@Composable
fun Modifier.liquidGlassBackdrop(
    host: GlassBackdropHost?,
    positionInRoot: () -> androidx.compose.ui.geometry.Offset,
    blurRadius: Dp = 16.dp,
    cornerRadius: Dp = 16.dp,
    circle: Boolean = false,
    refraction: Dp = 16.dp,
    dispersion: Float = 0.035f,
    saturation: Float = 1.8f,
    quality: GlassQuality = GlassQuality.AUTO,
): Modifier {
    val effective = resolveGlassQuality(quality)
    if (effective == GlassQuality.OFF || Build.VERSION.SDK_INT < 31 || host == null) return this
    val backdropLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    return this.drawWithCache {
        val blurPx = blurRadius.toPx().coerceAtLeast(0.1f)
        val refractPx = refraction.toPx().coerceAtLeast(0f)
        val cornerPx = cornerRadius.toPx()
        val shader = if (effective == GlassQuality.HIGH && Build.VERSION.SDK_INT >= 33 && refractPx > 0f) {
            createBackdropRefractionShader()
        } else {
            null
        }
        // 原型玻璃：blur(26px) saturate(180%)；标准档仅保留模糊 + 增饱和，不做折射色散。
        val backdropEffect = createBackdropEffect(shader, blurPx, saturation)
        onDrawBehind {
            // Motion 3.0 P0-1：只要存在真实快照就采样（含运动中的 FROZEN 旧快照），不再因连续重绘退回纯色填充。
            if (!host.active || !host.hasSnapshot) return@onDrawBehind
            val layer = host.layer ?: return@onDrawBehind
            val pos = positionInRoot()
            if (pos == androidx.compose.ui.geometry.Offset.Zero) return@onDrawBehind
            val w = size.width
            val h = size.height
            if (Build.VERSION.SDK_INT >= 33 && shader != null && w > 0f && h > 0f) {
                val r = if (circle) min(w, h) / 2f else cornerPx.coerceAtMost(min(w, h) / 2f)
                setBackdropRefractUniforms(
                    shader = shader,
                    posX = pos.x,
                    posY = pos.y,
                    width = w,
                    height = h,
                    radius = r,
                    refractPx = refractPx,
                    dispersion = dispersion.coerceIn(0f, 0.35f),
                )
            }
            // 不能直接给根录制层挂 renderEffect（会连带把整面墙一起模糊），
// 这里把根层按玻璃位置录进独立的局部图层，再对该图层施加 blur+saturate。
            backdropLayer.record(
                density = this,
                layoutDirection = layoutDirection,
                size = androidx.compose.ui.unit.IntSize(w.roundToInt(), h.roundToInt()),
            ) {
                translate(-pos.x, -pos.y) {
                    drawLayer(layer)
                }
            }
            backdropLayer.renderEffect = backdropEffect
            drawLayer(backdropLayer)
        }
    }
}

/**
 * GlassSheet 真实后景采样：Sheet 打开时把冻结的页面快照栅格化为 [ImageBitmap]（纯像素，无 RenderNode 引用，
 * 不会与仍在树中的页面层形成图元环），这里按 Sheet 位置绘制该位图并做 blur(26px→13/9dp) + saturate(180/140%)，
 * 再叠 50% 黑纱（等价于 CSS 中 Sheet 下方 scrim）。
 * 无快照 / 玻璃关闭 / API<31 时绘制不透明兜底底色，保证底层文字不会穿透。
 */
@Composable
fun Modifier.glassSheetBackdrop(
    snapshot: ImageBitmap?,
    positionInRoot: () -> androidx.compose.ui.geometry.Offset,
    blurRadius: Dp = 13.dp,
    saturation: Float = 1.8f,
    quality: GlassQuality = GlassQuality.AUTO,
    fallback: Color = Color(0xFF11171E),
): Modifier {
    val effective = resolveGlassQuality(quality)
    val backdropLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    return this.drawWithCache {
        val blurPx = blurRadius.toPx().coerceAtLeast(0.1f)
        val backdropEffect = if (Build.VERSION.SDK_INT >= 31) {
            createBackdropEffect(null, blurPx, saturation)
        } else {
            null
        }
        onDrawBehind {
            val pos = positionInRoot()
            // 快照是打开时冻结的纯像素位图，与当前帧是否在运动无关，无需再受 LocalBackdropPause 影响。
            val canSample = effective != GlassQuality.OFF &&
                Build.VERSION.SDK_INT >= 31 &&
                snapshot != null &&
                pos != androidx.compose.ui.geometry.Offset.Zero &&
                size.width > 0f && size.height > 0f
            if (!canSample) {
                drawRect(fallback)
                return@onDrawBehind
            }
            val w = size.width
            val h = size.height
            val bmp = snapshot!!.asAndroidBitmap()
            backdropLayer.record(
                density = this,
                layoutDirection = layoutDirection,
                size = androidx.compose.ui.unit.IntSize(w.roundToInt(), h.roundToInt()),
            ) {
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawBitmap(bmp, -pos.x, -pos.y, null)
                }
            }
            backdropLayer.renderEffect = backdropEffect
            drawLayer(backdropLayer)
            // 原型 .msheet-scrim 在 Sheet 后方：backdrop-filter 采样到的是叠了 50% 黑纱的页面。
            drawRect(Color.Black.copy(alpha = 0.50f))
        }
    }
}

@RequiresApi(33)
private fun createBackdropRefractionShader(): RuntimeShader? =
    runCatching { RuntimeShader(LIQUID_GLASS_REFRACT_AGSL) }
        .onFailure { android.util.Log.w("LiquidGlass", "折射着色器编译失败，回退高斯模糊", it) }
        .getOrNull()

/** 原型玻璃的 blur + saturate 组合；供首页顶栏等独立背景层复用（API 31+）。 */
@RequiresApi(31)
fun glassSaturatedBlurEffect(
    blurPx: Float,
    saturation: Float,
): androidx.compose.ui.graphics.RenderEffect =
    glassSaturatedBlurEffectAndroid(blurPx, saturation).asComposeRenderEffect()

@RequiresApi(31)
private fun glassSaturatedBlurEffectAndroid(
    blurPx: Float,
    saturation: Float,
): android.graphics.RenderEffect {
    val blur = android.graphics.RenderEffect.createBlurEffect(
        blurPx, blurPx, android.graphics.Shader.TileMode.CLAMP,
    )
    val matrix = android.graphics.ColorMatrix().apply {
        setSaturation(saturation.coerceIn(0.5f, 2.5f))
    }
    val saturate = android.graphics.RenderEffect.createColorFilterEffect(
        android.graphics.ColorMatrixColorFilter(matrix),
    )
    return android.graphics.RenderEffect.createChainEffect(saturate, blur)
}

@RequiresApi(31)
private fun createBackdropEffect(
    shader: RuntimeShader?,
    blurPx: Float,
    saturation: Float,
): androidx.compose.ui.graphics.RenderEffect {
    val blurred = glassSaturatedBlurEffectAndroid(blurPx, saturation)
    val result = if (Build.VERSION.SDK_INT >= 33 && shader != null) {
        applyBackdropRefraction(shader, blurred)
    } else {
        blurred
    }
    return result.asComposeRenderEffect()
}

@RequiresApi(33)
private fun setBackdropRefractUniforms(
    shader: RuntimeShader,
    posX: Float,
    posY: Float,
    width: Float,
    height: Float,
    radius: Float,
    refractPx: Float,
    dispersion: Float,
) {
    shader.setFloatUniform("glassPos", posX, posY)
    shader.setFloatUniform("glassSize", width, height)
    shader.setFloatUniform("radius", radius)
    shader.setFloatUniform("refractPx", refractPx)
    shader.setFloatUniform("dispersion", dispersion)
}

@RequiresApi(33)
private fun applyBackdropRefraction(
    shader: RuntimeShader,
    blurred: android.graphics.RenderEffect,
): android.graphics.RenderEffect {
    val refract = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
    return android.graphics.RenderEffect.createChainEffect(refract, blurred)
}

/**
 * 后景折射着色器：以玻璃圆角 SDF 的解析梯度作为法线，在靠近边缘的折射带内
 * 向外偏移采样坐标（外凸透镜观感），RGB 三通道按 dispersion 做轻微径向色散。
 * 玻璃中心区域不偏移，保持后景清晰；输入 content 已由内层 BlurEffect 模糊。
 */
private const val LIQUID_GLASS_REFRACT_AGSL = """
uniform shader content;
uniform float2 glassPos;
uniform float2 glassSize;
uniform float radius;
uniform float refractPx;
uniform float dispersion;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float sdAt(float2 p, float2 hs, float r) {
    return sdRoundBox(p, hs, r);
}

half4 main(float2 coord) {
    float2 local = coord - glassPos;
    float2 hs = glassSize * 0.5;
    float2 p = local - hs;
    float d = sdRoundBox(p, hs, radius);
    // 只处理玻璃边缘折射带，内部直接返回原始模糊后景（省采样）。
    if (d > 1.5 || d < -refractPx * 4.2) {
        return content.eval(coord);
    }

    float e = 2.0;
    float2 g = float2(
        sdAt(p + float2(e, 0.0), hs, radius) - sdAt(p - float2(e, 0.0), hs, radius),
        sdAt(p + float2(0.0, e), hs, radius) - sdAt(p - float2(0.0, e), hs, radius)
    );
    float2 n = g / max(length(g), 0.0001);

    // 边缘 0~1.6*refract 的强折射权重 + 稍宽的柔和过渡。
    float edge = 1.0 - smoothstep(-refractPx * 1.6, 0.0, d);
    float soft = 1.0 - smoothstep(-refractPx * 4.2, 0.0, d);
    float amount = refractPx * (0.74 * edge + 0.12 * soft);

    float2 sr = coord + n * amount * (1.0 + dispersion);
    float2 sg = coord + n * amount;
    float2 sb = coord + n * amount * (1.0 - dispersion);
    half4 cr = content.eval(sr);
    half4 cg = content.eval(sg);
    half4 cb = content.eval(sb);
    return half4(cr.r, cg.g, cb.b, cg.a);
}
"""
