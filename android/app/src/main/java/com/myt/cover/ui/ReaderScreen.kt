package com.myt.cover.ui

import com.myt.cover.*

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.feature.files.SafTextWriter
import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.TranscriptResult
import com.myt.cover.model.TranscriptSource
import com.myt.cover.model.TranscriptUiState
import com.myt.cover.reader.ReaderStyle
import com.myt.cover.reader.ReaderTextMetrics
import com.myt.cover.reader.SearchField
import com.myt.cover.reader.SearchHit
import com.myt.cover.reader.TranscriptExport
import com.myt.cover.reader.TranscriptSearch
import com.myt.cover.reader.VocabStatus
import com.myt.cover.reader.VocabStore
import com.myt.cover.reader.WordHighlight
import com.myt.cover.reader.WordPlaybackState
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val FileNameIllegalChars = Regex("[\\\\/:*?\"<>|\\r\\n]")

@Composable
fun ReaderScreen(vm: AppViewModel, episodeId: String) {
    val ep = vm.episode(episodeId) ?: return
    val show = vm.show(ep.showId)
    val state = vm.transcriptState
    LaunchedEffect(episodeId) { vm.ensureTranscript(episodeId) }
    LaunchedEffect(episodeId) { vm.ensureChapters(episodeId) }

    var searchOpen by remember(episodeId) { mutableStateOf(false) }
    var searchQuery by remember(episodeId) { mutableStateOf("") }
    var hitIndex by remember(episodeId) { mutableStateOf(0) }
    var readerSheet by remember(episodeId) { mutableStateOf(false) }
    var moreSheet by remember(episodeId) { mutableStateOf(false) }
    var exportSheet by remember(episodeId) { mutableStateOf(false) }
    var pendingExport by remember(episodeId) { mutableStateOf<Pair<String, String>?>(null) }
    var asrSheet by remember(episodeId) { mutableStateOf(false) }
    var askSheet by remember(episodeId) { mutableStateOf(false) }
    var adSheet by remember(episodeId) { mutableStateOf(false) }
    var lineTarget by remember(episodeId) { mutableStateOf<LineTarget?>(null) }
    var rdTab by remember(episodeId) { mutableStateOf("text") }
    LaunchedEffect(vm.moduleNotes) {
        if (!vm.moduleNotes && (rdTab == "notes" || rdTab == "marks")) rdTab = "text"
    }
    var wordLookupMode by remember(episodeId) { mutableStateOf(false) }
    var wordTarget by remember(episodeId) { mutableStateOf<WordTarget?>(null) }
    val searchFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val exportScope = rememberCoroutineScope()
    val writeExport: (android.net.Uri?) -> Unit = { uri ->
        val pending = pendingExport
        if (uri != null && pending != null) {
            // SAF 打开目标文件与整段写盘放到 IO 线程，完成后再回主线程提示。
            exportScope.launch {
                val ok = SafTextWriter.writeText(context, uri, pending.second)
                vm.toast(if (ok) "已导出 ${pending.first}" else "导出文字稿失败")
            }
        }
        pendingExport = null
    }
    val exportSrtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/x-subrip")
    ) { uri -> writeExport(uri) }
    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> writeExport(uri) }

    val lines = (state as? TranscriptUiState.Ready)?.result?.lines.orEmpty()
    LaunchedEffect(vm.intensiveScrollSignal) {
        if (vm.intensiveScrollSignal > 0 && lines.isNotEmpty()) {
            val posMs = if (vm.playbackState.currentMediaId == ep.id) vm.progressMs(ep) else 0L
            val currentLineIndex = findLineIndex(lines, posMs / 1000.0)
            if (currentLineIndex >= 0) {
                listState.animateScrollToItem((currentLineIndex - 1).coerceAtLeast(0))
            }
        }
    }
    LaunchedEffect(vm.readerJumpSignal, lines) {
        val target = vm.readerJumpTargetSec ?: return@LaunchedEffect
        if (lines.isNotEmpty()) {
            val idx = findLineIndex(lines, target)
            if (idx >= 0) listState.scrollToItem((idx - 1).coerceAtLeast(0))
            vm.consumeReaderJump()
        }
    }
    val hits = remember(lines, searchQuery) { TranscriptSearch.find(lines, searchQuery) }
    val activeHitIndex = if (hits.isEmpty()) 0 else hitIndex.coerceIn(0, hits.lastIndex)
    val activeHit = hits.getOrNull(activeHitIndex)
    val hitsByEn = remember(hits) { TranscriptSearch.rangesByField(hits, SearchField.EN) }
    val hitsByZh = remember(hits) { TranscriptSearch.rangesByField(hits, SearchField.ZH) }

    LaunchedEffect(searchOpen) {
        if (searchOpen) runCatching { searchFocus.requestFocus() }
    }
    LaunchedEffect(searchQuery) { hitIndex = 0 }
    LaunchedEffect(hits.size, activeHitIndex, searchOpen) {
        if (searchOpen && activeHit != null) {
            listState.animateScrollToItem((activeHit.lineIndex - 1).coerceAtLeast(0))
        }
    }

    val liveHereTop = vm.liveOn && vm.liveEpisodeId == ep.id
    TintBackground(show = show) {
        Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 3 层 chrome → 2 层：原独立状态行并进顶栏副题（等宽小字 + 薄荷点），圆钮收 36dp。
            val note = if (liveHereTop && vm.liveOn) classicLiveStatus(vm) else when (state) {
                is TranscriptUiState.Ready -> state.result.note
                is TranscriptUiState.Error -> state.message
                TranscriptUiState.Loading -> "文字稿 · 加载中"
                TranscriptUiState.Idle -> ""
            }
            val sample = state is TranscriptUiState.Ready && state.result.note.contains("示例")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = Space.S, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CircleButton(
                    icon = MpIconKind.Back,
                    contentDescription = "返回",
                    onClick = { vm.handleBack() },
                    size = 36.dp,
                    iconSize = 18.dp,
                    glass = true,
                )
                Column(modifier = Modifier.weight(1f).padding(start = 2.dp)) {
                    Text(
                        text = ep.title,
                        color = Tokens.T1,
                        fontSize = TypeScale.Body,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.2).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (sample) Tokens.T3 else Tokens.Accent)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = buildString {
                                if (show != null) append(show.name).append(" · ")
                                append(note)
                            },
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!liveHereTop) {
                    CircleButton(
                        icon = MpIconKind.Search,
                        contentDescription = "在本集里查找",
                        onClick = { searchOpen = true },
                        size = 36.dp,
                        iconSize = 18.dp,
                        glass = true,
                    )
                }
                CircleButton(
                    icon = MpIconKind.More,
                    contentDescription = "更多文字稿操作",
                    onClick = { moreSheet = true },
                    size = 36.dp,
                    iconSize = 18.dp,
                    glass = true,
                )
            }
            ReaderTabBar(
                selected = rdTab,
                onSelect = { rdTab = it },
                tabs = buildList {
                    add("text" to "文字稿")
                    if (vm.moduleNotes) {
                        add("notes" to "笔记")
                        add("marks" to "书签")
                    }
                    add("vocab" to "生词")
                    add("series" to "章节")
                },
            )
            if (rdTab == "text") {
            val liveHere = vm.liveOn && vm.liveEpisodeId == ep.id
            if (liveHere) {
                // 实时识别直接接入原文字稿界面：识别行映射成 TranscriptLine 后走同一套 TranscriptList 排版与高亮，
                // 不再另起识别条和独立行面板。
                val liveLines = vm.liveVisibleLines
                if (liveLines.isEmpty()) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = classicLiveCaption(vm),
                            color = Tokens.T3,
                            fontSize = TypeScale.Label,
                            lineHeight = 21.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    val synthetic = remember(liveLines) {
                        TranscriptResult(
                            lines = liveLines.mapIndexed { i, l ->
                                TranscriptLine(
                                    index = i,
                                    startSec = l.atSec,
                                    endSec = liveLines.getOrNull(i + 1)?.atSec ?: (l.atSec + 5.0),
                                    en = l.text,
                                    zh = "",
                                    words = emptyList(),
                                )
                            },
                            source = TranscriptSource.ASR,
                            note = "实时识别",
                        )
                    }
                    val metrics = ReaderStyle.metrics(vm.readerFontSp, vm.readerLead)
                    TranscriptList(
                        vm = vm,
                        ep = ep,
                        result = synthetic,
                        bilingual = false,
                        listState = listState,
                        metrics = metrics,
                        autoScroll = vm.autoScroll,
                        searchEn = emptyMap(),
                        searchZh = emptyMap(),
                        activeHit = null,
                        onLineLongPress = {},
                        // 实时识别行同样支持逐词点按查词（与表现力主题 Live 行为一致）。
                        wordLookupMode = true,
                        onWordTap = { wordTarget = it },
                        bottomPadding = 16.dp,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
            if (searchOpen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .glass(RoundedCornerShape(Radius.Control))
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MpIcon(MpIconKind.Search, Modifier.size(16.dp), Tokens.T2)
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text("在这一集里查找", color = Tokens.T3, fontSize = TypeScale.Body, maxLines = 1)
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = remember { TextStyle(color = Tokens.T1, fontSize = TypeScale.Body) },
                                cursorBrush = SolidColor(Tokens.Accent),
                                modifier = Modifier.fillMaxWidth().focusRequester(searchFocus).semantics { contentDescription = "在本集里查找" },
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier.size(26.dp).iconDescription("清除搜索").cleanClick { searchQuery = "" },
                                contentAlignment = Alignment.Center,
                            ) {
                                MpIcon(MpIconKind.Close, Modifier.size(13.dp), Tokens.T2)
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(Radius.Pill))
                            .cleanClick {
                                searchOpen = false
                                searchQuery = ""
                            }
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("取消", color = Tokens.T2, fontSize = TypeScale.Label, fontWeight = FontWeight.Medium)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = Space.M, end = 10.dp)
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val status = when {
                        searchQuery.isBlank() -> "输入英文或中文关键词"
                        hits.isEmpty() -> "没有匹配「${searchQuery.trim()}」"
                        else -> "共 ${hits.size} 处匹配 · 第 ${activeHitIndex + 1} 处"
                    }
                    Text(
                        text = status,
                        color = if (searchQuery.isNotBlank() && hits.isEmpty()) Tokens.T3 else Tokens.T2,
                        fontSize = TypeScale.Meta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    SearchStepButton(
                        forward = false,
                        enabled = hits.isNotEmpty(),
                        onClick = { hitIndex = TranscriptSearch.step(activeHitIndex, hits.size, -1) },
                    )
                    Spacer(Modifier.width(2.dp))
                    SearchStepButton(
                        forward = true,
                        enabled = hits.isNotEmpty(),
                        onClick = { hitIndex = TranscriptSearch.step(activeHitIndex, hits.size, 1) },
                    )
                }
            }
            // M11：查词模式改为可关闭的顶部模式条，不再用 Toast 压在正文上。
            if (wordLookupMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(Radius.Tile))
                        .background(Tokens.A10)
                        .padding(start = Space.S, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MpIcon(MpIconKind.Search, Modifier.size(14.dp), Tokens.Accent)
                    Text(
                        text = "点单词查词",
                        color = Tokens.T1,
                        fontSize = TypeScale.Meta,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "退出",
                        color = Tokens.Accent,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.Pill))
                            .cleanClick { wordLookupMode = false }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
            if (!vm.intensiveCollapsed) {
                IntensivePanel(vm, episodeId, lines)
            }
            if (vm.intensiveBlind) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.M).padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "盲听中",
                        color = Tokens.Accent,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (vm.repeatLoop != null) {
                RepeatStatusRow(
                    vm = vm,
                    modifier = Modifier.padding(horizontal = Space.M).padding(bottom = 4.dp),
                )
            }
            when (state) {
                TranscriptUiState.Idle, TranscriptUiState.Loading -> {
                    // 骨架本身已表达加载中：不再叠转圈与「正在加载文字稿…」重复提示，
                    // 只用一条主句块 + 一条短句块保留文字稿段落层级。
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth().semantics {
                            contentDescription = "正在加载文字稿"
                        },
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(
                            modifier = Modifier.width(260.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SkeletonBlock(Modifier.fillMaxWidth().height(14.dp), radius = Radius.Micro)
                            SkeletonBlock(Modifier.fillMaxWidth(0.86f).height(14.dp), radius = Radius.Micro)
                            SkeletonBlock(Modifier.fillMaxWidth(0.52f).height(11.dp), radius = Radius.Micro)
                        }
                    }
                }
                is TranscriptUiState.Error -> {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = state.message,
                            color = Tokens.T2,
                            fontSize = TypeScale.Label,
                            lineHeight = 21.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(14.dp))
                        PrimaryPill(
                            text = "重试",
                            onClick = { vm.loadTranscript(episodeId, force = true) },
                            height = 36.dp,
                            fontSize = TypeScale.Label,
                        )
                    }
                }
                is TranscriptUiState.Ready -> {
                    val result = state.result
                    if (result.lines.isEmpty()) {
                        EmptyHint("这一集的文字稿为空。", Modifier.weight(1f), icon = MpIconKind.Book)
                    } else {
                        val metrics = ReaderStyle.metrics(vm.readerFontSp, vm.readerLead)
                        val searchActive = searchOpen && searchQuery.isNotBlank()
                        TranscriptList(
                            vm = vm,
                            ep = ep,
                            result = result,
                            bilingual = vm.bilingual,
                            listState = listState,
                            metrics = metrics,
                            autoScroll = vm.autoScroll && !searchActive,
                            searchEn = if (searchOpen) hitsByEn else emptyMap(),
                            searchZh = if (searchOpen) hitsByZh else emptyMap(),
                            activeHit = if (searchOpen) activeHit else null,
                            onLineLongPress = { line ->
                                lineTarget = LineTarget(ep.id, line.en, line.zh, line.startSec)
                            },
                            wordLookupMode = wordLookupMode,
                            onWordTap = { target -> wordTarget = target },
                            bottomPadding = 16.dp,
                            modifier = Modifier.weight(1f).then(
                                if (vm.intensiveBlind) Modifier.alpha(0.16f) else Modifier
                            ),
                        )
                    }
                }
            }
            }
            } else {
                ReaderExtraPanel(
                    vm = vm,
                    ep = ep,
                    tab = rdTab,
                    onSeek = { sec ->
                        if (!ep.hasAudio) {
                            vm.toast("该集没有可播放的音频或视频地址")
                        } else {
                            val target = (sec.coerceAtLeast(0.0) * 1000.0).toLong()
                            if (vm.playbackState.currentMediaId == ep.id) vm.seekTo(target) else vm.playAndSeek(ep, target)
                            rdTab = "text"
                        }
                    },
                    onBackToText = { rdTab = "text" },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
            // 时间条作为正文下方独立页脚（不再悬浮盖字、也不再需要底部暗纱）：正文滚到底停在它上方。
            if (rdTab == "text") {
                ReaderTimeBar(vm, ep, Modifier.fillMaxWidth())
            }
        }
        }
        if (readerSheet) {
            GlassSheet(title = "阅读设置", onDismiss = { readerSheet = false }) {
                ReaderSettingsContent(vm)
            }
        }
        if (moreSheet) {
            GlassSheet(title = "更多", onDismiss = { moreSheet = false }) {
                if (liveHereTop && vm.liveOn) {
                    SheetSectionLabel("实时识别")
                    val visibleCount = vm.liveVisibleLines.size
                    SheetRow(
                        label = "复制识别文本",
                        supporting = if (visibleCount == 0) "暂无" else "$visibleCount 行",
                        onClick = { vm.liveCopy() },
                    )
                    SheetRow(
                        label = if (vm.liveErr) "关闭实时识别" else "停止实时识别",
                        onClick = {
                            moreSheet = false
                            vm.liveStop()
                        },
                    )
                }
                SheetSectionLabel("阅读")
                SheetRow(
                    label = "阅读设置",
                    value = "${vm.readerFontSp.toInt()} sp",
                    onClick = {
                        moreSheet = false
                        readerSheet = true
                    },
                )
                SheetSectionLabel("本集文字稿")
                SheetRow(
                    label = "复制全文",
                    supporting = if (lines.isEmpty()) "当前没有可复制的文字稿" else null,
                    onClick = {
                        if (lines.isEmpty()) {
                            vm.toast("当前没有可复制的文字稿")
                        } else {
                            val ok = copyPlainText(context, "文字稿", TranscriptExport.plain(lines, vm.bilingual))
                            vm.toast(if (ok) "已复制 ${lines.size} 段" else "复制失败：剪贴板不可用")
                        }
                        moreSheet = false
                    },
                )
                SheetRow(
                    label = "导出文字稿",
                    value = "SRT / JSON",
                    onClick = {
                        moreSheet = false
                        exportSheet = true
                    },
                )
                SheetRow(
                    label = "重新加载文字稿",
                    onClick = {
                        moreSheet = false
                        vm.loadTranscript(episodeId, force = true)
                        vm.toast("正在重新加载文字稿…")
                    },
                )
                SheetSectionLabel("学习工具")
                SheetRow(
                    label = if (!vm.intensiveCollapsed) "收起精听模式" else "精听模式",
                    value = if (!vm.intensiveCollapsed) "进行中" else null,
                    selected = !vm.intensiveCollapsed,
                    onClick = {
                        vm.toggleIntensive(episodeId)
                        moreSheet = false
                    },
                )
                SheetRow(
                    label = if (wordLookupMode) "退出查词" else "查词模式",
                    value = if (wordLookupMode) "已开启" else null,
                    selected = wordLookupMode,
                    onClick = {
                        wordLookupMode = !wordLookupMode
                        moreSheet = false
                    },
                )
                SheetRow(
                    label = if (vm.repeatLoop != null) "停止复读" else "复读当前句",
                    value = vm.repeatLoop?.let { "剩 ${it.left} 遍" },
                    selected = vm.repeatLoop != null,
                    onClick = {
                        if (vm.repeatLoop != null) {
                            vm.stopRepeat()
                        } else if (lines.isNotEmpty()) {
                            // 点击时再读播放进度，组合阶段不订阅 tick。
                            val pos = if (vm.playbackState.currentMediaId == ep.id) vm.progressMs(ep) else 0L
                            val idx = findLineIndex(lines, pos / 1000.0)
                            if (idx >= 0) {
                                vm.repeatLine(episodeId, idx, 3)
                            } else {
                                vm.toast("这一集还没有可复读的文字稿。")
                            }
                        } else {
                            vm.toast("这一集还没有可复读的文字稿。")
                        }
                        moreSheet = false
                    },
                )
                SheetRow(
                    label = "本集问答",
                    onClick = {
                        moreSheet = false
                        askSheet = true
                    },
                )
                SheetRow(
                    label = "广告区间",
                    onClick = {
                        moreSheet = false
                        adSheet = true
                    },
                )
                if (vm.moduleNotes) {
                    SheetRow(
                        label = "摘录当前句",
                        value = "${vm.excerpts.size} 条",
                        onClick = {
                            vm.captureExcerptHere(episodeId)
                            moreSheet = false
                        },
                    )
                    SheetRow(
                        label = "打开摘录本",
                        onClick = {
                            vm.openExcerpts()
                            moreSheet = false
                        },
                    )
                }
                SheetSectionLabel("离线")
                SheetRow(
                    label = "离线转写（Vosk）",
                    onClick = {
                        moreSheet = false
                        asrSheet = true
                    },
                )
            }
        }
        if (exportSheet) {
            val baseName = ep.title
                .replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_")
                .trim()
                .take(60)
                .ifBlank { "transcript" }
            GlassSheet(title = "导出文字稿", onDismiss = { exportSheet = false }) {
                SheetSectionLabel("选择格式")
                SheetRow(
                    label = "SRT 字幕",
                    supporting = if (lines.isEmpty()) "当前没有可导出的文字稿" else null,
                    value = if (lines.isEmpty()) null else ".srt",
                    onClick = {
                        if (lines.isEmpty()) {
                            vm.toast("当前没有可导出的文字稿")
                        } else {
                            pendingExport = "$baseName.srt" to TranscriptExport.srt(lines, vm.bilingual)
                            exportSheet = false
                            exportSrtLauncher.launch("$baseName.srt")
                        }
                    },
                )
                SheetRow(
                    label = "JSON 数据",
                    supporting = if (lines.isEmpty()) "当前没有可导出的文字稿" else null,
                    value = if (lines.isEmpty()) null else ".json",
                    onClick = {
                        if (lines.isEmpty()) {
                            vm.toast("当前没有可导出的文字稿")
                        } else {
                            pendingExport = "$baseName.json" to TranscriptExport.json(lines, vm.bilingual)
                            exportSheet = false
                            exportJsonLauncher.launch("$baseName.json")
                        }
                    },
                )
            }
        }
        if (asrSheet) {
            GlassSheet(title = "离线转写（Vosk）", onDismiss = { asrSheet = false }) {
                AsrPanel(vm, ep, onDone = { asrSheet = false })
            }
        }
        if (askSheet) {
            GlassSheet(title = "本集问答", onDismiss = { askSheet = false }) {
                AskPanel(vm, ep, lines)
            }
        }
        if (adSheet) {
            GlassSheet(title = "广告区间", onDismiss = { adSheet = false }) {
                if (lines.isEmpty()) {
                    EmptyHint("这一集还没有加载文字稿，暂时无法按文本扫描广告区间。", icon = MpIconKind.Book)
                } else {
                    AdRangesPanel(vm, ep, lines)
                }
            }
        }
        lineTarget?.let { target ->
            LineActionSheet(vm = vm, target = target, onDismiss = { lineTarget = null })
        }
        wordTarget?.let { target ->
            WordLookupSheet(vm = vm, target = target, onDismiss = { wordTarget = null })
        }
    }
}

