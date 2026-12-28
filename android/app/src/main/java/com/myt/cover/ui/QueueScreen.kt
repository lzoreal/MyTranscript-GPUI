package com.myt.cover.ui

import com.myt.cover.*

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
    InkCanvas {
        Column(Modifier.fillMaxSize()) {
            CrumbBar(title = "队列", onBack = { vm.handleBack() })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 108.dp),
            ) {
                item(key = "now-label") { QueueGroupLabel("正在播放") }
                item(key = "now") {
                    if (currentEp == null) {
                        EmptyHint(
                            text = "还没有正在播放的单集",
                            icon = MpIconKind.Play,
                            actionText = if (vm.moduleDiscover) "去发现" else null,
                            onAction = { vm.openDiscover() },
                        )
                    } else {
                        val curShow = vm.show(currentEp.showId)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Space.M, vertical = Space.S),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.S),
                        ) {
                            if (curShow != null) {
                                CoverImage(curShow, Modifier.size(52.dp), RoundedCornerShape(Radius.Tile), 18.sp)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = curShow?.name.orEmpty(),
                                    color = Tokens.Accent,
                                    fontSize = TypeScale.Meta,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = currentEp.title,
                                    color = Tokens.T1,
                                    fontSize = TypeScale.Subtitle,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 21.sp,
                                    letterSpacing = (-0.15).sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp),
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
                                size = 38.dp,
                                iconSize = 18.dp,
                                background = Tokens.Accent,
                                tint = Tokens.OnAccent,
                            )
                        }
                    }
                }
                if (queued.isNotEmpty()) {
                    item(key = "next-label") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            QueueGroupLabel("接下来 ${queued.size} 集", Modifier.weight(1f))
                            Text(
                                text = "清空",
                                color = Tokens.T3,
                                fontSize = TypeScale.Meta,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .cleanClick { vm.clearQueue() }
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                if (queued.isEmpty()) {
                    item(key = "empty") {
                        EmptyHint(
                            text = "队列是空的。",
                            icon = MpIconKind.List,
                            actionText = if (vm.moduleDiscover) "去发现" else null,
                            onAction = { vm.openDiscover() },
                        )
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
                            showDivider = index < queued.lastIndex,
                            cover = {
                                if (epShow != null) {
                                    CoverImage(epShow, Modifier.size(48.dp), RoundedCornerShape(Radius.Tile), 17.sp)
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
            }
        }
    }
}

@Composable
private fun QueueGroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Tokens.T3,
        fontSize = TypeScale.Meta,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp,
        modifier = modifier.padding(start = Space.M, end = 18.dp, top = Space.M, bottom = 8.dp),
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
    showDivider: Boolean,
    cover: @Composable () -> Unit,
    onPlay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = Space.M, end = Space.S, top = Space.S, bottom = Space.S),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row {
                    val dim = if (index == 0) Tokens.T4 else Tokens.T2
                    Text(
                        text = "↑",
                        color = dim,
                        fontSize = TypeScale.Caption,
                        modifier = Modifier
                            .iconDescription("上移")
                            .cleanClick(enabled = index > 0) { onMoveUp() }
                            .padding(horizontal = 3.dp, vertical = 1.dp),
                    )
                    Text(
                        text = "↓",
                        color = if (index == total - 1) Tokens.T4 else Tokens.T2,
                        fontSize = TypeScale.Caption,
                        modifier = Modifier
                            .iconDescription("下移")
                            .cleanClick(enabled = index < total - 1) { onMoveDown() }
                            .padding(horizontal = 3.dp, vertical = 1.dp),
                    )
                }
                Text(
                    text = (index + 1).toString(),
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    fontWeight = FontWeight.Bold,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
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
                    fontSize = TypeScale.Subtitle,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 21.sp,
                    letterSpacing = (-0.15).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (meta.isBlank()) showName else "$showName · $meta",
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Text(
                text = "✕",
                color = Tokens.T3,
                fontSize = TypeScale.Label,
                modifier = Modifier
                    .iconDescription("移出队列：$title")
                    .cleanClick(onClick = onRemove)
                    .padding(horizontal = 10.dp, vertical = Space.S),
            )
        }
        if (showDivider) {
            Box(
                Modifier
                    .padding(start = 116.dp, end = Space.M)
                    .fillMaxWidth()
                    .height(0.75.dp)
                    .background(Tokens.Hairline)
            )
        }
    }
}