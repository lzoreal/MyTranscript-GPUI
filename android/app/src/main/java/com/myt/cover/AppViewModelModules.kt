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
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myt.cover.data.CatalogRepository
import com.myt.cover.data.CacheInfo
import com.myt.cover.data.AtomicFiles
import com.myt.cover.data.ExternalFeedMapper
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
import com.myt.cover.data.DataExports
import com.myt.cover.data.InstalledPlugin
import com.myt.cover.data.PluginRules
import com.myt.cover.data.WebDavSecretStore
import com.myt.cover.data.LibraryRules
import com.myt.cover.data.LocalAudio
import com.myt.cover.data.LocalFilesCodec
import com.myt.cover.feature.playback.AndroidPlaybackCommands
import com.myt.cover.feature.ai.AIController
import com.myt.cover.feature.ai.AiEpisode
import com.myt.cover.feature.ai.AiPrefs
import com.myt.cover.feature.ai.AiState
import com.myt.cover.feature.ai.AndroidAiGateway
import com.myt.cover.feature.settings.AndroidBackupSyncGateway
import com.myt.cover.feature.downloads.AndroidDownloadsGateway
import com.myt.cover.feature.library.AndroidExternalFeedsGateway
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
import com.myt.cover.feature.library.LibraryResolver
import com.myt.cover.feature.playback.PlaybackFlowController
import com.myt.cover.feature.playback.SleepTimerState
import com.myt.cover.feature.playback.AndroidLiveAsrEngine
import com.myt.cover.feature.playback.AndroidTapLiveAsrEngine
import com.myt.cover.feature.playback.LiveAsrController
import com.myt.cover.feature.playback.LiveAsrState
import com.myt.cover.playback.LiveLine
import com.myt.cover.feature.settings.applySyncPrefsToControllers
import com.myt.cover.feature.settings.buildSyncSnapshot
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


    // ---------- 离线 ASR（Vosk，委托 AsrController） ----------
fun AppViewModel.downloadAsrModel(force: Boolean = false) = asrController.downloadModel(force)

fun AppViewModel.cancelAsrModelDownload() = asrController.cancelModelDownload()

fun AppViewModel.deleteAsrModel() = asrController.deleteModel()

fun AppViewModel.isTranscribing(episodeId: String): Boolean = asrController.isTranscribing(episodeId)

fun AppViewModel.transcribeOffline(episode: Episode) = asrController.transcribeOffline(episode.id)

fun AppViewModel.cancelTranscribe() = asrController.cancelTranscribe()

fun AppViewModel.hasAsrCache(episodeId: String): Boolean = asrController.hasAsrCache(episodeId)

    // ---------- 插件 ----------
    // ---------- 插件（委托 PluginController） ----------
fun AppViewModel.applyPluginCards(value: Boolean) = pluginController.applyCards(value)
fun AppViewModel.pluginSummary(): String = pluginController.summary()
fun AppViewModel.installPluginFromUri(uri: Uri) = pluginController.installFromUri(uri.toString())
fun AppViewModel.toggleInstalledPlugin(id: String) = pluginController.toggle(id)
fun AppViewModel.removeInstalledPlugin(id: String) = pluginController.remove(id)
    // ---------- 文字稿 / 悬浮字幕模块（委托 FloatingSubtitleController） ----------
fun AppViewModel.applyModuleTranscript(value: Boolean) = floatingController.applyTranscriptModule(value)

    /** 悬浮字幕开关：需文字稿模块 + 系统悬浮窗权限；开关立即启停前台服务，不落假开关。 */
fun AppViewModel.applyModuleFloat(value: Boolean) = floatingController.applyFloatModule(value)
    // ---------- 模块 / 网络 / 外观 / 下载 / 阅读设置（委托 SettingsController） ----------
fun AppViewModel.applyModuleNotes(value: Boolean) = settingsController.applyModuleNotes(value)
fun AppViewModel.applyModuleStats(value: Boolean) = settingsController.applyModuleStats(value)
fun AppViewModel.applyModuleDiscover(value: Boolean) = settingsController.applyModuleDiscover(value)
fun AppViewModel.applyModuleVideo(value: Boolean) = settingsController.applyModuleVideo(value)
fun AppViewModel.applyModuleLocal(value: Boolean) = settingsController.applyModuleLocal(value)
    /** 实时识别模块开关：关闭时立刻结束进行中的会话（不再显示入口/状态条）。 */
fun AppViewModel.applyModuleLiveAsr(value: Boolean) {
        settingsController.applyModuleLiveAsr(value)
        if (!value) liveAsrController.stopSilent()
    }
    /** 息屏歌词开关：立即启动/取消当前电台的 HyperOS Focus 通知。 */
