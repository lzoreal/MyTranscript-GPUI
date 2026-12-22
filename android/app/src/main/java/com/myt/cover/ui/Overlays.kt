package com.myt.cover.ui

import androidx.compose.ui.layout.positionInRoot

import androidx.compose.ui.layout.onGloballyPositioned

import com.myt.cover.feature.ui.liquidGlassBackdrop

import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.ui.LocalGlassBackdrop
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.resolveGlassQuality

import androidx.compose.foundation.interaction.collectIsPressedAsState

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.myt.cover.AppViewModel
import com.myt.cover.feature.ui.liquidGlassSurface
import com.myt.cover.SLEEP_OPTIONS
import com.myt.cover.model.Episode
import com.myt.cover.model.Screen
import com.myt.cover.model.Show
import com.myt.cover.playback.ListenOverview

private data class DockTab(val id: String, val label: String, val icon: MpIconKind)

private val DOCK_TABS = listOf(
    DockTab("wall", "播客", MpIconKind.Grid),
    DockTab("radio", "电台", MpIconKind.Radio),
    DockTab("search", "搜索", MpIconKind.Search),
)

private val DockPillFillBrush = Brush.verticalGradient(
    listOf(Color(0x8F171D24), Color(0x6E0D1218))
)
// 没有真实背景模糊的页面（阅读页迷你播放条 / 非首页底栏）用更实一点的底色，避免下方文字透出影响可读性。
private val DockPillOpaqueFillBrush = Brush.verticalGradient(
    listOf(Color(0xEB171D24), Color(0xD80D1218))
)
private val DockPillSheenBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.02f))
)
private val DockPillBorderBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.06f))
)
private val DockTabFillBrush = Brush.verticalGradient(
    listOf(Color(0x8A181F27), Color(0x6B0D1218))
)
private val DockTabSheenBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.02f))
)
private val DockTabBorderBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.06f))
)
private val SearchInputTextStyle = TextStyle(color = Tokens.T1, fontSize = 15.sp)

