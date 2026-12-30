package com.myt.cover.feature.settings

import com.myt.cover.data.NetMode
import com.myt.cover.feature.ui.GlassQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsControllerTest {
    private class FakePrefs : SettingsPrefs {
        override var speed: Float = 1.25f
        override var bilingual: Boolean = true
        override var autoNext: Boolean = false
        override var skipIntro: Boolean = false
        override var gapless: Boolean = false
        override var seekBackSec: Int = 15
        override var seekForwardSec: Int = 30
        override var advanceSecs: Int = 60
        override var readerFontSp: Float = 17f
        override var readerLead: Float = 1.5f
        override var readerParaDp: Float = 18f
        override var autoScroll: Boolean = true
        override var wallCols: Int = 4
        override var wallpaper: String = "tint"
        override var tintStrength: Float = 1f
        override var glassQuality: String = GlassQuality.AUTO.key
        override var wifiOnlyDownload: Boolean = true
        override var downloadTranscript: Boolean = true
        override var moduleNotes: Boolean = true
        override var moduleStats: Boolean = true
        override var moduleDiscover: Boolean = true
        override var moduleVideo: Boolean = true
        override var moduleLocal: Boolean = true
        override var moduleLiveAsr: Boolean = true
        override var moduleAodLyrics: Boolean = true
        override var netMode: String = NetMode.DIRECT.key
        override var mirrorBase: String = ""
        override var refreshHours: Int = 0
        override var autoInbox: Boolean = true
        override var inboxSubsOnly: Boolean = false
        override var autoDownloadLatest: Boolean = false
        override var skipSilence: Boolean = false
        override var loudnessBoost: Boolean = false
        override var sleepFade: Boolean = true
        override var downloadAutoDelete: Boolean = false
        override var downloadKeepLatest: Int = 0
        override var downloadChargingOnly: Boolean = false
        override var queueAutoDownload: Boolean = false
        override var newEpisodeNotify: Boolean = true
    }

    private class Harness(
        prefs: FakePrefs = FakePrefs(),
    ) {
        val prefs = prefs
        val toasts = mutableListOf<String>()
        val routes = mutableListOf<Pair<String, String>>()
        val speeds = mutableListOf<Float>()
        var currentMode = NetMode.DIRECT.key
        val controller = SettingsController(
            prefs = prefs,
            applyNetRoute = { m, base ->
                routes += m to base
                currentMode = m
            },
            currentNetMode = { currentMode },
            onSpeedChanged = { speeds += it },
            toast = { toasts += it },
            onChange = {},
            wallpaperLabel = { if (it == "dusk") "暮色" else "封面染色" },
            tintStrengthLabel = { if (it < 0.9f) "柔和" else if (it > 1.1f) "浓郁" else "标准" },
        )
    }

    @Test fun initialReadsPrefsAndClamps() {
        val p = FakePrefs().apply {
            speed = 1.5f
            seekBackSec = 999
            seekForwardSec = 1
            wallCols = 6
        }
        val h = Harness(p)
        assertEquals(1.5f, h.controller.state.speed)
        assertEquals(60, h.controller.state.seekBackSec)
        assertEquals(5, h.controller.state.seekForwardSec)
        assertEquals(6, h.controller.state.wallCols)
    }

    @Test fun initNetRouteAppliesSavedRoute() {
        val p = FakePrefs().apply {
            netMode = NetMode.MIRROR.key
            mirrorBase = "  https://mirror.example.com/  "
        }
        val h = Harness(p)
        h.controller.initNetRoute()
        assertEquals(NetMode.MIRROR.key, h.controller.state.netMode)
        assertEquals("https://mirror.example.com/", h.controller.state.mirrorBase)
        assertEquals(NetMode.MIRROR.key to "https://mirror.example.com/", h.routes.last())
    }

    @Test fun applyNetModeMirrorRequiresValidMirror() {
        val h = Harness(FakePrefs().apply { mirrorBase = "" })
        h.controller.applyNetMode(NetMode.MIRROR.key)
        assertEquals(NetMode.DIRECT.key, h.controller.state.netMode)
        assertTrue(h.toasts.last().contains("请先填写有效的镜像地址"))

        h.controller.applyMirrorBase("https://mirror.example.com")
        assertEquals(NetMode.MIRROR.key, h.controller.state.netMode)
        assertTrue(h.routes.isNotEmpty())
    }

    @Test fun applyMirrorBaseValidatesAndSwitchesToMirror() {
        val h = Harness()
        assertFalse(h.controller.applyMirrorBase("ftp://bad"))
        assertTrue(h.toasts.last().contains("镜像地址无效"))
        assertTrue(h.controller.applyMirrorBase("https://mirror.example.com/path"))
        assertEquals("https://mirror.example.com/path", h.controller.state.mirrorBase)
        assertEquals(NetMode.MIRROR.key, h.controller.state.netMode)
        assertEquals(NetMode.MIRROR.key, h.prefs.netMode)
        assertEquals("已保存并启用自建镜像", h.toasts.last())
        assertTrue(h.controller.proxyLabel.isNotBlank())
    }

    @Test fun applyModulesAndInboxSettingsPersist() {
        val h = Harness()
        h.controller.applyModuleNotes(false)
        assertFalse(h.controller.state.moduleNotes)
        assertFalse(h.prefs.moduleNotes)
        assertTrue(h.toasts.last().contains("笔记与书签已关闭"))
        h.controller.applyModuleStats(false)
        assertFalse(h.controller.state.moduleStats)
        assertFalse(h.prefs.moduleStats)
        h.controller.applyModuleDiscover(false)
        assertFalse(h.controller.state.moduleDiscover)
        assertFalse(h.prefs.moduleDiscover)
        assertTrue(h.toasts.last().contains("发现已关闭"))
        h.controller.applyModuleVideo(false)
        assertFalse(h.controller.state.moduleVideo)
        assertFalse(h.prefs.moduleVideo)
        assertTrue(h.toasts.last().contains("视频播放已关闭"))
        h.controller.applyModuleLocal(false)
        assertFalse(h.controller.state.moduleLocal)
        assertFalse(h.prefs.moduleLocal)
        assertTrue(h.toasts.last().contains("本地文件已关闭"))
        h.controller.applyModuleAodLyrics(false)
        assertFalse(h.controller.state.moduleAodLyrics)
        assertFalse(h.prefs.moduleAodLyrics)
        assertTrue(h.toasts.last().contains("锁屏歌词已关闭"))
        h.controller.applyModuleAodLyrics(true)
        assertTrue(h.controller.state.moduleAodLyrics)
        assertTrue(h.prefs.moduleAodLyrics)
        assertTrue(h.toasts.last().contains("锁屏歌词已开启"))

        h.controller.applyAutoInbox(false)
        assertFalse(h.controller.state.autoInbox)
        h.controller.applyInboxSubsOnly(true)
        assertTrue(h.controller.state.inboxSubsOnly)
        h.controller.applyAutoDownloadLatest(true)
        assertTrue(h.controller.state.autoDownloadLatest)
        assertTrue(h.prefs.autoDownloadLatest)
        h.controller.applyRefreshHours(6)
        assertEquals(6, h.controller.state.refreshHours)
        assertEquals(6, h.prefs.refreshHours)
        assertTrue(h.toasts.last().contains("每 6 小时"))
        h.controller.applyRefreshHours(0)
        assertTrue(h.toasts.last().contains("已关闭定时刷新"))
    }

    @Test fun appearanceSettersDedupeAndClamp() {
        val h = Harness()
        h.controller.applyWallCols(99)
        assertEquals(8, h.controller.state.wallCols)
        assertEquals("封面墙：8 栏", h.toasts.last())
        h.controller.applyWallCols(8)
        assertEquals(1, h.toasts.size)

        h.controller.applyWallpaper("dusk")
        assertEquals("dusk", h.controller.state.wallpaper)
        assertEquals("壁纸：暮色", h.toasts.last())
        h.controller.applyWallpaper("dusk")
        assertEquals(2, h.toasts.size)

        h.controller.applyTintStrength(0.1f)
        assertEquals(0.6f, h.controller.state.tintStrength)
        assertTrue(h.toasts.last().contains("柔和"))
        h.controller.applyTintStrength(0.601f)
        assertEquals(3, h.toasts.size)
    }

    @Test fun glassQualityNormalizesPersistsAndDedupes() {
        val h = Harness(FakePrefs().apply { glassQuality = "unknown" })
        assertEquals("auto", h.controller.state.glassQuality)
        assertEquals("auto", h.prefs.glassQuality)

        h.controller.applyGlassQuality("high")
        assertEquals("high", h.controller.state.glassQuality)
        assertEquals("high", h.prefs.glassQuality)
        assertEquals("玻璃材质：极致", h.toasts.last())
        val toastCount = h.toasts.size

        h.controller.applyGlassQuality("high")
        assertEquals(toastCount, h.toasts.size)

        h.controller.applyGlassQuality("legacy")
        assertEquals("auto", h.controller.state.glassQuality)
        assertEquals("auto", h.prefs.glassQuality)
        assertTrue(h.toasts.last().contains("自动"))
    }

    @Test fun speedNotifiesPlayerAndPersists() {
        val h = Harness()
        h.controller.applySpeed(1.8f)
        assertEquals(1.8f, h.controller.state.speed)
        assertEquals(1.8f, h.prefs.speed)
        assertEquals(listOf(1.8f), h.speeds)
        h.controller.applyBilingual(false)
        assertFalse(h.controller.state.bilingual)
        assertFalse(h.prefs.bilingual)
    }

    @Test fun playbackAndDownloadTogglesPersist() {
        val h = Harness()
        h.controller.applyAutoNext(true)
        h.controller.applySkipIntro(true)
        h.controller.applyGapless(true)
        h.controller.applyWifiOnlyDownload(false)
        h.controller.applyDownloadTranscript(false)
        h.controller.applyAutoScroll(false)
        assertTrue(h.prefs.autoNext)
        assertTrue(h.prefs.skipIntro)
        assertTrue(h.prefs.gapless)
        assertFalse(h.prefs.wifiOnlyDownload)
        assertFalse(h.prefs.downloadTranscript)
        assertFalse(h.prefs.autoScroll)
        assertTrue(h.toasts.any { it.contains("已开启无缝接续") })
        assertTrue(h.toasts.any { it.contains("已关闭只在 Wi-Fi 下下载") })
    }

    @Test fun advanceSecsAndLiveModulePersistAndClamp() {
        val h = Harness(FakePrefs().apply { advanceSecs = 9999 })
        assertEquals(600, h.controller.state.advanceSecs)
        assertEquals(60, Harness().controller.state.advanceSecs)

        h.controller.applyAdvanceSecs(15)
        assertEquals(15, h.controller.state.advanceSecs)
        assertEquals(15, h.prefs.advanceSecs)
        assertTrue(h.toasts.last().contains("15 秒"))
        assertTrue(h.toasts.last().contains("立即生效"))
        val toastCount = h.toasts.size
        h.controller.applyAdvanceSecs(15)
        assertEquals(toastCount, h.toasts.size)

        h.controller.applyAdvanceSecs(0)
        assertEquals(0, h.controller.state.advanceSecs)
        assertEquals(0, h.prefs.advanceSecs)
        assertTrue(h.toasts.last().contains("跟随播放"))

        h.controller.applyAdvanceSecs(900)
        assertEquals(600, h.controller.state.advanceSecs)

        assertTrue(h.controller.state.moduleLiveAsr)
        h.controller.applyModuleLiveAsr(false)
        assertFalse(h.controller.state.moduleLiveAsr)
        assertFalse(h.prefs.moduleLiveAsr)
        assertTrue(h.toasts.last().contains("实时识别已关闭"))
        h.controller.applyModuleLiveAsr(true)
        assertTrue(h.prefs.moduleLiveAsr)
        assertEquals("实时识别已开启", h.toasts.last())
    }

    @Test fun seekAndReaderValuesClampAndPersist() {
        val h = Harness()
        h.controller.applySeekBack(1)
        assertEquals(5, h.controller.state.seekBackSec)
        assertEquals(5, h.prefs.seekBackSec)
        h.controller.applySeekForward(500)
        assertEquals(90, h.controller.state.seekForwardSec)
        h.controller.applyReaderFont(999f)
        assertEquals(h.prefs.readerFontSp, h.controller.state.readerFontSp)
        h.controller.applyReaderLead(0.1f)
        assertEquals(h.prefs.readerLead, h.controller.state.readerLead)
        assertTrue(h.controller.state.readerLead <= 1.5f)
    }

    @Test fun importedSyncClampsAndFallsBackWallpaper() {
        val h = Harness(FakePrefs().apply { glassQuality = "standard" })
        h.controller.applyGlassQuality("high")
        h.controller.applyImportedSync(
            speed = 99f,
            bilingual = false,
            autoNext = true,
            skipIntro = true,
            gapless = true,
            seekBackSec = 1,
            seekForwardSec = 999,
            readerFontSp = 999f,
            readerLead = 0.01f,
            readerParaDp = 99f,
            autoScroll = false,
            wallCols = 99,
            wallpaper = "unknown",
            tintStrength = 99f,
        )
        assertEquals(3f, h.controller.state.speed)
        assertEquals(5, h.controller.state.seekBackSec)
        assertEquals(90, h.controller.state.seekForwardSec)
        assertEquals(8, h.controller.state.wallCols)
        assertEquals("tint", h.controller.state.wallpaper)
        assertEquals(1.4f, h.controller.state.tintStrength)
        assertEquals(36f, h.controller.state.readerParaDp, 0.001f)
        assertEquals(36f, h.prefs.readerParaDp, 0.001f)
        assertFalse(h.controller.state.bilingual)
        assertEquals(listOf(3f), h.speeds)
        assertEquals(3f, h.prefs.speed)
        assertEquals("tint", h.prefs.wallpaper)
        // 玻璃材质是设备本地性能偏好，跨端导入不覆盖。
        assertEquals("high", h.controller.state.glassQuality)
        assertEquals("high", h.prefs.glassQuality)
    }
}