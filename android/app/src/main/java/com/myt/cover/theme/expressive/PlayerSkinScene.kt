package com.myt.cover.theme.expressive

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.myt.cover.theme.schema.ThemeAsset
import com.myt.cover.theme.schema.ThemeColor
import com.myt.cover.theme.store.StoredTheme
import com.myt.cover.theme.store.ThemeStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/* ---------------------------------------------------------------------------------------------
 * 声明式播放器皮肤场景（schema 1）
 *
 * 主题包内额外携带 `assets/skin/scene.json` 与 `assets/skin/` 下的贴图/模型资源，由本渲染器解释：
 * 节点 = container / image / shape / cover / text / model（glTF/GLB）。
 * 所有属性都是受约束的声明式数据，不执行脚本、不访问网络。
 * 现有主题 `theme.json` schema v2 不变；scene.json 作为主题资源包里的场景描述文件独立存在。
 * ------------------------------------------------------------------------------------------- */

enum class SkinLayerType { Container, Image, Shape, Cover, Text, Model }
enum class SkinLayout { Stage, Full }
enum class SkinWhen { Always, Playing, Paused }
enum class SkinShapeKind { Rect, Circle, Ring, Line }
enum class SkinBlend { Normal, Multiply, Screen, Plus, Overlay }
enum class SkinAnimKind { Spin, Swing, Float, Pulse }

data class SkinAnimation(
    val kind: SkinAnimKind,
    val degPerSec: Float = 24f,
    val axis: String = "z",
    val whenPlayingOnly: Boolean = true,
    val playingDeg: Float = 0f,
    val pausedDeg: Float = 0f,
    val durationMs: Int = 300,
    val amplitude: Float = 0.01f,
    val cyclesPerSec: Float = 0.25f,
    val minScale: Float = 0.985f,
    val maxScale: Float = 1.015f,
)

data class SkinLayer(
    val id: String,
    val type: SkinLayerType,
    val asset: String? = null,
    val x: Float = 0f,
    val y: Float = 0f,
    val w: Float = 1f,
    val h: Float = 1f,
    val z: Float = 0f,
    val anchorX: Float = 0.5f,
    val anchorY: Float = 0.5f,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
    val rotationZ: Float = 0f,
    val scale: Float = 1f,
    val alpha: Float = 1f,
    val tint: String? = null,
    val blend: SkinBlend = SkinBlend.Normal,
    val fit: String = "fill",
    val visibleWhen: SkinWhen = SkinWhen.Always,
    val shape: SkinShapeKind = SkinShapeKind.Rect,
    val fill: String? = null,
    val stroke: String? = null,
    val strokeWidth: Float = 0.01f,
    val cornerRadius: Float = 0.08f,
    val gradient: List<String> = emptyList(),
    val coverShape: String = "circle",
    val textBinding: String = "title",
    val textStatic: String? = null,
    val fontSize: Float = 0.06f,
    val fontWeight: Int = 600,
    val textColor: String? = null,
    val textAlign: String = "center",
    val maxLines: Int = 2,
    val zoom: Float = 1f,
    val animations: List<SkinAnimation> = emptyList(),
    val children: List<SkinLayer> = emptyList(),
)

data class PlayerSkinScene(
    val schema: Int = 1,
    val name: String = "",
    val layout: SkinLayout = SkinLayout.Stage,
    val background: String? = null,
    val layers: List<SkinLayer> = emptyList(),
) {
    val hasContinuousMotion: Boolean
        get() = layers.any { it.hasContinuousMotion() }

    private fun SkinLayer.hasContinuousMotion(): Boolean =
        animations.any { it.kind != SkinAnimKind.Swing } || children.any { it.hasContinuousMotion() }
}

/** 一份皮肤场景 + 资源定位信息（内置皮肤走 APK assets，主题包皮肤走主题 assets/ 目录）。 */
data class PlayerSkinSource(
    val id: String,
    val label: String,
    val scene: PlayerSkinScene,
    val builtinDir: String? = null,
    val themeId: String? = null,
    val themeAssetsDir: String? = null,
    val themeAssetPaths: Map<String, String> = emptyMap(),
) {
    val isBuiltin: Boolean get() = builtinDir != null
}

