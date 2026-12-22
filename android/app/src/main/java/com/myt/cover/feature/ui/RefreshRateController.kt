package com.myt.cover.feature.ui

import android.view.Window
import androidx.annotation.VisibleForTesting

/**
 * 高刷请求：优先保持当前分辨率，切到该分辨率下支持的最高刷新率（最高封顶 120Hz）。
 * 真机 120Hz 面板会拿到 120Hz 模式；只有 90/60Hz 的设备则拿到其最高档。
 */
object RefreshRateController {
    const val MAX_TARGET_HZ = 120f

    data class Mode(val modeId: Int, val width: Int, val height: Int, val refreshRate: Float)

    @VisibleForTesting
    fun chooseBestMode(modes: List<Mode>, currentWidth: Int, currentHeight: Int): Mode? {
        if (modes.isEmpty()) return null
        val sameResolution = modes.filter { it.width == currentWidth && it.height == currentHeight }
        val pool = sameResolution.ifEmpty { modes }
        val capped = pool.filter { it.refreshRate <= MAX_TARGET_HZ + 0.5f }
        val candidates = capped.ifEmpty { pool }
        return candidates.maxByOrNull { it.refreshRate }
    }

    /** 在当前 Window 上请求最佳显示模式与帧率；失败时静默回退系统默认。 */
    fun apply(window: Window) {
        runCatching {
            val display = window.windowManager.defaultDisplay
            val current = display.mode
            val modes = display.supportedModes.map {
                Mode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate)
            }
            val best = chooseBestMode(modes, current.physicalWidth, current.physicalHeight) ?: return@runCatching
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