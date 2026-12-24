package com.myt.cover.ui





import androidx.compose.animation.core.animateFloatAsState

import androidx.compose.foundation.interaction.collectIsPressedAsState

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.feature.library.CoverLoader
import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.ui.LocalGlassBackdrop
import com.myt.cover.feature.ui.liquidGlassBackdrop
import com.myt.cover.feature.ui.liquidGlassSurface
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.resolveGlassQuality
import com.myt.cover.data.TintPair
import com.myt.cover.model.Show
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

object Tokens {
    val Accent = Color(0xFF7FE5C6)
    val Live = Color(0xFFFF5A52)
    val Danger = Color(0xFFE5484D)
    val Ink = Color(0xFF101014)

    val T1 = Color.White
    /** 正文次级白：80% 叠在 ≥8:1 染色底上仍 ≥4.5:1（10:1 底上 6.3:1）。 */
    val T2 = Color.White.copy(alpha = 0.80f)
    /** 辅助说明白：72% 叠在 ≥10:1 染色底上 ≥4.5:1；仅用于说明文字，不用于长正文。 */
    val T3 = Color.White.copy(alpha = 0.72f)
    /** 28% 仅限装饰/分隔/禁用态，不承载可读文字。 */
    val T4 = Color.White.copy(alpha = 0.28f)

    val A04 = Color.White.copy(alpha = 0.04f)
    val A06 = Color.White.copy(alpha = 0.06f)
    val A10 = Color.White.copy(alpha = 0.10f)
    val A14 = Color.White.copy(alpha = 0.14f)
    val A22 = Color.White.copy(alpha = 0.22f)
    val A28 = Color.White.copy(alpha = 0.28f)

    val Card = Color.White.copy(alpha = 0.06f)
    val Glass = Color.White.copy(alpha = 0.10f)
    /** 中性墨面：低对比无边框，靠层级与留白区分，而不是描边堆叠。 */
    val Surface = Color.White.copy(alpha = 0.045f)
    val Hairline = Color.White.copy(alpha = 0.075f)

    val DefaultTint = Color(0xFF1E3E59)
    val DefaultDeep = Color(0xFF0B1F2E)

    /** 玻璃关闭 / 无后景可采样时的实色底（原 0xB8121418 散落值）。 */
    val GlassFallback = Color(0xB8121418)
    /** 页面/浮层最深底与刘海遮罩色（原 0xFF07090C）。 */
    val ScrimBackdrop = Color(0xFF07090C)
    /** 封面/彩色卡片上小徽标的黑底（白字对比度 ≥ 10:1）。 */
    val BadgeScrim = Color(0xB3000000)
}

/** 统一圆角节奏：微件 8 / 标签 10 / 瓦片 12 / 控件 14 / 卡片 20 / 面板 24 / 胶囊全圆。 */
object Radius {
    val Tiny = 8.dp
    val Chip = 10.dp
    val Tile = 12.dp
    val Control = 14.dp
    val Card = 20.dp
    val Sheet = 24.dp
    val Pill = 999.dp
}

/** 统一字阶：大标题 32 / 页面块 24 / 小节 18 / 副标题 16 / 正文 15 / 标签 14 / 说明 13 / 元信息 12。 */
object TypeScale {
    val DisplaySize = 32.sp
    val DisplayTracking = (-1.1).sp
    val PageTitleSize = 32.sp
    val PageTitleTracking = (-1.1).sp
    val Headline = 24.sp
    val SectionTitle = 18.sp
    val SectionTitleSize = 18.sp
    val SectionTitleTracking = (-0.3).sp
    val Subtitle = 16.sp
    val Body = 15.sp
    val BodySize = 15.sp
    val Label = 14.sp
    val Caption = 13.sp
    val CaptionSize = 13.sp
    val Meta = 12.sp
}

/**
 * 浮层底栏避让：滚动内容底部统一用「导航栏 inset + 底栏实高（收起 74dp / 展开 146dp）+ 12dp 呼吸」。
 * 避免固定 108dp 在展开三段或三键导航机型上把最后一项压在底栏下面。
 */
@Composable
fun dockBottomInset(expanded: Boolean, extra: Dp = 12.dp): Dp {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return nav + (if (expanded) 146.dp else 74.dp) + extra
}

