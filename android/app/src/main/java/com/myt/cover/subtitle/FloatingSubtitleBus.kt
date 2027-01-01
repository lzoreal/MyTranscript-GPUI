package com.myt.cover.subtitle

import com.myt.cover.model.TranscriptLine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 悬浮字幕文本状态：由 AppViewModel 的播放 tick 更新，前台服务订阅并绘制悬浮窗。 */
data class FloatingSubtitleState(
    val header: String = "",
    val primary: String = "悬浮字幕已开启",
    val secondary: String = "",
    val footer: String = "",
)

object FloatingSubtitleBus {
    private val _state = MutableStateFlow(FloatingSubtitleState())
    val state: StateFlow<FloatingSubtitleState> = _state

    fun publish(header: String, primary: String, secondary: String = "", footer: String = "") {
        val next = FloatingSubtitleState(
            header = header.trim(),
            primary = primary.trim(),
            secondary = secondary.trim(),
            footer = footer.trim(),
        )
        if (_state.value != next) _state.value = next
    }

    fun reset() {
        _state.value = FloatingSubtitleState()
    }
}

/** 悬浮字幕选句纯逻辑：按播放秒数找当前句，供 JVM 单测直接验证。 */
object FloatingSubtitleText {
    /** 当前应显示的句索引；空稿返回 -1，早于第一句返回 0，晚于最后一句保留最后一句。 */
    fun indexAt(lines: List<TranscriptLine>, timeSec: Double): Int {
        if (lines.isEmpty()) return -1
        var idx = 0
        for (i in lines.indices) {
            if (lines[i].startSec <= timeSec) idx = i else break
        }
        return idx
    }

    fun clock(sec: Double): String {
        val n = sec.toInt().coerceAtLeast(0)
        return "%d:%02d".format(n / 60, n % 60)
    }

    data class Composed(val primary: String, val secondary: String, val footer: String)

    fun compose(lines: List<TranscriptLine>, timeSec: Double, bilingual: Boolean): Composed? {
        val idx = indexAt(lines, timeSec)
        if (idx < 0) return null
        val line = lines[idx]
        val secondary = if (bilingual) line.zh.trim() else ""
        val footer = "${clock(line.startSec)}–${clock(line.endSec)}"
        return Composed(line.en.trim(), secondary, footer)
    }
}