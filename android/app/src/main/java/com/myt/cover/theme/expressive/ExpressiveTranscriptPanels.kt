package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.Motion

/**
 * 字幕页本集分段（对齐经典 ReaderTabBar / ReaderExtraPanel）：
 * 文字稿 / 笔记 / 书签 / 生词 / 章节。非文字稿分段用本集面板替换正文，时间条与迷你胶囊之外不再叠任何东西。
 *
 * - 笔记：本集笔记（引用句 + 正文 + 出处），点行回文字稿；
 * - 书签：本集书签按时间升序（原句 + 译文 + 出处 + 时间点），点行跳到那一秒并回文字稿；
 * - 生词：整本生词按加入时间倒序（单词 + 释义 + 已掌握·学习中 + 语境句），点行切换已掌握，✕ 移除；
 * - 章节：本集章节（标题 + 起点），点行跳到该章并回文字稿；加载中 / 空各一句状态。
 *
 * 全部用留白与字重分层，不加卡片与分隔线。
 */
/** 「笔记与书签」模块关闭时，这两个本集分段一并收起，不再留入口。 */
internal val ExTrTab.needsNotesModule: Boolean
    get() = this == ExTrTab.Notes || this == ExTrTab.Marks

internal val ExUiState.visibleTrTab: ExTrTab
    get() = if (!moduleNotes && trTab.needsNotesModule) ExTrTab.Text else trTab