/** 查找结果上/下一处：图标化轻量按钮，无命中时禁用并降透明度。 */
@Composable
private fun SearchStepButton(forward: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .cleanClick(enabled = enabled, pressScale = 0.9f, onClick = onClick)
            .semantics { contentDescription = if (forward) "下一处" else "上一处" },
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(
            MpIconKind.Back,
            Modifier
                .size(16.dp)
                .graphicsLayer { rotationZ = if (forward) 180f else 0f },
            if (enabled) Tokens.T1 else Tokens.T3.copy(alpha = 0.35f),
        )
    }
}

/** 字幕页一级分段：左对齐下划线 tab（对齐样张 03），激活 14 ExtraBold + 2px 薄荷满宽下划线。 */
@Composable
private fun ReaderTabBar(
    selected: String,
    onSelect: (String) -> Unit,
    tabs: List<Pair<String, String>>,
) {
    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 6.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            tabs.forEach { (key, label) ->
                val active = selected == key
                Box(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .height(36.dp)
                        .cleanClick(pressScale = 0.98f, onClick = { onSelect(key) }),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Text(
                        text = label,
                        color = if (active) Tokens.T1 else Tokens.T3,
                        fontSize = if (active) TypeScale.Label else TypeScale.Caption,
                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(bottom = 11.dp),
                    )
                    if (active) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .clip(RoundedCornerShape(Radius.Pill))
                                .background(Tokens.Accent)
                        )
                    }
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(1.dp)
                .background(Color.White.copy(alpha = 0.12f))
        )
    }
}

