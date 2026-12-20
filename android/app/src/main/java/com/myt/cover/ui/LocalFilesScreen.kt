package com.myt.cover.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import com.myt.cover.data.LocalAudio
import com.myt.cover.playback.StatsRules

/** 本地文件（对齐原型 localScreen）：导入系统音频、本机真实 Vosk 批量转写、移除。 */
@Composable
fun LocalFilesScreen(vm: AppViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.importLocalAudio(uris)
    }
    val items = vm.localFiles
    TintBackground(show = vm.currentShow()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(title = "本地文件", onBack = { vm.handleBack() })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 36.dp),
            ) {
                item(key = "local-actions") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(top = 6.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .cleanClick { picker.launch(arrayOf("audio/*")) }
                                .clip(RoundedCornerShape(14.dp))
                                .background(Tokens.Accent),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            MpIcon(MpIconKind.Folder, Modifier.size(17.dp), Tokens.Ink)
                            Spacer(Modifier.size(7.dp))
                            Text("导入音频", color = Tokens.Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .cleanClick {
                                    if (vm.localBatchRunning) vm.cancelLocalTranscribe() else vm.transcribeLocalFiles()
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .background(Tokens.A10)
                                .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp)),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            MpIcon(if (vm.localBatchRunning) MpIconKind.Close else MpIconKind.Mic, Modifier.size(17.dp), Tokens.T1)
                            Spacer(Modifier.size(7.dp))
                            Text(
                                if (vm.localBatchRunning) "取消转写" else "批量转写",
                                color = Tokens.T1,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                if (vm.localBatchRunning) {
                    item(key = "local-progress") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Tokens.A10)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "离线转写",
                                    color = Tokens.T1,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                val f = vm.localBatchFraction
                                if (f != null) {
                                    Text("${(f * 100).toInt()}%", color = Tokens.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Text(
                                text = vm.localBatchStage.ifBlank { "准备本地转写…" },
                                color = Tokens.T2,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 9.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Tokens.A22),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth((vm.localBatchFraction ?: 0f).coerceIn(0f, 1f))
                                        .height(4.dp)
                                        .background(Tokens.Accent),
                                )
                            }
                        }
                    }
                }
                if (items.isEmpty()) {
                    item(key = "local-empty") {
                        Spacer(Modifier.height(24.dp))
                        EmptyHint("还没有导入本地文件。")
                    }
                } else {
                    items(items, key = { it.id }) { item -> LocalAudioRow(vm, item) }
                }
                item(key = "local-note") {
                    Spacer(Modifier.height(12.dp))
                    GlassNote("本地文件不经过服务器：转写在本机跑，模型在「设置 · 本地模型」里管。")
                }
            }
        }
    }
}

@Composable
private fun LocalAudioRow(vm: AppViewModel, item: LocalAudio) {
    val active = vm.localBatchRunning && vm.localActiveId == item.id
    val state = when {
        active -> "转写中…"
        item.done -> "已转写"
        else -> "待转写"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(Tokens.A10),
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(MpIconKind.Radio, Modifier.size(20.dp), if (item.done) Tokens.Accent else Tokens.T2)
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = item.name,
                color = Tokens.T1,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 19.sp,
            )
            Text(
                text = "${StatsRules.formatListened(item.durationMs)} · $state",
                color = if (active || item.done) Tokens.Accent else Tokens.T3,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .cleanClick { vm.removeLocalAudio(item.id) }
                .clip(CircleShape)
                .background(Tokens.A10),
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(MpIconKind.Close, Modifier.size(15.dp), Tokens.T2)
        }
    }
}

