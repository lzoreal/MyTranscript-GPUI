package com.myt.cover.ui

import com.myt.cover.*

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.splineBasedDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.data.ProgramTiming
import com.myt.cover.data.RadioParsing
import com.myt.cover.data.RadioScheduleRules
import com.myt.cover.data.RadioStation
import com.myt.cover.data.WallRules
import com.myt.cover.data.stationMono
import com.myt.cover.setRadioFilter
import com.myt.cover.feature.ui.LocalBackdropPause
import java.time.ZoneId
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val RADIO_CATS = listOf(
    "all" to "全部",
    "fav" to "收藏",
    "mine" to "我的电台",
    "news" to "新闻",
    "music" to "音乐",
    "talk" to "谈话",
    "sports" to "体育",
    "culture" to "文化",
    "lifestyle" to "生活",
    "religion" to "宗教",
    "entertainment" to "娱乐",
    "kids" to "少儿",
)

private val STATION_PALETTE = listOf(
    0xFF781212L to 0xFF3D0808L,
    0xFF13348CL to 0xFF081947L,
    0xFF09443FL to 0xFF03211EL,
    0xFF2F3D50L to 0xFF111D32L,
    0xFF622D05L to 0xFF301602L,
    0xFF470FA7L to 0xFF240C4EL,
    0xFF164244L to 0xFF082021L,
    0xFF5A2C1EL to 0xFF2A1008L,
)

private fun stationColor1(id: String): Color {
    val idx = (id.hashCode() and 0x7fffffff) % STATION_PALETTE.size
    return Color(STATION_PALETTE[idx].first)
}

private fun stationColor2(id: String): Color {
    val idx = (id.hashCode() and 0x7fffffff) % STATION_PALETTE.size
    return Color(STATION_PALETTE[idx].second)
}


@Composable
fun RadioScreen(vm: AppViewModel) {
    var category by remember { mutableStateOf("all") }
    var selected by remember { mutableStateOf<RadioStation?>(null) }
    var adding by remember { mutableStateOf(false) }

    LaunchedEffect(selected) {
        vm.radioSheetOpen = selected != null
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { vm.radioSheetOpen = false }
    }

    LaunchedEffect(category) {
        // 经典电台页没有国家/语言筛选 UI：进入时清掉表现力主题留下的目录筛选，避免列表被隐藏条件收窄。
        vm.setRadioFilter("", "")
        if (category != "fav" && category != "mine") vm.loadRadio(category)
    }

    val stations = when (category) {
        "fav" -> vm.radioFavorites
        "mine" -> vm.radioCustomStations
        else -> vm.radioStations
    }
    val live = vm.liveStation()
    
    TintBackground(show = vm.currentShow()) {
        // P0-c：电台墙底部瓦片会被悬浮底栏压住台名（实测重叠 ~36dp），底部统一让出底栏实高 + 12dp 呼吸。
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = dockBottomInset(vm.dockExpanded))) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = Space.M, end = 16.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "电台",
                        color = Tokens.T1,
                        fontSize = TypeScale.DisplaySize,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-1.1).sp,
                        lineHeight = 36.sp,
                    )
                    if (vm.radioLoading && category != "fav" && category != "mine") {
                        Text(
                            text = "正在加载电台目录…",
                            color = Tokens.T2,
                            fontSize = TypeScale.Caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                CircleButton(
                    icon = MpIconKind.Person,
                    contentDescription = "我的",
                    onClick = vm::openMe,
                    size = 38.dp,
                    iconSize = 19.dp,
                    glass = false,
                )
                Spacer(Modifier.width(6.dp))
                CircleButton(
                    icon = MpIconKind.Sliders,
                    contentDescription = "设置",
                    onClick = { vm.openSettings() },
                    size = 38.dp,
                    iconSize = 19.dp,
                    glass = false,
                )
            }
            // 编辑式文字 tab + 2dp 激活下划线，和播客库/搜索保持同一套检索语言。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .endEdgeFade(28.dp)
                    .horizontalScroll(rememberScrollState())
                    .padding(start = Space.M, end = Space.M, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RADIO_CATS.forEach { (key, label) ->
                    val on = category == key
                    Column(
                        modifier = Modifier
                            .width(androidx.compose.foundation.layout.IntrinsicSize.Max)
                            .cleanClick { category = key }
                            .padding(end = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = label,
                            color = if (on) Tokens.Accent else Tokens.T3,
                            fontSize = TypeScale.Caption,
                            fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Medium,
                            maxLines = 1,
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
            // 分类操作不放进可横向滚动的 tab 行：7 个分类撑满后「添加电台 / 刷新」会被挤出屏幕外。
            val fallbackRefresh = category != "fav" && category != "mine" && vm.radioFallback && !vm.radioLoading
            if (category == "mine" || fallbackRefresh) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.M),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (category == "mine") {
                        RadioTextAction("添加电台", MpIconKind.Plus) { adding = true }
                    }
                    if (fallbackRefresh) {
                        RadioTextAction("刷新", MpIconKind.Refresh) { vm.loadRadio(category, force = true) }
                    }
                }
            }
            if (stations.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(top = 72.dp)) {
                    when {
                        vm.radioLoading && category != "fav" && category != "mine" -> Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(
                                color = Tokens.Accent,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(28.dp),
                            )
                            Text(
                                text = "正在加载电台目录…",
                                color = Tokens.T2,
                                fontSize = TypeScale.Caption,
                                modifier = Modifier.padding(top = Space.S),
                            )
                        }
                        category == "fav" -> EmptyHint("还没有收藏电台。", icon = MpIconKind.Radio)
                        category == "mine" -> EmptyHint(
                            text = "还没有自建电台。",
                            icon = MpIconKind.Radio,
                        )
                        else -> EmptyHint(
                            text = "暂时没有可用的电台。",
                            icon = MpIconKind.Radio,
                            // 顶部在 fallback 态已有「刷新」文本按钮，空态不再重复放同一出路。
                            actionText = if (vm.radioFallback) null else "刷新",
                            onAction = { vm.loadRadio(category, force = true) },
                        )
                    }
                }
            } else {
                RadioWall(
                    vm = vm,
                    stations = stations,
                    live = live,
                    onOpen = { station -> selected = station },
                )
            }
        }
        val currentSelected = selected
        if (currentSelected != null) {
            StationSheet(vm = vm, station = currentSelected, onDismiss = { selected = null })
        }
        if (adding) {
            AddStationSheet(vm = vm, onDismiss = { adding = false })
        }
    }
}

