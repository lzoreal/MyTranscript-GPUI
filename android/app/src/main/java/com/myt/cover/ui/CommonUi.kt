package com.myt.cover.ui

import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.ui.glassSheetBackdrop
import com.myt.cover.feature.ui.resolveGlassQuality
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.LocalGlassSheetHost
import com.myt.cover.ui.motion.LocalAmbientMotion
import com.myt.cover.ui.motion.rememberAmbientMotionUser
import com.myt.cover.ui.motion.predictiveDismiss

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect as AndroidRenderEffect
import android.os.Build
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 按压提亮（对齐原型 `.is-press { filter: brightness(1.14) }`，Android 12+ 走 RenderEffect 颜色矩阵）。 */
@Composable
private fun rememberPressBrightnessEffect(pressed: Boolean): ComposeRenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val brightness by animateFloatAsState(
        targetValue = if (pressed) 1.10f else 1f,
        animationSpec = tween(durationMillis = Motion.PRESS),
        label = "pressBrightness",
    )
    if (brightness <= 1.001f) return null
    return remember(brightness) {
        val matrix = ColorMatrix().apply { setScale(brightness, brightness, brightness, 1f) }
        AndroidRenderEffect
            .createColorFilterEffect(ColorMatrixColorFilter(matrix))
            .asComposeRenderEffect()
    }
}

/** 给仅图标按钮补读屏标签：Canvas 图标本身不会产生无障碍节点，标签必须挂在可点击容器上。 */
@Composable
fun Modifier.iconDescription(label: String): Modifier = semantics { contentDescription = label }

/** 无涟漪点击（玻璃界面上系统 ripple 会破坏质感，同时保留无障碍 role）。 */
@Composable
fun Modifier.cleanClick(
    enabled: Boolean = true,
    role: Role? = Role.Button,
    pressScale: Float = 0.98f,
    interactionSource: MutableInteractionSource? = null,
    onClick: () -> Unit,
): Modifier {
    val fallbackSource = remember { MutableInteractionSource() }
    val source = interactionSource ?: fallbackSource
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressScale else 1f,
        animationSpec = tween(durationMillis = Motion.PRESS, easing = Motion.Std),
        label = "pressScale",
    )
    val bright = rememberPressBrightnessEffect(pressed)
    // 未按下且缩放已回到 1 时不挂 graphicsLayer：封面墙一屏十几块瓦片，
    // 每块常驻一个 RenderNode 会明显拖慢平移绘制；按下瞬间再挂层，缩放/提亮照常生效。
    // 触摸目标兜底 48dp：视觉尺寸不变（内容居中），只扩大可点热区。
    val base = if (pressed || scale != 1f || bright != null) {
        this.minimumInteractiveComponentSize().graphicsLayer {
            scaleX = scale
            scaleY = scale
            renderEffect = bright
        }
    } else this.minimumInteractiveComponentSize()
    return base.clickable(
        interactionSource = source,
        indication = null,
        enabled = enabled,
        role = role,
        onClick = onClick,
    )
}

/** 同时支持点击与长按的无涟漪交互（底栏长按二级菜单）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.cleanCombinedClick(
    enabled: Boolean = true,
    role: Role? = Role.Button,
    pressScale: Float = 0.98f,
    interactionSource: MutableInteractionSource? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
): Modifier {
    val fallbackSource = remember { MutableInteractionSource() }
    val source = interactionSource ?: fallbackSource
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressScale else 1f,
        animationSpec = tween(durationMillis = Motion.PRESS, easing = Motion.Std),
        label = "pressScale",
    )
    val bright = rememberPressBrightnessEffect(pressed)
    val base = if (pressed || scale != 1f || bright != null) {
        this.minimumInteractiveComponentSize().graphicsLayer {
            scaleX = scale
            scaleY = scale
            renderEffect = bright
        }
    } else this.minimumInteractiveComponentSize()
    return base.combinedClickable(
        interactionSource = source,
        indication = null,
        enabled = enabled,
        role = role,
        onClick = onClick,
        onLongClick = onLongClick,
    )
}

/** 下载体积文案：MB 一位小数，达到 1 GB 显示两位小数。 */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
    } else {
        String.format(java.util.Locale.US, "%.1f MB", mb)
    }
}

