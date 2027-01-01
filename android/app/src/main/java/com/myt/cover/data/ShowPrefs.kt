package com.myt.cover.data

import org.json.JSONObject
import java.util.Locale

/**
 * 按节目覆盖的播放 / 下载 / 通知偏好。全部可空字段 null = 跟随全局设置；
 * 未知 key / 旧 JSON 容错跳过，写回只保留非默认项。
 */
data class ShowPrefs(
    val pinned: Boolean = false,
    /** 该节目专属倍速（0.5–3.0，null = 跟随全局）。 */
    val speed: Float? = null,
    /** 该节目新集自动下载（null = 跟随全局只下最新一集；true = 每次刷新下该节目最新一集）。 */
    val autoDownload: Boolean? = null,
    /** 该节目新集是否通知（null = 跟随全局）。 */
    val notifyNew: Boolean? = null,
    /** 加入队列时插到最前（Play Next 默认）还是末尾。 */
    val queueFirst: Boolean? = null,
) {
    val isEmpty: Boolean get() = !pinned && speed == null && autoDownload == null && notifyNew == null && queueFirst == null
}

object ShowPrefsStore {
    fun decode(raw: String?): Map<String, ShowPrefs> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val out = LinkedHashMap<String, ShowPrefs>()
            root.keys().forEach { id ->
                val o = root.optJSONObject(id) ?: return@forEach
                val prefs = ShowPrefs(
                    pinned = o.optBoolean("pinned", false),
                    speed = if (o.has("speed") && !o.isNull("speed")) o.optDouble("speed", 1.0).toFloat().takeIf { it in 0.5f..3f } else null,
                    autoDownload = if (o.has("autoDownload") && !o.isNull("autoDownload")) o.optBoolean("autoDownload") else null,
                    notifyNew = if (o.has("notifyNew") && !o.isNull("notifyNew")) o.optBoolean("notifyNew") else null,
                    queueFirst = if (o.has("queueFirst") && !o.isNull("queueFirst")) o.optBoolean("queueFirst") else null,
                )
                if (!prefs.isEmpty) out[id] = prefs
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun encode(map: Map<String, ShowPrefs>): String {
        val root = JSONObject()
        map.forEach { (id, p) ->
            if (p.isEmpty) return@forEach
            val o = JSONObject()
            if (p.pinned) o.put("pinned", true)
            p.speed?.let { o.put("speed", Math.round(it * 10f) / 10f) }
            p.autoDownload?.let { o.put("autoDownload", it) }
            p.notifyNew?.let { o.put("notifyNew", it) }
            p.queueFirst?.let { o.put("queueFirst", it) }
            root.put(id, o)
        }
        return root.toString()
    }

    fun speedLabel(speed: Float): String =
        if (kotlin.math.abs(speed - 1f) < 0.001f) "1×" else String.format(Locale.US, "%.1f×", speed).replace(".0×", "×")
}
