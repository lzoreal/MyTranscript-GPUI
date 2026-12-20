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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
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
    var descExpanded by rememberSaveable(showId) { mutableStateOf(false) }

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
            // 顶部封面底纹：放大 + 模糊 + 渐隐接回整屏染色
            Box(Modifier.fillMaxWidth().height(210.dp).clipToBounds()) {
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
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0.00f to Color(0x8004080C),
                                0.42f to Color(0x2604080C),
                                0.58f to Color.Transparent,
                                0.76f to show.c1Color.copy(alpha = 0.74f),
                                1.00f to show.c1Color,
                            )
                        )
                )
            }

            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircleButton(
                        icon = MpIconKind.Back,
                        contentDescription = "返回",
                        onClick = { vm.handleBack() },
                        size = 38.dp,
                        iconSize = 20.dp,
                        background = Tokens.A10,
                    )
                    CircleButton(
                        icon = MpIconKind.Share,
                        contentDescription = "分享节目",
                        onClick = {
                            shareText(context, "${show.name} — ${show.host} · ${show.freq} · ${show.cat}")
                        },
                        size = 38.dp,
                        iconSize = 19.dp,
                        background = Tokens.A10,
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(top = 42.dp, bottom = 128.dp),
                ) {
                    item(key = "head") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CoverImage(
                                show = show,
                                modifier = Modifier
                                    .size(84.dp)
                                    .cleanClick {
                                        val latest = vm.episodesOf(show.id).firstOrNull()
                                        if (latest != null) vm.openEpisode(latest.id)
                                    },
                                shape = RoundedCornerShape(14.dp),
                                monoSize = 26.sp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = show.name,
                                    color = Tokens.T1,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 23.sp,
                                    letterSpacing = (-0.5).sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${show.host} · ${show.freq} · ${show.cat}",
                                    color = Tokens.T2,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    PrimaryPill(
                                        text = "最新一集",
                                        icon = MpIconKind.Play,
                                        onClick = { vm.playShowLatest(show.id) },
                                        height = 32.dp,
                                        fontSize = 13.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    val subscribed = vm.isSubscribed(show.id)
                                    PrimaryPill(
                                        text = if (subscribed) "已订阅" else "订阅",
                                        onClick = { vm.toggleSubscription(show.id) },
                                        primary = false,
                                        height = 32.dp,
                                        fontSize = 13.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    if (show.description.isNotBlank()) {
                        item(key = "desc") {
                            val long = show.description.length > 96
                            Column(Modifier.padding(horizontal = 20.dp).padding(top = 14.dp)) {
                                Text(
                                    text = show.description,
                                    color = Tokens.T2,
                                    fontSize = 14.sp,
                                    lineHeight = 22.sp,
                                    maxLines = if (descExpanded || !long) Int.MAX_VALUE else 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (long) {
                                    Text(
                                        text = if (descExpanded) "收起" else "展开",
                                        color = Tokens.Accent,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .padding(top = 4.dp)
                                            .cleanClick { descExpanded = !descExpanded },
                                    )
                                }
                            }
                        }
                    }

                    item(key = "chips") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp)
                                .padding(top = 12.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf(
                                "new" to "最新",
                                "old" to "最早",
                                "unheard" to "未听",
                                "finished" to "已听完",
                                "offline" to "已下载",
                            ).forEach { (key, label) ->
                                FilterChip(
                                    text = label,
                                    selected = tab == key,
                                    onClick = { tab = key },
                                    height = 32.dp,
                                )
                            }
                            CircleButton(
                                icon = MpIconKind.Search,
                                contentDescription = "搜索节目与单集",
                                onClick = onSearch,
                                size = 32.dp,
                                iconSize = 15.dp,
                                background = Tokens.A10,
                            )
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

                    items(episodes, key = { it.id }) { ep ->
                        Box(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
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
    val fav = vm.isFavorite(episode.id)
    val partial = flags.partial
    val shape = RoundedCornerShape(14.dp)
    val borderColor = if (isCurrent) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick { vm.openEpisode(episode.id) }
            .clip(shape)
            .background(Tokens.Card)
            .border(0.8.dp, borderColor, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${episode.dateLabel} · ${formatDurationLabel(episode.durationSec)}",
                color = Tokens.T3,
                fontSize = 12.sp,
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
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 20.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp),
        )
        if (partial) {
            EpisodeCardProgress(vm, episode)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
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
                text = "文字稿",
                onClick = { vm.openReader(episode.id) },
                primary = false,
                height = 29.dp,
                fontSize = 13.sp,
            )
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .cleanClick { vm.toggleFavorite(episode.id) }
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(
                    kind = if (fav) MpIconKind.StarFilled else MpIconKind.Star,
                    modifier = Modifier.size(18.dp),
                    tint = if (fav) Tokens.Accent else Tokens.T2,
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
