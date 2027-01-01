package com.myt.cover.theme.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.myt.cover.ui.motion.Matter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 迷你播放条上滑时的目标：播客播放页做跟手展开，电台沿用既有整页上滑。 */
internal enum class ExPlayerPullTarget { Podcast, Radio }

/** 手指上滑多少 dp 认为走完整段行程（1 屏进度）；与底部 chrome 高度、屏幕无关，按手指行程计。 */
private const val PULL_TRAVEL_DP = 200f

/** 松手时进度达到该值，或上滑速度达到阈值，就完成展开进入播放页。 */
private const val PULL_OPEN_FRACTION = 0.32f
private const val PULL_OPEN_VELOCITY_DP = 900f

/**
 * 迷你播放条「上滑进入正在播放页」的拖拽状态：
 * - 手指拖动期间只写 [progress]，根层覆盖层在 layout / draw 阶段读取，避免逐帧重组播放页；
 * - 松手过阈值：弹簧续到 1 → [handoff] 置位并派发打开意图；否则弹回 0 收起；
 * - 电台迷你条与关闭界面动效时不做覆盖层预览，松手直接走既有转场；
 * - [skipNextSheetEnter] 是给 AnimatedContent 的一次性开关：跟手展开完成的那一帧，
 *   真实播放页直接接管（不再重播一次整页上滑）。
 */
@Stable
internal class ExPlayerPullState {
    /** 覆盖层是否在场（仅播客跟手预览）。 */
    var active by mutableStateOf(false)
        private set

    /** 0..1 展开进度；由拖拽或收尾弹簧写入。 */
    var progress by mutableFloatStateOf(0f)
        private set

    /** 迷你条在根坐标里的像素边界（由迷你条 onGloballyPositioned 上报）。 */
    var miniBounds by mutableStateOf(Rect.Zero)
        private set

    /** 展开动画已到 1，正等待真实播放页接管。 */
    var handoff by mutableStateOf(false)
        private set

    internal var target: ExPlayerPullTarget = ExPlayerPullTarget.Podcast
        private set

    /** 真实播放页接管时跳过 AnimatedContent 的整页上滑；普通布尔量，不触发重组。 */
    internal var skipNextSheetEnter: Boolean = false

    private var commitIntent: ExIntent? = null
    private var preview = false
    private var dragging = false
    private var scope: CoroutineScope? = null
    private var animJob: Job? = null

    fun attach(scope: CoroutineScope) {
        this.scope = scope
    }

    fun updateMiniBounds(bounds: Rect) {
        if (bounds.width > 0f && bounds.height > 0f && miniBounds != bounds) miniBounds = bounds
    }

    fun begin(intent: ExIntent, motionOn: Boolean) {
        if (dragging || handoff) return
        animJob?.cancel()
        commitIntent = intent
        target = if (intent is ExIntent.OpenRadioPlayer) ExPlayerPullTarget.Radio else ExPlayerPullTarget.Podcast
        preview = motionOn && target == ExPlayerPullTarget.Podcast
        dragging = true
        progress = 0f
        active = preview
    }

    /** [upPx] 为越过触控阈值后的累计上滑距离（正数=向上，负数/0=已拖回起点）。 */
    fun dragBy(upPx: Float, travelPx: Float) {
        if (!dragging) return
        progress = (upPx / travelPx).coerceIn(0f, 1f)
    }

    /** 松手：按进度 / 速度决定展开还是回弹；[onCommit] 即派发打开意图。 */
    fun release(
        velocityUpPx: Float,
        travelPx: Float,
        openVelocityPx: Float,
        onCommit: (ExIntent) -> Unit,
    ) {
        if (!dragging) return
        dragging = false
        val intent = commitIntent
        val open = progress >= PULL_OPEN_FRACTION || velocityUpPx >= openVelocityPx
        if (intent == null || !open) {
            settleBack(velocityUpPx, travelPx)
            return
        }
        if (!preview) {
            // 电台 / 关闭界面动效：不盖覆盖层，直接交回既有整页上滑或瞬时切换。
            progress = 0f
            commitIntent = null
            onCommit(intent)
            return
        }
        val sc = scope ?: run {
            progress = 0f
            active = false
            commitIntent = null
            onCommit(intent)
            return
        }
        animJob?.cancel()
        animJob = sc.launch {
            animateProgress(1f, Matter.Enter, initialVelocity = (velocityUpPx / travelPx).coerceAtLeast(0f))
            progress = 1f
            handoff = true
            skipNextSheetEnter = true
            commitIntent = null
            onCommit(intent)
        }
    }

