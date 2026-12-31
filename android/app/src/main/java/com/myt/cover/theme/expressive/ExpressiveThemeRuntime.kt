package com.myt.cover.theme.expressive

import android.graphics.BitmapFactory
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myt.cover.data.HomeLayoutRules
import com.myt.cover.data.HomeModule
import com.myt.cover.ui.Motion
import com.myt.cover.theme.schema.AssetKind
import com.myt.cover.theme.schema.BackgroundFit
import com.myt.cover.theme.schema.EffectKind
import com.myt.cover.theme.schema.FontRole
import com.myt.cover.theme.schema.Recipe
import com.myt.cover.theme.schema.ResolvedStyle
import com.myt.cover.theme.schema.ResolvedTheme
import com.myt.cover.theme.schema.SurfaceRole
import com.myt.cover.theme.schema.ThemeLayout
import java.io.File
import kotlin.math.min

// 主题令牌与资源目录必须用动态 CompositionLocal：切换外观（亮/暗）或主题时这些值会变，
// 但调用方参数不变；用 staticCompositionLocalOf 会让已跳过的子树继续用旧主题色/旧背景/旧字体。
/** 当前激活的自定义主题解析结果（null = 内置表现力配色）。 */
val LocalExTheme = compositionLocalOf<ResolvedTheme?> { null }

/** 当前激活主题的 `assets/` 目录（背景图 / 字体 / 卡片材质从这里读取）。 */
val LocalExThemeAssetsDir = compositionLocalOf<String?> { null }

/** 播放器局部样式解析源：基础主题叠加独立播放器样式槽位（未选槽位时等同 [LocalExTheme]）。 */
val LocalExPlayerTheme = compositionLocalOf<ResolvedTheme?> { null }

/** 歌词局部样式解析源：基础主题叠加独立歌词样式槽位（未选槽位时等同 [LocalExTheme]）。 */
val LocalExLyricTheme = compositionLocalOf<ResolvedTheme?> { null }

/** 联网下载到本地并选中的播放页样式包（null 表示沿用内置样式偏好）。 */
val LocalExRemotePlayerStyle = staticCompositionLocalOf<RemotePlayerStyle?> { null }

/** 联网下载到本地并选中的歌词样式包（null 表示沿用内置歌词样式偏好）。 */
val LocalExRemoteLyricStyle = staticCompositionLocalOf<RemoteLyricStyle?> { null }

/** 播放器样式来源主题的 `assets/` 目录（跨主题选样式时指向来源主题自己的资源目录）。 */
val LocalExPlayerAssetsDir = compositionLocalOf<String?> { null }

/** 当前生效的声明式播放器皮肤（内置场景或主题包 `assets/skin/scene.json`）；null 时走原五套播放器样式。 */
val LocalExPlayerSkin = compositionLocalOf<PlayerSkinSource?> { null }

/** 歌词样式来源主题的 `assets/` 目录（跨主题选样式时指向来源主题自己的资源目录）。 */
val LocalExLyricAssetsDir = compositionLocalOf<String?> { null }

/** 当前生效的界面字体族：默认 Poppins，自定义主题注入字体资源或系统族。 */
val LocalExFontFamily = compositionLocalOf { ExDefaultFontFamily }

/** 主题是否声明了需要显示在页面内容之下的背景/特效层。 */
fun ResolvedTheme.hasSurfaceDecoration(): Boolean {
    val layer = background.forMode(dark)
    if (layer != null && layer.opacity > 0f) return true
    val fx = effects
    return (fx.background != EffectKind.None || fx.coverGlow) && fx.intensity > 0f
}

/** 语义角色 → 实际颜色（与 Rust `Palette::role_color` 同口径）。 */
fun themeRoleColor(theme: ResolvedTheme, role: SurfaceRole): Color = when (role) {
    SurfaceRole.Bg -> Color(theme.tokens.color("bg"))
    SurfaceRole.Panel -> Color(theme.tokens.color("panel"))
    SurfaceRole.Panel2 -> Color(theme.tokens.color("panel2"))
    SurfaceRole.Accent -> Color(theme.tokens.color("accent"))
    SurfaceRole.Accent2 -> Color(theme.tokens.color("accent2"))
    SurfaceRole.Nav -> Color(theme.tokens.color("nav"))
    SurfaceRole.Track -> Color(theme.tokens.color("track"))
    SurfaceRole.Transparent -> Color.Transparent
}

fun themeRecipeColor(
    theme: ResolvedTheme?,
    slot: String,
    pick: (Recipe) -> SurfaceRole?,
): Color? {
    val recipe = theme?.recipes?.get(slot) ?: return null
    val role = pick(recipe) ?: return null
    return themeRoleColor(theme, role)
}

fun themeRecipeSurface(theme: ResolvedTheme?, slot: String): Color? =
    themeRecipeColor(theme, slot) { it.surface }

fun themeRecipeBorder(theme: ResolvedTheme?, slot: String): Color? =
    themeRecipeColor(theme, slot) { it.border }

