package com.myt.cover.theme.expressive

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.myt.cover.feature.media.MediaHomeController
import com.myt.cover.feature.media.MediaPlayMode
import com.myt.cover.feature.media.MediaAccount
import com.myt.cover.feature.media.MediaPlaylist
import com.myt.cover.feature.media.MediaTrack
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.rememberMusicArtwork

@Composable
private fun MusicPill(
    text: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 34.dp,
    horizontalPadding: Dp = 14.dp,
    rounded: Boolean = true,
) {
    val p = exPalette()
    val shape: Shape = if (rounded) RoundedCornerShape(50) else RoundedCornerShape(13.dp)
    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(if (primary) p.primary else p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.96f)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text,
            size = if (height >= 44.dp) 14.sp else 13.sp,
            weight = FontWeight.SemiBold,
            color = if (primary) p.onPrimary else p.onSurface,
        )
    }
}

@Composable
private fun MusicBackPill(text: String, onClick: () -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(50))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.96f)
            .padding(start = 8.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MpIcon(MpIconKind.Back, Modifier.size(17.dp), p.onSurface)
        ExText(text, size = 13.sp, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun MusicModePill(mode: MediaPlayMode, onClick: () -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(50))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.96f)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(mode.label, size = 12.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
    }
}

@Composable
private fun StateLine(text: String) {
    val p = exPalette()
    ExText(
        text = text,
        size = 13.sp,
        color = p.onSurfaceVariant,
        maxLines = 2,
        lineHeight = 19.sp,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp),
    )
}

@Composable
private fun MusicSectionLabel(text: String, modifier: Modifier = Modifier) {
    ExText(text = text, size = 15.sp, weight = FontWeight.SemiBold, modifier = modifier)
}

/** 圆角封面：有图显示图，无图/加载中回退到首字或音乐图标，不额外画分隔线或边框。 */
@Composable
private fun MusicCover(
    url: String?,
    title: String?,
    artist: String? = null,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    placeholderText: String? = null,
    iconSize: Dp = 22.dp,
    lookupMissing: Boolean = false,
) {
    val p = exPalette()
    val bitmap = rememberMusicArtwork(url, title, artist, lookupMissing)
    Box(
        modifier = modifier.clip(shape).background(p.surfaceHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val ch = placeholderText?.trim()?.take(1).orEmpty()
            if (ch.isNotEmpty()) {
                ExText(
                    text = ch,
                    size = if (iconSize >= 26.dp) 28.sp else 16.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurfaceFaint,
                )
            } else {
                MpIcon(MpIconKind.Music, Modifier.size(iconSize), p.onSurfaceFaint)
            }
        }
    }
}

private fun formatDuration(seconds: Int): String {
    if (seconds <= 0) return ""
    val m = seconds / 60
    val s = seconds % 60
    return "$m:${s.toString().padStart(2, '0')}"
}

@Composable
private fun MusicTrackRow(
    track: MediaTrack,
    current: Boolean,
    resolving: Boolean,
    onClick: () -> Unit,
) {
    val p = exPalette()
    val meta = listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MusicCover(
            url = track.coverUrl,
            title = track.title,
            artist = track.artist,
            modifier = Modifier.size(46.dp),
            shape = RoundedCornerShape(10.dp),
            iconSize = 18.dp,
            lookupMissing = true,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = track.title,
                size = 15.sp,
                weight = FontWeight.SemiBold,
                color = if (current) p.primary else p.onSurface,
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
        when {
            resolving -> ExText("解析中…", size = 12.sp, color = p.onSurfaceVariant)
            current -> ExText("播放中", size = 11.sp, weight = FontWeight.SemiBold, color = p.primary)
            track.duration > 0 -> ExText(
                text = formatDuration(track.duration),
                size = 12.sp,
                color = p.onSurfaceFaint,
                tabularNums = true,
            )
        }
    }
}

