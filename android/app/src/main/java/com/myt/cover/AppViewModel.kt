package com.myt.cover

import android.content.Intent
import android.provider.OpenableColumns
import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myt.cover.data.CatalogRepository
import com.myt.cover.data.CacheInfo
import com.myt.cover.data.AtomicFiles
import com.myt.cover.data.BackupRules
import com.myt.cover.data.AiAnswerState
import com.myt.cover.data.AiChapterCodec
import com.myt.cover.data.AiKeyRules
import com.myt.cover.data.AiSecretStore
import com.myt.cover.data.GeminiClient
import com.myt.cover.data.GeminiException
import com.myt.cover.data.GeminiPrompts
import com.myt.cover.data.GeminiProtocol
import com.myt.cover.data.ChartEntry
import com.myt.cover.data.ChartRepository
import com.myt.cover.data.CoverRepository
import com.myt.cover.data.DownloadRepository
import com.myt.cover.data.DownloadTask
import com.myt.cover.data.DataExports
import com.myt.cover.data.DownloadNetworkRules
import com.myt.cover.data.InstalledPlugin
import com.myt.cover.data.PluginRules
import com.myt.cover.data.WebDavClient
import com.myt.cover.data.WebDavException
import com.myt.cover.data.WebDavRules
import com.myt.cover.data.WebDavSecretStore
import com.myt.cover.data.AsrTranscriptCodec
import com.myt.cover.data.ExternalFeedMapper
import com.myt.cover.data.LibraryRules
import com.myt.cover.data.LocalAudio
import com.myt.cover.data.LocalFilesCodec
import com.myt.cover.data.LocalFilesRules
import com.myt.cover.data.NetMode
import com.myt.cover.data.NetRoute
import com.myt.cover.data.NetKind
import com.myt.cover.data.NetRouteRules
import com.myt.cover.data.LocalImportRules
import com.myt.cover.data.LocalRecorder
import com.myt.cover.data.OfflineAsrRepository
import com.myt.cover.data.OpmlCodec
import com.myt.cover.data.OpmlFeed
import com.myt.cover.data.PodcastFeedRepository
import com.myt.cover.data.PodcastRss
import com.myt.cover.data.PrefsStore
import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioNowPlayingProvider
import com.myt.cover.data.RadioNowPlayingRepository
import com.myt.cover.data.RadioNowPlayingRules
import com.myt.cover.data.RadioParsing
import com.myt.cover.data.RadioRepository
import com.myt.cover.data.RadioSchedule
import com.myt.cover.data.RadioScheduleProvider
import com.myt.cover.data.RadioScheduleRepository
import com.myt.cover.data.RadioScheduleRules
import com.myt.cover.data.RadioStation
import com.myt.cover.data.RssFeed
import com.myt.cover.data.RssItem
import com.myt.cover.data.SyncCodec
import com.myt.cover.data.SyncPrefs
import com.myt.cover.data.SyncSnapshot
import com.myt.cover.data.TranscriptRepository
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
import com.myt.cover.playback.LastPlayed
import com.myt.cover.playback.ListenLog
import com.myt.cover.playback.ListenLogCodec
import com.myt.cover.playback.ListenLogRules
import com.myt.cover.playback.ListenOverview
import com.myt.cover.playback.ListeningSummary
import com.myt.cover.playback.PlaybackRules
import com.myt.cover.playback.PlaybackUiState
import com.myt.cover.playback.StatsRules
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

data class SleepOption(val key: String, val label: String)

data class ExternalFeedState(
    val url: String,
    val loading: Boolean = false,
    val error: String? = null,
    val showName: String = "",
    val episodeCount: Int = 0,
    val fetchedAt: Long = 0L,
)

