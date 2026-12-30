@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.myt.cover.ui

import com.myt.cover.*
import com.myt.cover.ui.motion.SHARED_COVER_PLAYER
import com.myt.cover.ui.motion.rememberSharedCoverBounds
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.SLEEP_OPTIONS
import com.myt.cover.data.RadioLyricLine
import com.myt.cover.data.RadioLyricsRules
import com.myt.cover.data.RadioLyricsVersion
import com.myt.cover.data.RadioScheduleRules
import com.myt.cover.data.RadioStation
import com.myt.cover.data.TintPair
import com.myt.cover.model.Chapter
import com.myt.cover.model.Episode
import kotlin.math.abs

private val PlayerTopFadeBrush = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.18f),
    1f to Color.Black.copy(alpha = 0.42f),
)

@Composable
fun PlayerScreen(
    vm: AppViewModel,
    shared: SharedTransitionScope? = null,
    animatedScope: AnimatedVisibilityScope? = null,
) {
    val liveStation = vm.liveStation()
    if (liveStation != null) {
        RadioPlayerScreen(vm, liveStation)
        return
    }
    val ep = vm.currentEpisode() ?: return
    val show = vm.show(ep.showId) ?: return
    val coverBounds = rememberSharedCoverBounds(shared, animatedScope, SHARED_COVER_PLAYER, show)
    val context = LocalContext.current
    var sheet by remember(ep.id) { mutableStateOf<String?>(null) }
    val fav = vm.isFavorite(ep.id)
    val chaptersLoading = vm.chaptersLoading(ep.id)
    val chaptersChecked = vm.chaptersChecked(ep.id)
    val chapterError = vm.chapterError(ep.id)
    LaunchedEffect(ep.id) { vm.ensureChapters(ep.id) }

    TintBackground(show = show) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(PlayerTopFadeBrush)
            )
            val artSize = 318.dp
                .coerceAtMost(maxWidth - 48.dp)
                .coerceAtMost(maxHeight * 0.38f)
                .coerceAtLeast(160.dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 10.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(40.dp)) {
                    CircleButton(
                        icon = MpIconKind.ChevronDown,
                        contentDescription = "收起播放器",
                        onClick = { vm.closePlayer() },
                        size = 38.dp,
                        iconSize = 20.dp,
                        glass = false,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                    Text(
                        text = "正在播放",
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    CircleButton(
                        icon = MpIconKind.More,
                        contentDescription = "更多",
                        onClick = { sheet = "more" },
                        size = 38.dp,
                        iconSize = 20.dp,
                        glass = false,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }

                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(artSize), contentAlignment = Alignment.Center) {
                    // 封面染色光晕：把当前节目主色柔化在封面背后，让深色画布与封面有色彩联系。
                    Box(
                        Modifier
                            .size(artSize + 76.dp)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        show.c1Color.copy(alpha = 0.34f),
                                        show.c2Color.copy(alpha = 0.12f),
                                        Color.Transparent,
                                    )
                                ),
                                CircleShape,
                            )
                    )
                    CoverImage(
                        show = show,
                        modifier = Modifier
                            .size(artSize)
                            .shadow(28.dp, RoundedCornerShape(Radius.Sheet), ambientColor = Color.Black, spotColor = Color.Black)
                            .then(coverBounds)
                            .then(
                                if (vm.moduleTranscript) {
                                    Modifier.cleanClick(pressScale = 0.98f) {
                                        vm.closePlayer()
                                        vm.openReader(ep.id)
                                    }.semantics { contentDescription = "看文字稿" }
                                } else Modifier
                            ),
                        shape = RoundedCornerShape(Radius.Sheet),
                        monoSize = 64.sp,
                    )
                }

                Text(
                    text = ep.title,
                    color = Tokens.T1,
                    fontSize = TypeScale.Title,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 26.sp,
                    letterSpacing = (-0.4).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .then(
                            if (vm.moduleTranscript) {
                                Modifier.cleanClick(pressScale = 0.985f) {
                                    vm.closePlayer()
                                    vm.openReader(ep.id)
                                }.semantics { contentDescription = "看文字稿" }
                            } else Modifier
                        ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = show.name,
                        color = Tokens.T2,
                        fontSize = TypeScale.Caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!ep.hasAudio) {
                        Text(
                            text = "示例 · 无在线音频",
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    } else if (ep.durationSec > 0) {
                        Text(
                            text = formatDurationLabel(ep.durationSec),
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }

                // 播放态 500ms tick 只下沉到进度/错误/播放键子组件，避免整页随 tick 重组。
                PlayerTransport(vm, ep)

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, start = 2.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .cleanClick { vm.skipEpisode(-1) }
                            .semantics { contentDescription = "上一集" },
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(MpIconKind.SkipPrev, Modifier.size(24.dp), Tokens.T1)
                    }
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .defaultMinSize(minWidth = 52.dp)
                            .clip(RoundedCornerShape(Radius.Control))
                            .cleanClick { vm.seekBy(-vm.seekBackSec * 1000L) }
                            .semantics { contentDescription = "后退 ${vm.seekBackSec} 秒" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("−${vm.seekBackSec}″", color = Tokens.T1, fontSize = TypeScale.Caption, fontWeight = FontWeight.Bold)
                    }
                    PlayerPlayButton(vm, ep.id)
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .defaultMinSize(minWidth = 52.dp)
                            .clip(RoundedCornerShape(Radius.Control))
                            .cleanClick { vm.seekBy(vm.seekForwardSec * 1000L) }
                            .semantics { contentDescription = "前进 ${vm.seekForwardSec} 秒" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+${vm.seekForwardSec}″", color = Tokens.T1, fontSize = TypeScale.Caption, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .cleanClick { vm.skipEpisode(1) }
                            .semantics { contentDescription = "下一集" },
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(MpIconKind.SkipNext, Modifier.size(24.dp), Tokens.T1)
                    }
                }

                // 主操作 5 等分（对齐原型 1×/睡眠/章节/队列/译文 一屏完整），无框 icon+label，不横滑、不裁切。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerChip(
                        icon = MpIconKind.Speed,
                        label = formatSpeed(vm.speed),
                        modifier = Modifier.weight(1f),
                        onClick = { sheet = "speed" },
                    )
                    PlayerChip(
                        icon = MpIconKind.Sleep,
                        label = if (vm.sleepKey == "off") "睡眠" else vm.sleepLabel,
                        active = vm.sleepKey != "off",
                        modifier = Modifier.weight(1f),
                        onClick = { sheet = "sleep" },
                    )
                    PlayerChip(
                        icon = MpIconKind.List,
                        label = "章节",
                        modifier = Modifier.weight(1f),
                        onClick = { sheet = "chapters" },
                    )
                    PlayerChip(
                        icon = MpIconKind.SkipNext,
                        label = "队列",
                        modifier = Modifier.weight(1f),
                        onClick = { sheet = "queue" },
                    )
                    PlayerChip(
                        icon = MpIconKind.Book,
                        label = if (vm.bilingual) "译文" else "仅英文",
                        active = vm.bilingual,
                        modifier = Modifier.weight(1f),
                        onClick = { sheet = "translation" },
                    )
                }
                // 次要操作收进 ghost 行（无框横向 icon+label），上方 hairline 分隔，对齐样张 02。
                Box(
                    Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.10f))
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val chipFrac = vm.downloadFraction(ep.id)
                    val chipDone = vm.isDownloaded(ep.id)
                    PlayerChip(
                        icon = MpIconKind.Download,
                        label = when {
                            chipDone -> "已下载"
                            chipFrac != null -> "下载中"
                            else -> "下载"
                        },
                        active = chipDone,
                        ghost = true,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            when {
                                chipDone -> vm.toast("已下载这一集")
                                vm.downloadFraction(ep.id) != null -> vm.toast("正在下载这一集…")
                                else -> vm.startDownload(ep)
                            }
                        },
                    )
                    PlayerChip(
                        icon = MpIconKind.Share,
                        label = "分享",
                        ghost = true,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.openEpisodeShare(ep.id) },
                    )
                    PlayerChip(
                        icon = if (fav) MpIconKind.StarFilled else MpIconKind.Star,
                        label = if (fav) "已收藏" else "收藏",
                        active = fav,
                        ghost = true,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.toggleFavorite(ep.id) },
                    )
                }
                Spacer(Modifier.height(4.dp))
            }

            when (sheet) {
                "speed" -> GlassSheet(title = "播放速度", onDismiss = { sheet = null }) {
                    AppViewModel.SPEED_OPTIONS.forEach { value ->
                        SheetRow(
                            label = "${formatSpeed(value)} 倍速",
                            selected = abs(vm.speed - value) < 0.01f,
                            value = if (abs(vm.speed - value) < 0.01f) "当前" else null,
                        ) {
                            vm.applySpeed(value)
                            sheet = null
                        }
                    }
                    }
                "sleep" -> GlassSheet(title = "睡眠定时", onDismiss = { sheet = null }) {
                    SLEEP_OPTIONS.forEach { opt ->
                        SheetRow(
                            label = opt.label,
                            selected = vm.sleepKey == opt.key,
                        ) {
                            vm.setSleep(opt.key)
                            sheet = null
                        }
                    }
                }
                "chapters" -> GlassSheet(
                    title = if (ep.chapters.isEmpty()) "章节 · 无章节" else "章节 · ${ep.chapters.size} 段",
                    onDismiss = { sheet = null },
                ) {
                    when {
                        chaptersLoading -> {
                            Text(
                                text = "正在加载章节…",
                                color = Tokens.T2,
                                fontSize = TypeScale.Caption,
                                lineHeight = 20.sp,
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                            )
                        }
                        chapterError != null -> {
                            Text(
                                text = "章节加载失败：$chapterError",
                                color = Tokens.T2,
                                fontSize = TypeScale.Caption,
                                lineHeight = 20.sp,
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                            )
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                                PrimaryPill(
                                    text = "重试加载章节",
                                    primary = false,
                                    height = 36.dp,
                                    fontSize = TypeScale.Caption,
                                    onClick = { vm.refreshChapters(ep.id) },
                                )
                            }
                        }
                        ep.chapters.isEmpty() -> {
                            EmptyHint("无章节", icon = MpIconKind.List)
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                                PrimaryPill(
                                    text = "重新检查章节",
                                    primary = false,
                                    height = 36.dp,
                                    fontSize = TypeScale.Caption,
                                    onClick = { vm.refreshChapters(ep.id) },
                                )
                            }
                        }
                        else -> {
                            ep.chapters.forEachIndexed { index, ch ->
                                PlayerChapterRow(vm, ep, index, ch) { sheet = null }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PrimaryPill(
                                    text = "刷新",
                                    primary = false,
                                    height = 32.dp,
                                    fontSize = TypeScale.Meta,
                                    onClick = { vm.refreshChapters(ep.id) },
                                )
                            }
                        }
                    }
                }
                "queue" -> GlassSheet(title = "队列 · 接下来 ${vm.queueIds.size} 集", onDismiss = { sheet = null }) {
                    PrimaryPill(
                        text = "管理队列",
                        primary = false,
                        height = 40.dp,
                        fontSize = TypeScale.Caption,
                        onClick = {
                            sheet = null
                            vm.openQueue()
                        },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(),
                    )
                    val queued = remember(vm.queueIds) { vm.queueIds.mapNotNull { vm.episode(it) } }
                    if (queued.isEmpty()) {
                        EmptyHint("队列是空的。", icon = MpIconKind.List)
                    } else {
                        Box(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                            LazyColumn(Modifier.fillMaxWidth()) {
                                items(queued, key = { it.id }) { item ->
                                    val itemShow = vm.show(item.showId)
                                    SheetRow(
                                        label = item.title,
                                        supporting = (itemShow?.name.orEmpty() + " · " + formatDurationLabel(item.durationSec)).trim(' ', '·'),
                                    ) {
                                        if (!item.hasAudio) {
                                            vm.toast("该集没有可播放的音频或视频地址")
                                        } else {
                                            vm.playEpisode(item)
                                            sheet = null
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                "translation" -> GlassSheet(title = "译文显示", onDismiss = { sheet = null }) {
                    SheetRow(
                        label = "双语并排",
                        selected = vm.bilingual,
                    ) {
                        vm.applyBilingual(true)
                        sheet = null
                    }
                    SheetRow(
                        label = "仅英文",
                        selected = !vm.bilingual,
                    ) {
                        vm.applyBilingual(false)
                        sheet = null
                    }
                }
                "more" -> GlassSheet(title = "正在播放", onDismiss = { sheet = null }) {
                    SheetRow(
                        label = if (fav) "取消收藏这一集" else "收藏这一集",
                    ) {
                        vm.toggleFavorite(ep.id)
                        sheet = null
                    }
                    if (vm.moduleTranscript) {
                        SheetRow(
                            label = "看文字稿",
                        ) {
                            sheet = null
                            vm.closePlayer()
                            vm.openReader(ep.id)
                        }
                    }
                    // 实时识别入口（对齐桌面端「更多工具」里的 liveBtn）：模块关闭时整行不渲染。
                    if (vm.moduleLiveAsr) {
                        SheetRow(
                            label = if (vm.liveOn) "停止实时识别" else "实时识别",
                            selected = vm.liveOn,
                            value = if (vm.liveOn) "停止" else null,
                        ) {
                            vm.liveToggle()
                            sheet = null
                        }
                        if (vm.liveOn && vm.liveEpisodeId == ep.id) {
                            SheetRow(
                                label = "复制识别文本",
                                value = if (vm.liveVisibleLines.isEmpty()) "暂无" else "${vm.liveVisibleLines.size} 行",
                                onClick = { vm.liveCopy() },
                            )
                        }
                    }
                    SheetRow(
                        label = "查看节目",
                        supporting = show.name,
                    ) {
                        sheet = null
                        vm.openShowAndClosePlayer(ep.showId)
                    }
                    SheetRow(
                        label = "单集详情",
                    ) {
                        sheet = null
                        vm.openEpisodeAndClosePlayer(ep.id)
                    }
                    val frac = vm.downloadFraction(ep.id)
                    SheetRow(
                        label = when {
                            vm.isDownloaded(ep.id) -> "已下载这一集"
                            frac != null -> "下载中 ${(frac * 100).toInt()}%"
                            else -> "下载这一集"
                        },
                    ) {
                        if (!vm.isDownloaded(ep.id) && vm.downloadFraction(ep.id) == null) vm.startDownload(ep)
                        sheet = null
                    }
                    if (vm.moduleVideo) {
                        SheetRow(
                            label = if (ep.hasVideo) "播放视频" else "视频单集",
                        ) {
                            sheet = null
                            vm.closePlayer()
                            vm.openVideo(ep.id)
                        }
                    }
                    SheetRow(
                        label = "分享",
                    ) {
                        sheet = null
                        vm.openEpisodeShare(ep.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerChip(
    icon: MpIconKind,
    label: String,
    active: Boolean = false,
    ghost: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val chipTint by animateColorAsState(
        targetValue = when {
            active -> Tokens.Accent
            ghost -> Tokens.T3
            else -> Tokens.T2
        },
        animationSpec = tween(Motion.FAST, easing = Motion.Std),
        label = "playerChipTint",
    )
    if (ghost) {
        Row(
            modifier = modifier
                .height(40.dp)
                .clip(RoundedCornerShape(Radius.Tile))
                .cleanClick(onClick = onClick),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MpIcon(icon, Modifier.size(16.dp), chipTint)
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                color = chipTint,
                fontSize = TypeScale.Meta,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        // 主操作无框 icon+label（对齐样张 02）：默认 T2，激活薄荷；点击涟漪由 cleanClick 提供。
        Column(
            modifier = modifier
                .height(48.dp)
                .clip(RoundedCornerShape(Radius.Tile))
                .cleanClick(onClick = onClick),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            MpIcon(icon, Modifier.size(21.dp), chipTint)
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                color = chipTint,
                fontSize = TypeScale.Meta,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.1.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 仅该子树订阅播放态与进度；错误条、进度条、时间文本随 500ms tick 局部重组。 */
@Composable
private fun PlayerTransport(vm: AppViewModel, ep: Episode) {
    val state = vm.playbackState
    var scrub by remember(ep.id) { mutableStateOf<Float?>(null) }
    val duration = (if (state.durationMs > 0L) state.durationMs else ep.durationSec * 1000L).coerceAtLeast(1L)
    val livePos = vm.progressMs(ep)
    val posMs = scrub?.let { (duration * it).toLong() } ?: livePos
    val fraction = (posMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val isCurrent = state.currentMediaId == ep.id
    val loading = state.isBuffering && isCurrent

    if (isCurrent && state.error != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .clip(RoundedCornerShape(Radius.Tile))
                .background(Color.Black.copy(alpha = 0.32f))
                .padding(horizontal = Space.S, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "播放失败：${state.error.take(72)}",
                color = Tokens.T1,
                fontSize = TypeScale.Meta,
                lineHeight = 17.sp,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            PrimaryPill(
                text = "重试",
                onClick = { vm.retryPlayback() },
                primary = false,
                height = 28.dp,
                fontSize = TypeScale.Meta,
            )
        }
    }

    Box(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        SeekBar(
            fraction = fraction,
            scrubbing = scrub != null,
            description = "${formatClock(posMs / 1000L)} / ${formatClock(duration / 1000L)}",
            onScrub = { scrub = it },
            onCommit = { f ->
                scrub = null
                val target = (duration * f).toLong()
                if (isCurrent) {
                    vm.seekTo(target)
                } else if (ep.hasAudio) {
                    vm.playAndSeek(ep, target)
                } else {
                    vm.toast("该集没有可播放的音频或视频地址")
                }
            },
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = if (loading && scrub == null) "缓冲中…" else formatClock(posMs / 1000L),
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
        Text(
            text = formatRemaining(posMs, duration),
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
    }
}

/** 播放/暂停按钮只订阅 isPlaying 与 currentMediaId。 */
@Composable
private fun PlayerPlayButton(vm: AppViewModel, episodeId: String) {
    val state = vm.playbackState
    val playing = state.isPlaying && state.currentMediaId == episodeId
    Box(
        modifier = Modifier
            .size(60.dp)
            .clip(CircleShape)
            .cleanClick { vm.togglePlay() }
            .background(Tokens.T1)
            .semantics { contentDescription = if (playing) "暂停" else "播放" },
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(
            kind = if (playing) MpIconKind.Pause else MpIconKind.Play,
            modifier = Modifier.size(26.dp),
            tint = Tokens.Ink,
        )
    }
}

/** 章节行只在章节浮层打开时组合，独立订阅当前播放进度计算高亮。 */
@Composable
private fun PlayerChapterRow(
    vm: AppViewModel,
    ep: Episode,
    index: Int,
    ch: Chapter,
    onClose: () -> Unit,
) {
    val state = vm.playbackState
    val posMs = vm.progressMs(ep)
    val isCurrent = state.currentMediaId == ep.id
    val activeChapter = if (ep.chapters.isEmpty()) {
        -1
    } else {
        ep.chapters.indexOfLast { posMs >= it.startSec * 1000L }.coerceAtLeast(0)
    }
    SheetRow(
        label = "${(index + 1).toString().padStart(2, '0')}  ${ch.title}",
        value = formatClock(ch.startSec.toLong()),
        selected = isCurrent && index == activeChapter,
    ) {
        if (!ep.hasAudio) {
            vm.toast("该集没有可播放的音频或视频地址")
        } else if (isCurrent) {
            vm.seekTo(ch.startSec * 1000L)
        } else {
            vm.playAndSeek(ep, ch.startSec * 1000L)
        }
        onClose()
    }
}

@Composable
private fun SeekBar(
    fraction: Float,
    scrubbing: Boolean,
    description: String,
    onScrub: (Float) -> Unit,
    onCommit: (Float) -> Unit,
) {
    val density = LocalDensity.current
    val smoothFraction = animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = if (scrubbing) snap() else tween(Motion.SEEK, easing = Motion.Linear),
        label = "seekFraction",
    )
    val knobDp = animateDpAsState(
        targetValue = if (scrubbing) 7.dp else 6.dp,
        animationSpec = Motion.Spring.SnappyDp,
        label = "seekKnob",
    )
    val halo = animateFloatAsState(
        targetValue = if (scrubbing) 1f else 0f,
        animationSpec = tween(Motion.FAST, easing = Motion.Std),
        label = "seekHalo",
    )
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val knobPx = with(density) { 6.dp.toPx() }
                    val trackStart = knobPx
                    val trackWidth = (size.width.toFloat() - knobPx * 2f).coerceAtLeast(1f)
                    fun fracOf(x: Float): Float = ((x - trackStart) / trackWidth).coerceIn(0f, 1f)
                    var f = fracOf(down.position.x)
                    onScrub(f)
                    drag(down.id) { change ->
                        f = fracOf(change.position.x)
                        onScrub(f)
                        change.consume()
                    }
                    onCommit(f)
                }
            }
            .semantics {
                contentDescription = "播放进度"
                stateDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f)
                setProgress { target ->
                    onCommit(target.coerceIn(0f, 1f))
                    true
                }
            }
    ) {
        val cy = size.height / 2f
        val trackH = 4.dp.toPx()
        val knobR = with(density) { knobDp.value.toPx() }
        val haloAlpha = halo.value
        val trackW = (size.width - knobR * 2f).coerceAtLeast(1f)
        val f = smoothFraction.value.coerceIn(0f, 1f)
        val knobCenter = Offset(knobR + trackW * f, cy)
        drawRoundRect(
            color = Color.White.copy(alpha = 0.16f),
            topLeft = Offset(knobR, cy - trackH / 2f),
            size = Size(trackW, trackH),
            cornerRadius = CornerRadius(trackH / 2f),
        )
        if (f > 0.001f) {
            drawRoundRect(
                color = Tokens.Accent,
                topLeft = Offset(knobR, cy - trackH / 2f),
                size = Size(trackW * f, trackH),
                cornerRadius = CornerRadius(trackH / 2f),
            )
        }
        if (haloAlpha > 0.01f) {
            drawCircle(
                color = Color.White.copy(alpha = 0.14f * haloAlpha),
                radius = knobR * 2.1f,
                center = knobCenter,
            )
        }
        drawCircle(
            color = Color.White,
            radius = knobR,
            center = knobCenter,
        )
    }
}

@Composable
private fun RadioPlayerScreen(vm: AppViewModel, station: RadioStation) {
    val show = vm.currentShow()
    val context = LocalContext.current
    val state = vm.playbackState
    val mediaId = vm.radioMediaId(station)
    val liveHere = vm.liveOn && vm.liveEpisodeId == mediaId
    val isCurrent = state.currentMediaId == mediaId
    val playing = isCurrent && state.isPlaying
    val loading = isCurrent && state.isBuffering
    val fav = vm.isRadioFavorite(station.id)
    var sheet by remember(station.id) { mutableStateOf<String?>(null) }
    val subtitle = remember(station.country, station.city, station.tags) {
        listOf(station.country, station.city, station.tags)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .ifBlank { "网络电台" }
    }
    val schedule = if (vm.radioScheduleStationId == station.id) vm.radioSchedule else null
    val scheduleLoading = vm.radioScheduleStationId == station.id && vm.radioScheduleLoading
    val nowPlaying = vm.radioNowPlayingFor(station)
    val artwork = rememberRadioNowArtwork(station.favicon, nowPlaying?.coverUrl, nowPlaying?.title, nowPlaying?.artist)
    val artworkTint by produceState<TintPair?>(initialValue = null, key1 = artwork) {
        value = if (artwork == null) null else withContext(Dispatchers.Default) { tintRadioArtwork(artwork) }
    }
    val lyricKey = nowPlaying?.let { "${it.artist}|${it.title}" }
    val lyricScope = rememberCoroutineScope()
    var lyricLines by remember(lyricKey) { mutableStateOf<List<RadioLyricLine>>(emptyList()) }
    var lyricsSynced by remember(lyricKey) { mutableStateOf(true) }
    var lyricsLoading by remember(lyricKey) { mutableStateOf(false) }
    var lyricsFetched by remember(lyricKey) { mutableStateOf(false) }
    var lyricVersions by remember(lyricKey) { mutableStateOf<List<RadioLyricsVersion>>(emptyList()) }
    var lyricVersionIndex by remember(lyricKey) { mutableStateOf(0) }
    var lyricSearchOpen by remember(lyricKey) { mutableStateOf(false) }
    var lyricQuery by remember(lyricKey) { mutableStateOf("") }
    var lyricSearching by remember { mutableStateOf(false) }
    var lyricSearchMiss by remember { mutableStateOf(false) }
    val applyLyricVersion: (List<RadioLyricsVersion>, Int) -> Unit = { versions, idx ->
        lyricVersions = versions
        lyricVersionIndex = idx
        val picked = versions.getOrNull(idx)
        lyricLines = picked?.lyrics?.lines.orEmpty()
        lyricsSynced = picked?.lyrics?.synced ?: true
        lyricsFetched = true
    }
    LaunchedEffect(lyricKey) {
        lyricVersions = emptyList()
        lyricVersionIndex = 0
        lyricSearchOpen = false
        lyricQuery = ""
        lyricSearchMiss = false
        val np = nowPlaying ?: return@LaunchedEffect
        if (np.title.isBlank()) return@LaunchedEffect
        lyricsLoading = true
        val versions = vm.radioLyricVersions(np.artist, np.title)
        applyLyricVersion(versions, RadioLyricsRules.preferredVersionIndex(versions))
        lyricsLoading = false
        lyricsFetched = true
    }
    LaunchedEffect(station.id) { vm.loadRadioSchedule(station) }
    var liveClockMs by remember(station.id) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(station.id) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            liveClockMs = System.currentTimeMillis()
        }
    }
    val liveNowMin = remember(schedule, liveClockMs) {
        schedule?.let { RadioScheduleRules.minutesOfDay(liveClockMs, java.time.ZoneId.of(it.zoneId)) } ?: 0
    }

    TintBackground(show = null, artworkTint = artworkTint) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(PlayerTopFadeBrush)
            )
            val artSize = 184
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 10.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(40.dp)) {
                    CircleButton(
                        icon = MpIconKind.ChevronDown,
                        contentDescription = "收起播放器",
                        onClick = { vm.closePlayer() },
                        size = 38.dp,
                        iconSize = 20.dp,
                        glass = true,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                    Text(
                        text = "正在直播",
                        color = Tokens.T2,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    CircleButton(
                        icon = MpIconKind.More,
                        contentDescription = "更多",
                        onClick = { sheet = "more" },
                        size = 38.dp,
                        iconSize = 20.dp,
                        glass = true,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }

                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (artwork != null) {
                        val artShape = RoundedCornerShape((artSize * 0.16f).dp)
                        Image(
                            bitmap = artwork,
                            contentDescription = nowPlaying?.title ?: station.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(artSize.dp)
                                .clip(artShape)
                                .border(0.8.dp, Color.White.copy(alpha = 0.16f), artShape),
                        )
                    } else {
                        StationArt(station, artSize)
                    }
                }

                Row(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (playing) Tokens.Live else Tokens.T3))
                    Text("LIVE", color = Tokens.T1, fontSize = TypeScale.Meta, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                    Text(
                        text = when {
                            loading -> "缓冲中…"
                            playing -> "直播中"
                            state.error != null -> "播放出错"
                            else -> "已暂停"
                        },
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                    )
                    if (playing) {
                        Spacer(Modifier.width(4.dp))
                        EqualizerBars(tint = Tokens.Accent, barHeight = 12.dp)
                    }
                }
                Text(
                    text = station.name,
                    color = Tokens.T1,
                    fontSize = TypeScale.Title,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 26.sp,
                    letterSpacing = (-0.5).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    text = subtitle,
                    color = Tokens.T2,
                    fontSize = TypeScale.Label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (liveHere) {
                    // 实时识别字幕直接显示在原电台播放页的标题下方，不再另起识别条与识别面板。
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(Tokens.Accent))
                            Text(
                                text = classicLiveStatus(vm),
                                color = Tokens.Accent,
                                fontSize = TypeScale.Meta,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = classicLiveCaption(vm),
                            color = Tokens.T1,
                            fontSize = TypeScale.Subtitle,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 22.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 5.dp),
                        )
                    }
                }
                if (nowPlaying != null) {
                    val secondary = nowPlaying.secondary
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = Space.S)
                            .semantics {
                                contentDescription = buildString {
                                    append("正在播放 ").append(nowPlaying.title)
                                    if (secondary.isNotBlank()) append(" · ").append(secondary)
                                    if (nowPlaying.source.isNotBlank()) append(" · ").append(nowPlaying.source)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = Space.S),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(Tokens.Accent))
                            Text(
                                text = "正在播放",
                                color = Tokens.Accent,
                                fontSize = TypeScale.Meta,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.4.sp,
                            )
                            if (nowPlaying.source.isNotBlank()) {
                                Text(
                                    text = "· ${nowPlaying.source}",
                                    color = Tokens.T3,
                                    fontSize = TypeScale.Meta,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Text(
                            text = nowPlaying.title,
                            color = Tokens.T1,
                            fontSize = TypeScale.Subtitle,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 21.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 5.dp),
                        )
                        if (secondary.isNotBlank()) {
                            Text(
                                text = secondary,
                                color = Tokens.T2,
                                fontSize = TypeScale.Caption,
                                lineHeight = 18.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
                if (schedule != null) {
                    val currentProgram = RadioScheduleRules.currentProgram(schedule, liveNowMin)
                    val nextProgram = RadioScheduleRules.nextProgram(schedule, liveNowMin)
                    if (currentProgram != null) {
                        Text(
                            text = "正在播出 · ${currentProgram.title}",
                            color = Tokens.T1,
                            fontSize = TypeScale.Label,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 19.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Text(
                            text = buildString {
                                append("还有 ").append(RadioScheduleRules.remainingMinutes(schedule, currentProgram, liveNowMin)).append(" 分钟")
                                if (nextProgram != null) {
                                    append(" · 接下来 ").append(RadioScheduleRules.formatClock(nextProgram.startMin)).append(" ").append(nextProgram.title)
                                }
                            },
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            lineHeight = 17.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    } else if (nextProgram != null) {
                        Text(
                            text = "即将播出 · ${RadioScheduleRules.formatClock(nextProgram.startMin)} · ${nextProgram.title}",
                            color = Tokens.T2,
                            fontSize = TypeScale.Caption,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                } else if (scheduleLoading) {
                    Text(
                        text = "正在获取今天节目单…",
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                if (isCurrent && state.error != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(Radius.Tile))
                            .background(Color.Black.copy(alpha = 0.32f))
                            .padding(horizontal = Space.S, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "播放失败：${state.error.take(72)}",
                            color = Tokens.T1,
                            fontSize = TypeScale.Meta,
                            lineHeight = 17.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        PrimaryPill(
                            text = "重试",
                            onClick = { vm.retryPlayback() },
                            primary = false,
                            height = 28.dp,
                            fontSize = TypeScale.Meta,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    CircleButton(
                        icon = MpIconKind.Star,
                        contentDescription = if (fav) "取消收藏电台" else "收藏电台",
                        onClick = { vm.toggleRadioFavorite(station) },
                        size = 46.dp,
                        iconSize = 21.dp,
                        background = if (fav) Tokens.A22 else Tokens.A10,
                        tint = if (fav) Tokens.Accent else Tokens.T1,
                    )
                    Box(
                        modifier = Modifier
                            .size(70.dp)
                            .clip(CircleShape)
                            .cleanClick { vm.togglePlay() }
                            .background(Tokens.T1)
                            .semantics { contentDescription = if (playing) "暂停直播" else "播放直播" },
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(
                            kind = if (playing) MpIconKind.Pause else MpIconKind.Play,
                            modifier = Modifier.size(28.dp),
                            tint = Tokens.Ink,
                        )
                    }
                    CircleButton(
                        icon = MpIconKind.Sleep,
                        contentDescription = "睡眠定时",
                        onClick = { sheet = "sleep" },
                        size = 46.dp,
                        iconSize = 21.dp,
                        background = if (vm.sleepKey != "off") Tokens.A22 else Tokens.A10,
                        tint = if (vm.sleepKey != "off") Tokens.Accent else Tokens.T1,
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerChip(
                        icon = MpIconKind.Sleep,
                        label = if (vm.sleepKey == "off") "睡眠" else vm.sleepLabel,
                        active = vm.sleepKey != "off",
                        modifier = Modifier.weight(1f),
                        onClick = { sheet = "sleep" },
                    )
                    PlayerChip(
                        icon = MpIconKind.List,
                        label = "歌词",
                        modifier = Modifier.weight(1f),
                        onClick = { sheet = "lyrics" },
                    )
                    PlayerChip(
                        icon = MpIconKind.Radio,
                        label = "电台库",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            sheet = null
                            vm.openRadioLibrary()
                        },
                    )
                    PlayerChip(
                        icon = MpIconKind.List,
                        label = "分享",
                        modifier = Modifier.weight(1f),
                        onClick = { shareText(context, "${station.name} · ${station.url}") },
                    )
                }
                }

            when (sheet) {
                "sleep" -> GlassSheet(title = "睡眠定时", onDismiss = { sheet = null }) {
                    SLEEP_OPTIONS.forEach { opt ->
                        SheetRow(
                            label = opt.label,
                            selected = vm.sleepKey == opt.key,
                        ) {
                            vm.setSleep(opt.key)
                            sheet = null
                        }
                    }
                }
                "lyrics" -> GlassSheet(title = "歌词", onDismiss = { sheet = null }) {
                    val np = nowPlaying
                    if (np == null || np.title.isBlank()) {
                        Text("暂无在播歌曲", color = Tokens.T3, fontSize = TypeScale.Caption, modifier = Modifier.padding(vertical = 10.dp))
                    } else {
                        val picked = lyricVersions.getOrNull(lyricVersionIndex)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.M, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = picked?.title ?: "未匹配到歌词",
                                    color = Tokens.T2,
                                    fontSize = TypeScale.Meta,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (lyricVersions.size > 1) {
                                    Text(
                                        text = "版本 ${lyricVersionIndex + 1}/${lyricVersions.size}",
                                        color = Tokens.T3,
                                        fontSize = TypeScale.Meta,
                                        modifier = Modifier.padding(top = 1.dp),
                                    )
                                }
                            }
                            if (lyricVersions.size > 1) {
                                PrimaryPill(
                                    text = "换一版",
                                    icon = MpIconKind.Refresh,
                                    primary = false,
                                    height = 34.dp,
                                    fontSize = TypeScale.Meta,
                                    onClick = {
                                        applyLyricVersion(
                                            lyricVersions,
                                            RadioLyricsRules.nextVersionIndex(lyricVersionIndex, lyricVersions.size),
                                        )
                                        lyricSearchMiss = false
                                    },
                                )
                            }
                            PrimaryPill(
                                text = "搜歌词",
                                icon = MpIconKind.Search,
                                primary = false,
                                height = 34.dp,
                                fontSize = TypeScale.Meta,
                                onClick = {
                                    lyricSearchOpen = !lyricSearchOpen
                                    lyricSearchMiss = false
                                },
                            )
                        }
                        if (lyricSearchOpen) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.M, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clip(RoundedCornerShape(Radius.Control))
                                        .background(Tokens.A10)
                                        .padding(horizontal = Space.S),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (lyricQuery.isEmpty()) {
                                        Text("输入歌名、艺人或歌词", color = Tokens.T3, fontSize = TypeScale.Caption)
                                    }
                                    BasicTextField(
                                        value = lyricQuery,
                                        onValueChange = {
                                            lyricQuery = it
                                            lyricSearchMiss = false
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(color = Tokens.T1, fontSize = TypeScale.Label),
                                        cursorBrush = SolidColor(Tokens.Accent),
                                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "搜索歌词" },
                                    )
                                }
                                PrimaryPill(
                                    text = if (lyricSearching) "搜索中" else "搜索",
                                    enabled = !lyricSearching && lyricQuery.isNotBlank(),
                                    height = 42.dp,
                                    fontSize = TypeScale.Caption,
                                    onClick = {
                                        val query = lyricQuery.trim()
                                        if (query.isEmpty()) return@PrimaryPill
                                        lyricScope.launch {
                                            lyricSearching = true
                                            lyricSearchMiss = false
                                            val found = vm.searchRadioLyrics(query)
                                            lyricSearching = false
                                            if (found.isNotEmpty()) {
                                                applyLyricVersion(
                                                    found,
                                                    RadioLyricsRules.preferredVersionIndex(found),
                                                )
                                                lyricSearchOpen = false
                                            } else {
                                                lyricSearchMiss = true
                                            }
                                        }
                                    },
                                )
                            }
                            if (lyricSearchMiss) {
                                Text(
                                    text = "没有找到匹配的歌词",
                                    color = Tokens.T3,
                                    fontSize = TypeScale.Meta,
                                    modifier = Modifier.padding(horizontal = Space.M, vertical = 2.dp),
                                )
                            }
                        }
                        if (lyricsLoading) {
                            Text(
                                text = "正在匹配歌词…",
                                color = Tokens.T3,
                                fontSize = TypeScale.Caption,
                                modifier = Modifier.padding(horizontal = Space.M, vertical = 10.dp),
                            )
                        } else if (lyricLines.isEmpty()) {
                            Text(
                                text = when {
                                    lyricSearchMiss -> "没有找到匹配的歌词，可换个关键词再搜"
                                    lyricsFetched -> "暂无歌词"
                                    else -> "未匹配到歌词"
                                },
                                color = Tokens.T3,
                                fontSize = TypeScale.Caption,
                                modifier = Modifier.padding(horizontal = Space.M, vertical = 10.dp),
                            )
                        } else {
                            var tickMs by remember { mutableStateOf(System.currentTimeMillis()) }
                            LaunchedEffect(lyricLines) {
                                while (true) {
                                    kotlinx.coroutines.delay(400)
                                    tickMs = System.currentTimeMillis()
                                }
                            }
                            val fallbackBase = remember(lyricKey) { System.currentTimeMillis() }
                            val base = np.fetchedAt.takeIf { it > 0 } ?: fallbackBase
                            val posMs = (tickMs - base).coerceAtLeast(0L) + station.lyricsOffsetMs
                            val active = if (lyricsSynced) RadioLyricsRules.activeIndex(lyricLines, posMs) else -1
                            val start = if (lyricsSynced) (active - 2).coerceAtLeast(0) else 0
                            val shown = if (lyricsSynced) lyricLines.drop(start).take(7) else lyricLines.take(14)
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.M, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                shown.forEachIndexed { i, line ->
                                    val isActive = lyricsSynced && start + i == active
                                    Text(
                                        text = line.text,
                                        color = if (isActive) Tokens.T1 else if (lyricsSynced && start + i < active) Tokens.T4 else Tokens.T3,
                                        fontSize = if (isActive) TypeScale.SectionTitle else TypeScale.Body,
                                        fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
                                        lineHeight = if (isActive) 24.sp else 21.sp,
                                        modifier = Modifier.fillMaxWidth().animateContentSize(),
                                    )
                                }
                            }
                        }
                    }
                }
                "more" -> GlassSheet(title = "正在直播", onDismiss = { sheet = null }) {
                    SheetRow(
                        label = if (fav) "取消收藏电台" else "收藏电台",
                    ) {
                        vm.toggleRadioFavorite(station)
                        sheet = null
                    }
                    SheetRow(
                        label = if (playing) "暂停直播" else "继续直播",
                    ) {
                        vm.togglePlay()
                        sheet = null
                    }
                    if (vm.moduleLiveAsr) {
                        SheetRow(
                            label = if (liveHere) "停止实时识别" else "实时识别",
                            selected = liveHere,
                            value = if (liveHere) "停止" else null,
                        ) {
                            vm.liveToggle()
                            sheet = null
                        }
                        if (liveHere) {
                            SheetRow(
                                label = "复制识别文本",
                                value = if (vm.liveVisibleLines.isEmpty()) "暂无" else "${vm.liveVisibleLines.size} 行",
                                onClick = { vm.liveCopy() },
                            )
                        }
                    }
                    if (station.playableUrls.size > 1) {
                        SheetRow(
                            label = "切换线路",
                            value = "共 ${station.playableUrls.size} 条",
                        ) {
                            vm.switchRadioRoute()
                            sheet = null
                        }
                    }
                    SheetRow(
                        label = "重试当前直播流",
                    ) {
                        vm.retryPlayback()
                        sheet = null
                    }
                    SheetRow(
                        label = "打开电台库",
                    ) {
                        sheet = null
                        vm.openRadioLibrary()
                    }
                    SheetRow(
                        label = "分享",
                    ) {
                        shareText(context, "${station.name} · ${station.url}")
                        sheet = null
                    }
                }
            }
        }
    }
}
