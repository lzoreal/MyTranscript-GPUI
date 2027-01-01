package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/**
 * 摘录与笔记：一个页面三段（摘录 / 书签 / 笔记），分别对应经典的摘录本、书签、笔记三屏。
 * - 摘录：时间区间 + 正文 + 出处；点行跳到那一集那一秒；删单条；清空（二次确认）；导出 JSON（由宿主拉起系统保存框）。
 * - 书签：原句 + 译文 + 「节目 · 第 N 秒」；点行回文字稿那一句（桥接层把定位秒数写进 [ExUiState.trJumpSec]）。
 * - 笔记：引用句 + 正文 + 「节目 · M月d日 HH:mm」；点行打开该集文字稿。
 * 三者都是列表行由留白与字重分层，不加卡片容器与分隔线。
 */
@Composable
fun ExNotesView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val tab = state.noteTab
    var confirmClear by remember { mutableStateOf(false) }
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = ExPageGutter,
                end = ExPageGutter,
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding() + 28.dp,
            ),
        ) {
            item(key = "header", contentType = "header") {
                ExTopBar(
                    title = "摘录与笔记",
                    backContentDescription = "返回播客",
                    onBack = { send(ExIntent.Back) },
                )
            }
            item(key = "tabs", contentType = "tabs") {
                ExSegment(
                    options = ExNoteTab.entries,
                    selected = tab,
                    onSelect = { send(ExIntent.SetNoteTab(it)) },
                    label = { it.label },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    trackHeight = 40.dp,
                    contentDescription = "摘录与笔记分类",
                )
            }
            when (tab) {
                ExNoteTab.Excerpts -> {
                    if (state.excerpts.isEmpty()) {
                        val canOpenTranscript = state.nowPlaying != null && state.moduleTranscript
                        val emptyAction: (() -> Unit)? = when {
                            canOpenTranscript -> ({ send(ExIntent.OpenTranscript) })
                            state.moduleDiscover -> ({ send(ExIntent.OpenDiscover) })
                            else -> null
                        }
                        item(key = "excerpt-empty") {
                            ExNotesEmpty("还没有摘录", ctaLabel = if (canOpenTranscript) "打开文字稿" else "去发现", onDiscover = emptyAction)
                        }
                    } else {
                        item(key = "excerpt-actions", contentType = "actions") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ExText(
                                    text = "${state.excerpts.size} / ${state.excerptMax}",
                                    size = 12.5.sp,
                                    weight = FontWeight.Bold,
                                    color = p.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                ExTextAction("导出", primary = true) { send(ExIntent.ExportExcerpts) }
                                ExTextAction("Markdown", primary = false) { send(ExIntent.ExportExcerptsMarkdown) }
                                Spacer(Modifier.size(4.dp))
                                ExTextAction("清空", primary = false) { confirmClear = true }
                            }
                        }
                        items(state.excerpts, key = { it.id }, contentType = { "excerpt" }) { item ->
                            ExExcerptRow(item, send, modifier = exAnimateItem())
                        }
                    }
                }
                ExNoteTab.Bookmarks -> {
                    if (state.bookmarks.isEmpty()) {
                        val canOpenTranscript = state.nowPlaying != null && state.moduleTranscript
                        val emptyAction: (() -> Unit)? = when {
                            canOpenTranscript -> ({ send(ExIntent.OpenTranscript) })
                            state.moduleDiscover -> ({ send(ExIntent.OpenDiscover) })
                            else -> null
                        }
                        item(key = "bookmark-empty") {
                            ExNotesEmpty("还没有书签", ctaLabel = if (canOpenTranscript) "打开文字稿" else "去发现", onDiscover = emptyAction)
                        }
                    } else {
                        item(key = "bookmark-gap") { Spacer(Modifier.height(8.dp)) }
                        items(state.bookmarks, key = { it.id }, contentType = { "bookmark" }) { item ->
                            ExBookmarkRow(item, send, modifier = exAnimateItem())
                        }
                    }
                }
                ExNoteTab.Notes -> {
                    if (state.notes.isEmpty()) {
                        val canOpenTranscript = state.nowPlaying != null && state.moduleTranscript
                        val emptyAction: (() -> Unit)? = when {
                            canOpenTranscript -> ({ send(ExIntent.OpenTranscript) })
                            state.moduleDiscover -> ({ send(ExIntent.OpenDiscover) })
                            else -> null
                        }
                        item(key = "note-empty") {
                            ExNotesEmpty("还没有笔记", ctaLabel = if (canOpenTranscript) "打开文字稿" else "去发现", onDiscover = emptyAction)
                        }
                    } else {
                        item(key = "note-gap") { Spacer(Modifier.height(8.dp)) }
                        items(state.notes, key = { it.key }, contentType = { "note" }) { item ->
                            ExNoteRow(item, send, modifier = exAnimateItem())
                        }
                    }
                }
            }
        }
        val showClearConfirm = confirmClear && tab == ExNoteTab.Excerpts && state.excerpts.isNotEmpty()
        val clearMotionOn = LocalExpressiveMotion.current
        var lastCount by remember { mutableStateOf(0) }
        if (showClearConfirm) lastCount = state.excerpts.size
        AnimatedVisibility(
            visible = showClearConfirm,
            enter = if (clearMotionOn) {
                fadeIn(tween(Motion.BASE, easing = Motion.Decel))
            } else {
                EnterTransition.None
            },
            exit = if (clearMotionOn) {
                fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
            } else {
                ExitTransition.None
            },
        ) {
            ExClearExcerptsConfirm(
                count = if (showClearConfirm) state.excerpts.size else lastCount,
                onCancel = { confirmClear = false },
                onConfirm = {
                    confirmClear = false
                    send(ExIntent.ClearExcerpts)
                },
            )
        }
    }
}

