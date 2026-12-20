package com.myt.cover.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel

@Composable
fun EpisodeScreen(vm: AppViewModel, episodeId: String) {
    val ep = vm.episode(episodeId) ?: return
    val show = vm.show(ep.showId) ?: return
    val context = LocalContext.current
    val isCurrent = vm.playbackState.currentMediaId == ep.id
    val playing = isCurrent && vm.playbackState.isPlaying
    val fav = vm.isFavorite(ep.id)
    val progressMs = vm.progressMs(ep)
    val durationMs = ep.durationSec * 1000L
    val partial = progressMs > 3_000L && progressMs < durationMs - 15_000L
    val fracDownload = vm.downloadFraction(ep.id)
    val chaptersLoading = vm.chaptersLoading(ep.id)
    val chaptersChecked = vm.chaptersChecked(ep.id)
    val chapterError = vm.chapterError(ep.id)
    val aiChaptersBusy = vm.aiChaptersBusy(ep.id)
    val aiChapterError = vm.aiChapterError(ep.id)
    val activeChapter = if (isCurrent && ep.chapters.isNotEmpty()) {
        ep.chapters.indexOfLast { progressMs >= it.startSec * 1000L }.coerceAtLeast(0)
    } else -1
    LaunchedEffect(ep.id) {
        vm.ensureChapters(ep.id)
        vm.ensureTranscript(ep.id)
    }
    val lines = if (vm.isTranscriptReady(ep.id)) vm.transcriptLines(ep.id) else emptyList()
    val sub = buildString {
        append(show.name).append(" · ").append(ep.dateLabel)
        append(" · ").append(formatDurationLabel(ep.durationSec))
        if (ep.chapters.isNotEmpty()) append(" · ").append(ep.chapters.size).append(" 章")
        if (!ep.hasAudio) append(" · 无在线音频")
    }

    TintBackground(show = show) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.20f),
                            0.35f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.12f),
                        )
                    )
            )
            Column(Modifier.fillMaxSize()) {
                CrumbBar(title = "单集", onBack = { vm.handleBack() })
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 132.dp),
                ) {
                    Spacer(Modifier.height(30.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CoverImage(
                            show = show,
                            modifier = Modifier
                                .size(132.dp)
                                .cleanClick { vm.openShow(show.id) },
                            shape = RoundedCornerShape(14.dp),
                            monoSize = 36.sp,
                        )
                    }
                    Text(
                        text = ep.title,
                        color = Tokens.T1,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 25.sp,
                        letterSpacing = (-0.5).sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp),
                    )
                    Text(
                        text = sub,
                        color = Tokens.T2,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 7.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PrimaryPill(
                            text = when {
                                playing -> "暂停"
                                partial -> "继续播放"
                                else -> "播放"
                            },
                            icon = if (playing) MpIconKind.Pause else MpIconKind.Play,
                            onClick = { vm.onEpisodePlayClicked(ep) },
                            modifier = Modifier.weight(1f),
                            height = 46.dp,
                        )
                        PrimaryPill(
                            text = "读文字稿",
                            onClick = { vm.openReader(ep.id) },
                            primary = false,
                            modifier = Modifier.weight(1f),
                            height = 46.dp,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 20.dp, end = 20.dp, top = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            text = if (fav) "已收藏" else "收藏",
                            selected = fav,
                            onClick = { vm.toggleFavorite(ep.id) },
                        )
                        FilterChip(
                            text = "分享",
                            selected = false,
                            onClick = { shareText(context, "${ep.title} — ${show.name}") },
                        )
                        FilterChip(
                            text = if (vm.isInQueue(ep.id)) "已在队列" else "加入队列",
                            selected = vm.isInQueue(ep.id),
                            onClick = { vm.addToQueue(ep) },
                        )
                        if (ep.hasAudio) {
                            FilterChip(
                                text = "从头播放",
                                selected = false,
                                onClick = {
                                    vm.playEpisode(ep, fromBeginning = true)
                                    vm.openPlayer()
                                },
                            )
                        }
                        FilterChip(
                            text = when {
                                vm.isDownloaded(ep.id) -> "已下载"
                                fracDownload != null -> "下载中 ${((fracDownload) * 100).toInt()}%"
                                else -> "下载"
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
                        FilterChip(
                            text = if (ep.hasVideo) "播放视频" else "视频单集",
                            selected = ep.hasVideo,
                            onClick = { vm.openVideo(ep.id) },
                        )
                        FilterChip(
                            text = "摘录当前句",
                            selected = false,
                            onClick = { vm.captureExcerptHere(ep.id) },
                        )
                        FilterChip(
                            text = "摘录本 · ${vm.excerpts.size}",
                            selected = false,
                            onClick = { vm.openExcerpts() },
                        )
                    }
                    if (!ep.hasAudio) {
                        Spacer(Modifier.height(16.dp))
                        GlassNote(
                            "示例单集：本地 catalog 没有这个节目的音频源，播放与章节跳转不可用；文字稿为演示内容。"
                        )
                    }
                    Text(
                        text = "章节",
                        color = Tokens.T1,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.5).sp,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp),
                    )
                    val aiOrigin = ep.chaptersOrigin.startsWith("Gemini")
                    Text(
                        text = when {
                            aiChaptersBusy -> "Gemini 正在生成章节…"
                            chaptersLoading -> "正在从节目 RSS / Podcast Chapters 加载章节…"
                            ep.chapters.isNotEmpty() -> (if (aiOrigin) "AI 章节 · " else "真实章节 · ") +
                                "${ep.chapters.size} 段 · 来源：${ep.chaptersOrigin.ifBlank { "RSS / Podcast Chapters" }}"
                            chaptersChecked -> ep.chaptersOrigin.ifBlank { "该集 RSS 未提供章节数据" }
                            else -> "尚未加载章节"
                        },
                        color = Tokens.T3,
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp),
                    )
                    if (aiChapterError != null) {
                        Spacer(Modifier.height(8.dp))
                        GlassNote("AI 生成章节失败：$aiChapterError")
                    }
                    if (chapterError != null) {
                        Spacer(Modifier.height(8.dp))
                        GlassNote("章节加载失败：$chapterError")
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PrimaryPill(
                                text = "重试加载章节",
                                primary = false,
                                height = 34.dp,
                                fontSize = 12.sp,
                                onClick = { vm.refreshChapters(ep.id) },
                            )
                            PrimaryPill(
                                text = if (aiChaptersBusy) "AI 生成中…" else "AI 生成章节",
                                primary = false,
                                height = 34.dp,
                                fontSize = 12.sp,
                                onClick = { vm.generateAiChapters(ep.id) },
                            )
                        }
                    } else if (!chaptersLoading && !aiChaptersBusy && chaptersChecked && ep.chapters.isEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "无章节",
                                color = Tokens.T2,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            PrimaryPill(
                                text = "重新检查章节",
                                primary = false,
                                height = 32.dp,
                                fontSize = 12.sp,
                                onClick = { vm.refreshChapters(ep.id) },
                            )
                            PrimaryPill(
                                text = "AI 生成章节",
                                primary = false,
                                height = 32.dp,
                                fontSize = 12.sp,
                                onClick = { vm.generateAiChapters(ep.id) },
                            )
                        }
                    }
                    if (ep.chapters.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (aiOrigin) "当前为 Gemini 生成章节，可随时恢复 RSS 章节" else "点击章节跳到对应时间点；章节来自 RSS 真实数据",
                                color = Tokens.T3,
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f),
                            )
                            PrimaryPill(
                                text = if (aiChaptersBusy) "生成中…" else if (aiOrigin) "AI 重新生成" else "AI 生成",
                                primary = false,
                                height = 30.dp,
                                fontSize = 11.sp,
                                onClick = { vm.generateAiChapters(ep.id) },
                            )
                            PrimaryPill(
                                text = if (aiOrigin) "恢复 RSS" else "刷新",
                                primary = false,
                                height = 30.dp,
                                fontSize = 11.sp,
                                onClick = { vm.refreshChapters(ep.id) },
                            )
                        }
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                            ep.chapters.forEachIndexed { index, ch ->
                                if (index > 0) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(Color.White.copy(alpha = 0.06f))
                                    )
                                }
                                val isActive = index == activeChapter
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .cleanClick {
                                            if (!ep.hasAudio) {
                                                vm.toast("该集没有可播放的音频或视频地址")
                                            } else {
                                                val targetMs = ch.startSec * 1000L
                                                if (isCurrent) vm.seekTo(targetMs) else vm.playAndSeek(ep, targetMs)
                                                vm.openPlayer()
                                            }
                                        }
                                        .padding(vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = (index + 1).toString().padStart(2, '0'),
                                        color = if (isActive) Tokens.T1 else Tokens.T3,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.width(24.dp),
                                    )
                                    Text(
                                        text = ch.title,
                                        color = Tokens.T1,
                                        fontSize = 15.sp,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 2,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = formatClock(ch.startSec.toLong()),
                                        color = if (isActive) Tokens.Accent else Tokens.T3,
                                        fontSize = 12.sp,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    }
                    if (lines.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 10.dp, top = 24.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "文字稿",
                                color = Tokens.T1,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.5).sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "读全文",
                                color = Tokens.Accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .cleanClick { vm.openReader(ep.id) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) {
                            lines.take(3).forEachIndexed { index, line ->
                                if (index > 0) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp)
                                            .height(1.dp)
                                            .background(Color.White.copy(alpha = 0.06f))
                                    )
                                }
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .cleanClick { vm.openReaderAt(ep.id, line.startSec) }
                                        .padding(vertical = 6.dp)
                                ) {
                                    Text(
                                        text = line.en,
                                        color = Tokens.T1,
                                        fontSize = 14.sp,
                                        lineHeight = 21.sp,
                                    )
                                    if (vm.bilingual && line.zh.isNotBlank()) {
                                        Text(
                                            text = line.zh,
                                            color = Tokens.T2,
                                            fontSize = 13.sp,
                                            lineHeight = 20.sp,
                                            modifier = Modifier.padding(top = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    AdRangesPanel(vm, ep, lines)
                    PodcastExtrasPanel(vm, ep)
                    AskPanel(vm, ep, lines)
                    Spacer(Modifier.height(4.dp))
                    AsrPanel(vm, ep)
                    if (ep.description.isNotBlank()) {
                        Text(
                            text = "简介",
                            color = Tokens.T1,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
                        )
                        Text(
                            text = ep.description,
                            color = Tokens.T2,
                            fontSize = 14.sp,
                            lineHeight = 23.sp,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
                        )
                    }
                }
            }
        }
    }
}
