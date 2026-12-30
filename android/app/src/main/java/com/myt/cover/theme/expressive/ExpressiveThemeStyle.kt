package com.myt.cover.theme.expressive

import com.myt.cover.theme.schema.AssetKind
import com.myt.cover.theme.schema.LyricStyleSpec
import com.myt.cover.theme.schema.PlayerStyleSpec
import com.myt.cover.theme.schema.ResolvedTheme

/** schema v2 播放器/歌词局部样式解析结果：纯数据，不依赖 Compose。 */

enum class ExCoverShape { Square, Circle, Disc, Hidden }

enum class ExProgressStyle { Line, Waveform, Segmented, Hidden }

enum class ExPlayerPaletteMode { Theme, Cover }

enum class ExPlayerBackgroundMode { Theme, CoverBlur, Asset }

enum class ExLyricLayout { Scroll, Focus, Split, Paper }

enum class ExLyricAlign { Center, Start }

enum class ExLyricHighlight { Line, Word, WordSweep, Gradient }

enum class ExLyricEffect { None, Glow, Snow, Sand, Ripple, Wave }

data class ExPlayerVisual(
    /** 主题 v2 若声明 archetype 则覆盖用户选择，高对比/E-Ink 只改颜色与背景，不改版式。 */
    val style: ExPlayerStyle,
    val styleFromTheme: Boolean,
    val hasThemeStyle: Boolean,
    val archetype: String,
    val cover: ExCoverShape,
    val progress: ExProgressStyle,
    val controls: List<String>,
    val palette: ExPlayerPaletteMode,
    val background: ExPlayerBackgroundMode,
    val backgroundAsset: String?,
) {
    /** 是否由播放页外层负责铺整屏背景（主题图片或封面模糊）；为 true 时骨架不再盖不透明底色。 */
    val rendersBackdropLayer: Boolean
        get() = background == ExPlayerBackgroundMode.CoverBlur ||
            (background == ExPlayerBackgroundMode.Asset && !backgroundAsset.isNullOrBlank())
}

data class ExLyricVisual(
    /** 主题是否声明了 schema v2 `lyric_style`；false 时调用方保持现有版式。 */
    val hasThemeStyle: Boolean,
    val layout: ExLyricLayout?,
    /** null = 未指定，沿用现有左对齐/居中排布。 */
    val align: ExLyricAlign?,
    val fontAsset: String?,
    val highlight: ExLyricHighlight,
    val effect: ExLyricEffect,
    val effectIntensity: Float,
    val currentScale: Float,
    val otherScale: Float,
) {
    val wordHighlight: Boolean
        get() = hasThemeStyle && (highlight == ExLyricHighlight.Word || highlight == ExLyricHighlight.WordSweep)

    val gradient: Boolean
        get() = hasThemeStyle && highlight == ExLyricHighlight.Gradient
}

/** 独立样式槽位：把来源主题的 `player_style` 与资源声明叠加到基础主题，颜色/布局仍由基础主题决定。 */
fun overlayExPlayerTheme(base: ResolvedTheme?, provider: ResolvedTheme?): ResolvedTheme? {
    val spec = provider?.playerStyle ?: return base
    return base?.copy(playerStyle = spec, assets = provider.assets) ?: provider
}

/** 独立样式槽位：把来源主题的 `lyric_style` 与资源声明叠加到基础主题，颜色/布局仍由基础主题决定。 */
fun overlayExLyricTheme(base: ResolvedTheme?, provider: ResolvedTheme?): ResolvedTheme? {
    val spec = provider?.lyricStyle ?: return base
    return base?.copy(lyricStyle = spec, assets = provider.assets) ?: provider
}

private val VALID_ARCHETYPES = setOf("cover", "vinyl", "poster", "minimal")
private val VALID_COVERS = setOf("square", "circle", "disc", "hidden")
private val VALID_PROGRESS = setOf("line", "waveform", "segmented", "hidden")
private val VALID_CONTROLS = listOf("prev", "play", "next", "shuffle", "repeat", "like", "queue")
private val DEFAULT_CONTROLS = listOf("prev", "play", "next")
private val VALID_PALETTES = setOf("theme", "cover")
private val VALID_BACKGROUNDS = setOf("theme", "cover_blur", "asset")

