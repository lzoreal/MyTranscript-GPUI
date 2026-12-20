package com.myt.cover.reader

import com.myt.cover.model.TranscriptLine
import com.myt.cover.rust.RustCore
import kotlin.math.roundToInt

/** 学习卡片插件挑句：从真实文字稿里均匀取 N 句，优先取中英文都完整的行。 */
object StudyCards {
    /** 先走共享 Rust 内核，不可用时回退 [pickKotlin]。 */
    fun pick(lines: List<TranscriptLine>, count: Int = 4): List<TranscriptLine> {
        if (count <= 0) return emptyList()
        RustCore.studyPick(lines, count)?.let { return it }
        return pickKotlin(lines, count)
    }

    /** 纯 Kotlin 挑句（JVM 单测、回退路径与自检参照）。 */
    internal fun pickKotlin(lines: List<TranscriptLine>, count: Int = 4): List<TranscriptLine> {
        if (count <= 0) return emptyList()
        val usable = lines.filter { it.en.isNotBlank() && it.zh.isNotBlank() }
        if (usable.isEmpty()) return emptyList()
        if (usable.size <= count) return usable
        val out = ArrayList<TranscriptLine>(count)
        val step = (usable.size - 1).toDouble() / (count - 1).coerceAtLeast(1)
        for (i in 0 until count) {
            val idx = if (i == count - 1) usable.lastIndex else (i * step).roundToInt().coerceIn(0, usable.lastIndex)
            val candidate = usable[idx]
            if (out.none { it.index == candidate.index }) out.add(candidate)
        }
        return out
    }
}
