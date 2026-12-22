package com.myt.cover.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.playback.LiveAsrRules
import com.myt.cover.playback.LiveLine
import kotlin.math.roundToInt

/** 实时识别错误态圆点/文字色（对齐桌面端 rgb(0.788, 0.388, 0.388)）。 */
private val LiveErrorColor = Color(0xFFC96363)

/**
 * 实时识别条（对齐桌面端 `.livebar` / `#liveBar`）：
 * 圆点（正常 accent / 错误红）+ 最新文本（单行省略）+ 已提前 N 秒药丸（非错且有提前量）+
 * 复制 + 停止（错误时为「关闭」）+ 底部 3dp 进度条（错误态不显示）。
 */
@Composable
fun LiveAsrBar(vm: AppViewModel, modifier: Modifier = Modifier) {
    val err = vm.liveErr
    val stream = vm.liveStream
    val lead = vm.advanceSecs
    val ahead = vm.liveAheadSec.coerceAtLeast(0.0)
    val pct = if (err) 0f else vm.liveProgress.coerceIn(0f, 1f)
    // 直播会话遇到普通暂停（手动 / 睡眠定时到点 / 音频焦点暂失）：保留会话但不再「跟随直播」，等继续播放再接着识别。
    val streamPaused = stream && vm.liveOn && vm.playbackState.let { st ->
        !st.isPlaying && !st.isBuffering && !st.ended && st.error == null && !st.idle
    }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xCC10171E))
            .border(0.75.dp, Color.White.copy(alpha = 0.10f), shape)
            .padding(horizontal = 9.dp, vertical = 4.dp)
            .semantics { contentDescription = "实时识别状态条" },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (err) LiveErrorColor else Tokens.Accent)
                    .iconDescription(if (err) "实时识别出错" else "实时识别中")
            )
            Text(
                text = vm.liveText.ifBlank { "实时识别中…" },
                color = if (err) LiveErrorColor else Tokens.T2,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!err && (stream || lead > 0)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (streamPaused) Tokens.T2.copy(alpha = 0.10f) else Tokens.Accent.copy(alpha = 0.12f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                        .iconDescription(
                            when {
                                streamPaused -> "直播已暂停，继续播放后会接着识别"
                                stream -> "直播流按播放进度实时识别，没有提前量"
                                else -> "识别进度已跑到播放前面多少秒（设置 → 实时字幕提前量）"
                            }
                        ),
                ) {
                    Text(
                        text = when {
                            streamPaused -> "已暂停"
                            stream -> "跟随直播"
                            else -> "已提前 ${ahead.roundToInt()} 秒"
                        },
                        color = if (streamPaused) Tokens.T2 else Tokens.Accent,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                    )
                }
            }
            if (!err) {
                LiveBarAction(
                    text = "复制",
                    color = Tokens.T2,
                    description = "复制本次实时识别的全部行（带时间戳）",
                ) { vm.liveCopy() }
            }
            LiveBarAction(
                text = if (err) "关闭" else "停止",
                color = Tokens.Accent,
                weight = FontWeight.SemiBold,
                description = if (stream) "停止本次实时识别" else "停止本次实时识别并恢复原文字稿",
            ) { vm.liveStop() }
        }
        if (!err) {
            Spacer(Modifier.height(5.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Tokens.A10)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(pct.coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(Tokens.Accent)
                )
            }
        }
    }
}

@Composable
private fun LiveBarAction(
    text: String,
    color: Color,
    description: String,
    weight: FontWeight = FontWeight.Normal,
    onClick: () -> Unit,
) {
    // 触控目标 48dp 高（审计 H6/L1：可点元素命中区 ≥48×48dp），文字仍紧凑居中。
    Box(
        modifier = Modifier
            .height(48.dp)
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .cleanClick(onClick = onClick, pressScale = 0.94f)
            .iconDescription(description)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontWeight = weight,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
    }
}

/**
 * 阅读页实时识别视图（对齐真壳 `.live-on`）：隐藏原文字稿，逐行显示本次识别行，
 * 最新一行高亮并带 REC 光标，行数变化时自动滚到底部；不写回文字稿。
 */
@Composable
fun LiveAsrTranscript(vm: AppViewModel, modifier: Modifier = Modifier) {
    val lines = vm.liveLines
    val err = vm.liveErr
    val text = vm.liveText
    val stream = vm.liveStream
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }
    Column(modifier = modifier.fillMaxSize()) {
        if (err) {
            Text(
                text = "$text（点实时识别条上的「关闭」结束本次识别；模型未就绪请去 设置 → 本地模型）",
                color = LiveErrorColor,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 8.dp),
            )
        }
        if (lines.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 24.dp, end = 20.dp, top = 30.dp),
            ) {
                Text(
                    text = if (err) "本次会话没有识别出文字" else "实时识别中…",
                    color = Tokens.T2,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                )
                if (!err) {
                    Text(
                        text = if (stream) {
                            "每约 5 秒识别一批，第一行出来需要几秒；直播识别结果只保留在本次会话，不会保存。"
                        } else {
                            "每约 5 秒识别一批，第一行出来需要几秒；结果只保留在本次会话，不写回文字稿。"
                        },
                        color = Tokens.T3,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
            ) {
                itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
                    LiveTranscriptRow(line = line, active = i == lines.lastIndex)
                }
            }
        }
    }
}

@Composable
private fun LiveTranscriptRow(line: LiveLine, active: Boolean) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(shape)
            .background(if (active) Tokens.Accent.copy(alpha = 0.06f) else Color.Transparent)
            .padding(vertical = 10.dp, horizontal = 8.dp)
            .semantics { selected = active },
        verticalAlignment = Alignment.Top,
    ) {
        // 当前行左侧竖条（对齐桌面端当前行渐变竖条；渐变收在 accent 色系内）。
        Box(
            Modifier
                .padding(top = 3.dp)
                .width(2.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(
                    if (active) {
                        Brush.verticalGradient(listOf(Tokens.Accent.copy(alpha = 0.95f), Tokens.Accent.copy(alpha = 0.22f)))
                    } else {
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                    }
                )
        )
        Text(
            text = LiveAsrRules.formatClock(line.atSec),
            color = if (active) Tokens.Accent else Tokens.T3,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier
                .padding(start = 8.dp, top = 2.dp)
                .width(42.dp),
        )
        val display = buildAnnotatedString {
            append(line.text)
            if (active) {
                withStyle(SpanStyle(color = Tokens.Accent)) { append(" ▍") }
            }
        }
        Text(
            text = display,
            color = if (active) Tokens.T1 else Tokens.T2,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
    }
}