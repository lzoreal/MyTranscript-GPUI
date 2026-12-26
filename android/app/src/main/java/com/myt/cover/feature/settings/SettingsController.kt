package com.myt.cover.feature.settings

import com.myt.cover.data.NetMode
import com.myt.cover.data.NetRouteRules
import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.reader.ReaderStyle
import kotlin.math.abs

/** 播放/阅读/外观/网络/模块/下载策略等偏好设置状态。 */
data class SettingsState(
    val speed: Float = 1f,
    val bilingual: Boolean = true,
    val autoNext: Boolean = false,
    val skipIntro: Boolean = false,
    val gapless: Boolean = false,
    val wifiOnlyDownload: Boolean = true,
    val downloadTranscript: Boolean = true,
    val seekBackSec: Int = 15,
    val seekForwardSec: Int = 30,
    /** 实时字幕提前量（秒）：识别跑到播放前面多少秒；0 表示只跟随播放。 */
    val advanceSecs: Int = 60,
    val readerFontSp: Float = 17f,
    val readerLead: Float = 1.5f,
    val readerParaDp: Float = ReaderStyle.DEFAULT_PARA_DP,
    val autoScroll: Boolean = true,
    val wallCols: Int = 4,
    val wallpaper: String = "tint",
    val tintStrength: Float = 1f,
    val glassQuality: String = GlassQuality.AUTO.key,
    val moduleNotes: Boolean = true,
    val moduleStats: Boolean = true,
    /** 实时识别模块开关（对齐桌面端 liveAsr）：关闭后播放器/阅读页不显示实时识别入口。 */
    val moduleLiveAsr: Boolean = true,
    val netMode: String = NetMode.DIRECT.key,
    val mirrorBase: String = "",
    val refreshHours: Int = 0,
    val autoInbox: Boolean = true,
    val inboxSubsOnly: Boolean = false,
    val autoDownloadLatest: Boolean = false,
)

interface SettingsPrefs {
    var speed: Float
    var bilingual: Boolean
    var autoNext: Boolean
    var skipIntro: Boolean
    var gapless: Boolean
    var seekBackSec: Int
    var seekForwardSec: Int
    var advanceSecs: Int
    var readerFontSp: Float
    var readerLead: Float
    var readerParaDp: Float
    var autoScroll: Boolean
    var wallCols: Int
    var wallpaper: String
    var tintStrength: Float
    var glassQuality: String
    var wifiOnlyDownload: Boolean
    var downloadTranscript: Boolean
    var moduleNotes: Boolean
    var moduleStats: Boolean
    var moduleLiveAsr: Boolean
    var netMode: String
    var mirrorBase: String
    var refreshHours: Int
    var autoInbox: Boolean
    var inboxSubsOnly: Boolean
    var autoDownloadLatest: Boolean
}

