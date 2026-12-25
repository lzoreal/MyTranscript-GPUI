package com.myt.cover.theme.expressive

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

private val PageShape = RoundedCornerShape(26.dp)

/** 首页：标题 + 筛选 + 继续收听 Hero + 单集列表。文案只留功能标签与状态值。 */
@Composable
fun ExHomeView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val hero = state.hero
    val list = state.homeEpisodes
    // 真实目录 14 节目 × 20 集 = 280 集：必须懒加载，不能整表组合。
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        ExText("播客", size = 30.sp, weight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp)
                        if (state.dateLabel.isNotEmpty()) {
                            ExText(
                                text = state.dateLabel,
                                size = 12.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                    Box {
                        ExIconButton(
                            icon = MpIconKind.Clock,
                            contentDescription = "收听历史",
                            onClick = { send(ExIntent.OpenHistory) },
                            size = 42.dp,
                            iconSize = 19.dp,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (state.statsEnabled) {
                        Box {
                            ExIconButton(
                                icon = MpIconKind.Chart,
                                contentDescription = "收听统计",
                                onClick = { send(ExIntent.OpenStats) },
                                size = 42.dp,
                                iconSize = 19.dp,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Box {
                        ExIconButton(
                            icon = MpIconKind.Inbox,
                            contentDescription = if (state.inboxUnread > 0) "收件箱，${state.inboxUnread} 条未读" else "收件箱",
                            onClick = { send(ExIntent.OpenInbox) },
                            size = 42.dp,
                            iconSize = 19.dp,
                        )
                        if (state.inboxUnread > 0) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 7.dp, end = 7.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(p.primary)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    ExGlyphButton(
                        glyph = if (state.dark) ExGlyphKind.Sun else ExGlyphKind.Moon,
                        contentDescription = if (state.dark) "切换到亮色" else "切换到暗色",
                        onClick = {
                            send(
                                ExIntent.SetAppearance(
                                    if (state.dark) ExAppearance.Light else ExAppearance.Dark
                                )
                            )
                        },
                        size = 42.dp,
                        iconSize = 20.dp,
                    )
                }

                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExHomeFilter.entries.forEach { f ->
                        ExChip(
                            text = "${f.label} ${state.count(f)}",
                            selected = state.homeFilter == f,
                            onClick = { send(ExIntent.SetFilter(f)) },
                            height = 34.dp,
                            horizontalPadding = 12.dp,
                        )
                    }
                }

                if (hero != null) {
                    Spacer(Modifier.height(14.dp))
                    ExHeroCard(
                        episode = hero,
                        state = state,
                        onClick = { send(ExIntent.PlayEpisode(hero.id, openPlayer = true)) },
                        onTogglePlay = { send(ExIntent.TogglePlay) },
                    )
                }

                Spacer(Modifier.height(22.dp))
                ExText(state.homeFilter.label, size = 18.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                if (list.isEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    ExText("暂无单集", color = p.onSurfaceFaint, size = 14.sp, weight = FontWeight.Medium)
                }
            }
        }
        items(list, key = { it.id }, contentType = { "episode" }) { ep ->
            val active = ep.id == state.nowPlayingId
            ExEpisodeRow(
                episode = ep,
                active = active,
                playing = active && state.isPlaying,
                modifier = Modifier.padding(vertical = 2.dp),
                onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) },
            )
        }
    }
}

@Composable
private fun ExHeroCard(
    episode: ExEpisode,
    state: ExUiState,
    onClick: () -> Unit,
    onTogglePlay: () -> Unit,
) {
    val p = exPalette()
    val playingThis = episode.id == state.nowPlayingId
    val show = episode.show
    val progress = if (playingThis) state.progress else 0f
    val elapsed = if (playingThis) state.positionMs else 0L
    val remain = episode.durationMs - elapsed
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(198.dp)
            .clip(PageShape)
            .background(Brush.linearGradient(listOf(show.c1Color, show.c2Color)))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f),
    ) {
        ExCover(
            show = show,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(168.dp)
                .graphicsLayer {
                    translationX = 26.dp.toPx()
                    translationY = -6.dp.toPx()
                    rotationZ = 8f
                    alpha = 0.92f
                },
        )
        Box(
            Modifier.matchParentSize().background(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.58f),
                    0.58f to Color.Black.copy(alpha = 0.22f),
                    1f to Color.Black.copy(alpha = 0.06f),
                )
            )
        )
        Column(Modifier.fillMaxSize().padding(18.dp)) {
            ExText(
                text = if (playingThis) "继续收听" else "最新单集",
                color = Color.White.copy(alpha = 0.78f),
                size = 11.5.sp,
                weight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
            )
            Spacer(Modifier.height(6.dp))
            ExText(
                text = episode.episode.title,
                color = Color.White,
                size = 20.sp,
                weight = FontWeight.Bold,
                maxLines = 2,
                lineHeight = 25.sp,
                modifier = Modifier.fillMaxWidth(0.72f),
            )
            Spacer(Modifier.height(6.dp))
            ExText(
                text = listOf(show.name, episode.numberLabel).filter { it.isNotEmpty() }.joinToString(" · "),
                color = Color.White.copy(alpha = 0.74f),
                size = 12.5.sp,
                weight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth(0.72f),
            )
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Box(
                        Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.22f))
                    ) {
                        Box(
                            Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp)
                                .clip(RoundedCornerShape(50)).background(p.primary)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        ExText(ExFormat.clock(elapsed), color = Color.White.copy(alpha = 0.86f), size = 11.5.sp, weight = FontWeight.SemiBold)
                        ExText(ExFormat.remaining(remain), color = Color.White.copy(alpha = 0.72f), size = 11.5.sp, weight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.width(14.dp))
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(p.primary)
                        .exClick(onClick = onTogglePlay, pressScale = 0.94f),
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(
                        kind = if (playingThis && state.isPlaying) MpIconKind.Pause else MpIconKind.Play,
                        modifier = Modifier.size(22.dp),
                        tint = p.onPrimary,
                    )
                }
            }
        }
    }
}

