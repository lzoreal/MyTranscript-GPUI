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
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.data.ChartCatalog
import com.myt.cover.data.ChartEntry
import com.myt.cover.data.OnlinePodcastHit
import com.myt.cover.model.Show

/** 发现页分类 chips，逐字对齐 cover-tint-2026 data.js 的 DISC_CHIPS。 */
private val DISC_CHIPS = listOf("科技", "设计", "心理", "历史", "犯罪", "商业", "科学", "音乐")

/** 在线搜索主题推荐词，对齐桌面海报墙发现页的五个英文检索词。 */
private val ONLINE_CHIPS = listOf("technology", "design", "psychology", "history", "true crime")

/**
 * 发现页（对照原型 discoverScreen）：
 * 顶部标题 + 搜索入口、分类 chips、排行榜横滑、精选合集、本站目录。
 * 排行榜数据来自本地节目目录（按单集数排序），不伪造 Apple 榜单地区数据。
 */
@Composable
fun DiscoverScreen(vm: AppViewModel, onSearch: () -> Unit) {
    val currentShow = vm.currentShow()
    var chip by remember { mutableStateOf<String?>(null) }
    var onlineInput by remember { mutableStateOf(vm.onlineQuery) }
    LaunchedEffect(vm.onlineQuery) {
        if (vm.onlineQuery.isNotBlank() && onlineInput.isBlank()) onlineInput = vm.onlineQuery
    }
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
                    contentPadding = PaddingValues(bottom = 116.dp),
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .fillMaxWidth()
                                .height(46.dp)
                                .glass(RoundedCornerShape(14.dp))
                                .cleanClick(onClick = onSearch)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MpIcon(MpIconKind.Search, Modifier.size(17.dp), Tokens.T2)
                            Text("搜索节目、单集、主题", color = Tokens.T3, fontSize = 15.sp)
                        }
                    }
                    item {
                        // 分类单行横滑（对齐原型 .mp-chips），右侧渐隐提示还有后续分类。
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .endEdgeFade(28.dp)
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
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
                                    .heightIn(min = 48.dp)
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
                        // 卡片横滑：左右 16dp 内边距 + 右侧渐隐提示还有下一张（M1）。
                        LazyRow(
                            modifier = Modifier.endEdgeFade(28.dp),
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
                            "在线搜索",
                            color = Tokens.T1,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 8.dp),
                        )
                    }
                    item(key = "online-field") {
                        // 对齐桌面海报墙发现页在线搜索：扁平 45dp 输入行内嵌主按钮「搜索」+ 英文主题 chips。
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp)
                                .height(45.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Color.White.copy(alpha = 0.045f))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(11.dp))
                                .padding(start = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MpIcon(MpIconKind.Search, Modifier.size(15.dp), Tokens.T3)
                            Box(Modifier.weight(1f)) {
                                if (onlineInput.isEmpty()) {
                                    Text("搜索节目或作者", color = Tokens.T3, fontSize = 14.sp, maxLines = 1)
                                }
                                BasicTextField(
                                    value = onlineInput,
                                    onValueChange = { onlineInput = it },
                                    singleLine = true,
                                    textStyle = androidx.compose.ui.text.TextStyle(color = Tokens.T1, fontSize = 14.sp),
                                    cursorBrush = if (onlineInput.isEmpty()) androidx.compose.ui.graphics.SolidColor(Color.Transparent)
                                    else androidx.compose.ui.graphics.SolidColor(Tokens.Accent),
                                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "在线搜索节目" },
                                )
                            }
                            PrimaryPill(
                                text = "搜索",
                                onClick = { vm.searchOnline(onlineInput) },
                                enabled = onlineInput.isNotBlank(),
                                height = 33.dp,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                    item(key = "online-chips") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(start = 18.dp, end = 18.dp, top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ONLINE_CHIPS.forEach { label ->
                                FilterChip(
                                    text = label,
                                    selected = false,
                                    height = 30.dp,
                                    compact = true,
                                    onClick = {
                                        onlineInput = label
                                        vm.searchOnline(label)
                                    },
                                )
                            }
                        }
                    }
                    item(key = "online-status") {
                        val q = vm.onlineQuery
                        val status = when {
                            vm.onlineLoading -> "正在检索「$q」…"
                            !vm.onlineError.isNullOrBlank() -> "查询失败：${vm.onlineError}"
                            q.isNotEmpty() && vm.onlineHits.isEmpty() -> "「$q」没有搜到节目。"
                            vm.onlineHits.isNotEmpty() -> "「$q」· ${vm.onlineHits.size} 个结果"
                            else -> ""
                        }
                        if (status.isNotEmpty()) {
                            Text(
                                text = status,
                                color = Tokens.T3,
                                fontSize = 11.5.sp,
                                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 2.dp),
                            )
                        }
                    }
                    itemsIndexed(vm.onlineHits, key = { _, hit -> "online:${hit.feedUrl}" }) { _, hit ->
                        OnlineSearchRow(vm, hit)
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
                        Box(Modifier.fadeUpEnter(index, key = "discover:collect")) {
                            DiscoverCollectionCard(
                                category = entry.key,
                                count = entry.value.size,
                                shows = catShows,
                                onOpen = { vm.openShow(it.id) },
                            )
                        }
                    }
                    item {
                        Text(
                            "本站目录",
                            color = Tokens.T1,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
                        )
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
private fun OnlineSearchRow(vm: AppViewModel, hit: OnlinePodcastHit) {
    val subscribed = vm.isOnlineHitSubscribed(hit)
    val busy = vm.onlineSubscribingKey == hit.feedUrl
    val art by produceState<ImageBitmap?>(initialValue = null, key1 = hit.artworkUrl) {
        value = vm.chartArtwork(hit.artworkUrl)
    }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 18.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)).background(Tokens.A10),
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
                        text = hit.name.take(2).uppercase(),
                        color = Tokens.T2,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = hit.name,
                    color = Tokens.T1,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (hit.artist.isNotBlank()) {
                    Text(
                        text = hit.artist.uppercase(),
                        color = Tokens.T3,
                        fontSize = 10.5.sp,
                        letterSpacing = 0.6.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (subscribed) {
                Text("已订阅", color = Tokens.T3, fontSize = 11.sp)
            } else {
                PrimaryPill(
                    text = if (busy) "订阅中" else "订阅",
                    onClick = { if (!busy) vm.subscribeOnlineHit(hit) },
                    enabled = !busy,
                    primary = false,
                    height = 30.dp,
                    fontSize = 11.5.sp,
                )
            }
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

@Composable
private fun DiscoverChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(text = label, selected = selected, onClick = onClick, height = 34.dp)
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
            Text("$rank", color = Tokens.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 1.dp))
            Text(
                show.name,
                color = Tokens.T1,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                // M2：固定两行占位，1 行标题的卡片不再把分类与订阅按钮顶高一截。
                minLines = 2,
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
            height = 30.dp,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun DiscoverCollectionCard(
    category: String,
    count: Int,
    shows: List<Show>,
    onOpen: (Show) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .surfaceCard()
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            shows.firstOrNull()?.let { CoverImage(it, Modifier.size(42.dp), RoundedCornerShape(10.dp), 15.sp) }
            Column(Modifier.weight(1f)) {
                Text("${category}精选", color = Tokens.T1, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("$count 个节目", color = Tokens.T3, fontSize = 12.sp)
            }
        }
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
        // M12：右侧给底栏搜索圆钮让位（圆钮中心距右缘约 30dp、半径 28dp），订阅按钮不再被压住。
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 76.dp, top = 7.dp, bottom = 7.dp),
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
                "Apple Podcasts · ${vm.chartRegion} · ${vm.chartTab}",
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