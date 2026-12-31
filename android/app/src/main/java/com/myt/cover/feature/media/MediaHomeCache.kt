package com.myt.cover.feature.media

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class MediaHomeSnapshot(
    val accounts: List<MediaAccount>,
    val playlists: List<MediaPlaylist>,
    val recommended: List<MediaPlaylist>,
    val savedAt: Long,
)

internal data class MediaTracksSnapshot(
    val tracks: List<MediaTrack>,
    val savedAt: Long,
)

/**
 * 音乐首页元数据的磁盘缓存（SharedPreferences + JSON）：
 * - `home:<provider>` 存账号、我的歌单、推荐歌单；
 * - `tracks:<provider>:<playlistId>` 存最近打开过的歌单曲目。
 * 搜索只做内存缓存；封面由 MusicArtworkLoader 按 URL 自行落盘。
 */
internal class MediaHomeCache(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun readHome(provider: String): MediaHomeSnapshot? {
        val raw = prefs.getString(homeKey(provider), null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            MediaHomeSnapshot(
                accounts = parseAccounts(obj.optJSONArray("accounts")),
                playlists = parsePlaylists(obj.optJSONArray("playlists"), provider),
                recommended = parsePlaylists(obj.optJSONArray("recommended"), provider),
                savedAt = obj.optLong("savedAt", 0L),
            )
        }.getOrNull()
    }

    fun writeHome(provider: String, snapshot: MediaHomeSnapshot) {
        val obj = JSONObject()
            .put("savedAt", snapshot.savedAt)
            .put("accounts", encodeAccounts(snapshot.accounts))
            .put("playlists", encodePlaylists(snapshot.playlists))
            .put("recommended", encodePlaylists(snapshot.recommended))
        prefs.edit().putString(homeKey(provider), obj.toString()).apply()
    }

    fun readTracks(provider: String, playlistId: String): MediaTracksSnapshot? {
        val raw = prefs.getString(tracksKey(provider, playlistId), null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            MediaTracksSnapshot(
                tracks = parseTracks(obj.optJSONArray("tracks"), provider),
                savedAt = obj.optLong("savedAt", 0L),
            )
        }.getOrNull()
    }

    fun writeTracks(provider: String, playlistId: String, snapshot: MediaTracksSnapshot) {
        val obj = JSONObject()
            .put("savedAt", snapshot.savedAt)
            .put("tracks", encodeTracks(snapshot.tracks))
        val editor = prefs.edit().putString(tracksKey(provider, playlistId), obj.toString())
        pruneTrackEntries(editor, keepKey = tracksKey(provider, playlistId))
        editor.apply()
    }

    fun clearProvider(provider: String) {
        val editor = prefs.edit()
        val prefix = "tracks:$provider:"
        prefs.all.keys.forEach { key ->
            if (key == homeKey(provider) || key.startsWith(prefix)) editor.remove(key)
        }
        editor.apply()
    }

    private fun pruneTrackEntries(editor: android.content.SharedPreferences.Editor, keepKey: String) {
        val entries = prefs.all.entries
            .filter { it.key.startsWith("tracks:") && it.key != keepKey && it.value is String }
            .map { it.key to runCatching { JSONObject(it.value as String).optLong("savedAt", 0L) }.getOrDefault(0L) }
            .sortedBy { it.second }
        val overflow = entries.size - (MAX_TRACK_ENTRIES - 1)
        if (overflow > 0) entries.take(overflow).forEach { editor.remove(it.first) }
    }

    private fun homeKey(provider: String) = "home:$provider"
    private fun tracksKey(provider: String, playlistId: String) = "tracks:$provider:$playlistId"

    private fun encodeAccounts(list: List<MediaAccount>): JSONArray {
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(
                JSONObject()
                    .put("provider", a.provider)
                    .put("label", a.label)
                    .put("loggedIn", a.loggedIn)
                    .put("uid", a.uid)
                    .put("nickname", a.nickname)
                    .put("avatarUrl", a.avatarUrl),
            )
        }
        return arr
    }

    private fun encodePlaylists(list: List<MediaPlaylist>): JSONArray {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("provider", p.provider)
                    .put("name", p.name)
                    .put("coverUrl", p.coverUrl)
                    .put("trackCount", p.trackCount)
                    .put("creator", p.creator),
            )
        }
        return arr
    }

    private fun encodeTracks(list: List<MediaTrack>): JSONArray {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("provider", t.provider)
                    .put("source", t.source)
                    .put("title", t.title)
                    .put("artist", t.artist)
                    .put("album", t.album)
                    .put("coverUrl", t.coverUrl)
                    .put("duration", t.duration)
                    .put("info", t.info),
            )
        }
        return arr
    }

    private fun parseAccounts(arr: JSONArray?): List<MediaAccount> {
        if (arr == null) return emptyList()
        val out = ArrayList<MediaAccount>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val provider = o.optString("provider", "").trim()
            if (provider.isEmpty()) continue
            out.add(
                MediaAccount(
                    provider = provider,
                    label = o.optString("label", ""),
                    loggedIn = o.optBoolean("loggedIn", false),
                    uid = o.optString("uid", ""),
                    nickname = o.optString("nickname", ""),
                    avatarUrl = o.optString("avatarUrl", ""),
                ),
            )
        }
        return out
    }

    private fun parsePlaylists(arr: JSONArray?, fallbackProvider: String): List<MediaPlaylist> {
        if (arr == null) return emptyList()
        val out = ArrayList<MediaPlaylist>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "").trim()
            if (id.isEmpty()) continue
            out.add(
                MediaPlaylist(
                    id = id,
                    provider = o.optString("provider", "").ifEmpty { fallbackProvider },
                    name = o.optString("name", ""),
                    coverUrl = o.optString("coverUrl", ""),
                    trackCount = o.optInt("trackCount", 0),
                    creator = o.optString("creator", ""),
                ),
            )
        }
        return out
    }

    private fun parseTracks(arr: JSONArray?, fallbackProvider: String): List<MediaTrack> {
        if (arr == null) return emptyList()
        val out = ArrayList<MediaTrack>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "").trim()
            val source = o.optString("source", "").trim().lowercase()
            if (id.isEmpty() || source.isEmpty()) continue
            out.add(
                MediaTrack(
                    id = id,
                    provider = o.optString("provider", "").ifEmpty { fallbackProvider },
                    source = source,
                    title = o.optString("title", "").ifEmpty { id },
                    artist = o.optString("artist", ""),
                    album = o.optString("album", ""),
                    coverUrl = o.optString("coverUrl", ""),
                    duration = o.optInt("duration", 0),
                    info = o.optJSONObject("info") ?: JSONObject(),
                ),
            )
        }
        return out
    }

    private companion object {
        const val PREFS_NAME = "music_home_cache_v1"
        const val MAX_TRACK_ENTRIES = 32
    }
}

