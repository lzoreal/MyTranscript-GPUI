package com.myt.cover.theme.expressive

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/** 电台：标题 + 在播卡片 + 分类胶囊 + 台列表；文案只留分类名、台名与加载/错误/空态。 */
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
    val favCategory = state.radioCategory == ExRadioCat.Favorites.key
    // 真实目录单分类可达数百台：必须懒加载。
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExText(
                        text = "电台",
                        size = 30.sp,
                        weight = FontWeight.ExtraBold,
                        letterSpacing = (-0.6).sp,
                        modifier = Modifier.weight(1f),
                    )
                    ExIconButton(
                        icon = MpIconKind.Refresh,
                        contentDescription = "刷新电台目录",
                        onClick = { send(ExIntent.RetryRadio) },
                        size = 42.dp,
                        iconSize = 19.dp,
                    )
                }

                val air = state.radioOnAir
                if (air != null) {
                    Spacer(Modifier.height(14.dp))
                    val liveId = state.radioLiveId
                    val liveHere = liveId != null && state.live.episodeId == liveId && (state.live.on || state.live.err)
                    ExRadioOnAirCard(
                        station = air,
                        nowLine = state.radioNowLine,
                        playing = state.isPlaying,
                        liveAvailable = state.live.moduleOn && liveId != null,
                        liveHere = state.live.on && liveHere,
                        onToggleLive = { send(ExIntent.LiveToggle) },
                        onTogglePlay = { send(ExIntent.ToggleRadioPlay) },
                    )
                    if (liveHere) {
                        Spacer(Modifier.height(12.dp))
                        ExRadioLiveSection(state, send)
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExRadioCat.entries.forEach { cat ->
                        ExChip(
                            text = cat.label,
                            selected = state.radioCategory == cat.key,
                            onClick = { send(ExIntent.SetRadioCategory(cat.key)) },
                            height = 34.dp,
                            horizontalPadding = 12.dp,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))

                when {
                    err != null -> ExRadioErrorRow(message = err, onRetry = { send(ExIntent.RetryRadio) })
                    stations.isEmpty() && state.radioLoading -> ExText(
                        text = "正在加载电台目录…",
                        size = 14.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                    )
                    stations.isEmpty() -> ExText(
                        text = if (favCategory) "还没有收藏电台" else "暂无电台",
                        size = 14.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                    )
                    else -> Spacer(Modifier.height(2.dp))
                }
            }
        }
        if (err == null) {
            items(stations, key = { it.id }, contentType = { "station" }) { st ->
                ExRadioRow(
                    station = st,
                    playing = state.isPlaying,
                    onClick = { send(ExIntent.PlayStation(st.id)) },
                    onToggleFavorite = { send(ExIntent.ToggleRadioFavorite(st.id)) },
                )
            }
        }
    }
}

/** 加载失败提示：错误文案 + 重试键（真实调 vm.loadRadio(force)）。 */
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

