package com.myt.cover.theme.expressive

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 表现力主题专用图标（既有 `MpIconKind` 没覆盖的部分）。
 * 线宽 1.9 / 圆头圆角与 `MpIcon` 同一规格，24×24 单位坐标。
 * 迁移时可整体并入 `MpIconKind`，不影响调用方。
 */
enum class ExGlyphKind {
    Heart, HeartFilled, Expand, Collapse, UnfoldMore, UnfoldLess, MoreDots, Captions, Sparkle, Headphones, Fwd30, Sun, Moon,
    Repeat, Shuffle,
}

@Composable
fun ExGlyph(
    kind: ExGlyphKind,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    size: Dp = 24.dp,
) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        if (s <= 0f) return@Canvas
        val stroke = 1.9f
        val cap = StrokeCap.Round
        val join = StrokeJoin.Round
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float = stroke) {
            drawLine(tint, Offset(x1, y1), Offset(x2, y2), strokeWidth = width, cap = cap)
        }
        fun strokePath(p: Path) {
            drawPath(p, tint, style = Stroke(width = stroke, cap = cap, join = join))
        }
        fun heartPath(): Path = Path().apply {
            moveTo(12f, 20f)
            cubicTo(4.8f, 15.2f, 3.4f, 10.6f, 5.4f, 7.8f)
            cubicTo(7.0f, 5.5f, 10.3f, 5.7f, 12f, 8.2f)
            cubicTo(13.7f, 5.7f, 17.0f, 5.5f, 18.6f, 7.8f)
            cubicTo(20.6f, 10.6f, 19.2f, 15.2f, 12f, 20f)
            close()
        }
        scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
            when (kind) {
                ExGlyphKind.Heart -> strokePath(heartPath())
                ExGlyphKind.HeartFilled -> drawPath(heartPath(), tint)
                ExGlyphKind.Expand -> {
                    strokePath(Path().apply {
                        moveTo(4.5f, 9.5f); lineTo(4.5f, 4.5f); lineTo(9.5f, 4.5f)
                        moveTo(14.5f, 4.5f); lineTo(19.5f, 4.5f); lineTo(19.5f, 9.5f)
                        moveTo(19.5f, 14.5f); lineTo(19.5f, 19.5f); lineTo(14.5f, 19.5f)
                        moveTo(9.5f, 19.5f); lineTo(4.5f, 19.5f); lineTo(4.5f, 14.5f)
                    })
                }
                ExGlyphKind.Collapse -> {
                    strokePath(Path().apply {
                        moveTo(9.5f, 4.5f); lineTo(9.5f, 9.5f); lineTo(4.5f, 9.5f)
                        moveTo(14.5f, 4.5f); lineTo(14.5f, 9.5f); lineTo(19.5f, 9.5f)
                        moveTo(14.5f, 19.5f); lineTo(14.5f, 14.5f); lineTo(19.5f, 14.5f)
                        moveTo(9.5f, 19.5f); lineTo(9.5f, 14.5f); lineTo(4.5f, 14.5f)
                    })
                }
                // 顶栏同组图标：与 Expand 同一 1.9 圆头笔画，视觉重量对齐。
                // 双箭头向外 = 可展开；双箭头向内 = 可收起。
                ExGlyphKind.UnfoldMore -> {
                    strokePath(Path().apply {
                        moveTo(6.5f, 8.4f); lineTo(12f, 3.6f); lineTo(17.5f, 8.4f)
                        moveTo(6.5f, 15.6f); lineTo(12f, 20.4f); lineTo(17.5f, 15.6f)
                    })
                }
                ExGlyphKind.UnfoldLess -> {
                    strokePath(Path().apply {
                        moveTo(6.5f, 4.4f); lineTo(12f, 9.2f); lineTo(17.5f, 4.4f)
                        moveTo(6.5f, 19.6f); lineTo(12f, 14.8f); lineTo(17.5f, 19.6f)
                    })
                }
                ExGlyphKind.MoreDots -> {
                    drawCircle(tint, 1.45f, Offset(5.6f, 12f))
                    drawCircle(tint, 1.45f, Offset(12f, 12f))
                    drawCircle(tint, 1.45f, Offset(18.4f, 12f))
                }
                ExGlyphKind.Captions -> {
                    drawRoundRect(tint, Offset(3.5f, 5f), Size(17f, 14f), CornerRadius(3.4f), style = Stroke(stroke))
                    line(7.6f, 10.2f, 16.4f, 10.2f)
                    line(7.6f, 14f, 13.2f, 14f)
                }
                ExGlyphKind.Sparkle -> {
                    drawPath(Path().apply {
                        moveTo(11f, 3.2f)
                        cubicTo(11.6f, 7.4f, 14.6f, 10.4f, 18.8f, 11f)
                        cubicTo(14.6f, 11.6f, 11.6f, 14.6f, 11f, 18.8f)
                        cubicTo(10.4f, 14.6f, 7.4f, 11.6f, 3.2f, 11f)
                        cubicTo(7.4f, 10.4f, 10.4f, 7.4f, 11f, 3.2f)
                        close()
                    }, tint)
                    drawPath(Path().apply {
                        moveTo(18.6f, 14.6f)
                        cubicTo(18.9f, 16.4f, 20.1f, 17.6f, 21.9f, 17.9f)
                        cubicTo(20.1f, 18.2f, 18.9f, 19.4f, 18.6f, 21.2f)
                        cubicTo(18.3f, 19.4f, 17.1f, 18.2f, 15.3f, 17.9f)
                        cubicTo(17.1f, 17.6f, 18.3f, 16.4f, 18.6f, 14.6f)
                        close()
                    }, tint)
                }
                ExGlyphKind.Headphones -> {
                    strokePath(Path().apply {
                        moveTo(4.6f, 14.2f)
                        cubicTo(4.6f, 9.4f, 7.8f, 5.6f, 12f, 5.6f)
                        cubicTo(16.2f, 5.6f, 19.4f, 9.4f, 19.4f, 14.2f)
                    })
                    drawRoundRect(tint, Offset(3.6f, 12.6f), Size(4.4f, 7.6f), CornerRadius(2f))
                    drawRoundRect(tint, Offset(16f, 12.6f), Size(4.4f, 7.6f), CornerRadius(2f))
                }
                ExGlyphKind.Fwd30 -> {
                    // 与 MpIcon.Back15 同一笔画规格的镜像圆箭头（表前进 30 秒）。
                    drawArc(
                        color = tint,
                        startAngle = -90f,
                        sweepAngle = 220f,
                        useCenter = false,
                        topLeft = Offset(4.8f, 4.8f),
                        size = Size(14.4f, 14.4f),
                        style = Stroke(width = stroke, cap = cap),
                    )
                    line(12.2f, 3.4f, 12.2f, 6.6f)
                    line(12.2f, 6.6f, 15.4f, 6.6f)
                }
                ExGlyphKind.Sun -> {
                    drawCircle(tint, 4.1f, Offset(12f, 12f), style = Stroke(stroke))
                    for (i in 0 until 8) {
                        val a = i * Math.PI.toFloat() / 4f
                        val dx = kotlin.math.cos(a)
                        val dy = kotlin.math.sin(a)
                        line(12f + dx * 6.8f, 12f + dy * 6.8f, 12f + dx * 9f, 12f + dy * 9f)
                    }
                }
                ExGlyphKind.Moon -> {
                    drawPath(Path().apply {
                        moveTo(20.2f, 14.6f)
                        cubicTo(17.8f, 16.2f, 14.6f, 16.1f, 12.2f, 14.2f)
                        cubicTo(9.9f, 12.4f, 9.0f, 9.6f, 9.6f, 7.0f)
                        cubicTo(6.4f, 8.2f, 4.4f, 11.5f, 5.3f, 14.9f)
                        cubicTo(6.2f, 18.6f, 9.8f, 20.5f, 13.4f, 19.9f)
                        cubicTo(16.1f, 19.4f, 18.6f, 17.5f, 20.2f, 14.6f)
                        close()
                    }, tint, style = Stroke(width = stroke, cap = cap, join = join))
                }
                ExGlyphKind.Repeat -> {
                    strokePath(Path().apply {
                        moveTo(5f, 9f); lineTo(18f, 9f)
                        moveTo(15f, 6f); lineTo(18f, 9f); lineTo(15f, 12f)
                        moveTo(19f, 15f); lineTo(6f, 15f)
                        moveTo(9f, 12f); lineTo(6f, 15f); lineTo(9f, 18f)
                    })
                }
                ExGlyphKind.Shuffle -> {
                    strokePath(Path().apply {
                        moveTo(4f, 7f); lineTo(8f, 7f); lineTo(16f, 17f); lineTo(20f, 17f)
                        moveTo(17f, 14f); lineTo(20f, 17f); lineTo(17f, 20f)
                        moveTo(4f, 17f); lineTo(8f, 17f); lineTo(11.5f, 12.3f)
                        moveTo(14.5f, 9.7f); lineTo(16f, 7f); lineTo(20f, 7f)
                        moveTo(17f, 4f); lineTo(20f, 7f); lineTo(17f, 10f)
                    })
                }
            }
        }
    }
}