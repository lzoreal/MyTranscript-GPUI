package com.myt.cover.reader

import org.json.JSONArray

/** 播放队列（按单集 id 顺序持久化，支持加入/移除/重排）。 */
object PlayQueue {
    const val MAX = 200

    fun encode(ids: List<String>): String = JSONArray(ids).toString()

    fun decode(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val id = arr.optString(i)
                if (id.isNotBlank() && id !in out) out += id
            }
            out.take(MAX)
        }.getOrDefault(emptyList())
    }
}