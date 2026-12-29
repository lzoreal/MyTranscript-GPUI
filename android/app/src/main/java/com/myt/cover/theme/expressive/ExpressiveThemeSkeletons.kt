package com.myt.cover.theme.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 主题文字稿骨架 `paper`：窄栏纸页 + 时间戳边栏 + 细分隔线。 */
@Composable
fun ExThemeTranscriptPaper(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    bass: State<Float>,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val lines = state.transcript
    val current = state.transcriptActiveLine
    Box(modifier.fillMaxSize().testTag("ex-theme-tr-paper")) {
        ExAmbient(ExAmbientMode.Transcript, Modifier.matchParentSize(), bass = bass)
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ExTopBar(
                title = "文字稿",
                backContentDescription = "返回正在播放",
                onBack = { send(ExIntent.CloseTranscript) },
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(p.surfaceLow),
            ) {
                if (lines.isEmpty()) {
                    ExText(
                        text = if (state.transcriptLoading) "加载中" else "暂无文字稿",
                        size = 14.sp,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(20.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().testTag("ex-theme-tr-paper-list"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
                            val active = i == current
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (active) p.primary.copy(alpha = 0.08f) else Color.Transparent)
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                ExText(
                                    text = formatThemeLineTime(line.startSec),
                                    size = 11.sp,
                                    weight = FontWeight.Medium,
                                    color = if (active) p.primary else p.onSurfaceFaint,
                                    modifier = Modifier.width(44.dp).padding(top = 2.dp),
                                    tabularNums = true,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    if (line.en.isNotBlank()) {
                                        ExText(
                                            text = line.en,
                                            size = 15.sp,
                                            weight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (active) p.onSurface else p.onSurfaceVariant,
                                            maxLines = 6,
                                            lineHeight = 22.sp,
                                        )
                                    }
                                    if (line.zh.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        ExText(
                                            text = line.zh,
                                            size = 13.sp,
                                            color = p.onSurfaceVariant,
                                            maxLines = 4,
                                            lineHeight = 19.sp,
                                        )
                                    }
                                }
                            }
                            Box(
                                Modifier.fillMaxWidth().height(1.dp).background(p.onSurface.copy(alpha = 0.08f))
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 主题文字稿骨架 `split`：上方节目信息面板 + 下方独立文字稿列表。 */
@Composable
fun ExThemeTranscriptSplit(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    bass: State<Float>,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val lines = state.transcript
    val current = state.transcriptActiveLine
    val ep = state.nowPlaying
    Box(modifier.fillMaxSize().testTag("ex-theme-tr-split")) {
        ExAmbient(ExAmbientMode.Transcript, Modifier.matchParentSize(), bass = bass)
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ExTopBar(
                title = "文字稿",
                backContentDescription = "返回正在播放",
                onBack = { send(ExIntent.CloseTranscript) },
            )
            if (ep != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .exGlass(RoundedCornerShape(16.dp), 16.dp, slot = "panel")
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    ExText(
                        text = ep.episode.title,
                        size = 15.sp,
                        weight = FontWeight.Bold,
                        color = p.onSurface,
                        maxLines = 2,
                        lineHeight = 20.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    ExText(
                        text = ep.show.name,
                        size = 12.5.sp,
                        color = p.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (lines.isEmpty()) {
                ExText(
                    text = if (state.transcriptLoading) "加载中" else "暂无文字稿",
                    size = 14.sp,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("ex-theme-tr-split-list"),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                ) {
                    itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
                        val active = i == current
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height(18.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (active) p.primary else Color.Transparent)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                if (line.en.isNotBlank()) {
                                    ExText(
                                        text = line.en,
                                        size = 14.sp,
                                        weight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (active) p.onSurface else p.onSurfaceVariant,
                                        maxLines = 5,
                                        lineHeight = 20.sp,
                                    )
                                }
                                if (line.zh.isNotBlank()) {
                                    ExText(
                                        text = line.zh,
                                        size = 12.5.sp,
                                        color = p.onSurfaceFaint,
                                        maxLines = 3,
                                        lineHeight = 18.sp,
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            ExText(
                                text = formatThemeLineTime(line.startSec),
                                size = 11.sp,
                                color = p.onSurfaceFaint,
                                modifier = Modifier.padding(top = 2.dp),
                                tabularNums = true,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun formatThemeLineTime(sec: Double): String {
    val total = sec.toInt().coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}
