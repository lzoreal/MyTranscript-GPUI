package com.myt.cover.theme.expressive

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/**
 * 正在播放：四套样式（表现力 / 经典 / 圆封面 / 沉浸）。
 * 四套共用同一份状态与意图（[ExUiState] / [ExIntent]），只是版式与材质不同，
 * 便于迁移后由设置里的「播放页样式」自由切换而不复制业务逻辑。
 */
@Composable
fun ExPlayerView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val ep = state.nowPlaying ?: return
    when (state.playerStyle) {
        ExPlayerStyle.Expressive -> ExPlayerExpressive(state, ep, send, contentPadding, modifier)
        ExPlayerStyle.Classic -> ExPlayerClassic(state, ep, send, contentPadding, modifier)
        ExPlayerStyle.Circle -> ExPlayerCircle(state, ep, send, contentPadding, modifier)
        ExPlayerStyle.Immersive -> ExPlayerImmersive(state, ep, send, contentPadding, modifier)
    }
}

/* ------------------------------------------------------------------ 共用块 */

@Composable
private fun PlayerTopBar(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    plain: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val ep = state.nowPlaying ?: return
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp).height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExIconButton(
            icon = MpIconKind.ChevronDown,
            contentDescription = "收起播放页",
            onClick = { send(ExIntent.Back) },
            size = 40.dp,
            iconSize = 21.dp,
            glass = false,
            tint = p.onSurface,
        )
        if (!plain) {
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExText("正在播放", size = 10.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant, letterSpacing = 0.8.sp)
                ExText(ep.show.name, size = 12.5.sp, weight = FontWeight.SemiBold, maxLines = 1)
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        // 实时识别入口（对齐经典播放页「更多工具」里的实时识别行）：模块关闭时不渲染；识别中主色高亮。
        if (state.live.moduleOn) {
            val liveHere = state.live.here(ep.id)
            ExIconButton(
                icon = MpIconKind.Mic,
                contentDescription = if (liveHere) "停止实时识别" else "实时识别",
                onClick = { send(ExIntent.LiveToggle) },
                size = 40.dp,
                iconSize = 19.dp,
                glass = false,
                tint = if (liveHere) p.primary else p.onSurfaceVariant,
            )
            Spacer(Modifier.width(6.dp))
        }
        ExIconButton(
            icon = MpIconKind.QueueAdd,
            contentDescription = "播放队列",
            onClick = { send(ExIntent.OpenQueue) },
            size = 40.dp,
            iconSize = 21.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))
        ExIconButton(
            icon = MpIconKind.Info,
            contentDescription = "单集详情",
            onClick = { send(ExIntent.OpenEpisodeDetail(ep.id)) },
            size = 40.dp,
            iconSize = 19.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
        if (!plain) {
            Spacer(Modifier.width(6.dp))
            ExGlyphButton(
                glyph = ExGlyphKind.Captions,
                contentDescription = "字幕与文字稿",
                onClick = { send(ExIntent.OpenTranscript) },
                size = 40.dp,
                iconSize = 21.dp,
                glass = false,
                tint = p.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ExPlayButton(
    size: Dp,
    container: Color,
    content: Color,
    playing: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(container)
            .exClick(onClick = onClick, pressScale = 0.94f, highlight = 0f),
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(
            kind = if (playing) MpIconKind.Pause else MpIconKind.Play,
            modifier = Modifier.size(size * 0.42f),
            tint = content,
        )
    }
}

@Composable
private fun ExTransportTap(
    icon: MpIconKind,
    description: String,
    size: Dp,
    iconSize: Dp,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .exClick(onClick = onClick, pressScale = 0.92f, highlight = 0.05f)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(icon, Modifier.size(iconSize), tint)
    }
}

@Composable
private fun ExTransportTapGlyph(
    glyph: ExGlyphKind,
    description: String,
    size: Dp,
    iconSize: Dp,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .exClick(onClick = onClick, pressScale = 0.92f, highlight = 0.05f)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        ExGlyph(glyph, Modifier, tint, iconSize)
    }
}

