package com.myt.cover.plugin

import android.content.Context
import android.util.Log
import com.myt.cover.feature.media.*
import org.json.JSONArray
import org.json.JSONObject

/**
 * 音乐首页插件（music-home）与落雪音源（lxCompat）的媒体提供者适配器。
 * 插件协议与内置脚本细节只存在于本适配器内；宿主通过 MediaProvider 契约访问媒体能力。
 */
object PluginMusicProvider : MediaProvider {
    override val id: String = "music-home"

    override val revision: Int
        get() = revisionCounter

    @Volatile
    var pluginId: String? = null
        private set

    @Volatile
    private var lxIds: List<String> = emptyList()

    // 便于宿主观察提供者修订号变化。
    @Volatile
    private var revisionCounter: Int = 0

    override fun available(): Boolean = pluginId != null

    /**
     * 首次启动自动装上内置音乐首页插件并完成授权：二维码登录入口不依赖用户先找到设置页里的安装按钮。
     * 已安装（无论是否被用户停用）时保持原状，不覆盖用户的启停选择。
     */
    override fun ensureInstalled(context: Context) {
        val client = PluginHostClient.shared(context)
        val list = callValue(client, "list") as? JSONArray ?: return
        var exists = false
        var hasLx = false
        for (i in 0 until list.length()) {
            val obj = list.optJSONObject(i) ?: continue
            if (hasProvides(obj, "media.home")) exists = true
            if (obj.optBoolean("lxCompat") == true) hasLx = true
        }
        // 每次启动都调用：原生侧按脚本内容判断是否需要随 APK 升级，并保留已安装插件的
        // 启停状态、权限与登录数据；仅首次安装才自动启用。
        val res = client.call(
            "installBuiltin",
            JSONObject().put("key", "music-home"),
            30_000,
        )
        if (res.optBoolean("ok") && !exists) {
            val summary = res.optJSONObject("value")
            val id = summary?.optString("id")?.trim()?.ifEmpty { "music-home" } ?: "music-home"
            val permissions = summary?.optJSONArray("permissions") ?: JSONArray()
            client.call("enable", JSONObject().put("id", id).put("permissions", permissions))
        }
        // 测试期随包内置洛雪脚本：已有任意洛雪音源时保留用户现有安装，不强行覆盖或重新启用。
        if (!hasLx) {
            val lx = client.call(
                "installBuiltin",
                JSONObject().put("key", "lx-music-source"),
                30_000,
            )
            if (lx.optBoolean("ok")) {
                val summary = lx.optJSONObject("value")
                val id = summary?.optString("id")?.trim().orEmpty()
                if (id.isNotEmpty()) {
                    val permissions = summary?.optJSONArray("permissions") ?: JSONArray()
                    client.call("enable", JSONObject().put("id", id).put("permissions", permissions))
                }
            }
        }
    }