/** 单集行：封面 + 期号角标 + 标题 + 节目·日期；当前播放行右侧显示跳动条。 */
@Composable
fun ExEpisodeRow(
    episode: ExEpisode,
    active: Boolean,
    playing: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(64.dp)) {
            ExCover(show = episode.show, modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(16.dp), monoSize = 17.sp)
            if (episode.numberLabel.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.58f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    ExText(episode.numberLabel, color = Color.White, size = 10.sp, weight = FontWeight.Bold, letterSpacing = 0.2.sp)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = episode.episode.title,
                size = 14.5.sp,
                weight = FontWeight.SemiBold,
                maxLines = 2,
                lineHeight = 19.5.sp,
                color = if (active) p.primary else p.onSurface,
            )
            Spacer(Modifier.height(3.dp))
            ExText(
                text = episode.show.name + (if (episode.episode.dateLabel.isNotEmpty()) " · ${episode.episode.dateLabel}" else ""),
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(10.dp))
        if (active) {
            ExEqBars(playing = playing, tint = p.primary, height = 16.dp)
        } else {
            ExText(
                text = ExFormat.clock(episode.durationMs),
                size = 12.sp,
                weight = FontWeight.SemiBold,
                color = p.onSurfaceVariant,
            )
        }
    }
}

/** 搜索：本地过滤单集/节目名，结果复用单集行。 */
@Composable
fun ExSearchView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(horizontal = 20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExIconButton(
                icon = MpIconKind.Back,
                contentDescription = "返回播客",
                onClick = { send(ExIntent.Back) },
                size = 42.dp,
                iconSize = 20.dp,
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .exGlass(RoundedCornerShape(50), 23.dp)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MpIcon(MpIconKind.Search, Modifier.size(18.dp), p.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (state.searchQuery.isEmpty()) {
                        ExText("搜索单集或节目", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                    }
                    BasicTextField(
                        value = state.searchQuery,
                        onValueChange = { send(ExIntent.SetSearchQuery(it)) },
                        singleLine = true,
                        textStyle = TextStyle(color = p.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                        cursorBrush = SolidColor(p.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (state.searchQuery.isNotEmpty()) {
                    ExIconButton(
                        icon = MpIconKind.Close,
                        contentDescription = "清空搜索",
                        onClick = { send(ExIntent.SetSearchQuery("")) },
                        size = 36.dp,
                        iconSize = 16.dp,
                        glass = false,
                        tint = p.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        val results = state.searchResults
        if (results.isEmpty()) {
            Spacer(Modifier.height(28.dp))
            ExText("无匹配结果", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(results, key = { it.id }, contentType = { "episode" }) { ep ->
                    ExEpisodeRow(
                        episode = ep,
                        active = ep.id == state.nowPlayingId,
                        playing = ep.id == state.nowPlayingId && state.isPlaying,
                        onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) },
                    )
                }
            }
        }
    }
}

/** 迷你播放胶囊：固定悬浮在 Dock 上方，封面 + 进度 + 上一集/播放/下一集。 */
@Composable
fun ExMiniBar(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val ep = state.nowPlaying
    if (ep == null) {
        // 播放器被电台占用（无当前单集）时这里显示电台胶囊
        ExRadioMiniBar(state = state, send = send, modifier = modifier)
        return
    }
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(62.dp)
            .exGlass(shape, 31.dp)
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(50))
                .exClick(onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) }, pressScale = 0.99f, highlight = 0f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExCover(show = ep.show, modifier = Modifier.size(44.dp), shape = RoundedCornerShape(12.dp), monoSize = 13.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                ExText(ep.episode.title, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.fillMaxWidth().height(2.5.dp).clip(RoundedCornerShape(50))
                        .background(p.onSurface.copy(alpha = 0.14f))
                ) {
                    Box(
                        Modifier.fillMaxWidth(state.progress.coerceIn(0f, 1f)).height(2.5.dp)
                            .clip(RoundedCornerShape(50)).background(p.primary)
                    )
                }
                Spacer(Modifier.height(3.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ExText(ExFormat.clock(state.positionMs), size = 10.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
                    ExText(ExFormat.remaining(state.remainingMs), size = 10.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier.size(38.dp).exClick(onClick = { send(ExIntent.PrevEpisode) }, pressScale = 0.9f),
            contentAlignment = Alignment.Center,
        ) { MpIcon(MpIconKind.SkipPrev, Modifier.size(20.dp), p.onSurface) }
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(p.primary).exClick(onClick = { send(ExIntent.TogglePlay) }, pressScale = 0.92f),
            contentAlignment = Alignment.Center,
        ) { MpIcon(if (state.isPlaying) MpIconKind.Pause else MpIconKind.Play, Modifier.size(19.dp), p.onPrimary) }
        Box(
            Modifier.size(38.dp).exClick(onClick = { send(ExIntent.NextEpisode) }, pressScale = 0.9f),
            contentAlignment = Alignment.Center,
        ) { MpIcon(MpIconKind.SkipNext, Modifier.size(20.dp), p.onSurface) }
    }
}

/** 底部导航：播客 / 电台 / 搜索 / 全部功能（四个入口都有真实落点，不摆占位）。 */
@Composable
fun ExDock(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val shape = RoundedCornerShape(30.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(62.dp)
            .exGlass(shape, 30.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val onHome = state.view == ExView.Home
        ExDockTab(
            label = "播客",
            active = onHome,
            onClick = { send(ExIntent.Back) },
            modifier = Modifier.weight(1f),
            icon = { tint -> ExGlyph(ExGlyphKind.Headphones, Modifier, tint, 20.dp) },
            tint = if (onHome) p.primary else p.onSurfaceVariant,
            labelColor = if (onHome) p.onSurface else p.onSurfaceVariant,
        )
        ExDockTab(
            label = "电台",
            active = state.view == ExView.Radio,
            onClick = { send(ExIntent.OpenRadio) },
            modifier = Modifier.weight(1f),
            icon = { tint -> MpIcon(MpIconKind.Radio, Modifier.size(19.dp), tint) },
            tint = if (state.view == ExView.Radio) p.primary else p.onSurfaceVariant,
            labelColor = if (state.view == ExView.Radio) p.onSurface else p.onSurfaceVariant,
        )
        ExDockTab(
            label = "搜索",
            active = state.view == ExView.Search,
            onClick = { send(ExIntent.OpenSearch) },
            modifier = Modifier.weight(1f),
            icon = { tint -> MpIcon(MpIconKind.Search, Modifier.size(19.dp), tint) },
            tint = if (state.view == ExView.Search) p.primary else p.onSurfaceVariant,
            labelColor = if (state.view == ExView.Search) p.onSurface else p.onSurfaceVariant,
        )
        ExDockTab(
            label = "全部功能",
            active = state.sheet == ExSheet.Features,
            onClick = { send(ExIntent.OpenFeatures) },
            modifier = Modifier.weight(1f),
            icon = { tint -> MpIcon(MpIconKind.Grid, Modifier.size(19.dp), tint) },
            tint = if (state.sheet == ExSheet.Features) p.primary else p.onSurfaceVariant,
            labelColor = if (state.sheet == ExSheet.Features) p.onSurface else p.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExDockTab(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (Color) -> Unit,
    tint: Color,
    labelColor: Color,
) {
    val p = exPalette()
    Column(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(22.dp))
            .then(if (active) Modifier.background(p.onSurface.copy(alpha = 0.06f)) else Modifier)
            .exClick(onClick = onClick, role = androidx.compose.ui.semantics.Role.Tab, pressScale = 0.95f, highlight = 0.05f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        icon(tint)
        Spacer(Modifier.height(3.dp))
        ExText(
            text = label,
            color = labelColor,
            size = 10.5.sp,
            weight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}