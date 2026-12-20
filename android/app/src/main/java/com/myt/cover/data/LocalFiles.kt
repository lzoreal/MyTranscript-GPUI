package com.myt.cover.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** 本机导入的音频文件（对应原型 localScreen 的 S.locals 一行）。 */
data class LocalAudio(
    val id: String,
    val name: String,
    val audioPath: String,
    val durationMs: Long = 0L,
    val done: Boolean = false,
    val transcriptPath: String = "",
    val addedAt: Long = 0L,
)

/** 本地文件列表的 JSON 编解码；坏条目忽略。 */
object LocalFilesCodec {
    fun encode(items: List<LocalAudio>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("path", item.audioPath)
                    .put("dur", item.durationMs)
                    .put("done", item.done)
                    .put("tx", item.transcriptPath)
                    .put("at", item.addedAt)
            )
        }
        return arr.toString()
    }

    fun decode(raw: String?): List<LocalAudio> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<LocalAudio>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "").trim()
            val path = o.optString("path", "").trim()
            if (id.isEmpty() || path.isEmpty() || !seen.add(id)) continue
            out.add(
                LocalAudio(
                    id = id,
                    name = LocalFilesRules.normalizeName(o.optString("name", "")),
                    audioPath = path,
                    durationMs = o.optLong("dur", 0L).coerceAtLeast(0L),
                    done = o.optBoolean("done", false),
                    transcriptPath = o.optString("tx", ""),
                    addedAt = o.optLong("at", 0L).coerceAtLeast(0L),
                )
            )
        }
        return out
    }
}

object LocalFilesRules {
    const val MAX_NAME = 120

    fun normalizeName(raw: String): String {
        val clean = raw.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return "未命名音频"
        return if (clean.length > MAX_NAME) clean.take(MAX_NAME - 1) + "…" else clean
    }

    /** 从展示名取安全扩展名（最多 5 位字母数字），未知一律 audio。 */
    fun extensionOf(name: String): String {
        val idx = name.lastIndexOf('.')
        if (idx < 0 || idx >= name.length - 1) return "audio"
        val ext = name.substring(idx + 1).lowercase(Locale.US)
        return if (ext.length in 1..5 && ext.all { it in 'a'..'z' || it in '0'..'9' }) ext else "audio"
    }

    fun nextId(existing: Collection<String>, nowMs: Long): String {
        val base = "local-$nowMs"
        if (base !in existing) return base
        var n = 1
        while ("$base-$n" in existing) n += 1
        return "$base-$n"
    }

    /** 批量转写只处理尚未完成且文件还在的条目。 */
    fun pending(items: List<LocalAudio>, exists: (LocalAudio) -> Boolean): List<LocalAudio> =
        items.filter { !it.done && exists(it) }
}