@Composable
fun PrimaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: MpIconKind? = null,
    primary: Boolean = true,
    enabled: Boolean = true,
    height: Dp = 46.dp,
    fontSize: TextUnit = TypeScale.Body,
) {
    val shape = RoundedCornerShape(Radius.Pill)
    val bg by animateColorAsState(
        targetValue = when {
            !enabled -> Tokens.A10
            primary -> Tokens.T1
            else -> Tokens.A14
        },
        animationSpec = tween(durationMillis = Motion.FAST, easing = Motion.Std),
        label = "pillBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            !enabled -> Tokens.T3
            primary -> Tokens.Ink
            else -> Tokens.T1
        },
        animationSpec = tween(durationMillis = Motion.FAST, easing = Motion.Std),
        label = "pillFg",
    )
    Row(
        modifier = modifier
            .height(height)
            .cleanClick(enabled = enabled, onClick = onClick)
            .clip(shape)
            .background(bg)
            .then(
                if (!primary && enabled) {
                    Modifier.border(0.8.dp, Color.White.copy(alpha = 0.10f), shape)
                } else Modifier
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        if (icon != null) {
            MpIcon(icon, Modifier.size(if (height >= 44.dp) 18.dp else 15.dp), fg)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = fg,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun FilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 34.dp,
    compact: Boolean = false,
    icon: MpIconKind? = null,
    horizontalPadding: Dp? = null,
) {
    val shape = RoundedCornerShape(Radius.Pill)
    val fg by animateColorAsState(
        targetValue = if (selected) Tokens.Ink else Tokens.T2,
        animationSpec = tween(durationMillis = Motion.FAST, easing = Motion.Std),
        label = "chipFg",
    )
    val bg by animateColorAsState(
        targetValue = if (selected) Tokens.T1 else Tokens.A06,
        animationSpec = tween(durationMillis = Motion.FAST, easing = Motion.Std),
        label = "chipBg",
    )
    val stroke by animateColorAsState(
        targetValue = Color.Transparent,
        animationSpec = tween(durationMillis = Motion.FAST, easing = Motion.Std),
        label = "chipStroke",
    )
    val padH = horizontalPadding ?: if (compact) 11.dp else 14.dp
    // L1：显式 48dp 布局命中槽（水平滚动容器里 M3 minimumInteractiveComponentSize 会失效），
    // 视觉胶囊仍保持 34/36dp 高居中绘制；pop 动效放到内层，缩放不改变可点/读屏边界。
    Box(
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .cleanClick(onClick = onClick)
            .semantics {
                role = Role.Button
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .popWhenSelected(selected)
                .height(height)
                .clip(shape)
                .background(bg)
                .border(0.75.dp, stroke, shape)
                .padding(horizontal = padH),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                MpIcon(icon, Modifier.size(if (compact) 14.dp else 16.dp), fg)
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = text,
                color = fg,
                fontSize = if (compact) TypeScale.Meta else TypeScale.Caption,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/** 二级页统一顶栏：扁平返回圆钮 + 32sp 大标题 + 60dp 高，自带状态栏 inset。 */
@Composable
fun CrumbBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(60.dp)
            .padding(start = Space.M, end = Space.M, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleButton(
            icon = MpIconKind.Back,
            contentDescription = "返回",
            onClick = onBack,
            size = 36.dp,
            iconSize = 18.dp,
            glass = false,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            color = Tokens.T1,
            fontSize = TypeScale.PageTitleSize,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = TypeScale.PageTitleTracking,
            lineHeight = 36.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) trailing()
    }
}

/** 工具/库页中性墨色画布（对齐样张 07/08）：不再继承当前封面的高饱和染色，整页稳定、低干扰。 */
@Composable
fun InkCanvas(content: @Composable BoxScope.() -> Unit) {
    val ink = remember {
        Brush.verticalGradient(
            0f to Tokens.InkTop,
            0.5f to Tokens.InkMid,
            1f to Tokens.ScrimBackdrop,
        )
    }
    val glow = remember {
        Brush.verticalGradient(
            listOf(Tokens.InkGlow, Color.Transparent),
            startY = 0f,
            endY = 420f,
        )
    }
    Box(Modifier.fillMaxSize().background(ink)) {
        Box(Modifier.fillMaxWidth().height(420.dp).background(glow))
        content()
    }
}

/** 二级页分组卡（样张 07 口径）：组标题在卡外，14dp 圆角 + 0.75dp 细边。 */
@Composable
fun MpGroupCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.Control)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 16.dp),
    ) {
        Text(
            text = title,
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.3.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Tokens.Surface),
            content = content,
        )
    }
}

