package com.myt.cover.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.data.ChartCatalog
import com.myt.cover.data.ChartEntry
import com.myt.cover.model.Show

/** 发现页分类 chips，逐字对齐 cover-tint-2026 data.js 的 DISC_CHIPS。 */
private val DISC_CHIPS = listOf("科技", "设计", "心理", "历史", "犯罪", "商业", "科学", "音乐")

/**
 * 发现页（对照原型 discoverScreen）：
 * 顶部标题 + 搜索入口、分类 chips、排行榜横滑、精选合集、本站目录。
 * 排行榜数据来自本地节目目录（按单集数排序），不伪造 Apple 榜单地区数据。
 */
@Composable
fun DiscoverScreen(vm: AppViewModel, onSearch: () -> Unit) {
    val currentShow = vm.currentShow()
    var chip by remember { mutableStateOf<String?>(null) }
    val dataKey = vm.data
    val feedKey = vm.externalFeedStates
    val all = remember(dataKey, feedKey) {
        vm.shows.filter { it.cat != "外部源" }.ifEmpty { vm.shows }
    }
    val filtered = remember(all, chip) { if (chip == null) all else all.filter { it.cat == chip } }
    val chipPool = if (filtered.isNotEmpty()) filtered else all
    val ranked = remember(all) { all.sortedByDescending { vm.episodesOf(it.id).size }.take(8) }
    val topCats = remember(all) {
        all.groupBy { it.cat }.entries.sortedByDescending { it.value.size }.take(2)
    }

    Box(Modifier.fillMaxSize()) {
        TintBackground(show = currentShow) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "发现",
                            color = Tokens.T1,
                            fontSize = TypeScale.DisplaySize,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = TypeScale.DisplayTracking,
                            lineHeight = 32.sp,
                        )
                        Text(
                            "全网播客与本站精选",
                            color = Tokens.T2,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    CircleButton(
                        icon = MpIconKind.Search,
                        contentDescription = "搜索",
                        onClick = onSearch,
                        size = 38.dp,
                        iconSize = 19.dp,
                        glass = true,
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 150.dp),
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Tokens.A10)
                                .border(0.8.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                                .cleanClick(onClick = onSearch)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MpIcon(MpIconKind.Search, Modifier.size(17.dp), Tokens.T3)
                            Text("搜索节目、单集、主题", color = Tokens.T3, fontSize = 14.sp)
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DISC_CHIPS.forEach { c ->
                                DiscoverChip(c, selected = chip == c) { chip = if (chip == c) null else c }
                            }
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("排行榜", color = Tokens.T1, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .cleanClick { vm.discoverChartOpen = true }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text("${vm.chartRegion} · ${vm.chartTab}", color = Tokens.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                MpIcon(MpIconKind.Back, Modifier.size(13.dp).rotateChevron(), Tokens.Accent)
                            }
                        }
                    }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(ranked, key = { "rank:${it.id}" }) { show ->
                                DiscoverRankCard(
                                    rank = ranked.indexOf(show) + 1,
                                    show = show,
                                    subscribed = vm.isSubscribed(show.id),
                                    onOpen = { vm.openShow(show.id) },
                                    onToggleSub = { vm.toggleSubscription(show.id) },
                                )
                            }
                        }
                    }
                    item {
                        Text(
                            "本页横滑为本地目录榜（按集数）；右上角可看 Apple Podcasts 22 地区公开榜。",
                            color = Tokens.T3,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                        )
                    }
                    item {
                        Text(
                            "精选合集",
                            color = Tokens.T1,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
                        )
                    }
                    itemsIndexed(topCats, key = { _, entry -> "collect:${entry.key}" }) { index, entry ->
                        val catShows = entry.value.take(3)
                        val eps = entry.value.sumOf { vm.episodesOf(it.id).size }
                        Box(Modifier.fadeUpEnter(index, key = "discover:collect")) {
                            DiscoverCollectionCard(
                                category = entry.key,
                                count = entry.value.size,
                                episodeCount = eps,
                                shows = catShows,
                                onOpen = { vm.openShow(it.id) },
                            )
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Text("本站目录", color = Tokens.T1, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text("${chipPool.size} 个节目 · 本地目录", color = Tokens.T3, fontSize = 11.sp)
                        }
                    }
                    itemsIndexed(chipPool.take(4), key = { _, show -> "cat:${show.id}" }) { index, show ->
                        Box(Modifier.fadeUpEnter(index, key = "discover:catalog")) {
                            DiscoverCatalogRow(
                                show = show,
                                subscribed = vm.isSubscribed(show.id),
                                onOpen = { vm.openShow(show.id) },
                                onToggleSub = { vm.toggleSubscription(show.id) },
                            )
                        }
                    }
                }
            }
        }
        if (vm.discoverChartOpen) {
            ChartSheet(
                vm = vm,
                onDismiss = { vm.discoverChartOpen = false },
            )
        }
    }
}

@Composable
private fun DiscoverChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(if (selected) Tokens.Accent else Tokens.A10)
            .border(0.8.dp, if (selected) Color.Transparent else Color.White.copy(alpha = 0.14f), shape)
            .cleanClick(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) Color(0xFF0E1418) else Tokens.T2,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
