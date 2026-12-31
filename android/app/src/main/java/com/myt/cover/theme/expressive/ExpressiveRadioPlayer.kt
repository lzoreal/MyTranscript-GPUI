package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.Motion
import com.myt.cover.ui.rememberRadioNowArtwork
import kotlinx.coroutines.delay

/** 电台播放页歌词条与歌词整页共用同一份歌词样式解析（显式预设 / 跟随播放器 / 主题槽位）。 */
@Composable
private fun rememberRadioLyricVisual(state: ExUiState): ExLyricVisual {
    val theme = LocalExLyricTheme.current ?: LocalExTheme.current
    val look = ExpressivePrefs.look
    val remotePlayer = LocalExRemotePlayerStyle.current
    val remoteLyric = LocalExRemoteLyricStyle.current
    val playerStyle = effectiveExPlayerStyle(remotePlayer, state.playerStyle)
    return remember(theme, look.highContrast, look.eink, look.lyricTuning, state.lyricStyle, playerStyle, remoteLyric) {
        resolveExLyricVisual(
            theme, look.highContrast, look.eink, state.lyricStyle, playerStyle, remoteLyric,
            tuning = look.lyricTuning,
        )
    }
}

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
    val apple = isApplePodcastStyle(effectiveExPlayerStyle(LocalExRemotePlayerStyle.current, state.playerStyle))
    if (apple) {
        ExApplePodcastTheme { ExRadioPlayerBody(state, send, contentPadding, modifier) }
    } else {
        ExRadioPlayerBody(state, send, contentPadding, modifier)
    }
}

/**
 * 电台直播播放页的 Apple Podcasts 样式：与 [ExPlayerAppleMusic] 同一套版式骨架
 * （顶部居中抓手 + 状态栏联动暗洗 + 全宽封面上下渐隐 + 底部锚定控件组），
 * 针对直播把「进度 / 时间 / 播控 / 停靠行」替换成节目进度、LIVE 标识与电台意图：
 * 标题行（台名 / 地区与直播态 / 实时识别·收藏·更多）→ 当前曲目或节目一行 →
 * 8.4dp 无拇指细条（节目进度，只读）→ 左留空 / 居中音质 / 右 LIVE →
 * 居中播放大键 → 歌词 ·（睡眠 | 电台库）· 分享停靠行 → 实时识别区 → 节目单脚注。
 */
