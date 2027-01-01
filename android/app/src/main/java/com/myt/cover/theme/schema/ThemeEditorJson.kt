package com.myt.cover.theme.schema

import org.json.JSONArray
import org.json.JSONObject

/**
 * 主题表单编辑：把界面字段映射回 [ThemeSpec] JSON。
 *
 * 以原始 `theme.json` 为底稿，只覆盖表单中出现的字段，保留 `assets` / `recipes` 等未在表单
 * 展开的声明；清空可选字段时删除对应键，交给解析器回落默认值。
 */
object ThemeEditorJson {
    /** 文本 / 颜色 / 枚举字段（空字符串表示删除该键）。 */
    val stringPaths: List<String> = listOf(
        "name", "author",
        "light.bg", "light.panel", "light.ink", "light.accent",
        "dark.bg", "dark.panel", "dark.ink", "dark.accent",
        "style.font_ui", "style.font_body", "style.font_mono", "style.font_title",
        "layout.shell", "layout.home", "layout.library", "layout.player",
        "layout.transcript", "layout.settings",
        "effects.background",
        "style.card_background.asset",
        "background.light.asset", "background.light.fit",
        "background.dark.asset", "background.dark.fit",
        "player_style.archetype", "player_style.cover", "player_style.progress",
        "player_style.palette", "player_style.background", "player_style.background_asset",
        "lyric_style.layout", "lyric_style.align", "lyric_style.font_asset",
        "lyric_style.highlight", "lyric_style.effect",
    )

    /** 字符串列表字段：逗号分隔回写数组。 */
    val listPaths: List<String> = listOf("player_style.controls")

    /** 数值字段：空字符串表示删除该键，非数字使整次保存失败。 */
    val numberPaths: List<String> = listOf(
        "style.radius", "style.card_radius", "style.border_width",
        "style.shadow", "style.blur",
        "style.card_background.slice", "style.card_background.opacity",
        "background.light.opacity", "background.light.blur", "background.light.dim",
        "background.dark.opacity", "background.dark.blur", "background.dark.dim",
        "effects.intensity",
        "lyric_style.effect_intensity", "lyric_style.sizes.current", "lyric_style.sizes.other",
    )

    /** 布尔字段，用 "1" / "0" 表示。 */
    val boolPaths: List<String> = listOf(
        "style.serif", "style.sharp",
        "style.card_background.tile", "effects.cover_glow",
    )

    /** 删除可选字段时一并清理空的父对象。 */
    private val parentObjects = mapOf(
        "light" to "light", "dark" to "dark", "background" to "background",
        "light.bg" to "light", "light.panel" to "light", "light.ink" to "light",
        "light.accent" to "light",
        "dark.bg" to "dark", "dark.panel" to "dark", "dark.ink" to "dark",
        "dark.accent" to "dark",
        "background.light.asset" to "background.light",
        "background.light.fit" to "background.light",
        "background.dark.asset" to "background.dark",
        "background.dark.fit" to "background.dark",
        "style.card_background.asset" to "style.card_background",
        "style.card_background.slice" to "style.card_background",
        "style.card_background.opacity" to "style.card_background",
        "style.card_background.tile" to "style.card_background",
    )

    /** 读取当前 JSON 中某字段的字符串值，缺省返回 [fallback]。 */
    fun read(json: String, path: String, fallback: String = ""): String {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return fallback
        val parts = path.split('.')
        var cur: JSONObject = root
        for (i in 0 until parts.size - 1) {
            val next = cur.optJSONObject(parts[i]) ?: return fallback
            cur = next
        }
        val key = parts.last()
        if (!cur.has(key) || cur.isNull(key)) return fallback
        return when (val v = cur.opt(key)) {
            is Boolean -> if (v) "1" else "0"
            is Number -> {
                val d = v.toDouble()
                if (d == Math.floor(d) && !d.isInfinite()) d.toLong().toString() else d.toString()
            }
            else -> v.toString()
        }
    }

    /** 初始表单取值（包含全部已知路径）。 */
    fun initialValues(json: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val defaults = mapOf(
            "layout.shell" to "side",
            "layout.home" to "ledger",
            "layout.library" to "grid",
            "layout.player" to "dock",
            "layout.transcript" to "flow",
            "layout.settings" to "sidebar",
            "effects.background" to "none",
            "background.light.fit" to "cover",
            "background.dark.fit" to "cover",
        )
        for (p in stringPaths) out[p] = read(json, p, defaults[p] ?: "")
        for (p in listPaths) out[p] = readList(json, p).joinToString(",")
        for (p in numberPaths) out[p] = read(json, p, if (p == "effects.intensity") "0.4" else "")
        for (p in boolPaths) {
            val default = when (p) {
                "style.serif", "style.sharp", "style.card_background.tile", "effects.cover_glow" -> "0"
                else -> "0"
            }
            out[p] = read(json, p, default).let { if (it == "true") "1" else if (it == "false") "0" else default }
        }
        return out
    }

