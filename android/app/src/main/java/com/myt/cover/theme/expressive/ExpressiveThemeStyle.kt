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
    /** 行距倍率：在样式默认行距上等比缩放，用户可在「歌词排版」里微调。 */
    val lineGapScale: Float = 1f,
) {
    val wordHighlight: Boolean
        get() = hasThemeStyle && (highlight == ExLyricHighlight.Word || highlight == ExLyricHighlight.WordSweep)

    val gradient: Boolean
        get() = hasThemeStyle && highlight == ExLyricHighlight.Gradient
}

/**
 * 用户级歌词排版微调（可选覆盖层）：为 null 的字段跟随当前歌词样式；
 * 只覆盖用户真正调过的项，切换歌词样式包后其余字符仍吃新样式默认值。
 */
data class ExLyricTuning(
    val layout: ExLyricLayout? = null,
    val align: ExLyricAlign? = null,
    val highlight: ExLyricHighlight? = null,
    val effect: ExLyricEffect? = null,
    val effectIntensity: Float? = null,
    val currentScale: Float? = null,
    val otherScale: Float? = null,
    val lineGapScale: Float? = null,
) {
    val isDefault: Boolean
        get() = this == NONE

    companion object {
        val NONE = ExLyricTuning()
        const val CURRENT_MIN = 0.80f
        const val CURRENT_MAX = 2.00f
        const val OTHER_MIN = 0.55f
        const val OTHER_MAX = 1.50f
        const val GAP_MIN = 0.70f
        const val GAP_MAX = 1.80f
    }
}

private fun clampTuning(value: Float?, min: Float, max: Float): Float? =
    value?.takeIf { it.isFinite() }?.coerceIn(min, max)

/** 把用户微调叠在已解析的样式视觉参数上；未微调的字段继续跟随样式包。 */
fun applyExLyricTuning(visual: ExLyricVisual, tuning: ExLyricTuning): ExLyricVisual {
    if (tuning.isDefault) return visual
    return visual.copy(
        hasThemeStyle = true,
        layout = tuning.layout ?: visual.layout,
        align = tuning.align ?: visual.align,
        highlight = tuning.highlight ?: visual.highlight,
        effect = tuning.effect ?: visual.effect,
        effectIntensity = clampTuning(tuning.effectIntensity, 0f, 1f) ?: visual.effectIntensity,
        currentScale = clampTuning(tuning.currentScale, ExLyricTuning.CURRENT_MIN, ExLyricTuning.CURRENT_MAX)
            ?: visual.currentScale,
        otherScale = clampTuning(tuning.otherScale, ExLyricTuning.OTHER_MIN, ExLyricTuning.OTHER_MAX)
            ?: visual.otherScale,
        lineGapScale = clampTuning(tuning.lineGapScale, ExLyricTuning.GAP_MIN, ExLyricTuning.GAP_MAX)
            ?: visual.lineGapScale,
    )
}

