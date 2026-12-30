package com.myt.cover.feature.musichome

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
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

enum class MusicPlayMode(val label: String) {
    ORDER("顺序循环"),
    SHUFFLE("随机播放"),
    ONE("单曲循环");

    fun next(): MusicPlayMode = when (this) {
        ORDER -> SHUFFLE
        SHUFFLE -> ONE
        ONE -> ORDER
    }
}

/**
 * Android 原生音乐首页状态机：账号扫码登录（网易云 / QQ）、歌单、原生搜索、
 * 落雪取链播放、歌词与音乐播放队列（顺序循环 / 随机播放 / 单曲循环）。
 * 登录和列表请求在线程池执行；首页、歌单曲目与搜索做内存 + 磁盘缓存，UI 只读可观察状态。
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
    var searchActive by mutableStateOf(false)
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

    var queue by mutableStateOf<List<MusicTrack>>(emptyList())
        private set
    var queueIndex by mutableStateOf(-1)
        private set
    var currentTrackId by mutableStateOf<String?>(null)
        private set
    var currentEpisodeId by mutableStateOf<String?>(null)
        private set
    var playMode by mutableStateOf(MusicPlayMode.ORDER)
        private set

    var lyrics by mutableStateOf<List<RadioLyricLine>>(emptyList())
        private set
    var lyricsEpisodeId by mutableStateOf<String?>(null)
        private set
    var lyricsLoading by mutableStateOf(false)
        private set
    var lyricsError by mutableStateOf<String?>(null)
        private set

    private val prefs by lazy {
        contextProvider().applicationContext.getSharedPreferences("music_home_prefs", Context.MODE_PRIVATE)
    }
    private val cache by lazy { MusicHomeCache(contextProvider()) }
    private val homeSnapshots = HashMap<String, MusicHomeSnapshot>()
    private val trackSnapshots = HashMap<String, MusicTracksSnapshot>()
    private val searchSnapshots = HashMap<String, SearchSnapshot>()

    private var homeGen = 0
    private var qrGen = 0
    private var qrAutoRefresh = 0
    private var tracksGen = 0
    private var searchGen = 0
    private var lyricsGen = 0
    private var playSeq = 0
    private var pollJob: Job? = null
    private var pollSeq = 0
    private var hostForeground = true
    private var activeQrKey: String = ""
    private var shuffleOrder: List<Int> = emptyList()
    private var shuffleCursor = 0

    private data class HomeResult(
        val accounts: List<MusicAccount>,
        val playlists: Result<List<MusicPlaylist>>?,
        val recommended: Result<List<MusicPlaylist>>,
    )

    private data class SearchSnapshot(
        val results: List<MusicTrack>,
        val savedAt: Long,
    )

    init {
        playMode = runCatching {
            val saved = prefs.getString(KEY_PLAY_MODE, null)
            MusicPlayMode.entries.firstOrNull { it.name == saved } ?: MusicPlayMode.ORDER
        }.getOrDefault(MusicPlayMode.ORDER)
    }

    /**
     * 对齐 NeriPlayer 的 repeatOnLifecycle(STARTED)：App 退到后台（例如切到网易云 App 扫码/确认）时暂停轮询，
     * 回到前台立刻恢复。后台网络会被系统挂起，继续轮询会把插件宿主调用拖到 15 秒超时并丢掉 803。
     */
    fun onHostForeground() {
        hostForeground = true
        if (available && qr != null && activeQrKey.isNotEmpty()) {
            pollLogin(qrGen, activeQrKey)
        }
    }

    fun onHostBackground() {
        hostForeground = false
        pollSeq += 1
        pollJob?.cancel()
        pollJob = null
    }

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

    fun refreshHome(force: Boolean = false) {
        if (!PluginMusicHome.available()) return
        val gen = ++homeGen
        val activeProvider = provider
        val mem = homeSnapshots[activeProvider]
        if (mem != null) applyHomeSnapshot(mem)
        if (!force && mem != null && fresh(mem.savedAt, HOME_FRESH_MS)) {
            loadingHome = false
            recommendedLoading = false
            playlistsLoading = false
            return
        }
        if (force) {
            homeSnapshots.remove(activeProvider)
        }
        loadingHome = true
        recommendedLoading = mem == null
        playlistsLoading = mem == null
        accountError = null
        recommendedError = null
        playlistsError = null
        scope.launch {
            val disk = if (homeSnapshots[activeProvider] == null) {
                withContext(io) { runCatching { cache.readHome(activeProvider) }.getOrNull() }
            } else {
                null
            }
            if (gen != homeGen) return@launch
            if (disk != null && homeSnapshots[activeProvider] == null) {
                homeSnapshots[activeProvider] = disk
                applyHomeSnapshot(disk)
                if (!force && fresh(disk.savedAt, HOME_FRESH_MS)) {
                    loadingHome = false
                    recommendedLoading = false
                    playlistsLoading = false
                    return@launch
                }
            }
            if (homeSnapshots[activeProvider] == null) {
                recommendedLoading = true
                playlistsLoading = true
                accountError = null
                recommendedError = null
                playlistsError = null
            }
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
                val base = homeSnapshots[activeProvider]
                var nextPlaylists = base?.playlists ?: emptyList()
                var nextRecommended = base?.recommended ?: emptyList()
                if (home.playlists == null) {
                    nextPlaylists = emptyList()
                    playlistsError = null
                } else {
                    home.playlists.onSuccess { list ->
                        nextPlaylists = list
                        playlistsError = null
                    }.onFailure { e ->
                        playlistsError = if (nextPlaylists.isEmpty()) msg(e) else null
                    }
                }
                home.recommended.onSuccess { list ->
                    nextRecommended = list
                    recommendedError = null
                }.onFailure { e ->
                    recommendedError = if (nextRecommended.isEmpty()) msg(e) else null
                }
                playlists = nextPlaylists
                recommended = nextRecommended
                val snapshot = MusicHomeSnapshot(
                    accounts = home.accounts,
                    playlists = nextPlaylists,
                    recommended = nextRecommended,
                    savedAt = System.currentTimeMillis(),
                )
                homeSnapshots[activeProvider] = snapshot
                scope.launch(io) { runCatching { cache.writeHome(activeProvider, snapshot) } }
            }.onFailure { e ->
                accountError = msg(e)
                val base = homeSnapshots[activeProvider]
                if (base == null) {
                    recommended = emptyList()
                    recommendedError = msg(e)
                    playlists = emptyList()
                }
            }
        }
    }

    private fun applyHomeSnapshot(snapshot: MusicHomeSnapshot) {
        accounts = snapshot.accounts
        playlists = snapshot.playlists
        recommended = snapshot.recommended
        accountError = null
        playlistsError = null
        recommendedError = null
    }

    fun selectProvider(next: String) {
        if (next == provider) return
        provider = next
        cancelLogin()
        homeGen += 1
        tracksGen += 1
        searchGen += 1
        loadingHome = false
        accountError = null
        activePlaylist = null
        tracks = emptyList()
        tracksError = null
        tracksLoading = false
        searchActive = false
        searchResults = emptyList()
        searchError = null
        searchLoading = false
        playingId = null
        playError = null
        val cached = homeSnapshots[next]
        if (cached != null) {
            applyHomeSnapshot(cached)
        } else {
            accounts = emptyList()
            recommended = emptyList()
            recommendedError = null
            playlists = emptyList()
            playlistsError = null
        }
        recommendedLoading = true
        playlistsLoading = true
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
                activeQrKey = q.key
                Log.w("MTMusicDebug", "qr ready provider=$provider key=${q.key} tip=${q.tip}")
                qrStatus = q.tip.ifEmpty { "请使用对应 App 扫码登录" }
                if (hostForeground) pollLogin(gen, q.key)
            }.onFailure { e ->
                if (gen != qrGen) return@onFailure
                qrError = msg(e)
                qrStatus = ""
            }
        }
    }

    private fun pollLogin(gen: Int, key: String) {
        pollJob?.cancel()
        val token = ++pollSeq
        activeQrKey = key
        pollJob = scope.launch {
            var hostFailures = 0
            // 对齐 NeriPlayer：每 1 秒轮询一次；二维码本身约 2 分钟后过期，由 expired 分支自动换码。
            repeat(300) { iteration ->
                if (iteration > 0) delay(1000)
                if (token != pollSeq || !hostForeground || gen != qrGen || qr == null) return@launch
                val res = withContext(io) {
                    runCatching { PluginMusicHome.loginPoll(contextProvider(), provider, key) }
                }
                if (token != pollSeq || !hostForeground || gen != qrGen || qr == null) return@launch
                res.onSuccess { poll ->
                    hostFailures = 0
                    Log.w("MTMusicDebug", "poll provider=$provider key=${key.take(8)} state=${poll.state} message=${poll.message}")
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
                            activeQrKey = ""
                            qrStatus = ""
                            qrError = null
                            clearProviderCache(provider)
                            playlists = emptyList()
                            recommended = emptyList()
                            playlistsError = null
                            recommendedError = null
                            refreshHome(force = true)
                            return@launch
                        }
                    }
                }.onFailure { e ->
                    hostFailures += 1
                    Log.w("MTMusicDebug", "poll failed provider=$provider key=${key.take(8)} err=${e.message}", e)
                    if (hostFailures >= 8) {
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
        const val KEY_PLAY_MODE = "play_mode"
        const val HOME_FRESH_MS = 30 * 60 * 1000L
        const val TRACKS_FRESH_MS = 15 * 60 * 1000L
        const val SEARCH_FRESH_MS = 10 * 60 * 1000L
    }

    /** 结束本次扫码并把错误显示在页面上；不能只写 qrError 保留旧二维码，否则错误会被二维码分支挡住。 */
    private fun failLogin(message: String) {
        pollSeq += 1
        pollJob?.cancel()
        pollJob = null
        activeQrKey = ""
        qr = null
        qrBitmap = null
        qrLoading = false
        qrStatus = ""
        qrError = message
    }

    fun cancelLogin() {
        qrGen += 1
        qrAutoRefresh = 0
        pollSeq += 1
        pollJob?.cancel()
        pollJob = null
        activeQrKey = ""
        qr = null
        qrBitmap = null
        qrLoading = false
        qrStatus = ""
        qrError = null
    }

    fun logout() {
        if (!PluginMusicHome.available()) return
        cancelLogin()
        val activeProvider = provider
        scope.launch {
            val res = withContext(io) {
                runCatching { PluginMusicHome.logout(contextProvider(), activeProvider) }
            }
            res.onSuccess {
                clearProviderCache(activeProvider)
                recommended = emptyList()
                playlists = emptyList()
                activePlaylist = null
                tracks = emptyList()
                tracksError = null
                searchSnapshots.clear()
                searchResults = emptyList()
                searchError = null
                searchActive = false
                refreshHome(force = true)
            }.onFailure { onToast(msg(it)) }
        }
    }

    fun openPlaylist(playlist: MusicPlaylist) {
        val gen = ++tracksGen
        activePlaylist = playlist
        tracksError = null
        val key = trackKey(playlist.provider, playlist.id)
        val mem = trackSnapshots[key]
        if (mem != null) {
            tracks = mem.tracks
            tracksLoading = false
        } else {
            tracks = emptyList()
            tracksLoading = true
        }
        if (mem != null && mem.tracks.isNotEmpty() && fresh(mem.savedAt, TRACKS_FRESH_MS)) {
            return
        }
        scope.launch {
            val disk = if (mem == null) {
                withContext(io) {
                    runCatching { cache.readTracks(playlist.provider, playlist.id) }.getOrNull()
                }
            } else {
                null
            }
            if (gen != tracksGen) return@launch
            val cached = mem ?: disk
            if (mem == null && disk != null) {
                trackSnapshots[key] = disk
                tracks = disk.tracks
                tracksLoading = false
            }
            if (cached != null && cached.tracks.isNotEmpty() && fresh(cached.savedAt, TRACKS_FRESH_MS)) {
                tracksLoading = false
                return@launch
            }
            if (tracks.isEmpty()) tracksLoading = true
            val res = withContext(io) {
                runCatching {
                    PluginMusicHome.playlistTracks(contextProvider(), playlist.provider, playlist.id)
                }
            }
            if (gen != tracksGen) return@launch
            tracksLoading = false
            res.onSuccess { list ->
                tracks = list
                tracksError = if (list.isEmpty()) "歌单里没有可播放的歌曲" else null
                if (list.isNotEmpty()) {
                    val snapshot = MusicTracksSnapshot(list, System.currentTimeMillis())
                    trackSnapshots[key] = snapshot
                    scope.launch(io) {
                        runCatching { cache.writeTracks(playlist.provider, playlist.id, snapshot) }
                    }
                } else {
                    trackSnapshots.remove(key)
                }
            }.onFailure { e ->
                if (tracks.isEmpty()) tracksError = msg(e)
            }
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

    fun clearSearch() {
        searchGen += 1
        query = ""
        searchActive = false
        searchResults = emptyList()
        searchLoading = false
        searchError = null
    }

    fun search() {
        if (!PluginMusicHome.available()) return
        val q = query.trim()
        val gen = ++searchGen
        if (q.isEmpty()) {
            searchActive = false
            searchResults = emptyList()
            searchLoading = false
            searchError = null
            return
        }
        val key = "${provider}\u0000$q"
        val cached = searchSnapshots[key]
        if (cached != null && fresh(cached.savedAt, SEARCH_FRESH_MS)) {
            searchActive = true
            searchResults = cached.results
            searchLoading = false
            searchError = null
            return
        }
        searchActive = true
        searchError = null
        searchLoading = true
        searchResults = cached?.results ?: emptyList()
        scope.launch {
            val res = withContext(io) {
                runCatching { PluginMusicHome.search(contextProvider(), provider, q) }
            }
            if (gen != searchGen) return@launch
            searchLoading = false
            res.onSuccess { list ->
                searchResults = list
                searchError = null
                if (searchSnapshots.size >= 24) {
                    val oldest = searchSnapshots.entries.minByOrNull { it.value.savedAt }?.key
                    if (oldest != null) searchSnapshots.remove(oldest)
                }
                searchSnapshots[key] = SearchSnapshot(list, System.currentTimeMillis())
            }.onFailure { e ->
                if (searchResults.isEmpty()) searchError = msg(e)
            }
        }
    }

    fun playTrack(track: MusicTrack) {
        playFrom(listOf(track), 0)
    }

    /** 从当前可见列表（歌单曲目或搜索结果）起播，整张列表成为播放队列。 */
    fun playFrom(list: List<MusicTrack>, startIndex: Int) {
        val valid = list.filter { it.id.isNotBlank() && it.source.isNotBlank() }
        if (valid.isEmpty()) {
            onToast("没有可播放的歌曲")
            return
        }
        val intended = list.getOrNull(startIndex)
        val index = valid.indexOfFirst { it.id == intended?.id }.takeIf { it >= 0 } ?: 0
        queue = valid
        queueIndex = index
        resetShuffle(index)
        resolveAndPlay(index, attemptsLeft = valid.size)
    }

    fun choosePlayMode(mode: MusicPlayMode) {
        if (mode == playMode) return
        playMode = mode
        runCatching { prefs.edit().putString(KEY_PLAY_MODE, mode.name).apply() }
        if (mode == MusicPlayMode.SHUFFLE && queue.isNotEmpty()) {
            resetShuffle(queueIndex.coerceIn(0, queue.lastIndex))
        }
    }

    fun cyclePlayMode() {
        choosePlayMode(playMode.next())
    }

    /** 由播放流程在音乐单集自然播完时回调；只认当前音乐单集，避免播客/历史单集误触。 */
    fun onTrackEnded(episodeId: String) {
        if (episodeId != currentEpisodeId) return
        if (playingId != null) return
        val q = queue
        if (q.isEmpty() || queueIndex !in q.indices) return
        val next = when (playMode) {
            MusicPlayMode.ONE -> queueIndex
            MusicPlayMode.ORDER -> (queueIndex + 1) % q.size
            MusicPlayMode.SHUFFLE -> nextShuffleIndex()
        }
        if (next in q.indices) resolveAndPlay(next, attemptsLeft = q.size)
    }

    private fun resolveAndPlay(index: Int, attemptsLeft: Int) {
        val q = queue
        if (index !in q.indices) return
        val track = q[index]
        val seq = ++playSeq
        queueIndex = index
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
            if (seq != playSeq) return@launch
            res.onSuccess { (t, url) ->
                playingId = null
                playError = null
                currentTrackId = t.id
                val epId = onPlayTrack(t, url)
                currentEpisodeId = epId
                loadLyrics(t, epId)
            }.onFailure { e ->
                if (seq != playSeq) return@onFailure
                playingId = null
                val message = msg(e)
                playError = message
                onToast(message)
                // 当前曲目解析失败时自动尝试队列下一首（最多一轮），避免整张歌单卡在坏源上。
                val currentQueue = queue
                if (attemptsLeft > 1 && currentQueue.size > 1 && index in currentQueue.indices) {
                    val next = (index + 1) % currentQueue.size
                    if (next != index) resolveAndPlay(next, attemptsLeft - 1)
                }
            }
        }
    }

    private fun resetShuffle(start: Int) {
        val q = queue
        if (q.isEmpty() || start !in q.indices) {
            shuffleOrder = emptyList()
            shuffleCursor = 0
            return
        }
        val rest = q.indices.filter { it != start }.shuffled()
        shuffleOrder = listOf(start) + rest
        shuffleCursor = 0
    }

    private fun nextShuffleIndex(): Int {
        val q = queue
        if (q.isEmpty()) return -1
        if (q.size == 1) return q.indices.first()
        if (shuffleOrder.size != q.size || shuffleCursor >= shuffleOrder.lastIndex) {
            val previous = queueIndex
            val rest = q.indices.filter { it != previous }.shuffled()
            shuffleOrder = rest
            shuffleCursor = 0
            return rest.firstOrNull() ?: previous
        }
        shuffleCursor += 1
        return shuffleOrder.getOrElse(shuffleCursor) { queueIndex }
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

    private fun trackKey(provider: String, id: String): String = "$provider\u0000$id"

    private fun fresh(savedAt: Long, ttlMs: Long): Boolean =
        savedAt > 0L && System.currentTimeMillis() - savedAt in 0..ttlMs

    private fun clearProviderCache(target: String) {
        homeGen += 1
        tracksGen += 1
        searchGen += 1
        homeSnapshots.remove(target)
        val prefix = "$target\u0000"
        trackSnapshots.keys.removeIf { it.startsWith(prefix) }
        searchSnapshots.keys.removeIf { it.startsWith(prefix) }
        runCatching { cache.clearProvider(target) }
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