fun themeRecipeText(theme: ResolvedTheme?, slot: String): Color? =
    themeRecipeColor(theme, slot) { it.text }

/** 组件圆角：Recipe 指定优先，否则回落调用方缺省；直角主题统一归零。 */
fun themeRecipeRadius(theme: ResolvedTheme?, slot: String, default: Float): Float {
    val theme = theme ?: return default
    val value = theme.recipes[slot]?.radius ?: default
    return if (theme.style.sharp) 0f else value.coerceAtLeast(0f)
}

fun themeRecipeBorderWidth(theme: ResolvedTheme?, slot: String, default: Float): Float {
    val theme = theme ?: return default
    val value = theme.recipes[slot]?.borderWidth ?: default
    return value.coerceAtLeast(0f)
}

fun themeRecipePadding(theme: ResolvedTheme?, slot: String, default: Float): Float =
    theme?.recipes?.get(slot)?.padding ?: default

/** 全局样式圆角：`sharp` 归零；显式 `radius` / `card_radius` 覆盖调用方缺省。 */
fun themeStyleRadius(theme: ResolvedTheme?, default: Float, card: Boolean = false): Float {
    val theme = theme ?: return default
    if (theme.style.sharp) return 0f
    val value = if (card) theme.style.cardRadius ?: theme.style.radius else theme.style.radius
    return (value ?: default).coerceAtLeast(0f)
}

fun themeStyleBorderWidth(theme: ResolvedTheme?, default: Float): Float {
    val theme = theme ?: return default
    return theme.style.borderWidth.coerceAtLeast(0f)
}

/** Recipe 指定的字体角色名，未指定返回 null。 */
fun themeRecipeFontRole(theme: ResolvedTheme?, slot: String): FontRole? =
    theme?.recipes?.get(slot)?.font

/** 解析主题资源文件，拒绝越出资源目录的相对路径。 */
fun safeThemeAssetFile(assetsDir: String, relPath: String): File? {
    if (relPath.isEmpty() || relPath.startsWith("/") || relPath.contains('\\') || relPath.contains(':')) return null
    val base = runCatching { File(assetsDir).canonicalFile }.getOrNull() ?: return null
    val file = runCatching { File(base, relPath).canonicalFile }.getOrNull() ?: return null
    val prefix = base.path + File.separator
    if (file.path != base.path && !file.path.startsWith(prefix)) return null
    return file
}

private fun looksLikeFont(file: File): Boolean {
    if (!file.isFile || file.length() < 12) return false
    val head = runCatching {
        file.inputStream().use { input ->
            val buf = ByteArray(4)
            if (input.read(buf) != 4) return@use null
            buf
        }
    }.getOrNull() ?: return false
    val tag = String(head, Charsets.ISO_8859_1)
    if (tag == "OTTO" || tag == "ttcf" || tag == "true" || tag == "typ1") return true
    return head[0].toInt() == 0 && head[1].toInt() == 1 && head[2].toInt() == 0 && head[3].toInt() == 0
}

private fun fallbackFontFamily(style: ResolvedStyle?): FontFamily {
    if (style == null) return ExDefaultFontFamily
    if (style.serif) return FontFamily.Serif
    val ui = style.fontUi.lowercase()
    return when {
        "mono" in ui || "consol" in ui || "code" in ui -> FontFamily.Monospace
        "serif" in ui || "georgia" in ui || "times" in ui -> FontFamily.Serif
        else -> ExDefaultFontFamily
    }
}

/** 按当前主题加载字体资源（TTF/OTF）；无有效字体时按 `serif` / `font_ui` 回落到系统族或默认 Poppins。 */
@Composable
fun rememberExFontFamily(theme: ResolvedTheme?, assetsDir: String?): FontFamily {
    val fontFiles = remember(theme?.id, theme?.assets, assetsDir) {
        if (theme == null || assetsDir == null) {
            emptyList()
        } else {
            theme.assets
                .filter { it.kind == AssetKind.Font }
                .mapNotNull { safeThemeAssetFile(assetsDir, it.path) }
                .filter(::looksLikeFont)
        }
    }
    val signature = remember(fontFiles) {
        fontFiles.joinToString("|") { "${it.path}:${it.lastModified()}:${it.length()}" }
    }
    return remember(theme?.style?.serif, theme?.style?.fontUi, fontFiles, signature) {
        if (fontFiles.isEmpty()) {
            fallbackFontFamily(theme?.style)
        } else {
            val fonts = fontFiles.mapNotNull { file -> runCatching { Font(file) }.getOrNull() }
            if (fonts.isEmpty()) fallbackFontFamily(theme?.style) else FontFamily(*fonts.toTypedArray())
        }
    }
}

@Composable
private fun rememberThemeBitmap(file: File): ImageBitmap? {
    val key = remember(file.absolutePath, file.lastModified(), file.length()) { "${file.absolutePath}:${file.lastModified()}:${file.length()}" }
    return remember(key) {
        runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
    }
}

@Composable
private fun Modifier.themeBlur(blur: Float): Modifier =
    if (blur > 0.01f) blur(blur.dp) else this

