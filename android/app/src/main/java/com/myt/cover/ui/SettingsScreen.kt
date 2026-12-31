package com.myt.cover.ui

import com.myt.cover.*

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.SLEEP_OPTIONS
import com.myt.cover.data.AiProviders
import com.myt.cover.feature.update.AppUpdatePhase
import com.myt.cover.feature.update.AppUpdateRules
import com.myt.cover.data.GeminiProtocol
import com.myt.cover.data.WebDavRules
import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.ui.resolveGlassQuality
import com.myt.cover.reader.ReaderStyle
import com.myt.cover.reader.SkipLevel
import com.myt.cover.theme.expressive.ExpressivePrefs
import kotlin.math.abs

private val SettingsSearchTextStyle = TextStyle(color = Tokens.T1, fontSize = TypeScale.Body)
private val SettingsFieldTextStyle = TextStyle(color = Tokens.T1, fontSize = TypeScale.Caption)

private data class SettingRow(
    val key: String,
    val icon: MpIconKind,
    val name: String,
    /** 右侧单行摘要（M8，对齐原型）：≤8 字，一眼扫完。 */
    val summary: String,
    /** 搜索用关键词：保留完整状态描述，但不再占据列表行高。 */
    val keywords: String = "",
)

/** 设置分组：去卡片、去描边、去底框，纯排版 + 发丝线；图标退为低对比索引。 */
@Composable
private fun SettingGroupCard(
    title: String,
    rows: List<SettingRow>,
    onClick: (SettingRow) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 26.dp),
    ) {
        Text(
            text = title,
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
            modifier = Modifier.padding(start = Space.M, bottom = 6.dp),
        )
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                Box(
                    Modifier
                        .padding(start = 52.dp, end = Space.M)
                        .fillMaxWidth()
                        .height(0.75.dp)
                        .background(Tokens.Hairline)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .cleanClick(pressScale = 0.985f) { onClick(row) }
                    .padding(start = Space.M, end = Space.M),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                MpIcon(row.icon, Modifier.size(18.dp), Tokens.T3)
                Text(
                    text = row.name,
                    color = Tokens.T1,
                    fontSize = TypeScale.Subtitle,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = (-0.15).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = row.summary,
                    color = Tokens.T3,
                    fontSize = TypeScale.Caption,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 158.dp),
                )
                MpIcon(MpIconKind.Back, Modifier.size(13.dp).rotate(180f), Tokens.T4)
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val show = vm.currentShow()
    val uriHandler = LocalUriHandler.current
    var query by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        vm.consumeRequestedSettingsPane()?.let { sheet = it }
    }
    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) vm.exportToUri(uri) }
    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.importFromUri(uri) }
    val exportOpmlLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/x-opml")
    ) { uri -> if (uri != null) vm.exportOpmlToUri(uri) }
    val importOpmlLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.importOpmlFromUri(uri) }
    val exportListenCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> if (uri != null) vm.exportListenCsvToUri(uri) }
    val exportNotesMdLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri -> if (uri != null) vm.exportNotesMarkdownToUri(uri) }
    val installPluginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.installPluginFromUri(uri) }
    val sleepText = if (vm.sleepKey == "off") "关" else vm.sleepLabel
    val context = LocalContext.current
    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (AndroidSettings.canDrawOverlays(context)) {
            vm.applyModuleFloat(true)
        } else {
            vm.toast("未授予“显示在其他应用上层”权限，悬浮字幕未开启")
        }
    }
    val toggleFloat: (Boolean) -> Unit = { on ->
        if (on && !AndroidSettings.canDrawOverlays(context)) {
            vm.toast("请允许“显示在其他应用上层”以显示悬浮字幕")
            overlayPermissionLauncher.launch(
                Intent(
                    AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                )
            )
        } else {
            vm.applyModuleFloat(on)
        }
    }
    // 11 组顺序、名称对齐 cover-tint-2026 原型 SET_PANES / PANE_ORDER。
    val rows = remember(
        vm.speed, sleepText, vm.skipIntro, vm.autoNext, vm.bilingual, vm.readerFontSp,
        vm.wallpaper, vm.tintStrength, vm.dockExpanded, vm.moduleTranscript, vm.moduleNotes,
        vm.pluginCardsEnabled, vm.moduleFloat, vm.moduleAodLyrics, vm.moduleStats, vm.moduleDiscover, vm.moduleVideo, vm.moduleLocal, vm.advanceSecs, vm.moduleLiveAsr,
        vm.asrModelReady, vm.asrModelSize,
        vm.refreshHours, vm.autoInbox, vm.subscriptions.size, vm.externalFeedUrls.size,
        vm.aiConfigured, vm.aiKeyMask, vm.autoBackup, vm.syncEnabled, vm.webDavLabel, vm.webDavConfigured,
        vm.pluginSummary(), ExpressivePrefs.enabled,
    ) {
        val moduleOnCount = listOf(vm.moduleTranscript, vm.moduleNotes, vm.moduleDiscover, vm.moduleVideo, vm.moduleLocal, vm.pluginCardsEnabled, vm.moduleFloat, vm.moduleAodLyrics, vm.moduleStats, vm.moduleLiveAsr).count { it }
        listOf(
        SettingRow(
            "play",
            MpIconKind.Play,
            "播放",
            "${formatSpeed(vm.speed)} · 睡眠$sleepText",
            "跳过片头${if (vm.skipIntro) "开" else "关"} · 自动连播${if (vm.autoNext) "开" else "关"}",
        ),
        SettingRow(
            "reader",
            MpIconKind.Book,
            "文字稿与字幕",
            "${if (vm.bilingual) "双语" else "英文"} · 字号${ReaderStyle.fontLabel(vm.readerFontSp)}",
            "双语并排 · 字号",
        ),
        SettingRow(
            "theme",
            MpIconKind.Sliders,
            "外观",
            "表现力 · ${AppViewModel.glassQualityLabel(vm.glassQuality)}",
            "壁纸 染色${AppViewModel.tintStrengthLabel(vm.tintStrength)} · 玻璃 · 底栏${if (vm.dockExpanded) "展开三段" else "悬浮胶囊"}",
        ),
        SettingRow(
            "modules",
            MpIconKind.Book,
            "模块开关",
            "已开 $moduleOnCount/10",
            "文字稿${if (vm.moduleTranscript) "开" else "关"} · 笔记${if (vm.moduleNotes) "开" else "关"} · 发现${if (vm.moduleDiscover) "开" else "关"} · 视频${if (vm.moduleVideo) "开" else "关"} · 本地文件${if (vm.moduleLocal) "开" else "关"} · 学习卡片${if (vm.pluginCardsEnabled) "开" else "关"} · 悬浮字幕${if (vm.moduleFloat) "开" else "关"} · 锁屏歌词${if (vm.moduleAodLyrics) "开" else "关"} · 统计${if (vm.moduleStats) "开" else "关"} · 实时识别${if (vm.moduleLiveAsr) "开" else "关"}",
        ),
        SettingRow(
            "models",
            MpIconKind.Download,
            "本地模型",
            if (vm.asrModelReady) "已就绪" else "未下载",
            "Vosk 英文模型 ${
                if (vm.asrModelReady) "已就绪 · ${formatBytes(vm.asrModelSize)}" else "未下载 · 约 42 MB"
            }",
        ),
        SettingRow(
            "auto",
            MpIconKind.Refresh,
            "自动刷新",
            if (vm.refreshHours > 0) "每 ${vm.refreshHours} 小时" else "手动刷新",
            "外部 RSS 刷新 · 收件箱${if (vm.autoInbox) "开" else "关"}",
        ),
        SettingRow(
            "subs",
            MpIconKind.Plus,
            "订阅与 RSS",
            "${vm.subscriptions.size} 个节目",
            "${vm.externalFeedUrls.size} 个外部源 · OPML · 代理与镜像",
        ),
        SettingRow(
            "study",
            MpIconKind.Sliders,
            "AI 与转写",
            if (vm.aiConfigured) "已配置" else "未配置",
            "在线模型 ${if (vm.aiConfigured) "${vm.aiProviderLabel} ${vm.aiKeyMask}" else "未配置"} · 本地 ASR ${if (vm.asrModelReady) "已就绪" else "未下载"}",
        ),
        SettingRow(
            "plugin",
            MpIconKind.Plug,
            "插件",
            "卡片${if (vm.pluginCardsEnabled) "开" else "关"}",
            vm.pluginSummary(),
        ),
        SettingRow(
            "data",
            MpIconKind.Folder,
            "数据管理",
            "备份${if (vm.autoBackup) "开" else "关"}",
            "自动备份 · 跨设备同步 ${when { vm.syncEnabled -> vm.webDavLabel; vm.webDavConfigured -> "已配置未开启"; else -> "未配置" }} · 导出导入",
        ),
        SettingRow(
            "about",
            MpIconKind.Info,
            "关于",
            BuildConfig.VERSION_NAME,
            "MVP · 诊断",
        ),
    )
    }
    val q = remember(query) { query.trim() }
    val filtered = remember(q, rows) {
        if (q.isEmpty()) rows else rows.filter {
            it.name.contains(q, true) || it.summary.contains(q, true) || it.keywords.contains(q, true)
        }
    }
    // M8：对齐原型——分组圆角卡 + 右侧单行摘要 + ›，去掉每行第二行说明。
    val groups = remember {
        listOf(
            "播放与阅读" to listOf("play", "reader", "theme"),
            "内容与服务" to listOf("modules", "models", "auto", "subs", "study", "plugin"),
            "数据与关于" to listOf("data", "about"),
        )
    }

    InkCanvas {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .padding(start = Space.M, end = Space.M, top = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircleButton(
                    icon = MpIconKind.Back,
                    contentDescription = "返回",
                    onClick = { vm.handleBack() },
                    size = 38.dp,
                    iconSize = 18.dp,
                    glass = false,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "设置",
                    color = Tokens.T1,
                    fontSize = TypeScale.DisplaySize,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-1.1).sp,
                    lineHeight = 36.sp,
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 108.dp),
            ) {
                item(key = "search") {
                    val searchShape = RoundedCornerShape(Radius.Tile)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.M)
                            .padding(top = 8.dp, bottom = 2.dp)
                            .height(42.dp)
                            .clip(searchShape)
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(horizontal = Space.S),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MpIcon(MpIconKind.Search, Modifier.size(16.dp), Tokens.T3)
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text("搜索设置项", color = Tokens.T3, fontSize = TypeScale.Label)
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = SettingsSearchTextStyle,
                                cursorBrush = SolidColor(Tokens.Accent),
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "搜索设置项" },
                            )
                        }
                        if (query.isNotEmpty()) {
                            Box(
                                modifier = Modifier.size(28.dp).iconDescription("清除搜索").cleanClick { query = "" },
                                contentAlignment = Alignment.Center,
                            ) {
                                MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T2)
                            }
                        }
                    }
                }
                val hasGroups = groups.any { (_, keys) -> filtered.any { it.key in keys } }
                if (!hasGroups) {
                    item(key = "empty") {
                        EmptyHint(
                            text = "没有匹配「$q」的设置项。",
                            icon = MpIconKind.Search,
                            actionText = "清除搜索",
                            onAction = { query = "" },
                        )
                    }
                }
                groups.forEach { (title, keys) ->
                    val grpRows = filtered.filter { it.key in keys }
                    if (grpRows.isNotEmpty()) {
                        item(key = "group:$title") {
                            SettingGroupCard(title, grpRows) { sheet = it.key }
                        }
                    }
                }
            }
        }
        when (sheet) {
            "play" -> GlassSheet(title = "播放", onDismiss = { sheet = null }) {
                ToggleRow(
                    label = "自动连播下一集",
                    checked = vm.autoNext,
                    onCheckedChange = { vm.applyAutoNext(it) },
                )
                ToggleRow(
                    label = "无缝接续（跳过片尾）",
                    checked = vm.gapless,
                    onCheckedChange = { vm.applyGapless(it) },
                )
                ToggleRow(
                    label = "跳过片头",
                    checked = vm.skipIntro,
                    onCheckedChange = { vm.applySkipIntro(it) },
                )
                SheetSectionLabel("实时识别")
                SheetRow(
                    label = "实时字幕提前量",
                    value = if (vm.advanceSecs == 0) "跟随播放" else "${vm.advanceSecs} 秒",
                ) {
                    sheet = "advance"
                }
                SheetSectionLabel("默认倍速")
                AppViewModel.SPEED_OPTIONS.forEach { value ->
                    val selected = abs(vm.speed - value) < 0.01f
                    SheetRow(
                        label = "${formatSpeed(value)} 倍速",
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applySpeed(value)
                        sheet = null
                    }
                }
                SheetSectionLabel("睡眠定时")
                SLEEP_OPTIONS.forEach { opt ->
                    SheetRow(
                        label = opt.label,
                        selected = vm.sleepKey == opt.key,
                        value = if (vm.sleepKey == opt.key) "当前" else null,
                    ) {
                        vm.setSleep(opt.key)
                        sheet = null
                    }
                }
                SheetSectionLabel("跳转")
                SheetRow(
                    label = "快退 / 快进",
                    value = "${vm.seekBackSec}″ / ${vm.seekForwardSec}″",
                ) {
                    sheet = "seek"
                }
                SheetSectionLabel("广告区间跳过")
                SheetRow(
                    label = "广告区间跳过",
                    supporting = if (vm.skipAds) "自动 · ${vm.skipLevel.label}" else "关闭",
                    value = "管理",
                ) {
                    sheet = "ads"
                }
            }
            "advance" -> GlassSheet(title = "实时字幕提前量", onDismiss = { sheet = null }) {
                listOf(
                    0 to "0 秒（跟随播放）",
                    15 to "15 秒",
                    30 to "30 秒",
                    60 to "60 秒（1 分钟）",
                    120 to "120 秒（2 分钟）",
                    300 to "300 秒（5 分钟）",
                ).forEach { (sec, label) ->
                    val selected = vm.advanceSecs == sec
                    SheetRow(
                        label = label,
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applyAdvanceSecs(sec)
                        sheet = null
                    }
                }
            }
            "modules" -> GlassSheet(title = "模块开关", onDismiss = { sheet = null }) {
                ToggleRow(
                    label = "文字稿与字幕",
                    checked = vm.moduleTranscript,
                    onCheckedChange = { vm.applyModuleTranscript(it) },
                )
                ToggleRow(
                    label = "实时识别",
                    checked = vm.moduleLiveAsr,
                    onCheckedChange = { vm.applyModuleLiveAsr(it) },
                )
                ToggleRow(
                    label = "笔记与书签",
                    checked = vm.moduleNotes,
                    onCheckedChange = { vm.applyModuleNotes(it) },
                )
                ToggleRow(
                    label = "发现与排行榜",
                    checked = vm.moduleDiscover,
                    onCheckedChange = { vm.applyModuleDiscover(it) },
                )
                ToggleRow(
                    label = "视频播放",
                    checked = vm.moduleVideo,
                    onCheckedChange = { vm.applyModuleVideo(it) },
                )
                ToggleRow(
                    label = "本地文件",
                    checked = vm.moduleLocal,
                    onCheckedChange = { vm.applyModuleLocal(it) },
                )
                ToggleRow(
                    label = "AI 学习卡片",
                    checked = vm.pluginCardsEnabled,
                    onCheckedChange = { vm.applyPluginCards(it) },
                )
                ToggleRow(
                    label = "统计与回顾",
                    checked = vm.moduleStats,
                    onCheckedChange = { vm.applyModuleStats(it) },
                )
                ToggleRow(
                    label = "悬浮字幕",
                    checked = vm.moduleFloat,
                    onCheckedChange = { toggleFloat(it) },
                )
                ToggleRow(
                    label = "锁屏歌词",
                    checked = vm.moduleAodLyrics,
                    onCheckedChange = { vm.applyModuleAodLyrics(it) },
                )
            }
            "models" -> GlassSheet(title = "本地模型", onDismiss = { sheet = null }) {
                AsrPanel(vm, vm.currentEpisode(), showDeleteModel = true)
                SheetSectionLabel("本地模型")
                SheetRow(
                    label = "转写模型",
                    value = if (vm.asrModelReady) "vosk-en · ${formatBytes(vm.asrModelSize)}" else "未下载",
                ) {
                    sheet = "asr"
                }
                SheetRow(
                    label = "翻译模型",
                    value = "未接入",
                ) {
                    vm.toast("本版未接入本地翻译模型")
                }
                SheetRow(
                    label = "清掉未使用的模型",
                    value = "清缓存",
                ) {
                    vm.clearTranscriptCache()
                    sheet = null
                }
            }
            "auto" -> GlassSheet(title = "自动刷新", onDismiss = { sheet = null }) {
                SheetSectionLabel("定时刷新订阅")
                listOf(0 to "手动刷新", 6 to "每 6 小时", 12 to "每 12 小时", 24 to "每天").forEach { (hours, label) ->
                    val selected = vm.refreshHours == hours
                    SheetRow(
                        label = label,
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applyRefreshHours(hours)
                    }
                }
                SheetRow(
                    label = "立即刷新全部订阅",
                    value = "${vm.externalFeedUrls.size} 个外部源",
                ) {
                    vm.refreshAllFeedsNow()
                }
                SheetSectionLabel("收件箱")
                ToggleRow(
                    label = "新单集进收件箱",
                    checked = vm.autoInbox,
                    onCheckedChange = { vm.applyAutoInbox(it) },
                )
                ToggleRow(
                    label = "只推我订阅的节目",
                    checked = vm.inboxSubsOnly,
                    onCheckedChange = { vm.applyInboxSubsOnly(it) },
                )
                SheetSectionLabel("自动下载")
                ToggleRow(
                    label = "新单集自动下载",
                    checked = vm.autoDownloadLatest,
                    onCheckedChange = { vm.applyAutoDownloadLatest(it) },
                )
            }
            "study" -> GlassSheet(title = "AI 与转写", onDismiss = { sheet = null }) {
                SheetSectionLabel("模型服务")
                SheetRow(
                    label = "在线模型服务",
                    value = if (vm.aiConfigured) "${vm.aiProviderLabel} · ${vm.aiKeyMask} · ${vm.aiModel}" else "未配置",
                ) {
                    sheet = "ai"
                }
                SheetRow(
                    label = "缓存",
                    value = "查看 / 清理",
                ) {
                    sheet = "cache"
                }
                SheetSectionLabel("本地能力")
                SheetRow(
                    label = "本地 ASR 模型",
                    value = when {
                        vm.asrModelReady -> "已就绪 · ${formatBytes(vm.asrModelSize)}"
                        vm.asrModelFraction != null -> "下载中 ${(vm.asrModelFraction!! * 100).toInt()}%"
                        else -> "未下载"
                    },
                ) {
                    sheet = "asr"
                }
                SheetRow(
                    label = "AI 学习卡片",
                    value = if (vm.pluginCardsEnabled) "已启用" else "已停用",
                ) {
                    sheet = "plugin"
                }
            }
            "cache" -> GlassSheet(title = "缓存", onDismiss = { sheet = null }) {
                LaunchedEffect(Unit) { vm.refreshCacheInfo() }
                SheetSectionLabel("磁盘占用")
                SheetRow(
                    label = "文字稿 / 译文缓存",
                    value = "${vm.transcriptCacheInfo.files} 个 · ${formatCacheSize(vm.transcriptCacheInfo.bytes)}",
                ) {}
                SheetRow(
                    label = "封面临时文件",
                    value = "${vm.coverCacheInfo.files} 张 · ${formatCacheSize(vm.coverCacheInfo.bytes)}",
                ) {}
                SheetSectionLabel("清理")
                SheetRow(
                    label = "清空缓存",
                    value = "清空",
                ) {
                    vm.clearAllCaches()
                }
            }
            "ai" -> GlassSheet(title = "在线模型", onDismiss = { sheet = null }) {
                val provider = AiProviders.byId(vm.aiProvider)
                val label = provider.label
                var keyInput by remember(vm.aiProvider) { mutableStateOf("") }
                SheetSectionLabel("服务商")
                AiProviders.ALL.forEach { item ->
                    val selected = vm.aiProvider == item.id
                    SheetRow(
                        label = item.label,
                        supporting = item.defaultModel.takeIf { it.isNotBlank() },
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applyAiProvider(item.id)
                    }
                }
                if (provider.editableBaseUrl) {
                    SheetSectionLabel("接口地址")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(Radius.Control))
                            .background(Tokens.A10)
                            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(Radius.Control))
                            .padding(horizontal = Space.S, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (vm.aiBaseUrl.isEmpty()) {
                                Text(
                                    text = provider.defaultBaseUrl.ifBlank { "https://api.example.com/v1" },
                                    color = Tokens.T3,
                                    fontSize = TypeScale.Caption,
                                    maxLines = 1,
                                )
                            }
                            BasicTextField(
                                value = vm.aiBaseUrl,
                                onValueChange = { vm.applyAiBaseUrl(it) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                textStyle = SettingsFieldTextStyle,
                                cursorBrush = SolidColor(Tokens.Accent),
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "AI 与转写地址" },
                            )
                        }
                    }
                }
                SheetSectionLabel("API Key")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(Radius.Control))
                        .background(Tokens.A10)
                        .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(Radius.Control))
                        .padding(horizontal = Space.S, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (keyInput.isEmpty()) {
                            Text(
                                text = if (provider.keyOptional) "API Key（可留空）" else "粘贴 $label API Key（输入时掩码）",
                                color = Tokens.T3,
                                fontSize = TypeScale.Caption,
                                maxLines = 1,
                            )
                        }
                        BasicTextField(
                            value = keyInput,
                            onValueChange = { keyInput = it },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            textStyle = SettingsFieldTextStyle,
                            cursorBrush = SolidColor(Tokens.Accent),
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label API Key" },
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    PrimaryPill(
                        text = if (vm.aiKeySaving) "保存中…" else "保存",
                        height = 32.dp,
                        fontSize = TypeScale.Meta,
                        onClick = {
                            if (!vm.aiKeySaving && vm.saveAiKey(keyInput)) keyInput = ""
                        },
                    )
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
                    Text(
                        text = if (vm.aiConfigured) "${vm.aiKeyMask} · ${vm.aiModel}" else "未配置在线模型",
                        color = if (vm.aiConfigured) Tokens.Accent else Tokens.T2,
                        fontSize = TypeScale.Caption,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (vm.aiConfigured && vm.aiKeyMask != "无需密钥") {
                    SheetRow(
                        label = "清除密钥",
                        value = "清除",
                    ) {
                        vm.clearAiKey()
                    }
                }
                SheetSectionLabel("模型")
                if (!provider.customModel) {
                    provider.models.forEach { model ->
                        val selected = vm.aiModel == model
                        SheetRow(
                            label = model,
                            supporting = if (model == provider.defaultModel) "默认" else null,
                            selected = selected,
                            value = if (selected) "当前" else null,
                        ) {
                            vm.applyAiModel(model)
                        }
                    }
                } else {
                    if (provider.models.isNotEmpty()) {
                        provider.models.forEach { model ->
                            val selected = vm.aiModel == model
                            SheetRow(
                                label = model,
                                supporting = if (model == provider.defaultModel) "默认" else null,
                                selected = selected,
                                value = if (selected) "当前" else null,
                            ) {
                                vm.applyAiModel(model)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(Radius.Control))
                            .background(Tokens.A10)
                            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(Radius.Control))
                            .padding(horizontal = Space.S, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (vm.aiModel.isEmpty()) {
                                Text(
                                    text = "输入模型名称",
                                    color = Tokens.T3,
                                    fontSize = TypeScale.Caption,
                                    maxLines = 1,
                                )
                            }
                            BasicTextField(
                                value = vm.aiModel,
                                onValueChange = { vm.applyAiModelInput(it) },
                                singleLine = true,
                                textStyle = SettingsFieldTextStyle,
                                cursorBrush = SolidColor(Tokens.Accent),
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "自定义模型名称" },
                            )
                        }
                    }
                }
                SheetSectionLabel("连接测试")
                SheetRow(
                    label = "测试连接",
                    value = if (vm.aiTesting) "测试中…" else "测试",
                ) {
                    vm.testAiConnection()
                }
                vm.aiTestMessage?.let { message ->
                    Text(
                        text = message,
                        color = if (message.startsWith("连接成功")) Tokens.Accent else Tokens.T2,
                        fontSize = TypeScale.Meta,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                    )
                }
            }
            "seek" -> GlassSheet(title = "快退 / 快进", onDismiss = { sheet = null }) {
                SheetSectionLabel("快退")
                AppViewModel.SEEK_BACK_OPTIONS.forEach { sec ->
                    val selected = vm.seekBackSec == sec
                    SheetRow(
                        label = "快退 $sec 秒",
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applySeekBack(sec)
                    }
                }
                SheetSectionLabel("快进")
                AppViewModel.SEEK_FORWARD_OPTIONS.forEach { sec ->
                    val selected = vm.seekForwardSec == sec
                    SheetRow(
                        label = "快进 $sec 秒",
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applySeekForward(sec)
                    }
                }
            }
            "reader" -> GlassSheet(title = "文字稿与字幕", onDismiss = { sheet = null }) {
                ReaderSettingsContent(vm)
            }
            "theme" -> GlassSheet(title = "外观", onDismiss = { sheet = null }) {
                SheetSectionLabel("玻璃材质")
                GlassQuality.entries.forEach { quality ->
                    val selected = vm.glassQuality == quality.key
                    SheetRow(
                        label = quality.label,
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applyGlassQuality(quality.key)
                    }
                }
                SheetSectionLabel("封面墙栏数")
                AppViewModel.WALL_COLS_OPTIONS.forEach { cols ->
                    val selected = vm.wallCols == cols
                    SheetRow(
                        label = "$cols 栏",
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applyWallCols(cols)
                    }
                }
                SheetSectionLabel("底栏形态")
                SheetRow(
                    label = "底栏形态",
                    value = if (vm.dockExpanded) "展开三段" else "悬浮胶囊",
                ) {
                    vm.toggleDock()
                    vm.toast(if (vm.dockExpanded) "底栏已切换为展开三段" else "底栏已切换为悬浮胶囊")
                }
            }
            "subs" -> GlassSheet(title = "订阅与 RSS", onDismiss = { sheet = null }) {
                var feedInput by remember { mutableStateOf("") }
                SheetSectionLabel("添加外部 RSS 源")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(Radius.Control))
                        .background(Tokens.A10)
                        .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(Radius.Control))
                        .padding(start = Space.S, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (feedInput.isEmpty()) {
                            Text("https://example.com/feed.xml", color = Tokens.T3, fontSize = TypeScale.Caption, maxLines = 1)
                        }
                        BasicTextField(
                            value = feedInput,
                            onValueChange = { feedInput = it },
                            singleLine = true,
                            textStyle = SettingsFieldTextStyle,
                            cursorBrush = SolidColor(Tokens.Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    PrimaryPill(
                        text = "添加",
                        height = 36.dp,
                        fontSize = TypeScale.Meta,
                        enabled = feedInput.isNotBlank(),
                        onClick = {
                            if (vm.addExternalFeed(feedInput)) feedInput = ""
                        },
                    )
                }
                if (vm.externalFeedUrls.isEmpty()) {
                } else {
                    vm.externalFeedUrls.forEach { url ->
                        val st = vm.externalFeedStates[url]
                        val host = url.substringAfter("://").substringBefore("/")
                        val loading = st?.loading == true
                        val error = st?.error
                        val name = st?.showName?.takeIf { it.isNotBlank() } ?: host
                        SheetRow(
                            label = when {
                                loading -> "$name · 加载中…"
                                error != null -> "$name · 上次失败"
                                else -> name
                            },
                            supporting = if (error != null) "失败原因：$error" else url,
                            value = when {
                                loading -> "加载中"
                                error != null -> "失败"
                                st != null && st.episodeCount > 0 -> "已解析"
                                else -> null
                            },
                        ) {
                            vm.refreshExternalFeed(url)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrimaryPill(
                                text = "刷新",
                                primary = false,
                                height = 30.dp,
                                fontSize = TypeScale.Meta,
                                onClick = { vm.refreshExternalFeed(url) },
                            )
                            Spacer(Modifier.width(6.dp))
                            PrimaryPill(
                                text = "移除源",
                                primary = false,
                                height = 30.dp,
                                fontSize = TypeScale.Meta,
                                onClick = { vm.removeExternalFeed(url) },
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
                SheetSectionLabel("OPML 导入导出")
                SheetRow(
                    label = "导出 OPML",
                    value = "${vm.subscriptions.size} 个节目",
                    leadingIcon = MpIconKind.Download,
                    divider = true,
                ) {
                    exportOpmlLauncher.launch("myt-subscriptions.opml")
                }
                SheetRow(
                    label = "导入 OPML",
                    value = "从文件",
                    leadingIcon = MpIconKind.Folder,
                    trailingChevron = true,
                ) {
                    importOpmlLauncher.launch(arrayOf("*/*"))
                }
                SheetSectionLabel("网络")
                SheetRow(
                    label = "代理与镜像",
                    value = vm.proxyLabel,
                    leadingIcon = MpIconKind.Sliders,
                    trailingChevron = true,
                ) {
                    sheet = "proxy"
                }
                SheetSectionLabel("内置节目")
                val builtIn = vm.shows.filterNot { it.external }
                builtIn.forEachIndexed { index, s ->
                    val on = vm.isSubscribed(s.id)
                    SheetRow(
                        label = s.name,
                        supporting = "${s.host} · ${s.cat}",
                        selected = on,
                        value = if (on) "已订阅" else "未订阅",
                        divider = index < builtIn.lastIndex,
                    ) {
                        vm.toggleSubscription(s.id)
                    }
                }
            }
            "asr" -> GlassSheet(title = "离线语音转写 · Vosk", onDismiss = { sheet = null }) {
                AsrPanel(vm, vm.currentEpisode(), showDeleteModel = true)
            }
            "data" -> GlassSheet(title = "数据管理", onDismiss = { sheet = null }) {
                SheetSectionLabel("备份与同步")
                ToggleRow(
                    label = "自动备份",
                    checked = vm.autoBackup,
                    onCheckedChange = { vm.applyAutoBackup(it) },
                )
                ToggleRow(
                    label = "跨设备同步",
                    supporting = when {
                        vm.webDavConfigured && vm.lastSyncAt > 0L -> "上次同步 ${formatDateTime(vm.lastSyncAt)}"
                        vm.webDavConfigured -> vm.webDavLabel
                        else -> "未配置"
                    },
                    checked = vm.syncEnabled,
                    onCheckedChange = { on ->
                        if (on && !vm.webDavConfigured) {
                            sheet = "sync"
                            vm.toast("请先配置 WebDAV 地址与账号")
                        } else {
                            vm.applySyncEnabled(on)
                        }
                    },
                )
                SheetRow(
                    label = "WebDAV 配置",
                    value = vm.webDavLabel,
                ) {
                    sheet = "sync"
                }
                if (vm.syncMessage != null) {
                    Text(
                        text = vm.syncMessage ?: "",
                        color = if (vm.syncMessage!!.startsWith("同步失败")) Tokens.Live else Tokens.T2,
                        fontSize = TypeScale.Meta,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                    )
                }
                SheetSectionLabel("导出 / 导入")
                SheetRow(
                    label = "导出全部数据",
                    value = "JSON · CSV · MD",
                ) {
                    sheet = "export"
                }
                SheetRow(
                    label = "导入数据并合并",
                    value = "从 JSON 文件",
                ) {
                    importJsonLauncher.launch(arrayOf("*/*"))
                }
                SheetSectionLabel("下载与离线")
                SheetRow(
                    label = "下载管理",
                    value = "${vm.downloadedIds.size} 集 · ${formatBytes(vm.downloadedTotalBytes())}",
                ) {
                    sheet = null
                    vm.openDownloads()
                }
                SheetRow(
                    label = if (vm.asrModelReady) "离线语音模型已就绪" else "离线语音模型未下载",
                    value = if (vm.asrModelReady) formatBytes(vm.asrModelSize) else "管理",
                ) {
                    sheet = "asr"
                }
                SheetRow(
                    label = "清空文字稿缓存",
                ) {
                    vm.clearTranscriptCache()
                    sheet = null
                }
                SheetSectionLabel("清理")
                SheetRow(
                    label = "清除本地数据",
                    value = "需二次确认",
                ) {
                    sheet = "wipe"
                }
            }
            "export" -> GlassSheet(title = "导出数据", onDismiss = { sheet = null }) {
                SheetRow(
                    label = "全部数据（JSON）",
                    value = "${vm.progress.size} 集进度",
                ) {
                    exportJsonLauncher.launch("myt-sync.json")
                }
                SheetRow(
                    label = "收听记录（CSV）",
                    value = "${vm.listenLog.days.size} 天",
                ) {
                    exportListenCsvLauncher.launch("myt-listen-log.csv")
                }
                SheetRow(
                    label = "笔记与书签（Markdown）",
                    value = "${vm.notes.size} 笔记 · ${vm.bookmarks.size} 书签",
                ) {
                    exportNotesMdLauncher.launch("myt-notes-bookmarks.md")
                }
            }
            "sync" -> GlassSheet(title = "跨设备同步 · WebDAV", onDismiss = { sheet = null }) {
                var urlInput by remember(vm.webDavUrl) { mutableStateOf(vm.webDavUrl) }
                var userInput by remember(vm.webDavUser) { mutableStateOf(vm.webDavUser) }
                var passInput by remember { mutableStateOf("") }
                SheetSectionLabel("目录地址")
                SettingsInputBox(
                    value = urlInput,
                    placeholder = "https://dav.example.com/remote.php/dav/files/user/MyTranscript/",
                    onValueChange = { urlInput = it },
                )
                SheetSectionLabel("用户名")
                SettingsInputBox(
                    value = userInput,
                    placeholder = "WebDAV 用户名（可留空）",
                    onValueChange = { userInput = it },
                )
                SheetSectionLabel("应用密码")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(Radius.Control))
                        .background(Tokens.A10)
                        .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(Radius.Control))
                        .padding(horizontal = Space.S, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (passInput.isEmpty()) {
                            Text(
                                if (vm.webDavHasPassword) "已保存密码（留空则保持不变）" else "WebDAV 应用密码（输入时掩码）",
                                color = Tokens.T3,
                                fontSize = TypeScale.Caption,
                                maxLines = 1,
                            )
                        }
                        BasicTextField(
                            value = passInput,
                            onValueChange = { passInput = it },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            textStyle = SettingsFieldTextStyle,
                            cursorBrush = SolidColor(Tokens.Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    PrimaryPill(
                        text = if (vm.webDavSaving) "保存中…" else "保存",
                        height = 32.dp,
                        fontSize = TypeScale.Meta,
                        onClick = {
                            if (!vm.webDavSaving && vm.saveWebDavConfig(urlInput, userInput, passInput)) passInput = ""
                        },
                    )
                }
                SheetSectionLabel("同步")
                ToggleRow(
                    label = "启用跨设备同步",
                    supporting = if (vm.webDavConfigured) null else "先保存上方配置",
                    checked = vm.syncEnabled,
                    onCheckedChange = { on ->
                        if (on && !vm.webDavConfigured) {
                            vm.toast("请先保存 WebDAV 目录地址")
                        } else {
                            vm.applySyncEnabled(on)
                        }
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    PrimaryPill(
                        text = if (vm.syncBusy) "同步中…" else "立即同步",
                        enabled = vm.webDavConfigured && !vm.syncBusy,
                        height = 38.dp,
                        fontSize = TypeScale.Caption,
                        onClick = { vm.syncNow() },
                    )
                }
                Text(
                    text = vm.syncMessage ?: if (vm.lastSyncAt > 0L) "上次同步：${formatDateTime(vm.lastSyncAt)}" else "尚未同步",
                    color = if (vm.syncMessage?.startsWith("同步失败") == true) Tokens.Live else Tokens.T3,
                    fontSize = TypeScale.Meta,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                )
            }
            "wipe" -> GlassSheet(title = "清除本地数据", onDismiss = { sheet = null }) {
                var confirm by remember { mutableStateOf<String?>(null) }
                if (confirm == null) {
                    SheetRow(
                        label = "清除收听记录",
                        value = "需二次确认",
                    ) { confirm = "listen" }
                    SheetRow(
                        label = "清除全部数据",
                        value = "需二次确认",
                    ) { confirm = "all" }
                } else {
                    val all = confirm == "all"
                    GlassNote(
                        if (all) {
                            "将清空全部本地数据，且无法恢复；应用会立即重启。"
                        } else {
                            "将清除全部收听进度与统计。"
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        PrimaryPill(
                            text = if (all) "确认清除全部数据" else "确认清除收听记录",
                            primary = true,
                            height = 38.dp,
                            fontSize = TypeScale.Caption,
                            onClick = {
                                sheet = null
                                if (all) vm.wipeAllLocalData() else vm.clearListenRecords()
                            },
                        )
                        Spacer(Modifier.width(10.dp))
                        PrimaryPill(
                            text = "取消",
                            primary = false,
                            height = 38.dp,
                            fontSize = TypeScale.Caption,
                            onClick = { confirm = null },
                        )
                    }
                }
            }
            "proxy" -> GlassSheet(title = "代理与镜像", onDismiss = { sheet = null }) {
                var mirrorInput by remember(vm.mirrorBase) { mutableStateOf(vm.mirrorBase) }
                SheetRow(
                    label = "直连",
                    value = if (vm.proxyMode == "direct") "当前" else null,
                ) {
                    vm.applyNetMode("direct")
                }
                SheetRow(
                    label = "走系统代理",
                    value = if (vm.proxyMode == "system") "当前" else null,
                ) {
                    vm.applyNetMode("system")
                }
                SheetRow(
                    label = "自建镜像",
                    value = if (vm.proxyMode == "mirror") "当前" else if (vm.mirrorBase.isBlank()) "未配置" else "已配置",
                ) {
                    vm.applyNetMode("mirror")
                }
                SheetSectionLabel("自建镜像网关")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(Radius.Control))
                        .background(Tokens.A10)
                        .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(Radius.Control))
                        .padding(horizontal = Space.S, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (mirrorInput.isEmpty()) {
                            Text("https://mirror.example.com/{url}", color = Tokens.T3, fontSize = TypeScale.Caption, maxLines = 1)
                        }
                        BasicTextField(
                            value = mirrorInput,
                            onValueChange = { mirrorInput = it },
                            singleLine = true,
                            textStyle = SettingsFieldTextStyle,
                            cursorBrush = SolidColor(Tokens.Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    PrimaryPill(
                        text = "保存",
                        height = 32.dp,
                        fontSize = TypeScale.Meta,
                        onClick = { vm.applyMirrorBase(mirrorInput) },
                    )
                }
            }
            "plugin" -> GlassSheet(title = "插件", onDismiss = { sheet = null }) {
                SheetSectionLabel("内置插件")
                if (vm.moduleTranscript) {
                    SheetRow(
                        label = "文字稿库",
                        value = "内置 · 已启用",
                    ) {
                        val ep = vm.currentEpisode()
                        if (ep != null) {
                            sheet = null
                            vm.openReader(ep.id)
                        } else {
                            vm.toast("当前没有可阅读的单集")
                        }
                    }
                }
                ToggleRow(
                    label = "悬浮字幕",
                    checked = vm.moduleFloat,
                    onCheckedChange = { toggleFloat(it) },
                )
                ToggleRow(
                    label = "学习卡片",
                    checked = vm.pluginCardsEnabled,
                    onCheckedChange = { vm.applyPluginCards(it) },
                )
                if (vm.pluginCardsEnabled) {
                    SheetRow(
                        label = "打开学习卡片",
                        value = "打开",
                    ) {
                        sheet = null
                        vm.openPluginCards()
                    }
                }
                SheetSectionLabel("安装插件")
                SheetRow(
                    label = "安装插件",
                    value = "从文件",
                ) {
                    installPluginLauncher.launch(arrayOf("application/json", "application/zip", "*/*"))
                }
                if (vm.installedPlugins.isNotEmpty()) {
                    SheetSectionLabel("已安装的外部插件（${vm.installedPlugins.size}）")
                    vm.installedPlugins.forEach { plugin ->
                        val meta = buildString {
                            if (plugin.description.isNotBlank()) append(plugin.description).append("\n")
                            append("宿主能力：").append(com.myt.cover.data.PluginRules.capabilitySummary(plugin))
                            if (plugin.author.isNotBlank()) append(" · 作者 ").append(plugin.author)
                        }
                        ToggleRow(
                            label = "${plugin.name} · v${plugin.version}",
                            supporting = meta,
                            checked = plugin.enabled,
                            onCheckedChange = { vm.toggleInstalledPlugin(plugin.id) },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrimaryPill(
                                text = "移除",
                                primary = false,
                                height = 28.dp,
                                fontSize = TypeScale.Meta,
                                onClick = { vm.removeInstalledPlugin(plugin.id) },
                            )
                        }
                    }
                }
                PlatformPluginsSection(onChanged = { vm.refreshPlatformAudioSources() })
            }
            "ads" -> GlassSheet(title = "广告区间跳过", onDismiss = { sheet = null }) {
                ToggleRow(
                    label = "自动跳过已识别的广告区间",
                    checked = vm.skipAds,
                    onCheckedChange = { vm.toggleAdAutoSkip() },
                )
                SheetSectionLabel("跳过级别")
                SkipLevel.entries.forEach { level ->
                    val selected = vm.skipLevel == level
                    SheetRow(
                        label = level.label,
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applySkipLevel(level)
                    }
                }
            }
            "licenses" -> GlassSheet(title = "开源许可", onDismiss = { sheet = null }) {
                SheetSectionLabel("本项目")
                Text(
                    text = "MIT License\n\nCopyright (c) 2026 MyTranscript\n\n特此授予任何获得本软件及相关文档文件副本的人免费使用、复制、修改、合并、发布、分发、再许可和/或销售本软件的权利，不受限制，包括但不限于使用、复制、修改、合并、发布、分发、再许可和/或销售本软件的权利，但须遵守以下条件：上述版权声明和本许可声明应包含在本软件的所有副本或实质部分中。\n\n本软件按“原样”提供，不附带任何明示或暗示的担保，包括但不限于适销性、特定用途适用性和非侵权性的担保。",
                    color = Tokens.T2,
                    fontSize = TypeScale.Caption,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
                )
                SheetSectionLabel("第三方依赖")
                Text(
                    text = "· Kotlin / kotlinx.coroutines（Apache-2.0）\n" +
                        "· Jetpack Compose / AndroidX / Material 3（Apache-2.0）\n" +
                        "· AndroidX Media3 / ExoPlayer（Apache-2.0）\n" +
                        "· Vosk Android 离线语音识别（Apache-2.0）\n" +
                        "· org.json（JSON-java 许可）\n\n" +
                        "各组件版权归其作者所有；完整许可文本见对应依赖仓库与打包元数据。",
                    color = Tokens.T2,
                    fontSize = TypeScale.Caption,
                    lineHeight = 21.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
                )
            }
            "about" -> GlassSheet(title = "关于 MyTranscript", onDismiss = { sheet = null }) {
                val up = vm.appUpdateUi
                val upShowDetail = up.phase == AppUpdatePhase.Available ||
                    up.phase == AppUpdatePhase.Downloading ||
                    up.phase == AppUpdatePhase.ReadyToInstall ||
                    (up.phase == AppUpdatePhase.Failed && up.asset != null)
                SheetRow(
                    label = "检查更新",
                    value = when (up.phase) {
                        AppUpdatePhase.Idle -> "未检查"
                        AppUpdatePhase.Checking -> "检查中…"
                        AppUpdatePhase.UpToDate -> "已是最新"
                        AppUpdatePhase.Available -> "发现新版本"
                        AppUpdatePhase.Downloading -> "下载中 ${(up.progress * 100).toInt()}%"
                        AppUpdatePhase.ReadyToInstall -> "待安装"
                        AppUpdatePhase.Failed -> if (up.isDownloadFailure) "下载失败，点击重试" else "检查失败，点击重试"
                    },
                    supporting = if (upShowDetail && up.release != null) {
                        buildString {
                            append("新版本 ${up.release.versionLabel}")
                            up.asset?.let { append(" · ${AppUpdateRules.formatBytes(it.size)}") }
                        }
                    } else {
                        null
                    },
                ) {
                    when (up.phase) {
                        AppUpdatePhase.Available -> vm.downloadAppUpdate()
                        AppUpdatePhase.Downloading -> vm.cancelAppUpdateDownload()
                        AppUpdatePhase.ReadyToInstall -> vm.installAppUpdate()
                        AppUpdatePhase.Failed -> if (up.isDownloadFailure) vm.downloadAppUpdate() else vm.checkAppUpdate()
                        AppUpdatePhase.Checking -> Unit
                        else -> vm.checkAppUpdate()
                    }
                }
                if (upShowDetail) {
                    Column(Modifier.padding(horizontal = 22.dp, vertical = 6.dp)) {
                        if (up.notes.isNotBlank()) {
                            Text(
                                text = up.notes,
                                color = Tokens.T2,
                                fontSize = TypeScale.Meta,
                                lineHeight = 19.sp,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (up.phase == AppUpdatePhase.Downloading) {
                            val total = up.assetSizeBytes
                            val label = if (total > 0L) {
                                "${AppUpdateRules.formatBytes(up.downloadedBytes)} / ${AppUpdateRules.formatBytes(total)}"
                            } else {
                                AppUpdateRules.formatBytes(up.downloadedBytes)
                            }
                            Text(
                                text = label,
                                color = Tokens.T3,
                                fontSize = TypeScale.Meta,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        if (up.phase == AppUpdatePhase.Failed && up.error.isNotBlank()) {
                            Text(
                                text = up.error,
                                color = Tokens.T3,
                                fontSize = TypeScale.Meta,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
                SheetRow(
                    label = "开源许可",
                    value = "MIT",
                ) { sheet = "licenses" }
                SheetRow(
                    label = "项目主页",
                    supporting = "github.com/lzoreal/MyTranscript-GPUI",
                    value = "在浏览器打开",
                ) {
                    runCatching { uriHandler.openUri("https://github.com/lzoreal/MyTranscript-GPUI") }
                        .onFailure { vm.toast("无法打开浏览器：${it.message ?: "未找到可用的浏览器"}") }
                }
                Column(Modifier.padding(horizontal = 22.dp, vertical = 8.dp)) {
                    Text(
                        text = "MyTranscript Cover MVP",
                        color = Tokens.T1,
                        fontSize = TypeScale.SectionTitle,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = BuildConfig.VERSION_NAME,
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun SheetSectionLabel(text: String) {
    Text(
        text = text,
        color = Tokens.T3,
        fontSize = TypeScale.Meta,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.4.sp,
        modifier = Modifier.padding(start = 22.dp, top = Space.S, bottom = 2.dp),
    )
}

@Composable
private fun SettingsInputBox(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.M, vertical = 6.dp)
            .clip(RoundedCornerShape(Radius.Tile))
            .background(Tokens.A06)
            .padding(horizontal = Space.S, vertical = 11.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = Tokens.T3, fontSize = TypeScale.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = SettingsFieldTextStyle,
            cursorBrush = SolidColor(Tokens.Accent),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
        )
    }
}

private fun formatDateTime(ms: Long): String {
    if (ms <= 0L) return "—"
    return java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))
}


