package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.cleanCombinedClick

private val VideoBadgeBg = Color.Black.copy(alpha = 0.52f)
private val VideoProgressScrim = Brush.verticalGradient(
    listOf(Color.Transparent, Color.Black.copy(alpha = 0.66f))
)
private val VideoPlayInk = Color(0xFF111111)

private data class VideoSubtitleState(
    val loading: Boolean,
    val error: String?,
    val empty: Boolean,
)

/**
 * 视频播放页（对应经典 VideoScreen）：16:9 舞台（真实视频画面 / 无视频封面兜底 / 播放键 / 失败重试 / 缓冲 /
 * 进度与时间）、标题与元信息、动作键行（分享 / 下载 / 从头播放 / 字幕样式 / 打开播放页）、当前句前后 4 行字幕窗。
 * 真实视频画面由宿主注入 [videoPlayer]（media3 Player）；为空时舞台保留黑底与全部叠加控件，不伪造画面。
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ExVideoView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    videoPlayer: Player? = null,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val v = state.video
    val readerMetrics = exReaderMetrics(state.readerFontSp, state.readerLead, state.readerParaDp)
    val fontScale = readerMetrics.scale
    val leadScale = readerMetrics.leadScale
    Column(modifier = modifier.fillMaxSize().padding(contentPadding)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ExIconButton(
                icon = MpIconKind.Back,
                contentDescription = "返回",
                onClick = { send(ExIntent.Back) },
                size = 42.dp,
                iconSize = 19.dp,
                glass = false,
                tint = p.onSurface,
            )
            ExText(
                text = "视频播放",
                size = 12.5.sp,
                weight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                color = p.onSurfaceVariant,
            )
        }
        if (v == null) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                ExText(text = "这一集不可用", size = 14.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            }
            return@Column
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            // ---- 16:9 舞台 ----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ExPageGutter)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.Black),
            ) {
                if (v.hasVideo) {
                    if (videoPlayer != null) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                                    setKeepContentOnPlayerReset(true)
                                }
                            },
                            update = { view -> view.player = videoPlayer },
                            onRelease = { view -> view.player = null },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    StageBadge(MpIconKind.Play, "视频", Modifier.align(Alignment.TopStart).padding(12.dp))
                    val motionOn = LocalExpressiveMotion.current
                    val overlayEnter = if (motionOn) {
                        fadeIn(tween(Motion.CONTROL, easing = Motion.Decel))
                    } else {
                        EnterTransition.None
                    }
                    val overlayExit = if (motionOn) {
                        fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                    } else {
                        ExitTransition.None
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !v.playing && v.error == null,
                        modifier = Modifier.align(Alignment.Center),
                        enter = if (motionOn) {
                            overlayEnter + scaleIn(tween(Motion.CONTROL, easing = Motion.Decel), initialScale = 0.88f)
                        } else {
                            EnterTransition.None
                        },
                        exit = if (motionOn) {
                            overlayExit + scaleOut(tween(Motion.EXIT, easing = Motion.Accel), targetScale = 0.88f)
                        } else {
                            ExitTransition.None
                        },
                    ) {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .exClick(onClick = { send(ExIntent.VideoToggle) }, pressScale = 0.92f)
                                .background(Color.White.copy(alpha = 0.90f))
                                .semantics { contentDescription = "播放视频" },
                            contentAlignment = Alignment.Center,
                        ) {
                            MpIcon(MpIconKind.Play, Modifier.size(26.dp), VideoPlayInk)
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = v.error != null,
                        modifier = Modifier.align(Alignment.Center),
                        enter = overlayEnter,
                        exit = overlayExit,
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ExText(
                                text = "视频播放失败：${v.error?.take(70).orEmpty()}",
                                size = 11.5.sp,
                                weight = FontWeight.Medium,
                                color = Color.White,
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(8.dp))
                            ExChip(
                                text = "重试视频",
                                onClick = { send(ExIntent.VideoRetry) },
                                height = 32.dp,
                                horizontalPadding = 12.dp,
                            )
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = v.error == null && v.buffering,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 42.dp),
                        enter = overlayEnter,
                        exit = overlayExit,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.40f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            ExThinkingText(
                                text = "视频缓冲中…",
                                size = 11.sp,
                                weight = FontWeight.Medium,
                                color = Color.White,
                                maxLines = 1,
                                dotSize = 3.dp,
                                dotGap = 2.5.dp,
                                dotColor = Color.White.copy(alpha = 0.82f),
                            )
                        }
                    }
                    // 底部进度：渐变遮罩 + 细条 + 已播 / 总长
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(VideoProgressScrim)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        val rawFraction = (v.positionMs.toFloat() / v.durationMs.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val fraction by animateFloatAsState(
                            targetValue = rawFraction,
                            animationSpec = if (LocalExpressiveMotion.current) tween(Motion.SEEK, easing = Motion.Linear) else snap(),
                            label = "videoProgress",
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.26f))
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(fraction)
                                    .fillMaxHeight()
                                    .background(Color.White)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val tint = Color.White.copy(alpha = 0.86f)
                            ExText(ExFormat.clock(v.positionMs), size = 10.5.sp, weight = FontWeight.Medium, color = tint)
                            ExText(ExFormat.clock(v.durationMs), size = 10.5.sp, weight = FontWeight.Medium, color = tint)
                        }
                    }
                } else {
                    // 无视频流：封面渐变 + 封面片 + 「无视频」标注，不伪造画面
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.linearGradient(listOf(v.show.c1Color, Color.Black.copy(alpha = 0.92f)))),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExCover(
                            show = v.show,
                            modifier = Modifier.size(118.dp),
                            shape = RoundedCornerShape(4.dp),
                            monoSize = 30.sp,
                        )
                        StageBadge(MpIconKind.Info, "无视频", Modifier.align(Alignment.TopStart).padding(12.dp))
                    }
                }
            }

            // ---- 标题与元信息 ----
            ExText(
                text = v.title,
                size = 25.sp,
                weight = FontWeight.Bold,
                letterSpacing = (-0.2).sp,
                lineHeight = 31.sp,
                maxLines = 3,
                modifier = Modifier.padding(start = ExPageGutter, end = ExPageGutter, top = 16.dp),
            )
            ExText(
                text = v.meta,
                size = 12.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(start = ExPageGutter, end = ExPageGutter, top = 6.dp),
            )

            // ---- 动作键行 ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = ExPageGutter, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExChip(text = "分享", onClick = { send(ExIntent.ShareEpisode(v.id)) })
                ExChip(
                    text = v.downloadLabel,
                    onClick = { send(ExIntent.DownloadEpisode(v.id)) },
                    selected = v.downloaded,
                )
                if (v.hasVideo) {
                    ExChip(text = "从头播放", onClick = { send(ExIntent.VideoPlayFromStart(v.id)) })
                }
                if (state.moduleTranscript) {
                    ExChip(text = "字幕样式", onClick = { send(ExIntent.OpenReaderStyle) })
                }
                ExChip(text = "打开播放页", onClick = { send(ExIntent.OpenPlayerFromVideo(v.id)) })
            }

            // ---- 字幕 ----
            ExText(
                text = "字幕",
                size = 20.sp,
                weight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                modifier = Modifier.padding(start = ExPageGutter, end = ExPageGutter, top = 4.dp, bottom = 10.dp),
            )
            // 字幕四态（加载 / 失败 / 空 / 行列表）与当前句高亮：状态切换交叉淡化，行底色与字色平滑过渡。
            val motionOn = LocalExpressiveMotion.current
            val subtitleState = VideoSubtitleState(v.transcriptLoading, v.transcriptError, v.transcriptEmpty)
            val colorSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
            val subtitleBody: @Composable (VideoSubtitleState) -> Unit = { sub ->
                when {
                    sub.loading -> {
                        ExThinkingText(
                            text = "正在加载字幕…",
                            size = 12.5.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 10.dp),
                        )
                    }
                    sub.error != null -> {
                        Column(Modifier.padding(horizontal = ExPageGutter, vertical = 6.dp)) {
                            ExText(
                                text = sub.error,
                                size = 12.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                maxLines = 2,
                            )
                            Spacer(Modifier.height(10.dp))
                            ExChip(text = "重新加载字幕", onClick = { send(ExIntent.ReloadVideoTranscript(v.id)) })
                        }
                    }
                    sub.empty -> {
                        ExText(
                            text = "这一集没有可显示的字幕",
                            size = 13.5.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 18.dp),
                        )
                    }
                    else -> {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            v.lines.forEach { line ->
                                val active = line.active
                                val bg by animateColorAsState(
                                    targetValue = if (active) p.primary.copy(alpha = 0.14f) else p.onSurface.copy(alpha = 0.05f),
                                    animationSpec = colorSpec,
                                    label = "videoLineBg",
                                )
                                val enTint by animateColorAsState(
                                    targetValue = if (active) p.onSurface else p.onSurface.copy(alpha = 0.80f),
                                    animationSpec = colorSpec,
                                    label = "videoLineEn",
                                )
                                val zhTint by animateColorAsState(
                                    targetValue = if (active) p.onSurfaceVariant else p.onSurfaceFaint,
                                    animationSpec = colorSpec,
                                    label = "videoLineZh",
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(bg)
                                        .cleanCombinedClick(
                                            pressScale = 0.985f,
                                            highlight = 0.03f,
                                            onClick = { send(ExIntent.VideoLineClick(v.id, line.startSec)) },
                                            onLongClick = { send(ExIntent.VideoLineLongPress(line.index)) },
                                        )
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    ExText(
                                        text = line.en,
                                        size = (if (active) 15.5f else 14.5f).times(fontScale).sp,
                                        weight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        color = enTint,
                                        lineHeight = (if (active) 22f else 21f).times(fontScale * leadScale).sp,
                                        maxLines = 4,
                                        modifier = Modifier.testTag("ex-video-sub-${line.index}"),
                                    )
                                    if (line.zh != null) {
                                        ExText(
                                            text = line.zh,
                                            size = (if (active) 12.5f else 11.5f).times(fontScale).sp,
                                            weight = FontWeight.Medium,
                                            color = zhTint,
                                            lineHeight = (18f * fontScale * leadScale).sp,
                                            maxLines = 3,
                                            modifier = Modifier.padding(top = 3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (motionOn) {
                AnimatedContent(
                    targetState = subtitleState,
                    transitionSpec = {
                        fadeIn(tween(Motion.BASE, easing = Motion.Decel)) togetherWith
                            fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                    },
                    label = "exVideoSubtitle",
                ) { sub -> subtitleBody(sub) }
            } else {
                subtitleBody(subtitleState)
            }
        }
    }
}

/** 句子时间 m:ss（与经典 fmtLineTime 同口径）。 */
internal fun exLineClock(sec: Double): String {
    val total = sec.coerceAtLeast(0.0).toInt()
    return String.format(java.util.Locale.US, "%d:%02d", total / 60, total % 60)
}

