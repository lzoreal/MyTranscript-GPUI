package com.myt.cover.playback

import kotlin.math.sqrt

/** 本次实时识别会话的一行（`atSec` 为这段语音在正片里的起始秒，提前量 > 0 时在播放头之后）。 */
data class LiveLine(val atSec: Double, val text: String)

/**
 * 实时识别的纯规则：对齐桌面端 `src/app/live.rs`（5 秒一批、提前量目标、落后 12 秒丢弃、
 * 静音 RMS < 150 不送模型、行去重/就地增长/上限 240 行、进度口径、复制格式）。
 * 这里不碰 Android API，便于 JVM 单测逐条覆盖。
 */
object LiveAsrRules {
    /** 每次送进识别模型的采样数：16 kHz × 5 秒。 */
    const val CHUNK_SAMPLES = 16_000 * 5
    const val CHUNK_SEC = 5.0
    const val MAX_LINES = 240
    /** 纯静音/极低电平阈值（i16 域 RMS），低于它不送模型但照常上报进度。 */
    const val SILENCE_RMS = 150.0
    /** 模型太慢、整批已落在播放头后面这么多秒时直接丢弃，优先追上播放位置。 */
    const val STALE_LAG_SEC = 12.0
    /** 批末尾可以略超出目标时间多少秒仍开始识别（避免永远等不到整 5 秒）。 */
    const val TARGET_TOLERANCE_SEC = 0.35
    const val MAX_LEAD_SEC = 600

    fun clampLead(sec: Int): Int = sec.coerceIn(0, MAX_LEAD_SEC)

    /** 要识别到的正片时间：提前量 > 0 时跑到播放头之后 lead 秒；0 时只跟到播放头；不超过总时长。 */
    fun targetSec(posSec: Double, leadSec: Int, durSec: Double): Double {
        var target = if (leadSec > 0) posSec + leadSec else posSec
        if (durSec > 0.0) target = minOf(target, durSec)
        return target
    }

    /** 这段 5 秒批（末尾时间 batchEndSec）是否已进入可识别范围。 */
    fun shouldProcessBatch(batchEndSec: Double, targetSec: Double): Boolean =
        batchEndSec <= targetSec + TARGET_TOLERANCE_SEC

    /**
     * 字幕与音频同步：提前量只是为了预识别缓存，未播到的句子先不露给界面。
     * 只返回 [playheadSec] 已经播到的行（行时间是该 5 秒批的起点）。
     */
    fun visibleLines(lines: List<LiveLine>, playheadSec: Double): List<LiveLine> =
        lines.filter { it.atSec <= playheadSec.coerceAtLeast(0.0) }

    /** 是否因模型太慢而落后播放头太多、应整批跳过。 */
    fun isStaleBatch(batchEndSec: Double, posSec: Double, leadSec: Int): Boolean =
        leadSec > 0 && batchEndSec < posSec - STALE_LAG_SEC

    fun rms(samples: ShortArray, count: Int = samples.size): Double {
        if (count <= 0) return 0.0
        var sum = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble()
            sum += s * s
        }
        return sqrt(sum / count)
    }

    /** 进度条口径（对齐真壳 liveUpdateMeter）：提前量 0 时满格，否则 已提前 / 提前量。 */
    fun progressPct(aheadSec: Double, leadSec: Int): Float {
        if (leadSec <= 0) return 1f
        return (aheadSec.coerceAtLeast(0.0) / leadSec.toDouble()).coerceIn(0.0, 1.0).toFloat()
    }

    /**
     * 追加一句实时识别文本：连续重复跳过；新结果若以上一行为前缀（同一句被识别得更完整）则就地覆盖；
     * 否则追加为新行；最多保留 240 行（超出从头部丢弃）。
     */
    fun pushLine(lines: MutableList<LiveLine>, atSec: Double, raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        val last = lines.lastOrNull()
        if (last != null) {
            if (last.text == text) return false
            if (text.startsWith(last.text)) {
                lines[lines.lastIndex] = last.copy(text = text)
                return true
            }
            // Vosk 流式识别会在下一批里用右侧上下文「改写」上一批的未确认句（如 and→on、补词、改词），
            // 句首不再严格是上一行前缀；这时仍视为同一句的修订，就地覆盖，避免同一句话出现两行。
            if (isRevisedUtterance(last.text, text)) {
                lines[lines.lastIndex] = last.copy(text = text)
                return true
            }
        }
        lines.add(LiveLine(atSec.coerceAtLeast(0.0), text))
        if (lines.size > MAX_LINES) {
            repeat(lines.size - MAX_LINES) { lines.removeAt(0) }
        }
        return true
    }

    /**
     * 判断 [next] 是否是 [prev] 这句识别结果的修订版：按词做最长公共子序列，
     * 公共词占较短一句的比例 ≥ 0.8 且较短一句至少 3 个词（避免把 "okay" / "yes" 这类短回应误合并）。
     */
    internal fun isRevisedUtterance(prev: String, next: String): Boolean {
        val a = prev.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val b = next.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val shorter = minOf(a.size, b.size)
        if (shorter < 3) return false
        // 滚动一维 LCS，词表规模很小（一句话十几到几十个词）。
        var row = IntArray(b.size + 1)
        for (i in 1..a.size) {
            var diag = 0
            for (j in 1..b.size) {
                val up = row[j]
                row[j] = if (a[i - 1] == b[j - 1]) diag + 1 else maxOf(row[j], row[j - 1])
                diag = up
            }
        }
        return row[b.size].toDouble() / shorter >= 0.8
    }

    /** 与桌面端一致的 `m:ss`（分钟不补零，秒两位）。 */
    fun formatClock(sec: Double): String {
        val total = sec.coerceAtLeast(0.0).toInt()
        return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
    }

    /** 复制格式：每行 `[m:ss] text`，换行拼接。 */
    fun formatCopy(lines: List<LiveLine>): String =
        lines.joinToString("\n") { "[${formatClock(it.atSec)}] ${it.text.trim()}" }

    fun leadLabel(leadSec: Int): String =
        if (leadSec > 0) "提前 ${leadSec} 秒预识别" else "跟随播放"
}