package com.myt.cover.theme.expressive

import com.myt.cover.feature.media.isMediaId
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.myt.cover.AppViewModel
import com.myt.cover.BuildConfig
import com.myt.cover.feature.update.AppUpdatePhase
import com.myt.cover.feature.update.AppUpdateRules
import com.myt.cover.feature.update.AppUpdateUiState
import com.myt.cover.subscribeYearEndFeed
import com.myt.cover.data.ExternalFeedMapper
import com.myt.cover.data.AudioTrack
import com.myt.cover.data.AudioWork
import com.myt.cover.data.HomeModule
import com.myt.cover.feature.yearend.YearEndArchive
import com.myt.cover.feature.yearend.YearEndList
import com.myt.cover.feature.yearend.pickDiscoverYearEndShows
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.applyAiModel
import com.myt.cover.applyAiProvider
import com.myt.cover.applyAiModelInput
import com.myt.cover.applyAiBaseUrl
import com.myt.cover.clearAiKey
import com.myt.cover.saveAiKey
import com.myt.cover.testAiConnection
import com.myt.cover.addLineBookmark
import com.myt.cover.addLineNote
import com.myt.cover.addToQueue
import com.myt.cover.addToQueueNext
import com.myt.cover.applySkipSilence
import com.myt.cover.applyLoudnessBoost
import com.myt.cover.applySleepFade
import com.myt.cover.applyDownloadAutoDelete
import com.myt.cover.applyDownloadKeepLatest
import com.myt.cover.applyDownloadChargingOnly
import com.myt.cover.applyQueueAutoDownload
import com.myt.cover.applyNewEpisodeNotify
import com.myt.cover.markInboxReadBatch
import com.myt.cover.removeBookmarkById
import com.myt.cover.renameBookmark
import com.myt.cover.removeNote
import com.myt.cover.updateNote
import com.myt.cover.undoClearQueue
import com.myt.cover.consumeQueueUndo
import com.myt.cover.undoRemoveFromInbox
import com.myt.cover.consumeInboxUndo
import com.myt.cover.queueUndoAvailable
import com.myt.cover.inboxUndoAvailable
import com.myt.cover.adJumpRange
import com.myt.cover.adMarkBegin
import com.myt.cover.adMarkCancel
import com.myt.cover.adMarkFinish
import com.myt.cover.adRemoveRange
import com.myt.cover.adSkipRange
import com.myt.cover.aiAdsBusy
import com.myt.cover.aiAdsError
import com.myt.cover.aiDefineWord
import com.myt.cover.smartDefineWord
import com.myt.cover.addOrUpdateVocab
import com.myt.cover.findVocab
import com.myt.cover.fillVocabMeaning
import com.myt.cover.data.DictionaryLookup
import com.myt.cover.removeVocab
import com.myt.cover.setVocabStatus
import com.myt.cover.toggleVocabKnown
import com.myt.cover.aiChapterError
import com.myt.cover.aiChaptersBusy
import com.myt.cover.applyAutoScroll
import com.myt.cover.applyBilingual
import com.myt.cover.applyDownloadTranscript
import com.myt.cover.applyAdvanceSecs
import com.myt.cover.applyAutoDownloadLatest
import com.myt.cover.applyAutoInbox
import com.myt.cover.applyAutoNext
import com.myt.cover.applyGapless
import com.myt.cover.applyInboxSubsOnly
import com.myt.cover.applyModuleNotes
import com.myt.cover.applyModuleStats
import com.myt.cover.applyModuleDiscover
import com.myt.cover.applyModuleVideo
import com.myt.cover.applyModuleLocal
import com.myt.cover.applyModuleTranscript
import com.myt.cover.applyRefreshHours
import com.myt.cover.applySeekBack
import com.myt.cover.applySeekForward
import com.myt.cover.applySkipIntro
import com.myt.cover.applyModuleLiveAsr
import com.myt.cover.applyModuleFloat
import com.myt.cover.applyModuleAodLyrics
import com.myt.cover.applySkipAds
import com.myt.cover.applyGlassQuality
import com.myt.cover.applyPluginCards
import com.myt.cover.removeInstalledPlugin
import com.myt.cover.toggleInstalledPlugin
import com.myt.cover.liveCopy
import com.myt.cover.liveStop
import com.myt.cover.liveToggle
import com.myt.cover.applyReaderFont
import com.myt.cover.applyReaderLead
import com.myt.cover.applyReaderPara
import com.myt.cover.applySkipLevel
import com.myt.cover.applySpeed
import com.myt.cover.applyWifiOnlyDownload
import com.myt.cover.askAiNow
import com.myt.cover.cancelAsrModelDownload
import com.myt.cover.deleteAsrModel
import com.myt.cover.cancelTranscribe
import com.myt.cover.downloadAsrModel
import com.myt.cover.hasAsrCache
import com.myt.cover.isTranscribing
import com.myt.cover.scanAdsWithAi
import com.myt.cover.toggleAdAutoSkip
import com.myt.cover.transcribeOffline
import com.myt.cover.ui.formatBytes
import com.myt.cover.ui.copyPlainText
import com.myt.cover.feature.files.SafTextWriter
import com.myt.cover.captureExcerptHere
import com.myt.cover.toggleIntensive
import com.myt.cover.collapseIntensive
import com.myt.cover.intensiveStep
import com.myt.cover.intensiveStepsFor
import com.myt.cover.resetIntensive
import com.myt.cover.updateIntensiveNote
import com.myt.cover.saveIntensiveNote
import com.myt.cover.reader.Intensive
import com.myt.cover.reader.SearchHit
import com.myt.cover.reader.SkipLevel
import com.myt.cover.reader.TranscriptExport
import com.myt.cover.reader.TranscriptSearch
import com.myt.cover.reader.VocabStatus
import com.myt.cover.reader.VocabStore
import com.myt.cover.feature.search.LocalSearchResult
import com.myt.cover.feature.search.SearchMatcher
import com.myt.cover.isLineBookmarked
import com.myt.cover.removeLineBookmark
import com.myt.cover.cancelLocalRecording
import com.myt.cover.cancelLocalTranscribe
import com.myt.cover.chapterError
import com.myt.cover.chaptersChecked
import com.myt.cover.chaptersLoading
import com.myt.cover.clearExcerpts
import com.myt.cover.clearLocalLinkError
import com.myt.cover.clearQueue
import com.myt.cover.addExternalFeed
import com.myt.cover.applyMirrorBase
import com.myt.cover.applyNetMode
import com.myt.cover.exportOpmlToUri
import com.myt.cover.importOpmlFromUri
import com.myt.cover.refreshExternalFeed
import com.myt.cover.removeExternalFeed
import com.myt.cover.data.LibraryRules
import com.myt.cover.data.RadioParsing
import com.myt.cover.data.RadioStation
import com.myt.cover.feature.radio.RadioFacet
import com.myt.cover.radioCountryFacets
import com.myt.cover.radioLanguageFacets
import com.myt.cover.setRadioFilter
import com.myt.cover.ensureChapters
import com.myt.cover.excerptJump
import com.myt.cover.exportExcerptsToUri
import com.myt.cover.generateAiChapters
import com.myt.cover.importLocalAudio
import com.myt.cover.importLocalAudioFromLink
import com.myt.cover.isInQueue
import com.myt.cover.addCustomStation
import com.myt.cover.loadRadio
import com.myt.cover.loadRadioSchedule
import com.myt.cover.removeCustomStation
import com.myt.cover.markInboxRead
import com.myt.cover.markInboxUnread
import com.myt.cover.radioLyricVersions
import com.myt.cover.radioNowPlayingFor
import com.myt.cover.radioMediaId
import com.myt.cover.moveQueue
import com.myt.cover.searchRadioLyrics
import com.myt.cover.reader.Excerpts
import com.myt.cover.refreshChapters
import com.myt.cover.removeExcerpt
import com.myt.cover.removeFromInbox
import com.myt.cover.removeFromQueue
import com.myt.cover.removeLocalAudio
import com.myt.cover.startLocalRecording
import com.myt.cover.stopLocalRecording
import com.myt.cover.toggleRadioFavorite
import com.myt.cover.transcribeLocalFiles
import com.myt.cover.ui.ShareCardRenderer
import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.TranscriptUiState
import com.myt.cover.playback.ListenLog
import com.myt.cover.playback.PlaybackService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.myt.cover.theme.store.ThemeStore

/**
 * 迁移桥：把既有 [AppViewModel] 映射成 [ExUiState]，把 [ExIntent] 路由回 ViewModel 的既有方法。
 *
 * - 业务状态（单集、播放、进度、收藏、下载、倍速、睡眠定时、玻璃档位）全部实时取自 VM，不复制一份；
 * - 主题自有外观（明暗 / 播放页样式 / 语言 / 动效 / 动态取色）落在 [ExpressivePrefs]；
 * - 视图栈 / 浮层 / 搜索词 / 筛选是纯 UI 状态，留在本类里。
 * 主题 UI 包本身不引用 VM；要整包回退时删掉 `theme/expressive` 并去掉 AppRoot / SettingsScreen 的两处挂点即可。
 */