object PlayerSkinSceneParser {
    const val SCHEMA_VERSION = 1
    private const val MAX_LAYERS = 128
    private const val MAX_DEPTH = 8

    fun parse(raw: String): PlayerSkinScene? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val schema = root.optInt("schema", SCHEMA_VERSION)
        if (schema != SCHEMA_VERSION) return null
        val counter = intArrayOf(0)
        val layers = ArrayList<SkinLayer>()
        root.optJSONArray("layers")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                parseLayer(o, 0, counter)?.let { layers.add(it) }
            }
        }
        if (layers.isEmpty()) return null
        val layout = when (root.optString("layout", "stage").lowercase()) {
            "full" -> SkinLayout.Full
            else -> SkinLayout.Stage
        }
        return PlayerSkinScene(
            schema = schema,
            name = root.optString("name", "").take(64),
            layout = layout,
            background = root.optStringOrNullLocal("background"),
            layers = layers,
        )
    }

    private fun parseLayer(o: JSONObject, depth: Int, counter: IntArray): SkinLayer? {
        if (depth > MAX_DEPTH || counter[0] >= MAX_LAYERS) return null
        val type = when (o.optString("type", "").lowercase()) {
            "container" -> SkinLayerType.Container
            "image" -> SkinLayerType.Image
            "shape" -> SkinLayerType.Shape
            "cover" -> SkinLayerType.Cover
            "text" -> SkinLayerType.Text
            "model" -> SkinLayerType.Model
            else -> return null
        }
        counter[0] += 1
        val children = ArrayList<SkinLayer>()
        if (type == SkinLayerType.Container) {
            o.optJSONArray("children")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    parseLayer(c, depth + 1, counter)?.let { children.add(it) }
                }
            }
        }
        val animations = ArrayList<SkinAnimation>()
        o.optJSONArray("animations")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { a ->
                    val kind = when (a.optString("kind", "").lowercase()) {
                        "spin" -> SkinAnimKind.Spin
                        "swing" -> SkinAnimKind.Swing
                        "float" -> SkinAnimKind.Float
                        "pulse" -> SkinAnimKind.Pulse
                        else -> null
                    } ?: return@let
                    animations.add(
                        SkinAnimation(
                            kind = kind,
                            degPerSec = f(a, "deg_per_sec", 24f).coerceIn(-720f, 720f),
                            axis = a.optString("axis", "z").lowercase().let { if (it in setOf("x", "y", "z")) it else "z" },
                            whenPlayingOnly = a.optString("when", "playing").lowercase() != "always",
                            playingDeg = f(a, "playing_deg", 0f).coerceIn(-180f, 180f),
                            pausedDeg = f(a, "paused_deg", 0f).coerceIn(-180f, 180f),
                            durationMs = i(a, "duration_ms", 300).coerceIn(0, 5000),
                            amplitude = f(a, "amplitude", 0.01f).coerceIn(0f, 0.5f),
                            cyclesPerSec = f(a, "cycles_per_sec", 0.25f).coerceIn(0f, 3f),
                            minScale = f(a, "min_scale", 0.985f).coerceIn(0.2f, 2f),
                            maxScale = f(a, "max_scale", 1.015f).coerceIn(0.2f, 2f),
                        )
                    )
                }
            }
        }
        val gradient = ArrayList<String>()
        o.optJSONArray("gradient")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "")
                if (s.isNotBlank()) gradient.add(s)
            }
        }
        return SkinLayer(
            id = o.optString("id", "layer-${counter[0]}").take(64),
            type = type,
            asset = o.optStringOrNullLocal("asset")?.take(200),
            x = f(o, "x", 0f).coerceIn(-4f, 4f),
            y = f(o, "y", 0f).coerceIn(-4f, 4f),
            w = f(o, "w", 1f).coerceIn(0f, 4f),
            h = f(o, "h", 1f).coerceIn(0f, 4f),
            z = f(o, "z", 0f).coerceIn(-1000f, 1000f),
            anchorX = f(o, "anchor_x", 0.5f).coerceIn(-2f, 3f),
            anchorY = f(o, "anchor_y", 0.5f).coerceIn(-2f, 3f),
            rotationX = f(o, "rotation_x", 0f).coerceIn(-360f, 360f),
            rotationY = f(o, "rotation_y", 0f).coerceIn(-360f, 360f),
            rotationZ = f(o, "rotation_z", 0f).coerceIn(-360f, 360f),
            scale = f(o, "scale", 1f).coerceIn(0f, 8f),
            alpha = f(o, "alpha", 1f).coerceIn(0f, 1f),
            tint = o.optStringOrNullLocal("tint")?.take(32),
            blend = when (o.optString("blend", "normal").lowercase()) {
                "multiply" -> SkinBlend.Multiply
                "screen" -> SkinBlend.Screen
                "plus", "add" -> SkinBlend.Plus
                "overlay" -> SkinBlend.Overlay
                else -> SkinBlend.Normal
            },
            fit = o.optString("fit", "fill").lowercase().let { if (it in setOf("fill", "fit", "cover")) it else "fill" },
            visibleWhen = when (o.optString("visible_when", "always").lowercase()) {
                "playing" -> SkinWhen.Playing
                "paused" -> SkinWhen.Paused
                else -> SkinWhen.Always
            },
            shape = when (o.optString("shape", "rect").lowercase()) {
                "circle" -> SkinShapeKind.Circle
                "ring" -> SkinShapeKind.Ring
                "line" -> SkinShapeKind.Line
                else -> SkinShapeKind.Rect
            },
            fill = o.optStringOrNullLocal("fill")?.take(32),
            stroke = o.optStringOrNullLocal("stroke")?.take(32),
            strokeWidth = f(o, "stroke_width", 0.01f).coerceIn(0f, 0.5f),
            cornerRadius = f(o, "corner_radius", 0.08f).coerceIn(0f, 0.5f),
            gradient = gradient,
            coverShape = o.optString("cover_shape", o.optString("shape", "circle")).lowercase()
                .let { if (it in setOf("circle", "square", "rounded")) it else "circle" },
            textBinding = o.optString("binding", "title").lowercase()
                .let { if (it in setOf("title", "artist", "static", "progress")) it else "title" },
            textStatic = o.optStringOrNullLocal("text")?.take(200),
            fontSize = f(o, "font_size", 0.06f).coerceIn(0.01f, 0.5f),
            fontWeight = i(o, "font_weight", 600).coerceIn(100, 900),
            textColor = o.optStringOrNullLocal("color")?.take(32),
            textAlign = o.optString("text_align", "center").lowercase().let { if (it in setOf("start", "center", "end")) it else "center" },
            maxLines = i(o, "max_lines", 2).coerceIn(1, 8),
            zoom = f(o, "zoom", 1f).coerceIn(0.2f, 4f),
            animations = animations,
            children = children,
        )
    }

    private fun JSONObject.optStringOrNullLocal(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key, "").takeIf { it.isNotBlank() }

    private fun f(o: JSONObject, key: String, def: Float): Float =
        (o.opt(key) as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: def

    private fun i(o: JSONObject, key: String, def: Int): Int =
        (o.opt(key) as? Number)?.toInt() ?: def
}

