@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.myt.cover.ui.motion

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SharedTransitionScope.ResizeMode
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.myt.cover.model.Show
import com.myt.cover.ui.LocalCoverLoader
import com.myt.cover.ui.Motion

/** 共享元素键前缀：同一实体在两端必须使用完全一致的 key。 */
internal const val SHARED_COVER_SHOW = "cover-show"
internal const val SHARED_COVER_PLAYER = "cover-player"

/**
 * Motion 3.0 S4：共享封面 bounds 过渡。
 * 仅在 [Motion.enabled] 且两端都拿到真实封面（[peek] 非空）、由 [SharedTransitionLayout] 提供作用域时启用；
 * 否则返回 [Modifier]，调用方照常走普通页面转场，不产生额外布局/绘制开销。
 */
@Composable
internal fun rememberSharedCoverBounds(
    shared: SharedTransitionScope?,
    animatedScope: AnimatedVisibilityScope?,
    keyPrefix: String,
    show: Show,
): Modifier {
    if (shared == null || animatedScope == null || !Motion.enabled()) return Modifier
    // peek 为内存缓存查询；封面尚未就绪时跳过共享元素，避免把占位缩写文字当作封面飞入。
    if (LocalCoverLoader.current.peek(show) == null) return Modifier
    return with(shared) {
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState("$keyPrefix-${show.id}"),
            animatedVisibilityScope = animatedScope,
            enter = fadeIn(tween(Motion.BASE, easing = Motion.Decel)),
            exit = fadeOut(tween(Motion.EXIT, easing = Motion.Accel)),
            resizeMode = ResizeMode.ScaleToBounds(),
            renderInOverlayDuringTransition = true,
        )
    }
}