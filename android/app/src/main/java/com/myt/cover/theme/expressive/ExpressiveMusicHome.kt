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
    val meta = listOfNotNull(
        playlist.creator.takeIf { it.isNotBlank() },
        playlist.trackCount.takeIf { it > 0 }?.let { "$it 首" },
    ).joinToString(" · ")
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
    showBack: Boolean = true,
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
            ExTopBar(
                title = "音乐",
                backContentDescription = "返回",
                onBack = if (showBack) ({ send(ExIntent.Back) }) else null,
            )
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
                controller.tracks.isEmpty() -> item(key = "music-tracks-empty") {
                    StateLine("歌单里没有可播放的歌曲")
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
            item(key = "music-recommend-label") {
                ExText(
                    text = "推荐歌单",
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(top = 16.dp, bottom = 2.dp),
                )
            }
            when {
                controller.recommendedLoading && controller.recommended.isEmpty() -> item(key = "music-rec-loading") {
                    ExThinkingText(text = "正在加载推荐歌单…", modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
                }
                controller.recommendedError != null -> item(key = "music-rec-error") {
                    StateLine(controller.recommendedError.orEmpty())
                }
                controller.recommended.isEmpty() -> item(key = "music-rec-empty") {
                    StateLine("暂无推荐歌单")
                }
                else -> itemsIndexed(
                    controller.recommended,
                    key = { i, pl -> "mrec:${pl.provider}:${pl.id}:$i" },
                    contentType = { _, _ -> "music-playlist" },
                ) { _, pl ->
                    MusicPlaylistRow(pl) { controller.openPlaylist(pl) }
                }
            }
            if (loggedIn) {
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