private fun fmtClockMs(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return String.format(java.util.Locale.US, "%d:%02d", total / 60, total % 60)
}

/**
 * 字幕页底部时间条：当前时间（等宽 T2）· 3dp 轨道（12% 薄荷填充 + 10dp 白色拇指）· 剩余时间（等宽 T3）。
 * 拖拽/点击轨道即 seek；只在有音频的集上显示拇指与手势。进度读取放进 derivedStateOf，不重组正文。
 */
@Composable
private fun ReaderTimeBar(vm: AppViewModel, ep: Episode, modifier: Modifier = Modifier) {
    val posMs by remember(vm, ep.id) {
        derivedStateOf {
            if (vm.playbackState.currentMediaId == ep.id) vm.progressMs(ep).coerceAtLeast(0L) else 0L
        }
    }
    val durationMs = (ep.durationSec * 1000L).coerceAtLeast(1L)
    val fraction = (posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    var widthPx by remember { mutableIntStateOf(0) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val shown = dragFraction ?: fraction
    val canSeek = ep.hasAudio
    val thumbOffsetPx = with(LocalDensity.current) { 5.dp.roundToPx() }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = Space.S),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S),
        ) {
            Text(
                text = fmtClockMs((shown * durationMs).toLong()),
                color = Tokens.T2,
                fontSize = TypeScale.Meta,
                lineHeight = 16.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
            )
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
                                    fun fracAt(x: Float): Float =
                                        (x / widthPx.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    dragFraction = fracAt(down.position.x)
                                    var last = down.position.x
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (ch.pressed) {
                                            last = ch.position.x
                                            dragFraction = fracAt(last)
                                            ch.consume()
                                        } else {
                                            break
                                        }
                                    }
                                    val target = dragFraction ?: fracAt(last)
                                    dragFraction = null
                                    val targetMs = (target * durationMs).toLong()
                                    if (vm.playbackState.currentMediaId == ep.id) {
                                        vm.seekTo(targetMs)
                                    } else {
                                        vm.playAndSeek(ep, targetMs)
                                    }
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
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(Radius.Pill))
                        .background(Color.White.copy(alpha = 0.18f))
                )
                Box(
                    Modifier
                        .fillMaxWidth(shown.coerceIn(0f, 1f))
                        .height(3.dp)
                        .clip(RoundedCornerShape(Radius.Pill))
                        .background(Tokens.Accent)
                )
                if (canSeek) {
                    Box(
                        Modifier
                            .offset { IntOffset((shown * widthPx - thumbOffsetPx).roundToInt(), 0) }
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                }
            }
            Text(
                text = "−" + fmtClockMs((durationMs - (shown * durationMs).toLong()).coerceAtLeast(0L)),
                color = Tokens.T3,
                fontSize = TypeScale.Meta,
                lineHeight = 16.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
            )
        }
    }
}

