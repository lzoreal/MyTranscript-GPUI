package com.myt.cover.feature.media

import android.content.Context
import org.json.JSONObject

/**
 * 宿主通用媒体域模型：账号、歌单、歌手、专辑、曲目与扫码登录状态。
 * 宿主只依赖这组模型与 [MediaProvider] 契约，不感知具体媒体插件协议或数据来源。
 */
data class MediaAccount(
    val provider: String,
    val label: String,
    val loggedIn: Boolean,
    val uid: String,
    val nickname: String,
    val avatarUrl: String,
)

data class MediaPlaylist(
    val id: String,
    val provider: String,
    val name: String,
    val coverUrl: String,
    val trackCount: Int,
    val creator: String,
)

data class MediaArtist(
    val id: String,
    val provider: String,
    val name: String,
    val coverUrl: String = "",
    val alias: String = "",
    val trackCount: Int = 0,
    val albumCount: Int = 0,
)

data class MediaAlbum(
    val id: String,
    val provider: String,
    val name: String,
    val coverUrl: String = "",
    val artist: String = "",
    val artistId: String = "",
    val trackCount: Int = 0,
    val publishYear: Int = 0,
)

data class MediaSearchAll(
    val tracks: List<MediaTrack>,
    val artists: List<MediaArtist>,
    val albums: List<MediaAlbum>,
)

data class MediaTrack(
    val id: String,
    val provider: String,
    val source: String,
    val title: String,
    val artist: String,
    val album: String,
    val coverUrl: String,
    val duration: Int,
    val info: JSONObject,
) {
    fun payload(): JSONObject = JSONObject()
        .put("id", id)
        .put("provider", provider)
        .put("source", source)
        .put("info", info)
        .put("title", title)
        .put("artist", artist)
        .put("album", album)
        .put("coverUrl", coverUrl)
        .put("duration", duration)
}

data class MediaQr(
    val provider: String,
    val imageUrl: String,
    val imageData: String,
    val tip: String,
    val key: String = "",
)

data class MediaPoll(
    val state: String,
    val message: String,
)

/**
 * 媒体提供者契约。宿主页面、播放流程与缓存只通过该接口访问媒体能力；
 * 具体实现（例如插件适配器）由应用组合根注册，可按需替换。
 */
interface MediaProvider {
    val id: String
    val revision: Int

    fun available(): Boolean
    fun ensureInstalled(context: Context)
    fun refresh(context: Context)

    fun accounts(context: Context): List<MediaAccount>
    fun loginQr(context: Context, provider: String): MediaQr
    fun loginPoll(context: Context, provider: String, key: String = ""): MediaPoll
    fun logout(context: Context, provider: String)

    fun playlists(context: Context, provider: String): List<MediaPlaylist>
    fun recommended(context: Context, provider: String): List<MediaPlaylist>
    fun playlistTracks(context: Context, provider: String, id: String): List<MediaTrack>

    fun search(context: Context, provider: String, query: String): List<MediaTrack>
    fun searchAll(context: Context, query: String): MediaSearchAll
    fun artistTracks(context: Context, provider: String, id: String): List<MediaTrack>
    fun albumTracks(context: Context, provider: String, id: String): List<MediaTrack>

    fun lyrics(context: Context, track: MediaTrack): String
    fun resolveStream(context: Context, track: MediaTrack): String

    fun searchKey(track: MediaTrack): String = "${track.provider}:${track.id}"
    fun artistKey(artist: MediaArtist): String = "${artist.provider}:${artist.id}"
    fun albumKey(album: MediaAlbum): String = "${album.provider}:${album.id}"
}

/** 无提供者时的空实现：不可用、返回空结果，宿主无需判空。 */
object UnavailableMediaProvider : MediaProvider {
    override val id: String = "none"
    override val revision: Int = 0
    override fun available(): Boolean = false
    override fun ensureInstalled(context: Context) = Unit
    override fun refresh(context: Context) = Unit
    override fun accounts(context: Context): List<MediaAccount> = emptyList()
    override fun loginQr(context: Context, provider: String): MediaQr = error("媒体提供者未安装")
    override fun loginPoll(context: Context, provider: String, key: String): MediaPoll =
        MediaPoll("error", "媒体提供者未安装")
    override fun logout(context: Context, provider: String) = Unit
    override fun playlists(context: Context, provider: String): List<MediaPlaylist> = emptyList()
    override fun recommended(context: Context, provider: String): List<MediaPlaylist> = emptyList()
    override fun playlistTracks(context: Context, provider: String, id: String): List<MediaTrack> = emptyList()
    override fun search(context: Context, provider: String, query: String): List<MediaTrack> = emptyList()
    override fun searchAll(context: Context, query: String): MediaSearchAll =
        MediaSearchAll(emptyList(), emptyList(), emptyList())
    override fun artistTracks(context: Context, provider: String, id: String): List<MediaTrack> = emptyList()
    override fun albumTracks(context: Context, provider: String, id: String): List<MediaTrack> = emptyList()
    override fun lyrics(context: Context, track: MediaTrack): String = ""
    override fun resolveStream(context: Context, track: MediaTrack): String = error("媒体提供者未安装")
}

/** 媒体提供者注册表：组合根负责安装，其余宿主代码只读取当前实现。 */
object MediaProviders {
    @Volatile
    private var active: MediaProvider = UnavailableMediaProvider

    fun install(provider: MediaProvider) {
        active = provider
    }

    fun current(): MediaProvider = active
}