/** 分组卡内分割线：缩进 46dp（对齐行内 icon 列右侧），0.75dp 白 9%。 */
@Composable
fun MpGroupDivider(startIndent: Dp = 46.dp) {
    Box(
        Modifier
            .padding(start = startIndent)
            .fillMaxWidth()
            .height(0.75.dp)
            .background(Tokens.Hairline)
    )
}

/** GlassSheet 跟手拖拽关闭参数：进度 = dragY / (面板高 × 0.45)；超过 28% 或松手速度 >900dp/s 即关闭。 */
private const val DRAG_DISMISS_SPAN = 0.45f
private const val DRAG_MAX_FRACTION = 0.92f
private const val DISMISS_FRACTION = 0.28f
private const val DISMISS_VELOCITY_DP = 900f

/** 拖拽进度（0..1）：纯函数，便于单测与在绘制阶段读取。 */
internal fun sheetDragProgress(dragPx: Float, panelHeightPx: Float): Float =
    if (panelHeightPx <= 0f) 0f else (dragPx / (panelHeightPx * DRAG_DISMISS_SPAN)).coerceIn(0f, 1f)

/** 松手是否继续关闭：位移超过 28% 面板高对应的进度，或向下速度超过 900dp/s。 */
internal fun sheetDragShouldDismiss(
    dragPx: Float,
    panelHeightPx: Float,
    velocityY: Float,
    velocityThresholdPx: Float,
): Boolean = sheetDragProgress(dragPx, panelHeightPx) > DISMISS_FRACTION || velocityY > velocityThresholdPx

