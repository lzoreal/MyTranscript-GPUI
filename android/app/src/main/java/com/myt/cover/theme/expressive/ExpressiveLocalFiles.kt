package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.Motion

/**
 * 本地文件：系统文件 / 音频直链 / 录音三种导入，本机离线批量转写（进度 + 可取消），逐条移除。
 * 列表行与经典一致：首两字母封面 + 名称 +「时长 · 转写中…/已转写/待转写」+ ✕；
 * 用留白与字重分层，不加分隔线。首次使用录音的麦克风权限由宿主申请。
 */
@Composable
fun ExLocalFilesView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val files = state.localFiles
    val canBatch = files.isNotEmpty() || state.localBatchRunning
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding() + 28.dp,
            ),
        ) {
            item(key = "header", contentType = "header") {
                ExTopBar(
                    title = "本地文件",
                    backContentDescription = "返回播客",
                    onBack = { send(ExIntent.Back) },
                )
            }
            item(key = "actions", contentType = "actions") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .background(p.primary)
                            .exClick(onClick = { send(ExIntent.OpenLocalImportSheet) }, pressScale = 0.97f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        MpIcon(MpIconKind.Folder, Modifier.size(16.dp), p.onPrimary)
                        Spacer(Modifier.size(6.dp))
                        ExText("导入音频", size = 14.sp, weight = FontWeight.Bold, color = p.onPrimary)
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .exGlass(RoundedCornerShape(50.dp), 23.dp, fill = if (canBatch) null else p.surfaceLow)
                            .exClick(enabled = canBatch, onClick = { send(ExIntent.ToggleBatchTranscribe) }, pressScale = 0.97f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        val batchTint = if (canBatch) p.onSurface else p.onSurfaceVariant
                        MpIcon(
                            if (state.localBatchRunning) MpIconKind.Close else MpIconKind.Mic,
                            Modifier.size(16.dp),
                            batchTint,
                        )
                        Spacer(Modifier.size(6.dp))
                        ExText(
                            text = if (state.localBatchRunning) "取消转写" else "批量转写",
                            size = 14.sp,
                            weight = FontWeight.SemiBold,
                            color = batchTint,
                        )
                    }
                }
            }
            if (state.localBatchRunning) {
                item(key = "batch", contentType = "batch") {
                    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ExText("离线转写", size = 13.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            state.localBatchFraction?.let { f ->
                                ExAnimatedCounter(
                                    value = (f * 100).toInt(),
                                    suffix = "%",
                                    color = p.primary,
                                    size = 12.sp,
                                    weight = FontWeight.Bold,
                                )
                            }
                        }
                        ExThinkingText(
                            text = state.localBatchStage.ifBlank { "准备本地转写…" },
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 2,
                            lineHeight = 18.sp,
                            dotSize = 3.5.dp,
                            dotGap = 3.dp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        val batchFraction by animateFloatAsState(
                            targetValue = (state.localBatchFraction ?: 0f).coerceIn(0f, 1f),
                            animationSpec = if (LocalExpressiveMotion.current) tween(Motion.SEEK, easing = Motion.Linear) else snap(),
                            label = "localBatchProgress",
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(50.dp))
                                .background(p.onSurface.copy(alpha = 0.12f))
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(batchFraction)
                                    .height(3.dp)
                                    .background(p.primary)
                            )
                        }
                    }
                }
            }
            if (files.isEmpty()) {
                item(key = "empty") {
                    Column(Modifier.padding(top = 26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        ExText(
                            text = "还没有导入本地文件",
                            size = 14.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                        )
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .exGlass(RoundedCornerShape(50), 18.dp)
                                .exClick(onClick = { send(ExIntent.OpenLocalImportSheet) }, pressScale = 0.96f)
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ExText("导入文件", size = 13.sp, weight = FontWeight.SemiBold, color = p.primary)
                        }
                    }
                }
            } else {
                item(key = "gap") { Spacer(Modifier.height(8.dp)) }
                items(files, key = { it.id }, contentType = { "local" }) { item ->
                    ExLocalFileRow(item, send, modifier = exAnimateItem())
                }
            }
        }
    }
}

/**
 * 本地文件浮层宿主：挂在 [ExpressiveApp] 根层（页签壳的 Dock 之上），不放在页面内容区内——
 * 否则底部面板会被后绘制的迷你胶囊 / 底部导航盖住并抢走点击。
 */
