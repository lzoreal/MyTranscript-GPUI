package com.myt.cover.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateTo
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 墙面（封面墙 / 电台墙）惯性滑行的纯运动学实现（Motion 3.0 S7）。
 * 逐帧把 splineBasedDecay 的位置写入调用方的 State（绘制阶段读取 → 0 重组）：
 * x / y 两条衰减并行跑，各自按真实抬手速度自然停下。
 */
internal suspend fun flingWallOffsets(
    decay: DecayAnimationSpec<Float>,
    startX: Float,
    startY: Float,
    velocityX: Float,
    velocityY: Float,
    writeX: (Float) -> Unit,
    writeY: (Float) -> Unit,
) = coroutineScope {
    val stateX = AnimationState(initialValue = startX, initialVelocity = velocityX)
    val stateY = AnimationState(initialValue = startY, initialVelocity = velocityY)
    launch { stateX.animateDecay(decay) { writeX(value) } }
    launch { stateY.animateDecay(decay) { writeY(value) } }
}

/** 同时把 x / y 两个偏移从 (fromX, fromY) 弹簧到 (toX, toY)，逐帧写回 State。 */
internal suspend fun animateWallOffsets(
    fromX: Float,
    fromY: Float,
    toX: Float,
    toY: Float,
    spec: AnimationSpec<Float>,
    writeX: (Float) -> Unit,
    writeY: (Float) -> Unit,
) = coroutineScope {
    val ax = Animatable(fromX)
    val ay = Animatable(fromY)
    launch { ax.animateTo(toX, spec) { writeX(value) } }
    launch { ay.animateTo(toY, spec) { writeY(value) } }
}