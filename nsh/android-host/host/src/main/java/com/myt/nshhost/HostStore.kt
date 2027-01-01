package com.myt.nshhost

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** What the app last reported it is playing; read by the service, widget and notification. */
data class SessionState(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val status: String = "idle",
    val isLive: Boolean = false,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val canNext: Boolean = false,
    val canPrev: Boolean = false,
    val artwork: String = "",
    val queueIndex: Int = -1,
    val queueCount: Int = 0,
    val updatedAtMs: Long = 0L,
) {
    val hasTrack: Boolean get() = title.isNotBlank() && status != "idle"
    val isPlaying: Boolean get() = status == "playing" || status == "loading"

    fun toMap(): Map<String, Any?> = mapOf(
        "title" to title,
        "artist" to artist,
        "album" to album,
        "status" to status,
        "isLive" to isLive,
        "durationMs" to durationMs,
        "positionMs" to positionMs,
        "canNext" to canNext,
        "canPrev" to canPrev,
        "artwork" to artwork,
        "queueIndex" to queueIndex,
        "queueCount" to queueCount,
        "updatedAtMs" to updatedAtMs,
    )

    fun toJson(): String = JSONObject(toMap()).toString()

    companion object {
        fun fromMap(map: Map<String, Any?>?, nowMs: Long): SessionState {
            if (map == null) return SessionState(updatedAtMs = nowMs)
            val status = HostJson.string(map, "status", "idle").let {
                if (it in setOf("idle", "loading", "playing", "paused", "ended", "error")) it else "idle"
            }
            return SessionState(
                title = HostJson.string(map, "title").trim().take(200),
                artist = HostJson.string(map, "artist").trim().take(200),
                album = HostJson.string(map, "album").trim().take(200),
                status = status,
                isLive = HostJson.boolean(map, "isLive"),
                durationMs = HostJson.long(map, "durationMs").coerceIn(0L, 24L * 3600 * 1000),
                positionMs = HostJson.long(map, "positionMs").coerceIn(0L, 24L * 3600 * 1000),
                canNext = HostJson.boolean(map, "canNext"),
                canPrev = HostJson.boolean(map, "canPrev"),
                artwork = HostJson.string(map, "artwork").trim().take(256 * 1024),
                queueIndex = HostJson.int(map, "queueIndex", -1),
                queueCount = HostJson.int(map, "queueCount", 0).coerceAtLeast(0),
                updatedAtMs = nowMs,
            )
        }

        fun fromJson(raw: String?, nowMs: Long): SessionState {
            if (raw.isNullOrBlank()) return SessionState(updatedAtMs = nowMs)
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return SessionState(updatedAtMs = nowMs)
            return fromMap(HostJson.toMap(obj), nowMs)
        }
    }
}

data class LyricLineSpec(val timeMs: Long, val text: String)

data class LyricsSpec(
    val enabled: Boolean = false,
    val synced: Boolean = true,
    val trackTitle: String = "",
    val artist: String = "",
    val stationName: String = "",
    val positionMs: Long = 0L,
    val lines: List<LyricLineSpec> = emptyList(),
) {
    fun toJson(): String {
        val obj = JSONObject()
        obj.put("enabled", enabled)
        obj.put("synced", synced)
        obj.put("trackTitle", trackTitle)
        obj.put("artist", artist)
        obj.put("stationName", stationName)
        obj.put("positionMs", positionMs)
        val arr = JSONArray()
        for (line in lines) {
            arr.put(JSONObject().put("timeMs", line.timeMs).put("text", line.text))
        }
        obj.put("lines", arr)
        return obj.toString()
    }

    companion object {
        fun fromMap(map: Map<String, Any?>?): LyricsSpec {
            if (map == null) return LyricsSpec()
            val lines = HostJson.listOfMaps(map["lines"]).map { item ->
                val timeMs = if (item.containsKey("timeMs")) HostJson.long(item, "timeMs") else HostJson.long(item, "time")
                LyricLineSpec(timeMs.coerceAtLeast(0L), HostJson.string(item, "text").trim().take(240))
            }.filter { it.text.isNotBlank() }
            return LyricsSpec(
                enabled = HostJson.boolean(map, "enabled"),
                synced = HostJson.boolean(map, "synced", true),
                trackTitle = HostJson.string(map, "trackTitle").trim().take(160),
                artist = HostJson.string(map, "artist").trim().take(160),
                stationName = HostJson.string(map, "stationName").trim().take(160),
                positionMs = HostJson.long(map, "positionMs").coerceAtLeast(0L),
                lines = lines.take(2000),
            )
        }

        fun fromJson(raw: String?): LyricsSpec {
            if (raw.isNullOrBlank()) return LyricsSpec()
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return LyricsSpec()
            return fromMap(HostJson.toMap(obj))
        }
    }
}

/** Persistent host state shared by the service, widget, receivers and the NSH view. */
class HostStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadSession(): SessionState = SessionState.fromJson(prefs.getString(KEY_SESSION, null), System.currentTimeMillis())

    fun saveSession(session: SessionState) {
        prefs.edit().putString(KEY_SESSION, session.toJson()).apply()
    }

    fun clearSession() {
        prefs.edit().remove(KEY_SESSION).apply()
    }

    fun loadLyrics(): LyricsSpec = LyricsSpec.fromJson(prefs.getString(KEY_LYRICS, null))

    fun saveLyrics(spec: LyricsSpec) {
        prefs.edit().putString(KEY_LYRICS, spec.toJson()).apply()
    }

    fun clearLyrics() {
        prefs.edit().remove(KEY_LYRICS).apply()
    }

    fun lastDeepLink(): String = prefs.getString(KEY_LAST_DEEPLINK, "") ?: ""

    fun saveLastDeepLink(url: String) {
        prefs.edit().putString(KEY_LAST_DEEPLINK, url.take(2048)).apply()
    }

    /** Persisted switch for the system floating subtitle overlay (legacy prefs.moduleFloat). */
    fun loadOverlayEnabled(): Boolean = prefs.getBoolean(KEY_OVERLAY_ENABLED, false)

    fun saveOverlayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OVERLAY_ENABLED, enabled).apply()
    }

    companion object {
        private const val PREFS = "myt_nsh_host"
        private const val KEY_SESSION = "session_v1"
        private const val KEY_LYRICS = "lyrics_v1"
        private const val KEY_LAST_DEEPLINK = "last_deeplink_v1"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled_v1"
    }
}