@Composable
internal fun ExLocalFilesSheet(state: ExUiState, send: (ExIntent) -> Unit) {
    val current = when {
        state.localRecording || state.localRecordSaving -> ExLocalOverlay.Record
        state.localSheet == ExLocalSheet.Import -> ExLocalOverlay.Import
        state.localSheet == ExLocalSheet.Link -> ExLocalOverlay.Link
        else -> null
    }
    // 关闭后保留最后一层内容，交给 ExOverlaySheet 播完下滑退场。
    var last by remember { mutableStateOf(ExLocalOverlay.Import) }
    if (current != null) last = current
    val visible = current != null
    when (last) {
        ExLocalOverlay.Record -> ExRecordSheet(state, send, visible)
        ExLocalOverlay.Import -> ExImportChooserSheet(send, visible)
        ExLocalOverlay.Link -> ExLinkSheet(state, send, visible)
    }
}

private enum class ExLocalOverlay { Record, Import, Link }

@Composable
private fun ExLocalFileRow(item: ExLocalFile, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (item.done) p.primary else p.onSurface.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            ExText(
                text = item.initials,
                size = 15.sp,
                weight = FontWeight.ExtraBold,
                letterSpacing = 0.4.sp,
                color = if (item.done) p.onPrimary else p.onSurfaceVariant,
            )
        }
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = item.name,
                size = 15.sp,
                weight = FontWeight.SemiBold,
                maxLines = 2,
                lineHeight = 21.sp,
                letterSpacing = (-0.15).sp,
            )
            if (item.active) {
                ExThinkingText(
                    text = item.sub,
                    size = 12.sp,
                    weight = FontWeight.SemiBold,
                    color = p.primary,
                    maxLines = 1,
                    dotSize = 3.5.dp,
                    dotGap = 3.dp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            } else {
                ExText(
                    text = item.sub,
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = if (item.done) p.primary else p.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        Spacer(Modifier.size(4.dp))
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "移除本地文件",
            onClick = { send(ExIntent.RemoveLocalFile(item.id)) },
            size = 34.dp,
            iconSize = 15.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
}

/** 本地文件页浮层外壳：遮罩（点按关闭）+ 底部玻璃面板 + 抓手 + 标题行。 */
@Composable
private fun ExLocalSheetShell(
    title: String,
    onDismiss: () -> Unit,
    visible: Boolean,
    closeDescription: String = "关闭",
    showClose: Boolean = true,
    content: @Composable () -> Unit,
) {
    val p = exPalette()
    ExOverlaySheet(visible = visible, onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(
                    RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
                    30.dp,
                    fill = p.sheet,
                    opaqueFill = true,
                )
                // 面板自身吃掉点击：点在面板空白 / 禁用按钮上不会穿透到背后遮罩或底栏而误关浮层
                .exClick(onClick = {}, role = null, pressScale = 1f, highlight = 0f)
                .navigationBarsPadding()
                .padding(bottom = 10.dp),
        ) {
            Box(
                Modifier
                    .padding(top = 10.dp)
                    .align(Alignment.CenterHorizontally)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50.dp))
                    .background(p.onSurface.copy(alpha = 0.26f))
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp).height(54.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText(title, size = 22.sp, weight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                if (showClose) {
                    ExIconButton(
                        icon = MpIconKind.Close,
                        contentDescription = closeDescription,
                        onClick = onDismiss,
                        size = 40.dp,
                        iconSize = 18.dp,
                        glass = false,
                        tint = p.onSurfaceVariant,
                    )
                }
            }
            content()
        }
    }
}

/** 导入方式选择：从文件选择 / 从链接导入 / 录一段。 */
@Composable
private fun ExImportChooserSheet(send: (ExIntent) -> Unit, visible: Boolean) {
    val p = exPalette()
    ExLocalSheetShell(title = "导入音频", onDismiss = { send(ExIntent.CloseLocalSheet) }, visible = visible) {
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            ExLocalSheetRow(
                icon = MpIconKind.Folder,
                label = "从文件选择",
                value = "mp3 / m4a / wav",
                onClick = { send(ExIntent.PickLocalAudio) },
            )
            ExLocalSheetRow(
                icon = MpIconKind.Download,
                label = "从链接导入",
                chevron = true,
                onClick = { send(ExIntent.OpenLocalLinkSheet) },
            )
            ExLocalSheetRow(
                icon = MpIconKind.Mic,
                label = "录一段",
                chevron = true,
                onClick = { send(ExIntent.StartRecording) },
            )
        }
    }
}

