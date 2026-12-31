package com.myt.cover.theme.schema

import org.json.JSONObject

/**
 * 主题 schema v1 的 Android 侧模型（与 `crates/mt-core/src/theme` 对齐）。
 *
 * 真机优先由共享 Rust 内核校验/解析；JVM 单测与内核不可用时由 [ThemeSchemaKotlin] 纯 Kotlin 回退，
 * 两边输出同一组语义结果。
 */
enum class ThemeMode(val key: String) {
    Light("light"),
    Dark("dark");

    companion object {
        fun fromKey(raw: String?): ThemeMode? = entries.firstOrNull { it.key == raw }
    }
}

data class ThemeIssue(
    val severity: String,
    val field: String,
    val message: String,
) {
    val isError: Boolean get() = severity == SEVERITY_ERROR

    companion object {
        const val SEVERITY_ERROR = "error"
        const val SEVERITY_WARNING = "warning"

        fun error(field: String, message: String) = ThemeIssue(SEVERITY_ERROR, field, message)
        fun warning(field: String, message: String) = ThemeIssue(SEVERITY_WARNING, field, message)

        internal fun fromJson(o: JSONObject): ThemeIssue = ThemeIssue(
            severity = o.optString("severity", SEVERITY_ERROR),
            field = o.optString("field", ""),
            message = o.optString("message", ""),
        )
    }
}

data class ThemeCheck(
    val id: String,
    val name: String,
    val ok: Boolean,
    val issues: List<ThemeIssue>,
) {
    val errors: List<ThemeIssue> get() = issues.filter { it.isError }
    val warnings: List<ThemeIssue> get() = issues.filter { !it.isError }

    companion object {
        internal fun fromJson(o: JSONObject): ThemeCheck {
            val issues = ArrayList<ThemeIssue>()
            o.optJSONArray("issues")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { issues.add(ThemeIssue.fromJson(it)) }
                }
            }
            return ThemeCheck(
                id = o.optString("id", ""),
                name = o.optString("name", ""),
                ok = o.optBoolean("ok", false),
                issues = issues,
            )
        }
    }
}

/** 解析后的 21 个颜色令牌（键为 `theme.json` 里的 snake_case 字段名，值为小写 `#rrggbb`/`#rrggbbaa`）。 */
data class ResolvedTokens(
    val colors: Map<String, String>,
) {
    operator fun get(name: String): String? = colors[name]

    fun colorHex(name: String): String = colors[name] ?: "#000000"

    /** Compose `Color(Long)` 使用的 `0xAARRGGBB`。 */
    fun color(name: String): Long = ThemeColor.toArgb(colorHex(name))

    val bg: String get() = colorHex("bg")
    val panel: String get() = colorHex("panel")
    val panel2: String get() = colorHex("panel2")
    val ink: String get() = colorHex("ink")
    val soft: String get() = colorHex("soft")
    val muted: String get() = colorHex("muted")
    val dim: String get() = colorHex("dim")
    val bright: String get() = colorHex("bright")
    val line: String get() = colorHex("line")
    val line2: String get() = colorHex("line2")
    val accent: String get() = colorHex("accent")
    val accent2: String get() = colorHex("accent2")
    val accentInk: String get() = colorHex("accent_ink")
    val onAccent: String get() = colorHex("on_accent")
    val track: String get() = colorHex("track")
    val coverbg: String get() = colorHex("coverbg")
    val nav: String get() = colorHex("nav")
    val nav2: String get() = colorHex("nav2")
    val navIn: String get() = colorHex("nav_in")
    val navMuted: String get() = colorHex("nav_muted")
    val navLine: String get() = colorHex("nav_line")

    companion object {
        /** 与 `mt_core::theme::COLOR_FIELDS` 同序。 */
        val FIELDS: List<String> = listOf(
            "bg", "panel", "panel2", "ink", "soft", "muted", "dim", "bright", "line", "line2",
            "accent", "accent2", "accent_ink", "on_accent", "track", "coverbg",
            "nav", "nav2", "nav_in", "nav_muted", "nav_line",
        )

        internal fun fromJson(o: JSONObject): ResolvedTokens {
            val map = LinkedHashMap<String, String>(FIELDS.size)
            for (name in FIELDS) map[name] = o.optString(name, "#000000")
            return ResolvedTokens(map)
        }
    }
}

