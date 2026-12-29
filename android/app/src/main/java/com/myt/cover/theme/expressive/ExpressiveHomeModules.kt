package com.myt.cover.theme.expressive

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.data.HomeLayoutRules
import com.myt.cover.data.HomeModule
import com.myt.cover.data.HomeModuleCategory
import com.myt.cover.data.HomeVariant
import com.myt.cover.model.Show
import com.myt.cover.reader.VocabStatus
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/** 设置「功能模块」卡内的「首页模块」入口：显示已开启数量，点开调整布局 / 添加组件浮层。 */
@Composable
internal fun ExHomeModulesEntry(
    state: ExUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val total = HomeModule.entries.size
    val enabled = HomeModule.entries.count {
        it !in state.homeHidden && exHomeModuleBlockedLabel(it, state) == null
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-modules-entry")
            .semantics { contentDescription = "首页模块，已开启 $enabled 个，共 $total 个" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = "首页模块",
            size = 16.sp,
            weight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        ExText(
            text = "$enabled/$total",
            size = 13.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            tabularNums = true,
        )
        MpIcon(MpIconKind.ChevronRight, Modifier.padding(start = 2.dp).size(18.dp), p.onSurfaceVariant)
    }
}

/**
 * 「首页模块」浮层：两级管理。
 * 1. 调整布局：只列当前首页上开启的组件，可直接拖动把手排序、× 移除；底部「添加组件」进入画廊。
 * 2. 添加组件：分类胶囊 + 两列真实缩略预览；同一组件的每个样式变体各占一张卡，选中态带勾与主色描边。
 * 所有操作即时发送意图，由 VM 落偏好，首页同步重排 / 换样式。
 */
@Composable
internal fun HomeModulesSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    var gallery by remember { mutableStateOf(false) }
    if (gallery) {
        HomeModuleGallery(state, send, onBack = { gallery = false })
    } else {
        HomeModuleLayoutEditor(state, send, onAdd = { gallery = true })
    }
}