    fun cancelDrag() {
        if (!dragging) return
        dragging = false
        settleBack(0f, 1f)
    }

    private fun settleBack(velocityUpPx: Float, travelPx: Float) {
        if (!preview) {
            progress = 0f
            active = false
            commitIntent = null
            return
        }
        val sc = scope
        animJob?.cancel()
        val initial = if (travelPx > 0f) (velocityUpPx / travelPx).coerceAtMost(0f) else 0f
        if (sc == null) {
            progress = 0f
            active = false
            commitIntent = null
            return
        }
        animJob = sc.launch {
            animateProgress(0f, Matter.Settle, initialVelocity = initial)
            progress = 0f
            active = false
            commitIntent = null
        }
    }

    private suspend fun animateProgress(target: Float, spec: SpringSpec<Float>, initialVelocity: Float) {
        Animatable(progress, visibilityThreshold = 0.0005f).animateTo(target, spec, initialVelocity = initialVelocity) {
            progress = value.coerceIn(0f, 1f)
        }
    }

    /** 真实播放页接管后收起覆盖层（在下一帧调用，保证无转场切换已经落定）。 */
    fun completeHandoff() {
        if (!handoff) return
        animJob?.cancel()
        handoff = false
        skipNextSheetEnter = false
        active = false
        progress = 0f
        commitIntent = null
        dragging = false
    }

    /** 页面被外部切走时强制收起。 */
    fun cancel() {
        animJob?.cancel()
        handoff = false
        skipNextSheetEnter = false
        active = false
        progress = 0f
        commitIntent = null
        dragging = false
    }
}

@Composable
internal fun rememberExPlayerPullState(): ExPlayerPullState {
    val scope = rememberCoroutineScope()
    val state = remember { ExPlayerPullState() }
    state.attach(scope)
    return state
}

/** 根层注入；迷你条在 [ExpressiveApp] 外单独预览 / 单测时为 null，不接管手势。 */
internal val LocalExPlayerPull = staticCompositionLocalOf<ExPlayerPullState?> { null }

/**
 * 迷你播放胶囊的竖向拖拽：越过触控阈值且方向向上才接管；
 * 横向留给胶囊自身的切集拖动，向下/未过阈值不拦截点击、长按与按钮。
 */
@Composable
internal fun Modifier.exMiniPullUp(
    pull: ExPlayerPullState?,
    send: (ExIntent) -> Unit,
    intent: () -> ExIntent,
): Modifier {
    if (pull == null) return this
    val density = LocalDensity.current
    val motionOn = LocalExpressiveMotion.current
    val currentIntent by rememberUpdatedState(intent)
    val currentSend by rememberUpdatedState(send)
    val travelPx = with(density) { PULL_TRAVEL_DP.dp.toPx() }
    val openVelocityPx = with(density) { PULL_OPEN_VELOCITY_DP.dp.toPx() }
    return this
        .onGloballyPositioned { coords -> pull.updateMiniBounds(coords.boundsInRoot()) }
        .pointerInput(pull, travelPx, motionOn, openVelocityPx) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var decided = false
                var dragging = false
                var totalDx = 0f
                var totalUp = 0f
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val dx = change.positionChange().x
                    val dy = change.positionChange().y
                    totalDx += dx
                    totalUp += -dy
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!decided) {
                        if (abs(totalDx) > slop || abs(totalUp) > slop) {
                            decided = true
                            if (totalUp > abs(totalDx) && totalUp > 0f) {
                                dragging = true
                                pull.begin(currentIntent(), motionOn)
                                pull.dragBy((totalUp - slop).coerceAtLeast(0f), travelPx)
                            } else {
                                // 横向切集或向下：让给胶囊自身的横向拖动 / 点击。
                                break
                            }
                        }
                    } else if (dragging) {
                        change.consume()
                        pull.dragBy((totalUp - slop).coerceAtLeast(0f), travelPx)
                    }
                }
                if (dragging) {
                    val velocityUp = -tracker.calculateVelocity().y
                    pull.release(velocityUp, travelPx, openVelocityPx, currentSend)
                }
            }
        }
}

