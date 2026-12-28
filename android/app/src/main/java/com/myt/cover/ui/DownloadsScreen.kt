package com.myt.cover.ui

import com.myt.cover.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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

@Composable
fun DownloadsScreen(vm: AppViewModel) {
    val show = vm.currentShow()
    val currentEp = vm.currentEpisode()
    // 进度分数每 tick 都在变，但下载 id 集合只在新增/移除任务时变；派生结果去重后不随 tick 重组整页。
    val ids by remember(vm) {
        derivedStateOf {
            val activeIds = vm.downloadProgress.keys
            (vm.downloadedIds + activeIds).distinct().sorted()
        }
    }
    val downloadedSnapshot = vm.downloadedIds
    val totalBytes = remember(vm, downloadedSnapshot) { vm.downloadedTotalBytes() }

    InkCanvas {
        Column(Modifier.fillMaxSize()) {
            CrumbBar(title = "下载", onBack = { vm.handleBack() })
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Space.M, end = Space.M, top = 8.dp, bottom = 10.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(Space.S),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = formatBytes(totalBytes),
                        color = Tokens.T1,
                        fontSize = TypeScale.DisplaySize,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-1f).sp,
                        lineHeight = 38.sp,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        text = "${vm.downloadedIds.size} 集",
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                PrimaryPill(
                    text = "下载当前单集",
                    icon = MpIconKind.Download,
                    onClick = {
                        if (currentEp == null) {
                            vm.toast("先选一集正在播放的单集")
                        } else {
                            vm.startDownload(currentEp)
                        }
                    },
                    enabled = currentEp?.hasAudio == true,
                    height = 40.dp,
                    fontSize = TypeScale.Caption,
                )
            }
            Column(Modifier.fillMaxWidth()) {
                ToggleRow(
                    label = "连文字稿一起存",
                    checked = vm.downloadTranscript,
                    onCheckedChange = { vm.applyDownloadTranscript(it) },
                    outerPadding = 20.dp,
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = Space.M, end = Space.M)
                        .height(0.75.dp)
                        .background(Tokens.Hairline)
                )
                ToggleRow(
                    label = "只在 Wi-Fi 下下载",
                    checked = vm.wifiOnlyDownload,
                    onCheckedChange = { vm.applyWifiOnlyDownload(it) },
                    outerPadding = 20.dp,
                )
            }
            if (ids.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyHint(
                        text = "还没有下载。",
                        icon = MpIconKind.Download,
                        actionText = if (vm.moduleDiscover) "去下载" else null,
                        onAction = { vm.openDiscover() },
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 108.dp),
                ) {
                    itemsIndexed(ids, key = { _, id -> "dl:$id" }) { index, id ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .fadeUpEnter(index, key = "dl:$id")
                        ) {
                            DownloadRow(vm = vm, id = id, showDivider = index < ids.lastIndex)
                        }
                    }
                    item(key = "clear") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            PrimaryPill(
                                text = "全部删除",
                                primary = false,
                                enabled = ids.isNotEmpty(),
                                height = 40.dp,
                                fontSize = TypeScale.Caption,
                                onClick = { vm.clearDownloads() },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 单行只订阅自己这一集的下载分数：其他集进度推进不重组，已下载行的字节数只算一次。 */
@Composable
private fun DownloadRow(vm: AppViewModel, id: String, showDivider: Boolean) {
    val ep = vm.episode(id) ?: return
    val showOfEp = vm.show(ep.showId) ?: return
    val frac by remember(vm, id) {
        derivedStateOf { vm.downloadProgress[id] }
    }
    val downloading = frac != null
    val done = id in vm.downloadedIds
    val bytes = remember(vm, id, done) { if (done) vm.downloadedBytes(id) else 0L }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .cleanClick(pressScale = 0.99f) {
                    if (done) {
                        vm.openEpisode(ep.id)
                    } else {
                        vm.toast("正在下载中，完成后可打开单集")
                    }
                }
                .padding(horizontal = Space.M, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S),
        ) {
            CoverImage(showOfEp, Modifier.size(48.dp), RoundedCornerShape(Radius.Tile), 17.sp)
            Column(Modifier.weight(1f)) {
                Text(
                    text = ep.title,
                    color = Tokens.T1,
                    fontSize = TypeScale.Subtitle,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.15).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        downloading -> "下载中 ${((frac ?: 0f) * 100).toInt()}% · ${showOfEp.name}"
                        done -> "${formatBytes(bytes)} · ${showOfEp.name}"
                        else -> "未完成 · ${showOfEp.name}"
                    },
                    color = if (downloading) Tokens.Accent else Tokens.T3,
                    fontSize = TypeScale.Meta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (downloading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(Radius.Pill))
                            .background(Tokens.A22),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth((frac ?: 0f).coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .background(Tokens.Accent),
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .iconDescription(if (downloading) "取消下载" else "删除下载")
                    .clip(CircleShape)
                    .cleanClick {
                        if (downloading) vm.cancelDownload(id) else vm.deleteDownload(id)
                    },
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(MpIconKind.Close, Modifier.size(15.dp), Tokens.T3)
            }
        }
        if (showDivider) {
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
