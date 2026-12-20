package com.myt.cover.data

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** 一组背景染色：c1 为顶部主色，c2 为底部深色（均为 0xAARRGGBB）。 */
data class TintPair(val c1: Long, val c2: Long)

/**
 * 封面自动取色：从封面缩略图里找出「有存在感的彩色」，再推导成适合深色界面的双色渐变。
 *
 * 不用直接取平均色（会发灰、发脏），也不直接照搬原图亮度（浅色封面会导致白字看不清）：
 * 1. 只保留有彩度、亮度适中的像素，按色相分桶并做邻近桶平滑，选出主色簇；
 * 2. 若存在明显不同的副色簇，底色调向它偏移一点，否则做小幅冷暖偏移；
 * 3. 在 OKLCH 里统一压到「深色背景区间」：顶部 L≈0.39–0.49、底部 L≈0.22–0.28，
 *    彩度设下限避免灰暗、设上限避免荧光；
 * 4. 对顶色做白字对比度守门（≥ 4.5:1），不够就继续压暗。
 */
object CoverTint {

    private const val BIN_COUNT = 24
    private const val BIN_DEG = 360f / BIN_COUNT

    fun extract(pixels: IntArray, width: Int, height: Int): TintPair? {
        if (pixels.isEmpty() || width <= 0 || height <= 0) return null
        val binWeight = DoubleArray(BIN_COUNT)
        val binA = DoubleArray(BIN_COUNT)
        val binB = DoubleArray(BIN_COUNT)
        val binL = DoubleArray(BIN_COUNT)
        val binC = DoubleArray(BIN_COUNT)
        var totalWeight = 0.0

        for (p in pixels) {
            val alpha = (p ushr 24) and 0xFF
            if (alpha < 200) continue
            val lch = oklchFromArgb(p)
            if (lch.l < 0.12f || lch.l > 0.95f) continue
            val chroma = lch.c
            if (chroma < 0.042f) continue
            // 亮度权重：中间调优先，过暗/过亮降权但不丢弃
            val lw = 0.25f + 0.75f * (1f - (abs(lch.l - 0.58f) / 0.42f).coerceIn(0f, 1f))
            // 彩度权重：鲜明色更有代表性；肤色（低彩度暖色人脸）降权，避免整页发棕发脏
            val cw = ((chroma / 0.10f).pow(1.8f)).coerceIn(0.25f, 3.2f)
            val skinPenalty = if (lch.h in 32f..78f && chroma < 0.095f && lch.l > 0.50f) 0.35f else 1f
            val w = (lw * cw * skinPenalty).toDouble()
            val bin = ((lch.h / BIN_DEG).toInt().coerceIn(0, BIN_COUNT - 1))
            val ab = toOklab(lch)
            binWeight[bin] += w
            binA[bin] += ab.a * w
            binB[bin] += ab.b * w
            binL[bin] += lch.l * w
            binC[bin] += chroma * w
            totalWeight += w
        }
        if (totalWeight < 8.0) return null

        val smooth = DoubleArray(BIN_COUNT) { i ->
            binWeight[i] + 0.35 * binWeight[(i - 1 + BIN_COUNT) % BIN_COUNT] +
                0.35 * binWeight[(i + 1) % BIN_COUNT]
        }
        val primary = smooth.indices.maxByOrNull { smooth[it] } ?: return null
        if (binWeight[primary] <= 0.0) return null

        var groupW = 0.0
        var groupA = 0.0
        var groupB = 0.0
        var groupL = 0.0
        var groupC = 0.0
        for (d in -1..1) {
            val i = (primary + d + BIN_COUNT) % BIN_COUNT
            if (binWeight[i] <= 0.0) continue
            val mult = if (d == 0) 1.0 else 0.7
            groupW += binWeight[i] * mult
            groupA += binA[i] * mult
            groupB += binB[i] * mult
            groupL += binL[i] * mult
            groupC += binC[i] * mult
        }
        if (groupW <= 0.0) return null
        val hue1 = ((Math.toDegrees(atan2(groupB / groupW, groupA / groupW)).toFloat()) + 360f) % 360f
        val avgL = (groupL / groupW).toFloat().coerceIn(0f, 1f)
        val avgC = (groupC / groupW).toFloat()

        // 副色簇：与主色相距 35°–150° 且权重至少为主簇 22%
        var secondary: Int? = null
        var secondaryScore = 0.0
        for (i in 0 until BIN_COUNT) {
            if (i == primary) continue
            val h = (i + 0.5f) * BIN_DEG
            val dist = hueDistance(h, hue1)
            if (dist < 35f || dist > 150f) continue
            if (smooth[i] > secondaryScore) {
                secondaryScore = smooth[i]
                secondary = i
            }
        }
        val shift: Float
        if (secondary != null && secondaryScore >= smooth[primary] * 0.22) {
            val h2 = (secondary + 0.5f) * BIN_DEG
            val delta = signedHueDelta(hue1, h2)
            shift = delta.coerceIn(-26f, 26f) * 0.6f
        } else {
            // 无副色簇：暖色/中性色往冷侧走一点显深，冷色往暖侧走一点显层次
            shift = if (hue1 in 20f..200f) -12f else 10f
        }
        val hue2 = (hue1 + shift + 360f) % 360f

        val l1Base = (0.435f + (avgL - 0.58f) * 0.16f).coerceIn(0.385f, 0.49f)
        val c1 = ((avgC * 1.08f).coerceAtLeast(0.07f)).coerceIn(0.06f, 0.155f)
        val l2 = (l1Base - 0.16f).coerceIn(0.22f, 0.28f)
        val c2 = (c1 * 0.62f).coerceIn(0.045f, 0.095f)

        val top = guardedTop(l1Base, c1, hue1)
        val deep = oklchToArgb(l2, c2, hue2)
        return TintPair(top, deep)
    }

