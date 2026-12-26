package com.myt.cover.theme.expressive

import android.content.Context
import android.media.AudioManager
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Apple Music 风播放页（对齐 SimpMusic v2.9.0 的 Apple Music 播放样式）：
 * 全宽方形封面从上缘融入整屏模糊封面色；标题行右侧 + / ★ / ⋮；
 * 歌词（或等待圆点）贴进度条；细进度条下居中音质行；三键播控；系统媒体音量条；
 * 底部歌词 /（输出·一起听·评论等效入口）/ 队列停靠行。
 *
 * 只使用主题既有状态与意图，不新增业务逻辑。
 */
@Composable
internal fun ExPlayerAppleMusic(
    state: ExUiState,
    ep: ExEpisode,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val white = Color.White
    val secondary = Color.White.copy(alpha = 0.68f)
    val showLine = listOf(ep.show.name, ep.numberLabel).filter { it.isNotEmpty() }.joinToString(" · ")
    val transcript = state.nowPlaying?.transcript.orEmpty()
    val currentLine = transcript.lastOrNull { it.startMs <= state.positionMs }?.en
    val qualityLine = listOfNotNull(ep.numberLabel.takeIf { it.isNotBlank() }, "音频").joinToString(" · ")
    val blurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(Color(0xFF090A0C)),
    ) {
        val topInset = contentPadding.calculateTopPadding()
        val bottomInset = contentPadding.calculateBottomPadding()
        // 与 SimpMusic 同构：封面贴合状态栏下、上限 62% 高；控件组锚定屏幕底部叠在封面渐隐区上，
        // 因此小屏（如 360×640dp）也能一眼看到完整播控与底部停靠行，而不是把底栏挤出屏幕。
        val artSide = minOf(maxWidth, (maxHeight - topInset) * 0.62f)

        // 整屏底层：放大后的同款封面做高斯模糊（Android 12+），低版本退成暗纹。
        ExCover(
            show = ep.show,
            shape = RectangleShape,
            monoSize = 46.sp,
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = 1.32f
                    scaleY = 1.32f
                    alpha = if (blurSupported) 0.86f else 0.34f
                }
                .then(if (blurSupported) Modifier.blur(74.dp, BlurredEdgeTreatment.Unbounded) else Modifier),
        )
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.26f),
                        0.28f to Color.Black.copy(alpha = 0.10f),
                        0.56f to Color.Black.copy(alpha = 0.52f),
                        0.78f to Color.Black.copy(alpha = 0.84f),
                        1f to Color.Black.copy(alpha = 0.95f),
                    )
                )
        )

        // 全宽方形封面：上缘压在状态栏下，下缘溶进模糊底色。
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = topInset)
                .fillMaxWidth()
                .height(artSide),
        ) {
            ExCover(
                show = ep.show,
                shape = RectangleShape,
                monoSize = 48.sp,
                modifier = Modifier
                    .fillMaxSize()
                    // 离屏层内用 DstIn 按 alpha 渐隐，封面下缘直接溶进底层模糊封面（无硬边接缝）。
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.46f to Color.Black,
                                1f to Color.Transparent,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            )
            // 左上收起键：落在封面里面，保持页面极简（无整条顶栏）。
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 8.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.24f))
                    .exClick(onClick = { send(ExIntent.Back) }, pressScale = 0.92f, highlight = 0.06f)
                    .semantics { contentDescription = "收起播放页" },
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(MpIconKind.ChevronDown, Modifier.size(22.dp), white)
            }
            // 实时识别入口（模块关闭不渲染；识别中高亮）。
            if (state.live.moduleOn) {
                val liveHere = state.live.here(ep.id)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 12.dp, top = 8.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.24f))
                        .exClick(onClick = { send(ExIntent.LiveToggle) }, pressScale = 0.92f, highlight = 0.06f)
                        .semantics { contentDescription = if (liveHere) "停止实时识别" else "实时识别" },
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(
                        MpIconKind.Mic,
                        Modifier.size(19.dp),
                        if (liveHere) white else white.copy(alpha = 0.78f),
                    )
                }
            }
        }

        // 控件组底部遮罩：让标题/歌词叠在封面下缘时仍清晰，同时抹平封面底边与模糊底的接缝。
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.66f)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.22f to Color(0xFF090A0C).copy(alpha = 0.52f),
                        0.48f to Color(0xFF090A0C).copy(alpha = 0.86f),
                        0.72f to Color(0xFF090A0C).copy(alpha = 0.94f),
                        1f to Color(0xFF090A0C).copy(alpha = 0.97f),
                    )
                )
        )

        // 控件组：锚定底部，叠在封面渐隐区上。
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = bottomInset + 4.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            ) {
                Spacer(Modifier.height(4.dp))

                // 标题行：左标题 + 节目名，右 + / ★ / ⋮。
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        ExText(
                            text = ep.episode.title,
                            size = 22.sp,
                            weight = FontWeight.Bold,
                            color = white,
                            maxLines = 2,
                            lineHeight = 27.sp,
                        )
                        Spacer(Modifier.height(2.dp))
                        ExText(
                            text = showLine,
                            size = 15.sp,
                            weight = FontWeight.Normal,
                            color = secondary,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppleMusicTap(
                            description = if (state.inQueue) "移出队列" else "加入队列",
                            size = 36.dp,
                            onClick = { send(ExIntent.ToggleQueue) },
                        ) { tint -> AppleMusicGlyph(AppleGlyph.PlusCircle, tint, 22.dp) }
                        AppleMusicTap(
                            description = if (state.liked) "取消喜欢" else "喜欢",
                            size = 36.dp,
                            onClick = { send(ExIntent.ToggleLiked) },
                        ) { tint ->
                            MpIcon(
                                if (state.liked) MpIconKind.StarFilled else MpIconKind.Star,
                                Modifier.size(21.dp),
                                tint,
                            )
                        }
                        AppleMusicTap(
                            description = "分享",
                            size = 36.dp,
                            onClick = { send(ExIntent.ShareEpisode(ep.id)) },
                        ) { tint -> AppleMusicGlyph(AppleGlyph.MoreVert, tint, 22.dp) }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 歌词条（无同步歌词时三颗等待圆点）+ 译文 / 仅英文快捷开关。
                Row(
                    Modifier.fillMaxWidth().height(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .exClick(
                                onClick = { send(ExIntent.OpenTranscript) },
                                pressScale = 0.99f,
                                highlight = 0f,
                            )
                            .semantics { contentDescription = "当前歌词" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (currentLine.isNullOrBlank()) {
                            AppleMusicDots(white.copy(alpha = 0.45f))
                        } else {
                            ExText(
                                text = currentLine,
                                size = 14.sp,
                                weight = FontWeight.SemiBold,
                                color = white.copy(alpha = 0.90f),
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .height(26.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .exClick(
                                onClick = { send(ExIntent.SetBilingual(!state.bilingual)) },
                                pressScale = 0.94f,
                                highlight = 0.05f,
                            )
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExText(
                            text = if (state.bilingual) "译文" else "仅英文",
                            size = 11.5.sp,
                            weight = FontWeight.SemiBold,
                            color = white.copy(alpha = 0.86f),
                            maxLines = 1,
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))

                ExSeekBar(
                    progress = state.progress,
                    onSeek = { f -> send(ExIntent.Seek((state.durationMs * f).toLong())) },
                    trackHeight = 4.dp,
                    fill = white,
                    track = Color.White.copy(alpha = 0.20f),
                    thumb = white,
                    thumbSize = 11.dp,
                    touchHeight = 24.dp,
                )
                Spacer(Modifier.height(2.dp))

                // 已播 / 居中音质行 / 剩余。
                Box(Modifier.fillMaxWidth().height(20.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ExText(
                            ExFormat.clock(state.positionMs),
                            size = 13.sp,
                            weight = FontWeight.Medium,
                            color = white.copy(alpha = 0.72f),
                            modifier = Modifier.weight(1f),
                        )
                        ExText(
                            "-" + ExFormat.clock(state.remainingMs),
                            size = 13.sp,
                            weight = FontWeight.Medium,
                            color = white.copy(alpha = 0.72f),
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f),
                        )
                    }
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
                }

                Spacer(Modifier.height(4.dp))

                // 三键播控：快退 15s · 播放/暂停 · 快进 30s（白色无容器，紧簇居中）。
                Row(
                    modifier = Modifier.fillMaxWidth().height(68.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppleMusicTap(
                        description = "后退 15 秒",
                        size = 52.dp,
                        onClick = { send(ExIntent.SkipBy(-15)) },
                    ) { tint -> AppleMusicGlyph(AppleGlyph.Rewind, tint, 34.dp) }
                    Spacer(Modifier.width(30.dp))
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .clip(CircleShape)
                            .exClick(onClick = { send(ExIntent.TogglePlay) }, pressScale = 0.92f, highlight = 0.06f)
                            .semantics { contentDescription = if (state.isPlaying) "暂停" else "播放" },
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(
                            if (state.isPlaying) MpIconKind.Pause else MpIconKind.Play,
                            Modifier.size(52.dp),
                            white,
                        )
                    }
                    Spacer(Modifier.width(30.dp))
                    AppleMusicTap(
                        description = "前进 30 秒",
                        size = 52.dp,
                        onClick = { send(ExIntent.SkipBy(30)) },
                    ) { tint -> AppleMusicGlyph(AppleGlyph.Forward, tint, 34.dp) }
                }

                Spacer(Modifier.height(2.dp))

                AppleMusicVolumeRow()

                Spacer(Modifier.height(10.dp))

                // 底部停靠行：歌词 ·（耳机 / 双人 / 评论）胶囊 · 队列。
                AppleMusicDockRow(state, ep, send)

                Spacer(Modifier.height(6.dp))

                ExPlayerLiveSection(
                    state = state,
                    send = send,
                    episodeId = ep.id,
                    modifier = Modifier.padding(bottom = 4.dp),
                )

                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

/* ------------------------------------------------------------------ 组件 */

private enum class AppleGlyph { PlusCircle, MoreVert, Rewind, Forward, Lyrics, People, Comment, Queue, VolumeLow, VolumeHigh }

@Composable
private fun AppleMusicGlyph(kind: AppleGlyph, tint: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension / 24f
        if (s <= 0f) return@Canvas
        val stroke = 1.8f
        val cap = StrokeCap.Round
        val join = StrokeJoin.Round
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float = stroke) {
            drawLine(tint, Offset(x1, y1), Offset(x2, y2), strokeWidth = w * s, cap = cap)
        }
        fun filled(path: Path) = drawPath(path, tint)
        fun stroked(path: Path) = drawPath(path, tint, style = Stroke(width = stroke * s, cap = cap, join = join))
        scale(s, s, pivot = Offset.Zero) {
            when (kind) {
                AppleGlyph.PlusCircle -> {
                    drawCircle(tint, radius = 8.4f, center = Offset(12f, 12f), style = Stroke(width = stroke))
                    drawLine(tint, Offset(12f, 8.2f), Offset(12f, 15.8f), strokeWidth = stroke, cap = cap)
                    drawLine(tint, Offset(8.2f, 12f), Offset(15.8f, 12f), strokeWidth = stroke, cap = cap)
                }
                AppleGlyph.MoreVert -> {
                    drawCircle(tint, 1.7f, Offset(12f, 6f))
                    drawCircle(tint, 1.7f, Offset(12f, 12f))
                    drawCircle(tint, 1.7f, Offset(12f, 18f))
                }
                AppleGlyph.Rewind -> {
                    filled(Path().apply { moveTo(11.5f, 5f); lineTo(3.5f, 12f); lineTo(11.5f, 19f); close() })
                    filled(Path().apply { moveTo(21f, 5f); lineTo(13f, 12f); lineTo(21f, 19f); close() })
                }
                AppleGlyph.Forward -> {
                    filled(Path().apply { moveTo(12.5f, 5f); lineTo(20.5f, 12f); lineTo(12.5f, 19f); close() })
                    filled(Path().apply { moveTo(3f, 5f); lineTo(11f, 12f); lineTo(3f, 19f); close() })
                }
                AppleGlyph.Lyrics -> {
                    drawRoundRect(
                        tint,
                        topLeft = Offset(2.5f, 4f),
                        size = Size(19f, 14f),
                        cornerRadius = CornerRadius(4f, 4f),
                        style = Stroke(width = stroke),
                    )
                    stroked(Path().apply { moveTo(7f, 18f); lineTo(5f, 21f); lineTo(11f, 18f) })
                    drawCircle(tint, 1.9f, Offset(14.5f, 14f))
                    drawLine(tint, Offset(16.2f, 14f), Offset(16.2f, 8f), strokeWidth = stroke, cap = cap)
                    drawLine(tint, Offset(16.2f, 8f), Offset(19f, 8.8f), strokeWidth = stroke, cap = cap)
                }
                AppleGlyph.People -> {
                    drawCircle(tint, 2.3f, Offset(8.5f, 8.2f), style = Stroke(width = stroke))
                    drawCircle(tint, 2.0f, Offset(16f, 9.4f), style = Stroke(width = stroke))
                    stroked(Path().apply { moveTo(3.6f, 19f); cubicTo(3.8f, 14.6f, 5.6f, 13.4f, 8.5f, 13.4f); cubicTo(11.4f, 13.4f, 13.2f, 14.6f, 13.4f, 19f) })
                    stroked(Path().apply { moveTo(13.6f, 14.4f); cubicTo(15f, 13.4f, 18.3f, 13.8f, 19.2f, 16f); lineTo(19.6f, 19f) })
                }
                AppleGlyph.Comment -> {
                    drawRoundRect(
                        tint,
                        topLeft = Offset(2.5f, 4f),
                        size = Size(19f, 14f),
                        cornerRadius = CornerRadius(4f, 4f),
                        style = Stroke(width = stroke),
                    )
                    stroked(Path().apply { moveTo(8f, 18f); lineTo(6f, 21f); lineTo(12f, 18f) })
                    line(7f, 9f, 17f, 9f, 1.6f)
                    line(7f, 13f, 14f, 13f, 1.6f)
                }
                AppleGlyph.Queue -> {
                    line(3f, 6f, 14f, 6f, 1.8f)
                    line(3f, 11.5f, 14f, 11.5f, 1.8f)
                    line(3f, 17f, 11f, 17f, 1.8f)
                    drawCircle(tint, 2.1f, Offset(18f, 15.8f))
                    drawLine(tint, Offset(19.9f, 15.8f), Offset(19.9f, 8.2f), strokeWidth = stroke, cap = cap)
                    drawLine(tint, Offset(19.9f, 8.2f), Offset(22f, 9f), strokeWidth = stroke, cap = cap)
                }
                AppleGlyph.VolumeLow, AppleGlyph.VolumeHigh -> {
                    filled(
                        Path().apply {
                            moveTo(2.5f, 9.2f); lineTo(6f, 9.2f); lineTo(10.5f, 5.5f)
                            lineTo(10.5f, 18.5f); lineTo(6f, 14.8f); lineTo(2.5f, 14.8f); close()
                        }
                    )
                    drawArc(
                        tint,
                        startAngle = -48f,
                        sweepAngle = 96f,
                        useCenter = false,
                        topLeft = Offset(8.3f, 7.6f),
                        size = Size(7.2f, 8.8f),
                        style = Stroke(width = stroke, cap = cap),
                    )
                    if (kind == AppleGlyph.VolumeHigh) {
                        drawArc(
                            tint,
                            startAngle = -50f,
                            sweepAngle = 100f,
                            useCenter = false,
                            topLeft = Offset(7.6f, 3.8f),
                            size = Size(12.4f, 16.4f),
                            style = Stroke(width = stroke, cap = cap),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppleMusicTap(
    description: String,
    size: Dp,
    onClick: () -> Unit,
    content: @Composable (Color) -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .exClick(onClick = onClick, pressScale = 0.90f, highlight = 0.06f)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        content(Color.White.copy(alpha = 0.90f))
    }
}

@Composable
private fun AppleMusicDots(tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(3) {
            Box(Modifier.size(4.5.dp).clip(CircleShape).background(tint))
        }
    }
}

/** 系统媒体音量条：直接读写 Android STREAM_MUSIC，与实体音量键 / 控制中心保持同一份音量。 */
@Composable
private fun AppleMusicVolumeRow(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val am = remember(context) {
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    var volume by remember(am) { mutableFloatStateOf(am?.mediaVolumeFraction() ?: 0f) }
    LaunchedEffect(am) {
        if (am == null) return@LaunchedEffect
        while (true) {
            volume = am.mediaVolumeFraction()
            delay(450)
        }
    }
    val current by rememberUpdatedState(volume)
    Row(modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        AppleMusicGlyph(AppleGlyph.VolumeLow, Color.White.copy(alpha = 0.62f), 18.dp)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).height(24.dp), contentAlignment = Alignment.Center) {
            ExSeekBar(
                progress = current,
                onSeek = { f ->
                    val next = f.coerceIn(0f, 1f)
                    volume = next
                    am?.setMediaVolumeFraction(next)
                },
                trackHeight = 4.dp,
                fill = Color.White,
                track = Color.White.copy(alpha = 0.24f),
                thumb = null,
                touchHeight = 24.dp,
                contentDescription = "媒体音量",
            )
        }
        Spacer(Modifier.width(12.dp))
        AppleMusicGlyph(AppleGlyph.VolumeHigh, Color.White.copy(alpha = 0.62f), 18.dp)
    }
}

/** 底部停靠行：歌词（文字稿）· 胶囊（倍速 / 单集详情 / 本集笔记）· 播放队列。 */
@Composable
private fun AppleMusicDockRow(
    state: ExUiState,
    ep: ExEpisode,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val white = Color.White
    Row(
        modifier = modifier.fillMaxWidth().height(44.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppleMusicDockButton(
            description = "字幕与文字稿",
            active = state.view == ExView.Transcript,
            onClick = { send(ExIntent.OpenTranscript) },
        ) { tint -> AppleMusicGlyph(AppleGlyph.Lyrics, tint, 22.dp) }

        Row(
            modifier = Modifier
                .height(40.dp)
                .clip(CircleShape)
                .background(white.copy(alpha = 0.12f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppleMusicCapsuleSegment(
                description = "播放速度 ${ExFormat.speedLabel(state.speed)}",
                onClick = { send(ExIntent.CycleSpeed) },
            ) { tint -> ExGlyph(ExGlyphKind.Headphones, Modifier, tint, 21.dp) }
            AppleMusicCapsuleDivider()
            AppleMusicCapsuleSegment(
                description = "单集详情",
                onClick = { send(ExIntent.OpenEpisodeDetail(ep.id)) },
            ) { tint -> AppleMusicGlyph(AppleGlyph.People, tint, 22.dp) }
            AppleMusicCapsuleDivider()
            AppleMusicCapsuleSegment(
                description = "本集笔记",
                onClick = { send(ExIntent.OpenNotesAt(ExNoteTab.Notes)) },
            ) { tint -> AppleMusicGlyph(AppleGlyph.Comment, tint, 22.dp) }
        }

        AppleMusicDockButton(
            description = "播放队列",
            active = state.sheet == ExSheet.Queue,
            onClick = { send(ExIntent.OpenQueue) },
        ) { tint -> AppleMusicGlyph(AppleGlyph.Queue, tint, 22.dp) }
    }
}

@Composable
private fun AppleMusicDockButton(
    description: String,
    active: Boolean,
    onClick: () -> Unit,
    content: @Composable (Color) -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (active) Color.White.copy(alpha = 0.16f) else Color.Transparent)
            .exClick(onClick = onClick, pressScale = 0.90f, highlight = 0.06f)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        content(Color.White.copy(alpha = if (active) 1f else 0.86f))
    }
}

@Composable
private fun AppleMusicCapsuleSegment(
    description: String,
    onClick: () -> Unit,
    content: @Composable (Color) -> Unit,
) {
    Box(
        modifier = Modifier
            .width(58.dp)
            .height(40.dp)
            .exClick(onClick = onClick, pressScale = 0.92f, highlight = 0.06f)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        content(Color.White.copy(alpha = 0.86f))
    }
}

@Composable
private fun AppleMusicCapsuleDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(40.dp)
            .background(Color.White.copy(alpha = 0.18f))
    )
}

/* ------------------------------------------------------------------ 系统音量 */

private fun AudioManager.mediaVolumeFraction(): Float {
    val max = getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val min = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        getStreamMinVolume(AudioManager.STREAM_MUSIC)
    } else {
        0
    }
    if (max <= min) return 0f
    return ((getStreamVolume(AudioManager.STREAM_MUSIC) - min).toFloat() / (max - min)).coerceIn(0f, 1f)
}

private fun AudioManager.setMediaVolumeFraction(fraction: Float) {
    val max = getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val min = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        getStreamMinVolume(AudioManager.STREAM_MUSIC)
    } else {
        0
    }
    if (max <= min) return
    val index = (min + (fraction.coerceIn(0f, 1f) * (max - min)).roundToInt()).coerceIn(min, max)
    runCatching { setStreamVolume(AudioManager.STREAM_MUSIC, index, 0) }
}