/** 进度 + 时间：表现力/经典/圆封面用「已播 / -剩余」，沉浸用「已播 / 总时长」。 */
@Composable
private fun PlayerProgress(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 4.dp,
    fill: Color = exPalette().primary,
    track: Color = exPalette().onSurface.copy(alpha = 0.14f),
    thumb: Color? = fill,
    showTotal: Boolean = false,
) {
    val p = exPalette()
    Column(modifier.fillMaxWidth()) {
        ExSeekBar(
            progress = state.progress,
            onSeek = { f -> send(ExIntent.Seek((state.durationMs * f).toLong())) },
            trackHeight = trackHeight,
            fill = fill,
            track = track,
            thumb = thumb,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ExText(ExFormat.clock(state.positionMs), size = 12.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
            ExText(
                text = if (showTotal) ExFormat.clock(state.durationMs) else "-" + ExFormat.clock(state.remainingMs),
                size = 12.sp,
                weight = FontWeight.SemiBold,
                color = if (showTotal) p.onSurface else p.onSurfaceVariant,
            )
        }
    }
}

/** 章节：横向胶囊，当前章节高亮，点按跳转。 */
@Composable
private fun PlayerChapters(state: ExUiState, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val chapters = state.chapters
    if (chapters.isEmpty()) return
    val active = chapters.indexOfLast { it.startSec * 1000L <= state.positionMs }
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        chapters.forEachIndexed { i, c ->
            ExChip(
                text = "${ExFormat.chapterClock(c.startSec)}  ${c.title}",
                selected = i == active,
                onClick = { send(ExIntent.Seek(c.startSec * 1000L)) },
                height = 32.dp,
                horizontalPadding = 12.dp,
            )
        }
    }
}

@Composable
private fun FootAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    selected: Boolean = false,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .exClick(onClick = onClick, pressScale = 0.95f, highlight = 0.05f)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (leading != null) leading()
        ExText(
            text = text,
            color = if (selected) p.primary else p.onSurface,
            size = 12.5.sp,
            weight = FontWeight.SemiBold,
        )
    }
}

/** 页脚快捷操作：倍速 / 睡眠定时 / 下载（沉浸样式多一个「文字稿」入口）。 */
@Composable
private fun FootRow(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    includeTranscript: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val ep = state.nowPlaying ?: return
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = if (includeTranscript) 18.dp else 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (includeTranscript) {
            FootAction(
                text = "文字稿",
                onClick = { send(ExIntent.OpenTranscript) },
                leading = { ExGlyph(ExGlyphKind.Captions, Modifier, p.onSurfaceVariant, 17.dp) },
            )
        }
        FootAction(
            text = "倍速 ${ExFormat.speedLabel(state.speed)}",
            onClick = { send(ExIntent.CycleSpeed) },
        )
        FootAction(
            text = state.sleepLabel ?: "睡眠定时",
            selected = state.sleepLabel != null,
            onClick = { send(ExIntent.ToggleSleepTimer) },
        )
        FootAction(
            text = if (state.bilingual) "译文" else "仅英文",
            selected = state.bilingual,
            onClick = { send(ExIntent.SetBilingual(!state.bilingual)) },
        )
        FootAction(
            text = if (ep.isDownloaded) "已下载" else "下载",
            selected = ep.isDownloaded,
            onClick = { send(ExIntent.ToggleDownload) },
        )
        FootAction(
            text = "分享",
            onClick = { send(ExIntent.ShareEpisode(ep.id)) },
        )
    }
}

@Composable
private fun HeartButton(liked: Boolean, send: (ExIntent) -> Unit, size: Dp = 44.dp, iconSize: Dp = 20.dp, glass: Boolean = true) {
    val p = exPalette()
    ExGlyphButton(
        glyph = if (liked) ExGlyphKind.HeartFilled else ExGlyphKind.Heart,
        contentDescription = if (liked) "取消喜欢" else "喜欢",
        onClick = { send(ExIntent.ToggleLiked) },
        size = size,
        iconSize = iconSize,
        glass = glass,
        tint = if (liked) p.primary else p.onSurface,
    )
}

