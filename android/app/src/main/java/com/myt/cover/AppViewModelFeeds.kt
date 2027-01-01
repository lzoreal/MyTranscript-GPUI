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


    // ---------- 外部 RSS 源（委托 ExternalFeedsController） ----------
fun AppViewModel.externalShowId(url: String): String = externalFeedsController.externalShowId(url)

fun AppViewModel.refreshExternalFeed(url: String) = externalFeedsController.refreshExternalFeed(url)

fun AppViewModel.registerExternalFeed(normalized: String): Boolean =
        externalFeedsController.registerExternalFeed(normalized)

fun AppViewModel.addExternalFeed(raw: String): Boolean = externalFeedsController.addExternalFeed(raw)

/** 年度榜单节目直接带 RSS：规范化后并入外部 RSS 流水线（载入完成自动订阅），返回是否新注册。 */
fun AppViewModel.subscribeYearEndFeed(raw: String, name: String): Boolean {
    val normalized = ExternalFeedMapper.normalizeUrl(raw)
    if (normalized == null) {
        toast("请输入有效的 RSS 地址（http/https）")
        return false
    }
    val label = name.trim().ifBlank { PodcastRss.hostOf(normalized) }
    if (normalized in externalFeedUrls) {
        toast("已订阅：$label")
        return false
    }
    val added = externalFeedsController.registerExternalFeed(normalized)
    toast(if (added) "已订阅：$label" else "已在订阅列表：$label")
    return added
}

fun AppViewModel.removeExternalFeed(url: String) = externalFeedsController.removeExternalFeed(url)

    // ---------- 真实章节（RSS 章节标签 / Podcast Chapters JSON，委托 ExternalFeedsController） ----------
fun AppViewModel.chaptersLoading(episodeId: String): Boolean = externalFeedsController.chaptersLoading(episodeId)

fun AppViewModel.chaptersChecked(episodeId: String): Boolean = externalFeedsController.chaptersChecked(episodeId)

fun AppViewModel.chapterError(episodeId: String): String? = externalFeedsController.chapterError(episodeId)

fun AppViewModel.refreshChapters(episodeId: String) = externalFeedsController.refreshChapters(episodeId)

fun AppViewModel.ensureChapters(episodeId: String) = externalFeedsController.ensureChapters(episodeId)

    // ---------- OPML 订阅导入导出（委托 ExternalFeedsController） ----------
fun AppViewModel.exportOpml(): String = externalFeedsController.exportOpml()

fun AppViewModel.applyImportedOpml(xml: String): String = externalFeedsController.applyImportedOpml(xml)

fun AppViewModel.exportOpmlToUri(uri: Uri) = externalFeedsController.exportOpmlToUri(uri.toString())

fun AppViewModel.importOpmlFromUri(uri: Uri) = externalFeedsController.importOpmlFromUri(uri.toString())

