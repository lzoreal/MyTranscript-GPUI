package com.myt.cover.ui

import com.myt.cover.*

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.data.LibraryRules
import com.myt.cover.model.Show

private val LIBRARY_CHIPS = listOf(
    "all" to "全部",
    "recent" to "最近更新",
    "unread" to "有未读",
    "cat" to "按分类",
)

/**
 * 播客库（对照原型 libraryScreen）：搜索框 + 4 chip + 网格/列表。
 * 形态记在 vm.libraryView（wall 时由 WallScreen 渲染封面墙），进详情/切 tab 再回来保持原形态；
 * 回封面墙只走底栏长按菜单「封面墙」或顶栏切换。
 */
@Composable
fun LibraryScreen(vm: AppViewModel) {
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    LaunchedEffect(vm.libraryChip, vm.libraryQuery) {
        gridState.scrollToItem(0)
        listState.scrollToItem(0)
    }
    val currentShow = vm.currentShow()
    val unreadMap = remember(
        vm.data, vm.externalFeedStates, vm.subscriptions, vm.inboxReadIds,
        vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly,
    ) { vm.unreadByShow() }
    val list = remember(
        vm.data, vm.externalFeedStates, vm.subscriptions, vm.libraryChip, vm.libraryQuery,
        vm.inboxReadIds, vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly,
    ) {
        LibraryRules.apply(
            shows = vm.shows,
            subscribedIds = vm.subscriptions,
            chip = vm.libraryChip,
            query = vm.libraryQuery,
            episodeCount = { id -> vm.episodesOf(id).size },
            unreadIds = unreadMap.keys,
        )
    }
    val bottomPad = dockBottomInset(vm.dockExpanded)

    TintBackground(show = currentShow) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Space.M, end = 16.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "播客",
                        color = Tokens.T1,
                        fontSize = TypeScale.DisplaySize,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = TypeScale.DisplayTracking,
                        lineHeight = 36.sp,
                    )
                }
                CircleButton(
                    icon = if (vm.libraryView == "grid") MpIconKind.List else MpIconKind.Grid,
                    contentDescription = "切换视图",
                    onClick = vm::toggleLibraryView,
                    size = 38.dp,
                    iconSize = 19.dp,
                )
                Spacer(Modifier.width(8.dp))
                CircleButton(
                    icon = MpIconKind.Plus,
                    contentDescription = "添加播客",
                    onClick = vm::openLibraryAddSheet,
                    size = 38.dp,
                    iconSize = 19.dp,
                )
            }

            HostSlot("library.header", Modifier.padding(horizontal = Space.M, vertical = 4.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Space.M, end = Space.M, top = 8.dp, bottom = 4.dp)
                    .height(42.dp)
                    .clip(RoundedCornerShape(Radius.Tile))
                    .background(Color.White.copy(alpha = 0.06f))
                    .padding(horizontal = Space.S),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MpIcon(MpIconKind.Search, Modifier.size(15.dp), Tokens.T3)
                Spacer(Modifier.width(9.dp))
                Box(Modifier.weight(1f)) {
                    if (vm.libraryQuery.isEmpty()) {
                        Text("在我的播客中搜索", color = Tokens.T3, fontSize = TypeScale.Label, maxLines = 1)
                    }
                    BasicTextField(
                        value = vm.libraryQuery,
                        onValueChange = vm::updateLibraryQuery,
                        singleLine = true,
                        textStyle = TextStyle(color = Tokens.T1, fontSize = TypeScale.Label),
                        cursorBrush = if (vm.libraryQuery.isEmpty()) SolidColor(Color.Transparent) else SolidColor(Tokens.Accent),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "在我的播客中搜索" },
                    )
                }
                if (vm.libraryQuery.isNotEmpty()) {
                    Box(
                        modifier = Modifier.size(28.dp).iconDescription("清除搜索").cleanClick { vm.updateLibraryQuery("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T2)
                    }
                }
            }

            // 对齐桌面检索台：扁平文字 tab + 2dp 激活下划线，替代 chip 条。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LIBRARY_CHIPS.forEach { (key, label) ->
                    val on = vm.libraryChip == key
                    Column(
                        modifier = Modifier
                            .width(androidx.compose.foundation.layout.IntrinsicSize.Max)
                            .cleanClick { vm.selectLibraryChip(key) }
                            .padding(end = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = label,
                            color = if (on) Tokens.Accent else Tokens.T3,
                            fontSize = TypeScale.Caption,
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

            if (list.isEmpty()) {
                EmptyHint("没有匹配的播客。", icon = MpIconKind.Search)
            } else if (vm.libraryView == "grid") {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = bottomPad),
                    horizontalArrangement = Arrangement.spacedBy(Space.S),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(list, key = { it.id }) { show ->
                        LibraryGridCell(vm, show, unreadMap[show.id] ?: 0)
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = bottomPad),
                ) {
                    items(list, key = { it.id }) { show ->
                        LibraryListRow(vm, show)
                    }
                }
            }
        }
    }

    }

