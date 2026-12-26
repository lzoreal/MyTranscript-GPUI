package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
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
) {
    val motionOn = LocalExpressiveMotion.current && state.motion
    val queue = state.queue
    val nextEp = if (!motionOn) null else {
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
                    } + fadeIn(tween(Motion.CONTROL))
                    val outT = slideOutVertically(tween(Motion.EXIT, easing = Motion.Accel)) {
                        with(density) { Signature.swapOffsetDp(1f, incoming = false).dp.roundToPx() }
                    } + fadeOut(tween(Motion.FAST))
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