class SettingsController(
    private val prefs: SettingsPrefs,
    private val applyNetRoute: (String, String) -> Unit,
    private val currentNetMode: () -> String,
    private val onSpeedChanged: (Float) -> Unit,
    private val toast: (String) -> Unit,
    private val onChange: (SettingsState) -> Unit,
    initial: SettingsState? = null,
    private val wallpaperLabel: (String) -> String = { it },
    private val tintStrengthLabel: (Float) -> String = { it.toString() },
    private val validWallpapers: Set<String> = setOf("tint", "dusk", "split", "noir"),
) {
    var state: SettingsState = initial ?: SettingsState(
        speed = prefs.speed,
        bilingual = prefs.bilingual,
        autoNext = prefs.autoNext,
        skipIntro = prefs.skipIntro,
        gapless = prefs.gapless,
        wifiOnlyDownload = prefs.wifiOnlyDownload,
        downloadTranscript = prefs.downloadTranscript,
        seekBackSec = prefs.seekBackSec.coerceIn(5, 60),
        seekForwardSec = prefs.seekForwardSec.coerceIn(5, 90),
        advanceSecs = prefs.advanceSecs.coerceIn(0, 600),
        readerFontSp = ReaderStyle.clampFont(prefs.readerFontSp),
        readerLead = ReaderStyle.clampLead(prefs.readerLead),
        readerParaDp = ReaderStyle.clampPara(prefs.readerParaDp),
        autoScroll = prefs.autoScroll,
        wallCols = prefs.wallCols,
        wallpaper = prefs.wallpaper,
        tintStrength = prefs.tintStrength,
        glassQuality = GlassQuality.fromKey(prefs.glassQuality).key,
        moduleNotes = prefs.moduleNotes,
        moduleStats = prefs.moduleStats,
        moduleLiveAsr = prefs.moduleLiveAsr,
        netMode = prefs.netMode,
        mirrorBase = prefs.mirrorBase.trim(),
        refreshHours = prefs.refreshHours,
        autoInbox = prefs.autoInbox,
        inboxSubsOnly = prefs.inboxSubsOnly,
        autoDownloadLatest = prefs.autoDownloadLatest,
    )
        private set

    init {
        if (initial == null && prefs.glassQuality != state.glassQuality) {
            prefs.glassQuality = state.glassQuality
        }
    }

    val proxyLabel: String get() = NetRouteRules.describe(state.netMode, state.mirrorBase)

    private fun emit(next: SettingsState) {
        state = next
        onChange(next)
    }

    /** 启动时应用已保存的网络路由并回写规范化后的模式/镜像地址。 */
    fun initNetRoute() {
        val mirror = prefs.mirrorBase.trim()
        applyNetRoute(prefs.netMode, mirror)
        emit(state.copy(netMode = currentNetMode(), mirrorBase = mirror))
    }

    fun applyModuleNotes(value: Boolean) {
        prefs.moduleNotes = value
        emit(state.copy(moduleNotes = value))
        toast(if (value) "笔记与书签已开启" else "笔记与书签已关闭，句子长按卡不再显示记笔记/书签")
    }

    fun applyModuleStats(value: Boolean) {
        prefs.moduleStats = value
        emit(state.copy(moduleStats = value))
        toast(if (value) "统计与回顾已开启" else "统计与回顾已关闭，统计入口不再显示")
    }

    fun applyModuleLiveAsr(value: Boolean) {
        prefs.moduleLiveAsr = value
        emit(state.copy(moduleLiveAsr = value))
        toast(
            if (value) "实时识别已开启"
            else "实时识别已关闭，播放器与阅读页不再显示实时识别入口"
        )
    }

    /** 实时字幕提前量：运行中的实时识别每轮动态读取，改完立即生效（对齐桌面端）。 */
    fun applyAdvanceSecs(sec: Int) {
        val v = sec.coerceIn(0, 600)
        if (v == state.advanceSecs) return
        prefs.advanceSecs = v
        emit(state.copy(advanceSecs = v))
        toast(
            if (v == 0) "实时字幕提前量：跟随播放（只识别已播到的部分）"
            else "实时字幕提前量：$v 秒，正在进行的实时识别立即生效"
        )
    }

    fun applyNetMode(key: String) {
        val mode = NetMode.fromKey(key)
        if (mode == NetMode.MIRROR && NetRouteRules.normalizeMirrorBase(state.mirrorBase) == null) {
            toast("请先填写有效的镜像地址，再启用自建镜像")
            return
        }
        prefs.netMode = mode.key
        applyNetRoute(mode.key, state.mirrorBase)
        emit(state.copy(netMode = mode.key))
        toast("网络路由已切换：$proxyLabel")
    }

    fun applyMirrorBase(raw: String): Boolean {
        val normalized = NetRouteRules.normalizeMirrorBase(raw)
        if (normalized == null) {
            toast("镜像地址无效：需 http/https 且包含主机名")
            return false
        }
        prefs.mirrorBase = normalized
        prefs.netMode = NetMode.MIRROR.key
        applyNetRoute(NetMode.MIRROR.key, normalized)
        emit(state.copy(mirrorBase = normalized, netMode = NetMode.MIRROR.key))
        toast("已保存并启用自建镜像")
        return true
    }

    fun applyRefreshHours(hours: Int) {
        prefs.refreshHours = hours
        emit(state.copy(refreshHours = hours))
        toast(if (hours == 0) "已关闭定时刷新，仍可手动刷新全部订阅" else "外部 RSS 每 $hours 小时刷新一次")
    }

    fun applyAutoInbox(value: Boolean) {
        prefs.autoInbox = value
        emit(state.copy(autoInbox = value))
        toast(if (value) "新单集会自动进入收件箱" else "已关闭：收件箱不再自动收集新单集")
    }

    fun applyInboxSubsOnly(value: Boolean) {
        prefs.inboxSubsOnly = value
        emit(state.copy(inboxSubsOnly = value))
        toast(if (value) "收件箱只显示已订阅节目" else "收件箱显示全部节目的最新一集")
    }

    fun applyAutoDownloadLatest(value: Boolean) {
        prefs.autoDownloadLatest = value
        emit(state.copy(autoDownloadLatest = value))
        toast(if (value) "刷新到新单集时会自动下载最新一集" else "已关闭新单集自动下载")
    }

    fun applyWallCols(cols: Int) {
        val value = cols.coerceIn(2, 8)
        if (value == state.wallCols) return
        prefs.wallCols = value
        emit(state.copy(wallCols = value))
        toast("封面墙：$value 栏")
    }

    fun applyWallpaper(key: String) {
        if (key == state.wallpaper) return
        prefs.wallpaper = key
        emit(state.copy(wallpaper = key))
        toast("壁纸：${wallpaperLabel(key)}")
    }

    fun applyTintStrength(value: Float) {
        val v = value.coerceIn(0.6f, 1.4f)
        if (abs(v - state.tintStrength) < 0.005f) return
        prefs.tintStrength = v
        emit(state.copy(tintStrength = v))
        toast("染色强度：${tintStrengthLabel(v)}")
    }

    /** 切换玻璃材质分级；未知档位归一为「自动」，设置仅存本机。 */
    fun applyGlassQuality(key: String) {
        val quality = GlassQuality.fromKey(key)
        if (quality.key == state.glassQuality) return
        prefs.glassQuality = quality.key
        emit(state.copy(glassQuality = quality.key))
        toast("玻璃材质：${quality.label}")
    }

    fun applyBilingual(value: Boolean) {
        prefs.bilingual = value
        emit(state.copy(bilingual = value))
    }

    fun applySpeed(value: Float) {
        prefs.speed = value
        emit(state.copy(speed = value))
        onSpeedChanged(value)
    }

    fun applyAutoNext(value: Boolean) {
        prefs.autoNext = value
        emit(state.copy(autoNext = value))
        toast(if (value) "已开启自动连播下一集" else "已关闭自动连播下一集")
    }

    fun applySkipIntro(value: Boolean) {
        prefs.skipIntro = value
        emit(state.copy(skipIntro = value))
        toast(if (value) "已开启跳过片头（前 15 秒）" else "已关闭跳过片头")
    }

    fun applyGapless(value: Boolean) {
        prefs.gapless = value
        emit(state.copy(gapless = value))
        toast(if (value) "已开启无缝接续（剩余 15 秒切下一集）" else "已关闭无缝接续")
    }

    fun applyWifiOnlyDownload(value: Boolean) {
        prefs.wifiOnlyDownload = value
        emit(state.copy(wifiOnlyDownload = value))
        toast(if (value) "已开启只在 Wi-Fi 下下载" else "已关闭只在 Wi-Fi 下下载")
    }

    fun applyDownloadTranscript(value: Boolean) {
        prefs.downloadTranscript = value
        emit(state.copy(downloadTranscript = value))
        toast(if (value) "下载完成时会连文字稿一起缓存" else "下载完成时不再缓存文字稿")
    }

    fun applySeekBack(sec: Int) {
        val v = sec.coerceIn(5, 60)
        prefs.seekBackSec = v
        emit(state.copy(seekBackSec = v))
        toast("快退步长：$v 秒")
    }

    fun applySeekForward(sec: Int) {
        val v = sec.coerceIn(5, 90)
        prefs.seekForwardSec = v
        emit(state.copy(seekForwardSec = v))
        toast("快进步长：$v 秒")
    }

    fun applyReaderFont(sp: Float) {
        val v = ReaderStyle.clampFont(sp)
        prefs.readerFontSp = v
        emit(state.copy(readerFontSp = v))
    }

    fun applyReaderLead(lead: Float) {
        val v = ReaderStyle.clampLead(lead)
        prefs.readerLead = v
        emit(state.copy(readerLead = v))
    }

    fun applyReaderPara(dp: Float) {
        val v = ReaderStyle.clampPara(dp)
        prefs.readerParaDp = v
        emit(state.copy(readerParaDp = v))
    }

    fun applyAutoScroll(value: Boolean) {
        prefs.autoScroll = value
        emit(state.copy(autoScroll = value))
        toast(if (value) "已开启跟随播放自动滚动" else "已关闭跟随播放自动滚动")
    }

    /** 同步导入合并后以导入文件为准回填本地偏好。 */
    fun applyImportedSync(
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
    ) {
        val s = speed.coerceIn(0.5f, 3f)
        val back = seekBackSec.coerceIn(5, 60)
        val forward = seekForwardSec.coerceIn(5, 90)
        val font = ReaderStyle.clampFont(readerFontSp)
        val lead = ReaderStyle.clampLead(readerLead)
        val para = ReaderStyle.clampPara(readerParaDp)
        val cols = wallCols.coerceIn(2, 8)
        val wall = if (wallpaper in validWallpapers) wallpaper else "tint"
        val tint = tintStrength.coerceIn(0.6f, 1.4f)
        prefs.speed = s
        prefs.bilingual = bilingual
        prefs.autoNext = autoNext
        prefs.skipIntro = skipIntro
        prefs.gapless = gapless
        prefs.seekBackSec = back
        prefs.seekForwardSec = forward
        prefs.readerFontSp = font
        prefs.readerLead = lead
        prefs.readerParaDp = para
        prefs.autoScroll = autoScroll
        prefs.wallCols = cols
        prefs.wallpaper = wall
        prefs.tintStrength = tint
        emit(
            state.copy(
                speed = s,
                bilingual = bilingual,
                autoNext = autoNext,
                skipIntro = skipIntro,
                gapless = gapless,
                seekBackSec = back,
                seekForwardSec = forward,
                readerFontSp = font,
                readerLead = lead,
                readerParaDp = para,
                autoScroll = autoScroll,
                wallCols = cols,
                wallpaper = wall,
                tintStrength = tint,
            )
        )
        onSpeedChanged(s)
    }
}