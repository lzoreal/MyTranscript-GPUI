package com.myt.cover

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myt.cover.data.SyncTheme
import com.myt.cover.data.CatalogRepository
import com.myt.cover.data.CacheInfo
import com.myt.cover.data.AtomicFiles
import com.myt.cover.data.AndroidAppUpdateGateway
import com.myt.cover.data.ExternalFeedMapper
import com.myt.cover.data.HomeLayoutRules
import com.myt.cover.data.HomeModule
import com.myt.cover.data.DockItem
import com.myt.cover.data.DockLayoutRules
import com.myt.cover.data.AiAnswerState
import com.myt.cover.data.AiChapterCodec
import com.myt.cover.data.AiKeyRules
import com.myt.cover.data.AiPrefsCodec
import com.myt.cover.data.AiProviders
import com.myt.cover.data.AiSecretStore
import com.myt.cover.data.GeminiClient
import com.myt.cover.data.GeminiException
import com.myt.cover.data.GeminiPrompts
import com.myt.cover.data.GeminiProtocol
import com.myt.cover.data.ChartEntry
import com.myt.cover.data.ChartRepository
import com.myt.cover.data.CoverRepository
import com.myt.cover.data.DataExports
import com.myt.cover.data.AudioTrack
import com.myt.cover.data.AudioWork
import com.myt.cover.data.InstalledPlugin
import com.myt.cover.data.PluginRules
import com.myt.cover.data.WebDavSecretStore
import com.myt.cover.data.LibraryRules
import com.myt.cover.data.LocalAudio
import com.myt.cover.data.LocalFilesCodec
import com.myt.cover.feature.media.MediaAlbum
import com.myt.cover.feature.media.MediaArtist
import com.myt.cover.feature.media.MediaHomeController
import com.myt.cover.feature.media.MediaProvider
import com.myt.cover.feature.media.MediaProviders
import com.myt.cover.feature.media.MediaTrack
import com.myt.cover.feature.media.isMediaId
import com.myt.cover.feature.media.mediaEpisodeId
import com.myt.cover.feature.media.mediaShowId
import com.myt.cover.feature.audiosources.AudioSourcesController
import com.myt.cover.feature.update.AppUpdateController
import com.myt.cover.feature.update.AppUpdatePrefs
import com.myt.cover.feature.update.AppUpdateUiState
import com.myt.cover.feature.playback.AndroidPlaybackCommands
import com.myt.cover.feature.ai.AIController
import com.myt.cover.feature.ai.AiEpisode
import com.myt.cover.feature.ai.AiPrefs
import com.myt.cover.feature.ai.AiState
import com.myt.cover.feature.ai.AndroidAiGateway
import com.myt.cover.feature.settings.AndroidBackupSyncGateway
import com.myt.cover.feature.downloads.AndroidDownloadsGateway
import com.myt.cover.feature.library.AndroidExternalFeedsGateway
import com.myt.cover.feature.yearend.YearEndArchive
import com.myt.cover.feature.yearend.YearEndController
import com.myt.cover.feature.yearend.YearEndFeedEpisode
import com.myt.cover.feature.yearend.YearEndRepository
import com.myt.cover.feature.settings.AndroidAdSkipPrefs
import com.myt.cover.feature.settings.AndroidAiPrefs
import com.myt.cover.feature.settings.AndroidAsrPrefs
import com.myt.cover.feature.settings.AndroidBackupSyncPrefs
import com.myt.cover.feature.settings.AndroidChartsPrefs
import com.myt.cover.feature.settings.AndroidExternalFeedsPrefs
import com.myt.cover.feature.settings.AndroidFloatingSubtitlePrefs
import com.myt.cover.feature.settings.AndroidNotesPrefs
import com.myt.cover.feature.settings.AndroidPluginPrefs
import com.myt.cover.feature.settings.AndroidRadioPrefs
import com.myt.cover.feature.settings.AndroidSettingsPrefs
import com.myt.cover.feature.settings.AndroidListenStatsPrefs
import com.myt.cover.feature.settings.AndroidProgressPrefs
import com.myt.cover.feature.playback.AndroidTranscriptCacheGateway
import com.myt.cover.feature.library.ListenStatsController
import com.myt.cover.feature.ui.ProgressController
import com.myt.cover.feature.playback.TranscriptCacheController
import com.myt.cover.feature.playback.TranscriptCacheState
import com.myt.cover.feature.library.LibraryResolver
import com.myt.cover.feature.playback.PlaybackFlowController
import com.myt.cover.feature.playback.SleepTimerState
import com.myt.cover.feature.playback.AndroidLiveAsrEngine
import com.myt.cover.feature.playback.AndroidTapLiveAsrEngine
import com.myt.cover.feature.playback.LiveAsrController
import com.myt.cover.feature.playback.LiveAsrState
import com.myt.cover.playback.LiveLine
import com.myt.cover.playback.LiveAsrRules
import com.myt.cover.feature.settings.applySyncPrefsToControllers
import com.myt.cover.feature.settings.buildSyncSnapshot
import com.myt.cover.theme.store.ThemeStore
import com.myt.cover.feature.playback.VideoController
import com.myt.cover.feature.files.LocalDataWiper
import com.myt.cover.feature.playback.PlaybackCoordinator
import com.myt.cover.feature.playback.PlaybackEventHandler
import com.myt.cover.feature.library.toggleSubscriptionAction
import com.myt.cover.feature.library.toggleFavoriteAction
import com.myt.cover.feature.library.clearProgressAction
import com.myt.cover.feature.settings.SettingsController
import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.settings.SettingsPrefs
import com.myt.cover.feature.settings.SettingsState
import com.myt.cover.feature.playback.AndroidFloatingGateway
import com.myt.cover.feature.playback.FloatingSubtitleController
import com.myt.cover.feature.playback.FloatingSubtitlePrefs
import com.myt.cover.feature.playback.FloatingSubtitleState
import com.myt.cover.feature.settings.AndroidPluginGateway
import com.myt.cover.feature.settings.PluginController
import com.myt.cover.feature.settings.PluginPrefs
import com.myt.cover.feature.settings.PluginState
import com.myt.cover.feature.playback.AdSkipController
import com.myt.cover.feature.playback.AdSkipPrefs
import com.myt.cover.feature.playback.AdSkipState
import com.myt.cover.feature.library.AndroidNotesGateway
import com.myt.cover.feature.radio.AndroidRadioGateway
import com.myt.cover.feature.radio.RadioArtworkLoader
import com.myt.cover.feature.radio.RadioController
import com.myt.cover.feature.radio.RadioPrefs
import com.myt.cover.feature.radio.RadioState
import com.myt.cover.feature.library.NotesController
import com.myt.cover.feature.library.NotesPrefs
import com.myt.cover.feature.library.NotesState
import com.myt.cover.feature.files.AndroidLocalFilesGateway
import com.myt.cover.feature.library.ChapterLoadState
import com.myt.cover.feature.library.ExternalFeedState
import com.myt.cover.feature.library.ExternalFeedsController
import com.myt.cover.feature.library.ExternalFeedsPrefs
import com.myt.cover.feature.library.ExternalFeedsState
import com.myt.cover.feature.settings.BackupSyncController
import com.myt.cover.feature.settings.BackupSyncPrefs
import com.myt.cover.feature.settings.BackupSyncState
import com.myt.cover.feature.playback.AndroidAsrGateway
import com.myt.cover.feature.playback.AsrController
import com.myt.cover.feature.playback.AsrPrefs
import com.myt.cover.feature.playback.AsrState
import com.myt.cover.feature.charts.AndroidChartsGateway
import com.myt.cover.feature.charts.ChartsController
import com.myt.cover.feature.charts.ChartsPrefs
import com.myt.cover.feature.charts.ChartsState
import com.myt.cover.feature.downloads.DownloadsController
import com.myt.cover.feature.downloads.DownloadsSnapshot
import com.myt.cover.feature.downloads.DownloadsState
import com.myt.cover.feature.files.LocalFilesController
import com.myt.cover.feature.files.LocalFilesState
import com.myt.cover.data.NetMode
import com.myt.cover.data.NetRoute
import com.myt.cover.data.NetKind
import com.myt.cover.data.NetRouteRules
import com.myt.cover.data.OfflineAsrRepository
import com.myt.cover.data.OpmlCodec
import com.myt.cover.data.OpmlFeed
import com.myt.cover.data.PodcastFeedRepository
import com.myt.cover.data.ShowFeedMapper
import com.myt.cover.data.PodcastRss
import com.myt.cover.data.PrefsStore
import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioNowPlayingProvider
import com.myt.cover.data.RadioNowPlayingRepository
import com.myt.cover.data.RadioNowPlayingRules
import com.myt.cover.data.RadioLyrics
import com.myt.cover.data.RadioLyricsVersion
import com.myt.cover.data.RadioLyricsRepository
import com.myt.cover.data.RadioParsing
import com.myt.cover.data.RadioRepository
import com.myt.cover.data.RadioSchedule
import com.myt.cover.data.RadioScheduleLoader
import com.myt.cover.data.RadioScheduleRepository
import com.myt.cover.data.RadioScheduleRules
import com.myt.cover.data.RadioStation
import com.myt.cover.data.RssFeed
import com.myt.cover.data.RssItem
import com.myt.cover.data.SyncPrefs
import com.myt.cover.data.SyncSnapshot
import com.myt.cover.theme.expressive.ExpressivePrefs
import com.myt.cover.data.TranscriptRepository
import com.myt.cover.data.TranscriptSearchHitData
import com.myt.cover.model.AppData
import com.myt.cover.model.Chapter
import com.myt.cover.model.Episode
import com.myt.cover.model.Screen
import com.myt.cover.model.Show
import com.myt.cover.model.TranscriptResult
import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.TranscriptUiState
import com.myt.cover.model.WallSegment
import com.myt.cover.playback.DayEpisodeUse
import com.myt.cover.playback.IcyMetadataBus
import com.myt.cover.playback.PlaybackController
import com.myt.cover.playback.PlaybackService
import com.myt.cover.notify.NotificationHelper
import com.myt.cover.playback.LastPlayed
import com.myt.cover.data.ShowPrefs
import com.myt.cover.data.ShowPrefsStore
import com.myt.cover.playback.ListenLog
import com.myt.cover.playback.ListenLogCodec
import com.myt.cover.playback.ListenLogRules
import com.myt.cover.playback.ListenOverview
import com.myt.cover.playback.ListeningSummary
import com.myt.cover.playback.PlaybackRules
import com.myt.cover.playback.PlaybackUiState
import com.myt.cover.playback.StatsRules
import com.myt.cover.playback.XiaomiFocusLyricController
import com.myt.cover.playback.XiaomiFocusLyricFrame
import com.myt.cover.playback.XiaomiFocusLyricPublisher
import com.myt.cover.reader.AdEdit
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.AskHit
import com.myt.cover.reader.BookmarkItem
import com.myt.cover.reader.Bookmarks
import com.myt.cover.reader.EpisodeAsk
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.Excerpts
import com.myt.cover.reader.Intensive
import com.myt.cover.reader.InboxStore
import com.myt.cover.reader.NoteItem
import com.myt.cover.reader.PlayQueue
import com.myt.cover.reader.ReaderStyle
import com.myt.cover.reader.SkipLevel
import com.myt.cover.reader.VocabItem
import com.myt.cover.reader.VocabStore
import com.myt.cover.subtitle.FloatingSubtitleBus
import com.myt.cover.subtitle.FloatingSubtitleService
import com.myt.cover.subtitle.FloatingSubtitleText
import com.myt.cover.reader.TAG_AD
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** 全局搜索点开歌手 / 专辑后的详情曲目状态（由当前 MediaProvider 提供）。 */
data class MediaCollectionDetail(
    val kind: String,
    val provider: String,
    val id: String,
    val name: String,
    val coverUrl: String,
    val subtitle: String,
    val tracks: List<MediaTrack> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val catalogRepository = CatalogRepository(app)
    private val transcriptRepository = TranscriptRepository(app)
    private val prefs = PrefsStore(app)
    private val feedRepository = PodcastFeedRepository(app)
    private val asrRepository = OfflineAsrRepository(app)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val transportSkipHandler: (Int) -> Unit = { delta -> mainHandler.post { skipFromTransport(delta) } }
    /**
     * 表现力主题注册的切歌解析：主题使用自己的手动队列 / 随机模式时由它接管上一首下一首；
     * 返回 true 表示已处理。卸载或切回经典主题时由桥接层摘除。
     */
    var expressiveTransportSkip: ((Int) -> Boolean)? = null
    /** 宿主（MainActivity）是否处于 STARTED 可见态；驱动 500ms 播放 tick 的前台节奏。 */
    private var hostStarted = false
    private var tickJob: Job? = null
    private val playback = PlaybackController(app) { state -> onPlaybackState(state) }
    private val webDavSecretStore = WebDavSecretStore(app)

    val coverRepository = CoverRepository(app)
    suspend fun loadShowCover(show: Show) = coverRepository.load(show)

    var isLoading by mutableStateOf(true)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var data by mutableStateOf<AppData?>(null)
        private set

    var screen by mutableStateOf<Screen>(Screen.Wall)
        private set
    val backStack = mutableStateListOf<Screen>()
    var isPlayerOpen by mutableStateOf(false)
        private set
    var isMeOpen by mutableStateOf(false)
        private set
    /** M7：「我的」打开了二级页，返回栈清空时恢复 Me 层（而不是直接丢回首页）。 */
    private var reopenMeOnBack by mutableStateOf(false)
    /** 「我的」列表滚动位置：关掉 Me 去子页再返回时恢复原处。 */
    var meScrollIndex by mutableIntStateOf(0)
        private set
    var meScrollOffset by mutableIntStateOf(0)
        private set
    /** 底栏形态：false = 圆钮+胶囊+圆钮（compact），true = 胶囊在上 + 三段标签在下（tabs）。 */
    var dockExpanded by mutableStateOf(false)
    /** 电台详情弹层打开时隐藏底栏，避免底栏浮在弹层之上。 */
    var radioSheetOpen by mutableStateOf(false)
    /** 搜索页「最近搜索」：首次安装为空，真实搜索后落盘（最多 8 条）。 */
    var recentSearches by mutableStateOf(prefs.recentSearches)
        private set
    /** 全部功能面板/底栏菜单进入设置时请求直接打开的 pane（11 组 key 之一），进入设置后消费。 */
    var requestedSettingsPane by mutableStateOf<String?>(null)
        private set
    /** 发现页排行榜面板是否展开（展开时隐藏底栏，避免底栏浮在弹层之上）。 */
    var discoverChartOpen by mutableStateOf(false)
    /** Apple Podcasts 公开 RSS 榜单状态（22 地区 × 11 分类）。 */
    // 状态与任务在 ChartsController；这里保留 Compose 可观察镜像与 UI 兼容只读属性。
    private var chartsState by mutableStateOf(ChartsState())
        private set
    private val chartsPrefs = AndroidChartsPrefs(prefs)
    private val chartsGateway: AndroidChartsGateway by lazy { AndroidChartsGateway(getApplication()).also { chartsGatewayRef = it } }
    private var chartsGatewayRef: AndroidChartsGateway? = null
    private val chartsController: ChartsController by lazy {
        ChartsController(
            scope = viewModelScope, gateway = chartsGateway,
            prefs = chartsPrefs, isRegisteredFeed = { feed -> feed in externalFeedUrls },
            registerFeed = { feed -> registerExternalFeed(feed) },
            hasSubscribedShowNamed = { name ->
                externalShows.any { it.name.equals(name, ignoreCase = true) && it.id in subscriptions }
            },
            toast = { msg -> toast(msg) }, onChange = { chartsState = it },
            initial = chartsState,
        )
    }
    val chartEntries: List<ChartEntry> get() = chartsState.entries
    val chartLoading: Boolean get() = chartsState.loading
    val chartError: String? get() = chartsState.error
    val chartRegion: String get() = chartsState.region
    val chartTab: String get() = chartsState.tab
    val chartSubscribingId: String? get() = chartsState.subscribingId
    val onlineQuery: String get() = chartsState.onlineQuery
    val onlineHits: List<com.myt.cover.data.OnlinePodcastHit> get() = chartsState.onlineHits
    val onlineLoading: Boolean get() = chartsState.onlineLoading
    val onlineError: String? get() = chartsState.onlineError
    val onlineSubscribingKey: String? get() = chartsState.onlineSubscribingKey
    var wallSegment by mutableStateOf(WallSegment.Shows)
        private set
    var homeSignal by mutableIntStateOf(0)
        private set
    // 封面墙平移偏移跨页面保留：进入节目详情再返回时回到原位置（而不是弹回顶部）。
    // 用 Float.NaN 表示「尚未定位」，由 WallScreen 按当前 homeY 落位。
    val wallOffsetXState = mutableFloatStateOf(0f)
    val wallOffsetYState = mutableFloatStateOf(Float.NaN)

    var selectedEpisodeId by mutableStateOf<String?>(null)
        private set
    var playbackState by mutableStateOf(PlaybackUiState())
        private set
    // 进度状态用 SnapshotStateMap 原地增量更新：播放每秒只写单个 key，不再复制整份历史 Map。
    private val progressState = mutableStateMapOf<String, Long>()
    private var progressRevision by mutableIntStateOf(0)
    var progress: Map<String, Long>
        get() {
            progressRevision
            return progressState
        }
        set(value) {
            progressState.clear()
            progressState.putAll(value)
            progressRevision++
        }
    /** 供 remember 等以不可变 Map 实例作 key 的调用方订阅内容变化。 */
    val progressMapRevision: Int get() = progressRevision

    /** 增量写入单集进度（O(1)），同步推进版本号以触发读取 progress 的组合刷新。 */
    fun putProgress(id: String, pos: Long) {
        if ((progressState[id] ?: -1L) != pos) {
            progressState[id] = pos
            progressRevision++
        }
    }
    /** 本机收听日志：按天累计真实播放时长、收听历史、听完/读过文字稿记录。 */
    var listenLog by mutableStateOf(ListenLog())
        private set

    /** 播客库固定形态：wall / grid / list；在二级页往返与底栏切换后保持不变。 */
    var libraryView by mutableStateOf(LibraryRules.normalizeView(prefs.libraryView))
        private set
    var libraryChip by mutableStateOf(LibraryRules.normalizeChip(prefs.libraryChip))
        private set
    var libraryQuery by mutableStateOf("")
        private set
    var libraryAddSheetOpen by mutableStateOf(false)
        private set
    /** 播放/单集页的「分享」面板目标单集；null 时面板关闭。 */
    var shareEpisodeId by mutableStateOf<String?>(null)
        private set
    // ---------- 设置：播放/阅读/外观/网络/模块/下载策略（委托 SettingsController） ----------
    private var settingsState by mutableStateOf(SettingsState())
        private set
    private val settingsPrefs = AndroidSettingsPrefs(prefs)
    internal val settingsController: SettingsController by lazy {
        SettingsController(
            prefs = settingsPrefs, applyNetRoute = { mode, mirror -> NetRoute.apply(mode, mirror) },
            currentNetMode = { NetRoute.mode.key },
            onSpeedChanged = { value ->
                val ep = currentEpisode()
                playback.setSpeed(ep?.let { showPrefsOf(it.showId).speed } ?: value)
            },
            toast = { msg -> toast(msg) }, onChange = { settingsState = it },
            wallpaperLabel = { key -> wallpaperLabel(key) }, tintStrengthLabel = { v -> tintStrengthLabel(v) },
            validWallpapers = WALLPAPERS.map { it.first }.toSet(),
            onAudioPrefsChanged = { PlaybackService.syncAudioEnhancements(getApplication()) },
        ).also { settingsState = it.state }
    }
    val speed: Float get() = settingsState.speed
    val bilingual: Boolean get() = settingsState.bilingual
    val autoNext: Boolean get() = settingsState.autoNext
    val skipIntro: Boolean get() = settingsState.skipIntro
    val gapless: Boolean get() = settingsState.gapless
    val wifiOnlyDownload: Boolean get() = settingsState.wifiOnlyDownload
    val downloadTranscript: Boolean get() = settingsState.downloadTranscript
    val seekBackSec: Int get() = settingsState.seekBackSec
    val seekForwardSec: Int get() = settingsState.seekForwardSec
    val readerFontSp: Float get() = settingsState.readerFontSp
    val readerLead: Float get() = settingsState.readerLead
    val readerParaDp: Float get() = settingsState.readerParaDp
    val autoScroll: Boolean get() = settingsState.autoScroll
    val wallCols: Int get() = settingsState.wallCols
    val wallpaper: String get() = settingsState.wallpaper
    val tintStrength: Float get() = settingsState.tintStrength
    val glassQuality: String get() = settingsState.glassQuality
    val glassQualityMode: GlassQuality get() = GlassQuality.fromKey(settingsState.glassQuality)
    val moduleNotes: Boolean get() = settingsState.moduleNotes
    val moduleStats: Boolean get() = settingsState.moduleStats
    val moduleDiscover: Boolean get() = settingsState.moduleDiscover
    val moduleVideo: Boolean get() = settingsState.moduleVideo
    val moduleLocal: Boolean get() = settingsState.moduleLocal
    val moduleLiveAsr: Boolean get() = settingsState.moduleLiveAsr
    val moduleAodLyrics: Boolean get() = settingsState.moduleAodLyrics
    /** 实时字幕提前量（秒）：0 表示只跟随播放；运行中的实时识别每轮动态读取。 */
    val advanceSecs: Int get() = settingsState.advanceSecs
    val proxyMode: String get() = settingsState.netMode
    val mirrorBase: String get() = settingsState.mirrorBase
    val proxyLabel: String get() = settingsController.proxyLabel
    val refreshHours: Int get() = settingsState.refreshHours
    val autoInbox: Boolean get() = settingsState.autoInbox
    val inboxSubsOnly: Boolean get() = settingsState.inboxSubsOnly
    val autoDownloadLatest: Boolean get() = settingsState.autoDownloadLatest
    val skipSilence: Boolean get() = settingsState.skipSilence
    val loudnessBoost: Boolean get() = settingsState.loudnessBoost
    val sleepFade: Boolean get() = settingsState.sleepFade
    val downloadAutoDelete: Boolean get() = settingsState.downloadAutoDelete
    val downloadKeepLatest: Int get() = settingsState.downloadKeepLatest
    val downloadChargingOnly: Boolean get() = settingsState.downloadChargingOnly
    val queueAutoDownload: Boolean get() = settingsState.queueAutoDownload
    val newEpisodeNotify: Boolean get() = settingsState.newEpisodeNotify

    // ---------- 按节目覆盖偏好（置顶 / 倍速 / 自动下载 / 通知 / 入队优先）----------
    private var showPrefsState by mutableStateOf(ShowPrefsStore.decode(prefs.showPrefsJson))
        private set
    val showPrefsMap: Map<String, ShowPrefs> get() = showPrefsState
    fun showPrefsOf(showId: String): ShowPrefs = showPrefsState[showId] ?: ShowPrefs()
    fun updateShowPrefs(showId: String, transform: (ShowPrefs) -> ShowPrefs) {
        val next = transform(showPrefsOf(showId))
        val map = if (next.isEmpty) showPrefsState - showId else showPrefsState + (showId to next)
        if (map == showPrefsState) return
        showPrefsState = map
        prefs.showPrefsJson = ShowPrefsStore.encode(map)
    }
    /** 该集起播使用的倍速：节目设置优先，其次全局默认倍速。 */
    fun speedForEpisode(episode: Episode): Float = showPrefsOf(episode.showId).speed ?: speed
    /** 当前播放集的倍速调整：该节目设置了专属倍速时改覆盖值，否则改全局默认倍速。 */
    fun setSpeedForCurrent(value: Float) {
        val v = value.coerceIn(0.5f, 3f).let { Math.round(it * 10f) / 10f }
        val ep = currentEpisode()
        val override = ep?.let { showPrefsOf(it.showId).speed }
        if (ep != null && override != null) {
            updateShowPrefs(ep.showId) { it.copy(speed = v) }
            playback.setSpeed(v)
            toast("已保存 ${show(ep.showId)?.name.orEmpty()} 的专属倍速 ${ShowPrefsStore.speedLabel(v)}".trim())
        } else {
            settingsController.applySpeed(v)
        }
    }
    fun cycleSpeedForCurrent() {
        val ep = currentEpisode()
        val current = if (ep != null) speedForEpisode(ep) else speed
        val idx = SPEED_OPTIONS.indexOfFirst { kotlin.math.abs(it - current) < 0.005f }
        setSpeedForCurrent(SPEED_OPTIONS[(idx + 1).mod(SPEED_OPTIONS.size)])
    }
    fun cycleSpeedForCurrentStep(delta: Int) {
        val ep = currentEpisode()
        val current = if (ep != null) speedForEpisode(ep) else speed
        val idx = SPEED_OPTIONS.indexOfFirst { kotlin.math.abs(it - current) < 0.005f }
        if (idx < 0) { setSpeedForCurrent(current); return }
        setSpeedForCurrent(SPEED_OPTIONS[(idx + delta).coerceIn(0, SPEED_OPTIONS.lastIndex)])
    }

    // ---------- 离线下载（任务持久化 + 跨进程续传） ----------
    // 状态与任务在 DownloadsController；这里只保留 Compose 可观察镜像与 UI 兼容属性。
    private var downloadsState by mutableStateOf(DownloadsState())
        private set
    private val downloadsGateway: AndroidDownloadsGateway by lazy { AndroidDownloadsGateway(getApplication()) }
    private val downloadsController: DownloadsController by lazy {
        DownloadsController(
            scope = viewModelScope, gateway = downloadsGateway,
            wifiOnly = { wifiOnlyDownload }, onUnmetered = { isOnUnmeteredTransport() },
            downloadTranscript = { downloadTranscript }, episodeById = { id -> episode(id) },
            showNameOf = { id -> show(id)?.name.orEmpty() },
            ensureTranscript = { ep -> transcriptRepository.load(ep, force = false) }, toast = { msg -> toast(msg) },
            onChange = { downloadsState = it },
        )
    }
    val downloadedIds: Set<String> get() = downloadsState.downloadedIds
    val downloadedSizes: Map<String, Long> get() = downloadsState.downloadedSizes
    val downloadProgress: Map<String, Float> get() = downloadsState.progress

    // ---------- 外部 RSS 源 / 真实章节（委托 ExternalFeedsController） ----------
    private var externalFeedsState by mutableStateOf(ExternalFeedsState())
        private set
    private val externalFeedsPrefs = AndroidExternalFeedsPrefs(prefs)
    private val externalFeedsGateway: AndroidExternalFeedsGateway by lazy {
        AndroidExternalFeedsGateway(getApplication())
    }
    internal val externalFeedsController: ExternalFeedsController by lazy {
        ExternalFeedsController(
            scope = viewModelScope, gateway = externalFeedsGateway,
            prefs = externalFeedsPrefs, io = Dispatchers.IO,
            baseEpisode = { id -> episodeOrNull(id) }, showOf = { id -> show(id) },
            shows = { shows }, subscriptions = { subscriptions },
            setSubscriptions = { next -> subscriptions = next }, aiChapters = { aiChapters },
            resetGeneratedChapters = { id -> aiController.resetGeneratedChapters(id) },
            onAutoDownloadLatest = { latest ->
                val perShow = showPrefsOf(latest.showId).autoDownload == true
                if ((autoDownloadLatest || perShow) && !isDownloaded(latest.id) && downloadFraction(latest.id) == null) {
                    autoDownloadEpisode(latest)
                }
            },
            resumePendingDownloads = { resumePendingDownloads() },
            onEpisodesRemoved = { removed ->
                if (selectedEpisodeId in removed) selectedEpisodeId = data?.episodesById?.values?.firstOrNull()?.id
            },
            toast = { msg -> toast(msg) }, onChange = { externalFeedsState = it },
            initial = externalFeedsState,
            onNewEpisodes = { show, fresh -> onNewFeedEpisodes(show, fresh) },
        )
    }

    /** 刷新发现新单集：按节目 / 全局通知开关去重后发系统通知；节目开启自动下载时下载全部新集。 */
    private fun onNewFeedEpisodes(show: Show, fresh: List<Episode>) {
        val pref = showPrefsOf(show.id)
        if (pref.autoDownload == true) {
            fresh.forEach { ep ->
                if (!isDownloaded(ep.id) && downloadFraction(ep.id) == null) autoDownloadEpisode(ep)
            }
        }
        if (!newEpisodeNotify || pref.notifyNew == false) return
        val notified = prefs.notifiedEpisodesJson
        val seen = runCatching {
            val arr = org.json.JSONArray(notified)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableSet()
        }.getOrDefault(mutableSetOf())
        val pending = fresh.filter { it.id !in seen }
        if (pending.isEmpty()) return
        NotificationHelper.notifyNewEpisodes(getApplication(), show.name, pending.map { it.title })
        seen.addAll(pending.map { it.id })
        val capped = seen.toList().takeLast(300)
        prefs.notifiedEpisodesJson = org.json.JSONArray(capped).toString()
    }

    /** 自动下载统一入口：受「只在充电时」与「每个节目保留最近 N 集」约束；手动点下载不受限。 */
    private fun autoDownloadEpisode(episode: Episode) {
        if (downloadChargingOnly) {
            val bm = getApplication<Application>().getSystemService(BatteryManager::class.java)
            val charging = bm?.isCharging == true ||
                bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS) == BatteryManager.BATTERY_STATUS_FULL
            if (!charging) return
        }
        startDownload(episode)
        val keep = downloadKeepLatest
        if (keep > 0) {
            val ordered = episodesOf(episode.showId)
                .sortedByDescending { it.pubDateMs ?: 0L }
            val downloaded = ordered.filter { it.id != episode.id && isDownloaded(it.id) }
            val allowedOld = downloaded.take((keep - 1).coerceAtLeast(0))
            val keepIds = (allowedOld.map { it.id } + episode.id).toSet()
            ordered.filter { it.id in downloadedIds && it.id !in keepIds }.forEach { old ->
                downloadsController.deleteDownload(old.id, silent = true)
            }
        }
    }
    val externalFeedUrls: List<String> get() = externalFeedsState.urls
    val externalFeedStates: Map<String, ExternalFeedState> get() = externalFeedsState.feedStates
    private val externalShows: List<Show> get() = externalFeedsState.shows
    private val externalEpisodesByShow: Map<String, List<Episode>> get() = externalFeedsState.episodesByShow
    private val externalEpisodesById: Map<String, Episode> get() = externalFeedsState.episodesById
    private val chapterStates: Map<String, ChapterLoadState> get() = externalFeedsState.chapters

    // ---------- 节目详情完整集数（打开详情时按需拉取节目 RSS，目录快照只带最近 20 集） ----------
    private data class ShowFeedStatus(val loading: Boolean = false, val error: String? = null)
    private var showFeedStates by mutableStateOf<Map<String, ShowFeedStatus>>(emptyMap())
    private var fullFeedEpisodesByShow by mutableStateOf<Map<String, List<Episode>>>(emptyMap())
    private var fullFeedEpisodesById by mutableStateOf<Map<String, Episode>>(emptyMap())
    private val showFeedJobs = HashMap<String, Job>()
    private val showFeedOrder = ArrayDeque<String>()

    fun showFeedLoading(showId: String): Boolean = showFeedStates[showId]?.loading == true

    fun showFeedError(showId: String): String? = showFeedStates[showId]?.error

    /**
     * 拉取节目 RSS 的全部集数（磁盘缓存 6h 内直接读盘）。失败时保留目录已有集数并暴露错误供重试；
     * 成功后用 [ShowFeedMapper] 并回目录快照，并让最近访问的 3 个节目驻留内存。
     */
    fun loadShowFeed(showId: String, force: Boolean = false) {
        val show = show(showId) ?: return
        val url = show.feedUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        val status = showFeedStates[showId]
        if (!force && (status?.loading == true || fullFeedEpisodesByShow.containsKey(showId))) return
        showFeedJobs[showId]?.cancel()
        showFeedStates = showFeedStates + (showId to ShowFeedStatus(loading = true))
        val base = episodesOf(showId)
        showFeedJobs[showId] = viewModelScope.launch {
            try {
                val episodes = withContext(Dispatchers.IO) {
                    val feed = feedRepository.loadFeed(url, force = force, maxItems = MAX_SHOW_FEED_ITEMS)
                    ShowFeedMapper.merge(show, feed, base)
                }
                if (episodes.isEmpty()) {
                    showFeedStates = showFeedStates + (showId to ShowFeedStatus(error = "未找到可播放的单集"))
                    return@launch
                }
                showFeedOrder.remove(showId)
                showFeedOrder.addLast(showId)
                while (showFeedOrder.size > MAX_CACHED_SHOW_FEEDS) {
                    val evicted = showFeedOrder.removeFirst()
                    val old = fullFeedEpisodesByShow[evicted].orEmpty()
                    fullFeedEpisodesByShow = fullFeedEpisodesByShow - evicted
                    fullFeedEpisodesById = fullFeedEpisodesById - old.map { it.id }.toSet()
                    showFeedStates = showFeedStates - evicted
                }
                fullFeedEpisodesByShow = fullFeedEpisodesByShow + (showId to episodes)
                fullFeedEpisodesById = fullFeedEpisodesById + episodes.associateBy { it.id }
                showFeedStates = showFeedStates - showId
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                showFeedStates = showFeedStates + (showId to ShowFeedStatus(error = t.message ?: "加载失败"))
            }
        }
    }

    // ---------- 年度榜单档案（发现页「年度榜单」）：随包快照 + 远程同步 + 节目 RSS 预览 ----------
    internal val yearEndController by lazy {
        YearEndController(
            repo = YearEndRepository(getApplication()),
            scope = viewModelScope,
            loadFeedPreview = { feedUrl ->
                withContext(Dispatchers.IO) {
                    val feed = externalFeedsGateway.loadFeed(feedUrl, force = false)
                    val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    feed.items.take(8).map { item ->
                        YearEndFeedEpisode(
                            title = item.title.ifBlank { "未命名单集" },
                            date = item.pubDateMillis?.let { ms -> fmt.format(java.util.Date(ms)) }.orEmpty(),
                            seconds = item.durationSec.coerceAtLeast(0),
                        )
                    }
                }
            },
        )
    }

    fun loadYearEndArchive(onReady: (YearEndArchive?) -> Unit) = yearEndController.loadLocal(onReady)

    fun syncYearEndArchive(current: YearEndArchive?, onNewer: (YearEndArchive) -> Unit) =
        yearEndController.syncRemote(current, onNewer)

    fun previewYearEndFeed(feedUrl: String, onResult: (Result<List<YearEndFeedEpisode>>) -> Unit) =
        yearEndController.previewFeed(feedUrl, onResult)

    fun cancelYearEndPreview() = yearEndController.cancelPreview()

    // ---------- 发现页榜单节目预览：按需读 RSS 频道简介与最近单集 ----------
    private var chartPreviewJob: Job? = null

    /**
     * 预取榜单节目的 RSS 资料（不注册订阅）。[feedUrl] 为空时先走 Apple lookup 查 feed；
     * 回调回到主线程，携带最终 feed 地址与结果；新请求自动取消上一个。
     */
    fun previewChartFeed(appleId: String, feedUrl: String, onResult: (String, Result<RssFeed>) -> Unit) {
        chartPreviewJob?.cancel()
        chartPreviewJob = viewModelScope.launch {
            val (resolved, result) = withContext(Dispatchers.IO) {
                var feed = feedUrl.trim()
                val outcome = try {
                    if (!feed.startsWith("http://", true) && !feed.startsWith("https://", true)) {
                        feed = chartsGateway.lookupFeedUrl(appleId).trim()
                    }
                    if (!feed.startsWith("http://", true) && !feed.startsWith("https://", true)) {
                        Result.failure(java.io.IOException("未找到该节目的 RSS"))
                    } else {
                        Result.success(externalFeedsGateway.loadFeed(feed, force = false))
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                feed to outcome
            }
            onResult(resolved, result)
        }
    }

    fun cancelChartPreview() {
        chartPreviewJob?.cancel()
        chartPreviewJob = null
    }

    // ---------- 离线 ASR（Vosk） ----------
    // 状态与任务在 AsrController；这里保留 Compose 可观察镜像与 UI 兼容只读属性。
    private var asrState by mutableStateOf(AsrState())
        private set
    private val asrPrefs = AndroidAsrPrefs(prefs)
    private val asrGateway: AndroidAsrGateway by lazy { AndroidAsrGateway(getApplication()) }
    internal val asrController: AsrController by lazy {
        AsrController(
            scope = viewModelScope, gateway = asrGateway,
            prefs = asrPrefs, io = Dispatchers.IO,
            localDownloadFile = { id -> localDownloadFile(id) },
            onTranscriptReady = { id, result -> transcriptCacheController.onAsrTranscriptReady(id, result) },
            toast = { msg -> toast(msg) }, onChange = { asrState = it },
            initial = asrState,
        )
    }
    val asrModelReady: Boolean get() = asrState.modelReady
    val asrModelFraction: Float? get() = asrState.modelFraction
    val asrModelStage: String get() = asrState.modelStage
    val asrModelError: String? get() = asrState.modelError
    val asrModelSize: Long get() = asrState.modelSize
    val asrModelDeleting: Boolean get() = asrState.modelDeleting
    val asrEpisodeId: String? get() = asrState.episodeId
    val asrFraction: Float? get() = asrState.fraction
    val asrStage: String get() = asrState.stage
    val asrError: String? get() = asrState.error

    // ---------- 本地文件（对应原型 localScreen） ----------
    // 状态与任务在 LocalFilesController；这里只保留 Compose 可观察镜像与 UI 兼容只读属性。
    private var localFilesState by mutableStateOf(LocalFilesState())
        private set
    internal val localFilesController: LocalFilesController by lazy {
        LocalFilesController(
            scope = viewModelScope, gateway = AndroidLocalFilesGateway(getApplication(), asrRepository),
            persist = { items -> prefs.localFilesJson = LocalFilesCodec.encode(items) },
            otherAsrBusy = { asrController.isAnyTranscribing() }, toast = { msg -> toast(msg) },
            onChange = { localFilesState = it },
        )
    }
    val localFiles: List<LocalAudio> get() = localFilesState.files
    val localBatchRunning: Boolean get() = localFilesState.batchRunning
    val localBatchFraction: Float? get() = localFilesState.batchFraction
    val localBatchStage: String get() = localFilesState.batchStage
    val localActiveId: String? get() = localFilesState.activeId
    val localLinkImporting: Boolean get() = localFilesState.linkImporting
    val localLinkError: String? get() = localFilesState.linkError
    val localRecording: Boolean get() = localFilesState.recording
    val localRecordElapsedMs: Long get() = localFilesState.recordElapsedMs
    val localRecordLiveText: String get() = localFilesState.recordLiveText
    val localRecordLiveActive: Boolean get() = localFilesState.recordLiveActive
    val localRecordSaving: Boolean get() = localFilesState.recordSaving
    // ---------- 电台（委托 RadioController） ----------
    private var radioState by mutableStateOf(RadioState())
        private set
    private var lastRadioMetadataKey: String? = null
    private val radioPrefs = AndroidRadioPrefs(prefs)
    private var radioGatewayRef: AndroidRadioGateway? = null
    private val radioGateway: AndroidRadioGateway by lazy {
        AndroidRadioGateway(getApplication()).also { radioGatewayRef = it }
    }
    internal val radioController: RadioController by lazy {
        RadioController(
            scope = viewModelScope, gateway = radioGateway,
            prefs = radioPrefs, io = Dispatchers.IO,
            toast = { msg -> toast(msg) }, onChange = { onRadioStateChanged(it) },
            initial = radioState,
        )
    }
    val radioStations: List<RadioStation> get() = radioState.stations
    val radioTotalCount: Int get() = radioState.totalCount
    val radioLoading: Boolean get() = radioState.loading
    val radioError: String? get() = radioState.error
    val radioFallback: Boolean get() = radioState.fallback
    val radioFavorites: List<RadioStation> get() = radioState.favorites
    val radioCustomStations: List<RadioStation> get() = radioState.customStations
    val activeStation: RadioStation? get() = radioState.activeStation
    val radioScheduleStationId: String? get() = radioState.scheduleStationId
    val radioSchedule: RadioSchedule? get() = radioState.schedule
    val radioScheduleLoading: Boolean get() = radioState.scheduleLoading
    val radioScheduleError: String? get() = radioState.scheduleError
    val radioScheduleFromCache: Boolean get() = radioState.scheduleFromCache
    val radioScheduleUnsupported: Boolean get() = radioState.scheduleUnsupported
    /** 完整目录被内存回收释放；表现力主题回到电台页时按此标记自动重新加载（经典页同理可读）。 */
    val radioCatalogReleased: Boolean get() = radioState.catalogReleased
    /** 台方 now_playing API（SomaFM / Radio Paradise / Sveriges Radio）的当前曲目；仅对活动电台展示。 */
    val radioApiNowPlaying: RadioNowPlaying? get() = radioState.apiNowPlaying
    /** ICY StreamTitle 解析结果；只在标题真正变化时更新，避免跟随 500ms 进度 tick 触发底栏重组。 */
    val radioIcyNowPlaying: RadioNowPlaying? get() = radioState.icyNowPlaying
    internal val radioLyricsRepo = RadioLyricsRepository()
    /** 当前锁定到系统媒体卡片（锁屏）的歌词行；null 表示显示原始曲目信息。 */
    private var radioLyricTitle: String? = null
    /** 电台在播歌曲的小米 HyperOS 息屏歌词（AOD + 超级岛文字）；非 HyperOS 自动静默。 */
    internal val aodLyricController: XiaomiFocusLyricController by lazy {
        XiaomiFocusLyricController(
            scope = viewModelScope,
            moduleEnabled = { prefs.moduleAodLyrics },
            currentStation = { radioState.activeStation },
            currentNowPlaying = { RadioNowPlayingRules.merge(radioState.apiNowPlaying, radioState.icyNowPlaying) },
            isPlaying = {
                val st = radioState.activeStation
                st != null && playbackState.currentMediaId == radioController.mediaId(st) && playbackState.isPlaying
            },
            fetchVersions = { artist, title -> radioLyricsRepo.fetchVersions(artist, title) },
            sink = XiaomiFocusLyricPublisher(getApplication()),
            onFrame = { frame ->
                viewModelScope.launch(Dispatchers.Main.immediate) { applyRadioLyricMetadata(frame) }
            },
        )
    }
    // ---------- 学习卡片插件（委托 PluginController） ----------
    private var pluginState by mutableStateOf(PluginState(cardsEnabled = prefs.pluginCardsEnabled))
        private set
    private val pluginPrefs = AndroidPluginPrefs(prefs)
    private val pluginGateway: AndroidPluginGateway by lazy { AndroidPluginGateway(getApplication()) }
    internal val pluginController: PluginController by lazy {
        PluginController(
            scope = viewModelScope, gateway = pluginGateway,
            prefs = pluginPrefs, io = Dispatchers.IO,
            toast = { msg -> toast(msg) }, onChange = { pluginState = it },
            initial = pluginState,
        )
    }
    val pluginCardsEnabled: Boolean get() = pluginState.cardsEnabled
    /** 第三方插件清单（声明式，不执行脚本）；安装后只在宿主授权范围内展示。 */
    val installedPlugins: List<InstalledPlugin> get() = pluginState.installed

    // ---------- 插件化音源（音乐 / 有声书）----------
    private var platformAudioRev by mutableStateOf(0)

    // ---------- 应用自动更新（GitHub Releases：检查 / 下载 / 安装）----------
    private var appUpdateState by mutableStateOf(AppUpdateUiState(autoCheck = prefs.updateAutoCheck))
    val appUpdateUi: AppUpdateUiState get() = appUpdateState
    private val appUpdatePrefs = object : AppUpdatePrefs {
        override var autoCheck: Boolean
            get() = prefs.updateAutoCheck
            set(value) { prefs.updateAutoCheck = value }
        override var lastCheckAt: Long
            get() = prefs.updateLastCheckAt
            set(value) { prefs.updateLastCheckAt = value }
        override var notifiedVersion: String
            get() = prefs.updateNotifiedVersion
            set(value) { prefs.updateNotifiedVersion = value }
        override var pendingVersion: String
            get() = prefs.updatePendingVersion
            set(value) { prefs.updatePendingVersion = value }
        override var pendingNotes: String
            get() = prefs.updatePendingNotes
            set(value) { prefs.updatePendingNotes = value }
        override var pendingFile: String
            get() = prefs.updatePendingFile
            set(value) { prefs.updatePendingFile = value }
    }
    private val appUpdateGateway = AndroidAppUpdateGateway(app)
    private val appUpdateController = AppUpdateController(
        scope = viewModelScope,
        gateway = appUpdateGateway,
        prefs = appUpdatePrefs,
        currentVersionName = BuildConfig.VERSION_NAME,
        supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
        toast = { msg -> toast(msg) },
        onChange = { appUpdateState = it },
        initial = appUpdateState,
    )

    init {
        com.myt.cover.plugin.PluginPlatformAudio.attach(getApplication())
        refreshPlatformAudioSources()
        startPlatformCapabilityBridge()
        com.myt.cover.plugin.PluginTriggerWorker.schedule(getApplication())
        // 等首屏稳定后再做 24h 节流的静默更新检查。
        viewModelScope.launch {
            delay(1_200)
            appUpdateController.onStart()
        }
    }

    /** 每 2.5 秒把真实书库 / 设置 / 播放器快照写入插件宿主，并落实插件写命令。 */
    private fun startPlatformCapabilityBridge() {
        viewModelScope.launch {
            // 让构造函数中的其余 lazy 属性（libraryResolver 等）先完成初始化，再读取能力快照。
            delay(1)
            while (isActive) {
                val snapshot = platformCapabilitySnapshot()
                val commands = withContext(Dispatchers.IO) {
                    runCatching {
                        com.myt.cover.plugin.PluginPlatformCapabilities.update(getApplication(), snapshot)
                        com.myt.cover.plugin.PluginPlatformCapabilities.drainCommands(getApplication())
                    }.getOrNull()
                }
                if (commands != null) {
                    for (i in 0 until commands.length()) {
                        val command = commands.optJSONObject(i) ?: continue
                        applyPlatformCommand(command)
                    }
                }
                delay(2_500)
            }
        }
    }

    private fun platformCapabilitySnapshot(): org.json.JSONObject {
        val showsJson = org.json.JSONArray()
        val episodesJson = org.json.JSONArray()
        for (show in shows.take(120)) {
            showsJson.put(
                org.json.JSONObject()
                    .put("id", show.id)
                    .put("slug", show.slug ?: show.id)
                    .put("name", show.name)
                    .put("description", show.description)
                    .put("image", show.imageUrl)
                    .put("subscribed", show.id in prefs.subscriptions)
            )
            for (ep in episodesOf(show.id).take(50)) {
                if (episodesJson.length() >= 400) break
                episodesJson.put(
                    org.json.JSONObject()
                        .put("id", ep.id)
                        .put("show", show.id)
                        .put("showId", show.id)
                        .put("title", ep.title)
                        .put("durationSec", ep.durationSec)
                        .put("date", ep.dateLabel)
                        .put("favorite", ep.id in prefs.favorites)
                )
            }
        }
        val settings = org.json.JSONObject()
            .put("speed", prefs.speed.toDouble())
            .put("bilingual", prefs.bilingual)
            .put("autoNext", prefs.autoNext)
            .put("advanceSecs", prefs.advanceSecs)
            .put("skipIntro", prefs.skipIntro)
            .put("seekBackSec", prefs.seekBackSec)
            .put("seekForwardSec", prefs.seekForwardSec)
            .put("moduleTranscript", prefs.moduleTranscript)
            .put("moduleNotes", prefs.moduleNotes)
            .put("pluginCardsEnabled", prefs.pluginCardsEnabled)
            .put("skipAds", prefs.skipAds)
            .put("skipSilence", prefs.skipSilence)
            .put("loudness", prefs.loudnessBoost)
            .put("autoDownload", prefs.autoDownloadLatest)
        val player = org.json.JSONObject()
            .put("playing", playbackState.isPlaying)
            .put("positionMs", playbackState.positionMs)
            .put("durationMs", playbackState.durationMs)
            .put("speed", playbackState.speed.toDouble())
            .put("episodeId", playbackState.currentMediaId ?: org.json.JSONObject.NULL)
            .put("ended", playbackState.ended)
        val notesJson = org.json.JSONArray()
        for ((index, note) in notes.take(500).withIndex()) {
            notesJson.put(
                org.json.JSONObject()
                    .put("id", "note-$index")
                    .put("episodeId", note.episodeId)
                    .put("title", note.title)
                    .put("text", note.body)
                    .put("at", note.at)
            )
        }
        val transcript = org.json.JSONObject()
        val transcriptEpisode = transcriptCacheState.episodeId
        val transcriptUi = transcriptState
        if (transcriptEpisode != null && transcriptUi is com.myt.cover.model.TranscriptUiState.Ready) {
            val linesJson = org.json.JSONArray()
            for (line in transcriptUi.result.lines) {
                linesJson.put(
                    org.json.JSONObject()
                        .put("index", line.index)
                        .put("startSec", line.startSec)
                        .put("endSec", line.endSec)
                        .put("text", line.en)
                        .put("translation", line.zh)
                )
            }
            transcript
                .put("episodeId", transcriptEpisode)
                .put("data", org.json.JSONObject().put("episodeId", transcriptEpisode).put("lines", linesJson))
        }
        return org.json.JSONObject()
            .put("library", org.json.JSONObject().put("shows", showsJson).put("episodes", episodesJson))
            .put("settings", settings)
            .put("player", player)
            .put("notes", notesJson)
            .put("transcript", if (transcript.length() > 0) transcript else org.json.JSONObject.NULL)
    }

    private fun applyPlatformCommand(command: org.json.JSONObject) {
        val method = command.optString("method")
        val params = command.optJSONObject("params") ?: return
        when (method) {
            "player.control" -> when (params.optString("action")) {
                "play" -> if (!playbackState.isPlaying) togglePlay()
                "pause" -> pausePlayback()
                "toggle" -> togglePlay()
                "next" -> skipEpisode(1)
                "prev" -> skipEpisode(-1)
                "stop" -> {
                    playback.stopAndClear()
                    playbackState = playbackState.copy(isPlaying = false, positionMs = 0L)
                }
                "volume" -> {
                    val volume = params.optDouble("value", -1.0)
                    if (volume >= 0.0) playback.setVolume(volume.toFloat().coerceIn(0f, 1f))
                }
                "seek" -> {
                    val seconds = params.optDouble("value", -1.0)
                    if (seconds >= 0.0) seekTo((seconds * 1000).toLong())
                }
            }
            "settings.set" -> {
                val value = params.opt("value")
                when (params.optString("key")) {
                    "speed" -> if (value is Number) prefs.speed = value.toFloat().coerceIn(0.5f, 4f)
                    "bilingual" -> if (value is Boolean) prefs.bilingual = value
                    "autoNext" -> if (value is Boolean) prefs.autoNext = value
                    "advanceSecs" -> if (value is Number) prefs.advanceSecs = value.toInt().coerceIn(0, 120)
                    "skipIntro" -> if (value is Boolean) prefs.skipIntro = value
                    "moduleTranscript" -> if (value is Boolean) prefs.moduleTranscript = value
                    "moduleNotes" -> if (value is Boolean) prefs.moduleNotes = value
                    "pluginCardsEnabled" -> if (value is Boolean) prefs.pluginCardsEnabled = value
                    "skipAds" -> if (value is Boolean) prefs.skipAds = value
                    "skipSilence" -> if (value is Boolean) prefs.skipSilence = value
                    "loudness" -> if (value is Boolean) prefs.loudnessBoost = value
                    "autoDownload" -> if (value is Boolean) prefs.autoDownloadLatest = value
                }
            }
        }
    }

    /** 刷新共享插件平台中已启用的 JS 音源（IO 线程访问 :plugin_host）。 */
    fun refreshPlatformAudioSources() {
        val provider = mediaProvider
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { provider.ensureInstalled(getApplication()) }
            runCatching { com.myt.cover.plugin.PluginPlatformAudio.refresh(getApplication()) }
            runCatching { provider.refresh(getApplication()) }
            withContext(Dispatchers.Main) {
                platformAudioRev += 1
                mediaHomeController.onProviderRevisionChanged()
                if (!mediaHomeController.available) clearMediaTraceState()
            }
        }
    }

    /**
     * 音乐首页插件关闭后清掉所有会话痕迹：停止正在播放的音乐、移除合成单集与队列中的音乐条目，
     * 并清空全局搜索的歌曲/歌手/专辑结果与详情；保留历史日志本身，界面层按可用性过滤，重新启用后可恢复。
     */
    private fun clearMediaTraceState() {
        mediaSearchGen += 1
        mediaDetailGen += 1
        mediaSearchQuery = ""
        mediaSearchHits = emptyList()
        mediaSearchArtists = emptyList()
        mediaSearchAlbums = emptyList()
        mediaSearchLoading = false
        mediaSearchError = null
        mediaDetail = null
        if (isMediaId(playbackState.currentMediaId)) playback.stopAndClear()
        if (isMediaId(selectedEpisodeId)) selectedEpisodeId = null
        if (isMediaId(prefs.lastEpisodeId)) prefs.lastEpisodeId = null
        queueIds.filter { isMediaId(it) }.forEach { notesController.removeFromQueue(it, silent = true) }
        val removedShows = audioPluginShowsById.keys.filter { isMediaId(it) }.toSet()
        val removedEpisodes = audioPluginEpisodesByIdMap.keys.filter { isMediaId(it) }.toSet()
        if (removedShows.isNotEmpty()) audioPluginShowsById.keys.removeAll(removedShows)
        if (removedEpisodes.isNotEmpty()) audioPluginEpisodesByIdMap.keys.removeAll(removedEpisodes)
        if (removedShows.isNotEmpty() || removedEpisodes.isNotEmpty()) audioLibraryRev += 1
    }

    /** 已启用且声明了 audioSource 的插件 + 插件平台 JS 音源；应用不再内置音源。 */
    val audioSourcePlugins: List<InstalledPlugin>
        get() {
            platformAudioRev
            return pluginState.installed.filter { it.enabled && it.audioSource != null } +
                com.myt.cover.plugin.PluginPlatformAudio.cached()
        }
    private val audioPluginShowsById = LinkedHashMap<String, Show>()
    private val audioPluginEpisodesByIdMap = LinkedHashMap<String, Episode>()
    private var audioLibraryRev by mutableStateOf(0)

    val audioPluginShows: List<Show>
        get() { audioLibraryRev; return audioPluginShowsById.values.toList() }

    val audioPluginEpisodes: List<Episode>
        get() { audioLibraryRev; return audioPluginEpisodesByIdMap.values.toList() }

    internal fun audioPluginShowMap(): Map<String, Show> { audioLibraryRev; return audioPluginShowsById }

    internal fun audioPluginEpisodeMap(): Map<String, Episode> { audioLibraryRev; return audioPluginEpisodesByIdMap }

    internal fun audioPluginEpisodesByShowMap(): Map<String, List<Episode>> {
        audioLibraryRev
        return audioPluginEpisodesByIdMap.values.groupBy { it.showId }
    }

    internal val mediaProvider: MediaProvider
        get() = MediaProviders.current()

    internal val mediaHomeController: MediaHomeController by lazy {
        MediaHomeController(
            scope = viewModelScope,
            onPlayTrack = { track, url -> playMusicTrack(track, url) },
            onToast = { msg -> toast(msg) },
            contextProvider = { getApplication() },
            mediaProvider = mediaProvider,
        )
    }

    // 全局搜索的媒体命中：由当前 MediaProvider 提供，与媒体首页自身搜索状态分开。
    var mediaSearchQuery by mutableStateOf("")
        private set
    var mediaSearchHits by mutableStateOf<List<MediaTrack>>(emptyList())
        private set
    var mediaSearchArtists by mutableStateOf<List<MediaArtist>>(emptyList())
        private set
    var mediaSearchAlbums by mutableStateOf<List<MediaAlbum>>(emptyList())
        private set
    var mediaSearchLoading by mutableStateOf(false)
        private set
    var mediaSearchError by mutableStateOf<String?>(null)
        private set
    var mediaDetail by mutableStateOf<MediaCollectionDetail?>(null)
        private set
    private var mediaSearchGen = 0
    private var mediaDetailGen = 0

    fun searchMedia(term: String) {
        val q = term.trim()
        val gen = ++mediaSearchGen
        mediaSearchQuery = q
        closeMediaDetail()
        if (q.isEmpty()) {
            mediaSearchHits = emptyList()
            mediaSearchArtists = emptyList()
            mediaSearchAlbums = emptyList()
            mediaSearchLoading = false
            mediaSearchError = null
            return
        }
        if (!mediaProvider.available()) {
            mediaSearchQuery = ""
            mediaSearchHits = emptyList()
            mediaSearchArtists = emptyList()
            mediaSearchAlbums = emptyList()
            mediaSearchLoading = false
            mediaSearchError = null
            return
        }
        mediaSearchLoading = true
        mediaSearchError = null
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { mediaProvider.searchAll(getApplication(), q) }
            }
            if (gen != mediaSearchGen) return@launch
            mediaSearchLoading = false
            res.onSuccess { result ->
                mediaSearchHits = result.tracks
                mediaSearchArtists = result.artists
                mediaSearchAlbums = result.albums
                mediaSearchError = null
            }.onFailure { e ->
                mediaSearchHits = emptyList()
                mediaSearchArtists = emptyList()
                mediaSearchAlbums = emptyList()
                mediaSearchError = friendlyMediaSearchError(e.message.orEmpty())
            }
        }
    }

    /** 插件透传的底层宿主错误（域名解析/连接失败/堆栈）不直接展示给用户，只保留可行动的一句话。 */
    private fun friendlyMediaSearchError(raw: String, fallback: String = "音乐检索失败，请稍后重试"): String {
        val text = raw.lowercase()
        return when {
            text.contains("域名解析") || text.contains("lookup") || text.contains("network") ||
                text.contains("connect") || text.contains("timeout") || text.contains("offline") -> "网络不可用，请检查网络后重试"
            else -> fallback
        }
    }

    fun openMusicArtist(provider: String, id: String, name: String, coverUrl: String, subtitle: String) {
        openMediaDetail("artist", provider, id, name, coverUrl, subtitle)
    }

    fun openMusicAlbum(provider: String, id: String, name: String, coverUrl: String, subtitle: String) {
        openMediaDetail("album", provider, id, name, coverUrl, subtitle)
    }

    private fun openMediaDetail(kind: String, provider: String, id: String, name: String, coverUrl: String, subtitle: String) {
        val gen = ++mediaDetailGen
        if (!mediaProvider.available()) {
            mediaDetail = null
            return
        }
        mediaDetail = MediaCollectionDetail(
            kind = kind,
            provider = provider,
            id = id,
            name = name,
            coverUrl = coverUrl,
            subtitle = subtitle,
            loading = true,
        )
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    if (kind == "artist") {
                        mediaProvider.artistTracks(getApplication(), provider, id)
                    } else {
                        mediaProvider.albumTracks(getApplication(), provider, id)
                    }
                }
            }
            if (gen != mediaDetailGen) return@launch
            res.onSuccess { tracks ->
                mediaDetail = mediaDetail?.copy(tracks = tracks, loading = false, error = null)
            }.onFailure { e ->
                mediaDetail = mediaDetail?.copy(
                    tracks = emptyList(),
                    loading = false,
                    error = friendlyMediaSearchError(e.message.orEmpty(), "加载失败，请稍后重试"),
                )
            }
        }
    }

    fun closeMediaDetail() {
        mediaDetailGen += 1
        mediaDetail = null
    }

    fun playMediaDetailTrack(key: String) {
        if (!mediaProvider.available()) return
        val detail = mediaDetail ?: return
        val hits = detail.tracks
        val index = hits.indexOfFirst { mediaProvider.searchKey(it) == key }
        if (index < 0) {
            toast("歌曲结果已失效，请重新搜索")
            return
        }
        mediaHomeController.playFrom(hits, index)
    }

    fun playMediaSearchHit(key: String) {
        if (!mediaProvider.available()) return
        val hits = mediaSearchHits
        val index = hits.indexOfFirst { mediaProvider.searchKey(it) == key }
        if (index < 0) {
            toast("歌曲结果已失效，请重新搜索")
            return
        }
        // 播放队列 = 本次音乐搜索结果，起播后可在播放页继续下一首 / 切换模式。
        mediaHomeController.playFrom(hits, index)
    }

    private fun registerMusicEpisode(track: MediaTrack, stream: String): Episode {
        val providerLabel = when (track.provider) {
            "netease" -> "网易云音乐"
            "qq" -> "QQ 音乐"
            else -> "音乐"
        }
        val showLabel = if (track.artist.isBlank()) providerLabel else "$providerLabel · ${track.artist}"
        val rawShow = mediaShowId(track.provider, track.artist)
        val showId = if (rawShow.length <= 120) rawShow else rawShow.take(120)
        val existingShow = audioPluginShowsById[showId]
        val show = if (existingShow == null) {
            Show(
                id = showId, slug = showId, name = showLabel.take(80), host = "", freq = "", cat = "",
                c1 = 0xFF2E7D7B, c2 = 0xFF1F5F5D, mono = providerLabel.take(2), unread = 0,
                description = track.album, latestDurationSec = 0, external = true,
                imageUrl = track.coverUrl,
            ).also { audioPluginShowsById[showId] = it }
        } else if (existingShow.imageUrl != track.coverUrl) {
            // 同一歌手的合集/歌单里每首歌封面可能不同，节目封面必须跟当前曲目刷新，
            // 否则迷你条与播放页会一直停在第一次播放时的旧专辑封面。
            existingShow.copy(imageUrl = track.coverUrl).also { audioPluginShowsById[showId] = it }
        } else {
            existingShow
        }
        val id = mediaEpisodeId(track.provider, track.id)
        val ep = Episode(
            id = id, showId = show.id, title = track.title.ifBlank { "未命名" }, dateLabel = "",
            durationSec = track.duration.coerceAtLeast(0), audioUrl = stream, description = track.artist,
            external = true, artworkUrl = track.coverUrl,
        )
        if (audioPluginEpisodesByIdMap.size >= 240 && id !in audioPluginEpisodesByIdMap) {
            audioPluginEpisodesByIdMap.keys.firstOrNull()?.let { audioPluginEpisodesByIdMap.remove(it) }
        }
        audioPluginEpisodesByIdMap[id] = ep
        audioLibraryRev += 1
        return ep
    }

    fun playMusicTrack(track: MediaTrack, stream: String): String {
        if (!mediaProvider.available()) return ""
        val ep = registerMusicEpisode(track, stream)
        playEpisode(ep)
        toast("正在播放：${ep.title.take(24)}")
        return ep.id
    }

    internal val audioSourcesController: AudioSourcesController by lazy {
        AudioSourcesController(
            scope = viewModelScope,
            pluginsProvider = { audioSourcePlugins },
            onPlayWork = { plugin, work -> playAudioWork(plugin, work) },
            onPlayTrack = { plugin, work, track -> playAudioTrack(plugin, work, track) },
            onToast = { msg -> toast(msg) },
            contextProvider = { getApplication() },
        )
    }

    private fun audioShowFor(plugin: InstalledPlugin, artist: String): Show {
        val a = artist.trim()
        val id = buildString {
            append("audioplugin:").append(plugin.id)
            if (a.isNotEmpty()) append(':').append(a.hashCode().toUInt().toString(16))
        }
        return audioPluginShowsById.getOrPut(id) {
            val label = if (a.isEmpty()) plugin.name else "${plugin.name} · $a"
            Show(
                id = id, slug = id, name = label.take(80), host = "", freq = "", cat = "",
                c1 = 0xFF2E7D7B, c2 = 0xFF1F5F5D, mono = plugin.name.take(2), unread = 0,
                description = plugin.description, latestDurationSec = 0, external = true,
            )
        }
    }

    private fun registerAudioEpisode(
        plugin: InstalledPlugin, work: AudioWork, trackId: String, title: String,
        artist: String, desc: String, stream: String, seconds: Int?, cover: String,
    ): Episode? {
        if (!stream.startsWith("https://")) return null
        val show = audioShowFor(plugin, artist)
        val rawId = "audioplugin:${plugin.id}:${work.id}:$trackId"
        val id = if (rawId.length <= 180) rawId else rawId.take(180)
        val ep = audioPluginEpisodesByIdMap[id] ?: Episode(
            id = id, showId = show.id, title = title.ifBlank { "未命名" }, dateLabel = "",
            durationSec = (seconds ?: 0).coerceAtLeast(0), audioUrl = stream, description = desc,
            external = true, artworkUrl = cover.ifBlank { work.cover },
        )
        // 控制会话内合成条目数量，避免长时间搜索播放无限增长。
        if (audioPluginEpisodesByIdMap.size >= 240 && id !in audioPluginEpisodesByIdMap) {
            val oldest = audioPluginEpisodesByIdMap.keys.firstOrNull()
            if (oldest != null) audioPluginEpisodesByIdMap.remove(oldest)
        }
        audioPluginEpisodesByIdMap[id] = ep
        audioLibraryRev += 1
        return ep
    }

    fun playAudioWork(plugin: InstalledPlugin, work: AudioWork) {
        val ep = registerAudioEpisode(
            plugin, work, work.id, work.title, work.artist, work.album, work.stream,
            work.durationSeconds, work.cover,
        )
        if (ep == null) { toast("该音源没有返回可播放地址"); return }
        playEpisode(ep)
        toast("正在播放：${ep.title.take(24)}")
    }

    fun playAudioTrack(plugin: InstalledPlugin, work: AudioWork, track: AudioTrack) {
        val desc = if (work.artist.isBlank()) work.title else "${work.title} · ${work.artist}"
        val ep = registerAudioEpisode(
            plugin, work, track.id, track.title, work.artist, desc, track.stream,
            track.durationSeconds, track.cover.ifBlank { work.cover },
        )
        if (ep == null) { toast("该音轨没有可播放地址"); return }
        playEpisode(ep)
        toast("正在播放：${ep.title.take(24)}")
    }
    // ---------- 数据管理：自动备份与 WebDAV 跨设备同步 ----------
    // 状态与任务在 BackupSyncController；这里保留 Compose 可观察镜像与 UI 兼容只读属性。
    private var backupSyncState by mutableStateOf(
        BackupSyncState(
            autoBackup = prefs.autoBackup, lastBackupDate = prefs.lastBackupDate,
            syncEnabled = prefs.syncEnabled, webDavUrl = prefs.webDavUrl,
            webDavUser = prefs.webDavUser, lastSyncAt = prefs.lastSyncAt,
        )
    )
        private set
    private val backupSyncPrefs = AndroidBackupSyncPrefs(prefs)
    private val backupSyncGateway: AndroidBackupSyncGateway by lazy {
        AndroidBackupSyncGateway(getApplication(), webDavSecretStore)
    }
    private val backupSyncController: BackupSyncController by lazy {
        BackupSyncController(
            scope = viewModelScope, gateway = backupSyncGateway,
            prefs = backupSyncPrefs, snapshot = { currentSyncSnapshot() },
            applySnapshot = { merged -> applyMergedSnapshot(merged) }, toast = { msg -> toast(msg) },
            onChange = { backupSyncState = it }, initial = backupSyncState,
        )
    }
    val autoBackup: Boolean get() = backupSyncState.autoBackup
    val lastBackupDate: String get() = backupSyncState.lastBackupDate
    val backupCount: Int get() = backupSyncState.backupCount
    val syncEnabled: Boolean get() = backupSyncState.syncEnabled
    val webDavUrl: String get() = backupSyncState.webDavUrl
    val webDavUser: String get() = backupSyncState.webDavUser
    val webDavHasPassword: Boolean get() = backupSyncState.webDavHasPassword
    val webDavSaving: Boolean get() = backupSyncState.webDavSaving
    val syncBusy: Boolean get() = backupSyncState.syncBusy
    val syncMessage: String? get() = backupSyncState.syncMessage
    val lastSyncAt: Long get() = backupSyncState.lastSyncAt
    val webDavConfigured: Boolean get() = backupSyncState.webDavConfigured
    val webDavLabel: String get() = backupSyncState.webDavLabel
    // ---------- 文字稿 / 悬浮字幕模块（委托 FloatingSubtitleController） ----------
    private var floatingState by mutableStateOf(
        FloatingSubtitleState(
            transcriptModule = prefs.moduleTranscript, floatModule = prefs.moduleFloat,
        )
    )
        private set
    private val floatingPrefs = AndroidFloatingSubtitlePrefs(prefs)
    private val floatingGateway: AndroidFloatingGateway by lazy { AndroidFloatingGateway(getApplication()) }
    internal val floatingController: FloatingSubtitleController by lazy {
        FloatingSubtitleController(
            gateway = floatingGateway, prefs = floatingPrefs,
            playbackState = { playbackState }, episodeById = { id -> episode(id) },
            currentEpisode = { currentEpisode() }, showNameOf = { id -> show(id)?.name.orEmpty() },
            transcriptEpisodeId = { transcriptCacheState.episodeId },
            transcriptState = { transcriptState }, transcriptLines = { id -> transcriptLinesFor(id) },
            ensureTranscript = { id -> ensureTranscript(id) }, elapsedSec = { ep -> elapsedSecFor(ep) },
            bilingual = { bilingual }, toast = { msg -> toast(msg) },
            onChange = { floatingState = it }, initial = floatingState,
        )
    }
    val moduleTranscript: Boolean get() = floatingState.transcriptModule
    val moduleFloat: Boolean get() = floatingState.floatModule

    // ---------- 实时识别（播放中提前识别，只在本次会话显示，不写回文字稿） ----------
    private var liveAsrState by mutableStateOf(LiveAsrState())
        private set
    private val liveAsrEngine: AndroidLiveAsrEngine by lazy {
        AndroidLiveAsrEngine(liveModelDir()) {
            asrRepository.isModelReady()
        }
    }
    /** 直播电台用：从播放器音频输出抽头取 PCM（不再开第二条网络连接，HLS / ICY 流都能识别）。 */
    private val liveTapAsrEngine: AndroidTapLiveAsrEngine by lazy {
        AndroidTapLiveAsrEngine(liveModelDir()) {
            asrRepository.isModelReady()
        }
    }
    private fun liveModelDir() = java.io.File(java.io.File(getApplication<Application>().filesDir, "vosk"), "model")
    internal val liveAsrController: LiveAsrController by lazy {
        LiveAsrController(
            engine = liveAsrEngine,
            currentEpisode = { currentEpisode() },
            audioUrlFor = { ep -> mediaUrlFor(ep) },
            playbackState = { playbackState },
            ensurePlayingAndAnchorSec = { ep -> ensurePlayingForLive(ep) },
            leadSecs = { prefs.advanceSecs },
            moduleOn = { settingsController.state.moduleLiveAsr },
            copyToClipboard = { text -> copyTextToClipboard(text) },
            toast = { msg -> toast(msg) },
            postToMain = { block -> mainHandler.post(block) },
            onChange = { liveAsrState = it },
            initial = liveAsrState,
            radioEngine = liveTapAsrEngine,
            currentStation = { liveStation() },
            radioMediaId = { station -> radioController.mediaId(station) },
            ensurePlayingForStation = { station -> ensurePlayingForRadioLive(station) },
            fallbackEngine = liveTapAsrEngine,
        )
    }
    val liveOn: Boolean get() = liveAsrState.on
    val liveEpisodeId: String? get() = liveAsrState.episodeId
    val liveStream: Boolean get() = liveAsrState.stream
    val liveTapped: Boolean get() = liveAsrState.tapped
    val liveErr: Boolean get() = liveAsrState.err
    val liveText: String get() = liveAsrState.text
    val liveLines: List<LiveLine> get() = liveAsrState.lines
    /** 与播放头同步的可见识别行：提前量只用于预识别缓存，未播到的句子不显示给界面。 */
    val liveVisibleLines: List<LiveLine> get() {
        val st = liveAsrState
        if (!st.on || st.stream || st.tapped) return st.lines
        val pb = playbackState
        val posSec = if (pb.currentMediaId == st.episodeId) pb.positionMs / 1000.0 else 0.0
        return LiveAsrRules.visibleLines(st.lines, posSec)
    }
    /** 当前播放位置对应的实时字幕句（已同步，不含提前量）。 */
    val liveHeadline: String get() = liveVisibleLines.lastOrNull()?.text.orEmpty()
    val liveAheadSec: Double get() = liveAsrState.aheadSec
    val liveProgress: Float get() = liveAsrState.progress

    private fun ensurePlayingForLive(ep: Episode): Double {
        val snap = playbackState
        if (snap.currentMediaId == ep.id && !snap.ended) {
            // 同一集只是暂停：直接续播，锚点用当前播放位置。
            playback.play()
            return snap.positionMs.coerceAtLeast(0L) / 1000.0
        }
        val startMs = PlaybackRules.startPositionMs(
            savedMs = progressMs(ep),
            durationMs = ep.durationSec * 1000L,
            fromBeginning = false,
            skipIntro = skipIntro,
        )
        playbackCoordinator.playEpisode(ep, fromBeginning = false)
        return startMs.coerceAtLeast(0L) / 1000.0
    }

    /** 直播电台开启实时识别时：同一台暂停就续播，否则切到该台直播流。 */
    private fun ensurePlayingForRadioLive(station: RadioStation) {
        val snap = playbackState
        val mediaId = radioController.mediaId(station)
        if (snap.currentMediaId == mediaId && !snap.ended) {
            playback.play()
        } else {
            playStation(station)
        }
    }

    private fun copyTextToClipboard(text: String) {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("实时识别", text))
    }
    var subscriptions by mutableStateOf(prefs.subscriptions)
        private set
    /** 更新日历隐藏的节目 id；空 = 所有已订阅节目都显示。 */
    var calendarHiddenShows by mutableStateOf(prefs.calendarHiddenShows)
        private set
    /** 表现力首页模块顺序（始终包含全部模块，含已关闭项）。 */
    var homeModuleOrder by mutableStateOf(HomeLayoutRules.normalizeOrder(HomeLayoutRules.parseOrder(prefs.homeModuleOrder)))
        private set
    /** 表现力首页已关闭的模块（含默认关闭的新模块；升级时按迁移版本并入默认关闭集合）。 */
    var homeModuleHidden by mutableStateOf(run {
        val stored = HomeLayoutRules.parseHidden(prefs.homeModuleHidden)
        val version = prefs.homeModuleDefaultsVersion
        if (version < HomeLayoutRules.HIDDEN_DEFAULTS_VERSION) {
            val migrated = HomeLayoutRules.migrateHidden(stored, version)
            prefs.homeModuleHidden = HomeLayoutRules.encodeHidden(migrated)
            prefs.homeModuleDefaultsVersion = HomeLayoutRules.HIDDEN_DEFAULTS_VERSION
            migrated
        } else {
            stored
        }
    })
        private set
    /** 表现力首页模块样式变体（只含非默认样式）。 */
    var homeModuleStyles by mutableStateOf(HomeLayoutRules.parseStyles(prefs.homeModuleStyles))
        private set
    /** 表现力底栏页签顺序（始终包含全部页签，含已隐藏项）。 */
    var dockOrder by mutableStateOf(DockLayoutRules.parseOrder(prefs.dockOrder))
        private set
    /** 表现力底栏已隐藏的页签（播客固定显示，不进入隐藏集合）。 */
    var dockHidden by mutableStateOf(DockLayoutRules.parseHidden(prefs.dockHidden))
        private set
    /** 表现力底栏独立搜索圆钮是否显示。 */
    var dockSearchVisible by mutableStateOf(prefs.dockSearchVisible)
        private set
    var favorites by mutableStateOf(prefs.favorites)
        private set

    // ---------- 摘录本 / 精听四步 / 笔记书签 / 队列 / 收件箱 / 生词本（委托 NotesController） ----------
    // 以下 JSON 偏好在启动 IO 阶段 hydrate（首帧先空集合占位，Compose 自动刷新），不在主线程构造期解码。
    private var notesState by mutableStateOf(NotesState(intensiveCollapsed = prefs.intensiveCollapsed))
        private set
    private val notesPrefs = AndroidNotesPrefs(prefs)
    private val notesGateway: AndroidNotesGateway by lazy { AndroidNotesGateway(getApplication()) }
    internal val notesController: NotesController by lazy {
        NotesController(
            scope = viewModelScope, gateway = notesGateway,
            prefs = notesPrefs, io = Dispatchers.IO,
            episodeById = { id -> episode(id) }, showNameOf = { id -> show(id)?.name.orEmpty() },
            transcriptLines = { id -> transcriptLinesFor(id) }, elapsedSec = { ep -> elapsedSecFor(ep) },
            onJump = { ep, ms ->
                if (screen != Screen.EpisodeDetail(ep.id)) navigate(Screen.EpisodeDetail(ep.id))
                val state = playbackState
                if (state.currentMediaId == ep.id && !state.ended) {
                    selectedEpisodeId = ep.id
                    seekTo(ms)
                } else {
                    playAndSeek(ep, ms)
                }
            },
            onStartRepeatCurrent = { ep, lines, loops -> startRepeatCurrent(ep, lines, loops) },
            toast = { msg -> toast(msg) }, onChange = { notesState = it },
            initial = notesState,
        )
    }
    val excerpts: List<Excerpt> get() = notesState.excerpts
    val notes: List<NoteItem> get() = notesState.notes
    val bookmarks: List<BookmarkItem> get() = notesState.bookmarks
    val queueIds: List<String> get() = notesState.queueIds
    val inboxReadIds: Set<String> get() = notesState.inboxReadIds
    val inboxRemovedIds: Set<String> get() = notesState.inboxRemovedIds
    val vocab: List<VocabItem> get() = notesState.vocab
    val intensiveSteps: Map<String, List<Boolean>> get() = notesState.intensiveSteps
    val intensiveCollapsed: Boolean get() = notesState.intensiveCollapsed
    val intensiveBlind: Boolean get() = notesState.intensiveBlind
    val intensiveNote: String get() = notesState.intensiveNote
    val intensiveScrollSignal: Int get() = notesState.intensiveScrollSignal
    // ---------- 广告跳过 / 当前稿字幕 ----------
    private var adSkipState by mutableStateOf(
        AdSkipState(skipAds = prefs.skipAds, skipLevel = SkipLevel.fromKey(prefs.skipLevel))
    )
        private set
    private val adSkipPrefs = AndroidAdSkipPrefs(prefs)
    internal val adSkipController: AdSkipController by lazy {
        AdSkipController(
            prefs = adSkipPrefs, episodeById = { id -> episode(id) },
            currentEpisode = { currentEpisode() }, transcriptLines = { id -> transcriptLinesFor(id) },
            elapsedSec = { ep -> elapsedSecFor(ep) }, aiAdRanges = { id -> aiAdRanges[id].orEmpty() },
            playbackState = { playbackState },
            onJump = { ep, target ->
                val state = playbackState
                if (state.currentMediaId == ep.id && !state.ended) {
                    selectedEpisodeId = ep.id
                    seekTo(target)
                } else {
                    playAndSeek(ep, target)
                }
            },
            onAutoSkip = { id, toMs ->
                playback.seekTo(toMs)
                putProgress(id, toMs)
            },
            toast = { msg -> toast(msg) }, onChange = { adSkipState = it },
            initial = adSkipState,
        )
    }
    val skipAds: Boolean get() = adSkipState.skipAds
    val skipLevel: SkipLevel get() = adSkipState.skipLevel
    val adEdits: Map<String, AdEdit> get() = adSkipState.edits
    val adMark: Pair<String, Float>? get() = adSkipState.mark

    // ---------- 在线 AI 能力（多服务商：广告语义扫描 / 章节 / 问答 / 生词释义） ----------
    // 状态与任务在 AIController；这里保留 Compose 可观察镜像与 UI 兼容只读属性。
    private var aiState by mutableStateOf(
        run {
            val provider = AiProviders.byId(prefs.aiProvider)
            AiState(
                provider = provider.id,
                model = prefs.aiModel,
                baseUrl = AiPrefsCodec.get(prefs.aiBaseUrlsJson, provider.id).ifBlank { provider.defaultBaseUrl },
            )
        }
    )
        private set
    private val aiPrefs = AndroidAiPrefs(prefs)
    private val aiGateway: AndroidAiGateway by lazy { AndroidAiGateway(getApplication()) }
    internal val aiController: AIController by lazy {
        AIController(
            scope = viewModelScope, gateway = aiGateway,
            prefs = aiPrefs, io = Dispatchers.IO,
            episodeInfo = { id -> episode(id)?.let { AiEpisode(it.title, it.durationSec) } },
            transcriptLines = { id -> transcriptLinesFor(id) },
            askSearch = { id, q ->
                val lines = transcriptLinesFor(id)
                if (lines.isEmpty()) emptyList() else EpisodeAsk.searchLines(lines, q).take(EpisodeAsk.HIT_ROWS)
            },
            toast = { msg -> toast(msg) }, onChange = { aiState = it },
            onChaptersGenerated = { id, chapters ->
                externalFeedsController.putChapters(
                    id,
                    ChapterLoadState(
                        chapters = chapters, origin = "${AiProviders.byId(aiState.provider).label} 生成（AI 章节）",
                        checked = true,
                    )
                )
            },
            cancelChapterLoad = { id -> externalFeedsController.cancelChapterLoad(id) }, initial = aiState,
        )
    }
    val aiProvider: String get() = aiState.provider
    val aiProviderLabel: String get() = AiProviders.byId(aiState.provider).label
    val aiBaseUrl: String get() = aiState.baseUrl
    val aiModels: List<String> get() = AiProviders.byId(aiState.provider).models
    val aiKeyOptional: Boolean get() = AiProviders.byId(aiState.provider).keyOptional
    val aiEditableBaseUrl: Boolean get() = AiProviders.byId(aiState.provider).editableBaseUrl
    val aiCustomModel: Boolean get() = AiProviders.byId(aiState.provider).customModel
    val aiModel: String get() = aiState.model
    val aiConfigured: Boolean get() = aiState.configured
    val aiKeyMask: String get() = aiState.keyMask
    val aiKeySaving: Boolean get() = aiState.keySaving
    val aiTesting: Boolean get() = aiState.testing
    val aiTestMessage: String? get() = aiState.testMessage
    val aiAdRanges: Map<String, List<AdRange>> get() = aiState.adRanges
    val aiAdBusyIds: Set<String> get() = aiState.adBusyIds
    val aiAdErrors: Map<String, String> get() = aiState.adErrors
    val aiChapters: Map<String, List<Chapter>> get() = aiState.chapters
    val aiChapterBusyIds: Set<String> get() = aiState.chapterBusyIds
    val aiChapterErrors: Map<String, String> get() = aiState.chapterErrors
    val aiAnswer: AiAnswerState? get() = aiState.answer

    /** 书签 / 笔记跳回阅读页时的目标秒数；ReaderScreen 消费后清空。 */
    var readerJumpTargetSec by mutableStateOf<Double?>(null)
        private set
    var readerJumpSignal by mutableIntStateOf(0)
        private set

    var repeatLoop by mutableStateOf<PlaybackRules.RepeatLoop?>(null)
        private set
    private var repeatEpisodeId: String? = null

    val askQuery: String get() = aiState.askQuery
    val askHits: List<AskHit> get() = aiState.askHits
    val askSearched: Boolean get() = aiState.askSearched
    val askEpisodeId: String? get() = aiState.askEpisodeId

    private var sleepState by mutableStateOf(SleepTimerState())
    val sleepKey: String get() = sleepState.key
    val sleepLabel: String get() = SLEEP_OPTIONS.firstOrNull { it.key == sleepKey }?.label ?: "关"
    private val playbackFlowController: PlaybackFlowController by lazy {
        PlaybackFlowController(
            playbackState = { playbackState }, episodeById = { episode(it) },
            episodesOf = { episodesOf(it) }, liveStationActive = { liveStation() != null },
            progress = { progress }, onProgress = { progress = it },
            saveProgress = { prefs.saveProgress(it) }, autoNext = { autoNext },
            gapless = { gapless }, onPause = { playback.pause() },
            onPlayEpisode = { playEpisode(it) }, onChange = { sleepState = it },
            toast = { msg -> toast(msg) },
            queueIds = { queueIds },
            onDequeue = { id -> notesController.removeFromQueue(id, silent = true) },
            onFinished = { ep -> onEpisodeFinished(ep) },
            onMediaEnded = { ep -> mediaHomeController.onMediaEnded(ep.id) },
        )
    }

    // 字幕状态快照：TranscriptCacheController 的 onChange 写回 Compose 状态，加载完成/失败才能即时刷新界面。
    private var transcriptCacheState by mutableStateOf(TranscriptCacheState())
    val transcriptState: TranscriptUiState get() = transcriptCacheState.transcriptState
    val transcriptCacheInfo: CacheInfo get() = transcriptCacheState.transcriptCacheInfo
    val coverCacheInfo: CacheInfo get() = transcriptCacheState.coverCacheInfo


    private val listenStatsController: ListenStatsController by lazy {
        ListenStatsController(
            prefs = AndroidListenStatsPrefs(prefs), episodeById = { episode(it) },
            showNameOf = { show(it)?.name ?: "" }, playbackState = { playbackState },
            onChange = { listenLog = it }, initial = listenLog,
        )
    }
    private val progressController: ProgressController by lazy {
        ProgressController(
            prefs = AndroidProgressPrefs(prefs), episodeById = { episode(it) },
            playbackState = { playbackState }, progress = { progress },
            onProgress = { progress = it }, onProgressEntry = { id, pos -> putProgress(id, pos) },
            persistListenLog = { listenStatsController.persist() },
        )
    }
    private val transcriptCacheController: TranscriptCacheController by lazy {
        TranscriptCacheController(
            scope = viewModelScope, gateway = AndroidTranscriptCacheGateway(transcriptRepository, coverRepository),
            episodeById = { episode(it) }, toast = { msg -> toast(msg) },
            onClearAsrMemo = { asrController.clearCacheMemo() }, onChange = { transcriptCacheState = it },
            postMain = { block -> mainHandler.post(block) },
        )
    }

    private data class BootData(
        val aiApiKey: String?,
        val webDavPassword: String?,
        val radioFavorites: List<RadioStation>,
        val radioCustomStations: List<RadioStation>,
        val asrModelReady: Boolean,
        val asrModelSize: Long,
        val listenLog: ListenLog,
        val backupCount: Int,
        val installedPlugins: List<InstalledPlugin>,
        val localFiles: List<LocalAudio>,
        val externalFeedUrls: List<String>,
        val chartFeedUrls: Map<String, String>,
        val downloaded: DownloadsSnapshot,
        val excerpts: List<Excerpt>,
        val notes: List<NoteItem>,
        val bookmarks: List<BookmarkItem>,
        val queueIds: List<String>,
        val inboxReadIds: Set<String>,
        val inboxRemovedIds: Set<String>,
        val vocab: List<VocabItem>,
        val adEdits: Map<String, AdEdit>,
        val aiAdRanges: Map<String, List<AdRange>>,
        val aiChapters: Map<String, List<Chapter>>,
        val intensiveSteps: Map<String, List<Boolean>>,
        val overlayGranted: Boolean,
    )

    private var hydrated = false
    private var firstFrameDrawn = false
    private var bootTailStarted = false

    /** 系统内存压力：释放可重建的位图缓存，防止退后台/高内存压力下被 LMK 或 OOM 杀掉。 */
    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            val pressure = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
            if (!pressure) return
            StartupTrace.mark("trim.level$level")
            runCatching { coverRepository.trimMemory() }
            runCatching { chartsGatewayRef?.trimMemory() }
            runCatching { RadioArtworkLoader.trimMemory() }
            runCatching { com.myt.cover.feature.media.MediaArtworkLoader.trimMemory() }
            // 电台完整目录 3.8 万台在堆上约 20MB：退后台 / 内存吃紧时释放（磁盘缓存保留，回前台按标记自动重载）；
            // 正常退后台且正在播电台时不释放，避免切回来还要重读一遍目录。未进过电台页则不创建控制器。
            runCatching {
                if (radioGatewayRef != null) {
                    radioController.trimMemory(
                        keepPlayingCatalog = level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
                    )
                }
            }
        }

        override fun onLowMemory() {
            onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit
    }

    init {
        StartupTrace.mark("ViewModel.init")
        getApplication<Application>().registerComponentCallbacks(memoryCallbacks)
        // 明确的进度跳转（拖动/跳句/广告跳过/循环）→ 实时识别重锚解码与识别器；不做位置差值猜测，避免缓冲追赶误判。
        playback.onSeek = { posMs -> liveAsrController.onSeek(posMs) }
        // 系统通知 / 锁屏 / 蓝牙切歌键：MediaSession 只有单个 MediaItem，由宿主队列接手上一首/下一首。
        PlaybackService.transportSkipHandler = transportSkipHandler
        val app = getApplication<Application>()
        // 目录加载不依赖偏好水合，尽早启动；PlaybackService 改为首次起播/切台时由 PlaybackController 惰性连接。
        reload()
        // 冷启动：偏好 JSON 解码、Keystore 解密、模型/备份/下载/插件目录扫描全部在 IO 线程完成，
        // 首帧先用空集合占位，hydrate 完成后一次性贴回 Compose 状态。
        viewModelScope.launch {
            val boot = withContext(Dispatchers.IO) {
                // 主题偏好（myt_expressive）与主偏好 XML 的首次磁盘加载也放到这里：
                // 否则 ExpressivePrefs.ensure 在首帧组合里、initNetRoute 在 ViewModel.init 主线程上各自同步读一次盘。
                runCatching { ExpressivePrefs.ensure(app) }
                // 表现力主题字体（Poppins）在 IO 线程预热：TypefaceCompat/资源解码不占首帧测量与绘制。
                runCatching { androidx.core.content.res.ResourcesCompat.getFont(app, R.font.poppins_medium) }
                runCatching { settingsController.initNetRoute() }
                RadioArtworkLoader.initDisk(app.cacheDir)
                com.myt.cover.feature.media.MediaArtworkLoader.initDisk(app.cacheDir)
                // 冷启动期在 IO 线程预热共享 Rust 内核（.so 映射 + ABI 查询），主线程不等待加载。
                @Suppress("UNUSED_EXPRESSION") runCatching { com.myt.cover.rust.RustCore.available }
                prefs.migrateSchemaIfNeeded()
                val storedAiKey = runCatching { aiGateway.loadKey(prefs.aiProvider) }.getOrNull()
                val localAll = LocalFilesCodec.decode(prefs.localFilesJson)
                val localFiltered = localAll.filter { File(it.audioPath).isFile }
                if (localFiltered.size != localAll.size) {
                    prefs.localFilesJson = LocalFilesCodec.encode(localFiltered)
                }
                val installed = pluginController.scanInstalled()
                val ready = asrGateway.isModelReady()
                BootData(
                    aiApiKey = storedAiKey,
                    webDavPassword = runCatching { webDavSecretStore.load() }.getOrNull(),
                    radioFavorites = runCatching { RadioParsing.decodeStations(prefs.radioFavoritesJson) }.getOrDefault(emptyList()),
                    radioCustomStations = runCatching { RadioParsing.decodeStations(prefs.radioCustomStationsJson) }.getOrDefault(emptyList()),
                    asrModelReady = ready, asrModelSize = if (ready) asrGateway.modelSizeBytes() else 0L,
                    listenLog = ListenLogCodec.decode(prefs.listenLogJson),
                    backupCount = backupSyncGateway.countBackups(), installedPlugins = installed,
                    localFiles = localFiltered, externalFeedUrls = prefs.externalFeeds,
                    chartFeedUrls = prefs.chartFeedMap, downloaded = downloadsGateway.scan(),
                    excerpts = Excerpts.decode(prefs.excerptsJson), notes = Intensive.decodeNotes(prefs.notesJson),
                    bookmarks = Bookmarks.decode(prefs.bookmarksJson), queueIds = PlayQueue.decode(prefs.queueJson),
                    inboxReadIds = InboxStore.decode(prefs.inboxReadJson),
                    inboxRemovedIds = InboxStore.decode(prefs.inboxRemovedJson),
                    vocab = VocabStore.decode(prefs.vocabJson), adEdits = AdScan.decodeEdits(prefs.adEditsJson),
                    aiAdRanges = AdScan.decodeRanges(prefs.aiAdsJson),
                    aiChapters = AiChapterCodec.decode(prefs.aiChaptersJson),
                    intensiveSteps = Intensive.decodeProgress(prefs.intensiveProgressJson),
                    overlayGranted = if (floatingState.floatModule && floatingState.transcriptModule) {
                        floatingController.canDrawOverlay()
                    } else {
                        true
                    },
                )
            }
            aiController.restore(
                apiKey = boot.aiApiKey,
                provider = prefs.aiProvider,
                adRanges = boot.aiAdRanges,
                chapters = boot.aiChapters,
            )
            floatingController.sanitizeOnBoot(boot.overlayGranted)
            backupSyncController.restore(backupCount = boot.backupCount, webDavPassword = boot.webDavPassword)
            radioController.restoreFavorites(boot.radioFavorites)
            radioController.restoreCustom(boot.radioCustomStations)
            asrController.restore(boot.asrModelReady, boot.asrModelSize)
            listenLog = boot.listenLog.pruned(System.currentTimeMillis())
            pluginController.restore(boot.installedPlugins)
            localFilesController.restore(boot.localFiles)
            externalFeedsController.restore(boot.externalFeedUrls)
            downloadsController.restore(boot.downloaded)
            notesController.restore(
                excerpts = boot.excerpts, notes = boot.notes,
                bookmarks = boot.bookmarks, queueIds = boot.queueIds,
                inboxReadIds = boot.inboxReadIds, inboxRemovedIds = boot.inboxRemovedIds,
                vocab = boot.vocab, intensiveSteps = boot.intensiveSteps,
            )
            adSkipController.restore(boot.adEdits)
            chartsController.restore(boot.chartFeedUrls)
            hydrated = true
            StartupTrace.mark("boot.hydrate")
            maybeRunDeferredBoot()
        }
        startTickLoop()
    }

    /** 首帧已绘制回调（MainActivity onFirstFrame）：订阅源拉取/自动刷新延后到首帧之后再启动。 */
    fun onFirstFrameDrawn() {
        StartupTrace.mark("wall.firstFrame")
        firstFrameDrawn = true
        maybeRunDeferredBoot()
    }

    private fun maybeRunDeferredBoot() {
        if (!hydrated || !firstFrameDrawn || bootTailStarted) return
        bootTailStarted = true
        StartupTrace.mark("boot.tail.start")
        externalFeedUrls.forEach { url -> externalFeedsController.loadFeed(url, force = false, notify = false) }
        maybeAutoRefreshFeeds()
    }

    /** 宿主 onStart：恢复前台节奏（播放中 500ms tick）。 */
    fun onHostStart() {
        hostStarted = true
    }

    /** 宿主 onStop：离开页面后降频；暂停/空闲时不再按 500ms 轮询。 */
    fun onHostStop() {
        hostStarted = false
    }

    /**
     * 播放状态驱动的单循环 tick：仅连接且正在播放时按 500ms（后台 1s）刷新位置并累计进度/日志；
     * 暂停时前台 1s、后台 30s 仅做睡眠定时与自动备份检查，不再空转 playback.refresh()。
     */
    private fun startTickLoop() {
        if (tickJob?.isActive == true) return
        tickJob = viewModelScope.launch {
            while (isActive) {
                val state = playbackState
                val playing = state.connected && state.isPlaying && !state.ended
                val delayMs = when {
                    playing && hostStarted -> 500L
                    playing -> 1_000L
                    hostStarted -> 1_000L
                    else -> 30_000L
                }
                delay(delayMs)
                val live = playbackState.connected && playbackState.isPlaying && !playbackState.ended
                if (live) {
                    playback.refresh()
                    listenStatsController.tick()
                    progressController.tick()
                    floatingController.tick()
                    tickRepeatLoop()
                    adSkipController.tickAutoSkip()
                    playbackFlowController.tickGapless()
                } else {
                    listenStatsController.resetTickClock()
                }
                playbackFlowController.checkSleepTimer()
                tickSleepFade()
                backupSyncController.tickAutoBackup()
                maybeAutoRefreshFeeds()
            }
        }
    }

    /** 仅 DEBUG 构建：配合 `adb ... --es myt_error <msg>` 验证错误页与重试。 */
    fun debugForceError(message: String) {
        if (!BuildConfig.DEBUG) return
        isLoading = false
        loadError = message.ifBlank { "模拟目录读取失败" }
    }

    fun reload() {
        if (!isLoading && loadError == null && data != null) return
        isLoading = true
        loadError = null
        StartupTrace.mark("catalog.load.start")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { catalogRepository.load() }
            }
            result.onSuccess { loaded ->
                data = loaded
                // 旧版本首次启动会自动写入原型的 5 个演示订阅；升级后一次性清掉这组遗留默认值，
                // 但用户自己调整过的订阅集合不动。全新安装本来就没有订阅，保持空白。
                if (!prefs.legacySubscriptionDefaultsCleared) {
                    if (subscriptions == LibraryRules.LEGACY_DEFAULT_SUBSCRIPTIONS) {
                        subscriptions = emptySet()
                        prefs.subscriptions = emptySet()
                    }
                    prefs.legacySubscriptionDefaultsCleared = true
                }
                progress = withContext(Dispatchers.IO) { prefs.loadProgress() }
                backupSyncController.maybeAutoBackup()
                val savedLast = prefs.lastEpisodeId?.takeIf { loaded.episodesById.containsKey(it) }
                // 首次安装还没有播放记录：不默认选中目录首集，避免底部迷你播放条/播放页像是已有内容。
                selectedEpisodeId = savedLast
                StartupTrace.mark("reload.dataReady")
                isLoading = false
                StartupTrace.mark("catalog.loaded")
                resumePendingDownloads()
            }.onFailure { error ->
                loadError = error.message ?: error.javaClass.simpleName
                isLoading = false
                StartupTrace.mark("catalog.failed")
            }
        }
    }

    // ---------- 数据访问（委托 LibraryResolver） ----------
    private val libraryResolver: LibraryResolver by lazy {
        LibraryResolver(
            data = { data }, externalShows = { externalShows },
            externalEpisodesById = { externalEpisodesById }, externalEpisodesByShow = { externalEpisodesByShow },
            chapterStates = { chapterStates }, aiChapters = { aiChapters },
            selectedEpisodeId = { selectedEpisodeId }, playbackState = { playbackState },
            progress = { progress }, subscriptions = { subscriptions },
            favorites = { favorites }, externalFeedUrls = { externalFeedUrls },
            fullFeedEpisodesByShow = { fullFeedEpisodesByShow },
            fullFeedEpisodesById = { fullFeedEpisodesById },
            audioPluginShows = { audioPluginShows },
            audioPluginEpisodesById = { audioPluginEpisodesByIdMap },
            audioPluginEpisodesByShow = { audioPluginEpisodesByShowMap() },
        )
    }
    val shows: List<Show> get() = libraryResolver.shows
    fun show(id: String): Show? = libraryResolver.show(id)
    private fun baseEpisode(id: String): Episode? = libraryResolver.episodeOrNull(id)
    private fun episodeOrNull(id: String): Episode? = libraryResolver.episodeOrNull(id)
    fun episode(id: String): Episode? = libraryResolver.episode(id)
    fun episodesOf(showId: String): List<Episode> = libraryResolver.episodesOf(showId)
    fun currentEpisode(): Episode? = libraryResolver.currentEpisode()
    fun currentShow(): Show? = libraryResolver.currentShow()
    fun isSubscribed(showId: String): Boolean = libraryResolver.isSubscribed(showId)
    fun isFavorite(episodeId: String): Boolean = libraryResolver.isFavorite(episodeId)
    fun isExternalFeed(url: String): Boolean = libraryResolver.isExternalFeed(url)
    fun progressMs(episode: Episode): Long = libraryResolver.progressMs(episode)
    fun progressFraction(episode: Episode): Float = libraryResolver.progressFraction(episode)
    fun isEpisodePlaying(episodeId: String): Boolean = libraryResolver.isEpisodePlaying(episodeId)

    // ---------- 导航 ----------
    fun navigate(target: Screen) {
        if (screen == target) return
        backStack.add(screen)
        screen = target
        isPlayerOpen = false
        if (isMeOpen) {
            reopenMeOnBack = true
            isMeOpen = false
        }
    }

    fun handleBack(): Boolean {
        if (isPlayerOpen) {
            isPlayerOpen = false
            return true
        }
        if (isMeOpen) {
            isMeOpen = false
            reopenMeOnBack = false
            return true
        }
        if (backStack.isNotEmpty()) {
            screen = backStack.removeAt(backStack.lastIndex)
            // M7：从「我的」进入的二级页逐级返回到栈底时恢复 Me 层（含滚动位置）。
            if (reopenMeOnBack && backStack.isEmpty()) {
                reopenMeOnBack = false
                isMeOpen = true
            }
            return true
        }
        return false
    }

    fun openShow(showId: String) = navigate(Screen.ShowDetail(showId))
    fun openEpisode(episodeId: String) {
        // 单集页顶部无搜索按钮，底部保留原型底栏；没有其它单集在播时让底栏胶囊对应当前查看的单集。
        val playingId = playbackState.currentMediaId
        if (playingId == null || playingId == episodeId) {
            selectedEpisodeId = episodeId
        }
        navigate(Screen.EpisodeDetail(episodeId))
    }
    fun openSettings() = navigate(Screen.Settings)
    /** 直接打开指定设置分组；pane 为 SettingsScreen 的 11 组 key（play/reader/theme/...）。 */
    fun openSettingsPane(pane: String?) {
        requestedSettingsPane = pane
        navigate(Screen.Settings)
    }
    fun consumeRequestedSettingsPane(): String? {
        val pane = requestedSettingsPane
        requestedSettingsPane = null
        return pane
    }
    /** 打开发现页；chart=true 时直接展开排行榜面板。 */
    fun openDiscover(chart: Boolean = false) {
        if (!moduleDiscover) {
            toast("发现模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        discoverChartOpen = chart
        navigate(Screen.Discover)
    }

    // ---------- Apple Podcasts 公开 RSS 榜单（委托 ChartsController） ----------
    fun loadChart(region: String = chartRegion, tab: String = chartTab, force: Boolean = false) =
        chartsController.loadChart(region, tab, force)

    fun selectChartRegion(region: String) = chartsController.selectChartRegion(region)

    fun selectChartTab(tab: String) = chartsController.selectChartTab(tab)

    fun isChartSubscribed(entry: ChartEntry): Boolean = chartsController.isChartSubscribed(entry)

    fun subscribeChartEntry(entry: ChartEntry) = chartsController.subscribeChartEntry(entry)

    fun searchOnline(term: String) = chartsController.searchOnline(term)
    fun isOnlineHitSubscribed(hit: com.myt.cover.data.OnlinePodcastHit): Boolean = chartsController.isOnlineHitSubscribed(hit)
    fun subscribeOnlineHit(hit: com.myt.cover.data.OnlinePodcastHit) = chartsController.subscribeOnlineHit(hit)

    suspend fun chartArtwork(url: String): ImageBitmap? = chartsController.artwork(url)
    fun openDownloads() = navigate(Screen.Downloads)
    fun openStats() {
        if (!moduleStats) {
            toast("统计与回顾模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        navigate(Screen.Stats)
    }
    fun openVideo(episodeId: String) {
        if (!moduleVideo) {
            toast("视频播放模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        navigate(Screen.Video(episodeId))
    }
    fun openPluginCards() {
        if (!pluginCardsEnabled) {
            toast("学习卡片已停用，请先打开开关")
            return
        }
        navigate(Screen.PluginCards)
    }
    fun openRadio() = navigate(Screen.Radio)
    /** 底栏「电台」标签：作为平级目的地切过去，不叠返回栈（对齐原型 tab 切换）。 */
    fun openRadioTab() {
        isPlayerOpen = false
        isMeOpen = false
        reopenMeOnBack = false
        backStack.clear()
        screen = Screen.Radio
    }
    fun openExcerpts() {
        if (!moduleNotes) {
            toast("笔记与书签模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        navigate(Screen.Excerpts)
    }
    fun openQueue() = navigate(Screen.Queue)
    fun openInbox() = navigate(Screen.Inbox)

    /** 通知 / 桌面快捷方式 / 小组件触发的页面直达请求（由各主题宿主消费）。 */
    var deepLinkTick by mutableIntStateOf(0)
        private set
    var deepLinkTarget by mutableStateOf<String?>(null)
        private set
    fun consumeDeepLink(target: String) {
        deepLinkTarget = target
        deepLinkTick++
    }
    fun openHistory() = navigate(Screen.History)
    fun openFavorites() = navigate(Screen.Favorites)
    fun openBookmarks() {
        if (!moduleNotes) {
            toast("笔记与书签模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        navigate(Screen.Bookmarks)
    }
    fun openNotes() {
        if (!moduleNotes) {
            toast("笔记与书签模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        navigate(Screen.Notes)
    }
    fun openLocalFiles() {
        if (!moduleLocal) {
            toast("本地文件模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        navigate(Screen.LocalFiles)
    }
    fun openListening() = navigate(Screen.Listening)


    /** 视频页绑定 Media3 PlayerView 用的当前 MediaController。 */
    fun player(): androidx.media3.common.Player? = playback.player()

    fun openRadioLibrary() {
        if (screen == Screen.Radio) {
            isPlayerOpen = false
        } else {
            navigate(Screen.Radio)
        }
    }
    fun toggleDock() {
        dockExpanded = !dockExpanded
    }

    fun collapseDock() {
        dockExpanded = false
    }

    fun recordSearch(term: String) {
        val t = term.trim()
        if (t.isEmpty()) return
        recentSearches = (listOf(t) + recentSearches.filter { it != t }).take(8)
        prefs.recentSearches = recentSearches
    }

    fun removeRecentSearch(term: String) {
        recentSearches = recentSearches.filter { it != term }
        prefs.recentSearches = recentSearches
    }

    fun clearRecentSearches() {
        val n = recentSearches.size
        recentSearches = emptyList()
        prefs.recentSearches = emptyList()
        toast(if (n == 0) "最近搜索已经是空的" else "已清空 $n 条最近搜索")
    }

    fun openMe() {
        reopenMeOnBack = false
        isMeOpen = true
    }

    fun closeMe() {
        reopenMeOnBack = false
        isMeOpen = false
    }

    fun saveMeScroll(index: Int, offset: Int) {
        meScrollIndex = index
        meScrollOffset = offset
    }
    fun openPlayer() {
        if (currentEpisode() != null) isPlayerOpen = true
    }

    fun closePlayer() {
        isPlayerOpen = false
    }

    fun openReader(episodeId: String) {
        openReaderInternal(episodeId, null)
    }

    /** 从书签 / 笔记回到对应单集的阅读页；有秒数时滚到那一句。 */
    fun openReaderAt(episodeId: String, startSec: Double?) {
        openReaderInternal(episodeId, startSec)
    }

    private fun openReaderInternal(episodeId: String, startSec: Double?) {
        if (!moduleTranscript) {
            toast("文字稿与字幕模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        // 阅读页的迷你播放条与句子时间为当前阅读单集服务；从其他单集/书签进入时切过去，避免显示无关节目。
        if (selectedEpisodeId != episodeId) {
            if (playbackState.isPlaying && playbackState.currentMediaId != null && playbackState.currentMediaId != episodeId) {
                playback.pause()
            }
            selectedEpisodeId = episodeId
        }
        navigate(Screen.Reader(episodeId))
        ensureTranscript(episodeId)
        listenStatsController.markRead(episodeId)
        if (startSec != null) {
            readerJumpTargetSec = startSec
            readerJumpSignal += 1
        }
    }

    fun consumeReaderJump() {
        readerJumpTargetSec = null
    }

    /** 打开详情页/播放器时跳到单集详情。 */
    fun openEpisodeAndClosePlayer(episodeId: String) {
        isPlayerOpen = false
        navigate(Screen.EpisodeDetail(episodeId))
    }

    /** 从播放器/底栏播放菜单跳到当前节目详情页，并关闭播放器浮层。 */
    fun openShowAndClosePlayer(showId: String) {
        isPlayerOpen = false
        navigate(Screen.ShowDetail(showId))
    }

    /** 打开单集分享面板（复制单集链接 / 复制当前位置 / 系统分享 / 生成分享卡）。 */
    fun openEpisodeShare(episodeId: String) {
        if (episode(episodeId) != null) shareEpisodeId = episodeId
    }

    fun openCurrentShare() {
        currentEpisode()?.let { shareEpisodeId = it.id }
    }

    fun closeShare() {
        shareEpisodeId = null
    }

    fun playAndOpenPlayer(episode: Episode) {
        if (playbackState.currentMediaId != episode.id) {
            playEpisode(episode)
        }
        openPlayer()
    }

    /** 回到播客 tab（保留播客库当前固定形态，对齐原型底栏不清 libView）。 */
    fun goHome() {
        isPlayerOpen = false
        isMeOpen = false
        reopenMeOnBack = false
        libraryAddSheetOpen = false
        backStack.clear()
        wallSegment = WallSegment.Shows
        screen = Screen.Wall
        homeSignal += 1
    }

    /** 强制回到封面墙本身（底栏长按菜单「封面墙」/ 全部功能「首页」）。 */
    fun showCoverWall() {
        libraryView = "wall"
        prefs.libraryView = "wall"
        goHome()
    }

    /** 切换播客库固定形态：wall / grid / list；不在封面墙时同时回到播客 tab。 */
    fun selectLibraryView(view: String) {
        val value = LibraryRules.normalizeView(view)
        if (isMeOpen) {
            isMeOpen = false
            reopenMeOnBack = false
        }
        if (libraryView != value) {
            libraryView = value
            prefs.libraryView = value
        }
        if (screen != Screen.Wall) {
            isPlayerOpen = false
            isMeOpen = false
            reopenMeOnBack = false
            libraryAddSheetOpen = false
            backStack.clear()
            screen = Screen.Wall
        }
        if (value == "wall") homeSignal += 1
    }

    /** 顶栏网格/列表切换：grid ↔ list。 */
    fun toggleLibraryView() {
        selectLibraryView(if (libraryView == "list") "grid" else "list")
    }

    fun selectLibraryChip(chip: String) {
        val value = LibraryRules.normalizeChip(chip)
        if (libraryChip != value) {
            libraryChip = value
            prefs.libraryChip = value
        }
    }

    fun updateLibraryQuery(query: String) {
        libraryQuery = query
    }

    fun openLibraryAddSheet() {
        libraryAddSheetOpen = true
    }

    fun closeLibraryAddSheet() {
        libraryAddSheetOpen = false
    }

    fun selectWallSegment(segment: WallSegment) {
        wallSegment = segment
    }

    // ---------- 播放（委托 PlaybackCoordinator / PlaybackEventHandler） ----------
    private val playbackEventHandler: PlaybackEventHandler by lazy {
        PlaybackEventHandler(
            onChangeState = { playbackState = it }, syncRadioIcyMetadata = { s, o -> syncRadioIcyMetadata(s, o) },
            onError = { msg -> toast(msg) }, saveProgressNow = { progressController.updateFromPlayback(save = true) },
            onEnded = { playbackFlowController.onPlaybackEnded() },
            syncFloatingSubtitle = { syncFloatingSubtitleService() }, current = { playbackState },
        )
    }
    private val playbackCoordinator: PlaybackCoordinator by lazy {
        PlaybackCoordinator(
            playback = AndroidPlaybackCommands(playback), playbackState = { playbackState },
            currentEpisode = { currentEpisode() }, episodeById = { episode(it) },
            showById = { show(it) }, episodesOf = { episodesOf(it) },
            liveStation = { liveStation() }, radioMediaId = { radioMediaId(it) },
            progressOf = { progressMs(it) }, mediaUrlFor = { mediaUrlFor(it) },
            speed = { speed }, skipIntro = { skipIntro },
            speedForEpisode = { ep -> speedForEpisode(ep) },
            selectedEpisodeId = { selectedEpisodeId }, onSelectEpisode = { selectedEpisodeId = it },
            clearVideoMode = { videoController.clearMode() }, clearRepeat = { clearRepeat() },
            stopRadioSession = { stopRadioSession() }, saveLastEpisode = { prefs.lastEpisodeId = it },
            clearError = { playbackEventHandler.clearError() }, toast = { msg -> toast(msg) },
        )
    }
    private fun onPlaybackState(state: PlaybackUiState) {
        playbackEventHandler.onPlaybackState(state)
        liveAsrController.onPlaybackState(state)
        aodLyricController.onStateChanged()
    }
    private fun syncRadioIcyMetadata(state: PlaybackUiState, old: PlaybackUiState) = radioController.syncIcyMetadata(state, old)
    private fun stopRadioSession() = radioController.stopSession()
    /** 悬浮字幕 FGS 仅在「开关开启 + 正在播放 + 有悬浮窗权限」时驻留；暂停/停止即关闭服务与悬浮窗。 */
    private fun syncFloatingSubtitleService() = floatingController.syncService()
    fun playEpisode(episode: Episode, fromBeginning: Boolean = false) = playbackCoordinator.playEpisode(episode, fromBeginning)
    fun onEpisodePlayClicked(episode: Episode) = playbackCoordinator.onEpisodePlayClicked(episode)
    fun playShowLatest(showId: String) = playbackCoordinator.playShowLatest(showId)
    fun togglePlay() = playbackCoordinator.togglePlay()
    fun retryPlayback() = playbackCoordinator.retryPlayback()
    fun pausePlayback() = playbackCoordinator.pausePlayback()
    fun playAndSeek(episode: Episode, positionMs: Long) = playbackCoordinator.playAndSeek(episode, positionMs)

    // ---------- 离线下载（任务持久化 + 跨进程续传） ----------
    fun localDownloadFile(episodeId: String): java.io.File? =
        downloadsController.localFilePath(episodeId)?.let { java.io.File(it) }

    fun hasLocalAudio(episodeId: String): Boolean = localDownloadFile(episodeId) != null

    private fun mediaUrlFor(episode: Episode): String? {
        return localDownloadFile(episode.id)?.toURI()?.toString() ?: episode.playableUrl
    }

    // ---------- 真实视频（RSS video enclosure，委托 VideoController） ----------
    private val videoController: VideoController by lazy {
        VideoController(
            playback = AndroidPlaybackCommands(playback), playbackState = { playbackState },
            episodeById = { episode(it) }, showById = { show(it) },
            progressOf = { progress[it] ?: 0L }, localDownloadFile = { localDownloadFile(it) },
            skipIntro = { skipIntro }, speed = { speed },
            stopRadio = { stopRadioSession() }, clearRepeat = { clearRepeat() },
            onSelectedEpisode = { selectedEpisodeId = it }, saveLastEpisode = { prefs.lastEpisodeId = it },
            clearError = { playbackEventHandler.clearError() }, toast = { msg -> toast(msg) },
        )
    }
    fun isVideoActive(episodeId: String): Boolean = videoController.isActive(episodeId)
    fun playVideo(episode: Episode, fromBeginning: Boolean = false) = videoController.playVideo(episode, fromBeginning)
    fun toggleVideo(episode: Episode) = videoController.toggleVideo(episode)

    fun isDownloaded(episodeId: String): Boolean = downloadsController.isDownloaded(episodeId)

    fun downloadFraction(episodeId: String): Float? = downloadsController.downloadFraction(episodeId)

    fun downloadedBytes(episodeId: String): Long = downloadsController.downloadedBytes(episodeId)

    fun downloadedTotalBytes(): Long = downloadsController.downloadedTotalBytes()

    fun startDownload(episode: Episode) = downloadsController.startDownload(episode)

    /** 启动时（以及外部 RSS 加载完成后）恢复 tasks.json 里未完成的任务，自动续传 .part。 */
    private suspend fun resumePendingDownloads() = downloadsController.resumePending()

    fun cancelDownload(episodeId: String) = downloadsController.cancelDownload(episodeId)

    fun deleteDownload(episodeId: String) = downloadsController.deleteDownload(episodeId)

    fun clearDownloads() = downloadsController.clearDownloads()

    // ---------- 电台（直播流，委托 RadioController） ----------

    private fun onRadioStateChanged(next: RadioState) {
        val previous = radioState
        radioState = next
        if (next.activeStation == null) {
            lastRadioMetadataKey = null
            aodLyricController.onStateChanged()
            return
        }
        if (previous.activeStation?.id != next.activeStation.id || previous.apiNowPlaying != next.apiNowPlaying || previous.icyNowPlaying != next.icyNowPlaying) {
            if (previous.activeStation?.id != next.activeStation.id ||
                previous.apiNowPlaying?.title != next.apiNowPlaying?.title ||
                previous.apiNowPlaying?.artist != next.apiNowPlaying?.artist ||
                previous.icyNowPlaying?.title != next.icyNowPlaying?.title ||
                previous.icyNowPlaying?.artist != next.icyNowPlaying?.artist
            ) {
                radioLyricTitle = null
            }
            syncRadioPlaybackMetadata(next)
            aodLyricController.onStateChanged()
        }
    }

    /** 当前展示的歌词帧同步为媒体会话标题：系统锁屏媒体卡片（HyperOS / Android 13+）可直接显示歌词。 */
    private fun applyRadioLyricMetadata(frame: XiaomiFocusLyricFrame?) {
        val station = radioState.activeStation ?: return
        val np = RadioNowPlayingRules.merge(radioState.apiNowPlaying, radioState.icyNowPlaying)
        val trackTitle = np?.title.orEmpty().trim()
        val line = frame?.currentLine?.trim().orEmpty()
        val next = if (line.isBlank() || line.equals(trackTitle, ignoreCase = true)) null else line
        if (next == radioLyricTitle) return
        radioLyricTitle = next
        syncRadioPlaybackMetadata()
    }

    /** 台方 API/ICY 曲目变化时同步通知栏与锁屏元数据（含封面），不打断直播流播放。 */
    private fun syncRadioPlaybackMetadata(state: RadioState = radioState) {
        val station = state.activeStation ?: return
        val np = RadioNowPlayingRules.merge(state.apiNowPlaying, state.icyNowPlaying)
        val key = listOf(station.id, np?.title.orEmpty(), np?.artist.orEmpty(), np?.album.orEmpty(), np?.coverUrl.orEmpty(), radioLyricTitle.orEmpty()).joinToString("|")
        if (key == lastRadioMetadataKey) return
        lastRadioMetadataKey = key
        val subtitle = listOf(station.country, station.tags).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "网络电台 · 直播" }
        val title = radioLyricTitle?.takeIf { it.isNotBlank() } ?: np?.title?.takeIf { it.isNotBlank() } ?: station.name
        val artist = when {
            np == null -> subtitle
            np.secondary.isNotBlank() -> np.secondary
            else -> station.name
        }
        playback.updateStreamMetadata(radioMediaId(station), title, artist, np?.coverUrl?.takeIf { it.isNotBlank() } ?: station.favicon)
    }

    fun playStation(station: RadioStation) {
        if (station.url.isBlank()) {
            toast("这个电台没有可用的直播流地址")
            return
        }
        radioController.activate(station)
        videoController.clearMode()
        clearRepeat()
        playbackEventHandler.clearError()
        val subtitle = listOf(station.country, station.tags).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "网络电台 · 直播" }
        // 流地址可能带重定向；Media3 会跟随 HTTP 重定向。
        lastRadioMetadataKey = null
        radioLyricTitle = null
        playback.onStreamFallback = { index, total -> toast("已切换备用线路 ${index + 1}/$total") }
        playback.playStream(
            radioMediaId(station), station.url, station.name, subtitle,
            altUrls = station.playableUrls.drop(1),
        )
        syncRadioPlaybackMetadata()
        isPlayerOpen = true
    }

    fun onStationPlayClicked(station: RadioStation) {
        val live = liveStation()
        if (live != null && live.id == station.id && !playbackState.ended) {
            playback.toggle()
        } else {
            playStation(station)
        }
    }

    /** 手动切换当前电台的下一条线路。 */
    fun switchRadioRoute() {
        val switched = playback.cycleStreamRoute()
        if (switched == null) toast("当前电台只有一条线路") else toast("已切换线路 ${switched.first}/${switched.second}")
    }


    // ---------- 收听统计 ----------
    fun listeningSummary(): ListeningSummary =
        StatsRules.summarize(shows, data?.episodesByShow.orEmpty(), progress)

    /** 本月/本周收听概览（我的月卡与统计页共用同一口径）。 */
    fun listenOverview(): ListenOverview = ListenLogRules.overview(
        log = listenLog, nowMs = System.currentTimeMillis(),
        showNames = shows.associate { it.id to it.name },
    )

    /** 收听历史：按最近收听时间倒序。 */
    fun listenHistory(): List<LastPlayed> = ListenLogRules.history(listenLog)

    /** 手动标为已听 / 未听：已听写入全长进度并记入听完日志；未听清掉进度与历史，使其回到未听列表。 */
    fun setEpisodePlayed(episodeId: String, played: Boolean) {
        val ep = episode(episodeId) ?: return
        val duration = (ep.durationSec * 1000L).coerceAtLeast(0L)
        val next = progress.toMutableMap()
        if (played) {
            next[ep.id] = duration.takeIf { it > 0L } ?: 1L
        } else {
            next.remove(ep.id)
        }
        progress = next
        prefs.saveProgress(progress)
        listenStatsController.setFinished(ep, played)
        if (played) onEpisodeFinished(ep)
        toast(if (played) "已标记为已听" else "已标记为未听")
    }

    /** 批量标为已听 / 未听（节目页 / 收件箱多选）：只落盘一次、只提示一次。 */
    fun setEpisodesPlayed(episodeIds: Collection<String>, played: Boolean) {
        val eps = episodeIds.mapNotNull { episode(it) }
        if (eps.isEmpty()) return
        val next = progress.toMutableMap()
        eps.forEach { ep ->
            if (played) next[ep.id] = (ep.durationSec * 1000L).takeIf { it > 0L } ?: 1L else next.remove(ep.id)
        }
        progress = next
        prefs.saveProgress(progress)
        eps.forEach { listenStatsController.setFinished(it, played) }
        if (played) eps.forEach { onEpisodeFinished(it) }
        toast(if (played) "已标记 ${eps.size} 集为已听" else "已标记 ${eps.size} 集为未听")
    }

    fun isEpisodePlayed(episodeId: String): Boolean {
        val ep = episode(episodeId) ?: return false
        val dur = ep.durationSec * 1000L
        val pos = progress[episodeId] ?: 0L
        return episodeId in listenLog.finished || (dur > 0L && pos >= dur - ListenLog.FINISH_MARGIN_MS)
    }

    /** 统计页点某天柱子后的逐集明细（真实播放毫秒）。 */
    fun listenDayDetail(date: String): List<DayEpisodeUse> = ListenLogRules.dayDetails(listenLog, date)

    fun listenDayEpisodeTitle(id: String): String {
        if (id.startsWith("show:")) {
            val sid = id.removePrefix("show:")
            val name = show(sid)?.name ?: sid
            return "$name（按节目汇总）"
        }
        return episode(id)?.title ?: id
    }

    // ---------- 数据导出 / 导入（本地账号同步） ----------
    private fun currentSyncSnapshot(): SyncSnapshot {
        // 表现力主题开关与外观偏好落在独立偏好文件里：出快照前确保已从磁盘读过
        ExpressivePrefs.ensure(getApplication())
        ThemeStore.ensure(getApplication())
        val look = ExpressivePrefs.look
        return buildSyncSnapshot(
            nowMs = System.currentTimeMillis(), progress = progress, subscriptions = subscriptions, favorites = favorites,
            speed = speed, bilingual = bilingual, autoNext = autoNext, skipIntro = skipIntro, gapless = gapless,
            seekBackSec = seekBackSec, seekForwardSec = seekForwardSec, readerFontSp = readerFontSp,
            readerLead = readerLead, readerParaDp = readerParaDp, autoScroll = autoScroll, wallCols = wallCols, wallpaper = wallpaper,
            tintStrength = tintStrength, skipAds = skipAds, skipLevel = skipLevel, excerpts = excerpts,
            adEdits = adEdits, intensiveSteps = intensiveSteps, intensiveCollapsed = intensiveCollapsed, notes = notes,
            expressiveTheme = ExpressivePrefs.THEME_EXPRESSIVE,
            expressiveAppearance = look.appearance.name,
            expressivePlayerStyle = look.playerStyle.name,
            expressiveTrLang = look.trLang.name,
            expressiveMotion = look.motion,
            expressiveDynamicColor = look.dynamicColor,
            themes = ThemeStore.syncThemes(getApplication()),
            activeThemeId = ThemeStore.state.activeId,
            playerStyleId = ThemeStore.state.playerStyleId,
            lyricStyleId = ThemeStore.state.lyricStyleId,
        )
    }

    fun exportDataJson(): String = backupSyncController.exportDataJson()

    /** 应用导入的同步 JSON：进度取较大值、订阅/收藏并集、偏好以导入文件为准。 */
    fun applySyncJson(raw: String): String = backupSyncController.applySyncJson(raw)

    /** 由 BackupSyncController 合并完成后回填 Compose 状态与偏好落盘。 */
    private fun applyMergedSnapshot(merged: SyncSnapshot) {
        progress = merged.progress
        prefs.saveProgress(progress)
        subscriptions = merged.subscriptions
        prefs.subscriptions = subscriptions
        favorites = merged.favorites
        prefs.favorites = favorites
        applySyncPrefs(merged.prefs)
        ThemeStore.applySyncThemes(
            getApplication(),
            merged.themes,
            merged.activeThemeId,
            merged.playerStyleId,
            merged.lyricStyleId,
        )
    }

    private fun applySyncPrefs(p: SyncPrefs) {
        applySyncPrefsToControllers(p, settingsController, adSkipController, notesController, ::clearRepeat)
        // 主题开关与外观偏好一并回填（导入 / 自动备份 / WebDAV 同步都走这里）
        ExpressivePrefs.applyImportedSync(
            getApplication(),
            theme = p.expressiveTheme,
            appearance = p.expressiveAppearance,
            playerStyle = p.expressivePlayerStyle,
            trLang = p.expressiveTrLang,
            motion = p.expressiveMotion,
            dynamicColor = p.expressiveDynamicColor,
        )
    }

    fun exportToUri(uri: Uri) = backupSyncController.exportToUri(uri.toString())

    fun importFromUri(uri: Uri) = backupSyncController.importFromUri(uri.toString())

    // ---------- 自动备份 / CSV·Markdown 导出 / WebDAV 跨设备同步 ----------
    fun applyAutoBackup(value: Boolean) = backupSyncController.applyAutoBackup(value)

    fun exportListenCsvToUri(uri: Uri) {
        val payload = DataExports.listenCsv(listenLog)
        backupSyncController.exportTextToUri(uri.toString(), payload, "收听记录 CSV（${listenLog.days.size} 天）")
    }

    fun exportNotesMarkdownToUri(uri: Uri) {
        val payload = DataExports.notesMarkdown(notes, bookmarks)
        backupSyncController.exportTextToUri(
            uri.toString(),
            payload,
            "笔记与书签 Markdown（${notes.size} 条笔记 · ${bookmarks.size} 条书签）",
        )
    }

    /**
     * 保存 WebDAV 配置：地址只接受 https 目录且禁止内嵌账号密码；密码用 Keystore 加密。
     * 地址或用户名变更时必须重新输入密码，旧密码会立即清空，绝不复用到新主机。
     */
    fun saveWebDavConfig(urlRaw: String, userRaw: String, passwordRaw: String): Boolean =
        backupSyncController.saveWebDavConfig(urlRaw, userRaw, passwordRaw)

    fun applySyncEnabled(value: Boolean) = backupSyncController.applySyncEnabled(value)

    /** 跨设备同步：下载远端快照 → 与本机合并 → 上传合并结果 → 应用合并结果到本机。 */
    fun syncNow() = backupSyncController.syncNow()

    // ---------- 清除本地数据 ----------
    fun clearListenRecords() {
        clearProgress()
    }

    /**
     * 清除全部本地数据（手动清除）：清空偏好、Keystore 密钥别名、全部私有目录与缓存，
     * 不保留偏好副本（含历史 broken 隔离目录一并删除），最后以 CLEAR_TASK 重启 MainActivity 回到首次安装状态。
     */
    fun wipeAllLocalData() {
        liveAsrController.stopSilent()
        downloadsController.cancelAll()
        backupSyncController.cancelActiveWork()
        aiController.cancelAll()
        transcriptCacheController.cancel()
        localFilesController.cancelActiveWork()
        playback.stopAndClear()
        floatingController.stopService()
        LocalDataWiper(
            app = getApplication(), prefs = prefs,
            clearAiKey = { aiGateway.clearAllKeys() }, clearWebDavSecret = { webDavSecretStore.clear() },
            toast = { msg -> toast(msg) },
        ).wipe(viewModelScope)
    }





    fun asrResultFor(episodeId: String): TranscriptResult? {
        val state = transcriptState
        return if (transcriptCacheState.episodeId == episodeId && state is TranscriptUiState.Ready && state.result.source == com.myt.cover.model.TranscriptSource.ASR) {
            state.result
        } else null
    }



    /** 打开应用时按设置的间隔刷新外部 RSS；间隔为 0 或未到时间时什么也不做。 */
    private fun maybeAutoRefreshFeeds() {
        val hours = prefs.refreshHours
        if (hours <= 0 || externalFeedUrls.isEmpty()) return
        val now = System.currentTimeMillis()
        val last = prefs.lastRefreshAt
        if (last > 0L && now - last < hours * 3600_000L) return
        prefs.lastRefreshAt = now
        externalFeedUrls.forEach { url -> externalFeedsController.loadFeed(url, force = true, notify = false) }
    }

    /** 手动刷新全部外部 RSS；没有外部源时刷新当前内置节目目录提示。 */
    fun refreshAllFeedsNow() {
        if (externalFeedUrls.isEmpty()) {
            toast("还没有外部 RSS 源；内置节目目录随应用打包，无需刷新")
            return
        }
        prefs.lastRefreshAt = System.currentTimeMillis()
        externalFeedUrls.forEach { url -> externalFeedsController.loadFeed(url, force = true, notify = false) }
        toast("正在刷新 ${externalFeedUrls.size} 个外部 RSS 源…")
    }

    fun seekTo(positionMs: Long) {
        val ep = currentEpisode() ?: return
        val max = (playbackState.durationMs.takeIf { it > 0L } ?: (ep.durationSec * 1000L))
        val clamped = positionMs.coerceIn(0L, max)
        if (playbackState.currentMediaId == ep.id) {
            playback.seekTo(clamped)
            putProgress(ep.id, clamped)
        } else if (ep.hasAudio) {
            playAndSeek(ep, clamped)
        }
    }

    fun seekBy(deltaMs: Long) {
        if (playbackState.currentMediaId == null) {
            togglePlay()
            return
        }
        playback.seekBy(deltaMs)
    }

    fun skipEpisode(delta: Int) {
        val ep = currentEpisode() ?: return
        // 音乐单集不按播客节目内单集切歌，交给音乐首页队列（顺序 / 随机 / 单曲循环）。
        if (isMediaId(ep.id)) {
            if (delta >= 0) mediaHomeController.playNext() else mediaHomeController.playPrevious()
            return
        }
        val list = episodesOf(ep.showId)
        val index = list.indexOfFirst { it.id == ep.id }
        if (index < 0) return
        val target = index + delta
        if (target !in list.indices) {
            toast(if (delta > 0) "已经是最后一集" else "已经是第一集")
            return
        }
        playEpisode(list[target])
    }

    /** 通知栏 / 锁屏 / 蓝牙上一首、下一首：电台在所有电台间切换，其余按既定单集/音乐队列语义切歌。 */
    fun skipFromTransport(delta: Int) {
        val station = activeStation
        if (station != null) {
            val list = radioStations.ifEmpty { radioFavorites }
            if (list.size <= 1) return
            val idx = list.indexOfFirst { it.id == station.id }
            val next = list[((idx.coerceAtLeast(0) + delta) + list.size) % list.size]
            playStation(next)
            return
        }
        resolveTransportSkip(delta, expressiveTransportSkip, ::skipEpisode)
    }

    /** 桥接层卸载时摘除自己注册的切歌解析，避免切回经典主题后仍走旧队列。 */
    fun clearExpressiveTransportSkip(handler: (Int) -> Boolean) {
        if (expressiveTransportSkip === handler) expressiveTransportSkip = null
    }

    /** 底栏展开态胶囊右侧的「下一集」：直播时切到下一家电台，点播时切到下一集。 */
    fun skipFromDock() {
        skipFromTransport(1)
    }

    /** 当前活动网络是否 Wi-Fi 或以太网（耳机/未联网时返回 false，由下载策略决定是否拦截）。 */
    private fun isOnUnmeteredTransport(): Boolean {
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    // ---------- 睡眠定时 / 播完接续（委托 PlaybackFlowController） ----------
    fun setSleep(key: String) = playbackFlowController.setSleep(key)
    fun extendSleep(minutes: Int = 5): Boolean = playbackFlowController.extendSleep(minutes)
    val sleepRemainingMs: Long? get() = playbackFlowController.sleepRemainingMs()
    private var lastSleepVolume = 1f

    /** 睡眠定时最后 5 秒音量淡出（仅倒计时模式）；到点 / 关闭定时后由这里恢复主音量 1.0。 */
    private fun tickSleepFade() {
        val remaining = playbackFlowController.sleepRemainingMs()
        val target = if (remaining == null || !sleepFade || !playbackState.isPlaying) {
            1f
        } else if (remaining <= 5_000L) {
            (0.08f + 0.92f * (remaining.toFloat() / 5_000f)).coerceIn(0.05f, 1f)
        } else 1f
        if (kotlin.math.abs(target - lastSleepVolume) > 0.01f) {
            lastSleepVolume = target
            playback.setVolume(target)
        }
    }

    /** 播完 / 手动标为已听后的收尾：听完自动删除该集下载。 */
    private fun onEpisodeFinished(ep: Episode) {
        if (downloadAutoDelete && isDownloaded(ep.id)) {
            downloadsController.deleteDownload(ep.id, silent = true)
            toast("已听完，自动删除下载文件")
        }
    }

    /** 从头播放一集（忽略进度与跳过片头）。 */
    fun playFromBeginning(episodeId: String) {
        val ep = episode(episodeId) ?: return
        playEpisode(ep, fromBeginning = true)
    }

    // ---------- 当前稿 / 广告区间 ----------
    fun transcriptLines(episodeId: String): List<TranscriptLine> = transcriptLinesFor(episodeId)

    fun isTranscriptReady(episodeId: String): Boolean =
        transcriptCacheState.episodeId == episodeId && transcriptState is TranscriptUiState.Ready

    /** 当前字幕缓存对应的单集；适配器用它过滤上一集残留的 loading / error 状态。 */
    val transcriptEpisodeId: String? get() = transcriptCacheState.episodeId

    private fun transcriptLinesFor(episodeId: String): List<TranscriptLine> {
        val state = transcriptState
        return if (transcriptCacheState.episodeId == episodeId && state is TranscriptUiState.Ready) state.result.lines else emptyList()
    }

    private fun elapsedSecFor(ep: Episode): Double {
        val state = playbackState
        return if (state.currentMediaId == ep.id) state.positionMs / 1000.0 else progressMs(ep) / 1000.0
    }

    /** 当前集字幕的疑似广告/推广/寒暄区间，套用按集保存的手动修正（委托 AdSkipController）。 */
    fun adRangesForLines(
        lines: List<TranscriptLine>,
        episodeId: String,
        edits: Map<String, AdEdit> = adEdits,
    ): List<AdRange> = adSkipController.adRangesForLines(lines, episodeId, edits)


    // ---------- 本集问答（本地检索，350ms 防抖，委托 AIController） ----------
    fun resetAsk(episodeId: String) = aiController.resetAsk(episodeId)

    fun onAskQueryChange(episodeId: String, query: String) = aiController.onAskQueryChange(episodeId, query)

    fun askSearchNow(episodeId: String) = aiController.askSearchNow(episodeId)

    fun askJump(episodeId: String, at: Double) {
        val ep = episode(episodeId) ?: return
        if (!ep.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        val target = ((at - 0.4).coerceAtLeast(0.0) * 1000.0).toLong()
        val state = playbackState
        if (state.currentMediaId == ep.id && !state.ended) {
            selectedEpisodeId = ep.id
            seekTo(target)
        } else {
            playAndSeek(ep, target)
        }
        toast("跳到 ${EpisodeAsk.clockLabel(at)}")
    }


    fun inboxItems(): List<Pair<Episode, Show>> {
        if (!autoInbox) return emptyList()
        val out = ArrayList<Pair<Episode, Show>>()
        val seen = HashSet<String>()
        val sourceShows = if (inboxSubsOnly) shows.filter { it.id in subscriptions } else shows
        for (show in sourceShows) {
            val latest = episodesOf(show.id)
                .firstOrNull { it.id !in inboxRemovedIds } ?: continue
            if (seen.add(latest.id)) out += latest to show
        }
        return out.take(12)
    }


    /** 各节目当前未读收件箱单集数（随已读/移除/订阅状态实时变化，替代种子里的静态 unread）。 */
    fun unreadByShow(): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for ((ep, show) in inboxItems()) {
            if (ep.id !in inboxReadIds) out[show.id] = (out[show.id] ?: 0) + 1
        }
        return out
    }

    private fun clearRepeat() {
        repeatLoop = null
        repeatEpisodeId = null
    }

    private fun startRepeatLine(ep: Episode, lines: List<TranscriptLine>, lineIndex: Int, loops: Int) {
        if (!ep.hasAudio || lineIndex !in lines.indices) return
        val start = lines[lineIndex].startSec
        val end = Excerpts.cueEnd(lines, lineIndex)
        val ms = (start * 1000.0).toLong().coerceAtLeast(0L)
        val state = playbackState
        if (state.currentMediaId == ep.id && !state.ended) {
            selectedEpisodeId = ep.id
            playback.seekTo(ms)
            playback.play()
        } else {
            playAndSeek(ep, ms)
        }
        selectedEpisodeId = ep.id
        repeatEpisodeId = ep.id
        repeatLoop = PlaybackRules.RepeatLoop(startSec = start, endSec = end, left = loops.coerceAtLeast(1))
    }

    private fun startRepeatCurrent(ep: Episode, lines: List<TranscriptLine>, loops: Int) {
        val t = elapsedSecFor(ep)
        val idx = lines.indexOfLast { it.startSec <= t }
        if (idx >= 0) startRepeatLine(ep, lines, idx, loops)
    }

    /** 阅读页逐句复读：从指定句起点起连播 `loops` 遍，最后停在该句句尾。 */
    fun repeatLine(episodeId: String, lineIndex: Int, loops: Int = 3) {
        val ep = episode(episodeId) ?: return
        val lines = transcriptLinesFor(episodeId)
        if (lines.isEmpty()) {
            toast("这一集还没有文字稿。")
            return
        }
        if (!ep.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        val idx = lineIndex.coerceIn(lines.indices)
        startRepeatLine(ep, lines, idx, loops)
        if (repeatLoop != null) toast("复读当前句 ${loops.coerceAtLeast(1)} 遍")
    }

    fun stopRepeat() {
        if (repeatLoop == null) return
        clearRepeat()
        toast("已停止复读")
    }

    private fun tickRepeatLoop() {
        val loop = repeatLoop ?: return
        val state = playbackState
        if (!state.isPlaying || state.currentMediaId != repeatEpisodeId) return
        val tick = PlaybackRules.repeatTick(loop, state.positionMs / 1000.0)
        repeatLoop = tick.loop
        val seek = tick.seekToSec
        if (seek != null) {
            val ms = (seek * 1000.0).toLong().coerceAtLeast(0L)
            playback.seekTo(ms)
            val id = state.currentMediaId
            if (id != null) putProgress(id, ms)
        } else if (tick.pause) {
            repeatEpisodeId = null
            playback.pause()
        }
    }

    // ---------- 文字稿与缓存（委托 TranscriptCacheController） ----------
    /** 全局文字稿搜索：扫本机已缓存文字稿（远程/离线 ASR），按目录顺序返回命中句。 */
    suspend fun searchCachedTranscripts(query: String): List<TranscriptSearchHitData> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val eps = shows.flatMap { s -> episodesOf(s.id) }
        return transcriptRepository.searchCached(q, eps)
    }
    fun ensureTranscript(episodeId: String) = transcriptCacheController.ensureTranscript(episodeId)
    fun loadTranscript(episodeId: String, force: Boolean = false) = transcriptCacheController.loadTranscript(episodeId, force)

    // ---------- 设置 ----------
    fun toggleSubscription(showId: String) = toggleSubscriptionAction(
        showId, subscriptions, { subscriptions = it }, { prefs.subscriptions = it },
        ::show, ::episodesOf, viewModelScope, feedRepository, { msg -> toast(msg) },
    )

    /** 更新日历：切换单个节目是否显示。 */
    fun toggleCalendarShow(showId: String) {
        val next = calendarHiddenShows.toMutableSet()
        if (!next.add(showId)) next.remove(showId)
        calendarHiddenShows = next
        prefs.calendarHiddenShows = next
    }

    /** 更新日历：全选 / 全不选当前已订阅节目。 */
    fun setCalendarShowsShown(showIds: Set<String>, shown: Boolean) {
        val next = if (shown) emptySet() else showIds
        calendarHiddenShows = next
        prefs.calendarHiddenShows = next
    }

    /** 表现力首页模块：开启 / 关闭单个模块（即时落偏好）。 */
    fun toggleHomeModule(module: HomeModule) {
        val next = if (module in homeModuleHidden) homeModuleHidden - module else homeModuleHidden + module
        homeModuleHidden = next
        prefs.homeModuleHidden = HomeLayoutRules.encodeHidden(next)
    }

    /** 表现力首页模块：上移（delta < 0）/ 下移（delta > 0），越界忽略。 */
    fun moveHomeModule(module: HomeModule, delta: Int) {
        val next = HomeLayoutRules.move(homeModuleOrder, module, delta)
        if (next == homeModuleOrder) return
        homeModuleOrder = next
        prefs.homeModuleOrder = HomeLayoutRules.encodeOrder(next)
    }

    /** 表现力首页模块：切换视觉样式变体（即时落偏好）。 */
    fun setHomeModuleStyle(module: HomeModule, style: String) {
        val next = HomeLayoutRules.setStyle(homeModuleStyles, module, style)
        if (next == homeModuleStyles) return
        homeModuleStyles = next
        prefs.homeModuleStyles = HomeLayoutRules.encodeStyles(next)
    }

    /** 表现力首页模块：恢复默认顺序、默认开关与默认样式（默认关闭的新模块保持关闭）。 */
    fun resetHomeModules() {
        homeModuleOrder = HomeLayoutRules.DEFAULT_ORDER
        homeModuleHidden = HomeLayoutRules.DEFAULT_HIDDEN
        homeModuleStyles = emptyMap()
        prefs.homeModuleOrder = HomeLayoutRules.encodeOrder(HomeLayoutRules.DEFAULT_ORDER)
        prefs.homeModuleHidden = HomeLayoutRules.encodeHidden(HomeLayoutRules.DEFAULT_HIDDEN)
        prefs.homeModuleStyles = ""
        prefs.homeModuleDefaultsVersion = HomeLayoutRules.HIDDEN_DEFAULTS_VERSION
    }

    /** 表现力底栏当前可用页签（发现跟随模块开关、音乐跟随插件音源）。 */
    private fun dockAvailable(): Set<DockItem> =
        DockLayoutRules.available(moduleDiscover, mediaHomeController.available)

    /** 表现力底栏：开启 / 隐藏单个页签（播客固定显示；不可用页签忽略；即时落偏好）。 */
    fun toggleDockItem(item: DockItem) {
        val next = DockLayoutRules.toggleHidden(dockHidden, dockAvailable(), item)
        if (next == dockHidden) return
        dockHidden = next
        prefs.dockHidden = DockLayoutRules.encodeHidden(next)
    }

    /** 表现力底栏：上移（delta < 0）/ 下移（delta > 0），越界忽略。 */
    fun moveDockItem(item: DockItem, delta: Int) {
        val next = DockLayoutRules.move(dockOrder, item, delta)
        if (next == dockOrder) return
        dockOrder = next
        prefs.dockOrder = DockLayoutRules.encodeOrder(next)
    }

    /** 表现力底栏：显示 / 隐藏独立搜索圆钮（即时落偏好）。 */
    fun applyDockSearchVisible(on: Boolean) {
        if (dockSearchVisible == on) return
        dockSearchVisible = on
        prefs.dockSearchVisible = on
    }

    /** 表现力底栏：恢复默认顺序、全部页签显示与搜索圆钮显示。 */
    fun resetDock() {
        dockOrder = DockLayoutRules.DEFAULT_ORDER
        dockHidden = DockLayoutRules.DEFAULT_HIDDEN
        dockSearchVisible = DockLayoutRules.DEFAULT_SEARCH_VISIBLE
        prefs.dockOrder = ""
        prefs.dockHidden = emptySet()
        prefs.dockSearchVisible = DockLayoutRules.DEFAULT_SEARCH_VISIBLE
    }

    fun toggleFavorite(episodeId: String) = toggleFavoriteAction(
        episodeId, favorites, { favorites = it }, { prefs.favorites = it }, { msg -> toast(msg) },
    )

    fun clearProgress() = clearProgressAction(
        { stopRadioSession(); liveAsrController.stopSilent() }, { playback.stopAndClear() }, { progress = it }, { prefs.saveProgress(it) },
        { listenStatsController.reset() }, { msg -> toast(msg) },
    )

    fun clearTranscriptCache() = transcriptCacheController.clearTranscriptCache()

    /** 读取 settings → 缓存面板的真实磁盘占用（不阻塞主线程）。 */
    fun refreshCacheInfo() = transcriptCacheController.refreshCacheInfo()

    /** 设置 → 缓存「清空缓存」：真实删除文字稿/译文缓存与远程封面临时文件。 */
    fun clearAllCaches() = transcriptCacheController.clearAllCaches()

    // ---------- 设置 · 关于：应用更新 ----------
    fun checkAppUpdate() = appUpdateController.check(manual = true)
    fun downloadAppUpdate() = appUpdateController.download()
    fun cancelAppUpdateDownload() = appUpdateController.cancelDownload()
    fun installAppUpdate() = appUpdateController.install()
    fun setAppUpdateAutoCheck(on: Boolean) = appUpdateController.setAutoCheck(on)
    /** 宿主回到前台：从「安装未知应用」授权页返回后自动继续安装，并按 24h 节流补一次自动检查。 */
    fun onAppForegroundForUpdate() = appUpdateController.onAppForeground()

    fun toast(message: String) {
        // 表现力主题根层挂有自绘 Toast 宿主时走应用内提示（统一 180/140ms 动效与暗色 token）；否则退回系统 Toast。
        com.myt.cover.ui.showAppToast(getApplication(), message)
    }

    override fun onCleared() {
        if (PlaybackService.transportSkipHandler === transportSkipHandler) {
            PlaybackService.transportSkipHandler = null
        }
        // 收尾：逐一取消全部在飞协程/任务表，并摘除 mainHandler 里尚未派发的延迟回调。
        runCatching { liveAsrController.release() }
        runCatching { localFilesController.cancelActiveWork() }
        runCatching { backupSyncController.cancelActiveWork() }
        runCatching { downloadsController.cancelAll() }
        runCatching { aiController.cancelAll() }
        runCatching { chartsController.cancel() }
        runCatching { appUpdateController.cancel() }
        runCatching { asrController.cancelAll() }
        runCatching { externalFeedsController.cancelAll() }
        runCatching { radioController.cancelAll() }
        // 电台网关自带后台刷新作用域：仅当本次进程真正用过电台模块时才取消，避免惰性初始化。
        radioGatewayRef?.let { gw -> runCatching { gw.close() } }
        radioGatewayRef = null
        tickJob?.cancel()
        runCatching { progressController.updateFromPlayback(save = true) }
        runCatching { listenStatsController.persist() }
        playback.release()
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { getApplication<Application>().unregisterComponentCallbacks(memoryCallbacks) }
        super.onCleared()
    }

    companion object {
        private const val MAX_SHOW_FEED_ITEMS = 2000
        private const val MAX_CACHED_SHOW_FEEDS = 3
        /** 倍速细调档位：0.5×–3.0×，0.1× 步进（26 档）。 */
        val SPEED_OPTIONS = (5..30).map { it / 10f }
        val SEEK_BACK_OPTIONS = listOf(15, 30)
        val SEEK_FORWARD_OPTIONS = listOf(30, 45)
        val WALL_COLS_OPTIONS = listOf(8, 6, 5, 4, 3, 2)
        val WALLPAPERS = listOf(
            "tint" to "封面染色",
            "dusk" to "暮色",
            "split" to "分层",
            "noir" to "墨黑",
        )
        val TINT_STRENGTHS = listOf(0.75f to "柔和", 1f to "标准", 1.25f to "浓郁")

        fun wallpaperLabel(key: String): String = WALLPAPERS.firstOrNull { it.first == key }?.second ?: "封面染色"

        fun tintStrengthLabel(value: Float): String =
            TINT_STRENGTHS.minByOrNull { kotlin.math.abs(it.first - value) }?.second ?: "标准"

        fun glassQualityLabel(key: String): String = GlassQuality.fromKey(key).label
    }
}

/**
 * 点播切歌路由：主题注册了解析（Expressive 手动队列 / 随机模式）时优先交给它；
 * 未注册或未处理（返回 false）时退回经典单集/音乐队列语义。返回是否由主题解析接管。
 */
internal fun resolveTransportSkip(
    delta: Int,
    expressive: ((Int) -> Boolean)?,
    fallback: (Int) -> Unit,
): Boolean {
    if (expressive?.invoke(delta) == true) return true
    fallback(delta)
    return false
}


