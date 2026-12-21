package com.myt.cover.ui

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.myt.cover.AppViewModel
import com.myt.cover.data.LocalAudio
import com.myt.cover.playback.StatsRules

/** 本地文件（对齐原型 localScreen + SHEETS.import）：系统文件、音频直链、录音三种导入、本机 Vosk 批量转写、移除。 */
@Composable
fun LocalFilesScreen(vm: AppViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.importLocalAudio(uris)
    }
    val context = LocalContext.current
    var importSheet by remember { mutableStateOf(false) }
    var linkSheet by remember { mutableStateOf(false) }
    var linkInput by remember { mutableStateOf("") }
    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startLocalRecording() else vm.toast("需要麦克风权限才能录音")
    }
    fun startRecordingFlow() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) vm.startLocalRecording() else audioPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val items = vm.localFiles
    Box(Modifier.fillMaxSize()) {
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
                                .cleanClick { importSheet = true }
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
    if (importSheet) {
        GlassSheet(title = "导入音频", onDismiss = { importSheet = false }) {
            SheetRow(
                label = "从文件选择",
                value = "mp3 / m4a / wav",
            ) {
                importSheet = false
                picker.launch(arrayOf("audio/*"))
            }
            SheetRow(
                label = "从链接导入",
                value = "直链或分享链接",
            ) {
                importSheet = false
                vm.clearLocalLinkError()
                linkSheet = true
            }
            SheetRow(
                label = "录一段",
                value = "边录边转写",
            ) {
                importSheet = false
                startRecordingFlow()
            }
            Text(
                text = "导入的文件只存在本机，文字稿可以在本机用 Vosk 离线转。",
                color = Tokens.T3,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
            )
        }
    }
    if (linkSheet) {
        GlassSheet(
            title = "从链接导入",
            onDismiss = { if (!vm.localLinkImporting) linkSheet = false },
        ) {
            Text(
                text = "粘贴指向音频文件（mp3 / m4a / wav / ogg 等）的 http/https 直链；文件下载到本机 local_audio，不上传任何内容。",
                color = Tokens.T2,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Tokens.A10)
                    .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 13.dp),
            ) {
                if (linkInput.isEmpty()) {
                    Text("粘贴音频直链（https://…/episode.mp3）", color = Tokens.T3, fontSize = 13.sp, maxLines = 1)
                }
                BasicTextField(
                    value = linkInput,
                    onValueChange = {
                        linkInput = it
                        vm.clearLocalLinkError()
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = Tokens.T1, fontSize = 13.sp),
                    cursorBrush = SolidColor(Tokens.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val err = vm.localLinkError
            if (!err.isNullOrBlank()) {
                Text(
                    text = "导入失败：$err",
                    color = Tokens.Danger,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                )
            }
            PrimaryPill(
                text = if (vm.localLinkImporting) "下载中…" else "导入",
                onClick = {
                    vm.importLocalAudioFromLink(linkInput) { ok ->
                        if (ok) {
                            linkSheet = false
                            linkInput = ""
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
                enabled = !vm.localLinkImporting && linkInput.isNotBlank(),
            )
            Text(
                text = "只接受 http/https 音频直链；返回网页或 JSON 的分享页不会被当作音频保存。",
                color = Tokens.T3,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
            )
        }
    }
    if (vm.localRecording || vm.localRecordSaving) {
        GlassSheet(
            title = "录一段",
            onDismiss = { if (!vm.localRecordSaving) vm.cancelLocalRecording() },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
            ) {
                Text(
                    text = if (vm.localRecordSaving) "正在保存录音…" else formatRecordClock(vm.localRecordElapsedMs),
                    color = Tokens.T1,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = when {
                        vm.localRecordSaving -> "封装 WAV 并写入本地文件…"
                        vm.localRecordLiveActive -> "正在录音 · 边录边转写（本机 Vosk）"
                        else -> "正在录音 · 离线语音模型未下载，本次只录音"
                    },
                    color = if (vm.localRecordLiveActive) Tokens.Accent else Tokens.T2,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (vm.localRecording && vm.localRecordLiveActive) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Tokens.A10)
                            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = vm.localRecordLiveText.ifBlank { "开始说话后，这里会实时出现英文识别结果…" },
                            color = if (vm.localRecordLiveText.isBlank()) Tokens.T3 else Tokens.T1,
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else if (vm.localRecording) {
                    Text(
                        text = "停止后保存为本地 WAV，可在列表点「批量转写」用本机 Vosk 转写（仅英文）。",
                        color = Tokens.T3,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!vm.localRecordSaving) {
                        PrimaryPill(
                            text = "取消",
                            onClick = { vm.cancelLocalRecording() },
                            primary = false,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    PrimaryPill(
                        text = if (vm.localRecordSaving) "保存中…" else "停止并保存",
                        onClick = { vm.stopLocalRecording() },
                        enabled = !vm.localRecordSaving,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = "录音只保存在本机 files/local_audio，不会上传；模型就绪时停止后直接生成离线文字稿。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
    }
    }
}

private fun formatRecordClock(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return String.format(java.util.Locale.US, "%02d:%02d", total / 60, total % 60)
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
                .iconDescription("移除本地文件")
                .cleanClick { vm.removeLocalAudio(item.id) }
                .clip(CircleShape)
                .background(Tokens.A10),
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(MpIconKind.Close, Modifier.size(15.dp), Tokens.T2)
        }
    }
}