/** 五键播控（经典 / 圆封面 / 沉浸）：上一集 · 后退 15 秒 · 播放 · 前进 30 秒 · 下一集。 */
@Composable
private fun FiveKeyTransport(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
    tapSize: Dp = 50.dp,
    iconSize: Dp = 25.dp,
    playSize: Dp = 68.dp,
    playContainer: Color = exPalette().primary,
    playContent: Color = exPalette().onPrimary,
    tint: Color = exPalette().onSurface,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExTransportTap(MpIconKind.SkipPrev, "上一集", tapSize, iconSize, tint) { send(ExIntent.PrevEpisode) }
        ExTransportTap(MpIconKind.Back15, "后退 15 秒", tapSize, iconSize, tint) { send(ExIntent.SkipBy(-15)) }
        ExPlayButton(playSize, playContainer, playContent, state.isPlaying) { send(ExIntent.TogglePlay) }
        ExTransportTapGlyph(ExGlyphKind.Fwd30, "前进 30 秒", tapSize, iconSize, tint) { send(ExIntent.SkipBy(30)) }
        ExTransportTap(MpIconKind.SkipNext, "下一集", tapSize, iconSize, tint) { send(ExIntent.NextEpisode) }
    }
}

/* ------------------------------------------------------------------ 表现力 */

@Composable
private fun ExPlayerExpressive(
    state: ExUiState,
    ep: ExEpisode,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val epTitle = ep.episode.title
    val showLine = listOf(ep.show.name, ep.numberLabel).filter { it.isNotEmpty() }.joinToString(" · ")
    BoxWithConstraints(modifier.fillMaxSize()) {
        ExAmbient(ExAmbientMode.Page, Modifier.matchParentSize())
        // 短屏（360×640dp 一类）按高度收缩封面，保证标题/芯片/进度/主播放键首屏可见。
        val artSize = minOf(maxWidth - 32.dp, maxHeight * 0.34f)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlayerTopBar(state, send)
            Spacer(Modifier.height(6.dp))
            val artShape = RoundedCornerShape(28.dp)
            ExCover(
                show = ep.show,
                shape = artShape,
                monoSize = 44.sp,
                modifier = Modifier
                    .size(artSize)
                    .shadow(26.dp, artShape, clip = false, spotColor = p.primary.copy(alpha = 0.30f)),
            )
            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        ExText(
                            text = epTitle,
                            size = 22.sp,
                            weight = FontWeight.ExtraBold,
                            maxLines = 2,
                            lineHeight = 27.sp,
                            letterSpacing = (-0.3).sp,
                        )
                        Spacer(Modifier.height(4.dp))
                        ExText(showLine, size = 13.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(10.dp))
                    HeartButton(state.liked, send)
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExChip(
                        text = if (state.liked) "已喜欢" else "喜欢",
                        selected = state.liked,
                        onClick = { send(ExIntent.ToggleLiked) },
                        leading = {
                            ExGlyph(
                                if (state.liked) ExGlyphKind.HeartFilled else ExGlyphKind.Heart,
                                Modifier,
                                if (state.liked) p.onPrimary else p.onSurface,
                                15.dp,
                            )
                        },
                    )
                    ExChip(
                        text = "倍速 ${ExFormat.speedLabel(state.speed)}",
                        onClick = { send(ExIntent.CycleSpeed) },
                    )
                    ExChip(
                        text = state.sleepLabel ?: "睡眠定时",
                        selected = state.sleepLabel != null,
                        onClick = { send(ExIntent.ToggleSleepTimer) },
                    )
                    ExChip(
                        text = if (state.bilingual) "译文" else "仅英文",
                        selected = state.bilingual,
                        onClick = { send(ExIntent.SetBilingual(!state.bilingual)) },
                    )
                    ExChip(
                        text = if (ep.isDownloaded) "已下载" else "下载",
                        selected = ep.isDownloaded,
                        onClick = { send(ExIntent.ToggleDownload) },
                        leading = {
                            MpIcon(
                                MpIconKind.Download,
                                Modifier.size(15.dp),
                                if (ep.isDownloaded) p.onPrimary else p.onSurface,
                            )
                        },
                    )
                }
                Spacer(Modifier.height(14.dp))
                PlayerChapters(state, send)
                Spacer(Modifier.height(12.dp))
                PlayerProgress(state, send)
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExTransportTap(MpIconKind.Back15, "后退 15 秒", 58.dp, 30.dp, p.onSurface) { send(ExIntent.SkipBy(-15)) }
                    Spacer(Modifier.width(38.dp))
                    ExPlayButton(80.dp, p.primary, p.onPrimary, state.isPlaying) { send(ExIntent.TogglePlay) }
                    Spacer(Modifier.width(38.dp))
                    ExTransportTapGlyph(ExGlyphKind.Fwd30, "前进 30 秒", 58.dp, 30.dp, p.onSurface) { send(ExIntent.SkipBy(30)) }
                }
                Spacer(Modifier.height(8.dp))
                FootRow(state, send, includeTranscript = false)
                Spacer(Modifier.height(6.dp))
                ExPlayerLiveSection(state, send, ep.id, Modifier.padding(horizontal = 2.dp).padding(bottom = 4.dp))
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

