package com.myt.cover.ui





import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap

import androidx.compose.foundation.interaction.PressInteraction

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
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
import com.myt.cover.feature.ui.trackRootPosition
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

    // —— 深色画布 / 遮罩 / 浮层：从各页面收口到语义 token，避免散落裸色值 ——
    /** 工具/库页墨色画布：顶部 / 中段 / 底部统一落 ScrimBackdrop。 */
    val InkTop = Color(0xFF10151B)
    val InkMid = Color(0xFF0B0F14)
    /** 墨色画布顶部微光（白 8% 冷调）。 */
    val InkGlow = Color(0x14E8EEF6)
    /** 底部 Sheet 的深纱渐变上沿 / 下沿。 */
    val SheetScrimTop = Color(0x8004080C)
    val SheetScrimBottom = Color(0xA804080C)
    /** Sheet 无快照 / 玻璃关闭时的实底；Dim 为玻璃采样降级兜底。 */
    val SheetFallback = Color(0xFF10161C)
    val SheetFallbackDim = Color(0xFF0E141A)
    /** 直播红点描边（压在封面上隔离底色）。 */
    val LiveRing = Color(0xFF0B1219)
    /** 底栏玻璃底 / 选中标签胶囊（纯黑叠加）。 */
    val DockGlassFill = Color(0x5C000000)
    val DockTabPill = Color(0x61000000)
    /** 展开面板浮层底与抬升卡片底。 */
    val PanelRaised = Color(0xF21A2229)
    val CardRaised = Color(0xFF141B22)
    /** 盖在封面/图片上的小标签深底。 */
    val ChipScrim = Color(0xCC0B1016)
    /** 实时识别错误色（比 Danger 更柔和的砖红，暗底对比 ≥ 4.5:1）。 */
    val DangerSoft = Color(0xFFC96363)
    /** 半透明浮层底（实时识别字幕条 / 直播信息条）。 */
    val OverlayPanel = Color(0xCC10171E)
    val OverlayPanelFaint = Color(0x6610171E)
    /** Accent 实底上的墨色图标/文字。 */
    val OnAccent = Color(0xFF101418)
    /** 阅读器底部进度条压暗渐变。 */
    val ReaderScrimMid = Color(0xE00A0F18)
    val ReaderScrimBottom = Color(0xF70A0F18)
    /** 搜索分组标题冷灰蓝。 */
    val SectionLabel = Color(0xFF8FA3B4)
    /** 详情页头图压暗渐变上沿 / 中段。 */
    val ShowScrimTop = Color(0x7304080C)
    val ShowScrimFade = Color(0x1F04080C)
    /** 播客墙顶栏遮罩渐变上沿 / 中段，与分段条底。 */
    val WallScrimTop = Color(0xF20B0D11)
    val WallScrimMid = Color(0xE00B0D11)
    val WallSegScrim = Color(0xD90E1116)
}

/**
 * 统一间距节奏：行内 12 / 页面边距与卡片内 20 / 区块间 28。
 * 只收口反复出现的三档主间距；2–10dp 的视觉微调（图标与文字基线、细缝）仍保留字面量，避免把微调抬成主间距。
 */
object Space {
    val S = 12.dp
    val M = 20.dp
    val L = 28.dp
}

