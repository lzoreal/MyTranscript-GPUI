package com.myt.cover.theme.expressive

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.myt.cover.R
import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.ui.Motion
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.resolveGlassQuality
import com.myt.cover.model.Show
import com.myt.cover.ui.CoverImage
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.motion.motionPress
import com.myt.cover.ui.motion.motionPressCombined
import com.myt.cover.ui.mtGlassSurface
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 表现力主题统一字体：Poppins Medium（SIL OFL）。
 * 对齐 SimpMusic：整套界面只有这一个字体文件，所有字重都映射到它（不做字重切换，仅靠字号与颜色分层）。
 */
/** 表达力主题统一页面横向基准：所有一级页、二级列表、浮层内容共用同一 16dp 边距。 */
internal val ExPageGutter = 16.dp

val ExDefaultFontFamily: FontFamily = FontFamily(
    Font(R.font.poppins_medium, FontWeight.Normal),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_medium, FontWeight.SemiBold),
    Font(R.font.poppins_medium, FontWeight.Bold),
    Font(R.font.poppins_medium, FontWeight.ExtraBold),
)

/** 当前界面字体族：自定义主题激活时由 [LocalExFontFamily] 注入，否则回落到默认 Poppins。 */
val ExFontFamily: FontFamily
    @Composable
    @ReadOnlyComposable
    get() = LocalExFontFamily.current

@Composable
fun exPalette(): ExpressivePalette = LocalExpressiveChrome.current.palette

/** 主题「界面动效」开关（与液态玻璃同层，随主题下发）；关闭后旋转/呼吸/跳动条全部静止。 */
val LocalExpressiveMotion = staticCompositionLocalOf { true }

/**
 * 主题「拟物动效」开关（用户可选，默认关）：封面共享形变、浮层自 Dock 长出、电台转盘、
 * 波浪进度、唱片旋转、跳动条、低音呼吸这些实体/拟物类动效都挂在它下面。
 * 关闭时退回朴素界面：直接切换、直线进度条、静止跳动条、平铺电台列表。
 */
val LocalExpressiveMatter = staticCompositionLocalOf { false }

/**
 * 统一按压反馈：复用现有 [motionPress]（流驱动、draw 期读值、0 重组）。
 * 触控热区由各控件自身尺寸守门（图标键 ≥44dp、主按钮 ≥48dp）。
 */
@Composable
fun Modifier.exClick(
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    pressScale: Float = 0.97f,
    highlight: Float = 0.06f,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return this.motionPress(
        source = source,
        enabled = enabled,
        role = role,
        pressScale = pressScale,
        highlight = highlight,
        onClick = onClick,
    )
}

/** 同 [exClick]，额外支持长按（底栏标签 / 迷你胶囊 → 长按上下文菜单，对齐经典 motionPressCombined）。 */
@Composable
fun Modifier.exLongClick(
    onLongClick: () -> Unit,
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    pressScale: Float = 0.97f,
    highlight: Float = 0.06f,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return this.motionPressCombined(
        source = source,
        enabled = enabled,
        role = role,
        pressScale = pressScale,
        highlight = highlight,
        onClick = onClick,
        onLongClick = onLongClick,
    )
}

/**
 * 仅提供按压缩放与高亮绘制（不接管手势）：供已使用 toggleable 等自管交互的整行控件复用。
 * 与 [motionPress] 同样是流驱动 Animatable + draw 期读值，按压过程不重组。
 */
@Composable
internal fun Modifier.exPressDraw(
    source: MutableInteractionSource,
    pressScale: Float = 0.98f,
    highlight: Float = 0.05f,
): Modifier {
    val press = remember { Animatable(0f) }
    val motionOn = Motion.enabled()
    LaunchedEffect(source, motionOn) {
        if (!motionOn) {
            press.snapTo(0f)
            return@LaunchedEffect
        }
        source.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> press.animateTo(1f, Motion.Spring.Snappy)
                is PressInteraction.Release, is PressInteraction.Cancel -> press.animateTo(0f, Motion.Spring.Snappy)
            }
        }
    }
    return this.drawWithContent {
        val p = press.value
        if (p <= 0.0001f) {
            drawContent()
        } else {
            val s = 1f - (1f - pressScale) * p
            scale(s, s, pivot = center) { this@drawWithContent.drawContent() }
            if (highlight > 0f) {
                val r = min(12.dp.toPx(), size.minDimension / 2f)
                drawRoundRect(
                    color = Color.White.copy(alpha = highlight * p),
                    cornerRadius = CornerRadius(r, r),
                )
            }
        }
    }
}

/** 图标 / 字形切换交叉淡：关闭动效时直接替换；各调用方保持自身尺寸与对齐。 */
@Composable
internal fun <T> ExSwapContent(
    target: T,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable (T) -> Unit,
) {
    if (!exMicroMotionOn()) {
        Box(modifier, contentAlignment = contentAlignment) { content(target) }
    } else {
        AnimatedContent(
            targetState = target,
            modifier = modifier,
            transitionSpec = {
                fadeIn(tween(Motion.FAST, easing = Motion.Decel)) togetherWith
                    fadeOut(tween(Motion.PRESS, easing = Motion.Accel))
            },
            contentAlignment = contentAlignment,
            label = "exSwapContent",
        ) { value -> content(value) }
    }
}

