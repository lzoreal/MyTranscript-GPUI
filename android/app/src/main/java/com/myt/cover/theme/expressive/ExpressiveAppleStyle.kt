package com.myt.cover.theme.expressive

import android.os.Build
import com.myt.cover.ui.Motion
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.model.Show

/**
 * Apple Podcasts 播放样式下的统一视觉层：
 * 播客播放页、电台播放页、字幕/文字稿/电台歌词共用同一套纯黑白灰配色与「模糊封面 + 黑色渐隐」背景，
 * 避免默认 Apple 样式只在播客播放页生效、电台与字幕仍是表现力彩色主题。
 */
internal val LocalExApplePodcastStyle = staticCompositionLocalOf { false }

private val ApplePodcastDarkPalette = ExpressivePalette(
    dark = true,
    hue = 0f,
    surface = Color(0xFF090A0C),
    surfaceLow = Color(0xFF121214),
    surfaceHigh = Color(0xFF1C1C1F),
    surfaceTop = Color(0xFF2C2C30),
    onSurface = Color(0xFFF5F5F7),
    onSurfaceVariant = Color(0xFFB8B8BE),
    onSurfaceFaint = Color(0xFF7C7C85),
    primary = Color.White,
    onPrimary = Color(0xFF111113),
    primaryContainer = Color(0xFF3A3A3D),
    onPrimaryContainer = Color.White,
    secondaryContainer = Color(0xFF2A2A2D),
    onSecondaryContainer = Color(0xFFF5F5F7),
    glowA = Color(0xFF3A3A40),
    glowB = Color(0xFF1B1B1E),
    glassFill = Color(0xFF1C1C1F).copy(alpha = 0.86f),
    glassEdge = Color.White.copy(alpha = 0.16f),
    cardFill = Color.White.copy(alpha = 0.07f),
    scrim = Color.Black.copy(alpha = 0.72f),
    sheet = Color(0xFF161618),
)

/** Apple 播放样式的亮色套：同样的纯黑白灰，只是底白字黑——亮色主题下播放 / 字幕 / 电台页不再被锁成深色。 */
private val ApplePodcastLightPalette = ExpressivePalette(
    dark = false,
    hue = 0f,
    surface = Color(0xFFFFFFFF),
    surfaceLow = Color(0xFFF4F4F7),
    surfaceHigh = Color(0xFFEAEAEF),
    surfaceTop = Color(0xFFDEDEE6),
    onSurface = Color(0xFF111113),
    onSurfaceVariant = Color(0xFF55555C),
    onSurfaceFaint = Color(0xFF8E8E96),
    primary = Color(0xFF111113),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2E2E8),
    onPrimaryContainer = Color(0xFF111113),
    secondaryContainer = Color(0xFFE9E9EF),
    onSecondaryContainer = Color(0xFF111113),
    glowA = Color(0xFFE2E2EA),
    glowB = Color(0xFFF0F0F5),
    glassFill = Color(0xFFFFFFFF).copy(alpha = 0.86f),
    glassEdge = Color.Black.copy(alpha = 0.12f),
    cardFill = Color.Black.copy(alpha = 0.05f),
    scrim = Color.White.copy(alpha = 0.72f),
    sheet = Color(0xFFFFFFFF),
)

/** 把当前主题 chrome 切到 Apple Podcasts 黑白套（随主题亮/暗取对应色板，无液态玻璃，播放页使用模糊封面底）。 */
internal fun applePodcastChrome(chrome: ExpressiveChrome): ExpressiveChrome =
    chrome.copy(
        palette = if (chrome.palette.dark) ApplePodcastDarkPalette else ApplePodcastLightPalette,
        glass = false,
    )

/** 当前播放样式是否为 Apple Podcasts 黑白样式（播客播放页 / 电台播放页 / 字幕文字稿三处同步）。 */
internal fun isApplePodcastStyle(style: ExPlayerStyle): Boolean = style == ExPlayerStyle.AppleMusic

/** 系统栏图标是否用浅色（白图标）：只跟最终色板明暗走，Apple 亮色播放 / 字幕页用深色图标。 */
internal fun exUseLightSystemBarIcons(dark: Boolean, style: ExPlayerStyle, view: ExView): Boolean = dark

