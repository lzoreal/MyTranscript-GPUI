package com.myt.cover.feature.musichome

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.myt.cover.data.RadioLyricLine
import com.myt.cover.data.RadioLyricsRules
import com.myt.cover.plugin.MusicAccount
import com.myt.cover.plugin.MusicPlaylist
import com.myt.cover.plugin.MusicQr
import com.myt.cover.plugin.MusicTrack
import com.myt.cover.plugin.PluginMusicHome
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Android 原生音乐首页状态机：账号扫码登录（网易云 / QQ）、歌单、原生搜索、
 * 落雪取链播放与歌词。登录和列表请求在线程池执行，UI 只读可观察状态。
 */
class MusicHomeController(
    private val scope: CoroutineScope,
    private val onPlayTrack: (MusicTrack, String) -> String,
    private val onToast: (String) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val contextProvider: () -> Context,
) {
    var available by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var provider by mutableStateOf("netease")
        private set
    var loadingHome by mutableStateOf(false)
        private set
    var accounts by mutableStateOf<List<MusicAccount>>(emptyList())
        private set
    var accountError by mutableStateOf<String?>(null)
        private set

    var qr by mutableStateOf<MusicQr?>(null)
        private set
    var qrBitmap by mutableStateOf<ImageBitmap?>(null)
        private set
    var qrLoading by mutableStateOf(false)
        private set
    var qrStatus by mutableStateOf("")
        private set
    var qrError by mutableStateOf<String?>(null)
        private set

    var recommended by mutableStateOf<List<MusicPlaylist>>(emptyList())
        private set
    var recommendedLoading by mutableStateOf(false)
        private set
    var recommendedError by mutableStateOf<String?>(null)
        private set

    var playlists by mutableStateOf<List<MusicPlaylist>>(emptyList())
        private set
    var playlistsLoading by mutableStateOf(false)
        private set
    var playlistsError by mutableStateOf<String?>(null)
        private set
    var activePlaylist by mutableStateOf<MusicPlaylist?>(null)
        private set
    var tracks by mutableStateOf<List<MusicTrack>>(emptyList())
        private set
    var tracksLoading by mutableStateOf(false)
        private set
    var tracksError by mutableStateOf<String?>(null)
        private set

    var query by mutableStateOf("")
        private set
    var searchResults by mutableStateOf<List<MusicTrack>>(emptyList())
        private set
    var searchLoading by mutableStateOf(false)
        private set
    var searchError by mutableStateOf<String?>(null)
        private set

    var playingId by mutableStateOf<String?>(null)
        private set
    var playError by mutableStateOf<String?>(null)
        private set

    var lyrics by mutableStateOf<List<RadioLyricLine>>(emptyList())
        private set
    var lyricsEpisodeId by mutableStateOf<String?>(null)
        private set
    var lyricsLoading by mutableStateOf(false)
        private set
    var lyricsError by mutableStateOf<String?>(null)
        private set

    private var homeGen = 0
    private var qrGen = 0
    private var qrAutoRefresh = 0
    private var tracksGen = 0
    private var searchGen = 0
    private var lyricsGen = 0
    private var pollJob: Job? = null

    fun onPluginRevisionChanged() {
        val was = available
        val now = PluginMusicHome.available()
        available = now
        if (now && (!was || !loaded)) {
            loaded = false
            ensureHome()
        }
    }

    fun ensureHome() {
        if (!PluginMusicHome.available()) {
            available = false
            loaded = true
            return
        }
        available = true
        if (loaded) return
        loaded = true
        refreshHome()
    }

    fun refreshHome() {
        if (!PluginMusicHome.available()) return
        val gen = ++homeGen
        val activeProvider = provider
        loadingHome = true
        accountError = null
        recommendedLoading = true
        recommendedError = null
        playlistsLoading = true
        playlistsError = null
        scope.launch {
            val res = withContext(io) {
                runCatching {
                    val ctx = contextProvider()
                    val accs = PluginMusicHome.accounts(ctx)
                    val logged = accs.any { it.provider == activeProvider && it.loggedIn }
                    val lists = if (logged) runCatching { PluginMusicHome.playlists(ctx, activeProvider) } else null
                    val rec = runCatching { PluginMusicHome.recommended(ctx, activeProvider) }
                    HomeResult(accs, lists, rec)
                }
            }
            if (gen != homeGen) return@launch
            loadingHome = false
            recommendedLoading = false
            playlistsLoading = false
            res.onSuccess { home ->
                accounts = home.accounts
                accountError = null
                home.playlists?.onSuccess { list ->
                    playlists = list
                    playlistsError = null
                }?.onFailure {
                    playlists = emptyList()
                    playlistsError = msg(it)
                } ?: run {
                    playlists = emptyList()
                    playlistsError = null
                }
                home.recommended.onSuccess { list ->
                    recommended = list
                    recommendedError = null
                }.onFailure {
                    recommended = emptyList()
                    recommendedError = msg(it)
                }
            }.onFailure {
                accountError = msg(it)
                recommended = emptyList()
                recommendedError = msg(it)
                playlists = emptyList()
            }
        }
    }

    private data class HomeResult(
        val accounts: List<MusicAccount>,
        val playlists: Result<List<MusicPlaylist>>?,
        val recommended: Result<List<MusicPlaylist>>,
    )

    fun selectProvider(next: String) {
        if (next == provider) return
        provider = next
        cancelLogin()
        recommended = emptyList()
        recommendedError = null
        playlists = emptyList()
        playlistsError = null
        activePlaylist = null
        tracks = emptyList()
        tracksError = null
        searchResults = emptyList()
        searchError = null
        refreshHome()
    }

    fun startLogin() {
        if (!PluginMusicHome.available()) {
            onToast("请先安装并启用音乐首页插件")
            return
        }
        // 已有二维码或正在取码时不重复发起：并发请求返回顺序错乱会让旧 key 覆盖当前二维码 key。
        if (qrLoading || qr != null) return
        val gen = ++qrGen
        qrAutoRefresh = 0
        fetchLoginQr(gen, "正在获取二维码…")
    }

    private fun fetchLoginQr(gen: Int, status: String) {
        qr = null
        qrBitmap = null
        qrError = null
        qrLoading = true
        qrStatus = status
        scope.launch {
            val res = withContext(io) {
                runCatching {
                    val ctx = contextProvider()
                    val q = PluginMusicHome.loginQr(ctx, provider)
                    q to decodeQr(ctx, q)
                }
            }
            if (gen != qrGen) return@launch
            qrLoading = false
            res.onSuccess { (q, bitmap) ->
                if (gen != qrGen) return@onSuccess
                qr = q
                qrBitmap = bitmap
                qrStatus = q.tip.ifEmpty { "请使用对应 App 扫码登录" }
                pollLogin(gen, q.key)
            }.onFailure { e ->
                if (gen != qrGen) return@onFailure
                qrError = msg(e)
                qrStatus = ""
            }
        }
    }

    private fun pollLogin(gen: Int, key: String) {
        pollJob?.cancel()
        pollJob = scope.launch {
            var hostFailures = 0
            repeat(80) {
                delay(2200)
                if (gen != qrGen || qr == null) return@launch
                val res = withContext(io) {
                    runCatching { PluginMusicHome.loginPoll(contextProvider(), provider, key) }
                }
                if (gen != qrGen || qr == null) return@launch
                res.onSuccess { poll ->
                    hostFailures = 0
                    when (poll.state) {
                        "waiting" -> qrStatus = "等待扫码…"
                        "scanned" -> qrStatus = poll.message.ifEmpty { "已扫码，请在手机上确认" }
                        "retry" -> qrStatus = poll.message.ifEmpty { "网络波动，正在重试…" }
                        "stale" -> return@launch
                        "expired" -> {
                            if (qrAutoRefresh < MAX_QR_AUTO_REFRESH) {
                                qrAutoRefresh += 1
                                fetchLoginQr(gen, "二维码已过期，正在刷新…")
                            } else {
                                failLogin("二维码已失效，请重新获取")
                            }
                            return@launch
                        }
                        "error" -> {
                            failLogin(poll.message.ifEmpty { "登录失败" })
                            return@launch
                        }
                        "success" -> {
                            qrAutoRefresh = 0
                            qr = null
                            qrBitmap = null
                            qrStatus = ""
                            qrError = null
                            refreshHome()
                            return@launch
                        }
                    }
                }.onFailure { e ->
                    hostFailures += 1
                    if (hostFailures >= 3) {
                        failLogin(msg(e))
                        return@launch
                    }
                    qrStatus = "网络波动，正在重试…"
                }
            }
            if (gen == qrGen && qr != null) {
                failLogin("二维码已失效，请重新获取")
            }
        }
    }

    private companion object {
        const val MAX_QR_AUTO_REFRESH = 3
    }

    /** 结束本次扫码并把错误显示在页面上；不能只写 qrError 保留旧二维码，否则错误会被二维码分支挡住。 */
    private fun failLogin(message: String) {
        qr = null
        qrBitmap = null
        qrLoading = false
        qrStatus = ""
        qrError = message
    }

    fun cancelLogin() {
        qrGen += 1
        qrAutoRefresh = 0
        pollJob?.cancel()
        pollJob = null
        qr = null
        qrBitmap = null
        qrLoading = false
        qrStatus = ""
        qrError = null
    }

    fun logout() {
        if (!PluginMusicHome.available()) return
        cancelLogin()
        scope.launch {
            val res = withContext(io) {
                runCatching { PluginMusicHome.logout(contextProvider(), provider) }
            }
            res.onSuccess {
                recommended = emptyList()
                playlists = emptyList()
                activePlaylist = null
                tracks = emptyList()
                searchResults = emptyList()
                refreshHome()
            }.onFailure { onToast(msg(it)) }
        }
    }

    fun openPlaylist(playlist: MusicPlaylist) {
        val gen = ++tracksGen
        activePlaylist = playlist
        tracks = emptyList()
        tracksError = null
        tracksLoading = true
        scope.launch {
            val res = withContext(io) {
                runCatching {
                    PluginMusicHome.playlistTracks(contextProvider(), playlist.provider, playlist.id)
                }
            }
            if (gen != tracksGen) return@launch
            tracksLoading = false
            res.onSuccess { list ->
                tracks = list
                if (list.isEmpty()) tracksError = "歌单里没有可播放的歌曲"
            }.onFailure { tracksError = msg(it) }
        }
    }

    fun closePlaylist() {
        tracksGen += 1
        activePlaylist = null
        tracks = emptyList()
        tracksLoading = false
        tracksError = null
    }

    fun updateQuery(text: String) {
        query = text
    }

    fun search() {
        if (!PluginMusicHome.available()) return
        val q = query.trim()
        val gen = ++searchGen
        searchError = null
        if (q.isEmpty()) {
            searchResults = emptyList()
            searchLoading = false
            return
        }
        searchLoading = true
        searchResults = emptyList()
        scope.launch {
            val res = withContext(io) {
                runCatching { PluginMusicHome.search(contextProvider(), provider, q) }
            }
            if (gen != searchGen) return@launch
            searchLoading = false
            res.onSuccess { searchResults = it }.onFailure { searchError = msg(it) }
        }
    }

    fun playTrack(track: MusicTrack) {
        if (playingId == track.id) return
        playingId = track.id
        playError = null
        scope.launch {
            val res = withContext(io) {
                runCatching {
                    val ctx = contextProvider()
                    val url = PluginMusicHome.resolveStream(ctx, track)
                    track to url
                }
            }
            playingId = null
            res.onSuccess { (t, url) ->
                val epId = onPlayTrack(t, url)
                loadLyrics(t, epId)
            }.onFailure {
                playError = msg(it)
                onToast(msg(it))
            }
        }
    }

    private fun loadLyrics(track: MusicTrack, episodeId: String) {
        val gen = ++lyricsGen
        lyrics = emptyList()
        lyricsEpisodeId = episodeId
        lyricsLoading = true
        lyricsError = null
        scope.launch {
            val res = withContext(io) {
                runCatching { PluginMusicHome.lyrics(contextProvider(), track) }
            }
            if (gen != lyricsGen) return@launch
            lyricsLoading = false
            res.onSuccess { raw ->
                val lines = if (raw.isBlank()) emptyList() else RadioLyricsRules.parseLrc(raw)
                lyrics = lines
                if (lines.isEmpty()) lyricsError = "暂无歌词"
            }.onFailure { lyricsError = msg(it) }
        }
    }

    private fun decodeQr(context: Context, qr: MusicQr): ImageBitmap? {
        val bytes: ByteArray? = when {
            qr.imageData.startsWith("data:") -> {
                val idx = qr.imageData.indexOf(";base64,")
                if (idx < 0) null else Base64.decode(qr.imageData.substring(idx + 8), Base64.DEFAULT)
            }
            qr.imageUrl.startsWith("https://") -> downloadBytes(qr.imageUrl)
            else -> null
        }
        if (bytes == null) return null
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
    }

    private fun downloadBytes(url: String): ByteArray? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.instanceFollowRedirects = true
        try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 1024 * 1024) return null
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun msg(t: Throwable): String = t.message?.takeIf { it.isNotBlank() } ?: "请求失败"
}
