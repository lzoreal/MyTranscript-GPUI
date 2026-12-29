package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIconKind
import kotlinx.coroutines.delay

private data class RadioLyricsPhase(
    val kind: Int,
    val message: String = "",
)

/**
 * 电台歌词页：直接复用播客文字稿页的版式与组件（[TranscriptLineItem] / [centerItem] / [ExAmbient]）。
 * - 普通模式：顶栏（返回 / 歌词 + 正在播曲目 / 全屏专注）+ 版本切换（换一版 / 搜歌词）+ 歌词行；
 *   当前行按「播放基准 + 歌词偏移」放大加粗，其余行降调，逐行居中跟随；
 * - 专注模式：与播客文字稿专注页一致，当前句居中、邻句 30% 透明 + 3.4dp 模糊、上下渐隐、右上退出钮；
 * - 加载 / 无在播歌曲 / 未匹配 / 无歌词 / 搜索无命中各态保留原有文案。
 * [sheetMode] 仅用于保留旧底部浮层入口（测试 / 预览）；正式入口走整页 [ExView.Transcript]。
 */
@Composable
internal fun ExRadioLyricsTranscript(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    bass: State<Float>?,
    modifier: Modifier = Modifier,
    sheetMode: Boolean = false,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val rp = state.radioPlayer
    val lyrics = state.radioLyrics
    val picked = lyrics.current
    val rawLines = picked?.lines.orEmpty()
    val synced = picked?.synced == true
    // 实时识别接管歌词页时，识别行与播客文字稿共用生词下划线与逐词查词；普通歌曲歌词不挂查词。
    val liveHere = state.live.on && rp != null && state.live.here(rp.mediaId)
    val vocabMarks = remember(state.vocab) { exVocabMarks(state.vocab) }
    val shownMarks = if (liveHere) vocabMarks else emptyMap()
    val wordTap: (ExTranscriptLine, String) -> Unit = { line, word ->
        (state.live.episodeId ?: rp?.mediaId)?.let { id ->
            send(ExIntent.WordTap(word, id, line.en, "", line.startSec))
        }
    }

    // 逐行时间轴：每 400ms 跟一次时钟；当前行按「播放基准 + 歌词偏移」定位（与播客文字稿同一套映射）。
    var tickMs by remember(picked) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(picked) {
        while (true) {
            delay(400)
            tickMs = System.currentTimeMillis()
        }
    }
    // 元数据未带观测时间（0）时也要按本曲首次展示时刻锁定基准，不能在每次 tick 重置回 0。
    val fallbackBase = remember(rp?.nowArtist, rp?.nowTitle) { System.currentTimeMillis() }
    val base = rp?.nowFetchedAt?.takeIf { it > 0L } ?: fallbackBase
    val posMs = if (rp != null) (tickMs - base).coerceAtLeast(0L) + rp.lyricsOffsetMs else 0L
    val active = if (synced && rawLines.isNotEmpty()) {
        // 直播流无法拿到歌曲已播秒数：位置早于首行时间戳时也先点亮首行，避免整页灰掉没有焦点。
        ExpressiveMapping.activeLyricIndex(rawLines, posMs).let { if (it < 0) 0 else it }
    } else -1
    val lines = remember(rawLines) {
        rawLines.map { ExTranscriptLine(startSec = it.timeMs / 1000.0, endSec = 0.0, en = it.text) }
    }
    val trackLine = listOf(rp?.nowTitle.orEmpty(), rp?.nowArtist.orEmpty())
        .filter { it.isNotBlank() }
        .joinToString(" · ")
        .ifBlank { rp?.station?.name.orEmpty() }

    if (state.trFocus && !sheetMode) {
        RadioLyricsFocus(
            state = state,
            send = send,
            bass = bass,
            lines = lines,
            active = active,
            synced = synced,
            lookup = liveHere,
            marks = shownMarks,
            onWordTap = wordTap,
            modifier = modifier,
        )
        return
    }

    val listState = rememberLazyListState()
    Box(modifier.fillMaxSize()) {
        ExAmbient(ExAmbientMode.Transcript, Modifier.matchParentSize(), bass = bass)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (sheetMode) Modifier else Modifier.statusBarsPadding())
        ) {
            // 顶栏：与播客文字稿 TranscriptHeader 同款结构（透明底图标键，渐变上不压深色圆块）。
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp).height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExIconButton(
                    icon = MpIconKind.Back,
                    contentDescription = if (sheetMode) "关闭歌词" else "返回电台播放器",
                    onClick = { send(if (sheetMode) ExIntent.CloseSheet else ExIntent.CloseTranscript) },
                    size = 44.dp,
                    iconSize = 20.dp,
                    glass = false,
                    tint = p.onSurface,
                )
                Column(Modifier.weight(1f).padding(start = 2.dp)) {
                    ExText(
                        text = "歌词",
                        size = 10.5.sp,
                        weight = FontWeight.SemiBold,
                        color = p.onSurfaceVariant,
                        letterSpacing = 0.8.sp,
                    )
                    ExText(
                        text = trackLine.ifBlank { "电台" },
                        size = 12.5.sp,
                        weight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
                if (!sheetMode) {
                    ExGlyphButton(
                        glyph = ExGlyphKind.Expand,
                        contentDescription = "全屏专注",
                        onClick = { send(ExIntent.SetTrFocus(true)) },
                        size = 44.dp,
                        iconSize = 20.dp,
                        glass = false,
                        tint = p.onSurface,
                    )
                }
            }

            when {
                rp == null || rp.nowTitle.isBlank() -> LyricsMessage("暂无在播歌曲")
                else -> {
                    LyricsMetaRow(lyrics, send)
                    AnimatedVisibility(
                        visible = lyrics.searchOpen,
                        enter = if (motionOn) {
                            fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                                expandVertically(tween(Motion.BASE, easing = Motion.Decel))
                        } else {
                            EnterTransition.None
                        },
                        exit = if (motionOn) {
                            fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                                shrinkVertically(tween(Motion.EXIT, easing = Motion.Accel))
                        } else {
                            ExitTransition.None
                        },
                    ) {
                        LyricsSearchRow(lyrics, send)
                    }
                    val phase = when {
                        lyrics.loading -> RadioLyricsPhase(0)
                        lines.isEmpty() -> RadioLyricsPhase(
                            kind = 1,
                            message = when {
                                lyrics.miss -> "没有找到匹配的歌词，可换个关键词再搜"
                                lyrics.fetched -> "暂无歌词"
                                else -> "未匹配到歌词"
                            },
                        )
                        else -> RadioLyricsPhase(2)
                    }
                    val phaseBody: @Composable (RadioLyricsPhase) -> Unit = { shown ->
                        when (shown.kind) {
                            0 -> Box(
                                Modifier
                                    .fillMaxSize()
                                    .testTag("ex-radio-lyrics-loading")
                                    .semantics { contentDescription = "正在匹配歌词" },
                            ) {
                                ExSkeletonLines(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = ExPageGutter,
                                            end = ExPageGutter,
                                            top = 12.dp,
                                        ),
                                    lineCount = 8,
                                    lineHeight = 15.dp,
                                    lineSpacing = 18.dp,
                                    widths = listOf(0.76f, 0.92f, 0.54f, 0.84f, 0.66f, 0.88f, 0.48f, 0.72f),
                                    radius = 5.dp,
                                )
                            }
                            1 -> Box(
                                Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                ExText(
                                    text = shown.message,
                                    size = 13.sp,
                                    weight = FontWeight.Medium,
                                    color = p.onSurfaceFaint,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            else -> LyricsTranscriptLines(
                                listState = listState,
                                lines = lines,
                                current = active,
                                synced = synced,
                                lookup = liveHere,
                                marks = shownMarks,
                                onWordTap = wordTap,
                                focus = false,
                                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 14.dp),
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    if (motionOn) {
                        AnimatedContent(
                            targetState = phase,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            transitionSpec = {
                                fadeIn(tween(Motion.BASE, easing = Motion.Decel)) togetherWith
                                    fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                            },
                            label = "exRadioLyricsPhase",
                        ) { shown -> phaseBody(shown) }
                    } else {
                        Box(Modifier.fillMaxWidth().weight(1f)) { phaseBody(phase) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsMessage(text: String) {
    val p = exPalette()
    Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
        ExText(text, size = 13.5.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint, textAlign = TextAlign.Center)
    }
}

@Composable
private fun LyricsMetaRow(lyrics: ExRadioLyrics, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val picked = lyrics.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            if (picked != null && !picked.synced) {
                ExText(
                    text = "纯文本",
                    size = 11.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                )
            }
            if (lyrics.versions.size > 1) {
                ExText(
                    text = "版本 ${lyrics.index + 1}/${lyrics.versions.size}",
                    size = 11.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                )
            }
        }
        if (lyrics.versions.size > 1) {
            ExChip(
                text = "换一版",
                onClick = { send(ExIntent.NextRadioLyricVersion) },
                height = 32.dp,
                horizontalPadding = 12.dp,
            )
        }
        ExChip(
            text = "搜歌词",
            onClick = { send(ExIntent.ToggleRadioLyricSearch) },
            selected = lyrics.searchOpen,
            height = 32.dp,
            horizontalPadding = 12.dp,
        )
    }
}

@Composable
private fun LyricsSearchRow(lyrics: ExRadioLyrics, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .exGlass(RoundedCornerShape(22.dp), 22.dp)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (lyrics.query.isEmpty()) {
                    ExText("输入歌名、艺人或歌词", size = 13.5.sp, color = p.onSurfaceFaint, maxLines = 1)
                }
                BasicTextField(
                    value = lyrics.query,
                    onValueChange = { send(ExIntent.SetRadioLyricQuery(it)) },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Normal),
                    cursorBrush = SolidColor(p.primary),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "搜索歌词" },
                )
            }
            ExChip(
                text = if (lyrics.searching) "搜索中" else "搜索",
                onClick = {
                    if (!lyrics.searching && lyrics.query.isNotBlank()) send(ExIntent.SubmitRadioLyricSearch)
                },
                selected = lyrics.query.isNotBlank(),
                height = 38.dp,
                horizontalPadding = 14.dp,
            )
        }
        AnimatedVisibility(
            visible = lyrics.miss,
            enter = if (motionOn) fadeIn(tween(Motion.BASE, easing = Motion.Decel)) else EnterTransition.None,
            exit = if (motionOn) fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) else ExitTransition.None,
        ) {
            ExText(
                text = "没有找到匹配的歌词",
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** 复用播客文字稿行组件：当前行放大加粗、逐行居中跟随；非同步歌词不显示时间列也不高亮。 */
@Composable
private fun LyricsTranscriptLines(
    listState: LazyListState,
    lines: List<ExTranscriptLine>,
    current: Int,
    synced: Boolean,
    focus: Boolean,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    lookup: Boolean = false,
    marks: Map<String, com.myt.cover.reader.VocabStatus> = emptyMap(),
    onWordTap: (ExTranscriptLine, String) -> Unit = { _, _ -> },
) {
    val motionOn = LocalExpressiveMotion.current
    LaunchedEffect(lines.size, current, focus, motionOn) {
        if (current >= 0) runCatching { centerItem(listState, current, motionOn) }
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(if (focus) 20.dp else 18.dp),
    ) {
        itemsIndexed(lines, key = { i, _ -> "lyric-$i" }) { i, line ->
            TranscriptLineItem(
                line = line,
                isCurrent = i == current,
                focus = focus,
                zhMode = false,
                lookup = lookup,
                marks = marks,
                onClick = {},
                onLongClick = {},
                onWordTap = { word -> onWordTap(line, word) },
                showTime = synced && !focus,
                // 电台歌词保持整行点亮（对齐播客「逐句」样式），逐词仅用于播客文字稿。
                wordMode = false,
                wrapperModifier = exAnimateItem(),
            )
        }
    }
}

@Composable
private fun RadioLyricsFocus(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    bass: State<Float>?,
    lines: List<ExTranscriptLine>,
    active: Int,
    synced: Boolean,
    modifier: Modifier = Modifier,
    lookup: Boolean = false,
    marks: Map<String, com.myt.cover.reader.VocabStatus> = emptyMap(),
    onWordTap: (ExTranscriptLine, String) -> Unit = { _, _ -> },
) {
    val p = exPalette()
    val listState = rememberLazyListState()
    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewport = maxHeight
        val pad = viewport * 0.44f
        ExAmbient(ExAmbientMode.TranscriptFocus, Modifier.matchParentSize(), bass = bass)
        LyricsTranscriptLines(
            listState = listState,
            lines = lines,
            current = if (synced) active else -1,
            synced = synced,
            lookup = lookup,
            marks = marks,
            onWordTap = onWordTap,
            focus = true,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = pad, bottom = pad),
            modifier = Modifier.fillMaxSize(),
        )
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
            glass = false,
            tint = p.onSurface,
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 14.dp, end = 16.dp),
        )
    }
}