/**
 * 表现力面板底：有真实页面 backdrop 且玻璃开启时走 Kyant 的真实后景采样（模糊 / 增饱和 /
 * 边缘折射 / 高光与内阴影 + Clear↔Tinted 铺纱）；无 backdrop、低版本或强度 0 时退回实底 +
 * 原 AGSL 高光兜底，保证文字不透字、列表可读。
 */
@Composable
fun Modifier.exGlass(
    shape: Shape,
    cornerRadius: Dp,
    circle: Boolean = false,
    fill: Color? = null,
    /** 浮层/模态面板用实底，不采样后景：彻底避免底层列表与按钮透成重影。 */
    opaqueFill: Boolean = false,
    /** 主题 Recipe 插槽（panel / card / overlay 等），缺省按面板处理。 */
    slot: String = "panel",
): Modifier {
    val chrome = LocalExpressiveChrome.current
    val p = chrome.palette
    val theme = LocalExTheme.current
    val glassShape = exThemeShape(shape, cornerRadius, circle, slot)
    val recipeFill = themeRecipeSurface(theme, slot)
    val recipeBorder = themeRecipeBorder(theme, slot) ?: p.onSurface.copy(alpha = 0.06f)
    val borderWidth = themeRecipeBorderWidth(theme, slot, themeStyleBorderWidth(theme, 0.75f)).dp
    val recipeBackdrop = Modifier.exCardBackdrop(glassShape, slot)
    if (opaqueFill) {
        val solid = fill ?: recipeFill ?: p.sheet
        return this
            .clip(glassShape)
            .background(solid)
            .then(recipeBackdrop)
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (p.dark) 0.045f else 0.14f),
                    0.45f to Color.Transparent,
                )
            )
            .border(borderWidth, recipeBorder, glassShape)
    }
    val quality = LocalGlassQuality.current
    val effective = resolveGlassQuality(quality)
    val base = fill?.let { opaqueOver(it, p.surfaceHigh) } ?: recipeFill ?: p.surfaceHigh
    val look = resolveExGlassLook(p.dark, chrome.glass, effective, chrome.glassStrength)
    val backdrop = LocalExBackdrop.current
    if (look.active && backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // 卡片/Sheet 用浅而宽的折射带，避免大面被中心透镜扭成凹槽；胶囊/圆键用尺寸比例。
        val large = !circle && cornerRadius >= 14.dp && cornerRadius < 32.dp
        return this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { glassShape },
                highlight = {
                    Highlight(
                        width = 0.75.dp,
                        alpha = look.highlightAlpha,
                    )
                },
                shadow = null,
                innerShadow = {
                    InnerShadow(
                        radius = if (large) 10.dp else 4.dp,
                        offset = DpOffset(0.dp, if (large) 2.dp else 1.dp),
                        color = Color.Black.copy(alpha = look.innerShadowAlpha),
                    )
                },
                effects = { exGlassEffects(look, large, glassShape) },
                onDrawSurface = { drawExGlassVeil(p.dark, look, fill) },
            )
            .then(recipeBackdrop)
    }
    val layers = resolveExGlassLayers(p.dark, effective, chrome.glass, chrome.glassStrength)
    if (!layers.active) {
        return this
            .clip(glassShape)
            .background(base)
            .then(recipeBackdrop)
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (p.dark) 0.045f else 0.30f),
                    0.5f to Color.Transparent,
                )
            )
            .border(borderWidth, recipeBorder, glassShape)
    }
    return this
        .clip(glassShape)
        .background(base)
        .then(recipeBackdrop)
        // 与关闭态同一层基线高光/弱描边保底，保证强度从 1% 往上时质感单调增强，不会低于 0% 的实底观感。
        .background(
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (p.dark) 0.045f else 0.30f),
                0.5f to Color.Transparent,
            )
        )
        .mtGlassSurface(
            quality = quality,
            cornerRadius = cornerRadius,
            circle = circle,
            fill = p.glassFill.copy(alpha = layers.fillAlpha),
            bevelAlpha = layers.bevelAlpha,
            fallback = base,
        )
        .background(
            Brush.linearGradient(
                0f to Color.White.copy(alpha = layers.topAlpha),
                0.36f to Color.Transparent,
                0.72f to Color.Transparent,
                1f to p.glassEdge.copy(alpha = layers.bottomWashAlpha),
            )
        )
        .border(borderWidth, recipeBorder, glassShape)
        .border(
            1.dp,
            Brush.linearGradient(
                0f to p.glassEdge.copy(alpha = layers.edgeStartAlpha),
                0.4f to p.glassEdge.copy(alpha = layers.edgeAlpha * 0.35f),
                0.65f to p.glassEdge.copy(alpha = layers.edgeAlpha * 0.25f),
                1f to p.glassEdge.copy(alpha = layers.edgeAlpha),
            ),
            glassShape,
        )
}

