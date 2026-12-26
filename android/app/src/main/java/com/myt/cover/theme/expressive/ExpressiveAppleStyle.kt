package com.myt.cover.theme.expressive

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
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

/** 把当前主题 chrome 切到 Apple Podcasts 黑白暗色套（无液态玻璃，播放页使用模糊封面底）。 */
internal fun applePodcastChrome(chrome: ExpressiveChrome): ExpressiveChrome =
    chrome.copy(palette = ApplePodcastDarkPalette, glass = false)

/** 当前播放样式是否为 Apple Podcasts 黑白样式（播客播放页 / 电台播放页 / 字幕文字稿三处同步）。 */
internal fun isApplePodcastStyle(style: ExPlayerStyle): Boolean = style == ExPlayerStyle.AppleMusic

/** 系统栏图标是否用浅色（白图标）：暗色主题全局浅色；亮色主题只有 Apple 播放/字幕深底页例外。 */
internal fun exUseLightSystemBarIcons(dark: Boolean, style: ExPlayerStyle, view: ExView): Boolean =
    dark || (isApplePodcastStyle(style) && (view == ExView.Player || view == ExView.Transcript))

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
) {
    val blurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    Box(modifier.background(Color(0xFF090A0C))) {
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
        Box(
            Modifier
                .matchParentSize()
                .background(
                    // 字幕/电台页没有整块不透明封面压底，顶栏与小字直接叠在模糊封面上；
                    // 比播客播放页更早压暗顶部，保证亮封面上的白色标题与按钮仍有足够对比。
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.58f),
                        0.24f to Color.Black.copy(alpha = 0.42f),
                        0.52f to Color.Black.copy(alpha = 0.56f),
                        0.78f to Color.Black.copy(alpha = 0.86f),
                        1f to Color.Black.copy(alpha = 0.96f),
                    )
                )
        )
    }
}