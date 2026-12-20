package com.myt.cover.ui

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
    val activeIds = vm.downloadProgress.keys
    val ids = (vm.downloadedIds + activeIds).distinct().sorted()
    val totalBytes = vm.downloadedTotalBytes()

    TintBackground(show = show) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(title = "下载", onBack = { vm.handleBack() })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 36.dp),
            ) {
                item(key = "summary") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Tokens.A10)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = formatBytes(totalBytes),
                                color = Tokens.T1,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                text = "${vm.downloadedIds.size} 集 · 音频已存到本机",
                                color = Tokens.T2,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp),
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
                            height = 38.dp,
                            fontSize = 13.sp,
                        )
                    }
                }
                if (ids.isEmpty()) {
                    item(key = "empty") {
                        EmptyHint("还没有下载。在单集页点「下载」，或长按底栏当前播放打开「下载这一集」，把音频存到本机离线播放。")
                    }
                } else {
                    items(ids, key = { "dl:$it" }) { id ->
                        val ep = vm.episode(id)
                        val showOfEp = ep?.let { vm.show(it.showId) }
                        val frac = vm.downloadFraction(id)
                        val downloading = frac != null
                        val done = vm.isDownloaded(id)
                        if (ep != null && showOfEp != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .cleanClick {
                                        if (done) {
                                            vm.openEpisode(ep.id)
                                        } else {
                                            vm.toast("正在下载中，完成后可打开单集")
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CoverImage(showOfEp, Modifier.size(50.dp), RoundedCornerShape(10.dp), 17.sp)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = ep.title,
                                        color = Tokens.T1,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = when {
                                            downloading -> "下载中 ${((frac ?: 0f) * 100).toInt()}% · ${showOfEp.name}"
                                            done -> "已下载 · ${formatBytes(vm.downloadedBytes(id))} · ${showOfEp.name}"
                                            else -> "未完成 · ${showOfEp.name}"
                                        },
                                        color = if (downloading) Tokens.Accent else Tokens.T3,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                    if (downloading) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 6.dp)
                                                .height(3.dp)
                                                .clip(RoundedCornerShape(2.dp))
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
                                        .clip(CircleShape)
                                        .background(Tokens.A10)
                                        .cleanClick {
                                            if (downloading) vm.cancelDownload(id) else vm.deleteDownload(id)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MpIcon(MpIconKind.Close, Modifier.size(15.dp), Tokens.T2)
                                }
                            }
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
                                height = 38.dp,
                                fontSize = 13.sp,
                                onClick = { vm.clearDownloads() },
                            )
                        }
                    }
                }
                item(key = "note") {
                    Spacer(Modifier.height(6.dp))
                    GlassNote("下载的单集文件保存在应用私有目录（files/downloads），先写 .part 分片，支持 HTTP Range 断点续传；任务清单保存在 tasks.json，进程被杀或退出后重新打开会自动继续未完成任务。离线时播放器优先读取本地文件；点 × 才取消下载并清理分片，删除只删本机文件，不影响订阅与收听进度。")
                }
            }
        }
    }
}
