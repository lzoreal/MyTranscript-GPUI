package com.myt.cover.theme.schema

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 主题 schema v1 的纯 Kotlin 回退实现（JVM 单测无 .so、ABI 不符或 JNI 失败时使用）。
 *
 * 规则与 `crates/mt-core/src/theme` 逐项对齐：字段/范围校验、颜色派生、对比度警告、
 * 以及 `ResolvedTheme` 的完整 JSON 形状（字段名、默认值、可省略项与 Rust serde 输出一致）。
 */
internal object ThemeSchemaKotlin {
    private val COLOR_FIELDS = ResolvedTokens.FIELDS
    private val REQUIRED_FIELDS = setOf("bg", "panel", "ink", "accent")
    private val SHELL_VALUES = listOf("side", "top")
    private val HOME_VALUES = listOf("ledger", "editorial", "shelf", "console", "spotlight", "terminal", "glass")
    private val LIBRARY_VALUES = listOf("grid", "list", "console", "spotlight", "terminal", "glass")
    private val PLAYER_VALUES = listOf("dock", "stage", "split", "minimal")
    private val TRANSCRIPT_VALUES = listOf("flow", "split", "focus", "paper")
    private val SETTINGS_VALUES = listOf("sidebar", "tabs", "cards")
    private val HOME_MODULES = listOf("hero", "search", "continue", "latest", "shows", "picks")
    private val LIBRARY_MODULES = listOf("search", "tabs", "groups", "shows", "episodes")
    private val ASSET_KINDS = listOf("font", "image")
    private val BACKGROUND_FITS = listOf("cover", "contain", "tile", "stretch")
    private val EFFECT_KINDS = listOf("none", "glow", "scanlines", "grain", "ripple")
    private val SURFACE_ROLES = listOf("bg", "panel", "panel2", "accent", "accent2", "nav", "track", "transparent")
    private val FONT_ROLES = listOf("ui", "body", "title", "mono")
    private val RECIPE_SLOTS = listOf(
        "panel", "card", "button", "chip", "input", "nav", "dock", "overlay", "badge", "tab",
    )
    private val TOKEN_KEYS = COLOR_FIELDS.toSet()
    private val STYLE_KEYS = setOf(
        "radius", "card_radius", "border_width", "shadow", "blur", "serif", "sharp",
        "font_ui", "font_body", "font_mono", "font_title", "card_background",
    )
    private val LAYOUT_KEYS = setOf(
        "shell", "home", "library", "player", "transcript", "settings", "home_modules", "library_modules",
    )
    private val ASSET_KEYS = setOf("id", "kind", "path", "sha256", "bytes")
    private val LAYER_KEYS = setOf("asset", "fit", "opacity", "blur", "dim")
    private val NINE_SLICE_KEYS = setOf("asset", "slice", "tile", "opacity")
    private val EFFECT_KEYS = setOf("background", "intensity", "cover_glow")
    private val RECIPE_KEYS = setOf(
        "surface", "border", "text", "radius", "border_width", "shadow", "blur", "padding", "font",
    )
    private const val SCHEMA_MIN = 1
    private const val SCHEMA_MAX = 2
    private val PLAYER_ARCHETYPES = listOf("cover", "vinyl", "poster", "minimal")
    private val PLAYER_COVERS = listOf("square", "circle", "disc", "hidden")
    private val PLAYER_CONTROLS = listOf("prev", "play", "next", "shuffle", "repeat", "like", "queue")
    private val PLAYER_PROGRESS = listOf("line", "waveform", "segmented", "hidden")
    private val PLAYER_PALETTES = listOf("theme", "cover")
    private val PLAYER_BACKGROUNDS = listOf("theme", "cover_blur", "asset")
    private val LYRIC_LAYOUTS = listOf("scroll", "focus", "split", "paper")
    private val LYRIC_ALIGNS = listOf("center", "left")
    private val LYRIC_HIGHLIGHTS = listOf("line", "word", "word_sweep", "gradient")
    private val LYRIC_EFFECTS = listOf("none", "glow", "snow", "sand", "ripple", "wave")
    private val PLAYER_KEYS = setOf(
        "archetype", "cover", "controls", "progress", "palette", "background", "background_asset",
    )
    private val LYRIC_KEYS = setOf(
        "layout", "align", "font_asset", "highlight", "effect", "effect_intensity", "sizes",
    )
    private val LYRIC_SIZE_KEYS = setOf("current", "other")
    private val TOP_KEYS = setOf(
        "schema", "id", "name", "author", "readonly", "light", "dark", "style", "layout",
        "assets", "background", "effects", "recipes", "player_style", "lyric_style",
    )

    // ------------------------------------------------------------ JSON Schema

