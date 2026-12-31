@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.myt.cover.theme.expressive

import com.myt.cover.feature.media.isMediaId
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.luminance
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.model.WordTime
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import kotlin.math.roundToInt

/**
 * Apple Music 风播放页（对齐 SimpMusic v2.9.0 的 Apple Music 播放样式）：
 * 状态栏后透出模糊封面色 + 与封面顶部亮度联动的暗洗；状态栏下居中 36×5 抓手；
 * 全宽方形封面上下缘都溶进背景；标题行右侧 + / ★ / ⋮；
 * 歌词（或等待圆点）贴 8.4dp 无拇指粗圆角进度条（按住膨胀 16.8dp）；细进度条下居中音质行；五键播控；
 * 底部歌词 /（倍速·详情·笔记）/ 队列停靠行。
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
    val visual = LocalExPlayerVisual.current
    // 前景色跟色板走：暗色主题是近白，亮色主题是近黑，所有 white.copy(alpha) 的层次自动随之翻转。
    val white = p.onSurface
    val musicMode = isMediaId(state.nowPlayingId)
    val secondary = p.onSurfaceVariant
    val showLine = listOf(ep.show.name, ep.numberLabel).filter { it.isNotEmpty() }.joinToString(" · ")
    val transcript = state.transcript
    val liveHere = state.live.here(ep.id)
    val current = transcript.lastOrNull { it.startMs <= state.positionMs }
    val qualityLine = listOfNotNull(ep.numberLabel.takeIf { it.isNotBlank() }, if (musicMode) "音乐" else "音频").joinToString(" · ")
    val chapters = state.chapters
    val activeChapter = activeChapterIndex(chapters, state.positionMs)
    val activeChapterTitle = chapters.getOrNull(activeChapter)?.title
    val nextChapter = chapters.getOrNull(activeChapter + 1)
    val chapterTicks = if (state.durationMs > 0L) {
        chapters.map { it.startSec * 1000f / state.durationMs.toFloat() }.filter { it > 0.001f && it < 0.999f }
    } else emptyList()
    val motionOn = LocalExpressiveMotion.current
    val artworkLoader = LocalExpressiveArtwork.current
    // 状态栏顶部暗洗强度跟封面顶部实际亮度走（亮封面加深、暗封面几乎不动），与 SimpMusic 的 mesh.topLuminance 同口径。
    val loadedLum by produceState<Float?>(initialValue = null, key1 = ep.show.id, key2 = ep.show.imageUrl) {
        val url = ep.show.imageUrl
        value = if (url.isBlank()) null else runCatching { artworkLoader.load(url) }.getOrNull()?.exTopLuminance()
    }
    val fallbackLum = remember(ep.show.id) {
        ((ep.show.c1Color.luminance() + ep.show.c2Color.luminance()) / 2f).coerceIn(0f, 1f)
    }
    val topLuminance = loadedLum ?: fallbackLum
    val customBackdrop = visual?.rendersBackdropLayer == true

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .then(if (customBackdrop) Modifier else Modifier.background(p.surface)),
    ) {
        val topInset = contentPadding.calculateTopPadding()
        val bottomInset = contentPadding.calculateBottomPadding()
        // 与 SimpMusic 同构：封面贴合状态栏下、上限 62% 高；控件组锚定屏幕底部叠在封面渐隐区上，
        // 因此小屏（如 360×640dp）也能一眼看到完整播控与底部停靠行，而不是把底栏挤出屏幕。
        val artSide = minOf(maxWidth, (maxHeight - topInset) * 0.62f)
        val coverShape = exPlayerCoverShape(visual, RectangleShape)

        // 整屏底层：放大后的同款封面做高斯模糊（Android 12+），低版本退成暗纹；顶部不预先压暗，
        // 由 ExAppleTopWash 按封面顶部亮度接管，保持状态栏通透。
        // 主题声明了 player_style.background=asset/cover_blur 时由 ExPlayerView 外层负责背景，这里不再盖住。
        if (!customBackdrop) {
            ExApplePodcastBackdrop(
                modifier = Modifier.matchParentSize(),
                show = ep.show,
                immersiveTop = true,
            )
        }
        ExAppleTopWash(
            topInset = topInset,
            luminance = topLuminance,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        // 全宽方形封面：上缘压在状态栏下，下缘溶进模糊底色；主题 cover 覆盖形状或隐藏。
        if (coverShape != null) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topInset)
                    .fillMaxWidth()
                    .height(artSide),
            ) {
                ExCoverStage(
                    state = state,
                    ep = ep,
                    shape = coverShape,
                    monoSize = 48.sp,
                    modifier = Modifier.fillMaxSize(),
                    // Apple 样式主封面下缘用 DstIn 渐隐，后排下一集封面会从渐隐区透出来变成「双封面叠影」。
                    showNextPeek = false,
                    coverModifier = { shown ->
                        Modifier
                            .fillMaxSize()
                            .exCoverMorph(shown.show)
                            // 与 SimpMusic 一致：上缘在状态栏高度内溶进模糊封面色，下缘再渐隐进控件区。
                            .exAppleCoverMask(
                                topFadeFraction = if (artSide > 0.dp) (topInset / artSide) else 0f,
                            )
                    },
                )
            }
        }
        // 顶部居中抓手（36×5）：点按 / 系统返回收起播放页。
        ExAppleGrabber(
            description = "收起播放页",
            onClick = { send(ExIntent.Back) },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = topInset),
        )
        // 左上返回箭头：给一个显式的收起入口，浅色封面上也能一眼看见（抓手仍是「收起」语义，这里单独叫「返回」）。
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = topInset)
                .size(40.dp)
                .clip(CircleShape)
                .background(p.surface.copy(alpha = 0.32f))
                .exClick(onClick = { send(ExIntent.Back) }, pressScale = 0.92f, highlight = 0.06f)
                .semantics { contentDescription = "返回" },
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(MpIconKind.ChevronDown, Modifier.size(22.dp), white)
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
                        0.22f to p.surface.copy(alpha = 0.52f),
                        0.48f to p.surface.copy(alpha = 0.86f),
                        0.72f to p.surface.copy(alpha = 0.94f),
                        1f to p.surface.copy(alpha = 0.97f),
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
                    .padding(horizontal = ExPageGutter),
            ) {
                Spacer(Modifier.height(4.dp))

                // 标题独占整行：动作键不再和标题抢宽度，长标题可完整折行显示；动作收在节目名右侧一行。
                ExText(
                    text = ep.episode.title,
                    size = 22.sp,
                    weight = FontWeight.Bold,
                    color = white,
                    maxLines = 2,
                    lineHeight = 27.sp,
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ExText(
                        text = showLine,
                        size = 15.sp,
                        weight = FontWeight.Normal,
                        color = secondary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // 实时识别入口（模块关闭不渲染；识别中高亮）——与 SimpMusic 一样收进标题行动作，不挡封面顶部。
                        if (state.live.moduleOn) {
                            val liveHere = state.live.here(ep.id)
                            val liveTint by animateColorAsState(
                                targetValue = if (liveHere) white else white.copy(alpha = 0.72f),
                                animationSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
                                label = "appleLiveTint",
                            )
                            AppleMusicTap(
                                description = if (liveHere) "停止实时识别" else "实时识别",
                                size = 48.dp,
                                tint = liveTint,
                                onClick = { send(ExIntent.LiveToggle) },
                            ) { tint -> MpIcon(MpIconKind.Mic, Modifier.size(19.dp), tint) }
                        }
                        AppleMusicTap(
                            description = if (state.inQueue) "移出队列" else "加入队列",
                            size = 48.dp,
                            onClick = { send(ExIntent.ToggleQueue) },
                        ) { tint -> AppleMusicGlyph(AppleGlyph.PlusCircle, tint, 22.dp) }
                        val starScale by animateFloatAsState(
                            targetValue = if (state.liked) 1.12f else 1f,
                            animationSpec = if (motionOn) Motion.Spring.Snappy else snap(),
                            label = "appleStarScale",
                        )
                        AppleMusicTap(
                            description = if (state.liked) "取消喜欢" else "喜欢",
                            size = 48.dp,
                            onClick = { send(ExIntent.ToggleLiked) },
                        ) { tint ->
                            MpIcon(
                                if (state.liked) MpIconKind.StarFilled else MpIconKind.Star,
                                Modifier.size(21.dp).graphicsLayer {
                                    scaleX = starScale
                                    scaleY = starScale
                                },
                                tint,
                            )
                        }
                        AppleMusicTap(
                            description = "分享",
                            size = 48.dp,
                            onClick = { send(ExIntent.ShareEpisode(ep.id)) },
                        ) { tint -> MpIcon(MpIconKind.Share, Modifier.size(20.dp), tint) }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 歌词条（无同步歌词时给「暂无歌词」空态，不再只显示无解释的三点）。
                Row(
                    Modifier.fillMaxWidth().height(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.moduleTranscript) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .exClick(
                                onClick = { send(ExIntent.OpenTranscript) },
                                pressScale = 0.99f,
                                highlight = 0f,
                            )
                            .semantics { contentDescription = if (liveHere) "实时字幕" else "当前文字稿" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (liveHere) {
                            ExLiveCaptionText(
                                text = exLiveCaption(state.live),
                                size = 14.sp,
                                weight = FontWeight.SemiBold,
                                color = if (state.live.err) white.copy(alpha = 0.62f) else white.copy(alpha = 0.90f),
                                maxLines = 1,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            val lyricLine = current?.takeIf { it.en.isNotBlank() || it.zh.isNotBlank() }
                            val emptyLyric = when {
                                musicMode && state.transcriptLoading -> "歌词加载中…"
                                musicMode && state.transcriptError != null -> state.transcriptError
                                musicMode -> "暂无歌词"
                                state.transcriptError != null -> "文字稿加载失败"
                                state.transcriptLoading -> "正在加载文字稿…"
                                else -> "暂无文字稿"
                            }
                            val lyricBody: @Composable (ExTranscriptLine?) -> Unit = { line ->
                                if (line == null) {
                                    if (state.transcriptError == null && state.transcriptLoading) {
                                        ExThinkingText(
                                            text = emptyLyric,
                                            size = 13.sp,
                                            weight = FontWeight.Medium,
                                            color = white.copy(alpha = 0.46f),
                                            maxLines = 1,
                                            dotSize = 3.5.dp,
                                            dotGap = 3.dp,
                                            dotColor = white.copy(alpha = 0.62f),
                                        )
                                    } else {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            MpIcon(
                                                if (musicMode) MpIconKind.Music else MpIconKind.Book,
                                                Modifier.size(14.dp),
                                                white.copy(alpha = 0.52f),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            ExText(
                                                text = emptyLyric,
                                                size = 13.sp,
                                                weight = FontWeight.Medium,
                                                color = white.copy(alpha = 0.58f),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                } else {
                                    AppleSyncedLyric(
                                        line = line,
                                        showZh = state.bilingual && line.zh.isNotBlank(),
                                        positionMs = state.positionMs,
                                        playing = state.isPlaying,
                                        speed = state.speed,
                                        lyricStyle = state.lyricStyle,
                                        playerStyle = state.playerStyle,
                                    )
                                }
                            }
                            if (motionOn) {
                                AnimatedContent(
                                    targetState = lyricLine,
                                    transitionSpec = {
                                        fadeIn(tween(Motion.BASE, easing = Motion.Decel)) togetherWith
                                            fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                                    },
                                    label = "appleLyric",
                                ) { line -> lyricBody(line) }
                            } else {
                                lyricBody(lyricLine)
                            }
                        }
                    }
                    // 译文/仅英文是全局字幕偏好（歌词、文字稿、实时字幕共用），无同步歌词时也保留入口。
                    Spacer(Modifier.width(8.dp))
                    val biBg by animateColorAsState(
                        targetValue = white.copy(alpha = if (state.bilingual) 0.22f else 0.12f),
                        animationSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
                        label = "appleBilingualBg",
                    )
                    val biLabel = if (state.bilingual) "译文" else if (musicMode) "原词" else "仅英文"
                    Box(
                        modifier = Modifier
                            .height(26.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(biBg)
                            .exClick(
                                onClick = { send(ExIntent.SetBilingual(!state.bilingual)) },
                                pressScale = 0.94f,
                                highlight = 0.05f,
                            )
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (motionOn) {
                            AnimatedContent(
                                targetState = biLabel,
                                transitionSpec = {
                                    fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) togetherWith
                                        fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                                },
                                label = "appleBilingualLabel",
                            ) { label ->
                                ExText(
                                    text = label,
                                    size = 11.5.sp,
                                    weight = FontWeight.SemiBold,
                                    color = white.copy(alpha = 0.86f),
                                    maxLines = 1,
                                )
                            }
                        } else {
                            ExText(
                                text = biLabel,
                                size = 11.5.sp,
                                weight = FontWeight.SemiBold,
                                color = white.copy(alpha = 0.86f),
                                maxLines = 1,
                            )
                        }
                    }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    // 睡眠入口：开启后显示剩余分钟，点击打开睡眠面板（预设 / +5 分钟 / 淡出）。
                    Spacer(Modifier.width(6.dp))
                    val sleepActive = state.sleepLabel != null
                    val sleepBg by animateColorAsState(
                        targetValue = if (sleepActive) white.copy(alpha = 0.26f) else white.copy(alpha = 0.12f),
                        animationSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
                        label = "appleSleepBg",
                    )
                    val sleepText = state.sleepRemainingMin?.let { "剩 $it 分" } ?: "睡眠"
                    Box(
                        modifier = Modifier
                            .height(26.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(sleepBg)
                            .exClick(
                                onClick = { send(ExIntent.OpenSleep) },
                                pressScale = 0.94f,
                                highlight = 0.05f,
                            )
                            .semantics { contentDescription = if (sleepActive) "睡眠定时 $sleepText" else "睡眠定时" }
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExText(
                            text = sleepText,
                            size = 11.5.sp,
                            weight = FontWeight.SemiBold,
                            color = if (sleepActive) white else white.copy(alpha = 0.80f),
                            maxLines = 1,
                        )
                    }
                }

                // 章节导航：当前章节名 + 下一章（仅本集带章节时出现）。
                if (chapters.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(28.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .exClick(onClick = { send(ExIntent.OpenChapters) }, pressScale = 0.99f, highlight = 0f)
                                .semantics { contentDescription = "章节列表，当前 ${activeChapterTitle.orEmpty()}" },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ExGlyph(ExGlyphKind.Headphones, Modifier, white.copy(alpha = 0.55f), 13.dp)
                            Spacer(Modifier.width(5.dp))
                            ExText(
                                text = "第 ${activeChapter + 1} 章 · ${activeChapterTitle.orEmpty()}",
                                size = 12.5.sp,
                                weight = FontWeight.Medium,
                                color = white.copy(alpha = 0.78f),
                                maxLines = 1,
                            )
                        }
                        if (nextChapter != null) {
                            Box(
                                modifier = Modifier
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(white.copy(alpha = 0.12f))
                                    .exClick(
                                        onClick = { send(ExIntent.PlayChapter(ep.id, nextChapter.startSec)) },
                                        pressScale = 0.94f,
                                        highlight = 0.05f,
                                    )
                                    .semantics { contentDescription = "下一章 ${nextChapter.title}" }
                                    .padding(horizontal = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                ExText("下一章", size = 11.5.sp, weight = FontWeight.SemiBold, color = white.copy(alpha = 0.86f), maxLines = 1)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))

                // 与 SimpMusic 完全同构：常态 8.4dp、按压/拖动 16.8dp 的粗圆角细条，无拇指圆点；
                // 已播段右缘竖切、左缘跟随外框圆角。
                if (visual?.hasThemeStyle == true) {
                    ExThemeProgressBar(
                        progress = state.progress,
                        style = visual.progress,
                        onSeek = { f -> send(ExIntent.Seek((state.durationMs * f).toLong())) },
                        modifier = Modifier.fillMaxWidth(),
                        activeColor = white.copy(alpha = 0.92f),
                        trackColor = white.copy(alpha = 0.26f),
                        playing = state.isPlaying,
                    )
                } else {
                    AppleMusicThinSlider(
                        value = state.progress,
                        onValueChange = { f -> send(ExIntent.Seek((state.durationMs * f).toLong())) },
                        activeColor = white.copy(alpha = 0.92f),
                        trackColor = white.copy(alpha = 0.26f),
                        motionOn = motionOn,
                        ticks = chapterTicks,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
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

                if (musicMode) {
                    Spacer(Modifier.height(6.dp))
                    PlayerMusicModeRow(
                        state = state,
                        send = send,
                        container = white.copy(alpha = 0.12f),
                        content = white.copy(alpha = 0.86f),
                    )
                    Spacer(Modifier.height(4.dp))
                } else {
                    Spacer(Modifier.height(4.dp))
                }

                val controls = LocalExPlayerVisual.current?.takeIf { it.hasThemeStyle }?.controls
                if (controls != null) {
                    ExThemeControlsRow(
                        controls = controls,
                        state = state,
                        send = send,
                        tint = white.copy(alpha = 0.86f),
                        activeTint = white,
                        playContainer = white,
                        playContent = p.surface,
                    )
                } else {
                    // 五键播控：上一集 / 快退 / 播放暂停 / 快进 / 下一集（秒数跟随设置里的快退与快进步长）。
                    val backSec = state.seekBackSec.coerceAtLeast(1)
                    val forwardSec = state.seekForwardSec.coerceAtLeast(1)
                    Row(
                        modifier = Modifier.fillMaxWidth().height(68.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppleMusicTap(
                            description = if (musicMode) "上一首" else "上一集",
                            size = 44.dp,
                            onClick = { send(ExIntent.PrevEpisode) },
                        ) { tint -> MpIcon(MpIconKind.SkipPrev, Modifier.size(27.dp), tint) }
                        AppleMusicTap(
                            description = "后退 $backSec 秒",
                            size = 46.dp,
                            onClick = { send(ExIntent.SkipBy(-backSec)) },
                        ) { tint -> AppleMusicGlyph(AppleGlyph.Rewind, tint, 32.dp) }
                        val playActive = state.isPlaying || state.playStarting
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .exClick(onClick = { send(ExIntent.TogglePlay) }, pressScale = 0.92f, highlight = 0.06f)
                                .semantics { contentDescription = if (playActive) "暂停" else "播放" },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (motionOn) {
                                AnimatedContent(
                                    targetState = playActive,
                                    transitionSpec = {
                                        fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) togetherWith
                                            fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                                    },
                                    label = "applePlayGlyph",
                                ) { playing ->
                                    MpIcon(
                                        if (playing) MpIconKind.Pause else MpIconKind.Play,
                                        Modifier.size(50.dp),
                                        white,
                                    )
                                }
                            } else {
                                MpIcon(
                                    if (playActive) MpIconKind.Pause else MpIconKind.Play,
                                    Modifier.size(50.dp),
                                    white,
                                )
                            }
                            if (state.playStarting) {
                                ExPlaySpinnerRing(
                                    active = true,
                                    color = white,
                                    modifier = Modifier.matchParentSize().padding(2.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                        AppleMusicTap(
                            description = "前进 $forwardSec 秒",
                            size = 46.dp,
                            onClick = { send(ExIntent.SkipBy(forwardSec)) },
                        ) { tint -> AppleMusicGlyph(AppleGlyph.Forward, tint, 32.dp) }
                        AppleMusicTap(
                            description = if (musicMode) "下一首" else "下一集",
                            size = 44.dp,
                            onClick = { send(ExIntent.NextEpisode) },
                        ) { tint -> MpIcon(MpIconKind.SkipNext, Modifier.size(27.dp), tint) }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // 底部停靠行：歌词 ·（耳机 / 双人 / 评论）胶囊 · 队列。
                AppleMusicDockRow(state, ep, send)

                Spacer(Modifier.height(6.dp))

                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

/* ------------------------------------------------------------------ 组件 */

