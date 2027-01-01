package com.myt.cover.theme.expressive

import com.myt.cover.feature.media.isMediaId
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.feature.media.MediaPlayMode
import com.myt.cover.model.Show
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import kotlinx.coroutines.launch

/** 当前播放页的主题局部视觉规格（无 v2 player_style 时为 null）。 */
internal val LocalExPlayerVisual = staticCompositionLocalOf<ExPlayerVisual?> { null }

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
    val motionOn = LocalExpressiveMotion.current
    val theme = LocalExPlayerTheme.current ?: LocalExTheme.current
    val look = ExpressivePrefs.look
    val remotePlayer = LocalExRemotePlayerStyle.current
    val visual = remember(theme, state.playerStyle, remotePlayer, look.highContrast, look.eink) {
        resolveExPlayerVisual(theme, state.playerStyle, look.highContrast, look.eink, remotePlayer)
    }
    val effectiveStyle = visual.style
    val playerSkin = LocalExPlayerSkin.current
    val content: @Composable (Modifier) -> Unit = { bodyModifier ->
        if (playerSkin != null && !look.eink) {
            ExPlayerSkinBody(state, ep, playerSkin, send, contentPadding, bodyModifier)
        } else if (!motionOn) {
            PlayerStyleBody(effectiveStyle, state, ep, send, contentPadding, bodyModifier)
        } else {
            // 五套播放样式共用封面共享 key：交叉切换期间临时压制封面接力，切换完成后再交还新样式。
            AnimatedContent(
                targetState = effectiveStyle,
                contentKey = { it },
                transitionSpec = {
                    fadeIn(tween(Motion.BASE, easing = Motion.Decel)) togetherWith
                        fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                },
                label = "exPlayerStyle",
            ) { style ->
                val switching = transition.currentState != transition.targetState
                CompositionLocalProvider(LocalExSuppressCoverMorph provides switching) {
                    PlayerStyleBody(style, state, ep, send, contentPadding, bodyModifier)
                }
            }
        }
    }
    val customBackdrop = visual.rendersBackdropLayer && !look.eink
    // 正在播放页左右滑：左滑单集详情、右滑字幕页。只在真实播放页生效，迷你条上滑预览不拦截。
    val swipeEnabled = state.view == ExView.Player
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val dragScope = rememberCoroutineScope()
    val latestState by rememberUpdatedState(state)
    val latestSend by rememberUpdatedState(send)
    val haptics = LocalHapticFeedback.current
    val latestHaptics by rememberUpdatedState(haptics)
    val density = LocalDensity.current
    val dragRangePx = with(density) { 36.dp.toPx() }
    val swipeModifier = if (swipeEnabled) {
        Modifier
            .pointerInput(Unit) {
                val triggerPx = 72.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var totalX = 0f
                    var totalY = 0f
                    var active = false
                    var direction = 0
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (!active && change.isConsumed) break
                        val dx = change.position.x - change.previousPosition.x
                        val dy = change.position.y - change.previousPosition.y
                        totalX += dx
                        totalY += dy
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (!active) {
                            val slop = viewConfiguration.touchSlop
                            if (kotlin.math.abs(totalX) > slop &&
                                kotlin.math.abs(totalX) > kotlin.math.abs(totalY) * 1.25f
                            ) {
                                val dir = if (totalX < 0f) -1 else 1
                                val allowed = dir < 0 || latestState.moduleTranscript
                                if (!allowed) break
                                direction = dir
                                active = true
                            } else if (kotlin.math.abs(totalY) > slop) {
                                break
                            }
                        }
                        if (active) {
                            change.consume()
                            dragOffset = (totalX * 0.24f).coerceIn(-dragRangePx, dragRangePx)
                        }
                    }
                    if (active) {
                        val vx = tracker.calculateVelocity().x
                        val fling = kotlin.math.abs(vx) > 700f && (vx < 0f) == (direction < 0)
                        val passed = kotlin.math.abs(totalX) > triggerPx && (totalX < 0f) == (direction < 0)
                        if (fling || passed) {
                            val stateNow = latestState
                            val sendNow = latestSend
                            val epNow = stateNow.nowPlaying
                            latestHaptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            dragOffset = 0f
                            if (direction < 0) {
                                if (epNow != null) sendNow(ExIntent.OpenEpisodeDetail(epNow.id))
                            } else if (stateNow.moduleTranscript) {
                                sendNow(ExIntent.OpenTranscript)
                            }
                        } else {
                            val from = dragOffset
                            dragScope.launch {
                                animate(from, 0f, animationSpec = tween(Motion.CONTROL, easing = Motion.Std)) { value, _ ->
                                    dragOffset = value
                                }
                            }
                        }
                    }
                }
            }
            .graphicsLayer { translationX = dragOffset }
    } else {
        Modifier
    }
    Box(modifier.then(swipeModifier).testTag("ex-player-view")) {
        if (customBackdrop) {
            if (visual.background == ExPlayerBackgroundMode.Asset) {
                ExThemeImageLayer(
                    visual.backgroundAsset,
                    Modifier.matchParentSize(),
                    themeOverride = theme,
                    assetsDirOverride = LocalExPlayerAssetsDir.current ?: LocalExThemeAssetsDir.current,
                )
            } else {
                ExThemeCoverBlurBackdrop(ep.show, Modifier.matchParentSize())
            }
            CompositionLocalProvider(LocalExPlayerVisual provides visual) {
                Box(Modifier.matchParentSize()) { content(Modifier.fillMaxSize()) }
            }
        } else {
            CompositionLocalProvider(LocalExPlayerVisual provides visual) {
                content(Modifier.fillMaxSize())
            }
        }
    }
}

