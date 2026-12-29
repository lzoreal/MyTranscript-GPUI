package com.myt.cover.theme.expressive

import androidx.compose.ui.graphics.Color
import com.myt.cover.theme.schema.ResolvedTheme
import com.myt.cover.theme.schema.ThemeMode
import com.myt.cover.theme.schema.ThemeResolveResult
import com.myt.cover.theme.schema.ThemeSchema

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
