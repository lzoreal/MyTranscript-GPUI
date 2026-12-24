package com.myt.cover.ui

import com.myt.cover.*

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.model.Episode

@Composable
private fun AsrBar(fraction: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .height(4.dp)
            .clip(RoundedCornerShape(Radius.Pill))
            .background(Tokens.A22),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(Tokens.Accent),
        )
    }
}

/**
 * 离线语音转写入口（Vosk 英文小模型）：
 * 同时用于单集页 / 文字稿页 / 设置页。模型未就绪时负责下载/续传/解压进度与错误提示；
 * 就绪后只对本机已下载音频提供离线转写并显示进度，失败不伪造结果。
 */
@Composable
fun AsrPanel(
    vm: AppViewModel,
    ep: Episode?,
    onDone: (() -> Unit)? = null,
    showDeleteModel: Boolean = false,
) {
    val modelReady = vm.asrModelReady
    val modelError = vm.asrModelError
    val deletingModel = vm.asrModelDeleting
    // 只派生「是否正在下载」布尔；进度刻度由 AsrModelDownloading 独立订阅。
    val downModel by remember(vm) { derivedStateOf { vm.asrModelFraction != null } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.M, vertical = 6.dp)
            .clip(RoundedCornerShape(Radius.Tile))
            .background(Tokens.A06)
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MpIcon(MpIconKind.Mic, Modifier.size(18.dp), Tokens.Accent)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "离线语音转写",
                color = Tokens.T1,
                fontSize = TypeScale.Body,
                fontWeight = FontWeight.Bold,
            )
        }

        if (!modelReady) {
            Spacer(Modifier.height(10.dp))
            if (downModel) {
                AsrModelDownloading(vm)
            } else {
                if (modelError != null) {
                    Text(
                        text = "上次下载失败：$modelError",
                        color = Tokens.T2,
                        fontSize = TypeScale.Meta,
                        lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryPill(
                        text = if (modelError != null) "重试下载模型" else "下载离线模型",
                        icon = MpIconKind.Download,
                        height = 36.dp,
                        fontSize = TypeScale.Caption,
                        onClick = { vm.downloadAsrModel() },
                    )
                    Text("约 42 MB", color = Tokens.T3, fontSize = TypeScale.Meta)
                }
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(Radius.Pill))
                        .background(Tokens.Accent)
                )
                Text(
                    text = "已就绪 · ${formatBytes(vm.asrModelSize)}",
                    color = Tokens.T2,
                    fontSize = TypeScale.Meta,
                    modifier = Modifier.weight(1f),
                )
                if (showDeleteModel) {
                    PrimaryPill(
                        text = if (deletingModel) "删除中…" else "删除模型",
                        primary = false,
                        enabled = !deletingModel,
                        height = 32.dp,
                        fontSize = TypeScale.Meta,
                        onClick = { vm.deleteAsrModel() },
                    )
                }
            }

            if (ep == null) {
                Spacer(Modifier.height(8.dp))
                Text("当前没有选中的单集。", color = Tokens.T3, fontSize = TypeScale.Meta)
            } else {
                Spacer(Modifier.height(10.dp))
                val local = vm.hasLocalAudio(ep.id)
                val transcribing = vm.isTranscribing(ep.id)
                val result = vm.asrResultFor(ep.id)
                when {
                    !local -> {
                        AsrNotLocalContent(vm, ep)
                    }
                    transcribing -> {
                        AsrTranscribingProgress(vm)
                        Spacer(Modifier.height(8.dp))
                        PrimaryPill(
                            text = "取消转写",
                            primary = false,
                            height = 34.dp,
                            fontSize = TypeScale.Meta,
                            onClick = { vm.cancelTranscribe() },
                        )
                    }
                    else -> {
                        if (result != null) {
                            Text(
                                text = "已生成 · ${result.lines.size} 句",
                                color = Tokens.T2,
                                fontSize = TypeScale.Meta,
                                lineHeight = 18.sp,
                            )
                        } else if (vm.hasAsrCache(ep.id)) {
                            Text(
                                text = "已有离线文字稿。",
                                color = Tokens.T2,
                                fontSize = TypeScale.Meta,
                                lineHeight = 18.sp,
                            )
                        } else {
                            Text(
                                text = "已下载 · ${formatBytes(vm.downloadedBytes(ep.id))}",
                                color = Tokens.T2,
                                fontSize = TypeScale.Meta,
                                lineHeight = 18.sp,
                            )
                        }
                        if (vm.asrError != null) {
                            Text(
                                text = "上次转写失败：${vm.asrError}",
                                color = Tokens.T2,
                                fontSize = TypeScale.Meta,
                                lineHeight = 18.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            PrimaryPill(
                                text = if (result != null || vm.hasAsrCache(ep.id)) "重新转写" else "离线转写本集",
                                icon = MpIconKind.Mic,
                                height = 36.dp,
                                fontSize = TypeScale.Caption,
                                onClick = { vm.transcribeOffline(ep) },
                            )
                            if (result != null && onDone != null) {
                                PrimaryPill(
                                    text = "查看文字稿",
                                    primary = false,
                                    height = 36.dp,
                                    fontSize = TypeScale.Caption,
                                    onClick = onDone,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 模型下载进度子树：只有文案、进度条与暂停按钮随模型 fraction 重组。 */
@Composable
private fun AsrModelDownloading(vm: AppViewModel) {
    val fraction = vm.asrModelFraction ?: 0f
    Text(
        text = "${vm.asrModelStage.ifBlank { "正在下载模型" }} · ${(fraction * 100).toInt()}%",
        color = Tokens.T2,
        fontSize = TypeScale.Meta,
    )
    AsrBar(fraction)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PrimaryPill(
            text = "暂停下载",
            primary = false,
            height = 34.dp,
            fontSize = TypeScale.Meta,
            onClick = { vm.cancelAsrModelDownload() },
        )
        Text("约 42 MB", color = Tokens.T3, fontSize = TypeScale.Meta)
    }
}

/** 离线转写进度子树：只随 asrFraction 重组。 */
@Composable
private fun AsrTranscribingProgress(vm: AppViewModel) {
    val fraction = vm.asrFraction ?: 0f
    Text(
        text = "${vm.asrStage.ifBlank { "离线转写中" }} · ${(fraction * 100).toInt()}%",
        color = Tokens.T2,
        fontSize = TypeScale.Meta,
    )
    AsrBar(fraction)
}

/** 未下载本机音频时的提示/下载进度子树，避免下载 fraction 带动整个 AsrPanel。 */
@Composable
private fun AsrNotLocalContent(vm: AppViewModel, ep: Episode) {
    val fracDownload = vm.downloadFraction(ep.id)
    Text(
        text = if (fracDownload != null) {
            "下载本集音频 ${((fracDownload) * 100).toInt()}%"
        } else {
            "需先下载本集音频。"
        },
        color = Tokens.T2,
        fontSize = TypeScale.Meta,
        lineHeight = 18.sp,
    )
    if (fracDownload != null) {
        AsrBar(fracDownload)
    } else {
        Spacer(Modifier.height(8.dp))
        PrimaryPill(
            text = if (ep.hasAudio) "下载本集音频" else "本集没有可下载音频",
            primary = false,
            enabled = ep.hasAudio,
            height = 36.dp,
            fontSize = TypeScale.Caption,
            onClick = { vm.startDownload(ep) },
        )
    }
}