data class ResolvedStyle(
    val radius: Float?,
    val cardRadius: Float?,
    val borderWidth: Float,
    val shadow: Float,
    val blur: Float,
    val serif: Boolean,
    val sharp: Boolean,
    val fontUi: String,
    val fontBody: String,
    val fontMono: String,
    val fontTitle: String,
) {
    companion object {
        internal fun fromJson(o: JSONObject): ResolvedStyle = ResolvedStyle(
            radius = o.optDoubleOrNull("radius")?.toFloat(),
            cardRadius = o.optDoubleOrNull("card_radius")?.toFloat(),
            borderWidth = o.optDouble("border_width", 1.0).toFloat(),
            shadow = o.optDouble("shadow", 1.0).toFloat(),
            blur = o.optDouble("blur", 0.0).toFloat(),
            serif = o.optBoolean("serif", false),
            sharp = o.optBoolean("sharp", false),
            fontUi = o.optString("font_ui", "Segoe UI"),
            fontBody = o.optString("font_body", "Segoe UI"),
            fontMono = o.optString("font_mono", "Consolas"),
            fontTitle = o.optString("font_title", "Segoe UI"),
        )
    }
}

enum class AssetKind(val key: String) {
    Font("font"),
    Image("image");

    companion object {
        fun fromKey(raw: String?): AssetKind = entries.firstOrNull { it.key == raw } ?: Image
    }
}

/** 主题包里的一个资源引用；`path` 相对主题包 `assets/` 的正斜杠路径。 */
data class ThemeAsset(
    val id: String,
    val kind: AssetKind,
    val path: String,
    val sha256: String? = null,
    val bytes: Long? = null,
) {
    companion object {
        internal fun fromJson(o: JSONObject): ThemeAsset = ThemeAsset(
            id = o.optString("id", ""),
            kind = AssetKind.fromKey(o.optString("kind", "image")),
            path = o.optString("path", ""),
            sha256 = o.optStringOrNull("sha256"),
            bytes = (o.opt("bytes") as? Number)?.toLong(),
        )
    }
}

enum class BackgroundFit(val key: String) {
    Cover("cover"),
    Contain("contain"),
    Tile("tile"),
    Stretch("stretch");

    companion object {
        fun fromKey(raw: String?): BackgroundFit = entries.firstOrNull { it.key == raw } ?: Cover
    }
}

data class BackgroundLayer(
    val asset: String,
    val fit: BackgroundFit = BackgroundFit.Cover,
    val opacity: Float = 1f,
    val blur: Float = 0f,
    val dim: Float = 0f,
) {
    companion object {
        internal fun fromJson(o: JSONObject): BackgroundLayer = BackgroundLayer(
            asset = o.optString("asset", ""),
            fit = BackgroundFit.fromKey(o.optString("fit", "cover")),
            opacity = o.optDouble("opacity", 1.0).toFloat(),
            blur = o.optDouble("blur", 0.0).toFloat(),
            dim = o.optDouble("dim", 0.0).toFloat(),
        )
    }
}

data class ThemeBackground(
    val light: BackgroundLayer? = null,
    val dark: BackgroundLayer? = null,
) {
    val isEmpty: Boolean get() = light == null && dark == null

    /** 缺当前模式时回退另一模式，与 Rust `for_mode` 一致。 */
    fun forMode(isDark: Boolean): BackgroundLayer? =
        if (isDark) dark ?: light else light ?: dark

    companion object {
        internal fun fromJson(o: JSONObject?): ThemeBackground {
            if (o == null) return ThemeBackground()
            return ThemeBackground(
                light = o.optJSONObject("light")?.let { BackgroundLayer.fromJson(it) },
                dark = o.optJSONObject("dark")?.let { BackgroundLayer.fromJson(it) },
            )
        }
    }
}

