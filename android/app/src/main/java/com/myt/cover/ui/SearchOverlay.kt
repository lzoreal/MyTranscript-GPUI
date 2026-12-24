package com.myt.cover.ui

import com.myt.cover.*

import androidx.compose.ui.layout.positionInRoot

import androidx.compose.ui.layout.onGloballyPositioned

import com.myt.cover.feature.ui.liquidGlassBackdrop

import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.ui.LocalGlassBackdrop
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.resolveGlassQuality

import androidx.compose.foundation.interaction.collectIsPressedAsState

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.myt.cover.AppViewModel
import com.myt.cover.feature.ui.liquidGlassSurface
import com.myt.cover.SLEEP_OPTIONS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.myt.cover.model.Episode
import com.myt.cover.model.Screen
import com.myt.cover.model.Show
import com.myt.cover.playback.ListenOverview
import com.myt.cover.data.OnlinePodcastHit
import com.myt.cover.data.RadioStation
import com.myt.cover.feature.search.LocalSearchResult
import com.myt.cover.feature.search.SearchMatcher

private val SearchInputTextStyle = TextStyle(color = Tokens.T1, fontSize = TypeScale.Label)

// 只保留真实可过滤的范围；此前「文字稿 / 文字稿库」没有对应索引，选中必然空结果，已移除假范围。
private val SEARCH_TABS = listOf(
    "all" to "全部",
    "podcasts" to "节目",
    "episodes" to "单集",
    "radio" to "电台",
    "online" to "在线",
)
private const val SEARCH_ONLINE_DEBOUNCE_MS = 420L
private val SEARCH_TRIES = listOf("剧本", "排练", "地铁图", "记忆", "算法")
private const val SEARCH_DEBOUNCE_MS = 120L

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchOverlay(vm: AppViewModel, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf("all") }
    // 在线目录检索与本地检索合并：输入停顿 420ms 自动请求，点「搜索」/回车/最近词立即请求。
    var onlineImmediate by remember { mutableStateOf(false) }
    var onlineTrigger by remember { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    val q = query.trim()
    val searchTabs = SEARCH_TABS
    val recent = vm.recentSearches
    // 推荐词不再与最近搜索重复：重复项只占一屏高度，还让「最近」和「试试」看起来像两份同样的入口。
    val tries = remember(recent) { SEARCH_TRIES.filterNot { it in recent } }
    val feedKey = vm.externalFeedStates
    val dataKey = vm.data
    // 目录/订阅源快照在主线程廉价取得；真正扫描放 Default 线程并做 120ms 防抖，输入法连打不阻塞主线程。
    val showsSnapshot = vm.shows
    val episodesSnapshot = remember(dataKey, feedKey, showsSnapshot) {
        showsSnapshot.associate { s -> s.id to vm.episodesOf(s.id) }
    }
    val radioSnapshot = vm.radioStations
    val customRadioSnapshot = vm.radioCustomStations
    LaunchedEffect(q, onlineTrigger) {
        if (q.isNotEmpty()) {
            // 搜索电台前确保 38k 共享目录已加载；已加载/加载中时 loadRadio 直接返回。
            vm.loadRadio("all")
            if (!onlineImmediate) delay(SEARCH_ONLINE_DEBOUNCE_MS)
            onlineImmediate = false
            vm.searchOnline(q)
        }
    }
    var hits by remember { mutableStateOf(LocalSearchResult()) }
    LaunchedEffect(
        dataKey, feedKey, q, showsSnapshot, episodesSnapshot,
        radioSnapshot, customRadioSnapshot,
    ) {
        if (q.isEmpty()) {
            hits = LocalSearchResult()
            return@LaunchedEffect
        }
        delay(SEARCH_DEBOUNCE_MS)
        hits = withContext(Dispatchers.Default) {
            SearchMatcher.match(
                shows = showsSnapshot,
                episodesByShow = episodesSnapshot,
                radioStations = customRadioSnapshot + radioSnapshot,
                query = q,
            )
        }
    }
    val showHits = hits.shows
    val episodeHits = hits.episodes
    val stationHits = hits.stations
    val showsVisible = if (scope == "all" || scope == "podcasts") showHits else emptyList()
    val episodesVisible = if (scope == "all" || scope == "episodes") episodeHits else emptyList()
    val stationsVisible = if (scope == "all" || scope == "radio") stationHits else emptyList()
    val onlineMatch = q.isNotEmpty() && vm.onlineQuery.equals(q, ignoreCase = true)
    val onlineHits = if (onlineMatch) vm.onlineHits else emptyList()
    val onlineLoading = onlineMatch && vm.onlineLoading
    val onlineError = if (onlineMatch) vm.onlineError else null
    val onlinePending = q.isNotEmpty() && !onlineMatch
    val onlineWaiting = onlinePending || onlineLoading
    val onlineVisible = if (scope == "all" || scope == "online") onlineHits else emptyList()
    fun runSearch(term: String) {
        val t = term.trim()
        if (t.isEmpty()) return
        scope = "all"
        query = t
        vm.recordSearch(t)
        onlineImmediate = true
        onlineTrigger++
    }

    // 对齐桌面海报墙版检索台（pages/search/search_console.rs）：暗房/墨色底上直接落输入框、扁平文字 tab（2dp 激活下划线）、
    // 56dp 无卡片命中行（36dp 封面 + 13sp 标题 + 右侧 10.5sp 类型标签），不再用玻璃输入框 + chip 条 + 分组标题。
    InkCanvas {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircleButton(
                    icon = MpIconKind.Back,
                    contentDescription = "关闭搜索",
                    onClick = onClose,
                    size = 36.dp,
                    iconSize = 18.dp,
                    glass = false,
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(Radius.Tile))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(horizontal = Space.S),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MpIcon(MpIconKind.Search, Modifier.size(15.dp), Tokens.T3)
                    Spacer(Modifier.width(9.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text("搜索节目、单集、电台", color = Tokens.T3, fontSize = TypeScale.Label)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = {
                                query = it
                                onlineImmediate = false
                            },
                            singleLine = true,
                            textStyle = SearchInputTextStyle,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { if (q.isNotEmpty()) runSearch(q) }),
                            cursorBrush = if (query.isEmpty()) SolidColor(Color.Transparent) else SolidColor(Tokens.Accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .semantics { contentDescription = "搜索节目、单集、电台" },
                        )
                    }
                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .iconDescription("清除搜索")
                                .cleanClick { query = "" }
                                .clip(CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T2)
                        }
                    }
                }
                PrimaryPill(
                    text = "搜索",
                    onClick = { if (q.isNotEmpty()) runSearch(q) },
                    enabled = q.isNotEmpty(),
                    height = 36.dp,
                    fontSize = TypeScale.Caption,
                )
            }
            // 扁平文字 tab + 2dp 激活下划线（桌面 poster 版同款），替代 chip 条。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                searchTabs.forEach { (key, label) ->
                    val on = scope == key
                    Column(
                        modifier = Modifier
                            .width(androidx.compose.foundation.layout.IntrinsicSize.Max)
                            .cleanClick { scope = key }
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
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = dockBottomInset(vm.dockExpanded)),
            ) {
                if (q.isEmpty()) {
                    item(key = "recent-label") { SearchSectionLabel("最近搜索") }
                    if (vm.recentSearches.isEmpty()) {
                        item(key = "recent-empty") {
                            Text(
                                text = "还没有搜索记录",
                                color = Tokens.T3,
                                fontSize = TypeScale.Caption,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            )
                        }
                    } else {
                        items(vm.recentSearches, key = { "recent:$it" }) { term ->
                            Box {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .cleanClick { runSearch(term) }
                                        .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    MpIcon(MpIconKind.Clock, Modifier.size(16.dp), Tokens.T3)
                                    Text(
                                        text = term,
                                        color = Tokens.T1,
                                        fontSize = TypeScale.Label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .iconDescription("删除搜索记录")
                                            .cleanClick { vm.removeRecentSearch(term) }
                                            .clip(CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T3)
                                    }
                                }
                                Box(
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(start = 44.dp, end = 18.dp)
                                        .height(0.75.dp)
                                        .background(Tokens.A06)
                                )
                            }
                        }
                    }
                    if (tries.isNotEmpty()) {
                        item(key = "tries-label") { SearchSectionLabel("试试搜索") }
                        item(key = "tries-chips") {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp)
                                    .padding(top = 2.dp, bottom = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.Top,
                            ) {
                                tries.forEach { term ->
                                    FilterChip(text = term, selected = false, height = 32.dp, onClick = { runSearch(term) })
                                }
                            }
                        }
                    }
                } else {
                    val localEmpty = showsVisible.isEmpty() && episodesVisible.isEmpty() && stationsVisible.isEmpty()
                    if (showsVisible.isNotEmpty()) {
                        items(showsVisible, key = { "show:${it.id}" }) { s ->
                            SearchShowRow(s) {
                                onClose()
                                vm.openShow(s.id)
                            }
                        }
                    }
                    if (episodesVisible.isNotEmpty()) {
                        items(episodesVisible, key = { "ep:${it.id}" }) { ep ->
                            SearchEpisodeRow(vm, ep) {
                                onClose()
                                vm.openEpisode(ep.id)
                            }
                        }
                    }
                    if (stationsVisible.isNotEmpty()) {
                        items(stationsVisible, key = { "radio:${it.id}" }) { s ->
                            SearchStationRow(s) {
                                onClose()
                                vm.playStation(s)
                            }
                        }
                    }
                    if (scope == "all" && onlineVisible.isNotEmpty()) {
                        item(key = "online-label") { SearchSectionLabel("在线节目") }
                    }
                    if (onlineWaiting && (scope == "online" || localEmpty)) {
                        item(key = "online-loading") { SearchStatusRow("正在检索在线目录「$q」…") }
                    } else if (onlineError != null && (scope == "online" || localEmpty)) {
                        item(key = "online-error") { SearchStatusRow("在线检索失败：$onlineError") }
                    }
                    items(onlineVisible, key = { "online:${it.feedUrl}" }) { hit ->
                        SearchOnlineRow(vm, hit)
                    }
                    val emptyLocalAndOnline = localEmpty && onlineVisible.isEmpty() && !onlineWaiting && onlineError == null
                    val emptyInScope = when (scope) {
                        "online" -> onlineVisible.isEmpty() && !onlineWaiting && onlineError == null
                        "all" -> emptyLocalAndOnline
                        else -> localEmpty
                    }
                    if (emptyInScope) {
                        item(key = "empty") { EmptyHint("没有匹配「$q」的结果", icon = MpIconKind.Search) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSectionLabel(text: String) {
    Text(
        text = text,
        color = Tokens.SectionLabel,
        fontSize = TypeScale.Meta,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp,
        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 8.dp),
    )
}

/** 桌面 poster 检索台同款命中行：56dp 平铺、36dp 封面、13sp 标题、10.5sp 右侧类型标签、白 6% 细分割线。 */
@Composable
private fun SearchFlatRow(
    onClick: () -> Unit,
    tag: String,
    leading: @Composable () -> Unit,
    title: String,
    meta: String? = null,
    titleMaxLines: Int = 1,
    trailing: (@Composable () -> Unit)? = null,
) {
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .cleanClick(onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S),
        ) {
            leading()
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Tokens.T1,
                    fontSize = TypeScale.Label,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 18.sp,
                    maxLines = titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!meta.isNullOrBlank()) {
                    Text(
                        text = meta,
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (trailing != null) {
                trailing()
            } else {
                Text(text = tag, color = Tokens.T3, fontSize = TypeScale.Meta)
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
private fun SearchStatusRow(text: String) {
    Text(
        text = text,
        color = Tokens.T3,
        fontSize = TypeScale.Meta,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = Space.S),
    )
}

@Composable
private fun SearchOnlineArt(vm: AppViewModel, hit: OnlinePodcastHit) {
    val art by produceState<ImageBitmap?>(initialValue = null, key1 = hit.artworkUrl) {
        value = vm.chartArtwork(hit.artworkUrl)
    }
    Box(
        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(Radius.Tiny)).background(Tokens.A10),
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
                fontSize = TypeScale.Meta,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** 在线目录命中：与本地命中同规格 56dp 行，右侧操作改为订阅按钮。 */
@Composable
private fun SearchOnlineRow(vm: AppViewModel, hit: OnlinePodcastHit) {
    val subscribed = vm.isOnlineHitSubscribed(hit)
    val busy = vm.onlineSubscribingKey == hit.feedUrl
    SearchFlatRow(
        onClick = { if (!subscribed && !busy) vm.subscribeOnlineHit(hit) },
        tag = "在线",
        leading = { SearchOnlineArt(vm, hit) },
        title = hit.name,
        meta = hit.artist.takeIf { it.isNotBlank() }?.uppercase(),
        titleMaxLines = 2,
        trailing = {
            if (subscribed) {
                Text("已订阅", color = Tokens.T3, fontSize = TypeScale.Meta)
            } else {
                PrimaryPill(
                    text = if (busy) "订阅中" else "订阅",
                    onClick = { if (!busy) vm.subscribeOnlineHit(hit) },
                    enabled = !busy,
                    primary = false,
                    height = 30.dp,
                    fontSize = TypeScale.Meta,
                )
            }
        },
    )
}

@Composable
private fun SearchShowRow(show: Show, onClick: () -> Unit) {
    SearchFlatRow(
        onClick = onClick,
        tag = "节目",
        leading = { CoverImage(show, Modifier.size(36.dp), RoundedCornerShape(Radius.Tiny), 13.sp) },
        title = show.name,
        meta = "${show.host} · ${show.cat}",
    )
}

@Composable
private fun SearchEpisodeRow(vm: AppViewModel, ep: Episode, onClick: () -> Unit) {
    val show = vm.show(ep.showId) ?: return
    SearchFlatRow(
        onClick = onClick,
        tag = "单集",
        leading = { CoverImage(show, Modifier.size(36.dp), RoundedCornerShape(Radius.Tiny), 13.sp) },
        title = ep.title,
        meta = "${show.name} · ${ep.dateLabel} · ${formatDurationLabel(ep.durationSec)}",
        titleMaxLines = 2,
    )
}

@Composable
private fun SearchStationRow(station: RadioStation, onClick: () -> Unit) {
    val meta = listOf(station.country, station.city, station.tags)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
        .ifBlank { "网络电台" }
    SearchFlatRow(
        onClick = onClick,
        tag = "电台",
        leading = { StationArt(station, 36) },
        title = station.name,
        meta = meta,
    )
}

/** 复用返回箭头图标并旋转成右侧 ›。 */
fun Modifier.rotateChevron(): Modifier = this.then(Modifier.rotate(180f))

