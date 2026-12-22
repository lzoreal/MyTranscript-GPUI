package com.myt.cover.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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

/**
 * 队列页（对齐原型 queueScreen）：正在播放卡 + 接下来 N 集（可重排/移除/点播）。
 */
@Composable
fun QueueScreen(vm: AppViewModel) {
    val show = vm.currentShow()
    val currentEp = vm.currentEpisode()
    val queued = remember(vm.queueIds, vm.data, vm.externalFeedStates) {
        vm.queueIds.mapNotNull { vm.episode(it) }
    }
    val playingCurrent by remember(vm, currentEp?.id) {
        derivedStateOf { currentEp != null && vm.isEpisodePlaying(currentEp.id) }
    }
    TintBackground(show = show) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(title = "队列", onBack = { vm.handleBack() })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 36.dp),
            ) {
                item(key = "now-label") { QueueGroupLabel("正在播放") }
                item(key = "now") {
                    if (currentEp == null) {
                        EmptyHint("还没有正在播放的单集")
                    } else {
                        val curShow = vm.show(currentEp.showId)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Tokens.A10)
                                .border(0.8.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (curShow != null) {
                                CoverImage(curShow, Modifier.size(46.dp), RoundedCornerShape(10.dp), 16.sp)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = curShow?.name.orEmpty(),
                                    color = Tokens.Accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = currentEp.title,
                                    color = Tokens.T1,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 19.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            CircleButton(
                                icon = if (playingCurrent) MpIconKind.Pause else MpIconKind.Play,
                                contentDescription = "继续播放",
                                onClick = {
                                    if (currentEp.hasAudio) {
                                        vm.playEpisode(currentEp)
                                        vm.openPlayer()
                                    } else {
                                        vm.toast("该集没有可播放的音频或视频地址")
                                    }
                                },
                                size = 40.dp,
                                iconSize = 18.dp,
                                background = Tokens.Accent,
                                tint = Color(0xFF101418),
                            )
                        }
                    }
                }
                item(key = "next-label") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        QueueGroupLabel("接下来 ${queued.size} 集", Modifier.weight(1f))
                        if (queued.isNotEmpty()) {
                            Text(
                                text = "清空",
                                color = Tokens.T3,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .cleanClick { vm.clearQueue() }
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                if (queued.isEmpty()) {
                    item(key = "empty") {
                        EmptyHint("队列是空的。在单集页点「加入队列」。")
                    }
                } else {
                    itemsIndexed(queued, key = { _, ep -> "q:${ep.id}" }) { index, ep ->
                        val epShow = vm.show(ep.showId)
                        Box(Modifier.fadeUpEnter(index, key = "queue:${ep.id}")) {
                        QueueRow(
                            vm = vm,
                            title = ep.title,
                            showName = epShow?.name.orEmpty(),
                            meta = formatDurationLabel(ep.durationSec),
                            index = index,
                            total = queued.size,
                            cover = {
                                if (epShow != null) {
                                    CoverImage(epShow, Modifier.size(44.dp), RoundedCornerShape(10.dp), 15.sp)
                                }
                            },
                            onPlay = {
                                if (!ep.hasAudio) {
                                    vm.toast("该集没有可播放的音频或视频地址")
                                } else {
                                    vm.playEpisode(ep)
                                    vm.openPlayer()
                                }
                            },
                            onMoveUp = { vm.moveQueue(index, index - 1) },
                            onMoveDown = { vm.moveQueue(index, index + 1) },
                            onRemove = { vm.removeFromQueue(ep.id) },
                        )
                        }
                    }
                }
                item(key = "note") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Tokens.A06)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MpIcon(MpIconKind.Info, Modifier.size(15.dp), Tokens.T3)
                        Text(
                            text = "队列播完后自动停止。点 ≡ 或 ↑ ↓ 可调整顺序，✕ 移出队列。",
                            color = Tokens.T3,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueGroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Tokens.T3,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun QueueRow(
    vm: AppViewModel,
    title: String,
    showName: String,
    meta: String,
    index: Int,
    total: Int,
    cover: @Composable () -> Unit,
    onPlay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Tokens.A06)
            .padding(start = 6.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row {
                val dim = if (index == 0) Tokens.T4 else Tokens.T2
                Text(
                    text = "↑",
                    color = dim,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .cleanClick(enabled = index > 0) { onMoveUp() }
                        .padding(horizontal = 3.dp, vertical = 1.dp),
                )
                Text(
                    text = "↓",
                    color = if (index == total - 1) Tokens.T4 else Tokens.T2,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .cleanClick(enabled = index < total - 1) { onMoveDown() }
                        .padding(horizontal = 3.dp, vertical = 1.dp),
                )
            }
            Text(
                text = "≡",
                color = Tokens.T3,
                fontSize = 15.sp,
                lineHeight = 15.sp,
            )
        }
        cover()
        Column(
            modifier = Modifier
                .weight(1f)
                .cleanClick(onClick = onPlay)
                .padding(vertical = 4.dp),
        ) {
            Text(
                text = title,
                color = Tokens.T1,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 19.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (meta.isBlank()) showName else "$showName · $meta",
                color = Tokens.T3,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Text(
            text = "✕",
            color = Tokens.T3,
            fontSize = 14.sp,
            modifier = Modifier
                .cleanClick(onClick = onRemove)
                .padding(horizontal = 10.dp, vertical = 12.dp),
        )
    }
}