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

data class ResolvedTheme(
    val id: String,
    val name: String,
    val mode: ThemeMode,
    val dark: Boolean,
    val tokens: ResolvedTokens,
    val style: ResolvedStyle,
) {
    companion object {
        fun fromJson(o: JSONObject): ResolvedTheme? {
            val mode = ThemeMode.fromKey(o.optString("mode", "")) ?: return null
            val tokens = o.optJSONObject("tokens") ?: return null
            val style = o.optJSONObject("style") ?: return null
            return ResolvedTheme(
                id = o.optString("id", ""),
                name = o.optString("name", ""),
                mode = mode,
                dark = o.optBoolean("dark", mode == ThemeMode.Dark),
                tokens = ResolvedTokens.fromJson(tokens),
                style = ResolvedStyle.fromJson(style),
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
