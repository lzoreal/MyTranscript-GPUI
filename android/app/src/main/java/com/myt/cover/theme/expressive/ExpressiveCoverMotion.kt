@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SharedTransitionScope.ResizeMode
import androidx.compose.animation.core.SpringSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import com.myt.cover.model.Show
import com.myt.cover.ui.motion.Matter
import com.myt.cover.ui.motion.typed

/** 根节点 [androidx.compose.animation.SharedTransitionLayout] 的作用域；演示/单测未包时返回 null，封面退回静态绘制。 */
val LocalExSharedTransition = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** 当前页面的 [AnimatedVisibilityScope]（由 ExpressiveApp 的 AnimatedContent 传入），共享元素进出场必须挂靠它。 */
val LocalExTransitionScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

private val CoverBoundsSpring: SpringSpec<Rect> = Matter.Settle.typed()

/**
 * 封面连续形变（实体动效语言·牵引 Pull）。
 *
 * 同一张封面在 Hero 封面、迷你胶囊圆封面、播放页封面三处使用同一个共享 key：
 * 换页时只有同一块封面在两端之间移动与缩放（落位用 [Matter.Settle]），不交叉淡入淡出；
 * 自研母题「封面接力」（借连续身份机制，不属拟物开关）：首页 Hero、迷你胶囊、播放页的同一张封面
 * 跨页时只有这一块实体连续移动与缩放（落位用 [Matter.Settle]），文字与按钮各自淡走。
 * 关闭「界面动效」（[LocalExpressiveMotion] 为 false）或缺少共享作用域时原样返回，两端各自淡入淡出。
 *
 * 同一屏里若已有另一处实体占用同一个 key（例如首页 Hero 与迷你胶囊恰好是同一档节目），
 * 调用方要通过 [enabled] 只让其中一个参与，避免同一 key 重复。
 */
@Composable
fun Modifier.exCoverMorph(
    show: Show,
    enabled: Boolean = true,
    motion: Boolean = LocalExpressiveMotion.current,
): Modifier {
    if (!enabled || !motion) return this
    val shared = LocalExSharedTransition.current ?: return this
    val scope = LocalExTransitionScope.current ?: return this
    return with(shared) {
        this@exCoverMorph.sharedBounds(
            sharedContentState = rememberSharedContentState("ex-cover-${show.id}"),
            animatedVisibilityScope = scope,
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            boundsTransform = { _, _ -> CoverBoundsSpring },
            resizeMode = ResizeMode.ScaleToBounds(),
            renderInOverlayDuringTransition = true,
        )
    }
}