/** 自定义主题背景图：铺在根内容之下，支持 cover/contain/stretch/tile、透明度、模糊与暗化。 */
@Composable
fun ExThemeBackdrop(modifier: Modifier = Modifier) {
    val theme = LocalExTheme.current ?: return
    val layer = theme.background.forMode(theme.dark) ?: return
    val assetsDir = LocalExThemeAssetsDir.current ?: return
    val asset = theme.asset(layer.asset) ?: return
    if (asset.kind != AssetKind.Image) return
    val file = safeThemeAssetFile(assetsDir, asset.path) ?: return
    val bitmap = rememberThemeBitmap(file) ?: return
    val alpha = layer.opacity.coerceIn(0f, 1f)
    if (alpha <= 0f) return
    val blurModifier = Modifier.themeBlur(layer.blur.coerceAtLeast(0f))
    Box(modifier.fillMaxSize().testTag("ex-theme-backdrop")) {
        if (layer.fit == BackgroundFit.Tile) {
            Canvas(Modifier.fillMaxSize().graphicsLayer(alpha = alpha).then(blurModifier)) {
                val shader = ImageShader(bitmap, TileMode.Repeated, TileMode.Repeated)
                drawRect(brush = ShaderBrush(shader))
            }
        } else {
            val scale = when (layer.fit) {
                BackgroundFit.Contain -> ContentScale.Fit
                BackgroundFit.Stretch -> ContentScale.FillBounds
                else -> ContentScale.Crop
            }
            Image(
                bitmap = bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().graphicsLayer(alpha = alpha).then(blurModifier),
                contentScale = scale,
            )
        }
        val dim = layer.dim.coerceIn(0f, 1f)
        if (dim > 0f) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = dim)))
        }
    }
}

/** 按主题资源 id 加载单个字体资源；缺失/无效回落到当前界面字体。 */
@Composable
fun rememberExFontForAsset(
    theme: ResolvedTheme?,
    assetsDir: String?,
    assetId: String?,
    fallback: FontFamily,
): FontFamily {
    if (theme == null || assetsDir == null || assetId.isNullOrBlank()) return fallback
    val file = remember(theme.id, theme.assets, assetsDir, assetId) {
        val asset = theme.asset(assetId) ?: return@remember null
        if (asset.kind != AssetKind.Font) return@remember null
        safeThemeAssetFile(assetsDir, asset.path)?.takeIf(::looksLikeFont)
    }
    val signature = remember(file) { file?.let { "${it.path}:${it.lastModified()}:${it.length()}" } }
    return remember(file, signature, fallback) {
        if (file == null) {
            fallback
        } else {
            val font = runCatching { Font(file) }.getOrNull()
            if (font == null) fallback else FontFamily(font)
        }
    }
}

