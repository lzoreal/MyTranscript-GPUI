package com.myt.cover.theme.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/**
 * 我的播客（对应经典 LibraryScreen）：只列已订阅节目——
 * 顶部标题 + 视图切换（列表 / 网格）+ 添加订阅；下面库内搜索框、四枚筛选芯片（全部 / 最近更新 / 有未读 / 按分类），
 * 主体是订阅节目行（封面 + 名称 + 「N 集 · 频率」+ 未读计数）或双列封面网格；点行进节目详情。
 */
@Composable
fun ExLibraryView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val list = state.library
    val grid = state.libraryGrid
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier.fillMaxSize().testTag("ex-library-grid"),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (grid) 16.dp else 0.dp),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExIconButton(
                        icon = MpIconKind.Back,
                        contentDescription = "返回",
                        onClick = { send(ExIntent.Back) },
                        size = 42.dp,
                        iconSize = 20.dp,
                    )
                    ExText(
                        text = "我的播客",
                        size = 30.sp,
                        weight = FontWeight.ExtraBold,
                        letterSpacing = (-0.6).sp,
                        modifier = Modifier.weight(1f),
                    )
                    ExIconButton(
                        icon = if (grid) MpIconKind.List else MpIconKind.Grid,
                        contentDescription = "切换视图",
                        onClick = { send(ExIntent.ToggleLibraryView) },
                        size = 42.dp,
                        iconSize = 19.dp,
                    )
                    ExIconButton(
                        icon = MpIconKind.Plus,
                        contentDescription = "添加播客",
                        onClick = { send(ExIntent.OpenAddFeed) },
                        size = 42.dp,
                        iconSize = 19.dp,
                    )
                }
                Spacer(Modifier.height(12.dp))
                // 库内搜索：只匹配节目名 / 主播（口径由 LibraryRules 与经典共用）。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .exGlass(RoundedCornerShape(50), 22.dp)
                        .padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    MpIcon(MpIconKind.Search, Modifier.size(15.dp), p.onSurfaceVariant)
                    Box(Modifier.weight(1f)) {
                        if (state.libraryQuery.isEmpty()) {
                            ExText(
                                text = "在我的播客中搜索",
                                size = 13.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceFaint,
                            )
                        }
                        BasicTextField(
                            value = state.libraryQuery,
                            onValueChange = { send(ExIntent.SetLibraryQuery(it)) },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                            cursorBrush = SolidColor(p.primary),
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "在我的播客中搜索" },
                        )
                    }
                    if (state.libraryQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .exClick(onClick = { send(ExIntent.SetLibraryQuery("")) }, pressScale = 0.92f, highlight = 0.05f)
                                .semantics { contentDescription = "清除搜索" },
                            contentAlignment = Alignment.Center,
                        ) {
                            MpIcon(MpIconKind.Close, Modifier.size(14.dp), p.onSurfaceVariant)
                        }
                    }
                }
                // 四枚筛选芯片：全部 / 最近更新 / 有未读 / 按分类。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExLibChip.entries.forEach { chip ->
                        ExChip(
                            text = chip.label,
                            selected = state.libraryChip == chip,
                            height = 34.dp,
                            onClick = { send(ExIntent.SetLibraryChip(chip)) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
        if (list.isEmpty()) {
            item(key = "empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                ExText(
                    text = if (state.libraryQuery.isNotBlank()) "没有匹配的播客" else "还没有订阅节目",
                    size = 14.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        } else {
            items(
                items = list,
                key = { it.id },
                span = { GridItemSpan(if (grid) 1 else maxLineSpan) },
                contentType = { if (grid) "tile" else "row" },
            ) { card ->
                if (grid) {
                    ExLibraryGridCell(card, onClick = { send(ExIntent.OpenShow(card.id)) })
                } else {
                    ExShowListRow(card, onClick = { send(ExIntent.OpenShow(card.id)) })
                }
            }
        }
    }
}

/** 网格单元（对应经典 LibraryGridCell）：全幅方封面 + 右上未读角标 + 两行名称 + 「N 集 · 频率」。 */
@Composable
private fun ExLibraryGridCell(
    card: ExShowCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .exClick(onClick = onClick, pressScale = 0.97f, highlight = 0.04f),
    ) {
        Box {
            ExCover(
                show = card.show,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                shape = RoundedCornerShape(4.dp),
                monoSize = 28.sp,
            )
            if (card.unread > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .defaultMinSize(minWidth = 22.dp, minHeight = 20.dp)
                        .clip(RoundedCornerShape(50))
                        .background(p.primary)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText(
                        text = card.unread.toString(),
                        size = 11.5.sp,
                        weight = FontWeight.Bold,
                        color = p.onPrimary,
                    )
                }
            }
        }
        ExText(
            text = card.name,
            size = 13.5.sp,
            weight = FontWeight.SemiBold,
            maxLines = 2,
            lineHeight = 17.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        ExText(
            text = card.meta,
            size = 11.5.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/**
 * 添加订阅浮层（对应经典 AddFeedSheet）：
 * RSS 地址输入 +「订阅这个地址」+「从 OPML 导入」+「推荐订阅」两档；
 * 订阅成败与错误 toast 由 VM 决定，输入框内容在状态里（[ExUiState.feedInput]），失败时保留。
 */
@Composable
internal fun AddFeedSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val canSubmit = state.feedInput.isNotBlank()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = "添加订阅",
            size = 22.sp,
            weight = FontWeight.ExtraBold,
            letterSpacing = (-0.3).sp,
            modifier = Modifier.weight(1f),
        )
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭添加订阅",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
        )
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .exGlass(RoundedCornerShape(50), 25.dp)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (state.feedInput.isEmpty()) {
                    ExText(text = "粘贴 RSS 地址或节目链接", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                }
                BasicTextField(
                    value = state.feedInput,
                    onValueChange = { send(ExIntent.SetFeedInput(it)) },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(p.primary),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "粘贴 RSS 地址或节目链接" },
                )
            }
            if (state.feedInput.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .exClick(onClick = { send(ExIntent.SetFeedInput("")) }, pressScale = 0.92f, highlight = 0.05f)
                        .semantics { contentDescription = "清空订阅地址" },
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(MpIconKind.Close, Modifier.size(14.dp), p.onSurfaceVariant)
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(50))
                .background(if (canSubmit) p.primary else p.primary.copy(alpha = 0.35f))
                .exClick(onClick = { send(ExIntent.AddFeed(state.feedInput)) }, enabled = canSubmit, pressScale = 0.97f),
            contentAlignment = Alignment.Center,
        ) {
            ExText(
                text = "订阅这个地址",
                size = 15.sp,
                weight = FontWeight.Bold,
                color = if (canSubmit) p.onPrimary else p.onPrimary.copy(alpha = 0.75f),
            )
        }
    }
    // 从 OPML 导入：直接拉起系统文件选择框（本主题不单设订阅设置页）。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 8.dp)
            .height(50.dp)
            .clip(RoundedCornerShape(18.dp))
            .exClick(onClick = { send(ExIntent.ImportOpml) }, pressScale = 0.98f, highlight = 0.04f)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        MpIcon(MpIconKind.Folder, Modifier.size(18.dp), p.onSurfaceVariant)
        ExText(text = "从 OPML 导入", size = 14.5.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        MpIcon(
            MpIconKind.ChevronDown,
            Modifier.size(16.dp).graphicsLayer { rotationZ = -90f },
            p.onSurfaceFaint,
        )
    }
    if (state.feedRecommended.isNotEmpty()) {
        ExText(
            text = "推荐订阅",
            size = 11.5.sp,
            weight = FontWeight.Bold,
            letterSpacing = 1.4.sp,
            color = p.onSurfaceVariant,
            modifier = Modifier.padding(start = 22.dp, top = 12.dp, bottom = 2.dp),
        )
        state.feedRecommended.forEach { card ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .exClick(onClick = { send(ExIntent.OpenShow(card.id)) }, pressScale = 0.985f, highlight = 0.04f)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ExCover(show = card.show, modifier = Modifier.size(44.dp), shape = RoundedCornerShape(4.dp), monoSize = 15.sp)
                Column(Modifier.weight(1f)) {
                    ExText(text = card.name, size = 14.5.sp, weight = FontWeight.SemiBold)
                    if (card.meta.isNotBlank()) {
                        ExText(
                            text = card.meta,
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                MpIcon(
                    MpIconKind.Plus,
                    Modifier.size(18.dp),
                    if (card.subscribed) p.primary else p.onSurfaceVariant,
                )
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}