/**
 * exGlass 的玻璃层参数（AGSL 兜底层；纯函数便于单测核对清透 / 标准 / 着色、暗亮两套与档位/开关边界）。
 * 外观滑杆位置 0–100 与 [resolveExGlassLook] 同一口径：是否启用只由开关与档位决定，
 * 清透端把边缘/填充收薄到 0.75×，标准与着色端保持完整层级。
 */
internal data class ExGlassLayers(
    val active: Boolean,
    val topAlpha: Float,
    val edgeStartAlpha: Float,
    val edgeAlpha: Float,
    val fillAlpha: Float,
    val bottomWashAlpha: Float,
    val bevelAlpha: Float,
) {
    companion object {
        val Inactive = ExGlassLayers(false, 0f, 0f, 0f, 0f, 0f, 0f)
    }
}

internal fun resolveExGlassLayers(
    dark: Boolean,
    effective: GlassQuality,
    enabled: Boolean,
    strength: Int,
): ExGlassLayers {
    if (!enabled || effective == GlassQuality.OFF) return ExGlassLayers.Inactive
    val tint = strength.coerceIn(0, 100) / 100f
    // 清透端略收薄玻璃边缘与填充，但不清零（滑杆 0 是清透玻璃，不是关闭）；标准/着色保持满层。
    val s = 1f - exGlassClearing(tint) * 0.25f
    val high = effective == GlassQuality.HIGH
    val top = when {
        dark && high -> 0.22f
        dark -> 0.15f
        high -> 0.62f
        else -> 0.46f
    }
    val edge = if (high) 0.42f else 0.26f
    val fill = when {
        dark && high -> 0.20f
        dark -> 0.13f
        high -> 0.42f
        else -> 0.30f
    }
    val bevel = if (high) 0.46f else 0.30f
    val wash = if (dark) 0.06f else 0.20f
    return ExGlassLayers(
        active = true,
        topAlpha = top * s,
        edgeStartAlpha = (edge + 0.18f) * s,
        edgeAlpha = edge * s,
        fillAlpha = fill * s,
        bottomWashAlpha = wash * s,
        bevelAlpha = bevel * s,
    )
}

/** 半透明玻璃色在关闭玻璃后的近似实底（按 alpha 混到目标底上）。 */
private fun opaqueOver(top: Color, base: Color): Color {
    val a = top.alpha.coerceIn(0f, 1f)
    return Color(
        red = top.red * a + base.red * (1f - a),
        green = top.green * a + base.green * (1f - a),
        blue = top.blue * a + base.blue * (1f - a),
        alpha = 1f,
    )
}

/** 圆形图标键（既有图标）。 */
@Composable
fun ExIconButton(
    icon: MpIconKind,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 21.dp,
    glass: Boolean = true,
    container: Color? = null,
    tint: Color? = null,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
) {
    val tintColor = tint ?: exPalette().onSurface
    ExIconButtonShell(contentDescription, onClick, modifier, size, glass, container, enabled, shape) {
        ExSwapContent(target = icon, contentAlignment = Alignment.Center) { kind ->
            MpIcon(kind, Modifier.size(iconSize), tintColor)
        }
    }
}

/** 圆形图标键（主题专有图标）。 */
@Composable
fun ExGlyphButton(
    glyph: ExGlyphKind,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 21.dp,
    glass: Boolean = true,
    container: Color? = null,
    tint: Color? = null,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
) {
    val tintColor = tint ?: exPalette().onSurface
    ExIconButtonShell(contentDescription, onClick, modifier, size, glass, container, enabled, shape) {
        ExSwapContent(target = glyph, contentAlignment = Alignment.Center) { kind ->
            ExGlyph(kind, Modifier, tintColor, iconSize)
        }
    }
}

/** 一级首页页头统一的「我的」圆钮（对齐播客首页头像位：36dp 实底圆 + 耳机图标）。 */
@Composable
fun ExHomeMeButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.94f)
            .semantics { contentDescription = "我的" },
        contentAlignment = Alignment.Center,
    ) {
        ExGlyph(ExGlyphKind.Headphones, Modifier, p.onSurface, 19.dp)
    }
}

/** 一级首页页头统一的「设置」圆钮（对齐首页右侧圆钮：40dp 实底圆 + 齿轮图标）。 */
@Composable
fun ExHomeSettingsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    ExIconButton(
        icon = MpIconKind.Gear,
        contentDescription = "设置",
        onClick = onClick,
        modifier = modifier,
        size = 40.dp,
        iconSize = 18.dp,
        glass = false,
        container = p.surfaceHigh,
        tint = p.onSurfaceVariant,
    )
}

