@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.myt.cover.ui

import com.myt.cover.*

import com.myt.cover.feature.ui.LocalBackdropPause
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.resolveGlassQuality
import com.myt.cover.ui.motion.SHARED_COVER_SHOW
import com.myt.cover.ui.motion.rememberSharedCoverBounds
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.splineBasedDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.data.WallRules
import com.myt.cover.model.WallSegment
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 顶栏承托：不再对整条封面做离屏模糊（真机实测 P50 CPU 10→29ms+ 且白字压在彩色糊斑上），
// 改用纯色深纱渐变：标题/分段条落在确定的深底上，白字对比 ≥ 12:1。
private val WallOverlayFadeBrush = Brush.verticalGradient(
    0.00f to Tokens.WallScrimTop,
    0.64f to Tokens.WallScrimMid,
    1.00f to Color.Transparent,
)
private val WallHeroScrimBrush = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.84f),
    0.42f to Color.Black.copy(alpha = 0.28f),
    1f to Color.Black.copy(alpha = 0.78f),
)

internal val ROWS = arrayOf(
    intArrayOf(1, 1, 1, 1),
    intArrayOf(2, 1, 1),
    intArrayOf(1, 2, 1),
    intArrayOf(1, 1, 2),
    intArrayOf(1, 1, 1, 1),
    intArrayOf(2, 2),
    intArrayOf(1, 1, 2),
    intArrayOf(1, 2, 1),
    intArrayOf(1, 1, 1, 1),
    intArrayOf(2, 1, 1),
)
private const val HERO_R = 2
private const val HERO_K = 1

// 封面墙组合窗口按 4 格对齐：平移在窗口内时只改 graphicsLayer 的绘制平移，
// 不触发整面墙重组；跨出 4 格才换窗重建可见单元格。
private const val WINDOW_CELLS = 4

private fun mod(a: Int, n: Int): Int = ((a % n) + n) % n

// 每行实际格子数（把 2 格宽的块算作 1 格）：一行行累计后按节目池轮转，
// 让首屏 4 行内同一个节目不会重复出现；hero 固定占用 cell 8，卡组把当前节目放在该槽位。
private const val HERO_CELL_SLOT = 8

private fun cellsBeforeRow(r: Int): Int = WallRules.cellsBeforeRow(r)

private fun contentAt(deck: List<Show>, r: Int, b: Int, k: Int, rowLen: Int): Show {
    val n = deck.size
    val idx = mod(cellsBeforeRow(r) + b * rowLen + k, n)
    return deck[idx]
}

private fun cardOf(r: Int, b: Int, k: Int): Boolean = mod(r * 3 + b * 7 + k * 11, 5) == 0