@Composable
private fun HomeModuleLayoutEditor(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    onAdd: () -> Unit,
) {
    val p = exPalette()
    val order = HomeLayoutRules.normalizeOrder(state.homeModules)
    val blocked = HomeModule.entries.filter { exHomeModuleBlockedLabel(it, state) != null }.toSet()
    val excluded = state.homeHidden + blocked
    val visible = order.filter { it !in excluded }
    val changed = order != HomeLayoutRules.DEFAULT_ORDER ||
        state.homeHidden != HomeLayoutRules.DEFAULT_HIDDEN ||
        HomeLayoutRules.encodeStyles(state.homeStyles).isNotEmpty()
    val addable = HomeModule.entries.count { it in state.homeHidden && it !in blocked }

    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 6.dp).height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(text = "调整布局", size = 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (changed) {
            ExText(
                text = "恢复默认",
                size = 13.sp,
                weight = FontWeight.SemiBold,
                color = p.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .exClick(onClick = { send(ExIntent.ResetHomeModules) }, pressScale = 0.94f, highlight = 0.05f)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("ex-home-mod-reset")
                    .semantics { contentDescription = "恢复默认首页模块" },
            )
        }
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭首页模块",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 10.dp)
            .testTag("ex-home-module-sheet-list"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (visible.isEmpty()) {
            ExText(
                text = "首页暂无模块",
                size = 14.sp,
                weight = FontWeight.Normal,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 24.dp).testTag("ex-home-mod-empty"),
            )
        }
        visible.forEach { module ->
            HomeModuleLayoutRow(module, order, excluded, state, send)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 8.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(50))
                .background(p.primaryContainer)
                .exClick(onClick = onAdd, pressScale = 0.97f, highlight = 0.04f)
                .testTag("ex-home-mod-add")
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            MpIcon(MpIconKind.Plus, Modifier.size(18.dp), p.primary)
            Spacer(Modifier.width(8.dp))
            ExText("添加组件", size = 15.sp, weight = FontWeight.SemiBold, color = p.primary)
        }
        if (addable > 0) {
            ExText(
                text = "还有 $addable 个组件可以添加",
                size = 11.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                tabularNums = true,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun HomeModuleLayoutRow(
    module: HomeModule,
    order: List<HomeModule>,
    excluded: Set<HomeModule>,
    state: ExUiState,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    val style = HomeLayoutRules.styleOf(state.homeStyles, module)
    val variant = module.variant(style)
    val currentOrder by rememberUpdatedState(order)
    val currentExcluded by rememberUpdatedState(excluded)
    var accum by remember(module) { mutableFloatStateOf(0f) }
    val rowHeightPx = with(LocalDensity.current) { 58.dp.toPx() }

    fun moveVisibleBy(delta: Int) {
        val full = HomeLayoutRules.normalizeOrder(currentOrder)
        val vis = full.filter { it !in currentExcluded }
        val from = vis.indexOf(module)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, vis.lastIndex)
        if (to == from) return
        val fullDelta = full.indexOf(vis[to]) - full.indexOf(module)
        if (fullDelta != 0) send(ExIntent.MoveHomeModule(module, fullDelta))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .testTag("ex-home-mod-${module.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .exClick(onClick = {}, pressScale = 0.94f, highlight = 0.03f)
                .pointerInput(module) {
                    detectDragGestures(
                        onDragStart = { accum = 0f },
                        onDragEnd = { accum = 0f },
                        onDragCancel = { accum = 0f },
                    ) { change, dragAmount ->
                        change.consume()
                        accum += dragAmount.y
                        val steps = (accum / rowHeightPx).toInt()
                        if (steps != 0) {
                            val full = HomeLayoutRules.normalizeOrder(currentOrder)
                            val vis = full.filter { it !in currentExcluded }
                            val from = vis.indexOf(module)
                            if (from >= 0) {
                                val to = (from + steps).coerceIn(0, vis.lastIndex)
                                if (to != from) {
                                    val fullDelta = full.indexOf(vis[to]) - full.indexOf(module)
                                    send(ExIntent.MoveHomeModule(module, fullDelta))
                                    accum -= steps * rowHeightPx
                                } else {
                                    accum = 0f
                                }
                            }
                        }
                    }
                }
                .testTag("ex-home-mod-drag-${module.name}")
                .semantics {
                    contentDescription = "拖动排序${module.label}"
                    customActions = listOf(
                        CustomAccessibilityAction("上移${module.label}") { moveVisibleBy(-1); true },
                        CustomAccessibilityAction("下移${module.label}") { moveVisibleBy(1); true },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(18.dp)) {
                val r = 1.5.dp.toPx()
                val xs = floatArrayOf(size.width * 0.32f, size.width * 0.68f)
                val ys = floatArrayOf(size.height * 0.22f, size.height * 0.5f, size.height * 0.78f)
                xs.forEach { x -> ys.forEach { y -> drawCircle(p.onSurfaceVariant.copy(alpha = 0.7f), r, Offset(x, y)) } }
            }
        }
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape).background(p.surfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(exHomeModuleIcon(module), Modifier.size(16.dp), p.onSurfaceVariant)
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            ExText(
                text = module.label,
                size = 15.sp,
                weight = FontWeight.SemiBold,
                maxLines = 1,
            )
            if (module.allVariants.size > 1) {
                ExText(
                    text = variant.label,
                    size = 11.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    maxLines = 1,
                )
            }
        }
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "移除${module.label}",
            onClick = { send(ExIntent.ToggleHomeModule(module)) },
            size = 40.dp,
            iconSize = 16.dp,
            glass = false,
            tint = p.onSurfaceFaint,
            modifier = Modifier.testTag("ex-home-mod-remove-${module.name}"),
        )
    }
}