fun AppViewModel.applyModuleAodLyrics(value: Boolean) {
        settingsController.applyModuleAodLyrics(value)
        aodLyricController.onStateChanged()
    }
    /** 实时字幕提前量：运行中的实时识别每轮动态读取，立即生效。 */
fun AppViewModel.applyAdvanceSecs(sec: Int) = settingsController.applyAdvanceSecs(sec)
fun AppViewModel.liveToggle() = liveAsrController.toggle()
fun AppViewModel.liveStop() = liveAsrController.stop()
fun AppViewModel.liveCopy() = liveAsrController.copy()
fun AppViewModel.applyNetMode(key: String) = settingsController.applyNetMode(key)
fun AppViewModel.applyMirrorBase(raw: String): Boolean = settingsController.applyMirrorBase(raw)
fun AppViewModel.applyRefreshHours(hours: Int) {
    settingsController.applyRefreshHours(hours)
    runCatching { com.myt.cover.notify.FeedRefreshScheduler.sync(getApplication()) }
}
fun AppViewModel.applyAutoInbox(value: Boolean) = settingsController.applyAutoInbox(value)
fun AppViewModel.applyInboxSubsOnly(value: Boolean) = settingsController.applyInboxSubsOnly(value)
fun AppViewModel.applyAutoDownloadLatest(value: Boolean) = settingsController.applyAutoDownloadLatest(value)
fun AppViewModel.applySkipSilence(value: Boolean) = settingsController.applySkipSilence(value)
fun AppViewModel.applyLoudnessBoost(value: Boolean) = settingsController.applyLoudnessBoost(value)
fun AppViewModel.applySleepFade(value: Boolean) = settingsController.applySleepFade(value)
fun AppViewModel.applyDownloadAutoDelete(value: Boolean) = settingsController.applyDownloadAutoDelete(value)
fun AppViewModel.applyDownloadKeepLatest(count: Int) = settingsController.applyDownloadKeepLatest(count)
fun AppViewModel.applyDownloadChargingOnly(value: Boolean) = settingsController.applyDownloadChargingOnly(value)
fun AppViewModel.applyQueueAutoDownload(value: Boolean) = settingsController.applyQueueAutoDownload(value)
fun AppViewModel.applyNewEpisodeNotify(value: Boolean) = settingsController.applyNewEpisodeNotify(value)
fun AppViewModel.applyWallCols(cols: Int) = settingsController.applyWallCols(cols)
fun AppViewModel.applyWallpaper(key: String) = settingsController.applyWallpaper(key)
fun AppViewModel.applyTintStrength(value: Float) = settingsController.applyTintStrength(value)
fun AppViewModel.applyGlassQuality(key: String) = settingsController.applyGlassQuality(key)
fun AppViewModel.applySpeed(value: Float) = settingsController.applySpeed(value)
fun AppViewModel.applyAutoNext(value: Boolean) = settingsController.applyAutoNext(value)
fun AppViewModel.applySkipIntro(value: Boolean) = settingsController.applySkipIntro(value)
fun AppViewModel.applyGapless(value: Boolean) = settingsController.applyGapless(value)
fun AppViewModel.applyWifiOnlyDownload(value: Boolean) = settingsController.applyWifiOnlyDownload(value)
fun AppViewModel.applyDownloadTranscript(value: Boolean) = settingsController.applyDownloadTranscript(value)
fun AppViewModel.applySeekBack(sec: Int) = settingsController.applySeekBack(sec)
fun AppViewModel.applySeekForward(sec: Int) = settingsController.applySeekForward(sec)
fun AppViewModel.applyReaderFont(sp: Float) = settingsController.applyReaderFont(sp)
fun AppViewModel.applyReaderLead(lead: Float) = settingsController.applyReaderLead(lead)
fun AppViewModel.applyReaderPara(dp: Float) = settingsController.applyReaderPara(dp)
fun AppViewModel.applyAutoScroll(value: Boolean) = settingsController.applyAutoScroll(value)
fun AppViewModel.applyBilingual(value: Boolean) = settingsController.applyBilingual(value)

fun AppViewModel.applySkipAds(value: Boolean) = adSkipController.applySkipAds(value)
fun AppViewModel.toggleAdAutoSkip() = adSkipController.toggleAutoSkip()
fun AppViewModel.applySkipLevel(level: SkipLevel) = adSkipController.applySkipLevel(level)
fun AppViewModel.adMarkBegin() = adSkipController.markBegin()
fun AppViewModel.adMarkCancel() = adSkipController.markCancel()
fun AppViewModel.adMarkFinish() = adSkipController.markFinish()
fun AppViewModel.adRemoveRange(episodeId: String, index: Int) = adSkipController.removeRange(episodeId, index)
fun AppViewModel.adSkipRange(episodeId: String, index: Int) = adSkipController.skipRange(episodeId, index)
fun AppViewModel.adJumpRange(episodeId: String, index: Int) = adSkipController.jumpRange(episodeId, index)

