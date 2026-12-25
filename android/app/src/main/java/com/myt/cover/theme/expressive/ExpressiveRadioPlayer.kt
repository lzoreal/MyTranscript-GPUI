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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import kotlinx.coroutines.delay

/**
 * 电台直播播放页（对应经典 RadioPlayerScreen）：
 * 顶栏（收起 / 正在直播·台名 / 更多）+ 大封面 + LIVE 状态 + 台名与副标题 + 实时识别区（仅直播会话属于本台时）+
 * 正在播放歌曲 + 今日节目单摘要 + 播放失败重试 + 收藏 / 播放 / 睡眠三键 + 睡眠·歌词·电台库·分享快捷胶囊。
 * 全部数据来自 [ExRadioPlayer] / [ExRadioLyrics]，操作只发 [ExIntent]。
 */
@Composable
fun ExRadioPlayerView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val rp = state.radioPlayer ?: return
    val p = exPalette()
    val air = rp.station
    val liveHere = state.live.on && state.live.here(rp.mediaId)
    Box(modifier.fillMaxSize()) {
        ExAmbient(ExAmbientMode.Page, Modifier.matchParentSize())
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 顶栏：收起 · 正在直播 / 台名 · 更多
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(54.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExIconButton(
                    icon = MpIconKind.ChevronDown,
                    contentDescription = "收起电台播放器",
                    onClick = { send(ExIntent.CloseRadioPlayer) },
                    size = 42.dp,
                    iconSize = 21.dp,
                )
                Column(
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ExText(
                        text = "正在直播",
                        size = 10.5.sp,
                        weight = FontWeight.SemiBold,
                        color = p.onSurfaceVariant,
                        letterSpacing = 0.8.sp,
                    )
                    ExText(air.name, size = 12.5.sp, weight = FontWeight.SemiBold, maxLines = 1)
                }
                ExIconButton(
                    icon = MpIconKind.More,
                    contentDescription = "更多",
                    onClick = { send(ExIntent.OpenRadioMore) },
                    size = 42.dp,
                    iconSize = 21.dp,
                )
            }
            Spacer(Modifier.height(8.dp))

            // 大封面：首字标 + 主色容器渐变（不拉网络 favicon）
            val artShape = RoundedCornerShape(30.dp)
            Box(
                modifier = Modifier
                    .size(232.dp)
                    .shadow(26.dp, artShape, clip = false, spotColor = p.primary.copy(alpha = 0.30f))
                    .clip(artShape)
                    .background(Brush.linearGradient(listOf(p.primaryContainer, p.surfaceHigh))),
                contentAlignment = Alignment.Center,
            ) {
                ExText(
                    text = remember(air.name) { ExpressiveMapping.stationMonogram(air.name) },
                    size = 68.sp,
                    weight = FontWeight.ExtraBold,
                    color = p.onPrimaryContainer,
                    letterSpacing = (-1.5).sp,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { contentDescription = air.name },
                )
            }
            Spacer(Modifier.height(14.dp))

            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                // LIVE 状态行：圆点 + LIVE + 状态文字 + 播放中跳动条
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier.size(7.dp).clip(CircleShape)
                            .background(if (rp.playing && rp.error == null) p.primary else p.onSurfaceFaint)
                    )
                    ExText("LIVE", size = 11.5.sp, weight = FontWeight.Bold, letterSpacing = 0.8.sp)
                    ExText(
                        text = when {
                            rp.error != null -> "播放出错"
                            rp.buffering -> "缓冲中…"
                            rp.playing -> "直播中"
                            else -> "已暂停"
                        },
                        size = 11.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                    )
                    if (rp.playing && rp.error == null) {
                        Spacer(Modifier.width(4.dp))
                        ExEqBars(playing = true, tint = p.primary, height = 12.dp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                ExText(
                    text = air.name,
                    size = 24.sp,
                    weight = FontWeight.ExtraBold,
                    lineHeight = 28.sp,
                    letterSpacing = (-0.5).sp,
                    maxLines = 2,
                )
                if (rp.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    ExText(
                        text = rp.subtitle,
                        size = 13.sp,
                        weight = FontWeight.SemiBold,
                        color = p.onSurfaceVariant,
                        maxLines = 2,
                        lineHeight = 18.sp,
                    )
                }
            }

            // 实时识别区（对齐经典播放页）：只在直播会话属于本台且正在识别时出现
            ExPlayerLiveSection(
                state = state,
                send = send,
                episodeId = rp.mediaId,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(top = 14.dp),
            )

            // 正在播放：台方 / ICY 元数据（曲目 · 艺人 · 专辑）
            if (rp.nowTitle.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 10.dp)
                        .semantics {
                            contentDescription = buildString {
                                append("正在播放 ").append(rp.nowTitle)
                                if (rp.nowSecondary.isNotBlank()) append(" · ").append(rp.nowSecondary)
                                if (rp.nowSource.isNotBlank()) append(" · ").append(rp.nowSource)
                            }
                        },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(p.primary))
                        ExText("正在播放", size = 11.5.sp, weight = FontWeight.Bold, color = p.primary, letterSpacing = 0.4.sp)
                        if (rp.nowSource.isNotBlank()) {
                            ExText(
                                text = "· ${rp.nowSource}",
                                size = 11.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceFaint,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    ExText(
                        text = rp.nowTitle,
                        size = 17.sp,
                        weight = FontWeight.Bold,
                        lineHeight = 21.sp,
                        maxLines = 2,
                    )
                    if (rp.nowSecondary.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        ExText(
                            text = rp.nowSecondary,
                            size = 12.5.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 2,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }

            // 节目单摘要：正在播出 + 剩余分钟 + 接下来；或即将播出；或加载中
            when {
                rp.scheduleCurrent.isNotBlank() -> Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(top = 8.dp),
                ) {
                    ExText(
                        text = "正在播出 · ${rp.scheduleCurrent}",
                        size = 14.sp,
                        weight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    if (rp.scheduleLine.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        ExText(
                            text = rp.scheduleLine,
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                rp.scheduleNext.isNotBlank() -> ExText(
                    text = rp.scheduleNext,
                    size = 13.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(top = 8.dp),
                )
                rp.scheduleLoading -> ExText(
                    text = "正在获取今天节目单…",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(top = 8.dp),
                )
            }

            // 播放失败：错误原因（截断）+ 重试
            val err = rp.error
            if (err != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp)
                        .padding(top = 12.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(p.surfaceHigh)
                        .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExText(
                        text = "播放失败：${err.take(72)}",
                        size = 13.sp,
                        weight = FontWeight.Medium,
                        color = exLiveErrColor(p),
                        maxLines = 2,
                        lineHeight = 18.sp,
                        modifier = Modifier.weight(1f),
                    )
                    ExChip(
                        text = "重试",
                        onClick = { send(ExIntent.RetryRadioPlayback) },
                        height = 32.dp,
                        horizontalPadding = 12.dp,
                    )
                }
            }

            // 三键播控：收藏 · 播放 / 暂停 · 睡眠
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 34.dp).padding(top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                ExIconButton(
                    icon = if (air.isFavorite) MpIconKind.StarFilled else MpIconKind.Star,
                    contentDescription = if (air.isFavorite) "取消收藏电台" else "收藏电台",
                    onClick = { send(ExIntent.ToggleRadioFavorite(air.id)) },
                    size = 48.dp,
                    iconSize = 22.dp,
                    glass = false,
                    container = if (air.isFavorite) p.primaryContainer else p.surfaceHigh,
                    tint = if (air.isFavorite) p.onPrimaryContainer else p.onSurface,
                )
                RadioPlayButton(
                    playing = rp.playing,
                    onClick = { send(ExIntent.ToggleRadioPlay) },
                )
                ExIconButton(
                    icon = MpIconKind.Sleep,
                    contentDescription = "睡眠定时",
                    onClick = { send(ExIntent.OpenRadioSleep) },
                    size = 48.dp,
                    iconSize = 22.dp,
                    glass = false,
                    container = if (state.sleepKey != "off") p.primaryContainer else p.surfaceHigh,
                    tint = if (state.sleepKey != "off") p.onPrimaryContainer else p.onSurface,
                )
            }

            // 快捷胶囊：睡眠（带所选时长）· 歌词 · 电台库 · 分享
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val chips = listOf(
                    Triple("sleep", if (state.sleepKey == "off") "睡眠" else (state.sleepLabel ?: "睡眠"), MpIconKind.Sleep),
                    Triple("lyrics", "歌词", MpIconKind.List),
                    Triple("library", "电台库", MpIconKind.Radio),
                    Triple("share", "分享", MpIconKind.Share),
                )
                chips.forEach { (key, label, icon) ->
                    val selected = key == "sleep" && state.sleepKey != "off"
                    ExChip(
                        text = label,
                        onClick = {
                            when (key) {
                                "sleep" -> send(ExIntent.OpenRadioSleep)
                                "lyrics" -> send(ExIntent.OpenRadioLyrics)
                                "library" -> send(ExIntent.OpenRadioLibraryFromPlayer)
                                else -> send(ExIntent.ShareStation)
                            }
                        },
                        selected = selected,
                        height = 38.dp,
                        horizontalPadding = 13.dp,
                        leading = {
                            MpIcon(icon, Modifier.size(15.dp), if (selected) p.onPrimaryContainer else p.onSurfaceVariant)
                        },
                    )
                }
            }
            Spacer(Modifier.height(26.dp))
        }
    }
}

