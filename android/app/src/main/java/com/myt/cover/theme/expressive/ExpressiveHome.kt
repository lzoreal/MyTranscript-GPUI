package com.myt.cover.theme.expressive

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

private val PageShape = RoundedCornerShape(28.dp)

/**
 * 首页，对齐 SimpMusic HomeScreen 骨架：
 * 56dp 顶栏（左头像圆钮 → 我的、中间横向滚动筛选胶囊、右圆形外观键，无大标题）
 * + 320dp 全出血封面 Hero（底部 scrim、20sp Bold 标题、13sp 副标题、右下 48dp 播放键）
 * + 20sp Bold 分区标题 + 50dp 封面单集行。
 */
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
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 头像位（SimpMusic HomeAccountButton）：36dp 圆形 → 「我的」。
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(p.surfaceHigh)
                            .exClick(onClick = { send(ExIntent.OpenMe) }, pressScale = 0.94f)
                            .semantics { contentDescription = "我的" },
                        contentAlignment = Alignment.Center,
                    ) {
                        ExGlyph(ExGlyphKind.Headphones, Modifier, p.onSurface, 19.dp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExHomeFilter.entries.forEach { f ->
                            ExChip(
                                text = "${f.label} ${state.count(f)}",
                                selected = state.homeFilter == f,
                                onClick = { send(ExIntent.SetFilter(f)) },
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    // 右圆钮（对齐 SimpMusic 顶栏 CreateActions 圆钮）：外观切换。
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(p.surfaceHigh)
                            .exClick(
                                onClick = {
                                    send(
                                        ExIntent.SetAppearance(
                                            if (state.dark) ExAppearance.Light else ExAppearance.Dark
                                        )
                                    )
                                },
                                pressScale = 0.94f,
                            )
                            .semantics { contentDescription = if (state.dark) "切换到亮色" else "切换到暗色" },
                        contentAlignment = Alignment.Center,
                    ) {
                        ExGlyph(
                            kind = if (state.dark) ExGlyphKind.Sun else ExGlyphKind.Moon,
                            modifier = Modifier,
                            tint = p.onSurfaceVariant,
                            size = 18.dp,
                        )
                    }
                }

                if (hero != null) {
                    Spacer(Modifier.height(4.dp))
                    ExHeroCard(
                        episode = hero,
                        state = state,
                        onClick = { send(ExIntent.PlayEpisode(hero.id, openPlayer = true)) },
                        onTogglePlay = { send(ExIntent.TogglePlay) },
                    )
                }

                ExSectionHeader(
                    title = state.homeFilter.label,
                    modifier = Modifier.padding(horizontal = 5.dp),
                )
                if (list.isEmpty()) {
                    ExText(
                        "暂无单集",
                        color = p.onSurfaceFaint,
                        size = 13.sp,
                        weight = FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp),
                    )
                }
            }
        }
        items(list, key = { it.id }, contentType = { "episode" }) { ep ->
            val active = ep.id == state.nowPlayingId
            ExEpisodeRow(
                episode = ep,
                active = active,
                playing = active && state.isPlaying,
                modifier = Modifier.padding(horizontal = 15.dp),
                onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) },
            )
        }
    }
}

/** Hero 轮播主卡：全出血封面 + 底部 scrim + 20sp Bold 标题/13sp 副标题 + 右下 48dp 播放键。 */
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
    val heroShape = RoundedCornerShape(28.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .height(320.dp)
            .clip(heroShape)
            .exClick(onClick = onClick, pressScale = 0.99f, highlight = 0.04f),
    ) {
        ExCover(show = show, shape = heroShape, modifier = Modifier.fillMaxSize().exCoverMorph(show), monoSize = 44.sp)
        // 底部 scrim（对齐 SimpMusic smoothScrimBrush 0 → 0.78，startFraction 0.45）。
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to Color.Transparent,
                    0.72f to Color.Black.copy(alpha = 0.42f),
                    1f to Color.Black.copy(alpha = 0.78f),
                )
            )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 20.dp, end = 76.dp, bottom = 20.dp),
        ) {
            if (playingThis && progress > 0f) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExText(
                        "继续收听",
                        color = Color.White.copy(alpha = 0.82f),
                        size = 13.sp,
                        weight = FontWeight.Normal,
                    )
                    Spacer(Modifier.weight(1f))
                    ExText(
                        ExFormat.clock(elapsed) + " · " + ExFormat.remaining(remain),
                        color = Color.White.copy(alpha = 0.82f),
                        size = 11.sp,
                        weight = FontWeight.Normal,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.28f))
                ) {
                    Box(
                        Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp)
                            .clip(RoundedCornerShape(50)).background(p.primary)
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
            ExText(
                text = episode.episode.title,
                color = Color.White,
                size = 20.sp,
                weight = FontWeight.Bold,
                maxLines = 2,
                lineHeight = 26.sp,
            )
            ExText(
                text = listOf(show.name, episode.numberLabel).filter { it.isNotEmpty() }.joinToString(" • "),
                color = Color.White.copy(alpha = 0.72f),
                size = 13.sp,
                weight = FontWeight.Normal,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        // 右下 48dp 主色播放键（SimpMusic Hero 为封面右下圆形播放）。
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
                .size(48.dp)
                .clip(CircleShape)
                .background(p.primary)
                .exClick(onClick = onTogglePlay, pressScale = 0.94f)
                .semantics { contentDescription = if (playingThis && state.isPlaying) "暂停这一集" else "播放这一集" },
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

/** 单集行，对齐 SimpMusic PodcastEpisodeFullWidthItem：50dp 封面、16sp Bold 标题一行、13sp 副标题一行。 */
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
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(50.dp)) {
            ExCover(show = episode.show, modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(4.dp), monoSize = 13.sp)
        }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = episode.episode.title,
                size = 16.sp,
                weight = FontWeight.Bold,
                maxLines = 1,
                color = if (active) p.primary else p.onSurface,
            )
            Spacer(Modifier.height(1.dp))
            ExText(
                text = episode.show.name + (if (episode.episode.dateLabel.isNotEmpty()) " • ${episode.episode.dateLabel}" else ""),
                size = 13.sp,
                weight = FontWeight.Normal,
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
                size = 11.sp,
                weight = FontWeight.Normal,
                color = p.onSurfaceVariant,
            )
        }
    }
}