@Composable
fun AppDock(
    vm: AppViewModel,
    searchOpen: Boolean,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
) {
    val ep = vm.currentEpisode()
    val live = vm.liveStation()
    if (ep == null && live == null) return
    val expanded = vm.dockExpanded
    val dockFrosted = !searchOpen && (vm.screen == Screen.Wall || vm.screen is Screen.EpisodeDetail || vm.screen is Screen.ShowDetail)
    val activeTab = when {
        searchOpen -> "search"
        vm.screen == Screen.Radio -> "radio"
        else -> "wall"
    }
    var menu by remember { mutableStateOf<String?>(null) }
    if (menu != null) {
        BackHandler { menu = null }
    }
    val tabEase = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val menuKey = menu
    val haptic = LocalHapticFeedback.current

    Box(Modifier.fillMaxSize()) {
        // 菜单外任意点击：只收起菜单并吞掉这一下（对齐原型 document capture 弹层语义）。
        if (menuKey != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .cleanClick(role = null, pressScale = 1f) { menu = null }
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 14.dp, end = 14.dp, bottom = 22.dp, top = 8.dp),
        ) {
            if (menuKey != null) {
                DockMenu(
                    vm = vm,
                    key = menuKey,
                    liveStationId = live?.id,
                    onClose = { menu = null },
                    onOpenSearch = {
                        menu = null
                        onOpenSearch()
                    },
                    onCloseSearch = {
                        menu = null
                        onCloseSearch()
                    },
                )
                Spacer(Modifier.height(12.dp))
            }
            AnimatedContent(
                targetState = expanded,
                transitionSpec = {
                    (
                        fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                            slideInVertically(tween(Motion.BASE, easing = Motion.Decel)) { it / 3 } +
                            scaleIn(tween(Motion.BASE, easing = Motion.Decel), initialScale = 0.97f)
                        ) togetherWith (
                        fadeOut(tween(180, easing = Motion.Accel)) +
                            slideOutVertically(tween(180, easing = Motion.Accel)) { it / 4 } +
                            scaleOut(tween(180, easing = Motion.Accel), targetScale = 0.97f)
                        )
                },
                label = "dockForm",
            ) { open ->
                if (!open) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircleButton(
                            icon = MpIconKind.Grid,
                            contentDescription = "展开底栏",
                            onClick = {
                                if (menu != null) {
                                    menu = null
                                } else {
                                    vm.toggleDock()
                                }
                            },
                            onLongClick = {
                                if (menu != null) {
                                    menu = null
                                } else {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    menu = "library"
                                }
                            },
                            size = 50.dp,
                            iconSize = 24.dp,
                            tint = Tokens.Accent,
                            glass = true,
                        )
                        DockPill(
                            vm = vm,
                            expanded = false,
                            modifier = Modifier.weight(1f),
                            frosted = dockFrosted,
                            onOpenPlayer = {
                                if (menu != null) {
                                    menu = null
                                } else {
                                    vm.openPlayer()
                                }
                            },
                            onLongClick = {
                                if (menu != null) {
                                    menu = null
                                } else {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    menu = "player"
                                }
                            },
                        )
                        CircleButton(
                            icon = MpIconKind.Search,
                            contentDescription = "搜索（长按更多）",
                            onClick = {
                                if (menu != null) {
                                    menu = null
                                } else {
                                    onOpenSearch()
                                }
                            },
                            onLongClick = {
                                if (menu != null) {
                                    menu = null
                                } else {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    menu = "search"
                                }
                            },
                            size = 50.dp,
                            iconSize = 24.dp,
                            glass = true,
                        )
                    }
                } else {
                    Column(Modifier.fillMaxWidth()) {
                        DockPill(
                            vm = vm,
                            expanded = true,
                            modifier = Modifier.fillMaxWidth(),
                            frosted = dockFrosted,
                            onOpenPlayer = {
                                if (menu != null) {
                                    menu = null
                                } else {
                                    vm.openPlayer()
                                }
                            },
                            onLongClick = {
                                if (menu != null) {
                                    menu = null
                                } else {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    menu = "player"
                                }
                            },
                        )
                        AnimatedVisibility(
                            visible = true,
                            enter = fadeIn(tween(240, easing = tabEase)) +
                                slideInVertically(tween(240, easing = tabEase)) { it / 2 } +
                                scaleIn(tween(240, easing = tabEase), initialScale = 0.97f),
                        ) {
                            Column {
                                Spacer(Modifier.height(8.dp))
                                DockTabBar(
                                    active = activeTab,
                                    onTab = { id ->
                                        if (menu != null) {
                                            menu = null
                                        } else {
                                            when (id) {
                                                "wall" -> {
                                                    if (searchOpen) {
                                                        onCloseSearch()
                                                        vm.goHome()
                                                    } else if (vm.screen == Screen.Wall) {
                                                        vm.collapseDock()
                                                    } else {
                                                        vm.goHome()
                                                    }
                                                }
                                                "radio" -> {
                                                    if (searchOpen) {
                                                        onCloseSearch()
                                                        vm.openRadioTab()
                                                    } else if (vm.screen == Screen.Radio) {
                                                        vm.collapseDock()
                                                    } else {
                                                        vm.openRadioTab()
                                                    }
                                                }
                                                else -> {
                                                    if (searchOpen) {
                                                        vm.collapseDock()
                                                    } else {
                                                        onOpenSearch()
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    onLongTab = { id ->
                                        if (menu != null) {
                                            menu = null
                                        } else {
                                            val key = when (id) {
                                                "wall" -> "library"
                                                "radio" -> "radio"
                                                else -> "search"
                                            }
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            menu = key
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 阅读页底部迷你播放条（对齐原型 #miniPlayer）：40dp 封面 + 标题 + 上一集/回退15秒/播放/下一集 + 62dp 进度与时间轨道。 */
@Composable
fun MiniPlayerBar(vm: AppViewModel, modifier: Modifier = Modifier) {
    val ep = vm.currentEpisode() ?: return
    val live = vm.liveStation()
    val show = ep.let { vm.show(it.showId) }
    val playing by remember(vm, live?.id, ep.id) {
        derivedStateOf {
            val state = vm.playbackState
            if (live != null) state.isPlaying else state.currentMediaId == ep.id && state.isPlaying
        }
    }
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(DockPillOpaqueFillBrush)
            .background(DockPillSheenBrush)
            .border(0.8.dp, DockPillBorderBrush, shape)
            .semantics { contentDescription = "迷你播放条" }
            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .cleanClick { vm.openPlayer() }
                .clip(CircleShape)
                .semantics { contentDescription = "打开播放器" },
            contentAlignment = Alignment.Center,
        ) {
            if (show != null && live == null) {
                CoverImage(
                    show = show,
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    monoSize = 15.sp,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(Tokens.A14, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(MpIconKind.Radio, Modifier.size(19.dp), Tokens.Accent)
                }
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .cleanClick { vm.openPlayer() }
                .semantics { contentDescription = "打开播放器" },
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = if (live != null) live.name else ep.title,
                color = Tokens.T1,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (live != null) {
                    "正在直播 · " + listOf(live.country, live.tags).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "网络电台" }
                } else {
                    show?.name.orEmpty()
                },
                color = if (live != null) Tokens.Accent else Tokens.T2,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            MiniControl(
                kind = MpIconKind.SkipPrev,
                description = "上一集",
                onClick = { vm.skipEpisode(-1) },
            )
            MiniControl(
                kind = MpIconKind.Back15,
                description = "回退 15 秒",
                onClick = { vm.seekBy(-15_000L) },
            )
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .cleanClick { vm.togglePlay() }
                    .clip(CircleShape)
                    .background(Tokens.A22)
                    .semantics { contentDescription = if (playing) "暂停" else "播放" },
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(
                    kind = if (playing) MpIconKind.Pause else MpIconKind.Play,
                    modifier = Modifier.size(18.dp),
                    tint = Tokens.T1,
                )
            }
            MiniControl(
                kind = MpIconKind.SkipNext,
                description = "下一集",
                onClick = { vm.skipEpisode(1) },
            )
        }
        MiniPlayerTrack(vm, ep)
    }
}

@Composable
private fun MiniControl(kind: MpIconKind, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .cleanClick(onClick = onClick)
            .clip(CircleShape)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(kind, Modifier.size(18.dp), Tokens.T1)
    }
}

@Composable
private fun MiniPlayerTrack(vm: AppViewModel, ep: Episode) {
    val positionMs = vm.progressMs(ep)
    val durationMs = ep.durationSec * 1000L
    val fraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(
        modifier = Modifier.width(62.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Tokens.A22),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .background(Tokens.T1)
            )
        }
        Text(
            text = "${formatClock(positionMs / 1000L)} / ${formatClock(ep.durationSec.toLong())}",
            color = Tokens.T3,
            fontSize = 10.sp,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth(),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

@Composable
private fun DockPill(
    vm: AppViewModel,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    frosted: Boolean = false,
    onOpenPlayer: () -> Unit,
    onLongClick: () -> Unit,
) {
    val ep = vm.currentEpisode()
    val live = vm.liveStation()
    val show = ep?.let { vm.show(it.showId) }
    val radioNow = live?.let { vm.radioNowPlayingFor(it) }
    val radioArt = rememberRadioArtwork(radioNow?.coverUrl)
    // 只把播放/暂停布尔派生给底栏主体；进度分数每 tick 变化，交给 DockProgressBar 单独订阅。
    val playing by remember(vm, live?.id, ep?.id) {
        derivedStateOf {
            val state = vm.playbackState
            if (live != null) state.isPlaying else state.currentMediaId == ep?.id && state.isPlaying
        }
    }
    val shape = RoundedCornerShape(999.dp)
    val backdropHost = LocalGlassBackdrop.current
    val glassQuality = resolveGlassQuality(LocalGlassQuality.current)
    var dockRootPos by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val dockPressSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val dockPressed by dockPressSource.collectIsPressedAsState()
    val dockPress = animateFloatAsState(
        targetValue = if (dockPressed) 1f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "dockGlassPress",
    )
    Column(
        modifier = modifier
            .cleanCombinedClick(
                onClick = onOpenPlayer,
                onLongClick = onLongClick,
                interactionSource = dockPressSource,
            )
            .onGloballyPositioned { dockRootPos = it.positionInRoot() }
            .clip(shape)
            .liquidGlassBackdrop(backdropHost, dockRootPos, blurRadius = 26.dp, cornerRadius = 999.dp, refraction = 22.dp, saturation = 1.8f, quality = glassQuality)
            .background(if (frosted && glassQuality != GlassQuality.OFF) DockPillFillBrush else DockPillOpaqueFillBrush)
            .background(DockPillSheenBrush)
            .liquidGlassSurface(circle = true, tint = Color(0xFF11171E), tintAlpha = if (frosted) 0.36f else 0.55f, press = dockPress, quality = glassQuality)
            .border(
                width = 0.8.dp,
                brush = DockPillBorderBrush,
                shape = shape,
            )
            .semantics { contentDescription = "展开播放控制" }
            .padding(start = 7.dp, end = 9.dp, top = 7.dp, bottom = 9.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (show != null && live == null) {
                CoverImage(
                    show = show,
                    modifier = Modifier.size(44.dp),
                    shape = CircleShape,
                    monoSize = 16.sp,
                )
            } else if (radioArt != null) {
                Image(
                    bitmap = radioArt,
                    contentDescription = radioNow?.title ?: live?.name.orEmpty(),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(44.dp).clip(CircleShape),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Tokens.A14),
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(MpIconKind.Radio, Modifier.size(20.dp), Tokens.Accent)
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = if (live != null) live.name else ep?.title.orEmpty(),
                    color = Tokens.T1,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (live != null) {
                        if (radioNow != null) {
                            "正在播放 · " + radioNow.title + if (radioNow.artist.isNotBlank()) " - ${radioNow.artist}" else ""
                        } else {
                            "正在直播 · " + listOf(live.country, live.tags).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "网络电台" }
                        }
                    } else {
                        show?.name.orEmpty()
                    },
                    color = if (live != null) Tokens.Accent else Tokens.T2,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .cleanClick { vm.togglePlay() }
                    .clip(CircleShape)
                    .semantics { contentDescription = if (playing) "暂停" else "播放" },
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(
                    kind = if (playing) MpIconKind.Pause else MpIconKind.Play,
                    modifier = Modifier.size(20.dp),
                    tint = Tokens.T1,
                )
            }
            if (expanded) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .cleanClick { vm.skipFromDock() }
                        .clip(CircleShape)
                        .semantics { contentDescription = "下一集" },
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(MpIconKind.SkipNext, Modifier.size(20.dp), Tokens.T1)
                }
            }
        }
        if (live != null) {
            Row(
                modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(Tokens.Live)
                )
                Text("LIVE", color = Tokens.T1, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                if (playing) EqualizerBars(tint = Tokens.Accent, barHeight = 10.dp)
            }
        } else {
            DockProgressBar(vm, ep)
        }
    }
}

/** 底栏进度条单独订阅 tick，避免封面/标题/按钮随 500ms 重组。 */
@Composable
private fun DockProgressBar(vm: AppViewModel, ep: Episode?) {
    val fraction = ep?.let { vm.progressFraction(it) } ?: 0f
    Box(
        modifier = Modifier
            .padding(top = 6.dp, start = 4.dp, end = 4.dp)
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Tokens.A22),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(Tokens.T1)
        )
    }
}

@Composable
private fun DockTabBar(
    active: String,
    onTab: (String) -> Unit,
    onLongTab: (String) -> Unit,
) {
    var widthPx by remember { mutableIntStateOf(0) }
    val index = DOCK_TABS.indexOfFirst { it.id == active }.coerceAtLeast(0)
    val indicatorOffset by animateFloatAsState(
        targetValue = widthPx * index / DOCK_TABS.size.toFloat(),
        animationSpec = tween(200),
        label = "dockTabPill",
    )
    val barShape = RoundedCornerShape(20.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(barShape)
            .background(DockTabFillBrush)
            .background(DockTabSheenBrush)
            .border(
                width = 0.8.dp,
                brush = DockTabBorderBrush,
                shape = barShape,
            )
            .padding(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { widthPx = it.width },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(1f / DOCK_TABS.size)
                    .offset { IntOffset(indicatorOffset.roundToInt(), 0) }
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x66101317)),
            )
            Row(Modifier.fillMaxSize()) {
                DOCK_TABS.forEach { tab ->
                    val on = tab.id == active
                    val tint = if (on) Tokens.Accent else Tokens.T2
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .cleanCombinedClick(
                                role = Role.Tab,
                                onClick = { onTab(tab.id) },
                                onLongClick = { onLongTab(tab.id) },
                            )
                            .clip(RoundedCornerShape(14.dp))
                            .semantics { selected = on },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        MpIcon(tab.icon, Modifier.size(22.dp), tint)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = tab.label,
                            color = tint,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DockMenu(
    vm: AppViewModel,
    key: String,
    liveStationId: String?,
    onClose: () -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
) {
    val ep = vm.currentEpisode()
    val live = vm.liveStation()
    // 菜单打开期间只关心直播是否在播（播放/暂停才变），不订阅进度 tick。
    val livePlaying by remember(vm) {
        derivedStateOf { vm.playbackState.isPlaying }
    }
    val ctx = LocalContext.current
    val title = when (key) {
        "library" -> "浏览"
        "player" -> if (live != null) "正在直播" else "正在播放"
        "radio" -> "电台"
        else -> "搜索"
    }
    val alignment = when (key) {
        "library" -> Alignment.CenterStart
        "search" -> Alignment.CenterEnd
        else -> Alignment.Center
    }
    val menuEase = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    var entered by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) { entered = true }
    val enter by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 260, easing = menuEase),
        label = "dockMenuEnter",
    )
    val density = LocalDensity.current
    val lift = with(density) { 26.dp.toPx() }
    val originX = when (key) {
        "library" -> 0.12f
        "search" -> 0.88f
        else -> 0.5f
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = enter
                translationY = lift * (1f - enter)
                scaleX = 0.9f + 0.1f * enter
                scaleY = 0.9f + 0.1f * enter
                transformOrigin = TransformOrigin(originX, 1f)
            },
        contentAlignment = alignment,
    ) {
        Column(
            modifier = Modifier
                .width(252.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xF21A2229))
                .border(
                    0.8.dp,
                    Color.White.copy(alpha = 0.16f),
                    RoundedCornerShape(16.dp),
                )
                .padding(top = 6.dp, bottom = 6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    color = Tokens.T3,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier.size(28.dp).iconDescription("关闭").cleanClick(onClick = onClose).clip(CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T2)
                }
            }
            var rowIdx = 0
            when (key) {
                "library" -> {
                    val onWall = vm.screen == Screen.Wall
                    val wallActive = onWall && vm.libraryView == "wall"
                    val gridActive = onWall && vm.libraryView == "grid"
                    val listActive = onWall && vm.libraryView == "list"
                    DockMenuRow(
                        index = rowIdx++,
                        MpIconKind.Grid,
                        "封面墙",
                        if (wallActive) "当前" else null,
                        active = wallActive,
                    ) {
                        onClose()
                        vm.showCoverWall()
                    }
                    DockMenuRow(
                        index = rowIdx++,
                        MpIconKind.Grid,
                        "网格视图",
                        if (gridActive) "当前" else null,
                        active = gridActive,
                    ) {
                        onClose()
                        vm.selectLibraryView("grid")
                    }
                    DockMenuRow(
                        index = rowIdx++,
                        MpIconKind.List,
                        "列表视图",
                        if (listActive) "当前" else null,
                        active = listActive,
                    ) {
                        onClose()
                        vm.selectLibraryView("list")
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.Search, "发现") {
                        onClose()
                        vm.openDiscover()
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.Chart, "排行榜", "本站榜") {
                        onClose()
                        vm.openDiscover(chart = true)
                    }
                    DockMenuRow(index = rowIdx++,
                        MpIconKind.Download,
                        "下载管理",
                        if (vm.downloadedIds.isNotEmpty()) "${vm.downloadedIds.size} 集" else null,
                    ) {
                        onClose()
                        vm.openDownloads()
                    }
                    if (vm.moduleStats) {
                        DockMenuRow(index = rowIdx++,MpIconKind.Chart, "收听统计", value = "${formatDurationLabel(vm.listeningSummary().totalMs.toInt() / 1000)}") {
                            onClose()
                            vm.openStats()
                        }
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.List, "队列", if (vm.queueIds.isNotEmpty()) "${vm.queueIds.size} 集" else null) {
                        onClose()
                        vm.openQueue()
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.Info, "收件箱", if (vm.inboxItems().any { it.first.id !in vm.inboxReadIds }) "${vm.inboxItems().count { it.first.id !in vm.inboxReadIds }} 未读" else null) {
                        onClose()
                        vm.openInbox()
                    }
                    if (vm.pluginCardsEnabled) {
                        DockMenuRow(index = rowIdx++,MpIconKind.Plug, "学习卡片", "插件") {
                            onClose()
                            vm.openPluginCards()
                        }
                    }
                    val targetEp = ep
                    if (targetEp != null) {
                        DockMenuRow(index = rowIdx++,MpIconKind.Play, if (targetEp.hasVideo) "播放视频" else "视频单集") {
                            onClose()
                            vm.openVideo(targetEp.id)
                        }
                    }
                }
                "player" -> {
                    if (live != null) {
                        val fav = vm.isRadioFavorite(live.id)
                        DockMenuRow(index = rowIdx++,MpIconKind.Star, if (fav) "取消收藏电台" else "收藏电台") {
                            vm.toggleRadioFavorite(live)
                            onClose()
                        }
                        DockMenuRow(index = rowIdx++,
                            if (livePlaying) MpIconKind.Pause else MpIconKind.Play,
                            if (livePlaying) "暂停直播" else "继续直播",
                        ) {
                            vm.togglePlay()
                            onClose()
                        }
                        DockMenuRow(index = rowIdx++,MpIconKind.Radio, "打开播放页") {
                            onClose()
                            vm.openPlayer()
                        }
                        DockMenuRow(index = rowIdx++, MpIconKind.Share, "分享电台") {
                            onClose()
                            shareText(ctx, "${live.name} · ${live.url}")
                        }
                    } else if (ep != null) {
                        val fav = vm.isFavorite(ep.id)
                        DockMenuRow(index = rowIdx++,
                            MpIconKind.Sleep,
                            "睡眠定时",
                            if (vm.sleepKey == "off") "关闭" else vm.sleepLabel,
                        ) {
                            val keys = SLEEP_OPTIONS.map { it.key }
                            val next = keys[(keys.indexOf(vm.sleepKey).coerceAtLeast(0) + 1) % keys.size]
                            vm.setSleep(next)
                            vm.toast("睡眠定时：${if (next == "off") "关闭" else SLEEP_OPTIONS.first { it.key == next }.label}")
                            onClose()
                        }
                        DockMenuRow(index = rowIdx++,MpIconKind.Speed, "播放速度", formatSpeed(vm.speed)) {
                            val opts = AppViewModel.SPEED_OPTIONS
                            val next = opts[(opts.indexOfFirst { kotlin.math.abs(it - vm.speed) < 0.01f }.coerceAtLeast(0) + 1) % opts.size]
                            vm.applySpeed(next)
                            onClose()
                        }
                        DockMenuRow(index = rowIdx++,MpIconKind.Star, if (fav) "取消收藏这一集" else "收藏这一集") {
                            vm.toggleFavorite(ep.id)
                            onClose()
                        }
                        DockMenuRow(index = rowIdx++, MpIconKind.List, if (vm.isInQueue(ep.id)) "移出播放队列" else "加入播放队列", if (vm.isInQueue(ep.id)) "已在队列" else null) {
                            if (vm.isInQueue(ep.id)) vm.removeFromQueue(ep.id) else vm.addToQueue(ep)
                            vm.toast(if (vm.isInQueue(ep.id)) "已加入播放队列" else "已移出播放队列")
                            onClose()
                        }
                        DockMenuRow(index = rowIdx++,MpIconKind.Book, "看文字稿") {
                            onClose()
                            vm.openReader(ep.id)
                        }
                        DockMenuRow(index = rowIdx++, MpIconKind.Share, "分享这一集") {
                            onClose()
                            vm.openEpisodeShare(ep.id)
                        }
                        val frac = vm.downloadFraction(ep.id)
                        DockMenuRow(index = rowIdx++,
                            MpIconKind.Download,
                            "下载这一集",
                            when {
                                vm.isDownloaded(ep.id) -> "已下载"
                                frac != null -> "${(frac * 100).toInt()}%"
                                else -> null
                            },
                        ) {
                            if (!vm.isDownloaded(ep.id) && vm.downloadFraction(ep.id) == null) vm.startDownload(ep)
                            onClose()
                        }
                        DockMenuRow(index = rowIdx++,MpIconKind.Play, if (ep.hasVideo) "播放视频" else "视频单集") {
                            onClose()
                            vm.openVideo(ep.id)
                        }
                        DockMenuRow(index = rowIdx++, MpIconKind.Info, "查看节目", vm.currentShow()?.name) {
                            onClose()
                            vm.openShowAndClosePlayer(ep.showId)
                        }
                        DockMenuRow(index = rowIdx++,MpIconKind.Info, "单集详情") {
                            onClose()
                            vm.openEpisodeAndClosePlayer(ep.id)
                        }
                    }
                }
                "radio" -> {
                    DockMenuRow(index = rowIdx++, MpIconKind.Grid, "播客库") {
                        onClose()
                        vm.selectLibraryView("grid")
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.Search, "发现") {
                        onClose()
                        vm.openDiscover()
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.Chart, "排行榜", "本站榜") {
                        onClose()
                        vm.openDiscover(chart = true)
                    }
                    if (vm.moduleStats) {
                        DockMenuRow(index = rowIdx++,MpIconKind.Chart, "收听统计", value = "${formatDurationLabel(vm.listeningSummary().totalMs.toInt() / 1000)}") {
                            onClose()
                            vm.openStats()
                        }
                    }
                    DockMenuRow(index = rowIdx++,MpIconKind.Download, "下载管理", if (vm.downloadedIds.isNotEmpty()) "${vm.downloadedIds.size} 集" else null) {
                        onClose()
                        vm.openDownloads()
                    }
                    if (vm.pluginCardsEnabled) {
                        DockMenuRow(index = rowIdx++,MpIconKind.Plug, "学习卡片", "插件") {
                            onClose()
                            vm.openPluginCards()
                        }
                    }
                }
                else -> {
                    DockMenuRow(index = rowIdx++, MpIconKind.Search, "清空最近搜索", if (vm.recentSearches.isEmpty()) null else "${vm.recentSearches.size} 条") {
                        vm.clearRecentSearches()
                        onClose()
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.Search, "发现") {
                        onClose()
                        onCloseSearch()
                        vm.openDiscover()
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.Chart, "排行榜", "本站榜") {
                        onClose()
                        onCloseSearch()
                        vm.openDiscover(chart = true)
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.Info, "收件箱", if (vm.inboxItems().any { it.first.id !in vm.inboxReadIds }) "${vm.inboxItems().count { it.first.id !in vm.inboxReadIds }} 未读" else null) {
                        onClose()
                        onCloseSearch()
                        vm.openInbox()
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.List, "队列", if (vm.queueIds.isNotEmpty()) "${vm.queueIds.size} 集" else null) {
                        onClose()
                        onCloseSearch()
                        vm.openQueue()
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.Download, "下载管理", if (vm.downloadedIds.isNotEmpty()) "${vm.downloadedIds.size} 集" else null) {
                        onClose()
                        onCloseSearch()
                        vm.openDownloads()
                    }
                }
            }
        }
    }
}

@Composable
private fun DockMenuRow(
    index: Int = 0,
    icon: MpIconKind,
    label: String,
    value: String? = null,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val rowEase = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (index > 0) kotlinx.coroutines.delay(index * 22L)
        shown = true
    }
    val rowAlpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = 240, easing = rowEase),
        label = "dockRowEnter",
    )
    val rowLift = with(LocalDensity.current) { 8.dp.toPx() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = rowAlpha
                translationY = rowLift * (1f - rowAlpha)
            }
            .cleanClick(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MpIcon(icon, Modifier.size(17.dp), if (active) Tokens.Accent else Tokens.T2)
        Text(
            text = label,
            color = if (active) Tokens.Accent else Tokens.T1,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                color = if (active) Tokens.Accent else Tokens.T3,
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
    }
}
@Composable
fun SearchOverlay(vm: AppViewModel, onClose: () -> Unit) {
    val show = vm.currentShow()
    var query by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf("all") }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    val q = query.trim()
    val searchTabs = listOf(
        "all" to "全部",
        "podcasts" to "节目",
        "episodes" to "单集",
        "transcripts" to "文字稿",
        "library" to "文字稿库",
    )
    val tries = listOf("剧本", "排练", "地铁图", "记忆", "算法")
    val feedKey = vm.externalFeedStates
    val dataKey = vm.data
    // 结果只在目录/订阅源或搜索词变化时重算，overlay 内其他 state 刷新不重扫全部单集。
    val showHits = remember(dataKey, feedKey, q) {
        if (q.isEmpty()) emptyList() else vm.shows.filter {
            it.name.contains(q, true) || it.host.contains(q, true) || it.cat.contains(q, true)
        }
    }
    val episodeHits = remember(dataKey, feedKey, q) {
        if (q.isEmpty()) emptyList() else buildList {
            vm.shows.forEach { s ->
                vm.episodesOf(s.id).forEach { ep ->
                    if (ep.title.contains(q, true) && size < 40) add(ep)
                }
            }
        }
    }
    val showsVisible = if (scope == "all" || scope == "podcasts") showHits else emptyList()
    val episodesVisible = if (scope == "all" || scope == "episodes") episodeHits else emptyList()
    fun runSearch(term: String) {
        val t = term.trim()
        if (t.isEmpty()) return
        query = t
        vm.recordSearch(t)
    }

    TintBackground(show = show, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircleButton(
                    icon = MpIconKind.Back,
                    contentDescription = "关闭搜索",
                    onClick = onClose,
                    size = 38.dp,
                    iconSize = 20.dp,
                    background = Tokens.A10,
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Tokens.A10)
                        .border(0.8.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MpIcon(MpIconKind.Search, Modifier.size(16.dp), Tokens.T3)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text("搜索节目、单集、文字稿", color = Tokens.T3, fontSize = 15.sp)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = SearchInputTextStyle,
                            cursorBrush = SolidColor(Tokens.Accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                        )
                    }
                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .iconDescription("清除搜索")
                                .cleanClick { query = "" }
                                .clip(CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T2)
                        }
                    }
                }
                Text(
                    text = "取消",
                    color = Tokens.T2,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .cleanClick(onClick = onClose)
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                searchTabs.forEach { (key, label) ->
                    FilterChip(text = label, selected = scope == key, onClick = { scope = key })
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    bottom = if (vm.dockExpanded) 188.dp else 120.dp,
                ),
            ) {
                if (q.isEmpty()) {
                    item(key = "recent-label") { SearchSectionLabel("最近搜索") }
                    if (vm.recentSearches.isEmpty()) {
                        item(key = "recent-empty") {
                            Text(
                                text = "还没有搜索记录",
                                color = Tokens.T3,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                            )
                        }
                    } else {
                        items(vm.recentSearches, key = { "recent:$it" }) { term ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .cleanClick { runSearch(term) }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                MpIcon(MpIconKind.Clock, Modifier.size(16.dp), Tokens.T3)
                                Text(
                                    text = term,
                                    color = Tokens.T1,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .iconDescription("删除搜索记录")
                                        .cleanClick { vm.removeRecentSearch(term) }
                                        .clip(CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T3)
                                }
                            }
                        }
                    }
                    item(key = "tries-label") { SearchSectionLabel("试试搜索") }
                    item(key = "tries-chips") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            tries.forEach { term ->
                                FilterChip(text = term, selected = false, onClick = { runSearch(term) })
                            }
                        }
                    }
                } else {
                    if (showsVisible.isNotEmpty()) {
                        item(key = "shows-label") { SearchSectionLabel("节目 · ${showsVisible.size}") }
                        items(showsVisible, key = { "show:${it.id}" }) { s ->
                            SearchShowRow(s) {
                                onClose()
                                vm.openShow(s.id)
                            }
                        }
                    }
                    if (episodesVisible.isNotEmpty()) {
                        item(key = "eps-label") { SearchSectionLabel("单集 · ${episodesVisible.size}") }
                        items(episodesVisible, key = { "ep:${it.id}" }) { ep ->
                            SearchEpisodeRow(vm, ep) {
                                onClose()
                                vm.openEpisode(ep.id)
                            }
                        }
                    }
                    if (showsVisible.isEmpty() && episodesVisible.isEmpty()) {
                        item(key = "empty") { EmptyHint("没有匹配「$q」的结果") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSectionLabel(text: String) {
    Text(
        text = text,
        color = Tokens.T3,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.4.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp),
    )
}

@Composable
private fun SearchShowRow(show: Show, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(10.dp), 17.sp)
        Column(Modifier.weight(1f)) {
            Text(
                text = show.name,
                color = Tokens.T1,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${show.host} · ${show.cat}",
                color = Tokens.T3,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        MpIcon(MpIconKind.Back, Modifier.size(16.dp).rotateChevron(), Tokens.T3)
    }
}

@Composable
private fun SearchEpisodeRow(vm: AppViewModel, ep: Episode, onClick: () -> Unit) {
    val show = vm.show(ep.showId) ?: return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(10.dp), 17.sp)
        Column(Modifier.weight(1f)) {
            Text(
                text = ep.title,
                color = Tokens.T1,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 19.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${show.name} · ${ep.dateLabel} · ${formatDurationLabel(ep.durationSec)}",
                color = Tokens.T3,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/** 复用返回箭头图标并旋转成右侧 ›。 */
fun Modifier.rotateChevron(): Modifier = this.then(Modifier.rotate(180f))

@Composable
fun MeScreen(vm: AppViewModel, onClose: () -> Unit, onOpenSettings: () -> Unit) {
    var showAllFunctions by remember { mutableStateOf(false) }
    val currentShow = vm.currentShow()
    val listenedCount = remember(vm.progress) { vm.progress.count { it.value > 5_000L } }
    val feedKey = vm.externalFeedStates
    val dataKey = vm.data
    val subscribedShows = remember(dataKey, feedKey, vm.subscriptions) {
        vm.shows.filter { it.id in vm.subscriptions }
    }
    val favoriteEpisodes = remember(dataKey, feedKey, vm.favorites) {
        vm.shows.flatMap { s ->
            vm.episodesOf(s.id).filter { it.id in vm.favorites }
        }
    }
    val overview = remember(vm.listenLog) { vm.listenOverview() }
    val inboxUnread = remember(dataKey, feedKey, vm.subscriptions, vm.inboxReadIds, vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly) {
        vm.inboxItems().count { it.first.id !in vm.inboxReadIds }
    }
    val historyCount = remember(vm.listenLog) { vm.listenHistory().size }
    Box(Modifier.fillMaxSize()) {
    UtilityTintBackground(show = currentShow, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(
                title = "我的",
                onBack = onClose,
                trailing = {
                    CircleButton(
                        icon = MpIconKind.Sliders,
                        contentDescription = "设置",
                        onClick = onOpenSettings,
                        size = 38.dp,
                        iconSize = 19.dp,
                        background = Tokens.A10,
                    )
                },
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(Tokens.A10)
                            .border(0.8.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
                            .padding(vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        StatCell("${subscribedShows.size}", "订阅节目")
                        StatCell("${vm.favorites.size}", "收藏单集")
                        StatCell("$listenedCount", "听过单集")
                    }
                }
                if (overview.monthTotalMs > 0L) {
                    item(key = "me-month") { MeMonthCard(overview) }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MeQuickLink(
                            label = "收件箱",
                            icon = MpIconKind.Info,
                            badge = if (inboxUnread > 0) (if (inboxUnread > 99) "99+" else "$inboxUnread") else null,
                            modifier = Modifier.weight(1f),
                        ) {
                            onClose()
                            vm.openInbox()
                        }
                        MeQuickLink(
                            label = "队列",
                            icon = MpIconKind.List,
                            badge = if (vm.queueIds.isNotEmpty()) "${vm.queueIds.size}" else null,
                            modifier = Modifier.weight(1f),
                        ) {
                            onClose()
                            vm.openQueue()
                        }
                        MeQuickLink(
                            label = "历史",
                            icon = MpIconKind.Clock,
                            badge = if (historyCount > 0) (if (historyCount > 99) "99+" else "$historyCount") else null,
                            modifier = Modifier.weight(1f),
                        ) {
                            onClose()
                            vm.openHistory()
                        }
                        MeQuickLink(
                            label = "下载",
                            icon = MpIconKind.Download,
                            badge = if (vm.downloadedIds.isNotEmpty()) "${vm.downloadedIds.size}" else null,
                            modifier = Modifier.weight(1f),
                        ) {
                            onClose()
                            vm.openDownloads()
                        }
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (vm.moduleStats) {
                            MeQuickLink("统计", MpIconKind.Chart, Modifier.weight(1f)) {
                                onClose()
                                vm.openStats()
                            }
                        }
                        MeQuickLink("电台", MpIconKind.Radio, Modifier.weight(1f)) {
                            onClose()
                            vm.openRadio()
                        }
                        if (vm.pluginCardsEnabled) {
                            MeQuickLink("卡片", MpIconKind.Plug, Modifier.weight(1f)) {
                                onClose()
                                vm.openPluginCards()
                            }
                        }
                        MeQuickLink("摘录", MpIconKind.Book, Modifier.weight(1f)) {
                            onClose()
                            vm.openExcerpts()
                        }
                    }
                }
                item {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Tokens.A10)
                            .border(0.8.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
                            .cleanClick { showAllFunctions = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MpIcon(MpIconKind.Grid, Modifier.size(18.dp), Tokens.Accent)
                        Column(Modifier.weight(1f)) {
                            Text("全部功能", color = Tokens.T1, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("浏览、收听、资料与工具、正在播放、11 组设置", color = Tokens.T3, fontSize = 11.sp)
                        }
                        MpIcon(MpIconKind.Back, Modifier.size(16.dp).rotateChevron(), Tokens.T3)
                    }
                }
                item(key = "me-library") {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Tokens.A10)
                            .border(0.8.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp)),
                    ) {
                        Text(
                            text = "资料",
                            color = Tokens.T3,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp,
                            modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 4.dp),
                        )
                        MeLibraryRow(MpIconKind.Star, "收藏", vm.favorites.size) {
                            onClose()
                            vm.openFavorites()
                        }
                        MeLibraryRow(MpIconKind.Book, "书签", vm.bookmarks.size) {
                            onClose()
                            vm.openBookmarks()
                        }
                        MeLibraryRow(MpIconKind.Info, "笔记", vm.notes.size) {
                            onClose()
                            vm.openNotes()
                        }
                    }
                }
                if (favoriteEpisodes.isNotEmpty()) {
                    item { SectionLabel("收藏单集 · ${favoriteEpisodes.size}") }
                    items(favoriteEpisodes, key = { "fav:${it.id}" }) { ep ->
                        MeEpisodeRow(vm, ep) {
                            onClose()
                            vm.openEpisode(ep.id)
                        }
                    }
                }
                item(key = "me-browse") {
                    MeSectionCard("浏览") {
                        MeLibraryRow(MpIconKind.Grid, "首页") { onClose(); vm.showCoverWall() }
                        MeLibraryRow(MpIconKind.List, "播客库") { onClose(); vm.selectLibraryView("grid") }
                        MeLibraryRow(MpIconKind.Search, "发现") { onClose(); vm.openDiscover() }
                    }
                }
                item(key = "me-tools") {
                    MeSectionCard("工具") {
                        MeLibraryRow(MpIconKind.Folder, "本地文件") { onClose(); vm.openLocalFiles() }
                        MeLibraryRow(MpIconKind.Play, "收听模式") { onClose(); vm.openListening() }
                    }
                }
                item(key = "me-app") {
                    MeSectionCard("应用") {
                        MeLibraryRow(MpIconKind.Sliders, "主题外观") { onClose(); vm.openSettingsPane("theme") }
                        MeLibraryRow(MpIconKind.Sliders, "设置") { onClose(); vm.openSettings() }
                    }
                }
                item {
                    SectionLabel("已订阅节目")
                }
                if (subscribedShows.isEmpty()) {
                    item { EmptyHint("还没有订阅节目。在下方列表里订阅，方便在这里快速找到。") }
                } else {
                    items(subscribedShows, key = { "sub:${it.id}" }) { s ->
                        MeShowRow(vm, s) {
                            onClose()
                            vm.openShow(s.id)
                        }
                    }
                }
                item {
                    SectionLabel("全部节目 · ${vm.shows.size}")
                }
                items(vm.shows, key = { "all:${it.id}" }) { s ->
                    MeShowRow(vm, s) {
                        onClose()
                        vm.openShow(s.id)
                    }
                }
                item {
                    Text(
                        text = "MyTranscript Cover MVP · 本地优先，不上传收听记录",
                        color = Tokens.T4,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 8.dp),
                    )
                }
            }
        }
    }
        if (showAllFunctions) {
            AllFunctionsSheet(
                vm = vm,
                onDismiss = { showAllFunctions = false },
                leaveMe = {
                    showAllFunctions = false
                    onClose()
                },
                onOpenSettingsPane = { pane ->
                    showAllFunctions = false
                    onClose()
                    vm.openSettingsPane(pane)
                },
            )
        }
    }
}

