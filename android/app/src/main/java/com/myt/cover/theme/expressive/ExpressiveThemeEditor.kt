package com.myt.cover.theme.expressive

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.theme.schema.ResolvedTheme
import com.myt.cover.theme.schema.ThemeColor
import com.myt.cover.theme.schema.ThemeEditorJson
import com.myt.cover.theme.schema.ThemeMode
import com.myt.cover.theme.schema.ThemeResolveResult
import com.myt.cover.theme.schema.ThemeSchema
import com.myt.cover.theme.store.ThemeStore
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

internal fun formatThemeBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    if (bytes < 1024L * 1024L) return "${(bytes + 512L) / 1024L} KB"
    val tenths = (bytes * 10L + 512L * 1024L) / (1024L * 1024L)
    return "${tenths / 10}.${tenths % 10} MB"
}

/** 设置 · 我的主题：结构化主题编辑器（直接改表单，不要求手写 JSON）。 */
@Composable
internal fun ExThemeEditorPanel(
    themeId: String,
    themeName: String,
    themeJson: String,
    onSave: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val p = exPalette()
    var values by remember(themeId, themeJson) {
        mutableStateOf(ThemeEditorJson.initialValues(themeJson))
    }
    var error by remember(themeId) { mutableStateOf<String?>(null) }
    fun set(path: String, value: String) {
        values = values + (path to value)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 8.dp)
            .background(p.surface.copy(alpha = 0.05f), RoundedCornerShape(14.dp))
            .padding(12.dp)
            .testTag("ex-theme-editor"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ExText("编辑：$themeName", size = 15.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ExChip("保存", onClick = {
                val next = ThemeEditorJson.apply(themeJson, values)
                if (next == null) {
                    error = "数值格式无效"
                } else {
                    val check = ThemeSchema.check(next)
                    if (!check.ok) {
                        val issue = check.issues.firstOrNull { it.severity == "error" }
                        error = issue?.let { "${it.field}：${it.message}" } ?: "主题校验失败"
                    } else {
                        error = null
                        onSave(next)
                    }
                }
            }, selected = true, height = 28.dp, horizontalPadding = 10.dp)
            ExChip("取消", onClick = onCancel, height = 28.dp, horizontalPadding = 10.dp)
        }
        error?.let {
            ExText(it, size = 12.sp, weight = FontWeight.Medium, color = p.primary, maxLines = 3)
        }
        ExText("主题 id：$themeId", size = 11.sp, color = p.onSurfaceFaint)
        ThemeStylePreview(themeId, themeJson, values)

        EditorPair(
            { EditorInput("名称", values["name"].orEmpty()) { set("name", it) } },
            { EditorInput("作者", values["author"].orEmpty()) { set("author", it) } },
        )
        EditorSection("亮色令牌")
        EditorPair(
            { EditorInput("bg", values["light.bg"].orEmpty()) { set("light.bg", it) } },
            { EditorInput("panel", values["light.panel"].orEmpty()) { set("light.panel", it) } },
        )
        EditorPair(
            { EditorInput("ink", values["light.ink"].orEmpty()) { set("light.ink", it) } },
            { EditorInput("accent", values["light.accent"].orEmpty()) { set("light.accent", it) } },
        )
        EditorSection("暗色令牌")
        EditorPair(
            { EditorInput("bg", values["dark.bg"].orEmpty()) { set("dark.bg", it) } },
            { EditorInput("panel", values["dark.panel"].orEmpty()) { set("dark.panel", it) } },
        )
        EditorPair(
            { EditorInput("ink", values["dark.ink"].orEmpty()) { set("dark.ink", it) } },
            { EditorInput("accent", values["dark.accent"].orEmpty()) { set("dark.accent", it) } },
        )

        EditorSection("样式")
        EditorPair(
            { EditorInput("圆角", values["style.radius"].orEmpty()) { set("style.radius", it) } },
            { EditorInput("卡片圆角", values["style.card_radius"].orEmpty()) { set("style.card_radius", it) } },
        )
        EditorPair(
            { EditorInput("边框宽", values["style.border_width"].orEmpty()) { set("style.border_width", it) } },
            { EditorInput("阴影", values["style.shadow"].orEmpty()) { set("style.shadow", it) } },
        )
        EditorPair(
            { EditorInput("全局模糊", values["style.blur"].orEmpty()) { set("style.blur", it) } },
            { EditorToggles("serif / sharp", listOf("serif" to "style.serif", "sharp" to "style.sharp"), values) { set(it.first, it.second) } },
        )
        EditorPair(
            { EditorInput("界面字体", values["style.font_ui"].orEmpty()) { set("style.font_ui", it) } },
            { EditorInput("正文字体", values["style.font_body"].orEmpty()) { set("style.font_body", it) } },
        )
        EditorPair(
            { EditorInput("标题字体", values["style.font_title"].orEmpty()) { set("style.font_title", it) } },
            { EditorInput("等宽字体", values["style.font_mono"].orEmpty()) { set("style.font_mono", it) } },
        )

        EditorSection("页面骨架")
        EditorChoice("外壳", "layout.shell", listOf("side", "top"), values) { set(it.first, it.second) }
        EditorChoice("首页", "layout.home", listOf("ledger", "editorial", "shelf", "console", "spotlight", "terminal", "glass"), values) { set(it.first, it.second) }
        EditorChoice("资料库", "layout.library", listOf("grid", "list", "console", "spotlight", "terminal", "glass"), values) { set(it.first, it.second) }
        EditorChoice("播放器", "layout.player", listOf("dock", "stage", "split", "minimal"), values) { set(it.first, it.second) }
        EditorChoice("文字稿", "layout.transcript", listOf("flow", "split", "focus", "paper"), values) { set(it.first, it.second) }
        EditorChoice("设置", "layout.settings", listOf("sidebar", "tabs", "cards"), values) { set(it.first, it.second) }

        EditorSection("播放器样式")
        EditorChoice("版式", "player_style.archetype", listOf("cover", "vinyl", "poster", "minimal"), values) { set(it.first, it.second) }
        EditorChoice("封面", "player_style.cover", listOf("square", "circle", "disc", "hidden"), values) { set(it.first, it.second) }
        EditorChoice("进度条", "player_style.progress", listOf("line", "waveform", "segmented", "hidden"), values) { set(it.first, it.second) }
        EditorChoice("取色", "player_style.palette", listOf("theme", "cover"), values) { set(it.first, it.second) }
        EditorChoice("背景", "player_style.background", listOf("theme", "cover_blur", "asset"), values) { set(it.first, it.second) }
        EditorPair(
            { EditorInput("控制顺序（逗号分隔）", values["player_style.controls"].orEmpty()) { set("player_style.controls", it) } },
            { EditorInput("背景资源 id", values["player_style.background_asset"].orEmpty()) { set("player_style.background_asset", it) } },
        )

        EditorSection("歌词样式")
        EditorChoice("布局", "lyric_style.layout", listOf("scroll", "focus", "split", "paper"), values) { set(it.first, it.second) }
        EditorChoice("对齐", "lyric_style.align", listOf("center", "left"), values) { set(it.first, it.second) }
        EditorChoice("高亮", "lyric_style.highlight", listOf("line", "word", "word_sweep", "gradient"), values) { set(it.first, it.second) }
        EditorChoice("特效", "lyric_style.effect", listOf("none", "glow", "snow", "sand", "ripple", "wave"), values) { set(it.first, it.second) }
        EditorPair(
            { EditorInput("字体资源 id", values["lyric_style.font_asset"].orEmpty()) { set("lyric_style.font_asset", it) } },
            { EditorInput("特效强度 0..1", values["lyric_style.effect_intensity"].orEmpty()) { set("lyric_style.effect_intensity", it) } },
        )
        EditorPair(
            { EditorInput("当前句字号", values["lyric_style.sizes.current"].orEmpty()) { set("lyric_style.sizes.current", it) } },
            { EditorInput("其余行字号", values["lyric_style.sizes.other"].orEmpty()) { set("lyric_style.sizes.other", it) } },
        )

        EditorSection("特效")
        EditorChoice("背景特效", "effects.background", listOf("none", "glow", "scanlines", "grain", "ripple"), values) { set(it.first, it.second) }
        EditorPair(
            { EditorInput("强度 0..1", values["effects.intensity"].orEmpty()) { set("effects.intensity", it) } },
            {
                EditorToggles(
                    "封面辉光",
                    listOf("cover_glow" to "effects.cover_glow"),
                    values,
                ) { set(it.first, it.second) }
            },
        )

        EditorSection("页面背景（资源 id）")
        EditorPair(
            { EditorInput("亮色资源", values["background.light.asset"].orEmpty()) { set("background.light.asset", it) } },
            { EditorInput("暗色资源", values["background.dark.asset"].orEmpty()) { set("background.dark.asset", it) } },
        )
        EditorChoice("亮色 fit", "background.light.fit", listOf("cover", "contain", "stretch", "tile"), values) { set(it.first, it.second) }
        EditorTriple(
            { EditorInput("亮透明度", values["background.light.opacity"].orEmpty()) { set("background.light.opacity", it) } },
            { EditorInput("亮模糊", values["background.light.blur"].orEmpty()) { set("background.light.blur", it) } },
            { EditorInput("亮暗化", values["background.light.dim"].orEmpty()) { set("background.light.dim", it) } },
        )
        EditorChoice("暗色 fit", "background.dark.fit", listOf("cover", "contain", "stretch", "tile"), values) { set(it.first, it.second) }
        EditorTriple(
            { EditorInput("暗透明度", values["background.dark.opacity"].orEmpty()) { set("background.dark.opacity", it) } },
            { EditorInput("暗模糊", values["background.dark.blur"].orEmpty()) { set("background.dark.blur", it) } },
            { EditorInput("暗暗化", values["background.dark.dim"].orEmpty()) { set("background.dark.dim", it) } },
        )

        EditorSection("卡片材质")
        EditorPair(
            { EditorInput("图片资源 id", values["style.card_background.asset"].orEmpty()) { set("style.card_background.asset", it) } },
            { EditorInput("九宫格 slice", values["style.card_background.slice"].orEmpty()) { set("style.card_background.slice", it) } },
        )
        EditorPair(
            { EditorInput("透明度", values["style.card_background.opacity"].orEmpty()) { set("style.card_background.opacity", it) } },
            {
                EditorToggles(
                    "平铺中段",
                    listOf("tile" to "style.card_background.tile"),
                    values,
                ) { set(it.first, it.second) }
            },
        )
    }
}

