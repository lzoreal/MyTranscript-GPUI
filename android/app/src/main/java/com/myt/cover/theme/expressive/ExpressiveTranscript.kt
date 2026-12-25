package com.myt.cover.theme.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.Text
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIconKind

/**
 * 字幕 / 文字稿：
 * - 普通：顶栏（返回 / 语言段控 EN·简中 / 展开）+ 当前句放大 + 底部迷你胶囊；
 * - 全屏专注：隐去顶栏与迷你胶囊，当前句 31sp 居中，邻句 30% 透明 + 3.4dp 模糊，上下渐隐，右上玻璃退出钮；
 * - 背景 [ExAmbient] 随低音包络 [bass] 呼吸；
 * - 简中模式每句追加译文与拼音音译（字段为空时该行自动省略）。
 */
@Composable
fun ExTranscriptView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    bass: State<Float>,
    modifier: Modifier = Modifier,
) {
    if (state.trFocus) {
        ExTranscriptFocus(state, send, bass, modifier)
    } else {
        ExTranscriptNormal(state, send, bass, modifier)
    }
}

@Composable
private fun ExTranscriptNormal(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    bass: State<Float>,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val listState = rememberLazyListState()
    val lines = state.transcript
    val current = state.currentLine
    Box(modifier.fillMaxSize()) {
        ExAmbient(ExAmbientMode.Transcript, Modifier.matchParentSize(), bass = bass)
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TranscriptHeader(state, send)
            // 实时识别开启（对齐真壳 .live-on）：隐藏原文字稿，只显示识别条与本次识别行。
            if (state.live.here(state.nowPlayingId)) {
                ExLiveAsrBar(state, send, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
                ExLiveTranscript(state, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp))
            } else {
                // 查词模式（对应经典顶部模式条）：开时正文改点词释义，关时分一块「查词」胶囊作入口。
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp).padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExChip(
                        text = if (state.trLookup) "退出查词" else "查词",
                        onClick = { send(ExIntent.SetTrLookup(!state.trLookup)) },
                        selected = state.trLookup,
                        height = 32.dp,
                        horizontalPadding = 12.dp,
                    )
                    if (state.trLookup) {
                        ExText("点单词查词", size = 12.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
                    }
                }
                TranscriptLines(
                    state = state,
                    send = send,
                    listState = listState,
                    lines = lines,
                    current = current,
                    focus = false,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 96.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    lookup = state.trLookup,
                    onWordTap = { line, word ->
                        state.nowPlayingId?.let { id ->
                            send(ExIntent.WordTap(word, id, line.en, line.zh, line.startSec))
                        }
                    },
                )
            }
        }
        // 迷你胶囊悬浮在文字稿底部（专注时隐藏）。
        ExMiniBar(
            state = state,
            send = send,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun TranscriptHeader(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val ep = state.nowPlaying
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ExIconButton(
            icon = MpIconKind.Back,
            contentDescription = "返回正在播放",
            onClick = { send(ExIntent.CloseTranscript) },
            size = 42.dp,
            iconSize = 20.dp,
        )
        Column(Modifier.weight(1f).padding(start = 2.dp)) {
            ExText("字幕与文字稿", size = 10.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant, letterSpacing = 0.8.sp)
            ExText(ep?.show?.name.orEmpty(), size = 12.5.sp, weight = FontWeight.SemiBold, maxLines = 1)
        }
        ExSegment(
            options = ExTrLang.entries,
            selected = state.trLang,
            onSelect = { send(ExIntent.SetTrLang(it)) },
            label = { it.label },
            modifier = Modifier.width(106.dp),
            trackHeight = 38.dp,
            contentDescription = "字幕语言",
        )
        ExGlyphButton(
            glyph = ExGlyphKind.Expand,
            contentDescription = "全屏专注",
            onClick = { send(ExIntent.SetTrFocus(true)) },
            size = 42.dp,
            iconSize = 20.dp,
        )
    }
}

