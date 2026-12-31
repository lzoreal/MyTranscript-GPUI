package com.myt.cover.theme.expressive

import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myt.cover.model.Show
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private class SkinClock {
    val wall = mutableFloatStateOf(0f)
    val play = mutableFloatStateOf(0f)
}

/**
 * 声明式播放器皮肤舞台：按 scene.json 渲染 2D/2.5D 分层与 3D glTF/GLB 模型。
 * 舞台为正方形/自定义尺寸的 Box，图层坐标全部按父容器 0..1 归一化。
 *
 * @param show 当前节目（封面用；预览可为 null 显示占位）
 * @param preview 预览模式：不改变布局，仅允许卡片场景以固定比例展示
 */
@Composable
fun ExPlayerSkinStage(
    source: PlayerSkinSource,
    show: Show?,
    title: String,
    artist: String,
    progress: Float,
    isPlaying: Boolean,
    motionOn: Boolean,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
) {
    val p = exPalette()
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    // Robolectric/预览里冻结无限时钟，避免 Compose 测试等待 idle 超时；真机正常动画。
    val animate = motionOn && !inspection && !isRobolectricRuntime()
    val clock = remember(source.id) { SkinClock() }
    LaunchedEffect(source.id, animate, isPlaying) {
        if (!animate) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    clock.wall.floatValue += dt
                    if (isPlaying) clock.play.floatValue += dt
                }
                last = now
            }
        }
    }
    BoxWithConstraints(
        modifier = modifier
            .clipToBounds()
            .testTag(if (preview) "ex-player-skin-preview" else "ex-player-skin-stage")
    ) {
        val parentW = maxWidth
        val parentH = maxHeight
        if (!source.scene.background.isNullOrBlank()) {
            val bg = skinColor(source.scene.background, p)
            if (bg != null) Box(Modifier.fillMaxSize().background(bg))
        }
        source.scene.layers.sortedBy { it.z }.forEach { layer ->
            key(layer.id) {
                SkinLayerView(
                    layer = layer,
                    source = source,
                    show = show,
                    title = title,
                    artist = artist,
                    progress = progress,
                    isPlaying = isPlaying,
                    motionOn = motionOn,
                    parentW = parentW,
                    parentH = parentH,
                    clock = clock,
                    palette = p,
                    context = context,
                    animate = animate,
                )
            }
        }
    }
}

internal fun isRobolectricRuntime(): Boolean =
    Build.FINGERPRINT.contains("robolectric", ignoreCase = true) ||
        Build.HARDWARE.contains("robolectric", ignoreCase = true)

