package com.myt.cover.feature.settings

import com.myt.cover.data.SyncPrefs
import com.myt.cover.data.SyncSnapshot
import com.myt.cover.data.SyncTheme
import com.myt.cover.feature.library.NotesController
import com.myt.cover.feature.playback.AdSkipController
import com.myt.cover.reader.AdEdit
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.NoteItem
import com.myt.cover.reader.SkipLevel

/** 把当前可观察状态打包成同步快照（字段映射唯一出口，对应原 AppViewModel#currentSyncSnapshot）。 */
fun buildSyncSnapshot(
    nowMs: Long,
    progress: Map<String, Long>,
    subscriptions: Set<String>,
    favorites: Set<String>,
    speed: Float,
    bilingual: Boolean,
    autoNext: Boolean,
    skipIntro: Boolean,
    gapless: Boolean,
    seekBackSec: Int,
    seekForwardSec: Int,
    readerFontSp: Float,
    readerLead: Float,
    readerParaDp: Float,
    autoScroll: Boolean,
    wallCols: Int,
    wallpaper: String,
    tintStrength: Float,
    skipAds: Boolean,
    skipLevel: SkipLevel,
    excerpts: List<Excerpt>,
    adEdits: Map<String, AdEdit>,
    intensiveSteps: Map<String, List<Boolean>>,
    intensiveCollapsed: Boolean,
    notes: List<NoteItem>,
    expressiveTheme: String,
    expressiveAppearance: String,
    expressivePlayerStyle: String,
    expressiveTrLang: String,
    expressiveMotion: Boolean,
    expressiveDynamicColor: Boolean,
    themes: List<SyncTheme> = emptyList(),
    activeThemeId: String? = null,
    playerStyleId: String? = null,
    lyricStyleId: String? = null,
): SyncSnapshot = SyncSnapshot(
    version = 1,
    exportedAt = nowMs,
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
        readerParaDp = readerParaDp,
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
        expressiveTheme = expressiveTheme,
        expressiveAppearance = expressiveAppearance,
        expressivePlayerStyle = expressivePlayerStyle,
        expressiveTrLang = expressiveTrLang,
        expressiveMotion = expressiveMotion,
        expressiveDynamicColor = expressiveDynamicColor,
    ),
    themes = themes,
    activeThemeId = activeThemeId,
    playerStyleId = playerStyleId,
    lyricStyleId = lyricStyleId,
)

/** 把导入快照的偏好分发给各域控制器（对应原 AppViewModel#applySyncPrefs）。 */
fun applySyncPrefsToControllers(
    p: SyncPrefs,
    settings: SettingsController,
    adSkip: AdSkipController,
    notes: NotesController,
    clearRepeat: () -> Unit,
) {
    settings.applyImportedSync(
        speed = p.speed,
        bilingual = p.bilingual,
        autoNext = p.autoNext,
        skipIntro = p.skipIntro,
        gapless = p.gapless,
        seekBackSec = p.seekBackSec,
        seekForwardSec = p.seekForwardSec,
        readerFontSp = p.readerFontSp,
        readerLead = p.readerLead,
        readerParaDp = p.readerParaDp,
        autoScroll = p.autoScroll,
        wallCols = p.wallCols,
        wallpaper = p.wallpaper,
        tintStrength = p.tintStrength,
    )
    adSkip.applyImportedSync(p.skipAds, p.skipLevel, p.adEdits)
    notes.applyImportedSync(
        excerpts = p.excerpts,
        intensiveProgress = p.intensiveProgress,
        intensiveCollapsed = p.intensiveCollapsed,
        notes = p.notes,
    )
    clearRepeat()
}