@Composable
private fun ExTranscriptFocus(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    bass: State<Float>,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val listState = rememberLazyListState()
    val lines = state.transcript
    val current = state.currentLine
    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewport = maxHeight
        val pad = viewport * 0.44f
        ExAmbient(ExAmbientMode.TranscriptFocus, Modifier.matchParentSize(), bass = bass)
        TranscriptLines(
            state = state,
            send = send,
            listState = listState,
            lines = lines,
            current = current,
            focus = true,
            contentPadding = PaddingValues(start = 26.dp, end = 26.dp, top = pad, bottom = pad),
            modifier = Modifier.fillMaxSize(),
        )
        // 上 / 下渐隐（让居中句两侧自然沉入背景）。
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(132.dp).statusBarsPadding()
                .background(Brush.verticalGradient(listOf(p.surface.copy(alpha = 0.92f), Color.Transparent)))
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(150.dp).navigationBarsPadding()
                .background(Brush.verticalGradient(listOf(Color.Transparent, p.surface.copy(alpha = 0.94f))))
        )
        ExIconButton(
            icon = MpIconKind.ChevronDown,
            contentDescription = "退出专注",
            onClick = { send(ExIntent.SetTrFocus(false)) },
            size = 48.dp,
            iconSize = 22.dp,
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 14.dp, end = 16.dp),
        )
    }
}

@Composable
private fun TranscriptLines(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    listState: LazyListState,
    lines: List<ExTranscriptLine>,
    current: Int,
    focus: Boolean,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    lookup: Boolean = false,
    onWordTap: (ExTranscriptLine, String) -> Unit = { _, _ -> },
) {
    val p = exPalette()
    // 自动居中：当前句变化 / 切换专注 / 切换语言 时把当前句滚到视口中心。
    // 书签「回到原文那一句」带定位秒数进入时，优先滚到目标行一次（与自动居中合并成单个滚动，避免并发滚动）；
    // 之后照常跟随播放位置；换集后重新生效。
    val latestCurrent by rememberUpdatedState(current)
    val jumpSec = state.trJumpSec
    var handledJump by remember(state.nowPlayingId) { mutableStateOf<Double?>(null) }
    LaunchedEffect(lines.size, latestCurrent, focus, state.trLang, state.nowPlayingId, jumpSec) {
        if (lines.isEmpty()) return@LaunchedEffect
        val pending = jumpSec != null && handledJump != jumpSec
        val target = if (pending) {
            handledJump = jumpSec
            ExpressiveMapping.jumpLineIndex(lines, jumpSec!!)
        } else {
            latestCurrent
        }
        runCatching { centerItem(listState, target) }
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(if (focus) 30.dp else 18.dp),
    ) {
        if (lines.isEmpty()) {
            item(key = "empty") {
                ExText(
                    text = if (state.transcriptLoading) "正在加载文字稿…" else "暂无文字稿",
                    size = 14.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                )
            }
        }
        itemsIndexed(lines, key = { i, _ -> "line-$i" }) { i, line ->
            TranscriptLineItem(
                line = line,
                isCurrent = i == current,
                focus = focus,
                zhMode = state.trLang == ExTrLang.Zh,
                lookup = lookup && !focus,
                onClick = { send(ExIntent.Seek(line.startMs)) },
                onWordTap = { word -> onWordTap(line, word) },
            )
        }
    }
}