@Composable
private fun SkinLayerView(
    layer: SkinLayer,
    source: PlayerSkinSource,
    show: Show?,
    title: String,
    artist: String,
    progress: Float,
    isPlaying: Boolean,
    motionOn: Boolean,
    parentW: Dp,
    parentH: Dp,
    clock: SkinClock,
    palette: ExpressivePalette,
    context: android.content.Context,
    animate: Boolean,
) {
    if (layer.visibleWhen == SkinWhen.Playing && !isPlaying) return
    if (layer.visibleWhen == SkinWhen.Paused && isPlaying) return
    val density = LocalDensity.current
    val w = parentW * layer.w.coerceAtLeast(0f)
    val h = parentH * layer.h.coerceAtLeast(0f)
    val x = parentW * layer.x
    val y = parentH * layer.y

    val swing = layer.animations.firstOrNull { it.kind == SkinAnimKind.Swing }
    val swingProgress by animateFloatAsState(
        targetValue = if (isPlaying) 0f else 1f,
        animationSpec = tween(
            durationMillis = if (motionOn) (swing?.durationMs ?: 300) else 0,
            easing = FastOutSlowInEasing,
        ),
        label = "skin-swing-${layer.id}",
    )
    val spinAnims = layer.animations.filter { it.kind == SkinAnimKind.Spin }
    val floatAnims = layer.animations.filter { it.kind == SkinAnimKind.Float }
    val pulseAnims = layer.animations.filter { it.kind == SkinAnimKind.Pulse }
    val floatAmpNorm = floatAnims.sumOf { it.amplitude.toDouble() }.toFloat().coerceIn(0f, 0.5f)
    val floatAmpPx = with(density) { (parentW * floatAmpNorm).toPx() }

    val layerModifier = Modifier
        .offset(x = x, y = y)
        .size(w, h)
        .graphicsLayer {
            transformOrigin = TransformOrigin(layer.anchorX, layer.anchorY)
            rotationX = layer.rotationX
            rotationY = layer.rotationY
            val wall = if (animate) clock.wall.floatValue else 0f
            val play = if (animate) clock.play.floatValue else 0f
            var rz = layer.rotationZ
            for (a in spinAnims) {
                rz += if (a.whenPlayingOnly) play * a.degPerSec else wall * a.degPerSec
            }
            if (swing != null) {
                rz += swing.pausedDeg + (swing.playingDeg - swing.pausedDeg) * swingProgress
            }
            rotationZ = rz
            var sc = layer.scale
            for (a in pulseAnims) {
                val mid = (a.minScale + a.maxScale) * 0.5f
                val amp = (a.maxScale - a.minScale) * 0.5f
                sc *= mid + amp * sin(wall * 2f * PI.toFloat() * a.cyclesPerSec)
            }
            scaleX = sc
            scaleY = sc
            alpha = layer.alpha
            if (floatAnims.isNotEmpty()) {
                var dx = 0f
                var dy = 0f
                for ((i, a) in floatAnims.withIndex()) {
                    val phase = i * 1.37f
                    val ang = wall * 2f * PI.toFloat() * a.cyclesPerSec + phase
                    dx += sin(ang)
                    dy += cos(ang)
                }
                translationX = dx * floatAmpPx
                translationY = dy * floatAmpPx
            }
            blendMode = when (layer.blend) {
                SkinBlend.Multiply -> BlendMode.Multiply
                SkinBlend.Screen -> BlendMode.Screen
                SkinBlend.Plus -> BlendMode.Plus
                SkinBlend.Overlay -> BlendMode.Overlay
                SkinBlend.Normal -> BlendMode.SrcOver
            }
        }

    Box(layerModifier) {
        when (layer.type) {
            SkinLayerType.Image -> SkinImageView(layer, source, palette, context)
            SkinLayerType.Shape -> SkinShapeView(layer, palette)
            SkinLayerType.Cover -> SkinCoverView(show, layer, palette, title)
            SkinLayerType.Text -> SkinTextView(layer, title, artist, progress, parentH, palette)
            SkinLayerType.Model -> SkinModelLayer(
                context = context,
                source = source,
                layer = layer,
                isPlaying = isPlaying,
                motionOn = motionOn,
                modifier = Modifier.fillMaxSize(),
            )
            SkinLayerType.Container -> {
                layer.children.sortedBy { it.z }.forEach { child ->
                    key("${layer.id}/${child.id}") {
                        SkinLayerView(
                            layer = child,
                            source = source,
                            show = show,
                            title = title,
                            artist = artist,
                            progress = progress,
                            isPlaying = isPlaying,
                            motionOn = motionOn,
                            parentW = w,
                            parentH = h,
                            clock = clock,
                            palette = palette,
                            context = context,
                            animate = animate,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SkinImageView(
    layer: SkinLayer,
    source: PlayerSkinSource,
    palette: ExpressivePalette,
    context: android.content.Context,
) {
    val bitmap = rememberSkinBitmap(context, source, layer.asset) ?: return
    val tint = skinColor(layer.tint, palette)
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = when (layer.fit) {
            "fit" -> ContentScale.Fit
            "cover" -> ContentScale.Crop
            else -> ContentScale.FillBounds
        },
        colorFilter = tint?.let { ColorFilter.tint(it, BlendMode.SrcAtop) },
    )
}

@Composable
private fun SkinShapeView(layer: SkinLayer, palette: ExpressivePalette) {
    val fill = skinColor(layer.fill, palette)
    val stroke = skinColor(layer.stroke, palette) ?: fill
    val gradientColors = layer.gradient.mapNotNull { skinColor(it, palette) }
    val brush: Brush? = if (gradientColors.size >= 2) {
        Brush.linearGradient(gradientColors)
    } else {
        fill?.let { Brush.linearGradient(listOf(it, it)) }
    }
    when (layer.shape) {
        SkinShapeKind.Circle -> Box(
            Modifier.fillMaxSize().clip(CircleShape).then(
                if (brush != null) Modifier.background(brush) else Modifier
            )
        )
        SkinShapeKind.Rect -> {
            val percent = (layer.cornerRadius * 100f).roundToInt().coerceIn(0, 50)
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(percent = percent)).then(
                    if (brush != null) Modifier.background(brush) else Modifier
                )
            )
        }
        SkinShapeKind.Ring -> Canvas(Modifier.fillMaxSize()) {
            val color = stroke ?: fill ?: return@Canvas
            val sw = (layer.strokeWidth * size.minDimension).coerceAtLeast(1f)
            drawCircle(
                color = color,
                radius = ((size.minDimension - sw) * 0.5f).coerceAtLeast(0f),
                center = Offset(size.width * 0.5f, size.height * 0.5f),
                style = Stroke(width = sw),
            )
        }
        SkinShapeKind.Line -> Canvas(Modifier.fillMaxSize()) {
            val color = stroke ?: fill ?: return@Canvas
            val sw = (layer.strokeWidth * size.height).coerceAtLeast(1f)
            drawLine(
                color = color,
                start = Offset(0f, size.height * 0.5f),
                end = Offset(size.width, size.height * 0.5f),
                strokeWidth = sw,
            )
        }
    }
}

@Composable
private fun SkinCoverView(show: Show?, layer: SkinLayer, palette: ExpressivePalette, title: String) {
    val shape = when (layer.coverShape) {
        "square" -> androidx.compose.ui.graphics.RectangleShape
        "rounded" -> RoundedCornerShape(percent = (layer.cornerRadius * 100f).roundToInt().coerceIn(1, 50))
        else -> CircleShape
    }
    if (show != null) {
        ExCover(show = show, modifier = Modifier.fillMaxSize(), shape = shape)
    } else {
        Box(
            Modifier.fillMaxSize().clip(shape).background(
                Brush.linearGradient(listOf(palette.primaryContainer, palette.surfaceHigh))
            )
        ) {
            Box(
                Modifier.align(Alignment.Center).fillMaxSize(0.46f).clip(CircleShape)
                    .background(palette.primary.copy(alpha = 0.45f))
            )
        }
    }
}

@Composable
private fun SkinTextView(
    layer: SkinLayer,
    title: String,
    artist: String,
    progress: Float,
    parentH: Dp,
    palette: ExpressivePalette,
) {
    val raw = when (layer.textBinding) {
        "artist" -> artist
        "static" -> layer.textStatic.orEmpty()
        "progress" -> "${(progress.coerceIn(0f, 1f) * 100f).roundToInt()}%"
        else -> title
    }
    if (raw.isBlank()) return
    val color = skinColor(layer.textColor, palette) ?: palette.onSurface
    val align = when (layer.textAlign) {
        "start" -> Alignment.CenterStart
        "end" -> Alignment.CenterEnd
        else -> Alignment.Center
    }
    val textAlign = when (layer.textAlign) {
        "start" -> TextAlign.Start
        "end" -> TextAlign.End
        else -> TextAlign.Center
    }
    val density = LocalDensity.current
    val fontSize = with(density) { (parentH * layer.fontSize).toSp() }
    Box(Modifier.fillMaxSize(), contentAlignment = align) {
        Text(
            text = raw,
            color = color,
            fontFamily = ExFontFamily,
            fontWeight = FontWeight(layer.fontWeight.coerceIn(100, 900)),
            fontSize = fontSize,
            textAlign = textAlign,
            maxLines = layer.maxLines,
            overflow = TextOverflow.Ellipsis,
            lineHeight = fontSize * 1.15f,
        )
    }
}
