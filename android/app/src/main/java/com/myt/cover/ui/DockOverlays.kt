package com.myt.cover.ui

import com.myt.cover.*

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
import com.myt.cover.feature.search.LocalSearchResult
import com.myt.cover.feature.search.SearchMatcher

private data class DockTab(val id: String, val label: String, val icon: MpIconKind)

private val DOCK_TABS = listOf(
    DockTab("wall", "播客", MpIconKind.Grid),
    DockTab("radio", "电台", MpIconKind.Radio),
    DockTab("search", "搜索", MpIconKind.Search),
)

// 底栏与浮层材质统一走 feature.ui.liquidGlassSurface（白 10% + 上沿 bevel），不再保留深色实底笔刷。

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
        // 底部承托暗纱：底栏/展开菜单下方的高亮封面与壁纸先压暗，
        // 白字/浅灰字在任意底色上都保持可读，同时让悬浮胶囊有落脚面。
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(if (expanded) 230.dp else 150.dp)
                .background(
                    Brush.verticalGradient(
                        0.00f to Color.Transparent,
                        0.45f to Tokens.Ink.copy(alpha = 0.58f),
                        1.00f to Tokens.Ink.copy(alpha = 0.88f),
                    )
                )
        )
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
    val shape = RoundedCornerShape(Radius.Card)
    val glassQuality = resolveGlassQuality(LocalGlassQuality.current)
    Row(
        modifier = modifier
            .clip(shape)
            .then(
                if (glassQuality == GlassQuality.OFF) {
                    Modifier.background(Tokens.GlassFallback)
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
                fontSize = TypeScale.Label,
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
                fontSize = TypeScale.Meta,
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
            fontSize = TypeScale.Meta,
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
    val shape = RoundedCornerShape(Radius.Pill)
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
                    Modifier.background(Tokens.GlassFallback)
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
                                monoSize = if (expanded) 16.sp else TypeScale.Caption,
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
                            fontSize = if (expanded) TypeScale.Label else TypeScale.Caption,
                            lineHeight = if (expanded) 17.sp else TypeScale.Subtitle,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // 收起态信息收敛：胶囊只留单行标题 + 进度细线；节目名/电台副标题放到展开三段或玩家页。
                        if (expanded) {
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
                                fontSize = TypeScale.Meta,
                                lineHeight = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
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
                            Text("LIVE", color = Tokens.T1, fontSize = TypeScale.Meta, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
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
    val barShape = RoundedCornerShape(Radius.Card)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .shadow(16.dp, barShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(barShape)
            // 对齐原型 .mobile-bottom：rgba(0,0,0,.36) + blur26 sat180 + radius 20；关闭档用实底兜底。
            .then(
                if (resolveGlassQuality(LocalGlassQuality.current) == GlassQuality.OFF) {
                    Modifier.background(Tokens.GlassFallback)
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
                            .clip(RoundedCornerShape(Radius.Control))
                            .semantics { selected = on },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        MpIcon(tab.icon, Modifier.size(22.dp), tint)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = tab.label,
                            color = tint,
                            fontSize = TypeScale.Meta,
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
                    fontSize = TypeScale.Meta,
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
            fontSize = TypeScale.Label,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                color = if (active) Tokens.Accent else Tokens.T3,
                fontSize = TypeScale.Meta,
                maxLines = 1,
            )
        }
    }
}