/** 统一圆角节奏：微标 4 / 微件 8 / 标签 10 / 瓦片 12 / 控件 14 / 卡片 20 / 面板 24 / 胶囊全圆。 */
object Radius {
    val Micro = 4.dp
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
    /** 大号指标数字（我的页本月收听）。 */
    val Metric = 48.sp
    /** 统计页主指标数字。 */
    val Stat = 40.sp
    val DisplaySize = 32.sp
    val DisplayTracking = (-1.1).sp
    /** 详情页封面主标题。 */
    val DisplaySmall = 28.sp
    val PageTitleSize = 32.sp
    val PageTitleTracking = (-1.1).sp
    val Headline = 24.sp
    /** 区块标题 / 播放器曲目标题。 */
    val Title = 20.sp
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
    Play, Pause, Back, ChevronDown, ChevronRight, Close, Search, Sliders, Person, Grid,
    Share, Star, StarFilled, List, Check, Book, Speed, Sleep, Back15, SkipPrev, SkipNext,
    Download, DownloadCircle, Plus, More, Refresh, Radio, Music, Chart, Folder, Plug, Info, Mic, Clock,
    QueueAdd,
    // M5：为「收件箱 / 笔记 / 书签 / 摘录 / 主题外观 / 设置」补齐独立语义图标，避免一个 glyph 多用。
    Inbox, Note, Bookmark, Quote, Palette, Gear, Calendar,
}