internal enum class AppleGlyph { PlusCircle, MoreVert, Rewind, Forward }

/** SimpMusic `AppleMusicThinSlider` 同款：8.4dp 细圆角轨道、无拇指圆点，按住 / 拖动膨胀到 16.8dp。 */
@Composable
internal fun AppleMusicThinSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = exPalette().onSurface.copy(alpha = 0.92f),
    trackColor: Color = exPalette().onSurface.copy(alpha = 0.26f),
    enabled: Boolean = true,
    motionOn: Boolean = LocalExpressiveMotion.current,
    description: String = "播放进度",
    ticks: List<Float> = emptyList(),
) {
    val fraction = value.coerceIn(0f, 1f)
    var pressed by remember { mutableStateOf(false) }
    val height by animateDpAsState(
        targetValue = if (pressed) 16.8.dp else 8.4.dp,
        animationSpec = if (motionOn) Motion.Spring.SnappyDp else snap(),
        label = "exAppleThinSliderHeight",
    )
    Box(
        modifier = modifier
            .height(18.dp)
            .testTag("ex-apple-thin-slider")
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    val width = size.width.coerceAtLeast(1)
                    onValueChange((down.position.x / width).coerceIn(0f, 1f))
                    try {
                        drag(down.id) { change ->
                            change.consume()
                            onValueChange((change.position.x / width).coerceIn(0f, 1f))
                        }
                    } finally {
                        pressed = false
                    }
                }
            }
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(percent = 50))
                .background(trackColor),
        ) {
            if (fraction > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(activeColor),
                )
            }
            if (ticks.isNotEmpty()) {
                Canvas(Modifier.matchParentSize()) {
                    ticks.forEach { t ->
                        val x = t.coerceIn(0f, 1f) * size.width
                        drawLine(
                            color = trackColor.copy(alpha = 0.85f),
                            start = Offset(x, size.height * 0.12f),
                            end = Offset(x, size.height * 0.88f),
                            strokeWidth = 1.4.dp.toPx(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppleMusicGlyph(kind: AppleGlyph, tint: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension / 24f
        if (s <= 0f) return@Canvas
        val stroke = 1.8f
        val cap = StrokeCap.Round
        fun filled(path: Path) = drawPath(path, tint)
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
            }
        }
    }
}

@Composable
internal fun AppleMusicTap(
    description: String,
    size: Dp,
    tint: Color = exPalette().onSurface.copy(alpha = 0.90f),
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
        content(tint)
    }
}

@Composable
internal fun AppleMusicDots(tint: Color) {
    ExLoadingDots(
        tint = tint,
        modifier = Modifier.testTag("ex-player-wait-dots"),
    )
}

/** 底部停靠行：字幕（Captions）· 胶囊（倍速数值 / 详情 Info / 笔记 Note）· 播放队列。 */
@Composable
private fun AppleMusicDockRow(
    state: ExUiState,
    ep: ExEpisode,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val white = exPalette().onSurface
    val musicMode = isMediaId(state.nowPlayingId)
    Row(
        modifier = modifier.fillMaxWidth().height(44.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.moduleTranscript) {
            AppleMusicDockButton(
                description = if (musicMode) "歌词" else "字幕与文字稿",
                active = state.view == ExView.Transcript,
                onClick = { send(ExIntent.OpenTranscript) },
            ) { tint -> ExGlyph(ExGlyphKind.Captions, Modifier, tint, 22.dp) }
        } else {
            Spacer(Modifier.width(40.dp))
        }

        Row(
            modifier = Modifier
                .height(40.dp)
                .clip(CircleShape)
                .background(white.copy(alpha = 0.10f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppleMusicCapsuleSegment(
                description = "播放速度 ${ExFormat.speedLabel(state.speed)}" + if (state.speedPerShow) "，本节目专属" else "",
                onClick = { send(ExIntent.OpenSpeed) },
            ) { tint ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExText(
                        text = ExFormat.speedLabel(state.speed),
                        size = 12.sp,
                        weight = FontWeight.SemiBold,
                        color = tint,
                        maxLines = 1,
                    )
                    if (state.speedPerShow) {
                        Spacer(Modifier.width(3.dp))
                        Box(Modifier.size(4.dp).clip(CircleShape).background(tint))
                    }
                }
            }
            AppleMusicCapsuleDivider()
            AppleMusicCapsuleSegment(
                description = if (musicMode) "歌曲信息" else "单集详情",
                onClick = { send(ExIntent.OpenEpisodeDetail(ep.id)) },
            ) { tint -> MpIcon(MpIconKind.Info, Modifier.size(21.dp), tint) }
            if (state.moduleNotes) {
                AppleMusicCapsuleDivider()
                AppleMusicCapsuleSegment(
                    description = if (musicMode) "笔记" else "本集笔记",
                    onClick = { send(ExIntent.OpenNotesAt(ExNoteTab.Notes)) },
                ) { tint -> MpIcon(MpIconKind.Note, Modifier.size(20.dp), tint) }
            }
        }

        AppleMusicDockButton(
            description = "播放队列",
            active = state.sheet == ExSheet.Queue,
            onClick = { send(ExIntent.OpenQueue) },
        ) { tint -> MpIcon(MpIconKind.QueueAdd, Modifier.size(22.dp), tint) }
    }
}

@Composable
internal fun AppleMusicDockButton(
    description: String,
    active: Boolean,
    onClick: () -> Unit,
    label: String? = null,
    content: @Composable (Color) -> Unit,
) {
    val motionOn = LocalExpressiveMotion.current
    val white = exPalette().onSurface
    val colorSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val tint by animateColorAsState(
        targetValue = white.copy(alpha = if (active) 1f else 0.86f),
        animationSpec = colorSpec,
        label = "appleDockTint",
    )
    val activeBg by animateColorAsState(
        targetValue = if (active) white.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = colorSpec,
        label = "appleDockBg",
    )
    if (label != null) {
        Column(
            modifier = Modifier
                .height(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(activeBg)
                .exClick(onClick = onClick, pressScale = 0.92f, highlight = 0.06f)
                .semantics { contentDescription = description }
                .padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            content(tint)
            Spacer(Modifier.height(1.dp))
            ExText(label, size = 10.sp, weight = FontWeight.Medium, color = tint, maxLines = 1)
        }
        return
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(activeBg)
            .exClick(onClick = onClick, pressScale = 0.90f, highlight = 0.06f)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        content(tint)
    }
}

@Composable
internal fun AppleMusicCapsuleSegment(
    description: String,
    onClick: () -> Unit,
    label: String? = null,
    content: @Composable (Color) -> Unit,
) {
    val tint = exPalette().onSurface.copy(alpha = 0.86f)
    Box(
        modifier = Modifier
            .height(40.dp)
            .let { if (label == null) it.width(58.dp) else it.padding(horizontal = 12.dp) }
            .exClick(onClick = onClick, pressScale = 0.92f, highlight = 0.06f)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (label == null) {
            content(tint)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                content(tint)
                Spacer(Modifier.width(5.dp))
                ExText(label, size = 11.5.sp, weight = FontWeight.Medium, color = tint, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun AppleMusicCapsuleDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(40.dp)
            .background(exPalette().onSurface.copy(alpha = 0.18f))
    )
}

/**
 * 正在播放页歌词条：按逐词时间线滚动，不再用固定 28dp/s 的匀速 marquee。
 * - 本地时钟从 positionMs 起按倍速插值，逐帧读取 [transcriptSpeechFraction]；
 * - 英文行按当前词 / 下一词的字形框连续插值平移，中文译文沿用英文逐词进度映射到整行宽度；
 * - 内容不超出视口时保持左对齐不动，只有溢出才按当前词位置裁出窗口。
 */
@Composable
private fun AppleSyncedLyric(
    line: ExTranscriptLine,
    showZh: Boolean,
    positionMs: Long,
    playing: Boolean,
    speed: Float,
    lyricStyle: ExLyricStyle = ExLyricStyle.Auto,
    playerStyle: ExPlayerStyle = ExPlayerStyle.AppleMusic,
) {
    val theme = LocalExLyricTheme.current ?: LocalExTheme.current
    val look = ExpressivePrefs.look
    val remotePlayer = LocalExRemotePlayerStyle.current
    val remoteLyric = LocalExRemoteLyricStyle.current
    val effectivePlayer = effectiveExPlayerStyle(remotePlayer, playerStyle)
    val lyric = remember(theme, look.highContrast, look.eink, look.lyricTuning, lyricStyle, effectivePlayer, remoteLyric) {
        resolveExLyricVisual(
            theme, look.highContrast, look.eink, lyricStyle, effectivePlayer, remoteLyric,
            tuning = look.lyricTuning,
        )
    }
    val lyricFont = rememberExFontForAsset(
        theme,
        LocalExLyricAssetsDir.current ?: LocalExThemeAssetsDir.current,
        lyric.fontAsset,
        ExFontFamily,
    )
    val p = exPalette()
    // 底色跟随当前色板（暗色近黑 / 亮色纯白）：v2 主题令牌只需在真实底色上达到可读对比度才采用，否则退回当前前景色。
    val appleBackdrop = p.surface
    val baseColor = if (lyric.hasThemeStyle && ExpressiveColor.contrast(p.onSurface, appleBackdrop) >= 4.5f) {
        p.onSurface
    } else {
        p.onSurface
    }
    val useZh = line.zh.isNotBlank() && (showZh || line.en.isBlank())
    val displayText = if (useZh) line.zh else line.en
    val rawWords = remember(line) { line.words }
    val useWordSpans = remember(line, useZh) {
        !useZh && rawWords.isNotEmpty() && rawWords.joinToString(" ") { it.text } == line.en
    }
    val wordsForTiming = remember(line) {
        rawWords.ifEmpty {
            line.en.split(Regex("\\s+")).filter { it.isNotEmpty() }.map { WordTime(it, 0.0, 0.0) }
        }
    }
    val wordSpans = remember(rawWords, useWordSpans) {
        if (!useWordSpans) emptyList()
        else {
            var cursor = 0
            rawWords.map { w ->
                val start = cursor
                cursor += w.text.length + 1
                start until (start + w.text.length)
            }
        }
    }
    var clockSec by remember(line) { mutableDoubleStateOf(positionMs / 1000.0) }
    LaunchedEffect(line, positionMs, playing, speed) {
        clockSec = positionMs / 1000.0
        if (!playing) return@LaunchedEffect
        val sp = clampWordSpeed(speed)
        var originNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (originNs == 0L) originNs = now
                val elapsedMs = (now - originNs) / 1_000_000.0
                clockSec = wordClockSec(positionMs, elapsedMs, sp)
            }
        }
    }
    val sentenceEnd = remember(line) {
        if (line.endSec > line.startSec) line.endSec else line.startSec + 2.0
    }
    val speechFraction by remember(wordsForTiming, line.startSec, sentenceEnd) {
        derivedStateOf {
            transcriptSpeechFraction(wordsForTiming, clockSec, line.startSec, sentenceEnd)
        }
    }
    val activeWord by remember(useWordSpans, wordsForTiming) {
        derivedStateOf {
            if (!useWordSpans || wordsForTiming.isEmpty()) -1
            else (speechFraction * wordsForTiming.size).toInt()
                .coerceIn(0, wordsForTiming.lastIndex)
        }
    }
    val lyricText = remember(displayText, useWordSpans, activeWord, lyric.highlight, lyric.hasThemeStyle, baseColor) {
        if (!useWordSpans || (lyric.hasThemeStyle && lyric.highlight == ExLyricHighlight.Line)) {
            AnnotatedString(displayText)
        } else {
            buildAnnotatedString {
                rawWords.forEachIndexed { i, w ->
                    if (i > 0) append(" ")
                    val tint = when (lyric.highlight) {
                        ExLyricHighlight.WordSweep -> when {
                            activeWord < 0 || i > activeWord -> baseColor.copy(alpha = 0.42f)
                            i == activeWord -> baseColor
                            else -> baseColor.copy(alpha = 0.72f)
                        }
                        ExLyricHighlight.Gradient -> {
                            val a = 0.42f + 0.48f * (i + 1f) / rawWords.size.coerceAtLeast(1)
                            baseColor.copy(alpha = a)
                        }
                        else -> when {
                            activeWord < 0 || i > activeWord -> baseColor.copy(alpha = 0.46f)
                            i == activeWord -> baseColor
                            else -> baseColor.copy(alpha = 0.86f)
                        }
                    }
                    withStyle(SpanStyle(color = tint)) { append(w.text) }
                }
            }
        }
    }
    var layout by remember(line, displayText) { mutableStateOf<TextLayoutResult?>(null) }
    var viewportPx by remember { mutableIntStateOf(0) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds()
            .onSizeChanged { viewportPx = it.width },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = lyricText,
            modifier = Modifier
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .graphicsLayer {
                    val l = layout
                    val vp = viewportPx.toFloat()
                    if (l == null || vp <= 0f) {
                        translationX = 0f
                        return@graphicsLayer
                    }
                    val contentW = l.size.width.toFloat()
                    val maxScroll = (contentW - vp).coerceAtLeast(0f)
                    if (maxScroll <= 0f) {
                        translationX = 0f
                        return@graphicsLayer
                    }
                    val frac = speechFraction
                    val focusX = if (useWordSpans && wordSpans.isNotEmpty()) {
                        appleWordCenterX(l, wordSpans, frac)
                    } else {
                        frac * contentW
                    }
                    translationX = -((focusX - vp * 0.42f).coerceIn(0f, maxScroll))
                },
            color = baseColor.copy(alpha = 0.90f),
            fontSize = if (lyric.hasThemeStyle) (14f * lyric.currentScale.coerceIn(0.9f, 1.24f)).sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = lyricFont,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
            onTextLayout = { layout = it },
        )
    }
}

/** 当前词中心 X：由 speechFraction（按词起止插值）在当前词与下一词中心之间连续插值。 */
private fun appleWordCenterX(
    layout: TextLayoutResult,
    spans: List<IntRange>,
    frac: Float,
): Float {
    if (spans.isEmpty()) return frac * layout.size.width
    val scaled = frac * spans.size
    val idx = scaled.toInt().coerceIn(0, spans.lastIndex)
    val next = (idx + 1).coerceAtMost(spans.lastIndex)
    val within = if (idx == spans.lastIndex) 0f else (scaled - idx).coerceIn(0f, 1f)
    val textLength = layout.layoutInput.text.length
    if (textLength <= 0) return 0f
    fun center(range: IntRange): Float {
        val start = range.first.coerceIn(0, textLength - 1)
        val end = range.last.coerceIn(start, textLength - 1)
        val a = layout.getBoundingBox(start)
        val b = layout.getBoundingBox(end)
        return (minOf(a.left, b.left) + maxOf(a.right, b.right)) / 2f
    }
    val x0 = center(spans[idx])
    if (next == idx) return x0
    val x1 = center(spans[next])
    return x0 + (x1 - x0) * within
}