    override fun refresh(context: Context) {
        val client = PluginHostClient.shared(context)
        val list = callValue(client, "list") as? JSONArray ?: return
        var home: String? = null
        val lx = ArrayList<String>()
        for (i in 0 until list.length()) {
            val obj = list.optJSONObject(i) ?: continue
            if (!obj.optBoolean("enabled")) continue
            val id = obj.optString("id").trim()
            if (id.isEmpty()) continue
            val granted = obj.optJSONArray("grantedPermissions")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            } ?: emptyList()
            if (!granted.contains("audio.music")) continue
            if (hasProvides(obj, "media.home")) home = id
            if (obj.optBoolean("lxCompat")) lx.add(id)
        }
        pluginId = home
        lxIds = lx
        revisionCounter += 1
    }

    override fun accounts(context: Context): List<MediaAccount> {
        val v = invoke(context, "media.home.accounts", JSONObject()) as? JSONObject ?: return emptyList()
        return parseAccounts(v)
    }

    override fun loginQr(context: Context, provider: String): MediaQr {
        val v = invoke(context, "media.home.loginQr", JSONObject().put("provider", provider)) as? JSONObject
            ?: error("二维码获取失败")
        return MediaQr(
            provider = str(v, "provider"),
            imageUrl = str(v, "imageUrl"),
            imageData = str(v, "imageData"),
            tip = str(v, "tip"),
            key = str(v, "key"),
        )
    }

    override fun loginPoll(context: Context, provider: String, key: String): MediaPoll {
        val params = JSONObject().put("provider", provider)
        if (key.isNotBlank()) params.put("key", key)
        // 扫码确认后的换凭据是一条 check_sig → login_jump → authorize → QQLogin 链路，
        // 比普通轮询慢，给足插件执行上限（宿主内部为 20 秒）再多留一点桥接余量。
        val v = invoke(context, "media.home.loginPoll", params, 25_000) as? JSONObject
            ?: return MediaPoll("error", "登录状态查询失败")
        return MediaPoll(str(v, "state"), str(v, "message"))
    }

    override fun logout(context: Context, provider: String) {
        invoke(context, "media.home.logout", JSONObject().put("provider", provider))
    }

    override fun playlists(context: Context, provider: String): List<MediaPlaylist> {
        val v = invoke(context, "media.home.playlists", JSONObject().put("provider", provider)) as? JSONObject
            ?: return emptyList()
        return parsePlaylists(v, provider)
    }

    override fun recommended(context: Context, provider: String): List<MediaPlaylist> {
        val v = invoke(context, "media.home.recommended", JSONObject().put("provider", provider)) as? JSONObject
            ?: return emptyList()
        return parsePlaylists(v, provider)
    }

    private fun parsePlaylists(v: JSONObject, provider: String): List<MediaPlaylist> {
        val items = v.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<MediaPlaylist>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val id = str(item, "id")
            if (id.isEmpty()) continue
            out.add(
                MediaPlaylist(
                    id = id,
                    provider = str(item, "provider").ifEmpty { provider },
                    name = str(item, "name"),
                    coverUrl = first(item, "coverUrl", "cover"),
                    trackCount = item.optInt("trackCount", item.optInt("track_count", 0)),
                    creator = str(item, "creator"),
                ),
            )
        }
        return out
    }

    override fun playlistTracks(context: Context, provider: String, id: String): List<MediaTrack> {
        // QQ 部分公开/算法歌单要走 musicu 分页，单页可能 8~13 秒，给足 30 秒桥接上限。
        val v = invoke(
            context,
            "media.home.playlistTracks",
            JSONObject().put("provider", provider).put("id", id),
            30_000,
        ) as? JSONObject ?: return emptyList()
        return parseTracks(v, provider)
    }

    override fun search(context: Context, provider: String, query: String): List<MediaTrack> {
        val v = invoke(
            context,
            "media.home.search",
            JSONObject().put("provider", provider).put("query", query),
        ) as? JSONObject ?: return emptyList()
        return parseTracks(v, provider)
    }

    /** 全局搜索：由插件并行检索歌曲（网易云、QQ 音乐、免费音频）以及歌手与专辑。 */
    override fun searchAll(context: Context, query: String): MediaSearchAll {
        val v = invoke(
            context,
            "media.home.search",
            JSONObject().put("provider", "all").put("query", query),
            30_000,
        ) as? JSONObject ?: return MediaSearchAll(emptyList(), emptyList(), emptyList())
        return MediaSearchAll(
            tracks = parseTracks(v, "all"),
            artists = parseArtists(v),
            albums = parseAlbums(v),
        )
    }

    /** 跨来源搜索结果的唯一键（provider 前缀避免不同平台 id 冲突）。 */
    override fun searchKey(track: MediaTrack): String = "${track.provider}:${track.id}"

    override fun artistKey(artist: MediaArtist): String = "${artist.provider}:${artist.id}"

    override fun albumKey(album: MediaAlbum): String = "${album.provider}:${album.id}"

    override fun artistTracks(context: Context, provider: String, id: String): List<MediaTrack> {
        val v = invoke(
            context,
            "media.home.artistTracks",
            JSONObject().put("provider", provider).put("id", id),
            25_000,
        ) as? JSONObject ?: return emptyList()
        return parseTracks(v, provider)
    }

    override fun albumTracks(context: Context, provider: String, id: String): List<MediaTrack> {
        val v = invoke(
            context,
            "media.home.albumTracks",
            JSONObject().put("provider", provider).put("id", id),
            25_000,
        ) as? JSONObject ?: return emptyList()
        return parseTracks(v, provider)
    }

    override fun lyrics(context: Context, track: MediaTrack): String {
        val v = invoke(
            context,
            "media.home.lyrics",
            JSONObject().put("provider", track.provider).put("track", track.payload()),
        ) as? JSONObject ?: return ""
        return first(v, "lyrics", "lrc")
    }

    /** 依次尝试已启用的落雪音源取播放直链；归档免费音频由音乐首页插件自身直出。 */
    override fun resolveStream(context: Context, track: MediaTrack): String {
        val client = PluginHostClient.shared(context)
        if (track.source == "archive" || track.provider == "archive") {
            val id = pluginId ?: error("音乐首页插件未启用")
            val args = JSONObject()
                .put("id", id)
                .put("method", "sources.getStream")
                .put("params", JSONObject().put("track", track.payload()).put("quality", "standard"))
            val res = client.call("invoke", args, 20_000)
            if (!res.optBoolean("ok")) error(res.optString("error", "音源没有返回可播放地址"))
            val value = res.opt("value") as? JSONObject ?: error("音源没有返回可播放地址")
            val url = first(value, "url", "streamUrl")
            if (url.startsWith("https://")) {
                Log.w("MTMusicDebug", "resolve $id archive ok track=${track.id}")
                return url
            }
            error(if (url.isNotEmpty()) "音源返回的播放地址必须使用 HTTPS" else "音源没有返回可播放地址")
        }
        if (lxIds.isEmpty()) refresh(context)
        val ids = lxIds
        if (ids.isEmpty()) error("没有启用的落雪音源插件")
        var last = "音源没有返回可播放地址"
        val params = JSONObject()
            .put("track", track.payload())
            .put("quality", "standard")
        for (id in ids) {
            val args = JSONObject()
                .put("id", id)
                .put("method", "sources.getStream")
                .put("params", params)
            // 洛雪脚本内部已按优先级逐个尝试多个 upstream（并带健康冷却），这里不做整轮重试：
            // 慢网下一轮解析可能已跑十几秒，再重试一次会让切歌等待翻倍；失败直接交给上层提示/换曲。
            val startedAt = System.currentTimeMillis()
            val res = client.call("invoke", args, 20_000)
            if (res.optBoolean("ok")) {
                val value = res.opt("value") as? JSONObject ?: break
                val url = first(value, "url", "streamUrl")
                if (url.startsWith("https://")) {
                    Log.w("MTMusicDebug", "resolve $id ok elapsed=${System.currentTimeMillis() - startedAt}ms track=${track.id}")
                    return url
                }
                if (url.isNotEmpty()) last = "音源返回的播放地址必须使用 HTTPS"
                break
            }
            last = res.optString("error", last)
            Log.w("MTMusicDebug", "resolve $id elapsed=${System.currentTimeMillis() - startedAt}ms err=$last")
        }
        error(last)
    }

    private fun invoke(context: Context, method: String, params: JSONObject, timeoutMs: Long = 15_000): Any? {
        val id = pluginId ?: error("音乐首页插件未启用")
        val args = JSONObject().put("id", id).put("method", method).put("params", params)
        return callValue(PluginHostClient.shared(context), "invoke", args, timeoutMs)
            ?: error("插件返回为空")
    }

    private fun callValue(
        client: PluginHostClient,
        method: String,
        args: JSONObject = JSONObject(),
        timeoutMs: Long = 15_000,
    ): Any? {
        val res = client.call(method, args, timeoutMs)
        if (!res.optBoolean("ok")) error(res.optString("error", "插件调用失败"))
        return res.opt("value")
    }

    private fun parseAccounts(v: JSONObject): List<MediaAccount> {
        val items = v.optJSONArray("accounts") ?: return emptyList()
        val out = ArrayList<MediaAccount>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val provider = str(item, "provider")
            if (provider.isEmpty()) continue
            out.add(
                MediaAccount(
                    provider = provider,
                    label = str(item, "label").ifEmpty {
                        when (provider) {
                            "netease" -> "网易云音乐"
                            "qq" -> "QQ 音乐"
                            else -> provider
                        }
                    },
                    loggedIn = item.optBoolean("loggedIn", false),
                    uid = str(item, "uid"),
                    nickname = str(item, "nickname"),
                    avatarUrl = str(item, "avatarUrl"),
                ),
            )
        }
        return out
    }

    private fun parseArtists(v: JSONObject): List<MediaArtist> {
        val items = v.optJSONArray("artists") ?: return emptyList()
        val out = ArrayList<MediaArtist>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val id = str(item, "id")
            val name = first(item, "name", "title")
            if (id.isEmpty() || name.isEmpty()) continue
            val provider = str(item, "provider").ifEmpty { "netease" }
            out.add(
                MediaArtist(
                    id = id,
                    provider = provider,
                    name = name,
                    coverUrl = first(item, "coverUrl", "cover", "picUrl"),
                    alias = first(item, "alias", "alia"),
                    trackCount = item.optInt("trackCount", item.optInt("musicSize", 0)),
                    albumCount = item.optInt("albumCount", item.optInt("albumSize", 0)),
                ),
            )
        }
        return out
    }

    private fun parseAlbums(v: JSONObject): List<MediaAlbum> {
        val items = v.optJSONArray("albums") ?: return emptyList()
        val out = ArrayList<MediaAlbum>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val id = str(item, "id")
            val name = first(item, "name", "title")
            if (id.isEmpty() || name.isEmpty()) continue
            val provider = str(item, "provider").ifEmpty { "netease" }
            out.add(
                MediaAlbum(
                    id = id,
                    provider = provider,
                    name = name,
                    coverUrl = first(item, "coverUrl", "cover", "picUrl"),
                    artist = first(item, "artist", "singer"),
                    artistId = str(item, "artistId"),
                    trackCount = item.optInt("trackCount", item.optInt("size", 0)),
                    publishYear = item.optInt("publishYear", 0),
                ),
            )
        }
        return out
    }

    private fun parseTracks(v: JSONObject, provider: String): List<MediaTrack> {
        val items = v.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<MediaTrack>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val id = str(item, "id")
            if (id.isEmpty()) continue
            val source = str(item, "source").lowercase()
            if (source.isEmpty()) continue
            out.add(
                MediaTrack(
                    id = id,
                    provider = str(item, "provider").ifEmpty { provider },
                    source = source,
                    title = first(item, "title", "name").ifEmpty { id },
                    artist = first(item, "artist", "singer"),
                    album = str(item, "album"),
                    coverUrl = first(item, "coverUrl", "cover"),
                    duration = item.optInt("duration", item.optInt("durationSeconds", 0)),
                    info = item.optJSONObject("info") ?: JSONObject(),
                ),
            )
        }
        return out
    }

    private fun hasProvides(obj: JSONObject, role: String): Boolean {
        val arr = obj.optJSONArray("provides") ?: return false
        for (i in 0 until arr.length()) {
            if (arr.optString(i) == role) return true
        }
        return false
    }

    private fun str(obj: JSONObject, key: String): String {
        if (obj.isNull(key)) return ""
        return obj.optString(key, "").trim()
    }

    private fun first(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = str(obj, k)
            if (v.isNotEmpty()) return v
        }
        return ""
    }
}