@Composable
private fun ExIconButtonShell(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier,
    size: Dp,
    glass: Boolean,
    container: Color?,
    enabled: Boolean,
    shape: Shape = CircleShape,
    content: @Composable () -> Unit,
) {
    val bg = if (glass) {
        Modifier.exGlass(shape, size / 2, circle = shape == CircleShape, fill = container, slot = "button")
    } else {
        Modifier.clip(shape).background(container ?: Color.Transparent)
    }
    Box(
        modifier = modifier
            .size(size)
            .then(bg)
            .exClick(onClick = onClick, enabled = enabled)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** 列表项增删 / 换位统一动效：进场淡入、退场淡出、剩余项平滑让位；关闭「界面动效」时全部直切。 */
@Composable
internal fun LazyItemScope.exAnimateItem(): Modifier {
    val motionOn = LocalExpressiveMotion.current
    return if (!motionOn) {
        Modifier
    } else {
        Modifier.animateItem(
            fadeInSpec = tween(durationMillis = Motion.CONTENT, easing = Motion.Decel),
            placementSpec = tween(durationMillis = Motion.BASE, easing = Motion.Std),
            fadeOutSpec = tween(durationMillis = Motion.EXIT, easing = Motion.Accel),
        )
    }
}

/** 网格列表项增删 / 换位统一动效（筛选、搜索、网格↔列表切换时随位置平滑落位）。 */
@Composable
internal fun LazyGridItemScope.exAnimateGridItem(): Modifier {
    val motionOn = LocalExpressiveMotion.current
    return if (!motionOn) {
        Modifier
    } else {
        Modifier.animateItem(
            fadeInSpec = tween(durationMillis = Motion.CONTENT, easing = Motion.Decel),
            placementSpec = tween(durationMillis = Motion.BASE, easing = Motion.Std),
            fadeOutSpec = tween(durationMillis = Motion.EXIT, easing = Motion.Accel),
        )
    }
}

/** 胶囊小键：筛选、快捷操作、页脚操作。选中态 = 浅蓝 primary 实底 + 深字（对齐 SimpMusic 胶囊）；切换时颜色过渡 + 轻弹落位。 */
@Composable
fun ExChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    height: Dp = 32.dp,
    horizontalPadding: Dp = 13.dp,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = exPalette()
    val theme = LocalExTheme.current
    val motionOn = LocalExpressiveMotion.current
    val spec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val shape = RoundedCornerShape(themeRecipeRadius(theme, "chip", 50f).dp)
    val recipeBorder = themeRecipeBorder(theme, "chip")
    val idleBorder = recipeBorder ?: p.onSurface.copy(alpha = if (p.dark) 0.16f else 0.14f)
    val borderWidth = themeRecipeBorderWidth(theme, "chip", themeStyleBorderWidth(theme, 1f)).dp
    val chipPadding = theme?.recipes?.get("chip")?.padding?.let { it.dp } ?: horizontalPadding
    val bg by animateColorAsState(
        targetValue = if (selected) p.primary else themeRecipeSurface(theme, "chip") ?: Color.Transparent,
        animationSpec = spec,
        label = "exChipBg",
    )
    val borderTint by animateColorAsState(
        targetValue = if (selected) Color.Transparent else idleBorder,
        animationSpec = spec,
        label = "exChipBorder",
    )
    val textTint by animateColorAsState(
        targetValue = if (selected) p.onPrimary else themeRecipeText(theme, "chip") ?: p.onSurfaceVariant,
        animationSpec = spec,
        label = "exChipText",
    )
    // 首次组合不弹；之后每次选中从 0.92 落回 1（接近临界阻尼、无过冲），关闭界面动效时直接置 1。
    val selectScale = remember { Animatable(1f) }
    var selectionReady by remember { mutableStateOf(false) }
    LaunchedEffect(selected) {
        if (!selectionReady) {
            selectionReady = true
            return@LaunchedEffect
        }
        if (!motionOn) {
            selectScale.snapTo(1f)
            return@LaunchedEffect
        }
        if (selected) {
            selectScale.snapTo(0.92f)
            selectScale.animateTo(1f, Motion.Spring.Settle)
        }
    }
    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = selectScale.value
                scaleY = selectScale.value
            }
            .height(height)
            .clip(shape)
            .background(bg)
            .border(borderWidth, borderTint, shape)
            .exClick(onClick = onClick, pressScale = 0.96f)
            .padding(horizontal = chipPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leading != null) leading()
        ExStateText(
            text = text,
            color = textTint,
            size = 14.sp,
            weight = FontWeight.Medium,
            maxLines = 1,
        )
        if (trailing != null) trailing()
    }
}