@Composable
private fun ThemeStylePreview(themeId: String, themeJson: String, values: Map<String, String>) {
    val p = exPalette()
    val ctx = LocalContext.current
    val resolved = remember(themeJson, values, p.dark) { resolveEditorDraft(themeJson, values, p.dark) } ?: return
    val assetsDir = remember(themeId) {
        runCatching { ThemeStore.assetDir(ctx, themeId).absolutePath }.getOrNull()
    }
    val player = remember(resolved) { resolveExPlayerVisual(resolved, ExPlayerStyle.AppleMusic) }
    val lyric = remember(resolved) { resolveExLyricVisual(resolved) }
    val lyricFont = rememberExFontForAsset(resolved, assetsDir, lyric.fontAsset, ExFontFamily)
    val bg = previewToken(resolved, "bg", p.surface)
    val panel = previewToken(resolved, "panel", p.surfaceHigh)
    val ink = previewToken(resolved, "ink", p.onSurface)
    val accent = previewToken(resolved, "accent", p.primary)
    val onAccent = previewToken(resolved, "on_accent", bg)
    val muted = ink.copy(alpha = 0.56f)
    val track = ink.copy(alpha = 0.14f)
    val coverName = when (player.cover) {
        ExCoverShape.Square -> "方形"
        ExCoverShape.Circle -> "圆形"
        ExCoverShape.Disc -> "唱片"
        ExCoverShape.Hidden -> "隐藏"
    }
    val floor = when (player.progress) {
        ExProgressStyle.Line -> "线性"
        ExProgressStyle.Waveform -> "波浪"
        ExProgressStyle.Segmented -> "分段"
        ExProgressStyle.Hidden -> "隐藏"
    }
    val playerDesc = "播放器 ${player.archetype} 封面$coverName 进度$floor 控制${player.controls.joinToString("+")}"
    val lyricDesc = "歌词 ${lyric.layout?.name ?: "默认"} 对齐${lyric.align?.name ?: "自动"} " +
        "高亮${lyric.highlight.name} 特效${lyric.effect.name}"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.surface.copy(alpha = 0.05f), RoundedCornerShape(12.dp))
            .padding(10.dp)
            .testTag("ex-theme-style-preview"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ExText("预览", size = 11.sp, weight = FontWeight.SemiBold, color = p.onSurfaceFaint)
        // 播放器缩略：随 player_style 的封面形状、进度条与播控顺序实时变化。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(bg)
                .padding(12.dp)
                .testTag("ex-theme-preview-player")
                .semantics { stateDescription = playerDesc },
        ) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                if (player.cover != ExCoverShape.Hidden) {
                    val coverShape = when (player.cover) {
                        ExCoverShape.Square -> RoundedCornerShape(10.dp)
                        ExCoverShape.Circle, ExCoverShape.Disc -> CircleShape
                        ExCoverShape.Hidden -> RoundedCornerShape(0.dp)
                    }
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(coverShape)
                            .background(Brush.linearGradient(listOf(accent, panel))),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (player.cover == ExCoverShape.Disc) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(bg.copy(alpha = 0.92f)))
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    ExText("正在播放", size = 10.sp, weight = FontWeight.SemiBold, color = muted)
                    ExText("示例节目 · 第 12 集", size = 13.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1)
                    Spacer(Modifier.height(7.dp))
                    PreviewProgressBar(
                        style = player.progress,
                        modifier = Modifier.fillMaxWidth().height(5.dp),
                        active = accent,
                        track = track,
                    )
                    Spacer(Modifier.height(9.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        player.controls.forEach { key ->
                            when (key) {
                                "prev" -> MpIcon(MpIconKind.SkipPrev, Modifier.size(16.dp), ink)
                                "next" -> MpIcon(MpIconKind.SkipNext, Modifier.size(16.dp), ink)
                                "play" -> Box(
                                    Modifier.size(24.dp).clip(CircleShape).background(accent),
                                    contentAlignment = Alignment.Center,
                                ) { MpIcon(MpIconKind.Play, Modifier.size(13.dp), onAccent) }
                                "like" -> ExGlyph(ExGlyphKind.Heart, tint = ink, size = 16.dp)
                                "queue" -> MpIcon(MpIconKind.QueueAdd, Modifier.size(16.dp), ink)
                                "repeat" -> ExGlyph(ExGlyphKind.Repeat, tint = ink, size = 16.dp)
                                "shuffle" -> ExGlyph(ExGlyphKind.Shuffle, tint = ink, size = 16.dp)
                            }
                        }
                    }
                }
            }
        }
        // 歌词缩略：对齐、字号倍率、高亮方式、布局与局部特效实时反映。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(panel)
                .testTag("ex-theme-preview-lyric")
                .semantics { stateDescription = lyricDesc },
            contentAlignment = Alignment.Center,
        ) {
            PreviewLyricEffect(
                effect = lyric.effect,
                intensity = lyric.effectIntensity,
                accent = accent,
                modifier = Modifier.matchParentSize(),
            )
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalAlignment = if (lyric.align == ExLyricAlign.Start) Alignment.Start else Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                val align = if (lyric.align == ExLyricAlign.Start) TextAlign.Start else TextAlign.Center
                val otherSize = (14f * lyric.otherScale).coerceIn(10f, 22f).sp
                val currentSize = (19f * lyric.currentScale).coerceIn(13f, 32f).sp
                if (lyric.layout != ExLyricLayout.Focus) {
                    Text(
                        text = "风从海岸缓缓吹来",
                        modifier = Modifier.fillMaxWidth(),
                        color = muted.copy(alpha = 0.72f),
                        fontSize = otherSize,
                        fontFamily = lyricFont,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        textAlign = align,
                    )
                }
                Text(
                    text = previewLyricHighlight(
                        "此刻的歌词会随样式变化",
                        lyric.highlight,
                        accent,
                        ink,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    color = ink,
                    fontSize = currentSize,
                    fontFamily = lyricFont,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    textAlign = align,
                )
                if (lyric.layout != ExLyricLayout.Focus) {
                    Text(
                        text = "下一句继续向前",
                        modifier = Modifier.fillMaxWidth(),
                        color = muted.copy(alpha = 0.72f),
                        fontSize = otherSize,
                        fontFamily = lyricFont,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        textAlign = align,
                    )
                }
            }
        }
    }
}

