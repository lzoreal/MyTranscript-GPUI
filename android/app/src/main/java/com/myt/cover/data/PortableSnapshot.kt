package com.myt.cover.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 跨端可移植快照（P1-2）：与 `mt-core::portable::PortableSnapshot` 共享同一 JSON 契约与 golden fixture。
 * `schema_version` 缺失视为 v0（Android 旧 SyncSnapshot），统一迁移到 [SCHEMA_VERSION]。
 */
data class PortableSnapshot(
    val schemaVersion: Int = SCHEMA_VERSION,
    val exportedAt: Long,
    val progress: Map<String, Long>,
    val subscriptions: Set<String>,
    val favorites: Set<String>,
    val prefs: JSONObject,
) {
    fun toJson(): String {
        val root = JSONObject()
        root.put("schema_version", schemaVersion)
        root.put("exported_at", exportedAt)
        val p = JSONObject()
        progress.toSortedMap().forEach { (k, v) -> p.put(k, v) }
        root.put("progress", p)
        root.put("subscriptions", JSONArray(subscriptions.toList()))
        root.put("favorites", JSONArray(favorites.toList()))
        root.put("prefs", prefs)
        return root.toString()
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val LEGACY_VERSION = 0

        fun parse(raw: String): PortableSnapshot {
            val root = JSONObject(raw)
            val version = if (root.has("schema_version")) root.optInt("schema_version", LEGACY_VERSION) else LEGACY_VERSION
            if (version > SCHEMA_VERSION) throw IllegalArgumentException("unsupported snapshot schema_version: $version")
            val progress = mutableMapOf<String, Long>()
            root.optJSONObject("progress")?.let { p ->
                p.keys().forEach { key -> progress[key] = p.optLong(key) }
            }
            val subs = mutableSetOf<String>()
            root.optJSONArray("subscriptions")?.let { a -> for (i in 0 until a.length()) subs += a.optString(i) }
            val favs = mutableSetOf<String>()
            root.optJSONArray("favorites")?.let { a -> for (i in 0 until a.length()) favs += a.optString(i) }
            val prefsRaw = root.optJSONObject("prefs")
            val prefs = if (prefsRaw != null && prefsRaw.length() > 0) prefsRaw else collectRootPrefs(root, version)
            // v0 迁移：补齐关键缺省偏好键，后续版本迁移在此追加。
            if (!prefs.has("intensiveCollapsed")) prefs.put("intensiveCollapsed", false)
            if (!prefs.has("skipLevel")) prefs.put("skipLevel", "ads")
            if (!prefs.has("wallpaper")) prefs.put("wallpaper", "tint")
            return PortableSnapshot(
                schemaVersion = SCHEMA_VERSION,
                exportedAt = root.optLong("exported_at", root.optLong("exportedAt", 0L)),
                progress = progress,
                subscriptions = subs,
                favorites = favs,
                prefs = prefs,
            )
        }

        private fun collectRootPrefs(root: JSONObject, version: Int): JSONObject {
            val out = JSONObject()
            if (version == LEGACY_VERSION) {
                val known = setOf("version", "schema_version", "exported_at", "exportedAt", "progress", "subscriptions", "favorites", "prefs")
                root.keys().forEach { k -> if (k !in known) out.put(k, root.opt(k)) }
            }
            return out
        }
    }
}

/**
 * SharedPreferences schema 版本与迁移计划（P1-2）。
 * v0（首次安装/旧档无 `schema_version`）→ v1：保留既有键，仅补版本标记与缺省 `wallpaper=tint`。
 */
object PrefsSchema {
    const val LEGACY = 0
    const val CURRENT = 1
    const val KEY = "schema_version"

    fun migrate(fromVersion: Int, keys: Set<String>): Map<String, Any> {
        if (fromVersion > CURRENT) return emptyMap()
        val out = linkedMapOf<String, Any>()
        if ("wallpaper" !in keys) out["wallpaper"] = "tint"
        out[KEY] = CURRENT
        return out
    }
}