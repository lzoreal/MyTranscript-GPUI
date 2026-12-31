package com.myt.cover.theme.expressive

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.data.DockItem
import com.myt.cover.data.DockLayoutRules
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/**
 * 表现力底栏自定义的公共派生：可用页签、实际显示顺序、页签与一级画面的对应。
 * 底栏渲染（[ExDock]）、页面横滑顺序与设置浮层共用同一套规则，避免多处各算一遍。
 */
internal fun exDockAvailable(state: ExUiState): Set<DockItem> =
    DockLayoutRules.available(state.moduleDiscover, state.extras.musicHomeAvailable)

internal fun exDockVisibleItems(state: ExUiState): List<DockItem> =
    DockLayoutRules.visibleOrder(state.dockOrder, state.dockHidden, exDockAvailable(state))

internal fun DockItem.exDockView(): ExView = when (this) {
    DockItem.Home -> ExView.Home
    DockItem.Radio -> ExView.Radio
    DockItem.Discover -> ExView.Discover
    DockItem.Music -> ExView.Music
}

internal fun exDockItemOf(view: ExView): DockItem? = when (view) {
    ExView.Home -> DockItem.Home
    ExView.Radio -> DockItem.Radio
    ExView.Discover -> DockItem.Discover
    ExView.Music -> DockItem.Music
    else -> null
}

internal fun DockItem.exDockTag(): String = when (this) {
    DockItem.Home -> "ex-dock-podcasts"
    DockItem.Radio -> "ex-dock-radio"
    DockItem.Discover -> "ex-dock-discover"
    DockItem.Music -> "ex-dock-music"
}

internal fun DockItem.exDockAnchorKey(): String = when (this) {
    DockItem.Home -> "podcasts"
    DockItem.Radio -> "radio"
    DockItem.Discover -> "discover"
    DockItem.Music -> "music"
}

internal fun DockItem.exDockOpenIntent(): ExIntent = when (this) {
    DockItem.Home -> ExIntent.OpenHome
    DockItem.Radio -> ExIntent.OpenRadio
    DockItem.Discover -> ExIntent.OpenDiscover
    DockItem.Music -> ExIntent.OpenMusic
}

/** 页签当前不可用的原因（UI 状态标签）；可用返回 null。音乐插件关闭时整行隐藏，不展示占位文案。 */
private fun exDockBlockedLabel(item: DockItem, state: ExUiState): String? = when (item) {
    DockItem.Discover -> if (!state.moduleDiscover) "模块已关闭" else null
    DockItem.Music -> null
    else -> null
}

/** 设置 → 外观与主题「底栏」摘要：按实际显示顺序拼出页签名称。 */
internal fun exDockSummary(state: ExUiState): String =
    exDockVisibleItems(state).joinToString("·") { it.label }

/**
 * 「底栏」配置浮层：拖动把手调整页签顺序，开关控制页签显隐，另有一行控制独立搜索圆钮。
 * 所有操作即时发送意图由 VM 落偏好；播客固定显示，模块关闭 / 无音源的页签置灰并显示状态文案。
 */
@Composable
internal fun DockSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val fullOrder = DockLayoutRules.normalizeOrder(state.dockOrder)
    // 音乐插件关闭时，底栏配置里也不保留「音乐」行或置灰占位。
    val order = if (state.extras.musicHomeAvailable) fullOrder else fullOrder.filterNot { it == DockItem.Music }
    val changed = fullOrder != DockLayoutRules.DEFAULT_ORDER ||
        state.dockHidden != DockLayoutRules.DEFAULT_HIDDEN ||
        state.dockSearchVisible != DockLayoutRules.DEFAULT_SEARCH_VISIBLE
    fun moveVisible(item: DockItem, delta: Int) {
        val from = order.indexOf(item)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, order.lastIndex)
        if (to == from) return
        // 以可见列表的相邻项为目标，换算到完整顺序里的位移，避免跨过已隐藏的音乐入口时位移落空。
        val fullDelta = fullOrder.indexOf(order[to]) - fullOrder.indexOf(item)
        if (fullDelta != 0) send(ExIntent.MoveDockItem(item, fullDelta))
    }
    val reorder = rememberExReorderController(visible = order, stepDp = 58.dp) { item, delta ->
        moveVisible(item, delta)
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 6.dp).height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(text = "底栏", size = 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (changed) {
            ExText(
                text = "恢复默认",
                size = 13.sp,
                weight = FontWeight.SemiBold,
                color = p.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .exClick(onClick = { send(ExIntent.ResetDock) }, pressScale = 0.94f, highlight = 0.05f)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("ex-dock-reset")
                    .semantics { contentDescription = "恢复默认底栏" },
            )
        }
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭底栏设置",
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
            .heightIn(max = 440.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 10.dp)
            .testTag("ex-dock-sheet-list"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        order.forEachIndexed { index, item ->
            key(item) { DockLayoutRow(item, index, order, fullOrder, state, send, reorder) }
        }
        DockSearchRow(state, send)
    }
    Box(Modifier.height(14.dp))
}