/** 横向工具行或标签条溢出时，在最右缘做渐隐提示（对齐原型 overflow 边缘遮罩）。 */
fun Modifier.endEdgeFade(fade: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (size.width <= 0f) return@drawWithContent
        val fadePx = fade.toPx().coerceAtMost(size.width * 0.5f)
        val solidUntil = ((size.width - fadePx) / size.width).coerceIn(0f, 1f)
        drawRect(
            brush = Brush.horizontalGradient(
                0f to Color.White,
                solidUntil to Color.White,
                1f to Color.Transparent,
                startX = 0f,
                endX = size.width,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

private fun fmtSecLabel(sec: Double): String {
    val total = sec.coerceAtLeast(0.0).toInt()
    return String.format(java.util.Locale.US, "%d:%02d", total / 60, total % 60)
}

@Composable
private fun ReaderExtraPanel(
    vm: AppViewModel,
    ep: com.myt.cover.model.Episode,
    tab: String,
    onSeek: (Double) -> Unit,
    onBackToText: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val episodeNotes = remember(vm.notes, ep.id) {
        vm.notes.filter { it.episodeId == ep.id }.sortedByDescending { it.at }
    }
    val marks = remember(vm.bookmarks, ep.id) {
        vm.bookmarks.filter { it.episodeId == ep.id }.sortedBy { it.startSec }
    }
    val chapters = ep.chapters
    if (tab == "notes" && episodeNotes.isEmpty()) {
        EmptyHint("还没有笔记。", modifier, icon = MpIconKind.Note)
        return
    }
    if (tab == "marks" && marks.isEmpty()) {
        EmptyHint("还没有书签。", modifier, icon = MpIconKind.Bookmark)
        return
    }
    if (tab == "vocab") {
        if (vm.vocab.isEmpty()) {
            EmptyHint("生词本是空的。", modifier, icon = MpIconKind.Book)
            return
        }
    }
    if (tab == "series" && chapters.isEmpty()) {
        EmptyHint(
            if (vm.chaptersLoading(ep.id)) "正在加载章节…" else "还没有章节。",
            modifier,
            icon = MpIconKind.List,
        )
        return
    }
    val fmt = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()) }
    if (tab == "vocab") {
        // 生词本最多 1000 条：用 LazyColumn 只组合视口内行，避免首帧全量建卡片节点。
        val vocabSorted = remember(vm.vocab) { vm.vocab.sortedByDescending { it.at } }
        LazyColumn(
            modifier = modifier,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
        ) {
            items(vocabSorted, key = { it.word }) { v ->
                ReaderPanelRow(
                    icon = MpIconKind.Book,
                    title = v.word,
                    subtitle = v.meaning.ifBlank { "—" },
                    detail = buildString {
                        append(v.status.label)
                        if (v.context.isNotBlank()) append("\n${v.context}")
                    },
                    onClick = { vm.toggleVocabKnown(v.word) },
                    onRemove = { vm.removeVocab(v.word) },
                )
            }
            item { Spacer(Modifier.height(18.dp)) }
        }
        return
    }
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Space.M, vertical = 4.dp),
    ) {
        if (tab == "notes") {
            episodeNotes.forEach { note ->
                ReaderPanelRow(
                    icon = MpIconKind.Info,
                    title = note.title.ifBlank { ep.title },
                    subtitle = note.body,
                    detail = fmt.format(java.util.Date(note.at)),
                    onClick = onBackToText,
                )
            }
        } else if (tab == "marks") {
            marks.forEach { b ->
                ReaderPanelRow(
                    icon = MpIconKind.Star,
                    title = b.en.ifBlank { b.episodeTitle },
                    subtitle = b.showName.ifBlank { ep.title },
                    detail = fmtSecLabel(b.startSec),
                    onClick = { onSeek(b.startSec) },
                )
            }
        } else if (tab == "series") {
            chapters.forEach { c ->
                ReaderPanelRow(
                    icon = MpIconKind.List,
                    title = c.title,
                    subtitle = "",
                    detail = fmtSecLabel(c.startSec.toDouble()),
                    onClick = { onSeek(c.startSec.toDouble()) },
                )
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun ReaderPanelRow(
    icon: MpIconKind,
    title: String,
    subtitle: String,
    detail: String,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .cleanClick(onClick = onClick)
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(Space.S),
        ) {
            MpIcon(icon, Modifier.size(18.dp), Tokens.T3)
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Tokens.T1,
                    fontSize = TypeScale.Subtitle,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.15).sp,
                    lineHeight = 21.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = Tokens.T2,
                        fontSize = TypeScale.Caption,
                        lineHeight = 19.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Text(
                    text = detail,
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (onRemove != null) {
                Text(
                    text = "✕",
                    color = Tokens.T3,
                    fontSize = TypeScale.Caption,
                    modifier = Modifier
                        .cleanClick(onClick = onRemove)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(Tokens.Hairline)
        )
    }
}

/** 经典文字稿生词下划线区间（学习=金 / 已掌握=主色薄荷绿；已忽略只降透明不画线）。 */
private data class ReaderVocabRange(val start: Int, val end: Int, val status: VocabStatus)

private val ReaderWordRegex = Regex("[A-Za-z]+(?:['’][A-Za-z]+)*")

private fun readerVocabColor(status: VocabStatus): Color = when (status) {
    VocabStatus.Learning -> Color(0xFFE2B45A)
    VocabStatus.Known -> Tokens.Accent
    VocabStatus.Ignored -> Color.Transparent
}

/** 给经典文字稿 AnnotatedString 叠加生词三态：忽略词降透明，学习/掌握词收集下划线区间。 */
private fun annotateReaderVocab(
    base: AnnotatedString,
    lineColor: Color,
    marks: Map<String, VocabStatus>,
): Pair<AnnotatedString, List<ReaderVocabRange>> {
    if (marks.isEmpty()) return base to emptyList()
    val ranges = ArrayList<ReaderVocabRange>()
    val annotated = buildAnnotatedString {
        append(base)
        ReaderWordRegex.findAll(base.text).forEach { m ->
            val status = marks[VocabStore.keyOf(m.value)] ?: return@forEach
            if (status == VocabStatus.Ignored) {
                addStyle(
                    SpanStyle(color = lineColor.copy(alpha = lineColor.alpha * 0.55f)),
                    m.range.first,
                    m.range.last + 1,
                )
            } else {
                ranges += ReaderVocabRange(m.range.first, m.range.last + 1, status)
            }
        }
    }
    return annotated to ranges
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawReaderVocabMarks(
    layout: TextLayoutResult,
    ranges: List<ReaderVocabRange>,
    fontPx: Float,
) {
    if (ranges.isEmpty()) return
    val len = layout.layoutInput.text.length
    val stroke = 1.dp.toPx()
    ranges.forEach { range ->
        val color = readerVocabColor(range.status)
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

private fun findLineIndex(lines: List<TranscriptLine>, tSec: Double): Int {
    if (lines.isEmpty()) return -1
    var lo = 0
    var hi = lines.size - 1
    var ans = 0
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (lines[mid].startSec <= tSec) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans
}

private fun AnnotatedString.Builder.applySearchHighlight(ranges: List<IntRange>, active: IntRange?) {
    ranges.forEach { range ->
        val start = range.first.coerceIn(0, length)
        val end = (range.last + 1).coerceIn(start, length)
        if (end > start) {
            addStyle(
                SpanStyle(
                    background = Tokens.Accent.copy(alpha = if (range == active) 0.52f else 0.26f)
                ),
                start,
                end,
            )
        }
    }
}

@Composable
private fun TranscriptList(
    vm: AppViewModel,
    ep: Episode,
    result: TranscriptResult,
    bilingual: Boolean,
    listState: LazyListState,
    metrics: ReaderTextMetrics,
    autoScroll: Boolean,
    searchEn: Map<Int, List<IntRange>>,
    searchZh: Map<Int, List<IntRange>>,
    activeHit: SearchHit?,
    onLineLongPress: (TranscriptLine) -> Unit,
    wordLookupMode: Boolean,
    onWordTap: (WordTarget) -> Unit,
    bottomPadding: Dp = 32.dp,
    modifier: Modifier = Modifier,
) {
    // 只派生「当前集/当前行索引」；播放位置每 tick 变化但行索引不变时不会通知列表重组。
    val focus by remember(vm, ep.id, result.lines) {
        derivedStateOf {
            val isCurrent = vm.playbackState.currentMediaId == ep.id
            val posMs = if (isCurrent) vm.progressMs(ep) else -1L
            val idx = if (isCurrent && posMs >= 0L) findLineIndex(result.lines, posMs / 1000.0) else -1
            TranscriptFocus(isCurrent, idx)
        }
    }
    // 未在播放这一集时把首句当作视觉焦点，其余按阅读层级变暗。
    val focusIndex = if (focus.currentIndex >= 0) focus.currentIndex else 0
    LaunchedEffect(focus.currentIndex, result.lines.size, autoScroll) {
        if (autoScroll && focus.currentIndex >= 0) {
            listState.animateScrollToItem((focus.currentIndex - 2).coerceAtLeast(0))
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = bottomPadding),
    ) {
        itemsIndexed(result.lines, key = { _, line -> line.index }) { i, line ->
            val offset = i - focusIndex
            val lineColor = when {
                offset == 0 -> Tokens.T1
                offset < 0 -> Tokens.T3
                offset == 1 -> Tokens.T2
                offset == 2 -> Tokens.T3
                else -> Tokens.T4
            }
            val enRanges = searchEn[i].orEmpty()
            val zhRanges = searchZh[i].orEmpty()
            val activeEnRange = activeHit?.takeIf { it.lineIndex == i && it.field == SearchField.EN }?.range
            val activeZhRange = activeHit?.takeIf { it.lineIndex == i && it.field == SearchField.ZH }?.range
            TranscriptRow(
                vm = vm,
                ep = ep,
                line = line,
                isFocus = offset == 0,
                distance = offset,
                focusIsCurrentEp = focus.isCurrentEp,
                lineColor = lineColor,
                enRanges = enRanges,
                activeEnRange = activeEnRange,
                zhRanges = zhRanges,
                activeZhRange = activeZhRange,
                bilingual = bilingual,
                metrics = metrics,
                wordLookupMode = wordLookupMode,
                onLineLongPress = onLineLongPress,
                onWordTap = onWordTap,
            )
        }
    }
}

private data class TranscriptFocus(val isCurrentEp: Boolean, val currentIndex: Int)

/** 单行文字稿：静态行不读 tick；只有当前集焦点行内部按词时间着色时订阅播放进度。 */
@Composable
private fun TranscriptRow(
    vm: AppViewModel,
    ep: Episode,
    line: TranscriptLine,
    isFocus: Boolean,
    distance: Int,
    focusIsCurrentEp: Boolean,
    lineColor: Color,
    enRanges: List<IntRange>,
    activeEnRange: IntRange?,
    zhRanges: List<IntRange>,
    activeZhRange: IntRange?,
    bilingual: Boolean,
    metrics: ReaderTextMetrics,
    wordLookupMode: Boolean,
    onLineLongPress: (TranscriptLine) -> Unit,
    onWordTap: (WordTarget) -> Unit,
) {
    val activeWords = isFocus && focusIsCurrentEp && line.words.isNotEmpty()
    val enFontSize = if (isFocus) metrics.currentEnSp else metrics.normalEnSp
    val enLineHeight = if (isFocus) metrics.currentEnLineHeightSp else metrics.normalEnLineHeightSp
    val tSec = if (activeWords) vm.progressMs(ep) / 1000.0 else 0.0
    val wordLayout = remember(line, tSec) {
        if (activeWords) WordHighlight.layout(line.words, tSec) else WordHighlight.layout(emptyList(), 0.0)
    }
    val vocabMarks = remember(vm.vocab) {
        vm.vocab.associate { VocabStore.keyOf(it.word) to it.status }
    }
    val baseText: AnnotatedString = if (activeWords) {
        remember(line, enRanges, activeEnRange, wordLayout) {
            buildAnnotatedString {
                line.words.forEachIndexed { wi, w ->
                    if (wi > 0) append(" ")
                    val color = when (wordLayout.spans[wi].state) {
                        WordPlaybackState.PAST, WordPlaybackState.ACTIVE -> Tokens.T1
                        WordPlaybackState.PENDING -> Tokens.T2
                    }
                    withStyle(SpanStyle(color = color)) { append(w.text) }
                }
                applySearchHighlight(enRanges, activeEnRange)
            }
        }
    } else {
        remember(line, enRanges, activeEnRange) {
            buildAnnotatedString {
                append(line.en)
                applySearchHighlight(enRanges, activeEnRange)
            }
        }
    }
    val (text, vocabRanges) = remember(baseText, lineColor, vocabMarks) {
        annotateReaderVocab(baseText, lineColor, vocabMarks)
    }
    var layout by remember(line.index) { mutableStateOf<TextLayoutResult?>(null) }
    val density = LocalDensity.current
    val highlightPadH = with(density) { 4.dp.toPx() }
    val highlightRadius = with(density) { 7.dp.toPx() }
    val highlightFontPx = with(density) { enFontSize.sp.toPx() }
    val activeSpan = if (activeWords) wordLayout.activeSpan else null
    // 先按 TextLayoutResult 算当前词的字形框，再用 Animatable 在词间平移圆角高亮块。
    val targetRect: Rect? = remember(layout, activeWords, activeSpan?.start, activeSpan?.end, highlightFontPx) {
        val l = layout
        val span = activeSpan
        if (!activeWords || l == null || span == null) {
            null
        } else {
            val textLength = l.layoutInput.text.length
            val start = span.start.coerceIn(0, textLength)
            val end = span.end.coerceIn(0, textLength)
            if (end <= start) {
                null
            } else {
                val first = l.getBoundingBox(start)
                val last = l.getBoundingBox(end - 1)
                val line = l.getLineForOffset(start)
                val baseline = l.getLineBaseline(line)
                // getBoundingBox 给的是整行行高；Apple 式高亮贴近字形，按基线收紧到约 1.26em。
                val top = baseline - highlightFontPx * 0.92f
                val bottom = baseline + highlightFontPx * 0.34f
                val sameLine = first.top == last.top && first.bottom == last.bottom
                val left = if (sameLine) minOf(first.left, last.left) else first.left
                val right = if (sameLine) maxOf(first.right, last.right) else first.right
                Rect(
                    left = left - highlightPadH,
                    top = top,
                    right = right + highlightPadH,
                    bottom = bottom,
                )
            }
        }
    }
    val highlightRect = remember(line.index) { Animatable(Rect.Zero, Rect.VectorConverter) }
    val highlightAlpha = animateFloatAsState(
        targetValue = if (activeWords && targetRect != null) 1f else 0f,
        animationSpec = tween(durationMillis = Motion.PRESS, easing = Motion.Std),
        label = "wordHighlightAlpha",
    )
    // 查词模式按下时给手指下的词铺一层淡强调色高亮，松手淡出；同时保留点击/长按手势。
    var lookupRect by remember(line.index) { mutableStateOf<Rect?>(null) }
    var lookupPressed by remember(line.index) { mutableStateOf(false) }
    val lookupAlpha = animateFloatAsState(
        targetValue = if (lookupPressed) 1f else 0f,
        animationSpec = tween(durationMillis = Motion.FAST, easing = Motion.Std),
        label = "wordLookupPress",
    )
    val lookupPadH = with(density) { 3.dp.toPx() }
    val lookupPadV = with(density) { 2.dp.toPx() }
    val lookupSlopPx = with(density) { 8.dp.toPx() }
    LaunchedEffect(targetRect) {
        val target = targetRect ?: return@LaunchedEffect
        if (highlightRect.value.width <= 0f) {
            highlightRect.snapTo(target)
        } else {
            highlightRect.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = Motion.PRESS, easing = Motion.Decel),
            )
        }
    }
    val seekHere: () -> Unit = {
        if (!ep.hasAudio) {
            vm.toast("该集没有可播放的音频或视频地址")
        } else {
            val target = (line.startSec * 1000L).toLong()
            if (vm.playbackState.currentMediaId == ep.id) vm.seekTo(target) else vm.playAndSeek(ep, target)
        }
    }
    val baseModifier = if (wordLookupMode) {
        Modifier
            .fillMaxWidth()
            .pointerInput(line.index, wordLookupMode, text.text) {
                var downWord: String? = null
                detectTapGestures(
                    onPress = { down ->
                        val l = layout
                        val txt = text.text
                        val range = if (l != null) {
                            WordSelection.rangeAtPoint(l, txt, down, lookupSlopPx)
                        } else {
                            null
                        }
                        val word = range?.let { WordSelection.wordOf(txt, it) }
                        if (l != null && range != null && word != null) {
                            // 按下即锁定手指下的词并高亮，松手沿用同一词，避免中途滚动/位移造成错词。
                            downWord = word
                            val pathRect = WordSelection.boundsOf(l, range)
                            lookupRect = pathRect?.let {
                                Rect(
                                    it.left - lookupPadH,
                                    it.top - lookupPadV,
                                    it.right + lookupPadH,
                                    it.bottom + lookupPadV,
                                )
                            }
                            lookupPressed = lookupRect != null
                        } else {
                            downWord = null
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
                        downWord = null
                        lookupRect = null
                        if (word != null) {
                            onWordTap(
                                WordTarget(
                                    word = word,
                                    episodeId = ep.id,
                                    sentenceEn = line.en,
                                    sentenceZh = line.zh,
                                    startSec = line.startSec,
                                )
                            )
                        }
                    },
                    onLongPress = {
                        downWord = null
                        lookupRect = null
                        lookupPressed = false
                        onLineLongPress(line)
                    },
                )
            }
    } else {
        Modifier
            .fillMaxWidth()
            .cleanCombinedClick(
                onClick = { seekHere() },
                onLongClick = { onLineLongPress(line) },
            )
    }
    val blurDp = ReaderStyle.distantBlurDp(distance)
    val blurModifier = if (blurDp > 0f) {
        Modifier.blur(blurDp.dp, BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }
    Column(
        modifier = baseModifier.then(blurModifier).padding(vertical = 7.dp),
    ) {
        val highlightModifier = if (activeWords || lookupRect != null || vocabRanges.isNotEmpty()) {
            Modifier.drawBehind {
                val lk = lookupAlpha.value
                val lr = lookupRect
                if (lk > 0.01f && lr != null && lr.width > 0f) {
                    drawRoundRect(
                        color = Tokens.Accent.copy(alpha = 0.24f * lk),
                        topLeft = lr.topLeft,
                        size = lr.size,
                        cornerRadius = CornerRadius(highlightRadius, highlightRadius),
                    )
                }
                if (activeWords) {
                    val r = highlightRect.value
                    val alpha = highlightAlpha.value
                    if (alpha > 0.01f && r.width > 0f) {
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.20f * alpha),
                            topLeft = r.topLeft,
                            size = r.size,
                            cornerRadius = CornerRadius(highlightRadius, highlightRadius),
                        )
                    }
                }
                layout?.let { drawReaderVocabMarks(it, vocabRanges, highlightFontPx) }
            }
        } else {
            Modifier
        }
        Text(
            text = text,
            modifier = highlightModifier,
            onTextLayout = { layout = it },
            color = lineColor,
            fontSize = enFontSize.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = enLineHeight.sp,
            letterSpacing = (-0.4).sp,
        )
        if (bilingual && line.zh.isNotBlank()) {
            val zhText = remember(line, zhRanges, activeZhRange) {
                buildAnnotatedString {
                    append(line.zh)
                    applySearchHighlight(zhRanges, activeZhRange)
                }
            }
            Text(
                text = zhText,
                color = lineColor.copy(alpha = lineColor.alpha * 0.8f),
                fontSize = (if (isFocus) metrics.currentZhSp else metrics.normalZhSp).sp,
                lineHeight = (if (isFocus) metrics.currentZhLineHeightSp else metrics.normalZhLineHeightSp).sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