@Composable
fun GlassSheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val motionOn = Motion.enabled()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var closing by remember { mutableStateOf(false) }
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    // Motion 3.0 S5：单一 enter 进度（1=完全展开，0=完全收起）由进场动画 / 头部拖拽 / 预测性返回 / 点击关闭共享；
    // 面板只做位移动画（不再 alpha 淡出），scrim 由同一条进度驱动。
    val enter = remember { Animatable(if (motionOn) 0f else 1f) }
    val dragPx = remember { Animatable(0f) }
    var panelHeightPx by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        if (motionOn) enter.animateTo(1f, tween(Motion.BASE, easing = Motion.Decel)) else enter.snapTo(1f)
    }
    // 退出统一走同一条协程：动画结束即回调 onDismiss，不再按固定延迟猜测时长。
    val animateOut: () -> Unit = {
        closing = true
        if (motionOn) {
            scope.launch {
                enter.animateTo(0f, tween(Motion.EXIT, easing = Motion.Accel))
                currentOnDismiss()
            }
        } else {
            currentOnDismiss()
        }
    }
    val dismiss: () -> Unit = { if (!closing) animateOut() }
    val sheetHost = LocalGlassSheetHost.current
    // 打开期间通知根捕获层冻结上一帧页面，关闭（动画结束卸载）后恢复实时录制。
    // 在首次组合时同步 +1，确保当帧绘制前捕获层已停止录制，避免 Sheet 采样到包含自身的捕获层形成图元环。
    remember(sheetHost) {
        if (sheetHost != null) sheetHost.openSheetCount += 1
        true
    }
    DisposableEffect(sheetHost) {
        onDispose {
            if (sheetHost != null) sheetHost.openSheetCount = (sheetHost.openSheetCount - 1).coerceAtLeast(0)
        }
    }
    var sheetRootPos by remember { mutableStateOf(Offset.Zero) }
    val glassQuality = resolveGlassQuality(LocalGlassQuality.current)
    // 把主捕获层冻结的页面快照栅格化成位图，Sheet 只采样位图而不引用页面的 RenderNode，
    // 避免 Sheet 自身仍在同一绘制树中时形成 host.layer → 页面层 → Sheet → host.layer 的环。
    var sheetSnapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(sheetHost, glassQuality) {
        val layer = sheetHost?.layer
        if (glassQuality == GlassQuality.OFF || layer == null) {
            sheetSnapshot = null
            return@LaunchedEffect
        }
        var snap = if (sheetHost?.hasSnapshot == true) runCatching { layer.toImageBitmap() }.getOrNull() else null
        if (snap == null) {
            // 冷启首帧尚未录制时等下一帧重试一次，仍失败才退回实底。
            withFrameNanos { }
            if (sheetHost?.hasSnapshot == true) snap = runCatching { layer.toImageBitmap() }.getOrNull()
        }
        sheetSnapshot = snap
    }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .predictiveDismiss(
                enabled = !closing,
                onProgress = { p -> scope.launch { enter.snapTo((1f - p).coerceIn(0f, 1f)) } },
                onCancel = { scope.launch { enter.animateTo(1f, Motion.Spring.Settle) } },
                onCommit = { animateOut() },
            )
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    // 取「进场进度」与「拖拽进度」中更靠后的一个：任意路径开始收起，scrim 都同步淡出。
                    val p = maxOf(1f - enter.value, sheetDragProgress(dragPx.value, panelHeightPx))
                    alpha = 1f - p
                }
                .background(Color.Black.copy(alpha = 0.50f))
                // 遮罩只负责点外关闭：用 pointerInput 而不是 clickable，避免读屏/自动化多出一个无标签可点节点。
                .pointerInput(Unit) { detectTapGestures { dismiss() } }
        )
        val topShape = RoundedCornerShape(topStart = Radius.Sheet, topEnd = Radius.Sheet)
        // 对齐原型 .msheet-panel：blur(26px→13/9dp) saturate(180/140%) + 深纱
        // linear-gradient(180deg, rgba(4,8,12,.50) 0, rgba(4,8,12,.66) 100%) + 50% scrim。
        // 根捕获层在 Sheet 打开期间冻结上一帧页面，Sheet 采样该快照做真实模糊；
        // 无快照 / OFF / API<31 时由 glassSheetBackdrop 绘制不透明兜底，文字不会穿透。
        val sheetOff = glassQuality == GlassQuality.OFF
        val sheetFillBrush = remember {
            Brush.verticalGradient(listOf(Tokens.SheetScrimTop, Tokens.SheetScrimBottom))
        }
        val sheetBlurRadius = if (glassQuality == GlassQuality.HIGH) 13.dp else 9.dp
        val sheetSaturation = if (glassQuality == GlassQuality.HIGH) 1.8f else 1.4f
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = maxHeight * 0.86f)
                .onSizeChanged { panelHeightPx = it.height.toFloat() }
                .graphicsLayer {
                    val h = if (size.height > 0f) size.height else panelHeightPx
                    translationY = (1f - enter.value) * h + dragPx.value
                    val s = 0.985f + 0.015f * enter.value
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .onGloballyPositioned { sheetRootPos = it.positionInRoot() }
                .clip(topShape)
                .then(
                    Modifier.glassSheetBackdrop(
                        snapshot = sheetSnapshot,
                        positionInRoot = { sheetRootPos },
                        blurRadius = sheetBlurRadius,
                        saturation = sheetSaturation,
                        quality = glassQuality,
                        fallback = if (sheetOff) Tokens.SheetFallback else Tokens.SheetFallbackDim,
                    )
                )
                .background(sheetFillBrush)
                .mtGlassSurface(
                    quality = glassQuality,
                    cornerRadius = Radius.Sheet,
                    fill = Color.Transparent,
                    bevelAlpha = 0.22f,
                    fallback = Color.Transparent,
                )
                .then(
                    if (sheetOff) {
                        Modifier.border(0.75.dp, Color.White.copy(alpha = 0.10f), topShape)
                    } else {
                        Modifier
                    }
                )
                .cleanClick(role = null, pressScale = 1f, onClick = {})
                .navigationBarsPadding()
                .padding(top = 8.dp, bottom = Space.M),
        ) {
            // 把手条 + 标题区可垂直下拖关闭（跟手位移 + 速度判定；松手回位走临界阻尼弹簧）。
            Box(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (motionOn) {
                            Modifier.pointerInput(motionOn, closing) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val tracker = VelocityTracker()
                                    tracker.addPosition(down.uptimeMillis, down.position)
                                    var total = 0f
                                    var dragging = false
                                    var dragTarget = dragPx.value
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        val dy = change.positionChange().y
                                        total += dy
                                        tracker.addPosition(change.uptimeMillis, change.position)
                                        if (!dragging && kotlin.math.abs(total) > viewConfiguration.touchSlop) dragging = true
                                        if (dragging) {
                                            change.consume()
                                            val maxDrag = (panelHeightPx * DRAG_MAX_FRACTION).coerceAtLeast(0f)
                                            dragTarget = (dragTarget + dy).coerceIn(0f, maxDrag)
                                            val target = dragTarget
                                            scope.launch { dragPx.snapTo(target) }
                                        }
                                    }
                                    if (!dragging) return@awaitEachGesture
                                    val vy = tracker.calculateVelocity().y
                                    val vyThreshold = with(density) { DISMISS_VELOCITY_DP.dp.toPx() }
                                    if (sheetDragShouldDismiss(dragPx.value, panelHeightPx, vy, vyThreshold)) {
                                        // 拖拽越过阈值：继续按退场曲线滑出，动画完成再回调 onDismiss。
                                        if (!closing) {
                                            scope.launch {
                                                closing = true
                                                enter.animateTo(0f, tween(Motion.EXIT, easing = Motion.Accel))
                                                currentOnDismiss()
                                            }
                                        }
                                    } else {
                                        scope.launch {
                                            dragPx.animateTo(0f, Motion.Spring.Drag, initialVelocity = vy.coerceAtLeast(0f))
                                        }
                                    }
                                }
                            }
                        } else {
                            Modifier
                        }
                    )
            ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(width = 40.dp, height = 4.dp)
                        .clip(RoundedCornerShape(Radius.Pill))
                        .background(Tokens.A28)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Space.M, end = 8.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    color = Tokens.T1,
                    fontSize = TypeScale.Body,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                // 44dp 视觉圆钮 + ≥48dp 命中槽：独立 48dp 布局盒，避免被 sheet 顶边裁成 47dp。
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .iconDescription("关闭")
                        .cleanClick(onClick = dismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Tokens.A10)
                            .border(0.75.dp, Color.White.copy(alpha = 0.10f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(MpIconKind.Close, Modifier.size(16.dp), Tokens.T2)
                    }
                }
            }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                content = content,
            )
        }
    }
}