@Composable
private fun AllFunctionsSheet(
    vm: AppViewModel,
    onDismiss: () -> Unit,
    leaveMe: () -> Unit,
    onOpenSettingsPane: (String) -> Unit,
) {
    val current = vm.currentEpisode()
    val ctx = LocalContext.current
    GlassSheet(title = "全部功能", onDismiss = onDismiss) {
        SectionLabel("快捷")
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AllFuncPill("播放速度 ${formatSpeed(vm.speed)}", MpIconKind.Play, Modifier.weight(1f)) {
                val opts = AppViewModel.SPEED_OPTIONS
                val next = opts[(opts.indexOfFirst { kotlin.math.abs(it - vm.speed) < 0.01f }.coerceAtLeast(0) + 1) % opts.size]
                vm.applySpeed(next)
                vm.toast("播放速度 ${formatSpeed(next)}")
            }
            AllFuncPill("主题", MpIconKind.Sliders, Modifier.weight(1f)) {
                leaveMe()
                onOpenSettingsPane("theme")
            }
            AllFuncPill("下载", MpIconKind.Download, Modifier.weight(1f)) {
                leaveMe()
                vm.openDownloads()
            }
        }

        val browse = listOf(
            AllFuncItem("首页", MpIconKind.Grid) { leaveMe(); vm.showCoverWall() },
            AllFuncItem("播客库", MpIconKind.List) { leaveMe(); vm.selectLibraryView("grid") },
            AllFuncItem("发现", MpIconKind.Search) { leaveMe(); vm.openDiscover() },
            AllFuncItem("电台", MpIconKind.Radio) { leaveMe(); vm.openRadio() },
        )
        val listen = buildList {
            add(AllFuncItem("收件箱", MpIconKind.Info) { leaveMe(); vm.openInbox() })
            add(AllFuncItem("播放队列", MpIconKind.List) { leaveMe(); vm.openQueue() })
            add(AllFuncItem("收听历史", MpIconKind.Info) { leaveMe(); vm.openHistory() })
            add(AllFuncItem("收藏", MpIconKind.Star) { leaveMe(); vm.openFavorites() })
            add(AllFuncItem("书签", MpIconKind.Book) { leaveMe(); vm.openBookmarks() })
            add(AllFuncItem("笔记", MpIconKind.Info) { leaveMe(); vm.openNotes() })
            if (vm.moduleStats) add(AllFuncItem("统计与回顾", MpIconKind.Chart) { leaveMe(); vm.openStats() })
            add(AllFuncItem("摘录与笔记", MpIconKind.Book) { leaveMe(); vm.openExcerpts() })
        }
        val tools = listOf(
            AllFuncItem("本地文件", MpIconKind.Folder) { leaveMe(); vm.openLocalFiles() },
            AllFuncItem("下载管理", MpIconKind.Download) { leaveMe(); vm.openDownloads() },
            AllFuncItem("收听模式", MpIconKind.Play) { leaveMe(); vm.openListening() },
            AllFuncItem("设置", MpIconKind.Sliders) { leaveMe(); vm.openSettings() },
        )
        val nowPlaying = buildList {
            add(AllFuncItem("播放页", MpIconKind.Play) {
                leaveMe()
                if (current != null) vm.openPlayer() else vm.toast("当前没有正在播放的单集")
            })
            add(AllFuncItem("阅读页", MpIconKind.Book) {
                leaveMe()
                if (current != null) vm.openReader(current.id) else vm.toast("当前没有正在播放的单集")
            })
            add(AllFuncItem("笔记", MpIconKind.Info) { leaveMe(); vm.openNotes() })
            add(AllFuncItem("分享当前单集", MpIconKind.Share) {
                if (current != null) {
                    leaveMe()
                    vm.openEpisodeShare(current.id)
                } else {
                    vm.toast("当前没有正在播放的单集")
                }
            })
            add(AllFuncItem("视频播放", MpIconKind.Play) {
                leaveMe()
                if (current != null) vm.openVideo(current.id) else vm.toast("当前没有正在播放的单集")
            })
        }
        val settings = listOf(
            Triple("play", "播放", MpIconKind.Play),
            Triple("reader", "文字稿与字幕", MpIconKind.Book),
            Triple("theme", "外观", MpIconKind.Sliders),
            Triple("modules", "模块开关", MpIconKind.Grid),
            Triple("models", "本地模型", MpIconKind.Download),
            Triple("auto", "自动刷新", MpIconKind.Refresh),
            Triple("subs", "订阅与 RSS", MpIconKind.Plus),
            Triple("study", "AI 接口", MpIconKind.Sliders),
            Triple("plugin", "插件", MpIconKind.Plug),
            Triple("data", "数据管理", MpIconKind.Folder),
            Triple("about", "关于", MpIconKind.Info),
        )
        val settingItems = settings.map { (key, label, icon) ->
            AllFuncItem(label, icon) { onOpenSettingsPane(key) }
        }

        AllFuncGroup("浏览", browse)
        AllFuncGroup("收听", listen)
        AllFuncGroup("资料与工具", tools)
        AllFuncGroup("正在播放", nowPlaying)
        AllFuncGroup("设置", settingItems)
        val plugins = buildList {
            add(AllFuncItem("内置插件", MpIconKind.Plug) { onOpenSettingsPane("plugin") })
            if (vm.pluginCardsEnabled) add(AllFuncItem("学习卡片页", MpIconKind.Book) { leaveMe(); vm.openPluginCards() })
        }
        AllFuncGroup("插件", plugins)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Tokens.A14)
                .cleanClick {
                    leaveMe()
                    vm.openLibraryAddSheet()
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text("＋ 添加 RSS", color = Tokens.T1, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
    }
}

