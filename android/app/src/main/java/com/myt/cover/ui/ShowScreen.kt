package com.myt.cover.ui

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
fun ShowScreen(vm: AppViewModel, showId: String, onSearch: () -> Unit = {}) {
    val show = vm.show(showId) ?: return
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
                                0.00f to Color(0x7304080C),
                                0.32f to Color(0x1F04080C),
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
                    contentPadding = PaddingValues(top = 6.dp, bottom = 116.dp),
                ) {
                    item(key = "head") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CoverImage(
                                    show = show,
                                    modifier = Modifier
                                        .size(96.dp)
                                        .cleanClick {
                                            val latest = vm.episodesOf(show.id).firstOrNull()
                                            if (latest != null) vm.openEpisode(latest.id)
                                        },
                                    shape = RoundedCornerShape(14.dp),
                                    monoSize = 28.sp,
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = show.name,
                                        color = Tokens.T1,
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        lineHeight = 28.sp,
                                        letterSpacing = (-0.3).sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${show.host} · ${show.freq} · ${show.cat}",
                                        color = Tokens.T2,
                                        fontSize = 12.5.sp,
                                        lineHeight = 18.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                            // 2 枚等宽主按钮独立成行（对齐样张 05），不再挤在封面右侧的小胶囊里。
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PrimaryPill(
                                    text = "最新一集",
                                    icon = MpIconKind.Play,
                                    onClick = { vm.playShowLatest(show.id) },
                                    height = 44.dp,
                                    fontSize = 14.5.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                val subscribed = vm.isSubscribed(show.id)
                                PrimaryPill(
                                    text = if (subscribed) "已订阅" else "订阅",
                                    onClick = { vm.toggleSubscription(show.id) },
                                    primary = false,
                                    height = 44.dp,
                                    fontSize = 14.5.sp,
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
                                    .padding(start = 20.dp, end = 20.dp, bottom = 2.dp),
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
                                when (tab) {
                                    "unheard" -> "没有未听完的单集。"
                                    "finished" -> "还没有听完的单集。"
                                    "offline" -> "还没有下载这一集的音频。"
                                    else -> "这个节目还没有单集。"
                                }
                            )
                        }
                    }

                    itemsIndexed(episodes, key = { _, ep -> ep.id }) { index, ep ->
                        Box(
                            Modifier
                                .fadeUpEnter(index, key = "show:$showId:$tab")
                                .padding(horizontal = 20.dp, vertical = 4.dp)
                        ) {
                            EpisodeCard(vm = vm, show = show, episode = ep)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeCard(vm: AppViewModel, show: Show, episode: Episode) {
    // 卡片主体只订阅派生布尔标志：仅当当前集/播放态/听完/进行中真正变化时才重组，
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
    val shape = RoundedCornerShape(Radius.Card)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick { vm.openEpisode(episode.id) }
            .surfaceCard(shape)
            .then(
                if (isCurrent) Modifier.border(1.dp, Color.White.copy(alpha = 0.22f), shape)
                else Modifier
            )
            .padding(horizontal = 13.dp, vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${episode.dateLabel} · ${formatDurationLabel(episode.durationSec)}",
                color = Tokens.T3,
                fontSize = 11.sp,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                maxLines = 1,
            )
            if (hasTranscript) {
                MetaFlag("有文字稿", dim = false, modifier = Modifier.padding(start = 6.dp))
            }
            if (episode.isSample) {
                MetaFlag("无在线音频", dim = false, modifier = Modifier.padding(start = 6.dp))
            }
            if (finished) {
                MetaFlag("已听完", dim = true, modifier = Modifier.padding(start = 6.dp))
            }
            Spacer(Modifier.weight(1f))
            if (playing) {
                EqualizerBars(barHeight = 12.dp)
            }
        }
        Text(
            text = episode.title,
            color = Tokens.T1,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 21.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (partial) {
            EpisodeCardProgress(vm, episode)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PrimaryPill(
                text = when {
                    playing -> "暂停"
                    partial -> "继续"
                    else -> "播放"
                },
                icon = if (playing) MpIconKind.Pause else MpIconKind.Play,
                onClick = { vm.onEpisodePlayClicked(episode) },
                height = 29.dp,
                fontSize = 13.sp,
            )
            PrimaryPill(
                text = "队列",
                onClick = { vm.addToQueue(episode) },
                primary = false,
                height = 29.dp,
                fontSize = 12.sp,
            )
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .cleanClick { vm.openEpisode(episode.id) }
                    .clip(CircleShape)
                    .semantics { contentDescription = "更多" },
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(
                    kind = MpIconKind.More,
                    modifier = Modifier.size(18.dp),
                    tint = Tokens.T2,
                )
            }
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
private fun EpisodeCardProgress(vm: AppViewModel, episode: Episode) {
    val progressMs = vm.progressMs(episode)
    val durationMs = episode.durationSec * 1000L
    val fraction = if (durationMs > 0) (progressMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 7.dp)
            .height(2.dp)
            .clip(RoundedCornerShape(1.dp))
            .background(Tokens.A22)
    ) {
        EdgeProgress(fraction = fraction, color = Tokens.T1)
    }
}

@Composable
private fun MetaFlag(text: String, dim: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (dim) Color.Transparent else Tokens.A10)
            .padding(horizontal = if (dim) 0.dp else 6.dp, vertical = 1.dp),
    ) {
        Text(
            text = text,
            color = if (dim) Tokens.T3 else Tokens.T2,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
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