@Composable
fun SheetRow(
    label: String,
    selected: Boolean = false,
    value: String? = null,
    supporting: String? = null,
    leadingIcon: MpIconKind? = null,
    trailingChevron: Boolean = false,
    divider: Boolean = false,
    onClick: () -> Unit,
) {
    val labelColor by animateColorAsState(
        targetValue = if (selected) Tokens.Accent else Tokens.T1,
        animationSpec = tween(Motion.FAST, easing = Motion.Std),
        label = "sheetRowLabel",
    )
    val leadingColor by animateColorAsState(
        targetValue = if (selected) Tokens.Accent else Tokens.T2,
        animationSpec = tween(Motion.FAST, easing = Motion.Std),
        label = "sheetRowLeading",
    )
    val valueColor by animateColorAsState(
        targetValue = if (selected) Tokens.Accent else Tokens.T3,
        animationSpec = tween(Motion.FAST, easing = Motion.Std),
        label = "sheetRowValue",
    )
    val checkScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.45f,
        animationSpec = tween(Motion.BASE, easing = Motion.Pop),
        label = "sheetRowCheckScale",
    )
    val checkAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(Motion.FAST, easing = Motion.Std),
        label = "sheetRowCheckAlpha",
    )
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .cleanClick(onClick = onClick)
                .padding(horizontal = 8.dp)
                .clip(RoundedCornerShape(Radius.Control))
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                MpIcon(
                    leadingIcon,
                    Modifier.size(18.dp),
                    leadingColor,
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = label,
                    color = labelColor,
                    fontSize = TypeScale.Body,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!supporting.isNullOrBlank()) {
                    Text(
                        text = supporting,
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (value != null) {
                Text(
                    text = value,
                    color = valueColor,
                    fontSize = TypeScale.Meta,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            if (selected) {
                Spacer(Modifier.width(8.dp))
                MpIcon(
                    MpIconKind.Check,
                    Modifier
                        .size(18.dp)
                        .graphicsLayer {
                            scaleX = checkScale
                            scaleY = checkScale
                            alpha = checkAlpha
                        },
                    Tokens.Accent,
                )
            } else if (trailingChevron) {
                Spacer(Modifier.width(6.dp))
                MpIcon(MpIconKind.Back, Modifier.size(16.dp).rotate(180f), Tokens.T3)
            }
        }
        if (divider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp)
                    .height(0.75.dp)
                    .background(Color.White.copy(alpha = 0.07f))
            )
        }
    }
}