@Composable
fun MpIcon(
    kind: MpIconKind,
    modifier: Modifier = Modifier,
    tint: Color = Tokens.T1,
) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        if (s <= 0f) return@Canvas
        val stroke = 1.9f
        val cap = StrokeCap.Round
        val join = StrokeJoin.Round
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float = stroke) {
            drawLine(tint, Offset(x1, y1), Offset(x2, y2), strokeWidth = width, cap = cap)
        }
        fun strokePath(path: Path) {
            drawPath(path, tint, style = Stroke(width = stroke, cap = cap, join = join))
        }
        // 图标统一在 24×24 单位坐标系构建：Path/三角函数结果按 (kind, part) 缓存复用，
        // 每帧只做一次画布缩放 + 描边，不再在 draw 过程中反复 new Path / cos / sin。
        scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
            when (kind) {
                MpIconKind.Play -> {
                    drawPath(iconPath(kind, 0) {
                        moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close()
                    }, tint)
                }
                MpIconKind.Pause -> {
                    drawRoundRect(tint, Offset(6.5f, 5f), Size(4f, 14f), CornerRadius(1.4f))
                    drawRoundRect(tint, Offset(13.5f, 5f), Size(4f, 14f), CornerRadius(1.4f))
                }
                MpIconKind.Back -> {
                    strokePath(iconPath(kind, 0) {
                        moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f)
                    })
                }
                MpIconKind.ChevronDown -> {
                    strokePath(iconPath(kind, 0) {
                        moveTo(5f, 9f); lineTo(12f, 16f); lineTo(19f, 9f)
                    })
                }
                MpIconKind.ChevronRight -> {
                    strokePath(iconPath(kind, 0) {
                        moveTo(9f, 5f); lineTo(16f, 12f); lineTo(9f, 19f)
                    })
                }
                MpIconKind.Close -> {
                    line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f)
                }
                MpIconKind.Search -> {
                    drawCircle(tint, 6.5f, Offset(10.5f, 10.5f), style = Stroke(stroke))
                    line(15.5f, 15.5f, 20f, 20f)
                }
                MpIconKind.Sliders -> {
                    line(4f, 7f, 20f, 7f); line(4f, 12f, 20f, 12f); line(4f, 17f, 20f, 17f)
                    drawCircle(Tokens.DefaultDeep, 2.7f, Offset(9f, 7f))
                    drawCircle(tint, 2.1f, Offset(9f, 7f))
                    drawCircle(Tokens.DefaultDeep, 2.7f, Offset(15f, 12f))
                    drawCircle(tint, 2.1f, Offset(15f, 12f))
                    drawCircle(Tokens.DefaultDeep, 2.7f, Offset(8f, 17f))
                    drawCircle(tint, 2.1f, Offset(8f, 17f))
                }
                MpIconKind.Person -> {
                    drawCircle(tint, 3.4f, Offset(12f, 8f), style = Stroke(stroke))
                    strokePath(iconPath(kind, 0) {
                        moveTo(5f, 20f)
                        cubicTo(5f, 15.8f, 8.2f, 14f, 12f, 14f)
                        cubicTo(15.8f, 14f, 19f, 15.8f, 19f, 20f)
                    })
                }
                MpIconKind.Grid -> {
                    val r = CornerRadius(1.6f)
                    val sz = Size(6.2f, 6.2f)
                    drawRoundRect(tint, Offset(4f, 4f), sz, r, style = Stroke(stroke))
                    drawRoundRect(tint, Offset(13.8f, 4f), sz, r, style = Stroke(stroke))
                    drawRoundRect(tint, Offset(4f, 13.8f), sz, r, style = Stroke(stroke))
                    drawRoundRect(tint, Offset(13.8f, 13.8f), sz, r, style = Stroke(stroke))
                }
                MpIconKind.Share -> {
                    line(12f, 15f, 12f, 4f)
                    strokePath(iconPath(kind, 0) { moveTo(8f, 8f); lineTo(12f, 4f); lineTo(16f, 8f) })
                    strokePath(iconPath(kind, 1) {
                        moveTo(5f, 13f); lineTo(5f, 19.5f); lineTo(19f, 19.5f); lineTo(19f, 13f)
                    })
                }
                MpIconKind.Star, MpIconKind.StarFilled -> {
                    val p = iconPath(kind, 0) {
                        val cx = 12f; val cy = 12.4f
                        val outer = 8.8f; val inner = 3.9f
                        for (i in 0 until 10) {
                            val angle = (-90.0 + i * 36.0) * PI / 180.0
                            val r = if (i % 2 == 0) outer else inner
                            val x = (cx + r * cos(angle)).toFloat()
                            val y = (cy + r * sin(angle)).toFloat()
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                        close()
                    }
                    if (kind == MpIconKind.StarFilled) drawPath(p, tint) else strokePath(p)
                }
                MpIconKind.List -> {
                    line(8f, 6.5f, 20f, 6.5f); line(8f, 12f, 20f, 12f); line(8f, 17.5f, 20f, 17.5f)
                    drawCircle(tint, 1.35f, Offset(4.6f, 6.5f))
                    drawCircle(tint, 1.35f, Offset(4.6f, 12f))
                    drawCircle(tint, 1.35f, Offset(4.6f, 17.5f))
                }
                MpIconKind.Check -> {
                    strokePath(iconPath(kind, 0) {
                        moveTo(5f, 12.2f); lineTo(10f, 17.2f); lineTo(19f, 7f)
                    })
                }
                MpIconKind.Book -> {
                    strokePath(iconPath(kind, 0) {
                        moveTo(12f, 6.3f)
                        cubicTo(9.2f, 4.8f, 6.2f, 5.2f, 4f, 6.2f)
                        lineTo(4f, 19f)
                        cubicTo(6.4f, 18f, 9.2f, 18f, 12f, 19.5f)
                        cubicTo(14.8f, 18f, 17.6f, 18f, 20f, 19f)
                        lineTo(20f, 6.2f)
                        cubicTo(17.8f, 5.2f, 14.8f, 4.8f, 12f, 6.3f)
                        close()
                    })
                    line(12f, 6.3f, 12f, 19.5f)
                }
                MpIconKind.Speed -> {
                    drawArc(
                        color = tint,
                        startAngle = 150f,
                        sweepAngle = 240f,
                        useCenter = false,
                        topLeft = Offset(4f, 5f),
                        size = Size(16f, 16f),
                        style = Stroke(width = stroke, cap = cap),
                    )
                    line(12f, 13.5f, 16.5f, 8.5f)
                    drawCircle(tint, 1.6f, Offset(12f, 13.5f))
                }
                MpIconKind.Sleep -> {
                    strokePath(iconPath(kind, 0) {
                        moveTo(19.5f, 14.8f)
                        cubicTo(17.2f, 16.3f, 14.1f, 16.2f, 11.7f, 14.3f)
                        cubicTo(9.4f, 12.5f, 8.5f, 9.7f, 9.1f, 7.1f)
                        cubicTo(6.0f, 8.3f, 4.2f, 11.5f, 5.0f, 14.8f)
                        cubicTo(5.9f, 18.5f, 9.4f, 20.4f, 13.0f, 19.9f)
                        cubicTo(15.7f, 19.5f, 18.1f, 17.7f, 19.5f, 14.8f)
                        close()
                    })
                }
                MpIconKind.Back15 -> {
                    drawArc(
                        color = tint,
                        startAngle = -90f,
                        sweepAngle = -220f,
                        useCenter = false,
                        topLeft = Offset(4.8f, 4.8f),
                        size = Size(14.4f, 14.4f),
                        style = Stroke(width = stroke, cap = cap),
                    )
                    line(12.2f, 3.4f, 12.2f, 6.6f)
                    line(12.2f, 6.6f, 9f, 6.6f)
                }
                MpIconKind.SkipPrev -> {
                    drawRoundRect(tint, Offset(5f, 5f), Size(2.4f, 14f), CornerRadius(1.1f))
                    drawPath(iconPath(kind, 0) {
                        moveTo(18.5f, 5f); lineTo(9.5f, 12f); lineTo(18.5f, 19f); close()
                    }, tint)
                }
                MpIconKind.SkipNext -> {
                    drawRoundRect(tint, Offset(16.6f, 5f), Size(2.4f, 14f), CornerRadius(1.1f))
                    drawPath(iconPath(kind, 0) {
                        moveTo(5.5f, 5f); lineTo(14.5f, 12f); lineTo(5.5f, 19f); close()
                    }, tint)
                }
                MpIconKind.Download -> {
                    line(12f, 4f, 12f, 15f)
                    strokePath(iconPath(kind, 0) { moveTo(8f, 11f); lineTo(12f, 15f); lineTo(16f, 11f) })
                    line(5f, 19.5f, 19f, 19.5f)
                }
                MpIconKind.DownloadCircle -> {
                    // 原型 i-download：圆圈 + 向下箭头 + 托盘横线
                    drawCircle(tint, 8.2f, Offset(12f, 12f), style = Stroke(stroke))
                    line(12f, 7.5f, 12f, 14.6f)
                    strokePath(iconPath(kind, 0) { moveTo(8.8f, 11.8f); lineTo(12f, 15f); lineTo(15.2f, 11.8f) })
                    line(8.7f, 17.4f, 15.3f, 17.4f)
                }
                MpIconKind.QueueAdd -> {
                    // 原型 i-queue：三行列表 + 右侧播放三角
                    line(4f, 7.5f, 13f, 7.5f)
                    line(4f, 12f, 13f, 12f)
                    line(4f, 16.5f, 10f, 16.5f)
                    drawPath(iconPath(kind, 0) {
                        moveTo(17f, 8.8f); lineTo(17f, 15.8f); lineTo(22f, 12.3f); close()
                    }, tint)
                }
                MpIconKind.Plus -> {
                    line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f)
                }
                MpIconKind.More -> {
                    drawCircle(tint, 1.6f, Offset(5f, 12f))
                    drawCircle(tint, 1.6f, Offset(12f, 12f))
                    drawCircle(tint, 1.6f, Offset(19f, 12f))
                }
                MpIconKind.Refresh -> {
                    drawArc(
                        color = tint,
                        startAngle = -50f,
                        sweepAngle = 290f,
                        useCenter = false,
                        topLeft = Offset(5f, 5f),
                        size = Size(14f, 14f),
                        style = Stroke(width = stroke, cap = cap),
                    )
                    strokePath(iconPath(kind, 0) {
                        moveTo(18.2f, 4.6f); lineTo(18.6f, 9.6f); lineTo(13.8f, 8.2f)
                    })
                }
                MpIconKind.Radio -> {
                    drawRoundRect(tint, Offset(3.5f, 8.5f), Size(17f, 11.5f), CornerRadius(2.4f), style = Stroke(stroke))
                    line(6.5f, 8.5f, 16.5f, 4.2f)
                    drawCircle(tint, 2.6f, Offset(9f, 14.2f), style = Stroke(stroke))
                    line(14f, 12.8f, 17.5f, 12.8f)
                    line(14f, 16f, 17.5f, 16f)
                }
                MpIconKind.Music -> {
                    drawCircle(tint, 2.3f, Offset(7.5f, 17.2f))
                    drawCircle(tint, 2.3f, Offset(16.5f, 15.8f))
                    line(9.8f, 17.2f, 9.8f, 8.2f)
                    line(18.8f, 15.8f, 18.8f, 6.8f)
                    line(9.8f, 8.2f, 18.8f, 6.8f)
                    line(9.8f, 11.4f, 18.8f, 10f)
                }
                MpIconKind.Chart -> {
                    line(5f, 19.5f, 19.5f, 19.5f)
                    drawRoundRect(tint, Offset(6.5f, 12f), Size(2.6f, 7.5f), CornerRadius(1f))
                    drawRoundRect(tint, Offset(10.8f, 6.5f), Size(2.6f, 13f), CornerRadius(1f))
                    drawRoundRect(tint, Offset(15f, 9.5f), Size(2.6f, 10f), CornerRadius(1f))
                }
                MpIconKind.Folder -> {
                    strokePath(iconPath(kind, 0) {
                        moveTo(3.5f, 7f)
                        lineTo(9.5f, 7f)
                        lineTo(11.5f, 9.5f)
                        lineTo(20.5f, 9.5f)
                        lineTo(20.5f, 19f)
                        lineTo(3.5f, 19f)
                        close()
                    })
                }
                MpIconKind.Plug -> {
                    line(8f, 3.8f, 8f, 8.8f)
                    line(16f, 3.8f, 16f, 8.8f)
                    strokePath(iconPath(kind, 0) {
                        moveTo(5.2f, 8.6f)
                        lineTo(18.8f, 8.6f)
                        lineTo(18.8f, 11f)
                        cubicTo(18.8f, 14.8f, 15.6f, 16.8f, 12f, 16.8f)
                        cubicTo(8.4f, 16.8f, 5.2f, 14.8f, 5.2f, 11f)
                        close()
                    })
                    line(12f, 17.8f, 12f, 20.8f)
                }
                MpIconKind.Info -> {
                    drawCircle(tint, 8.6f, Offset(12f, 12f), style = Stroke(stroke))
                    line(12f, 11f, 12f, 16.5f)
                    drawCircle(tint, 1.1f, Offset(12f, 7.6f))
                }
                MpIconKind.Clock -> {
                    drawCircle(tint, 8.4f, Offset(12f, 12f), style = Stroke(stroke))
                    line(12f, 7.4f, 12f, 12f)
                    line(12f, 12f, 15.6f, 14.1f)
                }
                MpIconKind.Calendar -> {
                    // 月历：圆角框 + 两枚挂环 + 顶部分隔 + 中心日期点
                    drawRoundRect(tint, Offset(3.6f, 5f), Size(16.8f, 15.4f), CornerRadius(3f), style = Stroke(stroke))
                    line(7.8f, 3.2f, 7.8f, 6.6f)
                    line(16.2f, 3.2f, 16.2f, 6.6f)
                    line(3.6f, 9.4f, 20.4f, 9.4f)
                    drawCircle(tint, 1.15f, Offset(12f, 14.8f))
                }
                MpIconKind.Mic -> {
                    strokePath(iconPath(kind, 0) {
                        moveTo(9f, 6.2f)
                        cubicTo(9f, 3.4f, 15f, 3.4f, 15f, 6.2f)
                        lineTo(15f, 11.6f)
                        cubicTo(15f, 14.4f, 9f, 14.4f, 9f, 11.6f)
                        close()
                    })
                    strokePath(iconPath(kind, 1) {
                        moveTo(5.8f, 11f)
                        cubicTo(5.8f, 19.2f, 18.2f, 19.2f, 18.2f, 11f)
                    })
                    line(12f, 17.6f, 12f, 21f)
                    line(8.8f, 21f, 15.2f, 21f)
                }
                MpIconKind.Inbox -> {
                    // 收件托盘：上窄下宽的盒体 + 中间凹槽
                    strokePath(iconPath(kind, 0) {
                        moveTo(4f, 13f)
                        lineTo(7f, 5.5f)
                        lineTo(17f, 5.5f)
                        lineTo(20f, 13f)
                        lineTo(20f, 19f)
                        lineTo(4f, 19f)
                        close()
                    })
                    strokePath(iconPath(kind, 1) {
                        moveTo(4f, 13f)
                        lineTo(9f, 13f)
                        lineTo(10.4f, 15.4f)
                        lineTo(13.6f, 15.4f)
                        lineTo(15f, 13f)
                        lineTo(20f, 13f)
                    })
                }
                MpIconKind.Note -> {
                    strokePath(iconPath(kind, 0) {
                        moveTo(6f, 4f)
                        lineTo(14f, 4f)
                        lineTo(18f, 8f)
                        lineTo(18f, 20f)
                        lineTo(6f, 20f)
                        close()
                    })
                    line(14f, 4f, 14f, 8f); line(14f, 8f, 18f, 8f)
                    line(9f, 12.5f, 15f, 12.5f); line(9f, 16.2f, 13f, 16.2f)
                }
                MpIconKind.Bookmark -> {
                    strokePath(iconPath(kind, 0) {
                        moveTo(7f, 4.5f)
                        lineTo(17f, 4.5f)
                        lineTo(17f, 20f)
                        lineTo(12f, 16f)
                        lineTo(7f, 20f)
                        close()
                    })
                }
                MpIconKind.Quote -> {
                    // 两个粗引号
                    line(8f, 16.5f, 10.6f, 8f, width = 3.2f)
                    line(15.6f, 16.5f, 18.2f, 8f, width = 3.2f)
                    drawCircle(tint, 1.8f, Offset(7.6f, 16.8f))
                    drawCircle(tint, 1.8f, Offset(15.2f, 16.8f))
                }
                MpIconKind.Palette -> {
                    drawCircle(tint, 8.6f, Offset(12f, 12f), style = Stroke(stroke))
                    drawCircle(tint, 1.5f, Offset(8.6f, 9.6f))
                    drawCircle(tint, 1.5f, Offset(12.4f, 7.8f))
                    drawCircle(tint, 1.5f, Offset(16f, 10.4f))
                    drawCircle(tint, 2.0f, Offset(9.4f, 15.2f), style = Stroke(1.6f))
                }
                MpIconKind.Gear -> {
                    drawCircle(tint, 3.0f, Offset(12f, 12f), style = Stroke(stroke))
                    drawCircle(tint, 6.0f, Offset(12f, 12f), style = Stroke(stroke))
                    for (i in 0 until 8) {
                        val a = i * PI / 4.0
                        val c = cos(a).toFloat(); val sn = sin(a).toFloat()
                        drawLine(
                            tint,
                            Offset(12f + c * 7.6f, 12f + sn * 7.6f),
                            Offset(12f + c * 9.4f, 12f + sn * 9.4f),
                            strokeWidth = 2.4f,
                            cap = cap,
                        )
                    }
                }
            }
        }
    }
}