private fun resolveEditorDraft(themeJson: String, values: Map<String, String>, dark: Boolean): ResolvedTheme? {
    val mode = if (dark) ThemeMode.Dark else ThemeMode.Light
    val draft = runCatching { ThemeEditorJson.apply(themeJson, values) }.getOrNull()
    val fromDraft = draft?.let { (ThemeSchema.resolve(it, mode) as? ThemeResolveResult.Ok)?.theme }
    if (fromDraft != null) return fromDraft
    return (ThemeSchema.resolve(themeJson, mode) as? ThemeResolveResult.Ok)?.theme
        ?: run {
            val other = if (dark) ThemeMode.Light else ThemeMode.Dark
            (ThemeSchema.resolve(themeJson, other) as? ThemeResolveResult.Ok)?.theme
        }
}

private fun previewToken(theme: ResolvedTheme, name: String, fallback: Color): Color =
    runCatching { Color(ThemeColor.toArgb(theme.tokens.colorHex(name))) }.getOrDefault(fallback)

@Composable
private fun PreviewProgressBar(
    style: ExProgressStyle,
    modifier: Modifier,
    active: Color,
    track: Color,
) {
    when (style) {
        ExProgressStyle.Hidden -> Spacer(modifier)
        ExProgressStyle.Segmented -> Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            repeat(8) { i ->
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                        .background(if (i < 3) active else track),
                )
            }
        }
        ExProgressStyle.Waveform -> Canvas(modifier) {
            val bars = 26
            val unit = size.width / bars
            for (i in 0 until bars) {
                val frac = 0.28f + ((i * 7) % 9) / 12f
                val h = size.height * frac
                drawRoundRect(
                    color = if (i < 10) active else track,
                    topLeft = Offset(i * unit, (size.height - h) / 2f),
                    size = Size(unit * 0.52f, h),
                    cornerRadius = CornerRadius(unit * 0.26f, unit * 0.26f),
                )
            }
        }
        ExProgressStyle.Line -> Box(modifier.clip(CircleShape).background(track)) {
            Box(Modifier.fillMaxWidth(0.36f).fillMaxHeight().clip(CircleShape).background(active))
        }
    }
}