val LocalCoverLoader = staticCompositionLocalOf<CoverLoader> {
    error("CoverLoader not provided")
}

enum class MpIconKind {
    Play, Pause, Back, ChevronDown, Close, Search, Sliders, Person, Grid,
    Share, Star, StarFilled, List, Check, Book, Speed, Sleep, Back15, SkipPrev, SkipNext,
    Download, DownloadCircle, Plus, More, Refresh, Radio, Chart, Folder, Plug, Info, Mic, Clock,
    QueueAdd,
    // M5：为「收件箱 / 笔记 / 书签 / 摘录 / 主题外观 / 设置」补齐独立语义图标，避免一个 glyph 多用。
    Inbox, Note, Bookmark, Quote, Palette, Gear,
}

@Composable
fun MpIcon(
    kind: MpIconKind,
    modifier: Modifier = Modifier,
    tint: Color = Tokens.T1,
) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        val stroke = 1.9f * s
        val cap = StrokeCap.Round
        val join = StrokeJoin.Round
        fun off(x: Float, y: Float) = Offset(x * s, y * s)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(tint, off(x1, y1), off(x2, y2), strokeWidth = stroke, cap = cap)
        }
        fun strokePath(path: Path) {
            drawPath(path, tint, style = Stroke(width = stroke, cap = cap, join = join))
        }
        fun filledPath(path: Path) = drawPath(path, tint)

        when (kind) {
            MpIconKind.Play -> {
                val p = Path().apply {
                    moveTo(8 * s, 5 * s); lineTo(19 * s, 12 * s); lineTo(8 * s, 19 * s); close()
                }
                filledPath(p)
            }
            MpIconKind.Pause -> {
                drawRoundRect(tint, off(6.5f, 5f), Size(4f * s, 14f * s), CornerRadius(1.4f * s))
                drawRoundRect(tint, off(13.5f, 5f), Size(4f * s, 14f * s), CornerRadius(1.4f * s))
            }
            MpIconKind.Back -> {
                val p = Path().apply { moveTo(15 * s, 5 * s); lineTo(8 * s, 12 * s); lineTo(15 * s, 19 * s) }
                strokePath(p)
            }
            MpIconKind.ChevronDown -> {
                val p = Path().apply { moveTo(5 * s, 9 * s); lineTo(12 * s, 16 * s); lineTo(19 * s, 9 * s) }
                strokePath(p)
            }
            MpIconKind.Close -> {
                line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f)
            }
            MpIconKind.Search -> {
                drawCircle(tint, 6.5f * s, off(10.5f, 10.5f), style = Stroke(stroke))
                line(15.5f, 15.5f, 20f, 20f)
            }
            MpIconKind.Sliders -> {
                line(4f, 7f, 20f, 7f); line(4f, 12f, 20f, 12f); line(4f, 17f, 20f, 17f)
                drawCircle(Tokens.DefaultDeep, 2.7f * s, off(9f, 7f))
                drawCircle(tint, 2.1f * s, off(9f, 7f))
                drawCircle(Tokens.DefaultDeep, 2.7f * s, off(15f, 12f))
                drawCircle(tint, 2.1f * s, off(15f, 12f))
                drawCircle(Tokens.DefaultDeep, 2.7f * s, off(8f, 17f))
                drawCircle(tint, 2.1f * s, off(8f, 17f))
            }
            MpIconKind.Person -> {
                drawCircle(tint, 3.4f * s, off(12f, 8f), style = Stroke(stroke))
                val p = Path().apply {
                    moveTo(5 * s, 20 * s)
                    cubicTo(5 * s, 15.8f * s, 8.2f * s, 14f * s, 12 * s, 14f * s)
                    cubicTo(15.8f * s, 14f * s, 19 * s, 15.8f * s, 19 * s, 20 * s)
                }
                strokePath(p)
            }
            MpIconKind.Grid -> {
                val r = CornerRadius(1.6f * s)
                val sz = Size(6.2f * s, 6.2f * s)
                drawRoundRect(tint, off(4f, 4f), sz, r, style = Stroke(stroke))
                drawRoundRect(tint, off(13.8f, 4f), sz, r, style = Stroke(stroke))
                drawRoundRect(tint, off(4f, 13.8f), sz, r, style = Stroke(stroke))
                drawRoundRect(tint, off(13.8f, 13.8f), sz, r, style = Stroke(stroke))
            }
            MpIconKind.Share -> {
                line(12f, 15f, 12f, 4f)
                val p = Path().apply { moveTo(8 * s, 8 * s); lineTo(12 * s, 4 * s); lineTo(16 * s, 8 * s) }
                strokePath(p)
                val tray = Path().apply { moveTo(5 * s, 13 * s); lineTo(5 * s, 19.5f * s); lineTo(19 * s, 19.5f * s); lineTo(19 * s, 13 * s) }
                strokePath(tray)
            }
            MpIconKind.Star, MpIconKind.StarFilled -> {
                val cx = 12f; val cy = 12.4f
                val outer = 8.8f; val inner = 3.9f
                val p = Path()
                for (i in 0 until 10) {
                    val angle = (-90.0 + i * 36.0) * PI / 180.0
                    val r = if (i % 2 == 0) outer else inner
                    val x = (cx + r * cos(angle)).toFloat() * s
                    val y = (cy + r * sin(angle)).toFloat() * s
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                if (kind == MpIconKind.StarFilled) filledPath(p) else strokePath(p)
            }
            MpIconKind.List -> {
                line(8f, 6.5f, 20f, 6.5f); line(8f, 12f, 20f, 12f); line(8f, 17.5f, 20f, 17.5f)
                drawCircle(tint, 1.35f * s, off(4.6f, 6.5f))
                drawCircle(tint, 1.35f * s, off(4.6f, 12f))
                drawCircle(tint, 1.35f * s, off(4.6f, 17.5f))
            }
            MpIconKind.Check -> {
                val p = Path().apply { moveTo(5 * s, 12.2f * s); lineTo(10 * s, 17.2f * s); lineTo(19 * s, 7 * s) }
                strokePath(p)
            }
            MpIconKind.Book -> {
                val p = Path().apply {
                    moveTo(12 * s, 6.3f * s)
                    cubicTo(9.2f * s, 4.8f * s, 6.2f * s, 5.2f * s, 4 * s, 6.2f * s)
                    lineTo(4 * s, 19f * s)
                    cubicTo(6.4f * s, 18f * s, 9.2f * s, 18f * s, 12 * s, 19.5f * s)
                    cubicTo(14.8f * s, 18f * s, 17.6f * s, 18f * s, 20 * s, 19f * s)
                    lineTo(20 * s, 6.2f * s)
                    cubicTo(17.8f * s, 5.2f * s, 14.8f * s, 4.8f * s, 12 * s, 6.3f * s)
                    close()
                }
                strokePath(p)
                line(12f, 6.3f, 12f, 19.5f)
            }
            MpIconKind.Speed -> {
                drawArc(
                    color = tint,
                    startAngle = 150f,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = off(4f, 5f),
                    size = Size(16f * s, 16f * s),
                    style = Stroke(width = stroke, cap = cap),
                )
                line(12f, 13.5f, 16.5f, 8.5f)
                drawCircle(tint, 1.6f * s, off(12f, 13.5f))
            }
            MpIconKind.Sleep -> {
                val p = Path().apply {
                    moveTo(19.5f * s, 14.8f * s)
                    cubicTo(17.2f * s, 16.3f * s, 14.1f * s, 16.2f * s, 11.7f * s, 14.3f * s)
                    cubicTo(9.4f * s, 12.5f * s, 8.5f * s, 9.7f * s, 9.1f * s, 7.1f * s)
                    cubicTo(6.0f * s, 8.3f * s, 4.2f * s, 11.5f * s, 5.0f * s, 14.8f * s)
                    cubicTo(5.9f * s, 18.5f * s, 9.4f * s, 20.4f * s, 13.0f * s, 19.9f * s)
                    cubicTo(15.7f * s, 19.5f * s, 18.1f * s, 17.7f * s, 19.5f * s, 14.8f * s)
                    close()
                }
                strokePath(p)
            }
            MpIconKind.Back15 -> {
                drawArc(
                    color = tint,
                    startAngle = -90f,
                    sweepAngle = -220f,
                    useCenter = false,
                    topLeft = off(4.8f, 4.8f),
                    size = Size(14.4f * s, 14.4f * s),
                    style = Stroke(width = stroke, cap = cap),
                )
                line(12.2f, 3.4f, 12.2f, 6.6f)
                line(12.2f, 6.6f, 9f, 6.6f)
            }
            MpIconKind.SkipPrev -> {
                drawRoundRect(tint, off(5f, 5f), Size(2.4f * s, 14f * s), CornerRadius(1.1f * s))
                val p = Path().apply { moveTo(18.5f * s, 5f * s); lineTo(9.5f * s, 12f * s); lineTo(18.5f * s, 19f * s); close() }
                filledPath(p)
            }
            MpIconKind.SkipNext -> {
                drawRoundRect(tint, off(16.6f, 5f), Size(2.4f * s, 14f * s), CornerRadius(1.1f * s))
                val p = Path().apply { moveTo(5.5f * s, 5f * s); lineTo(14.5f * s, 12f * s); lineTo(5.5f * s, 19f * s); close() }
                filledPath(p)
            }
            MpIconKind.Download -> {
                line(12f, 4f, 12f, 15f)
                val p = Path().apply { moveTo(8 * s, 11 * s); lineTo(12 * s, 15 * s); lineTo(16 * s, 11 * s) }
                strokePath(p)
                line(5f, 19.5f, 19f, 19.5f)
            }
            MpIconKind.DownloadCircle -> {
                // 原型 i-download：圆圈 + 向下箭头 + 托盘横线
                drawCircle(tint, 8.2f * s, off(12f, 12f), style = Stroke(stroke))
                line(12f, 7.5f, 12f, 14.6f)
                val p = Path().apply { moveTo(8.8f * s, 11.8f * s); lineTo(12f * s, 15f * s); lineTo(15.2f * s, 11.8f * s) }
                strokePath(p)
                line(8.7f, 17.4f, 15.3f, 17.4f)
            }
            MpIconKind.QueueAdd -> {
                // 原型 i-queue：三行列表 + 右侧播放三角
                line(4f, 7.5f, 13f, 7.5f)
                line(4f, 12f, 13f, 12f)
                line(4f, 16.5f, 10f, 16.5f)
                val p = Path().apply { moveTo(17f * s, 8.8f * s); lineTo(17f * s, 15.8f * s); lineTo(22f * s, 12.3f * s); close() }
                filledPath(p)
            }
            MpIconKind.Plus -> {
                line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f)
            }
            MpIconKind.More -> {
                drawCircle(tint, 1.6f * s, off(5f, 12f))
                drawCircle(tint, 1.6f * s, off(12f, 12f))
                drawCircle(tint, 1.6f * s, off(19f, 12f))
            }
            MpIconKind.Refresh -> {
                drawArc(
                    color = tint,
                    startAngle = -50f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = off(5f, 5f),
                    size = Size(14f * s, 14f * s),
                    style = Stroke(width = stroke, cap = cap),
                )
                val p = Path().apply { moveTo(18.2f * s, 4.6f * s); lineTo(18.6f * s, 9.6f * s); lineTo(13.8f * s, 8.2f * s) }
                strokePath(p)
            }
            MpIconKind.Radio -> {
                drawRoundRect(tint, off(3.5f, 8.5f), Size(17f * s, 11.5f * s), CornerRadius(2.4f * s), style = Stroke(stroke))
                line(6.5f, 8.5f, 16.5f, 4.2f)
                drawCircle(tint, 2.6f * s, off(9f, 14.2f), style = Stroke(stroke))
                line(14f, 12.8f, 17.5f, 12.8f)
                line(14f, 16f, 17.5f, 16f)
            }
            MpIconKind.Chart -> {
                line(5f, 19.5f, 19.5f, 19.5f)
                drawRoundRect(tint, off(6.5f, 12f), Size(2.6f * s, 7.5f * s), CornerRadius(1f * s))
                drawRoundRect(tint, off(10.8f, 6.5f), Size(2.6f * s, 13f * s), CornerRadius(1f * s))
                drawRoundRect(tint, off(15f, 9.5f), Size(2.6f * s, 10f * s), CornerRadius(1f * s))
            }
            MpIconKind.Folder -> {
                val p = Path().apply {
                    moveTo(3.5f * s, 7f * s)
                    lineTo(9.5f * s, 7f * s)
                    lineTo(11.5f * s, 9.5f * s)
                    lineTo(20.5f * s, 9.5f * s)
                    lineTo(20.5f * s, 19f * s)
                    lineTo(3.5f * s, 19f * s)
                    close()
                }
                strokePath(p)
            }
            MpIconKind.Plug -> {
                line(8f, 3.8f, 8f, 8.8f)
                line(16f, 3.8f, 16f, 8.8f)
                val p = Path().apply {
                    moveTo(5.2f * s, 8.6f * s)
                    lineTo(18.8f * s, 8.6f * s)
                    lineTo(18.8f * s, 11f * s)
                    cubicTo(18.8f * s, 14.8f * s, 15.6f * s, 16.8f * s, 12f * s, 16.8f * s)
                    cubicTo(8.4f * s, 16.8f * s, 5.2f * s, 14.8f * s, 5.2f * s, 11f * s)
                    close()
                }
                strokePath(p)
                line(12f, 17.8f, 12f, 20.8f)
            }
            MpIconKind.Info -> {
                drawCircle(tint, 8.6f * s, off(12f, 12f), style = Stroke(stroke))
                line(12f, 11f, 12f, 16.5f)
                drawCircle(tint, 1.1f * s, off(12f, 7.6f))
            }
            MpIconKind.Clock -> {
                drawCircle(tint, 8.4f * s, off(12f, 12f), style = Stroke(stroke))
                line(12f, 7.4f, 12f, 12f)
                line(12f, 12f, 15.6f, 14.1f)
            }
            MpIconKind.Mic -> {
                val capsule = Path().apply {
                    moveTo(9f * s, 6.2f * s)
                    cubicTo(9f * s, 3.4f * s, 15f * s, 3.4f * s, 15f * s, 6.2f * s)
                    lineTo(15f * s, 11.6f * s)
                    cubicTo(15f * s, 14.4f * s, 9f * s, 14.4f * s, 9f * s, 11.6f * s)
                    close()
                }
                strokePath(capsule)
                val stand = Path().apply {
                    moveTo(5.8f * s, 11f * s)
                    cubicTo(5.8f * s, 19.2f * s, 18.2f * s, 19.2f * s, 18.2f * s, 11f * s)
                }
                strokePath(stand)
                line(12f, 17.6f, 12f, 21f)
                line(8.8f, 21f, 15.2f, 21f)
            }
            MpIconKind.Inbox -> {
                // 收件托盘：上窄下宽的盒体 + 中间凹槽
                val tray = Path().apply {
                    moveTo(4f * s, 13f * s)
                    lineTo(7f * s, 5.5f * s)
                    lineTo(17f * s, 5.5f * s)
                    lineTo(20f * s, 13f * s)
                    lineTo(20f * s, 19f * s)
                    lineTo(4f * s, 19f * s)
                    close()
                }
                strokePath(tray)
                val slot = Path().apply {
                    moveTo(4f * s, 13f * s)
                    lineTo(9f * s, 13f * s)
                    lineTo(10.4f * s, 15.4f * s)
                    lineTo(13.6f * s, 15.4f * s)
                    lineTo(15f * s, 13f * s)
                    lineTo(20f * s, 13f * s)
                }
                strokePath(slot)
            }
            MpIconKind.Note -> {
                val doc = Path().apply {
                    moveTo(6f * s, 4f * s)
                    lineTo(14f * s, 4f * s)
                    lineTo(18f * s, 8f * s)
                    lineTo(18f * s, 20f * s)
                    lineTo(6f * s, 20f * s)
                    close()
                }
                strokePath(doc)
                line(14f, 4f, 14f, 8f); line(14f, 8f, 18f, 8f)
                line(9f, 12.5f, 15f, 12.5f); line(9f, 16.2f, 13f, 16.2f)
            }
            MpIconKind.Bookmark -> {
                val p = Path().apply {
                    moveTo(7f * s, 4.5f * s)
                    lineTo(17f * s, 4.5f * s)
                    lineTo(17f * s, 20f * s)
                    lineTo(12f * s, 16f * s)
                    lineTo(7f * s, 20f * s)
                    close()
                }
                strokePath(p)
            }
            MpIconKind.Quote -> {
                // 两个粗引号
                drawLine(tint, off(8f, 16.5f), off(10.6f, 8f), strokeWidth = 3.2f * s, cap = cap)
                drawLine(tint, off(15.6f, 16.5f), off(18.2f, 8f), strokeWidth = 3.2f * s, cap = cap)
                drawCircle(tint, 1.8f * s, off(7.6f, 16.8f))
                drawCircle(tint, 1.8f * s, off(15.2f, 16.8f))
            }
            MpIconKind.Palette -> {
                drawCircle(tint, 8.6f * s, off(12f, 12f), style = Stroke(stroke))
                drawCircle(tint, 1.5f * s, off(8.6f, 9.6f))
                drawCircle(tint, 1.5f * s, off(12.4f, 7.8f))
                drawCircle(tint, 1.5f * s, off(16f, 10.4f))
                drawCircle(tint, 2.0f * s, off(9.4f, 15.2f), style = Stroke(1.6f * s))
            }
            MpIconKind.Gear -> {
                drawCircle(tint, 3.0f * s, off(12f, 12f), style = Stroke(stroke))
                drawCircle(tint, 6.0f * s, off(12f, 12f), style = Stroke(stroke))
                for (i in 0 until 8) {
                    val a = i * PI / 4.0
                    val c = cos(a).toFloat(); val sn = sin(a).toFloat()
                    drawLine(
                        tint,
                        off(12f + c * 7.6f, 12f + sn * 7.6f),
                        off(12f + c * 9.4f, 12f + sn * 9.4f),
                        strokeWidth = 2.4f * s,
                        cap = cap,
                    )
                }
            }
        }
    }
}