/** 上滑卡片当前帧的几何（根坐标像素）：从迷你胶囊的真实边界连续长到整屏，圆角 32dp→0。 */
internal data class ExPullCardGeometry(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val radiusPx: Float,
    val alpha: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

internal fun exPullCardGeometry(
    mini: Rect,
    rootW: Float,
    rootH: Float,
    progress: Float,
    startRadiusPx: Float,
): ExPullCardGeometry {
    val p = progress.coerceIn(0f, 1f)
    val start = if (mini.width > 0f && mini.height > 0f) mini else Rect(0f, rootH * 0.86f, rootW, rootH)
    val top = lerpFloat(start.top, 0f, p)
    val left = lerpFloat(start.left, 0f, p)
    val right = lerpFloat(start.right, rootW, p)
    // 底边先停在迷你条底部（不压住 Dock），接近完成才向下铺到屏幕底，覆盖 Dock 与导航栏。
    val bottomT = smoothStep(0.78f, 1f, p)
    val bottom = lerpFloat(start.bottom, rootH, bottomT)
    val radius = startRadiusPx * (1f - smoothStep(0f, 0.86f, p))
    // 前半程保持半透毛玻璃质感（能透出底层首页与迷你条），接近中后段才完全不透明。
    val alpha = smoothStep(0f, 0.42f, p)
    return ExPullCardGeometry(left, top, right, bottom, radius, alpha)
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction

private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * 根层拖拽预览：把真实播放页（当前播放样式）整屏排好，裁进一张从迷你条边界连续长到全屏的圆角卡片里。
 * 进度只在 offset / graphicsLayer / layout 阶段读取，拖拽全程不重组播放页；几何、圆角、透明度同帧联动。
 * 到 p=1 时与真实播放页同尺寸同配色，可直接无转场接管。
 */
@Composable
internal fun ExPlayerPullOverlay(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    pull: ExPlayerPullState,
    statusTop: Dp,
    navBottom: Dp,
    previewChrome: ExpressiveChrome,
) {
    if (!pull.active || pull.target != ExPlayerPullTarget.Podcast) return
    if (state.nowPlaying == null || state.view.isPlayerSheetViewForPull()) return
    CompositionLocalProvider(
        LocalExpressiveChrome provides previewChrome,
        LocalExBackdrop provides null,
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().testTag("ex-player-pull-overlay"),
        ) {
            val rootW = constraints.maxWidth
            val rootH = constraints.maxHeight
            val density = LocalDensity.current
            val startRadiusPx = with(density) { 32.dp.toPx() }
            val mini = pull.miniBounds
            val surface = exPalette().surface
            Box(
                modifier = Modifier
                    .offset {
                        val g = exPullCardGeometry(mini, rootW.toFloat(), rootH.toFloat(), pull.progress, startRadiusPx)
                        IntOffset(g.left.roundToInt(), g.top.roundToInt())
                    }
                    .graphicsLayer {
                        val g = exPullCardGeometry(mini, rootW.toFloat(), rootH.toFloat(), pull.progress, startRadiusPx)
                        shape = RoundedCornerShape(g.radiusPx)
                        clip = true
                        alpha = g.alpha
                    }
                    .layout { measurable, _ ->
                        val g = exPullCardGeometry(mini, rootW.toFloat(), rootH.toFloat(), pull.progress, startRadiusPx)
                        val placeable = measurable.measure(Constraints.fixed(rootW, rootH))
                        val w = g.width.roundToInt().coerceAtLeast(1)
                        val h = g.height.roundToInt().coerceAtLeast(1)
                        layout(w, h) { placeable.place(0, 0) }
                    },
            ) {
                Box(Modifier.fillMaxSize().background(surface)) {
                    ExPlayerView(
                        state = state,
                        send = send,
                        contentPadding = PaddingValues(top = statusTop, bottom = navBottom + 8.dp),
                    )
                }
            }
        }
    }
}

private fun ExView.isPlayerSheetViewForPull(): Boolean = when (this) {
    ExView.Player, ExView.Transcript, ExView.Video, ExView.Cards -> true
    else -> false
}