private data class AllFuncItem(val label: String, val icon: MpIconKind, val onClick: () -> Unit)

@Composable
private fun AllFuncGroup(title: String, items: List<AllFuncItem>) {
    SectionLabel(title)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.chunked(4).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { item ->
                    AllFuncCell(item, Modifier.weight(1f))
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun AllFuncCell(item: AllFuncItem, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .height(62.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Tokens.A10)
            .border(0.8.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
            .cleanClick { item.onClick() }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        MpIcon(item.icon, Modifier.size(18.dp), Tokens.Accent)
        Text(
            text = item.label,
            color = Tokens.T1,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AllFuncPill(label: String, icon: MpIconKind, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(21.dp))
            .background(Tokens.A10)
            .border(0.8.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(21.dp))
            .cleanClick(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        MpIcon(icon, Modifier.size(14.dp), Tokens.Accent)
        Spacer(Modifier.width(5.dp))
        Text(text = label, color = Tokens.T1, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MeSectionCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Tokens.A10)
            .border(0.8.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp)),
    ) {
        Text(
            text = title,
            color = Tokens.T3,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
            modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 4.dp),
        )
        content()
    }
}

@Composable
private fun MeLibraryRow(icon: MpIconKind, label: String, count: Int? = null, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MpIcon(icon, Modifier.size(17.dp), Tokens.T1)
        Text(label, color = Tokens.T1, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (count != null) Text("$count", color = Tokens.T3, fontSize = 12.sp)
        MpIcon(MpIconKind.Back, Modifier.size(14.dp).rotateChevron(), Tokens.T3)
    }
}

@Composable
private fun MeQuickLink(
    label: String,
    icon: MpIconKind,
    modifier: Modifier = Modifier,
    badge: String? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .cleanClick(onClick = onClick)
                .clip(shape)
                .background(Tokens.A10)
                .border(0.8.dp, Color.White.copy(alpha = 0.10f), shape)
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            MpIcon(icon, Modifier.size(19.dp), Tokens.T1)
            Text(label, color = Tokens.T1, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (!badge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 8.dp)
                    .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Tokens.Accent)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(badge, color = Color(0xFF08110F), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun MeMonthCard(overview: ListenOverview) {
    val totalMinutes = (overview.monthTotalMs / 60_000.0).roundToInt().toLong().coerceAtLeast(0L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    val maxMs = overview.weekBars.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L
    Column(
        modifier = Modifier
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Tokens.A10)
            .border(0.8.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) {
        Text(
            text = "本月收听",
            color = Tokens.T2,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.padding(top = 6.dp),
        ) {
            Text("$hours", color = Tokens.T1, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
            Text("小时", color = Tokens.T2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 2.dp, end = 8.dp, bottom = 4.dp))
            Text("$minutes", color = Tokens.T1, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
            Text("分", color = Tokens.T2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 2.dp, bottom = 4.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            overview.weekBars.forEach { bar ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.height(34.dp), contentAlignment = Alignment.BottomCenter) {
                        val h = if (bar.totalMs <= 0L) 3.dp else (6f + (bar.totalMs.toFloat() / maxMs) * 28f).dp
                        Box(
                            Modifier
                                .width(16.dp)
                                .height(h)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (bar.on) Tokens.T1 else Color.White.copy(alpha = 0.22f))
                        )
                    }
                    Text(
                        text = bar.label,
                        color = if (bar.today) Tokens.T2 else Tokens.T3,
                        fontSize = 10.sp,
                        fontWeight = if (bar.today) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MonthStatCell("${overview.monthFinished}", "听完的集", Modifier.weight(1f))
            MonthStatCell("${overview.streakDays}", "连续天数", Modifier.weight(1f))
            MonthStatCell("${overview.monthRead}", "读过文字稿", Modifier.weight(1f))
        }
    }
}

@Composable
private fun MonthStatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = Tokens.T1, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text(label, color = Tokens.T2, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun StatCell(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = Tokens.T1, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        Text(label, color = Tokens.T2, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = Tokens.T3,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.4.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
    )
}

@Composable
private fun MeEpisodeRow(vm: AppViewModel, ep: Episode, onClick: () -> Unit) {
    val show = vm.show(ep.showId) ?: return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(10.dp), 17.sp)
        Column(Modifier.weight(1f)) {
            Text(
                text = ep.title,
                color = Tokens.T1,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 19.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${show.name} · ${ep.dateLabel} · ${formatDurationLabel(ep.durationSec)}",
                color = Tokens.T3,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        MpIcon(MpIconKind.Back, Modifier.size(16.dp).rotateChevron(), Tokens.T3)
    }
}

@Composable
private fun MeShowRow(vm: AppViewModel, show: Show, onClick: () -> Unit) {
    val subscribed = vm.isSubscribed(show.id)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(10.dp), 17.sp)
        Column(Modifier.weight(1f)) {
            Text(
                text = show.name,
                color = Tokens.T1,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${show.host} · ${show.freq}",
                color = Tokens.T3,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        PrimaryPill(
            text = if (subscribed) "已订阅" else "订阅",
            onClick = { vm.toggleSubscription(show.id) },
            primary = false,
            height = 30.dp,
            fontSize = 12.sp,
        )
    }
}
