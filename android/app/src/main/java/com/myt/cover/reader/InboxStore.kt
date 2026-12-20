package com.myt.cover.reader

import org.json.JSONArray

/** 收件箱已读 / 已移除单集 id 集合的持久化。 */
object InboxStore {
    fun encode(ids: Set<String>): String = JSONArray(ids.toList()).toString()

    fun decode(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            val out = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val id = arr.optString(i)
                if (id.isNotBlank()) out += id
            }
            out
        }.getOrDefault(emptySet())
    }
}