class ExpressiveBridge internal constructor(
    private val vm: AppViewModel,
    private val app: Context,
) {
    /** 通知栏 / 蓝牙切歌键：主题激活时由表现力队列与随机模式接管。 */
    private val transportSkip: (Int) -> Boolean = { delta ->
        skipEpisode(delta)
        true
    }

    init {
        ExpressivePrefs.ensure(app)
        ThemeStore.ensure(app)
        vm.expressiveTransportSkip = transportSkip
    }

    /** 主题宿主离开组合时摘除切歌接管（切回经典主题走原语义）。 */
    fun release() {
        vm.clearExpressiveTransportSkip(transportSkip)
    }

    private val dateLabel: String = SimpleDateFormat("M月d日 EEEE", Locale.CHINESE).format(Date())

    // ---------- 全局文字稿搜索（本机已缓存文字稿，按关键词异步检索） ----------
    private var transcriptSearchQuery: String = ""
    private var transcriptSearchHitsState by mutableStateOf<List<ExSearchTranscriptHit>>(emptyList())
    private var transcriptSearchLoadingState by mutableStateOf(false)
    private val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())

    // 点击播放 / 起播后的乐观中间态：播放器真正进入 isPlaying（或报错 / 结束 / 超时）前，
    // 主播放键先切到暂停并显示等待环，避免点按后长时间停在播放键像卡住。
    private var playPending by mutableStateOf(false)
    private var playPendingSince = 0L
    private var playPendingPoll: Runnable? = null

    private fun startPlayPending() {
        playPendingSince = android.os.SystemClock.uptimeMillis()
        if (playPending) return
        playPending = true
        val poll = object : Runnable {
            override fun run() {
                if (!playPending) return
                val pb = vm.playbackState
                val timedOut = android.os.SystemClock.uptimeMillis() - playPendingSince > 8_000L
                if (pb.isPlaying || pb.error != null || pb.ended || timedOut) {
                    playPending = false
                    if (playPendingPoll === this) playPendingPoll = null
                } else {
                    uiHandler.postDelayed(this, 60L)
                }
            }
        }
        playPendingPoll?.let(uiHandler::removeCallbacks)
        playPendingPoll = poll
        uiHandler.postDelayed(poll, 60L)
    }

    private fun clearPlayPending() {
        playPendingPoll?.let(uiHandler::removeCallbacks)
        playPendingPoll = null
        if (playPending) playPending = false
    }

    /** 宿主 LaunchedEffect 在搜索视图 / 关键词变化时调用：清空旧结果并发起本机缓存文字稿检索。 */
    suspend fun refreshTranscriptSearch() {
        val q = ui.searchQuery.trim()
        if (ui.view != ExView.Search || q.isEmpty()) {
            transcriptSearchQuery = ""
            if (transcriptSearchHitsState.isNotEmpty()) transcriptSearchHitsState = emptyList()
            if (transcriptSearchLoadingState) transcriptSearchLoadingState = false
            return
        }
        if (q == transcriptSearchQuery && !transcriptSearchLoadingState) return
        transcriptSearchQuery = q
        transcriptSearchLoadingState = true
        val hits = runCatching { vm.searchCachedTranscripts(q) }.getOrDefault(emptyList())
        if (transcriptSearchQuery != q || ui.searchQuery.trim() != q || ui.view != ExView.Search) return
        transcriptSearchHitsState = hits.mapNotNull { h ->
            val ep = vm.episode(h.episodeId) ?: return@mapNotNull null
            val show = vm.show(ep.showId) ?: return@mapNotNull null
            ExSearchTranscriptHit(
                episodeId = ep.id,
                title = ep.title,
                showName = show.name,
                snippet = h.snippet.take(160),
                snippetZh = h.snippetZh.take(160),
                startSec = h.startSec,
                clock = ExFormat.chapterClock(h.startSec.toInt()),
            )
        }
        transcriptSearchLoadingState = false
    }

    /** 主题自己的界面状态（视图栈 / 浮层 / 搜索词 / 筛选），进程内保留，见 [ExpressiveUiHolder]。 */
    private var ui: ExUiState
        get() = ExpressiveUiHolder.ui
        set(value) { ExpressiveUiHolder.ui = value }

    /** 摘录导出请求计数：宿主 [ExpressiveThemeHost] 观察它拉起系统「保存为 JSON」框。 */
    var exportTicket by mutableStateOf(0)
        private set
    /** 摘录本「导出 Markdown」请求计数：宿主拉起系统保存框写入 .md。 */
    var excerptMdTicket by mutableStateOf(0)
        private set

    /** 本地文件「从文件选择」请求计数：宿主拉起系统音频多选器，选完交 VM 导入。 */
    var pickAudioTicket by mutableStateOf(0)
        private set

    /** 「从 OPML 导入」请求计数：宿主拉起系统文件选择框，选完交 VM.importOpmlFromUri。 */
    var opmlTicket by mutableStateOf(0)
        private set

    /** 「导出 OPML」请求计数：宿主拉起系统「保存为 OPML」框，选好落点交 VM.exportOpmlToUri。 */
    var opmlExportTicket by mutableStateOf(0)
        private set

    /** 数据导出 / 导入请求计数：宿主按计数拉起系统保存 / 选择框（JSON / CSV / Markdown）。 */
    var jsonExportTicket by mutableStateOf(0)
        private set
    var csvExportTicket by mutableStateOf(0)
        private set
    var mdExportTicket by mutableStateOf(0)
        private set
    var importJsonTicket by mutableStateOf(0)
        private set

    /** 「录一段」请求计数：宿主检查 / 申请麦克风权限后再调 VM 开录。 */
    var recordTicket by mutableStateOf(0)
        private set

    // ---------- 设置 · 我的主题：导入 / 导出请求与待写载荷 ----------
    var themeImportTicket by mutableStateOf(0)
        private set
    var themeAssetTicket by mutableStateOf(0)
        private set
    private var pendingAssetThemeId: String? = null
    var themeExportTicket by mutableStateOf(0)
        private set
    private var themeExportPayload: ThemeExportPayload? = null
    val themeExportName: String get() = themeExportPayload?.name.orEmpty()
    val themeExportIsBundle: Boolean get() = themeExportPayload?.bundle == true
    val themeExportBytes: ByteArray get() = themeExportPayload?.bytes ?: ByteArray(0)
    private data class ThemeExportPayload(val name: String, val bytes: ByteArray, val bundle: Boolean)

    /** 宿主拿到文件选择结果后调用：读取 theme.json / 主题包 zip，交主题库校验落盘并激活。 */
    suspend fun importThemeFromUri(uri: Uri) {
        val bytes = withContext(Dispatchers.IO) {
            runCatching { app.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        }
        if (bytes == null) {
            ThemeStore.reportError("读取主题文件失败")
            vm.toast("读取主题文件失败")
            return
        }
        val result = withContext(Dispatchers.IO) { ThemeStore.importTheme(app, bytes) }
        vm.toast(if (result.ok) "已导入主题「${result.name}」" else (result.error ?: "主题导入失败"))
    }

    /** 节目分享请求：计数驱动宿主拉起系统分享面板，[sharePayload] 是待分享文案。 */
    var shareTicket by mutableStateOf(0)
        private set
    private var sharePayload: String = ""
    /** 待分享的节目文案（[shareTicket] 变化时由宿主读取）。 */
    val shareText: String get() = sharePayload

    // ---------- 字幕页「更多」· 导出文字稿：桥接待写内容，宿主拉起系统保存框后写盘并提示 ----------
    /** 导出请求计数：宿主观察到变化后按待写文件名的后缀拉起「保存为 SRT / JSON」框。 */
    var transcriptExportTicket by mutableStateOf(0)
        private set
    private var transcriptExportPayload: Pair<String, String>? = null
    /** 待写入文件的默认文件名（含 .srt / .json 后缀）。 */
    val transcriptExportName: String get() = transcriptExportPayload?.first.orEmpty()
    /** 待写入文件的完整文本（由 TranscriptExport 生成）。 */
    val transcriptExportText: String get() = transcriptExportPayload?.second.orEmpty()

    // ---------- 电台播放页歌词：桥接持有（对应经典 RadioPlayerScreen 内的歌词本地状态），UI 只读 state.radioLyrics ----------
    private var radioLyrics by mutableStateOf(ExRadioLyrics())
    private val radioLyricGate = RadioLyricFetchGate()

    /** 搜歌词请求计数：宿主观察到变化后调 [runRadioLyricSearch]（挂起调用 VM）。 */
    var lyricSearchTicket by mutableStateOf(0)
        private set
    private var pendingLyricQuery: String = ""

    /** 资源图库导入：读取 SAF 文件并写入当前主题 assets/，登记到 theme.json。 */
    suspend fun addThemeAssetFromUri(uri: Uri) {
        val themeId = pendingAssetThemeId
        if (themeId == null) {
            ThemeStore.reportError("请选择主题")
            return
        }
        val name = withContext(Dispatchers.IO) {
            runCatching {
                app.contentResolver.query(
                    uri,
                    arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()
        } ?: uri.lastPathSegment ?: "asset.bin"
        val bytes = withContext(Dispatchers.IO) {
            runCatching { app.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        }
        if (bytes == null) {
            ThemeStore.reportError("读取资源失败")
            return
        }
        val rel = ThemeStore.addAsset(app, themeId, name, bytes)
        if (rel == null) vm.toast(ThemeStore.lastError ?: "导入资源失败") else vm.toast("已导入资源")
    }

    /**
     * 电台播放页：在播歌曲变化时按「艺人 + 歌名」匹配歌词（LRCLIB，经 VM）。
     * 已载入（fetched）的同一个键跳过；空键表示当前没有可匹配歌曲，清空歌词状态。
     * 正在匹配时允许重新发起：页面在播放页与歌词页之间切换会取消上一个 LaunchedEffect，
     * 桥接状态若仍停在 loading=true，新调用必须重新拉取，否则会永远卡在「正在匹配歌词…」。
     */
    suspend fun loadRadioLyrics(artist: String, title: String) {
        val key = ExpressiveMapping.radioLyricKey(artist, title)
        if (key.isEmpty()) {
            radioLyricGate.invalidate()
            if (radioLyrics.key.isNotEmpty()) radioLyrics = ExRadioLyrics()
            return
        }
        val token = radioLyricGate.begin(radioLyrics, key) ?: return
        radioLyrics = ExRadioLyrics(key = key, loading = true)
        val versions = vm.radioLyricVersions(artist, title)
        if (!radioLyricGate.isCurrent(token, radioLyrics, key)) return
        radioLyrics = ExRadioLyrics(
            key = key,
            loading = false,
            fetched = true,
            versions = ExpressiveMapping.radioLyricVersions(versions),
            index = ExpressiveMapping.preferredLyricIndex(versions).coerceAtLeast(0),
        )
    }

    /** 电台播放页：执行一次搜歌词（按最近一次提交的关键词调 VM）；命中替换版本并收起输入，未命中标 miss。 */
    suspend fun runRadioLyricSearch() {
        val query = pendingLyricQuery
        if (query.isBlank()) return
        val key = radioLyrics.key
        val found = vm.searchRadioLyrics(query)
        if (radioLyrics.key != key) return
        radioLyrics = if (found.isNotEmpty()) {
            radioLyrics.copy(
                searching = false,
                versions = ExpressiveMapping.radioLyricVersions(found),
                index = ExpressiveMapping.preferredLyricIndex(found).coerceAtLeast(0),
                fetched = true,
                searchOpen = false,
                miss = false,
            )
        } else {
            radioLyrics.copy(searching = false, miss = true)
        }
    }

    /** 生成分享卡请求：计数驱动宿主加载封面、渲染 1080 分享卡并拉起系统分享。 */
    var shareCardTicket by mutableStateOf(0)
        private set
    private var shareCardEpisodeId: String = ""
    private var shareCardPositionSec: Int = 0
    /** 宿主读取：分享卡目标单集 id 与当前位置秒。 */
    val shareCardEpisode: String get() = shareCardEpisodeId
    val shareCardPosition: Int get() = shareCardPositionSec

    /** 分享卡生成并分享成功后收起分享面板（失败时面板保留，对齐经典）。 */
    internal fun dismissShare() {
        if (ui.sheet == ExSheet.Share) ui = ui.copy(sheet = ExSheet.None, shareId = null, share = null)
    }

    // ---------- 派生缓存：避免 500ms 进度 tick 反复重建整份单集表 ----------
    private var cachedShows: List<Show>? = null
    private var cachedData: Any? = null
    private var cachedFavorites: Set<String>? = null
    private var cachedDownloaded: Set<String>? = null
    private var cachedInboxKey: List<Any?>? = null
    private var cachedEpisodes: List<ExEpisode> = emptyList()
    private var cachedLibraryEpisodes: List<ExEpisode> = emptyList()
    private var cachedFavoriteEpisodes: List<ExEpisode> = emptyList()
    private var cachedById: Map<String, ExEpisode> = emptyMap()
    private var cachedUnreadCount: Int = 0
    private var cachedUnreadByShow: Map<String, Int> = emptyMap()

    // 发现页派生缓存：整本目录排序 / 分组只在节目表、目录数据、订阅集合或分类芯片变化时重算；
    // 停留在发现页时宿主每次重组（播放进度 tick、明暗切换、浮层开合）不再重跑一遍映射。
    private var cachedDiscoverKey: List<Any?>? = null
    private var cachedDiscover: ExDiscover = ExDiscover()

    private var linesSource: List<TranscriptLine>? = null
    private var linesEpisodeId: String? = null
    private var mappedLines: List<ExTranscriptLine> = emptyList()

    // 本集内查找派生缓存：关键词 / 单集 / 文字稿列表任一没换时不重跑 TranscriptSearch。
    private var hitQuery: String = ""
    private var hitEpisodeId: String? = null
    private var hitSource: List<TranscriptLine>? = null
    private var hitResult: List<SearchHit> = emptyList()

    // 搜索页本地匹配派生缓存：关键词 / 目录 / 订阅源 / 电台目录任一没换时不重跑 SearchMatcher。
    private var searchKey: List<Any?>? = null
    private var searchLocal: LocalSearchResult = LocalSearchResult()

    private var enrichedFor: String? = null
    private var enrichedRich: Episode? = null
    private var enrichedLines: List<ExTranscriptLine>? = null
    private var enrichedBase: List<ExEpisode>? = null
    private var enrichedResult: List<ExEpisode> = emptyList()

    // ---------- 电台派生缓存：目录列表 / 收藏列表 / 活动台没换时不重映射 ----------
    // 目录 / 活动台下标缓存只用弱引用记「上次看到的那份目录」：宿主退后台释放 37k 目录后，
// 桥（随组合常驻）不能因为缓存比较字段把旧目录列表钉在堆上。
    private var stationSrcRef: java.lang.ref.WeakReference<List<RadioStation>>? = null
    private var stationFav: List<RadioStation>? = null
    private var stationLive: RadioStation? = null
    private var stationCatKey: String? = null
    private var stationMapped: List<ExStation> = emptyList()
    /** 电台筛选选项映射缓存：RadioController 的选项列表没换时不重新构造。 */
    private var countryFacetSrc: List<RadioFacet>? = null
    private var countryFacetMapped: List<ExFacet> = emptyList()
    private var languageFacetSrc: List<RadioFacet>? = null
    private var languageFacetMapped: List<ExFacet> = emptyList()
    /** 活动台在当前目录里的下标缓存：目录与活动台都没变时不重扫 37k，换台转盘直接用。 */
    private var onAirIdxSrcRef: java.lang.ref.WeakReference<List<RadioStation>>? = null
    private var onAirIdxId: String? = null
    private var onAirIdxVal: Int = -1

    // 收听历史派生缓存：日志对象没换时不重查目录。
    private var cachedLog: ListenLog? = null
    private var cachedHistory: List<ExHistoryItem> = emptyList()
    private var cachedHistoryMedia = false
    private var cachedUnreadIds: Set<String> = emptySet()

    // 收听统计派生缓存：日志 / 目录 / 进度任一没换时不重算 overview + summary。
    private var statsLog: ListenLog? = null
    /**
     * 单集正文四面板（广告区间 / Podcasting 2.0 / 本集问答 / 离线语音转写）：
     * 单集详情页与字幕页「更多」里的三个子浮层（本集问答 / 广告区间 / 离线转写）共用同一份映射。
     */
    private fun panelsFor(raw: Episode, rawLines: List<TranscriptLine>): ExEpisodePanels = ExpressiveMapping.episodePanels(
        ad = if (rawLines.isEmpty()) null else ExpressiveMapping.adPanel(
            ranges = vm.adRangesForLines(rawLines, raw.id),
            autoSkip = vm.skipAds,
            levelLabel = vm.skipLevel.label,
            aiBusy = vm.aiAdsBusy(raw.id),
            aiError = vm.aiAdsError(raw.id),
            aiHasResult = vm.aiAdRanges.containsKey(raw.id),
            aiConfigured = vm.aiConfigured,
            markStartSec = vm.adMark?.takeIf { it.first == raw.id }?.second?.toInt(),
            enabled = raw.hasAudio,
        ),
        ask = ExpressiveMapping.askPanel(
            query = if (vm.askEpisodeId == raw.id) vm.askQuery else "",
            searched = vm.askEpisodeId == raw.id && vm.askSearched,
            hits = if (vm.askEpisodeId == raw.id) vm.askHits else emptyList(),
            hasLines = rawLines.isNotEmpty(),
            aiConfigured = vm.aiConfigured,
            ai = vm.aiAnswer?.takeIf { it.episodeId == raw.id },
        ),
        extras = ExpressiveMapping.extras(raw.persons, raw.alternates),
        asr = ExpressiveMapping.asrPanel(
            modelReady = vm.asrModelReady,
            modelError = vm.asrModelError,
            modelStage = vm.asrModelStage,
            modelFraction = vm.asrModelFraction,
            modelSizeLabel = formatBytes(vm.asrModelSize),
            local = vm.hasLocalAudio(raw.id),
            transcribing = vm.isTranscribing(raw.id),
            stage = vm.asrStage,
            fraction = vm.asrFraction,
            resultCount = vm.asrResultFor(raw.id)?.lines?.size,
            hasCache = vm.hasAsrCache(raw.id),
            error = vm.asrError,
            downloadFraction = vm.downloadFraction(raw.id),
            downloadedLabel = formatBytes(vm.downloadedBytes(raw.id)),
            hasAudio = raw.hasAudio,
        ),
    )

    private var statsData: Any? = null
    /** 二级页（我的子页 / 设置 / 搜索等）的返回落点：从「我的」进入的回到「我的」，其余回打开前页面。 */
    private var subReturn: ExView = ExView.Home
    private var statsProgress: Map<String, Long>? = null
    private var cachedStats: ExStats? = null
    // 更新日历派生缓存：首页「更新日历」卡片与日历页共用；订阅 / 单集 / 隐藏节目集合同一天内不变时不重算。
    private var calendarKey: List<Any?>? = null
    private var cachedCalendar: ExCalendar = ExCalendar()
    private var dayLog: ListenLog? = null
    private var dayDate: String? = null
    private var cachedDayDetail: List<ExStatDayEpisode> = emptyList()

    /**
     * 当前完整 UI 状态。读的是 Compose 快照状态（VM 的 mutableStateOf / 主题偏好），
     * 在组合期调用会自动订阅；在 [send] 里调用只取快照。
     */
    val state: ExUiState
        get() {
            val look = ExpressivePrefs.look
            val shows = vm.shows
            val data = vm.data
            val favorites = vm.favorites
            val downloaded = vm.downloadedIds
            // 新单集标记与首页「新」角标同源：收件箱条目里尚未标已读的那几集（受订阅 / 自动收件箱 / 已移除影响）。
            val inboxKey: List<Any?> = listOf(
                data, vm.externalFeedStates, vm.subscriptions, vm.inboxReadIds,
                vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly,
            )
            if (shows !== cachedShows || data !== cachedData || favorites !== cachedFavorites ||
                downloaded !== cachedDownloaded || inboxKey != cachedInboxKey
            ) {
                val read = vm.inboxReadIds
                val inbox = vm.inboxItems()
                val newIds = inbox.asSequence()
                    .map { it.first.id }
                    .filter { it !in read }
                    .toSet()
                // 每个节目的未读数（全部节目页）：与经典 WallScreen 的 unreadByShow 同口径（收件箱条目里尚未已读的按节目计数）。
                val unreadByShow = LinkedHashMap<String, Int>()
                for ((ep, show) in inbox) {
                    if (ep.id !in read) unreadByShow[show.id] = (unreadByShow[show.id] ?: 0) + 1
                }
                val list = ExpressiveMapping.episodes(shows, { id -> vm.episodesOf(id) }, favorites, downloaded, newIds)
                cachedShows = shows
                cachedData = data
                cachedFavorites = favorites
                cachedDownloaded = downloaded
                cachedInboxKey = inboxKey
                cachedEpisodes = list
                cachedLibraryEpisodes = list.filter { it.show.id in vm.subscriptions }
                cachedFavoriteEpisodes = ExpressiveMapping.favorites(shows, { id -> vm.episodesOf(id) }, favorites, downloaded)
                cachedById = list.associateBy { it.id }
                cachedUnreadCount = newIds.size
                cachedUnreadIds = newIds
                cachedUnreadByShow = unreadByShow
            }

            val pb = vm.playbackState
            val pendingStart = playPending
            val mediaCtrl = vm.mediaHomeController
            val mediaHomeAvailable = mediaCtrl.available
            // 音乐插件关闭后不展示任何音乐单集，即使播放器服务里还残留媒体 id 也视作空。
            val rawNowId = pb.currentMediaId ?: vm.selectedEpisodeId
            val nowId = rawNowId?.takeIf { mediaHomeAvailable || !isMediaId(it) }
            // 插件音乐复用原生播放页：把 music-home 的同步歌词映射成同一套文字稿行，
            // Apple 样式歌词条与播放页共享封面 / 进度 / 播控。
            val mediaNow = mediaHomeAvailable && isMediaId(nowId)
            val mediaPlayMode = if (mediaNow) mediaCtrl.playMode else null
            val musicLines = if (mediaNow) {
                val src = mediaCtrl.lyrics
                src.mapIndexed { i, l ->
                    val nextMs = src.getOrNull(i + 1)?.timeMs ?: (l.timeMs + 4000L)
                    ExTranscriptLine(
                        startSec = l.timeMs / 1000.0,
                        endSec = (if (nextMs > l.timeMs) nextMs else l.timeMs + 4000L) / 1000.0,
                        en = l.text,
                    )
                }
            } else {
                emptyList()
            }
            val tState = vm.transcriptState
            val trForNow = nowId != null && vm.transcriptEpisodeId == nowId
            val trError = if (trForNow) (tState as? TranscriptUiState.Error)?.message else null
            val trReady = trForNow && tState is TranscriptUiState.Ready

            // 当前集：换成带章节覆盖（真实章节 > AI 章节）的完整单集，并挂上已就绪的文字稿。
            val rawLines = if (nowId != null && tState is TranscriptUiState.Ready) vm.transcriptLines(nowId) else emptyList()
            val lines = if (nowId != null && rawLines.isNotEmpty()) {
                if (linesSource === rawLines && linesEpisodeId == nowId) {
                    mappedLines
                } else {
                    linesSource = rawLines
                    linesEpisodeId = nowId
                    mappedLines = ExpressiveMapping.transcript(rawLines)
                    mappedLines
                }
            } else {
                emptyList()
            }
            // 本集内查找：只在字幕视图且查找栏展开、关键词非空时实算（复用 TranscriptSearch：英文原文 + 中文译文，大小写不敏感）。
            val trHits = if (ui.view == ExView.Transcript && ui.trSearchOpen && ui.trSearchQuery.isNotBlank() && rawLines.isNotEmpty()) {
                if (hitQuery != ui.trSearchQuery || hitEpisodeId != nowId || hitSource !== rawLines) {
                    hitQuery = ui.trSearchQuery
                    hitEpisodeId = nowId
                    hitSource = rawLines
                    hitResult = TranscriptSearch.find(rawLines, ui.trSearchQuery)
                }
                hitResult
            } else {
                emptyList()
            }
            val trActive = if (trHits.isEmpty()) 0 else ui.trSearchActive.coerceIn(0, trHits.size - 1)
            val rich = if (nowId != null) vm.episode(nowId) else null
            var episodes = cachedEpisodes
            if (nowId != null && (rich != null || lines.isNotEmpty())) {
                if (enrichedFor != nowId || enrichedRich != rich || enrichedLines !== lines || enrichedBase !== cachedEpisodes) {
                    enrichedFor = nowId
                    enrichedRich = rich
                    enrichedLines = lines
                    enrichedBase = cachedEpisodes
                    enrichedResult = if (cachedById[nowId] == null) cachedEpisodes else cachedEpisodes.map { e ->
                        if (e.id != nowId) {
                            e
                        } else {
                            e.copy(
                                episode = rich ?: e.episode,
                                chapters = rich?.chapters ?: e.chapters,
                                transcript = if (lines.isNotEmpty()) lines else e.transcript,
                            )
                        }
                    }
                    val enrichedNow = enrichedResult.firstOrNull { it.id == nowId }
                    if (enrichedNow != null && cachedLibraryEpisodes.any { it.id == nowId }) {
                        cachedLibraryEpisodes = cachedLibraryEpisodes.map { e -> if (e.id == nowId) enrichedNow else e }
                    }
                }
                episodes = enrichedResult
            }

            // 插件化音源合成的单集：只挂在当前会话状态里，不并入播客库 shows / 首页；音乐插件关闭时剔除 music: 条目。
            val audioRaw = if (mediaHomeAvailable) vm.audioPluginEpisodes else vm.audioPluginEpisodes.filterNot { isMediaId(it.id) }
            val audioShowsRaw = if (mediaHomeAvailable) vm.audioPluginShows else vm.audioPluginShows.filterNot { isMediaId(it.id) }
            val audioMapped = if (audioRaw.isEmpty()) emptyList() else {
                val byShow = audioRaw.groupBy { it.showId }
                ExpressiveMapping.episodes(audioShowsRaw, { sid -> byShow[sid].orEmpty() }, emptySet(), emptySet())
            }
            if (audioMapped.isNotEmpty()) episodes = episodes + audioMapped.filter { a -> episodes.none { it.id == a.id } }
            if (mediaNow && musicLines.isNotEmpty()) {
                episodes = episodes.map { e ->
                    if (e.id == nowId) e.copy(transcript = musicLines) else e
                }
            }

            // 播放队列就是主设置里用户手动排的那份（queueIds）；不拿全量单集冒充队列。
            val queueById = if (audioMapped.isEmpty()) cachedById else cachedById + audioMapped.associateBy { it.id }
            val queue = vm.queueIds.mapNotNull { queueById[it] }
            val hasMedia = nowId != null && pb.currentMediaId == nowId
            val playing = pb.connected && pb.isPlaying && !pb.ended
            // 当前集尚未装载进播放器（冷启动 / 从列表刚选中）时沿用主设置里存的收听进度，
            // 让「继续收听」进度条与播放页时间不归零；电台等非单集媒体占着播放器时 nowPlaying 为空，这里落 0。
            val savedMs = if (hasMedia) {
                0L
            } else {
                val cur = episodes.firstOrNull { it.id == nowId }
                if (cur != null) vm.progressMs(cur.episode).coerceIn(0L, cur.durationMs) else 0L
            }
            // 电台：只在带 Dock 的视图里读 radioState（其它视图不订阅目录加载，避免后台加载触发整树重组）；
// 电台页要目录 + 在播卡片，首页 / 搜索 / 设置要「正在播的电台」迷你胶囊。
            val radioCat = ui.radioCategory
            var radioStations = emptyList<ExStation>()
            var radioFavoriteStations: List<ExStation>? = null
            var radioCustomStations = emptyList<ExStation>()
            var radioOnAir: ExStation? = null
            var radioOnAirIndex = -1
            var radioNowLine = ""
            var radioLiveId: String? = null
            var radioCountryFacets = emptyList<ExFacet>()
            var radioLanguageFacets = emptyList<ExFacet>()
            if (ui.view == ExView.Radio) {
                val cf = vm.radioCountryFacets
                if (cf !== countryFacetSrc) {
                    countryFacetSrc = cf
                    countryFacetMapped = cf.map { ExFacet(it.value, it.count) }
                }
                radioCountryFacets = countryFacetMapped
                val lf = vm.radioLanguageFacets
                if (lf !== languageFacetSrc) {
                    languageFacetSrc = lf
                    languageFacetMapped = lf.map { ExFacet(it.value, it.count) }
                }
                radioLanguageFacets = languageFacetMapped
            }
            if (ui.view != ExView.Player && ui.view != ExView.Transcript) {
                val live = vm.activeStation
                val favs = vm.radioFavorites
                val favIds = favs.mapTo(HashSet()) { it.id }
                // 自建电台独立于分类列表，供电台首页「我的电台」横架与添加入口使用。
                radioCustomStations = ExpressiveMapping.stations(vm.radioCustomStations, favIds, live?.id)
                // 收藏单独成表（通常十来家）：大目录是按需映射视图，不能为了找收藏在 3.8 万台上全表扫 isFavorite。
                radioFavoriteStations = ExpressiveMapping.stations(favs, favIds, live?.id)
                // 「收藏」「我的电台」都是本机列表（不联网）；其余分类读目录过滤结果。
                val src = when (radioCat) {
                    ExRadioCat.Favorites.key -> favs
                    ExRadioCat.Mine.key -> vm.radioCustomStations
                    else -> vm.radioStations
                }
                if (src === stationSrcRef?.get() && favs === stationFav && live === stationLive && radioCat == stationCatKey) {
                    radioStations = stationMapped
                } else {
                    stationSrcRef = java.lang.ref.WeakReference(src)
                    stationFav = favs
                    stationLive = live
                    stationCatKey = radioCat
                    stationMapped = if (radioCat == ExRadioCat.All.key) {
                        // 大目录（3.8 万台）走按需映射：不再一次性生成 3.8 万个 ExStation 常驻堆；
                        // 取值器只捕获 vm，目录被内存回收释放后这里不会把旧列表钉住。
                        ExpressiveMapping.stationsLazy({ vm.radioStations }, favIds, live?.id)
                    } else {
                        // 收藏 / 我的电台都是本机小列表：直接一次映射。
                        ExpressiveMapping.stations(src, favIds, live?.id)
                    }
                    radioStations = stationMapped
                }
                if (live != null) {
                    radioOnAir = ExpressiveMapping.station(live, favs.any { it.id == live.id }, live.id)
                    radioLiveId = vm.radioMediaId(live)
                    val all = vm.radioStations
                    if (all !== onAirIdxSrcRef?.get() || live.id != onAirIdxId) {
                        onAirIdxSrcRef = java.lang.ref.WeakReference(all)
                        onAirIdxId = live.id
                        onAirIdxVal = if (radioCat == ExRadioCat.All.key) all.indexOfFirst { it.id == live.id } else -1
                    }
                    radioOnAirIndex = onAirIdxVal
                    val np = vm.radioNowPlayingFor(live)
                    radioNowLine = if (np == null) "" else ExpressiveMapping.nowPlayingLine(np.title, np.artist, np.album)
                }
            }
            // 搜索页：最近搜索 / 本地三类命中（节目 / 单集 / 电台）/ 在线目录检索状态（对齐经典 SearchOverlay）。
            val recentSearches = vm.recentSearches
            val searchQ = ui.searchQuery.trim()
            val searching = ui.view == ExView.Search && searchQ.isNotEmpty()
            var searchShows = emptyList<ExShowCard>()
            var searchStations = emptyList<ExStation>()
            var searchEpisodeHits: List<ExEpisode>? = null
            if (searching) {
                val showsSnap = vm.shows
                val dataSnap = vm.data
                val feedSnap = vm.externalFeedStates
                val catalogSnap = vm.radioStations
                val customSnap = vm.radioCustomStations
                val key = listOf<Any?>(searchQ, dataSnap, feedSnap, showsSnap, catalogSnap, customSnap)
                if (key != searchKey) {
                    searchKey = key
                    searchLocal = SearchMatcher.match(
                        shows = showsSnap,
                        episodesByShow = showsSnap.associate { s -> s.id to vm.episodesOf(s.id) },
                        radioStations = customSnap + catalogSnap,
                        query = searchQ,
                    )
                }
                val subs = vm.subscriptions
                searchShows = searchLocal.shows.map { ExpressiveMapping.searchShowRow(it, it.id in subs) }
                searchEpisodeHits = searchLocal.episodes.mapNotNull { cachedById[it.id] }
                val favIds = vm.radioFavorites.mapTo(HashSet()) { it.id }
                searchStations = ExpressiveMapping.stations(searchLocal.stations, favIds, radioOnAir?.id)
            }
            val onlineMatch = searchQ.isNotEmpty() && vm.onlineQuery.equals(searchQ, ignoreCase = true)
            val searchOnlineHits = if (onlineMatch) {
                ExpressiveMapping.onlineHits(vm.onlineHits, { vm.isOnlineHitSubscribed(it) }, vm.onlineSubscribingKey)
            } else {
                emptyList()
            }
            val searchOnlineLoading = onlineMatch && vm.onlineLoading
            val searchOnlineError = if (onlineMatch) vm.onlineError else null
            val mediaMatch = mediaHomeAvailable && searchQ.isNotEmpty() && vm.mediaSearchQuery.equals(searchQ, ignoreCase = true)
            val searchMediaHits = if (mediaMatch) {
                vm.mediaSearchHits.map { t ->
                    ExMediaHit(
                        key = vm.mediaProvider.searchKey(t),
                        provider = t.provider,
                        title = t.title,
                        artist = t.artist,
                        album = t.album,
                        coverUrl = t.coverUrl,
                        duration = t.duration,
                    )
                }
            } else {
                emptyList()
            }
            val searchMediaArtists = if (mediaMatch) {
                vm.mediaSearchArtists.map { a ->
                    ExMediaArtist(
                        provider = a.provider,
                        id = a.id,
                        name = a.name,
                        coverUrl = a.coverUrl,
                        alias = a.alias,
                        trackCount = a.trackCount,
                        albumCount = a.albumCount,
                    )
                }
            } else {
                emptyList()
            }
            val searchMediaAlbums = if (mediaMatch) {
                vm.mediaSearchAlbums.map { a ->
                    ExMediaAlbum(
                        provider = a.provider,
                        id = a.id,
                        name = a.name,
                        coverUrl = a.coverUrl,
                        artist = a.artist,
                        trackCount = a.trackCount,
                        publishYear = a.publishYear,
                    )
                }
            } else {
                emptyList()
            }
            val searchMediaDetail = if (mediaHomeAvailable) vm.mediaDetail?.let { d ->
                ExMediaCollectionDetail(
                    kind = d.kind,
                    provider = d.provider,
                    id = d.id,
                    name = d.name,
                    coverUrl = d.coverUrl,
                    subtitle = d.subtitle,
                    tracks = d.tracks.map { t ->
                        ExMediaHit(
                            key = vm.mediaProvider.searchKey(t),
                            provider = t.provider,
                            title = t.title,
                            artist = t.artist,
                            album = t.album,
                            coverUrl = t.coverUrl,
                            duration = t.duration,
                        )
                    },
                    loading = d.loading,
                    error = d.error,
                )
            } else null
            val searchMediaLoading = mediaMatch && vm.mediaSearchLoading
            val searchMediaError = if (mediaMatch) vm.mediaSearchError else null
            // 电台详情浮层（sheet == Station）：按 vm 真实电台条目 / 收藏 / 活动台 / 节目单派生，不保存第二份真值。
            var radioDetail: ExStationDetail? = null
            if (ui.radioDetailId != null && (ui.sheet == ExSheet.Station || ui.sheet == ExSheet.None)) {
                val st = vm.radioCustomStations.firstOrNull { it.id == ui.radioDetailId }
                    ?: vm.radioStations.firstOrNull { it.id == ui.radioDetailId }
                    ?: vm.radioFavorites.firstOrNull { it.id == ui.radioDetailId }
                    ?: vm.activeStation?.takeIf { it.id == ui.radioDetailId }
                if (st != null) {
                    val live = vm.activeStation
                    val same = vm.radioScheduleStationId == st.id
                    val pb = vm.playbackState
                    radioDetail = ExpressiveMapping.stationDetail(
                        station = st,
                        isFavorite = vm.radioFavorites.any { it.id == st.id },
                        liveId = live?.id,
                        isPlaying = live?.id == st.id && pb.isPlaying && pb.currentMediaId == vm.radioMediaId(st),
                        nowPlaying = if (live?.id == st.id) vm.radioNowPlayingFor(st) else null,
                        schedule = if (same) vm.radioSchedule else null,
                        scheduleLoading = same && vm.radioScheduleLoading,
                        scheduleError = if (same) vm.radioScheduleError else null,
                        scheduleUnsupported = same && vm.radioScheduleUnsupported,
                        scheduleFromCache = same && vm.radioScheduleFromCache,
                        nowMs = System.currentTimeMillis(),
                    )
                }
            }
            // 电台直播播放页（view == Player 且活动台非空）：从 vm 真实活动台 / 在播 / 节目单派生（对齐经典 RadioPlayerScreen）。
            var radioPlayer: ExRadioPlayer? = null
            // 电台页在播主卡也要用节目单摘要，因此 Radio 视图同样派生当前活动台上下文（活动台为空时保持 null）。
            if (ui.view == ExView.Player || ui.view == ExView.Radio || (ui.view == ExView.Transcript && ui.trRadioLyrics)) {
                val live = vm.activeStation
                if (live != null) {
                    val pb = vm.playbackState
                    val media = vm.radioMediaId(live)
                    val cur = pb.currentMediaId == media
                    val same = vm.radioScheduleStationId == live.id
                    radioPlayer = ExpressiveMapping.radioPlayer(
                        station = live,
                        isFavorite = vm.radioFavorites.any { it.id == live.id },
                        playing = cur && pb.isPlaying && !pb.ended,
                        // 乐观起播 / 缓冲期也当作等待中：主播控立即切暂停并显示等待环。
                        buffering = cur && (pb.isBuffering || (pendingStart && !pb.isPlaying)),
                        error = if (cur) pb.error else null,
                        nowPlaying = vm.radioNowPlayingFor(live),
                        schedule = if (same) vm.radioSchedule else null,
                        scheduleLoading = same && vm.radioScheduleLoading,
                        mediaId = media,
                        nowMs = System.currentTimeMillis(),
                    )
                }
            }
            // 收件箱只在收件箱视图里读（首页只要未读数，来自上面已算好的新集集合）。
            val inbox = if (ui.view == ExView.Inbox) {
                ExpressiveMapping.inbox(vm.inboxItems(), vm.inboxReadIds, favorites, downloaded)
            } else {
                emptyList()
            }
            // 收听历史：历史视图读全量；首页读同一份日志派生「继续收听」与单集进度。
            // 音乐插件关闭时过滤 music: 记录，避免历史页仍出现歌曲标题/歌手名。
            val history = if (ui.view == ExView.History || ui.view == ExView.Home) {
                val log = vm.listenLog
                if (log === cachedLog && cachedHistoryMedia == mediaHomeAvailable) {
                    cachedHistory
                } else {
                    cachedLog = log
                    cachedHistoryMedia = mediaHomeAvailable
                    cachedHistory = ExpressiveMapping.history(
                        entries = if (mediaHomeAvailable) vm.listenHistory() else vm.listenHistory().filterNot { isMediaId(it.episodeId) },
                        episodeOf = { vm.episode(it) },
                        showOf = { vm.show(it) },
                        favorites = favorites,
                        downloaded = downloaded,
                        newIds = cachedUnreadIds,
                    )
                    cachedHistory
                }
            } else {
                emptyList()
            }
            // 收听统计：统计页与首页「收听小结」共用同一份缓存（overview + summary 都要扫日志/目录）；
            // 选中某天后才拉那天的明细。
            var stats: ExStats? = null
            var statsDay = -1
            var statsDayDetail: List<ExStatDayEpisode> = emptyList()
            val homeStatsOn = ui.view == ExView.Home && vm.moduleStats &&
                HomeModule.entries.any { it.usesStats && it !in vm.homeModuleHidden }
            if (ui.view == ExView.Stats || homeStatsOn) {
                val log = vm.listenLog
                val progress = vm.progress
                val cached = cachedStats
                stats = if (cached != null && log === statsLog && data === statsData && progress === statsProgress) {
                    cached
                } else {
                    statsLog = log
                    statsData = data
                    statsProgress = progress
                    ExpressiveMapping.stats(
                        overview = vm.listenOverview(),
                        summary = vm.listeningSummary(),
                        progressCount = progress.size,
                        showOf = { vm.show(it) },
                        dayTotals = log.days.mapValues { it.value.totalMs },
                    ).also { cachedStats = it }
                }
                if (ui.view == ExView.Stats) {
                    statsDay = ui.statsDay
                    val date = ui.statsDate
                    if (statsDay >= 0 && date.isNotBlank()) {
                        statsDayDetail = if (log === dayLog && date == dayDate) {
                            cachedDayDetail
                        } else {
                            dayLog = log
                            dayDate = date
                            ExpressiveMapping.statDayDetail(vm.listenDayDetail(date)) { vm.listenDayEpisodeTitle(it) }
                                .also { cachedDayDetail = it }
                        }
                    }
                }
            }
            // 摘录与笔记：摘录页用三段，字幕页本集分段只用书签 / 笔记（三份都是本机小列表，notesState 不变时引用也不变）。
            val excerpts = if (ui.view == ExView.Notes) ExpressiveMapping.excerpts(vm.excerpts) else emptyList()
            val onReaderLists = ui.view == ExView.Notes || ui.view == ExView.Transcript
            val bookmarks = if (onReaderLists) ExpressiveMapping.bookmarks(vm.bookmarks) else emptyList()
            val notes = if (onReaderLists) {
                ExpressiveMapping.notes(vm.notes) { id ->
                    vm.episode(id)?.showId?.let { vm.show(it)?.name }
                        ?: vm.show(id.substringBefore(':'))?.name
                        ?: ""
                }
            } else {
                emptyList()
            }
            // 生词本：字幕页「生词」分段与首页「复习生词」/ 复习浮层共用；其它页面不订阅生词本。
            val homeVocabOn = ui.view == ExView.Home && vm.moduleTranscript && HomeModule.Vocab !in vm.homeModuleHidden
            val vocab = if (ui.view == ExView.Transcript || homeVocabOn || ui.sheet == ExSheet.VocabReview)
                ExpressiveMapping.vocab(vm.vocab) else emptyList()
            val trChaptersLoading = ui.view == ExView.Transcript && nowId != null && vm.chaptersLoading(nowId)
            val favoriteEpisodes = if (ui.view == ExView.Favorites) cachedFavoriteEpisodes else emptyList()
            // 下载页：只在下载视图里订阅下载进度（进度每 tick 更新，别让其它页面跟着重组）。
            val onDownloads = ui.view == ExView.Downloads
            val downloads = if (onDownloads) {
                val progress = vm.downloadProgress
                val doneIds = vm.downloadedIds
                ExpressiveMapping.downloads(
                    ids = ExpressiveMapping.downloadIds(doneIds, progress.keys),
                    episodeOf = { vm.episode(it) },
                    showOf = { vm.show(it) },
                    progress = progress,
                    downloaded = doneIds,
                    bytesOf = { vm.downloadedBytes(it) },
                )
            } else {
                emptyList()
            }
            val downloadTotalBytes = if (onDownloads) vm.downloadedTotalBytes() else 0L
            val downloadCount = if (onDownloads) vm.downloadedIds.size else 0
            val downloadsGroups = if (onDownloads) {
                val doneIds = vm.downloadedIds
                doneIds.groupBy { id ->
                    vm.episode(id)?.showId?.let { vm.show(it)?.name }.orEmpty().ifBlank { "未知节目" }
                }.map { (name, ids) ->
                    ExDownloadGroup(showName = name, bytes = ids.sumOf { vm.downloadedBytes(it) }, count = ids.size)
                }.sortedByDescending { it.bytes }
            } else {
                emptyList()
            }
            val downloadTranscript = onDownloads && vm.downloadTranscript
            val wifiOnlyDownload = onDownloads && vm.wifiOnlyDownload
            val downloadCurrentEnabled = onDownloads && vm.currentEpisode()?.hasAudio == true
            // 发现页：排行榜（按单集数）、精选合集、本站目录都由目录实时派生；仅发现视图读取，其它页面不订阅。
            val onDiscover = ui.view == ExView.Discover
            val discover = if (onDiscover) {
                val chip = ui.discoverChip
                val subs = vm.subscriptions
                val key = listOf(shows, data, subs, chip)
                if (key != cachedDiscoverKey) {
                    cachedDiscover = ExpressiveMapping.discover(
                        shows = shows,
                        episodesCount = { id -> vm.episodesOf(id).size },
                        subscribed = { id -> id in subs },
                        chip = chip,
                    )
                    cachedDiscoverKey = key
                }
                cachedDiscover
            } else {
                ExDiscover()
            }
            // 全部节目页：整份目录按未读数 / 订阅态逐行派生；只在全部节目视图读取。
            val allShows = if (ui.view == ExView.AllShows) {
                val unread = cachedUnreadByShow
                shows.map { ExpressiveMapping.showRow(it, unread[it.id] ?: 0, vm.isSubscribed(it.id)) }
            } else {
                emptyList()
            }
            // 我的播客（订阅节目）：只在库视图里按经典同一份 LibraryRules 过滤 / 排序，再拼成行。
            val library = if (ui.view == ExView.Library) {
                val unread = cachedUnreadByShow
                val ordered = LibraryRules.apply(
                    shows = shows,
                    subscribedIds = vm.subscriptions,
                    chip = ui.libraryChip.key,
                    query = ui.libraryQuery,
                    unreadIds = unread.keys,
                    pinnedIds = vm.showPrefsMap.filterValues { it.pinned }.keys,
                    latestPublishedMs = { id -> vm.episodesOf(id).maxOfOrNull { it.pubDateMs ?: 0L } ?: 0L },
                    episodeCount = { id -> vm.episodesOf(id).size },
                )
                ordered.map { show ->
                    ExpressiveMapping.libraryRow(
                        show = show,
                        episodeCount = vm.episodesOf(show.id).size,
                        unread = unread[show.id] ?: 0,
                        subscribed = true,
                    )
                }
            } else {
                emptyList()
            }
            // 更新日历：订阅节目（含外部 RSS）的已发布记录 + 按排期星期 / 平均间隔推算的下集日期；
            // 日历页与首页「更新日历」卡片共用同一份缓存，避免首页每次重组/进度 tick 都重算。
            val homeCalendarOn = ui.view == ExView.Home && HomeModule.Calendar !in vm.homeModuleHidden
            val calendar = if (ui.view == ExView.Calendar || homeCalendarOn) {
                val key = listOf<Any?>(
                    shows,
                    data,
                    vm.externalFeedStates,
                    vm.subscriptions,
                    vm.calendarHiddenShows,
                    favorites,
                    downloaded,
                    cachedUnreadIds,
                    java.time.LocalDate.now().toEpochDay(),
                )
                if (key == calendarKey) {
                    cachedCalendar
                } else {
                    calendarKey = key
                    ExpressiveMapping.calendar(
                        shows = shows,
                        subscribedIds = vm.subscriptions,
                        episodesOf = { id -> vm.episodesOf(id) },
                        favorites = favorites,
                        downloaded = downloaded,
                        newIds = cachedUnreadIds,
                        nowMs = System.currentTimeMillis(),
                        hiddenShowIds = vm.calendarHiddenShows,
                    ).also { cachedCalendar = it }
                }
            } else {
                ExCalendar()
            }
            // 添加订阅浮层里的「推荐订阅」：只在浮层打开时读两档目录节目（daily / hidden）。
            val feedRecommended = if (ui.sheet == ExSheet.AddFeed) {
                val unread = cachedUnreadByShow
                listOf("daily", "hidden").mapNotNull { id -> vm.show(id) }.map { show ->
                    ExpressiveMapping.showRow(show, unread[show.id] ?: 0, vm.isSubscribed(show.id))
                }
            } else {
                emptyList()
            }
            // 在线榜单：发现页「排行榜」横排与榜单浮层共用同一份真实榜单（不再用内置目录节目充数），
            // 只在发现页读取，其它页面不订阅。
            val chartEntries = if (onDiscover) {
                ExpressiveMapping.chartEntries(vm.chartEntries, { vm.isChartSubscribed(it) }, vm.chartSubscribingId)
            } else {
                emptyList()
            }
            val chartRegion = if (onDiscover) vm.chartRegion else ""
            val chartTab = if (onDiscover) vm.chartTab else ""
            val chartLoading = onDiscover && vm.chartLoading
            val chartError = if (onDiscover) vm.chartError else null
            // 节目详情：只在详情视图里按当前筛选芯片拼单集行（进度 / 播放态 / 已下载都在这里派生）。
            val showDetail = if (ui.view == ExView.ShowDetail) {
                val detailShow = ui.showId?.let { vm.show(it) }
                if (detailShow == null) {
                    null
                } else {
                    val all = vm.episodesOf(detailShow.id)
                    ExpressiveMapping.showDetail(
                        show = detailShow,
                        all = all,
                        tab = ui.showTab,
                        subscribed = vm.isSubscribed(detailShow.id),
                        latestId = all.firstOrNull()?.id,
                        limit = ui.showLimit,
                        feedLoading = vm.showFeedLoading(detailShow.id),
                        feedError = vm.showFeedError(detailShow.id),
                        query = ui.showQuery,
                        flags = { ep ->
                            val progressMs = vm.progressMs(ep)
                            val durMs = ep.durationSec * 1000L
                            val finished = durMs > 0 && progressMs >= durMs - 15_000L
                            val isCurrent = pb.currentMediaId == ep.id
                            ExEpisodeFlags(
                                isCurrent = isCurrent,
                                playing = isCurrent && pb.connected && pb.isPlaying && !pb.ended,
                                finished = finished,
                                partial = progressMs > 3_000L && !finished,
                                fraction = if (durMs > 0) (progressMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f,
                                downloaded = vm.isDownloaded(ep.id),
                            )
                        },
                    )
                }
            } else {
                null
            }
            // 单集详情：只在详情视图里读章节 / 文字稿 / 下载进度（这些状态变化不惊动其它页面）。
            val onEpisode = ui.view == ExView.EpisodeDetail
            val episodeWithPanels = if (onEpisode) {
                val raw = ui.episodeId?.let { vm.episode(it) }
                val detailShow = raw?.let { vm.show(it.showId) }
                if (raw == null || detailShow == null) {
                    null
                } else {
                    val isCur = pb.currentMediaId == raw.id
                    val progMs = vm.progressMs(raw)
                    val activeChapter = if (!isCur || raw.chapters.isEmpty()) {
                        -1
                    } else {
                        raw.chapters.indexOfLast { progMs >= it.startSec * 1000L }.coerceAtLeast(0)
                    }
                    val rawLines = if (vm.isTranscriptReady(raw.id)) vm.transcriptLines(raw.id) else emptyList()
                    val trLines = ExpressiveMapping.transcript(rawLines)
                    // 正文四面板：广告区间（有文字稿才出现）/ Podcasting 2.0 / 本集问答 / 离线语音转写。
                    val panels = panelsFor(raw, rawLines)
                    ExpressiveMapping.episodeDetail(
                        show = detailShow,
                        ep = raw,
                        favorite = raw.id in favorites,
                        downloaded = vm.isDownloaded(raw.id),
                        downloading = vm.downloadProgress.containsKey(raw.id),
                        isCurrent = isCur,
                        playing = isCur && pb.connected && pb.isPlaying && !pb.ended,
                        progressMs = progMs,
                        chaptersLoading = vm.chaptersLoading(raw.id),
                        chaptersChecked = vm.chaptersChecked(raw.id),
                        chapterError = vm.chapterError(raw.id),
                        aiBusy = vm.aiChaptersBusy(raw.id),
                        aiError = vm.aiChapterError(raw.id),
                        lines = trLines,
                        bilingual = vm.bilingual,
                        activeChapter = activeChapter,
                        inQueue = raw.id in vm.queueIds,
                        isPlayed = vm.isEpisodePlayed(raw.id),
                        descriptionHtml = raw.descriptionHtml,
                    ) to panels
                }
            } else {
                null
            }
            val episodeDetail = episodeWithPanels?.first
            val episodePanels = episodeWithPanels?.second
            // 「我的」页：只在我的视图里算（本月概览 + 本机各项计数）。
            val me = if (ui.view == ExView.Me) {
                val st = ExpressiveMapping.stats(
                    overview = vm.listenOverview(),
                    summary = vm.listeningSummary(),
                    progressCount = vm.progress.size,
                    showOf = { vm.show(it) },
                )
                ExpressiveMapping.me(
                    stats = st,
                    inboxUnread = cachedUnreadCount,
                    queueCount = vm.queueIds.count { mediaHomeAvailable || !isMediaId(it) },
                    historyCount = vm.listenHistory().count { mediaHomeAvailable || !isMediaId(it.episodeId) },
                    downloadCount = vm.downloadedIds.size,
                    favoriteCount = if (mediaHomeAvailable) favorites.size else cachedFavoriteEpisodes.size,
                    excerptCount = vm.excerpts.size,
                    bookmarkCount = vm.bookmarks.size,
                    noteCount = vm.notes.size,
                    statsEnabled = vm.moduleStats,
                )
            } else {
                null
            }
            // 视频播放页：只在视频视图里派生舞台状态（真实视频 / 无视频兜底 / 失败 / 缓冲 / 进度）与当前句前后 4 行字幕窗。
            val videoId = if (ui.view == ExView.Video) ui.videoId else null
            val video = if (videoId != null) {
                val ep = vm.episode(videoId)
                val show = ep?.let { vm.show(it.showId) }
                if (ep != null && show != null) {
                    val st = vm.playbackState
                    val videoActive = vm.isVideoActive(ep.id)
                    val isCurrent = st.currentMediaId == ep.id
                    val durMs = (if (isCurrent && st.durationMs > 0L) st.durationMs else ep.durationSec * 1000L)
                        .coerceAtLeast(1L)
                    val posMs = (if (videoActive) st.positionMs else vm.progressMs(ep)).coerceIn(0L, durMs)
                    val ts = vm.transcriptState
                    val lines = (ts as? TranscriptUiState.Ready)?.result?.lines.orEmpty().map { l ->
                        ExTranscriptLine(startSec = l.startSec, endSec = l.endSec, en = l.en, zh = l.zh)
                    }
                    ExpressiveMapping.video(
                        id = ep.id,
                        show = show,
                        title = ep.title,
                        showName = show.name,
                        dateLabel = ep.dateLabel,
                        durationSec = ep.durationSec,
                        hasVideo = ep.hasVideo,
                        hasAudio = ep.hasAudio,
                        downloaded = vm.isDownloaded(ep.id),
                        downloadFraction = vm.downloadFraction(ep.id),
                        videoActive = videoActive,
                        isPlaying = st.isPlaying && videoActive,
                        buffering = videoActive && st.isBuffering,
                        error = if (videoActive) st.error else null,
                        positionMs = posMs,
                        durationMs = durMs,
                        transcriptLoading = ts is TranscriptUiState.Idle || ts is TranscriptUiState.Loading,
                        transcriptError = (ts as? TranscriptUiState.Error)?.message,
                        transcriptReady = ts is TranscriptUiState.Ready,
                        lines = lines,
                        bilingual = vm.bilingual,
                        isCurrent = isCurrent,
                    )
                } else {
                    null
                }
            } else {
                null
            }
            // 实时识别：直播会话遇普通暂停（非播放、非缓冲、未结束、无错误、非空闲）时标「已暂停」。
            val playRaw = vm.playbackState
            val live = ExpressiveMapping.liveAsr(
                on = vm.liveOn,
                episodeId = vm.liveEpisodeId,
                stream = vm.liveStream,
                err = vm.liveErr,
                text = if (vm.liveErr) vm.liveText else vm.liveHeadline,
                lines = vm.liveVisibleLines,
                aheadSec = vm.liveAheadSec,
                progress = vm.liveProgress,
                playbackStalledPaused = !playRaw.isPlaying && !playRaw.isBuffering && !playRaw.ended &&
                    playRaw.error == null && !playRaw.idle,
                leadSecs = vm.advanceSecs,
                moduleOn = vm.moduleLiveAsr,
                tapped = vm.liveTapped,
            )
            // 学习卡片：只在卡片视图里派生（插件停用 / 无在播 / 文字稿三态 / 挑 4 句卡片）。
            val cards = if (ui.view == ExView.Cards) {
                val curEp = vm.currentEpisode()
                val ts = vm.transcriptState
                ExpressiveMapping.cards(
                    enabled = vm.pluginCardsEnabled,
                    ep = curEp,
                    show = curEp?.let { vm.show(it.showId) },
                    transcriptReady = ts is TranscriptUiState.Ready,
                    transcriptError = (ts as? TranscriptUiState.Error)?.message,
                    transcriptLines = (ts as? TranscriptUiState.Ready)?.result?.lines.orEmpty(),
                )
            } else {
                null
            }
            // 查词卡：只在查词浮层打开时派生（生词本已有条目 / 词形提示 / AI 释义可用性都实时读 VM）。
            val word = if (ui.sheet == ExSheet.Word) {
                ui.word?.let { t ->
                    val existing = vm.findVocab(t.word)
                    ExpressiveMapping.wordCard(
                        word = t.word,
                        episodeId = t.episodeId,
                        sentenceEn = t.sentenceEn,
                        sentenceZh = t.sentenceZh,
                        startSec = t.startSec,
                        existingKnown = existing?.known,
                        existingMeaning = existing?.meaning.orEmpty(),
                        hint = VocabStore.fallbackMeaning(t.word),
                        aiConfigured = vm.aiConfigured,
                        existingIgnored = existing?.ignored ?: false,
                    )
                }
            } else {
                null
            }
            // 单集分享面板：只在分享浮层打开时按目标单集与当前位置派生（链接 / 时间戳 / 时钟 / 标题）。
            val share = if (ui.sheet == ExSheet.Share) {
                ui.shareId?.let { id ->
                    val ep = vm.episode(id)
                    val show = ep?.let { vm.show(it.showId) }
                    if (ep == null || show == null) {
                        null
                    } else {
                        val pb = vm.playbackState
                        val posSec = if (pb.currentMediaId == ep.id) (pb.positionMs / 1000L).toInt() else 0
                        ExpressiveMapping.share(ep.id, show, ep, posSec)
                    }
                }
            } else {
                null
            }
            // 本地文件只在本地文件视图里读（录音期间 500ms 计时只在那一页触发重组）。
            val onLocal = ui.view == ExView.LocalFiles
            val localFiles = if (onLocal) ExpressiveMapping.localFiles(vm.localFiles, vm.localBatchRunning, vm.localActiveId) else emptyList()
            // 字幕页 · 精听四步：只在字幕视图且面板展开时派生（步骤 / 复述草稿 / 本集笔记数 / 盲听遮稿）。
            val intensive = if (ui.view == ExView.Transcript && !vm.intensiveCollapsed) {
                ExIntensive(
                    steps = Intensive.normalizeSteps(nowId?.let { vm.intensiveStepsFor(it) }),
                    note = vm.intensiveNote,
                    episodeNotes = if (nowId != null) vm.notes.count { it.episodeId == nowId } else 0,
                    blind = vm.intensiveBlind,
                )
            } else {
                null
            }
            // 复读循环：字幕页状态行读这一份（对应经典 vm.repeatLoop）。
            val repeat = vm.repeatLoop?.let { ExRepeat(it.startSec, it.endSec, it.left) }
            // 字幕页「更多」三个本集子浮层：只在对应浮层打开时复用单集正文面板数据。
            val readerPanels = if (
                ui.view == ExView.Transcript &&
                (ui.sheet == ExSheet.ReaderAsk || ui.sheet == ExSheet.ReaderAd || ui.sheet == ExSheet.ReaderAsr) &&
                rich != null
            ) {
                panelsFor(rich, rawLines)
            } else {
                null
            }
            // 年度榜单节目预览：订阅态 / 载入态实时从 VM 派生（订阅完成自动从「订阅节目」变成「查看节目」）。
            val yearPreview = ui.yearPreview?.let { pv ->
                val feed = pv.feedUrl
                val norm = if (feed.isEmpty()) "" else ExternalFeedMapper.normalizeUrl(feed) ?: feed
                val showId = if (feed.isNotEmpty()) {
                    vm.shows.firstOrNull { show ->
                        show.feedUrl.isNotEmpty() &&
                            (show.feedUrl.equals(feed, ignoreCase = true) ||
                                (ExternalFeedMapper.normalizeUrl(show.feedUrl) ?: show.feedUrl).equals(norm, ignoreCase = true)) &&
                            vm.isSubscribed(show.id)
                    }?.id
                } else {
                    null
                }
                val feedState = if (norm.isNotEmpty()) vm.externalFeedStates[norm] ?: vm.externalFeedStates[feed] else null
                pv.copy(
                    subscribedShowId = showId,
                    pending = showId == null && feed.isNotEmpty() && feedState?.loading == true,
                )
            }
            // 榜单节目预览：订阅态 / 载入态实时从 VM 派生（订阅完成自动从「订阅节目」变成「查看节目」）。
            val chartPreviewDetail = ui.chartPreviewDetail?.let { detail ->
                val entry = vm.chartEntries.firstOrNull { it.appleId == detail.appleId }
                val feed = detail.feedUrl.ifBlank { entry?.feed.orEmpty() }.trim()
                val norm = if (feed.isEmpty()) "" else ExternalFeedMapper.normalizeUrl(feed) ?: feed
                val showId = vm.shows.firstOrNull { show ->
                    vm.isSubscribed(show.id) && (
                        (feed.isNotEmpty() && show.feedUrl.isNotEmpty() &&
                            (show.feedUrl.equals(feed, ignoreCase = true) ||
                                (ExternalFeedMapper.normalizeUrl(show.feedUrl) ?: show.feedUrl).equals(norm, ignoreCase = true))) ||
                            (entry != null && entry.name.isNotBlank() && show.name.equals(entry.name, ignoreCase = true))
                        )
                }?.id
                val feedState = if (norm.isNotEmpty()) vm.externalFeedStates[norm] ?: vm.externalFeedStates[feed] else null
                detail.copy(
                    feedUrl = feed.ifEmpty { detail.feedUrl },
                    subscribedShowId = showId,
                    pending = showId == null && feed.isNotEmpty() && feedState?.loading == true,
                )
            }
            // 年度榜单「已订阅 / 订阅中」集合（仅发现/年度页需要时算，按规范化小写 feed 比对）。
            val yeOnFeeds: Set<String> = if (ui.view == ExView.YearEnd || ui.view == ExView.Discover) {
                buildSet {
                    vm.shows.forEach { show ->
                        if (show.feedUrl.isNotEmpty() && vm.isSubscribed(show.id)) {
                            add((ExternalFeedMapper.normalizeUrl(show.feedUrl) ?: show.feedUrl).lowercase())
                        }
                    }
                    vm.externalFeedStates.forEach { (url, st) ->
                        if (st.loading) add((ExternalFeedMapper.normalizeUrl(url) ?: url).lowercase())
                    }
                }
            } else {
                emptySet()
            }
            val searchingNow = ui.view == ExView.Search && searchQ.isNotEmpty()
            val transcriptHits = if (searchingNow && searchQ == transcriptSearchQuery) transcriptSearchHitsState else emptyList()
            val curEpForSpeed = nowId?.let { cachedById[it]?.episode ?: vm.episode(it) }
            val curShowSpeedOverride = curEpForSpeed?.let { vm.showPrefsOf(it.showId).speed }
            val displaySpeed = if (curEpForSpeed != null && curShowSpeedOverride != null) curShowSpeedOverride else vm.speed
            val showPrefsNow = if (ui.view == ExView.ShowDetail) ui.showId?.let { vm.showPrefsOf(it) } else null
            // 「音源」页只是音乐首页插件的别名；插件关闭时不投影音频源搜索状态，页面本身也不可达。
            val onAudio = mediaHomeAvailable && ui.view == ExView.AudioSources
            val audioPluginsNow = if (onAudio) vm.audioSourcePlugins else emptyList()
            val audioPluginNames = audioPluginsNow.associate { it.id to it.name }
            val audioCtrl = vm.audioSourcesController
            return ui.copy(
                yeOnFeeds = yeOnFeeds,
                yearEndArchive = ui.yearEndArchive,
                yeAllYears = ui.yeAllYears,
                yeYear = ui.yeYear,
                yeListId = ui.yeListId,
                yeSection = ui.yeSection,
                yeLanguage = ui.yeLanguage,
                yeSourceType = ui.yeSourceType,
                yearPreview = yearPreview,
                discoverChip = ui.discoverChip,
                discover = discover,
                allShows = allShows,
                libraryChip = ui.libraryChip,
                libraryQuery = ui.libraryQuery,
                library = library,
                calendar = calendar,
                libraryGrid = ui.libraryGrid,
                feedInput = ui.feedInput,
                feedRecommended = feedRecommended,
                chartOpen = ui.chartOpen,
                chartRegion = chartRegion,
                chartTab = chartTab,
                chartLoading = chartLoading,
                chartError = chartError,
                chartEntries = chartEntries,
                chartPreviewDetail = chartPreviewDetail,
                showId = if (ui.view == ExView.ShowDetail) ui.showId else null,
                showReturn = ui.showReturn,
                showTab = ui.showTab,
                showDetail = showDetail,
                episodeId = if (onEpisode) ui.episodeId else null,
                episodeReturn = ui.episodeReturn,
                episodeDetail = episodeDetail,
                episodePanels = episodePanels,
                trReturn = ui.trReturn,
                trSearchOpen = ui.trSearchOpen,
                trSearchQuery = ui.trSearchQuery,
                trSearchActive = trActive,
                trSearchHits = trHits,
                me = me,
                cards = cards,
                cardsReturn = ui.cardsReturn,
                videoId = videoId,
                videoReturn = ui.videoReturn,
                video = video,
                lineTarget = if (ui.view == ExView.Video || ui.view == ExView.Transcript) ui.lineTarget else null,
                trLookup = ui.trLookup,
                trWordMode = ExpressivePrefs.look.wordMode,
                word = word,
                shareId = ui.shareId,
                share = share,
                bilingual = vm.bilingual,
                readerFontSp = vm.readerFontSp,
                readerLead = vm.readerLead,
                readerParaDp = vm.readerParaDp,
                readerAutoScroll = vm.autoScroll,
                intensive = intensive,
                repeat = repeat,
                readerPanels = readerPanels,
                searchQuery = ui.searchQuery,
                searchScope = if (!mediaHomeAvailable && ui.searchScope.isMusicScope) ExSearchScope.All else ui.searchScope,
                searchRecent = recentSearches,
                searchShows = searchShows,
                searchEpisodeHits = searchEpisodeHits,
                searchStations = searchStations,
                searchOnline = ExSearchOnlineState(
                    query = vm.onlineQuery,
                    hits = searchOnlineHits,
                    loading = searchOnlineLoading,
                    error = searchOnlineError,
                ),
                searchMedia = ExSearchMediaState(
                    query = vm.mediaSearchQuery,
                    hits = searchMediaHits,
                    artists = searchMediaArtists,
                    albums = searchMediaAlbums,
                    loading = searchMediaLoading,
                    error = searchMediaError,
                    detail = searchMediaDetail,
                ),
                moduleNotes = vm.moduleNotes,
                cardsEnabled = vm.pluginCardsEnabled,
                live = live,
                sleepKey = vm.sleepKey,
                autoNext = vm.autoNext,
                gapless = vm.gapless,
                skipIntro = vm.skipIntro,
                seekBackSec = vm.seekBackSec,
                seekForwardSec = vm.seekForwardSec,
                moduleTranscript = vm.moduleTranscript,
                moduleStats = vm.moduleStats,
                moduleDiscover = vm.moduleDiscover,
                moduleVideo = vm.moduleVideo,
                moduleLocal = vm.moduleLocal,
                autoInbox = vm.autoInbox,
                inboxSubsOnly = vm.inboxSubsOnly,
                autoDownloadLatest = vm.autoDownloadLatest,
                refreshHours = vm.refreshHours,
                externalFeedCount = vm.externalFeedUrls.size,
                aiKeyInput = ui.aiKeyInput,
                aiConfigured = vm.aiConfigured,
                aiKeyMask = vm.aiKeyMask,
                aiModel = vm.aiModel,
                aiKeySaving = vm.aiKeySaving,
                aiTesting = vm.aiTesting,
                aiTestMessage = vm.aiTestMessage,
                transcriptCacheFiles = vm.transcriptCacheInfo.files,
                transcriptCacheBytes = vm.transcriptCacheInfo.bytes,
                coverCacheFiles = vm.coverCacheInfo.files,
                coverCacheBytes = vm.coverCacheInfo.bytes,
                moduleFloat = vm.moduleFloat,
                skipAds = vm.skipAds,
                skipLevelKey = vm.skipLevel.key,
                exportProgressCount = vm.progress.size,
                exportListenDays = vm.listenLog.days.size,
                exportNotesCount = vm.notes.size,
                exportBookmarksCount = vm.bookmarks.size,
                wipeConfirm = ui.wipeConfirm,
                autoBackup = vm.autoBackup,
                backupCount = vm.backupCount,
                lastBackupDate = vm.lastBackupDate,
                syncEnabled = vm.syncEnabled,
                syncBusy = vm.syncBusy,
                syncMessage = vm.syncMessage,
                lastSyncAt = vm.lastSyncAt,
                webDavConfigured = vm.webDavConfigured,
                webDavSaving = vm.webDavSaving,
                webDavHasPassword = vm.webDavHasPassword,
                webDavUrl = vm.webDavUrl,
                webDavUser = vm.webDavUser,
                webDavLabel = vm.webDavLabel,
                webDavExpanded = ui.webDavExpanded,
                webDavUrlInput = ui.webDavUrlInput,
                subscriptionsCount = vm.subscriptions.size,
                externalFeeds = vm.externalFeedUrls.map { url ->
                    val st = vm.externalFeedStates[url]
                    ExpressiveMapping.feedRow(
                        url = url,
                        showName = st?.showName.orEmpty(),
                        loading = st?.loading == true,
                        error = st?.error,
                        episodeCount = st?.episodeCount ?: 0,
                    )
                },
                settingsFeedInput = ui.settingsFeedInput,
                proxyMode = vm.proxyMode,
                proxyLabel = vm.proxyLabel,
                mirrorBase = vm.mirrorBase,
                mirrorInput = ui.mirrorInput,
                builtInShows = vm.shows.filterNot { it.external }.map { ExpressiveMapping.settingsShow(it, vm.isSubscribed(it.id)) },
                builtInShowsExpanded = ui.builtInShowsExpanded,
                installedPlugins = vm.installedPlugins.map { ExpressiveMapping.pluginRow(it) },
                appVersion = BuildConfig.VERSION_NAME,
                licensesExpanded = ui.licensesExpanded,
                asrModelReady = vm.asrModelReady,
                asrModelDownloading = !vm.asrModelReady && vm.asrModelFraction != null,
                asrModelStage = vm.asrModelStage.ifBlank { "正在下载模型" },
                asrModelFraction = if (vm.asrModelReady) 0f else (vm.asrModelFraction ?: 0f).coerceIn(0f, 1f),
                asrModelSizeLabel = if (vm.asrModelReady) formatBytes(vm.asrModelSize) else "",
                asrModelError = vm.asrModelError?.takeIf { it.isNotBlank() },
                asrModelDeleting = vm.asrModelDeleting,
                webDavUserInput = ui.webDavUserInput,
                webDavPassInput = ui.webDavPassInput,
                downloads = downloads,
                downloadTotalBytes = downloadTotalBytes,
                downloadCount = downloadCount,
                downloadTranscript = downloadTranscript,
                wifiOnlyDownload = wifiOnlyDownload,
                downloadCurrentEnabled = downloadCurrentEnabled,
                favorites = favoriteEpisodes,
                localFiles = localFiles,
                localSheet = ui.localSheet,
                localLinkInput = ui.localLinkInput,
                localLinkImporting = onLocal && vm.localLinkImporting,
                localLinkError = if (onLocal) vm.localLinkError else null,
                localBatchRunning = onLocal && vm.localBatchRunning,
                localBatchFraction = if (onLocal) vm.localBatchFraction else null,
                localBatchStage = if (onLocal) vm.localBatchStage else "",
                localRecording = onLocal && vm.localRecording,
                localRecordSaving = onLocal && vm.localRecordSaving,
                localRecordElapsedMs = if (onLocal) vm.localRecordElapsedMs else 0L,
                localRecordLiveActive = onLocal && vm.localRecordLiveActive,
                localRecordLiveText = if (onLocal) vm.localRecordLiveText else "",
                noteTab = ui.noteTab,
                excerpts = excerpts,
                excerptMax = Excerpts.EXCERPT_MAX,
                bookmarks = bookmarks,
                notes = notes,
                vocab = vocab,
                trChaptersLoading = trChaptersLoading,
                statsEnabled = vm.moduleStats,
                stats = stats,
                statsDay = statsDay,
                statsDayDetail = statsDayDetail,
                history = history,
                inboxUnread = cachedUnreadCount,
                inbox = inbox,
                inboxAuto = ui.view == ExView.Inbox && vm.autoInbox,
                radioStations = radioStations,
                radioCustomStations = radioCustomStations,
                radioFavoriteStations = radioFavoriteStations,
                radioOnAirIndex = radioOnAirIndex,
                radioCatalogReleased = ui.view == ExView.Radio && vm.radioCatalogReleased,
                radioLoading = ui.view == ExView.Radio && vm.radioLoading &&
                    radioCat != ExRadioCat.Favorites.key && radioCat != ExRadioCat.Mine.key,
                radioError = if (ui.view == ExView.Radio &&
                    radioCat != ExRadioCat.Favorites.key && radioCat != ExRadioCat.Mine.key
                ) vm.radioError else null,
                radioOnAir = radioOnAir,
                radioNowLine = radioNowLine,
                radioLiveId = radioLiveId,
                radioDetail = radioDetail,
                radioDetailId = ui.radioDetailId,
                stationAddName = ui.stationAddName,
                stationAddUrl = ui.stationAddUrl,
                radioPlayer = radioPlayer,
                radioLyrics = radioLyrics,
                playerReturn = ui.playerReturn,
                appearance = look.appearance,
                playerStyle = look.playerStyle,
                trLang = look.trLang,
                motion = look.motion,
                matter = look.matter,
                dynamicColor = look.dynamicColor,
                glass = vm.glassQualityMode != GlassQuality.OFF,
                glassStrength = look.glassStrength,
                episodes = episodes,
                libraryEpisodes = cachedLibraryEpisodes,
                queue = queue,
                nowPlayingId = nowId,
                positionMs = if (hasMedia) pb.positionMs else savedMs,
                isPlaying = playing,
                speed = displaySpeed,
                sleepLabel = ExpressiveMapping.sleepLabelFromKey(vm.sleepKey),
                extras = ExUiExtras(
                    lyricStyle = look.lyricStyle,
                    audioQuery = ui.extras.audioQuery,
                    audioPluginFilter = ui.extras.audioPluginFilter,
                    audioMediaFilter = ui.extras.audioMediaFilter,
                    audioPlugins = audioPluginsNow.map { p -> ExAudioPlugin(p.id, p.name, p.audioSource?.media.orEmpty()) },
                    audioLoading = onAudio && audioCtrl.loading,
                    audioSearched = onAudio && audioCtrl.searched,
                    audioError = if (onAudio) audioCtrl.error else null,
                    audioWorks = if (!onAudio) emptyList() else audioCtrl.works.map { w ->
                        exAudioWork(w, audioPluginNames[w.pluginId] ?: w.pluginId)
                    },
                    audioDetail = if (!onAudio) null else audioCtrl.detailWork?.let { w ->
                        exAudioWork(w, audioPluginNames[w.pluginId] ?: w.pluginId)
                    },
                    audioDetailTracks = if (!onAudio) emptyList() else audioCtrl.detailTracks.map(::exAudioTrack),
                    audioDetailLoading = onAudio && audioCtrl.detailLoading,
                    audioDetailError = if (onAudio) audioCtrl.detailError else null,
                    mediaHomeAvailable = mediaHomeAvailable,
                    mediaHome = if (mediaHomeAvailable) mediaCtrl else null,
                    mediaPlayMode = if (mediaHomeAvailable) mediaPlayMode else null,
                    radioCountryCode = ui.extras.radioCountryCode,
                    radioLanguage = ui.extras.radioLanguage,
                    radioCountryFacets = radioCountryFacets,
                    radioLanguageFacets = radioLanguageFacets,
                    yeSubject = ui.yeSubject,
                    playStarting = !playing && pb.error == null && !pb.ended &&
                        (pendingStart || (pb.connected && pb.isBuffering)),
                    vocabReviewWord = ui.vocabReviewWord,
                    sleepRemainingMin = vm.sleepRemainingMs?.let { ((it + 59_999L) / 60_000L).toInt().coerceAtLeast(1) },
                    sleepFade = vm.sleepFade,
                    skipSilence = vm.skipSilence,
                    loudnessBoost = vm.loudnessBoost,
                    speedPerShow = curShowSpeedOverride != null,
                    queueUndo = vm.queueUndoAvailable,
                    inboxUndo = ui.view == ExView.Inbox && vm.inboxUndoAvailable,
                    downloadAutoDelete = vm.downloadAutoDelete,
                    downloadKeepLatest = vm.downloadKeepLatest,
                    downloadChargingOnly = vm.downloadChargingOnly,
                    queueAutoDownload = vm.queueAutoDownload,
                    newEpisodeNotify = vm.newEpisodeNotify,
                    aiProvider = vm.aiProvider,
                    aiProviderLabel = vm.aiProviderLabel,
                    aiBaseUrl = vm.aiBaseUrl,
                    aiModels = vm.aiModels,
                    aiKeyOptional = vm.aiKeyOptional,
                    aiEditableBaseUrl = vm.aiEditableBaseUrl,
                    aiCustomModel = vm.aiCustomModel,
                    downloadsGroups = downloadsGroups,
                    showQuery = ui.showQuery,
                    showPinned = showPrefsNow?.pinned == true,
                    showSpeedOverride = showPrefsNow?.speed,
                    showAutoDownload = showPrefsNow?.autoDownload == true,
                    showNotifyNew = showPrefsNow?.notifyNew != false,
                    showQueueFirst = showPrefsNow?.queueFirst == true,
                    searchTranscriptHits = transcriptHits,
                    searchTranscriptLoading = searchingNow && (searchQ != transcriptSearchQuery || transcriptSearchLoadingState),
                    lineShare = if (ui.sheet == ExSheet.ShareLine) ui.lineShare else null,
                    homeModules = vm.homeModuleOrder,
                    homeHidden = vm.homeModuleHidden,
                    homeStyles = vm.homeModuleStyles,
                    dockOrder = vm.dockOrder,
                    dockHidden = vm.dockHidden,
                    dockSearchVisible = vm.dockSearchVisible,
                    customThemes = ThemeStore.state.themes.map { ExCustomTheme(it.id, it.name, it.author, it.hasAssets, it.readonly) },
                    activeCustomThemeId = ThemeStore.state.activeId,
                    activeCustomThemeJson = ThemeStore.activeTheme()?.themeJson,
                    activeCustomThemeAssetsDir = ThemeStore.state.activeId?.let { ThemeStore.assetDir(app, it).absolutePath },
                    customThemeError = ThemeStore.lastError,
                    moduleAodLyrics = vm.moduleAodLyrics,
                    appUpdate = exAppUpdateUi(vm.appUpdateUi),
                ),
                liked = nowId != null && nowId in favorites,
                inQueue = nowId != null && nowId in vm.queueIds,
                dateLabel = dateLabel,
                transcriptLoading = if (mediaNow) {
                    mediaCtrl.lyricsLoading
                } else {
                    nowId != null &&
                        (ui.view == ExView.Transcript || ui.view == ExView.Player) &&
                        vm.moduleTranscript && trError == null && !trReady
                },
                transcriptError = if (mediaNow) mediaCtrl.lyricsError else trError,
            )
        }

    /** 是否还有主题内的层级可退（浮层 / 非首页 / 专注模式）；false 时交给系统处理返回键。 */
    val canGoBack: Boolean
        get() {
            val s = state
            return s.sheet != ExSheet.None || s.view != ExView.Home || s.trFocus
        }

    /** 打开榜单节目预览并异步加载 RSS 频道简介 / 最近单集；[keepChartOpen] 为榜单浮层内行点击（保留榜单）。 */
    private fun openChartPreview(appleId: String, keepChartOpen: Boolean) {
        val entry = vm.chartEntries.firstOrNull { it.appleId == appleId }
        val feed = entry?.feed.orEmpty().trim()
        ui = ui.copy(
            view = ExView.Discover,
            sheet = ExSheet.None,
            dockMenu = null,
            chartOpen = if (keepChartOpen) ui.chartOpen else false,
            chartPreviewId = appleId,
            chartPreviewDetail = ExChartPreviewDetail(
                appleId = appleId,
                feedUrl = feed,
                loading = true,
                description = ui.chartPreviewDetail
                    ?.takeIf { it.appleId == appleId && !it.loading && it.error == null }
                    ?.description.orEmpty(),
                episodes = ui.chartPreviewDetail
                    ?.takeIf { it.appleId == appleId && !it.loading && it.error == null }
                    ?.episodes.orEmpty(),
            ),
        )
        vm.previewChartFeed(appleId, feed) { resolved, result ->
            val detail = ui.chartPreviewDetail
            if (detail == null || ui.view != ExView.Discover || ui.chartPreviewId != appleId || detail.appleId != appleId) {
                return@previewChartFeed
            }
            val loaded = result.getOrNull()
            val errorText = if (result.isSuccess) {
                null
            } else {
                val message = result.exceptionOrNull()?.message.orEmpty()
                if (message.startsWith("未找到")) message else "详情加载失败"
            }
            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            ui = ui.copy(
                chartPreviewDetail = detail.copy(
                    feedUrl = resolved.ifBlank { detail.feedUrl },
                    loading = false,
                    description = loaded?.description?.trim().orEmpty(),
                    episodes = loaded?.items.orEmpty().take(4).map { item ->
                        ExChartEpisode(
                            title = item.title.ifBlank { "未名集" },
                            date = item.pubDateMillis?.let { ms -> dateFormat.format(Date(ms)) }.orEmpty(),
                            seconds = item.durationSec.coerceAtLeast(0),
                        )
                    },
                    error = errorText,
                ),
            )
        }
    }

    private fun closeChartPreview() {
        vm.cancelChartPreview()
        ui = ui.copy(chartPreviewId = null, chartPreviewDetail = null)
    }

    /** 意图唯一入口：全部转成对 VM 既有方法的调用或主题偏好 / 界面状态更新。 */
    /** 通知 / 快捷方式 / 小组件直达：收件箱 / 搜索 / 下载 / 播客库 / 播放页。 */
    fun handleDeepLink(target: String) {
        when (target) {
            "inbox" -> { subReturn = ui.view; ui = ui.copy(view = ExView.Inbox, sheet = ExSheet.None) }
            "downloads" -> { subReturn = ui.view; ui = ui.copy(view = ExView.Downloads, sheet = ExSheet.None) }
            "library" -> { subReturn = ui.view; ui = ui.copy(view = ExView.Library, sheet = ExSheet.None) }
            "search" -> send(ExIntent.OpenSearch)
            "player" -> if (vm.currentEpisode() != null) {
                ui = ui.copy(view = ExView.Player, sheet = ExSheet.None)
            }
        }
    }

    fun send(intent: ExIntent) {
        if (handleThemeIntent(intent)) return
        if (handleRadioFilterIntent(intent)) return
        if (handleAudioIntent(intent)) return
        when (intent) {
            ExIntent.OpenAudioSources, ExIntent.OpenMedia, is ExIntent.SetAudioQuery,
            is ExIntent.SetAudioPluginFilter, is ExIntent.SetAudioMediaFilter, ExIntent.SearchAudioSources,
            is ExIntent.OpenAudioWork, ExIntent.CloseAudioDetail, is ExIntent.PlayAudioTrack -> Unit
            ExIntent.TogglePlay -> {
                val s = state
                // 起播等待 / 缓冲期间再点一次：立即取消 / 暂停，不等播放器真正进入播放态。
                if (playPending || s.playStarting) {
                    clearPlayPending()
                    vm.pausePlayback()
                    return
                }
                val pbNow = vm.playbackState
                val playingNow = pbNow.connected && pbNow.isPlaying && !pbNow.ended
                val nowPlaying = s.nowPlaying
                if (vm.playbackState.currentMediaId == null || nowPlaying == null) {
                    // 播放器空着，或正被电台等非单集媒体占用：把首页 Hero 当"当前集"起播
                    // （与既有 togglePlay 无当前集时的语义对齐，避免往暂停电台上按播放）
                    val hero = s.hero ?: return
                    if (hero.episode.hasAudio) {
                        startPlayPending()
                        vm.playEpisode(hero.episode)
                    }
                } else {
                    if (!playingNow && nowPlaying.episode.hasAudio) startPlayPending()
                    vm.togglePlay()
                }
            }
            ExIntent.ToggleShuffle -> ui = ui.copy(extras = ui.extras.copy(shuffle = !ui.extras.shuffle))
            is ExIntent.Seek -> vm.seekTo(intent.positionMs)
            is ExIntent.SkipBy -> vm.seekBy(intent.seconds * 1000L)
            ExIntent.PrevEpisode -> skipEpisode(-1)
            ExIntent.NextEpisode -> skipEpisode(1)
            ExIntent.CycleMediaMode -> if (vm.mediaHomeController.available) vm.mediaHomeController.cyclePlayMode()
            ExIntent.OpenMediaAccount -> if (vm.mediaHomeController.available) ui = ui.copy(sheet = ExSheet.MediaAccount)
            is ExIntent.PlayEpisode -> openEpisode(intent)
            ExIntent.ToggleLiked -> state.nowPlayingId?.let { vm.toggleFavorite(it) }
            ExIntent.CycleSpeed -> vm.cycleSpeedForCurrent()
            ExIntent.ToggleSleepTimer -> vm.setSleep(ExpressiveMapping.nextSleepKey(vm.sleepKey))
            ExIntent.ToggleDownload -> {
                val ep = state.nowPlaying ?: return
                if (ep.isDownloaded) vm.deleteDownload(ep.id) else vm.startDownload(ep.episode)
            }
            // 播放队列：和主设置手动队列（NotesController）同一份，加入/移出/清空都走既有方法（自带 toast 反馈）
            ExIntent.ToggleQueue -> {
                val ep = state.nowPlaying ?: return
                if (vm.isInQueue(ep.id)) vm.removeFromQueue(ep.id) else vm.addToQueue(ep.episode)
            }
            is ExIntent.RemoveFromQueue -> vm.removeFromQueue(intent.id)
            is ExIntent.MoveQueue -> vm.moveQueue(intent.from, intent.to)
            ExIntent.ClearQueue -> {
                vm.clearQueue()
                uiHandler.postDelayed({
                    if (vm.queueUndoAvailable) vm.consumeQueueUndo()
                }, 7000L)
            }
            is ExIntent.SetFilter -> ui = ui.copy(homeFilter = intent.filter)
            is ExIntent.SetSearchQuery -> ui = ui.copy(searchQuery = intent.query)
            // 已从「全部功能」移出底栏（入口保留在「我的」页）；发现页直接进入。
            ExIntent.OpenSearch -> {
                vm.closeMediaDetail()
                if (ui.view == ExView.Search) {
                    // 已在搜索页：不清关键词 / 范围，只请求重新聚焦输入框。
                    ui = ui.copy(searchFocusTick = ui.searchFocusTick + 1)
                } else {
                    // 打开搜索与经典 SearchOverlay 同口径：每次进入都是空关键词 + 「全部」范围。
                    subReturn = ui.view
                    ui = ui.copy(
                        view = ExView.Search,
                        sheet = ExSheet.None,
                        searchQuery = "",
                        searchScope = ExSearchScope.All,
                        searchFocusTick = ui.searchFocusTick + 1,
                    )
                }
            }
            is ExIntent.SearchScope -> {
                if (intent.scope.isMusicScope && !vm.mediaHomeController.available) {
                    ui = ui.copy(searchScope = ExSearchScope.All)
                } else {
                    ui = ui.copy(searchScope = intent.scope)
                }
            }
            // 提交搜索（点「搜索」/ 键盘搜索键 / 点最近搜索词）：记录最近搜索 + 立即发起在线目录检索。
            is ExIntent.SubmitSearch -> {
                val q = intent.query.trim()
                if (q.isNotEmpty()) {
                    vm.recordSearch(q)
                    vm.loadRadio("all")
                    vm.searchOnline(q)
                    if (vm.mediaHomeController.available) vm.searchMedia(q)
                    ui = ui.copy(searchQuery = q, searchScope = ExSearchScope.All)
                }
            }
            is ExIntent.DeleteRecentSearch -> vm.removeRecentSearch(intent.term)
            // 输入停顿后的在线检索（防抖在界面层）：先确保 38k 电台目录已加载，再拉在线目录。
            is ExIntent.SearchOnline -> {
                val q = intent.query.trim()
                if (q.isNotEmpty()) {
                    vm.loadRadio("all")
                    vm.searchOnline(q)
                }
            }
            is ExIntent.SearchMedia -> {
                val q = intent.query.trim()
                if (q.isNotEmpty() && vm.mediaHomeController.available) vm.searchMedia(q)
            }
            is ExIntent.PlayMediaSearchHit -> if (vm.mediaHomeController.available) vm.playMediaSearchHit(intent.key)
            is ExIntent.OpenMediaArtist -> if (vm.mediaHomeController.available) vm.openMusicArtist(
                intent.provider,
                intent.id,
                intent.name,
                intent.coverUrl,
                intent.subtitle,
            )
            is ExIntent.OpenMediaAlbum -> if (vm.mediaHomeController.available) vm.openMusicAlbum(
                intent.provider,
                intent.id,
                intent.name,
                intent.coverUrl,
                intent.subtitle,
            )
            ExIntent.CloseMediaDetail -> vm.closeMediaDetail()
            is ExIntent.PlayMediaDetailTrack -> vm.playMediaDetailTrack(intent.key)
            is ExIntent.SubscribeOnline -> {
                val q = ui.searchQuery.trim()
                val hit = vm.onlineHits.firstOrNull { it.feedUrl == intent.feedUrl && vm.onlineQuery.equals(q, ignoreCase = true) }
                    ?: vm.onlineHits.firstOrNull { it.feedUrl == intent.feedUrl }
                if (hit != null && !vm.isOnlineHitSubscribed(hit) && vm.onlineSubscribingKey != hit.feedUrl) {
                    vm.subscribeOnlineHit(hit)
                }
            }
            ExIntent.OpenInbox -> {
                subReturn = ui.view
                ui = ui.copy(view = ExView.Inbox, sheet = ExSheet.None)
            }
            is ExIntent.OpenInboxItem -> {
                // 与经典收件箱一致：点开即标已读，再走既有起播编排
                vm.markInboxRead(intent.id)
                openEpisode(ExIntent.PlayEpisode(intent.id, openPlayer = true))
            }
            is ExIntent.ToggleInboxRead -> {
                if (intent.id in vm.inboxReadIds) vm.markInboxUnread(intent.id) else vm.markInboxRead(intent.id)
            }
            is ExIntent.RemoveInboxItem -> {
                vm.removeFromInbox(intent.id)
                uiHandler.postDelayed({
                    if (vm.inboxUndoAvailable) vm.consumeInboxUndo()
                }, 7000L)
            }
            ExIntent.OpenHistory -> {
                subReturn = ui.view
                ui = ui.copy(view = ExView.History, sheet = ExSheet.None)
            }
            // 统计模块关闭时与经典入口同口径：不打开（首页也不摆入口）
            ExIntent.OpenStats -> if (vm.moduleStats) {
                subReturn = ui.view
                ui = ui.copy(view = ExView.Stats, sheet = ExSheet.None, statsDay = -1, statsDate = "")
            }
            is ExIntent.SelectStatDay -> {
                ui = if (ui.statsDay == intent.index) {
                    ui.copy(statsDay = -1, statsDate = "")
                } else {
                    ui.copy(statsDay = intent.index, statsDate = intent.date)
                }
            }
            ExIntent.OpenNotes -> if (vm.moduleNotes) {
                subReturn = ui.view
                ui = ui.copy(view = ExView.Notes, sheet = ExSheet.None)
            } else {
                vm.toast("笔记与书签模块已关闭，可在设置 → 模块开关重新开启")
            }
            ExIntent.OpenMe -> {
                subReturn = ui.view
                ui = ui.copy(view = ExView.Me, sheet = ExSheet.None)
            }
            // ---- 视频播放 ----
            is ExIntent.OpenVideo -> openVideo(intent.id)
            ExIntent.VideoToggle -> vm.episode(ui.videoId ?: return)?.let { ep -> vm.toggleVideo(ep) }
            ExIntent.VideoRetry -> vm.episode(ui.videoId ?: return)?.let { ep -> vm.playVideo(ep) }
            is ExIntent.VideoPlayFromStart -> vm.episode(intent.id)?.let { ep -> vm.playVideo(ep, fromBeginning = true) }
            is ExIntent.OpenPlayerFromVideo -> {
                val ep = vm.episode(intent.id) ?: return
                if (vm.playbackState.currentMediaId == ep.id) vm.openPlayer() else vm.playAndOpenPlayer(ep)
                ui = ui.copy(view = ExView.Player, sheet = ExSheet.None, videoId = null, lineTarget = null)
            }
            ExIntent.OpenReaderStyle -> ui = ui.copy(sheet = ExSheet.Reader)
            is ExIntent.SetReaderFont -> vm.applyReaderFont(intent.sp)
            is ExIntent.SetReaderLead -> vm.applyReaderLead(intent.multiplier)
            is ExIntent.SetReaderPara -> vm.applyReaderPara(intent.dp)
            is ExIntent.SetBilingual -> {
                vm.applyBilingual(intent.value)
                // 关掉双语后文字稿只能看英文，顶栏语言段控回到 EN，避免停在「简中」却什么都不显示。
                if (!intent.value) ExpressivePrefs.setTrLang(app, ExTrLang.En)
            }
            ExIntent.ToggleReaderAutoScroll -> vm.applyAutoScroll(!vm.autoScroll)
            is ExIntent.ReloadVideoTranscript -> vm.loadTranscript(intent.id, force = true)
            is ExIntent.VideoLineClick -> {
                val ep = vm.episode(intent.id) ?: return
                if (!ep.hasAudio) {
                    vm.toast("该集没有可播放的音频或视频地址")
                } else {
                    vm.playAndSeek(ep, (intent.startSec * 1000.0).toLong())
                }
            }
            is ExIntent.VideoLineLongPress -> {
                val ep = vm.episode(ui.videoId ?: return) ?: return
                val line = state.video?.lines?.firstOrNull { it.index == intent.index } ?: return
                ui = ui.copy(
                    sheet = ExSheet.Line,
                    lineTarget = ExLineTarget(
                        episodeId = ep.id,
                        index = line.index,
                        en = line.en,
                        zh = line.zh.orEmpty(),
                        startSec = line.startSec,
                        bookmarked = vm.isLineBookmarked(ep.id, line.startSec),
                    ),
                )
            }
            ExIntent.LineCopy -> {
                ui = ui.copy(sheet = ExSheet.None, lineTarget = null)
                vm.toast("已复制这一句")
            }
            ExIntent.LineNote -> {
                val t = ui.lineTarget
                val ep = t?.let { vm.episode(it.episodeId) }
                if (t != null && ep != null) vm.addLineNote(ep, t.en, t.zh) else vm.toast("找不到这一集")
                ui = ui.copy(sheet = ExSheet.None, lineTarget = null)
            }
            ExIntent.LineBookmarkToggle -> {
                val t = ui.lineTarget
                val ep = t?.let { vm.episode(it.episodeId) }
                if (t == null || ep == null) {
                    vm.toast("找不到这一集")
                } else if (t.bookmarked) {
                    vm.removeLineBookmark(t.episodeId, t.startSec)
                } else {
                    vm.addLineBookmark(ep, t.en, t.zh, t.startSec)
                }
                ui = ui.copy(sheet = ExSheet.None, lineTarget = null)
            }
            is ExIntent.LineJump -> {
                val t = ui.lineTarget
                val ep = t?.let { vm.episode(it.episodeId) }
                if (t == null || ep == null) {
                    vm.toast("找不到这一集")
                } else if (!ep.hasAudio) {
                    vm.toast("该集没有可播放的音频或视频地址")
                } else {
                    val ms = (t.startSec.coerceAtLeast(0.0) * 1000.0).toLong()
                    val st = vm.playbackState
                    val sameEp = st.currentMediaId == ep.id && !st.ended
                    if (sameEp) {
                        vm.seekTo(ms)
                        if (intent.play && !st.isPlaying) vm.togglePlay()
                    } else {
                        vm.playAndSeek(ep, ms)
                    }
                }
                ui = ui.copy(sheet = ExSheet.None, lineTarget = null)
            }
            is ExIntent.OpenNotesAt -> if (vm.moduleNotes) {
                subReturn = ui.view
                ui = ui.copy(view = ExView.Notes, sheet = ExSheet.None, noteTab = intent.tab)
            } else {
                vm.toast("笔记与书签模块已关闭，可在设置 → 模块开关重新开启")
            }
            ExIntent.OpenFavorites -> {
                subReturn = ui.view
                ui = ui.copy(view = ExView.Favorites, sheet = ExSheet.None)
            }
            // 取消收藏走 VM 既有 toggleFavorite（自带「已取消收藏」toast 与落盘）
            is ExIntent.Unfavorite -> vm.toggleFavorite(intent.id)
            ExIntent.OpenDownloads -> {
                subReturn = ui.view
                ui = ui.copy(view = ExView.Downloads, sheet = ExSheet.None)
            }
            ExIntent.DownloadCurrent -> {
                val cur = vm.currentEpisode()
                if (cur == null || !cur.hasAudio) vm.toast("先选一集正在播放的单集") else vm.startDownload(cur)
            }
            is ExIntent.SetDownloadTranscript -> vm.applyDownloadTranscript(intent.on)
            is ExIntent.SetWifiOnlyDownload -> vm.applyWifiOnlyDownload(intent.on)
            is ExIntent.OpenDownload -> {
                if (intent.id in vm.downloadedIds) {
                    openEpisode(ExIntent.PlayEpisode(intent.id, openPlayer = true))
                } else {
                    vm.toast("正在下载中，完成后可打开单集")
                }
            }
            is ExIntent.RemoveDownload -> if (vm.downloadProgress.containsKey(intent.id)) {
                vm.cancelDownload(intent.id)
            } else {
                vm.deleteDownload(intent.id)
            }
            ExIntent.ClearDownloads -> vm.clearDownloads()
            // ---- 发现 ----
            ExIntent.OpenDiscover -> openDiscover()
            ExIntent.OpenAllShows -> ui = ui.copy(view = ExView.AllShows, sheet = ExSheet.None, chartOpen = false, chartPreviewId = null, chartPreviewDetail = null, allShows = emptyList())
            // ---- 我的播客（订阅节目库）：进入时回到「全部」芯片与空搜索词 ----
            ExIntent.OpenLibrary -> {
                subReturn = ui.view
                ui = ui.copy(
                    view = ExView.Library, sheet = ExSheet.None,
                    libraryChip = ExLibChip.All, libraryQuery = "", library = emptyList(),
                )
            }
            // ---- 更新日历（订阅节目的发布记录 + 平均间隔预测下集）：进入回到今天所在月（默认不展开任何一天）----
            ExIntent.OpenCalendar -> {
                subReturn = ui.view
                ui = ui.copy(
                    view = ExView.Calendar, sheet = ExSheet.None, dockMenu = null,
                    calendarMonth = -1, calendarDayMs = -1L,
                )
            }
            // 翻月后清掉选中日（整个日历收起，等用户点某一天）
            is ExIntent.SetCalendarMonth -> if (ui.view == ExView.Calendar) {
                ui = ui.copy(calendarMonth = intent.month, calendarDayMs = -1L)
            }
            is ExIntent.SelectCalendarDay -> if (ui.view == ExView.Calendar) ui = ui.copy(calendarDayMs = intent.dayMs)
            // 回到今天所在月并直接展开今天；今天日期尚未算出时退回未选日
            ExIntent.CalendarToday -> if (ui.view == ExView.Calendar) {
                val today = ui.calendar.todayMs
                ui = ui.copy(calendarMonth = -1, calendarDayMs = if (today > 0L) today else -1L)
            }
            // 日历「显示节目」浮层：勾选哪些已订阅节目进入日历（选择持久化在 VM 偏好里）
            ExIntent.OpenCalendarFilter -> if (ui.view == ExView.Calendar) {
                ui = ui.copy(sheet = ExSheet.CalendarShows)
            }
            is ExIntent.ToggleCalendarShow -> if (ui.view == ExView.Calendar) {
                vm.toggleCalendarShow(intent.id)
            }
            is ExIntent.SetAllCalendarShows -> if (ui.view == ExView.Calendar) {
                vm.setCalendarShowsShown(vm.subscriptions, intent.shown)
            }
            is ExIntent.SetLibraryChip -> if (ui.view == ExView.Library) ui = ui.copy(libraryChip = intent.chip)
            is ExIntent.SetLibraryQuery -> if (ui.view == ExView.Library) ui = ui.copy(libraryQuery = intent.query)
            ExIntent.ToggleLibraryView -> if (ui.view == ExView.Library) ui = ui.copy(libraryGrid = !ui.libraryGrid)
            // ---- 添加订阅（RSS 地址 / 节目链接）----
            ExIntent.OpenAddFeed -> ui = ui.copy(sheet = ExSheet.AddFeed, feedInput = "")
            is ExIntent.SetFeedInput -> ui = ui.copy(feedInput = intent.query)
            is ExIntent.AddFeed -> {
                // 成功即收起浮层（toast「已添加外部 RSS」由 VM 发）；失败保留输入与浮层，toast 由 VM 说明原因。
                if (vm.addExternalFeed(intent.url)) ui = ui.copy(sheet = ExSheet.None, feedInput = "")
            }
            ExIntent.ImportOpml -> {
                ui = ui.copy(sheet = ExSheet.None, feedInput = "")
                opmlTicket += 1
            }
            is ExIntent.SetDiscoverChip -> ui = ui.copy(discoverChip = intent.chip)
            ExIntent.OpenChart -> openChart()
            is ExIntent.OpenChartEntry -> {
                // 发现页封面卡：只弹节目预览（不连带叠出排行榜列表），预览按需加载简介与最近单集。
                openChartPreview(intent.appleId, keepChartOpen = false)
                if (!vm.chartLoading && vm.chartEntries.isEmpty() && vm.chartError == null) vm.loadChart()
            }
            is ExIntent.OpenChartPreview -> openChartPreview(intent.appleId, keepChartOpen = true)
            ExIntent.CloseChartPreview -> closeChartPreview()
            ExIntent.CloseChart -> {
                vm.cancelChartPreview()
                ui = ui.copy(chartOpen = false, chartPreviewId = null, chartPreviewDetail = null)
            }
            is ExIntent.SelectChartRegion -> vm.selectChartRegion(intent.region)
            is ExIntent.SelectChartTab -> vm.selectChartTab(intent.tab)
            ExIntent.RefreshChart -> vm.loadChart(force = true)
            is ExIntent.SubscribeChart -> vm.chartEntries.firstOrNull { it.appleId == intent.appleId }?.let { vm.subscribeChartEntry(it) }
            is ExIntent.OpenChartLink -> {
                val link = vm.chartEntries.firstOrNull { it.appleId == intent.appleId }?.link?.takeIf { it.isNotBlank() } ?: return
                runCatching {
                    app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            // ---- 年度榜单档案（发现页入口 → ExView.YearEnd）----
            ExIntent.OpenYearEnd -> openYearEnd()
            ExIntent.SelectYearEndAll -> ui = ui.copy(
                yeAllYears = true, yeYear = 0, yeListId = "", yeSection = 0,
            )
            is ExIntent.SelectYearEndYear -> ui = ui.copy(
                yeAllYears = false, yeYear = intent.year, yeListId = "", yeSection = 0,
            )
            is ExIntent.SelectYearEndList -> {
                val list = ui.yearEndArchive?.lists?.firstOrNull { it.id == intent.id } ?: return
                ui = ui.copy(
                    yeAllYears = false, yeYear = list.year, yeListId = list.id, yeSection = 0,
                )
            }
            is ExIntent.SelectYearEndSection -> ui = ui.copy(
                yeSection = intent.index.coerceAtLeast(0),
            )
            is ExIntent.SetYearEndLanguage -> {
                val archive = ui.yearEndArchive
                val cur = archive?.lists?.firstOrNull { it.id == ui.yeListId }
                val years = archive?.years().orEmpty()
                val effYear = if (ui.yeYear != 0 && ui.yeYear in years) ui.yeYear else years.firstOrNull() ?: 0
                val keep = cur != null &&
                    (intent.language.isEmpty() || cur.language == intent.language) &&
                    (ui.yeSourceType.isEmpty() || cur.sourceType == ui.yeSourceType) &&
                    (ui.yeSubject.isEmpty() || cur.subjectKey == ui.yeSubject) &&
                    (ui.yeAllYears || cur.year == effYear)
                ui = ui.copy(
                    yeLanguage = intent.language,
                    yeListId = if (keep) ui.yeListId else "",
                    yeSection = 0,
                )
            }
            is ExIntent.SetYearEndSource -> {
                val archive = ui.yearEndArchive
                val cur = archive?.lists?.firstOrNull { it.id == ui.yeListId }
                val years = archive?.years().orEmpty()
                val effYear = if (ui.yeYear != 0 && ui.yeYear in years) ui.yeYear else years.firstOrNull() ?: 0
                val keep = cur != null &&
                    (intent.sourceType.isEmpty() || cur.sourceType == intent.sourceType) &&
                    (ui.yeLanguage.isEmpty() || cur.language == ui.yeLanguage) &&
                    (ui.yeSubject.isEmpty() || cur.subjectKey == ui.yeSubject) &&
                    (ui.yeAllYears || cur.year == effYear)
                ui = ui.copy(
                    yeSourceType = intent.sourceType,
                    yeListId = if (keep) ui.yeListId else "",
                    yeSection = 0,
                )
            }
            is ExIntent.SetYearEndSubject -> {
                val archive = ui.yearEndArchive
                val cur = archive?.lists?.firstOrNull { it.id == ui.yeListId }
                val years = archive?.years().orEmpty()
                val effYear = if (ui.yeYear != 0 && ui.yeYear in years) ui.yeYear else years.firstOrNull() ?: 0
                val nextSubject = intent.subject.ifEmpty { "show" }
                val keep = cur != null &&
                    cur.subjectKey == nextSubject &&
                    (ui.yeLanguage.isEmpty() || cur.language == ui.yeLanguage) &&
                    (ui.yeSourceType.isEmpty() || cur.sourceType == ui.yeSourceType) &&
                    (ui.yeAllYears || cur.year == effYear)
                ui = ui.copy(
                    yeListId = if (keep) ui.yeListId else "",
                    yeSection = 0,
                    extras = ui.extras.copy(yeSubject = nextSubject),
                )
            }
            is ExIntent.OpenYearEndShow -> {
                val archive = ui.yearEndArchive ?: return
                val show = archive.show(intent.showId) ?: run {
                    vm.toast("找不到这个节目")
                    return
                }
                val feed = if (show.subscribable) show.feedUrl.orEmpty() else ""
                ui = ui.copy(
                    yearPreview = ExYearPreview(
                        showId = show.id,
                        feedUrl = feed,
                        loading = show.subscribable,
                    ),
                )
                if (show.subscribable) {
                    vm.previewYearEndFeed(feed) { res ->
                        if (ui.yearPreview?.showId == show.id) {
                            ui = ui.copy(
                                yearPreview = ui.yearPreview?.copy(
                                    loading = false,
                                    episodes = res.getOrNull().orEmpty().map {
                                        ExYearEpisode(title = it.title, date = it.date, seconds = it.seconds)
                                    },
                                    error = if (res.isSuccess) null else "无法获取最近单集",
                                ),
                            )
                        }
                    }
                }
            }
            ExIntent.CloseYearEndShow -> {
                vm.cancelYearEndPreview()
                ui = ui.copy(yearPreview = null)
            }
            is ExIntent.SubscribeYearEndShow -> vm.subscribeYearEndFeed(intent.feedUrl, intent.name)
            is ExIntent.OpenYearEndLink -> {
                val link = intent.url.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return
                val opened = runCatching {
                    app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.isSuccess
                if (!opened) vm.toast("无法打开浏览器：未找到可用的浏览器")
            }
            // ---- 节目详情 ----
            is ExIntent.OpenShow -> {
                val from = ui.view
                if (from == ExView.YearEnd) {
                    vm.cancelYearEndPreview()
                }
                vm.cancelChartPreview()
                ui = ui.copy(
                    view = ExView.ShowDetail,
                    sheet = ExSheet.None,
                    chartOpen = false,
                    chartPreviewId = null,
                    chartPreviewDetail = null,
                    yearPreview = null,
                    showId = intent.id,
                    showReturn = if (from == ExView.ShowDetail) ui.showReturn else from,
                    showTab = ExShowTab.New,
                    showLimit = EX_SHOW_PAGE_SIZE,
                )
                vm.loadShowFeed(intent.id)
            }
            is ExIntent.SetShowTab -> ui = ui.copy(showTab = intent.tab, showLimit = EX_SHOW_PAGE_SIZE)
            ExIntent.LoadMoreShowEpisodes -> ui = ui.copy(showLimit = ui.showLimit + EX_SHOW_PAGE_SIZE)
            ExIntent.ReloadShowFeed -> ui.showId?.let { vm.loadShowFeed(it, force = true) }
            is ExIntent.ToggleSubscribe -> vm.toggleSubscription(intent.id)
            is ExIntent.PlayShowLatest -> {
                vm.playShowLatest(intent.id)
                // 没有单集时 playShowLatest 自己 toast，不切页
                if (vm.episodesOf(intent.id).isNotEmpty()) ui = ui.copy(view = ExView.Player, sheet = ExSheet.None)
            }
            is ExIntent.ShareShow -> {
                val s = vm.show(intent.id) ?: return
                sharePayload = "${s.name} — ${s.host} · ${s.freq} · ${s.cat}"
                shareTicket += 1
            }
            // ---- 单集详情 ----
            is ExIntent.OpenEpisodeDetail -> {
                val from = ui.view
                ui = ui.copy(
                    view = ExView.EpisodeDetail,
                    sheet = ExSheet.None,
                    episodeId = intent.id,
                    episodeReturn = if (from == ExView.EpisodeDetail) ui.episodeReturn else from,
                )
            }
            is ExIntent.ToggleEpisodeFavorite -> vm.toggleFavorite(intent.id)
            is ExIntent.AddEpisodeToQueue -> vm.episode(intent.id)?.let { ep ->
                if (vm.showPrefsOf(ep.showId).queueFirst == true) vm.addToQueueNext(ep) else vm.addToQueue(ep)
            }
            is ExIntent.DownloadEpisode -> {
                val ep = vm.episode(intent.id) ?: return
                when {
                    !ep.hasAudio -> vm.toast("该集没有可下载的音频或视频地址")
                    vm.isDownloaded(ep.id) -> vm.toast("已下载这一集")
                    vm.downloadFraction(ep.id) != null -> vm.toast("正在下载这一集…")
                    else -> vm.startDownload(ep)
                }
            }
            // 单集分享面板：先收面板（对应经典 vm.openEpisodeShare + closeShare），再按行分流
            is ExIntent.ShareEpisode -> {
                if (vm.episode(intent.id) != null) {
                    ui = ui.copy(sheet = ExSheet.Share, shareId = intent.id, share = null, word = null, lineTarget = null)
                }
            }
            ExIntent.ShareCopyLink -> finishShare("链接已复制")
            ExIntent.ShareCopyAt -> finishShare("已复制带时间戳的链接")
            ExIntent.ShareSystem -> {
                val s = state.share ?: return
                sharePayload = s.title
                shareTicket += 1
                ui = ui.copy(sheet = ExSheet.None, shareId = null, share = null)
            }
            ExIntent.ShareCard -> {
                // 面板保留：宿主渲染并分享成功后调 [dismissShare] 收起，失败时 toast（与经典一致）
                val s = state.share ?: return
                shareCardEpisodeId = s.episodeId
                shareCardPositionSec = s.positionSec
                shareCardTicket += 1
            }
            is ExIntent.RefreshEpisodeChapters -> vm.refreshChapters(intent.id)
            is ExIntent.GenerateEpisodeChapters -> vm.generateAiChapters(intent.id)
            is ExIntent.PlayChapter -> {
                val ep = vm.episode(intent.id) ?: return
                if (!ep.hasAudio) {
                    vm.toast("该集没有可播放的音频或视频地址")
                    return
                }
                val targetMs = intent.startSec * 1000L
                if (vm.playbackState.currentMediaId == ep.id) vm.seekTo(targetMs) else vm.playAndSeek(ep, targetMs)
                vm.openPlayer()
                ui = ui.copy(view = ExView.Player, sheet = ExSheet.None, episodeId = null, episodeDetail = null)
            }
            is ExIntent.PlayEpisodeAction -> vm.episode(intent.id)?.let { vm.onEpisodePlayClicked(it) }
            is ExIntent.ReadEpisode -> {
                // 模块关闭时不切页（VM 的 openReader* 自己给提示）
                if (intent.startSec != null) vm.openReaderAt(intent.id, intent.startSec) else vm.openReader(intent.id)
                if (vm.moduleTranscript && vm.episode(intent.id) != null) {
                    ui = ui.copy(
                        view = ExView.Transcript, trRadioLyrics = false,
                        sheet = ExSheet.None,
                        trFocus = false,
                        trLookup = false,
                        trJumpSec = intent.startSec,
                        trReturn = ExView.EpisodeDetail,
                        trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList(),
                    )
                }
            }
            // ---- 单集正文四面板：广告区间 / 本集问答 / Podcasting 2.0 / 离线语音转写 ----
            ExIntent.ToggleAdAutoSkip -> if (ui.view == ExView.EpisodeDetail) vm.toggleAdAutoSkip()
            ExIntent.CycleAdSkipLevel -> if (ui.view == ExView.EpisodeDetail) {
                val next = when (vm.skipLevel) {
                    SkipLevel.Ads -> SkipLevel.AdsPromo
                    SkipLevel.AdsPromo -> SkipLevel.All
                    SkipLevel.All -> SkipLevel.Ads
                }
                vm.applySkipLevel(next)
            }
            is ExIntent.AdScanWithAi -> vm.scanAdsWithAi(intent.id)
            is ExIntent.AdSkipRange -> vm.adSkipRange(intent.id, intent.index)
            is ExIntent.AdJumpRange -> vm.adJumpRange(intent.id, intent.index)
            is ExIntent.AdRemoveRange -> vm.adRemoveRange(intent.id, intent.index)
            ExIntent.AdMarkBegin -> vm.adMarkBegin()
            ExIntent.AdMarkFinish -> vm.adMarkFinish()
            ExIntent.AdMarkCancel -> vm.adMarkCancel()
            is ExIntent.AskQueryChange -> vm.onAskQueryChange(intent.id, intent.query)
            is ExIntent.AskSearchNow -> vm.askSearchNow(intent.id)
            is ExIntent.AskAiNow -> vm.askAiNow(intent.id)
            is ExIntent.AskJump -> vm.askJump(intent.id, intent.atSec)
            is ExIntent.CopyAlternateLink -> vm.toast(
                when {
                    intent.uri.isBlank() -> "这个音源没有直链地址"
                    intent.ok -> "已复制直链"
                    else -> "复制失败：剪贴板不可用"
                }
            )
            ExIntent.DownloadAsrModel -> vm.downloadAsrModel()
            ExIntent.CancelAsrModelDownload -> vm.cancelAsrModelDownload()
            is ExIntent.TranscribeOffline -> vm.episode(intent.id)?.let { vm.transcribeOffline(it) }
            is ExIntent.CancelTranscribe -> vm.cancelTranscribe()
            ExIntent.OpenLocalFiles -> {
                if (!vm.moduleLocal) {
                    vm.toast("本地文件模块已关闭，可在设置 → 模块开关重新开启")
                } else {
                    subReturn = ui.view
                    ui = ui.copy(view = ExView.LocalFiles, sheet = ExSheet.None, localSheet = ExLocalSheet.None)
                }
            }
            ExIntent.OpenLocalImportSheet -> ui = ui.copy(localSheet = ExLocalSheet.Import)
            ExIntent.OpenLocalLinkSheet -> {
                vm.clearLocalLinkError()
                ui = ui.copy(localSheet = ExLocalSheet.Link, localLinkInput = "")
            }
            ExIntent.CloseLocalSheet -> ui = ui.copy(localSheet = ExLocalSheet.None)
            is ExIntent.SetLocalLinkInput -> {
                // 与经典输入框一致：一改输入就抹掉上一次的导入失败提示
                vm.clearLocalLinkError()
                ui = ui.copy(localLinkInput = intent.text)
            }
            ExIntent.ImportLocalLink -> {
                if (vm.localLinkImporting) return
                val raw = ui.localLinkInput
                // 校验、下载、落盘、toast 都由既有 importLocalAudioFromLink 负责；成功回调里收起浮层并清空输入
                vm.importLocalAudioFromLink(raw) { ok ->
                    if (ok) ui = ui.copy(localSheet = ExLocalSheet.None, localLinkInput = "")
                }
            }
            ExIntent.PickLocalAudio -> {
                ui = ui.copy(localSheet = ExLocalSheet.None)
                pickAudioTicket += 1
            }
            ExIntent.StartRecording -> {
                ui = ui.copy(localSheet = ExLocalSheet.None)
                recordTicket += 1
            }
            ExIntent.CancelRecording -> vm.cancelLocalRecording()
            ExIntent.StopRecording -> vm.stopLocalRecording()
            is ExIntent.RemoveLocalFile -> vm.removeLocalAudio(intent.id)
            ExIntent.ToggleBatchTranscribe -> if (vm.localBatchRunning) vm.cancelLocalTranscribe() else vm.transcribeLocalFiles()
            is ExIntent.SetNoteTab -> ui = ui.copy(noteTab = intent.tab)
            is ExIntent.OpenExcerpt -> {
                val item = vm.excerpts.firstOrNull { it.id == intent.id } ?: return
                val ep = vm.episode(item.episodeId)
                // 起播 / seek / 找不到这一集或没有音频的提示都由既有 excerptJump 负责
                vm.excerptJump(item.episodeId, item.start)
                if (vm.moduleTranscript && ep != null && ep.hasAudio) {
                    ui = ui.copy(view = ExView.Transcript, trRadioLyrics = false, sheet = ExSheet.None, trFocus = false, trLookup = false, trJumpSec = null, trReturn = ExView.Notes, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
                }
            }
            is ExIntent.RemoveExcerpt -> vm.removeExcerpt(intent.id)
            ExIntent.ClearExcerpts -> vm.clearExcerpts()
            ExIntent.ExportExcerpts -> if (vm.excerpts.isEmpty()) {
                vm.toast("摘录本是空的，没有可导出的内容")
            } else {
                exportTicket += 1
            }
            is ExIntent.OpenBookmark -> {
                val item = vm.bookmarks.firstOrNull { it.id == intent.id } ?: return
                if (vm.episode(item.episodeId) == null) {
                    vm.toast("该单集已不在当前目录")
                    return
                }
                // 复用既有阅读入口：切到该集、加载文字稿、记已读；模块关闭时它自己给出提示
                vm.openReaderAt(item.episodeId, item.startSec)
                if (vm.moduleTranscript) {
                    ui = ui.copy(view = ExView.Transcript, trRadioLyrics = false, sheet = ExSheet.None, trFocus = false, trLookup = false, trJumpSec = item.startSec, trReturn = ExView.Notes, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
                }
            }
            is ExIntent.OpenNote -> {
                val item = vm.notes.firstOrNull { it.episodeId == intent.episodeId && it.at == intent.at } ?: return
                if (vm.episode(item.episodeId) == null) {
                    vm.toast("该单集已不在当前目录")
                    return
                }
                vm.openReaderAt(item.episodeId, null)
                if (vm.moduleTranscript) {
                    ui = ui.copy(view = ExView.Transcript, trRadioLyrics = false, sheet = ExSheet.None, trFocus = false, trLookup = false, trJumpSec = null, trReturn = ExView.Notes, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
                }
            }
            // 底栏「播客」：切回首页并收浮层 / 菜单；已在首页则重置筛选并滚回顶部（不重复清空其它页面状态）。
            ExIntent.OpenHome -> {
                val already = ui.view == ExView.Home
                vm.cancelChartPreview()
                ui = ui.copy(
                    view = ExView.Home,
                    sheet = ExSheet.None,
                    dockMenu = null,
                    chartOpen = false,
                    chartPreviewId = null,
                    chartPreviewDetail = null,
                    homeFilter = if (already) ExHomeFilter.All else ui.homeFilter,
                    homeScrollTopTick = ui.homeScrollTopTick + 1,
                )
            }
            ExIntent.OpenRadio -> if (ui.view == ExView.Radio) {
                // 已在电台页：不重载目录，只把列表滚回顶部并收浮层。
                ui = ui.copy(sheet = ExSheet.None, radioScrollTopTick = ui.radioScrollTopTick + 1)
            } else {
                subReturn = ui.view
                ui = ui.copy(view = ExView.Radio, sheet = ExSheet.None)
                loadRadio(ui.radioCategory)
            }
            is ExIntent.SetRadioCategory -> {
                if (intent.key != ui.radioCategory && ExRadioCat.entries.any { it.key == intent.key }) {
                    ui = ui.copy(radioCategory = intent.key)
                    loadRadio(intent.key)
                }
            }
            is ExIntent.PlayStation -> station(intent.id)?.let { st ->
                val live = vm.activeStation
                val same = live?.id == st.id && !vm.playbackState.ended
                vm.onStationPlayClicked(st)
                // 起播新台（或重播已结束的台）即打开电台直播播放页（对齐经典 playStation 里 isPlayerOpen = true）；
                // 点同台只是暂停 / 续播，停留在当前页。
                if (!same && vm.activeStation?.id == st.id) {
                    val ret = if (ui.view == ExView.Player) ui.playerReturn else ui.view
                    ui = ui.copy(view = ExView.Player, sheet = ExSheet.None, playerReturn = ret)
                }
            }
            is ExIntent.ToggleRadioFavorite -> station(intent.id)?.let { vm.toggleRadioFavorite(it) }
            is ExIntent.ToggleRadioPlay -> {
                if (playPending || state.radioPlayer?.buffering == true) {
                    clearPlayPending()
                    vm.pausePlayback()
                } else {
                    val pb = vm.playbackState
                    if (!pb.isPlaying && vm.activeStation != null) startPlayPending()
                    vm.togglePlay()
                }
            }
            ExIntent.RetryRadio -> loadRadio(ui.radioCategory, force = true)
            // 电台详情浮层：点一行打开（非播放键），并拉取该台今日节目单（加载 / 缓存 / 不支持由 VM 决定）。
            is ExIntent.OpenStation -> station(intent.id)?.let { st ->
                ui = ui.copy(sheet = ExSheet.Station, radioDetailId = st.id)
                vm.loadRadioSchedule(st)
            }
            ExIntent.RetryRadioSchedule -> ui.radioDetailId?.let { id ->
                station(id)?.let { vm.loadRadioSchedule(it, force = true) }
            }
            is ExIntent.OpenStationHomepage -> {
                val url = RadioParsing.homepageUrl(intent.url)
                if (url != null) {
                    val opened = runCatching {
                        app.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.isSuccess
                    if (!opened) vm.toast("没有可打开网页的应用")
                }
            }
            // 添加电台浮层：草稿在 ui；校验 / 去重 / toast 全走 vm.addCustomStation，成功才收起并清空草稿。
            ExIntent.OpenAddStation -> ui = ui.copy(sheet = ExSheet.AddStation, stationAddName = "", stationAddUrl = "")
            is ExIntent.SetStationAddName -> ui = ui.copy(stationAddName = intent.text)
            is ExIntent.SetStationAddUrl -> ui = ui.copy(stationAddUrl = intent.text)
            ExIntent.SubmitAddStation -> {
                if (vm.addCustomStation(ui.stationAddName, ui.stationAddUrl)) {
                    ui = ui.copy(sheet = ExSheet.None, stationAddName = "", stationAddUrl = "")
                }
            }
            is ExIntent.RemoveCustomStation -> {
                vm.removeCustomStation(intent.id)
                if (ui.sheet == ExSheet.Station && ui.radioDetailId == intent.id) {
                    ui = ui.copy(sheet = ExSheet.None, radioDetailId = null)
                }
            }
            // ---- 电台直播播放页（对齐经典 RadioPlayerScreen 的播控 / 更多 / 睡眠 / 歌词 / 线路切换 / 分享）----
            ExIntent.OpenRadioPlayer -> if (vm.activeStation != null) {
                val ret = if (ui.view == ExView.Player) ui.playerReturn else ui.view
                ui = ui.copy(view = ExView.Player, sheet = ExSheet.None, playerReturn = ret)
            }
            ExIntent.CloseRadioPlayer -> if (ui.view == ExView.Player) {
                vm.closePlayer()
                ui = ui.copy(view = ui.playerReturn, sheet = ExSheet.None)
            }
            ExIntent.RetryRadioPlayback -> vm.retryPlayback()
            ExIntent.SwitchRadioRoute -> vm.switchRadioRoute()
            ExIntent.ShareStation -> vm.activeStation?.let { st ->
                sharePayload = "${st.name} · ${st.url}"
                shareTicket += 1
            }
            ExIntent.OpenRadioLibraryFromPlayer -> {
                vm.openRadioLibrary()
                ui = ui.copy(view = ExView.Radio, sheet = ExSheet.None)
                loadRadio(ui.radioCategory)
            }
            ExIntent.OpenRadioSleep -> ui = ui.copy(sheet = ExSheet.RadioSleep)
            // 电台歌词走播客文字稿同款整页（普通 + 专注），返回回到电台播放页。
            ExIntent.OpenRadioLyrics -> ui = ui.copy(
                view = ExView.Transcript,
                trRadioLyrics = true,
                trFocus = false,
                trLookup = false,
                trJumpSec = null,
                trReturn = ExView.Player,
                sheet = ExSheet.None,
                trTab = ExTrTab.Text,
                trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList(),
            )
            ExIntent.OpenRadioMore -> ui = ui.copy(sheet = ExSheet.RadioMore)
            // 歌词：换一版 / 搜歌词输入行 / 提交（挂起检索由宿主按 lyricSearchTicket 调桥接执行）
            ExIntent.NextRadioLyricVersion -> {
                val n = radioLyrics.versions.size
                if (n > 1) radioLyrics = radioLyrics.copy(index = (radioLyrics.index + 1) % n, miss = false)
            }
            ExIntent.ToggleRadioLyricSearch -> radioLyrics = radioLyrics.copy(searchOpen = !radioLyrics.searchOpen, miss = false)
            is ExIntent.SetRadioLyricQuery -> radioLyrics = radioLyrics.copy(query = intent.text, miss = false)
            ExIntent.SubmitRadioLyricSearch -> {
                val q = radioLyrics.query.trim()
                if (q.isNotEmpty() && !radioLyrics.searching) {
                    pendingLyricQuery = q
                    radioLyrics = radioLyrics.copy(searching = true, miss = false)
                    lyricSearchTicket += 1
                }
            }
            // ---- 学习卡片 ----
            ExIntent.OpenCards -> ui = ui.copy(
                view = ExView.Cards,
                sheet = ExSheet.None,
                cardsReturn = if (ui.view == ExView.Cards) ui.cardsReturn else ui.view,
            )
            is ExIntent.ReloadCardsTranscript -> vm.loadTranscript(intent.id, force = true)
            ExIntent.EnablePluginCards -> vm.applyPluginCards(true)
            is ExIntent.SetPluginCards -> vm.applyPluginCards(intent.enabled)
            // ---- 实时识别 ----
            ExIntent.LiveToggle -> vm.liveToggle()
            ExIntent.LiveStop -> vm.liveStop()
            ExIntent.LiveCopy -> vm.liveCopy()
            is ExIntent.SetModuleLiveAsr -> vm.applyModuleLiveAsr(intent.on)
            is ExIntent.SetAdvanceSecs -> vm.applyAdvanceSecs(intent.secs)
            // ---- 设置：播放偏好 ----
            is ExIntent.SetAutoNext -> vm.applyAutoNext(intent.on)
            is ExIntent.SetGapless -> vm.applyGapless(intent.on)
            is ExIntent.SetSkipIntro -> vm.applySkipIntro(intent.on)
            is ExIntent.SetSpeed -> vm.applySpeed(intent.value)
            is ExIntent.SetSleepKey -> vm.setSleep(intent.key)
            is ExIntent.SetSeekBack -> vm.applySeekBack(intent.seconds)
            is ExIntent.SetSeekForward -> vm.applySeekForward(intent.seconds)
            // ---- 设置：模块开关 ----
            is ExIntent.SetModuleTranscript -> vm.applyModuleTranscript(intent.on)
            is ExIntent.SetModuleNotes -> {
                vm.applyModuleNotes(intent.on)
                if (!intent.on && ui.trTab.needsNotesModule) ui = ui.copy(trTab = ExTrTab.Text)
            }
            is ExIntent.SetModuleStats -> vm.applyModuleStats(intent.on)
            is ExIntent.SetModuleDiscover -> vm.applyModuleDiscover(intent.on)
            is ExIntent.SetModuleVideo -> vm.applyModuleVideo(intent.on)
            is ExIntent.SetModuleLocal -> vm.applyModuleLocal(intent.on)
            // ---- 表现力首页模块化：顺序与开关（持久化在 VM 偏好里）----
            ExIntent.OpenHomeModules -> ui = ui.copy(sheet = ExSheet.HomeModules)
            is ExIntent.ToggleHomeModule -> vm.toggleHomeModule(intent.module)
            is ExIntent.MoveHomeModule -> vm.moveHomeModule(intent.module, intent.delta)
            is ExIntent.SetHomeModuleStyle -> vm.setHomeModuleStyle(intent.module, intent.style)
            ExIntent.ResetHomeModules -> vm.resetHomeModules()
            // ---- 表现力底栏自定义：顺序、显隐与搜索圆钮（持久化在 VM 偏好里）----
            ExIntent.OpenDockSettings -> ui = ui.copy(sheet = ExSheet.Dock)
            is ExIntent.ToggleDockItem -> vm.toggleDockItem(intent.item)
            is ExIntent.MoveDockItem -> vm.moveDockItem(intent.item, intent.delta)
            is ExIntent.SetDockSearchVisible -> vm.applyDockSearchVisible(intent.on)
            ExIntent.ResetDock -> vm.resetDock()
            ExIntent.OpenVocabReview -> if (!vm.moduleTranscript) {
                vm.toast("文字稿与字幕模块已关闭，可在设置 → 模块开关重新开启")
            } else {
                ui = ui.copy(
                    sheet = ExSheet.VocabReview,
                    word = null,
                    extras = ui.extras.copy(vocabReviewWord = null),
                )
            }
            is ExIntent.ReviewVocabWord -> if (vm.moduleTranscript) {
                ui = ui.copy(
                    sheet = ExSheet.VocabReview,
                    word = null,
                    extras = ui.extras.copy(vocabReviewWord = intent.word),
                )
            }
            // ---- 设置：自动刷新 / 收件箱 / 自动下载 ----
            is ExIntent.SetRefreshHours -> vm.applyRefreshHours(intent.hours)
            ExIntent.RefreshFeedsNow -> vm.refreshAllFeedsNow()
            is ExIntent.SetAutoInbox -> vm.applyAutoInbox(intent.on)
            is ExIntent.SetInboxSubsOnly -> vm.applyInboxSubsOnly(intent.on)
            is ExIntent.SetAutoDownloadLatest -> vm.applyAutoDownloadLatest(intent.on)
            // ---- 设置：在线模型（Gemini）----
            is ExIntent.SetAiKeyInput -> ui = ui.copy(aiKeyInput = intent.text)
            ExIntent.SaveAiKey -> {
                // 与经典面板同口径：格式无效 / 正在保存时 VM 自己 toast，输入框保留；受理后清空草稿。
                if (!vm.aiKeySaving && vm.saveAiKey(ui.aiKeyInput)) ui = ui.copy(aiKeyInput = "")
            }
            ExIntent.ClearAiKey -> {
                vm.clearAiKey()
                ui = ui.copy(aiKeyInput = "")
            }
            is ExIntent.SetAiModel -> vm.applyAiModel(intent.model)
            is ExIntent.SetAiModelInput -> vm.applyAiModelInput(intent.model)
            is ExIntent.SetAiProvider -> {
                vm.applyAiProvider(intent.provider)
                ui = ui.copy(aiKeyInput = "")
            }
            is ExIntent.SetAiBaseUrl -> vm.applyAiBaseUrl(intent.url)
            ExIntent.TestAiConnection -> vm.testAiConnection()
            // ---- 设置：缓存 ----
            ExIntent.ClearAllCaches -> vm.clearAllCaches()
            // ---- 设置：悬浮字幕 / 广告区间跳过 ----
            is ExIntent.SetModuleFloat -> vm.applyModuleFloat(intent.on)
            is ExIntent.SetModuleAodLyrics -> vm.applyModuleAodLyrics(intent.on)
            is ExIntent.SetSkipAds -> vm.applySkipAds(intent.on)
            is ExIntent.SetSkipLevel -> vm.applySkipLevel(intent.level)
            // ---- 设置：数据导出 / 导入（系统文件框由宿主拉起，选好落点再回调 VM 读写）----
            ExIntent.ExportAllData -> jsonExportTicket += 1
            ExIntent.ExportListenCsv -> csvExportTicket += 1
            ExIntent.ExportNotesMd -> mdExportTicket += 1
            ExIntent.ImportData -> importJsonTicket += 1
            is ExIntent.RequestWipe -> ui = ui.copy(wipeConfirm = intent.kind)
            ExIntent.CancelWipe -> ui = ui.copy(wipeConfirm = null)
            ExIntent.ConfirmWipe -> {
                val kind = ui.wipeConfirm
                ui = ui.copy(wipeConfirm = null)
                when (kind) {
                    "all" -> vm.wipeAllLocalData()
                    "listen" -> vm.clearListenRecords()
                }
            }
            // ---- 设置：自动备份 / 跨设备同步（WebDAV，校验与加密存储全在 VM / BackupSyncController）----
            is ExIntent.SetAutoBackup -> vm.applyAutoBackup(intent.on)
            is ExIntent.SetSyncEnabled -> {
                if (intent.on && !vm.webDavConfigured) {
                    // 与经典一致：没配置 WebDAV 时先提示并展开配置区，不把开关打开。
                    vm.toast("请先配置 WebDAV 地址与账号")
                    ui = ui.copy(
                        webDavExpanded = true,
                        webDavUrlInput = vm.webDavUrl,
                        webDavUserInput = vm.webDavUser,
                        webDavPassInput = "",
                    )
                } else {
                    vm.applySyncEnabled(intent.on)
                }
            }
            ExIntent.ToggleWebDavConfig -> ui = if (ui.webDavExpanded) {
                ui.copy(webDavExpanded = false, webDavPassInput = "")
            } else {
                ui.copy(
                    webDavExpanded = true,
                    webDavUrlInput = vm.webDavUrl,
                    webDavUserInput = vm.webDavUser,
                    webDavPassInput = "",
                )
            }
            is ExIntent.SetWebDavUrl -> ui = ui.copy(webDavUrlInput = intent.text)
            is ExIntent.SetWebDavUser -> ui = ui.copy(webDavUserInput = intent.text)
            is ExIntent.SetWebDavPass -> ui = ui.copy(webDavPassInput = intent.text)
            ExIntent.SaveWebDavConfig -> {
                if (!vm.webDavSaving && vm.saveWebDavConfig(ui.webDavUrlInput, ui.webDavUserInput, ui.webDavPassInput)) {
                    ui = ui.copy(webDavPassInput = "")
                }
            }
            ExIntent.SyncNow -> vm.syncNow()
            // ---- 设置：订阅与 RSS（OPML / 外部源 / 代理与镜像 / 内置节目订阅）----
            ExIntent.ExportOpml -> opmlExportTicket += 1
            is ExIntent.SetSettingsFeedInput -> ui = ui.copy(settingsFeedInput = intent.text)
            ExIntent.AddSettingsFeed -> {
                if (ui.settingsFeedInput.isNotBlank() && vm.addExternalFeed(ui.settingsFeedInput)) {
                    ui = ui.copy(settingsFeedInput = "")
                }
            }
            is ExIntent.RefreshFeed -> vm.refreshExternalFeed(intent.url)
            is ExIntent.RemoveFeed -> vm.removeExternalFeed(intent.url)
            is ExIntent.SetNetMode -> vm.applyNetMode(intent.key)
            is ExIntent.SetMirrorInput -> ui = ui.copy(mirrorInput = intent.text)
            ExIntent.SaveMirrorBase -> {
                if (vm.applyMirrorBase(ui.mirrorInput)) {
                    ui = ui.copy(mirrorInput = com.myt.cover.data.NetRouteRules.normalizeMirrorBase(ui.mirrorInput) ?: ui.mirrorInput)
                }
            }
            ExIntent.ToggleBuiltInShows -> ui = ui.copy(builtInShowsExpanded = !ui.builtInShowsExpanded)
            // ---- 设置：插件（内置插件入口 / 安装外部插件 / 已安装外部插件）----
            ExIntent.OpenBuiltInReader -> {
                val ep = vm.currentEpisode()
                if (ep == null) {
                    vm.toast("当前没有可阅读的单集")
                } else {
                    vm.openReader(ep.id)
                    if (vm.moduleTranscript) {
                        ui = ui.copy(
                            view = ExView.Transcript, trRadioLyrics = false,
                            sheet = ExSheet.None,
                            trFocus = false,
                            trLookup = false,
                            trJumpSec = null,
                            trReturn = ExView.Settings,
                        )
                    }
                }
            }
            ExIntent.OpenPluginCards -> {
                if (!vm.pluginCardsEnabled) {
                    vm.toast("学习卡片已停用，请先打开开关")
                } else {
                    ui = ui.copy(
                        view = ExView.Cards,
                        sheet = ExSheet.None,
                        cardsReturn = if (ui.view == ExView.Cards) ui.cardsReturn else ui.view,
                    )
                }
            }
            is ExIntent.ToggleInstalledPlugin -> vm.toggleInstalledPlugin(intent.id)
            is ExIntent.RemoveInstalledPlugin -> vm.removeInstalledPlugin(intent.id)
            ExIntent.RefreshAudioSources -> vm.refreshPlatformAudioSources()
            // ---- 设置：关于（项目主页交给系统浏览器；打不开时给出与经典同口径的提示）----
            ExIntent.OpenProjectHomepage -> {
                val opened = runCatching {
                    app.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(ExpressiveMapping.ABOUT_HOMEPAGE))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }.isSuccess
                if (!opened) vm.toast("无法打开浏览器：未找到可用的浏览器")
            }
            ExIntent.ToggleLicenses -> ui = ui.copy(licensesExpanded = !ui.licensesExpanded)
            // ---- 设置：关于 · 应用更新（GitHub Releases 检查 / 下载 / 安装）----
            ExIntent.CheckAppUpdate -> vm.checkAppUpdate()
            ExIntent.DownloadAppUpdate -> vm.downloadAppUpdate()
            ExIntent.CancelAppUpdateDownload -> vm.cancelAppUpdateDownload()
            ExIntent.InstallAppUpdate -> vm.installAppUpdate()
            is ExIntent.SetAppUpdateAutoCheck -> vm.setAppUpdateAutoCheck(intent.on)
            // ---- 设置：离线语音转写（下载 / 取消下载已在上方面板意图映射；这里补模型删除）----
            ExIntent.DeleteAsrModel -> vm.deleteAsrModel()
            is ExIntent.PlayCard -> {
                val ep = vm.episode(intent.id) ?: return
                val ms = (intent.startSec.coerceAtLeast(0.0) * 1000.0).toLong()
                vm.playAndSeek(ep, ms)
                vm.openPlayer()
                ui = ui.copy(view = ExView.Player, sheet = ExSheet.None)
            }
            ExIntent.OpenSettings -> {
                // 进设置页即刷新缓存占用（对齐经典「缓存」面板进入时刷新）；镜像输入取当前已保存地址。
                subReturn = ui.view
                vm.refreshCacheInfo()
                ui = ui.copy(view = ExView.Settings, sheet = ExSheet.None, mirrorInput = vm.mirrorBase, settingsFocus = null)
            }
            is ExIntent.OpenSettingsAt -> {
                subReturn = ui.view
                vm.refreshCacheInfo()
                ui = ui.copy(
                    view = ExView.Settings,
                    sheet = ExSheet.None,
                    mirrorInput = vm.mirrorBase,
                    settingsFocus = intent.card,
                )
            }
            ExIntent.ClearSettingsFocus -> ui = ui.copy(settingsFocus = null)
            ExIntent.OpenPlayer -> {
                if (vm.currentEpisode() == null) {
                    vm.toast("当前没有正在播放的单集")
                } else {
                    vm.openPlayer()
                    val ret = if (ui.view == ExView.Player) ui.playerReturn else ui.view
                    ui = ui.copy(view = ExView.Player, sheet = ExSheet.None, videoId = null, playerReturn = ret)
                }
            }
            ExIntent.OpenQueue -> ui = ui.copy(sheet = ExSheet.Queue)
            ExIntent.OpenFeatures -> ui = ui.copy(sheet = ExSheet.Features)
            // 底栏长按上下文菜单（对齐经典 DockMenu）：打开 / 收起 / 清空最近搜索。
            is ExIntent.OpenDockMenu -> ui = ui.copy(dockMenu = intent.menu)
            ExIntent.CloseDockMenu -> ui = ui.copy(dockMenu = null)
            ExIntent.ClearRecentSearch -> vm.clearRecentSearches()
            ExIntent.CloseSheet -> {
                // 关闭账号面板时取消尚未完成的扫码轮询，避免后台残留一个无界面的二维码会话。
                if (ui.sheet == ExSheet.MediaAccount) {
                    val ctrl = vm.mediaHomeController
                    if (ctrl.qr != null || ctrl.qrLoading) ctrl.cancelLogin()
                }
                ui = ui.copy(sheet = ExSheet.None, lineTarget = null, word = null, shareId = null, share = null, feedInput = "", radioDetailId = null)
            }
            // 返回页：正在播放 / 视频页固定回播放页；其它页（如底栏长按菜单的「看文字稿」）回原页；在文字稿里再发则保持原 trReturn。
            ExIntent.OpenTranscript -> {
                if (!vm.moduleTranscript) {
                    vm.toast("文字稿与字幕模块已关闭，可在设置 → 模块开关重新开启")
                    return
                }
                val ret = when (ui.view) {
                    ExView.Player, ExView.Video -> ExView.Player
                    ExView.Transcript -> ui.trReturn
                    else -> ui.view
                }
                ui = ui.copy(
                    view = ExView.Transcript, trRadioLyrics = false, trFocus = false, trLookup = false, trJumpSec = null, sheet = ExSheet.None, trReturn = ret,
                    trTab = ExTrTab.Text,
                    trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList(),
                )
            }
            ExIntent.CloseTranscript -> ui = ui.copy(
                view = ui.trReturn, trRadioLyrics = false, trFocus = false, trLookup = false, trJumpSec = null, sheet = ExSheet.None, word = null,
                trTab = ExTrTab.Text,
                trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList(),
            )
            is ExIntent.SetTrLang -> {
                // 语言切到简中但双语总开关是关的：顺手打开双语，避免段控切了却看不到译文。
                if (intent.lang == ExTrLang.Zh && !vm.bilingual) vm.applyBilingual(true)
                ExpressivePrefs.setTrLang(app, intent.lang)
            }
            // 字幕页本集分段（文字稿 / 笔记 / 书签 / 生词 / 章节）：切到非文字稿分段时收起查找与查词（面板不显示文字稿）。
            is ExIntent.SetTrTab -> ui = if (intent.tab == ExTrTab.Text) {
                ui.copy(trTab = ExTrTab.Text)
            } else if (intent.tab.needsNotesModule && !vm.moduleNotes) {
                ui
            } else {
                ui.copy(
                    trTab = intent.tab, trLookup = false,
                    trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList(),
                )
            }
            is ExIntent.SetTrFocus -> ui = if (intent.on) {
                // 进全屏专注时收起查找栏（专注只留当前句），回到普通模式不自动弹回。
                ui.copy(trFocus = true, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
            } else ui.copy(trFocus = false)
            is ExIntent.SetTrWordMode -> ExpressivePrefs.setWordMode(app, intent.on)
            // 查词模式 / 查词卡：与经典 WordLookupSheet 同一套生词本方法（addOrUpdateVocab / toggleVocabKnown / removeVocab 自带 toast）
            is ExIntent.SetTrLookup -> ui = if (intent.on) {
                ui.copy(trLookup = true, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
            } else ui.copy(trLookup = false)
            // 本集内查找：与查词互斥；步进复用 TranscriptSearch.step（循环）；命中列表由 state 派生，这里只存下标。
            ExIntent.OpenTrSearch -> ui = ui.copy(trSearchOpen = true, trLookup = false)
            ExIntent.CloseTrSearch -> ui = ui.copy(trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
            is ExIntent.SetTrSearchQuery -> ui = ui.copy(trSearchQuery = intent.text, trSearchActive = 0)
            is ExIntent.TrSearchStep -> {
                val cur = state
                val total = cur.trSearchHits.size
                if (total > 0) ui = ui.copy(trSearchActive = TranscriptSearch.step(cur.trSearchActive, total, intent.delta))
            }
            // 字幕页长按一句：复用句子操作浮层（与视频页 LineSheetBody 共用 ExLineTarget 与 Line* 意图）。
            is ExIntent.TrLineLongPress -> {
                val cur = state
                val id = cur.nowPlayingId ?: return
                val line = cur.transcript.getOrNull(intent.index) ?: return
                ui = ui.copy(
                    sheet = ExSheet.Line,
                    lineTarget = ExLineTarget(
                        episodeId = id,
                        index = intent.index,
                        en = line.en,
                        zh = line.zh,
                        startSec = line.startSec,
                        bookmarked = vm.isLineBookmarked(id, line.startSec),
                    ),
                )
            }
            // 字幕页时间条：该集正在播就直接定位，否则先起播再定位（对齐经典 ReaderTimeBar 的 seekTo / playAndSeek 分支）。
            is ExIntent.SeekReader -> {
                val ep = state.nowPlayingId?.let { vm.episode(it) } ?: return
                if (!ep.hasAudio) {
                    vm.toast("该集没有可播放的音频或视频地址")
                    return
                }
                val ms = intent.positionMs.coerceAtLeast(0L)
                val pb = vm.playbackState
                if (pb.currentMediaId == ep.id && !pb.ended) vm.seekTo(ms) else vm.playAndSeek(ep, ms)
            }
            // ---- 字幕页「更多」浮层（对齐经典 ReaderScreen moreSheet / exportSheet / ask / ad / asr 子浮层）----
            ExIntent.OpenTrMore -> ui = ui.copy(sheet = ExSheet.ReaderMore)
            ExIntent.OpenTrExport -> ui = ui.copy(sheet = ExSheet.ReaderExport)
            ExIntent.CopyTranscript -> {
                val id = ui.nowPlayingId
                val raw = if (id != null) vm.transcriptLines(id) else emptyList()
                ui = ui.copy(sheet = ExSheet.None)
                if (raw.isEmpty()) {
                    vm.toast("当前没有可复制的文字稿")
                } else {
                    val ok = copyPlainText(app, "文字稿", TranscriptExport.plain(raw, vm.bilingual))
                    vm.toast(if (ok) "已复制 ${raw.size} 段" else "复制失败：剪贴板不可用")
                }
            }
            is ExIntent.ExportTranscript -> {
                val id = ui.nowPlayingId ?: return
                val raw = vm.transcriptLines(id)
                if (raw.isEmpty()) {
                    vm.toast("当前没有可导出的文字稿")
                } else {
                    val base = vm.episode(id)?.title.orEmpty()
                        .replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_")
                        .trim()
                        .take(60)
                        .ifBlank { "transcript" }
                    val text = if (intent.srt) TranscriptExport.srt(raw, vm.bilingual) else TranscriptExport.json(raw, vm.bilingual)
                    transcriptExportPayload = "$base.${if (intent.srt) "srt" else "json"}" to text
                    ui = ui.copy(sheet = ExSheet.None)
                    transcriptExportTicket += 1
                }
            }
            ExIntent.ReloadTranscript -> {
                val id = ui.nowPlayingId
                if (isMediaId(id)) {
                    vm.mediaHomeController.reloadLyrics()
                    vm.toast("正在重新匹配歌词…")
                } else {
                    id?.let { vm.loadTranscript(it, force = true) }
                    vm.toast("正在重新加载文字稿…")
                }
                ui = ui.copy(sheet = ExSheet.None)
            }
            ExIntent.ToggleIntensive -> {
                ui.nowPlayingId?.let { vm.toggleIntensive(it) }
                ui = ui.copy(sheet = ExSheet.None)
            }
            is ExIntent.IntensiveStep -> ui.nowPlayingId?.let { vm.intensiveStep(it, intent.index) }
            ExIntent.ResetIntensive -> ui.nowPlayingId?.let { vm.resetIntensive(it) }
            ExIntent.CollapseIntensive -> vm.collapseIntensive()
            is ExIntent.SetIntensiveNote -> vm.updateIntensiveNote(intent.text)
            ExIntent.SaveIntensiveNote -> ui.nowPlayingId?.let { vm.saveIntensiveNote(it) }
            ExIntent.ToggleRepeat -> {
                val id = ui.nowPlayingId
                val ep = id?.let { vm.episode(it) }
                ui = ui.copy(sheet = ExSheet.None)
                if (id == null || ep == null) {
                    vm.toast("这一集还没有可复读的文字稿。")
                } else if (vm.repeatLoop != null) {
                    vm.stopRepeat()
                } else {
                    val lines = state.transcript
                    if (lines.isEmpty()) {
                        vm.toast("这一集还没有可复读的文字稿。")
                    } else {
                        val pos = if (vm.playbackState.currentMediaId == ep.id) vm.progressMs(ep) else 0L
                        val idx = ExpressiveMapping.jumpLineIndex(lines, pos / 1000.0)
                        vm.repeatLine(id, idx, 3)
                    }
                }
            }
            ExIntent.StopRepeat -> vm.stopRepeat()
            ExIntent.CaptureExcerpt -> {
                ui.nowPlayingId?.let { vm.captureExcerptHere(it) }
                ui = ui.copy(sheet = ExSheet.None)
            }
            ExIntent.OpenTrAsk -> {
                ui.nowPlayingId?.let { vm.resetAsk(it) }
                ui = ui.copy(sheet = ExSheet.ReaderAsk)
            }
            ExIntent.OpenTrAd -> ui = ui.copy(sheet = ExSheet.ReaderAd)
            ExIntent.OpenTrAsr -> ui = ui.copy(sheet = ExSheet.ReaderAsr)
            is ExIntent.WordTap -> ui = ui.copy(
                sheet = ExSheet.Word,
                word = ExWord(
                    word = intent.word,
                    episodeId = intent.episodeId,
                    sentenceEn = intent.sentenceEn,
                    sentenceZh = intent.sentenceZh,
                    startSec = intent.startSec,
                ),
            )
            ExIntent.CloseWord -> ui = ui.copy(sheet = ExSheet.None, word = null)
            is ExIntent.SaveWord -> {
                vm.addOrUpdateVocab(intent.word, intent.meaning, intent.episodeId, intent.context, intent.startSec)
                ui = ui.copy(sheet = ExSheet.None, word = null)
            }
            is ExIntent.ToggleWordKnown -> {
                vm.toggleVocabKnown(intent.word)
                ui = ui.copy(sheet = ExSheet.None, word = null)
            }
            is ExIntent.SetWordStatus -> {
                vm.setVocabStatus(intent.word, intent.status)
                // 对齐 Windows：切三态时面板保持打开，词面与选中态即时刷新。
            }
            is ExIntent.RemoveWord -> {
                vm.removeVocab(intent.word)
                ui = ui.copy(sheet = ExSheet.None, word = null)
            }
            // ---- 播客细节增强（2026-12-28）----
            is ExIntent.MarkEpisodePlayed -> vm.setEpisodePlayed(intent.id, intent.played)
            is ExIntent.MarkEpisodesPlayed -> vm.setEpisodesPlayed(intent.ids, intent.played)
            is ExIntent.PlayFromStart -> {
                val ep = vm.episode(intent.id) ?: return
                if (!ep.hasAudio) {
                    vm.toast("该集没有可播放的音频或视频地址")
                    return
                }
                val ret = if (ui.view == ExView.Player) ui.playerReturn else ui.view
                if (ep.hasAudio) startPlayPending()
                vm.playFromBeginning(ep.id)
                ui = ui.copy(
                    sheet = ExSheet.None,
                    view = ExView.Player,
                    playerReturn = ret,
                    episodeId = null,
                    episodeDetail = null,
                    shareId = null,
                    share = null,
                    extras = ui.extras.copy(lineShare = null),
                )
            }
            is ExIntent.AddEpisodeToQueueNext -> vm.episode(intent.id)?.let { vm.addToQueueNext(it) }
            ExIntent.UndoClearQueue -> vm.undoClearQueue()
            ExIntent.UndoRemoveInboxItem -> vm.undoRemoveFromInbox()
            is ExIntent.MarkInboxBatchRead -> vm.markInboxReadBatch(intent.ids, intent.read)
            is ExIntent.DeleteBookmark -> vm.removeBookmarkById(intent.id)
            is ExIntent.RenameBookmark -> vm.renameBookmark(intent.id, intent.title)
            is ExIntent.DeleteNote -> vm.removeNote(intent.episodeId, intent.at)
            is ExIntent.UpdateNote -> vm.updateNote(intent.episodeId, intent.at, intent.body)
            ExIntent.CloseLineShare -> ui = ui.copy(sheet = ExSheet.None, extras = ui.extras.copy(lineShare = null))
            is ExIntent.OpenExcerptShare -> {
                val e = vm.excerpts.firstOrNull { it.id == intent.id } ?: return
                val ep = vm.episode(e.episodeId)
                val show = ep?.let { vm.show(it.showId) }
                val link = if (ep != null && show != null) ExpressiveMapping.share(ep.id, show, ep, e.start.toInt()).link else ""
                ui = ui.copy(
                    sheet = ExSheet.ShareLine,
                    shareId = null,
                    share = null,
                    extras = ui.extras.copy(lineShare = ExLineShare(
                        episodeId = e.episodeId,
                        showName = e.showName.ifBlank { show?.name.orEmpty() },
                        episodeTitle = e.title.ifBlank { ep?.title.orEmpty() },
                        en = e.text,
                        zh = "",
                        clock = ExFormat.chapterClock(e.start.toInt().coerceAtLeast(0)),
                        startSec = e.start,
                        link = link,
                    )),
                )
            }
            is ExIntent.OpenLineShare -> {
                val ep = vm.episode(intent.episodeId)
                val show = ep?.let { vm.show(it.showId) }
                val link = if (ep != null && show != null) {
                    ExpressiveMapping.share(ep.id, show, ep, intent.startSec.toInt().coerceAtLeast(0)).atLink
                } else ""
                ui = ui.copy(
                    sheet = ExSheet.ShareLine,
                    extras = ui.extras.copy(lineShare = ExLineShare(
                        episodeId = intent.episodeId,
                        showName = show?.name.orEmpty(),
                        episodeTitle = ep?.title.orEmpty(),
                        en = intent.en,
                        zh = intent.zh,
                        clock = ExFormat.chapterClock(intent.startSec.toInt().coerceAtLeast(0)),
                        startSec = intent.startSec,
                        link = link,
                    )),
                )
            }
            ExIntent.OpenShowSettings -> ui = ui.copy(sheet = ExSheet.ShowSettings)
            ExIntent.OpenChapters -> ui = ui.copy(sheet = ExSheet.Chapters)
            ExIntent.OpenSpeed -> ui = ui.copy(sheet = ExSheet.Speed)
            ExIntent.OpenSleep -> ui = ui.copy(sheet = ExSheet.Sleep)
            is ExIntent.Toast -> vm.toast(intent.message)
            ExIntent.ExportExcerptsMarkdown -> excerptMdTicket += 1
            ExIntent.ShareLineSystem -> {
                val ls = ui.lineShare
                if (ls == null) {
                    ui = ui.copy(sheet = ExSheet.None)
                    return
                }
                val quote = buildString {
                    append("“").append(ls.en.trim()).append("”")
                    if (ls.zh.isNotBlank()) append("\n").append(ls.zh.trim())
                    val source = listOf(ls.showName, ls.episodeTitle).filter { it.isNotBlank() }.joinToString(" · ")
                    if (source.isNotBlank()) append("\n— ").append(source).append(" · ").append(ls.clock)
                    if (ls.link.isNotBlank()) append("\n").append(ls.link)
                }
                sharePayload = quote
                shareTicket += 1
                ui = ui.copy(sheet = ExSheet.None, shareId = null, share = null, extras = ui.extras.copy(lineShare = null))
            }
                        ExIntent.ExtendSleep -> vm.extendSleep(5)
            is ExIntent.SpeedStep -> vm.cycleSpeedForCurrentStep(intent.delta)
            is ExIntent.SetShowQuery -> ui = ui.copy(extras = ui.extras.copy(showQuery = intent.query))
            is ExIntent.SetShowPinned -> ui.showId?.let { id -> vm.updateShowPrefs(id) { it.copy(pinned = intent.pinned) } }
            is ExIntent.SetShowSpeedOverride -> {
                val sid = ui.showId ?: return
                val v = intent.speed?.coerceIn(0.5f, 3f)?.let { Math.round(it * 10f) / 10f }
                vm.updateShowPrefs(sid) { it.copy(speed = v) }
                if (vm.currentEpisode()?.showId == sid && v != null) vm.setSpeedForCurrent(v)
            }
            is ExIntent.SetShowAutoDownload -> ui.showId?.let { id -> vm.updateShowPrefs(id) { it.copy(autoDownload = intent.on) } }
            is ExIntent.SetShowNotifyNew -> ui.showId?.let { id -> vm.updateShowPrefs(id) { it.copy(notifyNew = intent.on) } }
            is ExIntent.SetShowQueueFirst -> ui.showId?.let { id -> vm.updateShowPrefs(id) { it.copy(queueFirst = intent.on) } }
            is ExIntent.MarkShowPlayed -> {
                val sid = ui.showId ?: return
                val ids = vm.episodesOf(sid).take(ui.showLimit).map { it.id }
                vm.setEpisodesPlayed(ids, intent.played)
            }
            is ExIntent.SetSkipSilence -> vm.applySkipSilence(intent.on)
            is ExIntent.SetLoudnessBoost -> vm.applyLoudnessBoost(intent.on)
            is ExIntent.SetSleepFade -> vm.applySleepFade(intent.on)
            is ExIntent.SetDownloadAutoDelete -> vm.applyDownloadAutoDelete(intent.on)
            is ExIntent.SetDownloadKeepLatest -> vm.applyDownloadKeepLatest(intent.count)
            is ExIntent.SetDownloadChargingOnly -> vm.applyDownloadChargingOnly(intent.on)
            is ExIntent.SetQueueAutoDownload -> vm.applyQueueAutoDownload(intent.on)
            is ExIntent.SetNewEpisodeNotify -> vm.applyNewEpisodeNotify(intent.on)
            ExIntent.ConfirmClearDownloads -> vm.clearDownloads()
            is ExIntent.SetAppearance -> ExpressivePrefs.setAppearance(app, intent.mode)
            is ExIntent.SetPlayerStyle -> ExpressivePrefs.setPlayerStyle(app, intent.style)
            is ExIntent.SetLyricStyle -> ExpressivePrefs.setLyricStyle(app, intent.style)
            is ExIntent.SetGlass -> toggleGlass(intent.on)
            is ExIntent.SetGlassStrength -> ExpressivePrefs.setGlassStrength(app, intent.value)
            is ExIntent.SetMotion -> ExpressivePrefs.setMotion(app, intent.on)
            is ExIntent.SetMatter -> ExpressivePrefs.setMatter(app, intent.on)
            is ExIntent.SetDynamicColor -> ExpressivePrefs.setDynamicColor(app, intent.on)
            ExIntent.Back -> back()
            else -> Unit
        }
    }

    /** 视频 / 发现 / 榜单 / 年度档案几段大分支独立成函数，给 `send` 的 JVM 方法体留出余量。 */
    private fun openVideo(requestedId: String?) {
        val id = requestedId ?: vm.currentEpisode()?.id
        if (!vm.moduleVideo) {
            vm.toast("视频播放模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        if (id == null) {
            vm.toast("当前没有正在播放的单集")
            return
        }
        val from = if (ui.view == ExView.Video) ui.videoReturn else ui.view
        ui = ui.copy(
            view = ExView.Video,
            videoId = id,
            videoReturn = from,
            sheet = ExSheet.None,
            lineTarget = null,
        )
    }

    private fun openDiscover() {
        if (!vm.moduleDiscover) {
            vm.toast("发现模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        if (ui.view != ExView.Discover) subReturn = ui.view
        vm.cancelChartPreview()
        ui = ui.copy(
            view = ExView.Discover,
            sheet = ExSheet.None,
            chartOpen = false,
            chartPreviewId = null,
            chartPreviewDetail = null,
            yearPreview = null,
        )
        // 发现页「排行榜」直接用真实在线榜单：进页即拉一次（没数据、没在加载、没出错时）。
        if (!vm.chartLoading && vm.chartEntries.isEmpty() && vm.chartError == null) vm.loadChart()
        // 发现页「年度榜单」每次进入都换一批随机节目；首次还没有档案时等加载完成再抽。
        val archiveNow = vm.yearEndController.cached() ?: ui.yearEndArchive
        val shuffled = archiveNow?.let { pickDiscoverYearEndShows(it, ui.discoverRandomShows) }.orEmpty()
        if (shuffled.isNotEmpty()) ui = ui.copy(discoverRandomShows = shuffled)
        // 发现页「年度榜单」入口要显示年份范围与原榜数：进页即加载/同步档案（一次进程）。
        val cached = vm.yearEndController.cached()
        if (cached != null) {
            if (ui.yearEndArchive == null) ui = ui.copy(yearEndArchive = cached)
            vm.syncYearEndArchive(cached) { newer -> ui = ui.copy(yearEndArchive = newer) }
        } else {
            vm.loadYearEndArchive { loaded ->
                if (loaded != null) {
                    ui = ui.copy(
                        yearEndArchive = loaded,
                        discoverRandomShows = pickDiscoverYearEndShows(loaded, ui.discoverRandomShows),
                    )
                }
                vm.syncYearEndArchive(loaded ?: vm.yearEndController.cached()) { newer ->
                    ui = ui.copy(yearEndArchive = newer)
                }
            }
        }
    }

    private fun openChart() {
        if (!vm.moduleDiscover) {
            vm.toast("发现模块已关闭，可在设置 → 模块开关重新开启")
            return
        }
        // 对齐经典 openDiscover(chart = true)：无论从哪页（发现页 / 底栏长按菜单）都切到发现页再开榜单浮层。
        vm.cancelChartPreview()
        ui = ui.copy(
            view = ExView.Discover,
            sheet = ExSheet.None,
            dockMenu = null,
            chartOpen = true,
            chartPreviewId = null,
            chartPreviewDetail = null,
        )
        // 与经典 ChartSheet 的 LaunchedEffect 同口径：没数据、没在加载、没出错时才自动拉一次
        if (!vm.chartLoading && vm.chartEntries.isEmpty() && vm.chartError == null) vm.loadChart()
    }

    private fun openYearEnd() {
        val cached = vm.yearEndController.cached()
        ui = ui.copy(
            view = ExView.YearEnd,
            sheet = ExSheet.None,
            chartOpen = false,
            chartPreviewId = null,
            chartPreviewDetail = null,
            dockMenu = null,
            yearPreview = null,
            yearEndArchive = cached,
            yeAllYears = false,
            yeYear = 0,
            yeListId = "",
            yeSection = 0,
            yeLanguage = "",
            yeSourceType = "",
            extras = ui.extras.copy(yeSubject = "show"),
        )
        if (cached != null) {
            vm.syncYearEndArchive(cached) { newer -> ui = ui.copy(yearEndArchive = newer) }
        } else {
            vm.loadYearEndArchive { loaded ->
                if (loaded != null) {
                    ui = ui.copy(yearEndArchive = loaded)
                }
                vm.syncYearEndArchive(loaded ?: vm.yearEndController.cached()) { newer ->
                    ui = ui.copy(yearEndArchive = newer)
                }
            }
        }
    }

    /** 电台目录国家/语言筛选：打开选择浮层 / 写入筛选值；独立成函数，避免撑大 [send] 的字节码。 */
    private fun handleRadioFilterIntent(intent: ExIntent): Boolean = when (intent) {
        ExIntent.OpenRadioCountryFilter -> {
            ui = ui.copy(sheet = ExSheet.RadioCountry)
            true
        }
        ExIntent.OpenRadioLanguageFilter -> {
            ui = ui.copy(sheet = ExSheet.RadioLanguage)
            true
        }
        is ExIntent.SetRadioCountry -> {
            val code = intent.code.trim().uppercase()
            val lang = ui.radioLanguage
            ui = ui.copy(extras = ui.extras.copy(radioCountryCode = code), sheet = ExSheet.None)
            vm.setRadioFilter(code, lang)
            true
        }
        is ExIntent.SetRadioLanguage -> {
            val lang = intent.language.trim().lowercase()
            val code = ui.radioCountryCode
            ui = ui.copy(extras = ui.extras.copy(radioLanguage = lang), sheet = ExSheet.None)
            vm.setRadioFilter(code, lang)
            true
        }
        ExIntent.ClearRadioFilter -> {
            ui = ui.copy(extras = ui.extras.copy(radioCountryCode = "", radioLanguage = ""))
            vm.setRadioFilter("", "")
            true
        }
        else -> false
    }

    /** 设置 · 我的主题意图独立分派，避免主 `send` 字节码继续膨胀超过 JVM 方法上限。 */
    private fun handleThemeIntent(intent: ExIntent): Boolean {
        when (intent) {
            ExIntent.ImportTheme -> themeImportTicket += 1
            is ExIntent.ActivateCustomTheme -> if (!ThemeStore.activate(app, intent.id)) {
                vm.toast(ThemeStore.lastError ?: "启用主题失败")
            }
            ExIntent.DeactivateCustomTheme -> ThemeStore.deactivate(app)
            is ExIntent.DeleteCustomTheme -> if (!ThemeStore.remove(app, intent.id)) {
                vm.toast(ThemeStore.lastError ?: "删除主题失败")
            }
            is ExIntent.ExportCustomTheme -> {
                val payload = if (intent.bundle) {
                    ThemeStore.exportBundle(app, intent.id)?.let {
                        ThemeExportPayload("${intent.id}.zip", it, true)
                    }
                } else {
                    ThemeStore.exportJson(app, intent.id)?.let {
                        ThemeExportPayload("${intent.id}.json", it.toByteArray(Charsets.UTF_8), false)
                    }
                }
                if (payload == null) {
                    vm.toast(ThemeStore.lastError ?: "导出主题失败")
                } else {
                    themeExportPayload = payload
                    themeExportTicket += 1
                }
            }
            is ExIntent.UpdateCustomTheme -> {
                val result = ThemeStore.updateThemeJson(app, intent.id, intent.json)
                if (!result.ok) vm.toast(result.error ?: "保存主题失败")
            }
            is ExIntent.AddThemeAsset -> {
                pendingAssetThemeId = intent.id
                themeAssetTicket += 1
            }
            is ExIntent.RemoveThemeAsset -> if (!ThemeStore.removeAsset(app, intent.id, intent.path)) {
                vm.toast(ThemeStore.lastError ?: "移除资源失败")
            }
            is ExIntent.CleanupThemeAssets -> {
                val removed = ThemeStore.removeUnusedAssets(app, intent.id)
                vm.toast("已清理 $removed 个未引用资源")
            }
            is ExIntent.ShareCustomTheme -> {
                val theme = ThemeStore.theme(intent.id)
                if (theme == null) {
                    vm.toast("找不到主题")
                } else {
                    val preferDark = (app.resources.configuration.uiMode and
                        android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                        android.content.res.Configuration.UI_MODE_NIGHT_YES
                    val ok = runCatching { ThemeShareCard.buildAndShare(app, theme, preferDark) }.getOrDefault(false)
                    if (!ok) vm.toast("生成主题预览卡失败")
                }
            }
            ExIntent.DismissThemeError -> ThemeStore.clearError()
            else -> return false
        }
        return true
    }

    /** 插件化音源意图单独分发，避免主 send 方法超过 JVM 64KB 字节码上限。 */
    private fun handleAudioIntent(intent: ExIntent): Boolean {
        return when (intent) {
            ExIntent.OpenAudioSources -> {
            if (!vm.mediaHomeController.available) return true
            subReturn = ui.view
            ui = ui.copy(view = ExView.AudioSources, sheet = ExSheet.None)
            vm.mediaHomeController.ensureHome()
            true
        }
        ExIntent.OpenMedia -> {
            // 音乐插件关闭时入口不渲染也不可达；运行时落下事件直接吞掉，不回退到「音源」占位页。
            if (!vm.mediaHomeController.available) return true
            ui = ui.copy(view = ExView.Media, sheet = ExSheet.None)
            vm.mediaHomeController.ensureHome()
            true
        }
        is ExIntent.SetAudioQuery -> {
            if (!vm.mediaHomeController.available) return true
            ui = ui.copy(extras = ui.extras.copy(audioQuery = intent.query))
            true
        }
        is ExIntent.SetAudioPluginFilter -> {
            if (!vm.mediaHomeController.available) return true
            ui = ui.copy(extras = ui.extras.copy(audioPluginFilter = intent.pluginId))
            if (ui.extras.audioQuery.isNotBlank()) {
                vm.audioSourcesController.search(ui.extras.audioQuery, ui.extras.audioPluginFilter, ui.extras.audioMediaFilter)
            }
            true
        }
        is ExIntent.SetAudioMediaFilter -> {
            if (!vm.mediaHomeController.available) return true
            val media = intent.media
            val validIds = vm.audioSourcePlugins
                .filter { media.isEmpty() || it.audioSource?.media == media }
                .mapTo(HashSet()) { it.id }
            val nextFilter = ui.extras.audioPluginFilter.takeIf { it.isEmpty() || it in validIds }.orEmpty()
            ui = ui.copy(extras = ui.extras.copy(audioMediaFilter = media, audioPluginFilter = nextFilter))
            if (ui.extras.audioQuery.isNotBlank()) {
                vm.audioSourcesController.search(ui.extras.audioQuery, ui.extras.audioPluginFilter, ui.extras.audioMediaFilter)
            }
            true
        }
        ExIntent.SearchAudioSources -> {
            if (!vm.mediaHomeController.available) return true
            vm.audioSourcesController.search(ui.extras.audioQuery, ui.extras.audioPluginFilter, ui.extras.audioMediaFilter)
            true
        }
        is ExIntent.OpenAudioWork -> {
            if (!vm.mediaHomeController.available) return true
            vm.audioSourcesController.openWork(intent.pluginId, intent.workId)
            true
        }
        ExIntent.CloseAudioDetail -> {
            if (!vm.mediaHomeController.available) return true
            vm.audioSourcesController.closeDetail()
            true
        }
        is ExIntent.PlayAudioTrack -> {
            if (!vm.mediaHomeController.available) return true
            vm.audioSourcesController.playTrack(intent.pluginId, intent.workId, intent.trackId)
            true
        }
        else -> false
        }
    }

    /** 音乐插件关闭后收拢仍停留在音乐相关界面上的状态：关账号面板、清音乐范围、离开音乐/音源/音乐播放页。 */
    fun onMediaPluginDisabled() {
        vm.closeMediaDetail()
        var next = ui
        if (next.sheet == ExSheet.MediaAccount) next = next.copy(sheet = ExSheet.None)
        if (next.searchScope.isMusicScope) next = next.copy(searchScope = ExSearchScope.All)
        val blockedReturn = { view: ExView ->
            view == ExView.Media || view == ExView.AudioSources || view == ExView.Player || view == ExView.Transcript
        }
        when {
            next.view == ExView.Media || next.view == ExView.AudioSources -> {
                next = next.copy(view = ExView.Home, sheet = ExSheet.None)
            }
            next.view == ExView.Player && vm.currentEpisode() == null -> {
                val ret = next.playerReturn.takeUnless(blockedReturn) ?: ExView.Home
                next = next.copy(view = ret, sheet = ExSheet.None)
            }
            next.view == ExView.Transcript && vm.currentEpisode() == null -> {
                val ret = next.trReturn.takeUnless(blockedReturn) ?: ExView.Home
                next = next.copy(view = ret, sheet = ExSheet.None, trRadioLyrics = false)
            }
        }
        ui = next
    }

    /** 分享面板一行完成后：收起面板并提示（空文案不提示）。 */
    private fun finishShare(message: String) {
        ui = ui.copy(sheet = ExSheet.None, shareId = null, share = null)
        if (message.isNotBlank()) vm.toast(message)
    }

    /** 拉电台目录；「收藏」「我的电台」都是本机列表（VM 约定不联网加载），不发请求。 */
    private fun loadRadio(category: String, force: Boolean = false) {
        if (category != ExRadioCat.Favorites.key && category != ExRadioCat.Mine.key) vm.loadRadio(category, force)
    }

    /** 意图只带 id：从当前列表（收藏分类看收藏列表）和活动台里找回真实条目。 */
    private fun station(id: String): RadioStation? {
        if (ui.radioCategory == ExRadioCat.Favorites.key) {
            vm.radioFavorites.firstOrNull { it.id == id }?.let { return it }
        }
        vm.radioCustomStations.firstOrNull { it.id == id }?.let { return it }
        return vm.radioStations.firstOrNull { it.id == id }
            ?: vm.radioFavorites.firstOrNull { it.id == id }
            ?: vm.activeStation?.takeIf { it.id == id }
    }

    /**
     * 上/下一集：当前集在手动队列（[AppViewModel.queueIds]）里时先按队列顺序找相邻可播集，
     * 队列到头 / 不在队列里 / 相邻集无音频时退回 VM 既定语义 [AppViewModel.skipEpisode]（本节目内切集）。
     */
    private fun skipEpisode(delta: Int) {
        val s = state
        // 音乐单集：上一首 / 下一首交给音乐首页队列与播放模式，不落进播客节目内切集。
        if (isMediaId(s.nowPlayingId)) {
            if (delta >= 0) vm.mediaHomeController.playNext() else vm.mediaHomeController.playPrevious()
            return
        }
        if (s.shuffle && delta > 0) {
            val pool = (s.queue + s.episodes)
                .distinctBy { it.id }
                .filter { it.id != s.nowPlayingId && it.episode.hasAudio }
            val pick = pool.randomOrNull()
            if (pick != null) {
                vm.playEpisode(pick.episode)
                return
            }
        }
        val targetId = ExpressiveMapping.queueNeighbor(vm.queueIds, s.nowPlayingId, delta) { id ->
            s.episode(id)?.episode?.hasAudio == true
        }
        val target = targetId?.let { s.episode(it) }
        if (target != null && target.episode.hasAudio) vm.playEpisode(target.episode) else vm.skipEpisode(delta)
    }

    /**
     * 液态玻璃开关复用主设置里的 `glassQuality` 档位：关时记下当前非 OFF 档位再写 OFF，
     * 开时恢复上次记下的档位（没记过或已失效 → 自动档，由设备能力收敛）；
     * 强度（0–100）单独存 ExpressivePrefs，关开关不丢值，重开沿用。
     */
    private fun toggleGlass(on: Boolean) {
        val current = vm.glassQualityMode
        if (on) {
            val restore = ExpressivePrefs.lastGlassQuality(app)
            val valid = restore != null && GlassQuality.fromKey(restore).key == restore
            vm.applyGlassQuality(if (valid) restore!! else GlassQuality.AUTO.key)
        } else {
            ExpressivePrefs.setLastGlassQuality(app, current.key)
            vm.applyGlassQuality(GlassQuality.OFF.key)
        }
    }

    private fun openEpisode(intent: ExIntent.PlayEpisode) {
        val target = state.episode(intent.id) ?: return
        if (vm.playbackState.currentMediaId != target.id && target.episode.hasAudio) {
            // 交给既有起播编排：断点续播、已下载文件优先、进度落库都在 VM 内完成
            startPlayPending()
            vm.playEpisode(target.episode)
        }
        val ret = if (ui.view == ExView.Player) ui.playerReturn else ui.view
        ui = ui.copy(
            sheet = ExSheet.None,
            view = if (intent.openPlayer) ExView.Player else ui.view,
            playerReturn = if (intent.openPlayer) ret else ui.playerReturn,
            heroId = null,
            trLookup = false,
            word = null,
            shareId = null,
            share = null,
        )
    }

    private fun back() {
        val s = state
        ui = when {
            // 底栏长按菜单开着：返回键先收起菜单（与经典一致）
            s.dockMenu != null -> ui.copy(dockMenu = null)
            s.sheet != ExSheet.None -> ui.copy(sheet = ExSheet.None, lineTarget = null, word = null, shareId = null, share = null, extras = ui.extras.copy(lineShare = null), feedInput = "")
            // 电台直播播放页：收起并回到进来之前那一页（对齐经典关闭 RadioPlayerScreen）
            s.view == ExView.Player && s.radioPlayer != null -> {
                vm.closePlayer()
                ui.copy(view = s.playerReturn, sheet = ExSheet.None)
            }
            // 播客播放页：回到进来之前的页面（节目详情 / 发现 / 单集详情），不直接跳回首页
            s.view == ExView.Player -> ui.copy(view = s.playerReturn, sheet = ExSheet.None)
            s.view == ExView.Transcript && s.trFocus -> ui.copy(trFocus = false)
            // 年度榜单：节目预览浮层开着时（无论从年度档案还是发现页随机卡进入）先收浮层。
            s.yearPreview != null -> {
                vm.cancelYearEndPreview()
                ui.copy(yearPreview = null)
            }
            // 年度档案退回发现页时也重新抽一批年度榜单随机节目。
            s.view == ExView.YearEnd -> {
                val next = s.yearEndArchive?.let { pickDiscoverYearEndShows(it, s.discoverRandomShows) }.orEmpty()
                ui.copy(
                    view = ExView.Discover,
                    sheet = ExSheet.None,
                    yearPreview = null,
                    discoverRandomShows = next.ifEmpty { s.discoverRandomShows },
                )
            }
            // 字幕页查找到半：返回键先收起查找栏（保留页面），再退页面。
            s.view == ExView.Transcript && s.trSearchOpen -> ui.copy(trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
            // 搜索页的歌手 / 专辑详情：返回键先关闭详情回到搜索结果。
            s.view == ExView.Search && s.searchMedia.detail != null -> {
                vm.closeMediaDetail()
                ui
            }
            s.view == ExView.Transcript -> ui.copy(view = s.trReturn, trRadioLyrics = false, trFocus = false, trLookup = false, trJumpSec = null, trTab = ExTrTab.Text, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
            s.view == ExView.AudioSources && vm.audioSourcesController.detailWork != null -> {
                vm.audioSourcesController.closeDetail()
                ui
            }
            s.view == ExView.AudioSources -> ui.copy(view = subReturn, sheet = ExSheet.None)
            s.view == ExView.Media -> ui.copy(view = ExView.Home, sheet = ExSheet.None)
            // 离开统计视图时顺手收起明细选中态，下次进来回到默认「今天」
            s.view == ExView.Stats -> ui.copy(view = subReturn, sheet = ExSheet.None, statsDay = -1, statsDate = "")
            // 本地文件页内有浮层时先收浮层（录音浮层由录制状态驱动，不靠这一支）
            s.view == ExView.LocalFiles && s.localSheet != ExLocalSheet.None -> ui.copy(localSheet = ExLocalSheet.None)
            // 节目详情：回到进来之前那一页（发现 / 搜索 / 首页 / 单集详情），清掉详情持有
            s.view == ExView.ShowDetail -> ui.copy(view = s.showReturn, showId = null, showDetail = null, sheet = ExSheet.None)
            // 视频页：回到进来之前那一页（单集详情 / 播放页 / 首页），清掉舞台与字幕浮层持有
            s.view == ExView.Video -> ui.copy(
                view = s.videoReturn,
                videoId = null,
                lineTarget = null,
                sheet = ExSheet.None,
            )
            // 学习卡片页：回到进来之前那一页
            s.view == ExView.Cards -> ui.copy(view = s.cardsReturn, sheet = ExSheet.None)
            // 单集详情：回到进来之前那一页（播放页等），清掉详情持有
            s.view == ExView.EpisodeDetail -> ui.copy(view = s.episodeReturn, episodeId = null, episodeDetail = null, sheet = ExSheet.None)
            // 发现页：榜单节目预览 / 排行榜浮层逐层收起（封面卡进入只开预览，不叠列表）。
            s.view == ExView.Discover && s.chartPreviewId != null -> {
                vm.cancelChartPreview()
                ui.copy(chartPreviewId = null, chartPreviewDetail = null)
            }
            s.view == ExView.Discover && s.chartOpen -> {
                vm.cancelChartPreview()
                ui.copy(chartOpen = false, chartPreviewId = null, chartPreviewDetail = null)
            }
            // 全部节目页：从发现进来，返回回发现页
            s.view == ExView.AllShows -> ui.copy(view = ExView.Discover, sheet = ExSheet.None, allShows = emptyList())
            // 更新日历：回到进来之前的页面，月份 / 选中日复位到「今天」
            s.view == ExView.Calendar -> ui.copy(
                view = subReturn, sheet = ExSheet.None,
                calendarMonth = -1, calendarDayMs = -1L,
            )
            // 我的播客：回到进来之前的页面（通常是我的/首页）并清空持有；再进来从「全部」重新开始
            s.view == ExView.Library -> ui.copy(
                view = subReturn, sheet = ExSheet.None,
                libraryChip = ExLibChip.All, libraryQuery = "", library = emptyList(), feedInput = "",
            )
            s.view != ExView.Home -> {
                vm.cancelChartPreview()
                ui.copy(
                    view = subReturn.takeIf { it != s.view } ?: ExView.Home,
                    sheet = ExSheet.None,
                    chartOpen = false,
                    chartPreviewId = null,
                    chartPreviewDetail = null,
                    episodeId = null,
                    episodeDetail = null,
                )
            }
            else -> ui
        }
    }
}

/** 组合入口：桥接 [AppViewModel] 到表现力主题；整屏由主题接管（含返回键与系统栏图标）。 */
@Composable
fun ExpressiveThemeHost(
    vm: AppViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val bridge = remember(vm, appContext) { ExpressiveBridge(vm, appContext) }
    DisposableEffect(bridge) {
        onDispose { bridge.release() }
    }
    val sysDark = isSystemInDarkTheme()
    val state = bridge.state.copy(systemDark = sysDark)

    // 应用更新：从「安装未知应用」授权页回到前台时自动继续安装，并按 24h 节流补一次自动检查。
    val updateLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(updateLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.onAppForegroundForUpdate()
        }
        updateLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { updateLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 通知 / 快捷方式 / 小组件直达：ViewModel 记一次 tick 与目标页，宿主消费一次。
    LaunchedEffect(vm.deepLinkTick) {
        vm.deepLinkTarget?.let { bridge.handleDeepLink(it) }
    }

    // 音乐插件被关闭/卸载：收起音乐页、账号面板、音乐搜索范围与音乐播放页，界面不再保留入口。
    LaunchedEffect(state.extras.mediaHomeAvailable) {
        if (!state.extras.mediaHomeAvailable) bridge.onMediaPluginDisabled()
    }

    // 进入播放页 / 文字稿视图时按当前集加载文字稿（复用既有 TranscriptCacheController，不重复造缓存）。
    // 播放页歌词条直接读当前集文字稿：不在这里预加载的话，只有进过文字稿后歌词才会出现。
    // 搜索页：关键词变化时异步检索本机已缓存文字稿（逐字稿 / 译文），结果随状态重组刷新。
    LaunchedEffect(state.view, state.searchQuery) {
        bridge.refreshTranscriptSearch()
    }
    LaunchedEffect(state.view, state.nowPlayingId) {
        if ((state.view == ExView.Transcript || state.view == ExView.Player) && vm.moduleTranscript) {
            state.nowPlayingId?.let { vm.ensureTranscript(it) }
        }
    }
    // 进入学习卡片页：与经典 PluginCardsScreen 的 LaunchedEffect 同口径——先确保当前集文字稿已加载。
    LaunchedEffect(state.view, state.cards?.episodeId) {
        if (state.view == ExView.Cards) {
            state.cards?.episodeId?.let { vm.ensureTranscript(it) }
        }
    }

    // 进入单集详情时补齐章节与文字稿、重置本集问答（与经典 EpisodeScreen 的 LaunchedEffect 同口径）
    LaunchedEffect(state.view, state.episodeId) {
        if (state.view == ExView.EpisodeDetail) {
            val id = state.episodeId ?: return@LaunchedEffect
            vm.ensureChapters(id)
            vm.ensureTranscript(id)
            vm.resetAsk(id)
        }
    }

    // 进入视频页：与经典 VideoScreen 的 LaunchedEffect 同口径——先加载字幕，有视频流时从当前进度起播视频。
    LaunchedEffect(state.view, state.videoId) {
        if (state.view == ExView.Video) {
            val id = state.videoId ?: return@LaunchedEffect
            val ep = vm.episode(id) ?: return@LaunchedEffect
            vm.ensureTranscript(id)
            if (ep.hasVideo) vm.playVideo(ep)
        }
    }

    // 电台完整目录因系统内存压力被释放（RadioController.trimMemory）：停留在电台页时等宿主回到前台
    // RESUMED 再按标记重新加载（磁盘缓存仍热，不联网）；加载开始会把标记清掉，不会循环触发。
    // 不能不等生命周期：释放大多发生在退后台，此时组合仍会响应状态变化，立即重载会在后台把 3.8 万目录重新读回堆上。
    val hostLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state.view, state.radioCatalogReleased, hostLifecycle) {
        if (state.view == ExView.Radio && state.radioCatalogReleased) {
            awaitResumed(hostLifecycle)
            vm.loadRadio(state.radioCategory)
        }
    }

    // 视频舞台的真实画面：仅播放服务已连接且停在视频页时把 media3 Player 交给 PlayerView；
    // connected 变化才触发重组，不随 500ms 进度 tick 抖动。
    val playbackConnected by remember(vm) { derivedStateOf { vm.playbackState.connected } }
    val videoPlayer = if (state.view == ExView.Video && playbackConnected) vm.player() else null

    // 低音包络来源：正在播放且播放服务已透出音频会话号时挂真实 Visualizer；否则交给合成包络。
    val bassSource = remember(state.isPlaying, state.nowPlayingId) {
        if (!state.isPlaying) {
            null
        } else {
            val sessionId = runCatching { PlaybackService.audioSessionId }.getOrDefault(0)
            if (sessionId != 0) VisualizerBass(sessionId) else null
        }
    }
    DisposableEffect(bassSource) {
        onDispose { bassSource?.close() }
    }

    // 系统栏图标与 SimpMusic 对齐：全局按主题明暗切换；Apple 播放/字幕页恒为暗底，亮色主题也给浅色图标。
    // 状态栏/导航栏保持透明并关闭系统对比度蒙版，让页面内容真正铺到系统栏下方。
    val view = LocalView.current
    val dark = state.dark
    val useLightIcons = exUseLightSystemBarIcons(dark, state.playerStyle, state.view)
    // 歌词「沉浸」样式：整页歌词时隐藏系统状态栏（上滑临时唤出），让歌词真正铺到屏幕顶部。
    // 这里在 ExpressiveApp 之外，读不到其内部的 CompositionLocal，直接取 RemoteGalleryStore 的当前远程样式。
    val lyricPage = state.view == ExView.Transcript && (state.trRadioLyrics || state.mediaPlayMode != null)
    val galleryState = RemoteGalleryStore.state
    val immersiveLyric = lyricPage && effectiveExLyricStyle(
        galleryState.lyricPreset,
        state.lyricStyle,
        effectiveExPlayerStyle(galleryState.playerPreset, state.playerStyle),
    ) == ExLyricStyle.Immersive
    DisposableEffect(dark, useLightIcons, immersiveLyric) {
        val window = (view.context as? Activity)?.window ?: view.context.findActivity()?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            @Suppress("DEPRECATION")
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
        }
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = !useLightIcons
        controller?.isAppearanceLightNavigationBars = !useLightIcons
        if (immersiveLyric) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.statusBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.statusBars())
            controller?.isAppearanceLightStatusBars = false
            controller?.isAppearanceLightNavigationBars = false
        }
    }

    BackHandler(enabled = bridge.canGoBack) { bridge.send(ExIntent.Back) }

    // 摘录本「导出」：系统保存框由宿主拉起，选好落点后交给既有 exportExcerptsToUri 写 JSON。
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) vm.exportExcerptsToUri(uri)
    }
    LaunchedEffect(bridge.exportTicket) {
        if (bridge.exportTicket > 0) exportLauncher.launch("myt-excerpts.json")
    }
    val excerptMdScope = rememberCoroutineScope()
    val excerptMdLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri != null) {
            val md = vm.excerpts.joinToString("\n\n") { e ->
                val lines = e.text.trim().lines().joinToString("\n") { "> $it" }
                val src = listOf(e.title, e.showName).filter { it.isNotBlank() }.joinToString(" · ")
                val range = ExFormat.chapterClock(e.start.toInt().coerceAtLeast(0)) + "–" + ExFormat.chapterClock(e.end.toInt().coerceAtLeast(0))
                "> $lines\n>\n> — $src · $range"
            }.let { body -> if (body.isBlank()) "" else "# 摘录\n\n$body\n" }
            excerptMdScope.launch {
                val ok = SafTextWriter.writeText(appContext, uri, md)
                vm.toast(if (ok) "已导出 Markdown" else "导出失败")
            }
        }
    }
    LaunchedEffect(bridge.excerptMdTicket) {
        if (bridge.excerptMdTicket > 0) excerptMdLauncher.launch("myt-excerpts.md")
    }

    // 字幕页「更多」· 导出文字稿：按待写文件名后缀拉起系统「保存为 SRT / JSON」框，选好落点后写盘并提示
    // （对齐经典 ReaderScreen 的 exportSrtLauncher / exportJsonLauncher + SafTextWriter.writeText）。
    val exportScope = rememberCoroutineScope()
    val finishTranscriptExport: (Uri?) -> Unit = { uri ->
        if (uri != null) {
            val name = bridge.transcriptExportName
            val text = bridge.transcriptExportText
            exportScope.launch {
                val ok = SafTextWriter.writeText(appContext, uri, text)
                vm.toast(if (ok) "已导出 $name" else "导出文字稿失败")
            }
        }
    }
    val transcriptSrtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/x-subrip"),
    ) { uri -> finishTranscriptExport(uri) }
    val transcriptJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> finishTranscriptExport(uri) }
    LaunchedEffect(bridge.transcriptExportTicket) {
        if (bridge.transcriptExportTicket > 0) {
            val name = bridge.transcriptExportName
            if (name.endsWith(".json")) transcriptJsonLauncher.launch(name) else transcriptSrtLauncher.launch(name)
        }
    }

    // 本地文件：系统音频多选器；录一段先查麦克风权限，未授权就申请，拒绝时给出提示。
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.importLocalAudio(uris)
    }
    val recordPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startLocalRecording() else vm.toast("需要麦克风权限才能录音")
    }
    LaunchedEffect(bridge.pickAudioTicket) {
        if (bridge.pickAudioTicket > 0) audioPicker.launch(arrayOf("audio/*"))
    }
    // 添加订阅浮层「从 OPML 导入」：系统文件选择框（OPML 后缀的 mime 不统一，放开 */*），选完交既有导入逻辑。
    val opmlPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importOpmlFromUri(uri)
    }
    LaunchedEffect(bridge.opmlTicket) {
        if (bridge.opmlTicket > 0) opmlPicker.launch(arrayOf("*/*"))
    }
    // 设置 · 订阅与 RSS：导出 OPML（系统保存框，选好落点交 exportOpmlToUri 写文件）。
    val opmlExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/x-opml"),
    ) { uri -> if (uri != null) vm.exportOpmlToUri(uri) }
    LaunchedEffect(bridge.opmlExportTicket) {
        if (bridge.opmlExportTicket > 0) opmlExportLauncher.launch("myt-subscriptions.opml")
    }
    // 设置 · 数据：导出全部数据（JSON）/ 收听记录（CSV）/ 笔记与书签（Markdown）、导入 JSON 合并。
    val jsonExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) vm.exportToUri(uri) }
    val csvExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> if (uri != null) vm.exportListenCsvToUri(uri) }
    val mdExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri -> if (uri != null) vm.exportNotesMarkdownToUri(uri) }
    val jsonImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.importFromUri(uri) }
    LaunchedEffect(bridge.jsonExportTicket) {
        if (bridge.jsonExportTicket > 0) jsonExportLauncher.launch("myt-sync.json")
    }
    LaunchedEffect(bridge.csvExportTicket) {
        if (bridge.csvExportTicket > 0) csvExportLauncher.launch("myt-listen-log.csv")
    }
    LaunchedEffect(bridge.mdExportTicket) {
        if (bridge.mdExportTicket > 0) mdExportLauncher.launch("myt-notes-bookmarks.md")
    }
    LaunchedEffect(bridge.importJsonTicket) {
        if (bridge.importJsonTicket > 0) jsonImportLauncher.launch(arrayOf("*/*"))
    }
    // 设置 · 我的主题：导入 theme.json 或主题包 zip；导出单文件 JSON / 带资源 zip。
    val themeScope = rememberCoroutineScope()
    val themeImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) themeScope.launch { bridge.importThemeFromUri(uri) } }
    LaunchedEffect(bridge.themeImportTicket) {
        if (bridge.themeImportTicket > 0) {
            themeImportLauncher.launch(arrayOf("application/json", "application/zip", "*/*"))
        }
    }
    val themeAssetLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) themeScope.launch { bridge.addThemeAssetFromUri(uri) } }
    LaunchedEffect(bridge.themeAssetTicket) {
        if (bridge.themeAssetTicket > 0) themeAssetLauncher.launch(arrayOf("image/*", "*/*"))
    }
    val themeJsonExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) themeScope.launch {
            val ok = SafTextWriter.writeBytes(appContext, uri, bridge.themeExportBytes)
            vm.toast(if (ok) "已导出主题" else "导出主题失败")
        }
    }
    val themeZipExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) themeScope.launch {
            val ok = SafTextWriter.writeBytes(appContext, uri, bridge.themeExportBytes)
            vm.toast(if (ok) "已导出主题包" else "导出主题包失败")
        }
    }
    LaunchedEffect(bridge.themeExportTicket) {
        if (bridge.themeExportTicket > 0) {
            if (bridge.themeExportIsBundle) themeZipExportLauncher.launch(bridge.themeExportName)
            else themeJsonExportLauncher.launch(bridge.themeExportName)
        }
    }
    LaunchedEffect(bridge.recordTicket) {
        if (bridge.recordTicket > 0) {
            val granted = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) vm.startLocalRecording() else recordPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(bridge.shareTicket) {
        if (bridge.shareTicket > 0) {
            val payload = bridge.shareText
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, payload)
            }
            runCatching { context.startActivity(Intent.createChooser(send, null)) }
        }
    }

    // 电台播放页歌词：在播歌曲变了就重新匹配（LRCLIB，经 VM）；同一「艺人|歌名」由桥接去重，空歌名清空歌词状态。
    val radioArtist = state.radioPlayer?.nowArtist.orEmpty()
    val radioTitle = state.radioPlayer?.nowTitle.orEmpty()
    LaunchedEffect(state.view, state.trRadioLyrics, radioArtist, radioTitle) {
        if (state.view == ExView.Player || (state.view == ExView.Transcript && state.trRadioLyrics)) {
            bridge.loadRadioLyrics(radioArtist, radioTitle)
        }
    }
    // 电台歌词 · 搜歌词：桥接受理提交后按计数挂起调 VM.searchRadioLyrics，结果写回 bridge.radioLyrics。
    LaunchedEffect(bridge.lyricSearchTicket) {
        if (bridge.lyricSearchTicket > 0) bridge.runRadioLyricSearch()
    }

    // 分享面板「生成分享卡」：宿主取封面 → 渲染 1080 卡并拉起系统分享（成功收面板，失败提示且保留面板）。
    LaunchedEffect(bridge.shareCardTicket) {
        if (bridge.shareCardTicket > 0) {
            val ep = vm.episode(bridge.shareCardEpisode) ?: return@LaunchedEffect
            val show = vm.show(ep.showId) ?: return@LaunchedEffect
            val cover = runCatching { vm.loadShowCover(show) }.getOrNull()?.asAndroidBitmap()
            val ok = runCatching {
                ShareCardRenderer.buildAndShare(context, ep, show, bridge.shareCardPosition, cover)
            }.getOrDefault(false)
            if (ok) bridge.dismissShare() else vm.toast("生成分享卡失败")
        }
    }

    // 生词本缺释义自动回填：词典接口异步查一次，只填空位，结果落盘后列表即时刷新。
    val vocabLookupTried = remember(vm) { mutableSetOf<String>() }
    LaunchedEffect(state.vocab) {
        state.vocab.filter { it.meaning.isBlank() && vocabLookupTried.add(it.word) }.forEach { v ->
            DictionaryLookup.define(v.word).onSuccess { meaning -> vm.fillVocabMeaning(v.word, meaning) }
        }
    }

    val artworkLoader = remember(vm) {
        object : ArtworkSource {
            override suspend fun load(url: String): ImageBitmap? = vm.chartArtwork(url)
        }
    }
    // 查词卡「用 Gemini 释义」：复用既有 aiDefineWord（生词释义走同一套 Gemini 调用与错误文案）。
    val defineWord = remember(vm) {
        val fn: suspend (ExWord) -> Result<String> = { w -> vm.aiDefineWord(w.word, w.sentenceEn, w.sentenceZh) }
        fn
    }
    // 打开查词卡自动查词：对齐 Windows smart_lookup（配置 AI 先 AI，失败/未配置退回英文词典）。
    val autoDefineWord = remember(vm) {
        val fn: suspend (ExWord) -> Result<String> = { w -> vm.smartDefineWord(w.word, w.sentenceEn, w.sentenceZh) }
        fn
    }
    CompositionLocalProvider(
        LocalExpressiveArtwork provides artworkLoader,
        LocalGlassQuality provides vm.glassQualityMode,
    ) {
        ExpressiveApp(
            state = state,
            send = bridge::send,
            modifier = modifier,
            bassSource = bassSource,
                        videoPlayer = videoPlayer,
            defineWord = defineWord,
            autoDefineWord = autoDefineWord,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * 主题界面状态（视图栈 / 浮层 / 搜索词 / 筛选）的进程内持有者。
 *
 * 进程存活期间：Activity 因系统明暗切换等配置变化重建时，当前停在哪个画面、搜索词、浮层不丢；
 * 视图/浮层不含业务数据，业务状态仍全部实时来自 [AppViewModel]。
 * 切回封面染主题或重新启用表现力主题时由 [ExpressivePrefs] 重置回首页。
 */
internal object ExpressiveUiHolder {
    var ui by mutableStateOf(ExUiState())
    fun reset() {
        ui = ExUiState()
    }
}

private fun exAppUpdateUi(s: AppUpdateUiState): ExUpdateUi {
    val phase = when (s.phase) {
        AppUpdatePhase.Idle -> ExUpdatePhase.Idle
        AppUpdatePhase.Checking -> ExUpdatePhase.Checking
        AppUpdatePhase.UpToDate -> ExUpdatePhase.UpToDate
        AppUpdatePhase.Available -> ExUpdatePhase.Available
        AppUpdatePhase.Downloading -> ExUpdatePhase.Downloading
        AppUpdatePhase.ReadyToInstall -> ExUpdatePhase.ReadyToInstall
        AppUpdatePhase.Failed -> ExUpdatePhase.Failed
    }
    val total = s.assetSizeBytes
    val progress = if (total > 0L) (s.downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val progressLabel = if (s.phase == AppUpdatePhase.Downloading) {
        val done = AppUpdateRules.formatBytes(s.downloadedBytes.coerceAtLeast(0L))
        if (total > 0L) "$done / ${AppUpdateRules.formatBytes(total)}" else done
    } else {
        ""
    }
    return ExUpdateUi(
        phase = phase,
        version = s.latestVersion,
        notes = s.notes,
        sizeLabel = if (total > 0L) AppUpdateRules.formatBytes(total) else "",
        progressLabel = progressLabel,
        progress = progress,
        error = s.error,
        autoCheck = s.autoCheck,
    )
}

private fun exAudioWork(w: AudioWork, pluginName: String) = ExAudioWork(
    pluginId = w.pluginId,
    pluginName = pluginName,
    id = w.id,
    title = w.title.ifBlank { "未命名" },
    artist = w.artist,
    album = w.album,
    cover = w.cover,
    stream = w.stream,
    durationLabel = exAudioDuration(w.durationSeconds),
)

private fun exAudioTrack(t: AudioTrack) = ExAudioTrack(
    pluginId = t.pluginId,
    workId = t.workId,
    id = t.id,
    title = t.title.ifBlank { "未命名" },
    artist = t.artist,
    durationLabel = exAudioDuration(t.durationSeconds),
    stream = t.stream,
)

private fun exAudioDuration(sec: Int?): String {
    if (sec == null || sec <= 0) return ""
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

/**
 * 挂起直到宿主生命周期回到前台 RESUMED：用于「退后台释放的资源等回前台再重建」，
 * 避免状态变化在后台立刻触发重活（组合在后台仍会响应状态写入）。
 */
private suspend fun awaitResumed(lifecycle: Lifecycle) {
    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
    suspendCancellableCoroutine { cont ->
        val observer = object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_RESUME) {
                    lifecycle.removeObserver(this)
                    if (cont.isActive) cont.resume(Unit)
                }
            }
        }
        lifecycle.addObserver(observer)
        cont.invokeOnCancellation { lifecycle.removeObserver(observer) }
    }
}

