package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/**
 * 独立底部浮层（榜单、榜单预览、本地文件、年鉴节目预览）的统一进出外壳：
 * 遮罩淡入淡出、面板自底部上滑；关闭「界面动效」时直接出现 / 消失。
 * 退出期间 [content] 需继续渲染最后一帧，调用方用 lastXxx 状态保留。
 */
@Composable
internal fun ExOverlaySheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    scrimModifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val matterOn = motionOn && LocalExpressiveMatter.current
    val drag = rememberExSheetDragState(onDismiss = onDismiss)
    androidx.compose.runtime.LaunchedEffect(visible) {
        // 只在打开时复位：关闭退场期间保留拖拽位移，避免面板先跳回原位再滑出。
        if (visible) drag.reset()
    }
    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.matchParentSize(),
            enter = if (motionOn) fadeIn(tween(Motion.REVEAL, easing = Motion.Decel)) else EnterTransition.None,
            exit = if (motionOn) fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) else ExitTransition.None,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(scrimModifier)
                    .background(p.scrim)
                    .exClick(onClick = onDismiss, role = null, pressScale = 1f, highlight = 0f)
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.matchParentSize(),
            enter = if (motionOn) {
                if (matterOn) {
                    slideInVertically(
                        animationSpec = tween(Motion.SLOW, easing = Motion.Decel),
                        initialOffsetY = { it },
                    )
                } else {
                    fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                        slideInVertically(
                            animationSpec = tween(Motion.BASE, easing = Motion.Decel),
                            initialOffsetY = { it / 8 },
                        )
                }
            } else {
                EnterTransition.None
            },
            exit = if (motionOn) {
                if (matterOn) {
                    slideOutVertically(
                        animationSpec = tween(Motion.EXIT, easing = Motion.Accel),
                        targetOffsetY = { it },
                    )
                } else {
                    fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                        slideOutVertically(
                            animationSpec = tween(Motion.EXIT, easing = Motion.Accel),
                            targetOffsetY = { it / 8 },
                        )
                }
            } else {
                ExitTransition.None
            },
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Box(
                    modifier = Modifier
                        .testTag("ex-overlay-sheet")
                        .exSheetDrag(drag)
                        .graphicsLayer { translationY = drag.offsetY },
                ) {
                    ExNoBackdrop { content() }
                }
            }
        }
    }
}