private fun previewLyricHighlight(
    text: String,
    highlight: ExLyricHighlight,
    accent: Color,
    ink: Color,
): AnnotatedString = buildAnnotatedString {
    append(text)
    when (highlight) {
        ExLyricHighlight.Word, ExLyricHighlight.WordSweep -> {
            val cut = (text.length * 0.45f).toInt().coerceIn(1, text.length)
            addStyle(SpanStyle(color = accent), 0, cut)
            addStyle(SpanStyle(color = ink), cut, text.length)
        }
        ExLyricHighlight.Gradient -> addStyle(SpanStyle(color = accent), 0, text.length)
        ExLyricHighlight.Line -> addStyle(SpanStyle(color = ink), 0, text.length)
    }
}

@Composable
private fun PreviewLyricEffect(
    effect: ExLyricEffect,
    intensity: Float,
    accent: Color,
    modifier: Modifier,
) {
    val k = intensity.coerceIn(0f, 1f)
    if (effect == ExLyricEffect.None || k <= 0f) return
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        when (effect) {
            ExLyricEffect.None -> Unit
            ExLyricEffect.Glow -> drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.26f * k), Color.Transparent),
                    center = Offset(w * 0.5f, h * 0.5f),
                    radius = w * 0.42f,
                ),
                radius = w * 0.42f,
                center = Offset(w * 0.5f, h * 0.5f),
            )
            ExLyricEffect.Snow -> repeat(14) { i ->
                val x = ((i * 37 + 11) % 100) / 100f * w
                val y = ((i * 53 + 17) % 100) / 100f * h
                drawCircle(
                    color = accent.copy(alpha = (0.20f + 0.30f * k) * (0.55f + (i % 3) * 0.15f)),
                    radius = (1.2f + (i % 3) * 0.8f).dp.toPx(),
                    center = Offset(x, y),
                )
            }
            ExLyricEffect.Sand -> for (i in 0 until 4) {
                val y = h * (i + 0.5f) / 4f
                drawLine(
                    color = accent.copy(alpha = 0.14f * k),
                    start = Offset(w * 0.08f, y),
                    end = Offset(w * (0.40f + i * 0.12f), y),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            ExLyricEffect.Ripple -> for (i in 0..2) {
                drawCircle(
                    color = accent.copy(alpha = (0.20f - i * 0.05f) * k),
                    radius = h * (0.22f + i * 0.16f),
                    center = Offset(w * 0.5f, h * 0.5f),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
            ExLyricEffect.Wave -> {
                val path = Path()
                val y0 = h * 0.82f
                path.moveTo(0f, y0)
                val steps = 24
                for (i in 1..steps) {
                    val x = w * i / steps
                    val y = y0 + kotlin.math.sin(i * 0.8f) * 4.dp.toPx()
                    path.lineTo(x, y)
                }
                drawPath(path, accent.copy(alpha = 0.30f * k), style = Stroke(width = 1.4f.dp.toPx()))
            }
        }
    }
}

@Composable
private fun EditorSection(title: String) {
    ExText(title, size = 12.5.sp, weight = FontWeight.Bold, color = exPalette().onSurface.copy(alpha = 0.7f), modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun EditorPair(a: @Composable () -> Unit, b: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { a() }
        Box(Modifier.weight(1f)) { b() }
    }
}

@Composable
private fun EditorTriple(a: @Composable () -> Unit, b: @Composable () -> Unit, c: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.weight(1f)) { a() }
        Box(Modifier.weight(1f)) { b() }
        Box(Modifier.weight(1f)) { c() }
    }
}