val SLEEP_OPTIONS = listOf(
    SleepOption("off", "关"),
    SleepOption("15", "15 分钟"),
    SleepOption("30", "30 分钟"),
    SleepOption("60", "1 小时"),
    SleepOption("end", "播完本集"),
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val catalogRepository = CatalogRepository(app)
    private val chartRepository = ChartRepository(File(app.cacheDir, "chart-cache"))
    private val transcriptRepository = TranscriptRepository(app)
    private val prefs = PrefsStore(app)
    private val downloadRepo = DownloadRepository(app)
    private val feedRepository = PodcastFeedRepository(app)
    private val asrRepository = OfflineAsrRepository(app)
    private val radioRepository = RadioRepository()
    private val radioScheduleRepository = RadioScheduleRepository(File(app.cacheDir, "radio-schedule-cache"))
    private val radioNowPlayingRepository = RadioNowPlayingRepository()
    private val mainHandler = Handler(Looper.getMainLooper())
    /** 宿主（MainActivity）是否处于 STARTED 可见态；驱动 500ms 播放 tick 的前台节奏。 */
    private var hostStarted = false
    private var tickJob: Job? = null
    private var floatingServiceStarted = false
    private val playback = PlaybackController(app) { state -> onPlaybackState(state) }
    private val aiSecretStore = AiSecretStore(app)
    private var aiApiKey: String? = null
    private val gemini = GeminiClient { aiApiKey }
    private val webDavSecretStore = WebDavSecretStore(app)
    private var webDavPassword: String? = null

    private data class ChapterLoadState(
        val chapters: List<Chapter> = emptyList(),
        val origin: String = "",
        val loading: Boolean = false,
        val error: String? = null,
        val checked: Boolean = false,
    )

    val coverRepository = CoverRepository(app)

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
    /** 底栏形态：false = 圆钮+胶囊+圆钮（compact），true = 胶囊在上 + 三段标签在下（tabs）。 */
    var dockExpanded by mutableStateOf(false)
    /** 电台详情弹层打开时隐藏底栏，避免底栏浮在弹层之上。 */
    var radioSheetOpen by mutableStateOf(false)
    /** 搜索页「最近搜索」（进程内状态，对齐原型 S.recent）。 */
    var recentSearches by mutableStateOf(listOf("剧本", "排练", "地铁图"))
        private set
    /** 全部功能面板/底栏菜单进入设置时请求直接打开的 pane（11 组 key 之一），进入设置后消费。 */
    var requestedSettingsPane by mutableStateOf<String?>(null)
        private set
    /** 发现页排行榜面板是否展开（展开时隐藏底栏，避免底栏浮在弹层之上）。 */
    var discoverChartOpen by mutableStateOf(false)
    /** Apple Podcasts 公开 RSS 榜单状态（22 地区 × 11 分类）。 */
    var chartEntries by mutableStateOf<List<ChartEntry>>(emptyList())
        private set
    var chartLoading by mutableStateOf(false)
        private set
    var chartError by mutableStateOf<String?>(null)
        private set
    var chartRegion by mutableStateOf("美国")
        private set
    var chartTab by mutableStateOf("总榜")
        private set
    /** 正在按 Apple ID 查 RSS 并订阅的榜单条目。 */
    var chartSubscribingId by mutableStateOf<String?>(null)
        private set
    private var chartJob: Job? = null
    private val chartFeedUrls = mutableMapOf<String, String>()
    var wallSegment by mutableStateOf(WallSegment.Shows)
        private set
    var homeSignal by mutableIntStateOf(0)
        private set

    var selectedEpisodeId by mutableStateOf<String?>(null)
        private set
    var playbackState by mutableStateOf(PlaybackUiState())
        private set
    var progress by mutableStateOf<Map<String, Long>>(emptyMap())
        private set
    /** 本机收听日志：按天累计真实播放时长、收听历史、听完/读过文字稿记录。 */
    var listenLog by mutableStateOf(ListenLog())
        private set

    var speed by mutableStateOf(prefs.speed)
        private set
    var bilingual by mutableStateOf(prefs.bilingual)
        private set
    var autoNext by mutableStateOf(prefs.autoNext)
        private set
    var readerFontSp by mutableStateOf(ReaderStyle.clampFont(prefs.readerFontSp))
        private set
    var readerLead by mutableStateOf(ReaderStyle.clampLead(prefs.readerLead))
        private set
    var autoScroll by mutableStateOf(prefs.autoScroll)
        private set
    var skipIntro by mutableStateOf(prefs.skipIntro)
        private set
    /** 无缝接续（跳过片尾）：提前约 15 秒切入下一集。 */
    var gapless by mutableStateOf(prefs.gapless)
        private set
    /** 只在 Wi-Fi / 以太网下下载（默认开启，对齐原型 dlwifi）。 */
    var wifiOnlyDownload by mutableStateOf(prefs.wifiOnlyDownload)
        private set
    /** 下载完成时连在线文字稿一起缓存（默认开启，对齐原型 dlsub）。 */
    var downloadTranscript by mutableStateOf(prefs.downloadTranscript)
        private set
    var seekBackSec by mutableStateOf(prefs.seekBackSec.coerceIn(5, 60))
        private set
    var seekForwardSec by mutableStateOf(prefs.seekForwardSec.coerceIn(5, 90))
        private set
    var wallCols by mutableStateOf(prefs.wallCols)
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
    /** 设置 → 缓存面板的真实磁盘占用：文字稿/译文缓存与远程封面临时文件。 */
    var transcriptCacheInfo by mutableStateOf(CacheInfo(0, 0L))
        private set
    var coverCacheInfo by mutableStateOf(CacheInfo(0, 0L))
        private set
    var wallpaper by mutableStateOf(prefs.wallpaper)
        private set
    var tintStrength by mutableStateOf(prefs.tintStrength)
        private set
    var downloadedIds by mutableStateOf(emptySet<String>())
        private set
    /** 已下载单集的字节数快照（随 downloadedIds 在 IO 线程一起预计算），UI 读取不再触盘 stat。 */
    var downloadedSizes by mutableStateOf<Map<String, Long>>(emptyMap())
        private set
    var downloadProgress by mutableStateOf<Map<String, Float>>(emptyMap())
        private set
    private val downloadJobs = HashMap<String, Job>()
    private val resumedTaskIds = HashSet<String>()

    // ---------- 外部 RSS 源 ----------
    var externalFeedUrls by mutableStateOf<List<String>>(emptyList())
        private set
    var externalFeedStates by mutableStateOf<Map<String, ExternalFeedState>>(emptyMap())
        private set
    private var externalShows by mutableStateOf<List<Show>>(emptyList())
    private var externalEpisodesByShow by mutableStateOf<Map<String, List<Episode>>>(emptyMap())
    private var externalEpisodesById by mutableStateOf<Map<String, Episode>>(emptyMap())
    private val externalJobs = HashMap<String, Job>()

    // ---------- 真实章节（按 RSS / Podcast Chapters JSON 懒加载） ----------
    private var chapterStates by mutableStateOf<Map<String, ChapterLoadState>>(emptyMap())
    private val chapterJobs = HashMap<String, Job>()

    // ---------- 离线 ASR（Vosk） ----------
    var asrModelReady by mutableStateOf(false)
        private set
    var asrModelFraction by mutableStateOf<Float?>(null)
        private set
    var asrModelStage by mutableStateOf("")
        private set
    var asrModelError by mutableStateOf<String?>(null)
        private set
    var asrModelSize by mutableStateOf(0L)
        private set
    var asrModelDeleting by mutableStateOf(false)
        private set
    var asrEpisodeId by mutableStateOf<String?>(null)
        private set
    var asrFraction by mutableStateOf<Float?>(null)
        private set
    var asrStage by mutableStateOf("")
        private set
    var asrError by mutableStateOf<String?>(null)
        private set
    private var asrModelJob: Job? = null
    private var asrModelDeleteJob: Job? = null
    private var asrJob: Job? = null

    // ---------- 本地文件（对应原型 localScreen） ----------
    var localFiles by mutableStateOf<List<LocalAudio>>(emptyList())
        private set
    var localBatchRunning by mutableStateOf(false)
        private set
    var localBatchFraction by mutableStateOf<Float?>(null)
        private set
    var localBatchStage by mutableStateOf("")
        private set
    var localActiveId by mutableStateOf<String?>(null)
        private set
    var localLinkImporting by mutableStateOf(false)
        private set
    var localLinkError by mutableStateOf<String?>(null)
        private set
    var localRecording by mutableStateOf(false)
        private set
    var localRecordElapsedMs by mutableStateOf(0L)
        private set
    var localRecordLiveText by mutableStateOf("")
        private set
    var localRecordLiveActive by mutableStateOf(false)
        private set
    var localRecordSaving by mutableStateOf(false)
        private set
    private var localRecorder: LocalRecorder? = null
    private var localRecordStartedAt = 0L
    private var localRecordTimerJob: Job? = null
    private var localBatchJob: Job? = null
    var radioStations by mutableStateOf<List<RadioStation>>(emptyList())
        private set
    var radioLoading by mutableStateOf(false)
        private set
    var radioError by mutableStateOf<String?>(null)
        private set
    var radioFallback by mutableStateOf(false)
        private set
    var radioFavorites by mutableStateOf(emptyList<RadioStation>())
        private set
    var activeStation by mutableStateOf<RadioStation?>(null)
        private set
    var radioScheduleStationId by mutableStateOf<String?>(null)
        private set
    var radioSchedule by mutableStateOf<RadioSchedule?>(null)
        private set
    var radioScheduleLoading by mutableStateOf(false)
        private set
    var radioScheduleError by mutableStateOf<String?>(null)
        private set
    var radioScheduleFromCache by mutableStateOf(false)
        private set
    var radioScheduleUnsupported by mutableStateOf(false)
        private set
    /** 台方 now_playing API（SomaFM / Radio Paradise / Sveriges Radio）的当前曲目；仅对活动电台展示。 */
    var radioApiNowPlaying by mutableStateOf<RadioNowPlaying?>(null)
        private set
    /** ICY StreamTitle 解析结果；只在标题真正变化时更新，避免跟随 500ms 进度 tick 触发底栏重组。 */
    var radioIcyNowPlaying by mutableStateOf<RadioNowPlaying?>(null)
        private set
    private var radioApiNowPlayingStationId: String? = null
    private var lastIcyRaw: String? = null
    private var radioCategoryLoaded: String? = null
    private var radioJob: Job? = null
    private var radioScheduleJob: Job? = null
    private var radioNowPlayingJob: Job? = null
    var pluginCardsEnabled by mutableStateOf(prefs.pluginCardsEnabled)
        private set
    /** 第三方插件清单（声明式，不执行脚本）；安装后只在宿主授权范围内展示。 */
    var installedPlugins by mutableStateOf<List<InstalledPlugin>>(emptyList())
        private set
    /** 数据管理：自动备份（每天·保留 7 份）与 WebDAV 跨设备同步状态。 */
    var autoBackup by mutableStateOf(prefs.autoBackup)
        private set
    var lastBackupDate by mutableStateOf(prefs.lastBackupDate)
        private set
    var backupCount by mutableStateOf(0)
        private set
    var syncEnabled by mutableStateOf(prefs.syncEnabled)
        private set
    var webDavUrl by mutableStateOf(prefs.webDavUrl)
        private set
    var webDavUser by mutableStateOf(prefs.webDavUser)
        private set
    var webDavHasPassword by mutableStateOf(false)
        private set
    /** Keystore 加解密在 IO 线程进行，期间置位供设置页显示「保存中…」并防重复提交。 */
    var webDavSaving by mutableStateOf(false)
        private set
    var syncBusy by mutableStateOf(false)
        private set
    var syncMessage by mutableStateOf<String?>(null)
        private set
    var lastSyncAt by mutableStateOf(prefs.lastSyncAt)
        private set
    private var syncJob: Job? = null
    private var autoBackupJob: Job? = null
    private var lastBackupCheckAt = 0L
    val webDavConfigured: Boolean get() = WebDavRules.normalizeBase(webDavUrl) != null
    val webDavLabel: String get() = if (webDavConfigured) WebDavRules.hostLabel(webDavUrl) else "未配置"
    var moduleTranscript by mutableStateOf(prefs.moduleTranscript)
        private set
    var moduleNotes by mutableStateOf(prefs.moduleNotes)
        private set
    var moduleStats by mutableStateOf(prefs.moduleStats)
        private set
    var moduleFloat by mutableStateOf(prefs.moduleFloat)
        private set
    var proxyMode by mutableStateOf(prefs.netMode)
        private set
    var mirrorBase by mutableStateOf(prefs.mirrorBase)
        private set
    val proxyLabel: String get() = NetRouteRules.describe(proxyMode, mirrorBase)
    var refreshHours by mutableStateOf(prefs.refreshHours)
        private set
    var autoInbox by mutableStateOf(prefs.autoInbox)
        private set
    var inboxSubsOnly by mutableStateOf(prefs.inboxSubsOnly)
        private set
    var autoDownloadLatest by mutableStateOf(prefs.autoDownloadLatest)
        private set
    var subscriptions by mutableStateOf(prefs.subscriptions)
        private set
    var favorites by mutableStateOf(prefs.favorites)
        private set

    // ---------- 摘录本 / 广告跳过 / 精听四步 / 本集问答（全部存本机） ----------
    // 以下 JSON 偏好在启动 IO 阶段 hydrate（首帧先空集合占位，Compose 自动刷新），不在主线程构造期解码。
    var excerpts by mutableStateOf(emptyList<Excerpt>())
        private set
    var notes by mutableStateOf(emptyList<NoteItem>())
        private set
    var bookmarks by mutableStateOf(emptyList<BookmarkItem>())
        private set
    var queueIds by mutableStateOf(emptyList<String>())
        private set
    var inboxReadIds by mutableStateOf(emptySet<String>())
        private set
    var inboxRemovedIds by mutableStateOf(emptySet<String>())
        private set
    var vocab by mutableStateOf(emptyList<VocabItem>())
        private set
    var skipAds by mutableStateOf(prefs.skipAds)
        private set
    var skipLevel by mutableStateOf(SkipLevel.fromKey(prefs.skipLevel))
        private set
    var adEdits by mutableStateOf(emptyMap<String, AdEdit>())
        private set
    var adMark by mutableStateOf<Pair<String, Float>?>(null)
        private set

    // ---------- Gemini 在线能力（AI 广告语义扫描 / 章节 / 问答 / 生词释义） ----------
    var aiModel by mutableStateOf(GeminiProtocol.normalizeModel(prefs.aiModel))
        private set
    var aiConfigured by mutableStateOf(false)
        private set
    /** 只展示「已配置 · …末四位」；完整密钥不进 UI/日志。 */
    var aiKeyMask by mutableStateOf(AiKeyRules.mask(null))
        private set
    var aiKeySaving by mutableStateOf(false)
        private set
    var aiTesting by mutableStateOf(false)
        private set
    var aiTestMessage by mutableStateOf<String?>(null)
        private set
    private var aiTestJob: Job? = null
    var aiAdRanges by mutableStateOf(emptyMap<String, List<AdRange>>())
        private set
    var aiAdBusyIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var aiAdErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private val aiAdJobs = HashMap<String, Job>()
    var aiChapters by mutableStateOf(emptyMap<String, List<Chapter>>())
        private set
    var aiChapterBusyIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var aiChapterErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private val aiChapterJobs = HashMap<String, Job>()
    var aiAnswer by mutableStateOf<AiAnswerState?>(null)
        private set
    private var aiAnswerJob: Job? = null
    private var lastSkippedAd: Pair<String, Pair<Float, Float>>? = null
    private var nextAdTickAt = 0L

    var intensiveSteps by mutableStateOf(emptyMap<String, List<Boolean>>())
        private set
    var intensiveCollapsed by mutableStateOf(prefs.intensiveCollapsed)
        private set
    var intensiveBlind by mutableStateOf(false)
        private set
    var intensiveNote by mutableStateOf("")
        private set
    var intensiveScrollSignal by mutableIntStateOf(0)
        private set
    /** 书签 / 笔记跳回阅读页时的目标秒数；ReaderScreen 消费后清空。 */
    var readerJumpTargetSec by mutableStateOf<Double?>(null)
        private set
    var readerJumpSignal by mutableIntStateOf(0)
        private set

    var repeatLoop by mutableStateOf<PlaybackRules.RepeatLoop?>(null)
        private set
    private var repeatEpisodeId: String? = null

    var askQuery by mutableStateOf("")
        private set
    var askHits by mutableStateOf<List<AskHit>>(emptyList())
        private set
    var askSearched by mutableStateOf(false)
        private set
    var askEpisodeId by mutableStateOf<String?>(null)
        private set
    private var askSeq = 0
    private var askJob: Job? = null

    var sleepKey by mutableStateOf("off")
        private set
    val sleepLabel: String get() = SLEEP_OPTIONS.firstOrNull { it.key == sleepKey }?.label ?: "关"
    private var sleepEndsAtMs: Long? = null
    private var sleepAtEnd = false

    var transcriptState by mutableStateOf<TranscriptUiState>(TranscriptUiState.Idle)
        private set
    private var transcriptEpisodeId: String? = null
    private var transcriptJob: Job? = null
    /** 单集离线 ASR 缓存是否存在的进程内记忆（主线程访问），避免 AsrPanel 每次重组触盘 stat。 */
    private val asrCacheMemo = HashMap<String, Boolean>()

    private var lastShownError: String? = null
    private var lastProgressUiAt = 0L
    private var lastProgressSaveAt = 0L
    private var lastListenTickAt = 0L
    private var listenLogDirty = false
    /** 收听日志按 1s 聚合再写入状态，减少 500ms tick 里整份 ListenLog 不可变 Map 的复制频率。 */
    private var listenPendingMs = 0L
    private var listenPendingShowId = ""
    private var listenPendingShowName = ""
    private var listenPendingEpId = ""
    private var listenPendingEpTitle = ""
    private var listenPendingPosMs = 0L
    private var listenPendingDurMs = 0L
    private var listenLogUiAt = 0L
    private var listenPruneDay = ""

    private data class BootData(
        val aiApiKey: String?,
        val webDavPassword: String?,
        val radioFavorites: List<RadioStation>,
        val asrModelReady: Boolean,
        val asrModelSize: Long,
        val listenLog: ListenLog,
        val backupCount: Int,
        val installedPlugins: List<InstalledPlugin>,
        val localFiles: List<LocalAudio>,
        val externalFeedUrls: List<String>,
        val chartFeedUrls: Map<String, String>,
        val downloaded: Pair<Set<String>, Map<String, Long>>,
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
    )

    init {
        StartupTrace.mark("ViewModel.init")
        NetRoute.apply(prefs.netMode, prefs.mirrorBase)
        proxyMode = NetRoute.mode.key
        mirrorBase = prefs.mirrorBase.trim()
        // 冷启动：偏好 JSON 解码、Keystore 解密、模型/备份/下载/插件目录扫描全部在 IO 线程完成，
        // 首帧先用空集合占位，hydrate 完成后一次性贴回 Compose 状态。
        viewModelScope.launch {
            val boot = withContext(Dispatchers.IO) {
                // 冷启动期在 IO 线程预热共享 Rust 内核（.so 映射 + ABI 查询），主线程不等待加载。
                @Suppress("UNUSED_EXPRESSION") runCatching { com.myt.cover.rust.RustCore.available }
                val storedAiKey = runCatching { aiSecretStore.load() }.getOrNull()
                val localAll = LocalFilesCodec.decode(prefs.localFilesJson)
                val localFiltered = localAll.filter { File(it.audioPath).isFile }
                if (localFiltered.size != localAll.size) {
                    prefs.localFilesJson = LocalFilesCodec.encode(localFiltered)
                }
                val installed = readInstalledPlugins()
                val ready = asrRepository.isModelReady()
                BootData(
                    aiApiKey = storedAiKey?.let { AiKeyRules.normalize(it) },
                    webDavPassword = runCatching { webDavSecretStore.load() }.getOrNull(),
                    radioFavorites = runCatching { RadioParsing.decodeStations(prefs.radioFavoritesJson) }.getOrDefault(emptyList()),
                    asrModelReady = ready,
                    asrModelSize = if (ready) asrRepository.modelSizeBytes() else 0L,
                    listenLog = ListenLogCodec.decode(prefs.listenLogJson),
                    backupCount = countBackups(),
                    installedPlugins = installed,
                    localFiles = localFiltered,
                    externalFeedUrls = prefs.externalFeeds,
                    chartFeedUrls = prefs.chartFeedMap,
                    downloaded = loadDownloadedSnapshot(),
                    excerpts = Excerpts.decode(prefs.excerptsJson),
                    notes = Intensive.decodeNotes(prefs.notesJson),
                    bookmarks = Bookmarks.decode(prefs.bookmarksJson),
                    queueIds = PlayQueue.decode(prefs.queueJson),
                    inboxReadIds = InboxStore.decode(prefs.inboxReadJson),
                    inboxRemovedIds = InboxStore.decode(prefs.inboxRemovedJson),
                    vocab = VocabStore.decode(prefs.vocabJson),
                    adEdits = AdScan.decodeEdits(prefs.adEditsJson),
                    aiAdRanges = AdScan.decodeRanges(prefs.aiAdsJson),
                    aiChapters = AiChapterCodec.decode(prefs.aiChaptersJson),
                    intensiveSteps = Intensive.decodeProgress(prefs.intensiveProgressJson),
                )
            }
            aiApiKey = boot.aiApiKey
            aiConfigured = aiApiKey != null
            aiKeyMask = AiKeyRules.mask(aiApiKey)
            webDavPassword = boot.webDavPassword
            webDavHasPassword = webDavPassword != null
            radioFavorites = boot.radioFavorites
            asrModelReady = boot.asrModelReady
            asrModelSize = boot.asrModelSize
            listenLog = boot.listenLog.pruned(System.currentTimeMillis())
            backupCount = boot.backupCount
            installedPlugins = boot.installedPlugins
            localFiles = boot.localFiles
            externalFeedUrls = boot.externalFeedUrls
            chartFeedUrls.clear()
            chartFeedUrls.putAll(boot.chartFeedUrls)
            applyDownloadedSnapshot(boot.downloaded)
            excerpts = boot.excerpts
            notes = boot.notes
            bookmarks = boot.bookmarks
            queueIds = boot.queueIds
            inboxReadIds = boot.inboxReadIds
            inboxRemovedIds = boot.inboxRemovedIds
            vocab = boot.vocab
            adEdits = boot.adEdits
            aiAdRanges = boot.aiAdRanges
            aiChapters = boot.aiChapters
            intensiveSteps = boot.intensiveSteps
            boot.externalFeedUrls.forEach { url -> loadExternalFeed(url, force = false, notify = false) }
            maybeAutoRefreshFeeds()
            StartupTrace.mark("boot.hydrate")
        }
        if (moduleFloat && (!moduleTranscript || !android.provider.Settings.canDrawOverlays(getApplication()))) {
            moduleFloat = false
            prefs.moduleFloat = false
        }
        playback.connect()
        reload()
        startTickLoop()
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
                    tickListenLog()
                    tickProgress()
                    tickFloatingSubtitle()
                    tickRepeatLoop()
                    tickAdAutoSkip()
                    tickGapless()
                } else {
                    lastListenTickAt = 0L
                }
                checkSleepTimer()
                val nowTick = SystemClock.elapsedRealtime()
                if (nowTick - lastBackupCheckAt > 60_000L) {
                    lastBackupCheckAt = nowTick
                    maybeAutoBackup()
                }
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
                if (!prefs.hasSubscriptionsPref) {
                    val defaults = LibraryRules.DEFAULT_SUBSCRIPTIONS
                        .filter { id -> loaded.shows.any { it.id == id } }
                        .toSet()
                    subscriptions = defaults
                    prefs.subscriptions = defaults
                }
                progress = withContext(Dispatchers.IO) { prefs.loadProgress() }
                maybeAutoBackup()
                val savedLast = prefs.lastEpisodeId?.takeIf { loaded.episodesById.containsKey(it) }
                val defaultEp = savedLast?.let { loaded.episodesById[it] }
                    ?: loaded.episodesByShow["hwmym"]?.firstOrNull()
                    ?: loaded.episodesById.values.firstOrNull()
                selectedEpisodeId = defaultEp?.id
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

    // ---------- 数据访问 ----------
    private var showsCacheData: AppData? = null
    private var showsCacheExternal: List<Show>? = null
    private var showsCache: List<Show> = emptyList()

    /** 内置目录 + 外部源合并列表；按底层状态引用缓存，状态未变时反复读取不再每次拼新 List。 */
    val shows: List<Show>
        get() {
            val d = data
            val ext = externalShows
            if (d === showsCacheData && ext === showsCacheExternal) return showsCache
            val merged = if (ext.isEmpty()) d?.shows.orEmpty() else d?.shows.orEmpty() + ext
            showsCacheData = d
            showsCacheExternal = ext
            showsCache = merged
            return merged
        }

    fun show(id: String): Show? =
        data?.showsById?.get(id) ?: externalShows.firstOrNull { it.id == id }

    private fun baseEpisode(id: String): Episode? =
        episodeOrNull(id)

    private fun episodeOrNull(id: String): Episode? =
        data?.episodesById?.get(id) ?: externalEpisodesById[id]

    fun episode(id: String): Episode? {
        val base = episodeOrNull(id) ?: return null
        val info = chapterStates[id]
        if (info != null) {
            return base.copy(
                chapters = info.chapters,
                chaptersOrigin = info.origin.ifBlank { base.chaptersOrigin },
            )
        }
        val ai = aiChapters[id]
        if (!ai.isNullOrEmpty()) {
            return base.copy(
                chapters = ai,
                chaptersOrigin = "Gemini 生成（AI 章节）",
            )
        }
        return base
    }

    fun episodesOf(showId: String): List<Episode> =
        data?.episodesByShow?.get(showId) ?: externalEpisodesByShow[showId].orEmpty()

    fun currentEpisode(): Episode? = selectedEpisodeId?.let { episode(it) }
    fun currentShow(): Show? = currentEpisode()?.let { show(it.showId) }
    fun isSubscribed(showId: String): Boolean = showId in subscriptions
    fun isFavorite(episodeId: String): Boolean = episodeId in favorites
    fun isExternalFeed(url: String): Boolean = url in externalFeedUrls

    fun progressMs(episode: Episode): Long {
        val saved = progress[episode.id] ?: 0L
        val state = playbackState
        val live = state.currentMediaId == episode.id
        val duration = episode.durationSec * 1000L
        return if (live) {
            when {
                state.ended -> duration
                state.durationMs > 0L -> state.positionMs.coerceIn(0L, duration)
                else -> state.positionMs.coerceIn(0L, duration)
            }
        } else {
            saved.coerceIn(0L, duration)
        }
    }

    fun progressFraction(episode: Episode): Float {
        val duration = episode.durationSec * 1000L
        if (duration <= 0L) return 0f
        return (progressMs(episode).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

    fun isEpisodePlaying(episodeId: String): Boolean =
        selectedEpisodeId == episodeId && playbackState.currentMediaId == episodeId && playbackState.isPlaying

    // ---------- 导航 ----------
    fun navigate(target: Screen) {
        if (screen == target) return
        backStack.add(screen)
        screen = target
        isPlayerOpen = false
        isMeOpen = false
    }

    fun handleBack(): Boolean {
        if (isPlayerOpen) {
            isPlayerOpen = false
            return true
        }
        if (isMeOpen) {
            isMeOpen = false
            return true
        }
        if (backStack.isNotEmpty()) {
            screen = backStack.removeAt(backStack.lastIndex)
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
        discoverChartOpen = chart
        navigate(Screen.Discover)
    }

    // ---------- Apple Podcasts 公开 RSS 榜单 ----------
    /** 加载所选地区/分类榜单；结果保留在内存，再次打开面板无需重复请求。 */
    fun loadChart(region: String = chartRegion, tab: String = chartTab, force: Boolean = false) {
        if (!force && region == chartRegion && tab == chartTab && chartEntries.isNotEmpty() && chartError == null) return
        chartRegion = region
        chartTab = tab
        chartJob?.cancel()
        chartLoading = true
        chartError = null
        chartJob = viewModelScope.launch {
            val result = runCatching { chartRepository.fetch(region, tab, force = force) }
            result.onSuccess { entries ->
                chartEntries = entries
                chartLoading = false
                if (entries.isEmpty()) chartError = "榜单返回为空"
            }.onFailure { error ->
                if (error is CancellationException) return@onFailure
                chartLoading = false
                chartEntries = emptyList()
                chartError = error.message ?: error.javaClass.simpleName
            }
        }
    }

    fun selectChartRegion(region: String) {
        if (region != chartRegion) loadChart(region = region, tab = chartTab)
    }

    fun selectChartTab(tab: String) {
        if (tab != chartTab) loadChart(region = chartRegion, tab = tab)
    }

    /** 榜单条目是否已订阅：按 RSS 地址或已载入的外部节目同名判断。 */
    fun isChartSubscribed(entry: ChartEntry): Boolean {
        val feed = chartFeedUrls[entry.appleId]
        if (feed != null && feed in externalFeedUrls) return true
        return externalShows.any { it.name.equals(entry.name, ignoreCase = true) && it.id in subscriptions }
    }

    /** 榜单订阅：先用 Apple lookup 取 RSS feedUrl，再走现有外部 RSS 流水线（载入后自动订阅）。 */
    fun subscribeChartEntry(entry: ChartEntry) {
        if (chartSubscribingId != null) return
        val known = chartFeedUrls[entry.appleId]
        if (known != null && known in externalFeedUrls) {
            toast("已订阅：${entry.name}")
            return
        }
        chartSubscribingId = entry.appleId
        viewModelScope.launch {
            val result = runCatching { chartRepository.lookupFeedUrl(entry.appleId) }
            val feed = result.getOrNull().orEmpty()
            chartSubscribingId = null
            if (feed.isBlank()) {
                toast(if (result.isFailure) "查询 RSS 失败：${result.exceptionOrNull()?.message ?: "网络错误"}" else "未找到该节目的 RSS 地址")
                return@launch
            }
            val normalized = ExternalFeedMapper.normalizeUrl(feed) ?: feed
            chartFeedUrls[entry.appleId] = normalized
            prefs.chartFeedMap = chartFeedUrls.toMap()
            if (!registerExternalFeed(normalized)) {
                toast("已在订阅列表：${entry.name}")
            } else {
                toast("已订阅：${entry.name}")
            }
        }
    }

    suspend fun chartArtwork(url: String): ImageBitmap? = chartRepository.loadArtwork(url)
    fun openDownloads() = navigate(Screen.Downloads)
    fun openStats() {
        if (!moduleStats) {
            toast("统计与回顾模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        navigate(Screen.Stats)
    }
    fun openVideo(episodeId: String) = navigate(Screen.Video(episodeId))
    fun openPluginCards() = navigate(Screen.PluginCards)
    fun openRadio() = navigate(Screen.Radio)
    /** 底栏「电台」标签：作为平级目的地切过去，不叠返回栈（对齐原型 tab 切换）。 */
    fun openRadioTab() {
        isPlayerOpen = false
        isMeOpen = false
        backStack.clear()
        screen = Screen.Radio
    }
    fun openExcerpts() = navigate(Screen.Excerpts)
    fun openQueue() = navigate(Screen.Queue)
    fun openInbox() = navigate(Screen.Inbox)
    fun openHistory() = navigate(Screen.History)
    fun openFavorites() = navigate(Screen.Favorites)
    fun openBookmarks() = navigate(Screen.Bookmarks)
    fun openNotes() = navigate(Screen.Notes)
    fun openLocalFiles() = navigate(Screen.LocalFiles)
    fun openListening() = navigate(Screen.Listening)

    /** 通过系统文件选择器导入音频：复制到应用私有目录，读真实时长并落盘。 */
    fun importLocalAudio(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val added = ArrayList<LocalAudio>()
            var firstError: String? = null
            withContext(Dispatchers.IO) {
                val dir = File(app.filesDir, "local_audio").apply { mkdirs() }
                val resolver = app.contentResolver
                for (uri in uris) {
                    var dest: File? = null
                    try {
                        var rawName = "未命名音频"
                        runCatching {
                            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                                if (c.moveToFirst()) {
                                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                    if (idx >= 0) rawName = c.getString(idx) ?: rawName
                                }
                            }
                        }
                        val name = LocalFilesRules.normalizeName(rawName)
                        val known = (localFiles.map { it.id } + added.map { it.id }).toSet()
                        val id = LocalFilesRules.nextId(known, System.currentTimeMillis())
                        val file = File(dir, id + "." + LocalFilesRules.extensionOf(name))
                        dest = file
                        resolver.openInputStream(uri)?.use { input ->
                            file.outputStream().use { out -> input.copyTo(out) }
                        } ?: throw IllegalStateException("无法读取所选文件")
                        var duration = 0L
                        val mmr = MediaMetadataRetriever()
                        try {
                            mmr.setDataSource(file.absolutePath)
                            duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        } catch (_: Throwable) {
                        } finally {
                            runCatching { mmr.release() }
                        }
                        added.add(LocalAudio(id, name, file.absolutePath, duration, false, "", System.currentTimeMillis()))
                    } catch (t: Throwable) {
                        if (dest != null) runCatching { dest.delete() }
                        if (firstError == null) firstError = t.message ?: t.javaClass.simpleName
                    }
                }
            }
            if (added.isNotEmpty()) {
                val snapshot = localFiles + added
                localFiles = snapshot
                withContext(Dispatchers.IO) { prefs.localFilesJson = LocalFilesCodec.encode(snapshot) }
                toast("已导入 ${added.size} 个本地文件")
            }
            if (firstError != null) toast("导入失败：$firstError")
        }
    }

    fun clearLocalLinkError() {
        localLinkError = null
    }

    /** 从 http/https 音频直链导入到本机：真实下载、校验非 HTML、落盘 local_audio 并读取真实时长。 */
    fun importLocalAudioFromLink(raw: String, onResult: (Boolean) -> Unit = {}) {
        if (localLinkImporting) return
        val link = LocalImportRules.parseLink(raw)
        if (link == null) {
            localLinkError = "请输入有效的 http/https 音频直链"
            onResult(false)
            return
        }
        localLinkImporting = true
        localLinkError = null
        viewModelScope.launch {
            val app = getApplication<Application>()
            var added: LocalAudio? = null
            var error: String? = null
            withContext(Dispatchers.IO) {
                var conn: java.net.HttpURLConnection? = null
                var tmp: File? = null
                var dest: File? = null
                try {
                    conn = NetRoute.open(link, NetKind.AUDIO).apply {
                        connectTimeout = 10_000
                        readTimeout = 30_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "MyTranscript-Android/0.1 (Local Import)")
                        setRequestProperty("Accept", "audio/*,*/*;q=0.5")
                    }
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        error = "HTTP $code"
                    } else {
                        val contentType = conn.contentType
                        if (LocalImportRules.looksLikeNonAudio(contentType)) {
                            error = "链接不是音频直链（返回 ${contentType?.substringBefore(';')?.trim()}）"
                        } else {
                            val dir = File(app.filesDir, "local_audio").apply { mkdirs() }
                            val name = LocalImportRules.suggestName(link, contentType)
                            val id = LocalFilesRules.nextId(localFiles.map { it.id }.toSet(), System.currentTimeMillis())
                            val file = File(dir, id + "." + LocalImportRules.displayExtension(name))
                            dest = file
                            val part = File(dir, "$id.tmp")
                            tmp = part
                            var total = 0L
                            conn.inputStream.use { input ->
                                part.outputStream().use { out ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        if (Thread.currentThread().isInterrupted) throw InterruptedException("导入已取消")
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        total += n
                                        if (total > 512L * 1024L * 1024L) throw IllegalStateException("音频超过 512 MB 上限")
                                        out.write(buf, 0, n)
                                    }
                                }
                            }
                            if (total <= 0L) throw IllegalStateException("链接返回空内容")
                            if (file.exists()) file.delete()
                            if (!part.renameTo(file)) {
                                part.copyTo(file, overwrite = true)
                                part.delete()
                            }
                            tmp = null
                            var duration = 0L
                            val mmr = MediaMetadataRetriever()
                            try {
                                mmr.setDataSource(file.absolutePath)
                                duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                            } catch (_: Throwable) {
                            } finally {
                                runCatching { mmr.release() }
                            }
                            added = LocalAudio(id, name, file.absolutePath, duration, false, "", System.currentTimeMillis())
                        }
                    }
                } catch (t: Throwable) {
                    if (error == null) error = t.message ?: t.javaClass.simpleName
                    runCatching { tmp?.delete() }
                    runCatching { dest?.delete() }
                } finally {
                    conn?.disconnect()
                }
            }
            val imported = added
            if (imported != null) {
                val snapshot = localFiles + imported
                localFiles = snapshot
                withContext(Dispatchers.IO) { prefs.localFilesJson = LocalFilesCodec.encode(snapshot) }
                toast("已从链接导入：${imported.name}")
            }
            localLinkImporting = false
            localLinkError = error
            if (error != null) toast("导入失败：$error")
            onResult(imported != null)
        }
    }

    /** 「录一段」：开始本地录音；离线 Vosk 模型已就绪时同时开启边录边转写。 */
    fun startLocalRecording() {
        if (localRecording || localRecordSaving) return
        val app = getApplication<Application>()
        localRecordElapsedMs = 0L
        localRecordLiveText = ""
        val live = runCatching { asrRepository.openLiveSession() }.getOrNull()
        val recorder = LocalRecorder(app, live)
        try {
            recorder.start { text -> mainHandler.post { if (localRecording) localRecordLiveText = text } }
        } catch (t: Throwable) {
            runCatching { live?.close() }
            recorder.cancel()
            localRecordLiveActive = false
            toast("无法开始录音：${t.message ?: t.javaClass.simpleName}")
            return
        }
        localRecorder = recorder
        localRecording = true
        localRecordLiveActive = live != null
        localRecordStartedAt = SystemClock.elapsedRealtime()
        localRecordTimerJob?.cancel()
        localRecordTimerJob = viewModelScope.launch {
            while (isActive && localRecording) {
                localRecordElapsedMs = (SystemClock.elapsedRealtime() - localRecordStartedAt).coerceAtLeast(0L)
                delay(100)
            }
        }
    }

    /** 停止录音并落盘为本地文件；模型就绪时直接写入边录边转写得到的文字稿。 */
    fun stopLocalRecording() {
        val recorder = localRecorder ?: return
        if (localRecordSaving) return
        localRecordTimerJob?.cancel()
        localRecordTimerJob = null
        localRecording = false
        localRecordSaving = true
        viewModelScope.launch {
            val app = getApplication<Application>()
            val recorded = withContext(Dispatchers.IO) { recorder.stop() }
            localRecorder = null
            if (recorded == null) {
                localRecordSaving = false
                localRecordLiveText = ""
                toast("录音失败：${recorder.lastError ?: "没有采集到音频"}")
                return@launch
            }
            val now = System.currentTimeMillis()
            val stamp = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(now))
            val name = LocalFilesRules.normalizeName("录音 $stamp.wav")
            val id = LocalFilesRules.nextId(localFiles.map { it.id }.toSet(), now)
            var txPath = ""
            var finalPath = recorded.file.absolutePath
            withContext(Dispatchers.IO) {
                val dir = File(app.filesDir, "local_audio").apply { mkdirs() }
                val target = File(dir, "$id.wav")
                if (recorded.file.absolutePath != target.absolutePath) {
                    if (recorded.file.renameTo(target)) finalPath = target.absolutePath
                }
                val tx = recorded.transcript
                if (tx != null) {
                    val txDir = File(app.filesDir, "local_transcripts").apply { mkdirs() }
                    val txFile = File(txDir, "$id.json")
                    txFile.writeText(AsrTranscriptCodec.encode(tx))
                    txPath = txFile.absolutePath
                }
                prefs.localFilesJson = LocalFilesCodec.encode(
                    localFiles + LocalAudio(id, name, finalPath, recorded.durationMs, tx != null, txPath, now)
                )
            }
            val item = LocalAudio(id, name, finalPath, recorded.durationMs, txPath.isNotBlank(), txPath, now)
            localFiles = localFiles + item
            localRecordSaving = false
            localRecordLiveText = ""
            if (item.done) {
                toast("录音已保存并完成转写：${item.name}")
            } else {
                toast("录音已保存（${StatsRules.formatListened(item.durationMs)}）· 可点批量转写")
            }
        }
    }

    /** 取消录音并删除临时音频。 */
    fun cancelLocalRecording() {
        if (localRecordSaving) return
        localRecordTimerJob?.cancel()
        localRecordTimerJob = null
        localRecorder?.cancel()
        localRecorder = null
        localRecording = false
        localRecordElapsedMs = 0L
        localRecordLiveText = ""
        localRecordLiveActive = false
        toast("已取消录音")
    }

    fun removeLocalAudio(id: String) {
        val item = localFiles.firstOrNull { it.id == id } ?: return
        val snapshot = localFiles - item
        localFiles = snapshot
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { File(item.audioPath).delete() }
                if (item.transcriptPath.isNotBlank()) runCatching { File(item.transcriptPath).delete() }
                prefs.localFilesJson = LocalFilesCodec.encode(snapshot)
            }
        }
        toast("已移除本地文件")
    }

    /** 批量离线转写：逐条读取本机音频，真实 Vosk 转写后把文字稿落到 local_transcripts。 */
    fun transcribeLocalFiles() {
        if (localBatchRunning || asrJob?.isActive == true) {
            toast("正在转写中，请稍候…")
            return
        }
        if (!asrModelReady) {
            toast("请先下载离线语音模型（约 42 MB），可在 设置 → 本地模型 下载")
            return
        }
        val pending = LocalFilesRules.pending(localFiles) { File(it.audioPath).isFile }
        if (pending.isEmpty()) {
            toast(if (localFiles.isEmpty()) "还没有导入本地文件" else "本地文件都已转写")
            return
        }
        localBatchRunning = true
        localBatchFraction = 0f
        localBatchStage = "准备转写 ${pending.size} 个本地文件…"
        localBatchJob = viewModelScope.launch {
            var completed = 0
            var failure: String? = null
            try {
                val app = getApplication<Application>()
                for (item in pending) {
                    if (localBatchRunning) localActiveId = item.id
                    localBatchFraction = 0f
                    localBatchStage = "${item.name} · 准备本地转写…"
                    val result = runInterruptible(Dispatchers.IO) {
                        asrRepository.transcribe(File(item.audioPath)) { progress ->
                            mainHandler.post {
                                if (localBatchRunning) {
                                    localBatchFraction = progress.fraction.coerceIn(0f, 1f)
                                    localBatchStage = "${item.name} · ${progress.stage}"
                                }
                            }
                        }
                    }
                    // 文字稿编码与写盘留在 IO 线程，不回主线程做文件写入。
                    val txPath = withContext(Dispatchers.IO) {
                        val txDir = File(app.filesDir, "local_transcripts").apply { mkdirs() }
                        val txFile = File(txDir, "${item.id}.json")
                        txFile.writeText(AsrTranscriptCodec.encode(result))
                        txFile.absolutePath
                    }
                    localFiles = localFiles.map {
                        if (it.id == item.id) it.copy(done = true, transcriptPath = txPath) else it
                    }
                    val snapshot = localFiles
                    withContext(Dispatchers.IO) { prefs.localFilesJson = LocalFilesCodec.encode(snapshot) }
                    completed += 1
                }
                toast("本地转写完成：$completed 个文件")
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                failure = t.message ?: t.javaClass.simpleName
                toast(
                    if (completed > 0) "已转写 $completed 个，下一个失败：$failure"
                    else "本地转写失败：$failure"
                )
            } finally {
                localBatchJob = null
                localBatchRunning = false
                localActiveId = null
                localBatchFraction = null
                localBatchStage = ""
            }
        }
    }

    fun cancelLocalTranscribe() {
        localBatchJob?.cancel()
        localBatchJob = null
        localBatchRunning = false
        localActiveId = null
        localBatchFraction = null
        localBatchStage = ""
        toast("已取消本地转写")
    }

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
    }

    fun removeRecentSearch(term: String) {
        recentSearches = recentSearches.filter { it != term }
    }

    fun clearRecentSearches() {
        val n = recentSearches.size
        recentSearches = emptyList()
        toast(if (n == 0) "最近搜索已经是空的" else "已清空 $n 条最近搜索")
    }

    fun openMe() {
        isMeOpen = true
    }

    fun closeMe() {
        isMeOpen = false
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
        listenLog = listenLog.recordRead(episodeId, System.currentTimeMillis())
        listenLogDirty = true
        persistListenLog()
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
        if (libraryView != value) {
            libraryView = value
            prefs.libraryView = value
        }
        if (screen != Screen.Wall) {
            isPlayerOpen = false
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

    // ---------- 播放 ----------
    private fun onPlaybackState(state: PlaybackUiState) {
        val old = playbackState
        if (state != old) {
            playbackState = state
        }
        syncRadioIcyMetadata(state, old)
        if (state.error != null && state.error != lastShownError) {
            lastShownError = state.error
            toast("播放失败：${state.error.take(90)}")
        }
        if (old.isPlaying && !state.isPlaying) {
            updateProgressFromPlayback(save = true)
        } else if (
            state.connected && !state.isPlaying && !state.ended && old.currentMediaId == state.currentMediaId &&
            old.positionMs != state.positionMs
        ) {
            // 暂停态拖动进度条：由 MediaController 事件驱动，立刻落盘（原 500ms tick 在暂停态已停）。
            updateProgressFromPlayback(save = true)
        }
        if (state.ended && !old.ended) {
            onPlaybackEnded()
        }
        syncFloatingSubtitleService()
    }

    /** Media3 在 onMetadata 里下发 ICY StreamTitle（见 IcyMetadataBus）；这里解析后写入 Compose 状态，供底栏/播放页稳定订阅。 */
    private fun syncRadioIcyMetadata(state: PlaybackUiState, old: PlaybackUiState) {
        val live = activeStation
        if (live == null || state.currentMediaId != radioMediaId(live)) {
            if (radioIcyNowPlaying != null) radioIcyNowPlaying = null
            lastIcyRaw = null
            return
        }
        val mediaId = state.currentMediaId
        val raw = IcyMetadataBus.title?.takeIf { IcyMetadataBus.mediaId == mediaId }
        if (raw == lastIcyRaw) {
            if (raw == null && old.currentMediaId != mediaId && radioIcyNowPlaying != null) {
                radioIcyNowPlaying = null
            }
            return
        }
        lastIcyRaw = raw
        val parsed = if (raw != null) RadioNowPlayingRules.fromIcy(live, raw) else null
        if (parsed != radioIcyNowPlaying) radioIcyNowPlaying = parsed
    }

    private fun stopRadioSession() {
        activeStation = null
        lastIcyRaw = null
        radioNowPlayingJob?.cancel()
        radioNowPlayingJob = null
        radioApiNowPlayingStationId = null
        radioApiNowPlaying = null
        radioIcyNowPlaying = null
    }

    /** 悬浮字幕 FGS 仅在「开关开启 + 正在播放 + 有悬浮窗权限」时驻留；暂停/停止即关闭服务与悬浮窗。 */
    private fun syncFloatingSubtitleService() {
        val app = getApplication<Application>()
        val playing = playbackState.connected && playbackState.isPlaying && !playbackState.ended
        val wanted = moduleFloat && moduleTranscript && playing &&
            android.provider.Settings.canDrawOverlays(app)
        if (wanted) {
            if (!floatingServiceStarted) {
                floatingServiceStarted = true
                FloatingSubtitleService.start(app)
            }
        } else if (floatingServiceStarted) {
            floatingServiceStarted = false
            FloatingSubtitleService.stop(app)
            if (!moduleFloat) FloatingSubtitleBus.reset()
        }
    }

    fun playEpisode(episode: Episode, fromBeginning: Boolean = false) {
        if (!episode.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        val show = show(episode.showId)
        stopRadioSession()
        videoModeEpisodeId = null
        clearRepeat()
        selectedEpisodeId = episode.id
        lastShownError = null
        prefs.lastEpisodeId = episode.id
        val duration = episode.durationSec * 1000L
        val saved = progress[episode.id] ?: 0L
        val start = PlaybackRules.startPositionMs(
            savedMs = saved,
            durationMs = duration,
            fromBeginning = fromBeginning,
            skipIntro = skipIntro,
        )
        playback.playEpisode(episode, show, start, speed, mediaUrlFor(episode))
    }

    fun onEpisodePlayClicked(episode: Episode) {
        val state = playbackState
        if (selectedEpisodeId == episode.id && state.currentMediaId == episode.id && !state.ended) {
            togglePlay()
        } else {
            playEpisode(episode)
        }
    }

    fun playShowLatest(showId: String) {
        val latest = episodesOf(showId).firstOrNull()
        if (latest == null) {
            toast("这个节目还没有单集")
            return
        }
        playEpisode(latest)
    }

    fun togglePlay() {
        if (liveStation() != null) {
            playback.toggle()
            return
        }
        val ep = currentEpisode() ?: return
        if (!ep.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        val state = playbackState
        if (state.currentMediaId == ep.id && !state.ended) {
            playback.toggle()
        } else {
            playEpisode(ep)
        }
    }

    fun retryPlayback() {
        val live = liveStation()
        if (live != null) {
            lastShownError = null
            val subtitle = listOf(live.country, live.tags).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "网络电台 · 直播" }
            playback.playStream(radioMediaId(live), live.url, live.name, subtitle)
            return
        }
        val ep = currentEpisode() ?: return
        lastShownError = null
        if (ep.hasAudio) playAndSeek(ep, progressMs(ep))
    }

    fun pausePlayback() {
        playback.pause()
    }

    fun playAndSeek(episode: Episode, positionMs: Long) {
        if (!episode.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        stopRadioSession()
        videoModeEpisodeId = null
        clearRepeat()
        selectedEpisodeId = episode.id
        lastShownError = null
        prefs.lastEpisodeId = episode.id
        val max = episode.durationSec * 1000L
        playback.playEpisode(episode, show(episode.showId), positionMs.coerceIn(0L, max), speed, mediaUrlFor(episode))
    }

    // ---------- 离线下载（任务持久化 + 跨进程续传） ----------
    fun localDownloadFile(episodeId: String): java.io.File? {
        val file = downloadRepo.fileFor(episodeId)
        return if (isDownloaded(episodeId) && (downloadedSizes[episodeId] ?: 0L) > 0L) file else null
    }

    fun hasLocalAudio(episodeId: String): Boolean = localDownloadFile(episodeId) != null

    private fun mediaUrlFor(episode: Episode): String? {
        return localDownloadFile(episode.id)?.toURI()?.toString() ?: episode.playableUrl
    }

    // ---------- 真实视频（RSS video enclosure） ----------
    private var videoModeEpisodeId: String? = null

    fun isVideoActive(episodeId: String): Boolean =
        videoModeEpisodeId == episodeId && playbackState.currentMediaId == episodeId

    private fun videoUrlFor(episode: Episode): String? {
        val video = episode.videoUrl?.takeIf { it.isNotBlank() } ?: return null
        val local = localDownloadFile(episode.id)
        // 仅当本集下载的就是视频文件（纯视频源 audioUrl == videoUrl）时才优先本地文件。
        return if (local != null && episode.audioUrl == video) local.toURI().toString() else video
    }

    /** 用真实视频流起播；可继续使用已有进度与倍速。 */
    fun playVideo(episode: Episode, fromBeginning: Boolean = false) {
        val url = videoUrlFor(episode)
        if (url == null) {
            toast("该单集 RSS 未提供视频流")
            return
        }
        stopRadioSession()
        clearRepeat()
        selectedEpisodeId = episode.id
        lastShownError = null
        prefs.lastEpisodeId = episode.id
        videoModeEpisodeId = episode.id
        val duration = episode.durationSec * 1000L
        val saved = progress[episode.id] ?: 0L
        val start = PlaybackRules.startPositionMs(
            savedMs = saved,
            durationMs = duration,
            fromBeginning = fromBeginning,
            skipIntro = skipIntro,
        )
        playback.playEpisode(episode, show(episode.showId), start, speed, url)
    }

    fun toggleVideo(episode: Episode) {
        if (!episode.hasVideo) {
            toast("该单集 RSS 未提供视频流")
            return
        }
        if (isVideoActive(episode.id) && !playbackState.ended) {
            playback.toggle()
        } else {
            playVideo(episode)
        }
    }

    fun isDownloaded(episodeId: String): Boolean = episodeId in downloadedIds

    fun downloadFraction(episodeId: String): Float? = downloadProgress[episodeId]

    fun downloadedBytes(episodeId: String): Long = downloadedSizes[episodeId] ?: 0L

    fun downloadedTotalBytes(): Long = downloadedSizes.values.sum()

    fun pendingDownloadCount(): Int = runCatching { downloadRepo.listTasks().size }.getOrDefault(0)

    private fun applyDownloadedSnapshot(snapshot: Pair<Set<String>, Map<String, Long>>) {
        downloadedSizes = snapshot.second
        downloadedIds = snapshot.first
    }

    private fun loadDownloadedSnapshot(): Pair<Set<String>, Map<String, Long>> {
        val ids = downloadRepo.listIds()
        return ids to ids.associateWith { downloadRepo.sizeOf(it) }
    }

    private suspend fun loadDownloadedSnapshotAsync(): Pair<Set<String>, Map<String, Long>> =
        withContext(Dispatchers.IO) { loadDownloadedSnapshot() }

    fun startDownload(episode: Episode) {
        if (!episode.hasAudio) {
            toast("该单集没有可下载的音频或视频地址")
            return
        }
        if (DownloadNetworkRules.shouldBlock(wifiOnlyDownload, isOnUnmeteredTransport())) {
            toast("已开启只在 Wi-Fi 下下载，请连接 Wi-Fi 后重试")
            return
        }
        if (isDownloaded(episode.id)) {
            toast("已下载这一集")
            return
        }
        if (downloadJobs[episode.id]?.isActive == true) {
            toast("正在下载这一集…")
            return
        }
        val url = episode.playableUrl ?: return
        val task = DownloadTask(
            episodeId = episode.id,
            url = url,
            title = episode.title,
            showName = show(episode.showId)?.name.orEmpty(),
            createdAt = System.currentTimeMillis(),
        )
        startDownloadInternal(episode.id, task)
    }

    private fun startDownloadInternal(episodeId: String, task: DownloadTask) {
        if (downloadJobs[episodeId]?.isActive == true) return
        downloadProgress = downloadProgress + (episodeId to (downloadProgress[episodeId] ?: 0f))
        val job = viewModelScope.launch {
            try {
                runInterruptible(Dispatchers.IO) {
                    downloadRepo.download(task) { fraction ->
                        mainHandler.post {
                            val current = downloadProgress[episodeId] ?: return@post
                            if (fraction > current) {
                                downloadProgress = downloadProgress + (episodeId to fraction.coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                applyDownloadedSnapshot(loadDownloadedSnapshotAsync())
                downloadProgress = downloadProgress - episodeId
                // 对齐原型「下载的单集会连文字稿一起存下来，离线也能读」：
                // 下载完成后顺带把在线文字稿落盘到 files/transcripts；内置/离线 ASR 稿本就可离线读取。
                episode(episodeId)?.let { ep ->
                    if (downloadTranscript && (!ep.transcriptAsset.isNullOrBlank() || !ep.transcriptUrl.isNullOrBlank())) {
                        runCatching { transcriptRepository.load(ep, force = false) }
                    }
                }
                toast("已下载：${task.title}")
            } catch (c: CancellationException) {
                downloadProgress = downloadProgress - episodeId
                throw c
            } catch (t: Throwable) {
                downloadProgress = downloadProgress - episodeId
                toast("下载失败：${t.message ?: t.javaClass.simpleName}")
            } finally {
                downloadJobs.remove(episodeId)
            }
        }
        downloadJobs[episodeId] = job
    }

    /** 启动时（以及外部 RSS 加载完成后）恢复 tasks.json 里未完成的任务，自动续传 .part。 */
    private suspend fun resumePendingDownloads() {
        val tasks = withContext(Dispatchers.IO) {
            runCatching { downloadRepo.pendingTasks() }.getOrDefault(emptyList())
        }
        for (task in tasks) {
            if (task.episodeId in resumedTaskIds) continue
            val ep = episode(task.episodeId) ?: continue
            if (!ep.hasAudio || isDownloaded(task.episodeId)) continue
            resumedTaskIds.add(task.episodeId)
            if (downloadJobs[task.episodeId]?.isActive == true) continue
            toast("继续未完成的下载：${task.title}")
            startDownloadInternal(task.episodeId, task)
        }
        withContext(Dispatchers.IO) { runCatching { downloadRepo.deleteOrphanParts() } }
    }

    fun cancelDownload(episodeId: String) {
        downloadJobs.remove(episodeId)?.cancel()
        downloadProgress = downloadProgress - episodeId
        resumedTaskIds.remove(episodeId)
        viewModelScope.launch {
            withContext(Dispatchers.IO) { downloadRepo.delete(episodeId) }
            applyDownloadedSnapshot(loadDownloadedSnapshotAsync())
        }
        toast("已取消下载")
    }

    fun deleteDownload(episodeId: String) {
        downloadJobs.remove(episodeId)?.cancel()
        downloadProgress = downloadProgress - episodeId
        resumedTaskIds.remove(episodeId)
        viewModelScope.launch {
            withContext(Dispatchers.IO) { downloadRepo.delete(episodeId) }
            applyDownloadedSnapshot(loadDownloadedSnapshotAsync())
        }
        toast("已删除下载")
    }

    fun clearDownloads() {
        val active = downloadJobs.keys.toList()
        active.forEach { downloadJobs.remove(it)?.cancel() }
        val idsToDelete = downloadedIds + active
        downloadProgress = emptyMap()
        resumedTaskIds.clear()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val pending = runCatching { downloadRepo.listTasks().map { it.episodeId } }.getOrDefault(emptyList())
                (idsToDelete + pending).distinct().forEach { downloadRepo.delete(it) }
            }
            applyDownloadedSnapshot(loadDownloadedSnapshotAsync())
            toast("已删除全部下载")
        }
    }

    // ---------- 电台（直播流） ----------
    fun radioMediaId(station: RadioStation): String = "radio:${station.id}"

    /** 当前正在播放的直播台；切回任意单集（playEpisode/playAndSeek）时清空。 */
    fun liveStation(): RadioStation? = activeStation

    fun isRadioFavorite(stationId: String): Boolean = radioFavorites.any { it.id == stationId }

    fun loadRadio(category: String = "all", force: Boolean = false) {
        if (category == "fav") return
        if (!force && radioCategoryLoaded == category && radioStations.isNotEmpty()) return
        radioJob?.cancel()
        radioLoading = true
        radioError = null
        radioJob = viewModelScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { radioRepository.fetch(category) } }
            result.onSuccess { (stations, fallback) ->
                radioStations = stations
                radioFallback = fallback
                radioCategoryLoaded = category
                radioError = null
            }.onFailure { error ->
                radioError = error.message ?: error.javaClass.simpleName
            }
            radioLoading = false
        }
    }

    /** 拉取电台所在时区今天的真实节目单；只适配有公开官方页面的电台，其余明确标为不支持。 */
    fun loadRadioSchedule(station: RadioStation, force: Boolean = false) {
        val provider = RadioScheduleRules.providerFor(station)
        if (provider == RadioScheduleProvider.NONE) {
            radioScheduleJob?.cancel()
            radioScheduleStationId = station.id
            radioSchedule = null
            radioScheduleLoading = false
            radioScheduleError = null
            radioScheduleFromCache = false
            radioScheduleUnsupported = true
            return
        }
        val now = System.currentTimeMillis()
        val today = RadioScheduleRules.dayKey(now, RadioScheduleRules.zone(provider))
        val sameStation = radioScheduleStationId == station.id
        if (!force && sameStation && !radioScheduleLoading &&
            radioScheduleError == null && radioSchedule != null && radioSchedule?.day == today
        ) return
        radioScheduleJob?.cancel()
        radioScheduleStationId = station.id
        // 切台时先清空上一台的节目单，避免新面板在加载期间顶着旧台的节目与来源标签。
        if (!sameStation) {
            radioSchedule = null
            radioScheduleFromCache = false
        }
        radioScheduleUnsupported = false
        radioScheduleLoading = true
        radioScheduleError = null
        radioScheduleJob = viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { radioScheduleRepository.fetch(station, now, force) }
            }
            if (radioScheduleStationId != station.id) return@launch
            result.onSuccess { res ->
                radioSchedule = res.schedule
                radioScheduleFromCache = res.fromCache
                radioScheduleError = null
            }.onFailure { error ->
                radioSchedule = null
                radioScheduleFromCache = false
                radioScheduleError = error.message ?: "节目单获取失败"
            }
            radioScheduleLoading = false
        }
    }

    fun toggleRadioFavorite(station: RadioStation) {
        val exists = isRadioFavorite(station.id)
        radioFavorites = if (exists) radioFavorites.filterNot { it.id == station.id } else radioFavorites + station
        prefs.radioFavoritesJson = RadioParsing.encodeStations(radioFavorites)
        toast(if (exists) "已取消收藏电台" else "已收藏电台：${station.name}")
    }

    /** 当前活动电台的正在播放：台方 API（带专辑/封面）优先，ICY 流内标题兜底；无数据返回 null。 */
    fun radioNowPlayingFor(station: RadioStation): RadioNowPlaying? {
        if (activeStation?.id != station.id) return null
        val api = radioApiNowPlaying?.takeIf { radioApiNowPlayingStationId == station.id }
        val icy = radioIcyNowPlaying?.takeIf { it.stationId == station.id }
        return RadioNowPlayingRules.merge(api, icy)
    }

    private fun startRadioNowPlayingPolling(station: RadioStation) {
        radioNowPlayingJob?.cancel()
        radioNowPlayingJob = null
        radioApiNowPlayingStationId = station.id
        radioApiNowPlaying = null
        radioIcyNowPlaying = null
        lastIcyRaw = null
        if (RadioNowPlayingRules.providerFor(station) == RadioNowPlayingProvider.NONE) return
        radioNowPlayingJob = viewModelScope.launch {
            while (isActive && activeStation?.id == station.id) {
                val fetched = runCatching {
                    withContext(Dispatchers.IO) { radioNowPlayingRepository.fetch(station) }
                }.getOrNull()
                if (activeStation?.id != station.id) return@launch
                if (fetched != null) {
                    radioApiNowPlayingStationId = station.id
                    radioApiNowPlaying = fetched
                }
                delay(RADIO_NOW_PLAYING_POLL_MS)
            }
        }
    }

    fun playStation(station: RadioStation) {
        if (station.url.isBlank()) {
            toast("这个电台没有可用的直播流地址")
            return
        }
        activeStation = station
        videoModeEpisodeId = null
        clearRepeat()
        lastShownError = null
        val subtitle = listOf(station.country, station.tags).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "网络电台 · 直播" }
        // 流地址可能带重定向；Media3 会跟随 HTTP 重定向。
        playback.playStream(radioMediaId(station), station.url, station.name, subtitle)
        startRadioNowPlayingPolling(station)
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

    // ---------- 收听统计 ----------
    fun listeningSummary(): ListeningSummary =
        StatsRules.summarize(shows, data?.episodesByShow.orEmpty(), progress)

    /** 本月/本周收听概览（我的月卡与统计页共用同一口径）。 */
    fun listenOverview(): ListenOverview = ListenLogRules.overview(
        log = listenLog,
        nowMs = System.currentTimeMillis(),
        showNames = shows.associate { it.id to it.name },
    )

    /** 收听历史：按最近收听时间倒序。 */
    fun listenHistory(): List<LastPlayed> = ListenLogRules.history(listenLog)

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
    private fun currentSyncSnapshot(): SyncSnapshot = SyncSnapshot(
        version = 1,
        exportedAt = System.currentTimeMillis(),
        progress = progress,
        subscriptions = subscriptions,
        favorites = favorites,
        prefs = SyncPrefs(
            speed = speed,
            bilingual = bilingual,
            autoNext = autoNext,
            skipIntro = skipIntro,
            gapless = gapless,
            seekBackSec = seekBackSec,
            seekForwardSec = seekForwardSec,
            readerFontSp = readerFontSp,
            readerLead = readerLead,
            autoScroll = autoScroll,
            wallCols = wallCols,
            wallpaper = wallpaper,
            tintStrength = tintStrength,
            skipAds = skipAds,
            skipLevel = skipLevel.key,
            excerpts = excerpts,
            adEdits = adEdits,
            intensiveProgress = intensiveSteps,
            intensiveCollapsed = intensiveCollapsed,
            notes = notes,
        ),
    )

    fun exportDataJson(): String = SyncCodec.encode(currentSyncSnapshot())

    /** 应用导入的同步 JSON：进度取较大值、订阅/收藏并集、偏好以导入文件为准。 */
    fun applySyncJson(raw: String): String {
        val incoming = SyncCodec.decode(raw)
        val merged = SyncCodec.merge(currentSyncSnapshot(), incoming)
        progress = merged.progress
        prefs.saveProgress(progress)
        subscriptions = merged.subscriptions
        prefs.subscriptions = subscriptions
        favorites = merged.favorites
        prefs.favorites = favorites
        applySyncPrefs(merged.prefs)
        return "已导入：进度 ${merged.progress.size} 集 · 订阅 ${merged.subscriptions.size} 个 · 收藏 ${merged.favorites.size} 集"
    }

    private fun applySyncPrefs(p: SyncPrefs) {
        speed = p.speed.coerceIn(0.5f, 3f)
        prefs.speed = speed
        playback.setSpeed(speed)
        bilingual = p.bilingual
        prefs.bilingual = bilingual
        autoNext = p.autoNext
        prefs.autoNext = autoNext
        skipIntro = p.skipIntro
        prefs.skipIntro = skipIntro
        gapless = p.gapless
        prefs.gapless = gapless
        seekBackSec = p.seekBackSec.coerceIn(5, 60)
        prefs.seekBackSec = seekBackSec
        seekForwardSec = p.seekForwardSec.coerceIn(5, 90)
        prefs.seekForwardSec = seekForwardSec
        readerFontSp = ReaderStyle.clampFont(p.readerFontSp)
        prefs.readerFontSp = readerFontSp
        readerLead = ReaderStyle.clampLead(p.readerLead)
        prefs.readerLead = readerLead
        autoScroll = p.autoScroll
        prefs.autoScroll = autoScroll
        wallCols = p.wallCols.coerceIn(2, 8)
        prefs.wallCols = wallCols
        wallpaper = if (p.wallpaper in WALLPAPERS.map { it.first }) p.wallpaper else "tint"
        prefs.wallpaper = wallpaper
        tintStrength = p.tintStrength.coerceIn(0.6f, 1.4f)
        prefs.tintStrength = tintStrength
        skipAds = p.skipAds
        prefs.skipAds = skipAds
        skipLevel = SkipLevel.fromKey(p.skipLevel)
        prefs.skipLevel = skipLevel.key
        excerpts = p.excerpts.take(Excerpts.EXCERPT_MAX)
        prefs.excerptsJson = Excerpts.encode(excerpts)
        adEdits = p.adEdits
        prefs.adEditsJson = AdScan.encodeEdits(adEdits)
        intensiveSteps = p.intensiveProgress
        prefs.intensiveProgressJson = Intensive.encodeProgress(intensiveSteps)
        intensiveCollapsed = p.intensiveCollapsed
        prefs.intensiveCollapsed = intensiveCollapsed
        notes = p.notes
        prefs.notesJson = Intensive.encodeNotes(notes)
        clearRepeat()
        lastSkippedAd = null
    }

    fun exportToUri(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = exportDataJson()
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                        ?: error("无法打开输出文件")
                }.isSuccess
            }
            toast(if (ok) "已导出全部数据（进度 ${progress.size} 集）" else "导出失败：无法写入所选文件")
        }
    }

    fun importFromUri(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("无法打开输入文件")
                }.getOrNull()
            }
            if (text == null) {
                toast("导入失败：无法读取所选文件")
                return@launch
            }
            runCatching { applySyncJson(text) }
                .onSuccess { toast(it) }
                .onFailure { toast("导入失败：${it.message ?: "文件格式不正确"}") }
        }
    }

    // ---------- 自动备份 / CSV·Markdown 导出 / WebDAV 跨设备同步 ----------
    private fun backupsDir(): File = File(getApplication<Application>().filesDir, "backups").apply { mkdirs() }

    private fun countBackups(): Int = runCatching {
        backupsDir().list()?.count { it.matches(Regex("^backup-\\d{4}-\\d{2}-\\d{2}\\.json$")) } ?: 0
    }.getOrDefault(0)

    fun applyAutoBackup(value: Boolean) {
        autoBackup = value
        prefs.autoBackup = value
        if (value) {
            maybeAutoBackup(forceToast = true)
        } else {
            toast("已关闭自动备份")
        }
    }

    /** 每天最多写一份本机备份，保留最近 7 份；仅写应用私有 files/backups，不联网。 */
    private fun maybeAutoBackup(forceToast: Boolean = false) {
        val today = BackupRules.dateKey(System.currentTimeMillis())
        if (!BackupRules.shouldRun(autoBackup, lastBackupDate, today)) return
        if (autoBackupJob?.isActive == true) return
        lastBackupDate = today
        prefs.lastBackupDate = today
        autoBackupJob = viewModelScope.launch {
            // 快照序列化、写盘、裁剪旧备份与统计份数全部在 IO 线程完成。
            val outcome = withContext(Dispatchers.IO) {
                val ok = runCatching {
                    val payload = exportDataJson()
                    val dir = backupsDir()
                    val tmp = File(dir, BackupRules.fileName(today) + ".tmp")
                    tmp.writeText(payload)
                    AtomicFiles.replace(tmp, File(dir, BackupRules.fileName(today)))
                    val names = dir.list()?.toList().orEmpty()
                    BackupRules.prune(names).forEach { runCatching { File(dir, it).delete() } }
                }.isSuccess
                ok to countBackups()
            }
            val ok = outcome.first
            backupCount = outcome.second
            if (!ok) {
                lastBackupDate = ""
                prefs.lastBackupDate = ""
                toast("自动备份失败：无法写入本机备份目录")
            } else if (forceToast) {
                toast("已备份到本机（保留最近 ${BackupRules.KEEP} 份）")
            }
        }
    }

    fun exportListenCsvToUri(uri: Uri) {
        val payload = DataExports.listenCsv(listenLog)
        exportTextToUri(uri, payload, "收听记录 CSV（${listenLog.days.size} 天）")
    }

    fun exportNotesMarkdownToUri(uri: Uri) {
        val payload = DataExports.notesMarkdown(notes, bookmarks)
        exportTextToUri(uri, payload, "笔记与书签 Markdown（${notes.size} 条笔记 · ${bookmarks.size} 条书签）")
    }

    private fun exportTextToUri(uri: Uri, payload: String, label: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                        ?: error("无法打开输出文件")
                }.isSuccess
            }
            toast(if (ok) "已导出$label" else "导出失败：无法写入所选文件")
        }
    }

    /**
     * 保存 WebDAV 配置：地址只接受 https 目录且禁止内嵌账号密码；密码用 Keystore 加密。
     * 地址或用户名变更时必须重新输入密码，旧密码会立即清空，绝不复用到新主机。
     */
    fun saveWebDavConfig(urlRaw: String, userRaw: String, passwordRaw: String): Boolean {
        val normalized = WebDavRules.normalizeBase(urlRaw)
        if (normalized == null) {
            toast("WebDAV 地址无效：需要 https 目录，不能内嵌账号密码或带查询参数")
            return false
        }
        val newUser = userRaw.trim()
        val endpointChanged = normalized != webDavUrl || newUser != webDavUser
        if (passwordRaw.isEmpty() && endpointChanged && webDavHasPassword) {
            if (webDavSaving) return false
            webDavPassword = ""
            webDavHasPassword = false
            viewModelScope.launch {
                withContext(Dispatchers.IO) { runCatching { webDavSecretStore.clear() } }
            }
            toast("WebDAV 地址或用户名已变更，请重新输入应用密码后保存")
            return false
        }
        if (passwordRaw.isNotEmpty()) {
            if (webDavSaving) return false
            webDavSaving = true
            viewModelScope.launch {
                val ok = withContext(Dispatchers.IO) { webDavSecretStore.save(passwordRaw) }
                webDavSaving = false
                if (!ok) {
                    toast("无法加密保存 WebDAV 密码，未保存配置")
                    return@launch
                }
                webDavPassword = passwordRaw
                webDavHasPassword = true
                webDavUrl = normalized
                webDavUser = newUser
                prefs.webDavUrl = webDavUrl
                prefs.webDavUser = webDavUser
                syncMessage = null
                toast("已保存 WebDAV 配置 · ${WebDavRules.hostLabel(normalized)}")
            }
            return true
        }
        webDavUrl = normalized
        webDavUser = newUser
        prefs.webDavUrl = webDavUrl
        prefs.webDavUser = webDavUser
        syncMessage = null
        toast("已保存 WebDAV 配置 · ${WebDavRules.hostLabel(normalized)}")
        return true
    }

    fun applySyncEnabled(value: Boolean) {
        if (value && !webDavConfigured) {
            toast("请先配置 WebDAV 地址与账号")
            return
        }
        syncEnabled = value
        prefs.syncEnabled = value
        if (value) {
            syncNow()
        } else {
            syncJob?.cancel()
            syncBusy = false
            syncMessage = null
            toast("已关闭跨设备同步")
        }
    }

    /** 跨设备同步：下载远端快照 → 与本机合并 → 上传合并结果 → 应用合并结果到本机。 */
    fun syncNow() {
        if (!webDavConfigured) {
            toast("请先配置 WebDAV 地址与账号")
            return
        }
        if (syncBusy) return
        val local = currentSyncSnapshot()
        val localJson = SyncCodec.encode(local)
        syncBusy = true
        syncMessage = "正在同步…"
        syncJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val client = WebDavClient(webDavUrl, webDavUser, webDavPassword.orEmpty())
                    val remoteRaw = client.get()
                    val outgoing = if (remoteRaw != null) {
                        val remote = SyncCodec.decode(remoteRaw)
                        SyncCodec.encode(SyncCodec.merge(local, remote))
                    } else localJson
                    client.put(outgoing)
                    outgoing to (remoteRaw != null)
                }
            }
            syncBusy = false
            result.onSuccess { (outgoing, hadRemote) ->
                runCatching { applySyncJson(outgoing) }
                val now = System.currentTimeMillis()
                lastSyncAt = now
                prefs.lastSyncAt = now
                syncMessage = if (hadRemote) "已合并远端与本机数据并上传" else "远端为空，已上传本机数据"
                toast("跨设备同步完成：${syncMessage}")
            }.onFailure { error ->
                val msg = when (error) {
                    is WebDavException -> error.message ?: "WebDAV 请求失败"
                    else -> error.message ?: error.javaClass.simpleName
                }
                syncMessage = "同步失败：$msg"
                toast(syncMessage!!)
            }
        }
    }

    // ---------- 清除本地数据 ----------
    fun clearListenRecords() {
        clearProgress()
    }

    /**
     * 清除全部本地数据（手动清除）：清空偏好、Keystore 密钥别名、全部私有目录与缓存，
     * 不保留偏好副本（含历史 broken 隔离目录一并删除），最后以 CLEAR_TASK 重启 MainActivity 回到首次安装状态。
     */
    fun wipeAllLocalData() {
        syncJob?.cancel()
        autoBackupJob?.cancel()
        transcriptJob?.cancel()
        localBatchJob?.cancel()
        playback.stopAndClear()
        floatingServiceStarted = false
        runCatching { FloatingSubtitleService.stop(getApplication()) }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val files = app.filesDir
                    prefs.clearAll()
                    runCatching { aiSecretStore.clear() }
                    runCatching { webDavSecretStore.clear() }
                    files.listFiles()?.forEach { child -> runCatching { child.deleteRecursively() } }
                    app.cacheDir.listFiles()?.forEach { child -> runCatching { child.deleteRecursively() } }
                }.isSuccess
            }
            if (!ok) {
                toast("清除本地数据失败：无法清理应用私有目录")
                return@launch
            }
            val app = getApplication<Application>()
            val intent = Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("myt_wiped", true)
            app.startActivity(intent)
        }
    }

    // ---------- 外部 RSS 源 ----------
    private fun externalShowId(url: String): String = "ext:${PodcastRss.stableHash(url, 10)}"

    fun refreshExternalFeed(url: String) {
        loadExternalFeed(url, force = true, notify = true)
    }

    private fun registerExternalFeed(normalized: String): Boolean {
        if (normalized in externalFeedUrls) return false
        externalFeedUrls = externalFeedUrls + normalized
        prefs.externalFeeds = externalFeedUrls
        loadExternalFeed(normalized, force = false, notify = false)
        return true
    }

    fun addExternalFeed(raw: String): Boolean {
        val normalized = ExternalFeedMapper.normalizeUrl(raw)
        if (normalized == null) {
            toast("请输入有效的 RSS 地址（http/https）")
            return false
        }
        if (!registerExternalFeed(normalized)) {
            toast("这个 RSS 源已经在列表里了")
            return false
        }
        toast("已添加外部 RSS：${PodcastRss.hostOf(normalized)}")
        return true
    }

    fun removeExternalFeed(url: String) {
        externalJobs.remove(url)?.cancel()
        val showId = externalShowId(url)
        val removedShow = externalShows.firstOrNull { it.id == showId }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                feedRepository.deleteFeed(url)
                removedShow?.let { coverRepository.forgetRemote(it) }
            }
        }
        externalShows = externalShows.filterNot { it.id == showId }
        val removedEps = externalEpisodesByShow[showId].orEmpty().map { it.id }.toSet()
        externalEpisodesByShow = externalEpisodesByShow - showId
        externalEpisodesById = externalEpisodesById.filterKeys { it !in removedEps }
        chapterStates = chapterStates.filterKeys { it !in removedEps }
        externalFeedStates = externalFeedStates - url
        externalFeedUrls = externalFeedUrls - url
        prefs.externalFeeds = externalFeedUrls
        if (showId in subscriptions) {
            subscriptions = subscriptions - showId
            prefs.subscriptions = subscriptions
        }
        if (selectedEpisodeId in removedEps) {
            selectedEpisodeId = data?.episodesById?.values?.firstOrNull()?.id
        }
        toast("已移除外部 RSS：${PodcastRss.hostOf(url)}")
    }

    private fun loadExternalFeed(url: String, force: Boolean, notify: Boolean) {
        val current = externalFeedStates[url] ?: ExternalFeedState(url)
        if (!notify && current.loading) return
        externalFeedStates = externalFeedStates + (url to current.copy(loading = true, error = null))
        externalJobs[url]?.cancel()
        val job = viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val feed = feedRepository.loadFeed(url, force = force)
                    val entry = ExternalFeedMapper.build(url, feed)
                    if (entry.episodes.isEmpty()) throw java.io.IOException("RSS 中未找到可播放的音频或视频单集")
                    entry
                }
            }
            result.onSuccess { entry ->
                val show = entry.show ?: return@onSuccess
                val eps = entry.episodes
                externalShows = externalShows.filterNot { it.id == show.id } + show
                externalEpisodesByShow = externalEpisodesByShow + (show.id to eps)
                val oldIds = externalEpisodesById.keys.filter { it.startsWith("${show.id}:") }.toSet()
                externalEpisodesById = externalEpisodesById.filterKeys { it !in oldIds } + eps.associateBy { it.id }
                chapterStates = chapterStates.filterKeys { it !in oldIds }
                if (show.id !in subscriptions) {
                    subscriptions = subscriptions + show.id
                    prefs.subscriptions = subscriptions
                }
                externalFeedStates = externalFeedStates + (url to ExternalFeedState(
                    url = url,
                    loading = false,
                    error = null,
                    showName = show.name,
                    episodeCount = eps.size,
                    fetchedAt = entry.fetchedAt,
                ))
                if (notify) toast("已刷新：${show.name} · ${eps.size} 集")
                if (autoDownloadLatest) {
                    val latest = eps.firstOrNull()
                    if (latest != null && !isDownloaded(latest.id) && downloadFraction(latest.id) == null) {
                        startDownload(latest)
                    }
                }
                resumePendingDownloads()
            }.onFailure { error ->
                if (error is CancellationException) return@onFailure
                val message = error.message ?: error.javaClass.simpleName
                externalFeedStates = externalFeedStates + (url to current.copy(loading = false, error = message))
                if (notify) toast("刷新失败：$message")
            }
        }
        externalJobs[url] = job
    }

    // ---------- 真实章节（RSS 章节标签 / Podcast Chapters JSON） ----------
    fun chaptersLoading(episodeId: String): Boolean = chapterStates[episodeId]?.loading == true

    fun chaptersChecked(episodeId: String): Boolean = chapterStates[episodeId]?.checked == true

    fun chapterError(episodeId: String): String? = chapterStates[episodeId]?.error

    fun refreshChapters(episodeId: String) {
        chapterJobs.remove(episodeId)?.cancel()
        aiChapterJobs.remove(episodeId)?.cancel()
        aiChapterBusyIds = aiChapterBusyIds - episodeId
        aiChapterErrors = aiChapterErrors - episodeId
        if (aiChapters.containsKey(episodeId)) {
            val next = aiChapters - episodeId
            aiChapters = next
            prefs.aiChaptersJson = AiChapterCodec.encode(next)
        }
        val base = baseEpisode(episodeId) ?: return
        chapterStates = chapterStates - episodeId
        val shown = show(base.showId)
        val feedUrlToInvalidate = shown?.feedUrl?.takeIf { base.chaptersUrl.isNullOrBlank() && it.isNotBlank() }
        val chaptersUrlToInvalidate = base.chaptersUrl?.takeIf { it.isNotBlank() }
        if (feedUrlToInvalidate != null || chaptersUrlToInvalidate != null) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    if (feedUrlToInvalidate != null) feedRepository.invalidateFeed(feedUrlToInvalidate)
                    if (chaptersUrlToInvalidate != null) feedRepository.invalidateChapters(chaptersUrlToInvalidate)
                }
                ensureChapters(episodeId)
            }
        } else {
            ensureChapters(episodeId)
        }
    }

    fun ensureChapters(episodeId: String) {
        val base = baseEpisode(episodeId) ?: return
        val state = chapterStates[episodeId]
        if (state?.checked == true || state?.loading == true) return
        val savedAi = aiChapters[episodeId]
        if (!savedAi.isNullOrEmpty()) {
            chapterStates = chapterStates + (episodeId to ChapterLoadState(
                chapters = savedAi,
                origin = "Gemini 生成（AI 章节）",
                checked = true,
            ))
            return
        }
        if (base.chapters.isNotEmpty()) {
            chapterStates = chapterStates + (episodeId to ChapterLoadState(
                chapters = base.chapters,
                origin = base.chaptersOrigin.ifBlank { "节目 RSS 内联章节" },
                checked = true,
            ))
            return
        }
        val shown = show(base.showId)
        val chaptersUrl = base.chaptersUrl
        if (chaptersUrl.isNullOrBlank() && (shown == null || shown.feedUrl.isBlank())) {
            chapterStates = chapterStates + (episodeId to ChapterLoadState(
                origin = "该单集没有 RSS 章节来源",
                checked = true,
            ))
            return
        }
        chapterStates = chapterStates + (episodeId to ChapterLoadState(loading = true))
        val job = viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    if (!chaptersUrl.isNullOrBlank()) {
                        val list = feedRepository.loadChapters(chaptersUrl)
                        ChapterLoadState(
                            chapters = list,
                            origin = "Podcast Chapters JSON（RSS 链接）",
                            checked = true,
                        )
                    } else {
                        val feed = feedRepository.loadFeed(shown!!.feedUrl)
                        val item = matchFeedItem(base, feed)
                            ?: throw java.io.IOException("节目 RSS 中未找到本集（可能已滚出 feed 或标题有改动）")
                        when {
                            item.chapters.isNotEmpty() -> ChapterLoadState(
                                chapters = item.chapters,
                                origin = "节目 RSS 内联章节（psc:chapter）",
                                checked = true,
                            )
                            !item.chaptersUrl.isNullOrBlank() -> {
                                val list = feedRepository.loadChapters(item.chaptersUrl!!)
                                ChapterLoadState(
                                    chapters = list,
                                    origin = "Podcast Chapters JSON（RSS 链接）",
                                    checked = true,
                                )
                            }
                            else -> ChapterLoadState(
                                chapters = emptyList(),
                                origin = "该集 RSS 未提供章节数据",
                                checked = true,
                            )
                        }
                    }
                }
            }
            if (chapterStates[episodeId]?.loading != true) return@launch
            result.onSuccess { chapterStates = chapterStates + (episodeId to it) }
                .onFailure { error ->
                    if (error is CancellationException) return@onFailure
                    chapterStates = chapterStates + (episodeId to ChapterLoadState(
                        origin = "章节加载失败",
                        error = error.message ?: error.javaClass.simpleName,
                        checked = true,
                    ))
                }
        }
        chapterJobs[episodeId] = job
    }

    // ---------- Gemini：配置 / 连接测试 ----------
    fun saveAiKey(raw: String): Boolean {
        val key = AiKeyRules.normalize(raw)
        if (key == null) {
            toast("API Key 格式无效：不能含空格，长度需在 12–256 位之间")
            return false
        }
        // Keystore 查找、AES-GCM 加密与落盘在 IO 线程完成，主线程只贴状态。
        if (aiKeySaving) return false
        aiKeySaving = true
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { aiSecretStore.save(key) }
            aiKeySaving = false
            if (ok) {
                aiApiKey = key
                aiConfigured = true
                aiKeyMask = AiKeyRules.mask(key)
                aiTestMessage = null
                toast("已保存 Gemini API Key（界面只显示末四位）")
            } else {
                toast("保存失败：本机安全密钥库不可用")
            }
        }
        return true
    }

    fun clearAiKey() {
        aiTestJob?.cancel()
        aiTesting = false
        aiTestMessage = null
        aiApiKey = null
        aiConfigured = false
        aiKeyMask = AiKeyRules.mask(null)
        viewModelScope.launch {
            withContext(Dispatchers.IO) { aiSecretStore.clear() }
            toast("已清除 Gemini API Key")
        }
    }

    fun applyAiModel(model: String) {
        val next = GeminiProtocol.normalizeModel(model)
        if (next == aiModel) return
        aiModel = next
        prefs.aiModel = next
        aiTestMessage = null
        toast("Gemini 模型已切换为 $next")
    }

    fun testAiConnection() {
        if (!aiConfigured) {
            toast("先保存 Gemini API Key")
            return
        }
        if (aiTesting) return
        aiTestJob?.cancel()
        aiTesting = true
        aiTestMessage = null
        aiTestJob = viewModelScope.launch {
            val result = runCatching {
                gemini.generate(
                    aiModel,
                    GeminiPrompts.TEST_PROMPT,
                    systemInstruction = GeminiPrompts.TEST_SYSTEM,
                    connectTimeoutMs = 8_000,
                    readTimeoutMs = 20_000,
                )
            }
            aiTesting = false
            result.onSuccess {
                aiTestMessage = "连接成功 · $aiModel 可用"
                toast("Gemini 连接成功")
            }.onFailure { error ->
                if (error is CancellationException) throw error
                val message = error.message ?: error.javaClass.simpleName
                aiTestMessage = "连接失败：$message"
                toast("Gemini 连接失败：$message")
            }
        }
    }

    // ---------- Gemini：广告段语义扫描 ----------
    fun aiAdsBusy(episodeId: String): Boolean = episodeId in aiAdBusyIds
    fun aiAdsError(episodeId: String): String? = aiAdErrors[episodeId]

    fun scanAdsWithAi(episodeId: String) {
        if (episodeId in aiAdBusyIds) return
        if (!aiConfigured) {
            toast("未配置 Gemini API Key，请到 设置 → AI 接口 配置")
            return
        }
        val ep = episode(episodeId) ?: return
        val lines = transcriptLinesFor(episodeId)
        if (lines.isEmpty()) {
            toast("文字稿还没加载完成，稍后再试")
            return
        }
        aiAdErrors = aiAdErrors - episodeId
        aiAdBusyIds = aiAdBusyIds + episodeId
        aiAdJobs[episodeId] = viewModelScope.launch {
            val result = runCatching {
                gemini.generate(
                    model = aiModel,
                    prompt = GeminiPrompts.adScan(ep.title, ep.durationSec, lines),
                    jsonMode = true,
                )
            }
            aiAdBusyIds = aiAdBusyIds - episodeId
            aiAdJobs.remove(episodeId)
            result.onSuccess { raw ->
                val ranges = GeminiProtocol.parseAdRanges(raw, ep.durationSec)
                val next = if (ranges.isEmpty()) aiAdRanges - episodeId else aiAdRanges + (episodeId to ranges)
                aiAdRanges = next
                prefs.aiAdsJson = AdScan.encodeRanges(next)
                aiAdErrors = aiAdErrors - episodeId
                toast(if (ranges.isEmpty()) "AI 语义扫描完成：未发现广告区间" else "AI 已找出 ${ranges.size} 段广告/推广，可手动忽略")
            }.onFailure { error ->
                if (error is CancellationException) throw error
                val message = error.message ?: error.javaClass.simpleName
                aiAdErrors = aiAdErrors + (episodeId to message)
                toast("AI 扫描失败：$message")
            }
        }
    }

    // ---------- Gemini：章节生成 ----------
    fun aiChaptersBusy(episodeId: String): Boolean = episodeId in aiChapterBusyIds
    fun aiChapterError(episodeId: String): String? = aiChapterErrors[episodeId]

    fun generateAiChapters(episodeId: String) {
        if (episodeId in aiChapterBusyIds) return
        if (!aiConfigured) {
            toast("未配置 Gemini API Key，请到 设置 → AI 接口 配置")
            return
        }
        val ep = episode(episodeId) ?: return
        val lines = transcriptLinesFor(episodeId)
        if (lines.isEmpty()) {
            toast("文字稿还没加载完成，稍后再试")
            return
        }
        chapterJobs.remove(episodeId)?.cancel()
        aiChapterErrors = aiChapterErrors - episodeId
        aiChapterBusyIds = aiChapterBusyIds + episodeId
        aiChapterJobs[episodeId] = viewModelScope.launch {
            val result = runCatching {
                gemini.generate(
                    model = aiModel,
                    prompt = GeminiPrompts.chapters(ep.title, ep.durationSec, lines),
                    jsonMode = true,
                )
            }
            aiChapterBusyIds = aiChapterBusyIds - episodeId
            aiChapterJobs.remove(episodeId)
            result.onSuccess { raw ->
                val chapters = GeminiProtocol.parseChapters(raw, ep.durationSec)
                if (chapters.isEmpty()) {
                    val message = "Gemini 未返回可用章节"
                    aiChapterErrors = aiChapterErrors + (episodeId to message)
                    toast("AI 生成章节失败：$message")
                    return@onSuccess
                }
                val next = aiChapters + (episodeId to chapters)
                aiChapters = next
                prefs.aiChaptersJson = AiChapterCodec.encode(next)
                chapterStates = chapterStates + (episodeId to ChapterLoadState(
                    chapters = chapters,
                    origin = "Gemini 生成（AI 章节）",
                    checked = true,
                ))
                aiChapterErrors = aiChapterErrors - episodeId
                toast("AI 已生成 ${chapters.size} 个章节")
            }.onFailure { error ->
                if (error is CancellationException) throw error
                val message = error.message ?: error.javaClass.simpleName
                aiChapterErrors = aiChapterErrors + (episodeId to message)
                toast("AI 生成章节失败：$message")
            }
        }
    }

    // ---------- Gemini：本集问答 / 生词释义 ----------
    fun askAiNow(episodeId: String, lines: List<TranscriptLine> = transcriptLinesFor(episodeId)) {
        if (!aiConfigured) {
            toast("未配置 Gemini API Key，请到 设置 → AI 接口 配置")
            return
        }
        val q = if (askEpisodeId == episodeId) askQuery.trim() else ""
        if (q.isEmpty()) {
            toast("先输入问题")
            return
        }
        if (lines.isEmpty()) {
            toast("这一集还没有可用文字稿，无法让 AI 回答")
            return
        }
        val hits = EpisodeAsk.pickContextLines(lines, q, EpisodeAsk.ASK_TOP)
        if (hits.isEmpty()) {
            toast("文字稿里没有检索到相关原话，换个关键词再试")
            return
        }
        aiAnswerJob?.cancel()
        val origin = AiAnswerState(episodeId = episodeId, question = q, loading = true)
        aiAnswer = origin
        aiAnswerJob = viewModelScope.launch {
            val result = runCatching {
                gemini.generate(
                    model = aiModel,
                    prompt = EpisodeAsk.buildPrompt(q, hits),
                    systemInstruction = EpisodeAsk.ASK_SYSTEM,
                )
            }
            val current = aiAnswer
            if (current == null || current.episodeId != episodeId || current.question != q) return@launch
            result.onSuccess { raw ->
                aiAnswer = current.copy(loading = false, answer = raw, error = "")
            }.onFailure { error ->
                if (error is CancellationException) throw error
                aiAnswer = current.copy(loading = false, error = error.message ?: error.javaClass.simpleName)
            }
        }
    }

    /** 生词释义：词 + 原句 + 译文交 Gemini，返回中文释义（含词性与语境义）。 */
    suspend fun aiDefineWord(word: String, sentenceEn: String, sentenceZh: String): Result<String> {
        if (!aiConfigured) {
            return Result.failure(GeminiException("未配置 Gemini API Key，请到 设置 → AI 接口 配置"))
        }
        return runCatching {
            val raw = gemini.generate(
                model = aiModel,
                prompt = GeminiPrompts.wordDefinition(word, sentenceEn, sentenceZh),
                jsonMode = true,
            )
            GeminiProtocol.parseWordDefinition(raw) ?: throw GeminiException("Gemini 返回的释义无法解析")
        }
    }

    private fun matchFeedItem(base: Episode, feed: RssFeed): RssItem? {
        val catalogId = base.id.removePrefix("${base.showId}:")
        feed.items.firstOrNull { it.guid == catalogId }?.let { return it }
        val wanted = normalizeTitle(base.title)
        return feed.items.firstOrNull { normalizeTitle(it.title) == wanted }
    }

    private fun normalizeTitle(text: String): String =
        text.lowercase(Locale.US).replace(Regex("[^a-z0-9\\u4e00-\\u9fff]+"), "")

    // ---------- 离线 ASR（Vosk） ----------
    fun downloadAsrModel(force: Boolean = false) {
        if (asrModelJob?.isActive == true) {
            toast("模型正在下载中…")
            return
        }
        asrModelError = null
        asrModelFraction = 0f
        asrModelStage = "准备下载模型…"
        asrModelJob = viewModelScope.launch {
            try {
                runInterruptible(Dispatchers.IO) {
                    asrRepository.downloadModel(force) { progress ->
                        mainHandler.post {
                            asrModelFraction = progress.fraction.coerceIn(0f, 1f)
                            asrModelStage = progress.stage
                        }
                    }
                }
                asrModelReady = asrRepository.isModelReady()
                asrModelSize = if (asrModelReady) asrRepository.modelSizeBytes() else 0L
                asrModelFraction = null
                asrModelStage = ""
                prefs.asrModelConfirmed = asrModelReady
                toast(if (asrModelReady) "离线语音模型已就绪（约 ${formatMb(asrModelSize)}）" else "模型文件不完整，请重试")
            } catch (c: CancellationException) {
                asrModelFraction = null
                asrModelStage = ""
                throw c
            } catch (t: Throwable) {
                asrModelFraction = null
                asrModelStage = ""
                asrModelError = t.message ?: t.javaClass.simpleName
                toast("模型下载失败：${asrModelError}")
            }
        }
    }

    fun cancelAsrModelDownload() {
        asrModelJob?.cancel()
        asrModelJob = null
        asrModelFraction = null
        asrModelStage = ""
        toast("已暂停模型下载（下次继续）")
    }

    fun deleteAsrModel() {
        if (asrModelDeleteJob?.isActive == true) {
            toast("正在删除离线语音模型，请稍候…")
            return
        }
        if (asrModelJob?.isActive == true) {
            toast("模型正在下载中，请先取消")
            return
        }
        if (asrJob?.isActive == true) {
            toast("正在离线转写中，请先取消转写")
            return
        }
        asrModelDeleting = true
        asrModelDeleteJob = viewModelScope.launch {
            try {
                // 模型目录约 42MB、上千个小文件，递归删除必须离开主线程。
                withContext(Dispatchers.IO) { asrRepository.deleteModel() }
                asrModelReady = false
                asrModelSize = 0L
                asrModelError = null
                prefs.asrModelConfirmed = false
                toast("已删除离线语音模型")
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                asrModelError = t.message ?: t.javaClass.simpleName
                toast("删除模型失败：${t.message ?: t.javaClass.simpleName}")
            } finally {
                asrModelDeleting = false
                asrModelDeleteJob = null
            }
        }
    }

    fun isTranscribing(episodeId: String): Boolean =
        // 先读 Compose 状态再短路，否则首次组合时 asrEpisodeId 不会被订阅，转写进度与完成态不会刷新。
        asrEpisodeId == episodeId && asrJob?.isActive == true

    fun transcribeOffline(episode: Episode) {
        if (asrJob?.isActive == true) {
            toast("正在转写中，请稍候…")
            return
        }
        if (!asrModelReady) {
            toast("请先下载离线语音模型（约 42 MB）")
            return
        }
        val audio = localDownloadFile(episode.id)
        if (audio == null) {
            toast("请先下载这一集；离线转写只读取本机已下载音频")
            return
        }
        asrError = null
        asrEpisodeId = episode.id
        asrFraction = 0f
        asrStage = "准备离线转写…"
        asrJob = viewModelScope.launch {
            try {
                val result = runInterruptible(Dispatchers.IO) {
                    asrRepository.transcribe(audio) { progress ->
                        mainHandler.post {
                            if (asrEpisodeId == episode.id) {
                                asrFraction = progress.fraction.coerceIn(0f, 1f)
                                asrStage = progress.stage
                            }
                        }
                    }
                }
                transcriptRepository.saveAsrCache(episode.id, result)
                asrCacheMemo[episode.id] = true
                asrFraction = null
                asrStage = ""
                asrEpisodeId = null
                if (transcriptEpisodeId == episode.id) {
                    transcriptState = TranscriptUiState.Ready(result)
                }
                toast("离线转写完成：${result.lines.size} 句（仅英文）")
            } catch (c: CancellationException) {
                asrFraction = null
                asrStage = ""
                asrEpisodeId = null
                throw c
            } catch (t: Throwable) {
                asrError = t.message ?: t.javaClass.simpleName
                asrFraction = null
                asrStage = ""
                asrEpisodeId = null
                toast("离线转写失败：$asrError")
            }
        }
    }

    fun cancelTranscribe() {
        asrJob?.cancel()
        asrJob = null
        asrFraction = null
        asrStage = ""
        asrEpisodeId = null
        toast("已取消离线转写")
    }

    fun asrResultFor(episodeId: String): TranscriptResult? {
        val state = transcriptState
        return if (transcriptEpisodeId == episodeId && state is TranscriptUiState.Ready && state.result.source == com.myt.cover.model.TranscriptSource.ASR) {
            state.result
        } else null
    }

    fun hasAsrCache(episodeId: String): Boolean =
        asrCacheMemo.getOrPut(episodeId) { transcriptRepository.hasAsrCache(episodeId) }

    private fun formatMb(bytes: Long): String = "${(bytes / (1024.0 * 1024.0) * 10).toInt() / 10.0} MB"

    // ---------- OPML 订阅导入导出 ----------
    fun exportOpml(): String {
        val feeds = shows.filter { it.id in subscriptions && it.feedUrl.isNotBlank() }
            .map {
                OpmlFeed(
                    title = it.name,
                    xmlUrl = it.feedUrl,
                    htmlUrl = if (it.external) "" else "https://lzoreal.github.io/MyTranscript/",
                )
            }
        return OpmlCodec.build("MyTranscript 订阅", feeds)
    }

    fun applyImportedOpml(xml: String): String {
        val feeds = OpmlCodec.parse(xml)
        if (feeds.isEmpty()) throw IllegalArgumentException("没有找到带 xmlUrl 的订阅源")
        fun matchedShow(feed: OpmlFeed) = shows.firstOrNull { s ->
            !s.external && (
                (s.feedUrl.isNotBlank() && feed.xmlUrl.equals(s.feedUrl, ignoreCase = true)) ||
                    feed.title.equals(s.name, ignoreCase = true) ||
                    (s.slug != null && feed.xmlUrl.contains("/${s.slug}/feed.xml", ignoreCase = true))
                )
        }
        val matchedIds = feeds.mapNotNull { matchedShow(it)?.id }.toSet()
        val added = matchedIds - subscriptions
        subscriptions = subscriptions + matchedIds
        prefs.subscriptions = subscriptions
        var externalAdded = 0
        var invalid = 0
        feeds.filter { matchedShow(it) == null }.forEach { feed ->
            val normalized = ExternalFeedMapper.normalizeUrl(feed.xmlUrl)
            if (normalized == null) {
                invalid++
            } else if (registerExternalFeed(normalized)) {
                externalAdded++
            }
        }
        return "OPML：${feeds.size} 个源，匹配 ${matchedIds.size} 个内置节目，新增订阅 ${added.size} 个" +
            if (externalAdded > 0) " · $externalAdded 个外部 RSS 已开始抓取" else "" +
                if (invalid > 0) " · $invalid 个无效地址已跳过" else ""
    }

    fun exportOpmlToUri(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = exportOpml()
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                        ?: error("无法打开输出文件")
                }.isSuccess
            }
            toast(if (ok) "已导出 OPML（${subscriptions.size} 个订阅）" else "OPML 导出失败")
        }
    }

    fun importOpmlFromUri(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("无法打开输入文件")
                }.getOrNull()
            }
            if (text == null) {
                toast("OPML 导入失败：无法读取所选文件")
                return@launch
            }
            runCatching { applyImportedOpml(text) }
                .onSuccess { toast(it) }
                .onFailure { toast("OPML 导入失败：${it.message ?: "文件格式不正确"}") }
        }
    }

    // ---------- 插件 ----------
    fun applyPluginCards(value: Boolean) {
        pluginCardsEnabled = value
        prefs.pluginCardsEnabled = value
        toast(if (value) "已启用学习卡片插件" else "已停用学习卡片插件")
    }

    private fun pluginsDir(): File = File(getApplication<Application>().filesDir, "plugins").apply { mkdirs() }

    /** 从偏好与 files/plugins 目录恢复插件清单（纯 IO，供启动后台线程调用）；写回已归一化清单。 */
    private fun readInstalledPlugins(): List<InstalledPlugin> {
        val restored = PluginRules.decodeInstalled(prefs.pluginsJson).toMutableList()
        val known = restored.map { it.id }.toMutableSet()
        val now = System.currentTimeMillis()
        runCatching {
            pluginsDir().listFiles()?.filter { it.isFile && (it.name.endsWith(".json") || it.name.endsWith(".zip")) }
                ?.sortedBy { it.name }?.forEach { file ->
                    if (restored.size >= PluginRules.MAX_PLUGINS) return@forEach
                    val bytes = runCatching { file.readBytes().let { if (it.size > 2 * 1024 * 1024) null else it } }.getOrNull()
                        ?: return@forEach
                    val res = PluginRules.parseBytes(bytes, now)
                    if (res is PluginRules.Result.Ok && res.plugin.id !in known) {
                        restored.add(res.plugin)
                        known.add(res.plugin.id)
                    }
                }
        }
        val result = restored.take(PluginRules.MAX_PLUGINS)
        prefs.pluginsJson = PluginRules.encodeInstalled(result)
        return result
    }

    fun pluginSummary(): String =
        if (installedPlugins.isEmpty()) "内置插件" else "内置插件 + ${installedPlugins.size} 个外部"

    /** 从文件选择插件清单（.json 或含 plugin.json 的 .zip）；只登记清单与宿主能力授权，不执行任何脚本。 */
    fun installPluginFromUri(uri: Uri) {
        viewModelScope.launch {
            val parsed = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use { ins ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            if (out.size() + n > 2 * 1024 * 1024) error("插件包超过 2 MB")
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    } ?: error("无法打开所选文件")
                    PluginRules.parseBytes(bytes, System.currentTimeMillis())
                }.getOrElse { PluginRules.Result.Invalid(it.message ?: "无法读取插件清单") }
            }
            when (parsed) {
                is PluginRules.Result.Invalid -> toast("安装插件失败：${parsed.message}")
                is PluginRules.Result.Ok -> {
                    val plugin = parsed.plugin
                    if (installedPlugins.any { it.id == plugin.id }) {
                        toast("已安装同 id 插件：${plugin.id}（先移除旧版再安装）")
                        return@launch
                    }
                    if (installedPlugins.size >= PluginRules.MAX_PLUGINS) {
                        toast("最多安装 ${PluginRules.MAX_PLUGINS} 个外部插件")
                        return@launch
                    }
                    val stored = withContext(Dispatchers.IO) {
                        runCatching {
                            val dir = pluginsDir()
                            val tmp = File(dir, "${plugin.id}.json.tmp")
                            tmp.writeText(PluginRules.encodeManifest(plugin))
                            AtomicFiles.replace(tmp, File(dir, "${plugin.id}.json"))
                        }.isSuccess
                    }
                    if (!stored) {
                        toast("安装插件失败：无法写入本机插件目录")
                        return@launch
                    }
                    installedPlugins = installedPlugins + plugin
                    prefs.pluginsJson = PluginRules.encodeInstalled(installedPlugins)
                    toast("已安装插件：${plugin.name} v${plugin.version}")
                }
            }
        }
    }

    fun toggleInstalledPlugin(id: String) {
        val next = installedPlugins.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        val changed = next.firstOrNull { it.id == id } ?: return
        installedPlugins = next
        prefs.pluginsJson = PluginRules.encodeInstalled(installedPlugins)
        toast(if (changed.enabled) "已启用插件：${changed.name}" else "已停用插件：${changed.name}")
    }

    fun removeInstalledPlugin(id: String) {
        val target = installedPlugins.firstOrNull { it.id == id } ?: return
        val snapshot = installedPlugins.filterNot { it.id == id }
        installedPlugins = snapshot
        prefs.pluginsJson = PluginRules.encodeInstalled(snapshot)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val dir = pluginsDir()
                    File(dir, "$id.json").delete()
                    File(dir, "$id.zip").delete()
                    File(dir, "$id.json.tmp").delete()
                }
            }
        }
        toast("已移除插件：${target.name}")
    }

    fun applyModuleTranscript(value: Boolean) {
        moduleTranscript = value
        prefs.moduleTranscript = value
        if (!value && moduleFloat) {
            applyModuleFloat(false)
            toast("文字稿与字幕已关闭，悬浮字幕也一并关闭")
        } else {
            toast(if (value) "文字稿与字幕已开启" else "文字稿与字幕已关闭，相关入口不再显示")
        }
    }

    /** 悬浮字幕开关：需文字稿模块 + 系统悬浮窗权限；开关立即启停前台服务，不落假开关。 */
    fun applyModuleFloat(value: Boolean) {
        if (value) {
            if (!moduleTranscript) {
                moduleFloat = false
                prefs.moduleFloat = false
                toast("请先开启文字稿与字幕模块")
                return
            }
            if (!android.provider.Settings.canDrawOverlays(getApplication())) {
                moduleFloat = false
                prefs.moduleFloat = false
                toast("未授予“显示在其他应用上层”权限，悬浮字幕未开启")
                return
            }
        }
        moduleFloat = value
        prefs.moduleFloat = value
        if (value) {
            if (playbackState.isPlaying && !playbackState.ended) {
                val ep = playbackState.currentMediaId?.let { episode(it) } ?: currentEpisode()
                if (ep != null && !(transcriptEpisodeId == ep.id && transcriptState is TranscriptUiState.Ready)) {
                    ensureTranscript(ep.id)
                }
            }
            syncFloatingSubtitleService()
            if (floatingServiceStarted) tickFloatingSubtitle()
            toast("悬浮字幕已开启：开始播放后显示悬浮窗，暂停时自动收起")
        } else {
            floatingServiceStarted = false
            FloatingSubtitleService.stop(getApplication())
            FloatingSubtitleBus.reset()
            toast("悬浮字幕已关闭")
        }
    }

    fun applyModuleNotes(value: Boolean) {
        moduleNotes = value
        prefs.moduleNotes = value
        toast(if (value) "笔记与书签已开启" else "笔记与书签已关闭，句子长按卡不再显示记笔记/书签")
    }

    // ---------- 网络路由：代理与镜像 ----------
    fun applyNetMode(key: String) {
        val mode = NetMode.fromKey(key)
        if (mode == NetMode.MIRROR && NetRouteRules.normalizeMirrorBase(mirrorBase) == null) {
            toast("请先填写有效的镜像地址，再启用自建镜像")
            return
        }
        proxyMode = mode.key
        prefs.netMode = proxyMode
        NetRoute.apply(proxyMode, mirrorBase)
        toast("网络路由已切换：${proxyLabel}")
    }

    fun applyMirrorBase(raw: String): Boolean {
        val normalized = NetRouteRules.normalizeMirrorBase(raw)
        if (normalized == null) {
            toast("镜像地址无效：需 http/https 且包含主机名")
            return false
        }
        mirrorBase = normalized
        prefs.mirrorBase = normalized
        proxyMode = NetMode.MIRROR.key
        prefs.netMode = proxyMode
        NetRoute.apply(proxyMode, mirrorBase)
        toast("已保存并启用自建镜像")
        return true
    }

    fun applyModuleStats(value: Boolean) {
        moduleStats = value
        prefs.moduleStats = value
        toast(if (value) "统计与回顾已开启" else "统计与回顾已关闭，统计入口不再显示")
    }

    fun applyRefreshHours(hours: Int) {
        refreshHours = hours
        prefs.refreshHours = hours
        toast(if (hours == 0) "已关闭定时刷新，仍可手动刷新全部订阅" else "外部 RSS 每 $hours 小时刷新一次")
    }

    fun applyAutoInbox(value: Boolean) {
        autoInbox = value
        prefs.autoInbox = value
        toast(if (value) "新单集会自动进入收件箱" else "已关闭：收件箱不再自动收集新单集")
    }

    fun applyInboxSubsOnly(value: Boolean) {
        inboxSubsOnly = value
        prefs.inboxSubsOnly = value
        toast(if (value) "收件箱只显示已订阅节目" else "收件箱显示全部节目的最新一集")
    }

    fun applyAutoDownloadLatest(value: Boolean) {
        autoDownloadLatest = value
        prefs.autoDownloadLatest = value
        toast(if (value) "刷新到新单集时会自动下载最新一集" else "已关闭新单集自动下载")
    }

    /** 打开应用时按设置的间隔刷新外部 RSS；间隔为 0 或未到时间时什么也不做。 */
    private fun maybeAutoRefreshFeeds() {
        val hours = prefs.refreshHours
        if (hours <= 0 || externalFeedUrls.isEmpty()) return
        val now = System.currentTimeMillis()
        val last = prefs.lastRefreshAt
        if (last > 0L && now - last < hours * 3600_000L) return
        prefs.lastRefreshAt = now
        externalFeedUrls.forEach { url -> loadExternalFeed(url, force = true, notify = false) }
    }

    /** 手动刷新全部外部 RSS；没有外部源时刷新当前内置节目目录提示。 */
    fun refreshAllFeedsNow() {
        if (externalFeedUrls.isEmpty()) {
            toast("还没有外部 RSS 源；内置节目目录随应用打包，无需刷新")
            return
        }
        prefs.lastRefreshAt = System.currentTimeMillis()
        externalFeedUrls.forEach { url -> loadExternalFeed(url, force = true, notify = false) }
        toast("正在刷新 ${externalFeedUrls.size} 个外部 RSS 源…")
    }

    // ---------- 外观 ----------
    fun applyWallCols(cols: Int) {
        val value = cols.coerceIn(2, 8)
        if (value == wallCols) return
        wallCols = value
        prefs.wallCols = value
        toast("封面墙：$value 栏")
    }

    fun applyWallpaper(key: String) {
        if (key == wallpaper) return
        wallpaper = key
        prefs.wallpaper = key
        toast("壁纸：${wallpaperLabel(key)}")
    }

    fun applyTintStrength(value: Float) {
        val v = value.coerceIn(0.6f, 1.4f)
        if (kotlin.math.abs(v - tintStrength) < 0.005f) return
        tintStrength = v
        prefs.tintStrength = v
        toast("染色强度：${tintStrengthLabel(v)}")
    }

    fun seekTo(positionMs: Long) {
        val ep = currentEpisode() ?: return
        val max = (playbackState.durationMs.takeIf { it > 0L } ?: (ep.durationSec * 1000L))
        val clamped = positionMs.coerceIn(0L, max)
        if (playbackState.currentMediaId == ep.id) {
            playback.seekTo(clamped)
            progress = progress + (ep.id to clamped)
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

    /** 底栏展开态胶囊右侧的「下一集」：直播时切到下一家电台，点播时切到下一集。 */
    fun skipFromDock() {
        val station = activeStation
        if (station != null) {
            val list = radioStations.ifEmpty { radioFavorites }
            if (list.isEmpty()) return
            val idx = list.indexOfFirst { it.id == station.id }
            val next = list[((idx.coerceAtLeast(0) + 1) + list.size) % list.size]
            playStation(next)
            return
        }
        skipEpisode(1)
    }

    fun applySpeed(value: Float) {
        speed = value
        prefs.speed = value
        playback.setSpeed(value)
    }

    fun applyAutoNext(value: Boolean) {
        autoNext = value
        prefs.autoNext = value
        toast(if (value) "已开启自动连播下一集" else "已关闭自动连播下一集")
    }

    fun applySkipIntro(value: Boolean) {
        skipIntro = value
        prefs.skipIntro = value
        toast(if (value) "已开启跳过片头（前 15 秒）" else "已关闭跳过片头")
    }

    fun applyGapless(value: Boolean) {
        gapless = value
        prefs.gapless = value
        toast(if (value) "已开启无缝接续（剩余 15 秒切下一集）" else "已关闭无缝接续")
    }

    fun applyWifiOnlyDownload(value: Boolean) {
        wifiOnlyDownload = value
        prefs.wifiOnlyDownload = value
        toast(if (value) "已开启只在 Wi-Fi 下下载" else "已关闭只在 Wi-Fi 下下载")
    }

    fun applyDownloadTranscript(value: Boolean) {
        downloadTranscript = value
        prefs.downloadTranscript = value
        toast(if (value) "下载完成时会连文字稿一起缓存" else "下载完成时不再缓存文字稿")
    }

    /** 当前活动网络是否 Wi-Fi 或以太网（耳机/未联网时返回 false，由下载策略决定是否拦截）。 */
    private fun isOnUnmeteredTransport(): Boolean {
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun applySeekBack(sec: Int) {
        seekBackSec = sec.coerceIn(5, 60)
        prefs.seekBackSec = seekBackSec
        toast("快退步长：${seekBackSec} 秒")
    }

    fun applySeekForward(sec: Int) {
        seekForwardSec = sec.coerceIn(5, 90)
        prefs.seekForwardSec = seekForwardSec
        toast("快进步长：${seekForwardSec} 秒")
    }

    fun applyReaderFont(sp: Float) {
        readerFontSp = ReaderStyle.clampFont(sp)
        prefs.readerFontSp = readerFontSp
    }

    fun applyReaderLead(lead: Float) {
        readerLead = ReaderStyle.clampLead(lead)
        prefs.readerLead = readerLead
    }

    fun applyAutoScroll(value: Boolean) {
        autoScroll = value
        prefs.autoScroll = value
        toast(if (value) "已开启跟随播放自动滚动" else "已关闭跟随播放自动滚动")
    }

    // ---------- 睡眠定时 ----------
    fun setSleep(key: String) {
        sleepKey = key
        sleepAtEnd = key == "end"
        sleepEndsAtMs = when (key) {
            "15" -> System.currentTimeMillis() + 15 * 60_000L
            "30" -> System.currentTimeMillis() + 30 * 60_000L
            "60" -> System.currentTimeMillis() + 60 * 60_000L
            else -> null
        }
    }

    private fun checkSleepTimer() {
        val endsAt = sleepEndsAtMs ?: return
        if (System.currentTimeMillis() >= endsAt) {
            sleepEndsAtMs = null
            sleepKey = "off"
            playback.pause()
            toast("睡眠定时结束，已暂停播放")
        }
    }

    private fun onPlaybackEnded() {
        val state = playbackState
        val id = state.currentMediaId ?: return
        val ep = episode(id) ?: return
        val duration = if (state.durationMs > 0L) state.durationMs else ep.durationSec * 1000L
        progress = progress + (ep.id to duration)
        prefs.saveProgress(progress)
        val sleepStopsHere = sleepAtEnd
        if (sleepStopsHere) {
            sleepAtEnd = false
            if (sleepKey == "end") {
                sleepKey = "off"
                toast("播完本集，睡眠定时结束")
            }
        }
        val next = PlaybackRules.autoNextEpisode(
            episodes = episodesOf(ep.showId),
            currentId = ep.id,
            autoNext = autoNext,
            sleepAtEnd = sleepStopsHere,
        )
        if (next != null) {
            playEpisode(next)
        }
    }

    // ---------- 当前稿 / 广告区间 ----------
    fun transcriptLines(episodeId: String): List<TranscriptLine> = transcriptLinesFor(episodeId)

    fun isTranscriptReady(episodeId: String): Boolean =
        transcriptEpisodeId == episodeId && transcriptState is TranscriptUiState.Ready

    private fun transcriptLinesFor(episodeId: String): List<TranscriptLine> {
        val state = transcriptState
        return if (transcriptEpisodeId == episodeId && state is TranscriptUiState.Ready) state.result.lines else emptyList()
    }

    private fun elapsedSecFor(ep: Episode): Double {
        val state = playbackState
        return if (state.currentMediaId == ep.id) state.positionMs / 1000.0 else progressMs(ep) / 1000.0
    }

    /** 当前集字幕的疑似广告/推广/寒暄区间，套用按集保存的手动修正。 */
    fun adRangesForLines(
        lines: List<TranscriptLine>,
        episodeId: String,
        edits: Map<String, AdEdit> = adEdits,
    ): List<AdRange> {
        if (lines.isEmpty()) return emptyList()
        val base = AdScan.analyzeLines(lines)
        val ai = aiAdRanges[episodeId].orEmpty()
        val auto = if (ai.isNotEmpty()) AdScan.mergeAdRanges(base, ai) else base
        val edit = edits[episodeId]
        return if (edit != null && !edit.isEmpty()) AdScan.applyAdEdits(auto, edit.hidden, edit.added) else auto
    }

    private fun saveAdEdits(next: Map<String, AdEdit>) {
        adEdits = next
        prefs.adEditsJson = AdScan.encodeEdits(next)
    }

    fun applySkipAds(value: Boolean) {
        if (skipAds == value) return
        skipAds = value
        prefs.skipAds = value
        lastSkippedAd = null
        toast(if (value) "自动跳过已开启（仅本集播放时）" else "自动跳过已关闭")
    }

    fun toggleAdAutoSkip() = applySkipAds(!skipAds)

    fun applySkipLevel(level: SkipLevel) {
        skipLevel = level
        prefs.skipLevel = level.key
        lastSkippedAd = null
        toast("跳过级别：${level.label}")
    }

    fun adMarkBegin() {
        val ep = currentEpisode()
        if (ep == null) {
            toast("先播放这一集。")
            return
        }
        val at = elapsedSecFor(ep).toFloat()
        adMark = ep.id to at
        toast("已记广告起点 ${EpisodeAsk.clockLabel(at.toDouble())}；播到结束处点「到此为止」")
    }

    fun adMarkCancel() {
        adMark = null
    }

    fun adMarkFinish() {
        val mark = adMark ?: return
        val (id, start) = mark
        val ep = currentEpisode()
        if (ep == null || ep.id != id) {
            adMark = null
            toast("已换集，手动标记作废。")
            return
        }
        var end = elapsedSecFor(ep).toFloat()
        if (ep.durationSec > 0) end = minOf(end, ep.durationSec.toFloat())
        if (end - start < 1f) {
            toast("区间太短（至少 1 秒），等播到广告结束处再点。")
            return
        }
        val range = AdRange(start, end, "手动标记", strong = true, ai = false, tag = TAG_AD)
        val old = adEdits[id] ?: AdEdit()
        val hidden = old.hidden.filterNot { (s, e) -> abs(range.start - s) <= 1.0f && abs(range.end - e) <= 1.5f }
        saveAdEdits(adEdits + (id to AdEdit(added = old.added + range, hidden = hidden)))
        adMark = null
        toast(
            "已添加广告区间 ${EpisodeAsk.clockLabel(start.toDouble())}–${EpisodeAsk.clockLabel(end.toDouble())}，自动跳过会认它"
        )
    }

    fun adRemoveRange(episodeId: String, index: Int) {
        val ep = episode(episodeId) ?: return
        val ranges = adRangesForLines(transcriptLinesFor(ep.id), ep.id)
        val r = ranges.getOrNull(index) ?: return
        val old = adEdits[ep.id] ?: AdEdit()
        var manual = false
        val added = old.added.toMutableList()
        val pos = added.indexOfFirst { abs(it.start - r.start) < 0.05f && abs(it.end - r.end) < 0.05f }
        val hidden = old.hidden.toMutableList()
        if (pos >= 0) {
            added.removeAt(pos)
            manual = true
        } else {
            hidden.add(r.start to r.end)
        }
        val edit = AdEdit(added = added, hidden = hidden)
        saveAdEdits(if (edit.isEmpty()) adEdits - ep.id else adEdits + (ep.id to edit))
        toast(
            if (manual) "已删除手动标记的广告区间"
            else "已忽略 ${EpisodeAsk.clockLabel(r.start.toDouble())}–${EpisodeAsk.clockLabel(r.end.toDouble())} 这段"
        )
    }

    private fun jumpToAdPoint(ep: Episode, sec: Float) {
        if (!ep.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        val target = (sec * 1000f).toLong().coerceAtLeast(0L)
        val state = playbackState
        if (state.currentMediaId == ep.id && !state.ended) {
            selectedEpisodeId = ep.id
            seekTo(target)
        } else {
            playAndSeek(ep, target)
        }
    }

    fun adSkipRange(episodeId: String, index: Int) {
        val ep = episode(episodeId) ?: return
        val r = adRangesForLines(transcriptLinesFor(ep.id), ep.id).getOrNull(index) ?: return
        jumpToAdPoint(ep, r.end + 0.2f)
        val len = (r.end - r.start).coerceAtLeast(0f)
        toast("已跳过 ${EpisodeAsk.clockLabel(len.toDouble())} 的疑似广告")
    }

    fun adJumpRange(episodeId: String, index: Int) {
        val ep = episode(episodeId) ?: return
        val r = adRangesForLines(transcriptLinesFor(ep.id), ep.id).getOrNull(index) ?: return
        jumpToAdPoint(ep, (r.start - 1f).coerceAtLeast(0f))
        toast("已跳到广告开头前 1 秒（${EpisodeAsk.clockLabel(r.start.toDouble())}）")
    }

    /** 每 1 秒一次的自动跳过（对齐真壳 `ad_auto_tick`）。 */
    private fun tickAdAutoSkip() {
        if (!skipAds) return
        val now = SystemClock.elapsedRealtime()
        if (now < nextAdTickAt) return
        nextAdTickAt = now + 1000L
        val state = playbackState
        if (!state.isPlaying) return
        val id = state.currentMediaId ?: return
        val ep = episode(id) ?: return
        val lines = transcriptLinesFor(id)
        if (lines.isEmpty()) return
        val t = state.positionMs / 1000f
        var skipped = lastSkippedAd?.takeIf { it.first == id }?.second
        if (skipped != null) {
            if (t >= skipped.first && t < skipped.second) return
            if (t >= skipped.second) {
                lastSkippedAd = null
                skipped = null
            }
        }
        val ranges = adRangesForLines(lines, id)
        val target = AdScan.autoSkipTarget(t, ranges, skipLevel, skipped) ?: return
        val toMs = ((target.end + 0.2f) * 1000f).toLong().coerceAtLeast(0L)
        playback.seekTo(toMs)
        progress = progress + (id to toMs)
        lastSkippedAd = id to (target.start to target.end)
        toast(
            "已跳过${AdScan.tagLabel(target.tagName())} " +
                "${EpisodeAsk.clockLabel(target.start.toDouble())}–${EpisodeAsk.clockLabel(target.end.toDouble())}"
        )
    }

    /** 无缝接续：在最后 15 秒提前把当前集记为听完并切到下一集；不等 ExoPlayer 播完。 */
    private fun tickGapless() {
        if (!gapless) return
        val state = playbackState
        if (!state.isPlaying || state.ended) return
        val id = state.currentMediaId ?: return
        if (liveStation() != null) return
        val ep = episode(id) ?: return
        val duration = if (state.durationMs > 0L) state.durationMs else ep.durationSec * 1000L
        if (!PlaybackRules.shouldGaplessAdvance(gapless, autoNext, sleepAtEnd, state.positionMs, duration)) return
        val next = PlaybackRules.autoNextEpisode(
            episodes = episodesOf(ep.showId),
            currentId = ep.id,
            autoNext = autoNext,
            sleepAtEnd = sleepAtEnd,
        ) ?: return
        progress = progress + (ep.id to duration)
        prefs.saveProgress(progress)
        toast("已无缝接续下一集")
        playEpisode(next)
    }

    // ---------- 本集问答（本地检索，350ms 防抖） ----------
    fun resetAsk(episodeId: String) {
        if (askEpisodeId == episodeId) return
        askJob?.cancel()
        aiAnswerJob?.cancel()
        askSeq += 1
        askEpisodeId = episodeId
        askQuery = ""
        askHits = emptyList()
        askSearched = false
        aiAnswer = null
    }

    fun onAskQueryChange(episodeId: String, query: String) {
        aiAnswerJob?.cancel()
        aiAnswer = null
        if (askEpisodeId != episodeId) {
            askEpisodeId = episodeId
            askHits = emptyList()
            askSearched = false
        }
        askQuery = query
        askSeq += 1
        val seq = askSeq
        askJob?.cancel()
        if (query.isBlank()) {
            askHits = emptyList()
            askSearched = false
            return
        }
        askJob = viewModelScope.launch {
            delay(350)
            if (seq != askSeq || askEpisodeId != episodeId) return@launch
            askSearched = true
            askHits = searchAsk(episodeId, query)
        }
    }

    fun askSearchNow(episodeId: String) {
        askSeq += 1
        askJob?.cancel()
        if (askEpisodeId != episodeId) {
            askEpisodeId = episodeId
            askHits = emptyList()
        }
        val q = askQuery.trim()
        askSearched = true
        askHits = if (q.isEmpty()) emptyList() else searchAsk(episodeId, q)
    }

    private fun searchAsk(episodeId: String, query: String): List<AskHit> {
        val lines = transcriptLinesFor(episodeId)
        if (lines.isEmpty()) return emptyList()
        return EpisodeAsk.searchLines(lines, query).take(EpisodeAsk.HIT_ROWS)
    }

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

    // ---------- 摘录本 ----------
    fun captureExcerptHere(episodeId: String) {
        val ep = episode(episodeId)
        if (ep == null) {
            toast("先在播放器里打开一集。")
            return
        }
        val lines = transcriptLinesFor(episodeId)
        if (lines.isEmpty()) {
            toast("这一集还没有文字稿，暂时只能记时间点（未保存）。")
            return
        }
        val t = elapsedSecFor(ep)
        val idx = Excerpts.cueIndexAt(lines, t)
        if (idx == null) {
            toast("还没播到有字幕的位置，再放几秒。")
            return
        }
        val window = Excerpts.window(lines, idx)
        if (window == null) {
            toast("还没播到有字幕的位置，再放几秒。")
            return
        }
        val now = System.currentTimeMillis()
        val item = Excerpt(
            id = Excerpts.newId(now, now xor (now ushr 13) xor System.nanoTime()),
            episodeId = ep.id,
            title = ep.title,
            showName = show(ep.showId)?.name.orEmpty(),
            start = window.start,
            end = Excerpts.cueEnd(lines, idx),
            text = window.text,
            at = now,
            clip = "",
        )
        val next = Excerpts.append(excerpts, item)
        excerpts = next
        prefs.excerptsJson = Excerpts.encode(next)
        toast("已收进摘录本 · 共 ${next.size} 条")
    }

    fun removeExcerpt(id: String) {
        val next = excerpts.filterNot { it.id == id }
        if (next.size == excerpts.size) return
        excerpts = next
        prefs.excerptsJson = Excerpts.encode(next)
        toast("已删除摘录")
    }

    fun clearExcerpts() {
        val n = excerpts.size
        excerpts = emptyList()
        prefs.excerptsJson = Excerpts.encode(emptyList())
        toast("已清空 $n 条摘录")
    }

    fun exportExcerptsJson(): String = Excerpts.exportJson(excerpts, System.currentTimeMillis())

    fun exportExcerptsToUri(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = exportExcerptsJson()
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                        ?: error("无法打开输出文件")
                }.isSuccess
            }
            toast(if (ok) "已导出 ${excerpts.size} 条摘录" else "导出失败：无法写入所选文件")
        }
    }

    fun excerptJump(episodeId: String, start: Double) {
        val ep = episode(episodeId)
        if (ep == null) {
            toast("找不到这一集")
            return
        }
        if (!ep.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        if (screen != Screen.EpisodeDetail(ep.id)) navigate(Screen.EpisodeDetail(ep.id))
        val ms = (start.coerceAtLeast(0.0) * 1000.0).toLong()
        val state = playbackState
        if (state.currentMediaId == ep.id && !state.ended) {
            selectedEpisodeId = ep.id
            seekTo(ms)
        } else {
            playAndSeek(ep, ms)
        }
    }

    // ---------- 精听四步 / 逐句复读 ----------
    fun intensiveStepsFor(episodeId: String): List<Boolean> = Intensive.normalizeSteps(intensiveSteps[episodeId])

    fun toggleIntensive(episodeId: String) {
        if (transcriptLinesFor(episodeId).isEmpty()) {
            toast("先播放一集，载入文字稿后再用精听四步。")
            return
        }
        intensiveCollapsed = !intensiveCollapsed
        prefs.intensiveCollapsed = intensiveCollapsed
    }

    fun collapseIntensive() {
        intensiveCollapsed = true
        prefs.intensiveCollapsed = true
    }

    private fun saveIntensiveSteps(episodeId: String, steps: List<Boolean>) {
        val next = if (steps.any { it }) intensiveSteps + (episodeId to steps) else intensiveSteps - episodeId
        intensiveSteps = next
        prefs.intensiveProgressJson = Intensive.encodeProgress(next)
    }

    fun intensiveStep(episodeId: String, index: Int) {
        if (index !in 0..3) return
        val ep = episode(episodeId) ?: return
        val lines = transcriptLinesFor(episodeId)
        if (lines.isEmpty()) {
            toast("先播放一集，载入文字稿后再用精听四步。")
            return
        }
        val steps = Intensive.markStep(intensiveStepsFor(episodeId), index)
        saveIntensiveSteps(episodeId, steps)
        when (index) {
            0 -> intensiveBlind = true
            1 -> {
                intensiveBlind = false
                intensiveScrollSignal += 1
            }
            2 -> {
                startRepeatCurrent(ep, lines, 3)
                toast("连播 3 遍当前句，跟着读。")
            }
            3 -> intensiveBlind = false
        }
    }

    fun resetIntensive(episodeId: String) {
        saveIntensiveSteps(episodeId, Intensive.defaultSteps())
        intensiveBlind = false
        intensiveNote = ""
        toast("这集的精听进度已清空。")
    }

    fun updateIntensiveNote(text: String) {
        intensiveNote = text
    }

    fun saveIntensiveNote(episodeId: String) {
        val body = intensiveNote.trim()
        if (body.isEmpty()) {
            toast("先写一句复述再保存。")
            return
        }
        val ep = episode(episodeId) ?: return
        val item = NoteItem(episodeId = ep.id, title = "精听复述", body = body, at = System.currentTimeMillis())
        val next = notes + item
        notes = next
        prefs.notesJson = Intensive.encodeNotes(next)
        intensiveNote = ""
        toast("复述已存进本集笔记。")
    }

    // ---------- 句子长按卡：记一条笔记 / 书签 ----------

    fun addLineNote(episode: Episode, en: String, zh: String) {
        val body = buildString {
            append(en.trim())
            if (zh.isNotBlank()) {
                append("\n")
                append(zh.trim())
            }
        }
        if (body.isBlank()) return
        val item = NoteItem(
            episodeId = episode.id,
            title = episode.title,
            body = body,
            at = System.currentTimeMillis(),
        )
        val next = notes + item
        notes = next
        prefs.notesJson = Intensive.encodeNotes(next)
        toast("笔记已保存 · 本集共 ${next.count { it.episodeId == episode.id }} 条")
    }

    fun isLineBookmarked(episodeId: String, startSec: Double): Boolean =
        bookmarks.any { Bookmarks.keyOf(it.episodeId, it.startSec) == Bookmarks.keyOf(episodeId, startSec) }

    fun addLineBookmark(episode: Episode, en: String, zh: String, startSec: Double) {
        val key = Bookmarks.keyOf(episode.id, startSec)
        if (bookmarks.any { Bookmarks.keyOf(it.episodeId, it.startSec) == key }) {
            toast("这一句已在书签里")
            return
        }
        val now = System.currentTimeMillis()
        val item = BookmarkItem(
            id = "${episode.id}:$now",
            episodeId = episode.id,
            episodeTitle = episode.title,
            showName = show(episode.showId)?.name.orEmpty(),
            en = en.trim(),
            zh = zh.trim(),
            startSec = startSec,
            at = now,
        )
        val next = (bookmarks + item).takeLast(Bookmarks.MAX)
        bookmarks = next
        prefs.bookmarksJson = Bookmarks.encode(next)
        toast("已加为书签 · 共 ${next.size} 条")
    }

    fun removeLineBookmark(episodeId: String, startSec: Double) {
        val key = Bookmarks.keyOf(episodeId, startSec)
        val next = bookmarks.filterNot { Bookmarks.keyOf(it.episodeId, it.startSec) == key }
        if (next.size == bookmarks.size) return
        bookmarks = next
        prefs.bookmarksJson = Bookmarks.encode(next)
        toast("已移除书签")
    }

    // ---------- 播放队列（加入 / 移除 / 重排 / 持久化） ----------

    fun isInQueue(episodeId: String): Boolean = episodeId in queueIds

    fun addToQueue(episode: Episode) {
        if (episode.id in queueIds) {
            toast("已经在队列里")
            return
        }
        val next = (queueIds + episode.id).takeLast(PlayQueue.MAX)
        queueIds = next
        prefs.queueJson = PlayQueue.encode(next)
        toast("已加入队列 · 接下来 ${next.size} 集")
    }

    fun removeFromQueue(episodeId: String) {
        val next = queueIds.filterNot { it == episodeId }
        if (next.size == queueIds.size) return
        queueIds = next
        prefs.queueJson = PlayQueue.encode(next)
        toast("已移出队列")
    }

    fun moveQueue(from: Int, to: Int) {
        if (from !in queueIds.indices || to !in queueIds.indices || from == to) return
        val next = queueIds.toMutableList()
        val item = next.removeAt(from)
        next.add(to, item)
        queueIds = next
        prefs.queueJson = PlayQueue.encode(next)
    }

    fun clearQueue() {
        if (queueIds.isEmpty()) return
        queueIds = emptyList()
        prefs.queueJson = PlayQueue.encode(emptyList())
        toast("队列已清空")
    }

    // ---------- 收件箱（订阅节目的最新单集，已读/移除持久化） ----------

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

    fun markInboxRead(episodeId: String) {
        if (episodeId in inboxReadIds) return
        val next = inboxReadIds + episodeId
        inboxReadIds = next
        prefs.inboxReadJson = InboxStore.encode(next)
    }

    fun markInboxUnread(episodeId: String) {
        val next = inboxReadIds - episodeId
        inboxReadIds = next
        prefs.inboxReadJson = InboxStore.encode(next)
    }

    fun removeFromInbox(episodeId: String) {
        val next = inboxRemovedIds + episodeId
        inboxRemovedIds = next
        prefs.inboxRemovedJson = InboxStore.encode(next)
        toast("已从收件箱移除")
    }
    // ---------- 生词本（查词卡加入 / 编辑释义 / 已掌握 / 移除） ----------

    fun findVocab(word: String): VocabItem? =
        vocab.firstOrNull { VocabStore.keyOf(it.word) == VocabStore.keyOf(word) }

    fun addOrUpdateVocab(
        word: String,
        meaning: String,
        episodeId: String,
        context: String,
        startSec: Double,
    ) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        val key = VocabStore.keyOf(clean)
        val now = System.currentTimeMillis()
        val trimmedMeaning = meaning.trim()
        val existing = vocab.firstOrNull { VocabStore.keyOf(it.word) == key }
        val next = if (existing != null) {
            vocab.map {
                if (VocabStore.keyOf(it.word) == key) {
                    it.copy(
                        word = clean,
                        meaning = trimmedMeaning.ifBlank { it.meaning },
                        episodeId = episodeId.ifBlank { it.episodeId },
                        context = context.ifBlank { it.context },
                        startSec = if (startSec >= 0.0) startSec else it.startSec,
                    )
                } else it
            }
        } else {
            val item = VocabItem(
                word = clean,
                meaning = trimmedMeaning,
                episodeId = episodeId,
                context = context,
                startSec = startSec,
                known = false,
                at = now,
            )
            listOf(item) + vocab
        }
        val capped = next.take(VocabStore.MAX)
        vocab = capped
        prefs.vocabJson = VocabStore.encode(capped)
        toast(if (existing != null) "已更新「$clean」释义" else "已加入生词本 · 共 ${capped.size} 个")
    }

    fun toggleVocabKnown(word: String) {
        val key = VocabStore.keyOf(word)
        var changed: VocabItem? = null
        val next = vocab.map {
            if (VocabStore.keyOf(it.word) == key) {
                it.copy(known = !it.known).also { updated -> changed = updated }
            } else it
        }
        if (changed == null) return
        vocab = next
        prefs.vocabJson = VocabStore.encode(next)
        toast(if (changed!!.known) "已标记为已掌握" else "改回学习中")
    }

    fun removeVocab(word: String) {
        val key = VocabStore.keyOf(word)
        val next = vocab.filterNot { VocabStore.keyOf(it.word) == key }
        if (next.size == vocab.size) return
        vocab = next
        prefs.vocabJson = VocabStore.encode(next)
        toast("已从生词本移除")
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
            if (id != null) progress = progress + (id to ms)
        } else if (tick.pause) {
            repeatEpisodeId = null
            playback.pause()
        }
    }

    // ---------- 悬浮字幕 ----------
    private fun tickFloatingSubtitle() {
        if (!moduleFloat || !floatingServiceStarted) return
        val state = playbackState
        val ep = state.currentMediaId?.let { episode(it) } ?: currentEpisode()
        if (ep == null) {
            FloatingSubtitleBus.publish("", "还没有正在播放的单集", "", "")
            return
        }
        val showName = show(ep.showId)?.name.orEmpty()
        val header = listOf(showName, ep.title).filter { it.isNotBlank() }.joinToString(" · ")
        val sameEpisode = transcriptEpisodeId == ep.id
        val lines = if (sameEpisode) transcriptLinesFor(ep.id) else emptyList()
        if (lines.isEmpty()) {
            if (!sameEpisode) {
                ensureTranscript(ep.id)
            }
            val msg = when {
                sameEpisode && transcriptState is TranscriptUiState.Loading -> "正在加载文字稿…"
                sameEpisode && transcriptState is TranscriptUiState.Error -> "这一集文字稿加载失败"
                else -> "等待播放…"
            }
            val footer = if (state.isPlaying && state.currentMediaId == ep.id) "播放中" else ""
            FloatingSubtitleBus.publish(header, msg, "", footer)
            return
        }
        val timeSec = if (state.currentMediaId == ep.id) state.positionMs / 1000.0 else elapsedSecFor(ep)
        val composed = FloatingSubtitleText.compose(lines, timeSec, bilingual)
        if (composed == null) {
            FloatingSubtitleBus.publish(header, "等待播放…", "", "")
        } else {
            FloatingSubtitleBus.publish(header, composed.primary, composed.secondary, composed.footer)
        }
    }

    /** 真实播放时长按 500ms tick 累加到待写缓冲，每 1s 或切集/暂停时再贴回 ListenLog 状态。 */
    private fun tickListenLog() {
        val state = playbackState
        val now = SystemClock.elapsedRealtime()
        val id = state.currentMediaId
        val ep = id?.let { episode(it) }
        if (state.connected && state.isPlaying && !state.ended && ep != null) {
            val delta = if (lastListenTickAt > 0L) (now - lastListenTickAt).coerceIn(0L, 1_200L) else 0L
            lastListenTickAt = now
            val duration = (state.durationMs.takeIf { it > 0L } ?: (ep.durationSec * 1000L)).coerceAtLeast(0L)
            val pos = (if (state.ended) duration else state.positionMs).coerceIn(0L, duration)
            if (listenPendingEpId.isNotEmpty() && listenPendingEpId != ep.id) {
                flushListenLogPending(System.currentTimeMillis())
            }
            listenPendingMs += delta
            listenPendingShowId = ep.showId
            listenPendingShowName = show(ep.showId)?.name ?: ""
            listenPendingEpId = ep.id
            listenPendingEpTitle = ep.title
            listenPendingPosMs = pos
            listenPendingDurMs = duration
            if (now - listenLogUiAt >= 1_000L || delta <= 0L) {
                flushListenLogPending(System.currentTimeMillis())
            }
        } else {
            lastListenTickAt = 0L
        }
    }

    private fun flushListenLogPending(nowMs: Long) {
        if (listenPendingEpId.isEmpty()) return
        val wallNow = if (nowMs > 0L) nowMs else System.currentTimeMillis()
        val dayKey = ListenLogRules.dateKey(wallNow)
        if (dayKey != listenPruneDay) {
            listenPruneDay = dayKey
            val pruned = listenLog.pruned(wallNow)
            if (pruned !== listenLog) listenLog = pruned
        }
        listenLog = listenLog.recordPlay(
            showId = listenPendingShowId,
            showName = listenPendingShowName,
            episodeId = listenPendingEpId,
            episodeTitle = listenPendingEpTitle,
            deltaMs = listenPendingMs,
            positionMs = listenPendingPosMs,
            durationMs = listenPendingDurMs,
            nowMs = wallNow,
        )
        if (listenPendingMs > 0L) listenLogDirty = true
        listenPendingMs = 0L
        listenLogUiAt = SystemClock.elapsedRealtime()
    }

    private fun persistListenLog() {
        flushListenLogPending(System.currentTimeMillis())
        if (!listenLogDirty) return
        listenLogDirty = false
        prefs.listenLogJson = ListenLogCodec.encode(listenLog)
    }

    // ---------- 进度持久化 ----------
    private fun tickProgress() {
        val state = playbackState
        if (!state.connected) return
        val id = state.currentMediaId ?: return
        val ep = episode(id) ?: return
        val duration = (if (state.durationMs > 0L) state.durationMs else ep.durationSec * 1000L)
        val pos = (if (state.ended) duration else state.positionMs).coerceIn(0L, duration)
        if (pos <= 0L) return
        val now = SystemClock.elapsedRealtime()
        val changed = (progress[id] ?: -1L) != pos
        if (state.isPlaying || state.ended) {
            if (now - lastProgressUiAt >= 1000L) {
                lastProgressUiAt = now
                if (changed) progress = progress + (id to pos)
            }
            if (now - lastProgressSaveAt >= 5000L) {
                lastProgressSaveAt = now
                updateProgressFromPlayback(save = true)
            }
        } else if (changed) {
            updateProgressFromPlayback(save = true)
        }
    }

    private fun updateProgressFromPlayback(save: Boolean) {
        val state = playbackState
        val id = state.currentMediaId ?: return
        val ep = episode(id) ?: return
        val duration = if (state.durationMs > 0L) state.durationMs else ep.durationSec * 1000L
        val pos = (if (state.ended) duration else state.positionMs).coerceIn(0L, duration)
        if (pos > 0L) {
            if ((progress[id] ?: -1L) != pos) {
                progress = progress + (id to pos)
            }
            if (save) {
                prefs.saveProgress(progress)
                persistListenLog()
            }
        }
    }

    // ---------- 文字稿 ----------
    fun ensureTranscript(episodeId: String) {
        if (transcriptEpisodeId == episodeId && transcriptState is TranscriptUiState.Ready) return
        if (transcriptEpisodeId == episodeId && transcriptState is TranscriptUiState.Loading) return
        loadTranscript(episodeId)
    }

    fun loadTranscript(episodeId: String, force: Boolean = false) {
        val ep = episode(episodeId) ?: return
        transcriptEpisodeId = episodeId
        transcriptJob?.cancel()
        transcriptState = TranscriptUiState.Loading
        transcriptJob = viewModelScope.launch {
            val result = runCatching { transcriptRepository.load(ep, force) }.getOrNull()
            if (transcriptEpisodeId == episodeId) {
                transcriptState = if (result != null && result.lines.isNotEmpty()) {
                    TranscriptUiState.Ready(result)
                } else {
                    TranscriptUiState.Error("文字稿加载失败，请重试")
                }
            }
        }
    }

    // ---------- 设置 ----------
    fun applyBilingual(value: Boolean) {
        bilingual = value
        prefs.bilingual = value
    }

    fun toggleSubscription(showId: String) {
        val removing = showId in subscriptions
        subscriptions = if (removing) subscriptions - showId else subscriptions + showId
        prefs.subscriptions = subscriptions
        if (removing) {
            // 取消订阅外部源：联动失效内存 LRU 与磁盘 feed/章节缓存，避免已退订源继续常驻内存或读旧缓存。
            val show = show(showId)
            if (show?.external == true && show.feedUrl.isNotBlank()) {
                val feedUrl = show.feedUrl
                val chapterUrls = episodesOf(showId).mapNotNull { it.chaptersUrl?.takeIf(String::isNotBlank) }.distinct()
                viewModelScope.launch {
                    withContext(Dispatchers.IO) {
                        feedRepository.invalidateFeed(feedUrl)
                        chapterUrls.forEach { feedRepository.invalidateChapters(it) }
                    }
                }
            }
        }
        toast(if (showId in subscriptions) "已订阅" else "已取消订阅")
    }

    fun toggleFavorite(episodeId: String) {
        favorites = if (episodeId in favorites) favorites - episodeId else favorites + episodeId
        prefs.favorites = favorites
        toast(if (episodeId in favorites) "已收藏这一集" else "已取消收藏")
    }

    fun clearProgress() {
        stopRadioSession()
        playback.stopAndClear()
        progress = emptyMap()
        prefs.saveProgress(emptyMap())
        listenLog = ListenLog()
        listenLogDirty = false
        listenPendingMs = 0L
        listenPendingEpId = ""
        listenLogUiAt = 0L
        prefs.listenLogJson = ""
        lastListenTickAt = 0L
        toast("已清除收听记录与统计")
    }

    fun clearTranscriptCache() {
        transcriptJob?.cancel()
        transcriptState = TranscriptUiState.Idle
        asrCacheMemo.clear()
        transcriptRepoClearAsync()
        toast("已清空文字稿缓存")
    }

    /** 读取 settings → 缓存面板的真实磁盘占用（不阻塞主线程）。 */
    fun refreshCacheInfo() {
        viewModelScope.launch(Dispatchers.IO) {
            val transcripts = transcriptRepository.cacheInfo()
            val covers = coverRepository.remoteCacheInfo()
            mainHandler.post {
                transcriptCacheInfo = transcripts
                coverCacheInfo = covers
            }
        }
    }

    /** 设置 → 缓存「清空缓存」：真实删除文字稿/译文缓存与远程封面临时文件。 */
    fun clearAllCaches() {
        transcriptJob?.cancel()
        transcriptState = TranscriptUiState.Idle
        asrCacheMemo.clear()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                transcriptRepository.clearCache()
                coverRepository.clearRemoteCovers()
            }
            transcriptCacheInfo = transcriptRepository.cacheInfo()
            coverCacheInfo = coverRepository.remoteCacheInfo()
            toast("缓存已清空")
        }
    }

    private fun transcriptRepoClearAsync() {
        viewModelScope.launch(Dispatchers.IO) { transcriptRepository.clearCache() }
    }

    fun toast(message: String) {
        Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
    }

    override fun onCleared() {
        // 收尾：逐一取消全部在飞协程/任务表，并摘除 mainHandler 里尚未派发的延迟回调。
        runCatching { localRecordTimerJob?.cancel() }
        runCatching { localRecorder?.cancel() }
        listOf(
            tickJob, chartJob, asrModelJob, asrModelDeleteJob, asrJob, localBatchJob, radioJob, radioScheduleJob,
            radioNowPlayingJob, syncJob, autoBackupJob, aiTestJob, aiAnswerJob, askJob, transcriptJob,
        ).forEach { it?.cancel() }
        listOf(downloadJobs, externalJobs, chapterJobs, aiAdJobs, aiChapterJobs).forEach { jobs ->
            jobs.values.forEach { it.cancel() }
            jobs.clear()
        }
        runCatching { updateProgressFromPlayback(save = true) }
        runCatching { persistListenLog() }
        playback.release()
        mainHandler.removeCallbacksAndMessages(null)
        super.onCleared()
    }

    companion object {
        const val RADIO_NOW_PLAYING_POLL_MS = 30_000L
        val SPEED_OPTIONS = listOf(0.8f, 1.0f, 1.2f, 1.5f, 1.8f, 2.0f)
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
    }
}