@Composable
private fun ExNotesEmpty(label: String, ctaLabel: String = "去发现", onDiscover: (() -> Unit)? = null) {
    val p = exPalette()
    Column(Modifier.exEmptyAppear(label).padding(top = 26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ExText(
            text = label,
            size = 14.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceFaint,
        )
        if (onDiscover != null) {
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .exGlass(RoundedCornerShape(50), 18.dp)
                    .exClick(onClick = onDiscover, pressScale = 0.96f)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText(ctaLabel, size = 13.sp, weight = FontWeight.SemiBold, color = p.primary)
            }
        }
    }
}

/** 文字动作：无容器，靠字重与颜色表达主次。 */
@Composable
private fun ExTextAction(label: String, primary: Boolean, onClick: () -> Unit) {
    val p = exPalette()
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50.dp))
            .exClick(onClick = onClick, pressScale = 0.94f, highlight = 0.05f)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        ExText(
            text = label,
            size = 13.sp,
            weight = FontWeight.SemiBold,
            color = if (primary) p.primary else p.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExExcerptRow(item: ExExcerptItem, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    val clipboard = LocalClipboardManager.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .exClick(onClick = { send(ExIntent.OpenExcerpt(item.id)) }, pressScale = 0.99f, highlight = 0.04f)
            .padding(vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText(item.range, size = 12.5.sp, weight = FontWeight.Bold, color = p.primary)
            Spacer(Modifier.weight(1f))
            ExTextAction("复制", primary = false) {
                val quote = "“${item.text.trim()}”\n— ${item.source} · ${item.range}"
                clipboard.setText(AnnotatedString(quote))
                send(ExIntent.Toast("已复制摘录"))
            }
            ExTextAction("分享", primary = false) { send(ExIntent.OpenExcerptShare(item.id)) }
            ExIconButton(
                icon = MpIconKind.Close,
                contentDescription = "删除摘录",
                onClick = { send(ExIntent.RemoveExcerpt(item.id)) },
                size = 34.dp,
                iconSize = 15.dp,
                glass = false,
                tint = p.onSurfaceVariant,
            )
        }
        ExText(
            text = item.text,
            size = 15.sp,
            weight = FontWeight.Medium,
            maxLines = 4,
            lineHeight = 23.sp,
            letterSpacing = (-0.1).sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        ExQuoteSource(MpIconKind.Quote, item.source)
    }
}

@Composable
private fun ExBookmarkRow(item: ExBookmarkItem, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    var editing by remember(item.id) { mutableStateOf(false) }
    var draft by remember(item.id, item.title) { mutableStateOf(item.title.ifBlank { item.quote.trim('“', '”') }) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .exClick(onClick = { if (!editing) send(ExIntent.OpenBookmark(item.id)) }, pressScale = 0.99f, highlight = 0.04f)
            .padding(vertical = 14.dp),
    ) {
        if (item.title.isNotBlank() && !editing) {
            ExText(
                text = item.title,
                size = 16.sp,
                weight = FontWeight.Bold,
                color = p.onSurface,
                maxLines = 2,
                lineHeight = 22.sp,
                letterSpacing = (-0.15).sp,
            )
            Spacer(Modifier.height(4.dp))
        }
        if (editing) {
            ExInlineField(
                value = draft,
                onValue = { draft = it },
                placeholder = "书签标题",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                ExTextAction("保存", primary = true) {
                    send(ExIntent.RenameBookmark(item.id, draft.trim()))
                    editing = false
                }
                ExTextAction("取消", primary = false) { editing = false }
            }
        } else {
            ExText(
                text = item.quote,
                size = 15.5.sp,
                weight = if (item.title.isNotBlank()) FontWeight.Medium else FontWeight.SemiBold,
                color = if (item.title.isNotBlank()) p.onSurfaceVariant else p.onSurface,
                maxLines = 3,
                lineHeight = 23.sp,
                letterSpacing = (-0.15).sp,
            )
        }
        if (item.line.isNotEmpty() && !editing) {
            ExText(
                text = item.line,
                size = 13.sp,
                weight = FontWeight.Normal,
                color = p.onSurfaceVariant,
                maxLines = 3,
                lineHeight = 20.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExQuoteSource(MpIconKind.Book, item.source, modifier = Modifier.weight(1f))
            if (!editing) {
                ExTextAction("改名", primary = false) {
                    draft = item.title.ifBlank { item.quote.trim('“', '”') }
                    editing = true
                }
                ExTextAction("删除", primary = false) { send(ExIntent.DeleteBookmark(item.id)) }
            }
        }
    }
}

@Composable
private fun ExNoteRow(item: ExNoteItem, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    var editing by remember(item.episodeId, item.at) { mutableStateOf(false) }
    var draft by remember(item.episodeId, item.at, item.body) { mutableStateOf(item.body) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .exClick(onClick = { if (!editing) send(ExIntent.OpenNote(item.episodeId, item.at)) }, pressScale = 0.99f, highlight = 0.04f)
            .padding(vertical = 14.dp),
    ) {
        ExText(
            text = item.quote,
            size = 15.5.sp,
            weight = FontWeight.SemiBold,
            maxLines = 2,
            lineHeight = 23.sp,
            letterSpacing = (-0.15).sp,
        )
        if (editing) {
            Spacer(Modifier.height(8.dp))
            ExInlineField(
                value = draft,
                onValue = { draft = it },
                placeholder = "写一条笔记",
                singleLine = false,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                ExTextAction("保存", primary = true) {
                    send(ExIntent.UpdateNote(item.episodeId, item.at, draft.trim()))
                    editing = false
                }
                ExTextAction("取消", primary = false) { editing = false }
            }
        } else if (item.body.isNotEmpty()) {
            ExText(
                text = item.body,
                size = 13.sp,
                weight = FontWeight.Normal,
                color = p.onSurfaceVariant,
                maxLines = 5,
                lineHeight = 21.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExQuoteSource(MpIconKind.Info, item.source, modifier = Modifier.weight(1f))
            if (!editing) {
                ExTextAction("编辑", primary = false) {
                    draft = item.body
                    editing = true
                }
                ExTextAction("删除", primary = false) { send(ExIntent.DeleteNote(item.episodeId, item.at)) }
            }
        }
    }
}

/** 行内编辑输入框：无边框、底部浅色填充，与主题留白体系一致。 */
@Composable
private fun ExInlineField(
    value: String,
    onValue: (String) -> Unit,
    placeholder: String,
    singleLine: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(p.onSurface.copy(alpha = if (p.dark) 0.08f else 0.05f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (value.isEmpty()) {
            ExText(placeholder, size = 14.5.sp, weight = FontWeight.Normal, color = p.onSurfaceFaint)
        }
        BasicTextField(
            value = value,
            onValueChange = onValue,
            singleLine = singleLine,
            textStyle = TextStyle(color = p.onSurface, fontSize = 14.5.sp, lineHeight = 21.sp, fontFamily = ExFontFamily),
            cursorBrush = SolidColor(p.primary),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 引用卡底部出处：小图标 + 灰字一行。 */
@Composable
private fun ExQuoteSource(icon: MpIconKind, text: String, modifier: Modifier = Modifier) {
    val p = exPalette()
    Row(
        modifier = modifier.padding(top = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MpIcon(icon, Modifier.size(13.dp), p.onSurfaceFaint)
        ExText(text, size = 11.5.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint, modifier = Modifier.weight(1f))
    }
}

/** 清空摘录的二次确认：标题给条数，确认后由调用方发 [ExIntent.ClearExcerpts]。 */
@Composable
private fun ExClearExcerptsConfirm(
    count: Int,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val p = exPalette()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(p.scrim)
            .exClick(onClick = onCancel, role = null, pressScale = 1f, highlight = 0f),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 28.dp)
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp)
                .exClick(onClick = {}, role = null, pressScale = 1f, highlight = 0f)
                .padding(horizontal = ExPageGutter, vertical = 20.dp),
        ) {
            ExText("清空 $count 条摘录？", size = 18.sp, weight = FontWeight.SemiBold)
            ExText(
                text = "清空后不可恢复。",
                size = 13.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(RoundedCornerShape(50.dp))
                        .background(p.onSurface.copy(alpha = 0.08f))
                        .exClick(onClick = onCancel, pressScale = 0.97f),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText("取消", size = 14.sp, weight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(RoundedCornerShape(50.dp))
                        .background(p.primary)
                        .exClick(onClick = onConfirm, pressScale = 0.97f),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText("清空", size = 14.sp, weight = FontWeight.Bold, color = p.onPrimary)
                }
            }
        }
    }
}