/** 解析当前生效的视觉值（供排版面板显示「跟随样式」时的实际参数）。 */
fun effectiveExLyricTuning(base: ExLyricVisual, tuning: ExLyricTuning): ExLyricTuning =
    ExLyricTuning(
        layout = tuning.layout ?: base.layout,
        align = tuning.align ?: base.align,
        highlight = tuning.highlight ?: base.highlight,
        effect = tuning.effect ?: base.effect,
        effectIntensity = tuning.effectIntensity ?: base.effectIntensity,
        currentScale = tuning.currentScale ?: base.currentScale,
        otherScale = tuning.otherScale ?: base.otherScale,
        lineGapScale = tuning.lineGapScale ?: base.lineGapScale,
    )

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
    remote: RemotePlayerStyle? = null,
): ExPlayerVisual {
    val spec: PlayerStyleSpec? = remote?.spec ?: theme?.playerStyle
    val hasThemeStyle = spec != null
    val archetype = enumOrDefault(spec?.archetype, VALID_ARCHETYPES, "cover")
    val style: ExPlayerStyle
    val styleFromTheme: Boolean
    when {
        remote != null -> {
            // 远程显式样式：版式由包声明决定，主题的 player_style 不再覆盖骨架；可选 player_style 只调封面/进度/播控/取色/背景。
            style = remote.style
            styleFromTheme = true
        }
        spec != null -> {
            style = archetypeStyle(archetype)
            styleFromTheme = true
        }
        else -> {
            val byLayout = themePlayerStyle(theme, userStyle)
            style = byLayout
            styleFromTheme = byLayout != userStyle
        }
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

/** 五个内置歌词预设：与播放页样式同名同序，但排版 / 对齐 / 高亮 / 特效各有区别。 */
internal fun builtinExLyricVisual(style: ExLyricStyle): ExLyricVisual {
    val preset = when (style) {
        // 居中大字、整句点亮、安静留白（Apple Music 歌词观感）。
        ExLyricStyle.Auto, ExLyricStyle.Apple -> ExLyricVisual(
            hasThemeStyle = true,
            layout = ExLyricLayout.Scroll,
            align = ExLyricAlign.Center,
            fontAsset = null,
            highlight = ExLyricHighlight.Line,
            effect = ExLyricEffect.None,
            effectIntensity = 0f,
            currentScale = 1.22f,
            otherScale = 0.88f,
        )
        // 左对齐 + 逐词扫亮，像表现力播放页的波浪进度一样有推进感。
        ExLyricStyle.Expressive -> ExLyricVisual(
            hasThemeStyle = true,
            layout = ExLyricLayout.Split,
            align = ExLyricAlign.Start,
            fontAsset = null,
            highlight = ExLyricHighlight.WordSweep,
            effect = ExLyricEffect.None,
            effectIntensity = 0f,
            currentScale = 1.28f,
            otherScale = 0.92f,
        )
        // 经典文字稿式：左对齐带时间列，行距更舒展，整句点亮。
        ExLyricStyle.Classic -> ExLyricVisual(
            hasThemeStyle = true,
            layout = ExLyricLayout.Paper,
            align = ExLyricAlign.Start,
            fontAsset = null,
            highlight = ExLyricHighlight.Line,
            effect = ExLyricEffect.None,
            effectIntensity = 0f,
            currentScale = 1.12f,
            otherScale = 0.94f,
        )
        // 居中主色渐层高亮，行距更松，对应圆封面的唱盘留白。
        ExLyricStyle.Circle -> ExLyricVisual(
            hasThemeStyle = true,
            layout = ExLyricLayout.Paper,
            align = ExLyricAlign.Center,
            fontAsset = null,
            highlight = ExLyricHighlight.Gradient,
            effect = ExLyricEffect.None,
            effectIntensity = 0f,
            currentScale = 1.32f,
            otherScale = 0.86f,
        )
        // 最大字号 + 呼吸光晕，其余句压暗，像沉浸播放页一样把整屏交给当前句。
        ExLyricStyle.Immersive -> ExLyricVisual(
            hasThemeStyle = true,
            layout = ExLyricLayout.Scroll,
            align = ExLyricAlign.Center,
            fontAsset = null,
            highlight = ExLyricHighlight.Line,
            effect = ExLyricEffect.Glow,
            effectIntensity = 0.42f,
            currentScale = 1.46f,
            otherScale = 0.80f,
        )
    }
    return preset
}

private fun applyLyricA11y(
    visual: ExLyricVisual,
    highContrast: Boolean,
    eink: Boolean,
): ExLyricVisual {
    if (!highContrast && !eink) return visual
    return visual.copy(
        highlight = if (visual.highlight == ExLyricHighlight.Gradient) ExLyricHighlight.Line else visual.highlight,
        effect = ExLyricEffect.None,
        effectIntensity = 0f,
    )
}

/** 把 schema v2 的 `lyric_style` 规格映射成渲染用视觉参数；远程歌词样式包共用同一套映射。 */
internal fun exLyricVisualFromSpec(spec: LyricStyleSpec, theme: ResolvedTheme? = null): ExLyricVisual {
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
    val highlight = when (enumOrDefault(spec.highlight, VALID_HIGHLIGHTS, "line")) {
        "word" -> ExLyricHighlight.Word
        "word_sweep" -> ExLyricHighlight.WordSweep
        "gradient" -> ExLyricHighlight.Gradient
        else -> ExLyricHighlight.Line
    }
    val effect = when (enumOrDefault(spec.effect, VALID_EFFECTS, "none")) {
        "glow" -> ExLyricEffect.Glow
        "snow" -> ExLyricEffect.Snow
        "sand" -> ExLyricEffect.Sand
        "ripple" -> ExLyricEffect.Ripple
        "wave" -> ExLyricEffect.Wave
        else -> ExLyricEffect.None
    }
    val intensity = if (!spec.effectIntensity.isFinite()) 0.5f else spec.effectIntensity.coerceIn(0f, 1f)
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
        lineGapScale = clampTuning(spec.lineGap, ExLyricTuning.GAP_MIN, ExLyricTuning.GAP_MAX) ?: 1f,
    )
}

/**
 * 解析歌词视觉规格。
 * [userStyle] 为 null 表示调用方只关心主题自身声明（主题编辑器预览 / 旧测试）；
 * 界面传入当前用户选择（含 [ExLyricStyle.Auto]）：显式预设覆盖主题声明，Auto 先跟随主题声明，否则对齐播放页样式预设。
 * [remote] 为联网拉取的歌词样式包：非跟随播放器时直接使用包内参数并压过本地枚举偏好；跟随播放器时等同 Auto。
 * [tuning] 为用户级排版微调：在样式解析结果之上按字段覆盖（高对比/E-Ink 仍压过装饰性特效）。
 */
fun resolveExLyricVisual(
    theme: ResolvedTheme?,
    highContrast: Boolean = false,
    eink: Boolean = false,
    userStyle: ExLyricStyle? = null,
    playerStyle: ExPlayerStyle = ExPlayerStyle.AppleMusic,
    remote: RemoteLyricStyle? = null,
    tuning: ExLyricTuning = ExLyricTuning.NONE,
): ExLyricVisual {
    val visual = when {
        remote != null && !remote.followPlayer ->
            remote.visual ?: builtinExLyricVisual(remote.style.takeIf { it != ExLyricStyle.Auto } ?: ExLyricStyle.Apple)
        else -> {
            val explicit = if (remote == null) userStyle?.takeIf { it != ExLyricStyle.Auto } else null
            when {
                explicit != null -> builtinExLyricVisual(explicit)
                else -> {
                    val spec: LyricStyleSpec? = theme?.lyricStyle
                    if (spec == null) {
                        val resolved = if (remote != null) ExLyricStyle.Auto.resolve(playerStyle) else userStyle?.resolve(playerStyle)
                        if (resolved != null) {
                            builtinExLyricVisual(resolved)
                        } else {
                            ExLyricVisual(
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
                    } else {
                        exLyricVisualFromSpec(spec, theme)
                    }
                }
            }
        }
    }
    // 高对比 / E-Ink 覆盖装饰性特效；渐变高亮退化为整行点亮，颜色仍由无障碍色板控制。
    return applyLyricA11y(applyExLyricTuning(visual, tuning), highContrast, eink)
}


/** 非当前歌词句透明度：与设置里歌词预览的降调层级同口径；未声明歌词样式时沿用文字稿默认 0.80。 */
internal fun exLyricDimAlpha(visual: ExLyricVisual): Float = when {
    visual.effect == ExLyricEffect.Glow || visual.currentScale >= 1.40f -> 0.28f
    visual.highlight == ExLyricHighlight.Gradient -> 0.34f
    visual.highlight == ExLyricHighlight.WordSweep -> 0.42f
    visual.layout == ExLyricLayout.Paper -> 0.44f
    else -> 0.42f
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