/** 段控（外观模式 / 播放页样式 / 字幕语言）：等分宽度，选中块用主色填充。 */
@Composable
fun <T> ExSegment(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 40.dp,
    contentDescription: String? = null,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val spec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val trackShape = RoundedCornerShape(50)
    val itemShape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .height(trackHeight)
            .exGlass(trackShape, trackHeight / 2)
            .padding(3.dp)
            .then(
                if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription }
                else Modifier
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { opt ->
            val on = opt == selected
            val pill by animateColorAsState(
                targetValue = if (on) p.primary else Color.Transparent,
                animationSpec = spec,
                label = "exSegmentPill",
            )
            val labelTint by animateColorAsState(
                targetValue = if (on) p.onPrimary else p.onSurfaceVariant,
                animationSpec = spec,
                label = "exSegmentLabel",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(itemShape)
                    .background(pill)
                    .exClick(onClick = { onSelect(opt) }, role = Role.Tab, pressScale = 0.96f, highlight = 0.04f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label(opt),
                    color = labelTint,
                    fontSize = 12.5.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                    fontFamily = ExFontFamily,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** 开关行：标题 + 右侧 Switch（复用 M3 无障碍语义，只换角色色）。 */
@Composable
fun ExSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val source = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .exPressDraw(source, pressScale = 0.985f, highlight = 0.04f)
            .toggleable(
                value = checked,
                interactionSource = source,
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, color = p.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = ExFontFamily)
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onPrimary,
                checkedTrackColor = p.primary,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = p.onSurface.copy(alpha = 0.92f),
                uncheckedTrackColor = p.surfaceHigh,
                uncheckedBorderColor = p.onSurfaceFaint.copy(alpha = 0.5f),
            ),
        )
    }
}

/**
 * 进度条（可拖可点）：轨道 + 填充 + 可选拇指；沉浸样式用 3dp / 无拇指 / onSurface 填充。
 * 可点区域高 28dp，读屏带进度语义。
 */
@Composable
fun ExSeekBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 4.dp,
    fill: Color,
    track: Color = exPalette().onSurface.copy(alpha = 0.14f),
    thumb: Color? = fill,
    thumbSize: Dp = 13.dp,
    enabled: Boolean = true,
    touchHeight: Dp = 28.dp,
    contentDescription: String = "播放进度",
) {
    var widthPx by remember { mutableIntStateOf(0) }
    val seek by rememberUpdatedState(onSeek)
    val clamped = progress.coerceIn(0f, 1f)
    val shown by animateFloatAsState(
        targetValue = clamped,
        animationSpec = if (exMicroMotionOn()) tween(Motion.FAST, easing = Motion.Linear) else snap(),
        label = "exSeekProgress",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(touchHeight)
            .onSizeChanged { widthPx = it.width }
            .semantics { this.contentDescription = contentDescription }
            .then(
                if (enabled) {
                    Modifier.pointerInput(widthPx) {
                        if (widthPx <= 0) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            seek((down.position.x / widthPx).coerceIn(0f, 1f))
                            drag(down.id) { change ->
                                seek((change.position.x / widthPx).coerceIn(0f, 1f))
                                change.consume()
                            }
                        }
                    }
                } else Modifier
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val cy = size.height / 2f
            val th = trackHeight.toPx()
            val r = th / 2f
            drawRoundRect(color = track, topLeft = Offset(0f, cy - r), size = Size(w, th), cornerRadius = CornerRadius(r, r))
            val fw = max(th, w * shown)
            drawRoundRect(color = fill, topLeft = Offset(0f, cy - r), size = Size(fw, th), cornerRadius = CornerRadius(r, r))
            if (thumb != null) {
                val tr = thumbSize.toPx() / 2f
                val cx = (w * shown).coerceIn(tr, w - tr)
                drawCircle(thumb, tr, Offset(cx, cy))
            }
        }
    }
}

/**
 * 设置用滑块：与播放进度条同一视觉语言（4dp 圆头轨道 + 14dp 圆拇指，不画刻度与端点噪点），
 * 触控高 48dp；语义里提供 ProgressBarRangeInfo / SetProgress / 百分比状态，并支持方向键按步长调整。
 */
@Composable
fun ExSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    stateDescription: String? = null,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val p = exPalette()
    var widthPx by remember { mutableIntStateOf(0) }
    val onChange by rememberUpdatedState(onValueChange)
    val onFinish by rememberUpdatedState(onValueChangeFinished)
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val shownFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = if (exMicroMotionOn()) tween(Motion.FAST, easing = Motion.Linear) else snap(),
        label = "exSliderFraction",
    )
    val stepSize = span / (steps + 1).coerceAtLeast(1)
    val trackColor = p.secondaryContainer
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .onSizeChanged { widthPx = it.width }
            .focusable(enabled = enabled)
            .onKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val delta = when (event.key) {
                    Key.DirectionLeft, Key.DirectionDown -> -stepSize
                    Key.DirectionRight, Key.DirectionUp -> stepSize
                    else -> return@onKeyEvent false
                }
                onChange((value + delta).coerceIn(valueRange.start, valueRange.endInclusive))
                onFinish?.invoke()
                true
            }
            .semantics {
                this.contentDescription = contentDescription
                if (stateDescription != null) this.stateDescription = stateDescription
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange, steps)
                if (enabled) {
                    setProgress { target ->
                        onChange(target.coerceIn(valueRange.start, valueRange.endInclusive))
                        // 读屏直接改进度没有「松手」事件，立即提交一次落盘。
                        onFinish?.invoke()
                        true
                    }
                }
            }
            .then(
                if (enabled && widthPx > 0) {
                    Modifier.pointerInput(widthPx, valueRange, steps) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            fun emit(x: Float) {
                                val pad = 7.dp.toPx()
                                val usable = (widthPx - pad * 2f).coerceAtLeast(1f)
                                val frac = ((x - pad) / usable).coerceIn(0f, 1f)
                                onChange(valueRange.start + span * frac)
                            }
                            emit(down.position.x)
                            try {
                                drag(down.id) { change ->
                                    emit(change.position.x)
                                    change.consume()
                                }
                            } finally {
                                // 跟手拖动期间只走 onValueChange 做实时预览，抬手（或取消）时统一提交。
                                onFinish?.invoke()
                            }
                        }
                    }
                } else Modifier
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val cy = size.height / 2f
            val th = 4.dp.toPx()
            val pad = 7.dp.toPx()
            val usable = (w - pad * 2f).coerceAtLeast(1f)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(pad, cy - th / 2f),
                size = Size(usable, th),
                cornerRadius = CornerRadius(th / 2f, th / 2f),
            )
            val fillW = usable * shownFraction
            if (fillW > 0.5f) {
                drawRoundRect(
                    color = p.primary,
                    topLeft = Offset(pad, cy - th / 2f),
                    size = Size(max(th, fillW), th),
                    cornerRadius = CornerRadius(th / 2f, th / 2f),
                )
            }
            drawCircle(
                color = if (enabled) p.primary else p.onSurfaceFaint,
                radius = 7.dp.toPx(),
                center = Offset(pad + fillW, cy),
            )
        }
    }
}

