package com.myt.cover.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.TranscriptResult
import com.myt.cover.model.TranscriptUiState
import com.myt.cover.reader.ReaderStyle
import com.myt.cover.reader.ReaderTextMetrics
import com.myt.cover.reader.SearchField
import com.myt.cover.reader.SearchHit
import com.myt.cover.reader.TranscriptExport
import com.myt.cover.reader.TranscriptSearch
import com.myt.cover.reader.WordHighlight
import com.myt.cover.reader.WordPlaybackState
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
    var toolsExpanded by remember(episodeId) { mutableStateOf(true) }
    var wordLookupMode by remember(episodeId) { mutableStateOf(false) }
    var wordTarget by remember(episodeId) { mutableStateOf<WordTarget?>(null) }
    val searchFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val toolScroll = rememberScrollState()
    val context = LocalContext.current
    val exportScope = rememberCoroutineScope()
    val writeExport: (android.net.Uri?) -> Unit = { uri ->
        val pending = pendingExport
        if (uri != null && pending != null) {
            // SAF 打开目标文件与整段写盘放到 IO 线程，完成后再回主线程提示。
            exportScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val out = context.contentResolver.openOutputStream(uri) ?: error("无法打开目标文件")
                        out.use { it.write(pending.second.toByteArray(Charsets.UTF_8)) }
                    }.isSuccess
                }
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

    TintBackground(show = show) {
        val hasMiniPlayer = vm.currentEpisode() != null
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .cleanClick { vm.handleBack() }
                        .clip(CircleShape)
                        .semantics { contentDescription = "返回" },
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(MpIconKind.Back, Modifier.size(20.dp), Tokens.T1)
                }
                Text(
                    text = ep.title,
                    color = Tokens.T1,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                )
                Spacer(Modifier.width(2.dp))
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .cleanClick { searchOpen = true }
                        .clip(CircleShape)
                        .semantics { contentDescription = "在本集里查找" },
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(MpIconKind.Search, Modifier.size(18.dp), Tokens.T2)
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .cleanClick { readerSheet = true }
                        .clip(CircleShape)
                        .semantics { contentDescription = "阅读设置" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Aa", color = Tokens.T1, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .cleanClick { moreSheet = true }
                        .clip(CircleShape)
                        .semantics { contentDescription = "更多文字稿操作" },
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(MpIconKind.More, Modifier.size(18.dp), Tokens.T2)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "text" to "文字稿",
                    "notes" to "笔记",
                    "marks" to "书签",
                    "vocab" to "生词",
                    "series" to "章节",
                ).forEach { (key, label) ->
                    FilterChip(
                        text = label,
                        selected = rdTab == key,
                        height = 32.dp,
                        onClick = { rdTab = key },
                    )
                }
            }
            if (rdTab == "text") {
            if (searchOpen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Tokens.A10)
                            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MpIcon(MpIconKind.Search, Modifier.size(15.dp), Tokens.T3)
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text("在这一集里查找", color = Tokens.T3, fontSize = 14.sp, maxLines = 1)
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = remember { TextStyle(color = Tokens.T1, fontSize = 14.sp) },
                                cursorBrush = SolidColor(Tokens.Accent),
                                modifier = Modifier.fillMaxWidth().focusRequester(searchFocus),
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier.size(26.dp).cleanClick { searchQuery = "" },
                                contentAlignment = Alignment.Center,
                            ) {
                                MpIcon(MpIconKind.Close, Modifier.size(13.dp), Tokens.T2)
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .cleanClick {
                                searchOpen = false
                                searchQuery = ""
                            }
                            .clip(RoundedCornerShape(999.dp))
                            .background(Tokens.A10)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("关闭", color = Tokens.T1, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val status = when {
                        searchQuery.isBlank() -> "输入英文或中文关键词"
                        hits.isEmpty() -> "没有匹配「${searchQuery.trim()}」"
                        else -> "共 ${hits.size} 处匹配 · 当前第 ${activeHitIndex + 1} 处"
                    }
                    Text(
                        text = status,
                        color = if (searchQuery.isNotBlank() && hits.isEmpty()) Tokens.T3 else Tokens.T2,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    PrimaryPill(
                        text = "上一处",
                        onClick = { hitIndex = TranscriptSearch.step(activeHitIndex, hits.size, -1) },
                        primary = false,
                        enabled = hits.isNotEmpty(),
                        height = 32.dp,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.width(6.dp))
                    PrimaryPill(
                        text = "下一处",
                        onClick = { hitIndex = TranscriptSearch.step(activeHitIndex, hits.size, 1) },
                        primary = false,
                        enabled = hits.isNotEmpty(),
                        height = 32.dp,
                        fontSize = 12.sp,
                    )
                }
            }
            val note = when (state) {
                is TranscriptUiState.Ready -> state.result.note
                is TranscriptUiState.Error -> state.message
                TranscriptUiState.Loading -> "正在加载文字稿…"
                TranscriptUiState.Idle -> ""
            }
            val sample = state is TranscriptUiState.Ready && state.result.note.contains("示例")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(5.dp)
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
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.06f))
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    text = if (toolsExpanded) "工具 · 收起" else "工具 · 展开",
                    selected = false,
                    height = 28.dp,
                    compact = true,
                    onClick = { toolsExpanded = !toolsExpanded },
                )
                if (toolsExpanded) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .then(if (toolScroll.canScrollForward) Modifier.endEdgeFade(26.dp) else Modifier)
                            .horizontalScroll(toolScroll),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            text = if (vm.intensiveCollapsed) "精听" else "精听 · 收起",
                            selected = !vm.intensiveCollapsed,
                            height = 28.dp,
                            compact = true,
                            onClick = { vm.toggleIntensive(episodeId) },
                        )
                        FilterChip(
                            text = if (wordLookupMode) "查词中 · 点单词" else "查词",
                            selected = wordLookupMode,
                            height = 28.dp,
                            compact = true,
                            onClick = {
                                wordLookupMode = !wordLookupMode
                                if (wordLookupMode) vm.toast("查词模式：点文字稿里的任意英文单词")
                            },
                        )
                        FilterChip(
                            text = "摘录当前句",
                            selected = false,
                            height = 28.dp,
                            compact = true,
                            onClick = { vm.captureExcerptHere(episodeId) },
                        )
                        FilterChip(
                            text = "摘录本 · ${vm.excerpts.size}",
                            selected = false,
                            height = 28.dp,
                            compact = true,
                            onClick = { vm.openExcerpts() },
                        )
                        FilterChip(
                            text = if (vm.repeatLoop != null) "停止复读" else "复读当前句",
                            selected = vm.repeatLoop != null,
                            height = 28.dp,
                            compact = true,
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
                            },
                        )
                        FilterChip(
                            text = "本集问答",
                            selected = false,
                            height = 28.dp,
                            compact = true,
                            onClick = { askSheet = true },
                        )
                        FilterChip(
                            text = "广告区间",
                            selected = false,
                            height = 28.dp,
                            compact = true,
                            onClick = { adSheet = true },
                        )
                    }
                }
            }
            if (!vm.intensiveCollapsed) {
                IntensivePanel(vm, episodeId, lines)
            }
            if (vm.intensiveBlind) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "盲听中：文字稿已压暗，先专注听 30 秒抓大意。",
                        color = Tokens.Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (vm.repeatLoop != null) {
                RepeatStatusRow(
                    vm = vm,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
                )
            }
            when (state) {
                TranscriptUiState.Idle, TranscriptUiState.Loading -> {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(
                            color = Tokens.Accent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = "正在加载文字稿…",
                            color = Tokens.T2,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 12.dp),
                        )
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
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(14.dp))
                        PrimaryPill(
                            text = "重试",
                            onClick = { vm.loadTranscript(episodeId, force = true) },
                            height = 36.dp,
                            fontSize = 14.sp,
                        )
                    }
                }
                is TranscriptUiState.Ready -> {
                    val result = state.result
                    if (result.lines.isEmpty()) {
                        EmptyHint("这一集的文字稿为空。", Modifier.weight(1f))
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
                            bottomPadding = if (hasMiniPlayer) 112.dp else 32.dp,
                            modifier = Modifier.weight(1f).then(
                                if (vm.intensiveBlind) Modifier.alpha(0.16f) else Modifier
                            ),
                        )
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
        }
        if (hasMiniPlayer) {
            MiniPlayerBar(
                vm = vm,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, bottom = 22.dp),
            )
        }
        if (readerSheet) {
            GlassSheet(title = "阅读设置", onDismiss = { readerSheet = false }) {
                ReaderSettingsContent(vm)
            }
        }
        if (moreSheet) {
            GlassSheet(title = "文字稿", onDismiss = { moreSheet = false }) {
                SheetSectionLabel("本集文字稿")
                SheetRow(
                    label = "复制全文",
                    supporting = if (lines.isEmpty()) "当前没有可复制的文字稿" else "${lines.size} 段 · ${if (vm.bilingual) "英中双语" else "英文原文"}",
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
                    supporting = "SRT 字幕 / JSON 数据",
                    value = "SRT / JSON",
                    onClick = {
                        moreSheet = false
                        exportSheet = true
                    },
                )
                SheetRow(
                    label = "书签列表",
                    supporting = "查看这一集保存的全部书签",
                    value = "${vm.bookmarks.count { it.episodeId == ep.id }} 条",
                    onClick = {
                        rdTab = "marks"
                        moreSheet = false
                    },
                )
                SheetSectionLabel("工具")
                SheetRow(
                    label = "阅读设置",
                    supporting = "字号、行距、双语与自动滚动",
                    onClick = {
                        moreSheet = false
                        readerSheet = true
                    },
                )
                SheetRow(
                    label = "离线转写（Vosk）",
                    supporting = "用本机离线语音识别生成本集文字稿",
                    onClick = {
                        moreSheet = false
                        asrSheet = true
                    },
                )
                SheetRow(
                    label = "重新加载文字稿",
                    supporting = "忽略缓存，重新读取内置稿或在线稿",
                    onClick = {
                        moreSheet = false
                        vm.loadTranscript(episodeId, force = true)
                        vm.toast("正在重新加载文字稿…")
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
                    supporting = if (lines.isEmpty()) "当前没有可导出的文字稿" else "${lines.size} 段 · 可导入播放器或剪辑软件",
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
                    supporting = if (lines.isEmpty()) "当前没有可导出的文字稿" else "${lines.size} 段 · 起始/结束时间与英中文本",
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
                    EmptyHint("这一集还没有加载文字稿，暂时无法按文本扫描广告区间。")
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

/** 横向工具行或标签条溢出时，在最右缘做渐隐提示（对齐原型 overflow 边缘遮罩）。 */
private fun Modifier.endEdgeFade(fade: Dp): Modifier = this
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
        EmptyHint("还没有这一集的笔记。长按文字稿里的一句，点「记一条笔记」。", modifier)
        return
    }
    if (tab == "marks" && marks.isEmpty()) {
        EmptyHint("还没有书签。长按文字稿里的一句，点「加为书签」。", modifier)
        return
    }
    if (tab == "vocab") {
        if (vm.vocab.isEmpty()) {
            EmptyHint("生词本还是空的。点阅读页上方「查词」，再点任意英文单词加入生词本。", modifier)
            return
        }
    }
    if (tab == "series" && chapters.isEmpty()) {
        EmptyHint(
            if (vm.chaptersLoading(ep.id)) "正在加载章节…" else "这一集还没有章节信息。",
            modifier,
        )
        return
    }
    val fmt = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()) }
    if (tab == "vocab") {
        // 生词本最多 1000 条：用 LazyColumn 只组合视口内行，避免首帧全量建卡片节点。
        val vocabSorted = remember(vm.vocab) { vm.vocab.sortedByDescending { it.at } }
        LazyColumn(
            modifier = modifier,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(vocabSorted, key = { it.word }) { v ->
                ReaderPanelRow(
                    icon = MpIconKind.Book,
                    title = v.word,
                    subtitle = v.meaning.ifBlank { "还没写释义，点一下可切换已掌握 / 学习中" },
                    detail = buildString {
                        append(if (v.known) "已掌握" else "学习中")
                        append(" · 点击切换状态")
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
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(onClick = onClick)
            .clip(RoundedCornerShape(14.dp))
            .background(Tokens.A06)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Tokens.A10),
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(icon, Modifier.size(17.dp), Tokens.Accent)
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = Tokens.T1,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 19.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = Tokens.T2,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            Text(
                text = detail,
                color = Tokens.T3,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (onRemove != null) {
            Text(
                text = "✕",
                color = Tokens.T3,
                fontSize = 13.sp,
                modifier = Modifier
                    .cleanClick(onClick = onRemove)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
    }
}

private fun wordAt(text: String, offset: Int): String? {
    if (text.isEmpty()) return null
    var i = offset.coerceIn(0, text.length - 1)
    if (!text[i].isLetter() && i > 0 && text[i - 1].isLetter()) i--
    while (i >= 0 && !text[i].isLetter()) i--
    if (i < 0) return null
    var l = i
    while (l > 0 && (text[l - 1].isLetter() || text[l - 1] == '\'' || text[l - 1] == '’')) l--
    var r = i
    while (r < text.length - 1 && (text[r + 1].isLetter() || text[r + 1] == '\'' || text[r + 1] == '’')) r++
    return text.substring(l, r + 1).trim('\'', '’').takeIf { it.any { ch -> ch.isLetter() } }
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
    val text: AnnotatedString = if (activeWords) {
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
        animationSpec = tween(durationMillis = 140),
        label = "wordHighlightAlpha",
    )
    LaunchedEffect(targetRect) {
        val target = targetRect ?: return@LaunchedEffect
        if (highlightRect.value.width <= 0f) {
            highlightRect.snapTo(target)
        } else {
            highlightRect.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = 110, easing = FastOutSlowInEasing),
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
            .pointerInput(line.index, wordLookupMode) {
                detectTapGestures(
                    onTap = { pos ->
                        val idx = layout?.getOffsetForPosition(pos)
                        val word = idx?.let { wordAt(text.text, it) }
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
                    onLongPress = { onLineLongPress(line) },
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
        val highlightModifier = if (activeWords) {
            Modifier.drawBehind {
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
