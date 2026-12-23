package com.myt.cover.ui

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
import androidx.compose.foundation.layout.statusBarsPadding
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
 * 收件箱（对齐原型 inboxScreen）：订阅节目的最新单集，支持标已读/未读、移除与点播。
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
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 24.dp, end = 18.dp, bottom = 6.dp),
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 108.dp),
            ) {
                if (items.isEmpty()) {
                    item(key = "empty") {
                        EmptyHint("收件箱是空的。")
                    }
                } else {
                    itemsIndexed(items, key = { _, item -> "inbox:${item.first.id}" }) { index, (ep, show) ->
                        val unread = ep.id !in vm.inboxReadIds
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .fadeUpEnter(index, key = "inbox:${ep.id}")
                        ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 4.dp)
                                .surfaceCard(RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .cleanClick {
                                        vm.markInboxRead(ep.id)
                                        vm.openEpisode(ep.id)
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CoverImage(show, Modifier.size(46.dp), RoundedCornerShape(10.dp), 16.sp)
                                if (unread) {
                                    Spacer(
                                        Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(Tokens.Accent)
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = ep.title,
                                        color = Tokens.T1,
                                        fontSize = 15.sp,
                                        fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                                        lineHeight = 20.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${show.name} · ${ep.dateLabel}",
                                        color = Tokens.T3,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 3.dp),
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = if (unread) "标已读" else "已读",
                                    color = if (unread) Tokens.Accent else Tokens.T3,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .cleanClick {
                                            if (unread) vm.markInboxRead(ep.id) else vm.markInboxUnread(ep.id)
                                        }
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Tokens.A10)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                                Spacer(Modifier.height(6.dp))
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        // M10：✕ 对 TalkBack 读出动作，而不是“乘号”。
                                        .iconDescription("忽略这条更新：${ep.title}")
                                        .cleanClick { vm.removeFromInbox(ep.id) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T3)
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
    }
}