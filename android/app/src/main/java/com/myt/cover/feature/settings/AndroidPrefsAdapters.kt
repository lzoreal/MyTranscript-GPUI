package com.myt.cover.feature.settings

import com.myt.cover.data.PrefsStore
import com.myt.cover.feature.ai.AiPrefs
import com.myt.cover.feature.charts.ChartsPrefs
import com.myt.cover.feature.library.ExternalFeedsPrefs
import com.myt.cover.feature.library.ListenStatsPrefs
import com.myt.cover.feature.library.NotesPrefs
import com.myt.cover.feature.playback.AdSkipPrefs
import com.myt.cover.feature.playback.AsrPrefs
import com.myt.cover.feature.playback.FloatingSubtitlePrefs
import com.myt.cover.feature.radio.RadioPrefs
import com.myt.cover.feature.ui.ProgressPrefs

class AndroidChartsPrefs(private val p: PrefsStore) : ChartsPrefs {
    override var chartFeedMap: Map<String, String>
        get() = p.chartFeedMap
        set(value) { p.chartFeedMap = value }
}

class AndroidSettingsPrefs(private val p: PrefsStore) : SettingsPrefs {
    override var speed: Float
        get() = p.speed
        set(value) { p.speed = value }
    override var bilingual: Boolean
        get() = p.bilingual
        set(value) { p.bilingual = value }
    override var autoNext: Boolean
        get() = p.autoNext
        set(value) { p.autoNext = value }
    override var skipIntro: Boolean
        get() = p.skipIntro
        set(value) { p.skipIntro = value }
    override var gapless: Boolean
        get() = p.gapless
        set(value) { p.gapless = value }
    override var seekBackSec: Int
        get() = p.seekBackSec
        set(value) { p.seekBackSec = value }
    override var seekForwardSec: Int
        get() = p.seekForwardSec
        set(value) { p.seekForwardSec = value }
    override var advanceSecs: Int
        get() = p.advanceSecs
        set(value) { p.advanceSecs = value }
    override var readerFontSp: Float
        get() = p.readerFontSp
        set(value) { p.readerFontSp = value }
    override var readerLead: Float
        get() = p.readerLead
        set(value) { p.readerLead = value }
    override var readerParaDp: Float
        get() = p.readerParaDp
        set(value) { p.readerParaDp = value }
    override var autoScroll: Boolean
        get() = p.autoScroll
        set(value) { p.autoScroll = value }
    override var wallCols: Int
        get() = p.wallCols
        set(value) { p.wallCols = value }
    override var wallpaper: String
        get() = p.wallpaper
        set(value) { p.wallpaper = value }
    override var tintStrength: Float
        get() = p.tintStrength
        set(value) { p.tintStrength = value }
    override var glassQuality: String
        get() = p.glassQuality
        set(value) { p.glassQuality = value }
    override var wifiOnlyDownload: Boolean
        get() = p.wifiOnlyDownload
        set(value) { p.wifiOnlyDownload = value }
    override var downloadTranscript: Boolean
        get() = p.downloadTranscript
        set(value) { p.downloadTranscript = value }
    override var moduleNotes: Boolean
        get() = p.moduleNotes
        set(value) { p.moduleNotes = value }
    override var moduleStats: Boolean
        get() = p.moduleStats
        set(value) { p.moduleStats = value }
    override var moduleDiscover: Boolean
        get() = p.moduleDiscover
        set(value) { p.moduleDiscover = value }
    override var moduleVideo: Boolean
        get() = p.moduleVideo
        set(value) { p.moduleVideo = value }
    override var moduleLocal: Boolean
        get() = p.moduleLocal
        set(value) { p.moduleLocal = value }
    override var moduleLiveAsr: Boolean
        get() = p.moduleLiveAsr
        set(value) { p.moduleLiveAsr = value }
    override var moduleAodLyrics: Boolean
        get() = p.moduleAodLyrics
        set(value) { p.moduleAodLyrics = value }
    override var netMode: String
        get() = p.netMode
        set(value) { p.netMode = value }
    override var mirrorBase: String
        get() = p.mirrorBase
        set(value) { p.mirrorBase = value }
    override var refreshHours: Int
        get() = p.refreshHours
        set(value) { p.refreshHours = value }
    override var autoInbox: Boolean
        get() = p.autoInbox
        set(value) { p.autoInbox = value }
    override var inboxSubsOnly: Boolean
        get() = p.inboxSubsOnly
        set(value) { p.inboxSubsOnly = value }
    override var autoDownloadLatest: Boolean
        get() = p.autoDownloadLatest
        set(value) { p.autoDownloadLatest = value }
    override var skipSilence: Boolean
        get() = p.skipSilence
        set(value) { p.skipSilence = value }
    override var loudnessBoost: Boolean
        get() = p.loudnessBoost
        set(value) { p.loudnessBoost = value }
    override var sleepFade: Boolean
        get() = p.sleepFade
        set(value) { p.sleepFade = value }
    override var downloadAutoDelete: Boolean
        get() = p.downloadAutoDelete
        set(value) { p.downloadAutoDelete = value }
    override var downloadKeepLatest: Int
        get() = p.downloadKeepLatest
        set(value) { p.downloadKeepLatest = value }
    override var downloadChargingOnly: Boolean
        get() = p.downloadChargingOnly
        set(value) { p.downloadChargingOnly = value }
    override var queueAutoDownload: Boolean
        get() = p.queueAutoDownload
        set(value) { p.queueAutoDownload = value }
    override var newEpisodeNotify: Boolean
        get() = p.newEpisodeNotify
        set(value) { p.newEpisodeNotify = value }
}