@Composable
fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    supporting: String? = null,
    outerPadding: Dp = 8.dp,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val rowScale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = tween(durationMillis = Motion.PRESS),
        label = "toggleRowScale",
    )
    val bright = rememberPressBrightnessEffect(pressed)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = outerPadding)
            .then(
                if (pressed || rowScale != 1f || bright != null) {
                    Modifier.graphicsLayer {
                        scaleX = rowScale
                        scaleY = rowScale
                        renderEffect = bright
                    }
                } else Modifier
            )
            .clip(RoundedCornerShape(Radius.Control))
            .toggleable(
                value = checked,
                interactionSource = source,
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                color = Tokens.T1,
                fontSize = TypeScale.Body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!supporting.isNullOrBlank()) {
                Text(
                    text = supporting,
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        val toggleEase = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
        val trackColor by animateColorAsState(
            targetValue = if (checked) Tokens.Accent else Tokens.A22,
            animationSpec = tween(durationMillis = Motion.CONTROL, easing = toggleEase),
            label = "toggleTrack",
        )
        val thumbColor by animateColorAsState(
            targetValue = if (checked) Tokens.Ink else Tokens.T2,
            animationSpec = tween(durationMillis = Motion.CONTROL, easing = toggleEase),
            label = "toggleThumb",
        )
        // 按住时滑块横向拉长（18→22dp），松手带回弹滑向新位置，给开关一个即时按压反馈。
        val thumbWidth by animateDpAsState(
            targetValue = if (pressed) 22.dp else 18.dp,
            animationSpec = spring(
                dampingRatio = 0.72f,
                stiffness = Spring.StiffnessMedium,
            ),
            label = "toggleThumbWidth",
        )
        val thumbX by animateDpAsState(
            targetValue = if (checked) 36.dp - thumbWidth else 0.dp,
            animationSpec = spring(
                dampingRatio = 0.68f,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "toggleThumbX",
        )
        Box(
            modifier = Modifier
                .size(width = 42.dp, height = 24.dp)
                .clip(RoundedCornerShape(Radius.Pill))
                .background(trackColor)
                .padding(3.dp),
        ) {
            Box(
                Modifier
                    .offset(x = thumbX)
                    .size(width = thumbWidth, height = 18.dp)
                    .clip(CircleShape)
                    .background(thumbColor)
            )
        }
    }
}

/**
 * 空态：一句说明 + 可选 48dp 图标（T3）+ 可选主按钮，给出下一步出路。
 * 三个新参数都可省略，旧调用保持原样（只有一行居中说明）。
 */
@Composable
fun EmptyHint(
    text: String,
    modifier: Modifier = Modifier,
    icon: MpIconKind? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Space.M, vertical = Space.L),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            MpIcon(icon, Modifier.size(48.dp), Tokens.T3)
            Spacer(Modifier.height(Space.S))
        }
        Text(
            text = text,
            color = Tokens.T3,
            fontSize = TypeScale.Label,
            lineHeight = 21.sp,
            textAlign = TextAlign.Center,
        )
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(14.dp))
            PrimaryPill(
                text = actionText,
                onClick = onAction,
                height = 40.dp,
                fontSize = TypeScale.Label,
            )
        }
    }
}