/** 外观设置：壁纸样式与封面染色强度。颜色仍只从封面 c1/c2 派生。 */
data class WallStyle(
    val wallpaper: String = "tint",
    val strength: Float = 1f,
)

val LocalWallStyle = staticCompositionLocalOf { WallStyle() }

@Composable
fun TintBackground(
    show: Show?,
    modifier: Modifier = Modifier,
    artworkTint: TintPair? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val style = LocalWallStyle.current
    val repo = LocalCoverLoader.current
    val fallbackTint = artworkTint?.let { Color(it.c1) } ?: show?.c1Color ?: Tokens.DefaultTint
    val fallbackDeep = artworkTint?.let { Color(it.c2) } ?: show?.c2Color ?: Tokens.DefaultDeep
    val extracted by produceState(
        initialValue = artworkTint ?: show?.let { repo.peekTint(it) },
        key1 = artworkTint, key2 = show?.id, key3 = show?.imageUrl,
    ) {
        value = artworkTint ?: if (show != null) repo.tint(show) else null
    }
    val baseTint = extracted?.let { Color(it.c1) } ?: fallbackTint
    val baseDeep = extracted?.let { Color(it.c2) } ?: fallbackDeep
    val strength = style.strength.coerceIn(0.6f, 1.4f)
    val tint by animateColorAsState(baseTint, tween(380), label = "tintTop")
    val deep by animateColorAsState(baseDeep, tween(380), label = "tintDeep")
    // 封面染色主题（cover-tint-2026）：整屏就是封面校色，不再被石墨底稀释成近黑；
    // 「柔和」档按比例混回石墨，「标准 / 浓郁」档直接用封面 c1→c2，壁纸样式只改变明暗结构。
    val tintMix = if (strength <= 1f) {
        (0.55f + (strength - 0.75f) * 1.8f).coerceIn(0.4f, 1f)
    } else {
        1f
    }
    val tintTop = remember(tint, tintMix) { lerp(Color(0xFF12181F), tint, tintMix) }
    val tintDeep = remember(deep, tintMix) { lerp(Color(0xFF0C1117), deep, tintMix) }
    val tintBottom = remember(tintTop, tintDeep) { lerp(tintTop, tintDeep, 0.55f) }
    val brush = remember(style.wallpaper, tintTop, tintDeep, tintBottom) {
        when (style.wallpaper) {
            "dusk" -> Brush.linearGradient(
                0f to lerp(tintTop, Color(0xFF1B1233), 0.18f),
                0.55f to lerp(tintDeep, Color(0xFF120C24), 0.24f),
                1f to lerp(tintBottom, Color(0xFF07060F), 0.30f),
            )
            "split" -> Brush.verticalGradient(
                0f to lerp(tintTop, Color.White, 0.045f),
                0.46f to tintTop,
                0.54f to lerp(tintTop, tintDeep, 0.55f),
                1f to tintDeep,
            )
            "noir" -> Brush.verticalGradient(
                0f to lerp(tintTop, Tokens.ScrimBackdrop, 0.62f),
                0.55f to lerp(tintDeep, Color(0xFF05070A), 0.58f),
                1f to Color(0xFF040608),
            )
            else -> Brush.verticalGradient(
                0f to tintTop,
                0.52f to lerp(tintTop, tintDeep, 0.34f),
                1f to tintBottom,
            )
        }
    }
    val radiusPx = with(androidx.compose.ui.platform.LocalDensity.current) { 560.dp.toPx() }
    val glowAlpha = (0.10f + 0.10f * strength).coerceIn(0.14f, 0.24f)
    val glowBottomAlpha = (0.06f + 0.08f * strength).coerceIn(0.10f, 0.18f)
    val glowBrush = remember(tintTop, radiusPx, glowAlpha) {
        Brush.radialGradient(
            colors = listOf(tintTop.copy(alpha = glowAlpha), tintTop.copy(alpha = glowAlpha * 0.26f), Color.Transparent),
            center = Offset.Zero,
            radius = radiusPx,
        )
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(brush)
            .background(glowBrush)
            .drawBehind {
                // 右下角补一层封面副色的环境光，和左上主色形成对角纵深，避免整屏平铺成单色。
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            tintDeep.copy(alpha = glowBottomAlpha),
                            tintDeep.copy(alpha = glowBottomAlpha * 0.32f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width, size.height),
                        radius = size.maxDimension * 0.72f,
                    )
                )
            },
        content = content,
    )
}