/* ------------------------------------------------------------------ 经典 */

@Composable
private fun ExPlayerClassic(
    state: ExUiState,
    ep: ExEpisode,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val showLine = listOf(ep.show.name, ep.numberLabel).filter { it.isNotEmpty() }.joinToString(" · ")
    Box(modifier.fillMaxSize()) {
        ExAmbient(ExAmbientMode.Page, Modifier.matchParentSize())
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlayerTopBar(state, send)
            Spacer(Modifier.height(18.dp))
            val artShape = RoundedCornerShape(22.dp)
            ExCover(
                show = ep.show,
                shape = artShape,
                monoSize = 36.sp,
                modifier = Modifier
                    .size(248.dp)
                    .shadow(20.dp, artShape, clip = false, spotColor = p.primary.copy(alpha = 0.26f)),
            )
            Spacer(Modifier.height(26.dp))
            Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 38.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ExText(
                        text = ep.episode.title,
                        size = 20.sp,
                        weight = FontWeight.Bold,
                        maxLines = 2,
                        lineHeight = 25.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    ExText(showLine, size = 12.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                Box(Modifier.align(Alignment.TopEnd)) { HeartButton(state.liked, send, size = 40.dp, iconSize = 19.dp) }
            }
            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                PlayerProgress(state, send)
                Spacer(Modifier.height(12.dp))
                FiveKeyTransport(state, send)
                Spacer(Modifier.height(14.dp))
                FootRow(state, send, includeTranscript = false)
                Spacer(Modifier.height(6.dp))
                ExPlayerLiveSection(state, send, ep.id, Modifier.padding(horizontal = 2.dp).padding(bottom = 4.dp))
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

/* ------------------------------------------------------------------ 圆封面 */

@Composable
private fun ExPlayerCircle(
    state: ExUiState,
    ep: ExEpisode,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val motion = LocalExpressiveMotion.current
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(state.isPlaying, motion) {
        if (!motion) {
            rotation.snapTo(0f)
            return@LaunchedEffect
        }
        if (!state.isPlaying) return@LaunchedEffect
        while (true) {
            rotation.animateTo(rotation.value + 360f, tween(48000, easing = LinearEasing))
        }
    }
    val showLine = listOf(ep.show.name, ep.numberLabel).filter { it.isNotEmpty() }.joinToString(" · ")
    Box(modifier.fillMaxSize()) {
        ExAmbient(ExAmbientMode.Page, Modifier.matchParentSize())
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlayerTopBar(state, send)
            Spacer(Modifier.height(14.dp))
            Box(Modifier.size(300.dp).shadow(24.dp, CircleShape, clip = false, spotColor = p.primary.copy(alpha = 0.30f))) {
                ExCover(
                    show = ep.show,
                    shape = CircleShape,
                    monoSize = 42.sp,
                    modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation.value },
                )
                // 中心轴孔：小号深色渐变点 + 内高光
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(p.surfaceTop.copy(alpha = 0.92f), p.surface.copy(alpha = 0.96f))
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(6.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 38.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ExText(
                        text = ep.episode.title,
                        size = 20.sp,
                        weight = FontWeight.Bold,
                        maxLines = 2,
                        lineHeight = 25.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    ExText(showLine, size = 12.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                Box(Modifier.align(Alignment.TopEnd)) { HeartButton(state.liked, send, size = 40.dp, iconSize = 19.dp) }
            }
            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                PlayerProgress(state, send)
                Spacer(Modifier.height(12.dp))
                FiveKeyTransport(state, send)
                Spacer(Modifier.height(12.dp))
                FootRow(state, send, includeTranscript = false)
                Spacer(Modifier.height(6.dp))
                ExPlayerLiveSection(state, send, ep.id, Modifier.padding(horizontal = 2.dp).padding(bottom = 4.dp))
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

/* ------------------------------------------------------------------ 沉浸 */

@Composable
private fun ExPlayerImmersive(
    state: ExUiState,
    ep: ExEpisode,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val showLine = listOf(ep.show.name, ep.numberLabel).filter { it.isNotEmpty() }.joinToString(" · ")
    Box(modifier.fillMaxSize().background(p.surface)) {
        // 整屏封面色：放大封面 + 72dp 模糊（Android 12+ 真实高斯模糊；更低版本降透明度退成暗纹）。
        val blurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        ExCover(
            show = ep.show,
            shape = RectangleShape,
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = 1.5f
                    scaleY = 1.5f
                    alpha = if (blurSupported) 0.88f else 0.34f
                }
                .then(if (blurSupported) Modifier.blur(72.dp, BlurredEdgeTreatment.Unbounded) else Modifier),
        )
        val scrim = if (state.dark) {
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.30f),
                0.42f to p.surface.copy(alpha = 0.58f),
                1f to p.surface,
            )
        } else {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.16f),
                0.42f to p.surface.copy(alpha = 0.74f),
                1f to p.surface,
            )
        }
        Box(Modifier.matchParentSize().background(scrim))

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlayerTopBar(state, send, plain = true)
            Spacer(Modifier.height(14.dp))
            val artShape = RoundedCornerShape(14.dp)
            ExCover(
                show = ep.show,
                shape = artShape,
                monoSize = 40.sp,
                modifier = Modifier
                    .size(304.dp)
                    .shadow(30.dp, artShape, clip = false, spotColor = Color.Black.copy(alpha = 0.5f)),
            )
            Spacer(Modifier.height(26.dp))
            ExText(
                text = ep.episode.title,
                size = 22.sp,
                weight = FontWeight.ExtraBold,
                maxLines = 2,
                lineHeight = 27.sp,
                letterSpacing = (-0.3).sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
            )
            Spacer(Modifier.height(6.dp))
            ExText(
                text = showLine,
                size = 13.5.sp,
                weight = FontWeight.SemiBold,
                color = p.primary,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
            )
            Spacer(Modifier.height(20.dp))
            Column(Modifier.fillMaxWidth().padding(horizontal = 26.dp)) {
                PlayerProgress(
                    state = state,
                    send = send,
                    trackHeight = 3.dp,
                    fill = p.onSurface,
                    track = p.onSurface.copy(alpha = 0.20f),
                    thumb = null,
                    showTotal = true,
                )
                Spacer(Modifier.height(8.dp))
                FiveKeyTransport(
                    state = state,
                    send = send,
                    tapSize = 52.dp,
                    iconSize = 26.dp,
                    playSize = 84.dp,
                    playContainer = p.onSurface,
                    playContent = p.surface,
                    tint = p.onSurface,
                )
                Spacer(Modifier.height(14.dp))
                FootRow(state, send, includeTranscript = true)
                Spacer(Modifier.height(6.dp))
                ExPlayerLiveSection(state, send, ep.id, Modifier.padding(horizontal = 2.dp).padding(bottom = 4.dp))
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}