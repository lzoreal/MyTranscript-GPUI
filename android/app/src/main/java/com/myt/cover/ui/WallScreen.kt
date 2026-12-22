package com.myt.cover.ui

import com.myt.cover.feature.ui.glassSaturatedBlurEffect
import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.ui.LocalBackdropPause
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.liquidGlassSurface
import com.myt.cover.feature.ui.resolveGlassQuality

import android.os.Build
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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 对齐原型 .hdr::before：上半段暗化，再用模糊与渐隐压住背后封面文字。
// 亮红/白封面上实测副标题 3.39:1，压暗到 90%→80% 并配合 T1 文案，保证 13sp 正文 ≥4.5:1。
private val WallOverlayFadeBrush = Brush.verticalGradient(
    0.00f to Color(0xE6060608),
    0.55f to Color(0xCC060608),
    1.00f to Color.Transparent,
)
// 玻璃关闭/低版本降级时不做后景模糊，用更实的暗化渐变保证标题可读性。
private val WallOverlayFadeBrushOff = Brush.verticalGradient(
    0.00f to Color(0xF20A0E12),
    0.62f to Color(0xE00A0E12),
    1.00f to Color.Transparent,
)
private val WallSegBorderBrush = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.26f),
    0.45f to Color.White.copy(alpha = 0.09f),
    1f to Color.White.copy(alpha = 0.05f)
)
private val WallHeaderGapColor = Color(0xFF0D1217)
private val WallHeroScrimBrush = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.76f),
    0.40f to Color.Black.copy(alpha = 0.20f),
    1f to Color.Black.copy(alpha = 0.66f),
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
fun WallScreen(vm: AppViewModel) {
    if (vm.libraryView != "wall") {
        LibraryScreen(vm)
        return
    }
    val currentShow = vm.currentShow()
    val segment = vm.wallSegment
    TintBackground(show = currentShow) {
        if (segment == WallSegment.Shows) {
            Box(Modifier.fillMaxSize()) {
                WallContent(vm)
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
    val glassQuality = resolveGlassQuality(LocalGlassQuality.current)
    val segment = vm.wallSegment
    val shows = remember(vm.data, vm.externalFeedStates) { vm.shows }
    val unreadMap = remember(
        vm.data, vm.externalFeedStates, vm.subscriptions, vm.inboxReadIds,
        vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly,
    ) { vm.unreadByShow() }
    val unreadShows = unreadMap.size
    val unreadEps = unreadMap.values.sum()
    val newOn = segment == WallSegment.New
    val sub = when {
        unreadShows > 0 && newOn -> "只看有更新的 $unreadShows 个节目 · $unreadEps 集未听"
        unreadShows > 0 -> "$unreadEps 个新单集 · $unreadShows 个节目有更新"
        else -> "${shows.size} 个节目 · 双语文字稿"
    }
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
                    .background(if (glassQuality == GlassQuality.OFF) WallOverlayFadeBrushOff else WallOverlayFadeBrush)
            )
        }
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "播客",
                    color = Tokens.T1,
                    fontSize = TypeScale.DisplaySize,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = TypeScale.DisplayTracking,
                    lineHeight = 32.sp,
                    modifier = Modifier.weight(1f),
                )
                CircleButton(
                    icon = MpIconKind.Person,
                    contentDescription = "我的",
                    onClick = vm::openMe,
                    size = 38.dp,
                    iconSize = 19.dp,
                    glass = true,
                )
                Spacer(Modifier.width(8.dp))
                CircleButton(
                    icon = MpIconKind.Sliders,
                    contentDescription = "设置",
                    onClick = { vm.openSettings() },
                    size = 38.dp,
                    iconSize = 19.dp,
                    glass = true,
                )
            }
            Text(
                text = sub,
                color = Tokens.T1,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 0.dp),
            )
            val segShape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp)
                    .fillMaxWidth()
                    // L1：分段行 44dp（单项命中区 ≥44dp），给下方「继续收听」留出不被遮住的顶部空间。
                    .height(44.dp)
                    .clip(segShape)
                    .background(if (glassQuality == GlassQuality.OFF) Color(0xD914181D) else Color(0x330B1016))
                    .liquidGlassSurface(cornerRadius = 14.dp, tint = Color(0xFF151B22), tintAlpha = 0.28f, quality = glassQuality)
                    .border(0.75.dp, WallSegBorderBrush, segShape)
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
                            .cleanClick { vm.selectWallSegment(seg) }
                            .clip(RoundedCornerShape(10.dp))
                            // 选中态对齐原型 .seg button.on：白底黑字（此前 0x2B 白底白字区分度不足）。
                            .background(if (on) Tokens.T1 else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (on) Tokens.Ink else Tokens.T1,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WallContent(vm: AppViewModel) {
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
        val offsetXState = remember { mutableFloatStateOf(0f) }
        val offsetYState = remember { mutableStateOf<Float?>(null) }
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
        // 顶栏磨砂：把顶栏高度的墙面单独画一层再整体 GPU 模糊 + 渐隐，等价于原型 .hdr 的
        // backdrop blur；只读绘制阶段平移，拖动时不会重组整面墙。
        val headerBlurBottomPx = statusInsetPx + with(density) { 126.dp.toPx() }
        // 实测真机 RenderEffect 大半径离屏模糊是封面墙滚动最大开销：26dp 在 520dpi 下
        // 等效 sigma≈85px，对整横幅做两次（顶栏+底栏）直接把 P50 CPU 从 10ms 推到 29ms+。
        // 玻璃观感在手机尺寸下 10~12dp 足以达到同等雾化；保留高清档位差异，按物理像素封顶。
        val headerBlurRadiusDp = if (glassQuality == GlassQuality.STANDARD) 8.dp else 11.dp
        val headerBlurRadiusPx = with(density) { headerBlurRadiusDp.toPx() }
        val headerBlurSaturation = if (glassQuality == GlassQuality.HIGH) 1.5f else 1.25f
        val headerBlurEffect = remember(headerBlurRadiusPx, headerBlurSaturation, glassQuality) {
            if (Build.VERSION.SDK_INT >= 31 && glassQuality != GlassQuality.OFF) {
                // 原型 .hdr::before：blur(26px) saturate(150%)，避免模糊后封面发灰发脏。
                glassSaturatedBlurEffect(headerBlurRadiusPx, saturation = headerBlurSaturation)
            } else {
                null
            }
        }
        var seenSignal by remember { mutableIntStateOf(vm.homeSignal) }
        val colsState = rememberUpdatedState(vm.wallCols)
        val homeYState = rememberUpdatedState(homeY)
        val widthState = rememberUpdatedState(widthPx)
        val gapState = rememberUpdatedState(gapPx)
        // 底栏磨砂：按底栏胶囊/圆按钮轮廓裁出真实的背景模糊，等价原型底栏的 backdrop-filter。
        val dockBlurStripPx = with(density) { 186.dp.toPx() }
        val dockBlurTopPx = heightPx - dockBlurStripPx
        val dockNavBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()

        LaunchedEffect(vm.homeSignal) {
            if (vm.homeSignal != seenSignal) {
                seenSignal = vm.homeSignal
                offsetXState.floatValue = 0f
                offsetYState.value = homeY
            }
        }

        // 平移时只让 graphicsLayer 读真实偏移（绘制阶段），组合阶段只在跨过一格时重算可见范围，
        // 避免每个触摸事件都重组整面墙。
        val bucketX by remember(pitch, homeY) {
            derivedStateOf { floor(offsetXState.floatValue / (pitch * WINDOW_CELLS)).toInt() * WINDOW_CELLS }
        }
        val bucketY by remember(pitch, homeY) {
            derivedStateOf { floor((offsetYState.value ?: homeY) / (pitch * WINDOW_CELLS)).toInt() * WINDOW_CELLS }
        }
        val heroW = 2 * cellPx + gapPx
        val heroH = cellPx
        val heroVisible by remember(pitch, cellPx, gapPx, widthPx, heightPx, currentEp, currentShow?.id, homeY) {
            derivedStateOf {
                val oxNow = offsetXState.floatValue
                val oyNow = offsetYState.value ?: homeY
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
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        if (offsetYState.value == null) offsetYState.value = homeYState.value
                        val startCols = colsState.value
                        var zoom = 1f
                        var anchor = Offset(widthState.value / 2f, offsetYState.value ?: homeYState.value)
                        do {
                            val event = awaitPointerEvent()
                            val zoomChange = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (centroid.x.isFinite() && centroid.y.isFinite()) anchor = centroid
                            if (zoomChange != 1f) {
                                zoom = (zoom * zoomChange).coerceIn(0.3f, 3.5f)
                                val next = WallRules.nearestCols(startCols / zoom)
                                if (previewCols != next) previewCols = next
                            }
                            if (pan != Offset.Zero) {
                                if (!scrolling.value) {
                                    scrolling.value = true
                                    // 拖动期间同时暂停底栏的真实背景采样与根层离屏录制。
                                    backdropPaused.value = true
                                    scrollSeq.intValue += 1
                                }
                                offsetXState.floatValue -= pan.x
                                offsetYState.value = (offsetYState.value ?: homeYState.value) - pan.y
                            }
                            if (zoomChange != 1f || pan != Offset.Zero) {
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        val chosen = previewCols
                        previewCols = null
                        if (scrolling.value) {
                            val seq = scrollSeq.intValue
                            gestureScope.launch {
                                delay(260)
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
                            offsetYState.value = WallRules.anchoredOffset(offsetYState.value ?: homeYState.value, oldPitch, newPitch, ay)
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
                        translationY = baseY - (offsetYState.value ?: homeY)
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
                                val oy = offsetYState.value ?: homeY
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
                                        ) { vm.openShow(show.id) }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            }

            if (headerBlurEffect != null && currentShow != null) {
                WallHeaderBackdrop(
                    widthPx = widthPx,
                    stripHeightPx = headerBlurBottomPx,
                    pitch = pitch,
                    gapPx = gapPx,
                    cellPx = cellPx,
                    cellDp = cellDp,
                    bucketX = bucketX,
                    bucketY = bucketY,
                    deck = deck,
                    currentEp = currentEp,
                    currentShow = currentShow,
                    wallDensity = wallDensity,
                    offsetXState = offsetXState,
                    offsetYState = offsetYState,
                    homeYState = homeYState,
                    blurEffect = headerBlurEffect,
                    scrolling = scrolling,
                )
            }

            if (headerBlurEffect != null && currentShow != null && currentEp != null) {
                WallDockBackdrop(
                    widthPx = widthPx,
                    stripTopPx = dockBlurTopPx,
                    stripHeightPx = dockBlurStripPx,
                    navBottomPx = dockNavBottomPx,
                    expanded = vm.dockExpanded,
                    pitch = pitch,
                    gapPx = gapPx,
                    cellPx = cellPx,
                    cellDp = cellDp,
                    bucketX = bucketX,
                    bucketY = bucketY,
                    deck = deck,
                    currentEp = currentEp,
                    currentShow = currentShow,
                    wallDensity = wallDensity,
                    offsetXState = offsetXState,
                    offsetYState = offsetYState,
                    homeYState = homeYState,
                    blurEffect = headerBlurEffect,
                    scrolling = scrolling,
                )
            }

            // hero 看不见时浮出的「继续收听」快捷复位（heroVisible 为派生布尔值，
            // 只有真正跨过一半可见阈值时才触发重组，普通平移不会刷新这里）
            if (currentEp != null && !heroVisible) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = if (vm.dockExpanded) 164.dp else 96.dp)
                        .cleanClick {
                            offsetXState.floatValue = 0f
                            offsetYState.value = homeY
                        }
                        .clip(RoundedCornerShape(999.dp))
                        .then(
                            if (glassQuality == GlassQuality.OFF) {
                                Modifier.background(Color(0xE61A2229))
                            } else {
                                Modifier
                            }
                        )
                        .liquidGlassSurface(cornerRadius = 999.dp, tint = Color(0xFF1B232C), tintAlpha = 0.36f, quality = glassQuality)
                        .border(
                            0.75.dp,
                            GlassBorderBrush,
                            RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    MpIcon(MpIconKind.Refresh, Modifier.size(14.dp), Tokens.T1)
                    Text("继续收听", color = Tokens.T1, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (showContinueSheet) {
            ContinueSheet(vm = vm, onDismiss = { showContinueSheet = false })
        }
    }
}

/**
 * 顶栏磨砂底层：只复画会落进顶栏条带的几行封面/色卡，整层一次性模糊后按原型
 * 55%→100% 的遮罩渐隐。和主墙面共用同一份 bucket/平移状态，只读 graphicsLayer
 * 绘制阶段，拖动时不会触发重组。
 */
@Composable
private fun WallHeaderBackdrop(
    widthPx: Float,
    stripHeightPx: Float,
    pitch: Float,
    gapPx: Float,
    cellPx: Float,
    cellDp: Dp,
    bucketX: Int,
    bucketY: Int,
    deck: List<Show>,
    currentEp: Episode?,
    currentShow: Show,
    wallDensity: WallRules.Density,
    offsetXState: State<Float>,
    offsetYState: State<Float?>,
    homeYState: State<Float>,
    blurEffect: androidx.compose.ui.graphics.RenderEffect,
    scrolling: State<Boolean>,
) {
    val density = LocalDensity.current
    val stripHeightDp = with(density) { stripHeightPx.toDp() }
    val c0 = bucketX - 1
    val c1 = floor((bucketX * pitch + WINDOW_CELLS * pitch + widthPx) / pitch).toInt() + 1
    val b0 = floor(c0.toDouble() / WallRules.BLOCK_COLS).toInt()
    val b1 = floor(c1.toDouble() / WallRules.BLOCK_COLS).toInt()
    val rowCount = ceil(stripHeightPx / pitch).toInt() + WINDOW_CELLS + 1
    val cellShape = RoundedCornerShape(7.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(stripHeightDp)
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                // 软件渲染器不支持渐变 Brush 的 DstIn，用分段纯色遮罩近似垂直渐隐。
                // 分段条以下只留一小段渐隐尾巴，主体验区保持完整磨砂，避免清晰封面文字透出。
                val fadePx = (12.dp.toPx()).coerceAtMost(size.height * 0.4f)
                val fadeStart = 1f - fadePx / size.height
                val bands = 12
                for (i in 0 until bands) {
                    val y = fadeStart * size.height + fadePx * i / bands
                    val h = fadePx / bands
                    val alpha = 1f - (i + 0.5f) / bands
                    drawRect(
                        color = Color.Black.copy(alpha = alpha),
                        topLeft = Offset(0f, y),
                        size = androidx.compose.ui.geometry.Size(size.width, h + 0.5f),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) {
        Box(Modifier.fillMaxSize().background(WallHeaderGapColor))
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val moving = scrolling.value
                    renderEffect = if (moving) null else blurEffect
                    alpha = if (moving) 0f else 1f
                },
        ) {
            val baseX = bucketX * pitch
            val baseY = bucketY * pitch
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    translationX = baseX - offsetXState.value
                    translationY = baseY - (offsetYState.value ?: homeYState.value)
                }
            ) {
            for (r in bucketY until bucketY + rowCount) {
                val rowPattern = ROWS[mod(r, ROWS.size)]
                var offCols = 0
                for (k in rowPattern.indices) {
                    val sp = rowPattern[k]
                    val startOffset = offCols
                    offCols += sp
                    for (b in b0..b1) {
                        val col = b * WallRules.BLOCK_COLS + startOffset
                        if (col + sp - 1 < c0 || col > c1) continue
                        val hero = currentEp != null && r == HERO_R && b == 0 && k == HERO_K
                        val show = if (hero) currentShow else {
                            if (deck.isEmpty()) continue
                            contentAt(deck, r, b, k, rowPattern.size)
                        }
                        val asCard = !hero && wallDensity != WallRules.Density.Tiny && cardOf(r, b, k)
                        val wPx = sp * cellPx + (sp - 1) * gapPx
                        val wDp = with(density) { wPx.toDp() }
                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (col * pitch - baseX).roundToInt(),
                                        (r * pitch - baseY).roundToInt(),
                                    )
                                }
                                .size(wDp, cellDp)
                                .clip(cellShape),
                        ) {
                            when {
                                hero -> CoverImage(
                                    show = currentShow,
                                    modifier = Modifier.matchParentSize(),
                                    shape = cellShape,
                                    monoSize = 24.sp,
                                )
                                asCard -> Box(
                                    Modifier
                                        .matchParentSize()
                                        .background(
                                            remember(show.c1Color, show.c2Color) {
                                                Brush.linearGradient(listOf(show.c1Color, show.c2Color))
                                            }
                                        )
                                )
                                else -> CoverImage(
                                    show = show,
                                    modifier = Modifier.matchParentSize(),
                                    shape = cellShape,
                                    monoSize = 24.sp,
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun BoxScope.WallDockBackdrop(
    widthPx: Float,
    stripTopPx: Float,
    stripHeightPx: Float,
    navBottomPx: Float,
    expanded: Boolean,
    pitch: Float,
    gapPx: Float,
    cellPx: Float,
    cellDp: Dp,
    bucketX: Int,
    bucketY: Int,
    deck: List<Show>,
    currentEp: Episode,
    currentShow: Show,
    wallDensity: WallRules.Density,
    offsetXState: State<Float>,
    offsetYState: State<Float?>,
    homeYState: State<Float>,
    blurEffect: androidx.compose.ui.graphics.RenderEffect,
    scrolling: State<Boolean>,
) {
    val density = LocalDensity.current
    val d = with(density) { 1.dp.toPx() }
    val screenHeightPx = stripTopPx + stripHeightPx
    val bottom = screenHeightPx - navBottomPx - 22f * d
    val fullW = widthPx - 28f * d

    val rawLayers: List<DockLayerPx> = if (expanded) {
        val pillBottom = bottom - 58f * d - 8f * d
        listOf(
            DockLayerPx(14f * d, bottom - 58f * d, fullW, 58f * d, 20f * d),
            DockLayerPx(14f * d, pillBottom - 69f * d, fullW, 69f * d, 34.5f * d),
        )
    } else {
        val cy = bottom - 34.5f * d
        listOf(
            DockLayerPx(14f * d, cy - 25f * d, 50f * d, 50f * d, 25f * d),
            DockLayerPx(74f * d, bottom - 69f * d, widthPx - 148f * d, 69f * d, 34.5f * d),
            DockLayerPx(widthPx - 64f * d, cy - 25f * d, 50f * d, 50f * d, 25f * d),
        )
    }
    // 原先 3 个玻璃片各自建一个 RenderEffect 模糊层，等于同一条底栏重复做 2~3 遍
    // 大半径离屏模糊；改为把所有玻璃片并到一个紧贴包围盒的模糊层，用联合圆角 Path 裁剪。
    // 一次离屏模糊同时裁出 3 个形状，间隙处仍采样真实墙面，边缘折射更完整。
    val boxX = rawLayers.minOf { it.x }
    val boxY = rawLayers.minOf { it.y }
    val boxR = rawLayers.maxOf { it.x + it.w }
    val boxB = rawLayers.maxOf { it.y + it.h }
    val boxW = boxR - boxX
    val boxH = boxB - boxY
    val unionShape = remember(rawLayers, boxX, boxY) { DockUnionShape(rawLayers, boxX, boxY) }
    Box(
        modifier = Modifier
            .offset { IntOffset(boxX.roundToInt(), boxY.roundToInt()) }
            .size(with(density) { boxW.toDp() }, with(density) { boxH.toDp() })
            .graphicsLayer {
                shape = unionShape
                clip = true
                val moving = scrolling.value
                renderEffect = if (moving) null else blurEffect
                alpha = if (moving) 0f else 1f
            },
    ) {
        DockBlurCells(
            originX = boxX,
            originY = boxY,
            viewWidthPx = boxW,
            viewHeightPx = boxH,
            pitch = pitch,
            gapPx = gapPx,
            cellPx = cellPx,
            cellDp = cellDp,
            bucketX = bucketX,
            bucketY = bucketY,
            deck = deck,
            currentEp = currentEp,
            currentShow = currentShow,
            wallDensity = wallDensity,
            offsetXState = offsetXState,
            offsetYState = offsetYState,
            homeYState = homeYState,
        )
    }
}

private data class DockLayerPx(val x: Float, val y: Float, val w: Float, val h: Float, val radius: Float)

private class DockUnionShape(
    private val layers: List<DockLayerPx>,
    private val originX: Float,
    private val originY: Float,
) : Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline {
        val path = androidx.compose.ui.graphics.Path()
        layers.forEach { s ->
            val r = s.radius.coerceAtMost(minOf(s.w, s.h) / 2f)
            path.addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    left = s.x - originX,
                    top = s.y - originY,
                    right = s.x + s.w - originX,
                    bottom = s.y + s.h - originY,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                )
            )
        }
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

@Composable
private fun DockBlurCells(
    originX: Float,
    originY: Float,
    viewWidthPx: Float,
    viewHeightPx: Float,
    pitch: Float,
    gapPx: Float,
    cellPx: Float,
    cellDp: Dp,
    bucketX: Int,
    bucketY: Int,
    deck: List<Show>,
    currentEp: Episode,
    currentShow: Show,
    wallDensity: WallRules.Density,
    offsetXState: State<Float>,
    offsetYState: State<Float?>,
    homeYState: State<Float>,
) {
    val density = LocalDensity.current
    // 每个底栏玻璃片只组合真正会落进自己可见区域的那几格；并在 4 格组合窗口
    // 的最大平移范围内保守外扩，确保窗口内平移无需重组。
    val padCells = WINDOW_CELLS
    val padPx = padCells * pitch + cellPx + gapPx
    val c0 = bucketX + floor(((originX - 2 * cellPx - gapPx) / pitch).toDouble()).toInt() - 1
    val c1 = bucketX + ceil(((originX + viewWidthPx + padPx) / pitch).toDouble()).toInt() + 1
    val r0 = bucketY + floor(((originY - 2 * cellPx - gapPx) / pitch).toDouble()).toInt() - 1
    val r1 = bucketY + ceil(((originY + viewHeightPx + padPx) / pitch).toDouble()).toInt() + 1
    val b0 = floor(c0.toDouble() / WallRules.BLOCK_COLS).toInt()
    val b1 = floor(c1.toDouble() / WallRules.BLOCK_COLS).toInt()
    val cellShape = RoundedCornerShape(7.dp)
    val baseX = bucketX * pitch
    val baseY = bucketY * pitch
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            translationX = baseX - offsetXState.value
            translationY = baseY - (offsetYState.value ?: homeYState.value)
        }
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
                    val hero = r == HERO_R && b == 0 && k == HERO_K
                    val show = if (hero) currentShow else {
                        if (deck.isEmpty()) continue
                        contentAt(deck, r, b, k, rowPattern.size)
                    }
                    val asCard = !hero && wallDensity != WallRules.Density.Tiny && cardOf(r, b, k)
                    val wPx = sp * cellPx + (sp - 1) * gapPx
                    val wDp = with(density) { wPx.toDp() }
                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    (col * pitch - baseX - originX).roundToInt(),
                                    (r * pitch - baseY - originY).roundToInt(),
                                )
                            }
                            .size(wDp, cellDp)
                            .clip(cellShape),
                    ) {
                        when {
                            hero -> CoverImage(
                                show = currentShow,
                                modifier = Modifier.matchParentSize(),
                                shape = cellShape,
                                monoSize = 24.sp,
                            )
                            asCard -> Box(
                                Modifier
                                    .matchParentSize()
                                    .background(
                                        remember(show.c1Color, show.c2Color) {
                                            Brush.linearGradient(listOf(show.c1Color, show.c2Color))
                                        }
                                    )
                            )
                            else -> CoverImage(
                                show = show,
                                modifier = Modifier.matchParentSize(),
                                shape = cellShape,
                                monoSize = 24.sp,
                            )
                        }
                    }
                }
            }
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
    val shape = RoundedCornerShape(7.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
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
                    top = if (compact) 5.dp else 8.dp,
                    // 右侧给 HeroPlayBadge（26dp + 10dp 外边距）让位，避免「继续收听」/节目名/「全部 ›」撞上按钮。
                    end = if (compact) 5.dp else 38.dp,
                    bottom = if (compact) 5.dp else 8.dp,
                ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "继续收听",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.4.sp,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .cleanClick(onClick = onOpenContinue)
                        .clip(RoundedCornerShape(999.dp))
                        // 亮黄封面上 0.18 白底只有 4.03:1，改半透明黑底承托白字。
                        .background(Color.Black.copy(alpha = 0.36f))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    Text("全部 ›", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (compact) {
                Spacer(Modifier.weight(1f))
                HeroProgressRow(vm, episode)
            } else {
                Text(
                    text = episode.title,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 14.sp,
                    letterSpacing = (-0.2).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    text = show.name,
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.weight(1f))
                HeroProgressRow(vm, episode)
            }
        }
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
            .size(26.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.22f))
            .border(1.dp, Color.White.copy(alpha = 0.38f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(
            kind = if (playingThis) MpIconKind.Pause else MpIconKind.Play,
            modifier = Modifier.size(14.dp),
            tint = Color.White,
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
                .clip(RoundedCornerShape(2.dp))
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
            fontSize = 9.sp,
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
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(7.dp)
    val big = density == WallRules.Density.Big
    val monoSize = when (density) {
        WallRules.Density.Tiny -> if (span == 2) 24.sp else 20.sp
        WallRules.Density.Mid -> if (span == 2) 24.sp else 17.sp
        WallRules.Density.Big -> if (span == 2) 40.sp else 28.sp
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .cleanClick(pressScale = 0.985f, onClick = onClick)
            .clip(shape),
    ) {
        CoverImage(
            show = show,
            modifier = Modifier.matchParentSize(),
            shape = shape,
            monoSize = monoSize,
        )
        // tiny 档只留封面缩写大字（原型：48–64pt 装不下角标与文字，纯封面最干净）。
        if (unread > 0 && density != WallRules.Density.Tiny) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(if (big) 7.dp else 5.dp)
                    .defaultMinSize(minWidth = if (big) 22.dp else 17.dp, minHeight = if (big) 22.dp else 17.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x9E000000))
                    .padding(horizontal = if (big) 5.dp else 4.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = unread.toString(),
                    color = Color.White,
                    fontSize = if (big) 11.sp else 10.sp,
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
    val shape = RoundedCornerShape(7.dp)
    val latest = vmLatestDurationLabel(show)
    val big = density == WallRules.Density.Big
    Box(
        modifier = Modifier
            .fillMaxSize()
            .cleanClick(pressScale = 0.985f, onClick = onClick)
            .clip(shape)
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
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                maxLines = 1,
            )
            // 固定一条 maxWidth 约束，按需缩字号，避免 1.3× 字体下「SmartLess」被硬断成「SmartLes / s」。
            AutoFitWallTitle(
                text = show.name,
                baseSp = if (big) 16f else 12f,
                minSp = if (big) 12f else 9.5f,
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
                    fontSize = 12.sp,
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
                    fontSize = if (big) 11.sp else 10.sp,
                    maxLines = 1,
                )
            }
        }
        if (unread > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(if (big) 7.dp else 5.dp)
                    .defaultMinSize(minWidth = if (big) 22.dp else 17.dp, minHeight = if (big) 22.dp else 17.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x66000000))
                    .padding(horizontal = if (big) 5.dp else 4.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = unread.toString(),
                    color = Color.White,
                    fontSize = if (big) 11.sp else 10.sp,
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
            EmptyHint("还没有未听完的单集。")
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
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CoverImage(show, Modifier.size(46.dp), RoundedCornerShape(10.dp), 16.sp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = ep.title,
                            color = Tokens.T1,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${show.name} · 已听 ${formatClock(pos / 1000L)}",
                            color = Tokens.T2,
                            fontSize = 12.sp,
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
                contentPadding = PaddingValues(bottom = if (vm.dockExpanded) 176.dp else 112.dp),
            ) {
                item {
                    ListHeader("今日新单集 · ${episodes.size} 集")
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
                contentPadding = PaddingValues(bottom = if (vm.dockExpanded) 176.dp else 112.dp),
            ) {
                item {
                    ListHeader("最近单集 · ${episodes.size} 集 · 每个节目 4 集")
                }
                items(episodes, key = { it.id }) { ep ->
                    EpisodeRow(vm, ep)
                }
            }
        }
        WallSegment.Hosts -> {
            LazyColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = if (vm.dockExpanded) 176.dp else 112.dp),
            ) {
                item {
                    ListHeader("全部节目 · ${shows.size} 个")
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
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.3.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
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
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(10.dp), 17.sp)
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
                    fontSize = 15.sp,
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
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .iconDescription("播放或暂停单集")
                .cleanClick { vm.onEpisodePlayClicked(ep) }
                .clip(CircleShape)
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
                text = "${show.host} · ${show.freq} · ${show.cat}",
                color = Tokens.T3,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (unread > 0) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 20.dp, minHeight = 18.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Tokens.A14)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(unread.toString(), color = Tokens.T1, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        MpIcon(MpIconKind.Back, Modifier.size(16.dp).rotate(180f), Tokens.T3)
    }
}
