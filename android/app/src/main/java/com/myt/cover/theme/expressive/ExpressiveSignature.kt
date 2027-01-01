package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.Motion
import com.myt.cover.ui.motion.Signature

/**
 * 自研母题「后排下一集」：播放页当前封面背后露出下一集封面的顶边 [Signature.NEXT_PEEK_DP]，
 * 换集时旧封面向上抬走、新封面从下方落位（位移 ≤ [Signature.SWAP_DISTANCE_DP]，接近临界阻尼）。
 *
 * - 下一集与「下一集」按钮同源：先看手动队列里的下一条，队列没有则退回同节目里的下一集（与 VM skipEpisode 一致）；
 * - 受「界面动效」开关控制（默认开），与「拟物动效」开关无关；
 * - 后排封面不参与共享元素接力（不挂 [exCoverMorph]），不与当前封面的共享 key 冲突。
 */
@Composable
internal fun ExCoverStage(
    state: ExUiState,
    ep: ExEpisode,
    shape: Shape,
    monoSize: TextUnit,
    modifier: Modifier = Modifier,
    coverModifier: @Composable (ExEpisode) -> Modifier,
    showNextPeek: Boolean = true,
) {
    val motionOn = LocalExpressiveMotion.current && state.motion
    val queue = state.queue
    val nextEp = if (!motionOn || !showNextPeek) null else {
        val queueNext = Signature.nextEpisodeId(queue.map { it.id }, ep.id)
            ?.let { id -> queue.firstOrNull { it.id == id } }
        queueNext ?: run {
            val siblings = state.episodes.filter { it.show.id == ep.show.id }
            val i = siblings.indexOfFirst { it.id == ep.id }
            if (i >= 0 && i + 1 < siblings.size) siblings[i + 1] else null
        }
    }
    val density = LocalDensity.current
    Box(modifier, contentAlignment = Alignment.Center) {
        if (nextEp != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("ex-next-peek")
                    .graphicsLayer {
                        // 以后排顶边为锚点收窄，再整体上抬 8dp：顶边明确露在主封面之上，两侧也略内收。
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        translationY = with(density) { (-Signature.NEXT_PEEK_DP).dp.toPx() }
                        scaleX = Signature.NEXT_PEEK_SCALE
                        scaleY = Signature.NEXT_PEEK_SCALE
                        alpha = Signature.NEXT_PEEK_ALPHA
                    },
            ) {
                ExCover(
                    show = nextEp.show,
                    shape = shape,
                    monoSize = monoSize,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (!motionOn) {
            ExCover(show = ep.show, shape = shape, monoSize = monoSize, modifier = coverModifier(ep))
        } else {
            AnimatedContent(
                targetState = ep,
                contentKey = { it.id },
                transitionSpec = {
                    // 位移取自 [Signature.swapOffsetDp]：新集从下方 ≤18dp 落位，旧集抬走 ≤18dp，渐隐渐显。
                    val inT = slideInVertically(tween(Motion.BASE, easing = Motion.Decel)) {
                        with(density) { Signature.swapOffsetDp(0f, incoming = true).dp.roundToPx() }
                    } + fadeIn(tween(Motion.CONTROL, easing = Motion.Decel))
                    val outT = slideOutVertically(tween(Motion.EXIT, easing = Motion.Accel)) {
                        with(density) { Signature.swapOffsetDp(1f, incoming = false).dp.roundToPx() }
                    } + fadeOut(tween(Motion.FAST, easing = Motion.Accel))
                    inT togetherWith outT
                },
                label = "exCoverSwap",
                modifier = Modifier.fillMaxSize(),
            ) { shown ->
                ExCover(show = shown.show, shape = shape, monoSize = monoSize, modifier = coverModifier(shown))
            }
        }
    }
}

/** 电台换台推进：换台后邻标从场外推进到只露 12dp，落位后归零；关闭界面动效时直接落位。 */
@Composable
internal fun rememberNeighborAdvance(key: Any, enabled: Boolean): Float {
    val advance = remember { Animatable(1f) }
    LaunchedEffect(key, enabled) {
        if (!enabled) {
            advance.snapTo(1f)
            return@LaunchedEffect
        }
        advance.snapTo(0f)
        advance.animateTo(1f, tween(Motion.BASE, easing = Motion.Decel))
    }
    return advance.value
}

/**
 * 自研母题「句带换气」：播放换句时整条文字带沿行进方向先多走 [Signature.LINE_SHIFT_DP] 再回到 0，
 * 只做 ≤6dp 的纵向跟位，不弹跳；同句、首次进入或关闭界面动效时恒为 0。
 * 返回 [Animatable]，调用方在 `graphicsLayer {}` 里读 `.value`（只在绘制阶段读，不触发重组）。
 */
@Composable
internal fun rememberLineBreathShift(current: Int, enabled: Boolean): Animatable<Float, AnimationVector1D> {
    val shift = remember { Animatable(0f) }
    var prev by remember { mutableIntStateOf(current) }
    LaunchedEffect(current, enabled) {
        val start = if (enabled) Signature.lineBreathStart(prev, current) else 0f
        prev = current
        if (start == 0f) {
            if (!enabled) shift.snapTo(0f)
            return@LaunchedEffect
        }
        shift.snapTo(start)
        shift.animateTo(0f, tween(Motion.BASE, easing = Motion.Decel))
    }
    return shift
}

/**
 * 本集书签里刚刚新增的那一条的起点秒数（用于触发一次「书签落页」；已有书签与首次进入返回 null）。
 * 换集或书签列表整体变化时重新比对；没有新增时保留上一次结果，避免落页动画被中途打断。
 */
@Composable
internal fun rememberFreshBookmarkStart(episodeId: String?, bookmarks: List<ExBookmarkItem>): Double? {
    val marks = remember(bookmarks, episodeId) {
        bookmarks.filter { it.episodeId == episodeId }.map { it.startSec }
    }
    var known by remember(episodeId) { mutableStateOf<List<Double>?>(null) }
    var fresh by remember(episodeId) { mutableStateOf<Double?>(null) }
    LaunchedEffect(marks, episodeId) {
        val prev = known
        if (prev != null) {
            fresh = marks.firstOrNull { m -> prev.none { kotlin.math.abs(it - m) < 0.05 } }
        }
        known = marks
    }
    return fresh
}

/**
 * 自研母题「书签落页」：文字稿某句被加为书签后，书签从上方 14dp 落到该行时间戳下方，渐显并落定；
 * 已有书签（[animate]=false）直接落定，取消书签立即移除；关闭界面动效时直接落定。
 * [markKey] 变化（专注模式切句复用同一节点）时重置动画状态。
 */
@Composable
internal fun ExBookmarkPin(
    marked: Boolean,
    animate: Boolean,
    motionOn: Boolean,
    modifier: Modifier = Modifier,
    markKey: Any? = Unit,
) {
    if (!marked) return
    val p = exPalette()
    val density = LocalDensity.current
    val drop = remember(markKey) { Animatable(if (animate && motionOn) 0f else 1f) }
    LaunchedEffect(animate, motionOn, markKey) {
        if (animate && motionOn) {
            drop.snapTo(0f)
            drop.animateTo(1f, tween(Motion.BASE, easing = Motion.Decel))
        } else {
            drop.snapTo(1f)
        }
    }
    Box(
        modifier = modifier
            .size(16.dp)
            .testTag("ex-bookmark-pin")
            .semantics { contentDescription = "已加书签" }
            .graphicsLayer {
                val f = Signature.bookmarkDrop(drop.value)
                translationY = with(density) { f.offsetDp.dp.toPx() }
                alpha = f.alpha
                scaleX = f.scale
                scaleY = f.scale
            },
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(MpIconKind.Bookmark, Modifier.size(12.dp), p.primary)
    }
}