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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import com.myt.cover.data.RadioLyricAligner
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import kotlinx.coroutines.delay

private data class RadioLyricsPhase(
    val kind: Int,
    val message: String = "",
)

/** 锚点：wallMs 时刻对应歌词时间轴 posMs；之后按墙钟等速外推。 */
private data class RadioLyricAnchor(val wallMs: Long, val posMs: Long)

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
    val theme = LocalExLyricTheme.current ?: LocalExTheme.current
    val look = ExpressivePrefs.look
    val remotePlayer = LocalExRemotePlayerStyle.current
    val remoteLyric = LocalExRemoteLyricStyle.current
    val effectivePlayer = effectiveExPlayerStyle(remotePlayer, state.playerStyle)
    val baseLyricVisual = remember(theme, look.highContrast, look.eink, state.lyricStyle, effectivePlayer, remoteLyric) {
        resolveExLyricVisual(
            theme,
            look.highContrast,
            look.eink,
            state.lyricStyle,
            effectivePlayer,
            remoteLyric,
        )
    }
    val lyricVisual = remember(
        theme, look.highContrast, look.eink, look.lyricTuning, state.lyricStyle, effectivePlayer, remoteLyric,
    ) {
        resolveExLyricVisual(
            theme,
            look.highContrast,
            look.eink,
            state.lyricStyle,
            effectivePlayer,
            remoteLyric,
            tuning = look.lyricTuning,
        )
    }
    val lyricStyle = remember(state.lyricStyle, effectivePlayer, remoteLyric) {
        effectiveExLyricStyle(remoteLyric, state.lyricStyle, effectivePlayer)
    }
    val immersive = lyricStyle == ExLyricStyle.Immersive && !sheetMode
    var showTuning by remember { mutableStateOf(false) }
    val lyricFont = rememberExFontForAsset(
        theme,
        LocalExLyricAssetsDir.current ?: LocalExThemeAssetsDir.current,
        lyricVisual.fontAsset,
        ExFontFamily,
    )
    val rp = state.radioPlayer
    val lyrics = state.radioLyrics
    val picked = lyrics.current
    // 电台实时识别直接接入原歌词页：识别行映射成同一套 ExTranscriptLine，走原有歌词行/专注页排版。
    // 一旦搜到官方歌词，歌词页仍展示官方歌词，实时识别文本改作「当前唱到哪句」的对齐信号。
    val liveHere = state.live.on && rp != null && state.live.here(rp.mediaId)
    val rawLines = picked?.lines.orEmpty()
    val hasOfficial = rawLines.isNotEmpty()
    val showLiveLines = liveHere && !hasOfficial
    val synced = if (showLiveLines) true else picked?.synced == true
    val liveLines = if (liveHere) {
        val ll = state.live.lines
        ll.mapIndexed { i, l ->
            ExTranscriptLine(
                startSec = l.atSec,
                endSec = ll.getOrNull(i + 1)?.atSec ?: (l.atSec + com.myt.cover.playback.LiveAsrRules.CHUNK_SEC),
                en = l.text,
            )
        }
    } else emptyList()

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
    val defaultPosMs = if (rp != null) (tickMs - base).coerceAtLeast(0L) + rp.lyricsOffsetMs else 0L

    // 对齐锚点：歌曲中段才搜到官方歌词时，默认基准（元数据抓取时刻）往往晚于歌曲开头。
    // 1) 电台实时识别在跑时，用最新识别句匹配官方歌词行，自动建立「墙钟 ↔ 歌词位置」锚点；
    // 2) 没有识别文本时，用户点当前正在唱的那句，手动建立锚点兜底。
    val alignKey = remember(
        lyrics.key, lyrics.index, picked?.title, picked?.synced, rawLines.size,
        rp?.nowTitle, rp?.nowArtist,
    ) {
        listOf(
            lyrics.key, lyrics.index.toString(), picked?.title, picked?.synced, rawLines.size,
            rp?.nowTitle, rp?.nowArtist,
        )
    }
    var manualAnchor by remember(alignKey) { mutableStateOf<RadioLyricAnchor?>(null) }
    var autoAnchor by remember(alignKey) { mutableStateOf<RadioLyricAnchor?>(null) }
    var alignedLineHint by remember(alignKey) { mutableStateOf(-1) }
    var plainLine by remember(alignKey) { mutableStateOf(-1) }

    val liveAligning = liveHere && hasOfficial && state.live.lines.isNotEmpty()
    LaunchedEffect(liveAligning, state.live.lines, rawLines, synced) {
        if (!liveAligning) return@LaunchedEffect
        val latest = state.live.lines.lastOrNull { it.text.isNotBlank() } ?: return@LaunchedEffect
        val match = RadioLyricAligner.match(
            recognized = latest.text,
            lyricLines = rawLines.map { it.text },
            activeHint = alignedLineHint,
        ) ?: return@LaunchedEffect
        val matchedIndex = match.lineIndex
        if (synced) {
            // 同一句被识别器拆成多批返回时不要重复把锚点拉回该句开头，让墙钟自然前推。
            if (matchedIndex == alignedLineHint && autoAnchor != null) return@LaunchedEffect
            alignedLineHint = matchedIndex
            val lineMs = rawLines.getOrNull(matchedIndex)?.timeMs ?: return@LaunchedEffect
            // 识别批在批尾才返回文本，按 5 秒批长补偿到当前实际播放位置。
            val chunkMs = (com.myt.cover.playback.LiveAsrRules.CHUNK_SEC * 1000L).toLong()
            val now = System.currentTimeMillis()
            autoAnchor = RadioLyricAnchor(wallMs = now, posMs = lineMs + chunkMs)
            tickMs = now
        } else {
            if (matchedIndex == alignedLineHint) return@LaunchedEffect
            alignedLineHint = matchedIndex
            plainLine = matchedIndex
        }
    }

    val anchor = manualAnchor ?: autoAnchor
    val posMs = if (synced) {
        if (anchor != null) (anchor.posMs + (tickMs - anchor.wallMs)).coerceAtLeast(0L) else defaultPosMs
    } else 0L
    val active = when {
        showLiveLines -> liveLines.lastIndex
        synced && rawLines.isNotEmpty() ->
            // 直播流无法拿到歌曲已播秒数：位置早于首行时间戳时也先点亮首行，避免整页灰掉没有焦点。
            ExpressiveMapping.activeLyricIndex(rawLines, posMs).let { if (it < 0) 0 else it }
        !synced && plainLine in rawLines.indices -> plainLine
        else -> -1
    }
    val lines = if (showLiveLines) liveLines else remember(rawLines) {
        rawLines.map { ExTranscriptLine(startSec = it.timeMs / 1000.0, endSec = 0.0, en = it.text) }
    }
    val alignHint = if (showLiveLines || rawLines.isEmpty()) null
    else if (synced) {
        if (anchor == null) "点当前句对齐" else null
    } else if (plainLine < 0) "点当前句对齐" else null
    val alignToLine: (Int) -> Unit = { index ->
        if (!showLiveLines && index in rawLines.indices) {
            val now = System.currentTimeMillis()
            tickMs = now
            alignedLineHint = index
            if (synced) {
                manualAnchor = RadioLyricAnchor(wallMs = now, posMs = rawLines[index].timeMs)
            } else {
                plainLine = index
            }
        }
    }
    // 电台实时识别行与播客文字稿共用生词下划线与逐词查词；普通歌词不挂查词。
    val vocabMarks = remember(state.vocab) { exVocabMarks(state.vocab) }
    // 只有实时识别接管歌词页时才画生词下划线；普通歌曲歌词不挂学习标记。
    val shownMarks = if (showLiveLines) vocabMarks else emptyMap()
    val wordTap: (ExTranscriptLine, String) -> Unit = { line, word ->
        (state.live.episodeId ?: rp?.mediaId)?.let { id ->
            send(ExIntent.WordTap(word, id, line.en, "", line.startSec))
        }
    }
    val trackLine = listOf(rp?.nowTitle.orEmpty(), rp?.nowArtist.orEmpty())
        .filter { it.isNotBlank() }
        .joinToString(" · ")
        .ifBlank { rp?.station?.name.orEmpty() }

    if ((state.trFocus || lyricVisual.layout == ExLyricLayout.Focus) && !sheetMode) {
        CompositionLocalProvider(LocalExFontFamily provides lyricFont) {
            Box(modifier.fillMaxSize()) {
                RadioLyricsFocus(
                    state = state,
                    send = send,
                    bass = bass,
                    lines = lines,
                    active = active,
                    synced = synced,
                    liveMode = showLiveLines,
                    lookup = showLiveLines,
                    marks = shownMarks,
                    onWordTap = wordTap,
                    onLineClick = alignToLine,
                    wordBaseMs = posMs,
                    wordPlaying = rp?.playing == true,
                    visual = lyricVisual,
                    onOpenTuning = { showTuning = true },
                    modifier = Modifier.fillMaxSize(),
                )
                if (showTuning) {
                    ExLyricTuningOverlay(
                        visible = true,
                        baseVisual = baseLyricVisual,
                        onDismiss = { showTuning = false },
                        keepImmersive = immersive,
                    )
                }
            }
        }
        return
    }

    val listState = rememberLazyListState()
    Box(modifier.fillMaxSize()) {
        ExAmbient(ExAmbientMode.Transcript, Modifier.matchParentSize(), bass = bass)
        ExLyricStyleBackdrop(lyricStyle, Modifier.matchParentSize())
        if (!look.eink) {
            ExLyricEffectLayer(lyricVisual.effect, lyricVisual.effectIntensity, Modifier.matchParentSize())
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (sheetMode || immersive) Modifier else Modifier.statusBarsPadding())
        ) {
            if (!immersive) {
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
                            text = if (showLiveLines) "字幕与歌词 · 实时" else "歌词",
                            size = 10.5.sp,
                            weight = FontWeight.SemiBold,
                            color = if (showLiveLines) p.primary else p.onSurfaceVariant,
                            letterSpacing = 0.8.sp,
                        )
                        if (showLiveLines) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (!state.live.err) {
                                    ExLivePulseDot(active = !state.live.paused)
                                    Spacer(Modifier.width(6.dp))
                                }
                                ExLiveStatusText(
                                    live = state.live,
                                    color = p.onSurface,
                                    size = 12.5.sp,
                                    weight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            ExText(
                                text = trackLine.ifBlank { "电台" },
                                size = 12.5.sp,
                                weight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                    ExIconButton(
                        icon = MpIconKind.Sliders,
                        contentDescription = "调整歌词排版",
                        onClick = { showTuning = true },
                        size = 44.dp,
                        iconSize = 20.dp,
                        glass = false,
                        tint = p.onSurface,
                    )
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
            } else {
                // 沉浸歌词：隐藏系统状态栏与标题栏，只保留顶角悬浮返回 / 排版 / 全屏入口。
                Spacer(Modifier.height(64.dp))
            }

            when {
                rp == null -> Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    LyricsEmptyState(icon = MpIconKind.Music, title = "暂无在播歌曲")
                }
                rp.nowTitle.isBlank() && !liveHere -> Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    LyricsEmptyState(icon = MpIconKind.Music, title = "暂无在播歌曲")
                }
                else -> {
                    // 空态已在正文中央给主行动胶囊，顶部不再重复放一枚「搜歌词」；
                    // 搜索行展开时保留顶部切换按钮用于收起，避免空态态与顶部两处同义操作。
                    LyricsMetaRow(
                        lyrics = lyrics,
                        send = send,
                        alignHint = alignHint,
                        showSearchChip = lines.isNotEmpty() || lyrics.searchOpen,
                    )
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
                        liveHere && lines.isEmpty() -> RadioLyricsPhase(3)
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
                            3 -> Box(
                                Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (state.live.err) {
                                    LyricsEmptyState(
                                        icon = MpIconKind.Mic,
                                        title = state.live.text.ifBlank { "实时识别不可用" },
                                    )
                                } else {
                                    ExThinkingText(
                                        text = if (state.live.paused) "已暂停" else "实时识别中…",
                                        color = p.onSurfaceFaint,
                                        size = 13.sp,
                                        weight = FontWeight.Medium,
                                        active = !state.live.paused,
                                    )
                                }
                            }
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
                                val miss = lyrics.miss
                                LyricsEmptyState(
                                    icon = MpIconKind.Search,
                                    title = shown.message,
                                    actionLabel = when {
                                        lyrics.searchOpen -> null
                                        miss -> "换个关键词"
                                        else -> "搜歌词"
                                    },
                                    onAction = { send(ExIntent.ToggleRadioLyricSearch) },
                                )
                            }
                            else -> CompositionLocalProvider(LocalExFontFamily provides lyricFont) {
                                LyricsTranscriptLines(
                                    listState = listState,
                                    lines = lines,
                                    current = active,
                                    synced = synced,
                                    liveMode = showLiveLines,
                                    lookup = showLiveLines,
                                    marks = shownMarks,
                                    onWordTap = wordTap,
                                    onLineClick = alignToLine,
                                    focus = false,
                                    wordBaseMs = posMs,
                                    wordPlaying = rp?.playing == true,
                                    visual = lyricVisual,
                                    contentPadding = PaddingValues(start = ExPageGutter, end = ExPageGutter, top = 6.dp, bottom = 14.dp),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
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
        if (immersive) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 6.dp, top = 14.dp)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExIconButton(
                    icon = MpIconKind.Back,
                    contentDescription = "返回电台播放器",
                    onClick = { send(ExIntent.CloseTranscript) },
                    size = 44.dp,
                    iconSize = 20.dp,
                    glass = false,
                    tint = p.onSurface,
                )
                Spacer(Modifier.weight(1f))
                ExIconButton(
                    icon = MpIconKind.Sliders,
                    contentDescription = "调整歌词排版",
                    onClick = { showTuning = true },
                    size = 44.dp,
                    iconSize = 20.dp,
                    glass = false,
                    tint = p.onSurface,
                )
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
        if (showTuning) {
            ExLyricTuningOverlay(
                visible = true,
                baseVisual = baseLyricVisual,
                onDismiss = { showTuning = false },
                keepImmersive = immersive,
            )
        }
    }
}