@Composable
private fun MusicPlaylistTile(playlist: MediaPlaylist, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = exPalette()
    val meta = listOfNotNull(
        playlist.creator.takeIf { it.isNotBlank() },
        playlist.trackCount.takeIf { it > 0 }?.let { "$it 首" },
    ).joinToString(" · ")
    Column(
        modifier = modifier.exClick(onClick = onClick, pressScale = 0.975f, highlight = 0.03f),
    ) {
        MusicCover(
            url = playlist.coverUrl,
            title = playlist.name,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            shape = RoundedCornerShape(14.dp),
            placeholderText = playlist.name,
            iconSize = 28.dp,
        )
        ExText(
            text = playlist.name,
            size = 14.sp,
            weight = FontWeight.SemiBold,
            maxLines = 2,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 8.dp),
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
}

@Composable
private fun MusicPlaylistCard(playlist: MediaPlaylist, onClick: () -> Unit) {
    val p = exPalette()
    val meta = listOfNotNull(
        playlist.creator.takeIf { it.isNotBlank() },
        playlist.trackCount.takeIf { it > 0 }?.let { "$it 首" },
    ).joinToString(" · ")
    Column(
        modifier = Modifier
            .width(136.dp)
            .exClick(onClick = onClick, pressScale = 0.975f, highlight = 0.03f),
    ) {
        MusicCover(
            url = playlist.coverUrl,
            title = playlist.name,
            modifier = Modifier.width(136.dp).height(136.dp),
            shape = RoundedCornerShape(16.dp),
            placeholderText = playlist.name,
            iconSize = 28.dp,
        )
        ExText(
            text = playlist.name,
            size = 14.sp,
            weight = FontWeight.SemiBold,
            maxLines = 2,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 8.dp),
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
}

/** 顶栏右侧账号入口：收起为单个 36dp 圆形头像按钮，不占整行；点击进入账号管理浮层。 */
@Composable
private fun MusicAccountButton(
    loggedIn: Boolean,
    account: MediaAccount?,
    providerLabel: String,
    syncing: Boolean,
    onClick: () -> Unit,
) {
    val p = exPalette()
    val label = if (loggedIn) account?.nickname?.takeIf { it.isNotBlank() } ?: providerLabel else "未登录"
    Box(
        modifier = Modifier
            .size(44.dp)
            .exClick(onClick = onClick, pressScale = 0.94f, highlight = 0.05f)
            .semantics { contentDescription = if (loggedIn) "账号：$label" else "账号未登录" },
        contentAlignment = Alignment.Center,
    ) {
        if (loggedIn) {
            MusicCover(
                url = account?.avatarUrl,
                title = label,
                modifier = Modifier.size(36.dp),
                shape = CircleShape,
                placeholderText = label,
                iconSize = 16.dp,
            )
        } else {
            Box(
                modifier = Modifier.size(36.dp).clip(CircleShape).background(p.surfaceHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (syncing) {
                    ExLoadingDots(tint = p.onSurfaceVariant, dotSize = 3.dp, dotGap = 3.dp)
                } else {
                    MpIcon(MpIconKind.Person, Modifier.size(18.dp), p.onSurfaceVariant)
                }
            }
        }
    }
}

/** 账号管理浮层：扫码登录 / 取消 / 二维码 / 已登录账号信息与退出登录，随控制器状态实时刷新。 */
@Composable
internal fun MusicAccountSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val controller = state.extras.musicHome ?: return
    val provider = controller.provider
    val account = controller.accounts.firstOrNull { it.provider == provider }
    val loggedIn = account?.loggedIn == true
    val providerLabel = when (provider) {
        "qq" -> "QQ 音乐"
        "archive" -> "免费音频"
        else -> "网易云音乐"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 4.dp).height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText("账号", size = 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭账号",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (loggedIn) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MusicCover(
                    url = account?.avatarUrl,
                    title = account?.nickname,
                    modifier = Modifier.size(52.dp),
                    shape = CircleShape,
                    placeholderText = account?.nickname?.takeIf { it.isNotBlank() } ?: providerLabel,
                    iconSize = 22.dp,
                )
                Column(Modifier.weight(1f)) {
                    ExText(
                        text = account?.nickname?.takeIf { it.isNotBlank() } ?: providerLabel,
                        size = 16.sp,
                        weight = FontWeight.SemiBold,
                        maxLines = 2,
                        lineHeight = 21.sp,
                    )
                    ExText(
                        text = providerLabel,
                        size = 12.sp,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                MusicPill("退出登录", primary = false, onClick = { controller.logout() })
            }
            controller.accountError?.let { StateLine(it) }
        } else when {
            controller.qrLoading -> {
                ExThinkingText(
                    text = "正在获取二维码…",
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
                Spacer(Modifier.height(14.dp))
                MusicPill("取消", primary = false, onClick = { controller.cancelLogin() })
            }
            controller.qr != null -> {
                val bmp = controller.qrBitmap
                if (bmp != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White)
                            .padding(14.dp),
                    ) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "登录二维码",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(196.dp),
                        )
                    }
                }
                ExText(
                    text = if (provider == "qq") "手机 QQ 扫码登录" else "${providerLabel}扫码登录",
                    size = 14.sp,
                    weight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 14.dp),
                )
                if (controller.qrStatus.isNotBlank()) {
                    ExText(
                        text = controller.qrStatus,
                        size = 13.sp,
                        color = p.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (provider == "qq") {
                    ExText(
                        text = "用微信、系统相机或 QQ 音乐扫会打开 QQ 下载页，无法登录",
                        size = 12.sp,
                        color = p.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                MusicPill("取消", primary = false, onClick = { controller.cancelLogin() })
            }
            else -> {
                ExText(
                    text = "${providerLabel}账号未登录",
                    size = 14.sp,
                    color = p.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp),
                )
                controller.qrError?.let { StateLine(it) }
                controller.accountError?.let { StateLine(it) }
                Spacer(Modifier.height(8.dp))
                MusicPill("扫码登录", primary = true, onClick = { controller.startLogin() })
            }
        }
    }
}