/**
 * 工具页（我的 / 设置）背景：深石墨底 + 封面主色极轻的顶部晕染。
 * 相比整屏高饱和 c1→c2 渐变，避免暖色/低彩度封面把整页染成发棕发脏的色块，
 * 同时保留一点来自当前封面的色彩联系。
 */
@Composable
fun UtilityTintBackground(
    show: Show?,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    // 工具页与所有内容页共用同一套冷静石墨 + 封面轻晕染画布，避免页面之间底色割裂。
    TintBackground(show = show, modifier = modifier, content = content)
}

@Composable
fun CoverImage(
    show: Show,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(Radius.Chip),
    monoSize: TextUnit = 18.sp,
) {
    val repo = LocalCoverLoader.current
    val bitmap by produceState<ImageBitmap?>(initialValue = repo.peek(show), key1 = show.id, key2 = show.imageUrl) {
        if (value == null) value = repo.load(show)
    }
    val placeholderBrush = remember(show.c1Color, show.c2Color) {
        Brush.linearGradient(listOf(show.c1Color, show.c2Color))
    }
    val sheenBrush = remember {
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.06f), Color.Black.copy(alpha = 0.10f))
        )
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(placeholderBrush),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = show.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                Modifier
                    .matchParentSize()
                    .background(sheenBrush)
            )
        } else {
            Text(
                text = show.mono,
                color = Tokens.T2,
                fontSize = monoSize,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun CircleButton(
    icon: MpIconKind,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    iconSize: Dp = 20.dp,
    width: Dp? = null,
    background: Color = Tokens.A10,
    tint: Color = Tokens.T1,
    glass: Boolean = false,
    heavyGlass: Boolean = false,
    sampleBackdrop: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    val pressSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by pressSource.collectIsPressedAsState()
    val glassQuality = LocalGlassQuality.current
    val effectiveGlass = resolveGlassQuality(glassQuality)
    val backdropHost = LocalGlassBackdrop.current
    var rootPos by remember { mutableStateOf(Offset.Zero) }
    val glassPress = animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "glassPress",
    )
    val clickModifier = if (onLongClick != null) {
        Modifier.cleanCombinedClick(
            role = Role.Button,
            onClick = onClick,
            onLongClick = onLongClick,
            interactionSource = pressSource,
        )
    } else {
        Modifier.cleanClick(
            role = Role.Button,
            onClick = onClick,
            interactionSource = pressSource,
        )
    }
    val fillModifier = if (glass) {
        Modifier.mtGlassSurface(
            quality = glassQuality,
            cornerRadius = size / 2f,
            circle = true,
            fill = Tokens.Glass,
            bevelAlpha = 0.22f,
            press = glassPress,
        )
    } else {
        Modifier
            .background(background)
            .border(0.6.dp, Color.White.copy(alpha = 0.06f), CircleShape)
    }
    val backdropActive = glass && sampleBackdrop && backdropHost != null && effectiveGlass != GlassQuality.OFF
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .then(if (width != null) Modifier.width(width).height(size) else Modifier.size(size))
            .then(clickModifier)
            .then(
                if (backdropActive) {
                    Modifier.onGloballyPositioned { rootPos = it.positionInRoot() }
                } else {
                    Modifier
                }
            )
            .clip(CircleShape)
            .then(
                if (backdropActive) {
                    // 真实后景采样：blur(26px) saturate(180%)（标准档 18/140），不做边缘折射色散。
                    val high = effectiveGlass == GlassQuality.HIGH
                    Modifier.liquidGlassBackdrop(
                        host = backdropHost,
                        positionInRoot = { rootPos },
                        blurRadius = if (high) 13.dp else 9.dp,
                        cornerRadius = size / 2f,
                        circle = true,
                        refraction = 0.dp,
                        saturation = if (high) 1.8f else 1.4f,
                        quality = glassQuality,
                    )
                } else {
                    Modifier
                }
            )
            .then(fillModifier)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(icon, Modifier.size(iconSize), tint)
    }
}