private fun norm(value: String?): String = value?.trim()?.lowercase().orEmpty()

private fun enumOrDefault(value: String?, allowed: Set<String>, fallback: String): String {
    val key = norm(value)
    return if (key in allowed) key else fallback
}

private fun sanitizeControls(raw: List<String>?): List<String> {
    if (raw == null) return DEFAULT_CONTROLS
    val seen = LinkedHashSet<String>()
    for (item in raw) {
        val key = norm(item)
        if (key in VALID_CONTROLS) seen.add(key)
    }
    if (seen.isEmpty() || "play" !in seen) return DEFAULT_CONTROLS
    return seen.toList()
}

private fun archetypeStyle(archetype: String): ExPlayerStyle = when (archetype) {
    "vinyl" -> ExPlayerStyle.Circle
    "poster" -> ExPlayerStyle.Immersive
    "minimal" -> ExPlayerStyle.Classic
    else -> ExPlayerStyle.AppleMusic
}

/** 解析播放器视觉规格：v2 archetype > `layout.player` > 用户偏好；A11y 覆盖封面取色/背景图。 */
fun resolveExPlayerVisual(
    theme: ResolvedTheme?,
    userStyle: ExPlayerStyle,
    highContrast: Boolean = false,
    eink: Boolean = false,
): ExPlayerVisual {
    val spec: PlayerStyleSpec? = theme?.playerStyle
    val hasThemeStyle = spec != null
    val archetype = enumOrDefault(spec?.archetype, VALID_ARCHETYPES, "cover")
    val style: ExPlayerStyle
    val styleFromTheme: Boolean
    if (spec != null) {
        style = archetypeStyle(archetype)
        styleFromTheme = true
    } else {
        val byLayout = themePlayerStyle(theme, userStyle)
        style = byLayout
        styleFromTheme = byLayout != userStyle
    }
    val cover = when (enumOrDefault(spec?.cover, VALID_COVERS, "square")) {
        "circle" -> ExCoverShape.Circle
        "disc" -> ExCoverShape.Disc
        "hidden" -> ExCoverShape.Hidden
        else -> ExCoverShape.Square
    }
    val progress = when (enumOrDefault(spec?.progress, VALID_PROGRESS, "line")) {
        "waveform" -> ExProgressStyle.Waveform
        "segmented" -> ExProgressStyle.Segmented
        "hidden" -> ExProgressStyle.Hidden
        else -> ExProgressStyle.Line
    }
    var palette = if (enumOrDefault(spec?.palette, VALID_PALETTES, "theme") == "cover") {
        ExPlayerPaletteMode.Cover
    } else {
        ExPlayerPaletteMode.Theme
    }
    var background = when (enumOrDefault(spec?.background, VALID_BACKGROUNDS, "theme")) {
        "cover_blur" -> ExPlayerBackgroundMode.CoverBlur
        "asset" -> ExPlayerBackgroundMode.Asset
        else -> ExPlayerBackgroundMode.Theme
    }
    val backgroundAsset = spec?.backgroundAsset?.takeIf { it.isNotBlank() }
    // 高对比 / E-Ink 必须压过新样式：停用封面动态取色；E-Ink 再停用播放器背景图。
    if (highContrast || eink) palette = ExPlayerPaletteMode.Theme
    if (eink) background = ExPlayerBackgroundMode.Theme
    return ExPlayerVisual(
        style = style,
        styleFromTheme = styleFromTheme,
        hasThemeStyle = hasThemeStyle,
        archetype = archetype,
        cover = cover,
        progress = progress,
        controls = sanitizeControls(spec?.controls),
        palette = palette,
        background = background,
        backgroundAsset = backgroundAsset,
    )
}

private val VALID_LAYOUTS = setOf("scroll", "focus", "split", "paper")
private val VALID_ALIGNS = setOf("center", "left")
private val VALID_HIGHLIGHTS = setOf("line", "word", "word_sweep", "gradient")
private val VALID_EFFECTS = setOf("none", "glow", "snow", "sand", "ripple", "wave")

private fun sanitizeFontAsset(theme: ResolvedTheme?, raw: String?): String? {
    val id = raw?.takeIf { it.isNotBlank() } ?: return null
    val asset = theme?.asset(id) ?: return null
    return id.takeIf { asset.kind == AssetKind.Font }
}

