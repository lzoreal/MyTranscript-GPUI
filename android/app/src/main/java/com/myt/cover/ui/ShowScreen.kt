@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.myt.cover.ui

import com.myt.cover.*
import com.myt.cover.ui.motion.SHARED_COVER_SHOW
import com.myt.cover.ui.motion.rememberSharedCoverBounds
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.model.Episode
import com.myt.cover.model.Show

@Composable
fun ShowScreen(
    vm: AppViewModel,
    showId: String,
    onSearch: () -> Unit = {},
    shared: SharedTransitionScope? = null,
    animatedScope: AnimatedVisibilityScope? = null,
) {
    val show = vm.show(showId) ?: return
    val coverBounds = rememberSharedCoverBounds(shared, animatedScope, SHARED_COVER_SHOW, show)
    val context = LocalContext.current
    var tab by rememberSaveable(showId) { mutableStateOf("new") }

    val all = vm.episodesOf(showId)
    // 过滤结果经 derivedStateOf 去重：播放进度 tick 未跨过听完阈值时不触发整页重组。
    val episodes by remember(all, tab, vm) {
        derivedStateOf {
            when (tab) {
                "old" -> all.reversed()
                "unheard" -> all.filter { vm.progressFraction(it) < 0.999f }
                "finished" -> all.filter { vm.progressFraction(it) >= 0.999f }
                "offline" -> all.filter { vm.isDownloaded(it.id) }
                else -> all
            }
        }
    }

    TintBackground(show = show) {
        Box(Modifier.fillMaxSize()) {
            // 顶部封面底纹：放大 + 模糊 + 底部渐隐，直接融进整屏封面染色，避免硬边色块。
            Box(Modifier.fillMaxWidth().height(230.dp).clipToBounds()) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.00f to Color.White.copy(alpha = 0.92f),
                                    0.42f to Color.White.copy(alpha = 0.72f),
                                    0.78f to Color.White.copy(alpha = 0.18f),
                                    1.00f to Color.Transparent,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                ) {
                    CoverImage(
                        show = show,
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer {
                                scaleX = 1.25f
                                scaleY = 1.25f
                            }
                            .blur(26.dp),
                        shape = RectangleShape,
                        monoSize = 64.sp,
                    )
                }
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0.00f to Tokens.ShowScrimTop,
                                0.32f to Tokens.ShowScrimFade,
                                0.62f to Color.Transparent,
                            )
                        )
                )
            }

            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircleButton(
                        icon = MpIconKind.Back,
                        contentDescription = "返回",
                        onClick = { vm.handleBack() },
                        size = 36.dp,
                        iconSize = 18.dp,
                        glass = true,
                    )
                    CircleButton(
                        icon = MpIconKind.Share,
                        contentDescription = "分享节目",
                        onClick = {
                            shareText(context, "${show.name} — ${show.host} · ${show.freq} · ${show.cat}")
                        },
                        size = 36.dp,
                        iconSize = 18.dp,
                        glass = true,
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(top = 6.dp, bottom = dockBottomInset(vm.dockExpanded)),
                ) {
                    item(key = "head") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = Space.M)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CoverImage(
                                    show = show,
                                    modifier = Modifier
                                        .size(112.dp)
                                        .then(coverBounds)
                                        .cleanClick {
                                            val latest = vm.episodesOf(show.id).firstOrNull()
                                            if (latest != null) vm.openEpisode(latest.id)
                                        },
                                    shape = RoundedCornerShape(Radius.Card),
                                    monoSize = 32.sp,
                                )
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = show.cat.uppercase(),
                                        color = Tokens.T3,
                                        fontSize = TypeScale.Meta,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = show.name,
                                        color = Tokens.T1,
                                        fontSize = TypeScale.DisplaySmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        lineHeight = 31.sp,
                                        letterSpacing = (-0.7).sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 5.dp),
                                    )
                                    Text(
                                        text = "${show.host} · ${show.freq}",
                                        color = Tokens.T2,
                                        fontSize = TypeScale.Caption,
                                        lineHeight = 18.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PrimaryPill(
                                    text = "最新一集",
                                    icon = MpIconKind.Play,
                                    onClick = { vm.playShowLatest(show.id) },
                                    height = 44.dp,
                                    fontSize = TypeScale.Body,
                                    modifier = Modifier.weight(1f),
                                )
                                val subscribed = vm.isSubscribed(show.id)
                                PrimaryPill(
                                    text = if (subscribed) "已订阅" else "订阅",
                                    onClick = { vm.toggleSubscription(show.id) },
                                    primary = false,
                                    height = 44.dp,
                                    fontSize = TypeScale.Body,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    // 对齐真壳 ctPodcastHTML：节目页只留 hero + 筛选芯片 + 单集卡，简介不占首屏。
                    item(key = "chips") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .endEdgeFade(24.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(start = Space.M, end = Space.M, bottom = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                listOf(
                                    "new" to "最新",
                                    "old" to "最早",
                                    "unheard" to "未听",
                                    "offline" to "已下载",
                                ).forEach { (key, label) ->
                                    FilterChip(
                                        text = label,
                                        selected = tab == key,
                                        onClick = { tab = key },
                                        height = 36.dp,
                                        horizontalPadding = 15.dp,
                                    )
                                }
                                CircleButton(
                                    icon = MpIconKind.Search,
                                    contentDescription = "搜索节目与单集",
                                    onClick = onSearch,
                                    size = 36.dp,
                                    width = 36.dp,
                                    iconSize = 17.dp,
                                    background = Tokens.A10,
                                )
                            }
                        }
                    }

                    if (episodes.isEmpty()) {
                        item(key = "empty") {
                            EmptyHint(
                                text = when (tab) {
                                    "unheard" -> "没有未听完的单集。"
                                    "finished" -> "还没有听完的单集。"
                                    "offline" -> "还没有下载这一集的音频。"
                                    else -> "这个节目还没有单集。"
                                },
                                icon = if (tab == "offline") MpIconKind.Download else MpIconKind.List,
                            )
                        }
                    }

                    itemsIndexed(episodes, key = { _, ep -> ep.id }) { index, ep ->
                        Box(
                            Modifier
                                .fadeUpEnter(index, key = "show:$showId:$tab")
                                .padding(horizontal = Space.M)
                        ) {
                            EpisodeCard(
                                vm = vm,
                                show = show,
                                episode = ep,
                                showDivider = index < episodes.lastIndex,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeCard(vm: AppViewModel, show: Show, episode: Episode, showDivider: Boolean = true) {
    // 行主体只订阅派生布尔标志：仅当当前集/播放态/听完/进行中真正变化时才重组，
    // 进度条宽度由 EpisodeCardProgress 单独随 tick 更新。
    val flags by remember(episode.id, episode.durationSec, vm) {
        derivedStateOf {
            val state = vm.playbackState
            val isCurrent = state.currentMediaId == episode.id
            val progressMs = vm.progressMs(episode)
            val durationMs = episode.durationSec * 1000L
            val finished = durationMs > 0 && progressMs >= durationMs - 15_000L
            EpisodeCardFlags(
                isCurrent = isCurrent,
                playing = isCurrent && state.isPlaying,
                finished = finished,
                partial = progressMs > 3_000L && !finished,
            )
        }
    }
    val isCurrent = flags.isCurrent
    val playing = flags.playing
    val finished = flags.finished
    val hasTranscript = !episode.transcriptAsset.isNullOrBlank() || !episode.transcriptUrl.isNullOrBlank()
    val partial = flags.partial
    Column(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .cleanClick(pressScale = 0.99f) { vm.openEpisode(episode.id) }
                .padding(vertical = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${episode.dateLabel} · ${formatDurationLabel(episode.durationSec)}",
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            maxLines = 1,
                        )
                        if (hasTranscript) {
                            MetaFlag("· 文字稿", modifier = Modifier.padding(start = 6.dp))
                        }
                        if (episode.isSample) {
                            MetaFlag("· 无在线音频", modifier = Modifier.padding(start = 6.dp))
                        }
                        if (finished) {
                            MetaFlag("· 已听完", modifier = Modifier.padding(start = 6.dp))
                        }
                        if (playing) {
                            Spacer(Modifier.width(8.dp))
                            EqualizerBars(barHeight = 11.dp)
                        }
                    }
                    Text(
                        text = episode.title,
                        color = Tokens.T1,
                        fontSize = TypeScale.Subtitle,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 23.sp,
                        letterSpacing = (-0.2).sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp, end = 6.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(if (isCurrent) Tokens.Accent else Color.White.copy(alpha = 0.08f))
                        .cleanClick(pressScale = 0.92f) { vm.onEpisodePlayClicked(episode) }
                        .semantics {
                            contentDescription = when {
                                playing -> "暂停 ${episode.title}"
                                partial -> "继续播放 ${episode.title}"
                                else -> "播放 ${episode.title}"
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(
                        kind = if (playing) MpIconKind.Pause else MpIconKind.Play,
                        modifier = Modifier.size(17.dp),
                        tint = if (isCurrent) Tokens.Ink else Tokens.T1,
                    )
                }
            }
            if (partial) {
                EpisodeCardProgress(vm, episode, Modifier.padding(end = 56.dp))
            }
        }
        if (showDivider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.75.dp)
                    .background(Tokens.Hairline)
            )
        }
    }
}

private data class EpisodeCardFlags(
    val isCurrent: Boolean,
    val playing: Boolean,
    val finished: Boolean,
    val partial: Boolean,
)

@Composable
private fun EpisodeCardProgress(vm: AppViewModel, episode: Episode, modifier: Modifier = Modifier) {
    val progressMs = vm.progressMs(episode)
    val durationMs = episode.durationSec * 1000L
    val fraction = if (durationMs > 0) (progressMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Box(
        Modifier
            .then(modifier)
            .fillMaxWidth()
            .padding(top = 10.dp)
            .height(2.dp)
            .clip(RoundedCornerShape(Radius.Pill))
            .background(Tokens.A22)
    ) {
        EdgeProgress(fraction = fraction, color = Tokens.T1)
    }
}

@Composable
private fun MetaFlag(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Tokens.T3,
        fontSize = TypeScale.Meta,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = modifier,
    )
}

/** fillMaxWidth(0f) 在部分版本会触发约束异常，0 进度时直接不画。 */
@Composable
fun EdgeProgress(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val f = fraction.coerceIn(0f, 1f)
    if (f <= 0.001f) return
    Box(
        modifier
            .fillMaxWidth(f)
            .fillMaxHeight()
            .background(color)
    )
}