@Composable
private fun RadioTextAction(label: String, icon: MpIconKind, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .cleanClick(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MpIcon(icon, Modifier.size(13.dp), Tokens.Accent)
        Text(
            text = label,
            color = Tokens.Accent,
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

private fun stationNowLabel(station: RadioStation, isLive: Boolean): String {
    val format = station.tags
        .split(',', ';', '/')
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString(" · ")
        .ifBlank { "24 小时网络直播" }
    return if (isLive) "正在播 · $format" else format
}

private const val RADIO_WINDOW_CELLS = 4

/**
 * 电台封面墙：与播客墙同一套 6 档镜头（8/6/5/4/3/2 栏）与 1/2 格拼贴、2D 平移和双指缩放。
 * 双指缩放以手势中心为锚，松手吸附到档位并沿用 vm.wallCols（与播客墙共享镜头偏好）。
 */
@Composable
private fun RadioWall(
    vm: AppViewModel,
    stations: List<RadioStation>,
    live: RadioStation?,
    onOpen: (RadioStation) -> Unit,
) {
    // 电台墙不再在底部裁出一块空白：瓦片滚到玻璃底栏下方，由更实的底栏材质承托。
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val density = LocalDensity.current
        var previewCols by remember { mutableStateOf<Int?>(null) }
        // 电台墙自己的镜头档位，默认 4 栏密排；不写回播客墙的 vm.wallCols（播客封面墙保持原样）。
        var radioCols by rememberSaveable { mutableIntStateOf(4) }
        val activeCols = previewCols ?: radioCols
        val gapPx = with(density) { 3.dp.toPx() }
        val cellPx = WallRules.cellPx(widthPx, gapPx, activeCols)
        val pitch = WallRules.pitchPx(widthPx, gapPx, activeCols)
        val cellDp = with(density) { cellPx.toDp() }
        val tier = WallRules.densityForCell(cellDp.value)
        // 偏移放进 State，只在 graphicsLayer / offset / derivedStateOf 的绘制与布局阶段读 .value，
        // 手指平移时组合阶段零读取；拖拽每帧不再触发整面电台墙重组（对齐 WallScreen 写法）。
        val offsetXState = remember { mutableFloatStateOf(0f) }
        val offsetYState = remember { mutableFloatStateOf(0f) }
        val colsState = rememberUpdatedState(radioCols)
        val gapState = rememberUpdatedState(gapPx)
        val widthState = rememberUpdatedState(widthPx)
        val openState = rememberUpdatedState(onOpen)
        // Motion 3.0 S7：电台墙与封面墙同一套物理（惯性 fling / 缩放落位 / 拖动期间暂停玻璃后景采样）。
        val motionOn = Motion.enabled()
        val gestureScope = rememberCoroutineScope()
        val flingDecay = remember(density) { splineBasedDecay<Float>(density) }
        val zoomSettle = remember { Animatable(1f) }
        val flingJob = remember { mutableStateOf<Job?>(null) }
        val zoomJob = remember { mutableStateOf<Job?>(null) }
        val scrollSeq = remember { mutableIntStateOf(0) }
        val scrolling = remember { mutableStateOf(false) }
        val backdropPaused = LocalBackdropPause.current
        DisposableEffect(Unit) {
            onDispose {
                backdropPaused.value = false
                flingJob.value?.cancel()
                zoomJob.value?.cancel()
            }
        }
        // 格桶按 WINDOW_CELLS(4 格) 对齐，快速滑动只在跨过 4 格桶时重算可见范围。
        val bucketX by remember(pitch) {
            derivedStateOf {
                floor(offsetXState.floatValue / (pitch * RADIO_WINDOW_CELLS)).toInt() * RADIO_WINDOW_CELLS
            }
        }
        val bucketY by remember(pitch) {
            derivedStateOf {
                floor(offsetYState.floatValue / (pitch * RADIO_WINDOW_CELLS)).toInt() * RADIO_WINDOW_CELLS
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(motionOn) {
                    awaitEachGesture {
                        // 取消在跑惯性放在 awaitFirstDown 之后：块首取消会把抬手刚启动的惯性立即掐掉。
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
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
                        var anchor = Offset(widthState.value / 2f, 0f)
                        var moved = false
                        val touchSlop = viewConfiguration.touchSlop
                        var panSlopPassed = false
                        var panAccum = Offset.Zero
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val zoomChange = event.calculateZoom()
                            val pan = event.calculatePan()
                            val pressed = event.changes.count { it.pressed }
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (centroid.x.isFinite() && centroid.y.isFinite()) {
                                tracker.addPosition(event.changes.first().uptimeMillis, centroid)
                            }
                            if (pressed >= 2) {
                                if (centroid.x.isFinite() && centroid.y.isFinite()) anchor = centroid
                                if (zoomChange != 1f) {
                                    zoom = (zoom * zoomChange).coerceIn(0.3f, 3.5f)
                                    val next = WallRules.nearestCols(startCols / zoom)
                                    val prev = previewCols ?: colsState.value
                                    if (next != prev) {
                                        previewCols = next
                                        if (motionOn) {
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
                                            backdropPaused.value = true
                                            scrollSeq.intValue += 1
                                        }
                                        offsetXState.floatValue -= apply.x
                                        offsetYState.floatValue -= apply.y
                                        moved = true
                                    }
                                }
                                if (zoomChange != 1f || panSlopPassed) {
                                    event.changes.forEach { it.consume() }
                                }
                            } else if (pan != Offset.Zero) {
                                val apply: Offset = if (panSlopPassed) {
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
                                        backdropPaused.value = true
                                        scrollSeq.intValue += 1
                                    }
                                    offsetXState.floatValue -= apply.x
                                    offsetYState.floatValue -= apply.y
                                    moved = true
                                    event.changes.forEach { it.consume() }
                                }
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
                            val seq = scrollSeq.intValue
                            val startX = offsetXState.floatValue
                            val startY = offsetYState.floatValue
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
                            val oldCols = colsState.value.coerceAtLeast(1)
                            val oldPitch = WallRules.pitchPx(width, gap, oldCols)
                            val newPitch = WallRules.pitchPx(width, gap, chosen)
                            val ax = anchor.x.coerceIn(0f, width)
                            val ay = anchor.y.coerceAtLeast(0f)
                            offsetXState.floatValue = WallRules.anchoredOffset(offsetXState.floatValue, oldPitch, newPitch, ax)
                            offsetYState.floatValue = WallRules.anchoredOffset(offsetYState.floatValue, oldPitch, newPitch, ay)
                            radioCols = chosen
                        }
                    }
                }
        ) {
            val r0 = bucketY - 1
            val r1 = floor(((bucketY * pitch) + RADIO_WINDOW_CELLS * pitch + heightPx) / pitch).toInt() + 1
            val c0 = bucketX - 1
            val c1 = floor(((bucketX * pitch) + RADIO_WINDOW_CELLS * pitch + widthPx) / pitch).toInt() + 1
            val b0 = floor(c0.toDouble() / WallRules.BLOCK_COLS).toInt()
            val b1 = floor(c1.toDouble() / WallRules.BLOCK_COLS).toInt()
            val baseX = bucketX * pitch
            val baseY = bucketY * pitch
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = baseX - offsetXState.floatValue
                        translationY = baseY - offsetYState.floatValue
                        // 缩放档位落位（S7）。
                        scaleX = zoomSettle.value
                        scaleY = zoomSettle.value
                    },
            ) {
                for (r in r0..r1) {
                    // 电台墙每行都是 4 个等宽 1 格（密排，对齐电台墙样张），不再沿用播客墙的 2 格大块拼贴。
                    val rowPattern = WallRules.RADIO_ROW
                    var offCols = 0
                    for (k in rowPattern.indices) {
                        val sp = rowPattern[k]
                        val startOffset = offCols
                        offCols += sp
                        for (b in b0..b1) {
                            val col = b * WallRules.BLOCK_COLS + startOffset
                            if (col + sp - 1 < c0 || col > c1) continue
                            val station = stations[
                                WallRules.radioUniformIndex(stations.size, r, b, k)
                            ]
                            val wPx = sp * cellPx + (sp - 1) * gapPx
                            val xPx = col * pitch - baseX
                            val yPx = r * pitch - baseY
                            val cellKey = "$r:$b:$k:${station.id}"
                            // 4 格桶内只真正组合/绘制视口外扩 1 格的瓦片，进出视口才触发组合/重组。
                            val cellVisible by remember(
                                cellKey, col, r, pitch, wPx, widthPx, heightPx,
                            ) {
                                derivedStateOf {
                                    val ox = offsetXState.floatValue
                                    val oy = offsetYState.floatValue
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
                                        .size(with(density) { wPx.toDp() }, cellDp),
                                ) {
                                    androidx.compose.runtime.key(cellKey) {
                                        val cellOpen = remember(station.id) { { openState.value(station) } }
                                        // P0-1：等化器只在"该台正在真正播放"时运行（暂停/缓冲中静态回退），
                                        // 与 StationSheet / 底部行同一判据，避免暂停后瓦片仍装"正在播"。
                                        val playing = live?.id == station.id &&
                                            vm.playbackState.isPlaying &&
                                            vm.playbackState.currentMediaId == vm.radioMediaId(station)
                                        RadioWallCell(
                                            station = station,
                                            span = sp,
                                            density = tier,
                                            isLive = live?.id == station.id,
                                            playing = playing,
                                            onOpen = cellOpen,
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
}

/** 电台频道卡：满铺品牌色 + 声波纹理；tiny 只留缩写，mid 1 格留徽标、2 格带台名，big 加「现在播的那档」。 */
@Composable
private fun RadioWallCell(
    station: RadioStation,
    span: Int,
    density: WallRules.Density,
    isLive: Boolean,
    playing: Boolean,
    onOpen: () -> Unit,
) {
    val shape = RoundedCornerShape(if (density == WallRules.Density.Tiny) Radius.Tiny else Radius.Chip)
    val wide = span > 1
    // 所有可见瓦片都常显台名（此前只有 Big / Mid+wide 有名字，首屏 15 块有 13 块无法辨认）。
    val showText = density != WallRules.Density.Tiny
    val monoSp = when (density) {
        WallRules.Density.Tiny -> if (wide) 28.sp else 20.sp
        WallRules.Density.Mid -> if (wide) 48.sp else 28.sp
        WallRules.Density.Big -> if (wide) 64.sp else 44.sp
    }
    val stC1 = stationColor1(station.id)
    val stC2 = stationColor2(station.id)
    val stBrush = remember(stC1, stC2) { Brush.linearGradient(listOf(stC1, stC2)) }
    val stFade = remember(density) {
        Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.50f to Color.Transparent,
            1.0f to Color.Black.copy(alpha = if (density == WallRules.Density.Big) 0.72f else 0.58f),
        )
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = if (isLive) "${station.name}，正在播" else station.name }
            .clip(shape)
            .cleanClick(pressScale = 0.985f, onClick = onOpen)
            .background(stBrush)
            .drawBehind {
                val base = size.minDimension
                val center = Offset(size.width * 0.82f, size.height * 1.18f)
                val stroke = 1.dp.toPx()
                for (i in 0..4) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.085f),
                        radius = base * (0.22f + i * 0.16f),
                        center = center,
                        style = Stroke(width = stroke),
                    )
                }
            }
            .border(
                width = when {
                    isLive && density == WallRules.Density.Tiny -> 2.dp
                    isLive -> 1.4.dp
                    else -> 0.8.dp
                },
                color = if (isLive) Tokens.Accent else Color.White.copy(alpha = 0.14f),
                shape = shape,
            ),
    ) {
        val mono = stationMono(station.name)
        val measure = rememberTextMeasurer()
        val fontScale = LocalDensity.current.fontScale
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // 按瓦片可用宽度自适应缩字，避免「SR / 国际」这类缩写被瓦片边缘裁掉。
                val fittedSp = remember(mono, constraints.maxWidth, monoSp, fontScale) {
                    var sp = monoSp.value
                    while (sp > 12f) {
                        val widthPx = measure.measure(
                            text = AnnotatedString(mono),
                            style = TextStyle(
                                fontSize = sp.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.sp,
                            ),
                            maxLines = 1,
                            softWrap = false,
                        ).size.width
                        if (widthPx <= constraints.maxWidth * 0.76f) break
                        sp -= 2f
                    }
                    sp.sp
                }
                Text(
                    text = mono,
                    color = Color.White.copy(alpha = if (density == WallRules.Density.Tiny) 0.9f else 0.22f),
                    fontSize = fittedSp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (density != WallRules.Density.Tiny) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(stFade)
            )
        }
        if (isLive && playing) {
            EqualizerBars(
                tint = Tokens.Accent,
                barHeight = if (density == WallRules.Density.Big) 14.dp else 10.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = if (showText) 24.dp else 7.dp,
                        bottom = if (density == WallRules.Density.Tiny) 6.dp else 9.dp,
                    ),
            )
        }
        if (density != WallRules.Density.Tiny) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(
                        start = if (density == WallRules.Density.Big) 8.dp else 6.dp,
                        end = if (isLive && showText) 24.dp else 6.dp,
                        bottom = if (density == WallRules.Density.Big) 8.dp else 5.dp,
                    ),
                verticalAlignment = Alignment.Bottom,
            ) {
                // 台标大字已经足够识别，去掉每块重复的圆形电台小图标，把宽度让给台名（可换两行不截断）。
                Column(Modifier.weight(1f)) {
                    if (isLive && density != WallRules.Density.Big) {
                        Text(
                            text = "正在播",
                            color = Tokens.Accent,
                            fontSize = TypeScale.Meta,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp,
                            modifier = Modifier.padding(bottom = 1.dp),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = station.name,
                            color = Tokens.T1,
                            fontSize = when {
                                density == WallRules.Density.Big && wide -> TypeScale.Subtitle
                                density == WallRules.Density.Big -> TypeScale.Body
                                wide -> TypeScale.Meta
                                // 最小字号保持 12sp 可读下沿；密排 1 格仍单行省略，不挤成叠字。
                                else -> TypeScale.Meta
                            },
                            lineHeight = if (density == WallRules.Density.Big) 19.sp else TypeScale.Body,
                            fontWeight = FontWeight.Bold,
                            // 单格不换行，避免 "Deutschlandf/unk" 这种断词；双格和 Big 才允许两行。
                            maxLines = if (wide || density == WallRules.Density.Big) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isLive) {
                            Spacer(Modifier.width(4.dp))
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(Tokens.Live)
                            )
                        }
                    }
                    if (density == WallRules.Density.Big || wide) {
                        Text(
                            text = stationNowLabel(station, isLive),
                            color = if (isLive) Tokens.Accent else Tokens.T2,
                            fontSize = TypeScale.Meta,
                            lineHeight = 16.sp,
                            fontWeight = if (isLive) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = if (density == WallRules.Density.Big) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                }
            }
        }
    }
}
@Composable
internal fun StationArt(station: RadioStation, size: Int) {
    val c1 = stationColor1(station.id)
    val c2 = stationColor2(station.id)
    val artBrush = remember(c1, c2) { Brush.linearGradient(listOf(c1, c2)) }
    val logo = rememberRadioArtwork(station.favicon)
    val shape = RoundedCornerShape((size * 0.22f).dp)
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(shape)
            .background(artBrush)
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (logo != null) {
            Image(
                bitmap = logo,
                contentDescription = station.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = stationMono(station.name),
                color = Color.White.copy(alpha = 0.92f),
                fontSize = (size * 0.30f).coerceAtLeast(12f).sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
    }
}

@Composable
private fun RadioStationRow(
    vm: AppViewModel,
    station: RadioStation,
    isLive: Boolean,
    playing: Boolean,
    onOpen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(onClick = onOpen)
            .padding(horizontal = Space.M, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S),
    ) {
        StationArt(station, 52)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isLive) {
                    Box(
                        Modifier
                            .padding(end = 6.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (playing) Tokens.Live else Tokens.T3)
                    )
                }
                Text(
                    text = station.name,
                    color = if (isLive) Tokens.Accent else Tokens.T1,
                    fontSize = TypeScale.Body,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            val meta = buildList {
                if (station.country.isNotBlank()) add(station.country)
                if (station.city.isNotBlank()) add(station.city)
                if (station.tags.isNotBlank()) add(station.tags)
                if (station.bitrate > 0) add("${station.bitrate}k")
                if (station.builtin) add("内置源")
            }.joinToString(" · ")
            Text(
                text = meta.ifBlank { "网络电台" },
                color = Tokens.T3,
                fontSize = TypeScale.Meta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (isLive && playing) {
            EqualizerBars(tint = Tokens.Accent, barHeight = 12.dp)
            Spacer(Modifier.width(4.dp))
        }
        Box(
            modifier = Modifier
                .size(38.dp)
                .iconDescription(if (isLive && playing) "暂停 ${station.name}" else "播放 ${station.name}")
                .clip(CircleShape)
                .cleanClick { vm.onStationPlayClicked(station) }
                .background(if (isLive) Tokens.A22 else Tokens.A10),
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(
                kind = if (isLive && playing) MpIconKind.Pause else MpIconKind.Play,
                modifier = Modifier.size(16.dp),
                tint = if (isLive) Tokens.Accent else Tokens.T1,
            )
        }
    }
}

@Composable
private fun StationSheet(vm: AppViewModel, station: RadioStation, onDismiss: () -> Unit) {
    val live = vm.liveStation()
    val isLive = live?.id == station.id
    val playing = isLive && vm.playbackState.currentMediaId == vm.radioMediaId(station) && vm.playbackState.isPlaying
    val fav = vm.isRadioFavorite(station.id)
    val context = LocalContext.current
    val homepage = remember(station.homepage) { RadioParsing.homepageUrl(station.homepage) }
    val schedule = if (vm.radioScheduleStationId == station.id) vm.radioSchedule else null
    val scheduleLoading = vm.radioScheduleStationId == station.id && vm.radioScheduleLoading
    val scheduleError = if (vm.radioScheduleStationId == station.id) vm.radioScheduleError else null
    val scheduleUnsupported = vm.radioScheduleStationId == station.id && vm.radioScheduleUnsupported
    val scheduleFromCache = vm.radioScheduleStationId == station.id && vm.radioScheduleFromCache
    val nowPlaying = if (isLive) vm.radioNowPlayingFor(station) else null
    val artwork = rememberRadioNowArtwork(station.favicon, nowPlaying?.coverUrl, nowPlaying?.title, nowPlaying?.artist)
    LaunchedEffect(station.id) { vm.loadRadioSchedule(station) }
    var clockMs by remember(station.id) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(station.id) {
        while (true) {
            delay(30_000)
            clockMs = System.currentTimeMillis()
        }
    }
    val nowMin = remember(schedule, clockMs) {
        schedule?.let { RadioScheduleRules.minutesOfDay(clockMs, ZoneId.of(it.zoneId)) } ?: 0
    }
    GlassSheet(title = station.name, onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (artwork != null) {
                val artShape = RoundedCornerShape(Radius.Control)
                Image(
                    bitmap = artwork,
                    contentDescription = nowPlaying?.title ?: station.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(artShape)
                        .border(0.8.dp, Color.White.copy(alpha = 0.14f), artShape),
                )
            } else {
                StationArt(station, 72)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = listOf(station.country, station.city).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "网络电台" },
                    color = Tokens.T1,
                    fontSize = TypeScale.Label,
                    fontWeight = FontWeight.SemiBold,
                )
                val meta = buildList {
                    if (station.tags.isNotBlank()) add(station.tags)
                    if (station.codec.isNotBlank()) add(station.codec)
                    if (station.bitrate > 0) add("${station.bitrate} kbps")
                }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PrimaryPill(
                text = when {
                    isLive && playing -> "暂停直播"
                    isLive -> "继续直播"
                    else -> "收听直播"
                },
                icon = if (isLive && playing) MpIconKind.Pause else MpIconKind.Play,
                onClick = {
                    if (isLive) {
                        vm.togglePlay()
                    } else {
                        vm.playStation(station)
                        onDismiss()
                    }
                },
                modifier = Modifier.weight(1f),
                height = 44.dp,
                fontSize = TypeScale.Label,
            )
            PrimaryPill(
                text = if (fav) "已收藏" else "收藏",
                icon = MpIconKind.Star,
                primary = false,
                onClick = { vm.toggleRadioFavorite(station) },
                modifier = Modifier.weight(1f),
                height = 44.dp,
                fontSize = TypeScale.Label,
            )
        }
        if (station.id.startsWith("custom:")) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 2.dp),
            ) {
                PrimaryPill(
                    text = "从我的电台移除",
                    icon = MpIconKind.Close,
                    primary = false,
                    height = 38.dp,
                    fontSize = TypeScale.Caption,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        vm.removeCustomStation(station.id)
                        onDismiss()
                    },
                )
            }
        }
        if (homepage != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 2.dp),
            ) {
                PrimaryPill(
                    text = "打开电台主页",
                    icon = MpIconKind.Share,
                    primary = false,
                    height = 38.dp,
                    fontSize = TypeScale.Caption,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val opened = runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(homepage)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }.isSuccess
                        if (!opened) vm.toast("没有可打开网页的应用")
                    },
                )
            }
        }
        if (nowPlaying != null) {
            val secondary = nowPlaying.secondary
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 10.dp)
                    .semantics {
                        contentDescription = buildString {
                            append("正在播放 ").append(nowPlaying.title)
                            if (secondary.isNotBlank()) append(" · ").append(secondary)
                            if (nowPlaying.source.isNotBlank()) append(" · ").append(nowPlaying.source)
                        }
                    }
                    .padding(horizontal = Space.S, vertical = 10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(Tokens.Accent))
                    Text(
                        text = "正在播放",
                        color = Tokens.Accent,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp,
                    )
                    if (nowPlaying.source.isNotBlank()) {
                        Text(
                            text = "· ${nowPlaying.source}",
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = nowPlaying.title,
                    color = Tokens.T1,
                    fontSize = TypeScale.Body,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (secondary.isNotBlank()) {
                    Text(
                        text = secondary,
                        color = Tokens.T2,
                        fontSize = TypeScale.Meta,
                        lineHeight = 17.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        Text(
            text = "今天节目单",
            color = Tokens.T1,
            fontSize = TypeScale.Label,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 4.dp),
        )
        when {
            scheduleUnsupported -> {
                Text(
                    text = "暂无节目单",
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                )
            }
            scheduleLoading && schedule == null -> {
                Text(
                    text = "正在加载节目单…",
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
                )
            }
            scheduleError != null && schedule == null -> {
                Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp)) {
                    Text(
                        text = "节目单获取失败：$scheduleError",
                        color = Tokens.Danger,
                        fontSize = TypeScale.Meta,
                        lineHeight = 18.sp,
                    )
                    PrimaryPill(
                        text = "重试",
                        icon = MpIconKind.Refresh,
                        primary = false,
                        height = 36.dp,
                        fontSize = TypeScale.Caption,
                        onClick = { vm.loadRadioSchedule(station, force = true) },
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            schedule != null -> {
                val current = RadioScheduleRules.currentProgram(schedule, nowMin)
                val next = RadioScheduleRules.nextProgram(schedule, nowMin)
                Text(
                    text = buildString {
                        append(schedule.providerLabel).append(" · ")
                        append(RadioScheduleRules.zoneLabel(schedule.zoneId))
                        if (scheduleFromCache) append(" · 缓存")
                        if (scheduleLoading) append(" · 刷新中…")
                    },
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 2.dp),
                )
                if (current != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                            .clip(RoundedCornerShape(Radius.Control))
                            .background(Tokens.Accent.copy(alpha = 0.14f))
                            .padding(horizontal = Space.S, vertical = 10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(Tokens.Accent))
                            Text("正在播出", color = Tokens.Accent, fontSize = TypeScale.Meta, fontWeight = FontWeight.Bold, letterSpacing = 0.3.sp)
                            Text(
                                text = "还有 ${RadioScheduleRules.remainingMinutes(schedule, current, nowMin)} 分钟",
                                color = Tokens.T3,
                                fontSize = TypeScale.Meta,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.End,
                            )
                        }
                        Text(
                            text = current.title,
                            color = Tokens.T1,
                            fontSize = TypeScale.Body,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                        if (current.presenter.isNotBlank()) {
                            Text(current.presenter, color = Tokens.T2, fontSize = TypeScale.Meta, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                } else if (next != null) {
                    Text(
                        text = "即将播出 · ${RadioScheduleRules.formatClock(next.startMin)} · ${next.title}",
                        color = Tokens.T2,
                        fontSize = TypeScale.Meta,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                    )
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp)) {
                    schedule.programs.forEach { program ->
                        val timing = RadioScheduleRules.timing(schedule, program, nowMin)
                        val isNow = timing == ProgramTiming.CURRENT
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp)
                                .clip(RoundedCornerShape(Radius.Tile))
                                .background(if (isNow) Tokens.Accent.copy(alpha = 0.10f) else Color.Transparent)
                                .padding(horizontal = 8.dp, vertical = Space.S),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = RadioScheduleRules.formatClock(program.startMin),
                                color = if (isNow) Tokens.Accent else Tokens.T3,
                                fontSize = TypeScale.Meta,
                                fontWeight = if (isNow) FontWeight.Bold else FontWeight.SemiBold,
                                modifier = Modifier.width(46.dp),
                            )
                            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                Text(
                                    text = program.title,
                                    color = if (timing == ProgramTiming.PAST) Tokens.T3 else Tokens.T1,
                                    fontSize = TypeScale.Label,
                                    fontWeight = if (isNow) FontWeight.Bold else FontWeight.Medium,
                                    lineHeight = 19.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (program.presenter.isNotBlank()) {
                                    Text(
                                        text = program.presenter,
                                        color = Tokens.T3,
                                        fontSize = TypeScale.Meta,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 1.dp),
                                    )
                                }
                            }
                            Text(
                                text = RadioScheduleRules.statusText(schedule, program, nowMin),
                                color = when (timing) {
                                    ProgramTiming.CURRENT -> Tokens.Accent
                                    ProgramTiming.PAST -> Tokens.T4
                                    ProgramTiming.UPCOMING -> Tokens.T3
                                },
                                fontSize = TypeScale.Meta,
                                fontWeight = if (isNow) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun AddStationSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val canAdd = name.isNotBlank() && url.isNotBlank()
    GlassSheet(title = "添加电台", onDismiss = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AddStationField(
                value = name,
                onValueChange = { name = it },
                placeholder = "电台名称",
            )
            AddStationField(
                value = url,
                onValueChange = { url = it },
                placeholder = "https://… 直播流地址",
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrimaryPill(
                    text = "取消",
                    primary = false,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    height = 44.dp,
                    fontSize = TypeScale.Label,
                )
                PrimaryPill(
                    text = "添加",
                    icon = MpIconKind.Plus,
                    enabled = canAdd,
                    onClick = {
                        if (vm.addCustomStation(name, url)) onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    height = 44.dp,
                    fontSize = TypeScale.Label,
                )
            }
        }
    }
}

@Composable
private fun AddStationField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = Tokens.T1, fontSize = TypeScale.Body),
        cursorBrush = SolidColor(Tokens.Accent),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(Radius.Control))
                    .background(Tokens.A10)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(text = placeholder, color = Tokens.T3, fontSize = TypeScale.Label, maxLines = 1)
                }
                inner()
            }
        },
    )
}
