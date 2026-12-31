package com.myt.cover.theme.expressive

import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.data.ChartCatalog
import com.myt.cover.feature.yearend.YearEndArchive
import com.myt.cover.feature.yearend.YearEndShow
import com.myt.cover.feature.yearend.pickDiscoverYearEndShows
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/** 发现页分类芯片，逐字对齐经典 `DISC_CHIPS`（即 cover-tint-2026 data.js）。 */
internal val EX_DISC_CHIPS = listOf("科技", "设计", "心理", "历史", "犯罪", "商业", "科学", "音乐")

/**
 * 发现（对应经典 DiscoverScreen）：标题 + 搜索入口、分类芯片、排行榜横滑、精选合集、本站目录。
 * 所有卡片都可点进节目详情；订阅芯片直接订阅 / 取消订阅。榜单浮层另由 [ExChartSheet] 挂在根层。
 */
@Composable
fun ExDiscoverView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val discover = state.discover
    val archive = state.yearEndArchive
    val randomYearShows = remember(archive, state.discoverRandomShows) {
        archive?.let { a ->
            val selected = state.discoverRandomShows.filter { a.show(it) != null }
            val ids = selected.ifEmpty { pickDiscoverYearEndShows(a, emptyList()) }
            ids.mapNotNull { a.show(it) }
        }.orEmpty()
    }
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("ex-discover-list"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            ExTopBar(
                title = "发现",
                gutter = ExPageGutter,
                trailing = {
                    // 全部节目入口（对应封面墙「全部」分段）：本站目录只摆前几档，整份节目目录在这里展开。
                    Row(
                        modifier = Modifier
                            .exClick(onClick = { send(ExIntent.OpenAllShows) }, pressScale = 0.95f, highlight = 0.05f)
                            .semantics { contentDescription = "全部节目" }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        ExText("全部节目", size = 13.sp, weight = FontWeight.SemiBold, color = p.primary)
                        MpIcon(
                            MpIconKind.ChevronDown,
                            Modifier.size(13.dp).graphicsLayer { rotationZ = -90f },
                            p.primary,
                        )
                    }
                },
            )
        }
        item(key = "search", contentType = "search") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 6.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.surfaceHigh)
                    .exClick(onClick = { send(ExIntent.OpenSearch) }, pressScale = 0.985f, highlight = 0.04f)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MpIcon(MpIconKind.Search, Modifier.size(18.dp), p.onSurfaceVariant)
                ExText("搜索节目、单集、电台", size = 14.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant)
            }
        }
        item(key = "chips", contentType = "chips") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .exHScrollFade()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EX_DISC_CHIPS.forEach { c ->
                    val selected = state.discoverChip == c
                    ExChip(
                        text = c,
                        selected = selected,
                        onClick = { send(ExIntent.SetDiscoverChip(if (selected) null else c)) },
                    )
                }
            }
        }
        // 分类筛选结果条：选中分类后整页（排行榜 / 精选合集 / 目录）都按该分类派生，这里给出明确的数量与清除入口。
        state.discoverChip?.let { chip ->
            item(key = "chip-filter", contentType = "section") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = ExPageGutter, end = 10.dp, top = 8.dp)
                        .then(exAnimateItem()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExText(
                        text = if (discover.catalog.isEmpty()) "「$chip」暂未收录节目" else "已筛选「$chip」· ${discover.catalog.size} 个节目",
                        size = 12.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    ExText(
                        text = "清除筛选",
                        size = 12.5.sp,
                        weight = FontWeight.SemiBold,
                        color = p.primary,
                        modifier = Modifier
                            .exClick(onClick = { send(ExIntent.SetDiscoverChip(null)) }, pressScale = 0.94f, highlight = 0.05f)
                            .semantics { contentDescription = "清除分类筛选" }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
        }
        // 年度榜单档案入口：对齐 Windows 发现页「年度档案」（原榜 / 节目 / 提及），点开整页档案。分类筛选态下让位给筛选结果。
        if (state.discoverChip == null) item(key = "year-end", contentType = "year-end") {
            val archive = state.yearEndArchive
            val years = archive?.years().orEmpty()
            val meta = if (archive != null && years.isNotEmpty()) {
                "${years.last()}—${years.first()} · ${archive.lists.size} 份原榜"
            } else {
                "年度档案"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = ExPageGutter, end = 12.dp, top = 10.dp, bottom = 2.dp)
                    .height(40.dp)
                    .exClick(onClick = { send(ExIntent.OpenYearEnd) }, pressScale = 0.99f, highlight = 0.04f)
                    .semantics { contentDescription = "年度榜单" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExText(
                    text = "年度榜单",
                    size = 13.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                ExText(
                    text = meta,
                    size = 12.sp,
                    weight = FontWeight.SemiBold,
                    color = p.primary,
                    maxLines = 1,
                )
                MpIcon(
                    MpIconKind.ChevronDown,
                    Modifier.size(13.dp).graphicsLayer { rotationZ = -90f },
                    p.primary,
                )
            }
        }
        if (state.discoverChip == null && randomYearShows.isNotEmpty() && archive != null) {
            item(key = "year-end-row", contentType = "year-end-row") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp).testTag("ye-discover-random-row"),
                    contentPadding = PaddingValues(horizontal = ExPageGutter),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(randomYearShows, key = { "ye-random:${it.id}" }, contentType = { "ye-random-card" }) { show ->
                        ExDiscoverYearEndCard(show, archive, send, modifier = exAnimateItem())
                    }
                }
            }
        }
        if (discover.ranked.isEmpty() && discover.collections.isEmpty() && discover.catalog.isEmpty()) {
            item(key = "empty") {
                ExText(
                    text = state.discoverChip?.let { "「$it」暂未收录节目" } ?: "目录里还没有节目",
                    size = 14.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.exEmptyAppear().padding(start = ExPageGutter, top = 26.dp),
                )
            }
        }
        val showChart = state.chartEntries.isNotEmpty() || state.chartLoading || state.chartError != null
        if (showChart) {
            item(key = "rank-title", contentType = "section") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 12.dp, top = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExText("排行榜", size = 13.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant, modifier = Modifier.weight(1f))
                    val region = state.chartRegion.ifBlank { "Apple Podcasts" }
                    val tab = state.chartTab
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .exClick(onClick = { send(ExIntent.OpenChart) }, pressScale = 0.95f, highlight = 0.05f)
                            .semantics { contentDescription = "打开在线榜单" }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        ExText(
                            text = if (tab.isBlank()) region else "$region · $tab",
                            size = 12.sp,
                            weight = FontWeight.SemiBold,
                            color = p.primary,
                        )
                        MpIcon(
                            MpIconKind.ChevronDown,
                            Modifier.size(13.dp).graphicsLayer { rotationZ = -90f },
                            p.primary,
                        )
                    }
                }
            }
            if (!state.chartOpen) when {
                state.chartEntries.isNotEmpty() -> item(key = "rank-row", contentType = "rank-row") {
                    LazyRow(
                        modifier = Modifier.testTag("ex-chart-rank-row"),
                        contentPadding = PaddingValues(horizontal = ExPageGutter),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(state.chartEntries, key = { _, e -> "rank:${e.appleId}" }, contentType = { _, _ -> "rank-card" }) { index, entry ->
                            ExChartRankCard(entry, index + 1, send, modifier = exAnimateItem())
                        }
                    }
                }
                state.chartLoading -> item(key = "rank-loading", contentType = "rank-row") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val wave = rememberExSkeletonWave()
                        repeat(3) { index -> ExChartRankSkeleton(wave, phaseBase = index * 3) }
                    }
                }
                else -> if (!state.chartOpen) item(key = "rank-error", contentType = "rank-row") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            ExText(
                                text = "排行榜暂时无法加载",
                                size = 12.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                            )
                        }
                        ExText(
                            text = "重试",
                            size = 12.5.sp,
                            weight = FontWeight.SemiBold,
                            color = p.primary,
                            modifier = Modifier
                                .exClick(onClick = { send(ExIntent.RefreshChart) }, pressScale = 0.94f, highlight = 0.05f)
                                .semantics { contentDescription = "重试加载排行榜" }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
        if (discover.collections.isNotEmpty()) {
            item(key = "collect-title", contentType = "section") {
                ExText(
                    "精选合集",
                    size = 13.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.padding(start = ExPageGutter, end = ExPageGutter, top = 22.dp, bottom = 8.dp),
                )
            }
            itemsIndexed(discover.collections, key = { _, c -> "collect:${c.category}" }, contentType = { _, _ -> "collect" }) { _, col ->
                ExCollectionRow(col, send, modifier = exAnimateItem())
            }
        }
        if (discover.catalog.isNotEmpty()) {
            item(key = "catalog-title", contentType = "section") {
                ExText(
                    "本站目录",
                    size = 13.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.padding(start = ExPageGutter, end = ExPageGutter, top = 22.dp, bottom = 4.dp),
                )
            }
            items(discover.catalog, key = { "cat:${it.id}" }, contentType = { "catalog" }) { card ->
                ExCatalogRow(card, send, modifier = exAnimateItem())
            }
        }
    }
}

