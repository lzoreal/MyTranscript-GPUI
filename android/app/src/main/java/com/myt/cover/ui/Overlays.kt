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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.myt.cover.AppViewModel
import com.myt.cover.feature.ui.liquidGlassSurface
import com.myt.cover.SLEEP_OPTIONS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.myt.cover.model.Episode
import com.myt.cover.model.Screen
import com.myt.cover.model.Show
import com.myt.cover.playback.ListenOverview
import com.myt.cover.data.OnlinePodcastHit
import com.myt.cover.data.RadioStation

private data class DockTab(val id: String, val label: String, val icon: MpIconKind)

private val DOCK_TABS = listOf(
    DockTab("wall", "播客", MpIconKind.Grid),
    DockTab("radio", "电台", MpIconKind.Radio),
    DockTab("search", "搜索", MpIconKind.Search),
)

// 底栏与浮层材质统一走 feature.ui.liquidGlassSurface（白 10% + 上沿 bevel），不再保留深色实底笔刷。
private val SearchInputTextStyle = TextStyle(color = Tokens.T1, fontSize = 14.sp)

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
                .padding(start = 14.dp, end = 14.dp, bottom = 16.dp, top = 8.dp),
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
                            iconSize = 22.dp,
                            tint = Tokens.Accent,
                            glass = true,
                            heavyGlass = true,
                            sampleBackdrop = !searchOpen,
                        )
                        DockPill(
                            vm = vm,
                            expanded = false,
                            sampleBackdrop = !searchOpen,
                            modifier = Modifier.weight(1f),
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
                            iconSize = 22.dp,
                            glass = true,
                            heavyGlass = true,
                            sampleBackdrop = !searchOpen,
                        )
                    }
                } else {
                    Column(Modifier.fillMaxWidth()) {
                        DockPill(
                            vm = vm,
                            expanded = true,
                            sampleBackdrop = !searchOpen,
                            modifier = Modifier.fillMaxWidth(),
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
    val glassQuality = resolveGlassQuality(LocalGlassQuality.current)
    Row(
        modifier = modifier
            .clip(shape)
            .then(
                if (glassQuality == GlassQuality.OFF) {
                    Modifier.background(Color(0xB8121418))
                } else {
                    Modifier.liquidGlassSurface(
                        cornerRadius = 20.dp,
                        fill = Color.White.copy(alpha = 0.10f),
                        bevelAlpha = 0.22f,
                        quality = glassQuality,
                    )
                }
            )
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
            } else if (live != null) {
                StationArt(live, 40)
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
    sampleBackdrop: Boolean = true,
    modifier: Modifier = Modifier,
    onOpenPlayer: () -> Unit,
    onLongClick: () -> Unit,
) {
    val ep = vm.currentEpisode()
    val live = vm.liveStation()
    val show = ep?.let { vm.show(it.showId) }
    val radioNow = live?.let { vm.radioNowPlayingFor(it) }
    val radioArt = rememberRadioArtwork(radioNow?.coverUrl?.takeIf { it.isNotBlank() } ?: live?.favicon)
    // 只把播放/暂停布尔派生给底栏主体；进度分数每 tick 变化，交给 DockProgressBar 单独订阅。
    val playing by remember(vm, live?.id, ep?.id) {
        derivedStateOf {
            val state = vm.playbackState
            if (live != null) state.isPlaying else state.currentMediaId == ep?.id && state.isPlaying
        }
    }
    val shape = RoundedCornerShape(999.dp)
    val glassQuality = LocalGlassQuality.current
    val effectiveGlass = resolveGlassQuality(glassQuality)
    val backdropHost = LocalGlassBackdrop.current
    var rootPos by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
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
            .shadow(18.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .then(
                if (effectiveGlass != GlassQuality.OFF && backdropHost != null && sampleBackdrop) {
                    Modifier.onGloballyPositioned { rootPos = it.positionInRoot() }
                } else {
                    Modifier
                }
            )
            .clip(shape)
            // 对齐原型 .dockpill：白 10% 底 + 上沿 22% bevel + elev-3 投影，
            // 后景采样根页面录制层做真实 blur(26px) saturate(180%)。
            .then(
                if (effectiveGlass != GlassQuality.OFF && backdropHost != null && sampleBackdrop) {
                    val high = effectiveGlass == GlassQuality.HIGH
                    Modifier.liquidGlassBackdrop(
                        host = backdropHost,
                        positionInRoot = { rootPos },
                        blurRadius = if (high) 13.dp else 9.dp,
                        cornerRadius = 999.dp,
                        circle = true,
                        refraction = 0.dp,
                        saturation = if (high) 1.8f else 1.4f,
                        quality = glassQuality,
                    )
                } else {
                    Modifier
                }
            )
            .then(
                if (effectiveGlass == GlassQuality.OFF) {
                    Modifier.background(Color(0xB8121418))
                } else {
                    Modifier.liquidGlassSurface(
                        circle = true,
                        fill = Color.White.copy(alpha = 0.10f),
                        bevelAlpha = 0.22f,
                        press = dockPress,
                        quality = glassQuality,
                    )
                }
            )
            .semantics { contentDescription = "展开播放控制" },
    ) {
        // 收起态：胶囊总高 50dp（6 + 38 + 6），与两侧 50dp 圆钮顶底对齐；
        // 进度条改为贴底 2.5dp 细线（左 14 / 右 46，底部 5dp），不再占用纵向高度。
        Box {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (expanded) 44.dp else 38.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (expanded) 10.dp else 8.dp),
                ) {
                    Box(contentAlignment = Alignment.BottomEnd) {
                        val artSize = if (expanded) 44.dp else 38.dp
                        if (show != null && live == null) {
                            CoverImage(
                                show = show,
                                modifier = Modifier.size(artSize),
                                shape = CircleShape,
                                monoSize = if (expanded) 16.sp else 13.sp,
                            )
                        } else if (radioArt != null) {
                            Image(
                                bitmap = radioArt,
                                contentDescription = radioNow?.title ?: live?.name.orEmpty(),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(artSize).clip(CircleShape),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(artSize)
                                    .clip(CircleShape)
                                    .background(Tokens.A14),
                                contentAlignment = Alignment.Center,
                            ) {
                                MpIcon(MpIconKind.Radio, Modifier.size(if (expanded) 20.dp else 18.dp), Tokens.Accent)
                            }
                        }
                        if (live != null) {
                            // 直播红点挂在封面右下角，不再单开一行 LIVE 把胶囊撑高。
                            Box(
                                modifier = Modifier
                                    .offset(x = 1.dp, y = 1.dp)
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(Tokens.Live)
                                    .border(2.dp, Color(0xFF0B1219), CircleShape),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .then(if (expanded) Modifier else Modifier.padding(bottom = 3.dp)),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = if (live != null) live.name else ep?.title.orEmpty(),
                            color = Tokens.T1,
                            fontSize = if (expanded) 14.sp else 13.sp,
                            lineHeight = if (expanded) 17.sp else 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // 收起态也保留副题：节目名（或电台正在播的曲目），层级交给 10.5sp T3。
                        val subtitle = if (live != null) {
                            val now = radioNow
                            if (now != null) {
                                now.title + if (now.artist.isNotBlank()) " - ${now.artist}" else ""
                            } else {
                                "正在直播 · " + listOf(live.country, live.tags).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "网络电台" }
                            }
                        } else {
                            show?.name.orEmpty()
                        }
                        Text(
                            text = subtitle,
                            color = if (live != null) Tokens.Accent else Tokens.T3,
                            fontSize = if (expanded) 12.sp else 10.5.sp,
                            lineHeight = if (expanded) 15.sp else 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(if (expanded) 38.dp else 34.dp)
                            .then(
                                if (expanded) Modifier else Modifier.background(
                                    Color.White.copy(alpha = 0.10f),
                                    CircleShape,
                                )
                            )
                            .cleanClick { vm.togglePlay() }
                            .clip(CircleShape)
                            .semantics { contentDescription = if (playing) "暂停" else "播放" },
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(
                            kind = if (playing) MpIconKind.Pause else MpIconKind.Play,
                            modifier = Modifier.size(if (expanded) 20.dp else 18.dp),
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
                if (expanded) {
                    if (live != null) {
                        Row(
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp, bottom = 2.dp),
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
                        DockProgressBar(
                            vm,
                            ep,
                            Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp).fillMaxWidth(),
                        )
                    }
                }
            }
            if (!expanded && live == null) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .padding(start = 14.dp, end = 46.dp, bottom = 5.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    DockProgressBar(vm, ep, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** 底栏进度条单独订阅 tick，避免封面/标题/按钮随 500ms 重组。 */
@Composable
private fun DockProgressBar(vm: AppViewModel, ep: Episode?, modifier: Modifier = Modifier) {
    val fraction = (ep?.let { vm.progressFraction(it) } ?: 0f).coerceIn(0f, 1f)
    val progress = remember(ep?.id) { Animatable(fraction) }
    val motionOn = Motion.enabled()
    LaunchedEffect(ep?.id, fraction) {
        if (motionOn) {
            progress.animateTo(fraction, tween(durationMillis = 480, easing = LinearEasing))
        } else {
            progress.snapTo(fraction)
        }
    }
    Box(
        modifier = modifier
            .height(2.5.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Tokens.A22),
    ) {
        // 进度值在绘制层读取，只重绘这条 2.5dp 填充，不重组底栏。
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = progress.value
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }
                .background(Tokens.Accent)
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
            .shadow(16.dp, barShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(barShape)
            // 对齐原型 .mobile-bottom：rgba(0,0,0,.36) + blur26 sat180 + radius 20；关闭档用实底兜底。
            .then(
                if (resolveGlassQuality(LocalGlassQuality.current) == GlassQuality.OFF) {
                    Modifier.background(Color(0xB8121418))
                } else {
                    Modifier.liquidGlassSurface(
                        cornerRadius = 20.dp,
                        fill = Color(0x5C000000),
                        bevelAlpha = 0.0f,
                        quality = LocalGlassQuality.current,
                    )
                }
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
                    .clip(RoundedCornerShape(16.dp))
                    // 对齐原型 .tab-pill：rgba(0,0,0,.38)，选中文字用 accent 薄荷绿。
                    .background(Color(0x61000000)),
            )
            Row(Modifier.fillMaxSize()) {
                DOCK_TABS.forEach { tab ->
                    val on = tab.id == active
                    val tint by animateColorAsState(
                        targetValue = if (on) Tokens.Accent else Tokens.T2,
                        animationSpec = tween(Motion.FAST, easing = Motion.Std),
                        label = "dockTabTint",
                    )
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
// 只保留真实可过滤的范围；此前「文字稿 / 文字稿库」没有对应索引，选中必然空结果，已移除假范围。
private val SEARCH_TABS = listOf(
    "all" to "全部",
    "podcasts" to "节目",
    "episodes" to "单集",
    "radio" to "电台",
    "online" to "在线",
)
private const val SEARCH_ONLINE_DEBOUNCE_MS = 420L
private val SEARCH_TRIES = listOf("剧本", "排练", "地铁图", "记忆", "算法")
private const val SEARCH_DEBOUNCE_MS = 120L
private const val SEARCH_EPISODE_LIMIT = 40
private const val SEARCH_RADIO_LIMIT = 40

private data class SearchHits(
    val shows: List<Show> = emptyList(),
    val episodes: List<Episode> = emptyList(),
    val stations: List<RadioStation> = emptyList(),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchOverlay(vm: AppViewModel, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf("all") }
    // 在线目录检索与本地检索合并：输入停顿 420ms 自动请求，点「搜索」/回车/最近词立即请求。
    var onlineImmediate by remember { mutableStateOf(false) }
    var onlineTrigger by remember { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    val q = query.trim()
    val searchTabs = SEARCH_TABS
    val recent = vm.recentSearches
    // 推荐词不再与最近搜索重复：重复项只占一屏高度，还让「最近」和「试试」看起来像两份同样的入口。
    val tries = remember(recent) { SEARCH_TRIES.filterNot { it in recent } }
    val feedKey = vm.externalFeedStates
    val dataKey = vm.data
    // 目录/订阅源快照在主线程廉价取得；真正扫描放 Default 线程并做 120ms 防抖，输入法连打不阻塞主线程。
    val showsSnapshot = vm.shows
    val episodesSnapshot = remember(dataKey, feedKey, showsSnapshot) {
        showsSnapshot.associate { s -> s.id to vm.episodesOf(s.id) }
    }
    val radioSnapshot = vm.radioStations
    val customRadioSnapshot = vm.radioCustomStations
    LaunchedEffect(q, onlineTrigger) {
        if (q.isNotEmpty()) {
            // 搜索电台前确保 38k 共享目录已加载；已加载/加载中时 loadRadio 直接返回。
            vm.loadRadio("all")
            if (!onlineImmediate) delay(SEARCH_ONLINE_DEBOUNCE_MS)
            onlineImmediate = false
            vm.searchOnline(q)
        }
    }
    var hits by remember { mutableStateOf(SearchHits()) }
    LaunchedEffect(
        dataKey, feedKey, q, showsSnapshot, episodesSnapshot,
        radioSnapshot, customRadioSnapshot,
    ) {
        if (q.isEmpty()) {
            hits = SearchHits()
            return@LaunchedEffect
        }
        delay(SEARCH_DEBOUNCE_MS)
        hits = withContext(Dispatchers.Default) {
            val showHits = showsSnapshot.filter {
                it.name.contains(q, true) || it.host.contains(q, true) || it.cat.contains(q, true)
            }
            val episodeHits = ArrayList<Episode>(SEARCH_EPISODE_LIMIT)
            outer@ for (s in showsSnapshot) {
                for (ep in episodesSnapshot[s.id].orEmpty()) {
                    if (ep.title.contains(q, true)) {
                        episodeHits.add(ep)
                        if (episodeHits.size >= SEARCH_EPISODE_LIMIT) break@outer
                    }
                }
            }
            val stationHits = ArrayList<RadioStation>(SEARCH_RADIO_LIMIT)
            val needle = q.lowercase()
            val combined = ArrayList<RadioStation>(customRadioSnapshot.size + radioSnapshot.size)
            combined.addAll(customRadioSnapshot)
            combined.addAll(radioSnapshot)
            for (s in combined) {
                if (stationHits.size >= SEARCH_RADIO_LIMIT) break
                val hay = "${s.name} ${s.tags} ${s.country} ${s.city}".lowercase()
                if (hay.contains(needle)) stationHits.add(s)
            }
            SearchHits(showHits, episodeHits, stationHits)
        }
    }
    val showHits = hits.shows
    val episodeHits = hits.episodes
    val stationHits = hits.stations
    val showsVisible = if (scope == "all" || scope == "podcasts") showHits else emptyList()
    val episodesVisible = if (scope == "all" || scope == "episodes") episodeHits else emptyList()
    val stationsVisible = if (scope == "all" || scope == "radio") stationHits else emptyList()
    val onlineMatch = q.isNotEmpty() && vm.onlineQuery.equals(q, ignoreCase = true)
    val onlineHits = if (onlineMatch) vm.onlineHits else emptyList()
    val onlineLoading = onlineMatch && vm.onlineLoading
    val onlineError = if (onlineMatch) vm.onlineError else null
    val onlinePending = q.isNotEmpty() && !onlineMatch
    val onlineWaiting = onlinePending || onlineLoading
    val onlineVisible = if (scope == "all" || scope == "online") onlineHits else emptyList()
    fun runSearch(term: String) {
        val t = term.trim()
        if (t.isEmpty()) return
        scope = "all"
        query = t
        vm.recordSearch(t)
        onlineImmediate = true
        onlineTrigger++
    }

    // 对齐桌面海报墙版检索台（pages/search/search_console.rs）：暗房/墨色底上直接落输入框、扁平文字 tab（2dp 激活下划线）、
    // 56dp 无卡片命中行（36dp 封面 + 13sp 标题 + 右侧 10.5sp 类型标签），不再用玻璃输入框 + chip 条 + 分组标题。
    InkCanvas {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircleButton(
                    icon = MpIconKind.Back,
                    contentDescription = "关闭搜索",
                    onClick = onClose,
                    size = 36.dp,
                    iconSize = 18.dp,
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(45.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color.White.copy(alpha = 0.045f))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(11.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MpIcon(MpIconKind.Search, Modifier.size(15.dp), Tokens.T3)
                    Spacer(Modifier.width(9.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text("搜索节目、单集、电台", color = Tokens.T3, fontSize = 14.sp)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = {
                                query = it
                                onlineImmediate = false
                            },
                            singleLine = true,
                            textStyle = SearchInputTextStyle,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { if (q.isNotEmpty()) runSearch(q) }),
                            cursorBrush = if (query.isEmpty()) SolidColor(Color.Transparent) else SolidColor(Tokens.Accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .semantics { contentDescription = "搜索节目、单集、电台" },
                        )
                    }
                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .iconDescription("清除搜索")
                                .cleanClick { query = "" }
                                .clip(CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T2)
                        }
                    }
                }
                PrimaryPill(
                    text = "搜索",
                    onClick = { if (q.isNotEmpty()) runSearch(q) },
                    enabled = q.isNotEmpty(),
                    height = 36.dp,
                    fontSize = 13.sp,
                )
            }
            // 扁平文字 tab + 2dp 激活下划线（桌面 poster 版同款），替代 chip 条。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                searchTabs.forEach { (key, label) ->
                    val on = scope == key
                    Column(
                        modifier = Modifier
                            .width(androidx.compose.foundation.layout.IntrinsicSize.Max)
                            .cleanClick { scope = key }
                            .padding(end = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = label,
                            color = if (on) Tokens.Accent else Tokens.T3,
                            fontSize = 13.sp,
                            fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Medium,
                            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (on) Tokens.Accent else Color.Transparent)
                        )
                    }
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 108.dp),
            ) {
                if (q.isEmpty()) {
                    item(key = "recent-label") { SearchSectionLabel("最近搜索") }
                    if (vm.recentSearches.isEmpty()) {
                        item(key = "recent-empty") {
                            Text(
                                text = "还没有搜索记录",
                                color = Tokens.T3,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            )
                        }
                    } else {
                        items(vm.recentSearches, key = { "recent:$it" }) { term ->
                            Box {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .cleanClick { runSearch(term) }
                                        .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    MpIcon(MpIconKind.Clock, Modifier.size(16.dp), Tokens.T3)
                                    Text(
                                        text = term,
                                        color = Tokens.T1,
                                        fontSize = 14.sp,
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
                                Box(
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(start = 44.dp, end = 18.dp)
                                        .height(0.75.dp)
                                        .background(Tokens.A06)
                                )
                            }
                        }
                    }
                    if (tries.isNotEmpty()) {
                        item(key = "tries-label") { SearchSectionLabel("试试搜索") }
                        item(key = "tries-chips") {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp)
                                    .padding(top = 2.dp, bottom = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.Top,
                            ) {
                                tries.forEach { term ->
                                    FilterChip(text = term, selected = false, height = 32.dp, onClick = { runSearch(term) })
                                }
                            }
                        }
                    }
                } else {
                    val localEmpty = showsVisible.isEmpty() && episodesVisible.isEmpty() && stationsVisible.isEmpty()
                    if (showsVisible.isNotEmpty()) {
                        items(showsVisible, key = { "show:${it.id}" }) { s ->
                            SearchShowRow(s) {
                                onClose()
                                vm.openShow(s.id)
                            }
                        }
                    }
                    if (episodesVisible.isNotEmpty()) {
                        items(episodesVisible, key = { "ep:${it.id}" }) { ep ->
                            SearchEpisodeRow(vm, ep) {
                                onClose()
                                vm.openEpisode(ep.id)
                            }
                        }
                    }
                    if (stationsVisible.isNotEmpty()) {
                        items(stationsVisible, key = { "radio:${it.id}" }) { s ->
                            SearchStationRow(s) {
                                onClose()
                                vm.playStation(s)
                            }
                        }
                    }
                    if (scope == "all" && onlineVisible.isNotEmpty()) {
                        item(key = "online-label") { SearchSectionLabel("在线节目") }
                    }
                    if (onlineWaiting && (scope == "online" || localEmpty)) {
                        item(key = "online-loading") { SearchStatusRow("正在检索在线目录「$q」…") }
                    } else if (onlineError != null && (scope == "online" || localEmpty)) {
                        item(key = "online-error") { SearchStatusRow("在线检索失败：$onlineError") }
                    }
                    items(onlineVisible, key = { "online:${it.feedUrl}" }) { hit ->
                        SearchOnlineRow(vm, hit)
                    }
                    val emptyLocalAndOnline = localEmpty && onlineVisible.isEmpty() && !onlineWaiting && onlineError == null
                    val emptyInScope = when (scope) {
                        "online" -> onlineVisible.isEmpty() && !onlineWaiting && onlineError == null
                        "all" -> emptyLocalAndOnline
                        else -> localEmpty
                    }
                    if (emptyInScope) {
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
        color = Color(0xFF8FA3B4),
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp,
        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 8.dp),
    )
}

/** 桌面 poster 检索台同款命中行：56dp 平铺、36dp 封面、13sp 标题、10.5sp 右侧类型标签、白 6% 细分割线。 */
@Composable
private fun SearchFlatRow(
    onClick: () -> Unit,
    tag: String,
    leading: @Composable () -> Unit,
    title: String,
    meta: String? = null,
    titleMaxLines: Int = 1,
    trailing: (@Composable () -> Unit)? = null,
) {
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .cleanClick(onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            leading()
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Tokens.T1,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 18.sp,
                    maxLines = titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!meta.isNullOrBlank()) {
                    Text(
                        text = meta,
                        color = Tokens.T3,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (trailing != null) {
                trailing()
            } else {
                Text(text = tag, color = Tokens.T3, fontSize = 10.5.sp)
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 66.dp, end = 18.dp)
                .height(0.75.dp)
                .background(Tokens.A06)
        )
    }
}

@Composable
private fun SearchStatusRow(text: String) {
    Text(
        text = text,
        color = Tokens.T3,
        fontSize = 12.sp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp),
    )
}

@Composable
private fun SearchOnlineArt(vm: AppViewModel, hit: OnlinePodcastHit) {
    val art by produceState<ImageBitmap?>(initialValue = null, key1 = hit.artworkUrl) {
        value = vm.chartArtwork(hit.artworkUrl)
    }
    Box(
        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)).background(Tokens.A10),
        contentAlignment = Alignment.Center,
    ) {
        val image = art
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = hit.name.take(2).uppercase(),
                color = Tokens.T2,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** 在线目录命中：与本地命中同规格 56dp 行，右侧操作改为订阅按钮。 */
@Composable
private fun SearchOnlineRow(vm: AppViewModel, hit: OnlinePodcastHit) {
    val subscribed = vm.isOnlineHitSubscribed(hit)
    val busy = vm.onlineSubscribingKey == hit.feedUrl
    SearchFlatRow(
        onClick = { if (!subscribed && !busy) vm.subscribeOnlineHit(hit) },
        tag = "在线",
        leading = { SearchOnlineArt(vm, hit) },
        title = hit.name,
        meta = hit.artist.takeIf { it.isNotBlank() }?.uppercase(),
        titleMaxLines = 2,
        trailing = {
            if (subscribed) {
                Text("已订阅", color = Tokens.T3, fontSize = 11.sp)
            } else {
                PrimaryPill(
                    text = if (busy) "订阅中" else "订阅",
                    onClick = { if (!busy) vm.subscribeOnlineHit(hit) },
                    enabled = !busy,
                    primary = false,
                    height = 30.dp,
                    fontSize = 11.5.sp,
                )
            }
        },
    )
}

@Composable
private fun SearchShowRow(show: Show, onClick: () -> Unit) {
    SearchFlatRow(
        onClick = onClick,
        tag = "节目",
        leading = { CoverImage(show, Modifier.size(36.dp), RoundedCornerShape(6.dp), 13.sp) },
        title = show.name,
        meta = "${show.host} · ${show.cat}",
    )
}

@Composable
private fun SearchEpisodeRow(vm: AppViewModel, ep: Episode, onClick: () -> Unit) {
    val show = vm.show(ep.showId) ?: return
    SearchFlatRow(
        onClick = onClick,
        tag = "单集",
        leading = { CoverImage(show, Modifier.size(36.dp), RoundedCornerShape(6.dp), 13.sp) },
        title = ep.title,
        meta = "${show.name} · ${ep.dateLabel} · ${formatDurationLabel(ep.durationSec)}",
        titleMaxLines = 2,
    )
}

@Composable
private fun SearchStationRow(station: RadioStation, onClick: () -> Unit) {
    val meta = listOf(station.country, station.city, station.tags)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
        .ifBlank { "网络电台" }
    SearchFlatRow(
        onClick = onClick,
        tag = "电台",
        leading = { StationArt(station, 36) },
        title = station.name,
        meta = meta,
    )
}

/** 复用返回箭头图标并旋转成右侧 ›。 */
fun Modifier.rotateChevron(): Modifier = this.then(Modifier.rotate(180f))

@Composable
fun MeScreen(vm: AppViewModel, onClose: () -> Unit, onOpenSettings: () -> Unit) {
    var showAllFunctions by remember { mutableStateOf(false) }
    val currentShow = vm.currentShow()
    val progressKey = vm.progressMapRevision
    val listenedCount = remember(vm.progress, progressKey) { vm.progress.count { it.value > 5_000L } }
    val feedKey = vm.externalFeedStates
    val dataKey = vm.data
    val overview = remember(vm.listenLog) { vm.listenOverview() }
    val inboxUnread = remember(dataKey, feedKey, vm.subscriptions, vm.inboxReadIds, vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly) {
        vm.inboxItems().count { it.first.id !in vm.inboxReadIds }
    }
    val historyCount = remember(vm.listenLog) { vm.listenHistory().size }
    BackHandler(enabled = !showAllFunctions, onBack = onClose)
    // M7：记住 Me 列表滚动位置，从子页返回时恢复原处。
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = vm.meScrollIndex,
        initialFirstVisibleItemScrollOffset = vm.meScrollOffset,
    )
    DisposableEffect(Unit) {
        onDispose { vm.saveMeScroll(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) }
    }
    fun badge(n: Int): String? = if (n > 0) (if (n > 99) "99+" else "$n") else null
    Box(Modifier.fillMaxSize()) {
        InkCanvas {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 108.dp),
            ) {
                item(key = "me-head") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "我的",
                                color = Tokens.T1,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        CircleButton(
                            icon = MpIconKind.Gear,
                            contentDescription = "设置",
                            onClick = onOpenSettings,
                            size = 38.dp,
                            iconSize = 19.dp,
                        )
                    }
                }
                item(key = "me-month") { MeMonthCard(overview) }
                item(key = "me-grid") {
                    val inboxSub = if (inboxUnread > 0) "$inboxUnread 条新动态" else "没有新动态"
                    val queueSub = if (vm.queueIds.isEmpty()) "队列为空" else "${vm.queueIds.size} 集待听"
                    val historySub = if (historyCount > 0) "共 $historyCount 条" else "暂无记录"
                    val downloadSub = if (vm.downloadedIds.isEmpty()) "暂无离线" else "${vm.downloadedIds.size} 集 · 已离线"
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MeQuickLink(
                                label = "收件箱",
                                sub = inboxSub,
                                icon = MpIconKind.Inbox,
                                badge = badge(inboxUnread),
                                modifier = Modifier.weight(1f),
                            ) { vm.openInbox() }
                            MeQuickLink(
                                label = "队列",
                                sub = queueSub,
                                icon = MpIconKind.List,
                                badge = badge(vm.queueIds.size),
                                modifier = Modifier.weight(1f),
                            ) { vm.openQueue() }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MeQuickLink(
                                label = "历史",
                                sub = historySub,
                                icon = MpIconKind.Clock,
                                badge = badge(historyCount),
                                modifier = Modifier.weight(1f),
                            ) { vm.openHistory() }
                            MeQuickLink(
                                label = "下载",
                                sub = downloadSub,
                                icon = MpIconKind.Download,
                                badge = badge(vm.downloadedIds.size),
                                modifier = Modifier.weight(1f),
                            ) { vm.openDownloads() }
                        }
                    }
                }
                item(key = "me-browse") {
                    MeSectionCard("浏览") {
                        MeLibraryRow(MpIconKind.Grid, "首页", divider = false) { vm.showCoverWall() }
                        MeLibraryRow(MpIconKind.List, "播客库") { vm.selectLibraryView("grid") }
                        MeLibraryRow(MpIconKind.Chart, "发现") { vm.openDiscover() }
                    }
                }
                item(key = "me-library") {
                    MeSectionCard("资料") {
                        MeLibraryRow(MpIconKind.Star, "收藏", vm.favorites.size, divider = false) {
                            vm.openFavorites()
                        }
                        MeLibraryRow(MpIconKind.Bookmark, "书签", vm.bookmarks.size) {
                            vm.openBookmarks()
                        }
                        MeLibraryRow(MpIconKind.Note, "笔记", vm.notes.size) {
                            vm.openNotes()
                        }
                    }
                }
                item(key = "me-stats") {
                    MeSectionCard("数据") {
                        MeLibraryRow(MpIconKind.Chart, "统计与回顾", divider = false) {
                            vm.openStats()
                        }
                    }
                }
                item(key = "me-tools") {
                    MeSectionCard("工具") {
                        MeLibraryRow(MpIconKind.Folder, "本地文件", divider = false) { vm.openLocalFiles() }
                        MeLibraryRow(MpIconKind.Speed, "收听模式") { vm.openListening() }
                    }
                }
                item(key = "me-app") {
                    MeSectionCard("应用") {
                        MeLibraryRow(MpIconKind.Palette, "主题外观", divider = false) {
                            vm.openSettingsPane("theme")
                        }
                        MeLibraryRow(MpIconKind.Gear, "设置") {
                            onOpenSettings()
                        }
                        MeLibraryRow(MpIconKind.More, "全部功能") { showAllFunctions = true }
                    }
                }
            }
        }
        if (showAllFunctions) {
            // M7：从「全部功能」跳转不关闭 Me 层——navigate() 会记录 reopenMeOnBack，子页返回回到 Me。
            AllFunctionsSheet(
                vm = vm,
                onDismiss = { showAllFunctions = false },
                onDismissForJump = { showAllFunctions = false },
            )
        }
    }
}

@Composable
private fun AllFunctionsSheet(
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onDismissForJump: () -> Unit,
) {
    val current = vm.currentEpisode()
    GlassSheet(title = "全部功能", onDismiss = onDismiss) {
        // L5：只保留「我的」没有的不常用入口（电台/摘录/卡片/插件/关于），不再重复收藏/书签/笔记/下载/统计/设置。
        SectionLabel("快捷")
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AllFuncPill("播放速度 ${formatSpeed(vm.speed)}", MpIconKind.Speed, Modifier.weight(1f)) {
                val opts = AppViewModel.SPEED_OPTIONS
                val next = opts[(opts.indexOfFirst { kotlin.math.abs(it - vm.speed) < 0.01f }.coerceAtLeast(0) + 1) % opts.size]
                vm.applySpeed(next)
                vm.toast("播放速度 ${formatSpeed(next)}")
            }
            AllFuncPill("分享当前单集", MpIconKind.Share, Modifier.weight(1f)) {
                if (current != null) {
                    onDismissForJump()
                    vm.openEpisodeShare(current.id)
                } else {
                    vm.toast("当前没有正在播放的单集")
                }
            }
            AllFuncPill("添加 RSS", MpIconKind.Plus, Modifier.weight(1f)) {
                onDismissForJump()
                vm.openLibraryAddSheet()
            }
        }

        val nowPlaying = buildList {
            add(AllFuncItem("播放页", MpIconKind.Play) {
                onDismissForJump()
                if (current != null) vm.openPlayer() else vm.toast("当前没有正在播放的单集")
            })
            add(AllFuncItem("阅读页", MpIconKind.Book) {
                onDismissForJump()
                if (current != null) vm.openReader(current.id) else vm.toast("当前没有正在播放的单集")
            })
            add(AllFuncItem("视频播放", MpIconKind.Play) {
                onDismissForJump()
                if (current != null) vm.openVideo(current.id) else vm.toast("当前没有正在播放的单集")
            })
        }
        val more = buildList {
            add(AllFuncItem("电台", MpIconKind.Radio) { onDismissForJump(); vm.openRadio() })
            add(AllFuncItem("摘录与笔记", MpIconKind.Quote) { onDismissForJump(); vm.openExcerpts() })
            if (vm.pluginCardsEnabled) {
                add(AllFuncItem("学习卡片页", MpIconKind.Book) { onDismissForJump(); vm.openPluginCards() })
            }
            add(AllFuncItem("内置插件", MpIconKind.Plug) { onDismissForJump(); vm.openSettingsPane("plugin") })
            add(AllFuncItem("关于与诊断", MpIconKind.Info) { onDismissForJump(); vm.openSettingsPane("about") })
        }

        AllFuncGroup("正在播放", nowPlaying)
        AllFuncGroup("更多", more)
        Spacer(Modifier.height(8.dp))
    }
}

private data class AllFuncItem(val label: String, val icon: MpIconKind, val onClick: () -> Unit)

@Composable
private fun AllFuncGroup(title: String, items: List<AllFuncItem>) {
    SectionLabel(title)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.Top,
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
            .surfaceCard(RoundedCornerShape(Radius.Control))
            .cleanClick { item.onClick() }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        MpIcon(item.icon, Modifier.size(18.dp), Tokens.Accent)
        Text(
            text = item.label,
            color = Tokens.T1,
            fontSize = 12.sp,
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
            .clip(RoundedCornerShape(Radius.Pill))
            .background(Tokens.Card)
            .border(0.75.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(Radius.Pill))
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

/** 样张 08：组标题在卡外（等宽大写感），14dp 圆角中性卡 + 0.75dp 细边；行高 54dp、icon 19 无底框、分割线缩进 46dp。 */
@Composable
private fun MeSectionCard(title: String, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 14.dp),
    ) {
        Text(
            text = title,
            color = Color(0xFF8FA3B4),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
            modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color.White.copy(alpha = 0.06f))
                .border(0.75.dp, Color.White.copy(alpha = 0.08f), shape),
            content = { content() },
        )
    }
}

@Composable
private fun MeLibraryRow(
    icon: MpIconKind,
    label: String,
    count: Int? = null,
    divider: Boolean = true,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (divider) {
            Box(
                Modifier
                    .padding(start = 46.dp)
                    .fillMaxWidth()
                    .height(0.75.dp)
                    .background(Color.White.copy(alpha = 0.09f))
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .cleanClick(pressScale = 0.99f, onClick = onClick)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                MpIcon(icon, Modifier.size(19.dp), Tokens.T2)
            }
            Text(
                text = label,
                color = Tokens.T1,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (count != null) {
                Text(
                    text = "$count",
                    color = Tokens.T3,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
            MpIcon(MpIconKind.Back, Modifier.size(14.dp).rotateChevron(), Tokens.T4)
        }
    }
}

/** 样张 08 额度卡：2×2 网格，38dp 熏染图标 + 标题/副题，右上角薄荷角标。 */
@Composable
private fun MeQuickLink(
    label: String,
    sub: String,
    icon: MpIconKind,
    modifier: Modifier = Modifier,
    badge: String? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color.White.copy(alpha = 0.06f))
                .border(0.75.dp, Color.White.copy(alpha = 0.08f), shape)
                .cleanClick(pressScale = 0.97f, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Tokens.Accent.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(icon, Modifier.size(20.dp), Tokens.Accent)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = label,
                    color = Tokens.T1,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = sub,
                    color = Tokens.T3,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp, end = 12.dp),
                )
            }
        }
        if (!badge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 9.dp, end = 9.dp)
                    .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Tokens.Accent)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = badge,
                    color = Color(0xFF05231C),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

