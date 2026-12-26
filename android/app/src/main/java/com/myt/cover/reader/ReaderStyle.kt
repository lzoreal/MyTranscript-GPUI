package com.myt.cover.reader

import com.myt.cover.rust.RustCore
import kotlin.math.abs
import kotlin.math.roundToInt

data class ReaderFontOption(val label: String, val sp: Float)

data class ReaderLeadOption(val label: String, val multiplier: Float)

/** 文字稿排版尺寸（单位 sp）；当前句比普通句略大，中文比英文小一档。 */
data class ReaderTextMetrics(
    val currentEnSp: Float,
    val normalEnSp: Float,
    val currentZhSp: Float,
    val normalZhSp: Float,
    val currentEnLineHeightSp: Float,
    val normalEnLineHeightSp: Float,
    val currentZhLineHeightSp: Float,
    val normalZhLineHeightSp: Float,
)

/** 阅读设置的纯排版规则，便于 JVM 单测；不依赖 Android / Compose。 */
object ReaderStyle {
    const val MIN_FONT_SP = 16f
    const val MAX_FONT_SP = 28f
    const val MIN_LEAD = 1.3f
    const val MAX_LEAD = 1.65f
    /** 字幕段间距（dp）：独立于行距控制句子/段落之间的垂直留白。 */
    const val MIN_PARA_DP = 6f
    const val MAX_PARA_DP = 36f
    const val DEFAULT_PARA_DP = 18f
    /** 滑块细粒度：字号 0.5sp 一档，行距 0.05 倍一档；不再受预设四档/三档限制。 */
    const val FONT_STEP = 0.5f
    const val LEAD_STEP = 0.05f
    const val PARA_STEP = 1f

    val FONT_OPTIONS = listOf(
        ReaderFontOption("小", 16f),
        ReaderFontOption("标准", 20f),
        ReaderFontOption("大", 24f),
        ReaderFontOption("特大", 28f),
    )

    val LEAD_OPTIONS = listOf(
        ReaderLeadOption("紧凑", 1.3f),
        ReaderLeadOption("标准", 1.45f),
        ReaderLeadOption("宽松", 1.65f),
    )

    fun clampFont(sp: Float): Float = sp.coerceIn(MIN_FONT_SP, MAX_FONT_SP)

    fun clampLead(lead: Float): Float = lead.coerceIn(MIN_LEAD, MAX_LEAD)

    fun snapFont(sp: Float): Float = ((clampFont(sp) / FONT_STEP).roundToInt() * 5) / 10f

    fun snapLead(lead: Float): Float = ((clampLead(lead) / LEAD_STEP).roundToInt() * 5) / 100f

    fun clampPara(dp: Float): Float = dp.coerceIn(MIN_PARA_DP, MAX_PARA_DP)

    fun snapPara(dp: Float): Float = ((clampPara(dp) / PARA_STEP).roundToInt() * PARA_STEP)

    /** 原型 .tl-next.d2/d3/d4：离焦点句越远越轻微虚化，跳过/过去句不虚化。 */
    fun distantBlurDp(distance: Int): Float = when {
        distance <= 1 -> 0f
        distance == 2 -> 0.5f
        distance == 3 -> 1.1f
        else -> 1.8f
    }

    /** 先走共享 Rust 内核，不可用时回退 [metricsKotlin]。 */
    fun metrics(fontSp: Float, lead: Float): ReaderTextMetrics =
        RustCore.readerMetrics(fontSp, lead) ?: metricsKotlin(fontSp, lead)

    /** 纯 Kotlin 排版规则（JVM 单测、回退路径与自检参照）。 */
    internal fun metricsKotlin(fontSp: Float, lead: Float): ReaderTextMetrics {
        val base = clampFont(fontSp)
        val lineLead = clampLead(lead)
        val normalZh = (base * 0.7f).coerceAtLeast(12f)
        val currentEn = base + 4f
        val currentZh = normalZh + 2f
        return ReaderTextMetrics(
            currentEnSp = currentEn,
            normalEnSp = base,
            currentZhSp = currentZh,
            normalZhSp = normalZh,
            currentEnLineHeightSp = currentEn * lineLead,
            normalEnLineHeightSp = base * lineLead,
            currentZhLineHeightSp = currentZh * lineLead,
            normalZhLineHeightSp = normalZh * lineLead,
        )
    }

    fun fontLabel(sp: Float): String {
        val value = clampFont(sp)
        return FONT_OPTIONS.firstOrNull { abs(it.sp - value) < 0.01f }?.label ?: "${value.toInt()} pt"
    }

    fun leadLabel(lead: Float): String {
        val value = clampLead(lead)
        return LEAD_OPTIONS.firstOrNull { abs(it.multiplier - value) < 0.01f }?.label
            ?: "${(value * 10).toInt() / 10f} 倍"
    }

    fun paraLabel(dp: Float): String = "${snapPara(dp).roundToInt()} dp"
}