private fun DiscoverRankCard(
    rank: Int,
    show: Show,
    subscribed: Boolean,
    onOpen: () -> Unit,
    onToggleSub: () -> Unit,
) {
    Column(
        modifier = Modifier.width(136.dp),
    ) {
        CoverImage(
            show,
            Modifier
                .fillMaxWidth()
                .height(136.dp)
                .cleanClick(onClick = onOpen),
            RoundedCornerShape(14.dp),
            30.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("$rank", color = Tokens.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(
                show.name,
                color = Tokens.T1,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .cleanClick(onClick = onOpen),
            )
        }
        Text(
            show.cat,
            color = Tokens.T3,
            fontSize = 11.sp,
            maxLines = 1,
            modifier = Modifier.padding(top = 2.dp),
        )
        PrimaryPill(
            text = if (subscribed) "已订阅" else "订阅",
            onClick = onToggleSub,
            primary = false,
            height = 28.dp,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun DiscoverCollectionCard(
    category: String,
    count: Int,
    episodeCount: Int,
    shows: List<Show>,
    onOpen: (Show) -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(shape)
            .background(Tokens.A10)
            .border(0.8.dp, Color.White.copy(alpha = 0.10f), shape)
            .padding(14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            shows.firstOrNull()?.let { CoverImage(it, Modifier.size(42.dp), RoundedCornerShape(10.dp), 15.sp) }
            Column(Modifier.weight(1f)) {
                Text("${category}精选", color = Tokens.T1, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("$count 个节目 · 共 $episodeCount 集", color = Tokens.T3, fontSize = 11.sp)
            }
        }
        Text(
            "按顺序听完这一组，是理解这个门类最快的路。",
            color = Tokens.T2,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 10.dp),
        )
        Row(
            modifier = Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            shows.forEach { show ->
                CoverImage(
                    show,
                    Modifier
                        .size(56.dp)
                        .cleanClick { onOpen(show) },
                    RoundedCornerShape(12.dp),
                    17.sp,
                )
            }
        }
    }
}

@Composable
private fun DiscoverCatalogRow(
    show: Show,
    subscribed: Boolean,
    onOpen: () -> Unit,
    onToggleSub: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(
            show,
            Modifier
                .size(48.dp)
                .cleanClick(onClick = onOpen),
            RoundedCornerShape(10.dp),
            17.sp,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .cleanClick(onClick = onOpen),
        ) {
            Text(
                show.name,
                color = Tokens.T1,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${show.host} · ${show.cat}",
                color = Tokens.T3,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        PrimaryPill(
            text = if (subscribed) "已订阅" else "订阅",
            onClick = onToggleSub,
            primary = false,
            height = 30.dp,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun ChartSheet(
    vm: AppViewModel,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) {
        if (!vm.chartLoading && vm.chartEntries.isEmpty() && vm.chartError == null) {
            vm.loadChart()
        }
    }
    GlassSheet(title = "排行榜", onDismiss = onDismiss) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChartCatalog.regions.forEach { region ->
                DiscoverChip(region, selected = vm.chartRegion == region) { vm.selectChartRegion(region) }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChartCatalog.tabs.forEach { tab ->
                DiscoverChip(tab, selected = vm.chartTab == tab) { vm.selectChartTab(tab) }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Apple Podcasts 公开榜 · ${vm.chartRegion} · ${vm.chartTab}（心理取 Health & Fitness 榜）",
                color = Tokens.T3,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                "刷新",
                color = Tokens.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .cleanClick { vm.loadChart(force = true) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        when {
            vm.chartLoading -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(color = Tokens.Accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("正在加载 ${vm.chartRegion} · ${vm.chartTab} 榜单…", color = Tokens.T2, fontSize = 13.sp)
                }
            }
            vm.chartError != null -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "榜单加载失败：${vm.chartError}",
                        color = Tokens.T2,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    PrimaryPill(
                        text = "重试",
                        onClick = { vm.loadChart(force = true) },
                        height = 36.dp,
                        fontSize = 13.sp,
                    )
                }
            }
            vm.chartEntries.isEmpty() -> EmptyHint("该榜单暂时没有节目")
            else -> {
                Box(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    LazyColumn(Modifier.fillMaxWidth()) {
                        itemsIndexed(vm.chartEntries, key = { _, entry -> entry.appleId }) { index, entry ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .fadeUpEnter(index, key = "chart:${vm.chartRegion}:${vm.chartTab}")
                            ) {
                                ChartRow(
                                    vm = vm,
                                    rank = index + 1,
                                    entry = entry,
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun ChartRow(
    vm: AppViewModel,
    rank: Int,
    entry: ChartEntry,
) {
    val context = LocalContext.current
    val subscribed = vm.isChartSubscribed(entry)
    val busy = vm.chartSubscribingId == entry.appleId
    val openLink = {
        if (entry.link.isNotBlank()) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(entry.link))) }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "$rank",
            color = if (rank <= 3) Tokens.Accent else Tokens.T3,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(22.dp),
        )
        ChartArtwork(
            vm = vm,
            entry = entry,
            modifier = Modifier
                .size(44.dp)
                .cleanClick(onClick = openLink),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .cleanClick(onClick = openLink),
        ) {
            Text(
                entry.name,
                color = Tokens.T1,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(entry.genre, entry.artist).filter { it.isNotBlank() }.joinToString(" · "),
                color = Tokens.T3,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PrimaryPill(
            text = when {
                busy -> "查询中"
                subscribed -> "已订阅"
                else -> "订阅"
            },
            onClick = { if (!subscribed && !busy) vm.subscribeChartEntry(entry) },
            enabled = !busy,
            primary = false,
            height = 30.dp,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun ChartArtwork(vm: AppViewModel, entry: ChartEntry, modifier: Modifier = Modifier) {
    val art by produceState<ImageBitmap?>(initialValue = null, key1 = entry.artworkUrl) {
        value = vm.chartArtwork(entry.artworkUrl)
    }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier.clip(shape).background(Tokens.A10),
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
            Text(
                text = entry.name.take(2).uppercase(),
                color = Tokens.T2,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}