/** 电台播放页主播放键（80dp 主色圆键；带「暂停直播 / 播放直播」无障碍描述）。 */
@Composable
private fun RadioPlayButton(playing: Boolean, onClick: () -> Unit) {
    val p = exPalette()
    Box(
        modifier = Modifier
            .size(80.dp)
            .clip(CircleShape)
            .background(p.primary)
            .exClick(onClick = onClick, pressScale = 0.94f, highlight = 0f)
            .semantics { contentDescription = if (playing) "暂停直播" else "播放直播" },
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(if (playing) MpIconKind.Pause else MpIconKind.Play, Modifier.size(32.dp), p.onPrimary)
    }
}

/* ------------------------------------------------------------------ 电台播放页浮层 */

/** 电台播放页胶囊按钮（实底：主色 / 表面高亮；44dp 高，便于点按）。 */
@Composable
private fun RadioSheetPill(
    text: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = exPalette()
    val bg = when {
        !enabled -> p.surfaceLow
        primary -> p.primary.copy(alpha = 0.35f)
        else -> p.surfaceHigh
    }
    val fg = when {
        !enabled -> p.onSurfaceFaint
        primary -> p.onPrimary
        else -> p.onSurface
    }
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .exClick(onClick = onClick, enabled = enabled, pressScale = 0.96f)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        ExText(text = text, size = 13.sp, weight = if (primary) FontWeight.Bold else FontWeight.SemiBold, color = fg, maxLines = 1)
    }
}