@Composable
private fun LibraryGridCell(vm: AppViewModel, show: Show, unread: Int) {
    val episodeCount = vm.episodesOf(show.id).size
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(pressScale = 0.985f) { vm.openShow(show.id) },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            CoverImage(
                show = show,
                modifier = Modifier.matchParentSize(),
                shape = RoundedCornerShape(Radius.Control),
                monoSize = 30.sp,
            )
            if (unread > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                        .clip(RoundedCornerShape(Radius.Tiny))
                        .background(Tokens.ChipScrim)
                        .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(Radius.Tiny))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = unread.toString(),
                        color = Tokens.T1,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Text(
            text = show.name,
            color = Tokens.T1,
            fontSize = TypeScale.Caption,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp).height(37.dp),
        )
        Text(
            text = "$episodeCount 集 · ${show.freq}",
            color = Tokens.T2,
            fontSize = TypeScale.Meta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun LibraryListRow(vm: AppViewModel, show: Show) {
    val episodeCount = vm.episodesOf(show.id).size
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .cleanClick { vm.openShow(show.id) }
                .padding(horizontal = 18.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S),
        ) {
            CoverImage(show, Modifier.size(36.dp), RoundedCornerShape(Radius.Tiny), 13.sp)
            Column(Modifier.weight(1f)) {
                Text(
                    text = show.name,
                    color = Tokens.T1,
                    fontSize = TypeScale.Label,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$episodeCount 集 · ${show.freq}",
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(text = "节目", color = Tokens.T3, fontSize = TypeScale.Meta)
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

/** 播客库右上角「＋」：添加订阅（对应原型 addrss 浮层）。 */
@Composable
fun AddFeedSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    var input by remember { mutableStateOf("") }
    val canSubmit = input.isNotBlank()
    val recommended = listOf("daily", "hidden").mapNotNull { vm.show(it) }
    GlassSheet(title = "添加订阅", onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.M)
                .padding(top = 10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(Radius.Pill))
                    .background(Tokens.A10)
                    .border(0.75.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(Radius.Pill))
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (input.isEmpty()) {
                        Text("粘贴 RSS 地址或节目链接", color = Tokens.T3, fontSize = TypeScale.Label, maxLines = 1)
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Tokens.T1, fontSize = TypeScale.Label),
                        cursorBrush = SolidColor(Tokens.Accent),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "粘贴 RSS 地址或节目链接" },
                    )
                }
                if (input.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .iconDescription("清空订阅地址")
                            .cleanClick { input = "" },
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T2)
                    }
                }
            }
            PrimaryPill(
                text = "订阅这个地址",
                icon = MpIconKind.Plus,
                onClick = {
                    if (vm.addExternalFeed(input)) onDismiss()
                },
                enabled = canSubmit,
                height = 48.dp,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        SheetRow(
            label = "从 OPML 导入",
            leadingIcon = MpIconKind.Folder,
            trailingChevron = true,
            onClick = {
                onDismiss()
                vm.openSettingsPane("subs")
            },
        )
        if (recommended.isNotEmpty()) {
            SheetSectionLabel("推荐订阅")
            recommended.forEachIndexed { index, show ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 8.dp)
                        .clip(RoundedCornerShape(Radius.Control))
                        .cleanClick {
                            onDismiss()
                            vm.openShow(show.id)
                        }
                        .padding(horizontal = Space.S, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.S),
                ) {
                    CoverImage(show, Modifier.size(36.dp), RoundedCornerShape(Radius.Tiny), 13.sp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = show.name,
                            color = Tokens.T1,
                            fontSize = TypeScale.Label,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${show.host} · ${show.cat}",
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    MpIcon(MpIconKind.Plus, Modifier.size(18.dp), Tokens.T2)
                }
                if (index < recommended.lastIndex) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.M)
                            .height(0.75.dp)
                            .background(Color.White.copy(alpha = 0.07f))
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}