@Composable
private fun DockLayoutRow(
    item: DockItem,
    index: Int,
    order: List<DockItem>,
    fullOrder: List<DockItem>,
    state: ExUiState,
    send: (ExIntent) -> Unit,
    reorder: ExReorderController<DockItem>,
) {
    val p = exPalette()
    val blocked = exDockBlockedLabel(item, state)
    val fixed = item == DockLayoutRules.FIXED_ITEM
    val currentOrder by rememberUpdatedState(order)
    val currentFullOrder by rememberUpdatedState(fullOrder)
    val isDragging = reorder.dragging == item

    fun moveBy(delta: Int) {
        val visible = currentOrder
        val from = visible.indexOf(item)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, visible.lastIndex)
        if (to == from) return
        val all = DockLayoutRules.normalizeOrder(currentFullOrder)
        // 以可见列表的相邻项为目标换算完整顺序位移，音乐行隐藏时也能落到正确位置。
        val fullDelta = all.indexOf(visible[to]) - all.indexOf(item)
        if (fullDelta != 0) send(ExIntent.MoveDockItem(item, fullDelta))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .exReorderItem(reorder, item, index)
            .then(
                if (isDragging) Modifier.background(p.surfaceHigh, RoundedCornerShape(16.dp)) else Modifier,
            )
            .testTag("ex-dock-row-${item.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .exClick(onClick = {}, pressScale = 0.94f, highlight = 0.03f)
                .exReorderDragHandle(reorder, item)
                .testTag("ex-dock-drag-${item.name}")
                .semantics {
                    contentDescription = "拖动排序${item.label}"
                    customActions = listOf(
                        CustomAccessibilityAction("上移${item.label}") { moveBy(-1); true },
                        CustomAccessibilityAction("下移${item.label}") { moveBy(1); true },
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
            DockItemIcon(item, p.onSurfaceVariant)
        }
        ExText(
            text = item.label,
            size = 15.sp,
            weight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.weight(1f).padding(start = 10.dp),
        )
        when {
            fixed -> ExText(
                text = "固定",
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                modifier = Modifier
                    .padding(horizontal = 10.dp)
                    .testTag("ex-dock-fixed-${item.name}"),
            )
            blocked != null -> ExText(
                text = blocked,
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                modifier = Modifier
                    .padding(horizontal = 10.dp)
                    .testTag("ex-dock-blocked-${item.name}"),
            )
            else -> {
                val checked = item !in state.dockHidden
                Switch(
                    checked = checked,
                    onCheckedChange = { send(ExIntent.ToggleDockItem(item)) },
                    modifier = Modifier
                        .testTag("ex-dock-toggle-${item.name}")
                        .semantics { contentDescription = (if (checked) "隐藏" else "显示") + item.label },
                    colors = exDockSwitchColors(p),
                )
            }
        }
    }
}

@Composable
private fun DockSearchRow(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .testTag("ex-dock-search-row"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 与页签行图标列对齐（没有拖动把手；左侧留出同样的 40dp 把手位，保持图标同轴）。
        Box(Modifier.size(40.dp))
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape).background(p.surfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(MpIconKind.Search, Modifier.size(16.dp), p.onSurfaceVariant)
        }
        ExText(
            text = "搜索按钮",
            size = 15.sp,
            weight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.weight(1f).padding(start = 10.dp),
        )
        val checked = state.dockSearchVisible
        Switch(
            checked = checked,
            onCheckedChange = { send(ExIntent.SetDockSearchVisible(it)) },
            modifier = Modifier
                .testTag("ex-dock-search-toggle")
                .semantics { contentDescription = if (checked) "隐藏搜索按钮" else "显示搜索按钮" },
            colors = exDockSwitchColors(p),
        )
    }
}

@Composable
private fun DockItemIcon(item: DockItem, tint: Color) {
    when (item) {
        DockItem.Home -> ExGlyph(ExGlyphKind.Headphones, Modifier, tint, 16.dp)
        DockItem.Radio -> MpIcon(MpIconKind.Radio, Modifier.size(16.dp), tint)
        DockItem.Discover -> MpIcon(MpIconKind.Grid, Modifier.size(16.dp), tint)
        DockItem.Music -> MpIcon(MpIconKind.Music, Modifier.size(16.dp), tint)
    }
}

@Composable
private fun exDockSwitchColors(p: ExpressivePalette) = SwitchDefaults.colors(
    checkedThumbColor = p.onPrimary,
    checkedTrackColor = p.primary,
    checkedBorderColor = Color.Transparent,
    uncheckedThumbColor = p.onSurface.copy(alpha = 0.92f),
    uncheckedTrackColor = p.surfaceHigh,
    uncheckedBorderColor = p.onSurfaceFaint.copy(alpha = 0.5f),
)