/** 播放队列：标题 + 总时长 / 清空 + 当前集高亮与跳动条 / 单行移出；点按切集并进入播放页。 */
@Composable
internal fun QueueSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val upcoming = state.queue.filter { it.id != state.nowPlayingId }
    val summary = listOfNotNull(
        if (upcoming.isEmpty()) "暂无待播" else "接下来 ${upcoming.size} 个单集",
        ExFormat.durationSummary(upcoming.sumOf { it.durationMs }).takeIf { it.isNotEmpty() && upcoming.isNotEmpty() },
    ).joinToString(" · ")
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(state.queue.size) { if (state.queue.isEmpty()) confirmClear = false }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 6.dp).height(58.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            ExText("播放队列", size = 18.sp, weight = FontWeight.SemiBold)
            ExText(summary, size = 13.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant, maxLines = 1)
        }
        if (state.queue.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (confirmClear) p.surfaceHigh else Color.Transparent)
                    .exClick(
                        onClick = {
                            if (confirmClear) {
                                confirmClear = false
                                send(ExIntent.ClearQueue)
                            } else {
                                confirmClear = true
                            }
                        },
                        pressScale = 0.95f,
                        highlight = 0.05f,
                    )
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                ExText(
                    if (confirmClear) "确认清空" else "清空",
                    size = 12.5.sp,
                    weight = FontWeight.SemiBold,
                    color = if (confirmClear) p.primary else p.onSurfaceVariant,
                )
            }
            Spacer(Modifier.size(4.dp))
        }
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭播放队列",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
    if (state.queueUndo) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(p.surfaceTop)
                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText("队列已清空", size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.weight(1f))
            ExChip(text = "撤销", onClick = { send(ExIntent.UndoClearQueue) }, selected = true, height = 30.dp, horizontalPadding = 12.dp)
        }
    }
    // 正在播放：和经典 QueueScreen 顶部「正在播放」卡同口径——把当前集单独提出来，队列只放「接下来」。
    val now = state.nowPlaying
    if (now != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = ExPageGutter, end = ExPageGutter, top = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExCover(show = now.show, modifier = Modifier.size(46.dp), shape = RoundedCornerShape(4.dp), monoSize = 13.sp)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                ExText(
                    text = now.show.name,
                    size = 11.5.sp,
                    weight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    color = p.primary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                ExText(
                    text = now.episode.title,
                    size = 14.5.sp,
                    weight = FontWeight.SemiBold,
                    maxLines = 2,
                    lineHeight = 18.5.sp,
                    letterSpacing = (-0.1).sp,
                )
            }
            Spacer(Modifier.size(8.dp))
            ExIconButton(
                icon = if (state.isPlaying) MpIconKind.Pause else MpIconKind.Play,
                contentDescription = if (state.isPlaying) "暂停" else "继续播放",
                onClick = {
                    send(if (state.isPlaying) ExIntent.TogglePlay else ExIntent.PlayEpisode(now.id, openPlayer = true))
                },
                size = 38.dp,
                iconSize = 17.dp,
                container = p.primary,
                tint = p.onPrimary,
            )
        }
    }
    // 队列在未手动排队时会退到全量单集（真实目录 280 集），必须懒加载；高度封顶避免小屏撑破 Sheet。
    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (state.queue.isEmpty()) {
            item(key = "queue-empty") {
                Column(Modifier.fillMaxWidth().padding(start = 6.dp, top = 12.dp, bottom = 20.dp)) {
                    ExText(text = "队列为空", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                    Spacer(Modifier.height(12.dp))
                    if (state.moduleDiscover) {
                        ExChip(
                            text = "去发现",
                            onClick = { send(ExIntent.OpenDiscover) },
                        )
                    }
                }
            }
        }
        itemsIndexed(state.queue, key = { _, item -> item.id }, contentType = { _, _ -> "queue" }) { idx, item ->
            val active = item.id == state.nowPlayingId
            var dragAcc by remember(item.id) { mutableFloatStateOf(0f) }
            val rowBg by animateColorAsState(
                targetValue = if (active) p.surfaceTop else Color.Transparent,
                animationSpec = if (motionOn) tween(Motion.CONTROL, easing = Motion.Std) else snap(),
                label = "queueRowBg",
            )
            val rowCorner by animateDpAsState(
                targetValue = if (active) 4.dp else 18.dp,
                animationSpec = if (motionOn) tween(Motion.CONTROL, easing = Motion.Std) else snap(),
                label = "queueRowCorner",
            )
            Row(
                modifier = Modifier
                    .then(exAnimateItem())
                    .fillMaxWidth()
                    .graphicsLayer { translationY = dragAcc }
                    .clip(RoundedCornerShape(rowCorner))
                    .background(rowBg)
                    .pointerInput(item.id, idx, state.queue.size) {
                        val step = 62.dp.toPx()
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragAcc = 0f },
                            onDragEnd = { dragAcc = 0f },
                            onDragCancel = { dragAcc = 0f },
                            onDrag = { change, amount ->
                                change.consume()
                                dragAcc = (dragAcc + amount.y).coerceIn(-step * 1.2f, step * 1.2f)
                                if (dragAcc > step && idx < state.queue.lastIndex) {
                                    send(ExIntent.MoveQueue(idx, idx + 1))
                                    dragAcc = 0f
                                } else if (dragAcc < -step && idx > 0) {
                                    send(ExIntent.MoveQueue(idx, idx - 1))
                                    dragAcc = 0f
                                }
                            },
                        )
                    }
                    .exClick(onClick = { send(ExIntent.PlayEpisode(item.id, openPlayer = true)) }, pressScale = 0.985f, highlight = 0.04f)
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExCover(show = item.show, modifier = Modifier.size(46.dp), shape = RoundedCornerShape(4.dp), monoSize = 13.sp)
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    ExText(
                        text = item.episode.title,
                        size = 14.sp,
                        weight = FontWeight.SemiBold,
                        maxLines = 1,
                        color = p.onSurface,
                    )
                    Spacer(Modifier.height(3.dp))
                    ExText(
                        text = listOf(item.show.name, item.numberLabel, ExFormat.clock(item.durationMs))
                            .filter { it.isNotEmpty() }
                            .joinToString(" · "),
                        size = 12.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.size(8.dp))
                if (active) {
                    ExEqBars(playing = state.isPlaying, tint = p.primary, height = 16.dp)
                    Spacer(Modifier.size(2.dp))
                }
                // 上移 / 下移：对齐经典 QueueScreen 的行内重排；首尾置灰禁用。
                val canUp = idx > 0
                val canDown = idx < state.queue.lastIndex
                val arrowTint = if (active) p.onSurface else p.onSurfaceVariant
                val dimTint = if (active) p.onSurface.copy(alpha = 0.30f) else p.onSurfaceFaint.copy(alpha = 0.45f)
                ExIconButton(
                    icon = MpIconKind.ChevronDown,
                    contentDescription = "上移 ${item.episode.title}",
                    onClick = { send(ExIntent.MoveQueue(idx, idx - 1)) },
                    modifier = Modifier.graphicsLayer { rotationZ = 180f },
                    size = 30.dp,
                    iconSize = 13.dp,
                    glass = false,
                    tint = if (canUp) arrowTint else dimTint,
                    enabled = canUp,
                )
                ExIconButton(
                    icon = MpIconKind.ChevronDown,
                    contentDescription = "下移 ${item.episode.title}",
                    onClick = { send(ExIntent.MoveQueue(idx, idx + 1)) },
                    size = 30.dp,
                    iconSize = 13.dp,
                    glass = false,
                    tint = if (canDown) arrowTint else dimTint,
                    enabled = canDown,
                )
                ExIconButton(
                    icon = MpIconKind.Close,
                    contentDescription = "移出队列",
                    onClick = { send(ExIntent.RemoveFromQueue(item.id)) },
                    size = 34.dp,
                    iconSize = 15.dp,
                    glass = false,
                    tint = if (active) p.onSurface.copy(alpha = 0.72f) else p.onSurfaceVariant,
                )
            }
        }
    }
}