data class NineSlice(
    val asset: String,
    val slice: Float,
    val tile: Boolean = false,
    val opacity: Float = 1f,
) {
    companion object {
        internal fun fromJson(o: JSONObject): NineSlice = NineSlice(
            asset = o.optString("asset", ""),
            slice = o.optDouble("slice", 1.0).toFloat(),
            tile = o.optBoolean("tile", false),
            opacity = o.optDouble("opacity", 1.0).toFloat(),
        )
    }
}

enum class EffectKind(val key: String) {
    None("none"),
    Glow("glow"),
    Scanlines("scanlines"),
    Grain("grain"),
    Ripple("ripple");

    companion object {
        fun fromKey(raw: String?): EffectKind = entries.firstOrNull { it.key == raw } ?: None
    }
}

data class ThemeEffects(
    val background: EffectKind = EffectKind.None,
    val intensity: Float = 0.5f,
    val coverGlow: Boolean = false,
) {
    companion object {
        val DEFAULT = ThemeEffects()

        internal fun fromJson(o: JSONObject?): ThemeEffects {
            if (o == null) return DEFAULT
            return ThemeEffects(
                background = EffectKind.fromKey(o.optString("background", "none")),
                intensity = o.optDouble("intensity", 0.5).toFloat(),
                coverGlow = o.optBoolean("cover_glow", false),
            )
        }
    }
}

enum class SurfaceRole(val key: String) {
    Bg("bg"),
    Panel("panel"),
    Panel2("panel2"),
    Accent("accent"),
    Accent2("accent2"),
    Nav("nav"),
    Track("track"),
    Transparent("transparent");

    companion object {
        fun fromKey(raw: String?): SurfaceRole? = entries.firstOrNull { it.key == raw }
    }
}

enum class FontRole(val key: String) {
    Ui("ui"),
    Body("body"),
    Title("title"),
    Mono("mono");

    companion object {
        fun fromKey(raw: String?): FontRole? = entries.firstOrNull { it.key == raw }
    }
}

data class Recipe(
    val surface: SurfaceRole? = null,
    val border: SurfaceRole? = null,
    val text: SurfaceRole? = null,
    val radius: Float? = null,
    val borderWidth: Float? = null,
    val shadow: Float? = null,
    val blur: Float? = null,
    val padding: Float? = null,
    val font: FontRole? = null,
) {
    companion object {
        internal fun fromJson(o: JSONObject): Recipe = Recipe(
            surface = SurfaceRole.fromKey(o.optStringOrNull("surface")),
            border = SurfaceRole.fromKey(o.optStringOrNull("border")),
            text = SurfaceRole.fromKey(o.optStringOrNull("text")),
            radius = o.optDoubleOrNull("radius")?.toFloat(),
            borderWidth = o.optDoubleOrNull("border_width")?.toFloat(),
            shadow = o.optDoubleOrNull("shadow")?.toFloat(),
            blur = o.optDoubleOrNull("blur")?.toFloat(),
            padding = o.optDoubleOrNull("padding")?.toFloat(),
            font = FontRole.fromKey(o.optStringOrNull("font")),
        )
    }
}

