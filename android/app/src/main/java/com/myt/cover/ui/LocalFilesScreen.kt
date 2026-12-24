package com.myt.cover.ui

import com.myt.cover.*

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
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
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
    val canBatch = items.isNotEmpty() || vm.localBatchRunning
    Box(Modifier.fillMaxSize()) {
    InkCanvas {
        Column(Modifier.fillMaxSize()) {
            CrumbBar(title = "本地文件", onBack = { vm.handleBack() })
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.M)
                    .padding(top = 6.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .cleanClick { importSheet = true }
                        .clip(RoundedCornerShape(Radius.Tile))
                        .background(Tokens.Accent),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    MpIcon(MpIconKind.Folder, Modifier.size(16.dp), Tokens.Ink)
                    Spacer(Modifier.size(6.dp))
                    Text("导入音频", color = Tokens.Ink, fontSize = TypeScale.Label, fontWeight = FontWeight.Bold)
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .alpha(if (canBatch) 1f else 0.4f)
                        .cleanClick(enabled = canBatch) {
                            if (vm.localBatchRunning) vm.cancelLocalTranscribe() else vm.transcribeLocalFiles()
                        }
                        .clip(RoundedCornerShape(Radius.Pill))
                        .background(Color.White.copy(alpha = 0.06f)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    MpIcon(if (vm.localBatchRunning) MpIconKind.Close else MpIconKind.Mic, Modifier.size(16.dp), Tokens.T1)
                    Spacer(Modifier.size(6.dp))
                    Text(
                        if (vm.localBatchRunning) "取消转写" else "批量转写",
                        color = Tokens.T1,
                        fontSize = TypeScale.Label,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (vm.localBatchRunning) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.M, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "离线转写",
                            color = Tokens.T1,
                            fontSize = TypeScale.Caption,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        val f = vm.localBatchFraction
                        if (f != null) {
                            Text("${(f * 100).toInt()}%", color = Tokens.Accent, fontSize = TypeScale.Meta, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(
                        text = vm.localBatchStage.ifBlank { "准备本地转写…" },
                        color = Tokens.T2,
                        fontSize = TypeScale.Meta,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 9.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(Radius.Pill))
                            .background(Tokens.A22),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth((vm.localBatchFraction ?: 0f).coerceIn(0f, 1f))
                                .height(2.dp)
                                .background(Tokens.Accent),
                        )
                    }
                }
            }
            if (items.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyHint(
                        text = "还没有导入本地文件。",
                        icon = MpIconKind.Folder,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 108.dp),
                ) {
                    itemsIndexed(items, key = { _, it -> it.id }) { index, item ->
                        LocalAudioRow(vm, item, showDivider = index < items.lastIndex)
                    }
                }
            }
        }
    }
    if (importSheet) {
        GlassSheet(title = "导入音频", onDismiss = { importSheet = false }) {
            SheetRow(
                label = "从文件选择",
                value = "mp3 / m4a / wav",
                leadingIcon = MpIconKind.Folder,
                divider = true,
            ) {
                importSheet = false
                picker.launch(arrayOf("audio/*"))
            }
            SheetRow(
                label = "从链接导入",
                leadingIcon = MpIconKind.Download,
                trailingChevron = true,
                divider = true,
            ) {
                importSheet = false
                vm.clearLocalLinkError()
                linkSheet = true
            }
            SheetRow(
                label = "录一段",
                leadingIcon = MpIconKind.Mic,
                trailingChevron = true,
            ) {
                importSheet = false
                startRecordingFlow()
            }
        }
    }
    if (linkSheet) {
        GlassSheet(
            title = "从链接导入",
            onDismiss = { if (!vm.localLinkImporting) linkSheet = false },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(Radius.Control))
                    .background(Tokens.A10)
                    .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(Radius.Control))
                    .padding(horizontal = 14.dp, vertical = 13.dp),
            ) {
                if (linkInput.isEmpty()) {
                    Text("粘贴音频直链（https://…）", color = Tokens.T3, fontSize = TypeScale.Caption, maxLines = 1)
                }
                BasicTextField(
                    value = linkInput,
                    onValueChange = {
                        linkInput = it
                        vm.clearLocalLinkError()
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = Tokens.T1, fontSize = TypeScale.Caption),
                    cursorBrush = SolidColor(Tokens.Accent),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "粘贴音频直链" },
                )
            }
            val err = vm.localLinkError
            if (!err.isNullOrBlank()) {
                Text(
                    text = "导入失败：$err",
                    color = Tokens.Danger,
                    fontSize = TypeScale.Meta,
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
                    fontSize = TypeScale.DisplaySize,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = when {
                        vm.localRecordSaving -> "WAV"
                        vm.localRecordLiveActive -> "实时转写"
                        else -> "仅录音"
                    },
                    color = if (vm.localRecordLiveActive) Tokens.Accent else Tokens.T2,
                    fontSize = TypeScale.Caption,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (vm.localRecording && vm.localRecordLiveActive) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(Radius.Tile))
                            .background(Tokens.A06)
                            .padding(horizontal = 14.dp, vertical = Space.S),
                    ) {
                        Text(
                            text = vm.localRecordLiveText.ifBlank { "等待语音…" },
                            color = if (vm.localRecordLiveText.isBlank()) Tokens.T3 else Tokens.T1,
                            fontSize = TypeScale.Label,
                            lineHeight = 21.sp,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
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
private fun LocalAudioRow(vm: AppViewModel, item: LocalAudio, showDivider: Boolean) {
    val active = vm.localBatchRunning && vm.localActiveId == item.id
    val state = when {
        active -> "转写中…"
        item.done -> "已转写"
        else -> "待转写"
    }
    val initials = item.name.trim().take(2).uppercase().ifBlank { "AU" }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.M, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(Radius.Tile))
                    .background(if (item.done) Tokens.Accent.copy(alpha = 0.14f) else Tokens.A10),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = initials,
                    color = if (item.done) Tokens.Accent else Tokens.T2,
                    fontSize = TypeScale.Body,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    color = Tokens.T1,
                    fontSize = TypeScale.Subtitle,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.15).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 21.sp,
                )
                Text(
                    text = "${StatsRules.formatListened(item.durationMs)} · $state",
                    color = if (active || item.done) Tokens.Accent else Tokens.T3,
                    fontSize = TypeScale.Meta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .iconDescription("移除本地文件")
                    .cleanClick { vm.removeLocalAudio(item.id) },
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

