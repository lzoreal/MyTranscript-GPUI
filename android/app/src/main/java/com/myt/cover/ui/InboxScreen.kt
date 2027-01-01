package com.myt.cover.ui

import com.myt.cover.*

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel

/**
 * 收件箱：订阅节目的最新单集，支持标已读/未读、移除与点播。
 * Editorial Ink：无卡片列表行，48dp 封面 + 发丝线分隔，状态以留白与强调色表达。
 */
@Composable
fun InboxScreen(vm: AppViewModel) {
    val items = remember(vm.data, vm.externalFeedStates, vm.subscriptions, vm.inboxReadIds, vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly) {
        vm.inboxItems()
    }
    val unreadCount = remember(items, vm.inboxReadIds) { items.count { it.first.id !in vm.inboxReadIds } }
    InkCanvas {
        Column(Modifier.fillMaxSize()) {
            CrumbBar(title = "收件箱", onBack = { vm.handleBack() })
            if (items.isNotEmpty()) {
                Text(
                    text = if (unreadCount > 0) "未读 $unreadCount" else "${items.size} 集",
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                    modifier = Modifier.padding(start = Space.M, end = Space.M, top = 2.dp, bottom = 10.dp),
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 108.dp),
            ) {
                if (items.isEmpty()) {
                    item(key = "empty") {
                        EmptyHint(
                            text = "收件箱是空的。",
                            icon = MpIconKind.Inbox,
                            actionText = if (vm.moduleDiscover) "去发现" else null,
                            onAction = { vm.openDiscover() },
                        )
                    }
                } else {
                    itemsIndexed(items, key = { _, item -> "inbox:${item.first.id}" }) { index, (ep, show) ->
                        val unread = ep.id !in vm.inboxReadIds
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .fadeUpEnter(index, key = "inbox:${ep.id}")
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Space.M, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Space.S),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .cleanClick(pressScale = 0.99f) {
                                                vm.markInboxRead(ep.id)
                                                vm.openEpisode(ep.id)
                                            },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(Space.S),
                                    ) {
                                        Box {
                                            CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(Radius.Tile), 17.sp)
                                            if (unread) {
                                                Box(
                                                    Modifier
                                                        .align(Alignment.TopStart)
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(Tokens.Accent)
                                                )
                                            }
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = ep.title,
                                                color = Tokens.T1,
                                                fontSize = TypeScale.Subtitle,
                                                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                                                lineHeight = 21.sp,
                                                letterSpacing = (-0.15).sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${show.name} · ${ep.dateLabel}",
                                                color = Tokens.T3,
                                                fontSize = TypeScale.Meta,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(top = 4.dp),
                                            )
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = if (unread) "标已读" else "已读",
                                            color = if (unread) Tokens.Accent else Tokens.T3,
                                            fontSize = TypeScale.Meta,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .cleanClick {
                                                    if (unread) vm.markInboxRead(ep.id) else vm.markInboxUnread(ep.id)
                                                }
                                                .padding(horizontal = 4.dp, vertical = 4.dp),
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .iconDescription("忽略这条更新：${ep.title}")
                                                .cleanClick { vm.removeFromInbox(ep.id) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T3)
                                        }
                                    }
                                }
                                if (index < items.lastIndex) {
                                    Box(
                                        Modifier
                                            .padding(start = 80.dp, end = Space.M)
                                            .fillMaxWidth()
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
    }
}