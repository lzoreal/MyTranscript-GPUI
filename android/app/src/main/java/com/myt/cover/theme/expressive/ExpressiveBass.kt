package com.myt.cover.theme.expressive

import android.media.audiofx.Visualizer
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 低音包络：文字稿的流动底层随 `--bass`（0..1）呼吸，数据来源分两级：
 * 1. 真实播放：把 `AudioTrack.audioSessionId`（media3 / ExoPlayer 的 audioSessionId）交给 [VisualizerBass]，
 *    从 20–120Hz 频段能量读包络；
 * 2. 无真实音频（样张预览、会话不可读）：退回 [ExpressiveBass.synthetic] 的 92 BPM 底鼓 + 乐句起伏。
 *
 * 迁移点：正式接入时把 `nowPlaying` 的 audioSessionId 构造成 [VisualizerBass] 作为 `source` 传入即可，
 * UI 侧不区分来源。
 */
object ExpressiveBass {
    /** 静止 / 减弱动效时的固定包络值（与手机样张一致）。 */
    const val IDLE = 0.5f
    const val BPM = 92.0
    const val LOW_HZ = 20.0
    const val HIGH_HZ = 120.0

    fun synthetic(seconds: Double): Float {
        val beat = 60.0 / BPM
        val phase = seconds / beat - floor(seconds / beat)
        val kick = exp(-phase * 5.0)
        val offbeat = if (phase > 0.5) exp(-((phase - 0.5) * 2.0) * 6.0) * 0.42 else 0.0
        val phrase = 0.70 + 0.22 * sin(seconds * 0.37) + 0.08 * sin(seconds * 1.13 + 0.8)
        return (0.10 + (kick + offbeat) * phrase * 0.78).coerceIn(0.08, 1.0).toFloat()
    }

    /**
     * 从 Visualizer 的 FFT 字节流里取 20–120Hz 能量并归一化到 0..1。
     * 纯函数：`fft` 每两个字节是一组 8bit 有符号 re/im，频点数为 `fft.size / 2`，覆盖 0..samplingRate/2。
     */
    fun lowBand(fft: ByteArray, samplingRate: Int): Float {
        val bins = fft.size / 2
        if (bins <= 0 || samplingRate <= 0) return 0f
        val nyquist = samplingRate / 2.0
        val binHz = nyquist / bins
        if (binHz <= 0.0) return 0f
        val from = (LOW_HZ / binHz).toInt().coerceIn(0, bins - 1)
        val to = (HIGH_HZ / binHz).toInt().coerceIn(from, bins - 1)
        var sum = 0.0
        var count = 0
        for (i in from..to) {
            val re = fft[i * 2].toFloat()
            val im = fft[i * 2 + 1].toFloat()
            sum += sqrt(re * re + im * im) / 128.0
            count++
        }
        if (count == 0) return 0f
        // 低频能量通常落在 0.1–0.9；乘 1.9 后压到 0..1，留一点底噪下限。
        return ((sum / count) * 1.9).toFloat().coerceIn(0f, 1f)
    }
}

fun interface BassSource {
    /** 当前瞬时低频能量 0..1；还没收到数据时返回 null（由调用方回退到合成包络）。 */
    fun amplitude(): Float?
}

/** 无真实音频时的合成包络来源（预览页 / 播放器未接音频会话）。 */
class SyntheticBassSource(
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) : BassSource {
    override fun amplitude(): Float = ExpressiveBass.synthetic(clock() / 1000.0)
}

/**
 * 真实音频会话的低音包络（Android Visualizer）。会话无效或设备不支持时 [amplitude] 返回 null，
 * 自动退回合成包络；用完必须 [close] 释放。
 */
class VisualizerBass(audioSessionId: Int) : BassSource {
    @Volatile
    private var latest: Float? = null
    private var visualizer: Visualizer? = null

    init {
        runCatching {
            @Suppress("DEPRECATION")
            val v = Visualizer(audioSessionId)
            v.captureSize = 1024
            v.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) = Unit
                    override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                        if (fft != null && samplingRate > 0) {
                            latest = ExpressiveBass.lowBand(fft, samplingRate)
                        }
                    }
                },
                Visualizer.getMaxCaptureRate() / 2,
                false,
                true,
            )
            v.enabled = true
            visualizer = v
        }.onFailure {
            visualizer = null
            latest = null
        }
    }

    override fun amplitude(): Float? = latest

    fun close() {
        runCatching {
            visualizer?.enabled = false
            visualizer?.release()
        }
        visualizer = null
    }
}

/**
 * 逐帧平滑的低音包络：[active] 为 true 时每帧读 [source]（为空则用合成包络）并做
 * 上升快（0.45/帧）、回落慢（0.10/帧）的一阶跟随；[still]（静止帧 / 关闭界面动效）固定 [ExpressiveBass.IDLE]；
 * 其余情况归 0。返回值只在绘制阶段被读取，不触发重组。
 */
@Composable
fun rememberBassLevel(
    active: Boolean,
    still: Boolean,
    source: BassSource?,
): State<Float> {
    val level = remember { mutableFloatStateOf(if (still) ExpressiveBass.IDLE else 0f) }
    val synth = remember { SyntheticBassSource() }
    LaunchedEffect(active, still, source) {
        if (still) {
            level.floatValue = ExpressiveBass.IDLE
            return@LaunchedEffect
        }
        if (!active) {
            level.floatValue = 0f
            return@LaunchedEffect
        }
        var value = level.floatValue
        var lastNanos = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0.004f, 0.05f)
                lastNanos = now
                val target = source?.amplitude() ?: synth.amplitude() ?: 0f
                val k = if (target > value) 0.45f else 0.10f
                val frame = 1f - (1f - k).pow(dt * 60f)
                value += (target - value) * frame
                level.floatValue = value
            }
        }
    }
    return level
}