/** 歌词局部特效层（glow / snow / sand / ripple / wave），强度 0 或关闭动效时降为静态/隐藏。 */
@Composable
fun ExLyricEffectLayer(
    effect: ExLyricEffect,
    intensity: Float,
    modifier: Modifier = Modifier,
) {
    if (effect == ExLyricEffect.None || intensity <= 0f) return
    val motionOn = LocalExpressiveMotion.current
    val p = exPalette()
    val k = intensity.coerceIn(0f, 1f)
    val phase = if (motionOn) {
        val motionPhase by rememberInfiniteTransition(label = "lyric-fx").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = Motion.AMBIENT_LOOP, easing = Motion.Linear),
                repeatMode = RepeatMode.Restart,
            ),
            label = "lyric-phase",
        )
        motionPhase
    } else {
        0.35f
    }
    Canvas(modifier.testTag("ex-lyric-effect")) {
        val w = size.width
        val h = size.height
        val tint = p.primary
        when (effect) {
            ExLyricEffect.None -> Unit
            ExLyricEffect.Glow -> {
                val breath = 0.7f + 0.3f * kotlin.math.sin(phase * 2f * Math.PI.toFloat())
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(tint.copy(alpha = 0.10f * k * breath), Color.Transparent, tint.copy(alpha = 0.08f * k * breath)),
                    ),
                )
            }
            ExLyricEffect.Snow -> {
                val count = (20 + 30 * k).toInt()
                var seed = 0x1234567
                fun next(): Float {
                    seed = seed * 1103515245 + 12345
                    return ((seed ushr 8) and 0xffff) / 65535f
                }
                repeat(count) {
                    val baseX = next() * w
                    val speed = 0.25f + next() * 0.5f
                    val y = ((next() + phase * speed) % 1f) * h
                    val r = (1.2f + next() * 2.2f).dp.toPx()
                    drawCircle(color = tint.copy(alpha = (0.25f + 0.45f * k) * (0.6f + next() * 0.4f)), radius = r, center = Offset(baseX, y))
                }
            }
            ExLyricEffect.Sand -> {
                val lines = (8 + 10 * k).toInt()
                for (i in 0 until lines) {
                    val y = h * (i + 0.5f) / lines
                    val offset = ((phase + i * 0.13f) % 1f) * w
                    drawLine(
                        color = tint.copy(alpha = 0.12f * k),
                        start = Offset(offset - w * 0.25f, y),
                        end = Offset(offset, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
            ExLyricEffect.Ripple -> {
                val center = Offset(w * 0.5f, h * 0.5f)
                val unit = min(w, h)
                for (i in 0..3) {
                    val t = ((phase + i / 4f) % 1f)
                    drawCircle(
                        color = tint.copy(alpha = (1f - t) * 0.18f * k),
                        radius = unit * (0.08f + 0.42f * t),
                        center = center,
                        style = Stroke(width = 1.2f.dp.toPx()),
                    )
                }
            }
            ExLyricEffect.Wave -> {
                val levels = 4
                for (j in 0 until levels) {
                    val baseY = h * (0.62f + j * 0.08f)
                    val path = androidx.compose.ui.graphics.Path()
                    val steps = 48
                    for (i in 0..steps) {
                        val x = w * i / steps
                        val amp = h * (0.012f + 0.01f * k)
                        val y = baseY + kotlin.math.sin((i / steps.toFloat() * 4f + j * 0.5f) * Math.PI.toFloat() + phase * 2f * Math.PI.toFloat()) * amp
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, tint.copy(alpha = 0.13f * k), style = Stroke(width = 1.1f.dp.toPx()))
                }
            }
        }
    }
}

/** 主题资源图片层：播放器背景等复用同一资源解析与安全路径校验。 */
@Composable
fun ExThemeImageLayer(
    assetId: String?,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    blur: Float = 0f,
    themeOverride: ResolvedTheme? = null,
    assetsDirOverride: String? = null,
) {
    if (assetId.isNullOrBlank()) return
    val theme = themeOverride ?: LocalExTheme.current ?: return
    val assetsDir = assetsDirOverride ?: LocalExThemeAssetsDir.current ?: return
    val asset = theme.asset(assetId) ?: return
    if (asset.kind != AssetKind.Image) return
    val file = safeThemeAssetFile(assetsDir, asset.path) ?: return
    val bitmap = rememberThemeBitmap(file) ?: return
    val a = alpha.coerceIn(0f, 1f)
    if (a <= 0f) return
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = modifier.graphicsLayer(alpha = a).then(Modifier.themeBlur(blur.coerceAtLeast(0f))),
        contentScale = ContentScale.Crop,
    )
}

/** 主题 `player_style.cover` 覆盖：未声明 v2 时保持各播放器原有形状；Hidden 返回 null。 */
internal fun exPlayerCoverShape(visual: ExPlayerVisual?, defaultShape: Shape): Shape? {
    if (visual == null || !visual.hasThemeStyle) return defaultShape
    return when (visual.cover) {
        ExCoverShape.Hidden -> null
        ExCoverShape.Square -> RoundedCornerShape(8.dp)
        ExCoverShape.Circle, ExCoverShape.Disc -> CircleShape
    }
}

/** 主题 `player_style.progress`：分段进度条（点按跳转）。 */
@Composable
private fun ExSegmentedProgressBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = exPalette().primary,
    trackColor: Color = exPalette().onSurface.copy(alpha = 0.14f),
) {
    val fraction = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
    val segments = 24
    Box(
        modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    if (size.width > 0) onSeek((pos.x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val gap = 4.dp.toPx()
            val barH = 4.dp.toPx()
            val segW = ((size.width - gap * (segments - 1)) / segments).coerceAtLeast(1f)
            val y = size.height / 2f - barH / 2f
            val radius = CornerRadius(barH / 2f)
            for (i in 0 until segments) {
                val x = i * (segW + gap)
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, y),
                    size = Size(segW, barH),
                    cornerRadius = radius,
                )
                val segStart = i / segments.toFloat()
                val segEnd = (i + 1) / segments.toFloat()
                val fill = ((fraction - segStart) / (segEnd - segStart)).coerceIn(0f, 1f)
                if (fill > 0f) {
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(x, y),
                        size = Size(segW * fill, barH),
                        cornerRadius = radius,
                    )
                }
            }
        }
    }
}

/** 按主题进度样式渲染进度条；Line/Waveform 在无主题声明时保持各播放器原有控件。 */
@Composable
fun ExThemeProgressBar(
    progress: Float,
    style: ExProgressStyle,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = exPalette().primary,
    trackColor: Color = exPalette().onSurface.copy(alpha = 0.14f),
    playing: Boolean = false,
    contentDescription: String = "播放进度",
) {
    val fraction = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
    when (style) {
        ExProgressStyle.Hidden -> Unit
        ExProgressStyle.Segmented -> ExSegmentedProgressBar(
            progress = fraction,
            onSeek = onSeek,
            modifier = modifier,
            activeColor = activeColor,
            trackColor = trackColor,
        )
        ExProgressStyle.Waveform -> ExWavySeekBar(
            progress = fraction,
            onSeek = onSeek,
            playing = playing,
            modifier = modifier,
            activeColor = activeColor,
            trackColor = trackColor,
            thumbColor = activeColor,
            contentDescription = contentDescription,
        )
        ExProgressStyle.Line -> ExSeekBar(
            progress = fraction,
            onSeek = onSeek,
            modifier = modifier,
            fill = activeColor,
            track = trackColor,
            contentDescription = contentDescription,
        )
    }
}