/** 舞台角标：黑底半透明胶囊 + 图标 + 文案（视频 / 无视频）。 */
@Composable
private fun StageBadge(icon: MpIconKind, text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(VideoBadgeBg)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        MpIcon(icon, Modifier.size(11.dp), Color.White)
        ExText(text = text, size = 10.5.sp, weight = FontWeight.Bold, color = Color.White)
    }
}

/* ------------------------------------------------------------------ Sheets */

/** 「字幕样式」浮层：字号 / 行距 / 双语 / 跟随播放自动滚动（与主设置同源）。 */
@Composable
internal fun ReaderSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    ExSheetTitle(title = "字幕样式", closeContentDescription = "关闭字幕样式", onClose = { send(ExIntent.CloseSheet) })
    Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(bottom = 10.dp)) {
        ExReaderStyleControls(state = state, send = send)
        ExSheetLabel("字幕")
        ExSwitchRow(label = "双语", checked = state.bilingual, onCheckedChange = { send(ExIntent.SetBilingual(it)) })
        ExSheetLabel("同步")
        ExSwitchRow(
            label = "跟随播放自动滚动",
            checked = state.readerAutoScroll,
            onCheckedChange = { send(ExIntent.ToggleReaderAutoScroll) },
        )
    }
}

/** 句子长按浮层：标题「第 m:ss 这句」+ 引用英中两句 + 复制 / 记笔记 / 书签 / 从这一句朗读 / 跳到这一句。 */
@Composable
internal fun LineSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val t = state.lineTarget ?: return
    val clipboard = LocalClipboardManager.current
    ExSheetTitle(
        title = "第 ${exLineClock(t.startSec)} 这句",
        closeContentDescription = "关闭句子操作",
        onClose = { send(ExIntent.CloseSheet) },
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ExPageGutter)
            .clip(RoundedCornerShape(18.dp))
            .background(p.primary.copy(alpha = 0.10f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        ExText(
            text = t.en,
            size = 15.sp,
            weight = FontWeight.SemiBold,
            lineHeight = 22.sp,
            maxLines = 4,
        )
        if (t.zh.isNotBlank()) {
            ExText(
                text = t.zh,
                size = 12.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                lineHeight = 19.sp,
                maxLines = 3,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(top = 10.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ExSheetActionRow(MpIconKind.Book, "复制这一句") {
            clipboard.setText(AnnotatedString(t.en))
            send(ExIntent.LineCopy)
        }
        ExSheetActionRow(MpIconKind.Quote, "引用卡与分享") {
            send(ExIntent.OpenLineShare(t.episodeId, t.en, t.zh, t.startSec))
        }
        if (state.moduleNotes) {
            ExSheetActionRow(MpIconKind.Info, "记一条笔记") { send(ExIntent.LineNote) }
        }
        ExSheetActionRow(
            icon = if (t.bookmarked) MpIconKind.StarFilled else MpIconKind.Star,
            label = if (t.bookmarked) "移除书签" else "加为书签",
            tint = if (t.bookmarked) p.primary else p.onSurface,
        ) { send(ExIntent.LineBookmarkToggle) }
        ExSheetActionRow(MpIconKind.Play, "从这一句朗读") { send(ExIntent.LineJump(true)) }
        ExSheetActionRow(MpIconKind.Clock, "跳到这一句") { send(ExIntent.LineJump(false)) }
    }
}

@Composable
private fun ExSheetTitle(title: String, closeContentDescription: String, onClose: () -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 6.dp).height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(text = title, size = 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = closeContentDescription,
            onClick = onClose,
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExSheetLabel(text: String) {
    ExText(
        text = text,
        size = 11.5.sp,
        weight = FontWeight.Bold,
        letterSpacing = 1.0.sp,
        color = exPalette().onSurfaceVariant,
        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
    )
}

@Composable
private fun ExSheetActionRow(
    icon: MpIconKind,
    label: String,
    tint: Color = exPalette().onSurface,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MpIcon(icon, Modifier.size(19.dp), if (tint == p.onSurface) p.onSurfaceVariant else tint)
        ExText(text = label, size = 15.sp, weight = FontWeight.Medium, color = tint, modifier = Modifier.weight(1f))
        MpIcon(
            MpIconKind.ChevronDown,
            Modifier.size(16.dp).graphicsLayer { rotationZ = -90f },
            p.onSurfaceFaint,
        )
    }
}