data class ThemeLayout(
    val shell: String = "side",
    val home: String = "ledger",
    val library: String = "grid",
    val player: String = "dock",
    val transcript: String = "flow",
    val settings: String = "sidebar",
    val homeModules: List<String> = HOME_MODULES,
    val libraryModules: List<String> = LIBRARY_MODULES,
) {
    companion object {
        val HOME_MODULES: List<String> = listOf("hero", "search", "continue", "latest", "shows", "picks")
        val LIBRARY_MODULES: List<String> = listOf("search", "tabs", "groups", "shows", "episodes")
        val DEFAULT = ThemeLayout()

        internal fun fromJson(o: JSONObject?): ThemeLayout {
            if (o == null) return DEFAULT
            fun text(key: String, fallback: String): String =
                o.optString(key, fallback).ifEmpty { fallback }
            return ThemeLayout(
                shell = text("shell", "side"),
                home = text("home", "ledger"),
                library = text("library", "grid"),
                player = text("player", "dock"),
                transcript = text("transcript", "flow"),
                settings = text("settings", "sidebar"),
                homeModules = stringList(o, "home_modules", HOME_MODULES),
                libraryModules = stringList(o, "library_modules", LIBRARY_MODULES),
            )
        }

        private fun stringList(o: JSONObject, key: String, fallback: List<String>): List<String> {
            val arr = o.optJSONArray(key) ?: return fallback
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                if (item is String) out.add(item)
            }
            return out.ifEmpty { fallback }
        }
    }
}

data class PlayerStyleSpec(
    val archetype: String = "cover",
    val cover: String = "square",
    val controls: List<String> = listOf("prev", "play", "next"),
    val progress: String = "line",
    val palette: String = "theme",
    val background: String = "theme",
    val backgroundAsset: String? = null,
) {
    companion object {
        internal fun fromJson(o: JSONObject?): PlayerStyleSpec? {
            if (o == null) return null
            val controls = ArrayList<String>()
            o.optJSONArray("controls")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.opt(i)
                    if (item is String) controls.add(item)
                }
            }
            return PlayerStyleSpec(
                archetype = o.optString("archetype", "cover").ifEmpty { "cover" },
                cover = o.optString("cover", "square").ifEmpty { "square" },
                controls = controls.ifEmpty { listOf("prev", "play", "next") },
                progress = o.optString("progress", "line").ifEmpty { "line" },
                palette = o.optString("palette", "theme").ifEmpty { "theme" },
                background = o.optString("background", "theme").ifEmpty { "theme" },
                backgroundAsset = if (o.has("background_asset") && !o.isNull("background_asset")) {
                    o.optString("background_asset", "")
                } else {
                    null
                },
            )
        }
    }
}

data class LyricSizes(
    val current: Float = 1.15f,
    val other: Float = 1.0f,
) {
    companion object {
        internal fun fromJson(o: JSONObject?): LyricSizes = LyricSizes(
            current = (o?.opt("current") as? Number)?.toFloat() ?: 1.15f,
            other = (o?.opt("other") as? Number)?.toFloat() ?: 1.0f,
        )
    }
}

data class LyricStyleSpec(
    val layout: String = "scroll",
    val align: String = "center",
    val fontAsset: String? = null,
    val highlight: String = "line",
    val effect: String = "none",
    val effectIntensity: Float = 0.5f,
    /** 行距倍率：1.0 = 默认行距，样式包可声明更松/更紧的歌词排布。 */
    val lineGap: Float = 1.0f,
    val sizes: LyricSizes = LyricSizes(),
) {
    companion object {
        internal fun fromJson(o: JSONObject?): LyricStyleSpec? {
            if (o == null) return null
            return LyricStyleSpec(
                layout = o.optString("layout", "scroll").ifEmpty { "scroll" },
                align = o.optString("align", "center").ifEmpty { "center" },
                fontAsset = if (o.has("font_asset") && !o.isNull("font_asset")) {
                    o.optString("font_asset", "")
                } else {
                    null
                },
                highlight = o.optString("highlight", "line").ifEmpty { "line" },
                effect = o.optString("effect", "none").ifEmpty { "none" },
                effectIntensity = (o.opt("effect_intensity") as? Number)?.toFloat() ?: 0.5f,
                lineGap = (o.opt("line_gap") as? Number)?.toFloat() ?: 1.0f,
                sizes = LyricSizes.fromJson(o.optJSONObject("sizes")),
            )
        }
    }
}