    private fun readList(json: String, path: String): List<String> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val parts = path.split('.')
        var cur: JSONObject = root
        for (i in 0 until parts.size - 1) {
            val next = cur.optJSONObject(parts[i]) ?: return emptyList()
            cur = next
        }
        val arr = cur.optJSONArray(parts.last()) ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            if (item is String) out.add(item)
        }
        return out
    }

    /** 将表单值写回底稿 JSON；数值非法时返回 null。 */
    fun apply(baseJson: String, edits: Map<String, String>): String? {
        val root = runCatching { JSONObject(baseJson) }.getOrNull() ?: JSONObject()
        // 顶层必填/标识保持原样；表单不提供 id 修改。
        for (path in stringPaths) {
            if (!edits.containsKey(path)) continue
            val value = edits[path]?.trim().orEmpty()
            if (path == "style.card_background.asset") {
                applyCardAsset(root, value)
                continue
            }
            if (path.startsWith("background.")) {
                applyBackgroundField(root, path, value)
                continue
            }
            if (path == "name") {
                root.put("name", value)
                continue
            }
            if (value.isEmpty()) {
                removePath(root, path)
            } else {
                setPath(root, path, value)
            }
        }
        for (path in listPaths) {
            if (!edits.containsKey(path)) continue
            val raw = edits[path]?.trim().orEmpty()
            if (raw.isEmpty()) {
                removePath(root, path)
                continue
            }
            val items = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val arr = JSONArray()
            for (item in items) arr.put(item)
            setPath(root, path, arr)
        }
        for (path in numberPaths) {
            if (!edits.containsKey(path)) continue
            val raw = edits[path]?.trim().orEmpty()
            if (path.startsWith("style.card_background.")) {
                // 资源为空时整个 card_background 会被删除，数值字段无需保留。
                val asset = root.optJSONObject("style")?.optJSONObject("card_background")
                    ?.optString("asset").orEmpty()
                if (asset.isEmpty()) continue
            }
            if (path.startsWith("background.")) {
                val parts = path.split('.')
                val layer = root.optJSONObject("background")?.optJSONObject(parts[1])
                if (layer == null || layer.optString("asset").isBlank()) continue
            }
            if (raw.isEmpty()) {
                removePath(root, path)
                continue
            }
            val num = raw.toDoubleOrNull() ?: return null
            if (!num.isFinite()) return null
            setPath(root, path, num)
        }
        for (path in boolPaths) {
            if (!edits.containsKey(path)) continue
            val on = edits[path] == "1" || edits[path].equals("true", ignoreCase = true)
            if (path == "style.card_background.tile") {
                val asset = root.optJSONObject("style")?.optJSONObject("card_background")
                    ?.optString("asset").orEmpty()
                if (asset.isEmpty()) continue
            }
            setPath(root, path, on)
        }
        // 在 v1 主题上声明局部样式时自动升级到 schema 2，避免表单无法通过校验。
        val hasV2 = (root.optJSONObject("player_style")?.length() ?: 0) > 0 ||
            (root.optJSONObject("lyric_style")?.length() ?: 0) > 0
        if (hasV2 && root.optInt("schema", 1) < 2) root.put("schema", 2)
        return root.toString(2)
    }

    private fun applyCardAsset(root: JSONObject, asset: String) {
        val style = root.optJSONObject("style") ?: JSONObject().also { root.put("style", it) }
        if (asset.isEmpty()) {
            style.remove("card_background")
            return
        }
        val card = style.optJSONObject("card_background") ?: JSONObject().also { style.put("card_background", it) }
        card.put("asset", asset)
    }

    private fun applyBackgroundField(root: JSONObject, path: String, value: String) {
        val parts = path.split('.') // background.<mode>.<field>
        if (parts.size != 3) return
        val mode = parts[1]
        val field = parts[2]
        val bg = root.optJSONObject("background") ?: JSONObject().also { root.put("background", it) }
        if (field == "asset") {
            if (value.isEmpty()) {
                bg.remove(mode)
            } else {
                val layer = bg.optJSONObject(mode) ?: JSONObject().also { bg.put(mode, it) }
                layer.put("asset", value)
            }
            return
        }
        // fit
        val layer = bg.optJSONObject(mode) ?: return
        if (layer.optString("asset").isBlank()) return
        if (value.isEmpty()) layer.remove(field) else layer.put(field, value)
    }

    private fun setPath(root: JSONObject, path: String, value: Any) {
        val parts = path.split('.')
        var cur = root
        for (i in 0 until parts.size - 1) {
            val key = parts[i]
            val next = cur.optJSONObject(key) ?: JSONObject().also { cur.put(key, it) }
            cur = next
        }
        cur.put(parts.last(), value)
    }

    private fun removePath(root: JSONObject, path: String) {
        val parts = path.split('.')
        val chain = ArrayList<JSONObject>()
        var cur: JSONObject = root
        chain.add(cur)
        for (i in 0 until parts.size - 1) {
            val next = cur.optJSONObject(parts[i]) ?: return
            cur = next
            chain.add(cur)
        }
        cur.remove(parts.last())
        // 自底向上清理被清空的父对象（但保留 style / background 这类有默认值的容器？空容器无害，删掉更干净）
        var depth = parts.size - 1
        while (depth >= 1) {
            val obj = chain[depth]
            if (obj.length() > 0) break
            val parent = chain[depth - 1]
            parent.remove(parts[depth - 1])
            depth -= 1
        }
    }
}
