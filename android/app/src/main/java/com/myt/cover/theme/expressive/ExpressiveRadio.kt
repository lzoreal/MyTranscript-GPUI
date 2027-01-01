package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.myt.cover.StartupTrace
import com.myt.cover.feature.radio.RadioFilterLabels
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.motion.Signature
import com.myt.cover.ui.rememberRadioArtwork
import com.myt.cover.ui.rememberRadioNowArtwork
import java.util.Locale

/**
 * 电台：在播 Hero（无活动台时回落「继续收听」）+ 精简分类胶囊 + 继续收听 / 换台 / 收藏 / 自建 /
 * 接下来播出 / 分类探索 + 分层电台列表。目录项的地区 / 标签 / 编码 / 码率 / 线路数都来自
 * [ExStation] 真实字段，不编造额外数据。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExRadioView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val err = state.radioError
    val stations = state.radioStations
    // 诊断打点：目录就绪后的首帧组合/绘制（只记一次），用于测「点电台 → 可见列表」耗时。
    val catalogCount = stations.size
    if (catalogCount > 0) {
        SideEffect { StartupTrace.markOnce("radio.ui.composed(n=$catalogCount)") }
        LaunchedEffect(catalogCount) {
            withFrameNanos { }
            StartupTrace.markOnce("radio.ui.drawn(n=$catalogCount)")
        }
    }
    val favCategory = state.radioCategory == ExRadioCat.Favorites.key
    val mineCategory = state.radioCategory == ExRadioCat.Mine.key
    val allCategory = state.radioCategory == ExRadioCat.All.key
    val countryActive = state.radioCountryCode.isNotBlank()
    val languageActive = state.radioLanguage.isNotBlank()
    val filtering = !favCategory && !mineCategory && (countryActive || languageActive)
    val matterOn = LocalExpressiveMatter.current
    val playingId = state.radioOnAir?.takeIf { state.isPlaying }?.id
    val hero = state.radioHero
    val favorites = state.radioFavoriteShelf
    val custom = state.radioCustomStations.take(5)
    // 无活动台时不再另放一张「继续收听」顶部大卡（它与换台焦点盘展示同一台）；把收藏台并回「继续收听」横架即可。
    val resume = if (state.radioOnAir == null) {
        (favorites + state.radioResumeStations).distinctBy { it.id }.take(8)
    } else {
        state.radioResumeStations
    }
    val heroPlayer = hero?.let { st -> state.radioPlayer?.takeIf { it.station.id == st.id } }
    val upNext = heroPlayer?.scheduleUpcoming.orEmpty()
    // 「高音质电台」内容横架：只从目录真实元数据筛（高音质标记或码率 ≥ 256k），排除当前焦点台避免首屏重复；
    // 按国家分组轮取，避免头部全是同一家电台网的多语种频道。
    val qualities = remember(stations, hero?.id) {
        val pool = stations.filter { (it.hq || it.bitrate >= 256) && it.id != hero?.id }
        val byCountry = pool
            .groupBy { it.country.ifBlank { it.city.ifBlank { "其他" } } }
            .values
            .map { group ->
                group.sortedWith(compareByDescending<ExStation> { it.streamCount }.thenByDescending { it.bitrate })
            }
            .sortedByDescending { it.first().streamCount }
        buildList {
            var rank = 0
            while (size < 6 && byCountry.any { it.size > rank }) {
                byCountry.forEach { group ->
                    if (group.size > rank && size < 6) add(group[rank])
                }
                rank++
            }
        }
    }
    // 底栏再点「电台」：列表回到顶部（不重建状态）。
    val listState = rememberLazyListState()
    LaunchedEffect(state.radioScrollTopTick) {
        if (state.radioScrollTopTick > 0) runCatching { listState.scrollToItem(0) }
    }
    // 真实目录单分类可达数百台：必须懒加载；横向架子不放在同一滚动列里，避免整表组合。
    val pullState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = state.radioLoading && stations.isNotEmpty(),
        onRefresh = { send(ExIntent.RetryRadio) },
        state = pullState,
        modifier = modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = state.radioLoading && stations.isNotEmpty(),
                modifier = Modifier.align(Alignment.TopCenter),
                containerColor = p.surfaceHigh,
                color = p.primary,
            )
        },
    ) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("ex-radio-list"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(52.dp).padding(start = ExPageGutter, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExHomeMeButton(onClick = { send(ExIntent.OpenMe) })
                    Spacer(Modifier.weight(1f))
                    // 「我的电台」分类保留「添加电台」入口；目录刷新改为列表顶部下拉。
                    if (mineCategory) {
                        ExIconButton(
                            icon = MpIconKind.Plus,
                            contentDescription = "添加电台",
                            onClick = { send(ExIntent.OpenAddStation) },
                            size = 40.dp,
                            iconSize = 20.dp,
                            glass = false,
                            tint = p.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    ExHomeSettingsButton(onClick = { send(ExIntent.OpenSettings) })
                }

                val air = state.radioOnAir
                val motionOn = LocalExpressiveMotion.current
                // 只有真有活动台才铺在播主卡；没有活动台时由下方「换台」焦点盘承担唯一的主视觉，避免同一台叠两张卡。
                if (air != null) {
                    val top = RadioTopStation(onAir = true, station = air)
                    if (!motionOn) {
                        RadioTopCard(top, state, send)
                    } else {
                        AnimatedContent(
                            targetState = top,
                            contentKey = { "${it.onAir}:${it.station.id}" },
                            transitionSpec = {
                                (
                                    fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                                        slideInVertically(tween(Motion.BASE, easing = Motion.Decel)) { it / 20 }
                                    ) togetherWith (
                                    fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                                        slideOutVertically(tween(Motion.EXIT, easing = Motion.Accel)) { -it / 28 }
                                    )
                            },
                            label = "exRadioTop",
                        ) { shown ->
                            RadioTopCard(shown, state, send)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .exHScrollFade(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // 顶部分类胶囊只保留三个主入口；主题分类在下方探索网格。
                    listOf(ExRadioCat.All, ExRadioCat.Favorites, ExRadioCat.Mine).forEach { cat ->
                        ExChip(
                            text = cat.label,
                            selected = state.radioCategory == cat.key,
                            onClick = { send(ExIntent.SetRadioCategory(cat.key)) },
                        )
                    }
                }
                if (!favCategory && !mineCategory) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .exHScrollFade()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExChip(
                            text = if (countryActive) "国家/地区 · ${RadioFilterLabels.country(state.radioCountryCode)}" else "国家/地区",
                            selected = countryActive,
                            onClick = { send(ExIntent.OpenRadioCountryFilter) },
                            modifier = Modifier.testTag("ex-radio-filter-country"),
                        )
                        ExChip(
                            text = if (languageActive) "语言 · ${RadioFilterLabels.language(state.radioLanguage)}" else "语言",
                            selected = languageActive,
                            onClick = { send(ExIntent.OpenRadioLanguageFilter) },
                            modifier = Modifier.testTag("ex-radio-filter-language"),
                        )
                        if (countryActive || languageActive) {
                            ExChip(
                                text = "清除",
                                onClick = { send(ExIntent.ClearRadioFilter) },
                                modifier = Modifier.testTag("ex-radio-filter-clear"),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))

                when {
                    err != null -> Box(Modifier.padding(horizontal = ExPageGutter, vertical = 6.dp)) {
                        ExRadioErrorRow(message = err, onRetry = { send(ExIntent.RetryRadio) })
                    }
                    stations.isEmpty() && state.radioLoading -> Column(
                        modifier = Modifier.padding(start = ExPageGutter, end = ExPageGutter, top = 8.dp, bottom = 4.dp),
                    ) {
                        ExThinkingText(
                            text = "正在加载电台目录…",
                            size = 14.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                        )
                        // 首次进入无本地目录，要联网拉约 23 MB 完整目录（慢网下要等几十秒），给出预期免得像卡死
                        ExText(
                            text = "首次进入需联网下载完整目录，约 23 MB；加载完成后下次秒开",
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint.copy(alpha = 0.8f),
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    stations.isEmpty() -> ExText(
                        text = when {
                            favCategory -> "还没有收藏电台"
                            mineCategory -> "还没有自建电台"
                            filtering -> "没有符合筛选的电台"
                            else -> "暂无电台"
                        },
                        size = 14.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.exEmptyAppear(state.radioCategory).padding(start = ExPageGutter, end = ExPageGutter, top = 8.dp, bottom = 4.dp),
                    )
                    else -> Spacer(Modifier.height(2.dp))
                }
            }
        }
        if (err == null && stations.isNotEmpty()) {
            // 换台焦点置顶（紧跟分类）：转盘是电台页的核心操作，首屏必须完整露出，不被迷你条/Dock 压住；
            // 顶部已有在播/继续收听主卡，「继续收听」横架是次级入口，下沉到换台之后。
            item(key = "spotlight-head", contentType = "section") {
                ExSectionHeader(
                    title = "换台",
                    modifier = Modifier.padding(horizontal = 6.dp),
                    trailing = {
                        ExText(radioCountText(stations.size), size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                    },
                )
            }
            item(key = "spotlight", contentType = "spotlight") {
                if (matterOn) {
                    ExStationReel(stations = stations, state = state, send = send)
                } else {
                    // 自研母题「电台换台」（默认形态，非拟物）：焦点圆标 + 左右屏缘各露 12dp 邻标。
                    ExStationSwitch(stations = stations, state = state, send = send)
                }
            }
            if (!filtering && resume.isNotEmpty()) {
                item(key = "resume-head", contentType = "section") {
                    ExSectionHeader(
                        title = "继续收听",
                        modifier = Modifier.padding(horizontal = 6.dp),
                        trailing = {
                            ExText("${resume.size} 家", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                        },
                    )
                }
                item(key = "resume-shelf", contentType = "shelf") {
                    ExRadioResumeShelf(stations = resume, playingId = playingId, send = send)
                }
            }
            if (allCategory && qualities.size >= 2) {
                item(key = "quality-head", contentType = "section") {
                    ExSectionHeader(
                        title = "高音质电台",
                        modifier = Modifier.padding(horizontal = 6.dp),
                        trailing = {
                            ExText("${qualities.size} 家", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                        },
                    )
                }
                item(key = "quality-shelf", contentType = "shelf") {
                    ExRadioQualityShelf(stations = qualities, playingId = playingId, send = send)
                }
            }
            if (!filtering && !favCategory && !mineCategory && favorites.isNotEmpty()) {
                item(key = "fav-head", contentType = "section") {
                    ExSectionHeader(
                        title = "我的收藏",
                        modifier = Modifier.padding(horizontal = 6.dp),
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ExText("${favorites.size} 家", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                                if (favorites.size >= 5) {
                                    Spacer(Modifier.width(4.dp))
                                    ExSectionAction("查看全部", onClick = { send(ExIntent.SetRadioCategory(ExRadioCat.Favorites.key)) })
                                }
                            }
                        },
                    )
                }
                item(key = "fav-shelf", contentType = "shelf") {
                    ExRadioFavoriteShelf(stations = favorites, playingId = playingId, send = send)
                }
            }
            if (!filtering && !mineCategory && custom.isNotEmpty()) {
                item(key = "custom-head", contentType = "section") {
                    ExSectionHeader(
                        title = "我的电台",
                        modifier = Modifier.padding(horizontal = 6.dp),
                        trailing = {
                            ExSectionAction("添加", onClick = { send(ExIntent.OpenAddStation) })
                        },
                    )
                }
                item(key = "custom-shelf", contentType = "shelf") {
                    ExRadioCustomShelf(stations = custom, playingId = playingId, send = send)
                }
            }
            if (!filtering && allCategory && upNext.isNotEmpty()) {
                item(key = "upnext-head", contentType = "section") {
                    ExSectionHeader(
                        title = "接下来播出",
                        modifier = Modifier.padding(horizontal = 6.dp),
                        trailing = {
                            ExText(hero?.name.orEmpty(), size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint, maxLines = 1)
                        },
                    )
                }
                item(key = "upnext", contentType = "card") {
                    ExRadioUpNext(upNext, Modifier.padding(horizontal = 16.dp))
                }
            }
            if (!filtering && allCategory) {
                item(key = "cat-grid-head", contentType = "section") {
                    ExSectionHeader(
                        title = "按分类探索",
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
                item(key = "cat-grid", contentType = "grid") {
                    ExRadioCategoryGrid(send = send, modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
            item(key = "list-head", contentType = "section") {
                ExSectionHeader(
                    title = radioListTitle(state.radioCategory),
                    modifier = Modifier.padding(horizontal = 6.dp),
                    trailing = {
                        ExText("共 ${radioCountText(stations.size)}", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                    },
                )
            }
            items(stations, key = { "station-${it.id}" }, contentType = { "station" }) { st ->
                ExRadioStationRow(
                    station = st,
                    playing = st.id == playingId,
                    send = send,
                    modifier = exAnimateItem(),
                )
            }
            item(key = "list-foot", contentType = "foot") { Spacer(Modifier.height(4.dp)) }
        }
    }
    }
}

/** 台数显示：上万级别目录（真实目录 3 万+ 台）折算为「3.8 万家」，避免长串数字撑乱分区标题。 */
private fun radioCountText(n: Int): String {
    if (n < 10_000) return "$n 家"
    val wan = n / 10_000f
    val text = if (wan >= 100f) "%.0f".format(Locale.US, wan) else "%.1f".format(Locale.US, wan)
    return "${text.trimEnd('0').trimEnd('.')} 万家"
}

