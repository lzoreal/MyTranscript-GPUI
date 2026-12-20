package com.myt.cover.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.data.RadioStation

private val RADIO_CATS = listOf(
    "all" to "全部",
    "fav" to "收藏",
    "news" to "新闻",
    "music" to "音乐",
    "talk" to "谈话",
)

private val STATION_PALETTE = listOf(
    0xFF781212L to 0xFF3D0808L,
    0xFF13348CL to 0xFF081947L,
    0xFF09443FL to 0xFF03211EL,
    0xFF2F3D50L to 0xFF111D32L,
    0xFF622D05L to 0xFF301602L,
    0xFF470FA7L to 0xFF240C4EL,
    0xFF164244L to 0xFF082021L,
    0xFF5A2C1EL to 0xFF2A1008L,
)

private fun stationColor1(id: String): Color {
    val idx = (id.hashCode() and 0x7fffffff) % STATION_PALETTE.size
    return Color(STATION_PALETTE[idx].first)
}

private fun stationColor2(id: String): Color {
    val idx = (id.hashCode() and 0x7fffffff) % STATION_PALETTE.size
    return Color(STATION_PALETTE[idx].second)
}

private fun stationMono(name: String): String {
    val words = name.split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.size >= 2) {
        return (words[0].take(1) + words[1].take(1)).uppercase()
    }
    return name.trim().take(2).uppercase()
}

@Composable
fun RadioScreen(vm: AppViewModel) {
    var category by remember { mutableStateOf("all") }
    var selected by remember { mutableStateOf<RadioStation?>(null) }

    LaunchedEffect(selected) {
        vm.radioSheetOpen = selected != null
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { vm.radioSheetOpen = false }
    }

    LaunchedEffect(category) {
        if (category != "fav") vm.loadRadio(category)
    }

    val stations = if (category == "fav") vm.radioFavorites else vm.radioStations
    val live = vm.liveStation()

    TintBackground(show = vm.currentShow()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(
                title = "电台",
                onBack = { if (!vm.handleBack()) vm.goHome() },
                trailing = {
                    CircleButton(
                        icon = MpIconKind.Refresh,
                        contentDescription = "刷新电台",
                        onClick = {
                            if (category == "fav") {
                                vm.toast("收藏电台保存在本机，无需刷新")
                            } else {
                                vm.loadRadio(category, force = true)
                            }
                        },
                        size = 36.dp,
                        iconSize = 18.dp,
                        background = Tokens.A10,
                    )
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RADIO_CATS.forEach { (key, label) ->
                    val count = when (key) {
                        "fav" -> vm.radioFavorites.size
                        "all" -> vm.radioStations.size
                        else -> vm.radioStations.count { it.matches(key) }
                    }
                    val labelText = if (key == "fav" || key == "all") "$label $count" else label
                    FilterChip(
                        text = labelText,
                        selected = category == key,
                        onClick = { category = key },
                    )
                }
            }
            if (category != "fav" && vm.radioLoading) {
                Text(
                    text = "正在加载电台目录…",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 20.dp, top = 8.dp),
                )
            }
            if (category != "fav" && vm.radioFallback && !vm.radioLoading) {
                Text(
                    text = "在线目录暂不可用，正在使用内置 HTTPS 直播源",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 20.dp, top = 8.dp),
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 6.dp,
                    bottom = if (vm.currentEpisode() == null && vm.liveStation() == null) 36.dp
                    else if (vm.dockExpanded) 176.dp else 116.dp,
                ),
            ) {
                if (stations.isEmpty() && !vm.radioLoading) {
                    item(key = "empty") {
                        if (category == "fav") {
                            EmptyHint("还没有收藏电台。点开任意电台，在详情里点「收藏」，收藏的台会出现在这里。")
                        } else {
                            EmptyHint("暂时没有可用的电台。点右上角刷新，或切换其他分类。")
                        }
                    }
                } else {
                    items(stations, key = { "radio:${it.id}" }) { station ->
                        RadioStationRow(
                            vm = vm,
                            station = station,
                            isLive = live?.id == station.id,
                            playing = live?.id == station.id && vm.playbackState.currentMediaId == vm.radioMediaId(station) && vm.playbackState.isPlaying,
                            onOpen = { selected = station },
                        )
                    }
                }
                item(key = "note") {
                    Spacer(Modifier.height(8.dp))
                    GlassNote("电台目录来自 radio-browser（仅 HTTPS 流），外网不可用时回退到内置直播源。点任意电台查看详情并收听直播；播放控制与睡眠定时复用全局播放器。")
                }
            }
        }
        val currentSelected = selected
        if (currentSelected != null) {
            StationSheet(vm = vm, station = currentSelected, onDismiss = { selected = null })
        }
    }
}