/** 自定义主题装饰特效层（Glow / Scanlines / Grain / Ripple），关闭界面动效时隐藏。 */
@Composable
fun ExThemeEffects(modifier: Modifier = Modifier) {
    val theme = LocalExTheme.current ?: return
    val motionOn = LocalExpressiveMotion.current
    val p = exPalette()
    val fx = theme.effects
    val kind = when {
        fx.background != EffectKind.None -> fx.background
        fx.coverGlow -> EffectKind.Glow
        else -> return
    }
    val k = fx.intensity.coerceIn(0f, 1f)
    if (!motionOn || k <= 0f) return
    val phase = if (motionOn) {
        val transition = rememberInfiniteTransition(label = "theme-fx")
        val p by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = Motion.THEME_FX_LOOP, easing = Motion.Linear),
                repeatMode = RepeatMode.Restart,
            ),
            label = "phase",
        )
        p
    } else {
        0f
    }
    Canvas(modifier.fillMaxSize().testTag("ex-theme-effects")) {
        val w = size.width
        val h = size.height
        when (kind) {
            EffectKind.None -> Unit
            EffectKind.Glow -> {
                val breath = 0.75f + 0.25f * kotlin.math.sin(phase * 2f * Math.PI.toFloat())
                val line = p.primary.copy(alpha = 0.22f * k * breath)
                val clear = p.primary.copy(alpha = 0f)
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(line, clear),
                        start = Offset(w, 0f),
                        end = Offset(w * 0.44f, h * 0.56f),
                    ),
                    topLeft = Offset(w * 0.44f, 0f),
                    size = Size(w * 0.56f, h * 0.56f),
                )
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(line, clear),
                        start = Offset(0f, h),
                        end = Offset(w * 0.48f, h * 0.52f),
                    ),
                    topLeft = Offset(0f, h * 0.52f),
                    size = Size(w * 0.48f, h * 0.48f),
                )
            }
            EffectKind.Scanlines -> {
                val alpha = (0.04f + 0.08f * k).coerceAtMost(0.24f)
                val line = p.onSurface.copy(alpha = alpha)
                val gap = 3.dp.toPx()
                val thickness = 1.dp.toPx()
                var y = 0f
                while (y < h) {
                    drawRect(color = line, topLeft = Offset(0f, y), size = Size(w, thickness))
                    y += gap
                }
            }
            EffectKind.Grain -> {
                val alpha = 0.06f + 0.10f * k
                val dot = p.onSurface.copy(alpha = alpha)
                var seed = 0x9e3779b9.toInt() xor ((phase * 30f).toInt() / 3 * 0x9e3779b9.toInt())
                fun next(): Float {
                    seed = seed xor (seed shl 13)
                    seed = seed xor (seed ushr 17)
                    seed = seed xor (seed shl 5)
                    return (seed ushr 8) / 16_777_216f
                }
                val count = (90f + 160f * k).toInt()
                repeat(count) {
                    val x = next() * w
                    val y = next() * h
                    val dotSize = (1f + next() * 1.5f).dp.toPx()
                    drawRect(color = dot, topLeft = Offset(x, y), size = Size(dotSize, dotSize))
                }
            }
            EffectKind.Ripple -> {
                val center = Offset(w * 0.72f, h * 0.55f)
                val unit = min(w, h)
                for (i in 0..4) {
                    val t = ((phase * 2f + i / 5f) % 1f)
                    val ring = p.primary.copy(alpha = (1f - t) * 0.22f * k)
                    drawCircle(color = ring, radius = unit * (0.06f + 0.30f * t), center = center, style = Stroke(width = 1.dp.toPx()))
                }
                val bars = 48
                val barColor = p.primary.copy(alpha = 0.10f + 0.16f * k)
                val barW = w / bars * 0.55f
                val maxH = h * 0.22f
                for (i in 0 until bars) {
                    val x = i.toFloat() / bars
                    val amp = 0.35f +
                        0.35f * kotlin.math.sin(x * 4f * Math.PI.toFloat() + phase * 2f * Math.PI.toFloat()) +
                        0.20f * kotlin.math.sin(x * 10f * Math.PI.toFloat() - phase * 4f * Math.PI.toFloat())
                    val bh = maxH * amp.coerceIn(0f, 1f) * 0.7f + 2.dp.toPx()
                    drawRect(
                        color = barColor,
                        topLeft = Offset(i * (w / bars), h - bh),
                        size = Size(barW, bh),
                    )
                }
            }
        }
    }
}