@Composable
private fun ExRadioAppleBody(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    rp: ExRadioPlayer,
    coverArt: ImageBitmap?,
    liveHere: Boolean,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val white = p.onSurface
    val secondary = p.onSurfaceVariant
    val motionOn = LocalExpressiveMotion.current
    val air = rp.station
    val liveStatus = when {
        rp.error != null -> "播放出错"
        rp.buffering -> "缓冲中…"
        liveHere -> if (!rp.playing) "已暂停" else exLiveStatus(state.live)
        rp.playing -> "" // 直播中由时间行右侧 LIVE 徽标承担，不再在副标题重复
        else -> "已暂停"
    }
    val nowPlayingDescription = listOf(rp.nowTitle, rp.nowSecondary, rp.nowSource)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
        .let { if (it.isBlank()) "电台歌词" else "正在播放 $it" }
    val hasTrack = rp.nowTitle.isNotBlank() || rp.nowSecondary.isNotBlank()
    val fallbackNow = rp.scheduleCurrent.takeIf { it.isNotBlank() }
    val qualityLine = listOf(
        air.codec.takeIf { it.isNotBlank() },
        if (air.bitrate > 0) "${air.bitrate} kbps" else null,
    ).filterNotNull().joinToString(" · ").ifEmpty { "直播" }
    val scheduleCurrentLine = rp.scheduleCurrent.takeIf { it.isNotBlank() }?.let { "正在播出 · $it" }
    val scheduleFooterLine = rp.scheduleLine?.takeIf { it.isNotBlank() }
    val scheduleLoadingLine = if (rp.scheduleLoading) "正在获取今天节目单…" else null
    val sleepOn = state.sleepKey != "off"
    val sleepText = if (sleepOn) state.sleepLabel?.takeIf { it.isNotBlank() } ?: "睡眠" else "睡眠"
    val coverLum = remember(coverArt) { coverArt?.exTopLuminance() ?: 0.55f }
    val lyricPreview = rememberRadioLyricPreview(state)
    val lyricVisual = rememberRadioLyricVisual(state)
    val lyricCenter = lyricVisual.align == ExLyricAlign.Center
    val lyricCurrentSize = (14f * lyricVisual.currentScale.coerceIn(0.90f, 1.30f)).sp
    val lyricNextSize = (12f * lyricVisual.otherScale.coerceIn(0.84f, 1.10f)).sp
    val lyricAlign = if (lyricCenter) TextAlign.Center else TextAlign.Start

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(p.surface)
            .testTag("ex-radio-apple"),
    ) {
        val topInset = contentPadding.calculateTopPadding()
        val bottomInset = contentPadding.calculateBottomPadding()
        val artSide = minOf(maxWidth, (maxHeight - topInset) * 0.56f)

        ExApplePodcastBackdrop(
            modifier = Modifier.matchParentSize(),
            artwork = coverArt,
            immersiveTop = true,
        )
        ExAppleTopWash(
            topInset = topInset,
            luminance = coverLum,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        // 全宽方形封面（在播封面位图；无图时用台名首字渐变占位），上下缘双向溶进背景。
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = topInset)
                .fillMaxWidth()
                .height(artSide)
                .exAppleCoverMask(
                    topFadeFraction = if (artSide > 0.dp) (topInset / artSide) else 0f,
                ),
        ) {
            if (coverArt != null) {
                Image(
                    bitmap = coverArt,
                    contentDescription = "电台封面",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().testTag("ex-radio-player-cover"),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(p.surfaceTop, p.surfaceLow),
                            )
                        )
                        .testTag("ex-radio-player-cover"),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText(
                        text = air.name.trim().take(2).uppercase().ifBlank { "FM" },
                        size = 64.sp,
                        weight = FontWeight.ExtraBold,
                        color = white.copy(alpha = 0.86f),
                    )
                }
            }
        }

        // 顶部居中抓手：点按收起电台播放页。
        ExAppleGrabber(
            description = "收起电台播放器",
            onClick = { send(ExIntent.CloseRadioPlayer) },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = topInset),
        )

        // 底部控件区遮罩：形成与播客 Apple 播放页一致的暗底。
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.58f)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.22f to p.surface.copy(alpha = 0.52f),
                        0.48f to p.surface.copy(alpha = 0.86f),
                        0.72f to p.surface.copy(alpha = 0.94f),
                        1f to p.surface.copy(alpha = 0.97f),
                    )
                )
        )

        // 控件组锚定底部；小屏或实时识别展开时允许内部纵向滚动，不把播控挤出屏幕。
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = bottomInset + 4.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ExPageGutter),
            ) {
                Spacer(Modifier.height(4.dp))

                // 标题行：台名 / 地区与直播态 + 实时识别 / 收藏 / 更多。
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        ExText(
                            text = air.name,
                            size = 22.sp,
                            weight = FontWeight.Bold,
                            color = white,
                            maxLines = 2,
                            lineHeight = 27.sp,
                        )
                        if (rp.subtitle.isNotBlank() || liveStatus.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (rp.subtitle.isNotBlank()) {
                                    ExText(
                                        text = rp.subtitle,
                                        size = 15.sp,
                                        weight = FontWeight.Normal,
                                        color = secondary,
                                        maxLines = 1,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (liveStatus.isNotBlank()) {
                                        Spacer(Modifier.width(6.dp))
                                        ExText(
                                            text = "·",
                                            size = 15.sp,
                                            weight = FontWeight.Normal,
                                            color = secondary.copy(alpha = 0.55f),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                }
                                if (liveStatus.isNotBlank()) {
                                    if (rp.buffering) {
                                        ExThinkingText(
                                            text = liveStatus,
                                            size = 15.sp,
                                            weight = FontWeight.Normal,
                                            color = secondary,
                                            maxLines = 1,
                                            dotSize = 4.dp,
                                            dotGap = 3.5.dp,
                                            dotColor = secondary,
                                        )
                                    } else if (liveHere && rp.playing) {
                                        ExLiveStatusText(
                                            live = state.live,
                                            size = 15.sp,
                                            weight = FontWeight.Normal,
                                            color = secondary,
                                            maxLines = 1,
                                        )
                                    } else {
                                        ExStateText(
                                            text = liveStatus,
                                            size = 15.sp,
                                            weight = FontWeight.Normal,
                                            color = secondary,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.live.moduleOn) {
                            val liveTint by animateColorAsState(
                                targetValue = if (liveHere) white else white.copy(alpha = 0.72f),
                                animationSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
                                label = "radioAppleLiveTint",
                            )
                            AppleMusicTap(
                                description = if (liveHere) "停止实时识别" else "实时识别",
                                size = 36.dp,
                                tint = liveTint,
                                onClick = { send(ExIntent.LiveToggle) },
                            ) { tint -> MpIcon(MpIconKind.Mic, Modifier.size(19.dp), tint) }
                        }
                        val starScale by animateFloatAsState(
                            targetValue = if (air.isFavorite) 1.12f else 1f,
                            animationSpec = if (motionOn) Motion.Spring.Snappy else snap(),
                            label = "radioAppleStarScale",
                        )
                        AppleMusicTap(
                            description = if (air.isFavorite) "取消收藏电台" else "收藏电台",
                            size = 36.dp,
                            onClick = { send(ExIntent.ToggleRadioFavorite(air.id)) },
                        ) { tint ->
                            MpIcon(
                                if (air.isFavorite) MpIconKind.StarFilled else MpIconKind.Star,
                                Modifier.size(21.dp).graphicsLayer {
                                    scaleX = starScale
                                    scaleY = starScale
                                },
                                tint,
                            )
                        }
                        AppleMusicTap(
                            description = "更多",
                            size = 36.dp,
                            onClick = { send(ExIntent.OpenRadioMore) },
                        ) { tint -> AppleMusicGlyph(AppleGlyph.MoreVert, tint, 22.dp) }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 当前曲目 / 节目行：对齐播客 Apple 播放页的「歌词条」位置，点按进入电台歌词整页。
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .exClick(
                                onClick = { send(ExIntent.OpenRadioLyrics) },
                                pressScale = 0.99f,
                                highlight = 0f,
                            )
                            .then(
                                if (lyricPreview != null) {
                                    Modifier.testTag("ex-radio-player-lyric-preview")
                                } else {
                                    Modifier
                                }
                            )
                            .semantics {
                                contentDescription = when {
                                    lyricPreview != null -> "电台歌词 ${lyricPreview.current}"
                                    liveHere -> "实时字幕"
                                    else -> nowPlayingDescription
                                }
                            },
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (lyricPreview != null) {
                            // 官方歌词已匹配：播放页歌词条直接显示当前句 + 下一句，与播客播放页同位置。
                            ExText(
                                text = lyricPreview.current,
                                size = lyricCurrentSize,
                                weight = FontWeight.SemiBold,
                                color = white.copy(alpha = 0.94f),
                                maxLines = 2,
                                lineHeight = (lyricCurrentSize.value * 1.32f).sp,
                                textAlign = lyricAlign,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (lyricPreview.next.isNotBlank()) {
                                ExText(
                                    text = lyricPreview.next,
                                    size = lyricNextSize,
                                    weight = FontWeight.Medium,
                                    color = white.copy(alpha = 0.56f),
                                    maxLines = 1,
                                    textAlign = lyricAlign,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        } else if (liveHere) {
                            // 实时识别字幕直接占据原「当前曲目」行，不另起识别面板；点按仍进歌词/字幕整页。
                            ExLiveCaptionText(
                                text = exLiveCaption(state.live),
                                size = 14.sp,
                                weight = FontWeight.SemiBold,
                                color = if (state.live.err) secondary else white.copy(alpha = 0.90f),
                                maxLines = 2,
                                lineHeight = 19.sp,
                                modifier = Modifier.fillMaxWidth(),
                                alignment = Alignment.TopStart,
                            )
                            val trackSub = listOf(rp.nowTitle, rp.nowSecondary)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                            if (trackSub.isNotBlank()) {
                                ExText(
                                    text = trackSub,
                                    size = 12.sp,
                                    weight = FontWeight.Medium,
                                    color = white.copy(alpha = 0.58f),
                                    maxLines = 1,
                                )
                            }
                        } else if (hasTrack) {
                            ExText(
                                text = rp.nowTitle,
                                size = 14.sp,
                                weight = FontWeight.SemiBold,
                                color = white.copy(alpha = 0.90f),
                                maxLines = 1,
                            )
                            if (rp.nowSecondary.isNotBlank()) {
                                ExText(
                                    text = rp.nowSecondary,
                                    size = 12.sp,
                                    weight = FontWeight.Medium,
                                    color = white.copy(alpha = 0.58f),
                                    maxLines = 1,
                                )
                            }
                        } else if (fallbackNow != null) {
                            ExText(
                                text = fallbackNow,
                                size = 14.sp,
                                weight = FontWeight.SemiBold,
                                color = white.copy(alpha = 0.90f),
                                maxLines = 1,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))

                // 与播客页同一根 8.4dp 无拇指细条；仅在拿到今日节目单的当前档时展示只读节目进度，
// 没有节目单时不画空轨道，避免被误读为卡在 0% 的播放进度。
                val hasProgramProgress = rp.scheduleCurrent.isNotBlank() || rp.scheduleProgress > 0f
                if (hasProgramProgress) {
                    AppleMusicThinSlider(
                        value = rp.scheduleProgress.coerceIn(0f, 1f),
                        onValueChange = {},
                        enabled = false,
                        activeColor = white.copy(alpha = 0.92f),
                        trackColor = white.copy(alpha = 0.26f),
                        motionOn = motionOn,
                        description = "节目进度",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(2.dp))
                } else {
                    Spacer(Modifier.height(4.dp))
                }

                // 左留空 / 居中音质 / 右 LIVE（与 SimpMusic 直播态的 TimesRow 一致）。
                Box(Modifier.fillMaxWidth().height(20.dp)) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExGlyph(ExGlyphKind.Headphones, Modifier, white.copy(alpha = 0.45f), 13.dp)
                        Spacer(Modifier.width(4.dp))
                        ExText(
                            qualityLine,
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = white.copy(alpha = 0.45f),
                            maxLines = 1,
                        )
                    }
                    ExText(
                        "LIVE",
                        size = 12.sp,
                        weight = FontWeight.Bold,
                        color = white.copy(alpha = 0.72f),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .semantics { contentDescription = if (rp.playing && rp.error == null) "正在直播" else "直播" },
                    )
                }

                if (rp.error != null) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().height(32.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExText(
                            text = "播放失败：${rp.error}",
                            size = 12.5.sp,
                            weight = FontWeight.Medium,
                            color = white.copy(alpha = 0.72f),
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(white.copy(alpha = 0.14f))
                                .exClick(onClick = { send(ExIntent.RetryRadioPlayback) }, pressScale = 0.94f)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .semantics { contentDescription = "重试直播" },
                        ) {
                            ExText("重试", size = 12.sp, weight = FontWeight.SemiBold, color = white)
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                // 播控：直播没有上一集 / 下一集，居中一枚播放大键（与播客页同尺寸）。
                Row(
                    modifier = Modifier.fillMaxWidth().height(68.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val playActive = rp.playing || rp.buffering
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .exClick(onClick = { send(ExIntent.ToggleRadioPlay) }, pressScale = 0.92f, highlight = 0.06f)
                            .semantics { contentDescription = if (playActive) "暂停直播" else "播放直播" },
                        contentAlignment = Alignment.Center,
                    ) {
                        // 点击起播 / 缓冲中立即切到暂停键并环绕等待弧，既能表达等待态，也可再点中断卡住的直播流。
                        ExSwapContent(target = playActive, contentAlignment = Alignment.Center) { active ->
                            MpIcon(
                                if (active) MpIconKind.Pause else MpIconKind.Play,
                                Modifier.size(50.dp),
                                white,
                            )
                        }
                        if (rp.buffering) {
                            ExPlaySpinnerRing(
                                active = true,
                                color = white,
                                modifier = Modifier.matchParentSize().padding(2.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // 停靠行：电台歌词 ·（睡眠定时 | 电台库）胶囊 · 分享。
                Row(
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppleMusicDockButton(
                        description = "电台歌词",
                        label = "歌词",
                        active = state.view == ExView.Transcript && state.trRadioLyrics,
                        onClick = { send(ExIntent.OpenRadioLyrics) },
                    ) { tint -> MpIcon(MpIconKind.List, Modifier.size(22.dp), tint) }

                    Row(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(CircleShape)
                            .background(white.copy(alpha = 0.12f)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppleMusicCapsuleSegment(
                            description = if (sleepOn) "关闭睡眠定时" else "睡眠定时",
                            label = sleepText,
                            onClick = { send(ExIntent.OpenRadioSleep) },
                        ) { tint ->
                            MpIcon(
                                MpIconKind.Sleep,
                                Modifier.size(19.dp),
                                if (sleepOn) white else tint,
                            )
                        }
                        AppleMusicCapsuleDivider()
                        AppleMusicCapsuleSegment(
                            description = "电台库",
                            label = "电台库",
                            onClick = { send(ExIntent.OpenRadioLibraryFromPlayer) },
                        ) { tint -> MpIcon(MpIconKind.Radio, Modifier.size(19.dp), tint) }
                    }

                    AppleMusicDockButton(
                        description = "分享电台",
                        label = "分享",
                        active = false,
                        onClick = { send(ExIntent.ShareStation) },
                    ) { tint -> MpIcon(MpIconKind.Share, Modifier.size(21.dp), tint) }
                }

                Spacer(Modifier.height(4.dp))

                val footerLines = listOfNotNull(scheduleLoadingLine, scheduleCurrentLine, scheduleFooterLine)
                if (footerLines.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        footerLines.forEach { line ->
                            ExText(
                                text = line,
                                size = 11.5.sp,
                                weight = FontWeight.Medium,
                                color = white.copy(alpha = 0.45f),
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

/** 电台页缓冲态的三点等待动画（复用主题加载点样式，避免静态假缓冲）。 */
@Composable
private fun StackedLoadingDots(tint: Color) {
    ExLoadingDots(tint = tint)
}

@Composable
private fun ExRadioPlayerBody(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val rp = state.radioPlayer ?: return
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val apple = LocalExApplePodcastStyle.current
    val air = rp.station
    val liveHere = state.live.on && state.live.here(rp.mediaId)
    val lyricPreview = rememberRadioLyricPreview(state)
    val lyricVisual = rememberRadioLyricVisual(state)
    val lyricCenter = lyricVisual.align == ExLyricAlign.Center
    val lyricCurrentSize = (17f * lyricVisual.currentScale.coerceIn(0.90f, 1.34f)).sp
    val lyricNextSize = (12.5f * lyricVisual.otherScale.coerceIn(0.84f, 1.12f)).sp
    val lyricAlign = if (lyricCenter) TextAlign.Center else TextAlign.Start
    val lyricCurrentColor = if (lyricVisual.gradient) p.primary else p.onSurface
    // 大封面：台方在播封面 → 按「艺人 + 歌名」在线匹配 → 台标 → 首字标渐变占位。
    val coverArt = rememberRadioNowArtwork(
        stationArtwork = rp.stationArtwork,
        coverUrl = rp.nowCoverUrl,
        title = rp.nowTitle,
        artist = rp.nowArtist,
    )
    if (apple) {
        ExRadioAppleBody(state, send, rp, coverArt, liveHere, contentPadding, modifier)
        return
    }
    Box(
        modifier
            .fillMaxSize()
            .then(if (apple) Modifier.testTag("ex-radio-apple") else Modifier)
    ) {
        if (apple) {
            ExApplePodcastBackdrop(modifier = Modifier.matchParentSize(), artwork = coverArt)
        } else {
            ExAmbient(ExAmbientMode.Page, Modifier.matchParentSize())
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 顶栏：收起 · 正在直播 / 台名 · 更多
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp).height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExIconButton(
                    icon = MpIconKind.ChevronDown,
                    contentDescription = "收起电台播放器",
                    onClick = { send(ExIntent.CloseRadioPlayer) },
                    size = 44.dp,
                    iconSize = 20.dp,
                    glass = false,
                    tint = p.onSurface,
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
                    size = 44.dp,
                    iconSize = 20.dp,
                    glass = false,
                    tint = p.onSurface,
                )
            }
            Spacer(Modifier.height(if (apple) 2.dp else 8.dp))
            // 大封面：台方在播封面 → 按「艺人 + 歌名」在线匹配 → 台标 → 首字标渐变占位。
            val artShape = if (apple) RectangleShape else RoundedCornerShape(30.dp)
            // 自研「连续实体」：与电台页焦点圆标（ex-radio-morph）共用同一 key，起播时圆标连续放大落位成头部封面。
            // Apple 样式用与播客播放页同款的全宽方形封面，因此不做圆标落位形变。
            val morphOn = !apple && LocalExpressiveMotion.current && state.motion
            Box(
                modifier = Modifier
                    .then(if (morphOn) Modifier.exEntityMorph("radio-${air.id}") else Modifier)
                    .testTag("ex-radio-player-cover")
                    .then(if (apple) Modifier.fillMaxWidth().aspectRatio(1f) else Modifier.size(232.dp))
                    .then(
                        if (apple) Modifier
                        else Modifier.shadow(26.dp, artShape, clip = false, spotColor = p.primary.copy(alpha = 0.30f))
                    )
                    .clip(artShape)
                    .background(Brush.linearGradient(listOf(p.surfaceTop, p.surfaceHigh))),
                contentAlignment = Alignment.Center,
            ) {
                if (coverArt != null) {
                    Image(
                        bitmap = coverArt,
                        contentDescription = "正在播放封面",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    ExText(
                        text = remember(air.name) { ExpressiveMapping.stationMonogram(air.name) },
                        size = 68.sp,
                        weight = FontWeight.ExtraBold,
                        color = p.onSurface,
                        letterSpacing = (-1.5).sp,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { contentDescription = air.name },
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter)) {
                // LIVE 状态行：圆点 + LIVE + 状态文字 + 播放中跳动条
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val buffering = rp.buffering && rp.error == null
                    val bufferPulse = if (buffering && exMicroMotionOn()) {
                        val transition = rememberInfiniteTransition(label = "radioBufferPulse")
                        transition.animateFloat(
                            initialValue = 0.30f,
                            targetValue = 1f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(Motion.DOT_LOOP, easing = Motion.Breathe),
                                repeatMode = RepeatMode.Reverse,
                            ),
                            label = "radioBufferAlpha",
                        )
                    } else {
                        null
                    }
                    val liveDot by animateColorAsState(
                        targetValue = if (rp.playing && rp.error == null) p.primary else p.onSurfaceFaint,
                        animationSpec = if (LocalExpressiveMotion.current) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
                        label = "radioLiveDot",
                    )
                    Box(
                        Modifier.size(7.dp)
                            .graphicsLayer { alpha = bufferPulse?.value ?: 1f }
                            .clip(CircleShape)
                            .background(liveDot)
                    )
                    ExText("LIVE", size = 11.5.sp, weight = FontWeight.Bold, letterSpacing = 0.8.sp)
                    ExStateText(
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
                    size = 25.sp,
                    weight = FontWeight.Bold,
                    lineHeight = 31.sp,
                    letterSpacing = (-0.2).sp,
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

            // 实时识别直接显示在原界面字幕位，不再另起识别区；已有官方歌词时让位给歌词预览。
            if (state.live.on && state.live.here(rp.mediaId) && lyricPreview == null) {
                ExLiveCaptionText(
                    text = exLiveCaption(state.live),
                    size = 14.5.sp,
                    weight = FontWeight.SemiBold,
                    color = if (state.live.err) p.onSurfaceVariant else p.primary,
                    maxLines = 2,
                    lineHeight = 20.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 12.dp),
                    alignment = Alignment.TopStart,
                )
            }

            // 正在播放：台方 / ICY 元数据（曲目 · 艺人 · 专辑）
            if (rp.nowTitle.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ExPageGutter, vertical = 10.dp)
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

            // 官方歌词预览：与播客播放页一致显示当前句 + 下一句，点按进入歌词整页。
            if (lyricPreview != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ExPageGutter)
                        .padding(top = 8.dp, bottom = 4.dp)
                        .exClick(
                            onClick = { send(ExIntent.OpenRadioLyrics) },
                            pressScale = 0.99f,
                            highlight = 0f,
                        )
                        .testTag("ex-radio-player-lyric-preview")
                        .semantics {
                            contentDescription = "电台歌词 ${lyricPreview.current}"
                        },
                ) {
                    ExText(
                        text = "歌词",
                        size = 11.5.sp,
                        weight = FontWeight.Bold,
                        color = p.primary,
                        letterSpacing = 0.4.sp,
                    )
                    Spacer(Modifier.height(5.dp))
                    ExText(
                        text = lyricPreview.current,
                        size = lyricCurrentSize,
                        weight = FontWeight.Bold,
                        color = lyricCurrentColor,
                        lineHeight = (lyricCurrentSize.value * 1.30f).sp,
                        maxLines = 3,
                        textAlign = lyricAlign,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (lyricPreview.next.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        ExText(
                            text = lyricPreview.next,
                            size = lyricNextSize,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 2,
                            lineHeight = (lyricNextSize.value * 1.40f).sp,
                            textAlign = lyricAlign,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // 节目单摘要：正在播出 + 剩余分钟 + 接下来；或即将播出；或加载中
            when {
                rp.scheduleCurrent.isNotBlank() -> Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 8.dp),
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
                    modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 8.dp),
                )
                rp.scheduleLoading -> ExThinkingText(
                    text = "正在获取今天节目单…",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    maxLines = 1,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 8.dp),
                )
            }

            // 播放失败：错误原因（截断）+ 重试
            val err = rp.error
            if (err != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ExPageGutter)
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
            val colorSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
            val favContainer by animateColorAsState(
                targetValue = if (apple) Color.Transparent else if (air.isFavorite) p.primary else p.surfaceHigh,
                animationSpec = colorSpec,
                label = "radioFavContainer",
            )
            val favTint by animateColorAsState(
                targetValue = if (apple) p.onSurface else if (air.isFavorite) p.onPrimary else p.onSurface,
                animationSpec = colorSpec,
                label = "radioFavTint",
            )
            val sleepContainer by animateColorAsState(
                targetValue = if (apple) Color.Transparent else if (state.sleepKey != "off") p.primary else p.surfaceHigh,
                animationSpec = colorSpec,
                label = "radioSleepContainer",
            )
            val sleepTint by animateColorAsState(
                targetValue = if (apple) p.onSurface else if (state.sleepKey != "off") p.onPrimary else p.onSurface,
                animationSpec = colorSpec,
                label = "radioSleepTint",
            )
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
                    container = favContainer,
                    tint = favTint,
                )
                RadioPlayButton(
                    playing = rp.playing,
                    buffering = rp.buffering,
                    apple = apple,
                    onClick = { send(ExIntent.ToggleRadioPlay) },
                )
                ExIconButton(
                    icon = MpIconKind.Sleep,
                    contentDescription = "睡眠定时",
                    onClick = { send(ExIntent.OpenRadioSleep) },
                    size = 48.dp,
                    iconSize = 22.dp,
                    glass = false,
                    container = sleepContainer,
                    tint = sleepTint,
                )
            }

            // 快捷胶囊：睡眠（带所选时长）· 歌词 · 电台库 · 分享
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .exHScrollFade()
                    .padding(horizontal = 15.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                        leading = {
                            MpIcon(icon, Modifier.size(15.dp), if (selected) p.onPrimary else p.onSurfaceVariant)
                        },
                    )
                }
            }
            Spacer(Modifier.height(26.dp))
        }
    }
}

/** 电台播放页主播放键（80dp 主色圆键；Apple 样式下为白色大播键；带「暂停直播 / 播放直播」无障碍描述）。 */
@Composable
private fun RadioPlayButton(playing: Boolean, apple: Boolean, buffering: Boolean = false, onClick: () -> Unit) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val active = playing || buffering
    val glyphTint = if (apple) p.onSurface else p.onPrimary
    Box(
        modifier = Modifier
            .size(80.dp)
            .clip(CircleShape)
            .background(if (apple) Color.Transparent else p.primary)
            .exClick(onClick = onClick, pressScale = 0.94f, highlight = 0f)
            .semantics { contentDescription = if (active) "暂停直播" else "播放直播" },
        contentAlignment = Alignment.Center,
    ) {
        if (motionOn) {
            AnimatedContent(
                targetState = active,
                transitionSpec = {
                    fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) togetherWith
                        fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                },
                label = "radioPlayGlyph",
            ) { isPlaying ->
                MpIcon(
                    if (isPlaying) MpIconKind.Pause else MpIconKind.Play,
                    Modifier.size(if (apple) 52.dp else 32.dp),
                    glyphTint,
                )
            }
        } else {
            MpIcon(
                if (active) MpIconKind.Pause else MpIconKind.Play,
                Modifier.size(if (apple) 52.dp else 32.dp),
                glyphTint,
            )
        }
        if (buffering) {
            ExPlaySpinnerRing(
                active = true,
                color = glyphTint,
                modifier = Modifier.matchParentSize().padding(if (apple) 2.dp else 6.dp),
                strokeWidth = 2.dp,
            )
        }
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
    val p = exPalette()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = title,
            size = 18.sp,
            weight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = closeDescription,
            onClick = onClose,
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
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
    val motionOn = LocalExpressiveMotion.current
    val labelTint by animateColorAsState(
        targetValue = if (selected) p.primary else p.onSurface,
        animationSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
        label = "radioSheetLabel",
    )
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
            color = labelTint,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (value.isNotBlank()) {
            ExText(text = value, size = 12.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, maxLines = 1)
        }
        AnimatedVisibility(
            visible = selected,
            enter = if (motionOn) {
                fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
                    scaleIn(tween(Motion.CONTROL, easing = Motion.Decel), initialScale = 0.7f)
            } else {
                EnterTransition.None
            },
            exit = if (motionOn) {
                fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                    scaleOut(tween(Motion.EXIT, easing = Motion.Accel), targetScale = 0.7f)
            } else {
                ExitTransition.None
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(8.dp))
                MpIcon(MpIconKind.Check, Modifier.size(16.dp), p.primary)
            }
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
                label = when {
                    liveHere && state.live.err -> "关闭实时识别"
                    liveHere -> "停止实时识别"
                    else -> "实时识别"
                },
                selected = liveHere,
                value = if (liveHere) "停止" else "",
            ) {
                send(ExIntent.LiveToggle)
                send(ExIntent.CloseSheet)
            }
        }
        if (liveHere && !state.live.err) {
            RadioSheetRow(label = "复制识别文本", value = if (state.live.lines.isEmpty()) "暂无" else "${state.live.lines.size} 行") {
                send(ExIntent.LiveCopy)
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
 * 旧底部浮层入口的歌词正文（测试 / 预览直接渲染 ExSheet.RadioLyrics 时使用）：
 * 与正式整页共用 [ExRadioLyricsTranscript]（复用播客文字稿版式），不再维护第二套歌词 UI。
 */
@Composable
internal fun RadioLyricsSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    ExRadioLyricsTranscript(
        state = state,
        send = send,
        bass = null,
        modifier = Modifier.fillMaxWidth().height(600.dp),
        sheetMode = true,
    )
}