/**
 * 波浪进度条（对齐 SimpMusic M3 Expressive 的 WavySeekBar 行为，自行实现绘制）：
 * 播放中进度线呈极缓的呼吸波（振幅 1.4dp、波长 22dp、2.4s 一个周期，接近一条会呼吸的直线），暂停时拉平；
 * 拖动时滑块从 Ø14dp 圆点拉长为 6×22dp 圆角柱。
 * 触控区高 40dp，进度语义与 [ExSeekBar] 一致（contentDescription「播放进度」）。
 */
@Composable
fun ExWavySeekBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    playing: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = exPalette().primary,
    trackColor: Color = exPalette().secondaryContainer,
    thumbColor: Color = exPalette().primary,
    enabled: Boolean = true,
    contentDescription: String = "播放进度",
) {
    val matterOn = LocalExpressiveMatter.current
    var widthPx by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    val seek by rememberUpdatedState(onSeek)
    val clamped = progress.coerceIn(0f, 1f)
    // 相位只在「拟物动效开 + 正在播放」时运行；静止/关闭动效时不保留常驻无限动画。
    val phase = remember { Animatable(0f) }
    LaunchedEffect(playing, matterOn) {
        if (playing && matterOn) {
            phase.snapTo(0f)
            phase.animateTo(
                targetValue = (2f * PI).toFloat(),
                animationSpec = infiniteRepeatable(tween(Motion.WAVE_LOOP, easing = Motion.Linear)),
            )
        } else {
            phase.snapTo(0f)
        }
    }
    val waveAmp by animateFloatAsState(
        targetValue = if (playing && matterOn) 1f else 0f,
        animationSpec = if (matterOn) tween(Motion.BASE, easing = Motion.Std) else snap(),
        label = "exWavyAmp",
    )
    val thumbMorph by animateFloatAsState(
        targetValue = if (dragging && matterOn) 1f else 0f,
        animationSpec = if (matterOn) tween(Motion.FAST, easing = Motion.Std) else snap(),
        label = "exWavyThumb",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .onSizeChanged { widthPx = it.width }
            .semantics { this.contentDescription = contentDescription }
            .then(
                if (enabled && widthPx > 0) {
                    Modifier.pointerInput(widthPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            dragging = true
                            seek((down.position.x / widthPx).coerceIn(0f, 1f))
                            drag(down.id) { change ->
                                seek((change.position.x / widthPx).coerceIn(0f, 1f))
                                change.consume()
                            }
                            dragging = false
                        }
                    }
                } else Modifier
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cy = h / 2f
            val th = 4.dp.toPx()
            val pad = 7.dp.toPx()
            val end = (w - pad).coerceAtLeast(pad)
            val lineEnd = (pad + (end - pad) * clamped).coerceIn(pad, end)
            val waveLen = 22.dp.toPx()
            val ampPx = 1.4.dp.toPx() * waveAmp
            // 轨道：次级容器色（非透明中性灰），静息线而非装饰描边。
            drawLine(trackColor, Offset(pad, cy), Offset(end, cy), strokeWidth = th, cap = StrokeCap.Round)
            // 已播段：正弦波随相位向左流动，暂停时振幅归零拉平成直线。
            if (lineEnd > pad + 0.5f) {
                val ph = phase.value
                val path = Path()
                var x = pad
                var first = true
                while (x <= lineEnd) {
                    val y = cy + sin((x / waveLen) * 2f * PI.toFloat() + ph) * ampPx
                    if (first) {
                        path.moveTo(x, y)
                        first = false
                    } else {
                        path.lineTo(x, y)
                    }
                    x += 2f
                }
                val yEnd = cy + sin((lineEnd / waveLen) * 2f * PI.toFloat() + ph) * ampPx
                path.lineTo(lineEnd, yEnd)
                drawPath(path, activeColor, style = Stroke(width = th, cap = StrokeCap.Round))
            }
            // 滑块：圆点 ↔ 拖拽圆角柱。
            val tw = (14f + (6f - 14f) * thumbMorph).dp.toPx()
            val thh = (14f + (22f - 14f) * thumbMorph).dp.toPx()
            drawRoundRect(
                color = thumbColor,
                topLeft = Offset(lineEnd - tw / 2f, cy - thh / 2f),
                size = Size(tw, thh),
                cornerRadius = CornerRadius(minOf(tw, thh) / 2f, minOf(tw, thh) / 2f),
            )
        }
    }
}