/** 主题卡片/面板的圆角形状：`sharp` 归零，`style.radius` / `card_radius` / Recipe 圆角覆盖。 */
@Composable
fun exThemeShape(
    shape: Shape,
    cornerRadius: Dp,
    circle: Boolean,
    slot: String? = null,
): Shape {
    val theme = LocalExTheme.current ?: return shape
    if (circle) return shape
    if (theme.style.sharp) return if (shape is CornerBasedShape) RectangleShape else shape
    val explicit = slot?.let { theme.recipes[it]?.radius }
    val radius = explicit ?: if (cornerRadius >= 14.dp) {
        theme.style.cardRadius ?: theme.style.radius
    } else {
        theme.style.radius
    } ?: return shape
    return RoundedCornerShape(radius.coerceAtLeast(0f).dp)
}

/** 九宫格切片几何：源图四边切片 + 目标四角尺寸（像素）。 */
internal data class NineSlicePlan(
    val srcSlice: Int,
    val dstSlice: Int,
) {
    fun sx(i: Int, width: Int): Int = when (i) {
        0 -> 0
        1 -> srcSlice
        else -> width - srcSlice
    }

    fun dx(i: Int, width: Int): Int = when (i) {
        0 -> 0
        1 -> dstSlice
        else -> width - dstSlice
    }
}

/** 计算九宫格切片计划：`slice` 是源图像素，目标角保持 1:1 dp 比例，超出卡片一半时收缩。 */
internal fun nineSlicePlan(
    srcWidth: Int,
    srcHeight: Int,
    dstWidth: Int,
    dstHeight: Int,
    slice: Float,
    density: Float,
): NineSlicePlan? {
    if (srcWidth <= 0 || srcHeight <= 0 || dstWidth <= 0 || dstHeight <= 0) return null
    val srcSlice = slice.toInt().coerceIn(1, min(srcWidth, srcHeight) / 2)
    if (srcSlice <= 0 || srcWidth <= srcSlice * 2 || srcHeight <= srcSlice * 2) return null
    val scaled = (slice * density).toInt().coerceAtLeast(1)
    val dstSlice = min(scaled, min(dstWidth, dstHeight) / 2)
    if (dstSlice <= 0) return null
    return NineSlicePlan(srcSlice, dstSlice)
}

/** 卡片材质（`style.card_background`）：九宫格切片铺在卡片内容之下并按卡片圆角裁剪。 */
@Composable
fun Modifier.exCardBackdrop(shape: Shape, slot: String): Modifier {
    val theme = LocalExTheme.current ?: return this
    if (slot != "card" && slot != "panel") return this
    val bg = theme.cardBackground ?: return this
    val assetsDir = LocalExThemeAssetsDir.current ?: return this
    val asset = theme.asset(bg.asset) ?: return this
    if (asset.kind != AssetKind.Image) return this
    val file = safeThemeAssetFile(assetsDir, asset.path) ?: return this
    val bitmap = rememberThemeBitmap(file) ?: return this
    val alpha = bg.opacity.coerceIn(0f, 1f)
    if (alpha <= 0f) return this
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    return this
        .clip(shape)
        .then(
            Modifier.drawBehind {
                val w = size.width.toInt()
                val h = size.height.toInt()
                val plan = nineSlicePlan(bitmap.width, bitmap.height, w, h, bg.slice, density)
                if (plan == null) {
                    drawImage(
                        image = bitmap,
                        dstSize = androidx.compose.ui.unit.IntSize(w, h),
                        alpha = alpha,
                    )
                    return@drawBehind
                }
                val sw = bitmap.width
                val sh = bitmap.height
                for (iy in 0..2) {
                    for (ix in 0..2) {
                        val sx0 = plan.sx(ix, sw)
                        val sy0 = plan.sx(iy, sh)
                        val sx1 = if (ix == 2) sw else plan.sx(ix + 1, sw).let { if (ix == 1) sw - plan.srcSlice else it }
                        val sy1 = if (iy == 2) sh else plan.sx(iy + 1, sh).let { if (iy == 1) sh - plan.srcSlice else it }
                        val srcW = when (ix) { 0 -> plan.srcSlice; 1 -> sw - plan.srcSlice * 2; else -> plan.srcSlice }
                        val srcH = when (iy) { 0 -> plan.srcSlice; 1 -> sh - plan.srcSlice * 2; else -> plan.srcSlice }
                        val dx0 = plan.dx(ix, w)
                        val dx1 = if (ix == 2) w else plan.dx(ix + 1, w).let { if (ix == 1) w - plan.dstSlice else it }
                        val dy0 = plan.dx(iy, h)
                        val dy1 = if (iy == 2) h else plan.dx(iy + 1, h).let { if (iy == 1) h - plan.dstSlice else it }
                        val tile = bg.tile && (ix == 1 || iy == 1)
                        if (tile) {
                            val startX = if (ix == 1) plan.dstSlice else dx0
                            val endX = if (ix == 1) w - plan.dstSlice else dx1
                            val startY = if (iy == 1) plan.dstSlice else dy0
                            val endY = if (iy == 1) h - plan.dstSlice else dy1
                            val clipW = endX - startX
                            val clipH = endY - startY
                            if (clipW <= 0 || clipH <= 0 || srcW <= 0 || srcH <= 0) continue
                            clipRect(startX.toFloat(), startY.toFloat(), endX.toFloat(), endY.toFloat()) {
                                var ty = startY
                                while (ty < endY) {
                                    var tx = startX
                                    while (tx < endX) {
                                        val tw = min(srcW, endX - tx)
                                        val th = min(srcH, endY - ty)
                                        drawImage(
                                            image = bitmap,
                                            srcOffset = androidx.compose.ui.unit.IntOffset(sx0, sy0),
                                            srcSize = androidx.compose.ui.unit.IntSize(tw, th),
                                            dstOffset = androidx.compose.ui.unit.IntOffset(tx, ty),
                                            dstSize = androidx.compose.ui.unit.IntSize(tw, th),
                                            alpha = alpha,
                                        )
                                        tx += srcW
                                    }
                                    ty += srcH
                                }
                            }
                        } else {
                            drawImage(
                                image = bitmap,
                                srcOffset = androidx.compose.ui.unit.IntOffset(sx0, sy0),
                                srcSize = androidx.compose.ui.unit.IntSize(srcW, srcH),
                                dstOffset = androidx.compose.ui.unit.IntOffset(dx0, dy0),
                                dstSize = androidx.compose.ui.unit.IntSize((dx1 - dx0).coerceAtLeast(1), (dy1 - dy0).coerceAtLeast(1)),
                                alpha = alpha,
                            )
                        }
                    }
                }
            }
        )
}