/** 把当前主题 chrome 切到 Apple Podcasts 黑白暗色套，保留玻璃开关与强度设置。 */
@Composable
internal fun ExApplePodcastTheme(content: @Composable () -> Unit) {
    val chrome = LocalExpressiveChrome.current
    val appleChrome = androidx.compose.runtime.remember(chrome) { applePodcastChrome(chrome) }
    CompositionLocalProvider(
        LocalExpressiveChrome provides appleChrome,
        LocalExApplePodcastStyle provides true,
        content = content,
    )
}

/** Apple 播放样式下自定义歌词样式用的表达力色板：保住同一明暗取向，同时保留预览里的主色/渐变而不是全灰。 */
@Composable
internal fun ExLyricAccentDarkTheme(content: @Composable () -> Unit) {
    val chrome = LocalExpressiveChrome.current
    val accentChrome = androidx.compose.runtime.remember(chrome) {
        val dark = chrome.palette.dark
        chrome.copy(
            palette = ExpressivePalettes.from(0xFF1E3E59, 0xFF0B1F2E, dark = dark, dynamic = false),
            glass = false,
        )
    }
    CompositionLocalProvider(
        LocalExpressiveChrome provides accentChrome,
        LocalExApplePodcastStyle provides true,
        content = content,
    )
}

/**
 * Apple 播放样式整屏背景：放大同款封面高斯模糊（Android 12+），再压与 [ExPlayerAppleMusic] 相同的
 * 垂直黑色渐隐，保证前景文字可读。传入封面位图（电台在播封面）或节目 Show 二选一。
 */
@Composable
internal fun ExApplePodcastBackdrop(
    modifier: Modifier = Modifier,
    show: Show? = null,
    artwork: ImageBitmap? = null,
    blurDp: Dp = 74.dp,
    /** 播放页模式：顶部不预先压暗，由与封面顶部亮度联动的 [ExAppleTopWash] 接管，贴近 SimpMusic 的沉浸状态栏。 */
    immersiveTop: Boolean = false,
) {
    val blurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val p = exPalette()
    val surface = p.surface
    Box(modifier.background(surface)) {
        when {
            artwork != null -> Image(
                bitmap = artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = 1.32f
                        scaleY = 1.32f
                        alpha = if (blurSupported) 0.86f else 0.34f
                    }
                    .then(if (blurSupported) Modifier.blur(blurDp, BlurredEdgeTreatment.Unbounded) else Modifier),
            )
            show != null -> ExCover(
                show = show,
                shape = RectangleShape,
                monoSize = 46.sp,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = 1.32f
                        scaleY = 1.32f
                        alpha = if (blurSupported) 0.86f else 0.34f
                    }
                    .then(if (blurSupported) Modifier.blur(blurDp, BlurredEdgeTreatment.Unbounded) else Modifier),
            )
        }
        // 明暗两套同一组 stops：暗色用黑压暗、亮色用 surface 提亮，保证前景文字对比不随封面色漂移。
        val veil = if (p.dark) Color.Black else surface
        Box(
            Modifier
                .matchParentSize()
                .background(
                    if (immersiveTop) {
                        // 与 SimpMusic 播放页一致：顶部保持封面模糊本色，仅在中下部渐变过渡到控件底色。
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.28f to veil.copy(alpha = 0.08f),
                            0.56f to veil.copy(alpha = 0.52f),
                            0.78f to veil.copy(alpha = 0.84f),
                            1f to veil.copy(alpha = 0.95f),
                        )
                    } else {
                        // 字幕/电台页没有整块不透明封面压底，顶栏与小字直接叠在模糊封面上；
                        // 比播客播放页更早过渡，保证亮封面上的标题与按钮仍有足够对比。
                        Brush.verticalGradient(
                            0f to veil.copy(alpha = 0.58f),
                            0.24f to veil.copy(alpha = 0.42f),
                            0.52f to veil.copy(alpha = 0.56f),
                            0.78f to veil.copy(alpha = 0.86f),
                            1f to veil.copy(alpha = 0.96f),
                        )
                    }
                )
        )
    }
}