/** 浮层标题行：标题 + 关闭圆键。 */
@Composable
private fun RadioSheetHeader(title: String, closeDescription: String, onClose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = title,
            size = 22.sp,
            weight = FontWeight.ExtraBold,
            letterSpacing = (-0.3).sp,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = closeDescription,
            onClick = onClose,
            size = 40.dp,
            iconSize = 18.dp,
        )
    }
}

/** 浮层一行：标签 + 可选右侧值 / 选中主色；48dp 高。 */
@Composable
private fun RadioSheetRow(
    label: String,
    value: String = "",
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.98f, highlight = 0.04f)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = label,
            size = 15.sp,
            weight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) p.primary else p.onSurface,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (value.isNotBlank()) {
            ExText(text = value, size = 12.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, maxLines = 1)
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            MpIcon(MpIconKind.Check, Modifier.size(16.dp), p.primary)
        }
    }
}

/** 睡眠定时浮层（对齐经典 RadioPlayerScreen 的 sleep sheet）：SLEEP_OPTIONS 五行，选中即写入并收起。 */
@Composable
internal fun RadioSleepSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        RadioSheetHeader("睡眠定时", "关闭睡眠定时", onClose = { send(ExIntent.CloseSheet) })
        Spacer(Modifier.height(4.dp))
        ExpressiveMapping.SLEEP_OPTIONS.forEach { (key, label) ->
            RadioSheetRow(label = label, selected = state.sleepKey == key) {
                send(ExIntent.SetSleepKey(key))
                send(ExIntent.CloseSheet)
            }
        }
    }
}

/** 「正在直播」更多浮层（对齐经典 RadioPlayerScreen 的 more sheet）。 */
@Composable
internal fun RadioMoreSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val rp = state.radioPlayer ?: return
    val air = rp.station
    val liveHere = state.live.on && state.live.here(rp.mediaId)
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        RadioSheetHeader("正在直播", "关闭更多", onClose = { send(ExIntent.CloseSheet) })
        Spacer(Modifier.height(4.dp))
        RadioSheetRow(label = if (air.isFavorite) "取消收藏电台" else "收藏电台") {
            send(ExIntent.ToggleRadioFavorite(air.id))
            send(ExIntent.CloseSheet)
        }
        RadioSheetRow(label = if (rp.playing) "暂停直播" else "继续直播") {
            send(ExIntent.ToggleRadioPlay)
            send(ExIntent.CloseSheet)
        }
        if (state.live.moduleOn) {
            RadioSheetRow(
                label = if (liveHere) "停止实时识别" else "实时识别",
                selected = liveHere,
                value = if (liveHere) "停止" else "",
            ) {
                send(ExIntent.LiveToggle)
                send(ExIntent.CloseSheet)
            }
        }
        if (rp.routeCount > 1) {
            RadioSheetRow(label = "切换线路", value = "共 ${rp.routeCount} 条") {
                send(ExIntent.SwitchRadioRoute)
                send(ExIntent.CloseSheet)
            }
        }
        RadioSheetRow(label = "重试当前直播流") {
            send(ExIntent.RetryRadioPlayback)
            send(ExIntent.CloseSheet)
        }
        RadioSheetRow(label = "打开电台库") {
            send(ExIntent.OpenRadioLibraryFromPlayer)
        }
        RadioSheetRow(label = "分享") {
            send(ExIntent.ShareStation)
            send(ExIntent.CloseSheet)
        }
    }
}

