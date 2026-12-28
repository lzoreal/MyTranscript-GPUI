package com.myt.cover.feature.ui

import android.view.Window
import androidx.annotation.VisibleForTesting

/**
 * 高刷请求：优先保持当前分辨率，切到该分辨率下面板支持的最高刷新率（不再封顶 120Hz）。
 * 120Hz 面板拿到 120Hz，144/165/240Hz 面板直接拿到各自最高档，让动效获得更多物理帧。
 */
object RefreshRateController {
    /** 不再人为封顶；用 Float.MAX_VALUE 表示「面板最高档」，显式传入低 cap 仍可降刷省电。 */
    const val MAX_TARGET_HZ = Float.MAX_VALUE
    /**
     * 省电档上限（60Hz）：保留为 [apply] 的 capHz 选项与单测覆盖；
     * 前台运行不再定时自动降到这一档，避免每次交互都触发 60↔120 显示模式切换。
     */
    const val LOW_TARGET_HZ = 60f

    data class Mode(val modeId: Int, val width: Int, val height: Int, val refreshRate: Float)

    @VisibleForTesting
    fun chooseBestMode(
        modes: List<Mode>,
        currentWidth: Int,
        currentHeight: Int,
        capHz: Float = MAX_TARGET_HZ,
    ): Mode? {
        if (modes.isEmpty()) return null
        val sameResolution = modes.filter { it.width == currentWidth && it.height == currentHeight }
        val pool = sameResolution.ifEmpty { modes }
        val capped = pool.filter { it.refreshRate <= capHz + 0.5f }
        val candidates = when {
            capped.isNotEmpty() -> capped
            // 低刷上限下该分辨率没有 ≤cap 的档位：选最接近上限的最低档，而不是反而跳最高刷。
            capHz < MAX_TARGET_HZ -> pool.minByOrNull { it.refreshRate }?.let { listOf(it) } ?: pool
            else -> pool
        }
        return candidates.maxByOrNull { it.refreshRate }
    }

    /** 在当前 Window 上请求最佳显示模式与帧率；[capHz] 可按场景降到 60Hz 省电；失败时静默回退系统默认。 */
    fun apply(window: Window, capHz: Float = MAX_TARGET_HZ) {
        runCatching {
            val display = window.windowManager.defaultDisplay
            val current = display.mode
            val modes = display.supportedModes.map {
                Mode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate)
            }
            val best = chooseBestMode(modes, current.physicalWidth, current.physicalHeight, capHz) ?: return@runCatching
            val attrs = window.attributes
            attrs.preferredDisplayModeId = best.modeId
            attrs.preferredRefreshRate = best.refreshRate
            window.attributes = attrs
        }
    }

    /** 离开前台时恢复进入前的显示模式，避免把高刷偏好带到其他应用。 */
    fun restore(window: Window, previousPreferredModeId: Int) {
        runCatching {
            val attrs = window.attributes
            attrs.preferredDisplayModeId = previousPreferredModeId
            attrs.preferredRefreshRate = 0f
            window.attributes = attrs
        }
    }
}