private fun clampScale(value: Float, fallback: Float): Float =
    if (!value.isFinite()) fallback else value.coerceIn(0.5f, 2.5f)

/** 解析歌词视觉规格：未声明 v2 `lyric_style` 时返回保持原样式的缺省值。 */
fun resolveExLyricVisual(
    theme: ResolvedTheme?,
    highContrast: Boolean = false,
    eink: Boolean = false,
): ExLyricVisual {
    val spec: LyricStyleSpec? = theme?.lyricStyle
    if (spec == null) {
        return ExLyricVisual(
            hasThemeStyle = false,
            layout = null,
            align = null,
            fontAsset = null,
            highlight = ExLyricHighlight.Line,
            effect = ExLyricEffect.None,
            effectIntensity = 0f,
            currentScale = 1f,
            otherScale = 1f,
        )
    }
    val layout = when (enumOrDefault(spec.layout, VALID_LAYOUTS, "scroll")) {
        "focus" -> ExLyricLayout.Focus
        "split" -> ExLyricLayout.Split
        "paper" -> ExLyricLayout.Paper
        else -> ExLyricLayout.Scroll
    }
    val align = if (enumOrDefault(spec.align, VALID_ALIGNS, "center") == "left") {
        ExLyricAlign.Start
    } else {
        ExLyricAlign.Center
    }
    var highlight = when (enumOrDefault(spec.highlight, VALID_HIGHLIGHTS, "line")) {
        "word" -> ExLyricHighlight.Word
        "word_sweep" -> ExLyricHighlight.WordSweep
        "gradient" -> ExLyricHighlight.Gradient
        else -> ExLyricHighlight.Line
    }
    var effect = when (enumOrDefault(spec.effect, VALID_EFFECTS, "none")) {
        "glow" -> ExLyricEffect.Glow
        "snow" -> ExLyricEffect.Snow
        "sand" -> ExLyricEffect.Sand
        "ripple" -> ExLyricEffect.Ripple
        "wave" -> ExLyricEffect.Wave
        else -> ExLyricEffect.None
    }
    var intensity = if (!spec.effectIntensity.isFinite()) 0.5f else spec.effectIntensity.coerceIn(0f, 1f)
    // 高对比 / E-Ink 覆盖装饰性特效；渐变高亮退化为整行点亮，颜色仍由无障碍色板控制。
    if (highContrast || eink) {
        effect = ExLyricEffect.None
        intensity = 0f
        if (highlight == ExLyricHighlight.Gradient) highlight = ExLyricHighlight.Line
    }
    return ExLyricVisual(
        hasThemeStyle = true,
        layout = layout,
        align = align,
        fontAsset = sanitizeFontAsset(theme, spec.fontAsset),
        highlight = highlight,
        effect = effect,
        effectIntensity = intensity,
        currentScale = clampScale(spec.sizes.current, 1.15f),
        otherScale = clampScale(spec.sizes.other, 1.0f),
    )
}


/** 歌词主题字号倍率应用到文字稿度量（focus 用 current，普通行用 other）。 */
internal fun exLyricMetrics(base: ExReaderMetrics, visual: ExLyricVisual): ExReaderMetrics {
    if (!visual.hasThemeStyle) return base
    val c = visual.currentScale
    val o = visual.otherScale
    return base.copy(
        currentEnSp = base.currentEnSp * c,
        normalEnSp = base.normalEnSp * o,
        focusEnSp = base.focusEnSp * c,
        currentEnLineSp = base.currentEnLineSp * c,
        normalEnLineSp = base.normalEnLineSp * o,
        focusEnLineSp = base.focusEnLineSp * c,
        zhCurrentEnSp = base.zhCurrentEnSp * c,
        zhNormalEnSp = base.zhNormalEnSp * o,
        zhCurrentEnLineSp = base.zhCurrentEnLineSp * c,
        zhNormalEnLineSp = base.zhNormalEnLineSp * o,
        currentZhSp = base.currentZhSp * c,
        normalZhSp = base.normalZhSp * o,
        focusZhSp = base.focusZhSp * c,
        currentZhLineSp = base.currentZhLineSp * c,
        normalZhLineSp = base.normalZhLineSp * o,
        focusZhLineSp = base.focusZhLineSp * c,
    )
}