/** 主题 `layout.home_modules` 令牌 → Android 首页模块。 */
fun themeHomeModule(token: String): HomeModule? = when (token.trim().lowercase()) {
    "hero" -> HomeModule.Hero
    "search" -> null
    "continue", "resume" -> HomeModule.Resume
    "latest" -> HomeModule.Latest
    "shows" -> HomeModule.Shows
    "picks", "random", "randompick" -> HomeModule.RandomPick
    "queue" -> HomeModule.Queue
    "inbox" -> HomeModule.Inbox
    "replay" -> HomeModule.Replay
    "shortcuts" -> HomeModule.Shortcuts
    "discover" -> HomeModule.Discover
    "stats" -> HomeModule.Stats
    "vocab" -> HomeModule.Vocab
    "heatmap" -> HomeModule.Heatmap
    "milestone" -> HomeModule.Milestone
    "categories" -> HomeModule.Categories
    "achievements" -> HomeModule.Achievements
    "months", "yearmonths" -> HomeModule.YearMonths
    "calendar" -> HomeModule.Calendar
    else -> HomeModule.fromKey(token)
}

private val HOME_ARCHETYPES = setOf("ledger", "editorial", "shelf", "console", "spotlight", "terminal", "glass")
private val LIBRARY_ARCHETYPES = setOf("grid", "list", "console", "spotlight", "terminal", "glass")
private val TRANSCRIPT_ARCHETYPES = setOf("flow", "split", "focus", "paper")
private val SETTINGS_ARCHETYPES = setOf("sidebar", "tabs", "cards")

private fun themeArchetype(raw: String?, allowed: Set<String>, fallback: String): String {
    val key = raw?.trim()?.lowercase().orEmpty()
    return if (key in allowed) key else fallback
}

/** 主题 `layout.home` 骨架令牌；未知值回落 `ledger`。 */
fun themeHomeArchetype(theme: ResolvedTheme?): String =
    themeArchetype(theme?.layout?.home, HOME_ARCHETYPES, "ledger")

/** 主题 `layout.library` 骨架令牌；未知值回落 `grid`。 */
fun themeLibraryArchetype(theme: ResolvedTheme?): String =
    themeArchetype(theme?.layout?.library, LIBRARY_ARCHETYPES, "grid")

/** 主题 `layout.transcript` 骨架令牌；未知值回落 `flow`。 */
fun themeTranscriptArchetype(theme: ResolvedTheme?): String =
    themeArchetype(theme?.layout?.transcript, TRANSCRIPT_ARCHETYPES, "flow")

/** 主题 `layout.settings` 骨架令牌；未知值回落 `sidebar`。 */
fun themeSettingsArchetype(theme: ResolvedTheme?): String =
    themeArchetype(theme?.layout?.settings, SETTINGS_ARCHETYPES, "sidebar")

/** 主题 `layout.player` → Android 现有播放页样式；`dock`/未知保持用户偏好。 */
fun themePlayerStyle(theme: ResolvedTheme?, fallback: ExPlayerStyle): ExPlayerStyle =
    when (theme?.layout?.player?.trim()?.lowercase()) {
        "stage" -> ExPlayerStyle.Expressive
        "split" -> ExPlayerStyle.Classic
        "minimal" -> ExPlayerStyle.Circle
        else -> fallback
    }

/** 主题 `layout.library` → 列表/网格；`grid` 与未知保持用户切换。 */
fun themeLibraryGrid(theme: ResolvedTheme?, fallback: Boolean): Boolean =
    when (themeLibraryArchetype(theme)) {
        "list", "console", "terminal" -> false
        "spotlight", "glass" -> true
        else -> fallback
    }

