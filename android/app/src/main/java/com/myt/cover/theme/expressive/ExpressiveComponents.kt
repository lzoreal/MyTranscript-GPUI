package com.myt.cover.theme.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.model.Show
import com.myt.cover.ui.CoverImage
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.motion.motionPress
import com.myt.cover.ui.motion.motionPressCombined
import com.myt.cover.ui.mtGlassSurface
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

@Composable
fun exPalette(): ExpressivePalette = LocalExpressiveChrome.current.palette

/** 主题「界面动效」开关（与液态玻璃同层，随主题下发）；关闭后旋转/呼吸/跳动条全部静止。 */
val LocalExpressiveMotion = staticCompositionLocalOf { true }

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
 * 表现力玻璃面：开启「液态玻璃」时走既有 [com.myt.cover.ui.mtGlassSurface]（Android 13+ 的 AGSL 高光玻璃）；
 * 关闭时落同色相实底 [ExpressivePalette.surfaceHigh]，不叠半透明卡。
 */
@Composable
fun Modifier.exGlass(
    shape: Shape,
    cornerRadius: Dp,
    circle: Boolean = false,
    fill: Color? = null,
): Modifier {
    val chrome = LocalExpressiveChrome.current
    val p = chrome.palette
    val clipped = this.clip(shape)
    return if (chrome.glass) {
        clipped.then(
            Modifier.mtGlassSurface(
                quality = LocalGlassQuality.current,
                cornerRadius = cornerRadius,
                circle = circle,
                fill = fill ?: p.glassFill,
                bevelAlpha = 0.24f,
                fallback = p.surfaceHigh,
            )
        )
    } else {
        clipped
            .background(fill?.let { opaqueOver(it, p.surfaceHigh) } ?: p.surfaceHigh)
            .border(0.75.dp, p.onSurface.copy(alpha = 0.07f), shape)
    }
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
) {
    ExIconButtonShell(contentDescription, onClick, modifier, size, glass, container, enabled) {
        MpIcon(icon, Modifier.size(iconSize), tint ?: exPalette().onSurface)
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
) {
    ExIconButtonShell(contentDescription, onClick, modifier, size, glass, container, enabled) {
        ExGlyph(glyph, Modifier, tint ?: exPalette().onSurface, iconSize)
    }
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
    content: @Composable () -> Unit,
) {
    val shape = CircleShape
    val bg = if (glass) {
        Modifier.exGlass(shape, size / 2, circle = true, fill = container)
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

/** 胶囊小键：筛选、快捷操作、页脚操作。选中态 = primaryContainer 实底。 */
@Composable
fun ExChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    height: Dp = 36.dp,
    horizontalPadding: Dp = 13.dp,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = exPalette()
    val shape = RoundedCornerShape(50)
    val bg = if (selected) {
        Modifier.clip(shape).background(p.primaryContainer)
    } else {
        Modifier.exGlass(shape, height / 2)
    }
    Row(
        modifier = modifier
            .height(height)
            .then(bg)
            .exClick(onClick = onClick, pressScale = 0.96f)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leading != null) leading()
        Text(
            text = text,
            color = if (selected) p.onPrimaryContainer else p.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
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
            val bgModifier = if (on) Modifier.clip(itemShape).background(p.primary) else Modifier.clip(itemShape)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(bgModifier)
                    .exClick(onClick = { onSelect(opt) }, role = Role.Tab, pressScale = 0.96f, highlight = 0.04f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label(opt),
                    color = if (on) p.onPrimary else p.onSurfaceVariant,
                    fontSize = 12.5.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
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
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, color = p.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onPrimary,
                checkedTrackColor = p.primary,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = p.onSurfaceVariant,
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
            val fw = max(th, w * clamped)
            drawRoundRect(color = fill, topLeft = Offset(0f, cy - r), size = Size(fw, th), cornerRadius = CornerRadius(r, r))
            if (thumb != null) {
                val tr = thumbSize.toPx() / 2f
                val cx = (w * clamped).coerceIn(tr, w - tr)
                drawCircle(thumb, tr, Offset(cx, cy))
            }
        }
    }
}

/** 封面（复用既有 CoverImage / CoverLoader 链路）；圆封面传 CircleShape。 */
@Composable
fun ExCover(
    show: Show,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    monoSize: TextUnit = 22.sp,
) {
    CoverImage(show = show, modifier = modifier, shape = shape, monoSize = monoSize)
}

/** 「正在播放」跳动条：3 根小竖条，播放中循环起伏；关闭动效时静止。相位只在绘制期读取。 */
@Composable
fun ExEqBars(
    playing: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = exPalette().primary,
    height: Dp = 14.dp,
) {
    val motion = LocalExpressiveMotion.current
    val phase = remember { Animatable(0f) }
    LaunchedEffect(playing, motion) {
        if (playing && motion) {
            phase.snapTo(0f)
            phase.animateTo(1f, infiniteRepeatable(tween(1100, easing = LinearEasing)))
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
                0.42f + 0.58f * (0.5f + 0.5f * sin((ph + i * 0.33f) * 2f * PI.toFloat()))
            } else 0.45f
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
                drawRect(
                    Brush.verticalGradient(
                        0f to p.glowA.copy(alpha = 0.46f * strength),
                        0.34f to p.glowB.copy(alpha = 0.28f * strength),
                        0.66f to Color.Transparent,
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(p.glowB.copy(alpha = 0.34f * strength), Color.Transparent),
                        center = Offset(w * 0.92f, h * 0.82f),
                        radius = w * 0.95f,
                    )
                )
            }
            ExAmbientMode.Transcript, ExAmbientMode.TranscriptFocus -> {
                val b = (bass?.value ?: ExpressiveBass.IDLE).coerceIn(0f, 1f)
                val focus = mode == ExAmbientMode.TranscriptFocus
                val alpha = ((if (focus) 0.64f else 0.56f) + b * (if (focus) 0.34f else 0.36f)).coerceIn(0f, 1f) * strength
                val scale = 1f + b * 0.10f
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
                        radius = w * 0.78f * (0.94f + b * 0.12f),
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(p.glowA.copy(alpha = alpha * 0.40f), Color.Transparent),
                        center = Offset(w * 0.10f, h * 0.92f),
                        radius = w * 0.85f * (0.92f + b * 0.14f),
                    )
                )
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
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size,
        fontWeight = weight,
        maxLines = maxLines,
        lineHeight = lineHeight,
        letterSpacing = letterSpacing,
        textAlign = textAlign,
        overflow = TextOverflow.Ellipsis,
    )
}