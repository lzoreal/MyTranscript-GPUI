@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.myt.cover.ui

import com.myt.cover.*

import androidx.compose.ui.layout.positionInRoot

import androidx.compose.ui.layout.onGloballyPositioned

import com.myt.cover.feature.ui.liquidGlassBackdrop
import com.myt.cover.ui.motion.SHARED_COVER_PLAYER
import com.myt.cover.ui.motion.rememberSharedCoverBounds
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope

import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.ui.LocalGlassBackdrop
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.trackRootPosition
import com.myt.cover.feature.ui.resolveGlassQuality

import androidx.compose.foundation.interaction.PressInteraction

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.runtime.State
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.myt.cover.AppViewModel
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
    shared: SharedTransitionScope? = null,
    animatedScope: AnimatedVisibilityScope? = null,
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
    // 菜单进出场由 MutableTransitionState 驱动：退场期间 currentState 仍为 true，外屏障继续拦截点击。
    val menuState = remember { MutableTransitionState(false) }
    menuState.targetState = menu != null
    if (menu != null) {
        BackHandler { menu = null }
    }
    val menuKey = menu
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    // Motion 3.0 S6：折叠态与展开态共用同一个 DockPill 实例（同屏玻璃胶囊 shader ≤1）。
    // 两侧圆钮的宽度、缩放、透明度与承托暗纱高度都在 layout / 绘制阶段读进度 → 变形期间 0 重组。
    val expand = animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(durationMillis = Motion.BASE, easing = Motion.Decel),
        label = "dockExpand",
    )
    val scrimTop = animateDpAsState(
        targetValue = if (expanded) 230.dp else 150.dp,
        animationSpec = tween(durationMillis = Motion.BASE, easing = Motion.Decel),
        label = "dockScrimTop",
    )
    var lastMenuKey by remember { mutableStateOf("library") }
    LaunchedEffect(menuKey) { if (menuKey != null) lastMenuKey = menuKey }
    val menuOriginX = when (menuKey ?: lastMenuKey) {
        "library" -> 0.12f
        "search" -> 0.88f
        else -> 0.5f
    }
    val menuLiftPx = with(density) { 12.dp.roundToPx() }
    val menuExitLiftPx = with(density) { 8.dp.roundToPx() }

    Box(Modifier.fillMaxSize()) {
        // 底部承托暗纱：底栏/展开菜单下方的高亮封面与壁纸先压暗，
        // 白字/浅灰字在任意底色上都保持可读，同时让悬浮胶囊有落脚面。
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(230.dp)
                .drawBehind {
                    val h = scrimTop.value.toPx().coerceAtMost(size.height)
                    if (h <= 0f) return@drawBehind
                    // 渐变起止点直接落在容器坐标（size.height - h → size.height）：
                    // 不能把渐变塞进偏移子矩形，否则 shader 仍按 230dp 全高取色，上沿会从半暗起步形成硬边色块。
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.00f to Color.Transparent,
                            0.45f to Tokens.Ink.copy(alpha = 0.58f),
                            1.00f to Tokens.Ink.copy(alpha = 0.88f),
                            startY = size.height - h,
                            endY = size.height,
                        ),
                    )
                }
        )
        // 菜单外任意点击：只收起菜单并吞掉这一下（对齐原型 document capture 弹层语义）；
        // 退场动画期间屏障仍在，避免点进正在退场的菜单下方内容。
        if (!menuState.isIdle || menuState.targetState) {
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
                .padding(start = 14.dp, end = 14.dp, bottom = 16.dp, top = 8.dp)
                // 展开/收起时高度（胶囊生长 + tab 条出现）由弹簧平滑过渡；锚点贴底，向上生长。
                .animateContentSize(animationSpec = Motion.Spring.SettleSize),
        ) {
            AnimatedVisibility(
                visibleState = menuState,
                enter = fadeIn(tween(Motion.CONTROL, easing = Motion.Emphasized)) +
                    scaleIn(
                        animationSpec = tween(Motion.BASE, easing = Motion.Emphasized),
                        initialScale = 0.92f,
                        transformOrigin = TransformOrigin(menuOriginX, 1f),
                    ) +
                    slideInVertically(tween(Motion.BASE, easing = Motion.Emphasized)) { menuLiftPx },
                exit = fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                    scaleOut(
                        animationSpec = tween(Motion.EXIT, easing = Motion.Accel),
                        targetScale = 0.94f,
                        transformOrigin = TransformOrigin(menuOriginX, 1f),
                    ) +
                    slideOutVertically(tween(Motion.EXIT, easing = Motion.Accel)) { menuExitLiftPx },
            ) {
                Column(Modifier.fillMaxWidth()) {
                    AnimatedContent(
                        targetState = menuKey ?: lastMenuKey,
                        transitionSpec = {
                            fadeIn(tween(Motion.CONTROL, easing = Motion.Emphasized)) togetherWith
                                fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                        },
                        label = "dockMenuKey",
                    ) { k ->
                        DockMenu(
                            vm = vm,
                            key = k,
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
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .collapseWidth(50.dp, expand)
                        .graphicsLayer {
                            val p = expand.value.coerceIn(0f, 1f)
                            alpha = 1f - p
                            val s = 0.7f + 0.3f * (1f - p)
                            scaleX = s
                            scaleY = s
                        }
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
                }
                Box(Modifier.collapseWidth(10.dp, expand))
                DockPill(
                    vm = vm,
                    expanded = expanded,
                    sampleBackdrop = !searchOpen,
                    modifier = Modifier.weight(1f),
                    shared = shared,
                    animatedScope = animatedScope,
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
                Box(Modifier.collapseWidth(10.dp, expand))
                Box(
                    modifier = Modifier
                        .collapseWidth(50.dp, expand)
                        .graphicsLayer {
                            val p = expand.value.coerceIn(0f, 1f)
                            alpha = 1f - p
                            val s = 0.7f + 0.3f * (1f - p)
                            scaleX = s
                            scaleY = s
                        }
                ) {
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
            }
            // 展开态 tab 条：真实 AnimatedVisibility（旧实现 visible = true 永不播放）。
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                    slideInVertically(tween(Motion.BASE, easing = Motion.Decel)) { it / 3 } +
                    scaleIn(tween(Motion.BASE, easing = Motion.Decel), initialScale = 0.97f),
                exit = fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                    slideOutVertically(tween(Motion.EXIT, easing = Motion.Accel)) { it / 4 } +
                    scaleOut(tween(Motion.EXIT, easing = Motion.Accel), targetScale = 0.97f),
            ) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    DockTabBar(
                        active = activeTab,
                        sampleBackdrop = !searchOpen,
                        onTab = { id ->
                            if (menu != null) {
                                menu = null
                            } else {
                                haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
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

/**
 * 宽度随展开进度收缩的槽位：进度在 layout 阶段读取（只失效布局，不重组），
 * 让底栏收起/展开时两侧圆钮与间距连续收放，DockPill 宽度连续生长。
 */
private fun Modifier.collapseWidth(width: Dp, progress: State<Float>): Modifier = this.then(
    Modifier.layout { measurable, constraints ->
        val w = (width.toPx() * (1f - progress.value.coerceIn(0f, 1f)))
            .roundToInt()
            .coerceIn(0, constraints.maxWidth)
        val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
        layout(w, placeable.height) { placeable.place(0, 0) }
    }
)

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
    Column(modifier) {
    HostSlot("player.footer", Modifier.padding(bottom = 4.dp))
    Row(
        modifier = Modifier
            .clip(shape)
            .mtGlassSurface(
                quality = glassQuality,
                cornerRadius = Radius.Card,
                fill = Tokens.Glass,
                bevelAlpha = 0.22f,
            )
            .semantics { contentDescription = "迷你播放条" }
            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .cleanClick { vm.openPlayer() }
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
                    .clip(CircleShape)
                    .cleanClick { vm.togglePlay() }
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
}

@Composable
private fun MiniControl(kind: MpIconKind, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .cleanClick(onClick = onClick)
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
                .clip(RoundedCornerShape(Radius.Pill))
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
    shared: SharedTransitionScope? = null,
    animatedScope: AnimatedVisibilityScope? = null,
    onOpenPlayer: () -> Unit,
    onLongClick: () -> Unit,
) {
    val ep = vm.currentEpisode()
    val live = vm.liveStation()
    val show = ep?.let { vm.show(it.showId) }
    val coverBounds = if (show != null && live == null) {
        rememberSharedCoverBounds(shared, animatedScope, SHARED_COVER_PLAYER, show)
    } else {
        Modifier
    }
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
    // 按压进度走 interactions 流 + Animatable，直接以 State 交给 AGSL press uniform（按压 0 重组）。
    val dockPressAnim = remember { Animatable(0f) }
    val motionOn = Motion.enabled()
    LaunchedEffect(dockPressSource, motionOn) {
        if (!motionOn) {
            dockPressAnim.snapTo(0f)
            return@LaunchedEffect
        }
        dockPressSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> dockPressAnim.animateTo(1f, tween(Motion.FAST, easing = Motion.Std))
                is PressInteraction.Release, is PressInteraction.Cancel ->
                    dockPressAnim.animateTo(0f, tween(Motion.FAST, easing = Motion.Std))
            }
        }
    }
    val dockPress = remember(dockPressAnim) {
        object : State<Float> {
            override val value: Float get() = dockPressAnim.value
        }
    }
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
                    Modifier.trackRootPosition { rootPos = it }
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
            .mtGlassSurface(
                quality = glassQuality,
                cornerRadius = Radius.Pill,
                circle = true,
                fill = Tokens.Glass,
                bevelAlpha = 0.22f,
                press = dockPress,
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
                                modifier = Modifier.size(artSize).then(coverBounds),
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
                                    .border(2.dp, Tokens.LiveRing, CircleShape),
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
                            .clip(CircleShape)
                            .cleanClick { vm.togglePlay() }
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
                                .clip(CircleShape)
                                .cleanClick { vm.skipFromDock() }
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
            progress.animateTo(fraction, tween(durationMillis = Motion.SEEK, easing = Motion.Linear))
        } else {
            progress.snapTo(fraction)
        }
    }
    Box(
        modifier = modifier
            .height(2.5.dp)
            .clip(RoundedCornerShape(Radius.Pill))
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
    sampleBackdrop: Boolean,
    onTab: (String) -> Unit,
    onLongTab: (String) -> Unit,
) {
    var widthPx by remember { mutableIntStateOf(0) }
    val index = DOCK_TABS.indexOfFirst { it.id == active }.coerceAtLeast(0)
    // 激活指示器用 Motion.Spring.Snappy（ζ0.78/700）滑动，offset lambda 里读值 → 0 重组。
    val indicator = remember { Animatable(0f) }
    val motionOn = Motion.enabled()
    LaunchedEffect(index, widthPx, motionOn) {
        if (widthPx <= 0) return@LaunchedEffect
        val target = widthPx * index / DOCK_TABS.size.toFloat()
        if (motionOn) indicator.animateTo(target, Motion.Spring.Snappy) else indicator.snapTo(target)
    }
    val barShape = RoundedCornerShape(Radius.Card)
    val glassQuality = LocalGlassQuality.current
    val effectiveGlass = resolveGlassQuality(glassQuality)
    val backdropHost = LocalGlassBackdrop.current
    var rootPos by remember { mutableStateOf(Offset.Zero) }
    val glassOn = effectiveGlass != GlassQuality.OFF && backdropHost != null && sampleBackdrop
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .shadow(16.dp, barShape, ambientColor = Color.Black, spotColor = Color.Black)
            .then(
                if (glassOn) {
                    Modifier.trackRootPosition { rootPos = it }
                } else {
                    Modifier
                }
            )
            .clip(barShape)
            // 对齐原型 .mobile-bottom：rgba(0,0,0,.36) + blur26 sat180 + radius 20；
            // 必须采样根层做真实后景模糊，否则深纱叠在暗底上会变成一块死黑色块。
            .then(
                if (glassOn) {
                    val high = effectiveGlass == GlassQuality.HIGH
                    Modifier.liquidGlassBackdrop(
                        host = backdropHost,
                        positionInRoot = { rootPos },
                        blurRadius = if (high) 13.dp else 9.dp,
                        cornerRadius = Radius.Card,
                        circle = false,
                        refraction = 0.dp,
                        saturation = if (high) 1.8f else 1.4f,
                        quality = glassQuality,
                    )
                } else {
                    Modifier
                }
            )
            .mtGlassSurface(
                quality = glassQuality,
                cornerRadius = Radius.Card,
                fill = Tokens.DockGlassFill,
                bevelAlpha = 0.0f,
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
                    .offset { IntOffset(indicator.value.roundToInt(), 0) }
                    .clip(RoundedCornerShape(Radius.Control))
                    // 对齐原型 .tab-pill：rgba(0,0,0,.38)，选中文字用 accent 薄荷绿。
                    .background(Tokens.DockTabPill),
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
                            .clip(RoundedCornerShape(Radius.Control))
                            .cleanCombinedClick(
                                role = Role.Tab,
                                onClick = { onTab(tab.id) },
                                onLongClick = { onLongTab(tab.id) },
                            )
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
    // 进出场动画（淡入 + 由触发按钮向上的缩放原点 + 上浮）由 AppDock 的 AnimatedVisibility 统一驱动，
    // 退场与进场对称，不再用"仅进场"的 entered 状态。
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = alignment,
    ) {
        Column(
            modifier = Modifier
                .width(252.dp)
                .clip(RoundedCornerShape(Radius.Control))
                .background(Tokens.PanelRaised)
                .border(
                    0.8.dp,
                    Color.White.copy(alpha = 0.16f),
                    RoundedCornerShape(Radius.Control),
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
                    modifier = Modifier.size(28.dp).iconDescription("关闭").clip(CircleShape).cleanClick(onClick = onClose),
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
                    if (vm.moduleDiscover) {
                    DockMenuRow(index = rowIdx++, MpIconKind.Search, "发现") {
                        onClose()
                        vm.openDiscover()
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.Chart, "排行榜", "本站榜") {
                        onClose()
                        vm.openDiscover(chart = true)
                    }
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
                    if (targetEp != null && vm.moduleVideo) {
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
                        if (vm.moduleTranscript) {
                            DockMenuRow(index = rowIdx++,MpIconKind.Book, "看文字稿") {
                                onClose()
                                vm.openReader(ep.id)
                            }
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
                        if (vm.moduleVideo) {
                            DockMenuRow(index = rowIdx++,MpIconKind.Play, if (ep.hasVideo) "播放视频" else "视频单集") {
                                onClose()
                                vm.openVideo(ep.id)
                            }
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
                    if (vm.moduleDiscover) {
                    DockMenuRow(index = rowIdx++, MpIconKind.Search, "发现") {
                        onClose()
                        vm.openDiscover()
                    }
                    DockMenuRow(index = rowIdx++, MpIconKind.Chart, "排行榜", "本站榜") {
                        onClose()
                        vm.openDiscover(chart = true)
                    }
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
                    if (vm.moduleDiscover) {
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
    val rowEnter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        // 错峰交给 tween.delayMillis，去掉手写 delay 协程与 shown 状态写入。
        rowEnter.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = Motion.BASE,
                delayMillis = index.coerceAtMost(6) * 22,
                easing = Motion.Emphasized,
            ),
        )
    }
    val rowLift = with(LocalDensity.current) { 8.dp.toPx() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = rowEnter.value
                translationY = rowLift * (1f - rowEnter.value)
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