/** 列表分区标题：All / 收藏 / 我的 / 其它分类都不与分类胶囊文字重复。 */
private fun radioListTitle(categoryKey: String): String = when (categoryKey) {
    ExRadioCat.All.key -> "全部电台"
    ExRadioCat.Favorites.key -> "收藏的电台"
    ExRadioCat.Mine.key -> "我的电台"
    else -> {
        val label = ExRadioCat.entries.firstOrNull { it.key == categoryKey }?.label.orEmpty()
        if (label.isBlank()) "电台目录" else "${label}电台"
    }
}

/** 电台页顶部主卡数据：活动台（在播卡）或回落站（继续收听卡）。 */
private data class RadioTopStation(val onAir: Boolean, val station: ExStation)

/** 电台页顶部主卡：有活动台显示在播卡 + 可展开的实时识别区，否则回落为「继续收听」卡。 */
@Composable
private fun RadioTopCard(top: RadioTopStation, state: ExUiState, send: (ExIntent) -> Unit) {
    val motionOn = LocalExpressiveMotion.current
    val liveId = state.radioLiveId
    val liveHere = liveId != null && state.live.episodeId == liveId && (state.live.on || state.live.err)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (top.onAir) {
            val station = top.station
            Spacer(Modifier.height(8.dp))
            // 实时识别字幕直接替换在播卡里的「正在播放」一行，不再在卡片下方另起识别面板。
            val liveSubtitle = if (state.live.on && liveHere) exLiveCaption(state.live) else ""
            ExRadioOnAirCard(
                station = station,
                nowLine = liveSubtitle.ifEmpty { state.radioNowLine },
                player = state.radioPlayer?.takeIf { it.station.id == station.id },
                playing = state.isPlaying,
                liveAvailable = state.live.moduleOn && liveId != null,
                liveHere = state.live.on && liveHere,
                onOpen = { send(ExIntent.OpenRadioPlayer) },
                onToggleLive = { send(ExIntent.LiveToggle) },
                onTogglePlay = { send(ExIntent.ToggleRadioPlay) },
            )
        } else {
            // 没有活动台：不摆空 Hero，回落到收藏 / 自建 / 目录首台「继续收听」。
            Spacer(Modifier.height(8.dp))
            ExRadioResumeHero(station = top.station, send = send)
        }
    }
}