@Composable
private fun HomeModuleGallery(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    onBack: () -> Unit,
) {
    val p = exPalette()
    var category by remember { mutableStateOf<HomeModuleCategory?>(null) }
    val blocked = HomeModule.entries.filter { exHomeModuleBlockedLabel(it, state) != null }.associateWith {
        exHomeModuleBlockedLabel(it, state).orEmpty()
    }
    val cells = HomeModule.entries
        .filter { category == null || it.category == category }
        .flatMap { module -> module.allVariants.map { variant -> module to variant } }

    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 10.dp, top = 6.dp).height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExIconButton(
            icon = MpIconKind.Back,
            contentDescription = "返回调整布局",
            onClick = onBack,
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
            modifier = Modifier.testTag("ex-home-gallery-back"),
        )
        ExText(text = "添加组件", size = 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭添加组件",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurface,
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 2.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val tabs: List<Pair<HomeModuleCategory?, String>> =
            listOf(null to "全部") + HomeModuleCategory.entries.map { it to it.label }
        tabs.forEach { (cat, label) ->
            val selected = category == cat
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) p.primary else p.surfaceHigh)
                    .exClick(onClick = { category = cat }, pressScale = 0.95f, highlight = 0.04f)
                    .testTag("ex-home-gallery-tab-${cat?.key ?: "all"}")
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                ExText(
                    text = label,
                    size = 12.5.sp,
                    weight = FontWeight.SemiBold,
                    color = if (selected) p.onPrimary else p.onSurfaceVariant,
                )
            }
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 470.dp)
            .padding(horizontal = 14.dp)
            .testTag("ex-home-gallery-grid"),
        contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(cells, key = { "${it.first.name}:${it.second.key}" }) { cell ->
            val module = cell.first
            val variant = cell.second
            val blockedLabel = blocked[module]
            val added = module !in state.homeHidden && blockedLabel == null
            val selected = added && HomeLayoutRules.styleOf(state.homeStyles, module) == variant.key
            HomeModuleGalleryCard(
                module = module,
                variant = variant,
                state = state,
                selected = selected,
                blockedLabel = blockedLabel,
                onClick = {
                    if (blockedLabel != null) return@HomeModuleGalleryCard
                    if (selected) {
                        send(ExIntent.ToggleHomeModule(module))
                    } else {
                        if (module in state.homeHidden) send(ExIntent.ToggleHomeModule(module))
                        if (HomeLayoutRules.styleOf(state.homeStyles, module) != variant.key) {
                            send(ExIntent.SetHomeModuleStyle(module, variant.key))
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun HomeModuleGalleryCard(
    module: HomeModule,
    variant: HomeVariant,
    state: ExUiState,
    selected: Boolean,
    blockedLabel: String?,
    onClick: () -> Unit,
) {
    val p = exPalette()
    val shape = RoundedCornerShape(16.dp)
    val blocked = blockedLabel != null
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .exClick(onClick = onClick, enabled = !blocked, pressScale = 0.985f, highlight = 0.03f)
            .testTag("ex-home-gallery-${module.name}-${variant.key}")
            .semantics {
                contentDescription = when {
                    blocked -> "${module.label}，$blockedLabel"
                    selected -> "${module.label} ${variant.label}，已添加"
                    else -> "${module.label} ${variant.label}，点击添加"
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(108.dp)
                .clip(shape)
                .background(p.surfaceHigh)
                .then(if (selected) Modifier.border(1.5.dp, p.primary, shape) else Modifier),
        ) {
            Box(Modifier.fillMaxSize().padding(10.dp)) {
                if (blocked) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ExText(blockedLabel.orEmpty(), size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint, maxLines = 1,)
                    }
                } else {
                    ExHomeModulePreview(module, variant.key, state)
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            selected -> p.primary
                            blocked -> p.surfaceTop
                            else -> p.surfaceLow
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(
                    kind = if (selected) MpIconKind.Check else MpIconKind.Plus,
                    modifier = Modifier.size(14.dp),
                    tint = when {
                        selected -> p.onPrimary
                        blocked -> p.onSurfaceFaint.copy(alpha = 0.45f)
                        else -> p.onSurfaceVariant
                    },
                )
            }
        }
        ExText(
            text = if (module.allVariants.size > 1) "${module.label} · ${variant.label}" else module.label,
            size = 13.5.sp,
            weight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(start = 2.dp, top = 8.dp),
        )
        ExText(
            text = variant.description.ifBlank { module.description }.ifBlank { blockedLabel.orEmpty() },
            size = 11.sp,
            weight = FontWeight.Medium,
            color = if (selected) p.primary else p.onSurfaceFaint,
            maxLines = 1,
            modifier = Modifier.padding(start = 2.dp, top = 3.dp),
        )
    }
}

/** 父模块关闭时首页模块不可开启的原因文案；无父模块依赖返回 null。 */
private fun exHomeModuleBlockedLabel(module: HomeModule, state: ExUiState): String? = when {
    module == HomeModule.Discover && !state.moduleDiscover -> "发现模块已关闭"
    module.usesStats && !state.moduleStats -> "收听统计已关闭"
    module == HomeModule.Vocab && !state.moduleTranscript -> "文字稿与字幕已关闭"
    else -> null
}

private fun exHomeModuleIcon(module: HomeModule): MpIconKind = when (module) {
    HomeModule.Hero -> MpIconKind.Play
    HomeModule.Resume -> MpIconKind.Play
    HomeModule.Queue -> MpIconKind.List
    HomeModule.Inbox -> MpIconKind.Inbox
    HomeModule.Shows -> MpIconKind.Grid
    HomeModule.Latest -> MpIconKind.Clock
    HomeModule.Replay -> MpIconKind.Refresh
    HomeModule.Shortcuts -> MpIconKind.Star
    HomeModule.Discover -> MpIconKind.Search
    HomeModule.Calendar -> MpIconKind.Calendar
    HomeModule.Stats -> MpIconKind.Chart
    HomeModule.Vocab -> MpIconKind.Book
    HomeModule.Heatmap -> MpIconKind.Grid
    HomeModule.Milestone -> MpIconKind.Star
    HomeModule.Categories -> MpIconKind.Chart
    HomeModule.Achievements -> MpIconKind.StarFilled
    HomeModule.YearMonths -> MpIconKind.Chart
    HomeModule.RandomPick -> MpIconKind.Play
}

/* ---------------------------------------------------------------- 缩略预览 */

@Composable
private fun ExHomeModulePreview(module: HomeModule, style: String, state: ExUiState) {
    val p = exPalette()
    val stats = state.stats
    val pool = state.homePool
    val hero = state.hero
    val resume = state.resumeHistory.firstNotNullOfOrNull { it.episode } ?: hero
    val shows = pool.map { it.show }.distinctBy { it.id }

    @Composable
    fun line(modifier: Modifier = Modifier, fraction: Float = 1f, alpha: Float = 0.22f) {
        // 占位说明：占位行只表达文字块位置，不承载数据。
        Box(modifier.fillMaxWidth(fraction).height(6.dp).clip(RoundedCornerShape(50)).background(p.onSurfaceFaint.copy(alpha = alpha)))
    }

    when (module) {
        HomeModule.Hero -> {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))) {
                ExPreviewCover(show = hero?.show, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxSize(), monoSize = 18.sp)
                Box(Modifier.fillMaxSize().background(p.onSurface.copy(alpha = 0.18f)))
                Column(Modifier.align(Alignment.BottomStart).padding(8.dp)) {
                    line(Modifier.width(42.dp), 1f, 0.55f)
                    Spacer(Modifier.height(4.dp))
                    line(Modifier.width(76.dp), 1f, 0.85f)
                    Spacer(Modifier.height(4.dp))
                    line(Modifier.width(52.dp), 1f, 0.55f)
                }
            }
        }
        HomeModule.Resume -> when (style) {
            "stack" -> Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().padding(start = 14.dp, end = 2.dp, top = 2.dp).height(30.dp).clip(RoundedCornerShape(8.dp)).background(p.surfaceTop.copy(alpha = 0.55f)))
                Box(Modifier.fillMaxWidth().padding(start = 7.dp, end = 7.dp, top = 8.dp).height(36.dp).clip(RoundedCornerShape(8.dp)).background(p.surfaceTop.copy(alpha = 0.8f)))
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(10.dp)).background(p.surfaceLow).padding(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExPreviewCover(show = resume?.show, shape = RoundedCornerShape(5.dp), modifier = Modifier.size(32.dp), monoSize = 9.sp)
                    Spacer(Modifier.width(7.dp))
                    Column(Modifier.weight(1f)) {
                        line(fraction = 0.9f, alpha = 0.36f)
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(p.surfaceTop)) {
                            Box(Modifier.fillMaxWidth(0.46f).height(3.dp).clip(RoundedCornerShape(50)).background(p.primary))
                        }
                    }
                }
            }
            "compact" -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(2) { idx ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExPreviewCover(show = resume?.show, shape = RoundedCornerShape(4.dp), modifier = Modifier.size(22.dp), monoSize = 7.sp)
                        Spacer(Modifier.width(7.dp))
                        Column(Modifier.weight(1f)) {
                            line(fraction = if (idx == 0) 0.92f else 0.72f, alpha = 0.34f)
                            Spacer(Modifier.height(5.dp))
                            Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(p.surfaceTop)) {
                                Box(Modifier.fillMaxWidth(if (idx == 0) 0.4f else 0.68f).height(3.dp).clip(RoundedCornerShape(50)).background(p.primary))
                            }
                        }
                    }
                }
            }
            else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(2) { idx ->
                    Column(
                        Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(8.dp)).background(p.surfaceLow).padding(7.dp),
                    ) {
                        ExPreviewCover(show = resume?.show, shape = RoundedCornerShape(5.dp), modifier = Modifier.size(32.dp), monoSize = 9.sp)
                        Spacer(Modifier.height(7.dp))
                        line(fraction = if (idx == 0) 0.94f else 0.7f, alpha = 0.34f)
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(p.surfaceTop)) {
                            Box(Modifier.fillMaxWidth(if (idx == 0) 0.48f else 0.22f).height(3.dp).clip(RoundedCornerShape(50)).background(p.primary))
                        }
                    }
                }
            }
        }
        HomeModule.Queue -> if (style == "cards") {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(2) { idx ->
                    Column(
                        Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(8.dp)).background(p.surfaceLow).padding(6.dp),
                    ) {
                        ExPreviewCover(show = pool.getOrNull(idx)?.show, shape = RoundedCornerShape(5.dp), modifier = Modifier.size(34.dp), monoSize = 8.sp)
                        Spacer(Modifier.height(6.dp))
                        line(fraction = if (idx == 0) 0.9f else 0.64f, alpha = 0.34f)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(2) { idx ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExPreviewCover(show = pool.getOrNull(idx)?.show, shape = RoundedCornerShape(4.dp), modifier = Modifier.size(22.dp), monoSize = 7.sp)
                        Spacer(Modifier.width(7.dp))
                        Column(Modifier.weight(1f)) {
                            line(fraction = if (idx == 0) 0.9f else 0.68f, alpha = 0.34f)
                            Spacer(Modifier.height(4.dp))
                            line(fraction = 0.45f, alpha = 0.16f)
                        }
                        Spacer(Modifier.width(6.dp))
                        line(Modifier.width(18.dp), 1f, 0.18f)
                    }
                }
            }
        }
        HomeModule.Inbox -> Row(
            Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(p.secondaryContainer).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText(
                text = (state.inboxUnread.takeIf { it > 0 } ?: 3).toString(),
                size = 26.sp,
                weight = FontWeight.ExtraBold,
                color = p.onSecondaryContainer,
                tabularNums = true,
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                line(fraction = 0.88f, alpha = 0.3f)
                Spacer(Modifier.height(5.dp))
                line(fraction = 0.56f, alpha = 0.18f)
            }
        }
        HomeModule.Shows -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(4) { idx ->
                ExPreviewCover(show = shows.getOrNull(idx), shape = RoundedCornerShape(7.dp), modifier = Modifier.weight(1f).height(46.dp), monoSize = 12.sp)
            }
        }
        HomeModule.Latest -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            repeat(2) { idx ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExPreviewCover(show = pool.getOrNull(idx)?.show, shape = RoundedCornerShape(4.dp), modifier = Modifier.size(22.dp), monoSize = 7.sp)
                    Spacer(Modifier.width(7.dp))
                    Column(Modifier.weight(1f)) {
                        line(fraction = if (idx == 0) 0.94f else 0.72f, alpha = 0.34f)
                        Spacer(Modifier.height(4.dp))
                        line(fraction = 0.44f, alpha = 0.16f)
                    }
                }
            }
        }
        HomeModule.Replay -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(3) { idx ->
                Column(Modifier.weight(1f)) {
                    ExPreviewCover(show = (state.replayEpisodes.getOrNull(idx) ?: pool.getOrNull(idx))?.show, shape = RoundedCornerShape(7.dp), modifier = Modifier.fillMaxWidth().height(42.dp), monoSize = 12.sp)
                    Spacer(Modifier.height(5.dp))
                    line(fraction = 0.8f, alpha = 0.2f)
                }
            }
        }
        HomeModule.Shortcuts -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(2) { idx ->
                Column(
                    Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(8.dp)).background(p.surfaceLow).padding(9.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    ExText(
                        text = if (idx == 0) state.count(ExHomeFilter.Favorites).toString() else state.count(ExHomeFilter.Downloaded).toString(),
                        size = 20.sp,
                        weight = FontWeight.Bold,
                        tabularNums = true,
                    )
                    Spacer(Modifier.height(3.dp))
                    line(fraction = 0.56f, alpha = 0.22f)
                }
            }
        }
        HomeModule.Discover -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(p.surfaceLow), contentAlignment = Alignment.Center) {
                MpIcon(MpIconKind.Grid, Modifier.size(15.dp), p.primary)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                ExText("发现新节目", size = 12.sp, weight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                line(fraction = 0.62f, alpha = 0.18f)
            }
        }
        HomeModule.Calendar -> if (style == "week") {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    repeat(7) { idx ->
                        Box(
                            Modifier.size(18.dp).clip(CircleShape).background(if (idx == 2) p.primary else p.surfaceLow),
                            contentAlignment = Alignment.Center,
                        ) {
                            ExText((if (idx == 2) 17 else 15 + idx).toString(), size = 8.sp, weight = FontWeight.Medium, color = if (idx == 2) p.onPrimary else p.onSurfaceVariant, tabularNums = true)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExPreviewCover(show = state.calendar.predictions.firstOrNull()?.show, shape = RoundedCornerShape(4.dp), modifier = Modifier.size(20.dp), monoSize = 7.sp)
                    Spacer(Modifier.width(6.dp))
                    line(fraction = 0.64f, alpha = 0.28f)
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                repeat(2) { idx ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExPreviewCover(show = state.calendar.predictions.getOrNull(idx)?.show ?: pool.getOrNull(idx)?.show, shape = RoundedCornerShape(4.dp), modifier = Modifier.size(22.dp), monoSize = 7.sp)
                        Spacer(Modifier.width(7.dp))
                        Column(Modifier.weight(1f)) {
                            line(fraction = if (idx == 0) 0.86f else 0.66f, alpha = 0.34f)
                            Spacer(Modifier.height(4.dp))
                            line(fraction = 0.4f, alpha = 0.16f)
                        }
                    }
                }
            }
        }
        HomeModule.Stats -> when (style) {
            "ring" -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Box(Modifier.size(68.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 5.dp.toPx()
                        drawArc(p.surfaceTop, 135f, 270f, false, Offset(stroke / 2, stroke / 2), Size(size.width - stroke, size.height - stroke), style = Stroke(stroke, cap = StrokeCap.Round))
                        drawArc(p.primary, 135f, 270f * 0.62f, false, Offset(stroke / 2, stroke / 2), Size(size.width - stroke, size.height - stroke), style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    val (v, u) = ExFormat.listenedValue(stats?.weekBars?.sumOf { it.totalMs } ?: 3_600_000L)
                    Row(verticalAlignment = Alignment.Bottom) {
                        ExText(v, size = 15.sp, weight = FontWeight.ExtraBold, tabularNums = true, maxLines = 1)
                        ExText(u.take(1), size = 8.sp, color = p.onSurfaceVariant)
                    }
                }
            }
            "bars" -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                val heights = listOf(0.2f, 0.42f, 0.7f, 0.34f, 0.56f, 0.16f, 0.94f)
                heights.forEachIndexed { idx, h ->
                    Box(
                        Modifier.weight(1f).fillMaxHeight(h).clip(RoundedCornerShape(50))
                            .background(if (idx == 6) p.primary else p.primary.copy(alpha = 0.38f))
                    )
                }
            }
            else -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                val values = stats?.let { listOf(ExFormat.listenedValue(it.weekBars.sumOf { b -> b.totalMs }).first, it.streakDays.toString(), it.monthFinished.toString()) }
                    ?: listOf("3.5", "5", "12")
                values.forEachIndexed { idx, value ->
                    Column(Modifier.weight(1f)) {
                        ExText(value, size = 17.sp, weight = FontWeight.ExtraBold, tabularNums = true, maxLines = 1)
                        Spacer(Modifier.height(5.dp))
                        line(fraction = 0.66f, alpha = 0.2f)
                    }
                    if (idx < values.lastIndex) Spacer(Modifier.width(8.dp))
                }
            }
        }
        HomeModule.Vocab -> {
            val word = state.vocab.firstOrNull { it.status == VocabStatus.Learning }?.word ?: "生词"
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                ExText(word, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 1,)
                Spacer(Modifier.height(8.dp))
                line(fraction = 0.9f, alpha = 0.24f)
                Spacer(Modifier.height(6.dp))
                line(fraction = 0.62f, alpha = 0.16f)
            }
        }
        HomeModule.Heatmap -> {
            val heat = stats?.heatDays.orEmpty()
            Canvas(Modifier.fillMaxSize()) {
                val cols = 14
                val rows = 5
                val gap = 2.dp.toPx()
                val cw = (size.width - gap * (cols - 1)) / cols
                val ch = (size.height - gap * (rows - 1)) / rows
                for (i in 0 until cols * rows) {
                    val col = i / rows
                    val row = i % rows
                    val day = heat.getOrNull((heat.size - cols * rows + i).coerceAtLeast(0))
                    val color = when {
                        day == null || day.totalMs <= 0L -> p.surfaceLow
                        i % 4 == 0 -> p.primary
                        i % 3 == 0 -> p.primary.copy(alpha = 0.68f)
                        else -> p.primary.copy(alpha = 0.34f)
                    }
                    drawRoundRect(color, Offset(col * (cw + gap), row * (ch + gap)), Size(cw, ch), CornerRadius(cw * 0.25f, ch * 0.25f))
                }
            }
        }
        HomeModule.Milestone -> {
            val (v, u) = ExFormat.listenedValue(stats?.totalMs ?: 41_400_000L)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.Bottom) {
                    ExText(v, size = 24.sp, weight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, tabularNums = true, maxLines = 1)
                    ExText(u, size = 9.sp, color = p.onSurfaceVariant, modifier = Modifier.padding(start = 3.dp, bottom = 4.dp), maxLines = 1)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(3) { line(Modifier.width(30.dp), 1f, 0.2f) }
                }
            }
        }
        HomeModule.Categories -> {
            val cats = remember(stats) {
                stats?.topShows.orEmpty().groupBy { it.cat.ifBlank { "未分类" } }
                    .map { (cat, list) -> cat to list.sumOf { it.listenedMs } }
                    .sortedByDescending { it.second }.take(3)
            }
            val fracs = if (cats.isEmpty()) listOf(0.9f, 0.64f, 0.42f) else cats.map { it.second.toFloat() / (cats.maxOf { c -> c.second }.coerceAtLeast(1L)) }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterVertically)) {
                fracs.forEach { frac ->
                    Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50)).background(p.surfaceLow)) {
                        Box(Modifier.fillMaxWidth(frac.coerceIn(0.1f, 1f)).height(7.dp).clip(RoundedCornerShape(50)).background(p.primary))
                    }
                }
            }
        }
        HomeModule.Achievements -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            repeat(3) { idx ->
                val on = idx != 2
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(if (on) p.primaryContainer else p.surfaceLow),
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(if (on) MpIconKind.Check else MpIconKind.Star, Modifier.size(15.dp), if (on) p.primary else p.onSurfaceFaint)
                }
                if (idx < 2) Spacer(Modifier.width(10.dp))
            }
        }
        HomeModule.YearMonths -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            val months = stats?.yearMonths?.takeIf { it.isNotEmpty() }
            val fracs = months?.map { it.totalMs.toFloat() / (months.maxOf { m -> m.totalMs }.coerceAtLeast(1L)) }
                ?: listOf(0.1f, 0.2f, 0.1f, 0.3f, 0.25f, 0.1f, 0.4f, 0.3f, 0.5f, 0.2f, 0.6f, 0.9f)
            repeat(12) { idx ->
                val frac = fracs.getOrNull(idx) ?: 0f
                Box(
                    Modifier.weight(1f).fillMaxHeight(frac.coerceAtLeast(0.08f)).clip(RoundedCornerShape(50))
                        .background(if (idx == 11) p.primary else p.primary.copy(alpha = 0.36f))
                )
            }
        }
        HomeModule.RandomPick -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            ExPreviewCover(show = pool.firstOrNull()?.show, shape = RoundedCornerShape(7.dp), modifier = Modifier.size(44.dp), monoSize = 11.sp)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                line(fraction = 0.94f, alpha = 0.34f)
                Spacer(Modifier.height(5.dp))
                line(fraction = 0.68f, alpha = 0.28f)
                Spacer(Modifier.height(5.dp))
                line(fraction = 0.42f, alpha = 0.16f)
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(24.dp).clip(CircleShape).background(p.primary), contentAlignment = Alignment.Center) {
                MpIcon(MpIconKind.Play, Modifier.size(11.dp), p.onPrimary)
            }
        }
    }
}
/** 预览用封面：数据为空时画中性占位块，不伪造节目封面。 */
@Composable
private fun ExPreviewCover(
    show: Show?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(4.dp),
    monoSize: TextUnit = 12.sp,
) {
    if (show != null) {
        ExCover(show = show, modifier = modifier, shape = shape, monoSize = monoSize)
    } else {
        val p = exPalette()
        Box(modifier.clip(shape).background(p.surfaceLow), contentAlignment = Alignment.Center) {
            MpIcon(MpIconKind.Play, Modifier.size(14.dp), p.onSurfaceFaint.copy(alpha = 0.5f))
        }
    }
}


