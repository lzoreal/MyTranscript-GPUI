package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableDoubleStateOf
import com.myt.cover.model.WordTime
import com.myt.cover.ui.Motion
import com.myt.cover.ui.WordSelection
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import com.myt.cover.ui.motion.Signature
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.reader.ReaderStyle
import com.myt.cover.reader.SearchField
import com.myt.cover.reader.VocabStatus
import com.myt.cover.reader.VocabStore
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.cleanCombinedClick

/**
 * 字幕 / 文字稿排版尺寸，由主设置的「字号」（readerFontSp）与「行距」（readerLead）统一派生。
 * 基准 17sp / 1.5 倍时与既有版式完全一致；「简中」模式英文比纯英文模式小一档，中文再小一档。
 */
internal data class ExReaderMetrics(
    val scale: Float,
    val leadScale: Float,
    /** 句/段间垂直留白（dp），独立于行距；默认 18dp 与原版式一致。 */
    val paragraphGapDp: Float,
    val currentEnSp: Float,
    val normalEnSp: Float,
    val focusEnSp: Float,
    val currentEnLineSp: Float,
    val normalEnLineSp: Float,
    val focusEnLineSp: Float,
    val zhCurrentEnSp: Float,
    val zhNormalEnSp: Float,
    val zhCurrentEnLineSp: Float,
    val zhNormalEnLineSp: Float,
    val currentZhSp: Float,
    val normalZhSp: Float,
    val focusZhSp: Float,
    val currentZhLineSp: Float,
    val normalZhLineSp: Float,
    val focusZhLineSp: Float,
)

internal fun exReaderMetrics(
    fontSp: Float,
    lead: Float,
    paraDp: Float = ReaderStyle.DEFAULT_PARA_DP,
): ExReaderMetrics {
    val f = ReaderStyle.clampFont(fontSp)
    val l = ReaderStyle.clampLead(lead)
    val gap = ReaderStyle.clampPara(paraDp)
    val scale = f / 17f
    val leadScale = l / 1.5f
    val normalEn = (f - 2.5f).coerceAtLeast(12f)
    val currentEn = f + 6f
    val focusEn = f + 11f
    val normalZh = (f * 0.765f).coerceAtLeast(10.5f)
    val currentZh = f * 0.97f
    val focusZh = f * 0.82f
    val zhCurrentEn = 20f * scale
    val zhNormalEn = 13f * scale
    return ExReaderMetrics(
        scale = scale,
        leadScale = leadScale,
        paragraphGapDp = gap,
        currentEnSp = currentEn,
        normalEnSp = normalEn,
        focusEnSp = focusEn,
        currentEnLineSp = currentEn * 1.26f * leadScale,
        normalEnLineSp = normalEn * 1.38f * leadScale,
        focusEnLineSp = focusEn * 1.214f * leadScale,
        zhCurrentEnSp = zhCurrentEn,
        zhNormalEnSp = zhNormalEn,
        zhCurrentEnLineSp = zhCurrentEn * 1.30f * leadScale,
        zhNormalEnLineSp = zhNormalEn * 1.385f * leadScale,
        currentZhSp = currentZh,
        normalZhSp = normalZh,
        focusZhSp = focusZh,
        currentZhLineSp = currentZh * 1.394f * leadScale,
        normalZhLineSp = normalZh * 1.385f * leadScale,
        focusZhLineSp = focusZh * 1.5f * leadScale,
    )
}

internal val DefaultExReaderMetrics: ExReaderMetrics = exReaderMetrics(17f, 1.5f)

/** 普通文字稿的视线锚点：当前句首行固定在视口 34% 高度，换句时向上滚动内容而不是重新居中整块。 */
private const val EX_READING_ANCHOR = 0.34f

/** 普通文字稿阅读列的最大行宽：平板上限宽居中，避免一行横跨整屏导致回行困难。 */
private val ExReaderColumnMaxWidth = 640.dp

/** 专注模式当前句的最大行宽。 */
private val ExReaderFocusMaxWidth = 660.dp

/** 正文生词下划线区间：单个词在 AnnotatedString 里的下标 + 三态。 */
private data class ExMarkRange(val start: Int, val end: Int, val status: VocabStatus)

/** 英文词匹配：字母串 + 词内撇号（与 char 级 wordAt 同口径）。 */
private val ExWordTokenRegex = Regex("[A-Za-z]+(?:['’][A-Za-z]+)*")

/** 一条英文文本里的词 → 生词三态（忽略态在正文里不画线，只降透明）。 */
internal fun exVocabMarks(vocab: List<ExVocabItem>): Map<String, VocabStatus> =
    if (vocab.isEmpty()) emptyMap()
    else vocab.associate { VocabStore.keyOf(it.word) to it.status }

private fun exWordStatus(raw: String, marks: Map<String, VocabStatus>): VocabStatus? {
    if (marks.isEmpty()) return null
    val idx = raw.indexOfFirst { it.isLetter() }
    if (idx < 0) return null
    val word = ExpressiveMapping.wordAt(raw, idx) ?: return null
    return marks[VocabStore.keyOf(word)]
}

/** 普通英文行（无逐词时钟）：按词拆 span，忽略态降透明并收集需要画下划线的区间。 */
private fun exMarkedPlainText(
    text: String,
    color: Color,
    marks: Map<String, VocabStatus>,
): Pair<AnnotatedString, List<ExMarkRange>> {
    if (marks.isEmpty()) return AnnotatedString(text) to emptyList()
    val ranges = ArrayList<ExMarkRange>()
    val annotated = buildAnnotatedString {
        var cursor = 0
        ExWordTokenRegex.findAll(text).forEach { m ->
            val status = marks[VocabStore.keyOf(m.value)] ?: return@forEach
            append(text.substring(cursor, m.range.first))
            val wordStart = length
            if (status == VocabStatus.Ignored) {
                withStyle(SpanStyle(color = color.copy(alpha = color.alpha * 0.55f))) { append(m.value) }
            } else {
                append(m.value)
                ranges += ExMarkRange(wordStart, length, status)
            }
            cursor = m.range.last + 1
        }
        append(text.substring(cursor))
    }
    return annotated to ranges
}