/** 歌词空态：克制留白 + 大图标 + 标题；只有需要用户行动时才给一枚主色胶囊。 */
@Composable
internal fun LyricsEmptyState(
    icon: MpIconKind,
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val p = exPalette()
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MpIcon(icon, Modifier.size(34.dp), p.onSurfaceFaint.copy(alpha = 0.56f))
        Spacer(Modifier.height(14.dp))
        ExText(
            text = title,
            size = 16.sp,
            weight = FontWeight.SemiBold,
            color = p.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 3,
            modifier = Modifier.widthIn(max = 300.dp),
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            ExChip(
                text = actionLabel,
                onClick = onAction,
                selected = true,
                height = 36.dp,
                horizontalPadding = 16.dp,
            )
        }
    }
}

/** 歌词样式底色：与设置里歌词预览的渐变底同口径，让应用后的整页与预览一致。 */
@Composable
internal fun ExLyricStyleBackdrop(style: ExLyricStyle, modifier: Modifier = Modifier) {
    val p = exPalette()
    val brush = when (style) {
        ExLyricStyle.Expressive -> Brush.linearGradient(
            listOf(
                p.primaryContainer.copy(alpha = if (p.dark) 0.34f else 0.22f),
                p.surfaceLow,
                p.surface,
            )
        )
        ExLyricStyle.Circle -> Brush.verticalGradient(
            listOf(
                p.primaryContainer.copy(alpha = if (p.dark) 0.36f else 0.20f),
                p.surfaceLow,
                p.surface,
            )
        )
        ExLyricStyle.Immersive -> Brush.radialGradient(
            listOf(
                p.primary.copy(alpha = if (p.dark) 0.28f else 0.16f),
                p.surfaceLow,
            )
        )
        else -> Brush.verticalGradient(listOf(p.surfaceLow, p.surface))
    }
    Box(modifier.background(brush))
}