/** 声明式播放器皮肤页面：scene.json 舞台 + 原生标题/进度/播控/页脚（保证换肤后仍可操作、可读）。 */
@Composable
private fun ExPlayerSkinBody(
    state: ExUiState,
    ep: ExEpisode,
    skin: PlayerSkinSource,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val showLine = listOf(ep.show.name, ep.numberLabel).filter { it.isNotEmpty() }.joinToString(" · ")
    val full = skin.scene.layout == SkinLayout.Full
    Box(modifier.fillMaxSize().testTag("ex-player-skin-body")) {
        ExAmbient(ExAmbientMode.Page, Modifier.matchParentSize())
        if (full) {
            // 全屏皮肤：场景铺满整页，控件叠在场景之上（底部加主题表面薄纱保证可读性）。
            ExPlayerSkinStage(
                source = skin,
                show = ep.show,
                title = ep.episode.title,
                artist = showLine,
                progress = state.progress,
                isPlaying = state.isPlaying,
                motionOn = motionOn,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.48f to Color.Transparent,
                        0.72f to p.surface.copy(alpha = 0.76f),
                        1f to p.surface.copy(alpha = 0.94f),
                    )
                )
            )
        }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlayerTopBar(state, send)
            if (full) {
                Spacer(Modifier.height(260.dp))
            } else {
                Spacer(Modifier.height(12.dp))
                ExPlayerSkinStage(
                    source = skin,
                    show = ep.show,
                    title = ep.episode.title,
                    artist = showLine,
                    progress = state.progress,
                    isPlaying = state.isPlaying,
                    motionOn = motionOn,
                    modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth().aspectRatio(1f),
                )
                Spacer(Modifier.height(18.dp))
            }
            PlayerSkinInfoControls(state, ep, showLine, send, includeTranscript = false)
        }
    }
}

@Composable
private fun PlayerSkinInfoControls(
    state: ExUiState,
    ep: ExEpisode,
    showLine: String,
    send: (ExIntent) -> Unit,
    includeTranscript: Boolean,
) {
    val p = exPalette()
    Box(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter)) {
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
            if (state.live.here(ep.id)) {
                Spacer(Modifier.height(4.dp))
                ExLiveCaptionText(
                    text = exLiveCaption(state.live),
                    size = 14.sp,
                    weight = FontWeight.SemiBold,
                    color = if (state.live.err) p.onSurfaceVariant else p.primary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    lineHeight = 20.sp,
                    alignment = Alignment.Center,
                )
            }
        }
        Box(Modifier.align(Alignment.TopEnd)) { HeartButton(state.liked, send, size = 40.dp, iconSize = 19.dp) }
    }
    Spacer(Modifier.height(18.dp))
    Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter)) {
        PlayerProgress(state, send)
        Spacer(Modifier.height(12.dp))
        if (state.mediaPlayMode != null) {
            PlayerMusicModeRow(state, send)
            Spacer(Modifier.height(10.dp))
        }
        val controls = LocalExPlayerVisual.current?.takeIf { it.hasThemeStyle }?.controls
        if (controls != null) {
            ExThemeControlsRow(controls, state, send)
        } else {
            FiveKeyTransport(state, send)
        }
        Spacer(Modifier.height(12.dp))
        FootRow(state, send, includeTranscript = includeTranscript)
        Spacer(Modifier.height(10.dp))
    }
}

/** 主题 `player_style.background=cover_blur`：模糊当前封面并覆主题表面薄纱，保证明暗主题文字可读。 */
@Composable
private fun ExThemeCoverBlurBackdrop(show: Show?, modifier: Modifier = Modifier) {
    val p = exPalette()
    val blurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    Box(modifier) {
        if (show != null) {
            ExCover(
                show = show,
                shape = RectangleShape,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = 1.3f
                        scaleY = 1.3f
                        alpha = if (blurSupported) 0.86f else 0.36f
                    }
                    .then(if (blurSupported) Modifier.blur(72.dp, BlurredEdgeTreatment.Unbounded) else Modifier),
            )
        }
        Box(Modifier.matchParentSize().background(p.surface.copy(alpha = if (p.dark) 0.62f else 0.68f)))
    }
}