    /** 无彩色封面回退到给定默认值。 */
    fun extractOrFallback(pixels: IntArray, width: Int, height: Int, fallback: TintPair): TintPair =
        extract(pixels, width, height) ?: fallback

    /** 顶色守门：白字对比度不足 4.5:1 时逐级压暗。 */
    private fun guardedTop(l: Float, c: Float, h: Float): Long {
        var ll = l
        repeat(10) {
            val argb = oklchToArgb(ll, c, h)
            if (contrastWithWhite(argb) >= 4.5) return argb
            ll -= 0.02f
        }
        return oklchToArgb(ll.coerceAtLeast(0.24f), c, h)
    }

    fun contrastWithWhite(argb: Long): Double {
        val y = relativeLuminance(argb)
        return 1.05 / (y + 0.05)
    }

    fun relativeLuminance(argb: Long): Double {
        val r = ((argb ushr 16) and 0xFF) / 255.0
        val g = ((argb ushr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return 0.2126 * srgbToLinear(r) + 0.7152 * srgbToLinear(g) + 0.0722 * srgbToLinear(b)
    }

    fun oklchFromArgb(argb: Int): Oklch {
        val r = ((argb ushr 16) and 0xFF) / 255.0
        val g = ((argb ushr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        // 输入是 sRGB 非线性值，要先转线性光
        val rl = srgbToLinear(r)
        val gl = srgbToLinear(g)
        val bl = srgbToLinear(b)
        val l = 0.4122214708 * rl + 0.5363325363 * gl + 0.0514459929 * bl
        val m = 0.2119034982 * rl + 0.6806995451 * gl + 0.1073969566 * bl
        val s = 0.0883024619 * rl + 0.2817188376 * gl + 0.6299787005 * bl
        val l_ = cbrt(l)
        val m_ = cbrt(m)
        val s_ = cbrt(s)
        val okL = 0.2104542553 * l_ + 0.7936177850 * m_ - 0.0040720468 * s_
        val okA = 1.9779984951 * l_ - 2.4285922050 * m_ + 0.4505937099 * s_
        val okB = 0.0259040371 * l_ + 0.7827717662 * m_ - 0.8086757660 * s_
        val chroma = hypot(okA, okB).toFloat()
        val hue = ((Math.toDegrees(atan2(okB, okA)).toFloat()) + 360f) % 360f
        return Oklch(okL.toFloat(), chroma, hue)
    }

    private data class Oklab(val a: Float, val b: Float)

    private fun toOklab(lch: Oklch): Oklab {
        val rad = Math.toRadians(lch.h.toDouble())
        return Oklab((lch.c * cos(rad)).toFloat(), (lch.c * sin(rad)).toFloat())
    }

    private fun oklchToArgb(l: Float, c: Float, hDeg: Float): Long {
        var chroma = c
        val rad = Math.toRadians(hDeg.toDouble())
        val a0 = (c * cos(rad)).toFloat()
        val b0 = (c * sin(rad)).toFloat()
        var rgb = oklabToLinear(l, a0, b0)
        var guard = 0
        while (!inGamut(rgb) && chroma > 0.01f && guard < 18) {
            chroma *= 0.92f
            rgb = oklabToLinear(l, (chroma * cos(rad)).toFloat(), (chroma * sin(rad)).toFloat())
            guard++
        }
        val r = linearToSrgbChannel(rgb[0].coerceIn(0f, 1f))
        val g = linearToSrgbChannel(rgb[1].coerceIn(0f, 1f))
        val b = linearToSrgbChannel(rgb[2].coerceIn(0f, 1f))
        val ri = (r * 255f + 0.5f).toInt().coerceIn(0, 255)
        val gi = (g * 255f + 0.5f).toInt().coerceIn(0, 255)
        val bi = (b * 255f + 0.5f).toInt().coerceIn(0, 255)
        return 0xFF000000L or (ri.toLong() shl 16) or (gi.toLong() shl 8) or bi.toLong()
    }

    private fun oklabToLinear(l: Float, a: Float, b: Float): FloatArray {
        val l_ = l + 0.3963377774f * a + 0.2158037573f * b
        val m_ = l - 0.1055613458f * a - 0.0638541728f * b
        val s_ = l - 0.0894841775f * a - 1.2914855480f * b
        val ll = l_ * l_ * l_
        val mm = m_ * m_ * m_
        val ss = s_ * s_ * s_
        val r = 4.0767416621f * ll - 3.3077115913f * mm + 0.2309699292f * ss
        val g = -1.2684380046f * ll + 2.6097574011f * mm - 0.3413193965f * ss
        val bb = -0.0041960863f * ll - 0.7034186147f * mm + 1.7076147010f * ss
        return floatArrayOf(r, g, bb)
    }

    private fun inGamut(rgb: FloatArray): Boolean =
        rgb[0] in -0.002f..1.002f && rgb[1] in -0.002f..1.002f && rgb[2] in -0.002f..1.002f

    private fun hueDistance(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    private fun signedHueDelta(from: Float, to: Float): Float {
        var d = (to - from) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }

    private fun cbrt(v: Double): Double = if (v < 0) -(-v).pow(1.0 / 3.0) else v.pow(1.0 / 3.0)

    private fun srgbToLinear(v: Double): Double =
        if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

    private fun linearToSrgbChannel(v: Double): Double =
        if (v <= 0.0031308) v * 12.92 else 1.055 * v.pow(1.0 / 2.4) - 0.055

    private fun linearToSrgbChannel(v: Float): Float =
        if (v <= 0.0031308f) v * 12.92f else 1.055f * v.toDouble().pow(1.0 / 2.4).toFloat() - 0.055f

    data class Oklch(val l: Float, val c: Float, val h: Float)
}