@Composable
fun WallScreen(
    vm: AppViewModel,
    shared: SharedTransitionScope? = null,
    animatedScope: AnimatedVisibilityScope? = null,
) {
    if (vm.libraryView != "wall") {
        LibraryScreen(vm)
        return
    }
    val currentShow = vm.currentShow()
    val segment = vm.wallSegment
    TintBackground(show = currentShow) {
        if (segment == WallSegment.Shows) {
            Box(Modifier.fillMaxSize()) {
                WallContent(vm, shared = shared, animatedScope = animatedScope)
                WallHeader(vm = vm, overlay = true, modifier = Modifier.align(Alignment.TopCenter))
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                WallHeader(vm = vm, overlay = false)
                SegmentedContent(vm = vm, segment = segment, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun WallHeader(vm: AppViewModel, overlay: Boolean, modifier: Modifier = Modifier) {
    val segment = vm.wallSegment
    val unreadMap = remember(
        vm.data, vm.externalFeedStates, vm.subscriptions, vm.inboxReadIds,
        vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly,
    ) { vm.unreadByShow() }
    val unreadShows = unreadMap.size
    val segments = buildList {
        if (unreadShows > 0) add(WallSegment.New to "新 $unreadShows")
        add(WallSegment.Shows to "节目")
        add(WallSegment.Episodes to "单集")
        // 该分段展示「全部节目 · N 个」列表（含出版方/频率/分类），名称与之保持一致，不再叫「主播」。
        add(WallSegment.Hosts to "全部")
    }
    Box(modifier.fillMaxWidth()) {
        if (overlay) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(WallOverlayFadeBrush)
            )
        }
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = Space.M, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "播客",
                    color = Tokens.T1,
                    fontSize = TypeScale.DisplaySize,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = TypeScale.DisplayTracking,
                    lineHeight = 34.sp,
                    modifier = Modifier.weight(1f),
                )
                CircleButton(
                    icon = MpIconKind.Person,
                    contentDescription = "我的",
                    onClick = vm::openMe,
                    size = 38.dp,
                    iconSize = 19.dp,
                    glass = false,
                )
                Spacer(Modifier.width(8.dp))
                CircleButton(
                    icon = MpIconKind.Sliders,
                    contentDescription = "设置",
                    onClick = { vm.openSettings() },
                    size = 38.dp,
                    iconSize = 19.dp,
                    glass = false,
                )
            }
            val segShape = RoundedCornerShape(Radius.Control)
            Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp)
                    .fillMaxWidth()
                    // L1：分段行 44dp（单项命中区 ≥44dp），给下方「继续收听」留出不被遮住的顶部空间。
                    .height(44.dp)
                    .clip(segShape)
                    .background(Tokens.WallSegScrim)
                    .border(0.75.dp, Color.White.copy(alpha = 0.10f), segShape)
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                segments.forEach { (seg, label) ->
                    val on = seg == segment
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .popWhenSelected(on)
                            .clip(RoundedCornerShape(Radius.Chip))
                            .cleanClick { vm.selectWallSegment(seg) }
                            // 选中：纯白胶囊 + Ink 字（对比 >15:1）；未选：透明 + T2 字。
                            .background(if (on) Tokens.T1 else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (on) Tokens.Ink else Tokens.T2,
                            fontSize = TypeScale.Label,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WallContent(
    vm: AppViewModel,
    shared: SharedTransitionScope? = null,
    animatedScope: AnimatedVisibilityScope? = null,
) {
    val glassQuality = resolveGlassQuality(LocalGlassQuality.current)
    val shows = vm.shows
    val unreadMap = remember(
        vm.data, vm.externalFeedStates, vm.subscriptions, vm.inboxReadIds,
        vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly,
    ) { vm.unreadByShow() }
    val currentEp = vm.currentEpisode()
    val currentShow = currentEp?.let { vm.show(it.showId) }
    // 500ms tick 只驱动该派生值重算；结果未变时墙面可见卡片不重组。
    val playingShowId by remember(vm) {
        derivedStateOf {
            val state = vm.playbackState
            if (state.isPlaying) state.currentMediaId?.let { id -> vm.episode(id)?.showId } else null
        }
    }
    var showContinueSheet by remember { mutableStateOf(false) }
    val deck = remember(shows, currentShow?.id) {
        val heroId = currentShow?.id
        val heroShow = shows.firstOrNull { it.id == heroId }
        if (shows.isEmpty() || heroShow == null) {
            shows
        } else {
            val others = shows.filter { it.id != heroId }
            val heroSlot = HERO_CELL_SLOT % shows.size
            val ordered = ArrayList<Show>(shows.size)
            var oi = 0
            for (i in shows.indices) {
                ordered.add(if (i == heroSlot) heroShow else others[oi++])
            }
            ordered
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val density = LocalDensity.current
        // 双指捏合时临时预览档位，松手吸附到 8/6/5/4/3/2 栏并存偏好。
        var previewCols by remember { mutableStateOf<Int?>(null) }
        val activeCols = previewCols ?: vm.wallCols
        val gapPx = with(density) { 3.dp.toPx() }
        val cellPx = WallRules.cellPx(widthPx, gapPx, activeCols)
        val pitch = WallRules.pitchPx(widthPx, gapPx, activeCols)
        val cellDp = with(density) { cellPx.toDp() }
        val wallDensity = WallRules.densityForCell(cellDp.value)
        // 顶栏（状态栏 + 标题 / 副标题 / 分段条）高度动态计算，让 hero 刚好贴在分段条下方。
        val statusInsetPx = WindowInsets.statusBars.getTop(density).toFloat()
        val homeTopPx = statusInsetPx + with(density) { 115.dp.toPx() }
        val homeY = HERO_R * pitch - homeTopPx

        // 偏移必须是 State 对象而不是 `by` 解包变量：解包后在组合阶段读取，拖动每一帧
        // 都会让整个 WallContent 重组；而 graphicsLayer / offset lambda 只需要在绘制/
        // 布局阶段读 .value，才能保证平移时只有绘制层失效。
        // 偏移存进 ViewModel：从节目详情返回封面墙时保持原滚动位置（不再跳回顶部）。
        val offsetXState = vm.wallOffsetXState
        val offsetYState = vm.wallOffsetYState
        // 拖动/惯性期间挂起高成本的后景高斯模糊：玻璃片退化为静态半透明底，抬手静止后
        // 再恢复真实模糊。该状态只在 pointerInput 写入、在 graphicsLayer 里按绘制阶段读取，
        // 不参与 WallContent 组合，避免手势起止引发整面墙重组。
        val scrolling = remember { mutableStateOf(false) }
        val backdropPaused = LocalBackdropPause.current
        DisposableEffect(Unit) {
            onDispose {
                backdropPaused.value = false
            }
        }
        val scrollSeq = remember { mutableIntStateOf(0) }
        val gestureScope = rememberCoroutineScope()
        // Motion 3.0 S7：抬手惯性（splineBasedDecay 逐帧写偏移）、缩放档位落位（旧比例 → 1 或轻弹）、
        // 复位钮弹簧回位。三者共用串行取消：新触摸/复位/回顶会取消在跑的惯性。
        val motionOn = Motion.enabled()
        val flingDecay = remember(density) { splineBasedDecay<Float>(density) }
        val zoomSettle = remember { Animatable(1f) }
        val flingJob = remember { mutableStateOf<Job?>(null) }
        val zoomJob = remember { mutableStateOf<Job?>(null) }
        // 顶栏磨砂已移除：不再复制一层封面做离屏 RenderEffect 模糊（真机 P50 CPU 10→29ms+），
        // 改由 WallOverlayFadeBrush 的纯色深纱承托白字。
        // 底栏玻璃改由 AppDock 通过 LocalGlassBackdrop 直接采样根页面录制层做真实后景模糊，
        // 不再在墙面里重复绘制一份底栏离屏模糊贴片。
        var seenSignal by remember { mutableIntStateOf(vm.homeSignal) }
        val colsState = rememberUpdatedState(vm.wallCols)
        val homeYState = rememberUpdatedState(homeY)
        val widthState = rememberUpdatedState(widthPx)
        val gapState = rememberUpdatedState(gapPx)
        // 底栏磨砂：按底栏胶囊/圆按钮轮廓裁出真实的背景模糊，等价原型底栏的 backdrop-filter。

        LaunchedEffect(vm.homeSignal) {
            if (vm.homeSignal != seenSignal) {
                seenSignal = vm.homeSignal
                flingJob.value?.cancel()
                flingJob.value = null
                zoomJob.value?.cancel()
                zoomJob.value = null
                zoomSettle.snapTo(1f)
                offsetXState.floatValue = 0f
                offsetYState.floatValue = homeY
            }
        }

        // 平移时只让 graphicsLayer 读真实偏移（绘制阶段），组合阶段只在跨过一格时重算可见范围，
        // 避免每个触摸事件都重组整面墙。
        val bucketX by remember(pitch, homeY) {
            derivedStateOf { floor(offsetXState.floatValue / (pitch * WINDOW_CELLS)).toInt() * WINDOW_CELLS }
        }
        val bucketY by remember(pitch, homeY) {
            derivedStateOf { floor((wallOffsetY(offsetYState.floatValue, homeY)) / (pitch * WINDOW_CELLS)).toInt() * WINDOW_CELLS }
        }
        val heroW = 2 * cellPx + gapPx
        val heroH = cellPx
        val heroVisible by remember(pitch, cellPx, gapPx, widthPx, heightPx, currentEp, currentShow?.id, homeY) {
            derivedStateOf {
                val oxNow = offsetXState.floatValue
                val oyNow = wallOffsetY(offsetYState.floatValue, homeY)
                val hx = 1 * pitch - oxNow
                val hy = HERO_R * pitch - oyNow
                val vw = minOf(hx + heroW, widthPx) - maxOf(hx, 0f)
                val vh = minOf(hy + heroH, heightPx) - maxOf(hy, 0f)
                vw >= heroW * 0.5f && vh >= heroH * 0.5f
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(motionOn) {
                    awaitEachGesture {
                        // 注意：取消在跑惯性必须放在 awaitFirstDown 之后 —— 放在块首会让块在每次手势
                        // 结束回到循环顶部时立刻取消刚刚在抬手/点击里启动的惯性或复位动画。
                        awaitFirstDown(requireUnconsumed = false)
                        flingJob.value?.cancel()
                        flingJob.value = null
                        zoomJob.value?.cancel()
                        zoomJob.value = null
                        if (zoomSettle.value != 1f) {
                            zoomJob.value = gestureScope.launch {
                                zoomSettle.animateTo(1f, tween(Motion.FAST, easing = Motion.Decel))
                            }
                        }
                        val startCols = colsState.value
                        val tracker = VelocityTracker()
                        var zoom = 1f
                        var anchor = Offset(widthState.value / 2f, wallOffsetY(offsetYState.floatValue, homeYState.value))
                        var moved = false
                        val touchSlop = viewConfiguration.touchSlop
                        var panSlopPassed = false
                        var panAccum = Offset.Zero
                        do {
                            val event = awaitPointerEvent()
                            val zoomChange = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (centroid.x.isFinite() && centroid.y.isFinite()) {
                                anchor = centroid
                                tracker.addPosition(event.changes.first().uptimeMillis, centroid)
                            }
                            if (zoomChange != 1f) {
                                zoom = (zoom * zoomChange).coerceIn(0.3f, 3.5f)
                                val next = WallRules.nearestCols(startCols / zoom)
                                val prev = previewCols ?: colsState.value
                                if (next != prev) {
                                    previewCols = next
                                    if (motionOn) {
                                        // 缩放落位（S7）：栏位切换后新布局立即排版，用一次 200ms 的比例过渡
                                        // 吸收跳变。缩小方向 s0>1 放大绘制绝不露底；放大方向 s0<1 会露背景边，
                                        // 改为轻弹 1.025→1 的吸附强调。均不改变锚点换算（仍在抬手时做）。
                                        val width = widthState.value.coerceAtLeast(1f)
                                        val gap = gapState.value
                                        val s0 = WallRules.zoomSettleStartScale(
                                            WallRules.pitchPx(width, gap, prev),
                                            WallRules.pitchPx(width, gap, next),
                                        )
                                        zoomJob.value?.cancel()
                                        zoomJob.value = gestureScope.launch {
                                            if (WallRules.zoomSettleNeedsPop(s0)) {
                                                zoomSettle.snapTo(1.025f)
                                                zoomSettle.animateTo(1f, Motion.Spring.Snappy)
                                            } else if (s0 > 1.001f) {
                                                zoomSettle.snapTo(s0)
                                                zoomSettle.animateTo(1f, tween(Motion.SETTLE, easing = Motion.Decel))
                                            }
                                        }
                                    }
                                }
                            }
                            if (pan != Offset.Zero) {
                                val apply: Offset = if (panSlopPassed || zoomChange != 1f) {
                                    pan
                                } else {
                                    panAccum += pan
                                    if (panAccum.getDistance() > touchSlop) {
                                        panSlopPassed = true
                                        panAccum
                                    } else {
                                        Offset.Zero
                                    }
                                }
                                if (apply != Offset.Zero) {
                                    if (!scrolling.value) {
                                        scrolling.value = true
                                        // 拖动期间同时暂停底栏的真实背景采样与根层离屏录制。
                                        backdropPaused.value = true
                                        scrollSeq.intValue += 1
                                    }
                                    offsetXState.floatValue -= apply.x
                                    val curY = wallOffsetY(offsetYState.floatValue, homeYState.value)
                                    offsetYState.floatValue = curY - apply.y
                                    moved = true
                                }
                            }
                            // 触摸容差内不消费事件，保证瓦片按压/点击不被手指微抖打断；捏合缩放立即接管。
                            if (zoomChange != 1f || panSlopPassed) {
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        val chosen = previewCols
                        previewCols = null
                        val velocity = if (moved && chosen == null && motionOn) {
                            tracker.calculateVelocity()
                        } else {
                            androidx.compose.ui.unit.Velocity.Zero
                        }
                        val minFlingPx = with(density) { Motion.FLING_MIN_VELOCITY_DP.dp.toPx() }
                        if (chosen == null && WallRules.shouldFling(velocity.x, velocity.y, minFlingPx)) {
                            // 抬手惯性：splineBasedDecay 按真实抬手速度滑行，期间继续暂停玻璃后景采样。
                            val seq = scrollSeq.intValue
                            val startX = offsetXState.floatValue
                            val startY = wallOffsetY(offsetYState.floatValue, homeYState.value)
                            scrolling.value = true
                            backdropPaused.value = true
                            flingJob.value = gestureScope.launch {
                                flingWallOffsets(
                                    decay = flingDecay,
                                    startX = startX, startY = startY,
                                    velocityX = WallRules.offsetFlingVelocity(velocity.x),
                                    velocityY = WallRules.offsetFlingVelocity(velocity.y),
                                    writeX = { offsetXState.floatValue = it },
                                    writeY = { offsetYState.floatValue = it },
                                )
                                delay(Motion.REST_DELAY.toLong())
                                if (scrollSeq.intValue == seq) {
                                    scrolling.value = false
                                    backdropPaused.value = false
                                }
                            }
                        } else if (scrolling.value) {
                            val seq = scrollSeq.intValue
                            gestureScope.launch {
                                delay(Motion.REST_DELAY.toLong())
                                if (scrollSeq.intValue == seq) {
                                    scrolling.value = false
                                    backdropPaused.value = false
                                }
                            }
                        }
                        if (chosen != null && chosen != colsState.value) {
                            val width = widthState.value.coerceAtLeast(1f)
                            val gap = gapState.value
                            val oldPitch = WallRules.pitchPx(width, gap, colsState.value)
                            val newPitch = WallRules.pitchPx(width, gap, chosen)
                            val ax = anchor.x.coerceIn(0f, width)
                            val ay = anchor.y.coerceAtLeast(0f)
                            offsetXState.floatValue = WallRules.anchoredOffset(offsetXState.floatValue, oldPitch, newPitch, ax)
                            offsetYState.floatValue = WallRules.anchoredOffset(wallOffsetY(offsetYState.floatValue, homeYState.value), oldPitch, newPitch, ay)
                            vm.applyWallCols(chosen)
                        }
                    }
                }
        ) {
            val r0 = bucketY - 1
            val r1 = floor(((bucketY * pitch) + WINDOW_CELLS * pitch + heightPx) / pitch).toInt() + 1
            val c0 = bucketX - 1
            val c1 = floor(((bucketX * pitch) + WINDOW_CELLS * pitch + widthPx) / pitch).toInt() + 1
            val b0 = floor(c0.toDouble() / WallRules.BLOCK_COLS).toInt()
            val b1 = floor(c1.toDouble() / WallRules.BLOCK_COLS).toInt()
            // 单元格相对「当前格桶原点」静态定位，整面墙的实时平移只改这一层
            // 的 graphicsLayer translation（纯绘制阶段），逐帧不再触发几十个格子的布局/绘制节点更新。
            val baseX = bucketX * pitch
            val baseY = bucketY * pitch

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = baseX - offsetXState.floatValue
                        translationY = baseY - (wallOffsetY(offsetYState.floatValue, homeY))
                        // 缩放档位落位（S7）：栏位切换后从旧比例（或 1.025 轻弹）收敛回 1。
                        scaleX = zoomSettle.value
                        scaleY = zoomSettle.value
                    },
            ) {
            for (r in r0..r1) {
                val rowPattern = ROWS[mod(r, ROWS.size)]
                var offCols = 0
                for (k in rowPattern.indices) {
                    val sp = rowPattern[k]
                    val startOffset = offCols
                    offCols += sp
                    for (b in b0..b1) {
                        val col = b * WallRules.BLOCK_COLS + startOffset
                        if (col + sp - 1 < c0 || col > c1) continue
                        val hero = currentEp != null && currentShow != null && r == HERO_R && b == 0 && k == HERO_K
                        val show = if (hero) currentShow!! else {
                            if (deck.isEmpty()) continue
                            contentAt(deck, r, b, k, rowPattern.size)
                        }
                        val asCard = !hero && wallDensity != WallRules.Density.Tiny && cardOf(r, b, k)
                        val wPx = sp * cellPx + (sp - 1) * gapPx
                        val xPx = col * pitch - baseX
                        val yPx = r * pitch - baseY
                        val wDp = with(density) { wPx.toDp() }
                        val cellKey = "$r:$b:$k"
                        // 桶窗口按 4 格对齐避免频繁重组，但只真正组合/绘制视口附近（外扩约 1 格）的瓦片：
                        // 原先 4 格桶会在 4 栏手机上同时挂着 ~100 个瓦片，远超可见的 ~28 个。
                        val cellVisible by remember(
                            cellKey, col, r, pitch, wPx, widthPx, heightPx, homeY,
                        ) {
                            derivedStateOf {
                                val ox = offsetXState.floatValue
                                val oy = wallOffsetY(offsetYState.floatValue, homeY)
                                val margin = pitch
                                val left = col * pitch
                                val top = r * pitch
                                left + wPx > ox - margin && left < ox + widthPx + margin &&
                                    top + cellPx > oy - margin && top < oy + heightPx + margin
                            }
                        }

                        if (cellVisible) {
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(xPx.roundToInt(), yPx.roundToInt()) }
                                    .size(wDp, cellDp),
                            ) {
                                androidx.compose.runtime.key(cellKey) {
                                    when {
                                        hero && currentEp != null && currentShow != null -> {
                                            HeroCell(
                                                vm = vm,
                                                episode = currentEp,
                                                show = currentShow,
                                                compact = wallDensity == WallRules.Density.Tiny,
                                                onOpenContinue = { showContinueSheet = true },
                                            )
                                        }
                                        asCard -> WallCardCell(
                                            show = show,
                                            density = wallDensity,
                                            latestTitle = vm.episodesOf(show.id).firstOrNull()?.title,
                                            unread = unreadMap[show.id] ?: 0,
                                        ) { vm.openShow(show.id) }
                                        else -> WallCoverCell(
                                            show = show,
                                            span = sp,
                                            density = wallDensity,
                                            playing = playingShowId == show.id,
                                            unread = unreadMap[show.id] ?: 0,
                                            shared = shared,
                                            animatedScope = animatedScope,
                                        ) { vm.openShow(show.id) }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            }

            // hero 看不见时浮出的「继续收听」快捷复位（heroVisible 为派生布尔值，
            // 只有真正跨过一半可见阈值时才触发重组，普通平移不会刷新这里）
            if (currentEp != null && !heroVisible) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = if (vm.dockExpanded) 162.dp else 90.dp)
                        .cleanClick {
                            flingJob.value?.cancel()
                            flingJob.value = null
                            zoomJob.value?.cancel()
                            zoomJob.value = null
                            val fromX = offsetXState.floatValue
                            val fromY = wallOffsetY(offsetYState.floatValue, homeY)
                            if (!motionOn) {
                                offsetXState.floatValue = 0f
                                offsetYState.floatValue = homeY
                            } else {
                                // 复位钮弹簧回位（Motion.Spring.Settle ζ0.86/380），回位期间同样暂停后景采样。
                                scrollSeq.intValue += 1
                                val seq = scrollSeq.intValue
                                scrolling.value = true
                                backdropPaused.value = true
                                flingJob.value = gestureScope.launch {
                                    animateWallOffsets(
                                        fromX = fromX, fromY = fromY,
                                        toX = 0f, toY = homeY,
                                        spec = Motion.Spring.Settle,
                                        writeX = { offsetXState.floatValue = it },
                                        writeY = { offsetYState.floatValue = it },
                                    )
                                    delay(Motion.REST_DELAY.toLong())
                                    if (scrollSeq.intValue == seq) {
                                        scrolling.value = false
                                        backdropPaused.value = false
                                    }
                                }
                            }
                        }
                        .clip(RoundedCornerShape(Radius.Pill))
                        .mtGlassSurface(
                            quality = glassQuality,
                            cornerRadius = Radius.Pill,
                            fill = Tokens.Glass,
                            bevelAlpha = 0.22f,
                        )
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    MpIcon(MpIconKind.Refresh, Modifier.size(14.dp), Tokens.T1)
                    Text("继续收听", color = Tokens.T1, fontSize = TypeScale.Meta, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (showContinueSheet) {
            ContinueSheet(vm = vm, onDismiss = { showContinueSheet = false })
        }
    }
}

@Composable
private fun HeroCell(
    vm: AppViewModel,
    episode: Episode,
    show: Show,
    compact: Boolean = false,
    onOpenContinue: () -> Unit,
) {
    val shape = RoundedCornerShape(Radius.Tiny)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .iconDescription("继续收听 ${show.name}：${episode.title}")
            .cleanClick(pressScale = 0.985f) {
                // 点击时才读取播放态，组合阶段不订阅 tick。
                val state = vm.playbackState
                if (state.currentMediaId == episode.id) {
                    if (!state.isPlaying) vm.togglePlay()
                } else {
                    vm.playEpisode(episode)
                }
                vm.openPlayer()
            }
            .clip(shape)
    ) {
        CoverImage(
            show = show,
            modifier = Modifier.matchParentSize(),
            shape = shape,
            monoSize = 24.sp,
        )
        Box(
            Modifier
                .matchParentSize()
                .background(WallHeroScrimBrush)
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (compact) 6.dp else 10.dp,
                    top = if (compact) 5.dp else 6.dp,
                    // 右侧给 HeroPlayBadge（28dp + 10dp 外边距）让位，避免「继续收听」/节目标题/「全部 ›」撞上按钮。
                    end = if (compact) 5.dp else 38.dp,
                    bottom = if (compact) 5.dp else 7.dp,
                ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "继续收听",
                    color = Color.White,
                    fontSize = TypeScale.Meta,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.3.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.Pill))
                        // 亮黄封面上 0.18 白底只有 4.03:1，改半透明黑底承托白字。
                        .background(Color.Black.copy(alpha = 0.62f))
                        .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(Radius.Pill))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("全部 ›", color = Color.White, fontSize = TypeScale.Meta, fontWeight = FontWeight.Bold)
                }
            }
            if (compact) {
                Spacer(Modifier.weight(1f))
                HeroProgressRow(vm, episode)
            } else {
                Text(
                    text = episode.title,
                    color = Color.White,
                    fontSize = TypeScale.Meta,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 14.sp,
                    letterSpacing = (-0.2).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1f), 3f)),
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.weight(1f))
                HeroProgressRow(vm, episode)
            }
        }
        // 「全部 ›」视觉胶囊保持紧凑，命中区用独立 48dp 透明槽，不挤压 Tiny 档 Hero 的信息密度。
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = -(if (compact) 2.dp else 38.dp), y = 0.dp)
                .requiredSize(width = 48.dp, height = 64.dp)
                .iconDescription("继续收听列表")
                .cleanClick(onClick = onOpenContinue),
        )
        if (!compact) {
            HeroPlayBadge(vm, episode, Modifier.align(Alignment.CenterEnd))
        }
    }
}

/** Hero 进度/剩余时间只在该小组合体里订阅 500ms tick。 */
@Composable
private fun HeroProgressRow(vm: AppViewModel, episode: Episode) {
    val progress = vm.progressMs(episode)
    val duration = episode.durationSec * 1000L
    val fraction = if (duration > 0) (progress.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val remainText = when {
        duration <= 0L -> ""
        progress >= duration - 15_000L -> "已听完"
        progress <= 0L -> formatDurationLabel(episode.durationSec)
        else -> "剩 ${((duration - progress) / 60_000.0).roundToInt().coerceAtLeast(1)} 分钟"
    }
    ProgressRow(fraction, remainText)
}

@Composable
private fun HeroPlayBadge(vm: AppViewModel, episode: Episode, modifier: Modifier = Modifier) {
    val state = vm.playbackState
    val playingThis = state.isPlaying && state.currentMediaId == episode.id
    Box(
        modifier = modifier
            .padding(end = 10.dp)
            .size(28.dp)
            .clip(CircleShape)
            .background(if (playingThis) Tokens.Accent else Color.White.copy(alpha = 0.22f))
            .border(1.dp, if (playingThis) Tokens.Accent else Color.White.copy(alpha = 0.38f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(
            kind = if (playingThis) MpIconKind.Pause else MpIconKind.Play,
            modifier = Modifier.size(14.dp),
            tint = if (playingThis) Tokens.Ink else Color.White,
        )
    }
}

@Composable
private fun ProgressRow(fraction: Float, remainText: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .weight(1f)
                .height(3.dp)
                .clip(RoundedCornerShape(Radius.Pill))
                .background(Color.White.copy(alpha = 0.30f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .background(Color.White)
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = remainText,
            color = Color.White.copy(alpha = 0.88f),
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun WallCoverCell(
    show: Show,
    span: Int,
    density: WallRules.Density,
    playing: Boolean,
    unread: Int,
    shared: SharedTransitionScope? = null,
    animatedScope: AnimatedVisibilityScope? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Radius.Tiny)
    val coverBounds = rememberSharedCoverBounds(shared, animatedScope, SHARED_COVER_SHOW, show)
    val big = density == WallRules.Density.Big
    val monoSize = when (density) {
        WallRules.Density.Tiny -> if (span == 2) 24.sp else 20.sp
        WallRules.Density.Mid -> if (span == 2) 24.sp else 17.sp
        WallRules.Density.Big -> if (span == 2) 40.sp else 28.sp
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .cleanClick(pressScale = 0.985f, onClick = onClick)
    ) {
        CoverImage(
            show = show,
            modifier = Modifier.matchParentSize().then(coverBounds),
            shape = shape,
            monoSize = monoSize,
        )
        // tiny 档只留封面缩写大字（原型：48–64pt 装不下角标与文字，纯封面最干净）。
        if (unread > 0 && density != WallRules.Density.Tiny) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(if (big) 7.dp else 5.dp)
                    .defaultMinSize(minWidth = if (big) 24.dp else 20.dp, minHeight = if (big) 24.dp else 20.dp)
                    .clip(RoundedCornerShape(Radius.Chip))
                    .background(Tokens.BadgeScrim)
                    .padding(horizontal = if (big) 5.dp else 4.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = unread.toString(),
                    color = Color.White,
                    fontSize = TypeScale.Meta,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (playing && density != WallRules.Density.Tiny) {
            EqualizerBars(
                modifier = Modifier.align(Alignment.BottomEnd).padding(if (big) 9.dp else 7.dp),
                tint = Tokens.Accent,
                barHeight = if (big) 16.dp else 12.dp,
            )
        }
    }
}

@Composable
private fun WallCardCell(
    show: Show,
    density: WallRules.Density,
    latestTitle: String?,
    unread: Int,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Radius.Tiny)
    val latest = vmLatestDurationLabel(show)
    val big = density == WallRules.Density.Big
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .cleanClick(pressScale = 0.985f, onClick = onClick)
            .background(remember(show.c1Color, show.c2Color) { Brush.linearGradient(listOf(show.c1Color, show.c2Color)) })
            .border(0.8.dp, Color.White.copy(alpha = 0.08f), shape),
    ) {
        // mid 档 1 格只画分类/节目名/时长；big 档 2/3 栏才增加最新一集标题并放大排版
        // （原型：95pt 的 1 格里塞四层会把节目名压成半行字）。
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (big) 11.dp else 8.dp,
                    end = if (big) 14.dp else 9.dp,
                    top = if (big) 10.dp else 8.dp,
                    bottom = if (big) 10.dp else 8.dp,
                ),
        ) {
            Text(
                text = show.cat,
                color = Tokens.T2,
                fontSize = TypeScale.Meta,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                maxLines = 1,
            )
            // 固定一条 maxWidth 约束，按需缩字号，避免 1.3× 字体下「SmartLess」被硬断成「SmartLes / s」。
            AutoFitWallTitle(
                text = show.name,
                baseSp = if (big) 17f else 13f,
                minSp = 12f,
                maxLines = if (big) 3 else 2,
                lineHeightFactor = if (big) 1.19f else 1.17f,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (big) 3.dp else 2.dp),
            )
            if (big && !latestTitle.isNullOrBlank()) {
                Text(
                    text = latestTitle,
                    color = Tokens.T2,
                    fontSize = TypeScale.Meta,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (latest != null) {
                Text(
                    text = latest,
                    color = Tokens.T2,
                    fontSize = TypeScale.Meta,
                    maxLines = 1,
                )
            }
        }
        if (unread > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(if (big) 7.dp else 5.dp)
                    .defaultMinSize(minWidth = if (big) 24.dp else 20.dp, minHeight = if (big) 24.dp else 20.dp)
                    .clip(RoundedCornerShape(Radius.Chip))
                    .background(Tokens.BadgeScrim)
                    .padding(horizontal = if (big) 5.dp else 4.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = unread.toString(),
                    color = Color.White,
                    fontSize = TypeScale.Meta,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun vmLatestDurationLabel(show: Show): String? {
    val latest = show.latestDurationSec
    return if (latest != null) formatDurationLabel(latest) else null
}

/**
 * 墙面瓦片节目名：宽度不足（窄瓦片 / 大字体缩放）时按 0.5sp 步进缩小字号，
 * 优先保持整词，不再把英文节目名从中间硬断行。最小字号兜底后仍超限才省略号。
 */
@Composable
private fun AutoFitWallTitle(
    text: String,
    baseSp: Float,
    minSp: Float,
    maxLines: Int,
    lineHeightFactor: Float,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier) {
        val maxWidth = constraints.maxWidth
        val fitted = remember(text, maxWidth, baseSp, minSp, maxLines, lineHeightFactor, fontScale) {
            var sp = baseSp
            while (sp > minSp) {
                val res = measurer.measure(
                    text = AnnotatedString(text),
                    style = TextStyle(
                        fontSize = sp.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = (sp * lineHeightFactor).sp,
                        letterSpacing = (-0.3).sp,
                    ),
                    overflow = TextOverflow.Clip,
                    maxLines = maxLines,
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = maxWidth.coerceAtLeast(0)),
                )
                if (!res.hasVisualOverflow) break
                sp -= 0.5f
            }
            sp.coerceAtLeast(minSp)
        }
        Text(
            text = text,
            color = Tokens.T1,
            fontSize = fitted.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = (fitted * lineHeightFactor).sp,
            letterSpacing = (-0.3).sp,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ContinueSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    val dataKey = vm.data
    val feedKey = vm.externalFeedStates
    val progressKey = vm.progressMapRevision
    val entries = remember(vm.progress, progressKey, dataKey, feedKey) {
        vm.progress.entries
            .filter { it.value > 5_000L }
            .mapNotNull { (id, pos) -> vm.episode(id)?.let { it to pos } }
            .filter { (ep, pos) -> pos < ep.durationSec * 1000L - 30_000L }
            .sortedByDescending { it.second }
            .take(8)
    }
    GlassSheet(title = "继续收听", onDismiss = onDismiss) {
        if (entries.isEmpty()) {
            EmptyHint(
                text = "还没有未听完的单集。",
                icon = MpIconKind.Clock,
                actionText = if (vm.moduleDiscover) "去发现" else null,
                onAction = {
                    onDismiss()
                    vm.openDiscover()
                },
            )
        } else {
            entries.forEach { (ep, pos) ->
                val show = vm.show(ep.showId) ?: return@forEach
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cleanClick {
                            onDismiss()
                            vm.playEpisode(ep)
                            vm.openPlayer()
                        }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.S),
                ) {
                    CoverImage(show, Modifier.size(46.dp), RoundedCornerShape(Radius.Chip), 16.sp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = ep.title,
                            color = Tokens.T1,
                            fontSize = TypeScale.Label,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${show.name} · 已听 ${formatClock(pos / 1000L)}",
                            color = Tokens.T2,
                            fontSize = TypeScale.Meta,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SegmentedContent(vm: AppViewModel, segment: WallSegment, modifier: Modifier = Modifier) {
    val dataKey = vm.data
    val feedKey = vm.externalFeedStates
    val shows = remember(dataKey, feedKey) { vm.shows }
    val unreadMap = remember(
        dataKey, feedKey, vm.subscriptions, vm.inboxReadIds,
        vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly,
    ) { vm.unreadByShow() }
    when (segment) {
        WallSegment.New -> {
            val episodes = remember(
                dataKey, feedKey, vm.subscriptions, vm.inboxReadIds,
                vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly,
            ) {
                vm.inboxItems()
                    .filter { it.first.id !in vm.inboxReadIds }
                    .map { it.first }
            }
            LazyColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = dockBottomInset(vm.dockExpanded)),
            ) {
                item {
                    ListHeader("今日新单集")
                }
                items(episodes, key = { it.id }) { ep ->
                    EpisodeRow(vm, ep, showMintDot = true)
                }
            }
        }
        WallSegment.Episodes -> {
            val episodes = remember(shows) { shows.flatMap { show -> vm.episodesOf(show.id).take(4) } }
            LazyColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = dockBottomInset(vm.dockExpanded)),
            ) {
                item {
                    ListHeader("最近单集")
                }
                items(episodes, key = { it.id }) { ep ->
                    EpisodeRow(vm, ep)
                }
            }
        }
        WallSegment.Hosts -> {
            LazyColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = dockBottomInset(vm.dockExpanded)),
            ) {
                item {
                    ListHeader("全部节目")
                }
                items(shows, key = { it.id }) { show ->
                    HostRow(vm, show, unreadMap[show.id] ?: 0)
                }
            }
        }
        WallSegment.Shows -> Unit
    }
}

@Composable
private fun ListHeader(text: String) {
    Text(
        text = text,
        color = Tokens.T3,
        fontSize = TypeScale.Meta,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.3.sp,
        modifier = Modifier.padding(start = Space.M, end = Space.M, top = Space.S, bottom = 4.dp),
    )
}

@Composable
private fun EpisodeRow(vm: AppViewModel, ep: Episode, showMintDot: Boolean = false) {
    val show = vm.show(ep.showId) ?: return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick {
                if (showMintDot) vm.markInboxRead(ep.id)
                vm.openEpisode(ep.id)
            }
            .padding(horizontal = Space.M, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S),
    ) {
        CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(Radius.Chip), 17.sp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Top) {
                if (showMintDot) {
                    Box(
                        Modifier
                            .padding(top = 7.dp, end = 6.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(Tokens.Accent)
                    )
                }
                Text(
                    text = ep.title,
                    color = Tokens.T1,
                    fontSize = TypeScale.Body,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = "${show.name} · ${ep.dateLabel} · ${formatDurationLabel(ep.durationSec)}",
                color = Tokens.T3,
                fontSize = TypeScale.Meta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .iconDescription("播放或暂停单集")
                .clip(CircleShape)
                .cleanClick { vm.onEpisodePlayClicked(ep) }
                .background(Tokens.A10),
            contentAlignment = Alignment.Center,
        ) {
            EpisodePlayIcon(vm, ep.id)
        }
    }
}

/** 列表行的播放/暂停图标只订阅该单集是否在播放，避免整行随 tick 重组。 */
@Composable
private fun EpisodePlayIcon(vm: AppViewModel, episodeId: String) {
    val playing = vm.isEpisodePlaying(episodeId)
    MpIcon(
        kind = if (playing) MpIconKind.Pause else MpIconKind.Play,
        modifier = Modifier.size(15.dp),
        tint = Tokens.T1,
    )
}

@Composable
private fun HostRow(vm: AppViewModel, show: Show, unread: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick { vm.openShow(show.id) }
            .padding(horizontal = Space.M, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S),
    ) {
        CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(Radius.Chip), 17.sp)
        Column(Modifier.weight(1f)) {
            Text(
                text = show.name,
                color = Tokens.T1,
                fontSize = TypeScale.Body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${show.host} · ${show.freq} · ${show.cat}",
                color = Tokens.T3,
                fontSize = TypeScale.Meta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (unread > 0) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 20.dp, minHeight = 18.dp)
                    .clip(RoundedCornerShape(Radius.Pill))
                    .background(Tokens.A14)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(unread.toString(), color = Tokens.T1, fontSize = TypeScale.Meta, fontWeight = FontWeight.Bold)
            }
        }
        MpIcon(MpIconKind.Back, Modifier.size(16.dp).rotate(180f), Tokens.T3)
    }
}



private fun wallOffsetY(raw: Float, homeY: Float): Float = if (raw.isNaN()) homeY else raw