/** 从封面上部采样平均亮度（0–1），给顶部暗洗强度做自适应；采样失败退回中性灰。 */
internal fun ImageBitmap.exTopLuminance(): Float = runCatching {
    val bitmap = asAndroidBitmap()
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return@runCatching 0.55f
    val ys = intArrayOf((h * 0.03f).toInt(), (h * 0.10f).toInt(), (h * 0.18f).toInt(), (h * 0.26f).toInt())
    val xs = floatArrayOf(0.12f, 0.32f, 0.5f, 0.68f, 0.88f)
    var sum = 0f
    var count = 0
    for (y in ys) {
        val yy = y.coerceIn(0, h - 1)
        for (fx in xs) {
            val xx = (w * fx).toInt().coerceIn(0, w - 1)
            val px = bitmap.getPixel(xx, yy)
            val r = ((px ushr 16) and 0xFF) / 255f
            val g = ((px ushr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            sum += 0.2126f * r + 0.7152f * g + 0.0722f * b
            count += 1
        }
    }
    if (count == 0) 0.55f else (sum / count).coerceIn(0f, 1f)
}.getOrDefault(0.55f)

/** SimpMusic 同款顶部暗洗：24 段渐变，状态栏处最实，32dp 拖尾平滑淡出；亮封面自动加深、暗封面几乎不动。 */
internal fun exAppleTopWashBrush(alpha: Float, light: Boolean = false): Brush {
    val steps = 24
    val color = if (light) Color.White else Color.Black
    val stops = Array(steps + 1) { i ->
        val p = i / steps.toFloat()
        p to color.copy(alpha = alpha * (1f - p).let { it * it * kotlin.math.sqrt(it) })
    }
    return Brush.verticalGradient(*stops)
}

@Composable
internal fun ExAppleTopWash(
    topInset: Dp,
    luminance: Float,
    modifier: Modifier = Modifier,
) {
    if (topInset <= 0.dp) return
    val light = !exPalette().dark
    val alpha by animateFloatAsState(
        targetValue = 0.16f + 0.49f * luminance.coerceIn(0f, 1f),
        animationSpec = tween(Motion.TINT, easing = Motion.Std),
        label = "exAppleTopWash",
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(topInset + 32.dp)
            .background(exAppleTopWashBrush(alpha, light = light)),
    )
}

/** 封面顶部 / 底部双向 DstIn 渐隐：上缘溶进状态栏后的模糊封面色，下缘溶进控件区。 */
internal fun Modifier.exAppleCoverMask(topFadeFraction: Float, bottomStart: Float = 0.46f): Modifier =
    this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val fade = topFadeFraction.coerceIn(0f, (bottomStart - 0.01f).coerceAtLeast(0f))
            val stops = if (fade > 0f) {
                arrayOf(
                    0f to Color.Transparent,
                    fade to Color.Black,
                    bottomStart to Color.Black,
                    1f to Color.Transparent,
                )
            } else {
                arrayOf(bottomStart to Color.Black, 1f to Color.Transparent)
            }
            drawRect(
                brush = Brush.verticalGradient(*stops),
                blendMode = BlendMode.DstIn,
            )
        }

/** 播放页顶部居中抓手（36×5，当前色 42%，64×28 点击区）；与 SimpMusic 的 Android ModalBottomSheet 抓手一致。点按收起，竖向拖动跟手下滑关闭。 */
@Composable
internal fun ExAppleGrabber(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val drag = LocalExPlayerSheetDrag.current
    val tint = exPalette().onSurface.copy(alpha = 0.42f)
    Box(
        modifier = modifier
            .size(width = 64.dp, height = 28.dp)
            .clip(RoundedCornerShape(50))
            .then(
                if (drag != null) {
                    Modifier.draggable(
                        state = rememberDraggableState { delta -> drag.dragBy(delta) },
                        orientation = Orientation.Vertical,
                        onDragStarted = { drag.beginDrag() },
                        onDragStopped = { velocity -> drag.endDrag(velocity) },
                    )
                } else {
                    Modifier
                }
            )
            .exClick(onClick = onClick, pressScale = 0.94f, highlight = 0.06f)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 36.dp, height = 5.dp)
                .clip(RoundedCornerShape(50))
                .background(tint)
        )
    }
}