/**
 * 语义玻璃面唯一入口：内部按当前档位收敛（OFF / API<33 落 [fallback] 实底，否则叠 AGSL 高光面）。
 * 调用方不再各自判断 `GlassQuality.OFF`，避免兜底底/高光壳在某一屏漏接或叠两层底。
 */
@Composable
fun Modifier.mtGlassSurface(
    quality: GlassQuality = LocalGlassQuality.current,
    cornerRadius: Dp = Radius.Control,
    circle: Boolean = false,
    fill: Color = Tokens.Glass,
    bevelAlpha: Float = 0.22f,
    fallback: Color = Tokens.GlassFallback,
    press: androidx.compose.runtime.State<Float>? = null,
): Modifier {
    val effective = resolveGlassQuality(quality)
    return if (effective == GlassQuality.OFF) {
        this.background(fallback)
    } else {
        this.liquidGlassSurface(
            cornerRadius = cornerRadius,
            circle = circle,
            fill = fill,
            bevelAlpha = bevelAlpha,
            press = press,
            quality = effective,
        )
    }
}

@Composable
fun Modifier.glass(shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(Radius.Control)): Modifier =
    this
        .clip(shape)
        .mtGlassSurface(cornerRadius = Radius.Control)

fun Modifier.surfaceCard(shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(Radius.Card)): Modifier =
    this
        .clip(shape)
        .background(Tokens.Card)
        // 顶部一层很轻的漫反射高光 + 1px 内收描边，让卡片在深色背景上有玻璃质感而不是纯色块。
        .background(
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.055f),
                0.32f to Color.Transparent,
            )
        )
        .border(0.75.dp, Color.White.copy(alpha = 0.075f), shape)

