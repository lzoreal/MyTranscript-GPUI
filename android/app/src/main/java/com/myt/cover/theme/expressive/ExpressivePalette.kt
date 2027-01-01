package com.myt.cover.theme.expressive

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import com.myt.cover.model.Show
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * 表现力主题（SimpMusic 风）的取色层。
 *
 * 迁移约定：屏内不写裸色值，全部从 [ExpressivePalette] 取。真实产品里封面取色已经由
 * `CoverTint` / `CoverLoader.tint(show)` 产出 `TintPair`，这里只负责把封面的「色相」放大成
 * 一套亮/暗双套的 Material 式角色色：主色高彩、表面低彩同色相、玻璃/卡片为同色相白纱。
 * 因此任何一张真实封面都能直接得到整屏配色，不需要为每个节目手调。
 */
@Immutable
data class ExpressivePalette(
    val dark: Boolean,
    val hue: Float,
    val surface: Color,
    val surfaceLow: Color,
    val surfaceHigh: Color,
    val surfaceTop: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val onSurfaceFaint: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    /** 次级容器（对齐 SimpMusic M3 Expressive 传输键 / 波浪进度轨的色调面）。 */
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val glowA: Color,
    val glowB: Color,
    val glassFill: Color,
    val glassEdge: Color,
    val cardFill: Color,
    val scrim: Color,
    val sheet: Color,
)

/** OKLCH（感知均匀）：L 0..1、C 彩度、H 色相 0..360。 */
data class Oklch(val l: Float, val c: Float, val h: Float)

object ExpressiveColor {
    fun fromArgb(argb: Long): Oklch {
        val r = srgbToLinear(((argb shr 16) and 0xFF) / 255f)
        val g = srgbToLinear(((argb shr 8) and 0xFF) / 255f)
        val b = srgbToLinear((argb and 0xFF) / 255f)
        val l = 0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b
        val m = 0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b
        val s = 0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b
        val lc = cbrt(l)
        val mc = cbrt(m)
        val sc = cbrt(s)
        val bigL = 0.2104542553f * lc + 0.7936177850f * mc - 0.0040720468f * sc
        val a = 1.9779984951f * lc - 2.4285922050f * mc + 0.4505937099f * sc
        val bb = 0.0259040371f * lc + 0.7827717662f * mc - 0.8086757660f * sc
        val chroma = hypot(a, bb)
        val hue = ((atan2(bb, a) * 180f / PI.toFloat()) + 360f) % 360f
        return Oklch(bigL, chroma, if (chroma < 1e-4f) 0f else hue)
    }

    /** OKLCH → ARGB；超 sRGB 色域时保持 L/H 逐级降彩度（色相不漂移）。 */
    fun toArgb(l: Float, c: Float, h: Float): Long {
        var chroma = c
        repeat(16) {
            val rad = h * PI.toFloat() / 180f
            val a = chroma * cos(rad)
            val bb = chroma * sin(rad)
            val l_ = l + 0.3963377774f * a + 0.2158037573f * bb
            val m_ = l - 0.1055613458f * a - 0.0638541728f * bb
            val s_ = l - 0.0894841775f * a - 1.2914855480f * bb
            val ll = l_ * l_ * l_
            val mm = m_ * m_ * m_
            val ss = s_ * s_ * s_
            val r = 4.0767416621f * ll - 3.3077115913f * mm + 0.2309699292f * ss
            val g = -1.2684380046f * ll + 2.6097574011f * mm - 0.3413193965f * ss
            val b = -0.0041960863f * ll - 0.7034186147f * mm + 1.7076147010f * ss
            if (r in -0.0005f..1.0005f && g in -0.0005f..1.0005f && b in -0.0005f..1.0005f) {
                return argb(linearToSrgb(r), linearToSrgb(g), linearToSrgb(b))
            }
            chroma *= 0.92f
        }
        val gray = linearToSrgb(l.coerceIn(0f, 1f))
        return argb(gray, gray, gray)
    }

    /** 两色之间的相对亮度对比度（WCAG），单测守门用。 */
    fun contrast(fg: Color, bg: Color): Float {
        val a = luminance(fg)
        val b = luminance(bg)
        val hi = max(a, b)
        val lo = minOf(a, b)
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun luminance(c: Color): Float =
        0.2126f * srgbToLinear(c.red) + 0.7152f * srgbToLinear(c.green) + 0.0722f * srgbToLinear(c.blue)

    private fun srgbToLinear(v: Float): Float =
        if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)

    private fun linearToSrgb(v: Float): Float {
        val x = v.coerceIn(0f, 1f)
        return if (x <= 0.0031308f) x * 12.92f else 1.055f * x.pow(1f / 2.4f) - 0.055f
    }

    private fun cbrt(x: Float): Float = Math.cbrt(x.toDouble()).toFloat()

    private fun argb(r: Float, g: Float, b: Float): Long {
        val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (0xFFL shl 24) or (ri.toLong() shl 16) or (gi.toLong() shl 8) or bi.toLong()
    }
}

object ExpressivePalettes {
    /**
     * 关闭封面动态取色 / 浏览页无封面种子时的固定色相：品牌冷蓝（OKLCH H≈245，对齐暗色浅蓝主色）。
     * 原先的 24f 在 OKLCH 里是珊瑚粉/红橙，会把整套强调色和表面染成粉色。
     */
    const val FALLBACK_HUE = 245f

