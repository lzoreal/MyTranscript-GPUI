package com.myt.cover.ui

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
import androidx.compose.foundation.lazy.items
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
    TintBackground(show = vm.currentShow()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(title = "收藏", onBack = { vm.handleBack() })
            if (items.isEmpty()) {
                EmptyHint("还没有收藏。在单集页点「收藏」。")
                return@Column
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
            ) {
                items(items, key = { it.second.id }) { (show, ep) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .cleanClick { vm.openEpisode(ep.id) }
                            .surfaceCard()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(10.dp), 17.sp)
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = ep.title,
                                color = Tokens.T1,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 19.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = show.name,
                                color = Tokens.T3,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .iconDescription("取消收藏")
                                .cleanClick { vm.toggleFavorite(ep.id) }
                                .clip(CircleShape)
                                .background(Tokens.A10),
                            contentAlignment = Alignment.Center,
                        ) {
                            MpIcon(MpIconKind.Close, Modifier.size(15.dp), Tokens.T2)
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
    TintBackground(show = vm.currentShow()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(title = "书签", onBack = { vm.handleBack() })
            if (items.isEmpty()) {
                EmptyHint("还没有书签。阅读页长按一句，点「加为书签」，之后从这里跳回去。")
                return@Column
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items, key = { it.id }) { item ->
                    BookmarkCard(vm, item)
                }
            }
        }
    }
}

@Composable
private fun BookmarkCard(vm: AppViewModel, item: BookmarkItem) {
    QuoteCard(
        quote = "“${item.en.trim()}”",
        line = item.zh.trim().ifBlank { null },
        foot = "${item.showName.ifBlank { "未知节目" }} · 第 ${item.startSec.toInt().coerceAtLeast(0)} 秒",
        icon = MpIconKind.Book,
        quoteLines = 3,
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
    TintBackground(show = vm.currentShow()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(title = "笔记", onBack = { vm.handleBack() })
            if (items.isEmpty()) {
                EmptyHint("还没有笔记。阅读页长按一句，点「记一条笔记」，写完会出现在这里。")
                return@Column
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items, key = { "${it.episodeId}:${it.at}" }) { item ->
                    NoteCard(vm, item)
                }
            }
        }
    }
}

private val NoteDateFormatter: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.getDefault())

@Composable
private fun NoteCard(vm: AppViewModel, item: NoteItem) {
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
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(onClick = onClick)
            .surfaceCard()
            .height(IntrinsicSize.Min)
            .padding(start = 12.dp, end = 14.dp, top = 12.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(Tokens.Accent)
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = quote,
                color = Tokens.T1,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 20.sp,
                maxLines = quoteLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (!line.isNullOrBlank()) {
                Text(
                    text = line,
                    color = Tokens.T2,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    maxLines = lineLines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
            Row(
                modifier = Modifier.padding(top = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MpIcon(icon, Modifier.size(13.dp), Tokens.T3)
                Text(
                    text = foot,
                    color = Tokens.T3,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}