/**
 * 歌词浮层（对齐经典 RadioPlayerScreen 的 lyrics sheet）：
 * 版本行（标题 / 版本 N/M + 换一版 + 搜歌词）+ 搜歌词输入行 + 命中提示 +
 * 「正在匹配歌词… / 暂无在播歌曲 / 没有找到匹配的歌词 / 暂无歌词 / 未匹配到歌词」四态 + 歌词行（逐行时间轴高亮当前行）。
 */
@Composable
internal fun RadioLyricsSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val rp = state.radioPlayer
    val lyrics = state.radioLyrics
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 12.dp),
    ) {
        RadioSheetHeader("歌词", "关闭歌词", onClose = { send(ExIntent.CloseSheet) })
        if (rp == null || rp.nowTitle.isBlank()) {
            ExText(
                text = "暂无在播歌曲",
                size = 13.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
            )
            return@Column
        }
        val picked = lyrics.current
        val lines = picked?.lines.orEmpty()
        val synced = picked?.synced == true
        // 版本行
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                ExText(
                    text = picked?.title ?: "未匹配到歌词",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                )
                if (lyrics.versions.size > 1) {
                    ExText(
                        text = "版本 ${lyrics.index + 1}/${lyrics.versions.size}",
                        size = 11.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
            if (lyrics.versions.size > 1) {
                RadioSheetPill(text = "换一版", modifier = Modifier.height(36.dp)) {
                    send(ExIntent.NextRadioLyricVersion)
                }
            }
            RadioSheetPill(text = "搜歌词", modifier = Modifier.height(36.dp)) {
                send(ExIntent.ToggleRadioLyricSearch)
            }
        }
        // 搜歌词输入行
        if (lyrics.searchOpen) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .exGlass(RoundedCornerShape(50), 21.dp)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (lyrics.query.isEmpty()) {
                        ExText(
                            text = "输入歌名、艺人或歌词",
                            size = 13.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = lyrics.query,
                        onValueChange = { send(ExIntent.SetRadioLyricQuery(it)) },
                        singleLine = true,
                        textStyle = TextStyle(color = p.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                        cursorBrush = SolidColor(p.primary),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "搜索歌词" },
                    )
                }
                RadioSheetPill(
                    text = if (lyrics.searching) "搜索中" else "搜索",
                    primary = true,
                    enabled = !lyrics.searching && lyrics.query.isNotBlank(),
                    modifier = Modifier.height(42.dp),
                ) { send(ExIntent.SubmitRadioLyricSearch) }
            }
            if (lyrics.miss) {
                ExText(
                    text = "没有找到匹配的歌词",
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(horizontal = 22.dp).padding(top = 4.dp),
                )
            }
        }
        // 歌词正文
        when {
            lyrics.loading -> ExText(
                text = "正在匹配歌词…",
                size = 13.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
            )
            lines.isEmpty() -> ExText(
                text = when {
                    lyrics.miss -> "没有找到匹配的歌词，可换个关键词再搜"
                    lyrics.fetched -> "暂无歌词"
                    else -> "未匹配到歌词"
                },
                size = 13.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
            )
            else -> {
                // 逐行时间轴：每 400ms 跟一次时钟，当前行按「播放基准 + 歌词偏移」定位；
                // 时钟只在绘制/重组期驱动当前行高亮，不参与业务状态。
                var tickMs by remember(lines) { mutableStateOf(System.currentTimeMillis()) }
                LaunchedEffect(lines) {
                    while (true) {
                        delay(400)
                        tickMs = System.currentTimeMillis()
                    }
                }
                val base = rp.nowFetchedAt.takeIf { it > 0 } ?: tickMs
                val posMs = (tickMs - base).coerceAtLeast(0L) + rp.lyricsOffsetMs
                val active = if (synced) ExpressiveMapping.activeLyricIndex(lines, posMs) else -1
                val start = if (synced) (active - 2).coerceAtLeast(0) else 0
                val shown = if (synced) lines.drop(start).take(7) else lines.take(14)
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    shown.forEachIndexed { i, line ->
                        val isActive = synced && start + i == active
                        ExText(
                            text = line.text,
                            color = when {
                                isActive -> p.onSurface
                                synced && start + i < active -> p.onSurfaceFaint
                                else -> p.onSurfaceVariant
                            },
                            size = if (isActive) 18.sp else 14.5.sp,
                            weight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
                            lineHeight = if (isActive) 24.sp else 21.sp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}