/** 24×24 单位坐标系下的矢量图标 Path 缓存：每个 (kind, part) 首次绘制时构建一次，之后跨帧/跨实例复用。 */
private val mpIconPathCache = arrayOfNulls<Path>(MpIconKind.entries.size * 4)

private fun iconPath(kind: MpIconKind, part: Int, build: Path.() -> Unit): Path {
    val index = kind.ordinal * 4 + part
    mpIconPathCache[index]?.let { return it }
    val path = Path().apply(build)
    mpIconPathCache[index] = path
    return path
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
    val tint by animateColorAsState(baseTint, tween(Motion.TINT, easing = Motion.Std), label = "tintTop")
    val deep by animateColorAsState(baseDeep, tween(Motion.TINT, easing = Motion.Std), label = "tintDeep")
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
    monoSize: TextUnit = TypeScale.SectionTitle,
) {
    val repo = LocalCoverLoader.current
    // 外部曲目/节目会复用 show.id 但更换封面地址（例如同一歌手的下一首歌）：
    // produceState 在 key 变化时只重启 producer、保留旧 state，直接 if (value == null) 会永远停在旧封面。
    // 把 key 一起放进 state 并在 producer 首帧同步切到新 key 的缓存值，避免旧图残留与错配。
    val coverKey = "${show.id}|${show.imageUrl}"
    val cover by produceState<Pair<String, ImageBitmap?>>(
        initialValue = coverKey to repo.peek(show),
        key1 = coverKey,
    ) {
        val cached = repo.peek(show)
        value = coverKey to cached
        if (cached == null) {
            val loaded = repo.load(show)
            if (loaded != null) value = coverKey to loaded
        }
    }
    val bitmap = cover.takeIf { it.first == coverKey }?.second
    val placeholderBrush = remember(show.c1Color, show.c2Color) {
        Brush.linearGradient(listOf(show.c1Color, show.c2Color))
    }
    val sheenBrush = remember {
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.06f), Color.Black.copy(alpha = 0.10f))
        )
    }
    val bitmapAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = if (Motion.enabled()) tween(Motion.BASE, easing = Motion.Decel) else snap(),
        label = "coverFadeIn",
    )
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
                modifier = Modifier.matchParentSize().graphicsLayer { alpha = bitmapAlpha },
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

