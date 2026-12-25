package com.myt.cover.theme.expressive

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/** 收件箱：每个订阅节目的最新一集；未读圆点 + 标已读/已读 + 移除；点行标已读并起播。 */
@Composable
fun ExInboxView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val list = state.inbox
    val unread = list.count { it.unread }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExIconButton(
                        icon = MpIconKind.Back,
                        contentDescription = "返回播客",
                        onClick = { send(ExIntent.Back) },
                        size = 42.dp,
                        iconSize = 20.dp,
                    )
                    ExText(
                        text = "收件箱",
                        size = 30.sp,
                        weight = FontWeight.ExtraBold,
                        letterSpacing = (-0.6).sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (list.isNotEmpty()) {
                        ExText(
                            text = if (unread > 0) "未读 $unread" else "${list.size} 集",
                            size = 12.5.sp,
                            weight = FontWeight.Bold,
                            color = if (unread > 0) p.primary else p.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                when {
                    list.isNotEmpty() -> Spacer(Modifier.height(2.dp))
                    !state.inboxAuto -> ExText(
                        text = "自动收件箱已关闭",
                        size = 14.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    else -> ExText(
                        text = "收件箱是空的",
                        size = 14.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
        items(list, key = { it.episode.id }, contentType = { "inbox" }) { item ->
            ExInboxRow(
                item = item,
                onOpen = { send(ExIntent.OpenInboxItem(item.episode.id)) },
                onToggleRead = { send(ExIntent.ToggleInboxRead(item.episode.id)) },
                onRemove = { send(ExIntent.RemoveInboxItem(item.episode.id)) },
            )
        }
    }
}

/** 收件箱行：封面 + 未读圆点 + 标题 + 节目·日期 + 标已读/已读 + 移除。 */
@Composable
private fun ExInboxRow(
    item: ExInboxItem,
    onOpen: () -> Unit,
    onToggleRead: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val ep = item.episode
    val title = ep.episode.title
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .exClick(onClick = onOpen, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(60.dp)) {
            ExCover(show = ep.show, modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(16.dp), monoSize = 17.sp)
            if (item.unread) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(p.primary)
                        .semantics { contentDescription = "未读" }
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = title,
                size = 14.5.sp,
                weight = if (item.unread) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                lineHeight = 19.5.sp,
                color = p.onSurface,
            )
            Spacer(Modifier.height(3.dp))
            ExText(
                text = ep.show.name + (if (ep.episode.dateLabel.isNotEmpty()) " · ${ep.episode.dateLabel}" else ""),
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .exClick(onClick = onToggleRead, pressScale = 0.94f, highlight = 0.05f)
                .semantics { contentDescription = if (item.unread) "标为已读 $title" else "标为未读 $title" }
                .padding(horizontal = 9.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            ExText(
                text = if (item.unread) "标已读" else "已读",
                size = 12.sp,
                weight = FontWeight.SemiBold,
                color = if (item.unread) p.primary else p.onSurfaceVariant,
            )
        }
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "移除 $title",
            onClick = onRemove,
            size = 36.dp,
            iconSize = 14.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
}