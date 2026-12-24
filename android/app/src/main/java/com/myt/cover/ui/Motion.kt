package com.myt.cover.ui

import android.provider.Settings as AndroidSettings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myt.cover.model.Screen
import kotlinx.coroutines.delay

/**
 * 动效 token（2026-12-24 收紧：以「点按到新页可读」≤260ms 为目标）。
 * 原地微交互 120ms、浮层/换页 220ms、列表逐项 320ms、整页推入 220ms、错峰 14ms×最多 4 项。
 */
object Motion {
    /** 按压 / 高亮即时反馈。 */
    const val PRESS = 110
    /** 原地微交互。 */
    const val FAST = 120
    /** 浮层 / 页内状态退场：比进场更快，避免拖住下一页。 */
    const val EXIT = 150
    /** 开关、滑块等控件状态切换。 */
    const val CONTROL = 160
    /** 浮层 / 换页进场。 */
    const val BASE = 220
    /** 列表逐项进场。 */
    const val SLOW = 320
    /** 封面染色整屏换色（颜色大面变化可略慢于位移）。 */
    const val TINT = 380
    /** 进度 / 拖动平滑（线性跟随，非界面转场）。 */
    const val SEEK = 480
    /** 均衡器呼吸周期基值与逐条错峰。 */
    const val BREATH = 560
    const val BREATH_STEP = 140
    const val PAGE = 220
    const val STEP = 14
    const val MAX_STAGGER = 4

    val Std = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val Decel = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val Accel = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val Pop = CubicBezierEasing(0.34f, 1.4f, 0.5f, 1f)

    /** 系统关闭动画（开发者选项动画缩放 0 / 无障碍减弱动效）时保留状态变化、去掉位移与回弹。 */
    @Composable
    fun enabled(): Boolean {
        val context = LocalContext.current
        return remember(context) {
            runCatching {
                AndroidSettings.Global.getFloat(
                    context.contentResolver,
                    AndroidSettings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                ) > 0f
            }.getOrDefault(true)
        }
    }
}

/** 路由深度对齐原型 motion.js（tab=0，一级=1，详情=2，阅读/视频=3）。 */
fun Screen.motionDepth(): Int = when (this) {
    Screen.Wall, Screen.Radio -> 0
    is Screen.ShowDetail, is Screen.EpisodeDetail -> 2
    is Screen.Reader, is Screen.Video -> 3
    else -> 1
}

/** 列表前 8 项逐项进场：26ms 错峰 + 360ms decel 淡入上移 12dp；第 9 项起直接呈现。 */
fun Modifier.fadeUpEnter(
    index: Int = 0,
    key: Any? = Unit,
    lift: Dp = 12.dp,
): Modifier = composed {
    val motionOn = Motion.enabled()
    val active = motionOn && index in 0 until Motion.MAX_STAGGER
    var started by remember(key) { mutableStateOf(!active) }
    LaunchedEffect(key, active) {
        if (active && !started) {
            val delayMs = index * Motion.STEP
            if (delayMs > 0) delay(delayMs.toLong())
            started = true
        } else if (!active) {
            started = true
        }
    }
    val progress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (active) Motion.SLOW else 0,
            easing = Motion.Decel,
        ),
        label = "fadeUpEnter",
    )
    val liftPx = with(LocalDensity.current) { lift.toPx() }
    graphicsLayer {
        alpha = progress
        translationY = liftPx * (1f - progress)
    }
}

/** 选中瞬间回弹（scale .88 → 1，240ms spring），替代颜色硬切；首帧默认选中不触发。 */
fun Modifier.popWhenSelected(selected: Boolean): Modifier = composed {
    val motionOn = Motion.enabled()
    val scale = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(selected) {
        if (first) {
            first = false
        } else if (motionOn) {
            if (selected) {
                scale.snapTo(0.88f)
                scale.animateTo(1f, tween(Motion.BASE, easing = Motion.Pop))
            } else if (scale.value != 1f) {
                scale.animateTo(1f, tween(Motion.FAST, easing = Motion.Std))
            }
        }
    }
    graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}