@Composable
internal fun StationArt(station: RadioStation, size: Int) {
    val c1 = stationColor1(station.id)
    val c2 = stationColor2(station.id)
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size * 0.22f).dp))
            .background(Brush.linearGradient(listOf(c1, c2)))
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape((size * 0.22f).dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stationMono(station.name),
            color = Color.White.copy(alpha = 0.92f),
            fontSize = (size * 0.30f).sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
private fun RadioStationRow(
    vm: AppViewModel,
    station: RadioStation,
    isLive: Boolean,
    playing: Boolean,
    onOpen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(onClick = onOpen)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StationArt(station, 52)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isLive) {
                    Box(
                        Modifier
                            .padding(end = 6.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (playing) Tokens.Live else Tokens.T3)
                    )
                }
                Text(
                    text = station.name,
                    color = if (isLive) Tokens.Accent else Tokens.T1,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            val meta = buildList {
                if (station.country.isNotBlank()) add(station.country)
                if (station.city.isNotBlank()) add(station.city)
                if (station.tags.isNotBlank()) add(station.tags)
                if (station.bitrate > 0) add("${station.bitrate}k")
                if (station.builtin) add("内置源")
            }.joinToString(" · ")
            Text(
                text = meta.ifBlank { "网络电台直播" },
                color = Tokens.T3,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (isLive && playing) {
            EqualizerBars(tint = Tokens.Accent, barHeight = 12.dp)
            Spacer(Modifier.width(4.dp))
        }
        Box(
            modifier = Modifier
                .size(38.dp)
                .cleanClick { vm.onStationPlayClicked(station) }
                .clip(CircleShape)
                .background(if (isLive) Tokens.A22 else Tokens.A10),
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(
                kind = if (isLive && playing) MpIconKind.Pause else MpIconKind.Play,
                modifier = Modifier.size(16.dp),
                tint = if (isLive) Tokens.Accent else Tokens.T1,
            )
        }
    }
}

@Composable
private fun StationSheet(vm: AppViewModel, station: RadioStation, onDismiss: () -> Unit) {
    val live = vm.liveStation()
    val isLive = live?.id == station.id
    val playing = isLive && vm.playbackState.currentMediaId == vm.radioMediaId(station) && vm.playbackState.isPlaying
    val fav = vm.isRadioFavorite(station.id)
    GlassSheet(title = station.name, onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StationArt(station, 72)
            Column(Modifier.weight(1f)) {
                Text(
                    text = "直播电台",
                    color = Tokens.Accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                )
                Text(
                    text = listOf(station.country, station.city).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "网络电台" },
                    color = Tokens.T1,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 3.dp),
                )
                Text(
                    text = buildList {
                        if (station.tags.isNotBlank()) add(station.tags)
                        if (station.codec.isNotBlank()) add(station.codec)
                        if (station.bitrate > 0) add("${station.bitrate} kbps")
                        if (station.builtin) add("内置 HTTPS 源")
                    }.joinToString(" · ").ifBlank { "HTTPS 直播流" },
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PrimaryPill(
                text = when {
                    isLive && playing -> "暂停直播"
                    isLive -> "继续直播"
                    else -> "收听直播"
                },
                icon = if (isLive && playing) MpIconKind.Pause else MpIconKind.Play,
                onClick = {
                    if (isLive) {
                        vm.togglePlay()
                    } else {
                        vm.playStation(station)
                        onDismiss()
                    }
                },
                modifier = Modifier.weight(1f),
                height = 44.dp,
                fontSize = 14.sp,
            )
            PrimaryPill(
                text = if (fav) "已收藏" else "收藏",
                icon = MpIconKind.Star,
                primary = false,
                onClick = { vm.toggleRadioFavorite(station) },
                modifier = Modifier.weight(1f),
                height = 44.dp,
                fontSize = 14.sp,
            )
        }
        if (isLive) {
            Text(
                text = if (playing) "正在直播 · 打开播放页可暂停、调睡眠定时或切回单集" else "直播已暂停",
                color = Tokens.T3,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp),
            )
        }
        Text(
            text = "流地址：${station.url}",
            color = Tokens.T4,
            fontSize = 10.sp,
            lineHeight = 15.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
        )
        Text(
            text = "电台为直播流，没有固定时长与进度条；播放失败时请在播放页点重试或换一个台。",
            color = Tokens.T3,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
        )
    }
}