/** 加载失败提示：错误文案 + 重试键（真实调 vm.loadRadio(force)）。 */
/** 无活动台时的 Hero 回落卡：收藏 / 自建 / 目录首台「继续收听」，点卡片看详情，点圆键起播。 */
@Composable
private fun ExRadioResumeHero(
    station: ExStation,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(112.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    listOf(p.surfaceHigh, p.surfaceTop, p.surfaceLow)
                )
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(18.dp))
                .exClick(onClick = { send(ExIntent.OpenStation(station.id)) }, pressScale = 0.99f, highlight = 0.03f)
                .testTag("ex-radio-resume-hero"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExStationTile(
                name = station.name,
                artworkUrl = station.artworkUrl,
                size = 72.dp,
                monoSize = 24.sp,
                container = p.surfaceHigh,
                content = p.onSurface,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                ExText("继续收听", size = 11.sp, weight = FontWeight.Bold, color = p.primary, letterSpacing = 0.4.sp)
                Spacer(Modifier.height(3.dp))
                ExText(station.name, size = 19.sp, weight = FontWeight.Bold, color = p.onSurface, maxLines = 1, lineHeight = 23.sp)
                val sub = station.meta.ifBlank { stationPlaceLine(station) }
                if (sub.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    ExText(sub, size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, maxLines = 1, lineHeight = 16.sp)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        ExIconButton(
            icon = MpIconKind.Play,
            contentDescription = "播放 ${station.name}",
            onClick = { send(ExIntent.PlayStation(station.id)) },
            size = 46.dp,
            iconSize = 20.dp,
            glass = false,
            container = p.primary,
            tint = p.onPrimary,
        )
    }
}

/** 「高音质电台」内容横架：参考电台首页的精选内容卡，大台层 + 真实码率/音质 + 直接起播键。 */
@Composable
private fun ExRadioQualityShelf(
    stations: List<ExStation>,
    playingId: String?,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    LazyRow(
        modifier = Modifier.fillMaxWidth().testTag("ex-radio-quality-shelf"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(stations, key = { "quality-${it.id}" }, contentType = { "quality-station" }) { st ->
            val playing = st.id == playingId
            Row(
                modifier = Modifier
                    .width(252.dp)
                    .height(128.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                p.primaryContainer.copy(alpha = if (p.dark) 0.72f else 0.85f),
                                p.surfaceHigh,
                            ),
                        ),
                    )
                    .exClick(onClick = { send(ExIntent.OpenStation(st.id)) }, pressScale = 0.98f, highlight = 0.04f)
                    .semantics { contentDescription = "打开高音质电台 ${st.name}" }
                    .testTag("ex-radio-quality-${st.id}")
                    .padding(14.dp)
                    .then(exAnimateItem()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExStationTile(
                    name = st.name,
                    artworkUrl = st.artworkUrl,
                    size = 52.dp,
                    monoSize = 16.sp,
                    container = p.primaryContainer,
                    content = p.onPrimaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    accent = true,
                )
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val spec = buildList {
                            if (st.hq) add("高音质")
                            if (st.codec.isNotBlank()) add(st.codec.trim())
                            if (st.bitrate > 0) add("${st.bitrate}k")
                        }.joinToString(" · ")
                        if (spec.isNotBlank()) {
                            ExText(
                                text = spec,
                                size = 10.sp,
                                weight = FontWeight.Bold,
                                color = p.primary,
                                maxLines = 1,
                                letterSpacing = 0.2.sp,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    ExText(
                        text = st.name,
                        size = 15.5.sp,
                        weight = FontWeight.ExtraBold,
                        color = p.onSurface,
                        maxLines = 2,
                        lineHeight = 18.5.sp,
                    )
                    val place = stationPlaceLine(st)
                    if (place.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        ExText(
                            text = place,
                            size = 11.5.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                ExIconButton(
                    icon = if (playing) MpIconKind.Pause else MpIconKind.Play,
                    contentDescription = if (playing) "暂停 ${st.name}" else "立即播放 ${st.name}",
                    onClick = { send(ExIntent.PlayStation(st.id)) },
                    size = 40.dp,
                    iconSize = 18.dp,
                    glass = false,
                    container = if (playing) p.primary else p.surfaceTop,
                    tint = if (playing) p.onPrimary else p.onSurface,
                )
            }
        }
    }
}

/** 横架卡片台标：参考电台类应用「最近收听/预设」的圆角方形台卡，与换台圆盘形成形态区分。 */
@Composable
private fun ExShelfStationTile(st: ExStation, playing: Boolean) {
    val p = exPalette()
    Box(contentAlignment = Alignment.BottomEnd) {
        ExStationTile(
            name = st.name,
            artworkUrl = st.artworkUrl,
            size = 92.dp,
            monoSize = 28.sp,
            container = if (playing) p.primary else p.surfaceHigh,
            content = if (playing) p.onPrimary else p.onSurface,
            shape = RoundedCornerShape(22.dp),
            accent = true,
        )
        if (st.isLive) {
            Box(
                modifier = Modifier
                    .padding(6.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(p.surface)
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(p.primary),
            )
        }
    }
}

/** 「继续收听」横架：台标 + 台名 + 地区，点开详情；正在播的台主色高亮。 */
@Composable
private fun ExRadioResumeShelf(
    stations: List<ExStation>,
    playingId: String?,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    LazyRow(
        modifier = Modifier.fillMaxWidth().testTag("ex-radio-resume-shelf"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(stations, key = { "resume-${it.id}" }, contentType = { "resume-station" }) { st ->
            val playing = st.id == playingId
            Column(
                modifier = Modifier
                    .width(126.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .exClick(onClick = { send(ExIntent.OpenStation(st.id)) }, pressScale = 0.97f, highlight = 0.03f)
                    .semantics { contentDescription = "继续收听 ${st.name}" }
                    .testTag("ex-radio-resume-${st.id}")
                    .padding(vertical = 4.dp)
                    .then(exAnimateItem()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExShelfStationTile(st, playing)
                Spacer(Modifier.height(8.dp))
                ExText(
                    text = st.name,
                    size = 12.5.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurface,
                    maxLines = 2,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                )
                val sub = stationPlaceLine(st)
                if (sub.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    ExText(
                        text = sub,
                        size = 11.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** 「我的电台」横架（自建电台，独立于分类列表；添加入口在分区标题右侧 / 顶栏）。 */
@Composable
private fun ExRadioCustomShelf(
    stations: List<ExStation>,
    playingId: String?,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    LazyRow(
        modifier = Modifier.fillMaxWidth().testTag("ex-radio-custom-shelf"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(stations, key = { "custom-${it.id}" }, contentType = { "custom-station" }) { st ->
            val playing = st.id == playingId
            Column(
                modifier = Modifier
                    .width(126.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .exClick(onClick = { send(ExIntent.OpenStation(st.id)) }, pressScale = 0.97f, highlight = 0.03f)
                    .semantics { contentDescription = "打开自建电台 ${st.name}" }
                    .testTag("ex-radio-custom-${st.id}")
                    .padding(vertical = 4.dp)
                    .then(exAnimateItem()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExShelfStationTile(st, playing)
                Spacer(Modifier.height(8.dp))
                ExText(
                    text = st.name,
                    size = 12.5.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurface,
                    maxLines = 2,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 主题分类探索网格：3 列，每格直达对应目录分类（顶栏胶囊只保留 全部 / 收藏 / 我的电台）。 */
@Composable
private fun ExRadioCategoryGrid(
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val cats = ExRadioCat.entries.filter {
        it != ExRadioCat.All && it != ExRadioCat.Favorites && it != ExRadioCat.Mine
    }
    Column(
        modifier = modifier.fillMaxWidth().testTag("ex-radio-cat-grid"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        cats.chunked(3).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { cat ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(78.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.linearGradient(listOf(p.surfaceHigh, p.surfaceLow))
                            )
                            .exClick(onClick = { send(ExIntent.SetRadioCategory(cat.key)) }, pressScale = 0.97f, highlight = 0.03f)
                            .testTag("ex-radio-cat-${cat.key}")
                            .padding(horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(p.primary.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            RadioCatIcon(cat, p.primary)
                        }
                        Spacer(Modifier.height(6.dp))
                        ExText(cat.label, size = 12.sp, weight = FontWeight.SemiBold, color = p.onSurface, maxLines = 1)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 分类探索的线性图标：每格都有语义图形，不再是无标识的纯文字色块。 */
@Composable
private fun RadioCatIcon(cat: ExRadioCat, tint: Color) {
    when (cat) {
        ExRadioCat.Music -> ExGlyph(ExGlyphKind.Headphones, Modifier, tint, 16.dp)
        ExRadioCat.News -> MpIcon(MpIconKind.Inbox, Modifier.size(16.dp), tint)
        ExRadioCat.Talk -> MpIcon(MpIconKind.Mic, Modifier.size(16.dp), tint)
        ExRadioCat.Sports -> MpIcon(MpIconKind.Chart, Modifier.size(16.dp), tint)
        ExRadioCat.Culture -> MpIcon(MpIconKind.Book, Modifier.size(16.dp), tint)
        ExRadioCat.Lifestyle -> MpIcon(MpIconKind.Clock, Modifier.size(16.dp), tint)
        ExRadioCat.Religion -> MpIcon(MpIconKind.Quote, Modifier.size(16.dp), tint)
        ExRadioCat.Entertainment -> MpIcon(MpIconKind.Star, Modifier.size(16.dp), tint)
        ExRadioCat.Kids -> MpIcon(MpIconKind.Person, Modifier.size(16.dp), tint)
        else -> MpIcon(MpIconKind.Radio, Modifier.size(16.dp), tint)
    }
}

/** 接下来播出：活动台今日节目单的后续档（时间 + 标题），无节目单时整段不出现。 */
@Composable
private fun ExRadioUpNext(items: List<String>, modifier: Modifier = Modifier) {
    val p = exPalette()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceLow)
            .testTag("ex-radio-upnext")
            .padding(vertical = 4.dp),
    ) {
        items.forEach { line ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(p.primary))
                Spacer(Modifier.width(9.dp))
                ExText(line, size = 13.sp, weight = FontWeight.Medium, color = p.onSurface, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ExRadioErrorRow(
    message: String,
    onRetry: () -> Unit,
) {
    val p = exPalette()
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExText(
            text = message.ifBlank { "电台目录加载失败" },
            size = 13.5.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            maxLines = 2,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
        )
        ExChip(text = "重试", onClick = onRetry, height = 34.dp, horizontalPadding = 14.dp)
    }
}

/**
 * 在播 Hero：与播客首页 Hero 同量级的大封面卡（28dp 圆角、在播封面铺底 + 暗角渐层）：
 * 顶部直播徽标与实时识别入口，底部台名 / 在播曲目或实时字幕 / 节目单摘要与进度，右下主色播放大键。
 */
@Composable
private fun ExRadioOnAirCard(
    station: ExStation,
    nowLine: String,
    player: ExRadioPlayer?,
    playing: Boolean,
    liveAvailable: Boolean,
    liveHere: Boolean,
    onOpen: () -> Unit,
    onToggleLive: () -> Unit,
    onTogglePlay: () -> Unit,
) {
    val p = exPalette()
    val sub = nowLine.ifBlank { station.meta }
    val scheduleCurrent = player?.scheduleCurrent.orEmpty()
    val scheduleDetail = player?.scheduleLine?.takeIf { it.isNotBlank() } ?: player?.scheduleNext.orEmpty()
    val scheduleLoading = player?.scheduleLoading == true
    val showSchedule = scheduleCurrent.isNotBlank() || scheduleDetail.isNotBlank() || scheduleLoading
    val progress = player?.scheduleProgress ?: 0f
    val shape = RoundedCornerShape(28.dp)
    val coverArt = rememberRadioNowArtwork(
        stationArtwork = station.artworkUrl,
        coverUrl = player?.nowCoverUrl,
        title = player?.nowTitle,
        artist = player?.nowArtist,
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(232.dp)
            .clip(shape)
            .exClick(onClick = onOpen, pressScale = 0.99f, highlight = 0f)
            .testTag("ex-radio-onair"),
    ) {
        if (coverArt != null) {
            Image(
                bitmap = coverArt,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(
                        listOf(
                            if (playing) p.primary.copy(alpha = 0.72f) else p.surfaceHigh,
                            p.surfaceTop,
                            p.surface,
                        )
                    )
                )
            )
            ExText(
                text = remember(station.name) { ExpressiveMapping.stationMonogram(station.name) },
                size = 120.sp,
                weight = FontWeight.ExtraBold,
                color = p.onSurface.copy(alpha = 0.07f),
                maxLines = 1,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 14.dp),
            )
        }
        // 底部暗角：保证封面明亮时白字仍可读，同时保留封面上半部质感。
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.18f),
                    0.34f to Color.Transparent,
                    0.62f to Color.Black.copy(alpha = 0.42f),
                    1f to Color.Black.copy(alpha = 0.84f),
                )
            )
        )
        // 顶部：直播状态 + 实时识别入口。
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.30f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ExLivePulseDot(active = playing, color = if (playing) Color.White else Color.White.copy(alpha = 0.55f))
                ExText(
                    text = if (playing) "直播中" else "已暂停",
                    size = 11.sp,
                    weight = FontWeight.Bold,
                    color = Color.White,
                    letterSpacing = 0.4.sp,
                )
            }
            Spacer(Modifier.weight(1f))
            if (liveAvailable) {
                ExIconButton(
                    icon = MpIconKind.Mic,
                    contentDescription = if (liveHere) "停止实时识别" else "实时识别",
                    onClick = onToggleLive,
                    size = 40.dp,
                    iconSize = 18.dp,
                    glass = false,
                    container = if (liveHere) Color.White.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.30f),
                    tint = Color.White,
                )
            }
        }
        // 底部：台名 / 在播曲目或实时字幕 / 节目单摘要 / 播放键。
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 18.dp, end = 78.dp, bottom = 16.dp),
        ) {
            ExText(
                text = station.name,
                size = 22.sp,
                weight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 1,
                lineHeight = 27.sp,
                letterSpacing = (-0.2).sp,
            )
            if (sub.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                if (liveHere) {
                    ExLiveCaptionText(
                        text = sub,
                        size = 13.sp,
                        weight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.90f),
                        maxLines = 2,
                        lineHeight = 17.sp,
                        modifier = Modifier.fillMaxWidth(),
                        alignment = Alignment.TopStart,
                    )
                } else {
                    ExText(
                        text = sub,
                        size = 13.sp,
                        weight = if (nowLine.isNotBlank()) FontWeight.SemiBold else FontWeight.Medium,
                        color = Color.White.copy(alpha = if (nowLine.isNotBlank()) 0.92f else 0.70f),
                        maxLines = 2,
                        lineHeight = 17.sp,
                    )
                }
            }
            if (showSchedule) {
                Spacer(Modifier.height(7.dp))
                if (scheduleCurrent.isNotBlank()) {
                    ExText(
                        text = "正在播出 · $scheduleCurrent",
                        size = 11.5.sp,
                        weight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                    )
                } else if (scheduleLoading) {
                    ExThinkingText(
                        text = "正在获取今天节目单…",
                        size = 11.5.sp,
                        weight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.66f),
                        maxLines = 1,
                        dotSize = 3.5.dp,
                        dotGap = 3.dp,
                    )
                }
                if (scheduleDetail.isNotBlank()) {
                    ExText(
                        text = scheduleDetail,
                        size = 11.sp,
                        weight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.56f),
                        maxLines = 1,
                        modifier = if (scheduleCurrent.isNotBlank()) Modifier.padding(top = 1.dp) else Modifier,
                    )
                }
                if (scheduleCurrent.isNotBlank() && progress > 0f) {
                    Spacer(Modifier.height(7.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.24f))
                            .testTag("ex-radio-onair-progress"),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(progress.coerceIn(0f, 1f))
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(p.primary),
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
                .size(52.dp)
                .clip(CircleShape)
                .background(p.primary)
                .exClick(onClick = onTogglePlay, pressScale = 0.94f)
                .semantics { contentDescription = if (playing) "暂停电台" else "播放电台" },
            contentAlignment = Alignment.Center,
        ) {
            ExSwapContent(target = playing, contentAlignment = Alignment.Center) { isPlaying ->
                MpIcon(
                    if (isPlaying) MpIconKind.Pause else MpIconKind.Play,
                    Modifier.size(22.dp),
                    p.onPrimary,
                )
            }
        }
    }
}

/** 电台页实时识别直接显示在在播卡内，不再单独渲染识别条与面板。 */

/**
 * 电台转盘（实体动效语言·转盘 Reel）：台标圆盘排成一圈横向转盘，左右拖切台，
 * 选中台抬起为下方台名/副标题与播放键；点盘面或台名打开电台详情浮层。
 * 只在「拟物动效」打开时使用；默认形态是自研换台：[ExStationSwitch]。
 */
@Composable
private fun ExStationReel(
    stations: List<ExStation>,
    state: ExUiState,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    val onAirId = state.radioOnAir?.id
    // 初始焦点落在正在播的那台；分类切换后列表变了就重新对位。
    var focus by remember(stations.size, onAirId, state.radioOnAirIndex) {
        mutableIntStateOf(initialStationFocus(stations, onAirId, state.radioOnAirIndex))
    }
    val safeFocus = focus.coerceIn(0, stations.lastIndex)
    val st = stations[safeFocus]
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ExReel(
            count = stations.size,
            focus = safeFocus,
            onFocusChange = { focus = it },
            modifier = Modifier.fillMaxWidth().height(128.dp),
            discSize = 108.dp,
            visibleRadius = 1,
            tag = "ex-station-reel",
        ) { index, focused ->
            val s = stations[index]
            ExReelDisc(
                station = s,
                focused = focused,
                onClick = { if (focused) send(ExIntent.OpenStation(s.id)) else focus = index },
            )
        }
        Spacer(Modifier.height(2.dp))
        ExStationFocusInfo(st = st, state = state, send = send)
    }
}

/** 换台初始焦点：优先用适配器给出的目录下标（37k 懒映射目录不必为了定位扫全表）；未提供才原地查找。 */
private fun initialStationFocus(stations: List<ExStation>, onAirId: String?, onAirIndex: Int): Int {
    if (onAirId == null) return 0
    if (onAirIndex in stations.indices) return onAirIndex
    return stations.indexOfFirst { it.id == onAirId }.coerceAtLeast(0)
}

/** 焦点台的台名 / 副标题 / 元数据徽标与播放圆键：转盘与换台两种形态共用。 */
@Composable
private fun ExStationFocusInfo(
    st: ExStation,
    state: ExUiState,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    val badges = stationBadges(st)
    val livePlaying = st.isLive && state.isPlaying
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(18.dp))
            .exClick(onClick = { send(ExIntent.OpenStation(st.id)) }, pressScale = 0.98f, highlight = 0.03f)
            .testTag("ex-station-focus")
            .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            ExText(
                text = st.name,
                size = 18.sp,
                weight = FontWeight.ExtraBold,
                color = p.onSurface,
                maxLines = 2,
                lineHeight = 21.sp,
                letterSpacing = (-0.2).sp,
            )
            if (st.meta.isNotBlank()) {
                Spacer(Modifier.height(1.dp))
                ExText(
                    text = st.meta,
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 2,
                    lineHeight = 16.sp,
                )
            }
            if (badges.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    badges.take(4).forEach { ExRadioBadge(it, highlight = it == "LIVE" || it == "已收藏") }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        ExIconButton(
            icon = if (livePlaying) MpIconKind.Pause else MpIconKind.Play,
            contentDescription = if (livePlaying) "暂停 ${st.name}" else "播放 ${st.name}",
            onClick = { send(ExIntent.PlayStation(st.id)) },
            size = 48.dp,
            iconSize = 20.dp,
            glass = false,
            container = if (st.isLive) p.primary else p.surfaceTop,
            tint = if (st.isLive) p.onPrimary else p.onSurface,
        )
    }
    Spacer(Modifier.height(4.dp))
}

/** 电台徽标：LIVE / 已收藏 / 高音质 / 线路数 / 编码码率。 */
@Composable
private fun ExRadioBadge(text: String, highlight: Boolean = false) {
    val p = exPalette()
    ExText(
        text = text,
        size = 10.sp,
        weight = FontWeight.Bold,
        color = if (highlight) p.onPrimary else p.primary,
        letterSpacing = 0.2.sp,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (highlight) p.primary else p.primary.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.5.dp),
    )
}

/** 焦点台与列表行共用的元数据徽标；顺序固定，信息不足自动省略。 */
private fun stationBadges(st: ExStation): List<String> = buildList {
    if (st.isLive) add("LIVE")
    if (st.isFavorite) add("已收藏")
    if (st.hq) add("高音质")
    if (st.streamCount > 1) add("${st.streamCount} 条线路")
    when {
        st.codec.isNotBlank() && st.bitrate > 0 -> add("${st.codec} · ${st.bitrate} kbps")
        st.codec.isNotBlank() -> add(st.codec)
        st.bitrate > 0 -> add("${st.bitrate} kbps")
    }
}

/** 列表行的地区行：优先真实国家/城市；旧数据只有 meta 时取第一段，避免与焦点 meta 整行重复。 */
private fun stationPlaceLine(st: ExStation): String {
    val place = listOf(st.country.trim(), st.city.trim()).filter { it.isNotBlank() }.joinToString(" · ")
    if (place.isNotBlank()) return place
    return st.meta.substringBefore(" · ").trim()
}

/** 列表行的风格标签行：优先真实 tags；旧数据把 meta 的第二段作为标签兜底。 */
private fun stationTagLine(st: ExStation): String {
    if (st.tags.isNotBlank()) return st.tags.trim()
    if (st.country.isBlank() && st.city.isBlank()) return st.meta.substringAfter(" · ", "").trim()
    return ""
}

/**
 * 列表行的地区 / 规格行：优先真实国家/城市，再接紧凑技术规格（编码 + 码率，如 `AAC 320k`）。
 * 旧数据只有 meta 时取第一段；线路数等高阶信息留在焦点徽标与详情浮层，避免 360dp 宽度下被截断。
 */
private fun stationRowDetail(st: ExStation): String {
    val place = stationPlaceLine(st)
    val tech = buildList {
        if (st.codec.isNotBlank()) add(st.codec.trim())
        if (st.bitrate > 0) add("${st.bitrate}k")
    }.joinToString(" ")
    return listOf(place, tech).filter { it.isNotBlank() }.joinToString(" · ")
}

/** 「我的收藏」横架（All 分类下）：圆标 + 台名 + 地区/规格，点开电台详情浮层。 */
@Composable
private fun ExRadioFavoriteShelf(
    stations: List<ExStation>,
    playingId: String?,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    LazyRow(
        modifier = Modifier.fillMaxWidth().testTag("ex-radio-fav-shelf"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(stations, key = { "fav-${it.id}" }, contentType = { "fav-station" }) { st ->
            val playing = st.id == playingId
            Column(
                modifier = Modifier
                    .width(126.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .exClick(onClick = { send(ExIntent.OpenStation(st.id)) }, pressScale = 0.97f, highlight = 0.03f)
                    .semantics { contentDescription = "打开收藏 ${st.name}" }
                    .testTag("ex-radio-fav-${st.id}")
                    .padding(vertical = 4.dp)
                    .then(exAnimateItem()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExShelfStationTile(st, playing)
                Spacer(Modifier.height(8.dp))
                ExText(
                    text = st.name,
                    size = 12.5.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurface,
                    maxLines = 2,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                )
                val sub = stationPlaceLine(st)
                if (sub.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    ExText(
                        text = sub,
                        size = 11.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** 全部电台列表行：台标 + 台名（收藏星标 / 高音质徽标）+ 地区/规格 + 标签 + 播放快捷操作。 */
@Composable
private fun ExRadioStationRow(
    station: ExStation,
    playing: Boolean,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val detailLine = stationRowDetail(station)
    val tagLine = stationTagLine(station)
    val motionOn = LocalExpressiveMotion.current
    val rowBg by animateColorAsState(
        targetValue = if (playing) p.surfaceTop else Color.Transparent,
        animationSpec = if (motionOn) tween(Motion.CONTROL, easing = Motion.Std) else snap(),
        label = "stationRowBg",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(rowBg)
            .exClick(onClick = { send(ExIntent.OpenStation(station.id)) }, pressScale = 0.99f, highlight = 0.03f)
            .testTag("ex-station-row-${station.id}")
            .padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExStationTile(
            name = station.name,
            artworkUrl = station.artworkUrl,
            size = 48.dp,
            monoSize = 16.sp,
            container = if (playing) p.primary else p.surfaceHigh,
            content = if (playing) p.onPrimary else p.onSurface,
            shape = RoundedCornerShape(14.dp),
            accent = true,
        )
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (station.isLive) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(p.primary))
                    Spacer(Modifier.width(5.dp))
                }
                ExText(
                    text = station.name,
                    size = 14.5.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurface,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (station.isFavorite) {
                    Spacer(Modifier.width(5.dp))
                    MpIcon(MpIconKind.StarFilled, Modifier.size(13.dp), p.primary)
                }
                if (station.hq) {
                    Spacer(Modifier.width(6.dp))
                    ExRadioBadge("高音质")
                }
            }
            if (detailLine.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                ExText(
                    text = detailLine,
                    size = 11.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (tagLine.isNotBlank()) {
                Spacer(Modifier.height(1.dp))
                ExText(
                    text = tagLine,
                    size = 11.sp,
                    weight = FontWeight.Normal,
                    color = p.onSurfaceFaint,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        ExIconButton(
            icon = if (playing) MpIconKind.Pause else MpIconKind.Play,
            contentDescription = if (playing) "暂停电台 ${station.name}" else "播放电台 ${station.name}",
            onClick = { send(ExIntent.PlayStation(station.id)) },
            size = 40.dp,
            iconSize = 17.dp,
            glass = false,
            container = if (playing) p.primary else p.surfaceHigh,
            tint = if (playing) p.onPrimary else p.onSurface,
        )
    }
}

/**
 * 自研母题「电台换台」（默认形态，非拟物）：焦点台圆标居中，左右邻台在屏幕边缘各露出 34dp 圆标（约 1/3 圆，看得出是完整台标）；
 * 只靠位移（≤12dp 露出 + 18dp 推进）与轻缩放淡化表达前后，不做绕轴 3D 旋转。
 * 左右拖动超过 44dp 或点屏缘邻标换台；点焦点圆标 / 台名打开详情浮层。
 */
@Composable
private fun ExStationSwitch(
    stations: List<ExStation>,
    state: ExUiState,
    send: (ExIntent) -> Unit,
) {
    val n = stations.size
    if (n <= 0) return
    val motionOn = LocalExpressiveMotion.current && state.motion
    val onAirId = state.radioOnAir?.id
    var focus by remember(stations.size, onAirId, state.radioOnAirIndex) {
        mutableIntStateOf(initialStationFocus(stations, onAirId, state.radioOnAirIndex))
    }
    val safeFocus = focus.coerceIn(0, stations.lastIndex)
    val st = stations[safeFocus]
    val prev = stations[(safeFocus - 1 + n) % n].takeIf { n > 1 }
    val next = stations[(safeFocus + 1) % n].takeIf { n > 1 }
    val advance = rememberNeighborAdvance(safeFocus, motionOn)
    val disc = 108.dp
    val density = LocalDensity.current
    val dragPx = with(density) { 44.dp.toPx() }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(124.dp)
                .testTag("ex-station-switch")
                .semantics { contentDescription = "换台，第 ${safeFocus + 1} 台，共 $n 台" }
                .pointerInput(n, safeFocus) {
                    var acc = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { acc = 0f },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            acc += amount
                        },
                        onDragEnd = {
                            if (acc <= -dragPx) focus = (safeFocus + 1) % n
                            else if (acc >= dragPx) focus = (safeFocus - 1 + n) % n
                        },
                        onDragCancel = { acc = 0f },
                    )
                },
        ) {
            val basePx = with(density) { (maxWidth / 2 + disc / 2 - Signature.NEIGHBOR_PEEK_DP.dp).toPx() }
            // 自研「连续实体」：焦点圆标与直播播放页头部封面共用 ex-entity-radio-<id>，起播时圆标连续放大成封面。
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(disc)
                    .then(if (motionOn) Modifier.exEntityMorph("radio-${st.id}") else Modifier)
                    .testTag("ex-radio-morph"),
            ) {
                ExReelDisc(
                    station = st,
                    focused = true,
                    onClick = { send(ExIntent.OpenStation(st.id)) },
                )
            }
            if (prev != null) {
                val f = Signature.neighborFrame(advance, -1)
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(disc)
                        .graphicsLayer {
                            translationX = -basePx + with(density) { f.extraDp.dp.toPx() }
                            scaleX = f.scale
                            scaleY = f.scale
                            alpha = f.alpha
                        },
                ) {
                    ExReelDisc(station = prev, focused = false, onClick = { focus = (safeFocus - 1 + n) % n })
                }
                // 屏缘热区：邻标露出 34dp，热区覆盖整段可见区 + 一点余量（不发语义，不重复朗读）。
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .width(40.dp)
                        .exClick(
                            onClick = { focus = (safeFocus - 1 + n) % n },
                            role = null,
                            pressScale = 1f,
                            highlight = 0f,
                        ),
                )
            }
            if (next != null) {
                val f = Signature.neighborFrame(advance, +1)
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(disc)
                        .graphicsLayer {
                            translationX = basePx + with(density) { f.extraDp.dp.toPx() }
                            scaleX = f.scale
                            scaleY = f.scale
                            alpha = f.alpha
                        },
                ) {
                    ExReelDisc(station = next, focused = false, onClick = { focus = (safeFocus + 1) % n })
                }
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(40.dp)
                        .exClick(
                            onClick = { focus = (safeFocus + 1) % n },
                            role = null,
                            pressScale = 1f,
                            highlight = 0f,
                        ),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        ExStationFocusInfo(st = st, state = state, send = send)
    }
}

/** 转盘上的一枚台标圆盘：焦点盘亮边正对镜头，两侧盘按转盘深度侧转后退。 */
@Composable
private fun ExReelDisc(
    station: ExStation,
    focused: Boolean,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(CircleShape)
            .background(
                if (station.isLive) {
                    Brush.linearGradient(listOf(p.primary, p.primary.copy(alpha = 0.82f)))
                } else {
                    Brush.linearGradient(listOf(p.primaryContainer.copy(alpha = 0.72f), p.surfaceHigh))
                },
            )
            .border(
                width = if (focused) 2.5.dp else 1.5.dp,
                color = if (focused) p.glassEdge.copy(alpha = 0.85f) else p.onSurface.copy(alpha = 0.10f),
                shape = CircleShape,
            )
            .exClick(onClick = onClick, pressScale = if (focused) 0.97f else 0.94f, highlight = 0.04f)
            .semantics { contentDescription = if (focused) "${station.name}，打开详情" else "切到 ${station.name}" },
        contentAlignment = Alignment.Center,
    ) {
        ExStationMark(
            name = station.name,
            artworkUrl = station.artworkUrl,
            monoSize = if (focused) 38.sp else 31.sp,
            content = if (station.isLive) p.onPrimary else p.onSurface,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 电台圆标：优先显示真实台标，无地址 / 加载失败回退为台名前两个字母汉字的首字标。 */
@Composable
fun ExStationTile(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    monoSize: TextUnit = 17.sp,
    container: Color = exPalette().surfaceTop,
    content: Color = exPalette().onSurface,
    artworkUrl: String = "",
    shape: Shape = CircleShape,
    accent: Boolean = false,
) {
    val p = exPalette()
    val fill = if (accent) {
        if (container == p.primary) {
            Brush.linearGradient(listOf(p.primary, p.primary.copy(alpha = 0.82f)))
        } else {
            // 无台标时的兜底底纹：用主题色容器做轻量色阶，避免一屏灰色占位块。
            Brush.linearGradient(listOf(p.primaryContainer.copy(alpha = 0.62f), container, p.surfaceLow))
        }
    } else {
        Brush.linearGradient(listOf(container, container))
    }
    Box(
        modifier = modifier.size(size).clip(shape).background(fill),
        contentAlignment = Alignment.Center,
    ) {
        ExStationMark(
            name = name,
            artworkUrl = artworkUrl,
            monoSize = monoSize,
            content = content,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 圆形容器内的台标 / 首字回退共用的内容层；父容器负责裁圆与底色。 */
@Composable
private fun ExStationMark(
    name: String,
    artworkUrl: String,
    monoSize: TextUnit,
    content: Color,
    modifier: Modifier = Modifier,
) {
    val artwork = rememberRadioArtwork(artworkUrl)
    if (artwork != null) {
        Image(
            bitmap = artwork,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        val mono = remember(name) { ExpressiveMapping.stationMonogram(name) }
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            ExText(
                text = mono,
                color = content,
                size = monoSize,
                weight = FontWeight.ExtraBold,
                letterSpacing = 0.2.sp,
                maxLines = 1,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 迷你电台胶囊（播客/搜索/设置页底部）：显示正在播的电台，点胶囊回电台页，点圆键暂停/续播。 */
@Composable
fun ExRadioMiniBar(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val st = state.radioOnAir ?: return
    val playing = state.isPlaying
    val shape = CircleShape
    val pull = LocalExPlayerPull.current
    // 与播客迷你条同口径：清透玻璃胶囊，不铺实底，与底栏共享页面后景模糊。
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .exMiniPullUp(pull = pull, send = send) { ExIntent.OpenRadioPlayer }
            .exFloatingGlass(shape = shape, overlay = p.surface.copy(alpha = 0.65f), blurBoostDp = 12f)
            .padding(start = 10.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(shape)
                .exLongClick(
                onLongClick = { send(ExIntent.OpenDockMenu(ExDockMenu.Player)) },
                onClick = { send(ExIntent.OpenRadioPlayer) },
                pressScale = 0.99f,
                highlight = 0f,
            )
            .testTag("ex-radio-mini-bar-main"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExStationTile(st.name, artworkUrl = st.artworkUrl, size = 44.dp, monoSize = 14.sp)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                ExText(st.name, size = 14.5.sp, weight = FontWeight.SemiBold, maxLines = 1, lineHeight = 17.sp)
                val sub = state.radioNowLine.ifBlank { st.meta }
                if (sub.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    ExText(sub, size = 11.5.sp, color = p.onSurfaceVariant, maxLines = 1, lineHeight = 14.sp)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(p.primary)
                .exClick(onClick = { send(ExIntent.ToggleRadioPlay) }, pressScale = 0.92f)
                .semantics { contentDescription = if (playing) "暂停电台" else "播放电台" },
            contentAlignment = Alignment.Center,
        ) {
            ExSwapContent(target = playing, contentAlignment = Alignment.Center) { isPlaying ->
                MpIcon(
                    if (isPlaying) MpIconKind.Pause else MpIconKind.Play,
                    Modifier.size(21.dp),
                    p.onPrimary,
                )
            }
        }
    }
}

/* ------------------------------------------------------------------ 电台详情浮层 */

/**
 * 电台详情浮层（对应经典 StationSheet）：
 * 台信息 / 收听·暂停直播 / 收藏 / 从我的电台移除 / 打开电台主页 / 正在播放 / 今天节目单（EPG）。
 * 节目单的加载、缓存兜底与「暂无节目单」都来自 VM（radioSchedule* 字段），本层只渲染。
 */
@Composable
internal fun StationSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val d = state.radioDetail ?: return
    // 浮层直接贴在屏幕底部（不经 Scaffold 的导航栏内边距）：内容自己让出手势导航条，避免末行「暂无节目单」压到导航条上。
    val placeShown = run {
        val name = d.station.name
        d.place.split(" · ").filter { it.isNotBlank() && !name.contains(it.trim(), ignoreCase = true) }.joinToString(" · ")
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 560.dp)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText(
                text = d.station.name,
                size = 22.sp,
                weight = FontWeight.ExtraBold,
                letterSpacing = (-0.3).sp,
                maxLines = 2,
                lineHeight = 28.sp,
                modifier = Modifier.weight(1f),
            )
            ExIconButton(
                icon = MpIconKind.Close,
                contentDescription = "关闭电台详情",
                onClick = { send(ExIntent.CloseSheet) },
                size = 40.dp,
                iconSize = 18.dp,
                glass = false,
                tint = p.onSurfaceVariant,
            )
        }
        // 台信息：首字圆标 + 地点 + 标签 · codec · 码率
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExStationTile(d.station.name, artworkUrl = d.station.artworkUrl, size = 64.dp, monoSize = 21.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                if (placeShown.isNotBlank()) {
                    ExText(placeShown, size = 14.5.sp, weight = FontWeight.SemiBold, maxLines = 1)
                }
                if (d.meta.isNotBlank()) {
                    if (placeShown.isNotBlank()) Spacer(Modifier.height(3.dp))
                    ExText(
                        text = d.meta,
                        size = 12.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        maxLines = 2,
                        lineHeight = 17.sp,
                    )
                }
            }
        }
        // 主行动：收听 / 暂停直播 + 收藏
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExRadioSheetPill(
                text = when {
                    d.isLive && d.isPlaying -> "暂停直播"
                    d.isLive -> "继续直播"
                    else -> "收听直播"
                },
                primary = true,
                modifier = Modifier.weight(1f),
            ) {
                if (d.isLive) {
                    send(ExIntent.ToggleRadioPlay)
                } else {
                    send(ExIntent.PlayStation(d.station.id))
                    send(ExIntent.CloseSheet)
                }
            }
            ExRadioSheetPill(
                text = if (d.station.isFavorite) "已收藏" else "收藏",
                primary = false,
                modifier = Modifier.weight(1f),
            ) { send(ExIntent.ToggleRadioFavorite(d.station.id)) }
        }
        if (d.isCustom) {
            ExRadioSheetPill(
                text = "从我的电台移除",
                primary = false,
                modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 8.dp),
            ) { send(ExIntent.RemoveCustomStation(d.station.id)) }
        }
        val homepage = d.homepage
        if (homepage != null) {
            ExRadioSheetPill(
                text = "打开官网主页",
                primary = false,
                modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 8.dp),
            ) { send(ExIntent.OpenStationHomepage(homepage)) }
        }
        // 正在播放（仅活动台且有台方 / ICY 元数据时出现）
        if (d.nowTitle.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ExPageGutter, vertical = 10.dp)
                    .semantics {
                        contentDescription = buildString {
                            append("正在播放 ").append(d.nowTitle)
                            if (d.nowSecondary.isNotBlank()) append(" · ").append(d.nowSecondary)
                            if (d.nowSource.isNotBlank()) append(" · ").append(d.nowSource)
                        }
                    },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(p.primary))
                    ExText("正在播放", size = 11.5.sp, weight = FontWeight.Bold, color = p.primary, letterSpacing = 0.4.sp)
                    if (d.nowSource.isNotBlank()) {
                        ExText(
                            text = "· ${d.nowSource}",
                            size = 11.5.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                ExText(
                    text = d.nowTitle,
                    size = 15.sp,
                    weight = FontWeight.Bold,
                    maxLines = 2,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (d.nowSecondary.isNotBlank()) {
                    ExText(
                        text = d.nowSecondary,
                        size = 12.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        maxLines = 2,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        ExText(
            text = "今天节目单",
            size = 14.5.sp,
            weight = FontWeight.Bold,
            modifier = Modifier.padding(start = ExPageGutter, end = ExPageGutter, top = 10.dp, bottom = 4.dp),
        )
        val sc = d.schedule
        when {
            sc.unsupported -> ExText(
                text = "暂无节目单",
                size = 12.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 6.dp),
            )
            sc.programs.isEmpty() && sc.loading -> ExThinkingText(
                text = "正在加载节目单…",
                size = 12.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 8.dp),
            )
            sc.programs.isEmpty() && sc.error != null -> Column(
                Modifier.fillMaxWidth().padding(horizontal = ExPageGutter, vertical = 4.dp),
            ) {
                ExText(
                    text = "节目单获取失败：${sc.error}",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = exLiveErrColor(p),
                    lineHeight = 18.sp,
                )
                ExChip(
                    text = "重试",
                    onClick = { send(ExIntent.RetryRadioSchedule) },
                    horizontalPadding = 14.dp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            sc.programs.isNotEmpty() -> {
                if (sc.providerLine.isNotBlank()) {
                    ExText(
                        text = sc.providerLine,
                        size = 11.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 2.dp),
                    )
                }
                if (sc.currentTitle.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(p.surfaceTop)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(p.primary))
                            ExText("正在播出", size = 11.5.sp, weight = FontWeight.Bold, color = p.primary, letterSpacing = 0.3.sp)
                            if (sc.currentRemaining.isNotBlank()) {
                                ExText(
                                    text = sc.currentRemaining,
                                    size = 11.5.sp,
                                    weight = FontWeight.Medium,
                                    color = p.onSurfaceVariant,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        ExText(
                            text = sc.currentTitle,
                            size = 14.5.sp,
                            weight = FontWeight.Bold,
                            lineHeight = 20.sp,
                            maxLines = 2,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                        if (sc.currentPresenter.isNotBlank()) {
                            ExText(
                                text = sc.currentPresenter,
                                size = 12.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                } else if (sc.nextLine.isNotBlank()) {
                    ExText(
                        text = sc.nextLine,
                        size = 12.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 4.dp),
                    )
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)) {
                    sc.programs.forEach { row ->
                        val isNow = row.timing == 1
                        val isPast = row.timing == 2
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isNow) p.surfaceTop else Color.Transparent)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ExText(
                                text = row.time,
                                size = 11.5.sp,
                                weight = if (isNow) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (isNow) p.primary else p.onSurfaceFaint,
                                modifier = Modifier.width(46.dp),
                            )
                            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                ExText(
                                    text = row.title,
                                    size = 13.5.sp,
                                    weight = if (isNow) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isPast) p.onSurfaceFaint else p.onSurface,
                                    maxLines = 2,
                                    lineHeight = 19.sp,
                                )
                                if (row.presenter.isNotBlank()) {
                                    ExText(
                                        text = row.presenter,
                                        size = 11.5.sp,
                                        weight = FontWeight.Medium,
                                        color = p.onSurfaceFaint,
                                        maxLines = 1,
                                        modifier = Modifier.padding(top = 1.dp),
                                    )
                                }
                            }
                            if (row.status.isNotBlank()) {
                                ExText(
                                    text = row.status,
                                    size = 11.5.sp,
                                    weight = if (isNow) FontWeight.Bold else FontWeight.Medium,
                                    color = when {
                                        isNow -> p.primary
                                        isPast -> p.onSurfaceFaint
                                        else -> p.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 电台浮层胶囊按钮（主行动 = 实底主色；次行动 = 实底 surfaceHigh，不叠半透明玻璃）。 */
@Composable
private fun ExRadioSheetPill(
    text: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(if (primary) p.primary else p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.97f)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        ExText(
            text = text,
            size = 13.5.sp,
            weight = FontWeight.Bold,
            color = if (primary) p.onPrimary else p.onSurfaceVariant,
        )
    }
}

/**
 * 添加电台浮层（对应经典 AddStationSheet）：名称 + 直播流地址 + 取消 / 添加。
 * 校验（必填 / http(s) 前缀 / 重复地址）与 toast 由 vm.addCustomStation 负责，失败时保留草稿。
 */
@Composable
internal fun AddStationSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val canAdd = state.stationAddName.isNotBlank() && state.stationAddUrl.isNotBlank()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = "添加电台",
            size = 22.sp,
            weight = FontWeight.ExtraBold,
            letterSpacing = (-0.3).sp,
            modifier = Modifier.weight(1f),
        )
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭添加电台",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExRadioAddField(
            value = state.stationAddName,
            placeholder = "电台名称",
            onChange = { send(ExIntent.SetStationAddName(it)) },
        )
        ExRadioAddField(
            value = state.stationAddUrl,
            placeholder = "https://… 直播流地址",
            onChange = { send(ExIntent.SetStationAddUrl(it)) },
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExRadioSheetPill(text = "取消", primary = false, modifier = Modifier.weight(1f)) {
                send(ExIntent.CloseSheet)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (canAdd) p.primary else p.primary.copy(alpha = 0.35f))
                    .exClick(onClick = { send(ExIntent.SubmitAddStation) }, enabled = canAdd, pressScale = 0.97f),
                contentAlignment = Alignment.Center,
            ) {
                ExText(
                    text = "添加",
                    size = 13.5.sp,
                    weight = FontWeight.Bold,
                    color = if (canAdd) p.onPrimary else p.onPrimary.copy(alpha = 0.75f),
                )
            }
        }
    }
}

/** 添加电台浮层输入框：玻璃胶囊 + 占位；有内容时右侧清除钮。 */
@Composable
private fun ExRadioAddField(value: String, placeholder: String, onChange: (String) -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .exGlass(RoundedCornerShape(50), 25.dp)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                ExText(text = placeholder, size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(p.primary),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .exClick(onClick = { onChange("") }, pressScale = 0.92f, highlight = 0.05f)
                    .semantics { contentDescription = "清空$placeholder" },
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(MpIconKind.Close, Modifier.size(14.dp), p.onSurfaceVariant)
            }
        }
    }
}

/**
 * 电台筛选浮层（国家/地区或语言）：顶部搜索 + 可滚动选项列表；当前选中项带主色对勾，
 * 点选后由桥接写入筛选并收起浮层。选项来自完整目录分布，按台数降序排列。
 */
@Composable
internal fun RadioFilterSheetBody(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    country: Boolean,
) {
    val p = exPalette()
    val title = if (country) "国家/地区" else "语言"
    val facets = if (country) state.radioCountryFacets else state.radioLanguageFacets
    val selectedValue = if (country) state.radioCountryCode else state.radioLanguage
    var query by remember(country) { mutableStateOf("") }
    val options = remember(facets, country) {
        facets.map { facet ->
            facet to if (country) RadioFilterLabels.country(facet.value) else RadioFilterLabels.language(facet.value)
        }
    }
    val filtered = remember(options, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) options
        else options.filter { (facet, label) ->
            facet.value.lowercase().contains(q) || label.lowercase().contains(q)
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = title,
            size = 22.sp,
            weight = FontWeight.ExtraBold,
            letterSpacing = (-0.3).sp,
            modifier = Modifier.weight(1f),
        )
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭$title",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 10.dp),
    ) {
        ExRadioAddField(
            value = query,
            placeholder = "搜索$title",
            onChange = { query = it },
        )
    }
    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(horizontal = 8.dp).padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "all", contentType = "radioFilterOption") {
            RadioFilterOptionRow(
                label = "全部",
                selected = selectedValue.isBlank(),
                tag = "ex-radio-filter-all",
                onClick = {
                    send(if (country) ExIntent.SetRadioCountry("") else ExIntent.SetRadioLanguage(""))
                },
            )
        }
        if (filtered.isEmpty()) {
            item(key = "empty", contentType = "radioFilterEmpty") {
                ExText(
                    text = "没有匹配项",
                    size = 13.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
                )
            }
        }
        items(filtered, key = { it.first.value }, contentType = { "radioFilterOption" }) { (facet, label) ->
            RadioFilterOptionRow(
                label = label,
                selected = facet.value.equals(selectedValue, ignoreCase = true),
                tag = "ex-radio-filter-option-${facet.value}",
                onClick = {
                    send(if (country) ExIntent.SetRadioCountry(facet.value) else ExIntent.SetRadioLanguage(facet.value))
                },
            )
        }
    }
}

@Composable
private fun RadioFilterOptionRow(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag(tag)
            .semantics { contentDescription = if (selected) "$label，已选中" else label }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = label,
            size = 14.5.sp,
            weight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) p.primary else p.onSurface,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            MpIcon(MpIconKind.Check, Modifier.size(16.dp), p.primary)
        }
    }
}