/** 分段图标 + 小字：无框单色图标与 10sp 标签上下排列，选中在图标下铺一层柔和圆形底、标签转 SemiBold + onSurface；直接嵌入字幕页顶栏，不再单占一行。 */
@Composable
internal fun ExTranscriptTabs(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = state.visibleTrTab
    Row(
        modifier = modifier.height(46.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ExTrTab.entries.forEach { tab ->
            if (!state.moduleNotes && tab.needsNotesModule) return@forEach
            ExTranscriptTabButton(
                tab = tab,
                selected = current == tab,
                onClick = { send(ExIntent.SetTrTab(tab)) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ExTranscriptTabButton(
    tab: ExTrTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val spec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else androidx.compose.animation.core.snap()
    val bg by animateColorAsState(
        targetValue = if (selected) p.onSurface.copy(alpha = if (p.dark) 0.10f else 0.07f) else Color.Transparent,
        animationSpec = spec,
        label = "exTrTabBg",
    )
    val tint by animateColorAsState(
        targetValue = if (selected) p.onSurface else p.onSurfaceVariant.copy(alpha = 0.66f),
        animationSpec = spec,
        label = "exTrTabTint",
    )
    // 与筛选胶囊同口径：首次组合不弹，之后每次选中从 0.90 落回 1（接近临界阻尼、无过冲）。
    val selectScale = remember { Animatable(1f) }
    var selectionReady by remember { mutableStateOf(false) }
    LaunchedEffect(selected) {
        if (!selectionReady) {
            selectionReady = true
            return@LaunchedEffect
        }
        if (!motionOn) {
            selectScale.snapTo(1f)
            return@LaunchedEffect
        }
        if (selected) {
            selectScale.snapTo(0.90f)
            selectScale.animateTo(1f, Motion.Spring.Settle)
        }
    }
    Column(
        modifier = modifier
            .height(44.dp)
            .exClick(onClick = onClick, pressScale = 0.94f, highlight = 0f)
            .semantics {
                contentDescription = tab.label
                this.selected = selected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    scaleX = selectScale.value
                    scaleY = selectScale.value
                }
                .clip(CircleShape)
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            val iconModifier = Modifier.size(15.dp)
            when (tab) {
                ExTrTab.Text -> ExGlyph(ExGlyphKind.Captions, Modifier, tint, 15.dp)
                ExTrTab.Notes -> MpIcon(MpIconKind.Note, iconModifier, tint)
                ExTrTab.Marks -> MpIcon(MpIconKind.Bookmark, iconModifier, tint)
                ExTrTab.Vocab -> MpIcon(MpIconKind.Book, iconModifier, tint)
                ExTrTab.Series -> MpIcon(MpIconKind.List, iconModifier, tint)
            }
        }
        ExText(
            text = tab.label,
            size = 10.sp,
            weight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = tint,
            maxLines = 1,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
internal fun ExTranscriptPanel(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tab = state.visibleTrTab
    if (!LocalExpressiveMotion.current) {
        ExTranscriptPanelBody(state, send, tab, modifier)
        return
    }
    AnimatedContent(
        targetState = tab,
        modifier = modifier,
        transitionSpec = {
            fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) togetherWith
                fadeOut(tween(Motion.FAST, easing = Motion.Accel))
        },
        label = "exTrPanel",
    ) { tab ->
        ExTranscriptPanelBody(state, send, tab, Modifier.fillMaxSize())
    }
}

@Composable
private fun ExTranscriptPanelBody(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    tab: ExTrTab,
    modifier: Modifier = Modifier,
) {
    val epId = state.nowPlayingId
    when (tab) {
        ExTrTab.Text -> Unit
        ExTrTab.Notes -> {
            val list = state.notes.filter { it.episodeId == epId }.sortedByDescending { it.at }
            if (list.isEmpty()) {
                ExReaderPanelEmpty("还没有笔记", modifier)
            } else {
                Column(
                    modifier = modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = ExPageGutter)
                        .padding(top = 6.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    list.forEach { note ->
                        ExReaderNoteRow(note) { send(ExIntent.SetTrTab(ExTrTab.Text)) }
                    }
                }
            }
        }
        ExTrTab.Marks -> {
            val list = state.bookmarks.filter { it.episodeId == epId }.sortedBy { it.startSec }
            if (list.isEmpty()) {
                ExReaderPanelEmpty("还没有书签", modifier)
            } else {
                Column(
                    modifier = modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = ExPageGutter)
                        .padding(top = 6.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    list.forEach { mark ->
                        ExReaderMarkRow(mark) { sec ->
                            send(ExIntent.SeekReader((sec * 1000.0).toLong()))
                            if (state.nowPlaying?.episode?.hasAudio == true) send(ExIntent.SetTrTab(ExTrTab.Text))
                        }
                    }
                }
            }
        }
        ExTrTab.Vocab -> {
            if (state.vocab.isEmpty()) {
                ExReaderPanelEmpty("生词本是空的", modifier)
            } else {
                LazyColumn(
                    modifier = modifier,
                    contentPadding = PaddingValues(start = ExPageGutter, end = 12.dp, top = 4.dp, bottom = 20.dp),
                ) {
                    items(state.vocab, key = { it.word }) { v ->
                        ExReaderVocabRow(
                            item = v,
                            onToggle = { send(ExIntent.ToggleWordKnown(v.word)) },
                            onRemove = { send(ExIntent.RemoveWord(v.word)) },
                            modifier = exAnimateItem(),
                        )
                    }
                }
            }
        }
        ExTrTab.Series -> {
            val chapters = state.chapters
            if (chapters.isEmpty()) {
                ExReaderPanelEmpty(if (state.trChaptersLoading) "正在加载章节…" else "还没有章节", modifier)
            } else {
                Column(
                    modifier = modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = ExPageGutter)
                        .padding(top = 6.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    chapters.forEach { c ->
                        val sec = c.startSec.toDouble()
                        ExReaderChapterRow(c.title, sec) {
                            send(ExIntent.SeekReader((sec * 1000.0).toLong()))
                            if (state.nowPlaying?.episode?.hasAudio == true) send(ExIntent.SetTrTab(ExTrTab.Text))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExReaderPanelEmpty(label: String, modifier: Modifier = Modifier) {
    val p = exPalette()
    val shown = modifier.exEmptyAppear(label).padding(horizontal = ExPageGutter).padding(top = 22.dp)
    if (label.endsWith("…")) {
        ExThinkingText(
            text = label,
            size = 14.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceFaint,
            modifier = shown,
        )
    } else {
        ExStateText(
            text = label,
            size = 14.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceFaint,
            modifier = shown,
        )
    }
}

/** 时间点：等宽感的主色小字（书签 / 章节行尾）。 */
@Composable
private fun ExReaderTime(sec: Double) {
    val p = exPalette()
    ExText(
        text = ExFormat.clock((sec * 1000.0).toLong().coerceAtLeast(0L)),
        size = 12.5.sp,
        weight = FontWeight.Bold,
        color = p.primary,
        maxLines = 1,
    )
}

@Composable
private fun ExReaderNoteRow(note: ExNoteItem, onClick: () -> Unit) {
    val p = exPalette()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .exClick(onClick = onClick, pressScale = 0.99f, highlight = 0.04f)
            .padding(vertical = 2.dp),
    ) {
        ExText(
            text = note.quote,
            size = 15.5.sp,
            weight = FontWeight.SemiBold,
            maxLines = 3,
            lineHeight = 23.sp,
            letterSpacing = (-0.15).sp,
        )
        if (note.body.isNotBlank()) {
            ExText(
                text = note.body,
                size = 13.sp,
                weight = FontWeight.Normal,
                color = p.onSurfaceVariant,
                maxLines = 5,
                lineHeight = 21.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (note.source.isNotBlank()) {
            ExText(
                text = note.source,
                size = 11.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                maxLines = 1,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun ExReaderMarkRow(mark: ExBookmarkItem, onSeek: (Double) -> Unit) {
    val p = exPalette()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .exClick(onClick = { onSeek(mark.startSec) }, pressScale = 0.99f, highlight = 0.04f)
            .padding(vertical = 2.dp),
    ) {
        ExText(
            text = mark.quote,
            size = 15.5.sp,
            weight = FontWeight.SemiBold,
            maxLines = 3,
            lineHeight = 23.sp,
            letterSpacing = (-0.15).sp,
        )
        if (mark.line.isNotBlank()) {
            ExText(
                text = mark.line,
                size = 13.sp,
                weight = FontWeight.Normal,
                color = p.onSurfaceVariant,
                maxLines = 3,
                lineHeight = 20.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExText(
                text = mark.source,
                size = 11.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            ExReaderTime(mark.startSec)
        }
    }
}

@Composable
private fun ExReaderVocabRow(
    item: ExVocabItem,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .exClick(onClick = onToggle, pressScale = 0.99f, highlight = 0.04f)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(top = 6.dp, bottom = 6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExText(
                    text = item.word,
                    size = 15.5.sp,
                    weight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                ExText(
                    text = item.status.label,
                    size = 11.sp,
                    weight = FontWeight.Bold,
                    color = when (item.status) {
                        com.myt.cover.reader.VocabStatus.Known -> p.primary
                        com.myt.cover.reader.VocabStatus.Learning -> p.onSurfaceVariant
                        com.myt.cover.reader.VocabStatus.Ignored -> p.onSurfaceFaint
                    },
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                )
            }
            ExText(
                text = item.meaning.ifBlank { "—" },
                size = 13.sp,
                weight = FontWeight.Normal,
                color = p.onSurfaceVariant,
                maxLines = 2,
                lineHeight = 20.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (item.context.isNotBlank()) {
                ExText(
                    text = item.context,
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 2,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "移除 ${item.word}",
            onClick = onRemove,
            size = 36.dp,
            iconSize = 15.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExReaderChapterRow(title: String, startSec: Double, onClick: () -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .exClick(onClick = onClick, pressScale = 0.99f, highlight = 0.04f)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExText(
            text = title,
            size = 15.sp,
            weight = FontWeight.SemiBold,
            maxLines = 2,
            lineHeight = 22.sp,
            letterSpacing = (-0.1).sp,
            modifier = Modifier.weight(1f),
        )
        ExReaderTime(startSec)
    }
}