/** 千分位计数：37438 → 37,438。 */
fun formatCount(n: Int): String {
    val neg = n < 0
    val digits = kotlin.math.abs(n).toString()
    val sb = StringBuilder()
    for ((i, ch) in digits.withIndex()) {
        if (i > 0 && (digits.length - i) % 3 == 0) sb.append(',')
        sb.append(ch)
    }
    return if (neg) "-$sb" else sb.toString()
}

fun formatDurationLabel(durationSec: Int): String {
    if (durationSec <= 0) return "0 分钟"
    val minutes = (durationSec + 30) / 60
    if (minutes < 60) return "${minutes.coerceAtLeast(1)} 分钟"
    val hours = minutes / 60
    val rem = minutes % 60
    return if (rem == 0) "$hours 小时" else "$hours 小时 $rem 分"
}

fun formatClock(seconds: Long): String {
    val total = (if (seconds < 0) 0 else seconds).toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatRemaining(positionMs: Long, durationMs: Long): String {
    val remain = ((durationMs - positionMs).coerceAtLeast(0L)) / 1000L
    return "-${formatClock(remain)}"
}

fun formatSpeed(value: Float): String {
    val rounded = (value * 10f).roundToInt() / 10f
    return if (rounded == rounded.toInt().toFloat()) "${rounded.toInt()}×" else "${rounded}×"
}