/** 迷你播放胶囊：固定悬浮在 Dock 上方，封面 + 进度 + 上一集/播放/下一集。 */
/**
 * 迷你胶囊：对齐 SimpMusic 平底迷你播放器 —— 56dp 实底胶囊（surfaceContainer）、
 * 26dp 圆形封面外包 40dp 进度环、标题/节目名两行；右侧 40dp 圆底喜欢键 + 40dp 主色播放键。
 * 左右滑动切上一集/下一集，长按打开底栏菜单，点按回播放页。
 */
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
    val shape = CircleShape
    val swipeDx = remember(ep.id) { floatArrayOf(0f) }
    val progress = state.progress.coerceIn(0f, 1f)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .exGlass(shape, 28.dp, fill = p.surfaceLow)
            .padding(start = 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(shape)
                .pointerInput(ep.id) {
                    detectHorizontalDragGestures(
                        onDragStart = { swipeDx[0] = 0f },
                        onDragEnd = {
                            if (swipeDx[0] > 80f) send(ExIntent.PrevEpisode)
                            else if (swipeDx[0] < -80f) send(ExIntent.NextEpisode)
                            swipeDx[0] = 0f
                        },
                        onDragCancel = { swipeDx[0] = 0f },
                    ) { change, drag ->
                        swipeDx[0] += drag
                        change.consume()
                    }
                }
                .exLongClick(
                    onLongClick = { send(ExIntent.OpenDockMenu(ExDockMenu.Player)) },
                    onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) },
                    pressScale = 0.99f,
                    highlight = 0f,
                )
                .testTag("ex-mini-bar-main"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 3.dp.toPx()
                    val arcSize = Size(size.width - sw, size.height - sw)
                    val topLeft = Offset(sw / 2f, sw / 2f)
                    drawArc(
                        color = p.surfaceTop,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = sw, cap = StrokeCap.Round),
                    )
                    if (progress > 0.002f) {
                        drawArc(
                            color = p.primary,
                            startAngle = -90f,
                            sweepAngle = 360f * progress,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = sw, cap = StrokeCap.Round),
                        )
                    }
                }
                // 牵引：迷你胶囊封面与播放页封面共用同一个共享 key；首页 Hero 恰好是同一档节目时让 Hero 占 key，避免同屏重复。
                val shareWithPlayer = state.view != ExView.Home || state.hero?.show?.id != ep.show.id
                ExCover(
                    show = ep.show,
                    modifier = Modifier.size(26.dp).exCoverMorph(ep.show, enabled = shareWithPlayer),
                    shape = CircleShape,
                    monoSize = 10.sp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                ExText(ep.episode.title, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                ExText(ep.show.name, size = 11.sp, color = p.onSurfaceVariant, maxLines = 1)
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(p.surfaceTop)
                .exClick(onClick = { send(ExIntent.ToggleLiked) }, pressScale = 0.92f)
                .semantics { contentDescription = if (state.liked) "迷你条取消喜欢" else "迷你条喜欢" },
            contentAlignment = Alignment.Center,
        ) {
            ExGlyph(
                if (state.liked) ExGlyphKind.HeartFilled else ExGlyphKind.Heart,
                Modifier,
                if (state.liked) p.primary else p.onSurface,
                19.dp,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(p.primary)
                .exClick(onClick = { send(ExIntent.TogglePlay) }, pressScale = 0.92f)
                .semantics { contentDescription = if (state.isPlaying) "迷你条暂停" else "迷你条播放" },
            contentAlignment = Alignment.Center,
        ) { MpIcon(if (state.isPlaying) MpIconKind.Pause else MpIconKind.Play, Modifier.size(19.dp), p.onPrimary) }
    }
}