/** 样张 08 月卡：Display 32 等宽数字 + 单位基线对齐 + 7 柱带基线/今天标 + 底部一行等宽摘要。 */
@Composable
private fun MeMonthCard(overview: ListenOverview) {
    val totalMinutes = (overview.monthTotalMs / 60_000.0).roundToInt().toLong().coerceAtLeast(0L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    val maxMs = overview.weekBars.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L
    val weekTotalMs = overview.weekBars.sumOf { it.totalMs }
    val weekHours = weekTotalMs / 3_600_000L
    val weekMinutes = ((weekTotalMs % 3_600_000L) / 60_000L).toInt()
    val weekText = if (weekHours > 0) "本周 ${weekHours} 时 ${weekMinutes} 分" else "本周 ${weekMinutes} 分"
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .padding(start = 18.dp, end = 18.dp, top = 6.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(0.75.dp, Color.White.copy(alpha = 0.08f), shape)
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = "本月收听",
                color = Tokens.T3,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                modifier = Modifier.padding(end = 6.dp, bottom = 2.dp),
            )
            Text(
                "$hours",
                color = Tokens.T1,
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
                lineHeight = 32.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                "小时",
                color = Tokens.T3,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 3.dp, end = 6.dp, bottom = 1.dp),
            )
            Text(
                "$minutes",
                color = Tokens.T1,
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
                lineHeight = 32.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                "分钟",
                color = Tokens.T3,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 3.dp, bottom = 1.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            overview.weekBars.forEach { bar ->
                val hot = bar.today
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.height(44.dp), contentAlignment = Alignment.BottomCenter) {
                        val frac = (bar.totalMs.toFloat() / maxMs).coerceIn(0f, 1f)
                        val h = if (bar.totalMs <= 0L) 4.dp else (8f + frac * 36f).dp
                        Box(
                            Modifier
                                .width(7.dp)
                                .height(h)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (hot) Tokens.Accent else Color.White.copy(alpha = 0.22f))
                        )
                    }
                    Text(
                        text = bar.label,
                        color = if (hot) Tokens.Accent else Tokens.T4,
                        fontSize = 10.sp,
                        lineHeight = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    )
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .height(0.75.dp)
                .background(Color.White.copy(alpha = 0.12f))
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            listOf(
                weekText,
                "听完 ${overview.monthFinished} 集",
                "连续 ${overview.streakDays} 天",
                "读过 ${overview.monthRead}",
            ).forEach { item ->
                Text(
                    text = item,
                    color = Tokens.T3,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    maxLines = 1,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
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