/** 封面（复用既有 CoverImage / CoverLoader 链路）；默认 4dp 圆角（SimpMusic ArtworkShape），圆封面传 CircleShape。 */
@Composable
fun ExCover(
    show: Show,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(4.dp),
    monoSize: TextUnit = 22.sp,
) {
    CoverImage(show = show, modifier = modifier, shape = shape, monoSize = monoSize)
}

/** 「正在播放」跳动条：3 根小竖条，播放中以 [Motion.AMBIENT_LOOP] 周期缓慢起伏（0.62–1.0 高度，不跳动）；关闭动效时静止。相位只在绘制期读取。 */
@Composable
fun ExEqBars(
    playing: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = exPalette().primary,
    height: Dp = 14.dp,
) {
    val motion = LocalExpressiveMatter.current
    val phase = remember { Animatable(0f) }
    LaunchedEffect(playing, motion) {
        if (playing && motion) {
            phase.snapTo(0f)
            phase.animateTo(1f, infiniteRepeatable(tween(Motion.AMBIENT_LOOP, easing = Motion.Linear)))
        } else {
            phase.snapTo(0f)
        }
    }
    val active = playing && motion
    Canvas(modifier.width(14.dp).height(height)) {
        val bw = 3.dp.toPx()
        val gap = 2.5.dp.toPx()
        val h = size.height
        val ph = phase.value
        for (i in 0 until 3) {
            val f = if (active) {
                0.62f + 0.38f * (0.5f + 0.5f * sin((ph + i * 0.33f) * 2f * PI.toFloat()))
            } else 0.62f
            val bh = h * f
            drawRoundRect(
                color = tint,
                topLeft = Offset(i * (bw + gap), h - bh),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(bw / 2f, bw / 2f),
            )
        }
    }
}

/**
 * 横向滚动行统一边缘渐隐：滑到左右两端时对应一侧不做渐隐，还有隐藏内容时
 * 用 22dp 透明蚀刻提示「还能滑」，避免筛选芯片 / 倍速档位在屏幕边缘被硬生生切半。
 *
 * 图层与渐隐必须挂在滚动节点之外（先建层再滚动），尺寸才是视口宽度；旧顺序下绘制节点
 * 拿到的是整条内容的宽度，右侧渐隐被画在屏幕外的内容末尾，看上去就是硬切。
 * [trailing] 追加在滚动内容末尾，滑到底时最后一项与屏幕边之间留出一段呼吸空间。
 */
@Composable
fun Modifier.exHScrollFade(fade: Dp = 22.dp, trailing: Dp = 14.dp): Modifier {
    val state = rememberScrollState()
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val f = fade.toPx().coerceAtMost(size.width / 2f)
            if (f <= 0f) return@drawWithContent
            if (state.canScrollBackward) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Black, Color.Transparent),
                        startX = 0f,
                        endX = f,
                    ),
                    blendMode = BlendMode.DstOut,
                )
            }
            if (state.canScrollForward) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, Color.Black),
                        startX = size.width - f,
                        endX = size.width,
                    ),
                    blendMode = BlendMode.DstOut,
                )
            }
        }
        .horizontalScroll(state)
        .padding(end = trailing)
}

/** 背景氛围：跟随封面主色 + （文字稿）随低音包络呼吸；bass 只在绘制期读取。 */
enum class ExAmbientMode { Page, Transcript, TranscriptFocus }

