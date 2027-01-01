package com.myt.nshhost

import org.json.JSONArray
import org.json.JSONObject

/**
 * Helpers for the JSON-shaped values that cross the NSH host channel
 * (host.call args and NshHostReply.resolve values).
 */
internal object HostJson {
    fun plain(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> toMap(value)
        is JSONArray -> (0 until value.length()).map { plain(value.opt(it)) }
        is Map<*, *> -> value.entries.associate { it.key.toString() to plain(it.value) }
        is Collection<*> -> value.map { plain(it) }
        is Array<*> -> value.map { plain(it) }
        else -> value
    }

    fun toMap(value: Any?): Map<String, Any?>? = when (value) {
        null -> null
        is JSONObject -> value.keys().asSequence().associateWith { k -> plain(value.opt(k)) }
        is Map<*, *> -> value.entries.associate { it.key.toString() to plain(it.value) }
        is String -> {
            val trimmed = value.trim()
            if (trimmed.startsWith("{")) runCatching { toMap(JSONObject(trimmed)) }.getOrNull() else null
        }
        else -> null
    }

    fun toList(value: Any?): List<Any?> = when (value) {
        null -> emptyList()
        is JSONArray -> (0 until value.length()).map { plain(value.opt(it)) }
        is List<*> -> value.map { plain(it) }
        is Array<*> -> value.map { plain(it) }
        else -> emptyList()
    }

    fun listOfMaps(value: Any?): List<Map<String, Any?>> = toList(value).mapNotNull { toMap(it) }

    fun string(map: Map<String, Any?>?, key: String, fallback: String = ""): String = when (val v = map?.get(key)) {
        null -> fallback
        is String -> v
        is Number, is Boolean -> v.toString()
        else -> fallback
    }

    fun boolean(map: Map<String, Any?>?, key: String, fallback: Boolean = false): Boolean = when (val v = map?.get(key)) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> v.equals("true", ignoreCase = true) || v == "1"
        else -> fallback
    }

    fun long(map: Map<String, Any?>?, key: String, fallback: Long = 0L): Long = when (val v = map?.get(key)) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull() ?: v.toDoubleOrNull()?.toLong() ?: fallback
        else -> fallback
    }

    fun int(map: Map<String, Any?>?, key: String, fallback: Int = 0): Int = long(map, key, fallback.toLong()).toInt()

    fun double(map: Map<String, Any?>?, key: String, fallback: Double = 0.0): Double = when (val v = map?.get(key)) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull() ?: fallback
        else -> fallback
    }
}