/** 年度榜单随机播客卡：封面 + 节目名 + 一条上榜记录，点开与档案页一致的只读节目预览。 */
@Composable
private fun ExDiscoverYearEndCard(
    show: YearEndShow,
    archive: YearEndArchive,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val open = { send(ExIntent.OpenYearEndShow(show.id)) }
    val rank = remember(archive, show.id) { archive.ranksFor(show.id, limit = 1).firstOrNull() }
    Column(Modifier.width(108.dp).testTag("ye-random-card-${show.id}").then(modifier)) {
        Box(
            Modifier
                .exClick(onClick = open, pressScale = 0.97f, highlight = 0.05f)
                .semantics { contentDescription = "年度榜单节目：${show.name}" },
        ) {
            ExYeCover(url = show.artwork, name = show.name, size = 108.dp, radius = 4.dp, large = true)
        }
        ExText(
            text = show.name,
            size = 12.5.sp,
            weight = FontWeight.SemiBold,
            maxLines = 2,
            lineHeight = 16.5.sp,
            letterSpacing = (-0.1).sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 7.dp)
                .heightIn(min = 33.dp)
                .exClick(onClick = open, pressScale = 0.98f, highlight = 0.04f),
        )
        if (!rank.isNullOrBlank()) {
            ExText(
                text = rank,
                size = 11.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
private fun ExRankCard(card: ExShowCard, send: (ExIntent) -> Unit) {
    val p = exPalette()
    Column(Modifier.width(132.dp)) {
        ExCover(
            show = card.show,
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp)
                .exClick(onClick = { send(ExIntent.OpenShow(card.id)) }, pressScale = 0.97f, highlight = 0.05f),
            shape = RoundedCornerShape(4.dp),
            monoSize = 30.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ExText(
                text = "${card.rank}",
                size = 11.5.sp,
                weight = FontWeight.Bold,
                color = p.primary,
                modifier = Modifier.padding(top = 1.dp),
            )
            ExText(
                text = card.name,
                size = 12.5.sp,
                weight = FontWeight.SemiBold,
                maxLines = 2,
                lineHeight = 16.5.sp,
                letterSpacing = (-0.1).sp,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 33.dp)
                    .exClick(onClick = { send(ExIntent.OpenShow(card.id)) }, pressScale = 0.98f, highlight = 0.04f),
            )
        }
        ExText(
            text = card.cat,
            size = 11.5.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        Row(Modifier.padding(top = 7.dp)) {
            ExChip(
                text = if (card.subscribed) "已订阅" else "订阅",
                selected = card.subscribed,
                height = 30.dp,
                horizontalPadding = 12.dp,
                onClick = { send(ExIntent.ToggleSubscribe(card.id)) },
            )
        }
    }
}

/** 发现页「排行榜」真实在线榜单卡片：真实封面（ExYeCover）+ 名次徽标 + 名称 / 分类·作者。 */
@Composable
private fun ExChartRankCard(
    entry: ExChartEntry,
    rank: Int,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val open = { send(ExIntent.OpenChartEntry(entry.appleId)) }
    Column(Modifier.width(132.dp).testTag("ex-chart-rank-${entry.appleId}").then(modifier)) {
        Box(
            modifier = Modifier
                .size(132.dp)
                .semantics { contentDescription = "排行榜第 $rank 名：${entry.name}" }
                .exClick(onClick = open, pressScale = 0.96f, highlight = 0.05f),
        ) {
            ExYeCover(url = entry.artworkUrl, name = entry.name, size = 132.dp, radius = 4.dp, large = true, decorative = true)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.58f))
                    .clearAndSetSemantics {}
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                ExText("$rank", size = 11.sp, weight = FontWeight.Bold, color = Color.White)
            }
        }
        ExText(
            text = entry.name,
            size = 12.5.sp,
            weight = FontWeight.SemiBold,
            maxLines = 2,
            lineHeight = 16.5.sp,
            letterSpacing = (-0.1).sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .heightIn(min = 33.dp)
                .exClick(onClick = open, pressScale = 0.98f, highlight = 0.04f),
        )
        if (entry.meta.isNotBlank()) {
            ExText(
                text = entry.meta,
                size = 11.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
        }
        if (entry.subscribed) {
            ExText(
                text = "已订阅",
                size = 11.sp,
                weight = FontWeight.SemiBold,
                color = p.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * 排行榜加载骨架：封面独立保留，下方只给「标题 + 元信息」两条文字块；
 * 名次徽标与订阅态省略，不画多余占位块；与全页共用一条骨架波，按卡片相位错峰。
 */
@Composable
private fun ExChartRankSkeleton(wave: State<Float>?, phaseBase: Int) {
    Column(Modifier.width(132.dp).testTag("ex-rank-skeleton")) {
        ExSkeletonBlock(
            modifier = Modifier.size(132.dp),
            wave = wave,
            phase = phaseBase,
            shape = RoundedCornerShape(4.dp),
        )
        Spacer(Modifier.height(8.dp))
        ExSkeletonBlock(
            modifier = Modifier.fillMaxWidth(0.88f).height(12.dp),
            wave = wave,
            phase = phaseBase + 1,
            shape = RoundedCornerShape(5.dp),
        )
        Spacer(Modifier.height(8.dp))
        ExSkeletonBlock(
            modifier = Modifier.fillMaxWidth(0.54f).height(10.dp),
            wave = wave,
            phase = phaseBase + 2,
        )
        // 预留标题第二行与订阅态的高度，加载完成时下方分区不跳动。
        Spacer(Modifier.height(22.dp))
    }
}

@Composable
private fun ExCollectionRow(col: ExCollection, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter, vertical = 6.dp).then(modifier)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            col.shows.firstOrNull()?.let { lead ->
                ExCover(show = lead, modifier = Modifier.size(42.dp), shape = RoundedCornerShape(4.dp), monoSize = 14.sp)
            }
            Column(Modifier.weight(1f)) {
                ExText("${col.category}精选", size = 14.5.sp, weight = FontWeight.Bold)
                ExText("${col.count} 个节目", size = 11.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.padding(top = 1.dp))
            }
        }
        Row(
            modifier = Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            col.shows.forEach { show ->
                ExCover(
                    show = show,
                    modifier = Modifier
                        .size(56.dp)
                        .semantics { contentDescription = "打开节目：${show.name}" }
                        .exClick(onClick = { send(ExIntent.OpenShow(show.id)) }, pressScale = 0.95f, highlight = 0.05f),
                    shape = RoundedCornerShape(4.dp),
                    monoSize = 17.sp,
                )
            }
        }
    }
}

@Composable
private fun ExCatalogRow(card: ExShowCard, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ExPageGutter, vertical = 5.dp)
            .exClick(onClick = { send(ExIntent.OpenShow(card.id)) }, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 2.dp)
            .then(modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExCover(show = card.show, modifier = Modifier.size(48.dp), shape = RoundedCornerShape(4.dp), monoSize = 15.sp)
        Column(Modifier.weight(1f)) {
            ExText(card.name, size = 14.5.sp, weight = FontWeight.SemiBold, letterSpacing = (-0.15).sp, maxLines = 1)
            ExText(card.meta, size = 11.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
        }
        ExChip(
            text = if (card.subscribed) "已订阅" else "订阅",
            selected = card.subscribed,
            height = 30.dp,
            horizontalPadding = 12.dp,
            onClick = { send(ExIntent.ToggleSubscribe(card.id)) },
        )
    }
}

/**
 * 在线榜单浮层（对应经典 ChartSheet）：地区 / 分类两排芯片、来源行 + 刷新、
 * 加载中 / 加载失败（重试）/ 空榜 / 榜单行（名次、封面、名称、分类 · 作者、订阅 / 查询中）。
 * 挂根层（页签壳 Dock 之上），面板自身吃掉点击，点遮罩或关闭键收起。
 */
@Composable
internal fun ExChartSheet(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    // 榜单节目站内预览由状态驱动：
    // - 发现页封面卡：只展示预览（不叠排行榜列表），关闭即回发现页；
    // - 排行榜列表行：预览盖在榜单浮层之上，关闭回到榜单列表。
    val previewEntry = state.chartPreviewId?.let { id -> state.chartEntries.firstOrNull { it.appleId == id } }
    var lastPreview by remember { mutableStateOf<ExChartEntry?>(null) }
    if (previewEntry != null) lastPreview = previewEntry
    val previewDetail = state.chartPreviewDetail?.takeIf { it.appleId == state.chartPreviewId }
    var lastDetail by remember { mutableStateOf<ExChartPreviewDetail?>(null) }
    if (previewDetail != null) lastDetail = previewDetail
    val previewVisible = state.chartPreviewId != null && previewEntry != null
    val shown = if (state.chartPreviewId == null) lastPreview else previewEntry
    BackHandler(enabled = state.chartPreviewId != null) { send(ExIntent.CloseChartPreview) }
    Box(Modifier.fillMaxSize()) {
        ExOverlaySheet(
            visible = state.chartOpen,
            onDismiss = { send(ExIntent.CloseChart) },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // 模态浮层必须实底：既防底层列表透字，也避免根层 drawBackdrop 在反复开合时
                    // 与页面录制层形成 RenderNode 自引用（RenderThread 栈溢出闪退）。
                    .exGlass(
                        RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
                        30.dp,
                        fill = p.sheet,
                        opaqueFill = true,
                    )
                    .exClick(onClick = {}, role = null, pressScale = 1f, highlight = 0f)
                    .navigationBarsPadding()
                    .padding(bottom = 10.dp),
            ) {
            Box(
                Modifier
                    .padding(top = 10.dp)
                    .align(Alignment.CenterHorizontally)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(p.onSurface.copy(alpha = 0.26f))
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 10.dp, top = 4.dp).height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText("排行榜", size = 22.sp, weight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                ExIconButton(
                    icon = MpIconKind.Close,
                    contentDescription = "关闭排行榜",
                    onClick = { send(ExIntent.CloseChart) },
                    size = 40.dp,
                    iconSize = 18.dp,
                    glass = false,
                    tint = p.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .exHScrollFade()
                    .padding(horizontal = ExPageGutter),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChartCatalog.regions.forEach { region ->
                    ExChip(
                        text = region,
                        selected = state.chartRegion == region,
                        onClick = { send(ExIntent.SelectChartRegion(region)) },
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .exHScrollFade()
                    .padding(horizontal = ExPageGutter),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChartCatalog.tabs.forEach { tab ->
                    ExChip(
                        text = tab,
                        selected = state.chartTab == tab,
                        // 对齐 Windows：再点当前分类取消分类回到总榜。
                        onClick = {
                            val next = if (state.chartTab == tab && tab != "总榜") "总榜" else tab
                            send(ExIntent.SelectChartTab(next))
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 12.dp, top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText(
                    text = if (state.chartTab == "总榜") {
                        "Apple Podcasts 总榜 · ${state.chartRegion} · 前 50"
                    } else {
                        "Apple Podcasts 分类榜 · ${state.chartRegion} · ${state.chartTab} · 前 50"
                    },
                    size = 11.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(50))
                        .exClick(onClick = { send(ExIntent.RefreshChart) }, pressScale = 0.95f, highlight = 0.05f)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText("刷新", size = 12.5.sp, weight = FontWeight.SemiBold, color = p.primary)
                }
            }
            ExSkeletonReveal(
                loading = state.chartLoading,
                modifier = Modifier.fillMaxWidth(),
                skeleton = { ExChartRowsSkeleton() },
            ) {
            when {
                state.chartError != null -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ExText(
                            text = "榜单加载失败：${state.chartError}",
                            size = 13.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 3,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(50))
                                .background(p.primary)
                                .exClick(onClick = { send(ExIntent.RefreshChart) }, pressScale = 0.96f)
                                .padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ExText("重试", size = 13.sp, weight = FontWeight.Bold, color = p.onPrimary)
                        }
                    }
                }
                state.chartEntries.isEmpty() -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ExText("该榜单暂时没有节目", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                        contentPadding = PaddingValues(horizontal = ExPageGutter, vertical = 4.dp),
                    ) {
                        itemsIndexed(state.chartEntries, key = { _, e -> e.appleId }, contentType = { _, _ -> "chart" }) { index, entry ->
                            ExChartRow(
                                rank = index + 1,
                                entry = entry,
                                send = send,
                                onPreview = { send(ExIntent.OpenChartPreview(entry.appleId)) },
                                modifier = exAnimateItem(),
                            )
                        }
                    }
                }
            }
            }
        }
        }
        if (shown != null) {
            val found = state.chartEntries.indexOfFirst { it.appleId == shown.appleId }
            ExChartPreview(
                entry = shown,
                rank = if (found >= 0) found + 1 else 1,
                region = state.chartRegion,
                detail = if (previewVisible) previewDetail else lastDetail?.takeIf { it.appleId == shown.appleId },
                visible = previewVisible,
                send = send,
                onClose = { send(ExIntent.CloseChartPreview) },
            )
        }
    }
}

/** 榜单节目站内预览：封面/名称/分类作者/名次 + RSS 简介与最近单集 + 站内订阅；外部 Apple 链接仅作次级入口。 */
@Composable
private fun ExChartPreview(
    entry: ExChartEntry,
    rank: Int,
    region: String,
    detail: ExChartPreviewDetail?,
    visible: Boolean,
    send: (ExIntent) -> Unit,
    onClose: () -> Unit,
) {
    val p = exPalette()
    ExOverlaySheet(visible = visible, onDismiss = onClose) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .exGlass(
                    RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
                    30.dp,
                    fill = p.sheet,
                    opaqueFill = true,
                )
                .exClick(onClick = {}, role = null, pressScale = 1f, highlight = 0f)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 18.dp)
                .testTag("ex-chart-preview"),
        ) {
            Box(
                Modifier
                    .padding(top = 10.dp)
                    .align(Alignment.CenterHorizontally)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(p.onSurface.copy(alpha = 0.26f))
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 10.dp, top = 2.dp).height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText("榜单节目", size = 13.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant, modifier = Modifier.weight(1f))
                ExIconButton(
                    icon = MpIconKind.Close,
                    contentDescription = "关闭节目预览",
                    onClick = onClose,
                    size = 40.dp,
                    iconSize = 18.dp,
                    glass = false,
                    tint = p.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter, vertical = 4.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ExChartArtwork(entry, size = 104.dp, corner = 8.dp, monoSize = 30.sp)
                Column(Modifier.weight(1f)) {
                    ExText(entry.name, size = 20.sp, weight = FontWeight.Bold, maxLines = 3, lineHeight = 26.sp, letterSpacing = (-0.3).sp)
                    ExText(
                        text = entry.meta,
                        size = 13.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        maxLines = 2,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    ExText(
                        text = "Apple Podcasts · $region · 第 $rank 名",
                        size = 12.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            when {
                detail == null || detail.loading -> ExThinkingText(
                    text = "正在加载节目详情",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                    dotColor = p.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 14.dp),
                )
                detail.error != null -> Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExText(
                        text = "节目详情加载失败",
                        size = 12.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    ExText(
                        text = "重试",
                        size = 12.5.sp,
                        weight = FontWeight.SemiBold,
                        color = p.primary,
                        modifier = Modifier
                            .exClick(
                                onClick = { send(ExIntent.OpenChartPreview(entry.appleId)) },
                                pressScale = 0.94f,
                                highlight = 0.05f,
                            )
                            .semantics { contentDescription = "重试加载节目详情" }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
                else -> {
                    val intro = detail.description.trim()
                    if (intro.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter)) {
                            ExShowIntro(intro)
                        }
                    } else {
                        ExText(
                            text = "暂无简介",
                            size = 13.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            modifier = Modifier.padding(horizontal = ExPageGutter).padding(top = 14.dp),
                        )
                    }
                    if (detail.episodes.isNotEmpty()) {
                        ExText(
                            text = "最近单集",
                            size = 13.sp,
                            weight = FontWeight.SemiBold,
                            color = p.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = ExPageGutter).padding(top = 18.dp, bottom = 2.dp),
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = ExPageGutter)
                                .testTag("ex-chart-preview-episodes"),
                        ) {
                            detail.episodes.forEachIndexed { i, ep ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    ExText(
                                        text = "%02d".format(i + 1),
                                        size = 10.5.sp,
                                        weight = FontWeight.SemiBold,
                                        color = if (i == 0) p.primary else p.onSurfaceFaint,
                                        modifier = Modifier.width(20.dp).padding(top = 2.dp),
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        ExText(
                                            text = ep.title,
                                            size = 13.5.sp,
                                            weight = if (i == 0) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (i == 0) p.onSurface else p.onSurface.copy(alpha = 0.90f),
                                            maxLines = 1,
                                        )
                                        val tail = listOfNotNull(
                                            ep.date.takeIf { it.isNotBlank() },
                                            ExFormat.durationLabel(ep.seconds).takeIf { ep.seconds > 0 },
                                        ).joinToString("  ·  ")
                                        if (tail.isNotEmpty()) {
                                            ExText(
                                                text = tail,
                                                size = 11.sp,
                                                weight = FontWeight.Medium,
                                                color = p.onSurfaceVariant.copy(alpha = 0.86f),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val viewShowId = detail?.subscribedShowId
                val pending = detail?.pending == true
                val enabled = when {
                    viewShowId != null -> true
                    entry.busy || entry.subscribed || pending -> false
                    else -> true
                }
                val label = when {
                    viewShowId != null -> "查看节目"
                    entry.busy -> "订阅中…"
                    entry.subscribed -> "已订阅"
                    pending -> "正在订阅…"
                    else -> "订阅节目"
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (viewShowId != null) p.primary else p.surfaceHigh)
                        .exClick(
                            enabled = enabled,
                            onClick = {
                                if (viewShowId != null) send(ExIntent.OpenShow(viewShowId))
                                else send(ExIntent.SubscribeChart(entry.appleId))
                            },
                            pressScale = 0.96f,
                        )
                        .then(if (viewShowId != null) Modifier.testTag("ex-chart-preview-view-show") else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText(
                        text = label,
                        size = 15.sp,
                        weight = FontWeight.SemiBold,
                        color = when {
                            viewShowId != null -> p.onPrimary
                            entry.busy || pending -> p.onSurfaceFaint
                            else -> p.onSurface
                        },
                    )
                }
                if (entry.link.isNotBlank()) {
                    ExText(
                        text = "Apple Podcasts",
                        size = 12.5.sp,
                        weight = FontWeight.SemiBold,
                        color = p.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .exClick(onClick = { send(ExIntent.OpenChartLink(entry.appleId)) }, pressScale = 0.95f)
                            .semantics { contentDescription = "在 Apple Podcasts 打开" }
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

/**
 * 榜单浮层加载骨架：按真实榜单行布局（名次列 + 44dp 封面 + 文字列 + 订阅键）排布。
 * 名次数字与订阅键省略但保留列宽；只保留封面与「标题/元信息」文字块，避免整排小方块造成噪点。
 */
@Composable
private fun ExChartRowsSkeleton() {
    val wave = rememberExSkeletonWave()
    val titleWidths = listOf(0.74f, 0.62f, 0.82f, 0.56f, 0.70f)
    val metaWidths = listOf(0.44f, 0.38f, 0.50f, 0.42f, 0.46f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ExPageGutter, vertical = 4.dp)
            .testTag("ex-skeleton"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(5) { row ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Spacer(Modifier.width(22.dp))
                ExSkeletonBlock(
                    modifier = Modifier.size(44.dp),
                    wave = wave,
                    phase = row * 3,
                    shape = RoundedCornerShape(4.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    ExSkeletonBlock(
                        modifier = Modifier.fillMaxWidth(titleWidths[row]).height(13.dp),
                        wave = wave,
                        phase = row * 3 + 1,
                        shape = RoundedCornerShape(5.dp),
                    )
                    ExSkeletonBlock(
                        modifier = Modifier.fillMaxWidth(metaWidths[row]).height(10.dp),
                        wave = wave,
                        phase = row * 3 + 2,
                    )
                }
                Spacer(Modifier.width(58.dp))
            }
        }
    }
}

@Composable
private fun ExChartRow(
    rank: Int,
    entry: ExChartEntry,
    send: (ExIntent) -> Unit,
    onPreview: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExText(
            text = "$rank",
            size = 12.5.sp,
            weight = FontWeight.Bold,
            color = if (rank <= 3) p.primary else p.onSurfaceVariant,
            modifier = Modifier.width(22.dp),
        )
        // 封面 + 文字区点击打开站内节目预览（看详情 / 订阅），不再强制跳外部链接；订阅键独立命中区。
        Row(
            modifier = Modifier
                .weight(1f)
                .exClick(onClick = onPreview, pressScale = 0.985f, highlight = 0.04f)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExChartArtwork(entry)
            Column(Modifier.weight(1f)) {
                ExText(entry.name, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1, letterSpacing = (-0.1).sp)
                ExText(entry.meta, size = 11.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(top = 1.dp))
            }
        }
        val label = when {
            entry.busy -> "查询中"
            entry.subscribed -> "已订阅"
            else -> "订阅"
        }
        val enabled = !entry.busy && !entry.subscribed
        Box(
            modifier = Modifier
                .height(30.dp)
                .then(
                    if (entry.subscribed) Modifier.clip(RoundedCornerShape(50)).background(p.primary)
                    else Modifier.exGlass(RoundedCornerShape(50), 15.dp)
                )
                .exClick(enabled = enabled, onClick = { send(ExIntent.SubscribeChart(entry.appleId)) }, pressScale = 0.95f)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            ExText(
                text = label,
                size = 12.sp,
                weight = FontWeight.SemiBold,
                color = when {
                    entry.subscribed -> p.onPrimary
                    entry.busy -> p.onSurfaceFaint
                    else -> p.onSurface
                },
            )
        }
    }
}

@Composable
private fun ExChartArtwork(
    entry: ExChartEntry,
    size: Dp = 44.dp,
    corner: Dp = 4.dp,
    monoSize: androidx.compose.ui.unit.TextUnit = 13.sp,
) {
    val p = exPalette()
    val loader = LocalExpressiveArtwork.current
    val art by produceState<ImageBitmap?>(initialValue = null, key1 = entry.artworkUrl) {
        value = if (entry.artworkUrl.isBlank()) null else runCatching { loader.load(entry.artworkUrl) }.getOrNull()
    }
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = Modifier.size(size).clip(shape).background(p.surfaceTop),
        contentAlignment = Alignment.Center,
    ) {
        val image = art
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            ExText(
                text = entry.name.trim().take(2).uppercase().ifBlank { "AU" },
                color = p.onSurface,
                size = monoSize,
                weight = FontWeight.ExtraBold,
            )
        }
    }
}

/** 测试与预览用的本地榜单条目（真实数据来自 VM.chartEntries）。 */
internal fun demoChartEntries(names: List<String>): List<ExChartEntry> = names.mapIndexed { i, name ->
    ExChartEntry(
        appleId = "apple-$i",
        name = name,
        meta = "科技 · 作者 $i",
        link = "https://podcasts.apple.com/podcast/id$i",
        artworkUrl = "",
        subscribed = i == 0,
        busy = i == 1,
    )
}