@Composable
private fun EditorInput(label: String, value: String, onChange: (String) -> Unit) {
    val p = exPalette()
    Column(Modifier.fillMaxWidth()) {
        ExText(label, size = 11.sp, color = p.onSurfaceFaint, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .background(p.onSurface.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
                .border(1.dp, p.onSurface.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = ExFontFamily,
                    color = p.onSurface,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                cursorBrush = SolidColor(p.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun EditorChoice(
    label: String,
    path: String,
    options: List<String>,
    values: Map<String, String>,
    onPick: (Pair<String, String>) -> Unit,
) {
    val selected = values[path].orEmpty()
    Column(Modifier.fillMaxWidth()) {
        ExText(label, size = 11.sp, color = exPalette().onSurfaceFaint)
        Spacer(Modifier.height(3.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { opt ->
                ExChip(
                    text = opt,
                    selected = selected == opt,
                    onClick = { onPick(path to opt) },
                    height = 26.dp,
                    horizontalPadding = 9.dp,
                )
            }
        }
    }
}

@Composable
private fun EditorToggles(
    label: String,
    items: List<Pair<String, String>>,
    values: Map<String, String>,
    onToggle: (Pair<String, String>) -> Unit,
) {
    val p = exPalette()
    Column(Modifier.fillMaxWidth()) {
        ExText(label, size = 11.sp, color = p.onSurfaceFaint)
        Spacer(Modifier.height(3.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.forEach { (text, path) ->
                val on = values[path] == "1"
                ExChip(
                    text = text,
                    selected = on,
                    onClick = { onToggle(path to if (on) "0" else "1") },
                    height = 26.dp,
                    horizontalPadding = 9.dp,
                )
            }
        }
    }
}

/** 主题资源图库：搜索、按大小/路径排序、占用统计、按需移除与未引用清理。 */
@Composable
internal fun ExThemeAssetsPanel(
    themeId: String,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
    onCleanup: () -> Unit,
) {
    val p = exPalette()
    val ctx = LocalContext.current
    var query by remember(themeId) { mutableStateOf("") }
    var bySize by remember(themeId) { mutableStateOf(false) }
    val all = ThemeStore.listAssets(ctx, themeId)
    val shown = all
        .filter { query.isBlank() || it.path.contains(query.trim(), ignoreCase = true) || it.id.contains(query.trim(), ignoreCase = true) }
        .let { list -> if (bySize) list.sortedByDescending { it.bytes } else list.sortedBy { it.path } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 6.dp)
            .background(p.surface.copy(alpha = 0.05f), RoundedCornerShape(14.dp))
            .padding(10.dp)
            .testTag("ex-theme-assets"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ExText("资源 ${all.size}", size = 13.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ExChip(if (bySize) "按大小" else "按路径", onClick = { bySize = !bySize }, height = 26.dp, horizontalPadding = 9.dp)
            ExChip("清理未引用", onClick = onCleanup, height = 26.dp, horizontalPadding = 9.dp)
            ExChip("导入", onClick = onAdd, selected = true, height = 26.dp, horizontalPadding = 9.dp)
        }
        EditorInput("搜索资源", query) { query = it }
        if (shown.isEmpty()) {
            ExText("暂无资源", size = 12.sp, color = p.onSurfaceFaint)
        } else {
            shown.forEach { a ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        ExText(a.path, size = 12.sp, weight = FontWeight.Medium, maxLines = 1)
                        ExText(
                            if (a.exists) "${a.kind} · ${formatThemeBytes(a.bytes)}" else "${a.kind} · 缺失",
                            size = 10.5.sp,
                            color = if (a.exists) p.onSurfaceFaint else p.primary,
                        )
                    }
                    ExChip("移除", onClick = { onRemove(a.path) }, height = 24.dp, horizontalPadding = 8.dp)
                }
            }
        }
    }
}
