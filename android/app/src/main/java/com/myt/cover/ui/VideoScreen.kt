package com.myt.cover.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.myt.cover.AppViewModel
import com.myt.cover.model.TranscriptUiState

@Composable
fun VideoScreen(vm: AppViewModel, episodeId: String) {
    val ep = vm.episode(episodeId) ?: return
    val show = vm.show(ep.showId) ?: return
    val context = LocalContext.current
    val state = vm.playbackState
    val isCurrent = state.currentMediaId == ep.id
    val videoMode = vm.isVideoActive(ep.id)
    val playing = videoMode && state.isPlaying
    val buffering = videoMode && state.isBuffering
    var sheet by remember(ep.id) { mutableStateOf<String?>(null) }
    var lineTarget by remember(ep.id) { mutableStateOf<LineTarget?>(null) }
    val transcriptState = vm.transcriptState
    val durationMs = (if (isCurrent && state.durationMs > 0L) state.durationMs else ep.durationSec * 1000L).coerceAtLeast(1L)
    val posMs = (if (videoMode) state.positionMs else vm.progressMs(ep)).coerceIn(0L, durationMs)
    val fraction = (posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val fracDownload = vm.downloadFraction(ep.id)
    // 控制器连接状态变化时触发重组，让 PlayerView 能及时绑定到新 controller。
    val player = if (state.connected) vm.player() else null

    LaunchedEffect(episodeId) {
        vm.ensureTranscript(ep.id)
        if (ep.hasVideo) vm.playVideo(ep)
    }

    TintBackground(show = show) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(title = "视频播放", onBack = { vm.handleBack() })
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 36.dp),
            ) {
                // 16:9 舞台：仅当 RSS 提供真实视频流时渲染视频，否则明确标注无视频流。
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black)
                        .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp)),
                ) {
                    if (ep.hasVideo) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                                    setKeepContentOnPlayerReset(true)
                                }
                            },
                            update = { view -> view.player = player },
                            onRelease = { view -> view.player = null },
                            modifier = Modifier.fillMaxSize(),
                        )
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.Black.copy(alpha = 0.52f))
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            MpIcon(MpIconKind.Play, Modifier.size(11.dp), Tokens.T1)
                            Text("真实视频流 · RSS enclosure", color = Tokens.T1, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        if (!playing) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(58.dp)
                                    .cleanClick { vm.toggleVideo(ep) }
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.90f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                MpIcon(MpIconKind.Play, Modifier.size(26.dp), Tokens.Ink)
                            }
                        }
                        if (videoMode && state.error != null) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = "视频播放失败：${state.error.take(70)}",
                                    color = Tokens.T1,
                                    fontSize = 12.sp,
                                )
                                Spacer(Modifier.height(6.dp))
                                PrimaryPill(
                                    text = "重试视频",
                                    height = 32.dp,
                                    fontSize = 12.sp,
                                    onClick = { vm.playVideo(ep) },
                                )
                            }
                        } else if (buffering) {
                            Text(
                                text = "视频缓冲中…",
                                color = Tokens.T1,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 42.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.66f))
                                    )
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color.White.copy(alpha = 0.26f)),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(fraction)
                                        .fillMaxHeight()
                                        .background(Color.White),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = formatClock(posMs / 1000L),
                                    color = Color.White.copy(alpha = 0.86f),
                                    fontSize = 11.sp,
                                )
                                Text(
                                    text = formatClock(durationMs / 1000L),
                                    color = Color.White.copy(alpha = 0.86f),
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    } else {
                        // 没有视频 enclosure：保留音频态的封面，但明确标注无视频流，不伪造画面。
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        listOf(show.c2Color, Color.Black.copy(alpha = 0.92f))
                                    )
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(118.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Brush.linearGradient(listOf(show.c1Color, show.c2Color))),
                                contentAlignment = Alignment.Center,
                            ) {
                                CoverImage(
                                    show = show,
                                    modifier = Modifier.matchParentSize(),
                                    shape = RoundedCornerShape(16.dp),
                                    monoSize = 30.sp,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(12.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.Black.copy(alpha = 0.52f))
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                MpIcon(MpIconKind.Info, Modifier.size(11.dp), Tokens.T1)
                                Text("无视频流 · 仅音频单集", color = Tokens.T1, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = "该单集 RSS 未提供视频流",
                                color = Tokens.T1,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 12.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                Text(
                    text = ep.title,
                    color = Tokens.T1,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 25.sp,
                    letterSpacing = (-0.4).sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
                )
                Text(
                    text = "${show.name} · ${ep.dateLabel} · ${formatDurationLabel(ep.durationSec)}",
                    color = Tokens.T2,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        text = "分享",
                        selected = false,
                        onClick = { shareText(context, "${ep.title} — ${show.name}") },
                    )
                    FilterChip(
                        text = when {
                            vm.isDownloaded(ep.id) -> "已下载"
                            fracDownload != null -> "下载中 ${((fracDownload) * 100).toInt()}%"
                            else -> "下载本集"
                        },
                        selected = vm.isDownloaded(ep.id),
                        onClick = {
                            when {
                                !ep.hasAudio -> vm.toast("该集没有可下载的音频或视频地址")
                                vm.isDownloaded(ep.id) -> vm.toast("已下载这一集")
                                vm.downloadFraction(ep.id) != null -> vm.toast("正在下载这一集…")
                                else -> vm.startDownload(ep)
                            }
                        },
                    )
                    if (ep.hasVideo) {
                        FilterChip(
                            text = "从头播放视频",
                            selected = false,
                            onClick = { vm.playVideo(ep, fromBeginning = true) },
                        )
                    }
                    FilterChip(
                        text = "字幕样式",
                        selected = false,
                        onClick = { sheet = "reader" },
                    )
                    FilterChip(
                        text = "打开播放页",
                        selected = false,
                        onClick = {
                            if (state.currentMediaId == ep.id) vm.openPlayer() else vm.playAndOpenPlayer(ep)
                        },
                    )
                }

                if (!ep.hasAudio) {
                    GlassNote("该集没有可播放的音频或视频地址，舞台与控制仅展示壳；字幕为示例稿。")
                    Spacer(Modifier.height(12.dp))
                } else if (!ep.hasVideo) {
                    GlassNote("该单集 RSS 未提供视频流（没有 video enclosure）。这里只显示封面与同步字幕；可返回用音频播放，或在视频 RSS 源里选择带视频的单集。")
                    Spacer(Modifier.height(12.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "字幕",
                        color = Tokens.T1,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.5).sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "跟播放同步",
                        color = Tokens.T3,
                        fontSize = 11.sp,
                    )
                }

                when (transcriptState) {
                    is TranscriptUiState.Idle, TranscriptUiState.Loading -> {
                        Text(
                            text = "正在加载字幕…",
                            color = Tokens.T3,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        )
                    }
                    is TranscriptUiState.Error -> {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                            Text(
                                text = transcriptState.message,
                                color = Tokens.T2,
                                fontSize = 13.sp,
                            )
                            Spacer(Modifier.height(8.dp))
                            PrimaryPill(
                                text = "重新加载字幕",
                                primary = false,
                                height = 36.dp,
                                fontSize = 13.sp,
                                onClick = { vm.loadTranscript(ep.id, force = true) },
                            )
                        }
                    }
                    is TranscriptUiState.Ready -> {
                        val result = transcriptState.result
                        val lines = result.lines
                        if (lines.isEmpty()) {
                            EmptyHint("这一集没有可显示的字幕。")
                        } else {
                            val currentIdx = lines.indexOfLast { it.startSec * 1000.0 <= posMs.toDouble() }
                                .coerceAtLeast(0)
                            val from = (currentIdx - 1).coerceAtLeast(0)
                            val to = (currentIdx + 2).coerceAtMost(lines.lastIndex)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                for (idx in from..to) {
                                    val line = lines[idx]
                                    val active = idx == currentIdx && isCurrent
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .cleanCombinedClick(
                                            onClick = {
                                                if (!ep.hasAudio) {
                                                    vm.toast("该集没有可播放的音频或视频地址")
                                                } else {
                                                    vm.playAndSeek(ep, (line.startSec * 1000.0).toLong())
                                                }
                                            },
                                            onLongClick = {
                                                lineTarget = LineTarget(ep.id, line.en, line.zh, line.startSec)
                                            },
                                        )
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (active) Tokens.A14 else Tokens.A06)
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                    ) {
                                        Text(
                                            text = line.en,
                                            color = if (active) Tokens.T1 else Tokens.T2,
                                            fontSize = if (active) 16.sp else 14.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            lineHeight = if (active) 22.sp else 20.sp,
                                        )
                                        if (vm.bilingual && line.zh.isNotBlank()) {
                                            Text(
                                                text = line.zh,
                                                color = if (active) Tokens.T2 else Tokens.T3,
                                                fontSize = if (active) 13.sp else 12.sp,
                                                lineHeight = 18.sp,
                                                modifier = Modifier.padding(top = 3.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = buildString {
                                    append(result.note)
                                    append(" · 点击任意字幕跳转")
                                },
                                color = Tokens.T3,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                GlassNote(
                    if (ep.hasVideo) {
                        "视频流来自该单集 RSS 的 video enclosure（多为 MP4），由同一个 Media3 播放器播放并在后台继续播声音；字幕来自文字稿，随播放进度高亮。下载按钮会下载该视频文件（而非仅音频）。"
                    } else {
                        "当前版本不会为没有视频源的节目合成视频：只有 RSS 明确提供 video enclosure 的单集才显示真实视频流。"
                    }
                )
            }
        }
        when (sheet) {
            "reader" -> GlassSheet(title = "字幕样式", onDismiss = { sheet = null }) {
                ReaderSettingsContent(vm)
            }
        }
        lineTarget?.let { target ->
            LineActionSheet(vm = vm, target = target, onDismiss = { lineTarget = null })
        }
    }
}