    fun schema(): JSONObject {
        fun fieldRef() = JSONObject().put("\$ref", "#/\$defs/color")
        fun fontField() = json("type" to "string", "minLength" to 1, "maxLength" to 80)

        val tokenProps = JSONObject()
        for (field in COLOR_FIELDS) tokenProps.put(field, fieldRef())

        return json(
            "\$schema" to "https://json-schema.org/draft/2020-12/schema",
            "\$id" to "https://mytranscript.local/schemas/theme-v2.json",
            "title" to "MyTranscript Theme",
            "description" to "Declarative theme spec: tokens, style and shell archetype.",
            "type" to "object",
            "additionalProperties" to false,
            "required" to listOf("id", "name"),
            "properties" to json(
                "schema" to json("type" to "integer", "enum" to listOf(SCHEMA_MIN, SCHEMA_MAX)),
                "id" to json(
                    "type" to "string",
                    "minLength" to 1,
                    "maxLength" to 64,
                    "pattern" to "^[A-Za-z0-9][A-Za-z0-9_.-]*\$",
                ),
                "name" to json("type" to "string", "minLength" to 1, "maxLength" to 80),
                "author" to json("type" to "string", "maxLength" to 80),
                "readonly" to json("type" to "boolean"),
                "light" to json("\$ref" to "#/\$defs/tokens"),
                "dark" to json("\$ref" to "#/\$defs/tokens"),
                "style" to json("\$ref" to "#/\$defs/style"),
                "layout" to json("\$ref" to "#/\$defs/layout"),
                "assets" to json(
                    "type" to "array",
                    "items" to json("\$ref" to "#/\$defs/asset"),
                ),
                "background" to json("\$ref" to "#/\$defs/background"),
                "effects" to json("\$ref" to "#/\$defs/effects"),
                "recipes" to json(
                    "type" to "object",
                    "propertyNames" to json("enum" to RECIPE_SLOTS),
                    "additionalProperties" to json("\$ref" to "#/\$defs/recipe"),
                ),
                "player_style" to json("\$ref" to "#/\$defs/player_style"),
                "lyric_style" to json("\$ref" to "#/\$defs/lyric_style"),
            ),
            "\$defs" to json(
                "color" to json(
                    "type" to "string",
                    "pattern" to "^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})\$",
                ),
                "tokens" to json(
                    "type" to "object",
                    "additionalProperties" to false,
                    "required" to REQUIRED_FIELDS.toList(),
                    "properties" to tokenProps,
                    "description" to "Sparse color tokens. Required: bg, panel, ink, accent; the rest are derived when omitted.",
                ),
                "style" to json(
                    "type" to "object",
                    "additionalProperties" to false,
                    "properties" to json(
                        "radius" to json("type" to "number", "minimum" to 0, "maximum" to 48),
                        "card_radius" to json("type" to "number", "minimum" to 0, "maximum" to 48),
                        "border_width" to json("type" to "number", "minimum" to 0, "maximum" to 4),
                        "shadow" to json("type" to "number", "minimum" to 0, "maximum" to 4),
                        "blur" to json("type" to "number", "minimum" to 0, "maximum" to 40),
                        "serif" to json("type" to "boolean"),
                        "sharp" to json("type" to "boolean"),
                        "font_ui" to fontField(),
                        "font_body" to fontField(),
                        "font_mono" to fontField(),
                        "font_title" to fontField(),
                        "card_background" to json("\$ref" to "#/\$defs/nine_slice"),
                    ),
                ),
                "layout" to json(
                    "type" to "object",
                    "additionalProperties" to false,
                    "properties" to json(
                        "shell" to json("type" to "string", "enum" to SHELL_VALUES),
                        "home" to json("type" to "string", "enum" to HOME_VALUES),
                        "library" to json("type" to "string", "enum" to LIBRARY_VALUES),
                        "player" to json("type" to "string", "enum" to PLAYER_VALUES),
                        "transcript" to json("type" to "string", "enum" to TRANSCRIPT_VALUES),
                        "settings" to json("type" to "string", "enum" to SETTINGS_VALUES),
                        "home_modules" to json(
                            "type" to "array",
                            "minItems" to 1,
                            "uniqueItems" to true,
                            "items" to json("type" to "string", "enum" to HOME_MODULES),
                        ),
                        "library_modules" to json(
                            "type" to "array",
                            "minItems" to 1,
                            "uniqueItems" to true,
                            "items" to json("type" to "string", "enum" to LIBRARY_MODULES),
                        ),
                    ),
                ),
                "asset" to json(
                    "type" to "object",
                    "additionalProperties" to false,
                    "required" to listOf("id", "path"),
                    "properties" to json(
                        "id" to json("type" to "string", "minLength" to 1, "maxLength" to 64),
                        "kind" to json("type" to "string", "enum" to ASSET_KINDS),
                        "path" to json("type" to "string", "minLength" to 1, "maxLength" to 200),
                        "sha256" to json("type" to "string", "pattern" to "^[0-9a-fA-F]{64}\$"),
                        "bytes" to json("type" to "integer", "minimum" to 0, "maximum" to 536870912),
                    ),
                ),
                "background_layer" to json(
                    "type" to "object",
                    "additionalProperties" to false,
                    "required" to listOf("asset"),
                    "properties" to json(
                        "asset" to json("type" to "string", "minLength" to 1),
                        "fit" to json("type" to "string", "enum" to BACKGROUND_FITS),
                        "opacity" to json("type" to "number", "minimum" to 0, "maximum" to 1),
                        "blur" to json("type" to "number", "minimum" to 0, "maximum" to 40),
                        "dim" to json("type" to "number", "minimum" to 0, "maximum" to 1),
                    ),
                ),
                "background" to json(
                    "type" to "object",
                    "additionalProperties" to false,
                    "properties" to json(
                        "light" to json("\$ref" to "#/\$defs/background_layer"),
                        "dark" to json("\$ref" to "#/\$defs/background_layer"),
                    ),
                ),
                "nine_slice" to json(
                    "type" to "object",
                    "additionalProperties" to false,
                    "required" to listOf("asset", "slice"),
                    "properties" to json(
                        "asset" to json("type" to "string", "minLength" to 1),
                        "slice" to json("type" to "number", "minimum" to 1, "maximum" to 128),
                        "tile" to json("type" to "boolean"),
                        "opacity" to json("type" to "number", "minimum" to 0, "maximum" to 1),
                    ),
                ),
                "effects" to json(
                    "type" to "object",
                    "additionalProperties" to false,
                    "properties" to json(
                        "background" to json("type" to "string", "enum" to EFFECT_KINDS),
                        "intensity" to json("type" to "number", "minimum" to 0, "maximum" to 1),
                        "cover_glow" to json("type" to "boolean"),
                    ),
                ),
                "recipe" to json(
                    "type" to "object",
                    "additionalProperties" to false,
                    "properties" to json(
                        "surface" to json("type" to "string", "enum" to SURFACE_ROLES),
                        "border" to json("type" to "string", "enum" to SURFACE_ROLES),
                        "text" to json("type" to "string", "enum" to SURFACE_ROLES),
                        "radius" to json("type" to "number", "minimum" to 0, "maximum" to 48),
                        "border_width" to json("type" to "number", "minimum" to 0, "maximum" to 4),
                        "shadow" to json("type" to "number", "minimum" to 0, "maximum" to 4),
                        "blur" to json("type" to "number", "minimum" to 0, "maximum" to 40),
                        "padding" to json("type" to "number", "minimum" to 0, "maximum" to 64),
                        "font" to json("type" to "string", "enum" to FONT_ROLES),
                    ),
                ),
                "player_style" to json(
                    "type" to "object",
                    "additionalProperties" to false,
                    "properties" to json(
                        "archetype" to json("type" to "string", "enum" to PLAYER_ARCHETYPES),
                        "cover" to json("type" to "string", "enum" to PLAYER_COVERS),
                        "controls" to json(
                            "type" to "array",
                            "minItems" to 1,
                            "uniqueItems" to true,
                            "contains" to json("const" to "play"),
                            "items" to json("type" to "string", "enum" to PLAYER_CONTROLS),
                        ),
                        "progress" to json("type" to "string", "enum" to PLAYER_PROGRESS),
                        "palette" to json("type" to "string", "enum" to PLAYER_PALETTES),
                        "background" to json("type" to "string", "enum" to PLAYER_BACKGROUNDS),
                        "background_asset" to json("type" to "string", "minLength" to 1, "maxLength" to 64),
                    ),
                ),
                "lyric_style" to json(
                    "type" to "object",
                    "additionalProperties" to false,
                    "properties" to json(
                        "layout" to json("type" to "string", "enum" to LYRIC_LAYOUTS),
                        "align" to json("type" to "string", "enum" to LYRIC_ALIGNS),
                        "font_asset" to json("type" to "string", "minLength" to 1, "maxLength" to 64),
                        "highlight" to json("type" to "string", "enum" to LYRIC_HIGHLIGHTS),
                        "effect" to json("type" to "string", "enum" to LYRIC_EFFECTS),
                        "effect_intensity" to json("type" to "number", "minimum" to 0, "maximum" to 1),
                        "sizes" to json(
                            "type" to "object",
                            "additionalProperties" to false,
                            "properties" to json(
                                "current" to json("type" to "number", "minimum" to 0.5, "maximum" to 2.5),
                                "other" to json("type" to "number", "minimum" to 0.5, "maximum" to 2.5),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    fun schemaJson(): String = schema().toString()

    // ------------------------------------------------------------ 校验

    fun check(themeJson: String): ThemeCheck {
        val root = try {
            JSONObject(themeJson)
        } catch (e: Exception) {
            return invalidJson("JSON 解析失败：${e.message}")
        }

        val issues = ArrayList<ThemeIssue>()
        for (key in root.keys()) {
            if (key !in TOP_KEYS) issues.add(ThemeIssue.error("", "unknown field `$key`"))
        }

        // schema（缺省 1；显式给出时必须是整数）
        var schema = 1
        if (root.has("schema") && !root.isNull("schema")) {
            val raw = root.opt("schema")
            if (raw is Number) {
                schema = raw.toInt()
                if (raw.toDouble() != schema.toDouble()) {
                    issues.add(ThemeIssue.error("schema", "schema 必须是整数"))
                }
            } else {
                issues.add(ThemeIssue.error("schema", "schema 必须是整数"))
            }
        }

        val id = readString(issues, root, "id", "id", required = true)
        val name = readString(issues, root, "name", "name", required = true)
        val author = readString(issues, root, "author", "author")
        if (root.has("readonly") && !root.isNull("readonly") && root.opt("readonly") !is Boolean) {
            issues.add(ThemeIssue.error("readonly", "readonly 必须是布尔值"))
        }

        if (schema != SCHEMA_MIN && schema != SCHEMA_MAX) {
            issues.add(ThemeIssue.error("schema", "只支持 schema 1 或 2，收到 $schema"))
        } else if (schema < SCHEMA_MAX) {
            if (root.has("player_style") && !root.isNull("player_style")) {
                issues.add(ThemeIssue.error("player_style", "schema 2 才支持 player_style"))
            }
            if (root.has("lyric_style") && !root.isNull("lyric_style")) {
                issues.add(ThemeIssue.error("lyric_style", "schema 2 才支持 lyric_style"))
            }
        }
        if (id != null) checkId(issues, id)
        if (name != null) {
            if (name.trim().isEmpty()) {
                issues.add(ThemeIssue.error("name", "主题名称不能为空"))
            } else if (name.codePointCountCompat() > 80) {
                issues.add(ThemeIssue.error("name", "主题名称不能超过 80 个字符"))
            }
        }
        if (author != null && author.codePointCountCompat() > 80) {
            issues.add(ThemeIssue.error("author", "作者名不能超过 80 个字符"))
        }

        val light = readObject(issues, root, "light", "light")
        val dark = readObject(issues, root, "dark", "dark")
        if (light == null && dark == null) {
            if (!root.has("light") && !root.has("dark")) {
                issues.add(ThemeIssue.error("light", "至少需要 light 或 dark 之一"))
            } else if ((!root.has("light") || root.isNull("light")) && (!root.has("dark") || root.isNull("dark"))) {
                issues.add(ThemeIssue.error("light", "至少需要 light 或 dark 之一"))
            }
        } else {
            if (light == null && (!root.has("light") || root.isNull("light"))) {
                issues.add(ThemeIssue.warning("light", "没有 light 令牌，浅色模式会复用 dark"))
            }
            if (dark == null && (!root.has("dark") || root.isNull("dark"))) {
                issues.add(ThemeIssue.warning("dark", "没有 dark 令牌，暗色模式会复用 light"))
            }
        }
        if (light != null) validateTokens(issues, "light", light)
        if (dark != null) validateTokens(issues, "dark", dark)

        validateStyle(issues, root)
        validateLayout(issues, root)
        val assetIds = validateAssets(issues, root)
        val imageIds = assetIds.first
        val fontIds = assetIds.second
        validateBackground(issues, root, imageIds)
        root.optJSONObject("style")
            ?.optJSONObject("card_background")
            ?.let { validateNineSlice(issues, "style.card_background", it, imageIds) }
        validateEffects(issues, root)
        validateRecipes(issues, root)
        validatePlayerStyle(issues, root, imageIds)
        validateLyricStyle(issues, root, fontIds)

        val ok = issues.none { it.isError }
        return ThemeCheck(id ?: "", name ?: "", ok, issues)
    }

    private fun invalidJson(message: String): ThemeCheck =
        ThemeCheck("", "", false, listOf(ThemeIssue.error("", message)))

    private fun validateTokens(issues: MutableList<ThemeIssue>, prefix: String, tokens: JSONObject) {
        for (key in tokens.keys()) {
            if (key !in TOKEN_KEYS) issues.add(ThemeIssue.error("", "unknown field `$key`"))
        }
        val parsed = LinkedHashMap<String, Rgba>()
        for (field in COLOR_FIELDS) {
            val raw = if (!tokens.has(field) || tokens.isNull(field)) null else tokens.opt(field)
            if (raw == null) {
                if (field in REQUIRED_FIELDS) {
                    issues.add(ThemeIssue.error("$prefix.$field", "缺少必填颜色 $field"))
                }
                continue
            }
            if (raw !is String) {
                issues.add(ThemeIssue.error("$prefix.$field", "颜色必须是字符串"))
                continue
            }
            val (color, error) = parseColor(raw)
            if (color != null) parsed[field] = color else issues.add(ThemeIssue.error("$prefix.$field", error!!))
        }
        if (issues.any { it.field == prefix || it.field.startsWith("$prefix.") }) return
        if (!REQUIRED_FIELDS.all { it in parsed }) return
        val resolved = deriveTokens(parsed)
        contrastWarnings(issues, prefix, resolved)
    }

    private fun checkId(issues: MutableList<ThemeIssue>, id: String) {
        if (id.isEmpty()) {
            issues.add(ThemeIssue.error("id", "主题 id 不能为空"))
            return
        }
        if (id.codePointCountCompat() > 64) {
            issues.add(ThemeIssue.error("id", "主题 id 不能超过 64 个字符"))
            return
        }
        if (id.contains("..")) {
            issues.add(ThemeIssue.error("id", "主题 id 不能包含 .."))
            return
        }
        val first = id.firstOrNull() ?: '\u0000'
        if (!isAsciiAlnum(first)) {
            issues.add(ThemeIssue.error("id", "主题 id 必须以 ASCII 字母或数字开头"))
            return
        }
        if (!id.all { isAsciiAlnum(it) || it == '-' || it == '_' || it == '.' }) {
            issues.add(ThemeIssue.error("id", "主题 id 只能包含 ASCII 字母、数字、-、_、."))
        }
    }

    private fun validateStyle(issues: MutableList<ThemeIssue>, root: JSONObject) {
        if (!root.has("style") || root.isNull("style")) return
        val style = root.opt("style") as? JSONObject
        if (style == null) {
            issues.add(ThemeIssue.error("style", "style 必须是对象"))
            return
        }
        for (key in style.keys()) {
            if (key !in STYLE_KEYS) issues.add(ThemeIssue.error("", "unknown field `$key`"))
        }
        val radius = readNumber(issues, style, "radius", "style.radius")
        val cardRadius = readNumber(issues, style, "card_radius", "style.card_radius")
        val borderWidth = readNumber(issues, style, "border_width", "style.border_width")
        val shadow = readNumber(issues, style, "shadow", "style.shadow")
        val blur = readNumber(issues, style, "blur", "style.blur")
        readBool(issues, style, "serif", "style.serif")
        readBool(issues, style, "sharp", "style.sharp")
        val fontUi = readString(issues, style, "font_ui", "style.font_ui")
        val fontBody = readString(issues, style, "font_body", "style.font_body")
        val fontMono = readString(issues, style, "font_mono", "style.font_mono")
        val fontTitle = readString(issues, style, "font_title", "style.font_title")
        readObject(issues, style, "card_background", "style.card_background")

        checkRange(issues, "style.radius", radius, 0f, 48f)
        checkRange(issues, "style.card_radius", cardRadius, 0f, 48f)
        checkRange(issues, "style.border_width", borderWidth, 0f, 4f)
        checkRange(issues, "style.shadow", shadow, 0f, 4f)
        checkRange(issues, "style.blur", blur, 0f, 40f)
        checkFont(issues, "style.font_ui", fontUi, style.has("font_ui"))
        checkFont(issues, "style.font_body", fontBody, style.has("font_body"))
        checkFont(issues, "style.font_mono", fontMono, style.has("font_mono"))
        checkFont(issues, "style.font_title", fontTitle, style.has("font_title"))
    }

    private fun validateLayout(issues: MutableList<ThemeIssue>, root: JSONObject) {
        if (!root.has("layout") || root.isNull("layout")) return
        val layout = root.opt("layout") as? JSONObject
        if (layout == null) {
            issues.add(ThemeIssue.error("layout", "layout 必须是对象"))
            return
        }
        for (key in layout.keys()) {
            if (key !in LAYOUT_KEYS) issues.add(ThemeIssue.error("", "unknown field `$key`"))
        }
        checkEnum(issues, layout, "shell", "layout.shell", SHELL_VALUES)
        checkEnum(issues, layout, "home", "layout.home", HOME_VALUES)
        checkEnum(issues, layout, "library", "layout.library", LIBRARY_VALUES)
        checkEnum(issues, layout, "player", "layout.player", PLAYER_VALUES)
        checkEnum(issues, layout, "transcript", "layout.transcript", TRANSCRIPT_VALUES)
        checkEnum(issues, layout, "settings", "layout.settings", SETTINGS_VALUES)
        for ((key, field) in listOf("home_modules" to "layout.home_modules", "library_modules" to "layout.library_modules")) {
            if (!layout.has(key) || layout.isNull(key)) continue
            val arr = layout.opt(key) as? JSONArray
            if (arr == null) {
                issues.add(ThemeIssue.error(field, "$key 必须是数组"))
                continue
            }
            if (arr.length() == 0) {
                issues.add(ThemeIssue.error(field, "至少保留一个模块"))
                continue
            }
            val seen = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                if (item !is String) {
                    issues.add(ThemeIssue.error(field, "模块必须是字符串"))
                    continue
                }
                if (item in seen) {
                    issues.add(ThemeIssue.error(field, "模块重复：${moduleDebugName(item)}（每个模块只能出现一次）"))
                    break
                }
                seen.add(item)
            }
        }
    }

    private fun validateAssets(issues: MutableList<ThemeIssue>, root: JSONObject): Pair<List<String>, List<String>> {
        val imageIds = ArrayList<String>()
        val fontIds = ArrayList<String>()
        if (!root.has("assets") || root.isNull("assets")) return imageIds to fontIds
        val arr = root.opt("assets") as? JSONArray
        if (arr == null) {
            issues.add(ThemeIssue.error("assets", "assets 必须是数组"))
            return imageIds to fontIds
        }
        val ids = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val base = "assets[$i]"
            val asset = arr.opt(i) as? JSONObject
            if (asset == null) {
                issues.add(ThemeIssue.error(base, "资源必须是对象"))
                continue
            }
            for (key in asset.keys()) {
                if (key !in ASSET_KEYS) issues.add(ThemeIssue.error("", "unknown field `$key`"))
            }
            val id = readString(issues, asset, "id", "$base.id", required = true)
            val idError = id?.let { checkAssetId(it) }
            if (id != null) {
                if (idError != null) {
                    issues.add(ThemeIssue.error("$base.id", idError))
                } else if (id in ids) {
                    issues.add(ThemeIssue.error("$base.id", "资源 id 重复：$id"))
                } else {
                    ids.add(id)
                }
            }
            val path = readString(issues, asset, "path", "$base.path", required = true)
            if (path != null) checkAssetPath(path)?.let { issues.add(ThemeIssue.error("$base.path", it)) }
            val kind = readString(issues, asset, "kind", "$base.kind") ?: "image"
            if (kind !in ASSET_KINDS) {
                issues.add(ThemeIssue.error("$base.kind", "资源种类只能是 font / image"))
            }
            if (kind == "image" && id != null && idError == null && id !in imageIds) imageIds.add(id)
            if (kind == "font" && id != null && idError == null && id !in fontIds) fontIds.add(id)
            readString(issues, asset, "sha256", "$base.sha256")?.let { hash ->
                if (hash.length != 64 || !hash.all { isHex(it) }) {
                    issues.add(ThemeIssue.error("$base.sha256", "sha256 必须是 64 位十六进制"))
                }
            }
            if (asset.has("bytes") && !asset.isNull("bytes")) {
                val bytes = asset.opt("bytes")
                if (bytes !is Number) {
                    issues.add(ThemeIssue.error("$base.bytes", "bytes 必须是整数"))
                } else if (bytes.toDouble() > 512.0 * 1024 * 1024) {
                    issues.add(ThemeIssue.error("$base.bytes", "资源体积不能超过 512MB"))
                }
            }
        }
        return imageIds to fontIds
    }

    private fun validateBackground(issues: MutableList<ThemeIssue>, root: JSONObject, imageIds: List<String>) {
        if (!root.has("background") || root.isNull("background")) return
        val bg = root.opt("background") as? JSONObject
        if (bg == null) {
            issues.add(ThemeIssue.error("background", "background 必须是对象"))
            return
        }
        for (key in bg.keys()) {
            if (key != "light" && key != "dark") issues.add(ThemeIssue.error("", "unknown field `$key`"))
        }
        for ((key, field) in listOf("light" to "background.light", "dark" to "background.dark")) {
            val layer = readObject(issues, bg, key, field) ?: continue
            for (k in layer.keys()) {
                if (k !in LAYER_KEYS) issues.add(ThemeIssue.error("", "unknown field `$k`"))
            }
            val asset = readString(issues, layer, "asset", "$field.asset", required = true)
            if (asset != null) checkAssetRef(issues, "$field.asset", asset, imageIds)
            checkEnum(issues, layer, "fit", "$field.fit", BACKGROUND_FITS)
            checkRange(issues, "$field.opacity", readNumber(issues, layer, "opacity", "$field.opacity") ?: 1f, 0f, 1f, layer.has("opacity"))
            checkRange(issues, "$field.blur", readNumber(issues, layer, "blur", "$field.blur") ?: 0f, 0f, 40f, layer.has("blur"))
            checkRange(issues, "$field.dim", readNumber(issues, layer, "dim", "$field.dim") ?: 0f, 0f, 1f, layer.has("dim"))
        }
    }

    private fun validateNineSlice(issues: MutableList<ThemeIssue>, field: String, card: JSONObject, imageIds: List<String>) {
        for (key in card.keys()) {
            if (key !in NINE_SLICE_KEYS) issues.add(ThemeIssue.error("", "unknown field `$key`"))
        }
        val asset = readString(issues, card, "asset", "$field.asset", required = true)
        if (asset != null) checkAssetRef(issues, "$field.asset", asset, imageIds)
        val slice = readNumber(issues, card, "slice", "$field.slice")
        if (!card.has("slice")) issues.add(ThemeIssue.error("$field.slice", "缺少必填字段 slice"))
        checkRange(issues, "$field.slice", slice, 1f, 128f)
        checkRange(
            issues, "$field.opacity",
            readNumber(issues, card, "opacity", "$field.opacity") ?: 1f,
            0f, 1f, card.has("opacity"),
        )
        readBool(issues, card, "tile", "$field.tile")
    }

    private fun validateEffects(issues: MutableList<ThemeIssue>, root: JSONObject) {
        if (!root.has("effects") || root.isNull("effects")) return
        val fx = root.opt("effects") as? JSONObject
        if (fx == null) {
            issues.add(ThemeIssue.error("effects", "effects 必须是对象"))
            return
        }
        for (key in fx.keys()) {
            if (key !in EFFECT_KEYS) issues.add(ThemeIssue.error("", "unknown field `$key`"))
        }
        val kind = checkEnum(issues, fx, "background", "effects.background", EFFECT_KINDS) ?: "none"
        val intensity = readNumber(issues, fx, "intensity", "effects.intensity") ?: 0.5f
        readBool(issues, fx, "cover_glow", "effects.cover_glow")
        checkRange(issues, "effects.intensity", intensity, 0f, 1f, fx.has("intensity"))
        if (kind != "none" && intensity <= 0f) {
            issues.add(ThemeIssue.warning("effects.intensity", "背景特效强度为 0，不会产生可见效果"))
        }
    }

    private fun validateRecipes(issues: MutableList<ThemeIssue>, root: JSONObject) {
        if (!root.has("recipes") || root.isNull("recipes")) return
        val recipes = root.opt("recipes") as? JSONObject
        if (recipes == null) {
            issues.add(ThemeIssue.error("recipes", "recipes 必须是对象"))
            return
        }
        for (slot in recipes.keys()) {
            val field = "recipes.$slot"
            if (slot !in RECIPE_SLOTS) {
                issues.add(ThemeIssue.error(field, "未知组件插槽，可用：${RECIPE_SLOTS.joinToString(", ")}"))
            }
            val recipe = recipes.opt(slot) as? JSONObject
            if (recipe == null) {
                issues.add(ThemeIssue.error(field, "recipe 必须是对象"))
                continue
            }
            for (key in recipe.keys()) {
                if (key !in RECIPE_KEYS) issues.add(ThemeIssue.error("", "unknown field `$key`"))
            }
            checkEnum(issues, recipe, "surface", "$field.surface", SURFACE_ROLES)
            checkEnum(issues, recipe, "border", "$field.border", SURFACE_ROLES)
            checkEnum(issues, recipe, "text", "$field.text", SURFACE_ROLES)
            checkRange(issues, "$field.radius", readNumber(issues, recipe, "radius", "$field.radius"), 0f, 48f)
            checkRange(issues, "$field.border_width", readNumber(issues, recipe, "border_width", "$field.border_width"), 0f, 4f)
            checkRange(issues, "$field.shadow", readNumber(issues, recipe, "shadow", "$field.shadow"), 0f, 4f)
            checkRange(issues, "$field.blur", readNumber(issues, recipe, "blur", "$field.blur"), 0f, 40f)
            checkRange(issues, "$field.padding", readNumber(issues, recipe, "padding", "$field.padding"), 0f, 64f)
            checkEnum(issues, recipe, "font", "$field.font", FONT_ROLES)
        }
    }

    private fun validatePlayerStyle(
        issues: MutableList<ThemeIssue>,
        root: JSONObject,
        imageIds: List<String>,
    ) {
        if (!root.has("player_style") || root.isNull("player_style")) return
        val obj = root.opt("player_style") as? JSONObject
        if (obj == null) {
            issues.add(ThemeIssue.error("player_style", "player_style 必须是对象"))
            return
        }
        for (key in obj.keys()) {
            if (key !in PLAYER_KEYS) issues.add(ThemeIssue.error("", "unknown field `$key`"))
        }
        checkEnum(issues, obj, "archetype", "player_style.archetype", PLAYER_ARCHETYPES)
        checkEnum(issues, obj, "cover", "player_style.cover", PLAYER_COVERS)
        checkEnum(issues, obj, "progress", "player_style.progress", PLAYER_PROGRESS)
        checkEnum(issues, obj, "palette", "player_style.palette", PLAYER_PALETTES)
        val background = checkEnum(issues, obj, "background", "player_style.background", PLAYER_BACKGROUNDS) ?: "theme"

        if (obj.has("controls") && !obj.isNull("controls")) {
            val arr = obj.opt("controls") as? JSONArray
            if (arr == null) {
                issues.add(ThemeIssue.error("player_style.controls", "controls 必须是数组"))
            } else {
                val seen = HashSet<String>()
                if (arr.length() == 0) {
                    issues.add(ThemeIssue.error("player_style.controls", "至少保留一个控制按钮"))
                }
                for (i in 0 until arr.length()) {
                    val item = arr.opt(i)
                    if (item !is String) {
                        issues.add(ThemeIssue.error("player_style.controls", "控制按钮必须是字符串"))
                    } else if (item !in PLAYER_CONTROLS) {
                        issues.add(ThemeIssue.error("player_style.controls", "未知控制按钮：$item"))
                    } else if (!seen.add(item)) {
                        issues.add(ThemeIssue.error("player_style.controls", "控制按钮重复：$item"))
                    }
                }
                if (!seen.contains("play")) {
                    issues.add(ThemeIssue.error("player_style.controls", "控制按钮必须包含 play"))
                }
            }
        }

        val asset = readString(issues, obj, "background_asset", "player_style.background_asset")
        if (background == "asset" && asset.isNullOrBlank()) {
            issues.add(ThemeIssue.error("player_style.background_asset", "background=asset 时必须指定图片资源 id"))
        }
        if (!asset.isNullOrBlank()) {
            if (asset !in imageIds) {
                issues.add(ThemeIssue.error("player_style.background_asset", "引用了不存在的图片资源：$asset"))
            }
        }
    }

    private fun validateLyricStyle(
        issues: MutableList<ThemeIssue>,
        root: JSONObject,
        fontIds: List<String>,
    ) {
        if (!root.has("lyric_style") || root.isNull("lyric_style")) return
        val obj = root.opt("lyric_style") as? JSONObject
        if (obj == null) {
            issues.add(ThemeIssue.error("lyric_style", "lyric_style 必须是对象"))
            return
        }
        for (key in obj.keys()) {
            if (key !in LYRIC_KEYS) issues.add(ThemeIssue.error("", "unknown field `$key`"))
        }
        checkEnum(issues, obj, "layout", "lyric_style.layout", LYRIC_LAYOUTS)
        checkEnum(issues, obj, "align", "lyric_style.align", LYRIC_ALIGNS)
        checkEnum(issues, obj, "highlight", "lyric_style.highlight", LYRIC_HIGHLIGHTS)
        val effect = checkEnum(issues, obj, "effect", "lyric_style.effect", LYRIC_EFFECTS) ?: "none"

        val font = readString(issues, obj, "font_asset", "lyric_style.font_asset")
        if (!font.isNullOrBlank() && font !in fontIds) {
            issues.add(ThemeIssue.error("lyric_style.font_asset", "引用了不存在的字体资源：$font"))
        }

        val intensity = readNumber(issues, obj, "effect_intensity", "lyric_style.effect_intensity") ?: 0.5f
        checkRange(issues, "lyric_style.effect_intensity", intensity, 0f, 1f, obj.has("effect_intensity"))
        if (effect != "none" && intensity <= 0f) {
            issues.add(ThemeIssue.warning("lyric_style.effect_intensity", "歌词特效强度为 0，不会产生可见效果"))
        }

        if (obj.has("sizes") && !obj.isNull("sizes")) {
            val sizes = obj.opt("sizes") as? JSONObject
            if (sizes == null) {
                issues.add(ThemeIssue.error("lyric_style.sizes", "sizes 必须是对象"))
            } else {
                for (key in sizes.keys()) {
                    if (key !in LYRIC_SIZE_KEYS) issues.add(ThemeIssue.error("", "unknown field `$key`"))
                }
                val current = readNumber(issues, sizes, "current", "lyric_style.sizes.current") ?: 1.15f
                val other = readNumber(issues, sizes, "other", "lyric_style.sizes.other") ?: 1.0f
                checkRange(issues, "lyric_style.sizes.current", current, 0.5f, 2.5f, sizes.has("current"))
                checkRange(issues, "lyric_style.sizes.other", other, 0.5f, 2.5f, sizes.has("other"))
            }
        }
    }

    private fun checkRange(
        issues: MutableList<ThemeIssue>,
        field: String,
        value: Float?,
        lo: Float,
        hi: Float,
        present: Boolean = value != null,
    ) {
        if (!present || value == null) return
        if (!value.isFinite() || value < lo || value > hi) {
            issues.add(
                ThemeIssue.error(
                    field,
                    "必须在 ${rustFloat(lo)}–${rustFloat(hi)} 之间，收到 ${rustFloat(value)}",
                ),
            )
        }
    }

    private fun checkFont(issues: MutableList<ThemeIssue>, field: String, value: String?, present: Boolean) {
        if (!present || value == null) return
        if (value.trim().isEmpty()) {
            issues.add(ThemeIssue.error(field, "字体名不能为空"))
        } else if (value.codePointCountCompat() > 80) {
            issues.add(ThemeIssue.error(field, "字体名不能超过 80 个字符"))
        } else if (value.any { it.isISOControl() }) {
            issues.add(ThemeIssue.error(field, "字体名不能包含控制字符"))
        }
    }

    private fun checkAssetId(id: String): String? {
        if (id.isEmpty()) return "资源 id 不能为空"
        if (id.codePointCountCompat() > 64) return "资源 id 不能超过 64 个字符"
        if (!id.all { isAsciiAlnum(it) || it == '-' || it == '_' || it == '.' || it == '/' }) {
            return "资源 id 只能包含 ASCII 字母、数字、-、_、.、/"
        }
        if (id.startsWith("/") || id.contains("..")) return "资源 id 不能以 / 开头或包含 .."
        return null
    }

    private fun checkAssetPath(path: String): String? {
        val p = path.trim()
        if (p.isEmpty()) return "资源路径不能为空"
        if (p.codePointCountCompat() > 200) return "资源路径不能超过 200 个字符"
        if (p.contains('\\')) return "资源路径必须使用 / 分隔"
        if (p.startsWith("/") || p.contains(':')) return "资源路径必须是相对路径"
        if (p.any { it.isISOControl() }) return "资源路径不能包含控制字符"
        for (part in p.split('/')) {
            if (part.isEmpty() || part == "." || part == "..") return "资源路径不能包含空段、. 或 .."
        }
        return null
    }

    private fun checkAssetRef(issues: MutableList<ThemeIssue>, field: String, assetId: String, imageIds: List<String>) {
        if (assetId.trim().isEmpty()) {
            issues.add(ThemeIssue.error(field, "未填写引用资源 id"))
        } else if (assetId !in imageIds) {
            issues.add(ThemeIssue.error(field, "引用了不存在的图片资源：$assetId"))
        }
    }

    private fun checkEnum(
        issues: MutableList<ThemeIssue>,
        obj: JSONObject,
        key: String,
        field: String,
        allowed: List<String>,
    ): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val raw = obj.opt(key)
        if (raw !is String) {
            issues.add(ThemeIssue.error(field, "必须是字符串"))
            return null
        }
        if (raw !in allowed) {
            issues.add(ThemeIssue.error(field, "未知取值：$raw（可用 ${allowed.joinToString(" / ")}）"))
            return null
        }
        return raw
    }

    private fun readString(
        issues: MutableList<ThemeIssue>,
        obj: JSONObject,
        key: String,
        field: String,
        required: Boolean = false,
    ): String? {
        if (!obj.has(key) || obj.isNull(key)) {
            if (required) issues.add(ThemeIssue.error("", "missing field `$key`"))
            return null
        }
        val raw = obj.opt(key)
        if (raw !is String) {
            issues.add(ThemeIssue.error(field, "$key 必须是字符串"))
            return null
        }
        return raw
    }

    private fun readObject(
        issues: MutableList<ThemeIssue>,
        obj: JSONObject,
        key: String,
        field: String,
    ): JSONObject? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val raw = obj.opt(key)
        if (raw !is JSONObject) {
            issues.add(ThemeIssue.error(field, "$key 必须是对象"))
            return null
        }
        return raw
    }

    private fun readNumber(
        issues: MutableList<ThemeIssue>,
        obj: JSONObject,
        key: String,
        field: String,
    ): Float? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val raw = obj.opt(key)
        if (raw !is Number) {
            issues.add(ThemeIssue.error(field, "$key 必须是数字"))
            return null
        }
        return raw.toFloat()
    }

    private fun readBool(
        issues: MutableList<ThemeIssue>,
        obj: JSONObject,
        key: String,
        field: String,
    ): Boolean? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val raw = obj.opt(key)
        if (raw !is Boolean) {
            issues.add(ThemeIssue.error(field, "$key 必须是布尔值"))
            return null
        }
        return raw
    }

    // ------------------------------------------------------------ 解析

    fun resolve(themeJson: String, mode: ThemeMode): JSONObject? {
        val check = check(themeJson)
        if (!check.ok) return null
        val root = try {
            JSONObject(themeJson)
        } catch (_: Exception) {
            return null
        }
        val light = root.optJSONObject("light")
        val dark = root.optJSONObject("dark")
        val picked: Pair<JSONObject, ThemeMode>? = when (mode) {
            ThemeMode.Light -> light?.let { it to ThemeMode.Light } ?: dark?.let { it to ThemeMode.Dark }
            ThemeMode.Dark -> dark?.let { it to ThemeMode.Dark } ?: light?.let { it to ThemeMode.Light }
        }
        val (tokensObj, actual) = picked ?: return null

        val resolvedTokens = deriveTokens(parseTokensUnchecked(tokensObj))
        val style = resolvedStyle(root.optJSONObject("style") ?: JSONObject())

        val out = JSONObject()
        out.put("id", root.optString("id", ""))
        out.put("name", root.optString("name", ""))
        out.put("mode", actual.key)
        out.put("dark", actual == ThemeMode.Dark)

        val tokensJson = JSONObject()
        for (field in COLOR_FIELDS) tokensJson.put(field, resolvedTokens.getValue(field).toHex())
        out.put("tokens", tokensJson)

        val styleJson = JSONObject()
        val styleSrc = root.optJSONObject("style") ?: JSONObject()
        styleJson.put("radius", styleSrc.numberOrNull("radius")?.toDouble() ?: JSONObject.NULL)
        styleJson.put("card_radius", styleSrc.numberOrNull("card_radius")?.toDouble() ?: JSONObject.NULL)
        styleJson.put("border_width", style.borderWidth.toDouble())
        styleJson.put("shadow", style.shadow.toDouble())
        styleJson.put("blur", style.blur.toDouble())
        styleJson.put("serif", style.serif)
        styleJson.put("sharp", style.sharp)
        styleJson.put("font_ui", style.fontUi)
        styleJson.put("font_body", style.fontBody)
        styleJson.put("font_mono", style.fontMono)
        styleJson.put("font_title", style.fontTitle)
        out.put("style", styleJson)

        out.put("layout", normalizedLayout(root.optJSONObject("layout")))
        out.put("assets", normalizedAssets(root.optJSONArray("assets")))
        out.put("background", normalizedBackground(root.optJSONObject("background")))
        val card = root.optJSONObject("style")?.optJSONObject("card_background")
        out.put("card_background", card?.let { normalizedNineSlice(it) } ?: JSONObject.NULL)
        out.put("effects", normalizedEffects(root.optJSONObject("effects")))
        out.put("recipes", normalizedRecipes(root.optJSONObject("recipes")))
        root.optJSONObject("player_style")?.let { out.put("player_style", normalizedPlayerStyle(it)) }
        root.optJSONObject("lyric_style")?.let { out.put("lyric_style", normalizedLyricStyle(it)) }
        return out
    }

    private fun normalizedPlayerStyle(obj: JSONObject): JSONObject {
        val out = JSONObject()
        out.put("archetype", obj.optString("archetype", "cover").ifEmpty { "cover" })
        out.put("cover", obj.optString("cover", "square").ifEmpty { "square" })
        val controls = ArrayList<String>()
        obj.optJSONArray("controls")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                if (item is String && item.isNotEmpty()) controls.add(item)
            }
        }
        if (controls.isEmpty()) controls.addAll(listOf("prev", "play", "next"))
        out.put("controls", arrayOfStrings(controls))
        out.put("progress", obj.optString("progress", "line").ifEmpty { "line" })
        out.put("palette", obj.optString("palette", "theme").ifEmpty { "theme" })
        out.put("background", obj.optString("background", "theme").ifEmpty { "theme" })
        if (obj.has("background_asset") && !obj.isNull("background_asset")) {
            out.put("background_asset", obj.optString("background_asset", ""))
        }
        return out
    }

    private fun normalizedLyricStyle(obj: JSONObject): JSONObject {
        val out = JSONObject()
        out.put("layout", obj.optString("layout", "scroll").ifEmpty { "scroll" })
        out.put("align", obj.optString("align", "center").ifEmpty { "center" })
        if (obj.has("font_asset") && !obj.isNull("font_asset")) {
            out.put("font_asset", obj.optString("font_asset", ""))
        }
        out.put("highlight", obj.optString("highlight", "line").ifEmpty { "line" })
        out.put("effect", obj.optString("effect", "none").ifEmpty { "none" })
        out.put("effect_intensity", (obj.numberOrNull("effect_intensity") ?: 0.5f).toDouble())
        val srcSizes = obj.optJSONObject("sizes")
        val sizes = JSONObject()
        sizes.put("current", (srcSizes?.numberOrNull("current") ?: 1.15f).toDouble())
        sizes.put("other", (srcSizes?.numberOrNull("other") ?: 1.0f).toDouble())
        out.put("sizes", sizes)
        return out
    }

    private data class ResolvedStyleValues(
        val borderWidth: Float,
        val shadow: Float,
        val blur: Float,
        val serif: Boolean,
        val sharp: Boolean,
        val fontUi: String,
        val fontBody: String,
        val fontMono: String,
        val fontTitle: String,
    )

    private fun resolvedStyle(style: JSONObject): ResolvedStyleValues {
        val radius = style.numberOrNull("radius")
        val sharp = style.optBoolean("sharp", false) || (radius != null && radius == 0f)
        val serif = style.optBoolean("serif", false)
        val fontUi = style.optString("font_ui", "Segoe UI")
        val fontMono = style.optString("font_mono", "Consolas")
        val fontBody = style.optString("font_body", "").ifEmpty { if (serif) "Georgia" else fontUi }
        val fontTitle = style.optString("font_title", "").ifEmpty { fontBody }
        return ResolvedStyleValues(
            borderWidth = style.numberOrNull("border_width") ?: 1f,
            shadow = style.numberOrNull("shadow") ?: 1f,
            blur = style.numberOrNull("blur") ?: 0f,
            serif = serif,
            sharp = sharp,
            fontUi = fontUi,
            fontBody = fontBody,
            fontMono = fontMono,
            fontTitle = fontTitle,
        )
    }

    private fun normalizedLayout(layout: JSONObject?): JSONObject {
        val out = JSONObject()
        out.put("shell", layout?.optString("shell", "side")?.ifEmpty { "side" } ?: "side")
        out.put("home", layout?.optString("home", "ledger")?.ifEmpty { "ledger" } ?: "ledger")
        out.put("library", layout?.optString("library", "grid")?.ifEmpty { "grid" } ?: "grid")
        out.put("player", layout?.optString("player", "dock")?.ifEmpty { "dock" } ?: "dock")
        out.put("transcript", layout?.optString("transcript", "flow")?.ifEmpty { "flow" } ?: "flow")
        out.put("settings", layout?.optString("settings", "sidebar")?.ifEmpty { "sidebar" } ?: "sidebar")
        out.put("home_modules", arrayOfStrings(stringList(layout, "home_modules", HOME_MODULES)))
        out.put("library_modules", arrayOfStrings(stringList(layout, "library_modules", LIBRARY_MODULES)))
        return out
    }

    private fun normalizedAssets(assets: JSONArray?): JSONArray {
        val out = JSONArray()
        if (assets == null) return out
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val o = JSONObject()
            o.put("id", a.optString("id", ""))
            o.put("kind", a.optString("kind", "image").ifEmpty { "image" })
            o.put("path", a.optString("path", ""))
            if (a.has("sha256") && !a.isNull("sha256")) o.put("sha256", a.optString("sha256", ""))
            if (a.has("bytes") && !a.isNull("bytes")) o.put("bytes", (a.opt("bytes") as Number).toLong())
            out.put(o)
        }
        return out
    }

    private fun normalizedBackground(bg: JSONObject?): JSONObject {
        val out = JSONObject()
        if (bg == null) return out
        for (key in listOf("light", "dark")) {
            val layer = bg.optJSONObject(key) ?: continue
            val o = JSONObject()
            o.put("asset", layer.optString("asset", ""))
            o.put("fit", layer.optString("fit", "cover").ifEmpty { "cover" })
            o.put("opacity", (layer.numberOrNull("opacity") ?: 1f).toDouble())
            o.put("blur", (layer.numberOrNull("blur") ?: 0f).toDouble())
            o.put("dim", (layer.numberOrNull("dim") ?: 0f).toDouble())
            out.put(key, o)
        }
        return out
    }

    private fun normalizedNineSlice(card: JSONObject): JSONObject {
        val o = JSONObject()
        o.put("asset", card.optString("asset", ""))
        o.put("slice", (card.numberOrNull("slice") ?: 1f).toDouble())
        o.put("tile", card.optBoolean("tile", false))
        o.put("opacity", (card.numberOrNull("opacity") ?: 1f).toDouble())
        return o
    }

    private fun normalizedEffects(fx: JSONObject?): JSONObject {
        val o = JSONObject()
        o.put("background", fx?.optString("background", "none")?.ifEmpty { "none" } ?: "none")
        o.put("intensity", (fx?.numberOrNull("intensity") ?: 0.5f).toDouble())
        o.put("cover_glow", fx?.optBoolean("cover_glow", false) ?: false)
        return o
    }

    private fun normalizedRecipes(recipes: JSONObject?): JSONObject {
        val out = JSONObject()
        if (recipes == null) return out
        for (slot in recipes.keys()) {
            val r = recipes.optJSONObject(slot) ?: continue
            val o = JSONObject()
            for (key in listOf("surface", "border", "text")) {
                if (r.has(key) && !r.isNull(key)) o.put(key, r.optString(key, ""))
            }
            for (key in listOf("radius", "border_width", "shadow", "blur", "padding")) {
                if (r.has(key) && !r.isNull(key)) o.put(key, (r.opt(key) as Number).toFloat().toDouble())
            }
            if (r.has("font") && !r.isNull("font")) o.put("font", r.optString("font", ""))
            out.put(slot, o)
        }
        return out
    }

    private fun stringList(layout: JSONObject?, key: String, fallback: List<String>): List<String> {
        val arr = layout?.optJSONArray(key) ?: return fallback
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            if (item is String) out.add(item)
        }
        return out.ifEmpty { fallback }
    }

    private fun arrayOfStrings(items: List<String>): JSONArray {
        val arr = JSONArray()
        for (item in items) arr.put(item)
        return arr
    }

    // ------------------------------------------------------------ 颜色派生（与 mt-core 对齐）

    private data class Rgba(val r: Int, val g: Int, val b: Int, val a: Int = 255)

    private fun parseTokensUnchecked(obj: JSONObject): Map<String, Rgba> {
        val map = LinkedHashMap<String, Rgba>()
        for (field in COLOR_FIELDS) {
            val raw = if (obj.has(field) && !obj.isNull(field)) obj.optString(field, "") else continue
            val (color, _) = parseColor(raw)
            if (color != null) map[field] = color
        }
        return map
    }

    private fun deriveTokens(parsed: Map<String, Rgba>): Map<String, Rgba> {
        val bg = parsed.getValue("bg")
        val panel = parsed.getValue("panel")
        val ink = parsed.getValue("ink")
        val accent = parsed.getValue("accent")
        val panel2 = parsed["panel2"] ?: mix(panel, ink, 0.04f)
        val soft = parsed["soft"] ?: mix(ink, bg, 0.25f)
        val muted = parsed["muted"] ?: mix(ink, bg, 0.45f)
        val dim = parsed["dim"] ?: mix(ink, bg, 0.55f)
        val bright = parsed["bright"] ?: ink
        val line = parsed["line"] ?: mix(ink, bg, 0.86f)
        val line2 = parsed["line2"] ?: mix(ink, bg, 0.92f)
        val accent2 = parsed["accent2"] ?: accent
        val accentInk = parsed["accent_ink"] ?: accent
        val onAccent = parsed["on_accent"] ?: bestOn(accent)
        val track = parsed["track"] ?: line
        val coverbg = parsed["coverbg"] ?: panel2
        val nav = parsed["nav"] ?: panel
        val nav2 = parsed["nav2"] ?: panel2
        val navIn = parsed["nav_in"] ?: ink
        val navMuted = parsed["nav_muted"] ?: muted
        val navLine = parsed["nav_line"] ?: line
        return linkedMapOf(
            "bg" to bg, "panel" to panel, "panel2" to panel2, "ink" to ink,
            "soft" to soft, "muted" to muted, "dim" to dim, "bright" to bright,
            "line" to line, "line2" to line2, "accent" to accent, "accent2" to accent2,
            "accent_ink" to accentInk, "on_accent" to onAccent, "track" to track,
            "coverbg" to coverbg, "nav" to nav, "nav2" to nav2, "nav_in" to navIn,
            "nav_muted" to navMuted, "nav_line" to navLine,
        )
    }

    private fun contrastWarnings(issues: MutableList<ThemeIssue>, prefix: String, t: Map<String, Rgba>) {
        fun check(field: String, ratio: Double, min: Double, label: String) {
            if (ratio < min) {
                issues.add(
                    ThemeIssue.warning(
                        "$prefix.$field",
                        String.format(Locale.ROOT, "%s对比度 %.2f 低于 %.1f", label, ratio, min),
                    ),
                )
            }
        }
        check("ink", contrast(t.getValue("ink"), t.getValue("bg")), 4.5, "正文与背景")
        check("muted", contrast(t.getValue("muted"), t.getValue("bg")), 3.0, "次要文字与背景")
        check("accent", contrast(t.getValue("accent"), t.getValue("bg")), 3.0, "强调色与背景")
        check(
            "on_accent",
            contrast(t.getValue("on_accent"), t.getValue("accent")),
            3.0,
            "强调色上的文字与强调色",
        )
    }

    private fun parseColor(raw: String): Pair<Rgba?, String?> {
        val text = raw.trim()
        if (!text.startsWith("#")) return null to "颜色必须写成 #rgb / #rrggbb / #rrggbbaa：$raw"
        val hex = text.substring(1)
        if (hex.any { it.code > 127 }) return null to "颜色含非 ASCII 十六进制字符：$raw"
        if (!hex.all { isHex(it) }) {
            if (hex.length != 3 && hex.length != 6 && hex.length != 8) {
                return null to "颜色长度必须是 3 / 6 / 8 位十六进制：$raw"
            }
            return null to "颜色不是合法十六进制：$raw"
        }
        fun byte(part: String): Int = part.toInt(16)
        return when (hex.length) {
            3 -> Rgba(
                byte(hex.substring(0, 1)) * 0x11,
                byte(hex.substring(1, 2)) * 0x11,
                byte(hex.substring(2, 3)) * 0x11,
            ) to null
            6 -> Rgba(
                byte(hex.substring(0, 2)),
                byte(hex.substring(2, 4)),
                byte(hex.substring(4, 6)),
            ) to null
            8 -> Rgba(
                byte(hex.substring(0, 2)),
                byte(hex.substring(2, 4)),
                byte(hex.substring(4, 6)),
                byte(hex.substring(6, 8)),
            ) to null
            else -> null to "颜色长度必须是 3 / 6 / 8 位十六进制：$raw"
        }
    }

    private fun Rgba.toHex(): String =
        if (a == 255) {
            String.format(Locale.ROOT, "#%02x%02x%02x", r, g, b)
        } else {
            String.format(Locale.ROOT, "#%02x%02x%02x%02x", r, g, b, a)
        }

    private fun mix(a: Rgba, b: Rgba, t: Float): Rgba {
        val tt = t.coerceIn(0f, 1f)
        fun ch(x: Int, y: Int): Int =
            (x.toFloat() * (1f - tt) + y.toFloat() * tt).roundToInt().coerceIn(0, 255)
        return Rgba(ch(a.r, b.r), ch(a.g, b.g), ch(a.b, b.b), ch(a.a, b.a))
    }

    private fun luminance(c: Rgba): Double {
        fun lin(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(c.r) + 0.7152 * lin(c.g) + 0.0722 * lin(c.b)
    }

    private fun contrast(a: Rgba, b: Rgba): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun bestOn(color: Rgba): Rgba {
        val white = Rgba(255, 255, 255)
        val black = Rgba(0, 0, 0)
        return if (contrast(color, white) >= contrast(color, black)) white else black
    }

    // ------------------------------------------------------------ 小工具

    private fun json(vararg pairs: Pair<String, Any?>): JSONObject {
        val o = JSONObject()
        for ((key, value) in pairs) {
            o.put(key, when (value) {
                is Map<*, *> -> JSONObject(value)
                is List<*> -> JSONArray(value)
                else -> value ?: JSONObject.NULL
            })
        }
        return o
    }

    private fun JSONObject.numberOrNull(key: String): Float? {
        if (!has(key) || isNull(key)) return null
        return (opt(key) as? Number)?.toFloat()
    }

    private fun isAsciiAlnum(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

    private fun isHex(c: Char): Boolean =
        c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    private fun String.codePointCountCompat(): Int = codePointCount(0, length)

    private fun rustFloat(value: Float): String {
        if (!value.isFinite()) return value.toString()
        if (value == value.toLong().toFloat()) return value.toLong().toString()
        return value.toString().trimEnd('0').trimEnd('.')
    }

    private fun moduleDebugName(key: String): String =
        key.split('-').joinToString("") { part -> part.replaceFirstChar { it.uppercaseChar() } }
}
