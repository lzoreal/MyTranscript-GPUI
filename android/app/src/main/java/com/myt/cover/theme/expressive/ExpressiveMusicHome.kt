package com.myt.cover.theme.expressive

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.feature.musichome.MusicHomeController
import com.myt.cover.plugin.MusicPlaylist
import com.myt.cover.plugin.MusicTrack
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

@Composable
private fun MusicPill(
    text: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(50.dp))
            .background(if (primary) p.primary else p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.96f)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(text, size = 13.sp, weight = FontWeight.SemiBold, color = if (primary) p.onPrimary else p.onSurface)
    }
}

@Composable
private fun StateLine(text: String) {
    val p = exPalette()
    ExText(
        text = text,
        size = 13.sp,
        color = p.onSurfaceVariant,
        maxLines = 6,
        lineHeight = 19.sp,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp),
    )
}

@Composable
private fun MusicTrackRow(
    index: Int,
    track: MusicTrack,
    playing: Boolean,
    onClick: () -> Unit,
) {
    val p = exPalette()
    val meta = listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = (index + 1).toString().padStart(2, '0'),
            size = 12.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceFaint,
            tabularNums = true,
            modifier = Modifier.width(30.dp),
        )
        Column(Modifier.weight(1f)) {
            ExText(
                text = track.title,
                size = 15.sp,
                weight = FontWeight.SemiBold,
                maxLines = 2,
                lineHeight = 20.sp,
            )
            if (meta.isNotEmpty()) {
                ExText(
                    text = meta,
                    size = 12.sp,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (playing) {
            ExText("解析中…", size = 12.sp, color = p.onSurfaceVariant)
        } else {
            MpIcon(MpIconKind.Play, Modifier.size(18.dp), p.primary)
        }
    }
}

@Composable
private fun MusicPlaylistRow(playlist: MusicPlaylist, onClick: () -> Unit) {
    val p = exPalette()
    val meta = listOf(playlist.creator, "${playlist.trackCount} 首").filter { it.isNotBlank() }.joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(p.surfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            ExText(playlist.name.take(1).ifEmpty { "歌" }, size = 14.sp, color = p.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(playlist.name, size = 15.sp, weight = FontWeight.SemiBold, maxLines = 2, lineHeight = 20.sp)
            if (meta.isNotEmpty()) {
                ExText(
                    text = meta,
                    size = 12.sp,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        MpIcon(MpIconKind.ChevronRight, Modifier.size(16.dp), p.onSurfaceVariant)
    }
}

/** 原生音乐首页：账号扫码登录（网易云 / QQ）、歌单、原生搜索，曲目经落雪音源解析播放。 */
@Composable
fun ExMusicHomeView(
    controller: MusicHomeController,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val provider = controller.provider
    val account = controller.accounts.firstOrNull { it.provider == provider }
    val loggedIn = account?.loggedIn == true
    val providerLabel = if (provider == "qq") "QQ 音乐" else "网易云音乐"

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ExPageGutter,
            end = ExPageGutter,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "music-header") {
            ExTopBar(title = "音乐", backContentDescription = "返回", onBack = { send(ExIntent.Back) })
        }
        item(key = "music-providers") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExChip("网易云音乐", { controller.selectProvider("netease") }, selected = provider == "netease")
                ExChip("QQ 音乐", { controller.selectProvider("qq") }, selected = provider == "qq")
            }
        }
        item(key = "music-account") {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (controller.loadingHome && controller.accounts.isEmpty()) {
                        ExText("正在同步账号…", size = 13.sp, color = p.onSurfaceVariant, modifier = Modifier.weight(1f))
                    } else if (loggedIn) {
                        ExText(
                            text = account?.nickname?.takeIf { it.isNotBlank() } ?: providerLabel,
                            size = 15.sp,
                            weight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        MusicPill("退出登录", primary = false, onClick = { controller.logout() })
                    } else if (controller.qr != null || controller.qrLoading) {
                        ExText("未登录", size = 13.sp, color = p.onSurfaceVariant, modifier = Modifier.weight(1f))
                        MusicPill("取消", primary = false, onClick = { controller.cancelLogin() })
                    } else {
                        ExText("未登录", size = 13.sp, color = p.onSurfaceVariant, modifier = Modifier.weight(1f))
                        MusicPill("扫码登录", primary = true, onClick = { controller.startLogin() })
                    }
                }
                controller.accountError?.let { StateLine(it) }
            }
        }
        if (controller.qrLoading) {
            item(key = "music-qr-loading") {
                ExThinkingText(text = "正在获取二维码…", modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
            }
        } else if (controller.qr != null) {
            item(key = "music-qr") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val bmp = controller.qrBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "登录二维码",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(196.dp).clip(RoundedCornerShape(12.dp)),
                        )
                    }
                    if (controller.qrStatus.isNotBlank()) {
                        ExText(
                            text = controller.qrStatus,
                            size = 13.sp,
                            color = p.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
            }
        } else if (controller.qrError != null) {
            item(key = "music-qr-error") { StateLine(controller.qrError.orEmpty()) }
        }
        item(key = "music-search") {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.surfaceHigh)
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        MpIcon(MpIconKind.Search, Modifier.size(17.dp), p.onSurfaceVariant)
                        Box(Modifier.weight(1f)) {
                            if (controller.query.isEmpty()) {
                                ExText("搜索歌曲、歌手或专辑…", size = 14.sp, color = p.onSurfaceVariant)
                            }
                            BasicTextField(
                                value = controller.query,
                                onValueChange = { controller.updateQuery(it) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { controller.search() }),
                                textStyle = TextStyle(
                                    fontFamily = ExFontFamily,
                                    color = p.onSurface,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Normal,
                                ),
                                cursorBrush = SolidColor(p.primary),
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "搜索歌曲" },
                            )
                        }
                        if (controller.query.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .exClick(onClick = { controller.updateQuery("") }, pressScale = 0.92f, highlight = 0.05f),
                                contentAlignment = Alignment.Center,
                            ) {
                                MpIcon(MpIconKind.Close, Modifier.size(15.dp), p.onSurfaceVariant)
                            }
                        }
                    }
                    MusicPill("搜索", primary = true, onClick = { controller.search() })
                }
            }
        }
        if (controller.searchLoading) {
            item(key = "music-search-loading") {
                ExThinkingText(text = "正在搜索…", modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
            }
        }
        controller.searchError?.let { err ->
            item(key = "music-search-error") { StateLine(err) }
        }
        controller.playError?.let { err ->
            item(key = "music-play-error") { StateLine(err) }
        }
        if (controller.searchResults.isNotEmpty()) {
            itemsIndexed(
                controller.searchResults,
                key = { i, t -> "ms:${t.provider}:${t.id}:$i" },
                contentType = { _, _ -> "music-track" },
            ) { index, track ->
                MusicTrackRow(index, track, controller.playingId == track.id) { controller.playTrack(track) }
            }
        }
        if (loggedIn) {
            val active = controller.activePlaylist
            if (active != null) {
                item(key = "music-playlist-head") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MusicPill("← 歌单", primary = false, onClick = { controller.closePlaylist() })
                        ExText(
                            text = active.name,
                            size = 16.sp,
                            weight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                when {
                    controller.tracksLoading -> item(key = "music-tracks-loading") {
                        ExThinkingText(text = "正在加载歌曲…", modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
                    }
                    controller.tracksError != null -> item(key = "music-tracks-error") {
                        StateLine(controller.tracksError.orEmpty())
                    }
                    else -> itemsIndexed(
                        controller.tracks,
                        key = { i, t -> "mp:${t.provider}:${t.id}:$i" },
                        contentType = { _, _ -> "music-track" },
                    ) { index, track ->
                        MusicTrackRow(index, track, controller.playingId == track.id) { controller.playTrack(track) }
                    }
                }
            } else {
                item(key = "music-playlist-label") {
                    ExText(
                        text = "我的歌单",
                        size = 12.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(top = 16.dp, bottom = 2.dp),
                    )
                }
                when {
                    controller.playlistsLoading && controller.playlists.isEmpty() -> item(key = "music-pl-loading") {
                        ExThinkingText(text = "正在加载歌单…", modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
                    }
                    controller.playlistsError != null -> item(key = "music-pl-error") {
                        StateLine(controller.playlistsError.orEmpty())
                    }
                    controller.playlists.isEmpty() -> item(key = "music-pl-empty") {
                        StateLine("暂无歌单")
                    }
                    else -> itemsIndexed(
                        controller.playlists,
                        key = { i, pl -> "mpl:${pl.provider}:${pl.id}:$i" },
                        contentType = { _, _ -> "music-playlist" },
                    ) { _, pl ->
                        MusicPlaylistRow(pl) { controller.openPlaylist(pl) }
                    }
                }
            }
        }
    }
}

/** 原生音乐播放页：封面、曲目、同步歌词、进度与运输控制（复用宿主播放会话）。 */
@Composable
fun ExMusicPlayerView(
    state: ExUiState,
    controller: MusicHomeController,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val ep = state.nowPlaying ?: return
    val duration = state.durationMs.coerceAtLeast(1L)
    val position = state.positionMs.coerceIn(0L, duration)
    val fraction = (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(p.surface)
            .padding(contentPadding)
            .padding(horizontal = 22.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            ExIconButton(
                icon = MpIconKind.ChevronDown,
                contentDescription = "收起播放页",
                onClick = { send(ExIntent.Back) },
                size = 44.dp,
                iconSize = 22.dp,
                glass = false,
                container = p.surfaceHigh,
                tint = p.onSurface,
            )
            Spacer(Modifier.weight(1f))
            ExText("正在播放", size = 11.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(44.dp))
        }
        Spacer(Modifier.height(18.dp))
        Box(
            modifier = Modifier.size(180.dp).clip(RoundedCornerShape(22.dp)).background(p.surfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            ExText(ep.episode.title.take(1).ifEmpty { "音" }, size = 58.sp, weight = FontWeight.Bold, color = p.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
        ExText(ep.episode.title, size = 22.sp, weight = FontWeight.Bold, maxLines = 2, lineHeight = 28.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        ExText(ep.show.name, size = 13.sp, color = p.onSurfaceVariant, maxLines = 1)

        // 同步歌词（当前行 + 前后各三行）
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val lines = controller.lyrics
            if (lines.isEmpty()) {
                val msg = when {
                    controller.lyricsLoading -> "歌词加载中…"
                    controller.lyricsError != null -> controller.lyricsError.orEmpty()
                    else -> "暂无歌词"
                }
                ExText(msg, size = 13.sp, color = p.onSurfaceVariant, maxLines = 4, textAlign = TextAlign.Center)
            } else {
                val activeIdx = lines.indexOfLast { it.timeMs <= position }
                val start = if (activeIdx >= 0) (activeIdx - 3).coerceAtLeast(0) else 0
                val end = (start + 7).coerceAtMost(lines.size)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    for (i in start until end) {
                        val active = i == activeIdx
                        ExText(
                            text = lines[i].text,
                            size = if (active) 17.sp else 13.sp,
                            weight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) p.onSurface else p.onSurfaceVariant,
                            maxLines = 2,
                            lineHeight = if (active) 24.sp else 19.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .pointerInput(duration, state.nowPlayingId) {
                    detectTapGestures { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val target = (offset.x / w).coerceIn(0f, 1f)
                        send(ExIntent.Seek((target * duration).toLong()))
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.surfaceHigh))
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(p.primary)
                    .align(Alignment.CenterStart),
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ExText(formatClock(position), size = 11.sp, color = p.onSurfaceVariant, tabularNums = true)
            Spacer(Modifier.weight(1f))
            ExText(formatClock(duration), size = 11.sp, color = p.onSurfaceVariant, tabularNums = true)
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExIconButton(
                icon = MpIconKind.Back15,
                contentDescription = "后退 15 秒",
                onClick = { send(ExIntent.SkipBy(-15)) },
                glass = false,
                tint = p.onSurface,
            )
            Spacer(Modifier.width(18.dp))
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(p.primary)
                    .exClick(onClick = { send(ExIntent.TogglePlay) }, pressScale = 0.96f),
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(
                    if (state.isPlaying) MpIconKind.Pause else MpIconKind.Play,
                    Modifier.size(24.dp),
                    p.onPrimary,
                )
            }
            Spacer(Modifier.width(18.dp))
            MusicPill("+30″", primary = false, onClick = { send(ExIntent.SkipBy(30)) })
        }
    }
}

private fun formatClock(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val m = total / 60
    val s = total % 60
    return "%d:%02d".format(m, s)
}