data class ResolvedTheme(
    val id: String,
    val name: String,
    val mode: ThemeMode,
    val dark: Boolean,
    val tokens: ResolvedTokens,
    val style: ResolvedStyle,
    val layout: ThemeLayout = ThemeLayout.DEFAULT,
    val assets: List<ThemeAsset> = emptyList(),
    val background: ThemeBackground = ThemeBackground(),
    val cardBackground: NineSlice? = null,
    val effects: ThemeEffects = ThemeEffects.DEFAULT,
    val recipes: Map<String, Recipe> = emptyMap(),
    val playerStyle: PlayerStyleSpec? = null,
    val lyricStyle: LyricStyleSpec? = null,
) {
    fun asset(id: String): ThemeAsset? = assets.firstOrNull { it.id == id }

    fun recipe(slot: String): Recipe? = recipes[slot]

    companion object {
        fun fromJson(o: JSONObject): ResolvedTheme? {
            val mode = ThemeMode.fromKey(o.optString("mode", "")) ?: return null
            val tokens = o.optJSONObject("tokens") ?: return null
            val style = o.optJSONObject("style") ?: return null
            val assets = ArrayList<ThemeAsset>()
            o.optJSONArray("assets")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { assets.add(ThemeAsset.fromJson(it)) }
                }
            }
            val recipes = LinkedHashMap<String, Recipe>()
            o.optJSONObject("recipes")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val slot = keys.next()
                    obj.optJSONObject(slot)?.let { recipes[slot] = Recipe.fromJson(it) }
                }
            }
            return ResolvedTheme(
                id = o.optString("id", ""),
                name = o.optString("name", ""),
                mode = mode,
                dark = o.optBoolean("dark", mode == ThemeMode.Dark),
                tokens = ResolvedTokens.fromJson(tokens),
                style = ResolvedStyle.fromJson(style),
                layout = ThemeLayout.fromJson(o.optJSONObject("layout")),
                assets = assets,
                background = ThemeBackground.fromJson(o.optJSONObject("background")),
                cardBackground = o.optJSONObject("card_background")?.let { NineSlice.fromJson(it) },
                effects = ThemeEffects.fromJson(o.optJSONObject("effects")),
                recipes = recipes,
                playerStyle = PlayerStyleSpec.fromJson(o.optJSONObject("player_style")),
                lyricStyle = LyricStyleSpec.fromJson(o.optJSONObject("lyric_style")),
            )
        }
    }
}

sealed interface ThemeResolveResult {
    data class Ok(val theme: ResolvedTheme) : ThemeResolveResult
    data class Failed(val issues: List<ThemeIssue>) : ThemeResolveResult
}

/** `#rgb` / `#rrggbb` / `#rrggbbaa` → Compose `0xAARRGGBB`。 */
object ThemeColor {
    fun parseArgb(raw: String): Long? {
        val text = raw.trim()
        if (!text.startsWith("#")) return null
        val hex = text.substring(1)
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        fun byte(part: String): Int = part.toInt(16)
        return when (hex.length) {
            3 -> {
                val r = byte(hex.substring(0, 1)) * 0x11
                val g = byte(hex.substring(1, 2)) * 0x11
                val b = byte(hex.substring(2, 3)) * 0x11
                (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
            }
            6 -> {
                val r = byte(hex.substring(0, 2))
                val g = byte(hex.substring(2, 4))
                val b = byte(hex.substring(4, 6))
                (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
            }
            8 -> {
                val r = byte(hex.substring(0, 2))
                val g = byte(hex.substring(2, 4))
                val b = byte(hex.substring(4, 6))
                val a = byte(hex.substring(6, 8))
                (a.toLong() shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
            }
            else -> null
        }
    }

    fun toArgb(raw: String): Long = parseArgb(raw) ?: 0xFF000000L
}

internal fun JSONObject.optDoubleOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    return (opt(key) as? Number)?.toDouble()
}

internal fun JSONObject.optStringOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key, "")
}