    private fun color(l: Float, c: Float, h: Float): Color = Color(ExpressiveColor.toArgb(l, c, h))

    /**
     * 把封面主色/底色转成表现力主题的双套色板。
     * @param coverTop 封面主色（`Show.c1` 或 `CoverTint.extract` 的 c1）
     * @param coverDeep 封面底色（`Show.c2` / TintPair.c2）
     */
    fun from(coverTop: Long, coverDeep: Long, dark: Boolean, dynamic: Boolean = true): ExpressivePalette {
        val top = ExpressiveColor.fromArgb(coverTop)
        val deep = ExpressiveColor.fromArgb(coverDeep)
        val hue = if (dynamic) top.h else FALLBACK_HUE
        val hue2 = if (dynamic) deep.h else FALLBACK_HUE
        val seed = if (dynamic) max(top.c, deep.c) else 0.06f
        val primaryChroma = (0.135f + seed * 0.32f).coerceIn(0.12f, 0.17f)
        // 暗色主色对齐 SimpMusic：低彩度浅蓝（约 #A8D8F8）+ 深字，而不是中蓝底白字。
        val pastelChroma = (0.068f + seed * 0.14f).coerceIn(0.060f, 0.095f)
        return if (dark) {
            ExpressivePalette(
                dark = true,
                hue = hue,
                surface = color(0.105f, 0.006f + seed * 0.030f, hue),
                surfaceLow = color(0.142f, 0.008f + seed * 0.030f, hue),
                surfaceHigh = color(0.192f, 0.010f, hue),
                surfaceTop = color(0.240f, 0.012f, hue),
                onSurface = color(0.955f, 0.006f, hue),
                onSurfaceVariant = color(0.795f, 0.014f, hue),
                onSurfaceFaint = color(0.650f, 0.014f, hue),
                primary = color(0.825f, pastelChroma, hue),
                onPrimary = color(0.205f, 0.045f, hue),
                primaryContainer = color(0.360f, 0.100f, hue),
                onPrimaryContainer = color(0.930f, 0.035f, hue),
                secondaryContainer = color(0.305f, 0.030f, hue),
                onSecondaryContainer = color(0.905f, 0.022f, hue),
                glowA = color(0.620f, 0.170f, hue),
                glowB = color(0.400f, 0.110f, hue2),
                // 浮层底（Dock / 迷你胶囊 / 图标键）：同色相实底为主、留极轻透明给玻璃高光，
                // 避免列表文字透出后底栏不可读（对齐 SimpMusic 的实底胶囊）。
                glassFill = color(0.184f, 0.010f, hue).copy(alpha = 0.95f),
                glassEdge = Color.White.copy(alpha = 0.16f),
                cardFill = Color.White.copy(alpha = 0.055f),
                scrim = color(0.065f, 0.008f, hue).copy(alpha = 0.62f),
                sheet = color(0.168f, 0.010f, hue),
            )
        } else {
            ExpressivePalette(
                dark = false,
                hue = hue,
                surface = color(0.972f, 0.014f, hue),
                surfaceLow = color(0.948f, 0.022f, hue),
                surfaceHigh = color(0.915f, 0.030f, hue),
                surfaceTop = color(0.990f, 0.010f, hue),
                onSurface = color(0.205f, 0.034f, hue),
                onSurfaceVariant = color(0.385f, 0.042f, hue),
                onSurfaceFaint = color(0.520f, 0.036f, hue),
                primary = color(0.545f, primaryChroma, hue),
                onPrimary = color(0.990f, 0.010f, hue),
                primaryContainer = color(0.900f, 0.058f, hue),
                onPrimaryContainer = color(0.300f, 0.075f, hue),
                secondaryContainer = color(0.895f, 0.045f, hue),
                onSecondaryContainer = color(0.285f, 0.050f, hue),
                glowA = color(0.760f, 0.140f, hue),
                glowB = color(0.850f, 0.090f, hue2),
                glassFill = Color.White.copy(alpha = 0.88f),
                glassEdge = Color.White.copy(alpha = 0.72f),
                cardFill = Color.White.copy(alpha = 0.58f),
                scrim = color(0.150f, 0.040f, hue).copy(alpha = 0.34f),
                sheet = color(0.985f, 0.012f, hue),
            )
        }
    }

    fun forShow(show: Show, dark: Boolean, dynamic: Boolean = true): ExpressivePalette =
        from(show.c1, show.c2, dark, dynamic)
}

/** 整套表现力主题的视觉环境：色板 + 液态玻璃开关与强度（来自设置项，随主题一起下发）。 */
@Immutable
data class ExpressiveChrome(
    val palette: ExpressivePalette,
    val glass: Boolean = true,
    /** 0–100；0 等同关闭材质，100 为满强度。 */
    val glassStrength: Int = 50,
)

// 主题色板必须用动态 CompositionLocal：日夜 / 外观切换只改 chrome 值、不改各页面参数，
// staticCompositionLocalOf 不会记录读取方，底栏 / 迷你条 / 页面子树会被跳过重组而停在旧配色。
val LocalExpressiveChrome = compositionLocalOf {
    ExpressiveChrome(ExpressivePalettes.from(0xFF1E3E59, 0xFF0B1F2E, dark = true), glass = true)
}