@Composable
fun ExAmbient(
    mode: ExAmbientMode,
    modifier: Modifier = Modifier,
    bass: State<Float>? = null,
    strength: Float = 1f,
) {
    val p = exPalette()
    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        when (mode) {
            ExAmbientMode.Page -> {
                // 顶部环境染色再压低一档：SimpMusic 是近乎纯平的近黑底，只留极弱色相记忆。
                drawRect(
                    Brush.verticalGradient(
                        0f to p.glowA.copy(alpha = 0.10f * strength),
                        0.24f to p.glowB.copy(alpha = 0.045f * strength),
                        0.42f to Color.Transparent,
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(p.glowB.copy(alpha = 0.05f * strength), Color.Transparent),
                        center = Offset(w * 0.92f, h * 0.82f),
                        radius = w * 0.95f,
                    )
                )
            }
            ExAmbientMode.Transcript, ExAmbientMode.TranscriptFocus -> {
                val b = (bass?.value ?: ExpressiveBass.IDLE).coerceIn(0f, 1f)
                val focus = mode == ExAmbientMode.TranscriptFocus
                // 克制版呼吸：底色亮度只在 0.50–0.74 间轻移，光晕半径最多放大 7–8%，不跟着鼓点跳。
                // 动态取色来自封面时高彩度色相会把整块背景照成亮黄/亮粉，压在 0.30 以内并叠一层
                // surface 薄纱，给非当前句 / 译文 / 顶栏留足对比度，同时保留色相记忆。
                val base = (if (focus) 0.30f else 0.24f) + b * (if (focus) 0.13f else 0.12f)
                val alpha = base.coerceIn(0f, 1f) * strength
                val scale = 1f + b * 0.06f
                drawRect(p.surface)
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(p.glowA.copy(alpha = alpha * 0.86f), p.glowB.copy(alpha = alpha * 0.44f), Color.Transparent),
                        center = Offset(w * 0.44f, h * 0.38f),
                        radius = max(w, h) * 0.66f * scale,
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(p.glowB.copy(alpha = alpha * 0.58f), Color.Transparent),
                        center = Offset(w * 0.92f, h * 0.14f),
                        radius = w * 0.78f * (0.96f + b * 0.07f),
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(p.glowA.copy(alpha = alpha * 0.40f), Color.Transparent),
                        center = Offset(w * 0.10f, h * 0.92f),
                        radius = w * 0.85f * (0.95f + b * 0.08f),
                    )
                )
                drawRect(p.surface.copy(alpha = 0.30f))
            }
        }
    }
}

/** 省略号文本快捷封装：字号/字重/行高/对齐显式入参，屏内不散落 TextStyle。 */
@Composable
fun ExText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = exPalette().onSurface,
    size: TextUnit = 14.sp,
    weight: FontWeight = FontWeight.Normal,
    maxLines: Int = 1,
    lineHeight: TextUnit = TextUnit.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign = TextAlign.Start,
    tabularNums: Boolean = false,
) {
    // 字体特性走 LocalTextStyle，字号/行高继续用显式参数，避免 style 覆盖显式排版参数。
    val body: @Composable () -> Unit = {
        Text(
            text = text,
            modifier = modifier,
            color = color,
            fontSize = size,
            fontWeight = weight,
            fontFamily = ExFontFamily,
            maxLines = maxLines,
            lineHeight = lineHeight,
            letterSpacing = letterSpacing,
            textAlign = textAlign,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (tabularNums) {
        CompositionLocalProvider(
            LocalTextStyle provides LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
        ) { body() }
    } else {
        body()
    }
}

/**
 * 顶栏（对齐 SimpMusic TopAppBar）：透明底、56dp 高；返回键 44dp 热区（图标 19dp，无底），
 * 标题 titleMedium = 18sp SemiBold onBackground；右侧可挂 1–2 个 40dp 动作键。
 * 横向边距由宿主决定：列在已带 16dp contentPadding 的列表里传默认 [gutter] = 0；全出血页面传 [ExPageGutter]。
 * 返回键本身占 44dp 触控区，因此带返回时不再叠加整页 16dp（只留 4dp 光学补偿让返回图标落在 16dp 基准线上）。
 */
@Composable
fun ExTopBar(
    title: String,
    backContentDescription: String = "返回",
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    gutter: Dp = 0.dp,
    trailingShift: Dp = 0.dp,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(
                start = when {
                    onBack == null -> gutter
                    gutter > 0.dp -> 4.dp
                    else -> 0.dp
                },
                end = if (gutter > 0.dp) 6.dp else 0.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            ExIconButton(
                icon = MpIconKind.Back,
                contentDescription = backContentDescription,
                onClick = onBack,
                size = 44.dp,
                iconSize = 20.dp,
                glass = false,
                tint = p.onSurface,
            )
        }
        ExText(
            text = title,
            size = 26.sp,
            weight = FontWeight.ExtraBold,
            color = p.onSurface,
            letterSpacing = (-0.3).sp,
            maxLines = 1,
            modifier = Modifier.weight(1f).padding(start = if (onBack == null) 0.dp else 4.dp, end = 8.dp),
        )
        if (trailing != null) {
            // 多个动作键横向排开（曾用 Box 单包：多键会重叠，只有最后一键可点）。
            Box(Modifier.offset(x = trailingShift)) {
                Row(verticalAlignment = Alignment.CenterVertically) { trailing() }
            }
        }
    }
}

/** 分区标题（对齐 SimpMusic headlineMedium）：20sp Bold onSurface，容器 padding(top=15,start=10,end=10)，高 35dp。 */
@Composable
fun ExSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    color: Color = exPalette().onSurface,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 15.dp, start = 10.dp, end = 10.dp)
            .heightIn(min = 35.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = title,
            size = 20.sp,
            weight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) trailing()
    }
}

/** 分区标题右侧文字键（对齐 SimpMusic SectionHeaderButton）：bodySmall 11sp，padding horizontal 12 vertical 2。 */
@Composable
fun ExSectionAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .exClick(onClick = onClick, pressScale = 0.96f)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        ExText(text, size = 11.sp, weight = FontWeight.Normal, color = p.onSurface)
    }
}