/** 原生音乐首页：账号扫码登录（网易云 / QQ）、推荐与我的歌单、原生搜索、封面、播放队列与模式。 */
@Composable
fun ExMusicHomeView(
    controller: MediaHomeController,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    showBack: Boolean = true,
) {
    val p = exPalette()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> controller.onHostForeground()
                Lifecycle.Event.ON_STOP -> controller.onHostBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            controller.onHostForeground()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.onHostBackground()
        }
    }
    val provider = controller.provider
    val account = controller.accounts.firstOrNull { it.provider == provider }
    val loggedIn = account?.loggedIn == true
    val providerLabel = when (provider) {
        "qq" -> "QQ 音乐"
        "archive" -> "免费音频"
        else -> "网易云音乐"
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ExPageGutter,
            end = ExPageGutter,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 32.dp,
        ),
    ) {
        item(key = "music-header") {
            Row(
                modifier = Modifier.fillMaxWidth().height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showBack) {
                    ExIconButton(
                        icon = MpIconKind.Back,
                        contentDescription = "返回",
                        onClick = { send(ExIntent.Back) },
                        size = 40.dp,
                        iconSize = 20.dp,
                        glass = false,
                        tint = p.onSurface,
                    )
                } else {
                    ExHomeMeButton(onClick = { send(ExIntent.OpenMe) })
                }
                Spacer(Modifier.weight(1f))
                if (provider != "archive") {
                    MusicAccountButton(
                        loggedIn = loggedIn,
                        account = account,
                        providerLabel = providerLabel,
                        syncing = controller.loadingHome && controller.accounts.isEmpty(),
                        onClick = { send(ExIntent.OpenMusicAccount) },
                    )
                    Spacer(Modifier.width(6.dp))
                }
                ExHomeSettingsButton(onClick = { send(ExIntent.OpenSettings) })
            }
        }
        item(key = "music-providers") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExChip("网易云音乐", { controller.selectProvider("netease") }, selected = provider == "netease")
                ExChip("QQ 音乐", { controller.selectProvider("qq") }, selected = provider == "qq")
                ExChip("免费音频", { controller.selectProvider("archive") }, selected = provider == "archive")
            }
        }
        item(key = "music-search") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.surfaceHigh)
                        .padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    MpIcon(MpIconKind.Search, Modifier.size(17.dp), p.onSurfaceVariant)
                    Box(Modifier.weight(1f)) {
                        if (controller.query.isEmpty()) {
                            ExText(
                                if (provider == "archive") "搜索免费音频、有声书或音乐…" else "搜索歌曲、歌手或专辑…",
                                size = 14.sp,
                                color = p.onSurfaceVariant,
                            )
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
                    if (controller.query.isNotEmpty() || controller.searchActive) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .exClick(onClick = { controller.clearSearch() }, pressScale = 0.92f, highlight = 0.05f),
                            contentAlignment = Alignment.Center,
                        ) {
                            MpIcon(MpIconKind.Close, Modifier.size(15.dp), p.onSurfaceVariant)
                        }
                    }
                }
                MusicPill(
                    "搜索",
                    primary = true,
                    onClick = { controller.search() },
                    height = 46.dp,
                    horizontalPadding = 16.dp,
                    rounded = false,
                )
            }
        }
        controller.playError?.let { err ->
            item(key = "music-play-error") { StateLine(err) }
        }

        val active = controller.activePlaylist
        if (controller.searchActive) {
            item(key = "music-search-head") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MusicSectionLabel("搜索结果", Modifier.weight(1f))
                    if (controller.searchLoading) {
                        ExText("搜索中…", size = 12.sp, color = p.onSurfaceVariant)
                    } else if (controller.searchResults.isNotEmpty()) {
                        ExText(
                            text = "${controller.searchResults.size} ${if (provider == "archive") "条" else "首"}",
                            size = 12.sp,
                            color = p.onSurfaceFaint,
                            tabularNums = true,
                        )
                    }
                    MusicModePill(controller.playMode) { controller.cyclePlayMode() }
                }
            }
            when {
                controller.searchLoading && controller.searchResults.isEmpty() -> item(key = "music-search-loading") {
                    ExThinkingText(text = "正在搜索…", modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
                }
                controller.searchError != null -> item(key = "music-search-error") {
                    StateLine(controller.searchError.orEmpty())
                }
                controller.searchResults.isEmpty() -> item(key = "music-search-empty") {
                    StateLine("没有找到相关结果")
                }
                else -> itemsIndexed(
                    controller.searchResults,
                    key = { i, t -> "ms:${t.provider}:${t.id}:$i" },
                    contentType = { _, _ -> "music-track" },
                ) { index, track ->
                    MusicTrackRow(
                        track = track,
                        current = controller.currentTrackId == track.id,
                        resolving = controller.playingId == track.id,
                        onClick = { controller.playFrom(controller.searchResults, index) },
                    )
                }
            }
        } else if (active != null) {
            item(key = "music-playlist-head") {
                Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    MusicBackPill("歌单") { controller.closePlaylist() }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        MusicCover(
                            url = active.coverUrl,
                            title = active.name,
                            modifier = Modifier.size(118.dp),
                            shape = RoundedCornerShape(18.dp),
                            placeholderText = active.name,
                            iconSize = 30.dp,
                        )
                        Column(Modifier.weight(1f)) {
                            ExText(
                                text = active.name,
                                size = 21.sp,
                                weight = FontWeight.ExtraBold,
                                maxLines = 3,
                                lineHeight = 26.sp,
                            )
                            val meta = listOfNotNull(
                                active.creator.takeIf { it.isNotBlank() },
                                active.trackCount.takeIf { it > 0 }?.let { "$it 首" },
                            ).joinToString(" · ")
                            if (meta.isNotEmpty()) {
                                ExText(
                                    text = meta,
                                    size = 12.sp,
                                    color = p.onSurfaceVariant,
                                    maxLines = 2,
                                    lineHeight = 17.sp,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            Row(
                                modifier = Modifier.padding(top = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MusicPill(
                                    "播放全部",
                                    primary = true,
                                    onClick = { if (controller.tracks.isNotEmpty()) controller.playFrom(controller.tracks, 0) },
                                )
                                MusicModePill(controller.playMode) { controller.cyclePlayMode() }
                            }
                        }
                    }
                }
            }
            when {
                controller.tracksLoading && controller.tracks.isEmpty() -> item(key = "music-tracks-loading") {
                    ExThinkingText(text = "正在加载歌曲…", modifier = Modifier.fillMaxWidth().padding(top = 18.dp))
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
                    MusicTrackRow(
                        track = track,
                        current = controller.currentTrackId == track.id,
                        resolving = controller.playingId == track.id,
                        onClick = { controller.playFrom(controller.tracks, index) },
                    )
                }
            }
        } else {
            item(key = "music-recommend-label") {
                MusicSectionLabel("推荐歌单", Modifier.padding(top = 22.dp, bottom = 10.dp))
            }
            when {
                controller.recommendedLoading && controller.recommended.isEmpty() -> item(key = "music-rec-loading") {
                    ExThinkingText(text = "正在加载推荐歌单…", modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
                controller.recommendedError != null && controller.recommended.isEmpty() -> item(key = "music-rec-error") {
                    StateLine(controller.recommendedError.orEmpty())
                }
                controller.recommended.isEmpty() -> item(key = "music-rec-empty") {
                    StateLine("暂无推荐歌单")
                }
                else -> item(key = "music-rec-row") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(end = 4.dp),
                    ) {
                        itemsIndexed(
                            controller.recommended,
                            key = { i, pl -> "mrec:${pl.provider}:${pl.id}:$i" },
                            contentType = { _, _ -> "music-playlist" },
                        ) { _, pl ->
                            MusicPlaylistCard(pl) { controller.openPlaylist(pl) }
                        }
                    }
                }
            }
            if (loggedIn) {
                item(key = "music-playlist-label") {
                    MusicSectionLabel("我的歌单", Modifier.padding(top = 24.dp, bottom = 10.dp))
                }
                when {
                    controller.playlistsLoading && controller.playlists.isEmpty() -> item(key = "music-pl-loading") {
                        ExThinkingText(text = "正在加载歌单…", modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                    controller.playlistsError != null && controller.playlists.isEmpty() -> item(key = "music-pl-error") {
                        StateLine(controller.playlistsError.orEmpty())
                    }
                    controller.playlists.isEmpty() -> item(key = "music-pl-empty") {
                        StateLine("暂无歌单")
                    }
                    else -> {
                        val rows = controller.playlists.chunked(2)
                        itemsIndexed(
                            rows,
                            key = { i, row -> "mpl-row:$i:${row.firstOrNull()?.provider.orEmpty()}:${row.firstOrNull()?.id.orEmpty()}" },
                            contentType = { _, _ -> "music-playlist-row" },
                        ) { _, row ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                row.forEach { pl ->
                                    MusicPlaylistTile(
                                        playlist = pl,
                                        modifier = Modifier.weight(1f),
                                        onClick = { controller.openPlaylist(pl) },
                                    )
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}