class AndroidExternalFeedsPrefs(private val p: PrefsStore) : ExternalFeedsPrefs {
    override var externalFeeds: List<String>
        get() = p.externalFeeds
        set(value) { p.externalFeeds = value }
    override var subscriptions: Set<String>
        get() = p.subscriptions
        set(value) { p.subscriptions = value }
}

class AndroidAsrPrefs(private val p: PrefsStore) : AsrPrefs {
    override var modelConfirmed: Boolean
        get() = p.asrModelConfirmed
        set(value) { p.asrModelConfirmed = value }
}

class AndroidRadioPrefs(private val p: PrefsStore) : RadioPrefs {
    override var radioFavoritesJson: String
        get() = p.radioFavoritesJson
        set(value) { p.radioFavoritesJson = value }
    override var radioCustomStationsJson: String
        get() = p.radioCustomStationsJson
        set(value) { p.radioCustomStationsJson = value }
}

class AndroidPluginPrefs(private val p: PrefsStore) : PluginPrefs {
    override var pluginCardsEnabled: Boolean
        get() = p.pluginCardsEnabled
        set(value) { p.pluginCardsEnabled = value }
    override var pluginsJson: String
        get() = p.pluginsJson
        set(value) { p.pluginsJson = value }
}

class AndroidBackupSyncPrefs(private val p: PrefsStore) : BackupSyncPrefs {
    override fun saveAutoBackup(enabled: Boolean) { p.autoBackup = enabled }
    override fun saveLastBackupDate(date: String) { p.lastBackupDate = date }
    override fun saveSyncEnabled(enabled: Boolean) { p.syncEnabled = enabled }
    override fun saveWebDav(url: String, user: String) {
        p.webDavUrl = url
        p.webDavUser = user
    }
    override fun saveLastSyncAt(ms: Long) { p.lastSyncAt = ms }
}

class AndroidFloatingSubtitlePrefs(private val p: PrefsStore) : FloatingSubtitlePrefs {
    override var moduleTranscript: Boolean
        get() = p.moduleTranscript
        set(value) { p.moduleTranscript = value }
    override var moduleFloat: Boolean
        get() = p.moduleFloat
        set(value) { p.moduleFloat = value }
}

class AndroidNotesPrefs(private val p: PrefsStore) : NotesPrefs {
    override var excerptsJson: String
        get() = p.excerptsJson
        set(value) { p.excerptsJson = value }
    override var notesJson: String
        get() = p.notesJson
        set(value) { p.notesJson = value }
    override var bookmarksJson: String
        get() = p.bookmarksJson
        set(value) { p.bookmarksJson = value }
    override var queueJson: String
        get() = p.queueJson
        set(value) { p.queueJson = value }
    override var inboxReadJson: String
        get() = p.inboxReadJson
        set(value) { p.inboxReadJson = value }
    override var inboxRemovedJson: String
        get() = p.inboxRemovedJson
        set(value) { p.inboxRemovedJson = value }
    override var vocabJson: String
        get() = p.vocabJson
        set(value) { p.vocabJson = value }
    override var intensiveProgressJson: String
        get() = p.intensiveProgressJson
        set(value) { p.intensiveProgressJson = value }
    override var intensiveCollapsed: Boolean
        get() = p.intensiveCollapsed
        set(value) { p.intensiveCollapsed = value }
}

class AndroidAdSkipPrefs(private val p: PrefsStore) : AdSkipPrefs {
    override var skipAds: Boolean
        get() = p.skipAds
        set(value) { p.skipAds = value }
    override var skipLevel: String
        get() = p.skipLevel
        set(value) { p.skipLevel = value }
    override var adEditsJson: String
        get() = p.adEditsJson
        set(value) { p.adEditsJson = value }
}

class AndroidAiPrefs(private val p: PrefsStore) : AiPrefs {
    override var provider: String
        get() = p.aiProvider
        set(value) { p.aiProvider = value }
    override var model: String
        get() = p.aiModel
        set(value) { p.aiModel = value }
    override var modelsJson: String
        get() = p.aiModelsJson
        set(value) { p.aiModelsJson = value }
    override var baseUrlsJson: String
        get() = p.aiBaseUrlsJson
        set(value) { p.aiBaseUrlsJson = value }
    override var adsJson: String
        get() = p.aiAdsJson
        set(value) { p.aiAdsJson = value }
    override var chaptersJson: String
        get() = p.aiChaptersJson
        set(value) { p.aiChaptersJson = value }
}
class AndroidListenStatsPrefs(private val p: PrefsStore) : ListenStatsPrefs {
    override var listenLogJson: String
        get() = p.listenLogJson
        set(value) { p.listenLogJson = value }
    override fun saveListenLogAsync(log: com.myt.cover.playback.ListenLog): Boolean {
        p.runPersistTask { p.listenLogJson = com.myt.cover.playback.ListenLogCodec.encode(log) }
        return true
    }
}

class AndroidProgressPrefs(private val p: PrefsStore) : ProgressPrefs {
    override fun saveProgress(progress: Map<String, Long>) = p.saveProgress(progress)
}