/* ---------------------------------------------------------------------------------------------
 * 内置皮肤与主题包皮肤加载
 * ------------------------------------------------------------------------------------------- */

object PlayerSkinCatalog {
    const val PREF_AUTO = "auto"
    const val PREF_NONE = "none"
    const val BUILTIN_PREFIX = "builtin:"
    const val THEME_PREFIX = "theme:"
    const val THEME_SCENE_REL = "skin/scene.json"
    const val BUILTIN_ROOT = "skins"

    val builtinIds: List<String> = listOf("celadon_turntable", "vinyl_3d")

    private val builtinLabels = mapOf(
        "celadon_turntable" to "青瓷唱机",
        "vinyl_3d" to "3D 黑胶",
    )

    fun builtin(context: Context, id: String): PlayerSkinSource? {
        if (id !in builtinIds) return null
        val raw = runCatching {
            context.assets.open("$BUILTIN_ROOT/$id/scene.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return null
        val scene = PlayerSkinSceneParser.parse(raw) ?: return null
        return PlayerSkinSource(
            id = BUILTIN_PREFIX + id,
            label = builtinLabels[id] ?: scene.name.ifBlank { id },
            scene = scene,
            builtinDir = id,
        )
    }

    fun builtins(context: Context): List<PlayerSkinSource> =
        builtinIds.mapNotNull { builtin(context, it) }

    fun themeSource(themeId: String, themeJson: String, assetsDir: String?): PlayerSkinSource? {
        if (assetsDir.isNullOrBlank()) return null
        val sceneFile = safeThemeAssetFile(assetsDir, THEME_SCENE_REL) ?: return null
        if (!sceneFile.isFile) return null
        val raw = runCatching { sceneFile.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        val scene = PlayerSkinSceneParser.parse(raw) ?: return null
        val paths = LinkedHashMap<String, String>()
        runCatching { JSONObject(themeJson).optJSONArray("assets") }.getOrNull()?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val a = ThemeAsset.fromJson(o)
                if (a.id.isNotBlank() && a.path.isNotBlank()) paths[a.id] = a.path
            }
        }
        val label = runCatching { JSONObject(themeJson).optString("name", "") }.getOrDefault("")
        return PlayerSkinSource(
            id = THEME_PREFIX + themeId,
            label = label.ifBlank { scene.name.ifBlank { themeId } },
            scene = scene,
            themeId = themeId,
            themeAssetsDir = assetsDir,
            themeAssetPaths = paths,
        )
    }

    fun resolveActive(
        context: Context,
        selection: String,
        runtimeThemeId: String?,
        runtimeThemeJson: String?,
        runtimeAssetsDir: String?,
        slotThemeId: String?,
        slotThemeJson: String?,
        slotAssetsDir: String?,
        storedThemes: List<StoredTheme>,
    ): PlayerSkinSource? {
        val sel = selection.trim().ifBlank { PREF_AUTO }
        if (sel == PREF_NONE) return null
        if (sel.startsWith(BUILTIN_PREFIX)) {
            return builtin(context, sel.removePrefix(BUILTIN_PREFIX))
        }
        if (sel.startsWith(THEME_PREFIX)) {
            val tid = sel.removePrefix(THEME_PREFIX)
            if (tid == runtimeThemeId && runtimeThemeJson != null) {
                themeSource(tid, runtimeThemeJson, runtimeAssetsDir)?.let { return it }
            }
            if (tid == slotThemeId && slotThemeJson != null) {
                themeSource(tid, slotThemeJson, slotAssetsDir)?.let { return it }
            }
            val stored = storedThemes.firstOrNull { it.id == tid } ?: return null
            val dir = runCatching { ThemeStore.assetDir(context, tid).absolutePath }.getOrNull()
            return themeSource(tid, stored.themeJson, dir)
        }
        // auto：独立播放器样式槽位来源主题自带皮肤时优先；其次看当前生效主题。
        if (slotThemeId != null && slotThemeJson != null) {
            themeSource(slotThemeId, slotThemeJson, slotAssetsDir)?.let { return it }
        }
        if (runtimeThemeId != null && runtimeThemeJson != null) {
            themeSource(runtimeThemeId, runtimeThemeJson, runtimeAssetsDir)?.let { return it }
        }
        return null
    }

    fun themeSkinThemes(context: Context, themes: List<StoredTheme>): List<StoredTheme> =
        themes.filter { hasThemeSkin(context, it.id) }

    fun hasThemeSkin(context: Context, themeId: String): Boolean {
        val dir = runCatching { ThemeStore.assetDir(context, themeId).absolutePath }.getOrNull() ?: return false
        return safeThemeAssetFile(dir, THEME_SCENE_REL)?.isFile == true
    }
}

/* ---------------------------------------------------------------------------------------------
 * 资源读取（内置走 APK assets，主题包走 files/themes/<id>/assets + theme.json 资源 id 映射）
 * ------------------------------------------------------------------------------------------- */

private fun isSafeRelativeRef(ref: String): Boolean =
    ref.isNotBlank() && !ref.startsWith("/") && !ref.contains('\\') && !ref.contains(':') &&
        ref.split('/').none { it.isEmpty() || it == "." || it == ".." }

fun skinAssetFile(source: PlayerSkinSource, ref: String?): File? {
    if (ref.isNullOrBlank() || source.themeAssetsDir.isNullOrBlank()) return null
    val rel = source.themeAssetPaths[ref] ?: ref.takeIf { isSafeRelativeRef(it) } ?: return null
    return safeThemeAssetFile(source.themeAssetsDir, rel)
}

fun readSkinAssetBytes(context: Context, source: PlayerSkinSource, ref: String?): ByteArray? {
    if (ref.isNullOrBlank()) return null
    return if (source.isBuiltin) {
        if (!isSafeRelativeRef(ref)) return null
        runCatching {
            context.assets.open("${PlayerSkinCatalog.BUILTIN_ROOT}/${source.builtinDir}/$ref").use { it.readBytes() }
        }.getOrNull()
    } else {
        val file = skinAssetFile(source, ref) ?: return null
        if (!file.isFile) return null
        runCatching { file.readBytes() }.getOrNull()
    }
}

@Composable
fun rememberSkinBitmap(context: Context, source: PlayerSkinSource, ref: String?): ImageBitmap? {
    if (ref.isNullOrBlank()) return null
    val key = remember(source.id, source.themeAssetsDir, ref) {
        if (source.isBuiltin) {
            "${source.id}:$ref"
        } else {
            val file = skinAssetFile(source, ref)
            "${file?.absolutePath}:${file?.lastModified()}:${file?.length()}"
        }
    }
    return remember(key) {
        if (source.isBuiltin) {
            if (!isSafeRelativeRef(ref)) {
                null
            } else {
                runCatching {
                    context.assets.open("${PlayerSkinCatalog.BUILTIN_ROOT}/${source.builtinDir}/$ref").use { input ->
                        BitmapFactory.decodeStream(input)?.asImageBitmap()
                    }
                }.getOrNull()
            }
        } else {
            val file = skinAssetFile(source, ref)
            if (file == null || !file.isFile) {
                null
            } else {
                runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
            }
        }
    }
}

/** 将场景里的颜色解析成 Compose 颜色：`#rrggbb` / `#aarrggbb` / `#rrggbbaa` 或主题语义令牌。 */
internal fun skinColor(raw: String?, palette: ExpressivePalette): androidx.compose.ui.graphics.Color? {
    if (raw.isNullOrBlank()) return null
    val t = raw.trim()
    if (t.startsWith("#")) {
        return ThemeColor.parseArgb(t)?.let { androidx.compose.ui.graphics.Color(it) }
    }
    return when (t.lowercase()) {
        "accent", "primary" -> palette.primary
        "accent2", "secondary" -> palette.glowB
        "on_accent", "onprimary" -> palette.onPrimary
        "ink", "onsurface" -> palette.onSurface
        "soft", "onsurfacevariant" -> palette.onSurfaceVariant
        "muted", "onsurfacefaint" -> palette.onSurfaceFaint
        "surface", "bg" -> palette.surface
        "surface_low", "panellow" -> palette.surfaceLow
        "surface_high", "panel", "panel2" -> palette.surfaceHigh
        "surface_top" -> palette.surfaceTop
        "primary_container" -> palette.primaryContainer
        "on_primary_container" -> palette.onPrimaryContainer
        "secondary_container" -> palette.secondaryContainer
        "on_secondary_container" -> palette.onSecondaryContainer
        "glow_a" -> palette.glowA
        "glow_b" -> palette.glowB
        "scrim" -> palette.scrim
        "sheet" -> palette.sheet
        else -> null
    }
}
