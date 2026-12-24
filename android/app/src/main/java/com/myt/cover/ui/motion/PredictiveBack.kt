package com.myt.cover.ui.motion

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.myt.cover.ui.Motion
import kotlinx.coroutines.CancellationException

/**
 * 预测性返回统一原语（Motion 3.0 S3）：
 * - API 33+ 且动画开启：走 `PredictiveBackHandler`，把系统返回手势进度（0..1）交给 [onProgress]，
 *   手势取消 → [onCancel]（调用方负责 Spring 回位），手势完成 → [onCommit]。
 * - API <33 或系统关闭动画：退化为 `BackHandler`，直接 [onCommit]（不跟手但行为一致）。
 * 返回 Modifier 仅为了链式调用方便（不改变布局/绘制）。
 */
@Composable
fun Modifier.predictiveDismiss(
    enabled: Boolean,
    onProgress: (Float) -> Unit,
    onCancel: () -> Unit,
    onCommit: () -> Unit,
): Modifier {
    if (!enabled) return this
    val motionOn = Motion.enabled()
    if (Build.VERSION.SDK_INT >= 33 && motionOn) {
        PredictiveBackHandler(enabled = true) { flow ->
            try {
                flow.collect { event -> onProgress(event.progress.coerceIn(0f, 1f)) }
                onCommit()
            } catch (e: CancellationException) {
                onCancel()
                throw e
            }
        }
    } else {
        BackHandler(onBack = onCommit)
    }
    return this
}