@Composable
private fun LyricsMetaRow(
    lyrics: ExRadioLyrics,
    send: (ExIntent) -> Unit,
    alignHint: String? = null,
    showSearchChip: Boolean = true,
) {
    val p = exPalette()
    val picked = lyrics.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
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
            if (alignHint != null) {
                ExText(
                    text = alignHint,
                    size = 11.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    maxLines = 1,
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
        if (showSearchChip) {
            ExChip(
                text = "搜歌词",
                onClick = { send(ExIntent.ToggleRadioLyricSearch) },
                selected = lyrics.searchOpen,
                height = 32.dp,
                horizontalPadding = 12.dp,
            )
        }
    }
}

@Composable
private fun LyricsSearchRow(lyrics: ExRadioLyrics, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 4.dp)) {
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
    liveMode: Boolean = false,
    lookup: Boolean = false,
    marks: Map<String, com.myt.cover.reader.VocabStatus> = emptyMap(),
    onWordTap: (ExTranscriptLine, String) -> Unit = { _, _ -> },
    onLineClick: (Int) -> Unit = {},
    wordBaseMs: Long = 0L,
    wordPlaying: Boolean = false,
    visual: ExLyricVisual = resolveExLyricVisual(null),
) {
    val motionOn = LocalExpressiveMotion.current
    val metrics = remember(visual) { exLyricMetrics(DefaultExReaderMetrics, visual) }
    LaunchedEffect(lines.size, current, focus, motionOn) {
        if (current >= 0) runCatching { centerItem(listState, current, motionOn) }
    }
    val baseGap = when {
        visual.layout == ExLyricLayout.Paper -> 24.dp
        visual.layout == ExLyricLayout.Split -> 22.dp
        focus -> 20.dp
        else -> 18.dp
    }
    val gap = baseGap * visual.lineGapScale.coerceIn(ExLyricTuning.GAP_MIN, ExLyricTuning.GAP_MAX)
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        itemsIndexed(lines, key = { i, _ -> "lyric-$i" }) { i, line ->
            val incomingLive = liveMode && i == lines.lastIndex
            val isCurrent = i == current
            ExLiveLineReveal(
                animate = incomingLive,
                revealKey = "lyric-live-${line.startSec}",
                modifier = Modifier.fillMaxWidth(),
            ) {
                TranscriptLineItem(
                    line = line,
                    isCurrent = isCurrent,
                    focus = focus,
                    zhMode = false,
                    lookup = lookup,
                    marks = marks,
                    onClick = { onLineClick(i) },
                    onLongClick = {},
                    onWordTap = { word -> onWordTap(line, word) },
                    showTime = synced && !focus && visual.layout != ExLyricLayout.Split,
                    // 未声明 lyric_style 时保持整行点亮；v2 word/word_sweep 才启用逐词高亮。
                    wordMode = isCurrent && synced && visual.wordHighlight,
                    wordBaseMs = wordBaseMs,
                    wordPlaying = wordPlaying,
                    wordNextSec = lines.getOrNull(i + 1)?.startSec ?: line.endSec,
                    metrics = metrics,
                    lyricAlign = visual.align,
                    lyricHighlight = visual.highlight,
                    lyricOtherAlpha = exLyricDimAlpha(visual),
                    wrapperModifier = exAnimateItem(),
                )
            }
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
    liveMode: Boolean = false,
    lookup: Boolean = false,
    marks: Map<String, com.myt.cover.reader.VocabStatus> = emptyMap(),
    onWordTap: (ExTranscriptLine, String) -> Unit = { _, _ -> },
    onLineClick: (Int) -> Unit = {},
    wordBaseMs: Long = 0L,
    wordPlaying: Boolean = false,
    visual: ExLyricVisual = resolveExLyricVisual(null),
    onOpenTuning: (() -> Unit)? = null,
) {
    val p = exPalette()
    val look = ExpressivePrefs.look
    val listState = rememberLazyListState()
    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewport = maxHeight
        val pad = viewport * 0.44f
        ExAmbient(ExAmbientMode.TranscriptFocus, Modifier.matchParentSize(), bass = bass)
        val remotePlayer = LocalExRemotePlayerStyle.current
        val remoteLyric = LocalExRemoteLyricStyle.current
        val effectivePlayer = effectiveExPlayerStyle(remotePlayer, state.playerStyle)
        ExLyricStyleBackdrop(
            remember(state.lyricStyle, effectivePlayer, remoteLyric) {
                effectiveExLyricStyle(remoteLyric, state.lyricStyle, effectivePlayer)
            },
            Modifier.matchParentSize(),
        )
        if (!look.eink) {
            ExLyricEffectLayer(visual.effect, visual.effectIntensity, Modifier.matchParentSize())
        }
        LyricsTranscriptLines(
            listState = listState,
            lines = lines,
            current = active,
            synced = synced,
            liveMode = liveMode,
            lookup = lookup,
            marks = marks,
            onWordTap = onWordTap,
            onLineClick = onLineClick,
            focus = true,
            wordBaseMs = wordBaseMs,
            wordPlaying = wordPlaying,
            visual = visual,
            contentPadding = PaddingValues(start = ExPageGutter, end = ExPageGutter, top = pad, bottom = pad),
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
        val forcedByLayout = !state.trFocus && visual.layout == ExLyricLayout.Focus
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 10.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onOpenTuning != null) {
                ExIconButton(
                    icon = MpIconKind.Sliders,
                    contentDescription = "调整歌词排版",
                    onClick = onOpenTuning,
                    size = 44.dp,
                    iconSize = 20.dp,
                    glass = false,
                    tint = p.onSurface,
                )
            }
            ExIconButton(
                icon = if (forcedByLayout) MpIconKind.Back else MpIconKind.ChevronDown,
                contentDescription = if (forcedByLayout) "返回正在播放" else "退出专注",
                onClick = {
                    if (state.trFocus) send(ExIntent.SetTrFocus(false)) else send(ExIntent.CloseTranscript)
                },
                size = 48.dp,
                iconSize = 22.dp,
                glass = false,
                tint = p.onSurface,
            )
        }
    }
}