/** 全部功能：9 个入口（3×3）全部落在一个真实意图上（切集 / 跳页 / 改状态），不摆演示占位。 */
@Composable
internal fun FeaturesSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val ep = state.nowPlaying
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 4.dp).height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText("全部功能", size = 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭全部功能",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
    // 入口较多（9 格 + 16 行宽条），内区限高可滚动，标题行固定在顶部；对齐经典全部功能浮层的滚动列表。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 660.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp)
            .padding(bottom = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FeatureCell("播放队列", { tint -> MpIcon(MpIconKind.QueueAdd, Modifier.size(22.dp), tint) }, Modifier.weight(1f)) {
                send(ExIntent.OpenQueue)
            }
            if (state.moduleTranscript) {
                FeatureCell("文字稿", { tint -> ExGlyph(ExGlyphKind.Captions, Modifier, tint, 22.dp) }, Modifier.weight(1f)) {
                    send(ExIntent.OpenTranscript)
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
            FeatureCell("搜索", { tint -> MpIcon(MpIconKind.Search, Modifier.size(21.dp), tint) }, Modifier.weight(1f)) {
                send(ExIntent.OpenSearch)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FeatureCell("设置", { tint -> MpIcon(MpIconKind.Gear, Modifier.size(22.dp), tint) }, Modifier.weight(1f)) {
                send(ExIntent.OpenSettings)
            }
            FeatureCell(
                if (state.inQueue) "已在队列" else "加入队列",
                { tint -> MpIcon(MpIconKind.List, Modifier.size(22.dp), tint) },
                Modifier.weight(1f),
                selected = state.inQueue,
            ) {
                send(ExIntent.ToggleQueue)
            }
            FeatureCell("倍速 ${ExFormat.speedLabel(state.speed)}", { tint -> MpIcon(MpIconKind.Speed, Modifier.size(22.dp), tint) }, Modifier.weight(1f)) {
                send(ExIntent.CycleSpeed)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FeatureCell(state.sleepLabel ?: "睡眠定时", { tint -> MpIcon(MpIconKind.Sleep, Modifier.size(22.dp), tint) }, Modifier.weight(1f), selected = state.sleepLabel != null) {
                send(ExIntent.ToggleSleepTimer)
            }
            FeatureCell(if (ep?.isDownloaded == true) "已下载" else "下载", { tint -> MpIcon(MpIconKind.Download, Modifier.size(22.dp), tint) }, Modifier.weight(1f), selected = ep?.isDownloaded == true) {
                send(ExIntent.ToggleDownload)
            }
            FeatureCell(
                if (state.liked) "已喜欢" else "喜欢",
                { tint -> ExGlyph(if (state.liked) ExGlyphKind.HeartFilled else ExGlyphKind.Heart, Modifier, tint, 22.dp) },
                Modifier.weight(1f),
                selected = state.liked,
            ) {
                send(ExIntent.ToggleLiked)
            }
        }
        Spacer(Modifier.height(4.dp))
        // 宽条入口：承接经典的「我的 → 资料」二级页（发现 / 收藏单集 / 摘录与笔记 / 本地文件 / 下载管理）。
        FeatureWideRow("播放页", MpIconKind.Play) { send(ExIntent.OpenPlayer) }
        FeatureWideRow("我的", MpIconKind.Person) { send(ExIntent.OpenMe) }
        if (state.moduleDiscover) {
            FeatureWideRow("发现", MpIconKind.Grid) { send(ExIntent.OpenDiscover) }
        }
        FeatureWideRow("全部节目", MpIconKind.List) { send(ExIntent.OpenAllShows) }
        FeatureWideRow("我的播客", MpIconKind.List) { send(ExIntent.OpenLibrary) }
        FeatureWideRow("电台", MpIconKind.Radio) { send(ExIntent.OpenRadio) }
        FeatureWideRow("收藏单集", MpIconKind.Star) { send(ExIntent.OpenFavorites) }
        if (state.moduleVideo) {
            FeatureWideRow("视频播放", MpIconKind.Play) { send(ExIntent.OpenVideo(null)) }
        }
        if (state.moduleTranscript) {
            FeatureWideRow("阅读页", MpIconKind.Book) { send(ExIntent.OpenTranscript) }
        }
        if (state.moduleNotes) {
            FeatureWideRow("摘录与笔记", MpIconKind.Quote) { send(ExIntent.OpenNotes) }
        }
        if (state.cardsEnabled) {
            FeatureWideRow("学习卡片", MpIconKind.Book) { send(ExIntent.OpenCards) }
        }
        if (state.moduleLocal) {
            FeatureWideRow("本地文件", MpIconKind.Folder) { send(ExIntent.OpenLocalFiles) }
        }
        FeatureWideRow("下载管理", MpIconKind.Download) { send(ExIntent.OpenDownloads) }
        FeatureWideRow("主题外观", MpIconKind.Palette) { send(ExIntent.OpenSettingsAt(ExSettingsCard.Appearance)) }
        FeatureWideRow("内置插件", MpIconKind.Plug) { send(ExIntent.OpenSettingsAt(ExSettingsCard.Plugins)) }
        FeatureWideRow("关于与诊断", MpIconKind.Info) { send(ExIntent.OpenSettingsAt(ExSettingsCard.About)) }
    }
}

@Composable
private fun FeatureCell(
    label: String,
    icon: @Composable (Color) -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val p = exPalette()
    val shape = RoundedCornerShape(18.dp)
    val spec = if (exMicroMotionOn()) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val fill by animateColorAsState(
        targetValue = if (selected) p.primary.copy(alpha = 0.14f) else Color.Transparent,
        animationSpec = spec,
        label = "featureFill",
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) p.primary else p.onSurface,
        animationSpec = spec,
        label = "featureIcon",
    )
    val labelTint by animateColorAsState(
        targetValue = if (selected) p.primary else p.onSurface,
        animationSpec = spec,
        label = "featureLabel",
    )
    Column(
        modifier = modifier
            .height(80.dp)
            .exGlass(shape, 18.dp)
            .clip(shape)
            .background(fill)
            .exClick(onClick = onClick, pressScale = 0.96f, highlight = 0.05f)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        icon(iconTint)
        Spacer(Modifier.height(7.dp))
        ExText(
            text = label,
            size = 12.sp,
            weight = FontWeight.SemiBold,
            maxLines = 1,
            color = labelTint,
        )
    }
}

/** 「全部功能」宽条入口：独立圆角容器与统一 8dp 行距，避免和九宫格挤在一起。 */
@Composable
private fun FeatureWideRow(
    label: String,
    icon: MpIconKind,
    onClick: () -> Unit,
) {
    val p = exPalette()
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .height(54.dp)
            .exGlass(shape, 18.dp)
            .clip(shape)
            .exClick(onClick = onClick, pressScale = 0.97f)
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MpIcon(icon, Modifier.size(20.dp), p.onSurface)
        Spacer(Modifier.size(11.dp))
        ExText(label, size = 15.5.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        MpIcon(
            MpIconKind.ChevronDown,
            Modifier.size(16.dp).graphicsLayer { rotationZ = -90f },
            p.onSurfaceFaint,
        )
    }
}