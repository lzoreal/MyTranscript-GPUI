package com.myt.cover.ui

import com.myt.cover.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.reader.BookmarkItem
import com.myt.cover.reader.NoteItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 收藏单集（对齐原型 favoritesScreen）：单集行 + 取消收藏按钮，空态提示。 */
@Composable
fun FavoritesScreen(vm: AppViewModel) {
    val items = remember(vm.data, vm.externalFeedStates, vm.favorites) {
        vm.shows.flatMap { show ->
            vm.episodesOf(show.id).filter { it.id in vm.favorites }.map { show to it }
        }
    }
    InkCanvas {
        Column(Modifier.fillMaxSize()) {
            CrumbBar(title = "收藏", onBack = { vm.handleBack() })
            if (items.isEmpty()) {
                EmptyHint(
                    text = "还没有收藏。",
                    icon = MpIconKind.Star,
                    actionText = if (vm.moduleDiscover) "去发现" else null,
                    onAction = { vm.openDiscover() },
                )
                return@Column
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 108.dp),
            ) {
                itemsIndexed(items, key = { _, it -> it.second.id }) { index, (show, ep) ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .cleanClick { vm.openEpisode(ep.id) }
                            .padding(horizontal = Space.M, vertical = 14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(Radius.Tile), 17.sp)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = ep.title,
                                    color = Tokens.T1,
                                    fontSize = TypeScale.Subtitle,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = (-0.15).sp,
                                    lineHeight = 21.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = show.name,
                                    color = Tokens.T3,
                                    fontSize = TypeScale.Meta,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .iconDescription("取消收藏")
                                    .cleanClick { vm.toggleFavorite(ep.id) },
                                contentAlignment = Alignment.Center,
                            ) {
                                MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T3)
                            }
                        }
                        if (index < items.lastIndex) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 62.dp, top = 14.dp)
                                    .height(0.75.dp)
                                    .background(Tokens.Hairline)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 书签（对齐原型 bookmarksScreen）：薄荷竖条引用卡，点一下回到原文那一句。 */
@Composable
fun BookmarksScreen(vm: AppViewModel) {
    val items = vm.bookmarks
    InkCanvas {
        Column(Modifier.fillMaxSize()) {
            CrumbBar(title = "书签", onBack = { vm.handleBack() })
            if (items.isEmpty()) {
                EmptyHint("还没有书签。", icon = MpIconKind.Bookmark)
                return@Column
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 108.dp),
            ) {
                itemsIndexed(items, key = { _, it -> it.id }) { index, item ->
                    BookmarkCard(vm, item, showDivider = index < items.lastIndex)
                }
            }
        }
    }
}

@Composable
private fun BookmarkCard(vm: AppViewModel, item: BookmarkItem, showDivider: Boolean) {
    QuoteCard(
        quote = "“${item.en.trim()}”",
        line = item.zh.trim().ifBlank { null },
        foot = "${item.showName.ifBlank { "未知节目" }} · 第 ${item.startSec.toInt().coerceAtLeast(0)} 秒",
        icon = MpIconKind.Book,
        quoteLines = 3,
        showDivider = showDivider,
    ) {
        if (vm.episode(item.episodeId) != null) {
            vm.openReaderAt(item.episodeId, item.startSec)
        } else {
            vm.toast("该单集已不在当前目录")
        }
    }
}

/** 笔记（对齐原型 notesScreen）：引用卡显示节目/集名与笔记正文，点一下打开该集阅读页。 */
@Composable
fun NotesScreen(vm: AppViewModel) {
    val items = vm.notes
    InkCanvas {
        Column(Modifier.fillMaxSize()) {
            CrumbBar(title = "笔记", onBack = { vm.handleBack() })
            if (items.isEmpty()) {
                EmptyHint("还没有笔记。", icon = MpIconKind.Note)
                return@Column
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 108.dp),
            ) {
                itemsIndexed(items, key = { _, it -> "${it.episodeId}:${it.at}" }) { index, item ->
                    NoteCard(vm, item, showDivider = index < items.lastIndex)
                }
            }
        }
    }
}

private val NoteDateFormatter: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.getDefault())

@Composable
private fun NoteCard(vm: AppViewModel, item: NoteItem, showDivider: Boolean) {
    val showName = vm.episode(item.episodeId)?.showId?.let { vm.show(it)?.name }
        ?: vm.show(item.episodeId.substringBefore(':'))?.name
        ?: ""
    val date = java.time.Instant.ofEpochMilli(item.at).atZone(java.time.ZoneId.systemDefault()).format(NoteDateFormatter)
    QuoteCard(
        quote = "“${item.title.trim()}”",
        line = item.body.trim().ifBlank { null },
        foot = listOf(showName, date).filter { it.isNotBlank() }.joinToString(" · "),
        icon = MpIconKind.Info,
        quoteLines = 2,
        lineLines = 5,
        showDivider = showDivider,
    ) {
        if (vm.episode(item.episodeId) != null) {
            vm.openReaderAt(item.episodeId, null)
        } else {
            vm.toast("该单集已不在当前目录")
        }
    }
}

/** 引用卡（原型 .mp-ncard）：左侧薄荷竖条 + 引用 + 可选译句/正文 + 底部出处（图标 + 文本）。 */
@Composable
private fun QuoteCard(
    quote: String,
    line: String?,
    foot: String,
    icon: MpIconKind,
    quoteLines: Int = 3,
    lineLines: Int = 3,
    showDivider: Boolean = false,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .cleanClick(onClick = onClick)
                .height(IntrinsicSize.Min)
                .padding(horizontal = Space.M, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(Space.S),
        ) {
            Box(
                Modifier
                    .width(2.5.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(Radius.Pill))
                    .background(Tokens.Accent)
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = quote,
                    color = Tokens.T1,
                    fontSize = TypeScale.Subtitle,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.15).sp,
                    lineHeight = 23.sp,
                    maxLines = quoteLines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!line.isNullOrBlank()) {
                    Text(
                        text = line,
                        color = Tokens.T2,
                        fontSize = TypeScale.Caption,
                        lineHeight = 20.sp,
                        maxLines = lineLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Row(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MpIcon(icon, Modifier.size(13.dp), Tokens.T3)
                    Text(
                        text = foot,
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (showDivider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = Space.M, end = Space.M)
                    .height(0.75.dp)
                    .background(Tokens.Hairline)
            )
        }
    }
}