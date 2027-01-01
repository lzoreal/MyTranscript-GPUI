package com.myt.cover.ui.motion

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.myt.cover.ui.Motion

/**
 * 全应用共享的"氛围动画"时钟（Motion 3.0 P0-1）：
 * - 等化器 3 条 + 骨架 1 条，整个应用最多同时存在这 4 条无限动画；
 *   改造前每个 [com.myt.cover.ui.EqualizerBars] 实例各建 1 个 InfiniteTransition + 3 条 animateFloat，
 *   每个 [com.myt.cover.ui.SkeletonBlock] 各建 1 条（阅读页加载即 3 条）。
 * - 引用计数：没有任何组件登记使用时完全不组合 InfiniteTransition → 0 帧、0 协程。
 * - 消费方只在 graphicsLayer / draw 阶段读取 State<Float>，动画期间不触发重组。
 */
class AmbientMotion {
    private var users = 0

    /** 是否有组件正在使用氛围动画（由 AmbientMotionHost 读取以决定是否组合 InfiniteTransition）。 */
    var active: Boolean by mutableStateOf(false)
        private set

    private var clock: AmbientClock? by mutableStateOf(null)

    /** 等化器三条相位（0.42..1）；无宿主或无人使用时为 null，调用方走静态三段。 */
    val equalizer: Array<State<Float>>? get() = clock?.bars

    /** 骨架呼吸（0.4..0.8）；无宿主或无人使用时为 null。 */
    val skeleton: State<Float>? get() = clock?.skeleton

    internal fun acquire() {
        users += 1
        if (!active) active = true
    }

    internal fun release() {
        users = (users - 1).coerceAtLeast(0)
        if (users == 0 && active) active = false
    }

    internal fun bind(next: AmbientClock?) {
        clock = next
    }
}

/** 共享时钟的 State 束；按 State 实例做相等判断，宿主无意义重组时不会引发消费方重组。 */
class AmbientClock(
    val bars: Array<State<Float>>,
    val skeleton: State<Float>,
) {
    override fun equals(other: Any?): Boolean {
        if (other !is AmbientClock) return false
        return skeleton === other.skeleton &&
            bars.size == other.bars.size &&
            bars.indices.all { bars[it] === other.bars[it] }
    }

    override fun hashCode(): Int = skeleton.hashCode()
}

val LocalAmbientMotion = compositionLocalOf<AmbientMotion?> { null }

/**
 * 氛围动画宿主：只应在根组合处出现一次（AppRoot）。
 * 仅在 [AmbientMotion.active] 为 true 时组合 InfiniteTransition（BREATH 560ms、逐条错峰 140ms/110ms，参数与旧实现一致）。
 */
@Composable
fun AmbientMotionHost(content: @Composable () -> Unit) {
    val motion = remember { AmbientMotion() }
    if (motion.active) {
        val transition = rememberInfiniteTransition(label = "ambientMotion")
        val bars = Array(3) { i ->
            transition.animateFloat(
                initialValue = 0.42f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = Motion.BREATH + i * Motion.BREATH_STEP,
                        easing = Motion.Breathe,
                    ),
                    repeatMode = RepeatMode.Reverse,
                    initialStartOffset = StartOffset(i * 110),
                ),
                label = "equalizerBar$i",
            )
        }
        val skeleton = transition.animateFloat(
            initialValue = 0.4f,
            targetValue = 0.8f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = Motion.BREATH, easing = Motion.Breathe),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "skeletonPulse",
        )
        motion.bind(AmbientClock(bars, skeleton))
    } else {
        motion.bind(null)
    }
    CompositionLocalProvider(LocalAmbientMotion provides motion) { content() }
}

/**
 * 在组合内登记对氛围时钟的使用（无人使用时宿主自动停表）。
 * 只在需要动画的组件里调用；[enabled] 为 false 时不登记。
 */
@Composable
fun rememberAmbientMotionUser(motion: AmbientMotion?, enabled: Boolean): Boolean {
    val use = enabled && motion != null
    if (use && motion != null) {
        DisposableEffect(motion) {
            motion.acquire()
            onDispose { motion.release() }
        }
    }
    return use
}