@Composable
private fun TranscriptLineItem(
    line: ExTranscriptLine,
    isCurrent: Boolean,
    focus: Boolean,
    zhMode: Boolean,
    onClick: () -> Unit,
    lookup: Boolean = false,
    onWordTap: (String) -> Unit = {},
) {
    val p = exPalette()
    val dim = !isCurrent
    val stateModifier = if (focus && dim) {
        Modifier.graphicsLayer {
            alpha = 0.30f
            scaleX = 0.94f
            scaleY = 0.94f
        }.blur(3.4.dp, BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }
    // 查词模式下整行不寻址：点按交给英文文本，按词发 WordTap。
    val clickModifier = if (lookup) {
        Modifier.fillMaxWidth()
    } else {
        Modifier.fillMaxWidth().exClick(onClick = onClick, pressScale = if (focus) 0.985f else 0.99f, highlight = 0f)
    }
    if (focus) {
        Column(Modifier.fillMaxWidth().then(clickModifier).then(stateModifier)) {
            ExText(
                text = line.en,
                size = 31.sp,
                weight = FontWeight.ExtraBold,
                maxLines = Int.MAX_VALUE,
                lineHeight = 39.sp,
                letterSpacing = (-0.5).sp,
                color = if (dim) p.onSurface else p.onSurface,
            )
            if (zhMode && line.zh.isNotEmpty()) {
                Spacer(Modifier.height(if (isCurrent) 14.dp else 8.dp))
                ExText(
                    text = line.zh,
                    size = 26.sp,
                    weight = FontWeight.Bold,
                    maxLines = Int.MAX_VALUE,
                    lineHeight = 34.sp,
                    letterSpacing = (-0.2).sp,
                    color = p.onSurface.copy(alpha = 0.94f),
                )
                if (line.ro.isNotEmpty()) {
                    Spacer(Modifier.height(7.dp))
                    ExText(
                        text = line.ro,
                        size = 15.5.sp,
                        weight = FontWeight.Medium,
                        maxLines = Int.MAX_VALUE,
                        lineHeight = 22.sp,
                        letterSpacing = 0.2.sp,
                        color = p.onSurfaceVariant,
                    )
                }
            }
        }
        return
    }
    // 普通模式：时间列 + 文本列；当前句放大加粗，邻句降调。
    Row(Modifier.fillMaxWidth().then(clickModifier).padding(vertical = 2.dp)) {
        ExText(
            text = ExFormat.clock(line.startMs),
            size = 11.sp,
            weight = FontWeight.SemiBold,
            color = p.onSurfaceFaint,
            modifier = Modifier.width(42.dp).padding(top = if (isCurrent) 6.dp else 3.dp),
        )
        Column(Modifier.weight(1f)) {
            if (!zhMode) {
                EnLineText(
                    text = line.en,
                    lookup = lookup,
                    onWordTap = onWordTap,
                    size = if (isCurrent) 23.sp else 14.5.sp,
                    weight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                    lineHeight = if (isCurrent) 29.sp else 20.sp,
                    letterSpacing = if (isCurrent) (-0.3).sp else 0.sp,
                    color = if (isCurrent) p.onSurface else p.onSurfaceVariant.copy(alpha = 0.74f),
                )
            } else {
                EnLineText(
                    text = line.en,
                    lookup = lookup,
                    onWordTap = onWordTap,
                    size = if (isCurrent) 20.sp else 13.sp,
                    weight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                    lineHeight = if (isCurrent) 26.sp else 18.sp,
                    letterSpacing = if (isCurrent) (-0.2).sp else 0.sp,
                    color = if (isCurrent) p.onSurface else p.onSurfaceVariant.copy(alpha = 0.72f),
                )
                if (line.zh.isNotEmpty()) {
                    Spacer(Modifier.height(if (isCurrent) 5.dp else 2.dp))
                    ExText(
                        text = line.zh,
                        size = if (isCurrent) 16.5.sp else 13.sp,
                        weight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = Int.MAX_VALUE,
                        lineHeight = if (isCurrent) 23.sp else 18.sp,
                        color = if (isCurrent) p.onSurface else p.onSurfaceVariant.copy(alpha = 0.86f),
                    )
                }
                if (line.ro.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    ExText(
                        text = line.ro,
                        size = if (isCurrent) 12.5.sp else 11.sp,
                        weight = FontWeight.Medium,
                        maxLines = Int.MAX_VALUE,
                        lineHeight = if (isCurrent) 18.sp else 16.sp,
                        letterSpacing = 0.2.sp,
                        color = p.onSurfaceFaint,
                    )
                }
            }
        }
    }
}

/**
 * 英文行文本：平时是省略号单段 [ExText]；查词模式改用带 `onTextLayout` 的 Text + 点按手势，
 * 把触点映射到字符下标再由 [ExpressiveMapping.wordAt] 取出单词（与经典查词同口径）。
 */
@Composable
private fun EnLineText(
    text: String,
    lookup: Boolean,
    onWordTap: (String) -> Unit,
    color: Color,
    size: TextUnit,
    weight: FontWeight,
    lineHeight: TextUnit,
    letterSpacing: TextUnit,
) {
    if (!lookup) {
        ExText(
            text = text,
            size = size,
            weight = weight,
            maxLines = Int.MAX_VALUE,
            lineHeight = lineHeight,
            letterSpacing = letterSpacing,
            color = color,
        )
        return
    }
    val latestTap by rememberUpdatedState(onWordTap)
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = text,
        color = color,
        fontSize = size,
        fontWeight = weight,
        lineHeight = lineHeight,
        letterSpacing = letterSpacing,
        onTextLayout = { layout = it },
        modifier = Modifier.fillMaxWidth().pointerInput(text) {
            detectTapGestures { pos ->
                val idx = layout?.getOffsetForPosition(pos) ?: return@detectTapGestures
                ExpressiveMapping.wordAt(text, idx)?.let(latestTap)
            }
        },
    )
}

/** 把 [index] 这一行滚到视口垂直中心：先定位到该行，量出真实行高后再补偏移。 */
private suspend fun centerItem(state: LazyListState, index: Int) {
    state.animateScrollToItem(index)
    withFrameNanos { }
    val info = state.layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val target = (info.viewportSize.height - item.size) / 2f - item.offset
    if (kotlin.math.abs(target) > 1f) {
        state.animateScrollBy(target)
    }
}