/**
 * 插件音乐歌词整页：与电台歌词 / 播客文字稿共用 [LyricsTranscriptLines] 与专注页，
 * 但应用当前歌词样式（底色、对齐、非当前句降调、逐词扫亮），避免应用后与设置预览不一致。
 */
@Composable
internal fun ExMediaLyricsTranscript(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    bass: State<Float>?,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val look = ExpressivePrefs.look
    val theme = LocalExLyricTheme.current ?: LocalExTheme.current
    val remotePlayer = LocalExRemotePlayerStyle.current
    val remoteLyric = LocalExRemoteLyricStyle.current
    val effectivePlayer = effectiveExPlayerStyle(remotePlayer, state.playerStyle)
    val baseLyricVisual = remember(theme, look.highContrast, look.eink, state.lyricStyle, effectivePlayer, remoteLyric) {
        resolveExLyricVisual(theme, look.highContrast, look.eink, state.lyricStyle, effectivePlayer, remoteLyric)
    }
    val lyricVisual = remember(
        theme, look.highContrast, look.eink, look.lyricTuning, state.lyricStyle, effectivePlayer, remoteLyric,
    ) {
        resolveExLyricVisual(
            theme,
            look.highContrast,
            look.eink,
            state.lyricStyle,
            effectivePlayer,
            remoteLyric,
            tuning = look.lyricTuning,
        )
    }
    val lyricStyle = remember(state.lyricStyle, effectivePlayer, remoteLyric) {
        effectiveExLyricStyle(remoteLyric, state.lyricStyle, effectivePlayer)
    }
    val immersive = lyricStyle == ExLyricStyle.Immersive
    var showTuning by remember { mutableStateOf(false) }
    val lyricFont = rememberExFontForAsset(
        theme,
        LocalExLyricAssetsDir.current ?: LocalExThemeAssetsDir.current,
        lyricVisual.fontAsset,
        ExFontFamily,
    )
    val lines = state.transcript
    val active = state.transcriptActiveLine
    val trackLine = listOf(
        state.nowPlaying?.episode?.title.orEmpty(),
        state.nowPlaying?.show?.name.orEmpty(),
    ).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "歌曲" }
    val seekTo: (Int) -> Unit = { i -> lines.getOrNull(i)?.let { send(ExIntent.Seek(it.startMs)) } }

    if ((state.trFocus || lyricVisual.layout == ExLyricLayout.Focus) && lines.isNotEmpty()) {
        CompositionLocalProvider(LocalExFontFamily provides lyricFont) {
            Box(modifier.fillMaxSize()) {
                RadioLyricsFocus(
                    state = state,
                    send = send,
                    bass = bass,
                    lines = lines,
                    active = active,
                    synced = true,
                    onLineClick = seekTo,
                    wordBaseMs = state.positionMs,
                    wordPlaying = state.isPlaying,
                    visual = lyricVisual,
                    onOpenTuning = { showTuning = true },
                    modifier = Modifier.fillMaxSize(),
                )
                if (showTuning) {
                    ExLyricTuningOverlay(
                        visible = true,
                        baseVisual = baseLyricVisual,
                        onDismiss = { showTuning = false },
                        keepImmersive = immersive,
                    )
                }
            }
        }
        return
    }

    val listState = rememberLazyListState()
    Box(modifier.fillMaxSize()) {
        ExAmbient(ExAmbientMode.Transcript, Modifier.matchParentSize(), bass = bass)
        ExLyricStyleBackdrop(lyricStyle, Modifier.matchParentSize())
        if (!look.eink) {
            ExLyricEffectLayer(lyricVisual.effect, lyricVisual.effectIntensity, Modifier.matchParentSize())
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (immersive) Modifier else Modifier.statusBarsPadding())
        ) {
            if (!immersive) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp).height(56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExIconButton(
                        icon = MpIconKind.Back,
                        contentDescription = "返回正在播放",
                        onClick = { send(ExIntent.CloseTranscript) },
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
                            text = trackLine,
                            size = 12.5.sp,
                            weight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                    ExIconButton(
                        icon = MpIconKind.Sliders,
                        contentDescription = "调整歌词排版",
                        onClick = { showTuning = true },
                        size = 44.dp,
                        iconSize = 20.dp,
                        glass = false,
                        tint = p.onSurface,
                    )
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
            } else {
                Spacer(Modifier.height(64.dp))
            }
            when {
                lines.isNotEmpty() -> CompositionLocalProvider(LocalExFontFamily provides lyricFont) {
                    LyricsTranscriptLines(
                        listState = listState,
                        lines = lines,
                        current = active,
                        synced = true,
                        focus = false,
                        onLineClick = seekTo,
                        wordBaseMs = state.positionMs,
                        wordPlaying = state.isPlaying,
                        visual = lyricVisual,
                        contentPadding = PaddingValues(start = ExPageGutter, end = ExPageGutter, top = 6.dp, bottom = 14.dp),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                state.transcriptLoading -> Box(
                    Modifier
                        .fillMaxSize()
                        .testTag("ex-music-lyrics-loading")
                        .semantics { contentDescription = "正在匹配歌词" },
                ) {
                    ExSkeletonLines(
                        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = ExPageGutter, top = 12.dp),
                        lineCount = 8,
                        lineHeight = 15.dp,
                        lineSpacing = 18.dp,
                        widths = listOf(0.76f, 0.92f, 0.54f, 0.84f, 0.66f, 0.88f, 0.48f, 0.72f),
                        radius = 5.dp,
                    )
                }
                else -> Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    val title = state.transcriptError
                        ?.takeIf { it.isNotBlank() && it != "暂无歌词" }
                        ?: "暂无歌词"
                    LyricsEmptyState(
                        icon = MpIconKind.Music,
                        title = title,
                        actionLabel = "重新匹配",
                        onAction = { send(ExIntent.ReloadTranscript) },
                    )
                }
            }
        }
        if (immersive) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 6.dp, top = 14.dp)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExIconButton(
                    icon = MpIconKind.Back,
                    contentDescription = "返回正在播放",
                    onClick = { send(ExIntent.CloseTranscript) },
                    size = 44.dp,
                    iconSize = 20.dp,
                    glass = false,
                    tint = p.onSurface,
                )
                Spacer(Modifier.weight(1f))
                ExIconButton(
                    icon = MpIconKind.Sliders,
                    contentDescription = "调整歌词排版",
                    onClick = { showTuning = true },
                    size = 44.dp,
                    iconSize = 20.dp,
                    glass = false,
                    tint = p.onSurface,
                )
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
        if (showTuning) {
            ExLyricTuningOverlay(
                visible = true,
                baseVisual = baseLyricVisual,
                onDismiss = { showTuning = false },
                keepImmersive = immersive,
            )
        }
    }
}

