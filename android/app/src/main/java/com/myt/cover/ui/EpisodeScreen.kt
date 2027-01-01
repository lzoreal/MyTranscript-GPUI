package com.myt.cover.ui

import com.myt.cover.*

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel

@Composable
fun EpisodeScreen(vm: AppViewModel, episodeId: String) {
    val ep = vm.episode(episodeId) ?: return
    val show = vm.show(ep.showId) ?: return
    val context = LocalContext.current
    val fav = vm.isFavorite(ep.id)
    val fracDownload = vm.downloadFraction(ep.id)
    val chaptersLoading = vm.chaptersLoading(ep.id)
    val chaptersChecked = vm.chaptersChecked(ep.id)
    val chapterError = vm.chapterError(ep.id)
    val aiChaptersBusy = vm.aiChaptersBusy(ep.id)
    val aiChapterError = vm.aiChapterError(ep.id)
    LaunchedEffect(ep.id) {
        vm.ensureChapters(ep.id)
        vm.ensureTranscript(ep.id)
    }
    val lines = if (vm.isTranscriptReady(ep.id)) vm.transcriptLines(ep.id) else emptyList()
    val sub = buildString {
        append(ep.dateLabel)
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
                        // M12：底部给悬浮底栏（约 76dp）+ 手势区留足空间，末项不被压住。
                        .padding(bottom = dockBottomInset(vm.dockExpanded)),
                ) {
                    // 首屏改为编辑式左对齐：封面作为节目锚点，标题与元信息承接，避免居中大封面挤压首屏。
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.M),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CoverImage(
                            show = show,
                            modifier = Modifier
                                .size(104.dp)
                                .cleanClick { vm.openShow(show.id) },
                            shape = RoundedCornerShape(Radius.Control),
                            monoSize = 30.sp,
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = show.name.uppercase(),
                                color = Tokens.T3,
                                fontSize = TypeScale.Meta,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = ep.title,
                                color = Tokens.T1,
                                fontSize = TypeScale.Headline,
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = 27.sp,
                                letterSpacing = (-0.6).sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 5.dp),
                            )
                            Text(
                                text = sub,
                                color = Tokens.T2,
                                fontSize = TypeScale.Meta,
                                lineHeight = 17.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = Space.M, end = Space.M, top = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        EpisodePlayPill(vm, ep, Modifier.weight(1f))
                        if (vm.moduleTranscript) {
                            PrimaryPill(
                                text = "读文字稿",
                                onClick = { vm.openReader(ep.id) },
                                primary = false,
                                modifier = Modifier.weight(1f),
                                height = 48.dp,
                            )
                        }
                    }
                    // 次级动作改无框 icon+Label 行（对齐样张 06）：加入队列 / 下载 / 视频 / 收藏 / 分享，不再一排胶囊。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EpisodeGhostAction(
                            icon = MpIconKind.QueueAdd,
                            label = "加入队列",
                            onClick = { vm.addToQueue(ep) },
                        )
                        EpisodeGhostAction(
                            icon = MpIconKind.DownloadCircle,
                            label = when {
                                vm.isDownloaded(ep.id) -> "已下载"
                                fracDownload != null -> "下载中"
                                else -> "下载"
                            },
                            active = vm.isDownloaded(ep.id),
                            onClick = {
                                when {
                                    !ep.hasAudio -> vm.toast("该集没有可下载的音频或视频地址")
                                    vm.isDownloaded(ep.id) -> vm.toast("已下载这一集")
                                    vm.downloadFraction(ep.id) != null -> vm.toast("正在下载这一集…")
                                    else -> vm.startDownload(ep)
                                }
                            },
                        )
                        if (vm.moduleVideo) {
                            EpisodeGhostAction(
                                icon = MpIconKind.Play,
                                label = "视频",
                                onClick = { vm.openVideo(ep.id) },
                            )
                        }
                        EpisodeGhostAction(
                            icon = if (fav) MpIconKind.StarFilled else MpIconKind.Star,
                            label = if (fav) "已收藏" else "收藏",
                            active = fav,
                            onClick = { vm.toggleFavorite(ep.id) },
                        )
                        EpisodeGhostAction(
                            icon = MpIconKind.Share,
                            label = "分享",
                            onClick = { vm.openEpisodeShare(ep.id) },
                        )
                    }
                    val aiOrigin = ep.chaptersOrigin.startsWith("Gemini")
                    val chaptersEmptyChecked = !chaptersLoading && !aiChaptersBusy && chaptersChecked && ep.chapters.isEmpty()
                    // 章节标题行右侧放次要操作，避免空态/错误态下方再多一整行胶囊把「文字稿」推到浮动底栏之下。
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = Space.M, end = Space.M, top = Space.M),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "章节",
                            color = Tokens.T1,
                            fontSize = TypeScale.Title,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.6).sp,
                            modifier = Modifier.weight(1f),
                        )
                        when {
                            aiChaptersBusy -> Unit
                            chapterError != null -> {
                                PrimaryPill(
                                    text = "重试",
                                    primary = false,
                                    height = 32.dp,
                                    fontSize = TypeScale.Meta,
                                    onClick = { vm.refreshChapters(ep.id) },
                                )
                                PrimaryPill(
                                    text = "AI 生成章节",
                                    primary = false,
                                    height = 32.dp,
                                    fontSize = TypeScale.Meta,
                                    onClick = { vm.generateAiChapters(ep.id) },
                                )
                            }
                            chaptersEmptyChecked -> {
                                // 空态收敛：动作合并到下方空态卡里，标题行右侧只留文字链「重新检查」。
                                Text(
                                    text = "重新检查",
                                    color = Tokens.T2,
                                    fontSize = TypeScale.Caption,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.Tiny))
                                        .cleanClick { vm.refreshChapters(ep.id) }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            }
                            ep.chapters.isNotEmpty() -> {
                                PrimaryPill(
                                    text = if (aiOrigin) "恢复 RSS" else "刷新",
                                    primary = false,
                                    height = 30.dp,
                                    fontSize = TypeScale.Meta,
                                    onClick = { vm.refreshChapters(ep.id) },
                                )
                                PrimaryPill(
                                    text = if (aiOrigin) "AI 重新生成" else "AI 生成",
                                    primary = false,
                                    height = 30.dp,
                                    fontSize = TypeScale.Meta,
                                    onClick = { vm.generateAiChapters(ep.id) },
                                )
                            }
                        }
                    }
                    if (chaptersEmptyChecked) {
                        // 章节空态合并为一条：一句说明 + 一个主操作（AI 生成章节）。
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = Space.M, end = Space.M, top = Space.S, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "这一集没有章节",
                                    color = Tokens.T1,
                                    fontSize = TypeScale.Label,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "可以从音频自动生成章节",
                                    color = Tokens.T3,
                                    fontSize = TypeScale.Meta,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            PrimaryPill(
                                text = "AI 生成章节",
                                primary = false,
                                height = 34.dp,
                                fontSize = TypeScale.Caption,
                                onClick = { vm.generateAiChapters(ep.id) },
                            )
                        }
                    } else {
                        Text(
                            text = when {
                                // M4：去掉 RSS / Podcast Chapters / 真实数据等实现术语，只描述用户可见状态。
                                aiChaptersBusy -> "正在用 AI 生成章节…"
                                chaptersLoading -> "正在加载章节…"
                                ep.chapters.isNotEmpty() -> (if (aiOrigin) "AI 章节" else "章节") + " · ${ep.chapters.size} 段"
                                else -> "尚未加载章节"
                            },
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(start = Space.M, end = Space.M, top = 2.dp),
                        )
                    }
                    if (aiChapterError != null) {
                        Spacer(Modifier.height(8.dp))
                        GlassNote("AI 生成章节失败：$aiChapterError")
                    }
                    if (chapterError != null) {
                        Spacer(Modifier.height(8.dp))
                        GlassNote("章节加载失败：$chapterError")
                    }
                    if (ep.chapters.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        EpisodeChapterList(vm, ep)
                    }
                    if (vm.moduleTranscript && lines.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = Space.M, end = 10.dp, top = Space.M),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "文字稿",
                                color = Tokens.T1,
                                fontSize = TypeScale.Title,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.6).sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "读全文",
                                color = Tokens.Accent,
                                fontSize = TypeScale.Caption,
                                fontWeight = FontWeight.Normal,
                                modifier = Modifier
                                    .cleanClick { vm.openReader(ep.id) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.padding(start = Space.M, end = Space.M, top = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(Space.S),
                        ) {
                            lines.take(3).forEach { line ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .cleanClick { vm.openReaderAt(ep.id, line.startSec) },
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = line.en,
                                        color = Tokens.T1,
                                        fontSize = TypeScale.Body,
                                        lineHeight = 22.5.sp,
                                    )
                                    if (vm.bilingual && line.zh.isNotBlank()) {
                                        Text(
                                            text = line.zh,
                                            color = Tokens.T2,
                                            fontSize = TypeScale.Caption,
                                            lineHeight = 19.5.sp,
                                            modifier = Modifier.padding(top = 3.dp),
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
                            text = "节目说明",
                            color = Tokens.T1,
                            fontSize = TypeScale.Title,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.6).sp,
                            modifier = Modifier.padding(start = Space.M, end = Space.M, top = Space.M),
                        )
                        Text(
                            text = ep.description,
                            color = Tokens.T2,
                            fontSize = TypeScale.Label,
                            lineHeight = 23.1.sp,
                            modifier = Modifier.padding(start = Space.M, end = Space.M, top = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 播放按钮只在该子组合体里订阅播放态/进度，500ms tick 不重排整页。 */
@Composable
private fun EpisodePlayPill(vm: AppViewModel, ep: com.myt.cover.model.Episode, modifier: Modifier = Modifier) {
    val state = vm.playbackState
    val isCurrent = state.currentMediaId == ep.id
    val playing = isCurrent && state.isPlaying
    val progressMs = vm.progressMs(ep)
    val durationMs = ep.durationSec * 1000L
    val partial = progressMs > 3_000L && progressMs < durationMs - 15_000L
    PrimaryPill(
        text = when {
            playing -> "暂停"
            partial -> "继续播放"
            else -> "播放"
        },
        icon = if (playing) MpIconKind.Pause else MpIconKind.Play,
        onClick = { vm.onEpisodePlayClicked(ep) },
        modifier = modifier,
        height = 48.dp,
    )
}

/** 章节列表：当前高亮索引经 derivedStateOf 仅在跨章时通知，行本身不订阅 tick。 */
@Composable
private fun EpisodeChapterList(vm: AppViewModel, ep: com.myt.cover.model.Episode) {
    val activeChapter by remember(ep.id, ep.chapters) {
        derivedStateOf {
            val state = vm.playbackState
            if (state.currentMediaId != ep.id || ep.chapters.isEmpty()) {
                -1
            } else {
                val pos = vm.progressMs(ep)
                ep.chapters.indexOfLast { pos >= it.startSec * 1000L }.coerceAtLeast(0)
            }
        }
    }
    Column(Modifier.padding(horizontal = Space.M, vertical = 6.dp)) {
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
                            if (vm.playbackState.currentMediaId == ep.id) {
                                vm.seekTo(targetMs)
                            } else {
                                vm.playAndSeek(ep, targetMs)
                            }
                            vm.openPlayer()
                        }
                    }
                    .padding(vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.S),
            ) {
                Text(
                    text = (index + 1).toString(),
                    color = Tokens.T3,
                    fontSize = TypeScale.Caption,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.width(24.dp),
                )
                Text(
                    text = ch.title,
                    color = Tokens.T1,
                    fontSize = TypeScale.Body,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatClock(ch.startSec.toLong()),
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    fontWeight = FontWeight.Normal,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

/** 无框次级动作：icon 18 + 11.5sp 标签，激活态用 Accent；竖排保持 5 个动作等距可点。 */
@Composable
private fun EpisodeGhostAction(
    icon: MpIconKind,
    label: String,
    onClick: () -> Unit,
    active: Boolean = false,
) {
    val tint = if (active) Tokens.Accent else Tokens.T2
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.Chip))
            .cleanClick { onClick() }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MpIcon(kind = icon, modifier = Modifier.size(19.dp), tint = tint)
        Text(
            text = label,
            color = tint,
            fontSize = TypeScale.Meta,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