/** 在播卡片：活动台 + 在播曲目/标签 + 实时识别入口 + 播放/暂停。播放中整卡用主色容器，暂停回到玻璃底。 */
@Composable
private fun ExRadioOnAirCard(
    station: ExStation,
    nowLine: String,
    playing: Boolean,
    liveAvailable: Boolean,
    liveHere: Boolean,
    onToggleLive: () -> Unit,
    onTogglePlay: () -> Unit,
) {
    val p = exPalette()
    val sub = nowLine.ifBlank { station.meta }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .exGlass(RoundedCornerShape(24.dp), 24.dp, fill = if (playing) p.primaryContainer else null)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExStationTile(
            name = station.name,
            size = 50.dp,
            monoSize = 17.sp,
            container = if (playing) p.primary else p.primaryContainer,
            content = if (playing) p.onPrimary else p.onPrimaryContainer,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = station.name,
                size = 15.5.sp,
                weight = FontWeight.Bold,
                color = if (playing) p.onPrimaryContainer else p.onSurface,
                maxLines = 1,
            )
            if (sub.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                ExText(
                    text = sub,
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = if (playing) p.onPrimaryContainer.copy(alpha = 0.78f) else p.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        if (liveAvailable) {
            // 直播实时识别入口（对齐经典电台播放页「更多」里的实时识别）：直播流跟随播放，识别中主色高亮。
            ExIconButton(
                icon = MpIconKind.Mic,
                contentDescription = if (liveHere) "停止实时识别" else "实时识别",
                onClick = onToggleLive,
                size = 42.dp,
                iconSize = 19.dp,
                glass = !playing,
                tint = when {
                    liveHere -> if (playing) p.onPrimary else p.primary
                    playing -> p.onPrimaryContainer
                    else -> null
                },
            )
            Spacer(Modifier.width(6.dp))
        }
        ExIconButton(
            icon = if (playing) MpIconKind.Pause else MpIconKind.Play,
            contentDescription = if (playing) "暂停电台" else "播放电台",
            onClick = onTogglePlay,
            size = 44.dp,
            iconSize = 20.dp,
            glass = false,
            container = p.primary,
            tint = p.onPrimary,
        )
    }
}

/** 直播电台的实时识别区（对齐经典 RadioPlayerScreen）：识别条 + 240dp 识别行面板，只在会话属于这个电台时渲染。 */
@Composable
private fun ExRadioLiveSection(state: ExUiState, send: (ExIntent) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        ExLiveAsrBar(state, send)
        Spacer(Modifier.height(8.dp))
        ExLiveTranscript(
            state = state,
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .exGlass(RoundedCornerShape(22.dp), 22.dp)
                .padding(horizontal = 6.dp, vertical = 6.dp),
        )
    }
}

/** 电台行：首两字圆标 + 台名 + 国家·标签 + 收藏键；当前活动台台名用主色并在右侧显示跳动条。 */
@Composable
fun ExRadioRow(
    station: ExStation,
    playing: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExStationTile(
            name = station.name,
            size = 52.dp,
            monoSize = 17.sp,
            container = if (station.isLive) p.primary else p.primaryContainer,
            content = if (station.isLive) p.onPrimary else p.onPrimaryContainer,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = station.name,
                size = 14.5.sp,
                weight = FontWeight.SemiBold,
                color = if (station.isLive) p.primary else p.onSurface,
                maxLines = 1,
            )
            if (station.meta.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                ExText(
                    text = station.meta,
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (station.isLive) {
            ExEqBars(playing = playing, tint = p.primary, height = 16.dp)
            Spacer(Modifier.width(4.dp))
        }
        ExGlyphButton(
            glyph = if (station.isFavorite) ExGlyphKind.HeartFilled else ExGlyphKind.Heart,
            contentDescription = if (station.isFavorite) "取消收藏 ${station.name}" else "收藏 ${station.name}",
            onClick = onToggleFavorite,
            size = 40.dp,
            iconSize = 19.dp,
            glass = false,
            tint = if (station.isFavorite) p.primary else p.onSurfaceVariant,
        )
    }
}

/** 电台圆标：不拉网络 favicon（目录里大量失效/跨域），取台名前两个字母数字做等宽首字标。 */
@Composable
fun ExStationTile(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    monoSize: TextUnit = 17.sp,
    container: Color = exPalette().primaryContainer,
    content: Color = exPalette().onPrimaryContainer,
) {
    val mono = remember(name) { ExpressiveMapping.stationMonogram(name) }
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(container),
        contentAlignment = Alignment.Center,
    ) {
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
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(62.dp)
            .exGlass(shape, 31.dp)
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(50))
                .exClick(onClick = { send(ExIntent.OpenRadio) }, pressScale = 0.99f, highlight = 0f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExStationTile(st.name, size = 44.dp, monoSize = 14.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                ExText(st.name, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 1)
                val sub = state.radioNowLine.ifBlank { st.meta }
                if (sub.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    ExText(sub, size = 11.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(p.primary)
                .exClick(onClick = { send(ExIntent.ToggleRadioPlay) }, pressScale = 0.92f)
                .semantics { contentDescription = if (playing) "暂停电台" else "播放电台" },
            contentAlignment = Alignment.Center,
        ) { MpIcon(if (playing) MpIconKind.Pause else MpIconKind.Play, Modifier.size(19.dp), p.onPrimary) }
    }
}