/** 在已排版的英文行上画三态生词下划线：1dp 细线贴基线，金=学习中 / 绿=已掌握。 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawExMarkRanges(
    layout: TextLayoutResult,
    ranges: List<ExMarkRange>,
    fontPx: Float,
    dark: Boolean,
) {
    if (ranges.isEmpty()) return
    val len = layout.layoutInput.text.length
    val stroke = 1.5.dp.toPx()
    ranges.forEach { range ->
        val color = exStudyMarkColor(range.status, dark)
        if (color.alpha <= 0f) return@forEach
        val s = range.start.coerceIn(0, len)
        val e = range.end.coerceIn(0, len)
        if (e <= s) return@forEach
        val firstLine = layout.getLineForOffset(s)
        val lastLine = layout.getLineForOffset(e - 1)
        for (ln in firstLine..lastLine) {
            val a = maxOf(s, layout.getLineStart(ln))
            val b = minOf(e, layout.getLineEnd(ln))
            if (b <= a) continue
            val left = layout.getBoundingBox(a).left
            val right = layout.getBoundingBox(b - 1).right
            val y = layout.getLineBaseline(ln) + fontPx * 0.14f
            drawLine(color, Offset(left, y), Offset(right, y), strokeWidth = stroke)
        }
    }
}

/**
 * 字幕 / 文字稿：
 * - 普通：顶栏（返回 / 语言段控 EN·简中 / 更多 / 展开）+ 当前句放大 + 底部迷你胶囊；
 * - 全屏专注：隐去顶栏与迷你胶囊，当前句 28sp 居中、上一句/下一句低对比作上下文，右上退出钮；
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
    val remotePlayer = LocalExRemotePlayerStyle.current
    val remoteLyric = LocalExRemoteLyricStyle.current
    val effectivePlayer = effectiveExPlayerStyle(remotePlayer, state.playerStyle)
    val apple = isApplePodcastStyle(effectivePlayer)
    val lyricPage = state.trRadioLyrics || state.musicPlayMode != null
    // 自定义歌词样式在 Apple 播放页下仍保留暗底，但改用带主色的暗色表现力色板，
    // 让表现力 / 圆封面 / 沉浸与设置预览一样有主色强调，而不是被压成纯黑白灰。
    val accentLyric = apple && lyricPage &&
        effectiveExLyricStyle(remoteLyric, state.lyricStyle, effectivePlayer) != ExLyricStyle.Apple
    val archetype = themeTranscriptArchetype(LocalExTheme.current)
    val body: @Composable () -> Unit = {
        when {
            // 电台歌词：与播客文字稿共用同一套整页版式 / 专注模式 / 行组件。
            state.trRadioLyrics -> ExRadioLyricsTranscript(state, send, bass, modifier)
            // 插件音乐歌词：同样套用歌词样式与预览页的分层，不再落回播客文字稿版式。
            state.musicPlayMode != null -> ExMusicLyricsTranscript(state, send, bass, modifier)
            archetype == "paper" -> ExThemeTranscriptPaper(state, send, bass, modifier)
            archetype == "split" -> ExThemeTranscriptSplit(state, send, bass, modifier)
            archetype == "focus" || state.trFocus -> ExTranscriptFocus(state, send, bass, modifier)
            else -> ExTranscriptNormal(state, send, bass, modifier)
        }
    }
    when {
        accentLyric -> ExLyricAccentDarkTheme { body() }
        apple -> ExApplePodcastTheme { body() }
        else -> body()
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
    val current = state.transcriptActiveLine
    val vocabMarks = remember(state.vocab) { exVocabMarks(state.vocab) }
    val motionOn = LocalExpressiveMotion.current
    val freshMark = rememberFreshBookmarkStart(state.nowPlayingId, state.bookmarks)
    val apple = LocalExApplePodcastStyle.current
    // 自研「时间投影」：拖动时间条时把预览秒数投到文字稿对应句，松手提交 Seek 后清除。
    var previewSec by remember { mutableStateOf<Double?>(null) }
    Box(
        modifier
            .fillMaxSize()
            .then(if (apple) Modifier.testTag("ex-tr-apple") else Modifier)
    ) {
        if (apple) {
            ExApplePodcastBackdrop(
                modifier = Modifier.matchParentSize(),
                show = state.nowPlaying?.show,
            )
        } else {
            ExAmbient(ExAmbientMode.Transcript, Modifier.matchParentSize(), bass = bass)
        }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TranscriptHeader(state, send)
            val liveHere = state.live.here(state.nowPlayingId)
            // 本集分段（对齐经典 ReaderTabBar）：非文字稿分段用本集面板替换正文（实时识别 / 查词 / 查找 / 精听 / 时间条都不显示）。
            if (state.visibleTrTab != ExTrTab.Text) {
                ExTranscriptPanel(state, send, Modifier.weight(1f).fillMaxWidth())
            } else {
                // 实时识别直接接入原文字稿界面：不再另起识别条和独立行面板，识别行就是这套 TranscriptLines；
                // 查找 / 查词 / 精听针对原稿的功能在实时识别期间暂时收起。
                if (!liveHere) {
                    // 查词 / 本集内查找：与经典一致，两者互斥（开查找自动退查词，开查词自动收查找）。
                    // 一级页面只留查询栏或查词退出条；逐词/查词/查找入口都收进顶栏「更多」。
                    AnimatedVisibility(
                        visible = state.trSearchOpen,
                        enter = if (motionOn) {
                            fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
                                expandVertically(tween(Motion.CONTENT, easing = Motion.Decel))
                        } else {
                            EnterTransition.None
                        },
                        exit = if (motionOn) {
                            fadeOut(tween(Motion.FAST, easing = Motion.Accel)) +
                                shrinkVertically(tween(Motion.EXIT, easing = Motion.Accel))
                        } else {
                            ExitTransition.None
                        },
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            TranscriptSearchBar(state, send)
                            if (state.trSearchQuery.trim().isNotEmpty()) TranscriptSearchStatus(state, send)
                        }
                    }
                    if (!state.trSearchOpen && state.trLookup) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = ExPageGutter).padding(bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ExChip(
                                text = "退出查词",
                                onClick = { send(ExIntent.SetTrLookup(false)) },
                                selected = true,
                                height = 32.dp,
                                horizontalPadding = 12.dp,
                            )
                        }
                    }
                    // 精听四步面板 / 盲听遮稿提示 / 复读状态行（对齐经典 ReaderScreen 正文上方三段）。
                    if (state.intensive != null) ExIntensivePanel(state, send)
                    if (state.intensive?.blind == true) ExBlindHint()
                    state.repeat?.let { ExRepeatRow(it, send) }
                }
                val liveWaitingBody: @Composable (Modifier) -> Unit = { boxModifier ->
                    Box(
                        modifier = boxModifier.padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (state.live.err) {
                            ExText(
                                text = state.live.text.ifBlank { "实时识别不可用" },
                                size = 13.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                lineHeight = 20.sp,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            ExThinkingText(
                                text = if (state.live.paused) "已暂停" else "实时识别中…",
                                color = p.onSurfaceFaint,
                                size = 13.5.sp,
                                weight = FontWeight.Medium,
                            )
                        }
                    }
                }
                val linesBody: @Composable (Modifier) -> Unit = { bodyModifier ->
                    TranscriptLines(
                        state = state,
                        send = send,
                        listState = listState,
                        lines = lines,
                        current = current,
                        focus = false,
                        liveMode = liveHere,
                        contentPadding = PaddingValues(start = ExPageGutter, end = ExPageGutter, top = 6.dp, bottom = 14.dp),
                        modifier = bodyModifier.then(
                            if (state.intensive?.blind == true) Modifier.graphicsLayer { alpha = 0.16f } else Modifier
                        ),
                        lookup = state.trLookup || liveHere,
                        marks = vocabMarks,
                        previewSec = previewSec,
                        freshBookmarkSec = freshMark,
                        onWordTap = { line, word ->
                            state.nowPlayingId?.let { id ->
                                send(ExIntent.WordTap(word, id, line.en, line.zh, line.startSec))
                            }
                        },
                        onMarkTap = { _, word -> send(ExIntent.ReviewVocabWord(word)) },
                    )
                }
                // 实时识别从「等待首句」到「首句落成」走一次淡入淡出，避免整块界面硬切。
                if (liveHere && motionOn) {
                    AnimatedContent(
                        targetState = lines.isEmpty(),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        transitionSpec = {
                            fadeIn(tween(Motion.BASE, easing = Motion.Decel)) togetherWith
                                fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                        },
                        contentAlignment = Alignment.Center,
                        label = "exLiveTranscriptBody",
                    ) { waiting ->
                        if (waiting) {
                            liveWaitingBody(Modifier.fillMaxSize())
                        } else {
                            linesBody(Modifier.fillMaxSize())
                        }
                    }
                } else if (liveHere && lines.isEmpty()) {
                    liveWaitingBody(Modifier.weight(1f).fillMaxWidth())
                } else {
                    linesBody(Modifier.weight(1f).fillMaxWidth())
                }
                // 底部只留圆角进度条 + 右侧小播放/暂停键（原界面控件保留；实时识别的识别条/面板不再出现）。
                ExTranscriptTimeBar(state, send, onPreviewSec = { previewSec = it })
            }
        }
    }
}

@Composable
private fun TranscriptHeader(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val ep = state.nowPlaying
    val liveHere = state.live.here(state.nowPlayingId)
    val motionOn = LocalExpressiveMotion.current && state.motion
    // 分段栏展开 / 收起：初次进入默认收起，把正文让给文字稿；按节目记忆本次会话内的展开偏好。
    var tabsOpen by rememberSaveable(state.nowPlayingId) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        // 第一行：返回 / 页面标题与节目名 / 分段栏展开收起 / 更多 / 专注。
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp).height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 与二级页 ExTopBar 同口径：透明底图标键，不加实心圆容器，避免在播放页渐变上压出三块黑斑。
            ExIconButton(
                icon = MpIconKind.Back,
                contentDescription = "返回正在播放",
                onClick = { send(ExIntent.CloseTranscript) },
                size = 40.dp,
                iconSize = 20.dp,
                glass = false,
                tint = p.onSurface,
            )
            Column(
                modifier = Modifier.weight(1f).padding(start = 2.dp, end = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                ExText(
                    text = if (liveHere) "字幕与文字稿 · 实时" else "字幕与文字稿",
                    size = 16.sp,
                    weight = FontWeight.ExtraBold,
                    color = if (liveHere && !state.live.err) p.primary else p.onSurface,
                    letterSpacing = (-0.1).sp,
                    maxLines = 1,
                    lineHeight = 19.sp,
                )
                if (liveHere) {
                    Spacer(Modifier.height(1.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!state.live.err) {
                            ExLivePulseDot(active = !state.live.paused)
                            Spacer(Modifier.width(5.dp))
                        }
                        ExLiveStatusText(
                            live = state.live,
                            color = p.onSurfaceVariant,
                            size = 11.sp,
                            weight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                } else {
                    val showName = ep?.show?.name.orEmpty()
                    if (showName.isNotBlank()) {
                        Spacer(Modifier.height(1.dp))
                        ExText(
                            text = showName,
                            size = 11.5.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 1,
                            lineHeight = 14.sp,
                        )
                    }
                }
            }
            // 三个顶栏动作键同组：统一 20dp、同一 1.9 圆头笔画与 onSurface 色，避免展开箭头显得发灰偏小。
            ExGlyphButton(
                // 展开时双箭头向内（可收起），收起时向外（可展开），由按钮自带交叉淡切换。
                glyph = if (tabsOpen) ExGlyphKind.UnfoldLess else ExGlyphKind.UnfoldMore,
                contentDescription = if (tabsOpen) "收起分段栏" else "展开分段栏",
                onClick = { tabsOpen = !tabsOpen },
                size = 40.dp,
                iconSize = 20.dp,
                glass = false,
                tint = p.onSurface,
            )
            ExGlyphButton(
                glyph = ExGlyphKind.MoreDots,
                contentDescription = "更多",
                onClick = { send(ExIntent.OpenTrMore) },
                size = 40.dp,
                iconSize = 20.dp,
                glass = false,
                tint = p.onSurface,
            )
            ExGlyphButton(
                glyph = ExGlyphKind.Expand,
                contentDescription = "全屏专注",
                onClick = { send(ExIntent.SetTrFocus(true)) },
                size = 40.dp,
                iconSize = 20.dp,
                glass = false,
                tint = p.onSurface,
            )
        }
        // 第二行：分段键占满标题左侧起点到右缘的整条功能轨道，与首行形成同一块顶栏；
// 图标在轨道内等距居中，而不是无容器地铺满整屏。
        AnimatedVisibility(
            visible = tabsOpen,
            enter = if (motionOn) {
                fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
                    expandVertically(tween(Motion.CONTENT, easing = Motion.Decel))
            } else {
                EnterTransition.None
            },
            exit = if (motionOn) {
                fadeOut(tween(Motion.FAST, easing = Motion.Accel)) +
                    shrinkVertically(tween(Motion.EXIT, easing = Motion.Accel))
            } else {
                ExitTransition.None
            },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 52.dp, end = 8.dp, bottom = 6.dp)
                    .height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ex-tr-tabs-track")
                        .clip(RoundedCornerShape(25.dp))
                        .background(p.surfaceHigh.copy(alpha = if (p.dark) 0.50f else 0.72f))
                        .padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExTranscriptTabs(state, send, Modifier.fillMaxWidth())
                }
            }
        }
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
    val metrics = remember(state.readerFontSp, state.readerLead, state.readerParaDp) {
        exReaderMetrics(state.readerFontSp, state.readerLead, state.readerParaDp)
    }
    val lines = state.transcript
    val active = state.transcriptActiveLine
    val liveHere = state.live.here(state.nowPlayingId)
    val vocabMarks = remember(state.vocab) { exVocabMarks(state.vocab) }
    // 句间静音 / 稿尾：保留上一句作为专注中心，避免整屏失去当前句；逐词高亮只在真正处于句内时开启。
    var held by remember(state.nowPlayingId, lines.size) { mutableIntStateOf(-1) }
    if (active >= 0) held = active
    val current = when {
        lines.isEmpty() -> -1
        active >= 0 -> active
        held >= 0 -> held
        else -> state.currentLine.coerceIn(0, lines.lastIndex)
    }
    val motionOn = LocalExpressiveMotion.current && state.motion
    // 自研「句带换气」：换句时整块专注文字 ≤6dp 轻跟位再回落。
    val breath = rememberLineBreathShift(current, motionOn)
    val freshMark = rememberFreshBookmarkStart(state.nowPlayingId, state.bookmarks)
    val apple = LocalExApplePodcastStyle.current
    Box(
        modifier
            .fillMaxSize()
            .then(if (apple) Modifier.testTag("ex-tr-apple") else Modifier)
    ) {
        if (apple) {
            ExApplePodcastBackdrop(
                modifier = Modifier.matchParentSize(),
                show = state.nowPlaying?.show,
            )
        } else {
            ExAmbient(ExAmbientMode.TranscriptFocus, Modifier.matchParentSize(), bass = bass)
        }
        val loading = state.transcriptLoading && lines.isEmpty()
        ExSkeletonReveal(
            loading = loading,
            modifier = Modifier.fillMaxSize(),
            skeleton = {
                val wave = rememberExSkeletonWave()
                // 专注模式只给当前句一条主文本块 + 一条译语块：保留版式层级，省略时间/书签等细碎占位。
                Box(Modifier.fillMaxSize().testTag("ex-skeleton"), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier.width(280.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ExSkeletonBlock(
                            modifier = Modifier.width(244.dp).height(20.dp),
                            wave = wave,
                            phase = 0,
                            shape = RoundedCornerShape(6.dp),
                        )
                        ExSkeletonBlock(
                            modifier = Modifier.width(184.dp).height(20.dp),
                            wave = wave,
                            phase = 1,
                            shape = RoundedCornerShape(6.dp),
                        )
                        ExSkeletonBlock(
                            modifier = Modifier.width(126.dp).height(11.dp),
                            wave = wave,
                            phase = 2,
                        )
                    }
                }
            },
            content = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (current < 0) {
            if (liveHere) {
                if (state.live.err) {
                    ExText(
                        text = state.live.text.ifBlank { "实时识别不可用" },
                        size = 15.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    )
                } else {
                    ExThinkingText(
                        text = if (state.live.paused) "已暂停" else "实时识别中…",
                        color = p.onSurfaceVariant,
                        size = 15.sp,
                        weight = FontWeight.Medium,
                        dotColor = p.primary,
                        active = !state.live.paused,
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    )
                }
            } else {
                // 空稿 / 加载失败：居中空态；失败时给重试入口，真实无稿不显示重试。
                TranscriptEmptyNotice(
                    state = state,
                    send = send,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    centered = true,
                )
            }
        } else {
            val zh = state.trLang == ExTrLang.Zh && state.bilingual
            val focusBody: @Composable (Int) -> Unit = focus@{ idx ->
                val line = lines.getOrNull(idx) ?: return@focus
                val marked = state.bookmarks.any {
                    it.episodeId == state.nowPlayingId && kotlin.math.abs(it.startSec - line.startSec) < 0.05
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 96.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    lines.getOrNull(idx - 1)?.let { prev ->
                        ExFocusContextLine(line = prev, zhMode = zh, metrics = metrics)
                        Spacer(Modifier.height((metrics.paragraphGapDp * 1.45f).dp))
                    }
                    TranscriptLineItem(
                        line = line,
                        isCurrent = true,
                        focus = true,
                        zhMode = zh,
                        lookup = liveHere,
                        marks = vocabMarks,
                        onClick = { send(ExIntent.Seek(line.startMs)) },
                        onLongClick = { send(ExIntent.TrLineLongPress(idx)) },
                        onWordTap = { word ->
                            (state.live.episodeId ?: state.nowPlayingId)?.let { id ->
                                send(ExIntent.WordTap(word, id, line.en, line.zh, line.startSec))
                            }
                        },
                        onMarkTap = { word -> send(ExIntent.ReviewVocabWord(word)) },
                        wordMode = state.trWordMode && active >= 0 && idx == active,
                        wordBaseMs = state.positionMs,
                        wordPlaying = state.isPlaying,
                        wordSpeed = state.speed,
                        wordNextSec = lines.getOrNull(idx + 1)?.startSec ?: line.endSec,
                        metrics = metrics,
                        bookmarked = marked,
                        bookmarkAnimate = freshMark != null && kotlin.math.abs(freshMark - line.startSec) < 0.05,
                        motionOn = motionOn,
                        modifier = Modifier.semantics { contentDescription = "当前句：${line.en}" },
                    )
                    lines.getOrNull(idx + 1)?.let { next ->
                        Spacer(Modifier.height((metrics.paragraphGapDp * 1.45f).dp))
                        ExFocusContextLine(line = next, zhMode = zh, metrics = metrics)
                    }
                }
            }
            if (motionOn) {
                val focusShiftPx = with(LocalDensity.current) { 14.dp.roundToPx() }
                AnimatedContent(
                    targetState = current,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = ExReaderFocusMaxWidth)
                        .fillMaxWidth()
                        .graphicsLayer { translationY = breath.value.dp.toPx() },
                    transitionSpec = {
                        val forward = targetState > initialState
                        val dir = if (forward) 1 else -1
                        (fadeIn(tween(Motion.CONTENT, easing = Motion.Decel)) +
                            slideInVertically(tween(Motion.BASE, easing = Motion.Decel)) { dir * focusShiftPx }) togetherWith
                            (fadeOut(tween(Motion.FAST, easing = Motion.Accel)) +
                                slideOutVertically(tween(Motion.EXIT, easing = Motion.Accel)) { -dir * focusShiftPx / 2 })
                    },
                    contentAlignment = Alignment.Center,
                    label = "exFocusSentence",
                ) { idx -> focusBody(idx) }
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = ExReaderFocusMaxWidth)
                        .fillMaxWidth()
                        .graphicsLayer { translationY = breath.value.dp.toPx() },
                    contentAlignment = Alignment.Center,
                ) { focusBody(current) }
            }
        }
                }
            },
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

/** 专注模式上下邻句：低对比作阅读上下文，不做高斯模糊（避免整屏糊成一团与额外离屏开销）。 */
@Composable
private fun ExFocusContextLine(
    line: ExTranscriptLine,
    zhMode: Boolean,
    metrics: ExReaderMetrics = DefaultExReaderMetrics,
) {
    val p = exPalette()
    val plainEn = remember(line.words, line.en) {
        if (line.words.isEmpty()) line.en else line.words.joinToString(" ") { it.text }
    }
    Column(Modifier.fillMaxWidth()) {
        ExText(
            text = plainEn,
            size = (15f * metrics.scale).sp,
            weight = FontWeight.Medium,
            maxLines = 2,
            lineHeight = (21f * metrics.scale * metrics.leadScale).sp,
            letterSpacing = (-0.1).sp,
            color = p.onSurfaceVariant.copy(alpha = 0.34f),
        )
        if (zhMode && line.zh.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            ExText(
                text = line.zh,
                size = (12.5f * metrics.scale).sp,
                weight = FontWeight.Medium,
                maxLines = 2,
                lineHeight = (18f * metrics.scale * metrics.leadScale).sp,
                color = p.onSurfaceVariant.copy(alpha = 0.26f),
            )
        }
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
    liveMode: Boolean = false,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    lookup: Boolean = false,
    /** 生词三态索引：正文词下划线 / 忽略降透明。 */
    marks: Map<String, VocabStatus> = emptyMap(),
    onWordTap: (ExTranscriptLine, String) -> Unit = { _, _ -> },
    /** 普通模式点带下划线的生词：打开复习（与查词模式的逐词查词分开）。 */
    onMarkTap: (ExTranscriptLine, String) -> Unit = { _, _ -> },
    /** 真正处于句内、可走逐词时钟的句下标（专注模式句间静音时沿用 [current] 居中但不再是 [wordCurrent]）。 */
    wordCurrent: Int = current,
    /** 拖动时间条时的预览秒数：把竖向交线投到对应句并居中跟随；松手清空。 */
    previewSec: Double? = null,
    /** 刚刚新增的书签起点秒数（触发一次书签落页）；已有书签不播动画。 */
    freshBookmarkSec: Double? = null,
) {
    val p = exPalette()
val metrics = remember(state.readerFontSp, state.readerLead, state.readerParaDp) {
        exReaderMetrics(state.readerFontSp, state.readerLead, state.readerParaDp)
    }
    val autoScroll = state.readerAutoScroll
    val motionOn = LocalExpressiveMotion.current && state.motion
    // 自研「句带换气」：换句时整条文字带 ≤6dp 轻跟位再回落（只在绘制阶段读，不触发重组）。
    val breath = rememberLineBreathShift(current, motionOn)
    // 自动居中：当前句变化 / 切换专注 / 切换语言 时把当前句滚到视口中心。
    // 书签「回到原文那一句」带定位秒数进入时，优先滚到目标行一次（与自动居中合并成单个滚动，避免并发滚动）；
    // 之后照常跟随播放位置；换集后重新生效。本集查找生效时暂停跟随（改由命中行定位），避免与查找定位打架；
    // 关闭「跟随播放自动滚动」后只保留书签定位，不再跟随播放位置滚动。
    // 自动定位不直接用高亮句：句间长静音 / 稿尾朗读结束后 transcriptActiveLine 会返回 -1（高亮刻意熄灭），
    // 但阅读位置仍应落到最后开始的那一句，否则此时打开文字稿列表会停在顶部、不跟随播放。
    val locateTarget = when {
        lines.isEmpty() -> 0
        current >= 0 -> current
        else -> state.currentLine.coerceIn(0, lines.lastIndex)
    }
    val latestCurrent by rememberUpdatedState(locateTarget)
    val jumpSec = state.trJumpSec
    val searchLive = !liveMode && state.trSearchLive
    var handledJump by remember(state.nowPlayingId) { mutableStateOf<Double?>(null) }
    LaunchedEffect(lines.size, latestCurrent, focus, state.trLang, state.nowPlayingId, jumpSec, searchLive, autoScroll) {
        if (lines.isEmpty() || searchLive) return@LaunchedEffect
        val pending = jumpSec != null && handledJump != jumpSec
        if (!pending && !autoScroll) return@LaunchedEffect
        val target = if (pending) {
            handledJump = jumpSec
            ExpressiveMapping.jumpLineIndex(lines, jumpSec!!)
        } else {
            latestCurrent
        }
        runCatching { anchorItem(listState, target, motionOn) }
    }
    // 本集查找：当前命中变化（输入 / 上一处 / 下一处）时把命中行滚到视线锚点。
    val activeHit = state.trSearchCurrentHit
    LaunchedEffect(searchLive, state.trSearchActive, activeHit) {
        if (!searchLive || activeHit == null || lines.isEmpty()) return@LaunchedEffect
        val target = activeHit.lineIndex.coerceIn(lines.indices)
        runCatching { anchorItem(listState, target, motionOn) }
    }
    val rangesEn = state.trSearchRangesEn
    val rangesZh = state.trSearchRangesZh
    val startsSec = remember(lines) { lines.map { it.startSec } }
    val projectedIndex = if (previewSec != null) Signature.projectedLineIndex(startsSec, previewSec) else -1
    // 时间投影：拖动时间条时，把对应句滚到视线锚点（与查找/自动跟随互不干扰，松开即恢复）。
    LaunchedEffect(projectedIndex, previewSec != null) {
        if (previewSec != null && projectedIndex in lines.indices) {
            runCatching { anchorItem(listState, projectedIndex, motionOn) }
        }
    }
    ExSkeletonReveal(
        loading = lines.isEmpty() && state.transcriptLoading,
        modifier = modifier,
        skeleton = {
            val wave = rememberExSkeletonWave()
            // 普通文字稿骨架对齐真实行结构：省略左侧时间戳但保留 42dp 时间列宽，
            // 右侧按句长只画 1–2 条文本块，避免整页等宽横条像占位表格。
            val rows = listOf(
                listOf(0.94f, 0.62f),
                listOf(0.86f),
                listOf(0.92f, 0.44f),
                listOf(0.88f, 0.64f),
                listOf(0.74f),
            )
            Box(
                Modifier.fillMaxSize().testTag("ex-skeleton"),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = ExReaderColumnMaxWidth)
                        .fillMaxWidth()
                        .padding(start = ExPageGutter, end = ExPageGutter, top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    rows.forEachIndexed { row, widths ->
                        Row(Modifier.fillMaxWidth()) {
                            Spacer(Modifier.width(42.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                widths.forEachIndexed { col, fraction ->
                                    ExSkeletonBlock(
                                        modifier = Modifier.fillMaxWidth(fraction).height(13.dp),
                                        wave = wave,
                                        phase = row * 2 + col,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        content = {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                if (lines.isEmpty() && !state.transcriptLoading) {
                    Box(
                        Modifier.fillMaxSize().padding(horizontal = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        TranscriptEmptyNotice(state = state, send = send, centered = true)
                    }
                } else {
                val viewportHeight = maxHeight
                val layoutDir = LocalLayoutDirection.current
                val startPad = contentPadding.calculateStartPadding(layoutDir)
                val endPad = contentPadding.calculateEndPadding(layoutDir)
                val topPad = if (lines.isEmpty()) contentPadding.calculateTopPadding() else viewportHeight * EX_READING_ANCHOR
                // 底部留出 (1 - 锚点) 视口高度，最后几句也能被滚到视线锚点，而不是卡在底部。
                val bottomPad = if (lines.isEmpty()) {
                    contentPadding.calculateBottomPadding()
                } else {
                    maxOf(
                        contentPadding.calculateBottomPadding(),
                        viewportHeight * (1f - EX_READING_ANCHOR),
                    )
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("ex-tr-list")
                        .graphicsLayer {
                            translationY = breath.value.dp.toPx()
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                        .drawWithContent {
                            drawContent()
                            // 上下缘用透明蚀刻淡出（DstOut），与任意动态取色背景 / 专辑底色自然衔接，不出现色块遮罩。
                            val fade = 20.dp.toPx()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(Color.Black, Color.Transparent),
                                    startY = 0f,
                                    endY = fade,
                                ),
                                blendMode = BlendMode.DstOut,
                            )
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black),
                                    startY = size.height - fade,
                                    endY = size.height,
                                ),
                                blendMode = BlendMode.DstOut,
                            )
                        },
                    contentPadding = PaddingValues(start = startPad, end = endPad, top = topPad, bottom = bottomPad),
                    verticalArrangement = Arrangement.spacedBy(metrics.paragraphGapDp.dp),
                ) {
                    itemsIndexed(lines, key = { i, _ -> "line-$i" }) { i, line ->
                        val hitLine = searchLive && activeHit != null && activeHit.lineIndex == i
                        val marked = state.bookmarks.any {
                            it.episodeId == state.nowPlayingId && kotlin.math.abs(it.startSec - line.startSec) < 0.05
                        }
                        val itemWrapper = Modifier.testTag("ex-tr-line-wrap-$i").then(exAnimateItem())
                        ExLiveLineReveal(
                            animate = liveMode && i == lines.lastIndex,
                            revealKey = "tr-live-${line.startSec}",
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TranscriptLineItem(
                                line = line,
                                isCurrent = i == current,
                                focus = focus,
                                zhMode = state.trLang == ExTrLang.Zh && state.bilingual,
                                lookup = lookup && !focus,
                                marks = marks,
                                onClick = { send(ExIntent.Seek(line.startMs)) },
                                onLongClick = { send(ExIntent.TrLineLongPress(i)) },
                                onWordTap = { word -> onWordTap(line, word) },
                                onMarkTap = { word -> onMarkTap(line, word) },
                                rangesEn = if (searchLive) rangesEn[i].orEmpty() else emptyList(),
                                rangesZh = if (searchLive) rangesZh[i].orEmpty() else emptyList(),
                                activeEn = if (hitLine && activeHit?.field == SearchField.EN) activeHit.range else null,
                                activeZh = if (hitLine && activeHit?.field == SearchField.ZH) activeHit.range else null,
                                wordMode = state.trWordMode && i == wordCurrent,
                                wordBaseMs = state.positionMs,
                                wordPlaying = state.isPlaying,
                                wordSpeed = state.speed,
                                wordNextSec = lines.getOrNull(i + 1)?.startSec ?: line.endSec,
                                metrics = metrics,
                                bookmarked = marked,
                                bookmarkAnimate = freshBookmarkSec != null && kotlin.math.abs(freshBookmarkSec - line.startSec) < 0.05,
                                motionOn = motionOn,
                                projected = i == projectedIndex,
                                modifier = Modifier.testTag("ex-tr-line-$i"),
                                wrapperModifier = itemWrapper,
                            )
                        }
                    }
                }
                }
            }
        },
    )
}

@Composable
internal fun TranscriptLineItem(
    line: ExTranscriptLine,
    isCurrent: Boolean,
    focus: Boolean,
    zhMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    lookup: Boolean = false,
    /** 当前行英文里命中的生词三态：给单词画下划线 / 忽略降透明。 */
    marks: Map<String, VocabStatus> = emptyMap(),
    onWordTap: (String) -> Unit = {},
    onMarkTap: (String) -> Unit = {},
    rangesEn: List<IntRange> = emptyList(),
    rangesZh: List<IntRange> = emptyList(),
    activeEn: IntRange? = null,
    activeZh: IntRange? = null,
    /** 普通模式左侧时间列；电台歌词等非时间轴文本可关闭。 */
    showTime: Boolean = true,
    /** 逐词高亮开关 / 当前播放进度（毫秒）/ 是否在播 / 倍速（逐词时钟按帧插值，500ms 桥接进度间不卡词）。 */
    wordMode: Boolean = true,
    wordBaseMs: Long = 0L,
    wordPlaying: Boolean = false,
    wordSpeed: Float = 1f,
    /** 当前句的推进截止点（下一句起点 / 末句终点）：无词级时间时按句内进度均匀点亮。 */
    wordNextSec: Double = 0.0,
/** 字号 / 行距（设置里的字幕样式）；默认值保持既有无设置版式。 */
    metrics: ExReaderMetrics = DefaultExReaderMetrics,
    /** 该句已加书签：时间戳下方显示书签标，新增时从上方 14dp 落页。 */
    bookmarked: Boolean = false,
    bookmarkAnimate: Boolean = false,
    motionOn: Boolean = true,
    /** 时间投影落到的句：左侧显示竖向交线并提亮文字，不改布局高度。 */
    projected: Boolean = false,
    modifier: Modifier = Modifier,
    /** 普通模式下承载整行与时间投影交线的外层 Box 修饰符（行本身保留 [modifier] 以便沿用行高测量）。 */
    wrapperModifier: Modifier = Modifier,
    /** 歌词主题对齐/高亮覆盖（null = 文字稿默认）。 */
    lyricAlign: ExLyricAlign? = null,
    lyricHighlight: ExLyricHighlight? = null,
    /** 歌词样式下的非当前句透明度（null = 文字稿默认 0.80）。 */
    lyricOtherAlpha: Float? = null,
) {
    val p = exPalette()
    val dim = !isCurrent
    val lyricGradient = isCurrent && lyricHighlight == ExLyricHighlight.Gradient
    val lyricSweep = lyricHighlight == ExLyricHighlight.WordSweep
    val otherEnAlpha = lyricOtherAlpha ?: 0.80f
    val otherZhAlpha = lyricOtherAlpha?.let { (it + 0.08f).coerceAtMost(0.94f) } ?: 0.88f
    // 换句时前景色平滑交接（160ms Std），字号仍按层级明确切换，避免整屏瞬间跳亮/跳暗。
    val tintSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val enTint by animateColorAsState(
        targetValue = when {
            projected -> p.onSurface
            isCurrent -> if (lyricGradient) p.primary else p.onSurface
            else -> p.onSurface.copy(alpha = otherEnAlpha)
        },
        animationSpec = tintSpec,
        label = "exTrEnTint",
    )
    val zhTint by animateColorAsState(
        targetValue = if (isCurrent || projected) p.onSurface else p.onSurface.copy(alpha = otherZhAlpha),
        animationSpec = tintSpec,
        label = "exTrZhTint",
    )
    val timeTint by animateColorAsState(
        targetValue = when {
            projected -> p.primary
            isCurrent -> p.onSurface
            // 非当前句时间戳提到 onSurfaceVariant 86%：原 onSurfaceFaint 在 11sp 下几乎读不出来。
            else -> p.onSurfaceVariant.copy(alpha = 0.86f)
        },
        animationSpec = tintSpec,
        label = "exTrTimeTint",
    )
    // 对齐 Windows `reader_full.rs`：词级稿以 words 拼成单空格正文；无词表时按空格切词兜底。
    val plainEn = remember(line.words, line.en) {
        if (line.words.isEmpty()) line.en else line.words.joinToString(" ") { it.text }
    }
    val wordActive = isCurrent && wordMode && (line.words.isNotEmpty() || line.en.isNotBlank()) &&
        rangesEn.isEmpty()
    val stateModifier = if (focus && dim) {
        Modifier.graphicsLayer {
            alpha = 0.30f
            scaleX = 0.94f
            scaleY = 0.94f
        }.blur(3.4.dp, BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }
    val press = if (focus) 0.985f else 0.99f
    // 查词模式下整行不寻址：点按交给英文文本，按词发 WordTap；长按由英文文本手势发句子操作浮层。
    val clickModifier = if (lookup) {
        Modifier.fillMaxWidth()
    } else {
        Modifier.fillMaxWidth().cleanCombinedClick(pressScale = press, highlight = 0f, onClick = onClick, onLongClick = onLongClick)
    }
    if (focus) {
        Column(
            Modifier
                .widthIn(max = ExReaderFocusMaxWidth)
                .fillMaxWidth()
                .then(clickModifier)
                .then(stateModifier)
                .then(modifier),
            horizontalAlignment = if (lyricAlign == ExLyricAlign.Center) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            if (bookmarked) {
                ExBookmarkPin(
                    marked = true,
                    animate = bookmarkAnimate,
                    motionOn = motionOn,
                    markKey = line.startMs,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            if (wordActive) {
                WordTimedLineText(
                    line = line,
                    baseMs = wordBaseMs,
                    playing = wordPlaying,
                    speed = wordSpeed,
                    nextSec = wordNextSec,
                    color = if (lyricSweep) p.primary else p.onSurface,
                    pendingColor = if (lyricSweep) p.onSurface.copy(alpha = 0.32f) else p.onSurface.copy(alpha = 0.38f),
                    pillColor = if (lyricSweep) p.primary.copy(alpha = 0.16f) else p.primary.copy(alpha = 0.22f),
                    size = metrics.focusEnSp.sp,
                    weight = FontWeight.Bold,
                    lineHeight = metrics.focusEnLineSp.sp,
                    letterSpacing = (-0.3).sp,
                    large = true,
                    motionOn = motionOn,
                    wordLookup = lookup,
                    onWordTap = onWordTap,
                    onMarkTap = onMarkTap,
                    onRowClick = onClick,
                    onLongClick = onLongClick,
                    marks = marks,
                )
            } else {
                EnLineText(
                    text = plainEn,
                    lookup = lookup,
                    onWordTap = onWordTap,
                    onMarkTap = onMarkTap,
                    onRowClick = onClick,
                    onLongClick = onLongClick,
                    marks = marks,
                    size = metrics.focusEnSp.sp,
                    weight = FontWeight.Bold,
                    lineHeight = metrics.focusEnLineSp.sp,
                    letterSpacing = (-0.3).sp,
                    color = p.onSurface,
                )
            }
            if (zhMode && line.zh.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                ExText(
                    text = line.zh,
                    size = metrics.focusZhSp.sp,
                    weight = FontWeight.Medium,
                    maxLines = Int.MAX_VALUE,
                    lineHeight = metrics.focusZhLineSp.sp,
                    letterSpacing = 0.sp,
                    color = p.onSurface.copy(alpha = 0.94f),
                    textAlign = if (lyricAlign == ExLyricAlign.Center) TextAlign.Center else TextAlign.Start,
                )
                if (line.ro.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    ExText(
                        text = line.ro,
                        size = (metrics.focusZhSp * 0.86f).sp,
                        weight = FontWeight.Medium,
                        maxLines = Int.MAX_VALUE,
                        lineHeight = (metrics.focusZhLineSp * 0.86f).sp,
                        letterSpacing = 0.sp,
                        color = p.onSurfaceVariant,
                    )
                }
            }
        }
        return
    }
    // 普通模式：时间列 + 文本列；当前句放大加粗，邻句降调；查找命中行内高亮（当前命中更亮）。
    // 平板/横屏上限宽 640dp 并居中，保持舒适的回行长度。
    Box(
        modifier = Modifier.fillMaxWidth().then(wrapperModifier),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            Modifier
                .widthIn(max = ExReaderColumnMaxWidth)
                .fillMaxWidth()
                .then(clickModifier)
                .padding(vertical = 2.dp)
                .then(modifier),
        ) {
            if (showTime && lyricAlign != ExLyricAlign.Center) {
                Column(Modifier.width(42.dp)) {
                    ExText(
                        text = ExFormat.clock(line.startMs),
                        size = 12.sp,
                        weight = FontWeight.SemiBold,
                        color = timeTint,
                        tabularNums = true,
                        modifier = Modifier.padding(top = ((if (isCurrent) 6f else 3f) * metrics.scale).dp),
                    )
                    if (bookmarked) {
                        Spacer(Modifier.height(2.dp))
                        ExBookmarkPin(
                            marked = true,
                            animate = bookmarkAnimate,
                            motionOn = motionOn,
                            markKey = line.startMs,
                        )
                    }
                }
            }
            Column(
                Modifier.weight(1f),
                horizontalAlignment = if (lyricAlign == ExLyricAlign.Center) Alignment.CenterHorizontally else Alignment.Start,
            ) {
            if (!zhMode) {
                if (wordActive) {
                    WordTimedLineText(
                        line = line,
                        baseMs = wordBaseMs,
                        playing = wordPlaying,
                        speed = wordSpeed,
                        nextSec = wordNextSec,
                        color = if (lyricSweep) p.primary else p.onSurface,
                        pendingColor = if (lyricSweep) p.onSurface.copy(alpha = 0.32f) else p.onSurface.copy(alpha = 0.40f),
                        pillColor = if (lyricSweep) p.primary.copy(alpha = 0.16f) else p.primary.copy(alpha = 0.20f),
                        size = if (isCurrent) metrics.currentEnSp.sp else metrics.normalEnSp.sp,
                        weight = FontWeight.Bold,
                        lineHeight = if (isCurrent) metrics.currentEnLineSp.sp else metrics.normalEnLineSp.sp,
                        letterSpacing = (-0.3).sp,
                        large = false,
                        motionOn = motionOn,
                        wordLookup = lookup,
                        onWordTap = onWordTap,
                        onMarkTap = onMarkTap,
                        onRowClick = onClick,
                        onLongClick = onLongClick,
                        marks = marks,
                    )
                } else if (rangesEn.isNotEmpty()) {
                    HighlightedLineText(
                        text = line.en, ranges = rangesEn, active = activeEn,
                        color = enTint,
                        size = if (isCurrent) metrics.currentEnSp.sp else metrics.normalEnSp.sp,
                        weight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                        lineHeight = if (isCurrent) metrics.currentEnLineSp.sp else metrics.normalEnLineSp.sp,
                        letterSpacing = if (isCurrent) (-0.3).sp else 0.sp,
                    )
                } else {
                    EnLineText(
                        text = if (lookup) line.en else plainEn,
                        lookup = lookup,
                        onWordTap = onWordTap,
                        onMarkTap = onMarkTap,
                        onRowClick = onClick,
                        onLongClick = onLongClick,
                        marks = marks,
                        size = if (isCurrent) metrics.currentEnSp.sp else metrics.normalEnSp.sp,
                        weight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                        lineHeight = if (isCurrent) metrics.currentEnLineSp.sp else metrics.normalEnLineSp.sp,
                        letterSpacing = if (isCurrent) (-0.3).sp else 0.sp,
                        color = enTint,
                    )
                }
            } else {
                if (wordActive) {
                    WordTimedLineText(
                        line = line,
                        baseMs = wordBaseMs,
                        playing = wordPlaying,
                        speed = wordSpeed,
                        nextSec = wordNextSec,
                        color = if (lyricSweep) p.primary else p.onSurface,
                        pendingColor = if (lyricSweep) p.onSurface.copy(alpha = 0.32f) else p.onSurface.copy(alpha = 0.40f),
                        pillColor = if (lyricSweep) p.primary.copy(alpha = 0.16f) else p.primary.copy(alpha = 0.20f),
                        size = if (isCurrent) metrics.zhCurrentEnSp.sp else metrics.zhNormalEnSp.sp,
                        weight = FontWeight.Bold,
                        lineHeight = if (isCurrent) metrics.zhCurrentEnLineSp.sp else metrics.zhNormalEnLineSp.sp,
                        letterSpacing = (-0.2).sp,
                        large = false,
                        motionOn = motionOn,
                        wordLookup = lookup,
                        onWordTap = onWordTap,
                        onMarkTap = onMarkTap,
                        onRowClick = onClick,
                        onLongClick = onLongClick,
                        marks = marks,
                    )
                } else if (rangesEn.isNotEmpty()) {
                    HighlightedLineText(
                        text = line.en, ranges = rangesEn, active = activeEn,
                        color = enTint,
                        size = if (isCurrent) metrics.zhCurrentEnSp.sp else metrics.zhNormalEnSp.sp,
                        weight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                        lineHeight = if (isCurrent) metrics.zhCurrentEnLineSp.sp else metrics.zhNormalEnLineSp.sp,
                        letterSpacing = if (isCurrent) (-0.2).sp else 0.sp,
                    )
                } else {
                    EnLineText(
                        text = if (lookup) line.en else plainEn,
                        lookup = lookup,
                        onWordTap = onWordTap,
                        onMarkTap = onMarkTap,
                        onRowClick = onClick,
                        onLongClick = onLongClick,
                        marks = marks,
                        size = if (isCurrent) metrics.zhCurrentEnSp.sp else metrics.zhNormalEnSp.sp,
                        weight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                        lineHeight = if (isCurrent) metrics.zhCurrentEnLineSp.sp else metrics.zhNormalEnLineSp.sp,
                        letterSpacing = if (isCurrent) (-0.2).sp else 0.sp,
                        color = enTint,
                    )
                }
                if (line.zh.isNotEmpty()) {
Spacer(Modifier.height(((if (isCurrent) 5f else 2f) * metrics.scale).dp))
                    if (rangesZh.isNotEmpty()) {
                        HighlightedLineText(
                            text = line.zh, ranges = rangesZh, active = activeZh,
                            color = zhTint,
                            size = if (isCurrent) metrics.currentZhSp.sp else metrics.normalZhSp.sp,
                            weight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                            lineHeight = if (isCurrent) metrics.currentZhLineSp.sp else metrics.normalZhLineSp.sp,
                            letterSpacing = 0.sp,
                        )
                    } else {
                        ExText(
                            text = line.zh,
                            size = if (isCurrent) metrics.currentZhSp.sp else metrics.normalZhSp.sp,
                            weight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = Int.MAX_VALUE,
                            lineHeight = if (isCurrent) metrics.currentZhLineSp.sp else metrics.normalZhLineSp.sp,
                            color = zhTint,
                        )
                    }
                }
                if (line.ro.isNotEmpty()) {
                    Spacer(Modifier.height((3f * metrics.scale).dp))
                    ExText(
                        text = line.ro,
                        size = if (isCurrent) (12.5f * metrics.scale).sp else (11f * metrics.scale).sp,
                        weight = FontWeight.Medium,
                        maxLines = Int.MAX_VALUE,
                        lineHeight = if (isCurrent) (18f * metrics.scale * metrics.leadScale).sp else (16f * metrics.scale * metrics.leadScale).sp,
                        letterSpacing = 0.2.sp,
                        color = p.onSurfaceFaint,
                    )
                }
            }
            }
        }
        if (projected) {
            // 时间投影竖向交线：落在被投影句的左侧，随拖动切句移动，松手消失。
            Box(
                Modifier
                    .matchParentSize()
                    .testTag("ex-time-projection")
                    .semantics { contentDescription = "时间投影" },
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .width(2.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(p.primary),
                )
            }
        }
    }
}

/**
 * 逐词高亮行（对齐 Windows `reader_full.rs` / 经典 `ReaderScreen` 的 Apple Podcasts 式词级高亮）：
 * - 活跃词 = 最后一个已开始的词（与 `WordHighlight.layout` 同口径）；已读与当前词用主文字色，未读词降透明度；
 * - 播放中用 `withFrameNanos` 在 500ms 桥接进度之间按倍速插值，词边界即时切换不卡顿；暂停时用快照进度；
 * - 当前词字形框由 `TextLayoutResult` 的基线与字号计算，圆角高亮块用 Animatable 平移，切词约 110ms 缓动。
 * 文本内容由 `line.words` 以单空格拼接（与词级时间切分同源），所以高亮区间与字形严格对应。
 */
@Composable
private fun WordTimedLineText(
    line: ExTranscriptLine,
    baseMs: Long,
    playing: Boolean,
    speed: Float,
    color: Color,
    pendingColor: Color,
    pillColor: Color,
    size: TextUnit,
    weight: FontWeight,
    lineHeight: TextUnit,
    letterSpacing: TextUnit,
    large: Boolean,
    nextSec: Double = line.endSec,
    motionOn: Boolean = true,
    /** 逐词查词（常规查词模式或实时识别）：点词发 onWordTap，长按发句子操作。 */
    wordLookup: Boolean = false,
    onWordTap: (String) -> Unit = {},
    /** 普通模式下点带下划线的生词：打开复习；未命中时退回整行点击（寻址）。 */
    onMarkTap: (String) -> Unit = {},
    onRowClick: () -> Unit = {},
    onLongClick: () -> Unit = {},
    /** 生词三态索引：给含生词的词画学习/掌握下划线，忽略词降透明。 */
    marks: Map<String, VocabStatus> = emptyMap(),
) {
    // 无词表时对齐 Windows 真壳按空格切词兜底（句内进度均匀点亮）；词表存在时原样使用。
    val words = remember(line) {
        if (line.words.isNotEmpty()) {
            line.words
        } else {
            line.en.split(' ').filter { it.isNotEmpty() }.map { WordTime(it, 0.0, 0.0) }
        }
    }
    val offsets = remember(words) {
        var cursor = 0
        words.map { w ->
            val s = cursor
            cursor += w.text.length
            val e = cursor
            cursor += 1 // 词间一个空格
            s to e
        }
    }
    var clockSec by remember(line) { mutableDoubleStateOf(baseMs / 1000.0) }
    LaunchedEffect(line, baseMs, playing, speed) {
        clockSec = baseMs / 1000.0
        if (!playing) return@LaunchedEffect
        val sp = clampWordSpeed(speed)
        var originNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (originNs == 0L) originNs = now
                val elapsedMs = (now - originNs) / 1_000_000.0
                clockSec = wordClockSec(baseMs, elapsedMs, sp)
            }
        }
    }
    val sentenceEnd = if (nextSec > line.startSec) nextSec else line.endSec
    // 只在跨过词边界时改变（派生状态），避免每帧都重建 AnnotatedString 触发整段重排。
    val activeIndex by remember(words, line.startSec, sentenceEnd) {
        derivedStateOf { activeWordIndex(words, clockSec, line.startSec, sentenceEnd) }
    }
    val (annotated, markRanges) = remember(words, activeIndex, color, pendingColor, marks) {
        val ranges = ArrayList<ExMarkRange>()
        val built = buildAnnotatedString {
            words.forEachIndexed { i, w ->
                if (i > 0) append(" ")
                val base = if (activeIndex < 0 || i > activeIndex) pendingColor else color
                val status = exWordStatus(w.text, marks)
                val c = if (status == VocabStatus.Ignored) base.copy(alpha = base.alpha * 0.55f) else base
                val start = length
                withStyle(SpanStyle(color = c)) { append(w.text) }
                if (status == VocabStatus.Learning || status == VocabStatus.Known) {
                    ranges += ExMarkRange(start, length, status)
                }
            }
        }
        built to ranges
    }
    val tapText = remember(words) { words.joinToString(" ") { it.text } }
    val latestWordTap by rememberUpdatedState(onWordTap)
    val latestMarkTap by rememberUpdatedState(onMarkTap)
    val latestRowClick by rememberUpdatedState(onRowClick)
    val latestLongClick by rememberUpdatedState(onLongClick)
    var layout by remember(line) { mutableStateOf<TextLayoutResult?>(null) }
    val dark = exPalette().dark
    val density = LocalDensity.current
    val padH = with(density) { 4.dp.toPx() }
    val radius = with(density) { (if (large) 9.dp else 7.dp).toPx() }
    val fontPx = with(density) { size.toPx() }
    val activeSpan = offsets.getOrNull(activeIndex)
    // 按字形框收紧到约 1.26em（基线上 0.92em / 基线下 0.34em），Apple 式高亮贴近文字而不是整行行高。
    val targetRect: Rect? = remember(layout, activeIndex, activeSpan, fontPx, padH) {
        val l = layout
        val span = activeSpan
        if (l == null || span == null) {
            null
        } else {
            val textLength = l.layoutInput.text.length
            val start = span.first.coerceIn(0, textLength)
            val end = span.second.coerceIn(0, textLength)
            if (end <= start) {
                null
            } else {
                val first = l.getBoundingBox(start)
                val last = l.getBoundingBox(end - 1)
                val lineIndex = l.getLineForOffset(start)
                val baseline = l.getLineBaseline(lineIndex)
                val top = baseline - fontPx * 0.92f
                val bottom = baseline + fontPx * 0.34f
                val sameLine = first.top == last.top && first.bottom == last.bottom
                val left = if (sameLine) minOf(first.left, last.left) else first.left
                val right = if (sameLine) maxOf(first.right, last.right) else first.right
                Rect(left = left - padH, top = top, right = right + padH, bottom = bottom)
            }
        }
    }
    val highlightRect = remember(line) { Animatable(Rect.Zero, Rect.VectorConverter) }
    val highlightAlpha = animateFloatAsState(
        targetValue = if (targetRect != null) 1f else 0f,
        animationSpec = if (motionOn) tween(durationMillis = Motion.PRESS, easing = Motion.Std) else snap(),
        label = "exWordHighlightAlpha",
    )
    LaunchedEffect(targetRect, motionOn) {
        val target = targetRect ?: return@LaunchedEffect
        if (!motionOn || highlightRect.value.width <= 0f) {
            highlightRect.snapTo(target)
        } else {
            highlightRect.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = Motion.PRESS, easing = Motion.Decel),
            )
        }
    }
    // 查词按下高亮：按下即锁定手指下的词并铺一层圆角强调块，松手沿用同一词。
    var lookupRect by remember(line) { mutableStateOf<Rect?>(null) }
    var lookupPressed by remember(line) { mutableStateOf(false) }
    val lookupAlpha = animateFloatAsState(
        targetValue = if (lookupPressed) 1f else 0f,
        animationSpec = if (motionOn) tween(durationMillis = Motion.FAST, easing = Motion.Std) else snap(),
        label = "exWordLookupPress",
    )
    val lookupPadH = with(density) { 3.dp.toPx() }
    val lookupPadV = with(density) { 2.dp.toPx() }
    val lookupSlopPx = with(density) { 8.dp.toPx() }
    Text(
        text = annotated,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (wordLookup || marks.isNotEmpty()) {
                    Modifier.pointerInput(line, words, wordLookup, tapText, marks) {
                        var downWord: String? = null
                        var downMarked = false
                        detectTapGestures(
                            onPress = { down ->
                                val l = layout
                                val range = if (l != null) {
                                    WordSelection.rangeAtPoint(l, tapText, down, lookupSlopPx)
                                } else {
                                    null
                                }
                                val word = range?.let { WordSelection.wordOf(tapText, it) }
                                val status = word?.let { marks[VocabStore.keyOf(it)] }
                                val marked = status != null && status != VocabStatus.Ignored
                                if (word != null) {
                                    downWord = word
                                    downMarked = !wordLookup && marked
                                    if (wordLookup || marked) {
                                        val b = WordSelection.boundsOf(l!!, range!!)
                                        lookupRect = b?.let {
                                            Rect(
                                                left = it.left - lookupPadH,
                                                top = it.top - lookupPadV,
                                                right = it.right + lookupPadH,
                                                bottom = it.bottom + lookupPadV,
                                            )
                                        }
                                        lookupPressed = lookupRect != null
                                    } else {
                                        lookupRect = null
                                        lookupPressed = false
                                    }
                                } else {
                                    downWord = null
                                    downMarked = false
                                    lookupRect = null
                                    lookupPressed = false
                                }
                                try {
                                    val released = tryAwaitRelease()
                                    if (!released) {
                                        downWord = null
                                        lookupRect = null
                                    }
                                } finally {
                                    lookupPressed = false
                                }
                            },
                            onTap = { _ ->
                                val word = downWord
                                val mark = downMarked
                                downWord = null
                                downMarked = false
                                lookupRect = null
                                when {
                                    wordLookup -> if (word != null) latestWordTap(word)
                                    mark && word != null -> latestMarkTap(word)
                                    else -> latestRowClick()
                                }
                            },
                            onLongPress = {
                                downWord = null
                                downMarked = false
                                lookupRect = null
                                lookupPressed = false
                                latestLongClick()
                            },
                        )
                    }
                } else Modifier
            )
            .drawBehind {
                val r = highlightRect.value
                val alpha = highlightAlpha.value
                if (alpha > 0.01f && r.width > 0f) {
                    drawRoundRect(
                        color = pillColor.copy(alpha = pillColor.alpha * alpha),
                        topLeft = r.topLeft,
                        size = r.size,
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
                val lr = lookupRect
                val lk = lookupAlpha.value
                if (lk > 0.01f && lr != null && lr.width > 0f) {
                    drawRoundRect(
                        color = pillColor.copy(alpha = (pillColor.alpha * 1.35f).coerceAtMost(0.40f) * lk),
                        topLeft = lr.topLeft,
                        size = lr.size,
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
                layout?.let { drawExMarkRanges(it, markRanges, fontPx, dark) }
            },
        onTextLayout = { layout = it },
        color = color,
        fontSize = size,
        fontWeight = weight,
        fontFamily = ExFontFamily,
        lineHeight = lineHeight,
        letterSpacing = letterSpacing,
    )
}

/** 查找命中高亮文本：命中区间铺主色底，当前命中更亮；其余排版参数与 [ExText] 同口径。 */
@Composable
private fun HighlightedLineText(
    text: String,
    ranges: List<IntRange>,
    active: IntRange?,
    color: Color,
    size: TextUnit,
    weight: FontWeight,
    lineHeight: TextUnit,
    letterSpacing: TextUnit,
) {
    val p = exPalette()
    val annotated = remember(text, ranges, active) {
        buildAnnotatedString {
            append(text)
            ranges.forEach { r ->
                val s = r.first.coerceIn(0, text.length)
                val e = (r.last + 1).coerceIn(s, text.length)
                if (e > s) {
                    addStyle(
                        SpanStyle(background = if (r == active) p.primary.copy(alpha = 0.46f) else p.primary.copy(alpha = 0.20f)),
                        s, e,
                    )
                }
            }
        }
    }
    Text(
        text = annotated,
        color = color,
        fontSize = size,
        fontWeight = weight,
        fontFamily = ExFontFamily,
        lineHeight = lineHeight,
        letterSpacing = letterSpacing,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 本集内查找栏：搜索图标 + 输入框 + 清除 + 取消。 */
@Composable
private fun TranscriptSearchBar(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp).padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(46.dp)
                .exGlass(RoundedCornerShape(23.dp), 23.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MpIcon(MpIconKind.Search, Modifier.size(16.dp), p.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (state.trSearchQuery.isEmpty()) {
                    ExText("在这一集里查找", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint, maxLines = 1)
                }
                BasicTextField(
                    value = state.trSearchQuery,
                    onValueChange = { send(ExIntent.SetTrSearchQuery(it)) },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(p.primary),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "在本集里查找" },
                )
            }
            if (state.trSearchQuery.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .exClick(onClick = { send(ExIntent.SetTrSearchQuery("")) }, pressScale = 0.9f, highlight = 0f)
                        .semantics { contentDescription = "清除搜索" },
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(MpIconKind.Close, Modifier.size(13.dp), p.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .height(44.dp)
                .clip(RoundedCornerShape(50))
                .exClick(onClick = { send(ExIntent.CloseTrSearch) }, pressScale = 0.95f, highlight = 0.04f)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            ExText("取消", size = 13.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
        }
    }
}

/** 查找状态行：关键词为空给占位提示 / 无命中说明 / 命中计数与当前序号 + 上一处 / 下一处。 */
@Composable
private fun TranscriptSearchStatus(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val q = state.trSearchQuery.trim()
    val hits = state.trSearchHits
    val active = state.trSearchActive.coerceIn(0, (hits.size - 1).coerceAtLeast(0))
    val status = when {
        q.isEmpty() -> "输入英文或中文关键词"
        hits.isEmpty() -> "没有匹配「$q」"
        else -> "共 ${hits.size} 处匹配 · 第 ${active + 1} 处"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 12.dp).padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ExText(
            text = status,
            size = 12.sp,
            weight = FontWeight.Medium,
            color = if (q.isNotEmpty() && hits.isEmpty()) p.onSurfaceFaint else p.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        TranscriptSearchStep(forward = false, enabled = hits.isNotEmpty(), onClick = { send(ExIntent.TrSearchStep(-1)) })
        TranscriptSearchStep(forward = true, enabled = hits.isNotEmpty(), onClick = { send(ExIntent.TrSearchStep(1)) })
    }
}

@Composable
private fun TranscriptSearchStep(forward: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val p = exPalette()
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .exClick(onClick = onClick, enabled = enabled, pressScale = 0.9f, highlight = 0.05f)
            .semantics { contentDescription = if (forward) "下一处" else "上一处" },
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(
            MpIconKind.Back,
            Modifier.size(17.dp).graphicsLayer { rotationZ = if (forward) 180f else 0f },
            if (enabled) p.onSurface else p.onSurfaceFaint.copy(alpha = 0.4f),
        )
    }
}

/** 空态 / 加载失败提示：大留白居中，失败时给重试入口，真实无稿不显示按钮。 */
@Composable
private fun TranscriptEmptyNotice(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
    centered: Boolean = false,
) {
    val p = exPalette()
    val error = state.transcriptError
    val loading = error == null && state.transcriptLoading
    Column(
        modifier = modifier,
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        MpIcon(
            MpIconKind.Book,
            Modifier.size(34.dp),
            p.onSurfaceFaint.copy(alpha = 0.56f),
        )
        Spacer(Modifier.height(14.dp))
        if (loading) {
            ExThinkingText(
                text = "正在加载文字稿…",
                color = p.onSurfaceFaint,
                size = 15.sp,
                weight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        } else {
            ExText(
                text = error ?: "暂无文字稿",
                size = 16.sp,
                weight = FontWeight.SemiBold,
                color = p.onSurfaceVariant,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                maxLines = 3,
            )
        }
        if (error != null) {
            Spacer(Modifier.height(18.dp))
            ExChip(
                text = "重试",
                onClick = { send(ExIntent.ReloadTranscript) },
                selected = true,
                height = 36.dp,
                horizontalPadding = 16.dp,
                modifier = Modifier.semantics { contentDescription = "重试加载文字稿" },
            )
        }
    }
}

/**
 * 字幕页底部圆角进度条 + 右侧小播放/暂停图标键（替代原悬浮迷你胶囊）。
 * 对齐系统媒体卡片：粗圆角轨道与纯色填充、无拇指圆点，下方左右为当前/总时长；
 * 轨道可拖动 / 点按定位，按住拖动时轨道略微变粗；右侧小按钮按住缩放，松手切换播放。
 */
@Composable
private fun ExTranscriptTimeBar(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
    onPreviewSec: (Double?) -> Unit = {},
) {
    val p = exPalette()
    val ep = state.nowPlaying ?: return
    val canSeek = ep.episode.hasAudio
    val durationMs = state.durationMs.coerceAtLeast(1L)
    val motionOn = LocalExpressiveMotion.current
    var widthPx by remember { mutableIntStateOf(0) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val dragging = dragFraction != null
    val shown = (dragFraction ?: state.progress).coerceIn(0f, 1f)
    val trackHeight by animateDpAsState(
        targetValue = if (dragging) 9.dp else 6.dp,
        animationSpec = if (motionOn) Motion.Spring.SnappyDp else snap(),
        label = "exTrTrackHeight",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = ExPageGutter, end = ExPageGutter)
            .padding(top = 4.dp, bottom = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp)
                    .onSizeChanged { widthPx = it.width }
                    .then(
                        if (canSeek) {
                            Modifier.pointerInput(ep.id, widthPx) {
                                awaitEachGesture {
                                    val down = awaitFirstDown()
                                    fun fracAt(x: Float): Float = (x / widthPx.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    dragFraction = fracAt(down.position.x)
                                    onPreviewSec(dragFraction?.let { (it * durationMs) / 1000.0 })
                                    var last = down.position.x
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (ch.pressed) {
                                            last = ch.position.x
                                            dragFraction = fracAt(last)
                                            onPreviewSec(dragFraction?.let { (it * durationMs) / 1000.0 })
                                            ch.consume()
                                        } else {
                                            break
                                        }
                                    }
                                    val target = dragFraction ?: fracAt(last)
                                    dragFraction = null
                                    onPreviewSec(null)
                                    val targetMs = (target * durationMs).toLong().coerceIn(0L, durationMs)
                                    send(ExIntent.SeekReader(targetMs))
                                }
                            }
                        } else {
                            Modifier
                        }
                    )
                    .semantics {
                        contentDescription = "播放进度"
                        progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                // 对齐系统媒体卡片的进度条：整条厚圆角轨道 + 纯色填充，不画拇指圆点；按住拖动时轨道略微变厚。
                Box(
                    Modifier.fillMaxWidth().height(trackHeight).clip(RoundedCornerShape(50))
                        .background(p.onSurface.copy(alpha = 0.20f))
                )
                Box(
                    Modifier.fillMaxWidth(shown).height(trackHeight).clip(RoundedCornerShape(50))
                        .background(p.onSurface)
                )
            }
            Spacer(Modifier.width(6.dp))
            val footerPlayActive = state.isPlaying || state.playStarting
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .testTag("ex-tr-play")
                    .exClick(onClick = { send(ExIntent.TogglePlay) }, pressScale = 0.82f, highlight = 0f)
                    .semantics { contentDescription = if (footerPlayActive) "暂停" else "播放" },
                contentAlignment = Alignment.Center,
            ) {
                ExSwapContent(target = footerPlayActive, contentAlignment = Alignment.Center) { isPlaying ->
                    MpIcon(
                        if (isPlaying) MpIconKind.Pause else MpIconKind.Play,
                        Modifier.size(19.dp),
                        p.onSurface,
                    )
                }
                if (state.playStarting) {
                    ExPlaySpinnerRing(
                        active = true,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.matchParentSize(),
                        strokeWidth = 1.5.dp,
                    )
                }
            }
        }
        // 时间已在正文左侧时间列逐句给出；进度条只保留轨道与当前句回声，不再重复一排数字。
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
    onMarkTap: (String) -> Unit = {},
    onRowClick: () -> Unit = {},
    onLongClick: () -> Unit = {},
    marks: Map<String, VocabStatus> = emptyMap(),
) {
    if (!lookup && marks.isEmpty()) {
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
    val p = exPalette()
    val dark = p.dark
    val density = LocalDensity.current
    val fontPx = with(density) { size.toPx() }
    val lookupPadH = with(density) { 3.dp.toPx() }
    val lookupPadV = with(density) { 2.dp.toPx() }
    val lookupSlopPx = with(density) { 8.dp.toPx() }
    val lookupRadius = with(density) { 7.dp.toPx() }
    val pressedColor = p.primary.copy(alpha = 0.26f)
    val (annotated, markRanges) = remember(text, color, marks) { exMarkedPlainText(text, color, marks) }
    val latestTap by rememberUpdatedState(onWordTap)
    val latestMark by rememberUpdatedState(onMarkTap)
    val latestRow by rememberUpdatedState(onRowClick)
    val latestLong by rememberUpdatedState(onLongClick)
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    var lookupRect by remember(text) { mutableStateOf<Rect?>(null) }
    var lookupPressed by remember(text) { mutableStateOf(false) }
    val lookupAlpha = animateFloatAsState(
        targetValue = if (lookupPressed) 1f else 0f,
        animationSpec = tween(durationMillis = Motion.FAST, easing = Motion.Std),
        label = "exLineLookupPress",
    )
    Text(
        text = annotated,
        color = color,
        fontSize = size,
        fontWeight = weight,
        fontFamily = ExFontFamily,
        lineHeight = lineHeight,
        letterSpacing = letterSpacing,
        onTextLayout = { layout = it },
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val lr = lookupRect
                val lk = lookupAlpha.value
                if (lk > 0.01f && lr != null && lr.width > 0f) {
                    drawRoundRect(
                        color = pressedColor.copy(alpha = pressedColor.alpha * lk),
                        topLeft = lr.topLeft,
                        size = lr.size,
                        cornerRadius = CornerRadius(lookupRadius, lookupRadius),
                    )
                }
                layout?.let { drawExMarkRanges(it, markRanges, fontPx, dark) }
            }
            .then(
                if (lookup || marks.isNotEmpty()) {
                    Modifier.pointerInput(text, lookup, marks) {
                        var downWord: String? = null
                        var downMarked = false
                        detectTapGestures(
                            onPress = { down ->
                                val l = layout
                                val range = if (l != null) {
                                    WordSelection.rangeAtPoint(l, text, down, lookupSlopPx)
                                } else {
                                    null
                                }
                                val word = range?.let { WordSelection.wordOf(text, it) }
                                val status = word?.let { marks[VocabStore.keyOf(it)] }
                                val marked = status != null && status != VocabStatus.Ignored
                                if (word != null) {
                                    downWord = word
                                    downMarked = !lookup && marked
                                    if (lookup || marked) {
                                        val b = WordSelection.boundsOf(l!!, range!!)
                                        lookupRect = b?.let {
                                            Rect(
                                                left = it.left - lookupPadH,
                                                top = it.top - lookupPadV,
                                                right = it.right + lookupPadH,
                                                bottom = it.bottom + lookupPadV,
                                            )
                                        }
                                        lookupPressed = lookupRect != null
                                    } else {
                                        lookupRect = null
                                        lookupPressed = false
                                    }
                                } else {
                                    downWord = null
                                    downMarked = false
                                    lookupRect = null
                                    lookupPressed = false
                                }
                                try {
                                    val released = tryAwaitRelease()
                                    if (!released) {
                                        downWord = null
                                        lookupRect = null
                                    }
                                } finally {
                                    lookupPressed = false
                                }
                            },
                            onTap = { _ ->
                                val word = downWord
                                val mark = downMarked
                                downWord = null
                                downMarked = false
                                lookupRect = null
                                when {
                                    lookup -> if (word != null) latestTap(word)
                                    mark && word != null -> latestMark(word)
                                    else -> latestRow()
                                }
                            },
                            onLongPress = {
                                downWord = null
                                downMarked = false
                                lookupRect = null
                                lookupPressed = false
                                latestLong()
                            },
                        )
                    }
                } else Modifier
            ),
    )
}

/** 等 LazyColumn 完成第一帧真实布局（有视口高度与条目）后再量位置，避免首次进入文字稿时拿到空 layoutInfo 不滚动。 */
private suspend fun awaitListLayout(state: LazyListState): androidx.compose.foundation.lazy.LazyListLayoutInfo =
    snapshotFlow { state.layoutInfo }.first { it.totalItemsCount > 0 && it.viewportSize.height > 0 }

/** 把 [index] 这一行滚到视口垂直中心：等首帧布局 → 量出真实行高后再补偏移；关闭界面动效时直接落位。 */
internal suspend fun centerItem(state: LazyListState, index: Int, motion: Boolean = true) {
    if (index < 0) return
    // 等布局完成后再读取行高：当前行字号放大后行高会变化，先量再算位移避免用旧高度来回抖。
    val info = awaitListLayout(state)
    val visible = info.visibleItemsInfo.firstOrNull { it.index == index }
    if (visible != null) {
        // item.offset 以 contentPadding 之后的内容区为原点：先扣掉顶部 padding 再对齐视口中心。
        val shift = (info.viewportSize.height - visible.size) / 2f - info.beforeContentPadding - visible.offset
        if (kotlin.math.abs(shift) > 1f) {
            if (motion) {
                state.animateScrollBy(-shift, tween(Motion.BASE, easing = Motion.Decel))
            } else {
                state.scrollBy(-shift)
            }
        }
        return
    }
    // 目标不在视口内：先瞬时定位到行，等该行完成布局后再把行拉到视口中心。
    state.scrollToItem(index)
    val laid = snapshotFlow {
        state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    }.filterNotNull().first()
    val shift = (state.layoutInfo.viewportSize.height - laid.size) / 2f -
        state.layoutInfo.beforeContentPadding - laid.offset
    if (kotlin.math.abs(shift) > 1f) state.scrollBy(-shift)
}

/**
 * 文字稿的「视线锚点」定位：把 [index] 的首行顶边滚到视口 [anchorFraction] 高度（默认 38%）。
 * 与按整句高度居中不同，短句、四行长句切换时新句首行始终落在同一条视线水平线上，
 * 眼睛不必跟着句子长短上下追；滚动用 [Motion.BASE] + Decel 一次落定，不弹跳。
 * 目标不在视口内时（查找跳转 / 拖动时间条 / 直播新句跨度大）仍先瞬移定位再补偿，避免掠过整屏文字。
 */
internal suspend fun anchorItem(
    state: LazyListState,
    index: Int,
    motion: Boolean = true,
    anchorFraction: Float = EX_READING_ANCHOR,
) {
    if (index < 0) return
    val info = awaitListLayout(state)
    val anchor = info.viewportSize.height * anchorFraction
    // 上方 contentPadding 已预留 anchor 高度：首行落在内容区顶边（offset=0）即对齐视线锚点。
    val targetOffset = anchor - info.beforeContentPadding
    val visible = info.visibleItemsInfo.firstOrNull { it.index == index }
    if (visible != null) {
        val shift = targetOffset - visible.offset
        if (kotlin.math.abs(shift) > 1f) {
            if (motion) {
                state.animateScrollBy(-shift, tween(Motion.BASE, easing = Motion.Decel))
            } else {
                state.scrollBy(-shift)
            }
        }
        return
    }
    state.scrollToItem(index)
    val laid = snapshotFlow {
        state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    }.filterNotNull().first()
    val shift = targetOffset - laid.offset
    if (kotlin.math.abs(shift) > 1f) state.scrollBy(-shift)
}