@Composable
private fun ExLocalSheetRow(
    icon: MpIconKind,
    label: String,
    value: String = "",
    chevron: Boolean = false,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .exClick(onClick = onClick, pressScale = 0.99f, highlight = 0.05f)
            .padding(horizontal = 22.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MpIcon(icon, Modifier.size(20.dp), p.onSurfaceVariant)
        Spacer(Modifier.size(14.dp))
        ExText(label, size = 15.sp, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) {
            ExText(value, size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
        }
        if (chevron) {
            MpIcon(
                MpIconKind.ChevronDown,
                Modifier.size(16.dp).graphicsLayer { rotationZ = -90f },
                p.onSurfaceFaint,
            )
        }
    }
}

/** 从链接导入：直链输入 + 错误行 + 导入按钮（下载中禁用并可看进度文案）。 */
@Composable
private fun ExLinkSheet(state: ExUiState, send: (ExIntent) -> Unit, visible: Boolean) {
    val p = exPalette()
    val importing = state.localLinkImporting
    val canImport = !importing && state.localLinkInput.isNotBlank()
    ExLocalSheetShell(
        title = "从链接导入",
        onDismiss = { if (!importing) send(ExIntent.CloseLocalSheet) },
        visible = visible,
        showClose = false,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .exGlass(RoundedCornerShape(18.dp), 18.dp)
                    .padding(horizontal = 14.dp, vertical = 13.dp),
            ) {
                if (state.localLinkInput.isEmpty()) {
                    ExText("粘贴音频直链（https://…）", size = 13.5.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                }
                BasicTextField(
                    value = state.localLinkInput,
                    onValueChange = { send(ExIntent.SetLocalLinkInput(it)) },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(p.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "粘贴音频直链" },
                )
            }
            state.localLinkError?.takeIf { it.isNotBlank() }?.let { err ->
                ExText(
                    text = "导入失败：$err",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.primary,
                    maxLines = 3,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(50.dp))
                    .background(if (canImport) p.primary else p.onSurface.copy(alpha = 0.12f))
                    .exClick(enabled = canImport, onClick = { send(ExIntent.ImportLocalLink) }, pressScale = 0.97f),
                contentAlignment = Alignment.Center,
            ) {
                ExStateText(
                    text = if (importing) "下载中…" else "导入",
                    size = 15.sp,
                    weight = FontWeight.Bold,
                    color = if (canImport) p.onPrimary else p.onSurfaceFaint,
                )
            }
        }
    }
}

/** 录一段：计时（保存时改为保存文案）+ 模式（WAV / 实时转写 / 仅录音）+ 实时识别文本 + 取消 / 停止并保存。 */
@Composable
private fun ExRecordSheet(state: ExUiState, send: (ExIntent) -> Unit, visible: Boolean) {
    val p = exPalette()
    val saving = state.localRecordSaving
    ExLocalSheetShell(
        title = "录一段",
        onDismiss = { if (!saving) send(ExIntent.CancelRecording) },
        visible = visible,
        showClose = false,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 8.dp)) {
            if (exMicroMotionOn()) {
                AnimatedContent(
                    targetState = saving,
                    transitionSpec = {
                        fadeIn(tween(Motion.FAST, easing = Motion.Decel)) togetherWith
                            fadeOut(tween(90, easing = Motion.Accel))
                    },
                    label = "recordClockMode",
                ) { isSaving ->
                    ExText(
                        text = if (isSaving) "正在保存录音…" else ExFormat.recordClock(state.localRecordElapsedMs),
                        size = 32.sp,
                        weight = FontWeight.ExtraBold,
                        letterSpacing = (-0.6).sp,
                    )
                }
            } else {
                ExText(
                    text = if (saving) "正在保存录音…" else ExFormat.recordClock(state.localRecordElapsedMs),
                    size = 32.sp,
                    weight = FontWeight.ExtraBold,
                    letterSpacing = (-0.6).sp,
                )
            }
            ExText(
                text = when {
                    saving -> "WAV"
                    state.localRecordLiveActive -> "实时转写"
                    else -> "仅录音"
                },
                size = 13.sp,
                weight = FontWeight.SemiBold,
                color = if (state.localRecordLiveActive) p.primary else p.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (state.localRecording && state.localRecordLiveActive) {
                val live = state.localRecordLiveText
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .exGlass(RoundedCornerShape(18.dp), 18.dp)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    if (live.isBlank()) {
                        ExThinkingText(
                            text = "等待语音…",
                            size = 14.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            dotSize = 7.dp,
                            dotGap = 7.dp,
                        )
                    } else {
                        ExText(
                            text = live,
                            size = 14.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurface,
                            maxLines = 6,
                            lineHeight = 21.sp,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!saving) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .background(p.onSurface.copy(alpha = 0.08f))
                            .exClick(onClick = { send(ExIntent.CancelRecording) }, pressScale = 0.97f),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExText("取消", size = 15.sp, weight = FontWeight.SemiBold)
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(50.dp))
                        .background(if (saving) p.onSurface.copy(alpha = 0.12f) else p.primary)
                        .exClick(enabled = !saving, onClick = { send(ExIntent.StopRecording) }, pressScale = 0.97f),
                    contentAlignment = Alignment.Center,
                ) {
                    ExStateText(
                        text = if (saving) "保存中…" else "停止并保存",
                        size = 15.sp,
                        weight = FontWeight.Bold,
                        color = if (saving) p.onSurfaceFaint else p.onPrimary,
                    )
                }
            }
        }
    }
}