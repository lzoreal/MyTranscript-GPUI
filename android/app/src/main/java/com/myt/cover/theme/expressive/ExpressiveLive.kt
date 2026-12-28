package com.myt.cover.theme.expressive

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import kotlin.math.roundToInt

/**
 * 实时识别（对应经典 ui/LiveAsrUi 的 LiveAsrBar / LiveAsrTranscript）：
 * - [ExLiveAsrBar]：圆点（识别中主色 / 出错红）+ 最新文本单行 + 提前量标签（已暂停 / 跟随直播 / 已提前 N 秒）+
 *   复制 + 停止（错误态为「关闭」）+ 底部 3dp 进度条（错误态不显示）；
 * - [ExLiveTranscript]：逐行显示本次识别行，最新一行高亮并带 ▍ 光标，行数变化自动滚到底部；不写回文字稿；
 * - [ExPlayerLiveSection]：播放页内「实时识别」区（识别条 + 320dp 识别行面板），仅在识别会话属于当前集时渲染。
 * 沿用表现力主题的留白、字重与玻璃分层，不加装饰线。
 */
@Composable
fun ExLiveAsrBar(state: ExUiState, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val live = state.live
    if (!live.visible) return
    val p = exPalette()
    val errColor = exLiveErrColor(p)
    val motionOn = LocalExpressiveMotion.current
    val colorSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val dotColor by animateColorAsState(
        targetValue = if (live.err) errColor else p.primary,
        animationSpec = colorSpec,
        label = "liveDotColor",
    )
    val textColor by animateColorAsState(
        targetValue = if (live.err) errColor else p.onSurfaceVariant,
        animationSpec = colorSpec,
        label = "liveTextColor",
    )
    val badgeBg by animateColorAsState(
        targetValue = if (live.paused) p.onSurfaceVariant.copy(alpha = 0.10f) else p.primary.copy(alpha = 0.12f),
        animationSpec = colorSpec,
        label = "liveBadgeBg",
    )
    val badgeTint by animateColorAsState(
        targetValue = if (live.paused) p.onSurfaceVariant else p.primary,
        animationSpec = colorSpec,
        label = "liveBadgeTint",
    )
    val progress by animateFloatAsState(
        targetValue = live.progress.coerceIn(0f, 1f),
        animationSpec = if (motionOn) tween(Motion.FAST, easing = Motion.Linear) else snap(),
        label = "liveProgress",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .exGlass(RoundedCornerShape(18.dp), 18.dp)
            .semantics { contentDescription = "实时识别状态条" }
            .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (live.err) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                        .semantics { contentDescription = "实时识别出错" }
                )
            } else {
                ExLoadingDots(
                    tint = dotColor,
                    dotSize = 3.dp,
                    dotGap = 2.6.dp,
                    active = !live.paused,
                    modifier = Modifier.semantics { contentDescription = "实时识别中" },
                )
            }
            ExText(
                text = live.text.ifBlank { "实时识别中…" },
                size = 12.5.sp,
                weight = FontWeight.Medium,
                color = textColor,
                modifier = Modifier.weight(1f),
            )
            if (!live.err && (live.stream || live.leadSecs > 0)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(badgeBg)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                        .semantics {
                            contentDescription = when {
                                live.paused -> "直播已暂停，继续播放后会接着识别"
                                live.stream -> "直播流按播放进度实时识别，没有提前量"
                                else -> "识别进度已跑到播放前面多少秒（设置 → 实时字幕提前量）"
                            }
                        },
                ) {
                    ExText(
                        text = when {
                            live.paused -> "已暂停"
                            live.stream -> "跟随直播"
                            else -> "已提前 ${live.aheadSec.roundToInt()} 秒"
                        },
                        size = 11.sp,
                        weight = FontWeight.SemiBold,
                        color = badgeTint,
                    )
                }
            }
            if (!live.err) {
                ExLiveBarAction(
                    text = "复制",
                    color = p.onSurfaceVariant,
                    description = "复制本次实时识别的全部行（带时间戳）",
                ) { send(ExIntent.LiveCopy) }
            }
            ExLiveBarAction(
                text = if (live.err) "关闭" else "停止",
                color = p.primary,
                weight = FontWeight.SemiBold,
                description = if (live.stream) "停止本次实时识别" else "停止本次实时识别并恢复原文字稿",
            ) { send(ExIntent.LiveStop) }
        }
        if (!live.err) {
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier
                    .padding(end = 10.dp)
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(p.onSurface.copy(alpha = 0.10f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(3.dp)
                        .background(p.primary)
                )
            }
        }
    }
}

@Composable
private fun ExLiveBarAction(
    text: String,
    color: Color,
    description: String,
    weight: FontWeight = FontWeight.Medium,
    onClick: () -> Unit,
) {
    // 命中区 ≥44dp 高（与主题其它圆钮同口径），文字紧凑居中。
    Box(
        modifier = Modifier
            .height(44.dp)
            .widthIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .exClick(onClick = onClick, pressScale = 0.94f, highlight = 0.05f)
            .semantics { contentDescription = description }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        ExText(text = text, color = color, size = 12.5.sp, weight = weight)
    }
}