@Composable
private fun PlayerStyleBody(
    style: ExPlayerStyle,
    state: ExUiState,
    ep: ExEpisode,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    when (style) {
        ExPlayerStyle.AppleMusic -> ExPlayerAppleMusic(state, ep, send, contentPadding, modifier)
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
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 对齐 SimpMusic M3 Expressive 顶栏：左 44dp 圆底收起键、中间两行 NOW PLAYING/节目名、右 44dp 圆角方底更多键。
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
        if (!plain) {
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExText("正在播放", size = 10.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, letterSpacing = 0.8.sp)
                ExText(ep.show.name, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 1)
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
            Spacer(Modifier.width(4.dp))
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
        Spacer(Modifier.width(4.dp))
        ExIconButton(
            icon = MpIconKind.Info,
            contentDescription = "单集详情",
            onClick = { send(ExIntent.OpenEpisodeDetail(ep.id)) },
            size = 40.dp,
            iconSize = 19.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
        if (!plain && state.moduleTranscript) {
            Spacer(Modifier.width(4.dp))
            ExGlyphButton(
                glyph = ExGlyphKind.Captions,
                contentDescription = "字幕与文字稿",
                onClick = { send(ExIntent.OpenTranscript) },
                size = 44.dp,
                iconSize = 21.dp,
                glass = false,
                container = p.surfaceHigh,
                tint = p.onSurface,
                shape = RoundedCornerShape(14.dp),
            )
        }
    }
}

/** 起播 / 缓冲等待环：围绕主播放键的细旋转弧，表达「已切到暂停，等待真正起播」。 */
@Composable
internal fun ExPlaySpinnerRing(
    active: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 2.dp,
) {
    if (!active) return
    val motionOn = LocalExpressiveMotion.current
    val angle = if (motionOn) {
        val transition = rememberInfiniteTransition(label = "exPlayPendingRing")
        val a by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = Motion.SPIN_FAST, easing = Motion.Linear),
                repeatMode = RepeatMode.Restart,
            ),
            label = "exPlayPendingAngle",
        )
        a
    } else {
        24f
    }
    Canvas(modifier) {
        val stroke = strokeWidth.toPx()
        if (size.minDimension <= stroke * 2f) return@Canvas
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(
            color = color.copy(alpha = 0.22f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke),
        )
        drawArc(
            color = color,
            startAngle = angle - 90f,
            sweepAngle = 84f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun ExPlayButton(
    size: Dp,
    container: Color,
    content: Color,
    playing: Boolean,
    starting: Boolean = false,
    onClick: () -> Unit,
) {
    val active = playing || starting
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(container)
            .exClick(onClick = onClick, pressScale = 0.94f, highlight = 0f),
        contentAlignment = Alignment.Center,
    ) {
        ExSwapContent(target = active, contentAlignment = Alignment.Center) { isPlaying ->
            MpIcon(
                kind = if (isPlaying) MpIconKind.Pause else MpIconKind.Play,
                modifier = Modifier.size(size * 0.42f),
                tint = content,
            )
        }
        if (starting) {
            ExPlaySpinnerRing(
                active = true,
                color = content,
                modifier = Modifier.matchParentSize().padding(3.dp),
                strokeWidth = 2.dp,
            )
        }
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
    val visual = LocalExPlayerVisual.current
    Column(modifier.fillMaxWidth()) {
        if (visual?.hasThemeStyle == true) {
            ExThemeProgressBar(
                progress = state.progress,
                style = visual.progress,
                onSeek = { f -> send(ExIntent.Seek((state.durationMs * f).toLong())) },
                modifier = Modifier.fillMaxWidth(),
                activeColor = fill,
                trackColor = track,
                playing = state.isPlaying,
            )
        } else {
            ExSeekBar(
                progress = state.progress,
                onSeek = { f -> send(ExIntent.Seek((state.durationMs * f).toLong())) },
                trackHeight = trackHeight,
                fill = fill,
                track = track,
                thumb = thumb,
            )
        }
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
        modifier = modifier.fillMaxWidth().exHScrollFade(),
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

/**
 * 音乐单集播放页专属：当前播放模式胶囊（顺序循环 / 随机播放 / 单曲循环），点按循环切换。
 * 播客单集 [ExUiState.mediaPlayMode] 为 null，整行不渲染；Apple 深色页通过颜色参数接入同一枚胶囊。
 */
@Composable
internal fun PlayerMusicModeRow(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
    container: Color? = null,
    content: Color? = null,
) {
    val mode = state.mediaPlayMode ?: return
    val p = exPalette()
    val bg = container ?: p.surfaceHigh
    val fg = content ?: p.onSurfaceVariant
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
    ) {
        Row(
            modifier = Modifier
                .height(30.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(bg)
                .exClick(onClick = { send(ExIntent.CycleMediaMode) }, pressScale = 0.94f, highlight = 0.05f)
                .semantics { contentDescription = "播放模式：${mode.label}" }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            ExGlyph(
                if (mode == MediaPlayMode.SHUFFLE) ExGlyphKind.Shuffle else ExGlyphKind.Repeat,
                Modifier,
                fg,
                14.dp,
            )
            ExText(mode.label, size = 12.sp, weight = FontWeight.SemiBold, color = fg, maxLines = 1)
        }
    }
}

/** 连体胶囊槽位形状（对齐 SimpMusic ExpressiveConnectedGroup）：左端 24/6、中间 6、右端 6/24。 */
private fun connectedSlotShape(index: Int, count: Int): RoundedCornerShape = when {
    count <= 1 -> RoundedCornerShape(24.dp)
    index == 0 -> RoundedCornerShape(topStart = 24.dp, topEnd = 6.dp, bottomEnd = 6.dp, bottomStart = 24.dp)
    index == count - 1 -> RoundedCornerShape(topStart = 6.dp, topEnd = 24.dp, bottomEnd = 24.dp, bottomStart = 6.dp)
    else -> RoundedCornerShape(6.dp)
}

private data class FootSpec(
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit,
    val mp: MpIconKind? = null,
    val glyph: ExGlyphKind? = null,
)

/**
 * 页脚快捷操作（倍速 / 睡眠定时 / 译文 / 下载 / 分享；沉浸样式多一个「文字稿」入口）。
 * 对齐 SimpMusic M3 Expressive 的连体色调槽：48dp 高、3dp 间距、两端 24dp 大圆角与中间 6dp 小圆角；
 * 未激活 surfaceHigh + onSurfaceVariant，激活 primary + onPrimary。
 */
@Composable
private fun FootRow(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    includeTranscript: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val ep = state.nowPlaying ?: return
    val musicMode = isMediaId(state.nowPlayingId)
    // 播客仅沉浸样式额外给文字稿入口；音乐播放时所有播放器样式都要有明确的「歌词」入口。
    val showTranscript = state.moduleTranscript && (includeTranscript || musicMode)
    val specs = buildList {
        if (showTranscript) {
            add(
                FootSpec(
                    if (musicMode) "歌词" else "文字稿",
                    false,
                    { send(ExIntent.OpenTranscript) },
                    glyph = ExGlyphKind.Captions,
                )
            )
        }
        add(FootSpec("倍速 ${ExFormat.speedLabel(state.speed)}", false, { send(ExIntent.CycleSpeed) }, mp = MpIconKind.Speed))
        add(FootSpec(state.sleepLabel ?: "睡眠定时", state.sleepLabel != null, { send(ExIntent.ToggleSleepTimer) }, mp = MpIconKind.Sleep))
        add(
            FootSpec(
                if (state.bilingual) "译文" else if (musicMode) "原词" else "仅英文",
                state.bilingual,
                { send(ExIntent.SetBilingual(!state.bilingual)) },
                mp = MpIconKind.Book,
            )
        )
        add(
            FootSpec(
                if (ep.isDownloaded) "已下载" else "下载",
                ep.isDownloaded,
                { send(ExIntent.ToggleDownload) },
                mp = if (ep.isDownloaded) MpIconKind.Check else MpIconKind.Download,
            )
        )
        add(FootSpec("分享", false, { send(ExIntent.ShareEpisode(ep.id)) }, mp = MpIconKind.Share))
    }
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = if (showTranscript) 18.dp else 14.dp).height(48.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val motionOn = LocalExpressiveMotion.current
        val colorSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
        specs.forEachIndexed { i, spec ->
            val shape = connectedSlotShape(i, specs.size)
            val bg by animateColorAsState(
                targetValue = if (spec.selected) p.primary else p.surfaceHigh,
                animationSpec = colorSpec,
                label = "footSlotBg",
            )
            val fg by animateColorAsState(
                targetValue = if (spec.selected) p.onPrimary else p.onSurfaceVariant,
                animationSpec = colorSpec,
                label = "footSlotFg",
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(bg)
                    .exClick(onClick = spec.onClick, pressScale = 0.96f, highlight = 0.05f)
                    .padding(horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val mp = spec.mp
                val glyph = spec.glyph
                if (mp != null) MpIcon(mp, Modifier.size(17.dp), fg)
                else if (glyph != null) ExGlyph(glyph, Modifier, fg, 17.dp)
                Spacer(Modifier.height(2.dp))
                ExText(spec.label, color = fg, size = 10.sp, weight = FontWeight.Medium, maxLines = 1, textAlign = TextAlign.Center)
            }
        }
    }
}

/** 表现力主传输键：68dp 高圆角胶囊行（上一集 · 后退15 · 播放 · 前进30 · 下一集），间距 8dp、权重 0.6/0.7/1.2/0.7/0.6。 */
@Composable
private fun ExpressiveTransportRow(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val backSec = state.seekBackSec.coerceAtLeast(1)
    val forwardSec = state.seekForwardSec.coerceAtLeast(1)
    val sideShape = RoundedCornerShape(34.dp)
    Row(
        modifier = modifier.fillMaxWidth().height(68.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(0.6f)
                .fillMaxHeight()
                .clip(sideShape)
                .background(p.secondaryContainer)
                .exClick(onClick = { send(ExIntent.PrevEpisode) }, pressScale = 0.95f, highlight = 0.06f)
                .semantics { contentDescription = "上一集" },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) { MpIcon(MpIconKind.SkipPrev, Modifier.size(26.dp), p.onSecondaryContainer) }
        Row(
            modifier = Modifier
                .weight(0.7f)
                .fillMaxHeight()
                .clip(sideShape)
                .background(p.secondaryContainer)
                .exClick(onClick = { send(ExIntent.SkipBy(-backSec)) }, pressScale = 0.95f, highlight = 0.06f)
                .semantics { contentDescription = "后退 $backSec 秒" },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) { MpIcon(MpIconKind.Back15, Modifier.size(23.dp), p.onSecondaryContainer) }
        // 播放键：主色胶囊，圆角随播放态在 22dp（播放中）↔ 34dp（暂停）间形变；关闭界面动效时直接切换。
        val motionOn = LocalExpressiveMotion.current
        val playActive = state.isPlaying || state.playStarting
        val playCorner by animateDpAsState(
            targetValue = if (playActive) 22.dp else 34.dp,
            animationSpec = if (motionOn) tween(Motion.BASE, easing = Motion.Std) else snap(),
            label = "exPlayCorner",
        )
        Row(
            modifier = Modifier
                .weight(1.2f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(playCorner))
                .background(p.primary)
                .exClick(onClick = { send(ExIntent.TogglePlay) }, pressScale = 0.95f, highlight = 0.05f)
                .semantics { contentDescription = if (playActive) "暂停" else "播放" },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.Center) {
                ExSwapContent(target = playActive, contentAlignment = Alignment.Center) { playing ->
                    MpIcon(if (playing) MpIconKind.Pause else MpIconKind.Play, Modifier.size(32.dp), p.onPrimary)
                }
                if (state.playStarting) {
                    ExPlaySpinnerRing(
                        active = true,
                        color = p.onPrimary,
                        modifier = Modifier.size(44.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .weight(0.7f)
                .fillMaxHeight()
                .clip(sideShape)
                .background(p.secondaryContainer)
                .exClick(onClick = { send(ExIntent.SkipBy(forwardSec)) }, pressScale = 0.95f, highlight = 0.06f)
                .semantics { contentDescription = "前进 $forwardSec 秒" },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) { ExGlyph(ExGlyphKind.Fwd30, Modifier, p.onSecondaryContainer, 23.dp) }
        Row(
            modifier = Modifier
                .weight(0.6f)
                .fillMaxHeight()
                .clip(sideShape)
                .background(p.secondaryContainer)
                .exClick(onClick = { send(ExIntent.NextEpisode) }, pressScale = 0.95f, highlight = 0.06f)
                .semantics { contentDescription = "下一集" },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) { MpIcon(MpIconKind.SkipNext, Modifier.size(26.dp), p.onSecondaryContainer) }
    }
}

@Composable
private fun HeartButton(liked: Boolean, send: (ExIntent) -> Unit, size: Dp = 44.dp, iconSize: Dp = 20.dp, glass: Boolean = true) {
    val p = exPalette()
    val tint by animateColorAsState(
        targetValue = if (liked) p.primary else p.onSurface,
        animationSpec = if (LocalExpressiveMotion.current) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
        label = "heartTint",
    )
    ExGlyphButton(
        glyph = if (liked) ExGlyphKind.HeartFilled else ExGlyphKind.Heart,
        contentDescription = if (liked) "取消喜欢" else "喜欢",
        onClick = { send(ExIntent.ToggleLiked) },
        size = size,
        iconSize = iconSize,
        glass = glass,
        tint = tint,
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
    val backSec = state.seekBackSec.coerceAtLeast(1)
    val forwardSec = state.seekForwardSec.coerceAtLeast(1)
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExTransportTap(MpIconKind.SkipPrev, "上一集", tapSize, iconSize, tint) { send(ExIntent.PrevEpisode) }
        ExTransportTap(MpIconKind.Back15, "后退 $backSec 秒", tapSize, iconSize, tint) { send(ExIntent.SkipBy(-backSec)) }
        ExPlayButton(
            playSize,
            playContainer,
            playContent,
            playing = state.isPlaying,
            starting = state.playStarting,
        ) { send(ExIntent.TogglePlay) }
        ExTransportTapGlyph(ExGlyphKind.Fwd30, "前进 $forwardSec 秒", tapSize, iconSize, tint) { send(ExIntent.SkipBy(forwardSec)) }
        ExTransportTap(MpIconKind.SkipNext, "下一集", tapSize, iconSize, tint) { send(ExIntent.NextEpisode) }
    }
}

/**
 * 主题 v2 `player_style.controls` 声明式播控行：按声明顺序渲染，未上线项（shuffle 等）由状态驱动。
 * 仅在主题声明了 v2 播放器样式时替换各骨架的原生播控，v1 主题保持原样。
 */
@Composable
internal fun ExThemeControlsRow(
    controls: List<String>,
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = exPalette().onSurface,
    activeTint: Color = exPalette().primary,
    playContainer: Color = exPalette().primary,
    playContent: Color = exPalette().onPrimary,
) {
    val dense = controls.size > 5
    val auxSize = if (dense) 40.dp else 48.dp
    val auxIcon = if (dense) 20.dp else 24.dp
    val playSize = if (dense) 54.dp else 64.dp
    val playIcon = if (dense) 28.dp else 34.dp
    Row(
        modifier = modifier.fillMaxWidth().height(68.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        controls.forEach { key ->
            when (key) {
                "prev" -> ExTransportTap(MpIconKind.SkipPrev, "上一集", auxSize, auxIcon, tint) {
                    send(ExIntent.PrevEpisode)
                }
                "next" -> ExTransportTap(MpIconKind.SkipNext, "下一集", auxSize, auxIcon, tint) {
                    send(ExIntent.NextEpisode)
                }
                "play" -> {
                    val playActive = state.isPlaying || state.playStarting
                    Box(
                        modifier = Modifier
                            .size(playSize)
                            .clip(CircleShape)
                            .background(playContainer)
                            .exClick(onClick = { send(ExIntent.TogglePlay) }, pressScale = 0.92f, highlight = 0.06f)
                            .semantics { contentDescription = if (playActive) "暂停" else "播放" },
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(if (playActive) MpIconKind.Pause else MpIconKind.Play, Modifier.size(playIcon), playContent)
                        if (state.playStarting) {
                            ExPlaySpinnerRing(
                                active = true,
                                color = playContent,
                                modifier = Modifier.matchParentSize().padding(2.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                    }
                }
                "like" -> ExTransportTapGlyph(
                    glyph = if (state.liked) ExGlyphKind.HeartFilled else ExGlyphKind.Heart,
                    description = if (state.liked) "取消喜欢" else "喜欢",
                    size = auxSize,
                    iconSize = auxIcon,
                    tint = if (state.liked) activeTint else tint,
                    onClick = { send(ExIntent.ToggleLiked) },
                )
                "queue" -> ExTransportTap(MpIconKind.QueueAdd, "播放队列", auxSize, auxIcon, tint) {
                    send(ExIntent.OpenQueue)
                }
                "repeat" -> ExTransportTapGlyph(
                    glyph = ExGlyphKind.Repeat,
                    description = if (state.repeat != null) "停止复读" else "复读当前句",
                    size = auxSize,
                    iconSize = auxIcon,
                    tint = if (state.repeat != null) activeTint else tint,
                    onClick = { send(ExIntent.ToggleRepeat) },
                )
                "shuffle" -> ExTransportTapGlyph(
                    glyph = ExGlyphKind.Shuffle,
                    description = if (state.shuffle) "关闭随机播放" else "随机播放",
                    size = auxSize,
                    iconSize = auxIcon,
                    tint = if (state.shuffle) activeTint else tint,
                    onClick = { send(ExIntent.ToggleShuffle) },
                )
            }
        }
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
        // 短屏（360×640dp 一类）按高度收缩封面，保证标题/进度/传输键/连体槽首屏可见。
        // 对齐 SimpMusic M3E 封面卡：左右 20dp 边距、1:1 正方形、28dp 圆角、平铺无外阴影。
        val artSize = minOf(maxWidth - 40.dp, maxHeight * 0.36f)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlayerTopBar(state, send)
            Spacer(Modifier.height(8.dp))
            val visual = LocalExPlayerVisual.current
            val artShape = exPlayerCoverShape(visual, RoundedCornerShape(28.dp))
            // 自研母题：封面接力 + 后排下一集（封面背后露下一集顶端 8dp，换集纵向交接）。
            if (artShape != null) {
                ExCoverStage(
                    state = state,
                    ep = ep,
                    shape = artShape,
                    monoSize = 44.sp,
                    modifier = Modifier.size(artSize),
                    coverModifier = { shown -> Modifier.fillMaxSize().exCoverMorph(shown.show) },
                )
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter)) {
                // 信息行（对齐 ExpressiveTrackInfoRow）：左侧标题 18sp SemiBold + 节目名 13sp；
                // 右侧 48dp 圆底喜欢键（未选 surfaceContainerHigh/onSurfaceVariant，选中 primary/onPrimary）。
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        ExText(
                            text = epTitle,
                            size = 18.sp,
                            weight = FontWeight.SemiBold,
                            maxLines = 2,
                            lineHeight = 23.sp,
                        )
                        Spacer(Modifier.height(2.dp))
                        ExText(showLine, size = 13.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant)
                        if (state.live.here(ep.id)) {
                            Spacer(Modifier.height(4.dp))
                            ExLiveCaptionText(
                                text = exLiveCaption(state.live),
                                size = 14.sp,
                                weight = FontWeight.SemiBold,
                                color = if (state.live.err) p.onSurfaceVariant else p.primary,
                                maxLines = 2,
                                lineHeight = 20.sp,
                                alignment = Alignment.TopStart,
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    val motionOn = LocalExpressiveMotion.current
                    val likeSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
                    val likeBg by animateColorAsState(
                        targetValue = if (state.liked) p.primary else p.surfaceHigh,
                        animationSpec = likeSpec,
                        label = "detailLikeBg",
                    )
                    val likeTint by animateColorAsState(
                        targetValue = if (state.liked) p.onPrimary else p.onSurfaceVariant,
                        animationSpec = likeSpec,
                        label = "detailLikeTint",
                    )
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(likeBg)
                            .exClick(onClick = { send(ExIntent.ToggleLiked) }, pressScale = 0.94f)
                            .semantics { contentDescription = if (state.liked) "取消喜欢" else "喜欢" },
                        contentAlignment = Alignment.Center,
                    ) {
                        ExSwapContent(target = state.liked, contentAlignment = Alignment.Center) { liked ->
                            ExGlyph(
                                if (liked) ExGlyphKind.HeartFilled else ExGlyphKind.Heart,
                                Modifier,
                                likeTint,
                                22.dp,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                PlayerChapters(state, send)
                Spacer(Modifier.height(6.dp))
                // 波浪进度条：播放中流动、暂停拉平，拖拽时圆点拉长为圆角柱；主题可覆盖进度样式。
                if (LocalExPlayerVisual.current?.hasThemeStyle == true) {
                    ExThemeProgressBar(
                        progress = state.progress,
                        style = LocalExPlayerVisual.current!!.progress,
                        onSeek = { f -> send(ExIntent.Seek((state.durationMs * f).toLong())) },
                        modifier = Modifier.fillMaxWidth(),
                        playing = state.isPlaying,
                    )
                } else {
                    ExWavySeekBar(
                        progress = state.progress,
                        onSeek = { f -> send(ExIntent.Seek((state.durationMs * f).toLong())) },
                        playing = state.isPlaying,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ExText(ExFormat.clock(state.positionMs), size = 13.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant)
                    ExText("-" + ExFormat.clock(state.remainingMs), size = 13.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant)
                }
                Spacer(Modifier.height(6.dp))
                if (state.mediaPlayMode != null) {
                    PlayerMusicModeRow(state, send)
                    Spacer(Modifier.height(8.dp))
                }
                val controls = LocalExPlayerVisual.current?.takeIf { it.hasThemeStyle }?.controls
                if (controls != null) {
                    ExThemeControlsRow(controls, state, send)
                } else {
                    ExpressiveTransportRow(state, send)
                }
                Spacer(Modifier.height(14.dp))
                FootRow(state, send, includeTranscript = false)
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
            val artShape = exPlayerCoverShape(LocalExPlayerVisual.current, RoundedCornerShape(4.dp))
            if (artShape != null) {
                ExCoverStage(
                    state = state,
                    ep = ep,
                    shape = artShape,
                    monoSize = 36.sp,
                    modifier = Modifier
                        .size(248.dp)
                        .shadow(20.dp, artShape, clip = false, spotColor = p.primary.copy(alpha = 0.26f)),
                    coverModifier = { shown -> Modifier.fillMaxSize().exCoverMorph(shown.show) },
                )
            }
            Spacer(Modifier.height(26.dp))
            Box(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter)) {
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
                    if (state.live.here(ep.id)) {
                        Spacer(Modifier.height(4.dp))
                        ExLiveCaptionText(
                            text = exLiveCaption(state.live),
                            size = 14.sp,
                            weight = FontWeight.SemiBold,
                            color = if (state.live.err) p.onSurfaceVariant else p.primary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            lineHeight = 20.sp,
                            alignment = Alignment.Center,
                        )
                    }
                }
                Box(Modifier.align(Alignment.TopEnd)) { HeartButton(state.liked, send, size = 40.dp, iconSize = 19.dp) }
            }
            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter)) {
                PlayerProgress(state, send)
                Spacer(Modifier.height(12.dp))
                if (state.mediaPlayMode != null) {
                    PlayerMusicModeRow(state, send)
                    Spacer(Modifier.height(10.dp))
                }
                val controls = LocalExPlayerVisual.current?.takeIf { it.hasThemeStyle }?.controls
                if (controls != null) {
                    ExThemeControlsRow(controls, state, send)
                } else {
                    FiveKeyTransport(state, send)
                }
                Spacer(Modifier.height(14.dp))
                FootRow(state, send, includeTranscript = false)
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
    val motion = LocalExpressiveMatter.current
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(state.isPlaying, motion) {
        if (!motion) {
            rotation.snapTo(0f)
            return@LaunchedEffect
        }
        if (!state.isPlaying) return@LaunchedEffect
        while (true) {
            rotation.animateTo(rotation.value + 360f, tween(Motion.SPIN_LOOP, easing = Motion.Linear))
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
            val visual = LocalExPlayerVisual.current
            val coverShape = exPlayerCoverShape(visual, CircleShape)
            if (coverShape != null) {
                Box(Modifier.size(300.dp).shadow(24.dp, coverShape, clip = false, spotColor = p.primary.copy(alpha = 0.30f))) {
                    ExCoverStage(
                        state = state,
                        ep = ep,
                        shape = coverShape,
                        monoSize = 42.sp,
                        modifier = Modifier.fillMaxSize(),
                        coverModifier = { shown ->
                            Modifier.fillMaxSize().exCoverMorph(shown.show).graphicsLayer { rotationZ = rotation.value }
                        },
                    )
                    // 中心轴孔：小号深色渐变点 + 内高光；方形封面覆盖时不画轴孔。
                    if (visual == null || !visual.hasThemeStyle || visual.cover == ExCoverShape.Circle || visual.cover == ExCoverShape.Disc) {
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
                }
            }
            Spacer(Modifier.height(24.dp))
            Box(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter)) {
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
                    if (state.live.here(ep.id)) {
                        Spacer(Modifier.height(4.dp))
                        ExLiveCaptionText(
                            text = exLiveCaption(state.live),
                            size = 14.sp,
                            weight = FontWeight.SemiBold,
                            color = if (state.live.err) p.onSurfaceVariant else p.primary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            lineHeight = 20.sp,
                            alignment = Alignment.Center,
                        )
                    }
                }
                Box(Modifier.align(Alignment.TopEnd)) { HeartButton(state.liked, send, size = 40.dp, iconSize = 19.dp) }
            }
            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter)) {
                PlayerProgress(state, send)
                Spacer(Modifier.height(12.dp))
                if (state.mediaPlayMode != null) {
                    PlayerMusicModeRow(state, send)
                    Spacer(Modifier.height(10.dp))
                }
                val controls = LocalExPlayerVisual.current?.takeIf { it.hasThemeStyle }?.controls
                if (controls != null) {
                    ExThemeControlsRow(controls, state, send)
                } else {
                    FiveKeyTransport(state, send)
                }
                Spacer(Modifier.height(12.dp))
                FootRow(state, send, includeTranscript = false)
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
    val visual = LocalExPlayerVisual.current
    val customBackdrop = visual?.rendersBackdropLayer == true
    val showLine = listOf(ep.show.name, ep.numberLabel).filter { it.isNotEmpty() }.joinToString(" · ")
    Box(modifier.fillMaxSize().then(if (customBackdrop) Modifier else Modifier.background(p.surface))) {
        // 整屏封面色：放大封面 + 72dp 模糊（Android 12+ 真实高斯模糊；更低版本降透明度退成暗纹）。
        // 主题声明了 player_style.background=asset/cover_blur 时由 ExPlayerView 外层铺背景，这里只留可读性薄纱。
        val blurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        if (!customBackdrop) {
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
        } else {
            val coverBlur = visual?.background == ExPlayerBackgroundMode.CoverBlur
            val veil = when {
                p.dark && coverBlur -> 0.24f
                p.dark -> 0.48f
                coverBlur -> 0.26f
                else -> 0.54f
            }
            Box(Modifier.matchParentSize().background(p.surface.copy(alpha = veil)))
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlayerTopBar(state, send, plain = true)
            Spacer(Modifier.height(14.dp))
            val artShape = exPlayerCoverShape(LocalExPlayerVisual.current, RoundedCornerShape(4.dp))
            if (artShape != null) {
                ExCoverStage(
                    state = state,
                    ep = ep,
                    shape = artShape,
                    monoSize = 40.sp,
                    modifier = Modifier
                        .size(304.dp)
                        .shadow(30.dp, artShape, clip = false, spotColor = Color.Black.copy(alpha = 0.5f)),
                    coverModifier = { shown -> Modifier.fillMaxSize().exCoverMorph(shown.show) },
                )
            }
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
            if (state.live.here(ep.id)) {
                Spacer(Modifier.height(4.dp))
                ExLiveCaptionText(
                    text = exLiveCaption(state.live),
                    size = 15.sp,
                    weight = FontWeight.SemiBold,
                    color = if (state.live.err) p.onSurfaceVariant else p.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    lineHeight = 21.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                    alignment = Alignment.Center,
                )
            }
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
                if (state.mediaPlayMode != null) {
                    PlayerMusicModeRow(state, send)
                    Spacer(Modifier.height(8.dp))
                }
                val controls = LocalExPlayerVisual.current?.takeIf { it.hasThemeStyle }?.controls
                if (controls != null) {
                    ExThemeControlsRow(
                        controls = controls,
                        state = state,
                        send = send,
                        tint = p.onSurface,
                        activeTint = p.primary,
                        playContainer = p.onSurface,
                        playContent = p.surface,
                    )
                } else {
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
                }
                Spacer(Modifier.height(14.dp))
                FootRow(state, send, includeTranscript = true)
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