/**
 * 圆形图标按钮。尺寸只取四档（design-audit.py 守门，不新增中间档）：
 * 36 二级页顶栏（返回/搜索/更多/关闭） / 38 一级页·浮层·行内（默认） / 46 电台播放页两侧副操作 / 50 Dock 主圆钮。
 * 触控热区由 minimumInteractiveComponentSize() 兜底到 ≥48dp。
 */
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
    val glassQuality = LocalGlassQuality.current
    val effectiveGlass = resolveGlassQuality(glassQuality)
    val backdropHost = LocalGlassBackdrop.current
    var rootPos by remember { mutableStateOf(Offset.Zero) }
    // Motion 3.0 S1：按压进度仅通过 interactions 流驱动 Animatable，并直接把 State 交给玻璃表面 AGSL press uniform；
    // 组合期不读动画值 → 按压 0 重组（旧实现 pressed/glassPress 都在组合期读值，按压期间逐帧重组）。
    val glassPress = remember { Animatable(0f) }
    // 把 Animatable 暴露成 State 交给 AGSL press uniform：消费方在绘制阶段读值，按压期间 0 重组。
    val glassPressState = remember(glassPress) {
        object : State<Float> {
            override val value: Float get() = glassPress.value
        }
    }
    val motionOn = Motion.enabled()
    LaunchedEffect(pressSource, motionOn) {
        if (!motionOn) {
            glassPress.snapTo(0f)
            return@LaunchedEffect
        }
        pressSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> glassPress.animateTo(1f, tween(Motion.FAST, easing = Motion.Std))
                is PressInteraction.Release, is PressInteraction.Cancel ->
                    glassPress.animateTo(0f, tween(Motion.FAST, easing = Motion.Std))
            }
        }
    }
    val clickModifier = if (onLongClick != null) {
        Modifier.cleanCombinedClick(
            role = Role.Button,
            highlight = 0f,
            onClick = onClick,
            onLongClick = onLongClick,
            interactionSource = pressSource,
        )
    } else {
        Modifier.cleanClick(
            role = Role.Button,
            highlight = 0f,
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
            press = glassPressState,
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
                    Modifier.trackRootPosition { rootPos = it }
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