/** 底部导航：主标签胶囊（播客 / 电台 / 全部功能）+ 独立圆形搜索钮，对齐 SimpMusic 底栏轮廓。 */
@Composable
fun ExDock(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val shape = RoundedCornerShape(32.dp)
    val hasPlaying = state.nowPlaying != null || state.radioOnAir != null
    // 收纳锚点：底栏各图标在根坐标里的位置，浮层与长按菜单从对应图标长出/收回。
    val anchors = LocalExTuckAnchors.current
    // 对齐 SimpMusic 平底栏：64dp 胶囊 + 6dp 横向内边距 + 56dp 实底选中指示器；右侧 56dp 圆形搜索钮。
    Row(
        modifier = modifier.fillMaxWidth().height(64.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(64.dp)
                .exGlass(shape, 32.dp, fill = p.surfaceLow)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val onHome = state.view == ExView.Home
            ExDockTab(
                label = "播客",
                active = onHome,
                onClick = { send(ExIntent.Back) },
                modifier = Modifier.weight(1f).exTuckAnchor(anchors, "podcasts"),
                icon = { tint -> ExGlyph(ExGlyphKind.Headphones, Modifier, tint, 20.dp) },
                tint = if (onHome) p.primary else p.onSurfaceVariant,
                labelColor = if (onHome) p.primary else p.onSurfaceVariant,
                tag = "ex-dock-podcasts",
                onLongClick = { send(ExIntent.OpenDockMenu(ExDockMenu.Library)) },
            )
            ExDockTab(
                label = "电台",
                active = state.view == ExView.Radio,
                onClick = { send(ExIntent.OpenRadio) },
                modifier = Modifier.weight(1f).exTuckAnchor(anchors, "radio"),
                icon = { tint -> MpIcon(MpIconKind.Radio, Modifier.size(19.dp), tint) },
                tint = if (state.view == ExView.Radio) p.primary else p.onSurfaceVariant,
                labelColor = if (state.view == ExView.Radio) p.primary else p.onSurfaceVariant,
                tag = "ex-dock-radio",
                onLongClick = { send(ExIntent.OpenDockMenu(ExDockMenu.Radio)) },
            )
            ExDockTab(
                label = "全部功能",
                active = state.sheet == ExSheet.Features,
                onClick = { send(ExIntent.OpenFeatures) },
                modifier = Modifier.weight(1f).exTuckAnchor(anchors, "features"),
                icon = { tint -> MpIcon(MpIconKind.Grid, Modifier.size(19.dp), tint) },
                tint = if (state.sheet == ExSheet.Features) p.primary else p.onSurfaceVariant,
                labelColor = if (state.sheet == ExSheet.Features) p.primary else p.onSurfaceVariant,
                tag = "ex-dock-features",
                // 长按「全部功能」= 正在播放菜单（无在播内容时不挂长按，避免弹出空菜单）。
                onLongClick = if (hasPlaying) { { send(ExIntent.OpenDockMenu(ExDockMenu.Player)) } } else null,
            )
        }
        val searchOn = state.view == ExView.Search
        Box(
            modifier = Modifier
                .size(56.dp)
                .exTuckAnchor(anchors, "search")
                .exGlass(CircleShape, 28.dp, circle = true, fill = if (searchOn) p.surfaceTop else p.surfaceLow)
                .exLongClick(
                    onLongClick = { send(ExIntent.OpenDockMenu(ExDockMenu.Search)) },
                    onClick = { send(ExIntent.OpenSearch) },
                    role = androidx.compose.ui.semantics.Role.Tab,
                    pressScale = 0.94f,
                    highlight = 0.05f,
                )
                .testTag("ex-dock-search")
                .semantics { contentDescription = "搜索" },
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(
                MpIconKind.Search,
                Modifier.size(22.dp),
                if (searchOn) p.primary else p.onSurfaceVariant,
            )
        }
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
    tag: String = "",
    onLongClick: (() -> Unit)? = null,
) {
    val p = exPalette()
    val base = modifier
        .height(56.dp)
        .clip(RoundedCornerShape(28.dp))
        .then(if (active) Modifier.background(p.surfaceTop) else Modifier)
    val interaction = if (onLongClick != null) {
        base.exLongClick(
            onLongClick = onLongClick,
            onClick = onClick,
            role = androidx.compose.ui.semantics.Role.Tab,
            pressScale = 0.95f,
            highlight = 0.05f,
        )
    } else {
        base.exClick(onClick = onClick, role = androidx.compose.ui.semantics.Role.Tab, pressScale = 0.95f, highlight = 0.05f)
    }
    Column(
        modifier = interaction.then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier),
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