/** 主题资料库模块列表（`search` / `tabs` / `groups` / `shows` / `episodes`）。 */
fun themeLibraryModules(theme: ResolvedTheme?): List<String> {
    val modules = theme?.layout?.libraryModules ?: return ThemeLayout.LIBRARY_MODULES
    val mapped = modules.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
    return mapped.ifEmpty { ThemeLayout.LIBRARY_MODULES }
}

/** 骨架令牌对首页模块的默认样式偏好（不改写用户已选的非默认样式，默认 `ledger` 不干预）。 */
fun themeHomeStyle(
    theme: ResolvedTheme?,
    module: HomeModule,
    userStyles: Map<HomeModule, String>,
): String {
    val preferred = when (themeHomeArchetype(theme)) {
        "editorial" -> when (module) {
            HomeModule.Resume -> "compact"
            HomeModule.Queue -> "list"
            else -> null
        }
        "shelf" -> when (module) {
            HomeModule.Resume -> "cards"
            HomeModule.Queue -> "cards"
            else -> null
        }
        "console" -> when (module) {
            HomeModule.Resume -> "compact"
            HomeModule.Queue -> "list"
            else -> null
        }
        "spotlight" -> when (module) {
            HomeModule.Resume -> "stack"
            HomeModule.Queue -> "cards"
            else -> null
        }
        "terminal" -> when (module) {
            HomeModule.Resume -> "compact"
            HomeModule.Queue -> "list"
            else -> null
        }
        "glass" -> when (module) {
            HomeModule.Resume -> "cards"
            HomeModule.Queue -> "cards"
            else -> null
        }
        else -> null
    }
    val userStyle = HomeLayoutRules.normalizeStyles(userStyles)[module]
    if (userStyle != null) return userStyle
    if (preferred != null && module.allVariants.any { it.key == preferred }) return preferred
    return HomeLayoutRules.styleOf(userStyles, module)
}

private fun themeHomeArchetypePreset(archetype: String): List<HomeModule>? = when (archetype) {
    "editorial" -> listOf(
        HomeModule.Hero, HomeModule.Resume, HomeModule.Latest, HomeModule.Shows,
        HomeModule.Queue, HomeModule.Inbox, HomeModule.Replay, HomeModule.Shortcuts, HomeModule.Discover,
    )
    "shelf" -> listOf(
        HomeModule.Hero, HomeModule.Shows, HomeModule.Resume, HomeModule.Latest,
        HomeModule.Replay, HomeModule.Queue, HomeModule.Shortcuts, HomeModule.Inbox, HomeModule.Discover,
    )
    "console" -> listOf(
        HomeModule.Hero, HomeModule.Queue, HomeModule.Resume, HomeModule.Inbox,
        HomeModule.Latest, HomeModule.Shows, HomeModule.Shortcuts, HomeModule.Discover,
    )
    "spotlight" -> listOf(
        HomeModule.Hero, HomeModule.Resume, HomeModule.Latest, HomeModule.Replay,
        HomeModule.Shows, HomeModule.Queue, HomeModule.Discover, HomeModule.Shortcuts,
    )
    "terminal" -> listOf(
        HomeModule.Inbox, HomeModule.Resume, HomeModule.Queue, HomeModule.Latest,
        HomeModule.Shows, HomeModule.Hero, HomeModule.Shortcuts, HomeModule.Discover,
    )
    "glass" -> listOf(
        HomeModule.Hero, HomeModule.Resume, HomeModule.Latest, HomeModule.Shows,
        HomeModule.Replay, HomeModule.Queue, HomeModule.Discover, HomeModule.Shortcuts,
    )
    else -> null
}

/**
 * 主题首页模块编排：`layout.home_modules` 非默认时把列出的模块提到前面并取消隐藏，
 * 其余模块按用户原顺序补在后面；`layout.home` 非默认骨架再按预设骨架顺序重排。
 * 默认值不覆盖用户偏好。
 */
fun themeHomeLayout(
    theme: ResolvedTheme?,
    fallbackOrder: List<HomeModule>,
    fallbackHidden: Set<HomeModule>,
): Pair<List<HomeModule>, Set<HomeModule>> {
    val layout = theme?.layout ?: return fallbackOrder to fallbackHidden
    var order = fallbackOrder
    var hidden = fallbackHidden
    if (layout.homeModules != ThemeLayout.HOME_MODULES) {
        val mapped = layout.homeModules.mapNotNull(::themeHomeModule).distinct()
        if (mapped.isNotEmpty()) {
            order = mapped + order.filterNot { it in mapped }
            hidden = hidden - mapped.toSet()
        }
    }
    val preset = themeHomeArchetypePreset(themeHomeArchetype(theme))
    if (preset != null) {
        order = preset + order.filterNot { it in preset }
    }
    return order to hidden
}

private fun Modifier.drawBehindBitmap(bitmap: ImageBitmap): Modifier =
    this.then(
        Modifier.drawBehind {
            drawImage(
                image = bitmap,
                dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()),
                alpha = 1f,
            )
        }
    )
