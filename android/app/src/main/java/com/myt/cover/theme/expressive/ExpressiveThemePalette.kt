package com.myt.cover.theme.expressive

import androidx.compose.ui.graphics.Color
import com.myt.cover.theme.schema.ResolvedTheme
import com.myt.cover.theme.schema.ThemeMode
import com.myt.cover.theme.schema.ThemeResolveResult
import com.myt.cover.theme.schema.ThemeSchema
import kotlin.math.pow

/**
 * 把声明式 `theme.json` 解析出的令牌映射到表现力主题色板：[ResolvedTokens] 是颜色事实来源，
 * 表现力色板只是 Android 侧的渲染角色别名，不另造一套默认颜色。
 */
object ExpressiveThemePalettes {
    fun fromTheme(theme: ResolvedTheme): ExpressivePalette {
        val tokens = theme.tokens
        fun color(name: String): Color = Color(tokens.color(name))
        val accent = color("accent")
        val panel = color("panel")
        val bg = color("bg")
        val hue = ExpressiveColor.fromArgb(tokens.color("accent")).h
        return ExpressivePalette(
            dark = theme.dark,
            hue = hue,
            surface = bg,
            surfaceLow = panel,
            surfaceHigh = color("panel2"),
            surfaceTop = color("panel2"),
            onSurface = color("ink"),
            onSurfaceVariant = color("soft"),
            onSurfaceFaint = color("dim"),
            primary = accent,
            onPrimary = color("on_accent"),
            primaryContainer = color("accent2"),
            onPrimaryContainer = color("on_accent"),
            secondaryContainer = color("panel2"),
            onSecondaryContainer = color("ink"),
            glowA = color("accent2"),
            glowB = accent,
            glassFill = panel.copy(alpha = if (theme.dark) 0.95f else 0.88f),
            glassEdge = color("line"),
            cardFill = panel,
            scrim = bg.copy(alpha = if (theme.dark) 0.62f else 0.34f),
            sheet = panel,
        )
    }

    /** 校验 + 解析一份 `theme.json` 并生成色板；不合法或解析失败返回 null。 */
    fun fromJson(themeJson: String, mode: ThemeMode): ExpressivePalette? {
        val result = ThemeSchema.resolve(themeJson, mode)
        return (result as? ThemeResolveResult.Ok)?.let { fromTheme(it.theme) }
    }
}

/**
 * 用户级无障碍视觉选项：与 mt-core `a11y.rs` 同口径。
 * 高对比：正文 ≥ 7:1，次要文字/强调 ≥ 4.5:1，边框/分割 ≥ 1.8:1；
 * E-Ink：先去色成灰度，再套高对比；默认关闭时原样返回。
 */
object ExpressiveA11y {
    fun apply(p: ExpressivePalette, highContrast: Boolean, eink: Boolean): ExpressivePalette {
        if (!highContrast && !eink) return p
        var out = p
        if (eink) {
            out = out.copy(
                surface = gray(out.surface),
                surfaceLow = gray(out.surfaceLow),
                surfaceHigh = gray(out.surfaceHigh),
                surfaceTop = gray(out.surfaceTop),
                onSurface = gray(out.onSurface),
                onSurfaceVariant = gray(out.onSurfaceVariant),
                onSurfaceFaint = gray(out.onSurfaceFaint),
                primary = gray(out.primary),
                onPrimary = gray(out.onPrimary),
                primaryContainer = gray(out.primaryContainer),
                onPrimaryContainer = gray(out.onPrimaryContainer),
                secondaryContainer = gray(out.secondaryContainer),
                onSecondaryContainer = gray(out.onSecondaryContainer),
                glowA = gray(out.glowA),
                glowB = gray(out.glowB),
                glassFill = gray(out.glassFill),
                glassEdge = gray(out.glassEdge),
                cardFill = gray(out.cardFill),
                scrim = gray(out.scrim),
                sheet = gray(out.sheet),
            )
        }
        val bg = out.surface
        val primary = ensure(out.primary, bg, 4.5f)
        val onAccent = ensure(out.onPrimary, primary, 4.5f)
        val accent2 = ensure(out.primaryContainer, bg, 4.5f)
        val onAccent2 = ensure(out.onPrimaryContainer, accent2, 4.5f)
        val surfaceHigh = ensure(out.surfaceHigh, bg, 1.5f)
        val secondary = ensure(out.secondaryContainer, bg, 1.5f)
        val line = ensure(out.glassEdge, bg, 1.8f)
        return out.copy(
            surfaceLow = ensure(out.surfaceLow, bg, 1.5f),
            surfaceHigh = surfaceHigh,
            surfaceTop = ensure(out.surfaceTop, bg, 1.5f),
            onSurface = ensure(out.onSurface, bg, 7f),
            onSurfaceVariant = ensure(out.onSurfaceVariant, bg, 4.5f),
            onSurfaceFaint = ensure(out.onSurfaceFaint, bg, 4.5f),
            primary = primary,
            onPrimary = onAccent,
            primaryContainer = accent2,
            onPrimaryContainer = onAccent2,
            secondaryContainer = secondary,
            onSecondaryContainer = ensure(out.onSecondaryContainer, secondary, 7f),
            glowA = accent2,
            glowB = primary,
            glassFill = ensure(out.glassFill, line, 1.5f),
            glassEdge = line,
            cardFill = ensure(out.cardFill, bg, 1.5f),
            sheet = ensure(out.sheet, bg, 1.5f),
        )
    }

    private fun gray(c: Color): Color {
        val y = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
        return Color(y, y, y, c.alpha)
    }

    private fun mix(a: Color, b: Color, t: Float): Color {
        val k = t.coerceIn(0f, 1f)
        return Color(
            red = a.red * (1f - k) + b.red * k,
            green = a.green * (1f - k) + b.green * k,
            blue = a.blue * (1f - k) + b.blue * k,
            alpha = a.alpha * (1f - k) + b.alpha * k,
        )
    }

    private fun luminance(c: Color): Float =
        0.2126f * lin(c.red) + 0.7152f * lin(c.green) + 0.0722f * lin(c.blue)

    private fun lin(v: Float): Float =
        if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)

    private fun contrast(a: Color, b: Color): Float {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }

    private fun ensure(fg: Color, bg: Color, min: Float): Color {
        if (contrast(fg, bg) >= min) return fg
        val black = Color(0f, 0f, 0f, fg.alpha)
        val white = Color(1f, 1f, 1f, fg.alpha)
        val target = if (contrast(black, bg) >= contrast(white, bg)) black else white
        if (contrast(target, bg) < min) return target
        var lo = 0f
        var hi = 1f
        repeat(20) {
            val mid = (lo + hi) / 2f
            if (contrast(mix(fg, target, mid), bg) >= min) hi = mid else lo = mid
        }
        return mix(fg, target, hi)
    }
}
