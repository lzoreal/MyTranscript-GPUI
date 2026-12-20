package com.myt.cover.ui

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
            .clip(RoundedCornerShape(2.dp))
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
    val modelFraction = vm.asrModelFraction
    val modelError = vm.asrModelError
    val deletingModel = vm.asrModelDeleting
    val downModel = modelFraction != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Tokens.A10)
            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MpIcon(MpIconKind.Mic, Modifier.size(18.dp), Tokens.Accent)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "离线语音转写 · Vosk 英文小模型",
                color = Tokens.T1,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = "用 Vosk 在本机识别已下载单集的音频，不联网、不上传。仅支持英文且没有中文译文；结果按句时间戳缓存，可在阅读页随播放高亮。",
            color = Tokens.T3,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 6.dp),
        )

        if (!modelReady) {
            Spacer(Modifier.height(10.dp))
            if (downModel) {
                Text(
                    text = "${vm.asrModelStage.ifBlank { "正在下载模型" }} · ${((modelFraction ?: 0f) * 100).toInt()}%",
                    color = Tokens.T2,
                    fontSize = 12.sp,
                )
                AsrBar(modelFraction ?: 0f)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PrimaryPill(
                        text = "暂停下载（保留已下载部分）",
                        primary = false,
                        height = 34.dp,
                        fontSize = 12.sp,
                        onClick = { vm.cancelAsrModelDownload() },
                    )
                    Text("约 42 MB", color = Tokens.T3, fontSize = 11.sp)
                }
            } else {
                if (modelError != null) {
                    Text(
                        text = "上次下载失败：$modelError",
                        color = Tokens.T2,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryPill(
                        text = if (modelError != null) "重试下载模型" else "下载离线模型",
                        icon = MpIconKind.Download,
                        height = 36.dp,
                        fontSize = 13.sp,
                        onClick = { vm.downloadAsrModel() },
                    )
                    Text("首次需联网 · 约 42 MB · 解压到应用私有目录", color = Tokens.T3, fontSize = 11.sp)
                }
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Tokens.Accent)
                )
                Text(
                    text = "模型已就绪 · 本机占用 ${formatBytes(vm.asrModelSize)}",
                    color = Tokens.T2,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                if (showDeleteModel) {
                    PrimaryPill(
                        text = if (deletingModel) "删除中…" else "删除模型",
                        primary = false,
                        enabled = !deletingModel,
                        height = 32.dp,
                        fontSize = 12.sp,
                        onClick = { vm.deleteAsrModel() },
                    )
                }
            }

            if (ep == null) {
                Spacer(Modifier.height(8.dp))
                Text("当前没有选中的单集；在单集页或文字稿页可对本集已下载音频发起离线转写。", color = Tokens.T3, fontSize = 12.sp)
            } else {
                Spacer(Modifier.height(10.dp))
                val local = vm.hasLocalAudio(ep.id)
                val fracDownload = vm.downloadFraction(ep.id)
                val transcribing = vm.isTranscribing(ep.id)
                val result = vm.asrResultFor(ep.id)
                when {
                    !local -> {
                        Text(
                            text = if (fracDownload != null) {
                                "正在下载本集音频 ${((fracDownload) * 100).toInt()}% · 完成后才能离线转写"
                            } else {
                                "本集尚未下载到本机；离线转写只读取已下载的音频文件。"
                            },
                            color = Tokens.T2,
                            fontSize = 12.sp,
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
                                fontSize = 13.sp,
                                onClick = { vm.startDownload(ep) },
                            )
                        }
                    }
                    transcribing -> {
                        Text(
                            text = "${vm.asrStage.ifBlank { "离线转写中" }} · ${((vm.asrFraction ?: 0f) * 100).toInt()}%",
                            color = Tokens.T2,
                            fontSize = 12.sp,
                        )
                        AsrBar(vm.asrFraction ?: 0f)
                        Spacer(Modifier.height(8.dp))
                        PrimaryPill(
                            text = "取消转写",
                            primary = false,
                            height = 34.dp,
                            fontSize = 12.sp,
                            onClick = { vm.cancelTranscribe() },
                        )
                    }
                    else -> {
                        if (result != null) {
                            Text(
                                text = "已生成离线文字稿 · ${result.lines.size} 句（仅英文）",
                                color = Tokens.T2,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                        } else if (vm.hasAsrCache(ep.id)) {
                            Text(
                                text = "本集已有缓存的离线文字稿；重新加载文字稿时会优先显示，也可再次转写覆盖。",
                                color = Tokens.T2,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                        } else {
                            Text(
                                text = "本集已下载到本机（${formatBytes(vm.downloadedBytes(ep.id))}），可离线转写。",
                                color = Tokens.T2,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                        }
                        if (vm.asrError != null) {
                            Text(
                                text = "上次转写失败：${vm.asrError}",
                                color = Tokens.T2,
                                fontSize = 12.sp,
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
                                fontSize = 13.sp,
                                onClick = { vm.transcribeOffline(ep) },
                            )
                            if (result != null && onDone != null) {
                                PrimaryPill(
                                    text = "查看文字稿",
                                    primary = false,
                                    height = 36.dp,
                                    fontSize = 13.sp,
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