/** 实时识别视图：隐藏原文字稿，逐行显示本次识别行（最新一行高亮 + ▍ 光标，自动滚到底部）；不写回文字稿。 */
@Composable
fun ExLiveTranscript(state: ExUiState, modifier: Modifier = Modifier) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val live = state.live
    val lines = live.lines
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size, motionOn) {
        if (lines.isNotEmpty()) {
            runCatching {
                if (motionOn) listState.animateScrollToItem(lines.lastIndex) else listState.scrollToItem(lines.lastIndex)
            }
        }
    }
    Column(modifier = modifier.fillMaxSize()) {
        if (live.err && live.text.isNotBlank()) {
            ExText(
                text = live.text,
                color = exLiveErrColor(p),
                size = 12.5.sp,
                weight = FontWeight.Medium,
                lineHeight = 19.sp,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 8.dp),
            )
        }
        if (lines.isEmpty()) {
            val emptyModifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 20.dp)
            if (live.err) {
                ExStateText(
                    text = "本次会话没有识别出文字",
                    color = p.onSurfaceVariant,
                    size = 16.sp,
                    weight = FontWeight.Medium,
                    modifier = emptyModifier,
                )
            } else {
                ExThinkingText(
                    text = "实时识别中…",
                    color = p.onSurfaceVariant,
                    size = 16.sp,
                    weight = FontWeight.Medium,
                    dotSize = 9.dp,
                    dotGap = 9.dp,
                    modifier = emptyModifier,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
                    ExLiveRow(line = line, active = i == lines.lastIndex, accent = p.primary, modifier = exAnimateItem())
                }
            }
        }
    }
}

@Composable
private fun ExLiveRow(line: ExLiveLine, active: Boolean, accent: Color, modifier: Modifier = Modifier) {
    val p = exPalette()
    val spec = if (LocalExpressiveMotion.current) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val rowBg by animateColorAsState(
        targetValue = if (active) p.primary.copy(alpha = 0.06f) else Color.Transparent,
        animationSpec = spec,
        label = "liveRowBg",
    )
    val clockColor by animateColorAsState(
        targetValue = if (active) accent else p.onSurfaceFaint,
        animationSpec = spec,
        label = "liveRowClock",
    )
    val textColor by animateColorAsState(
        targetValue = if (active) p.onSurface else p.onSurfaceVariant.copy(alpha = 0.78f),
        animationSpec = spec,
        label = "liveRowText",
    )
    val sizeSpec = if (LocalExpressiveMotion.current) tween<Float>(Motion.CONTROL, easing = Motion.Std) else snap()
    val fontSize by animateFloatAsState(
        targetValue = if (active) 21f else 14.5f,
        animationSpec = sizeSpec,
        label = "liveRowFontSize",
    )
    val lineHeight by animateFloatAsState(
        targetValue = if (active) 27f else 21f,
        animationSpec = sizeSpec,
        label = "liveRowLineHeight",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .padding(vertical = 10.dp, horizontal = 10.dp)
            .semantics { selected = active },
        verticalAlignment = Alignment.Top,
    ) {
        ExText(
            text = line.clock,
            color = clockColor,
            size = 11.sp,
            weight = FontWeight.SemiBold,
            modifier = Modifier.width(42.dp).padding(top = if (active) 6.dp else 3.dp),
        )
        val display = buildAnnotatedString {
            append(line.text)
            if (active) {
                withStyle(SpanStyle(color = accent)) { append(" ▍") }
            }
        }
        Text(
            text = display,
            color = textColor,
            fontSize = fontSize.sp,
            lineHeight = lineHeight.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            fontFamily = ExFontFamily,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 播放页内实时识别区：只在识别会话属于当前这一集且识别中时渲染。 */
@Composable
fun ExPlayerLiveSection(state: ExUiState, send: (ExIntent) -> Unit, episodeId: String?, modifier: Modifier = Modifier) {
    if (!state.live.here(episodeId)) return
    val p = exPalette()
    Column(modifier = modifier.fillMaxWidth()) {
        ExText(
            text = "实时识别",
            size = 12.5.sp,
            weight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            color = p.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        ExLiveAsrBar(state, send)
        Spacer(Modifier.height(8.dp))
        ExLiveTranscript(
            state = state,
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
                .exGlass(RoundedCornerShape(22.dp), 22.dp)
                .padding(horizontal = 6.dp, vertical = 6.dp),
        )
    }
}

/** 实时识别错误色：按暗 / 亮主题取一组柔和的绯红，与主题其余色板同饱和度档位。 */
internal fun exLiveErrColor(p: ExpressivePalette): Color =
    if (p.dark) Color(0xFFE08B86) else Color(0xFFB0453F)