/**
 * 骨架块：白 6% 底 + 10dp 圆角，呼吸闪烁（alpha 0.4→0.8，周期走 Motion.BREATH）。
 * animated=false（静态页 / 系统关闭动画）时只画静态块，不与等化器动画叠加。
 */
@Composable
fun SkeletonBlock(modifier: Modifier = Modifier, animated: Boolean = true, radius: Dp = Radius.Chip) {
    val motion = LocalAmbientMotion.current
    val motionOn = animated && Motion.enabled()
    // 共享氛围时钟（P0-1）：全应用只有一组阻塞/等化器无限动画，无人使用时宿主自动停表。
    rememberAmbientMotionUser(motion, motionOn)
    val pulse = if (motionOn) motion?.skeleton else null
    Box(
        modifier
            .clip(RoundedCornerShape(radius))
            .background(Tokens.A06)
            .graphicsLayer { alpha = pulse?.value ?: 0.6f }
    )
}

@Composable
fun GlassNote(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Space.M)
            .clip(RoundedCornerShape(Radius.Tile))
            .background(Tokens.A06)
            .padding(horizontal = 14.dp, vertical = Space.S),
    ) {
        Text(
            text = text,
            color = Tokens.T2,
            fontSize = TypeScale.Caption,
            lineHeight = 20.sp,
        )
    }
}

private val EqualizerHeights = floatArrayOf(0.45f, 1f, 0.65f)

@Composable
fun EqualizerBars(modifier: Modifier = Modifier, tint: Color = Tokens.Accent, barHeight: Dp = 12.dp) {
    val motionOn = Motion.enabled()
    val motion = LocalAmbientMotion.current
    // 共享氛围时钟（P0-1）：所有等化器共用同一组 3 条动画；宿主未接入（预览/单测）时退回静态三段。
    rememberAmbientMotionUser(motion, motionOn)
    val pulses = if (motionOn) motion?.equalizer else null
    Row(
        modifier = modifier.height(barHeight),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp),
    ) {
        if (pulses == null) {
            EqualizerHeights.forEach { f ->
                Box(
                    Modifier
                        .width(2.5.dp)
                        .height(barHeight * f)
                        .clip(RoundedCornerShape(Radius.Pill))
                        .background(tint)
                )
            }
        } else {
            EqualizerHeights.indices.forEach { i ->
                val pulse = pulses[i]
                Box(
                    Modifier
                        .width(2.5.dp)
                        .height(barHeight)
                        .graphicsLayer {
                            scaleY = pulse.value
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        }
                        .clip(RoundedCornerShape(Radius.Pill))
                        .background(tint)
                )
            }
        }
    }
}

fun copyPlainText(context: Context, label: String, text: String): Boolean {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
    return runCatching {
        manager.setPrimaryClip(ClipData.newPlainText(label, text))
        true
    }.getOrDefault(false)
}

fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "分享")) }
}
