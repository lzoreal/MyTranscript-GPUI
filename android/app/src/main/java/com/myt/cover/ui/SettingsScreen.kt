package com.myt.cover.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.SLEEP_OPTIONS
import com.myt.cover.data.GeminiProtocol
import com.myt.cover.data.WebDavRules
import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.ui.resolveGlassQuality
import com.myt.cover.reader.ReaderStyle
import com.myt.cover.reader.SkipLevel
import kotlin.math.abs

private val SettingsSearchTextStyle = TextStyle(color = Tokens.T1, fontSize = 15.sp)
private val SettingsFieldTextStyle = TextStyle(color = Tokens.T1, fontSize = 13.sp)

private data class SettingRow(
    val key: String,
    val icon: MpIconKind,
    val name: String,
    /** 右侧单行摘要（M8，对齐原型）：≤8 字，一眼扫完。 */
    val summary: String,
    /** 搜索用关键词：保留完整状态描述，但不再占据列表行高。 */
    val keywords: String = "",
)

/** M8：原型式设置分组卡——圆角卡 + 小标题 + 行（图标方块 / 标题 / 右侧单行摘要 / ›）。 */
@Composable
private fun SettingGroupCard(
    title: String,
    rows: List<SettingRow>,
    onClick: (SettingRow) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Tokens.Card),
    ) {
        Text(
            text = title,
            color = Tokens.T3,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp),
        )
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                Box(
                    Modifier
                        .padding(horizontal = 14.dp)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.06f))
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .cleanClick(pressScale = 0.99f) { onClick(row) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Tokens.A10),
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(row.icon, Modifier.size(17.dp), Tokens.T1)
                }
                Text(
                    text = row.name,
                    color = Tokens.T1,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = row.summary,
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 150.dp),
                )
                MpIcon(MpIconKind.Back, Modifier.size(15.dp).rotate(180f), Tokens.T3)
            }
        }
        Spacer(Modifier.height(6.dp))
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
        vm.pluginCardsEnabled, vm.moduleFloat, vm.moduleStats, vm.advanceSecs, vm.moduleLiveAsr,
        vm.asrModelReady, vm.asrModelSize,
        vm.refreshHours, vm.autoInbox, vm.subscriptions.size, vm.externalFeedUrls.size,
        vm.aiConfigured, vm.aiKeyMask, vm.autoBackup, vm.syncEnabled, vm.webDavLabel, vm.webDavConfigured,
        vm.pluginSummary(),
    ) {
        val moduleOnCount = listOf(vm.moduleTranscript, vm.moduleNotes, vm.pluginCardsEnabled, vm.moduleFloat, vm.moduleStats, vm.moduleLiveAsr).count { it }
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
            "${AppViewModel.wallpaperLabel(vm.wallpaper)} · ${AppViewModel.glassQualityLabel(vm.glassQuality)}",
            "壁纸 染色${AppViewModel.tintStrengthLabel(vm.tintStrength)} · 玻璃 · 底栏${if (vm.dockExpanded) "展开三段" else "悬浮胶囊"}",
        ),
        SettingRow(
            "modules",
            MpIconKind.Book,
            "模块开关",
            "已开 $moduleOnCount/6",
            "文字稿${if (vm.moduleTranscript) "开" else "关"} · 笔记${if (vm.moduleNotes) "开" else "关"} · 学习卡片${if (vm.pluginCardsEnabled) "开" else "关"} · 悬浮字幕${if (vm.moduleFloat) "开" else "关"} · 统计${if (vm.moduleStats) "开" else "关"} · 实时识别${if (vm.moduleLiveAsr) "开" else "关"}",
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
            "AI 接口",
            if (vm.aiConfigured) "已配置" else "未配置",
            "在线模型 ${if (vm.aiConfigured) "Gemini ${vm.aiKeyMask}" else "未配置"} · 本地 ASR ${if (vm.asrModelReady) "已就绪" else "未下载"}",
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
            "0.1.0",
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

    UtilityTintBackground(show = show) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(title = "设置", onBack = { vm.handleBack() })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 128.dp),
            ) {
                item(key = "search") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 10.dp)
                            .height(46.dp)
                            .clip(RoundedCornerShape(Radius.Pill))
                            .background(Color(0x2610171E))
                            .border(0.75.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(Radius.Pill))
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MpIcon(MpIconKind.Search, Modifier.size(17.dp), Tokens.T2)
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text("搜索设置项", color = Tokens.T3, fontSize = 15.sp)
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = SettingsSearchTextStyle,
                                cursorBrush = SolidColor(Tokens.Accent),
                                modifier = Modifier.fillMaxWidth(),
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
                        EmptyHint("没有匹配「$q」的设置项。")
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
                item(key = "note") {
                    Text(
                        text = "播放速度、睡眠定时、译文显示这些高频项，在播放页和阅读页可以直接改，不用进设置。",
                        color = Tokens.T3,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
                    )
                }
            }
        }
        when (sheet) {
            "play" -> GlassSheet(title = "播放", onDismiss = { sheet = null }) {
                ToggleRow(
                    label = "自动连播下一集",
                    supporting = "播完后自动从头播放同节目的下一集；睡眠选「播完本集」时不连播",
                    checked = vm.autoNext,
                    onCheckedChange = { vm.applyAutoNext(it) },
                )
                ToggleRow(
                    label = "无缝接续（跳过片尾）",
                    supporting = "单集剩余不到 15 秒时提前切入下一集；需开启自动连播，睡眠选「播完本集」时不生效",
                    checked = vm.gapless,
                    onCheckedChange = { vm.applyGapless(it) },
                )
                ToggleRow(
                    label = "跳过片头",
                    supporting = "从开头播放时自动跳过前 15 秒；从上次进度续播不受影响",
                    checked = vm.skipIntro,
                    onCheckedChange = { vm.applySkipIntro(it) },
                )
                SheetSectionLabel("实时识别")
                SheetRow(
                    label = "实时字幕提前量",
                    supporting = "识别跑到播放前面多少秒；0 表示只跟随播放",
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
                    supporting = "播放页左右跳转按钮的步长",
                    value = "${vm.seekBackSec}″ / ${vm.seekForwardSec}″",
                ) {
                    sheet = "seek"
                }
                SheetSectionLabel("广告区间跳过")
                SheetRow(
                    label = "广告区间跳过",
                    supporting = if (vm.skipAds) "自动跳过已开启 · ${vm.skipLevel.label}" else "自动跳过已关闭 · ${vm.skipLevel.label}",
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
                        supporting = if (sec == 0) "只识别已经播到的部分，不提前" else "播放器实时识别提前 $sec 秒预识别",
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applyAdvanceSecs(sec)
                        sheet = null
                    }
                }
                Text(
                    text = "提前量越大，越早看到还没播到的字幕，但更吃 CPU 与本机模型速度；运行中修改立即生效，不必重新开启。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
            "modules" -> GlassSheet(title = "模块开关", onDismiss = { sheet = null }) {
                ToggleRow(
                    label = "文字稿与字幕",
                    supporting = "关闭后不显示看文字稿 / 读文字稿入口，直接打开时提示模块已关闭",
                    checked = vm.moduleTranscript,
                    onCheckedChange = { vm.applyModuleTranscript(it) },
                )
                ToggleRow(
                    label = "实时识别",
                    supporting = "实时 ASR、提前识别与本地模型：播放中每约 5 秒识别一批，结果只在本次会话显示；关闭后播放器与阅读页不显示实时识别入口",
                    checked = vm.moduleLiveAsr,
                    onCheckedChange = { vm.applyModuleLiveAsr(it) },
                )
                ToggleRow(
                    label = "笔记与书签",
                    supporting = "关闭后句子长按卡只保留复制、朗读和跳转，不显示记笔记与加为书签",
                    checked = vm.moduleNotes,
                    onCheckedChange = { vm.applyModuleNotes(it) },
                )
                ToggleRow(
                    label = "AI 学习卡片",
                    supporting = "从当前单集文字稿挑 4 句生成学习卡片；关闭后入口不显示",
                    checked = vm.pluginCardsEnabled,
                    onCheckedChange = { vm.applyPluginCards(it) },
                )
                ToggleRow(
                    label = "统计与回顾",
                    supporting = "关闭后我的页与底栏长按菜单不再显示收听统计入口",
                    checked = vm.moduleStats,
                    onCheckedChange = { vm.applyModuleStats(it) },
                )
                ToggleRow(
                    label = "悬浮字幕",
                    supporting = "播放时在其他应用上层显示当前句字幕窗（可拖动）；首次开启需授予系统悬浮窗权限",
                    checked = vm.moduleFloat,
                    onCheckedChange = { toggleFloat(it) },
                )
                Text(
                    text = "逐项开关页面与功能：关掉的模块不渲染入口，而不是点了才报错。修改立即生效并存到本机。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
            "models" -> GlassSheet(title = "本地模型", onDismiss = { sheet = null }) {
                AsrPanel(vm, vm.currentEpisode(), showDeleteModel = true)
                SheetSectionLabel("本地模型")
                SheetRow(
                    label = "转写模型",
                    supporting = "Vosk 英文小模型，离线转写已下载音频；不联网",
                    value = if (vm.asrModelReady) "vosk-en · ${formatBytes(vm.asrModelSize)}" else "未下载",
                ) {
                    sheet = "asr"
                }
                SheetRow(
                    label = "翻译模型",
                    supporting = "中文译文来自 RSS 内嵌双语稿，本版未接入本地翻译模型",
                    value = "未接入",
                ) {
                    vm.toast("本版未接入本地翻译模型")
                }
                SheetRow(
                    label = "清掉未使用的模型",
                    supporting = "删除离线转写缓存与在线文字稿缓存；已下载音频与语音模型保留",
                    value = "清缓存",
                ) {
                    vm.clearTranscriptCache()
                    sheet = null
                }
                Text(
                    text = "本地模型只保存在本机：目前提供英文离线语音转写模型（约 42 MB）；在线 Gemini 请在 设置 → AI 接口 单独配置。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
            "auto" -> GlassSheet(title = "自动刷新", onDismiss = { sheet = null }) {
                SheetSectionLabel("定时刷新订阅")
                listOf(0 to "手动刷新", 6 to "每 6 小时", 12 to "每 12 小时", 24 to "每天").forEach { (hours, label) ->
                    val selected = vm.refreshHours == hours
                    SheetRow(
                        label = label,
                        supporting = if (hours == 0) "打开应用时不自动刷新外部 RSS" else "打开应用时若距上次刷新超过 $hours 小时，在后台刷新外部 RSS",
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applyRefreshHours(hours)
                    }
                }
                SheetRow(
                    label = "立即刷新全部订阅",
                    supporting = "请求全部外部 RSS 源；内置节目目录随应用打包无需刷新",
                    value = "${vm.externalFeedUrls.size} 个外部源",
                ) {
                    vm.refreshAllFeedsNow()
                }
                SheetSectionLabel("收件箱")
                ToggleRow(
                    label = "新单集进收件箱",
                    supporting = "关闭后收件箱不再自动收集订阅节目的最新一集",
                    checked = vm.autoInbox,
                    onCheckedChange = { vm.applyAutoInbox(it) },
                )
                ToggleRow(
                    label = "只推我订阅的节目",
                    supporting = "关闭后收件箱会显示全部节目的最新一集",
                    checked = vm.inboxSubsOnly,
                    onCheckedChange = { vm.applyInboxSubsOnly(it) },
                )
                SheetSectionLabel("自动下载")
                ToggleRow(
                    label = "新单集自动下载",
                    supporting = "刷新外部 RSS 发现新单集时，自动把最新一集加入下载队列（默认关闭）",
                    checked = vm.autoDownloadLatest,
                    onCheckedChange = { vm.applyAutoDownloadLatest(it) },
                )
                Text(
                    text = "后台刷新只在打开应用时检查是否到期；没有常驻后台服务，不消耗流量直到打开应用。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
            "study" -> GlassSheet(title = "AI 接口", onDismiss = { sheet = null }) {
                SheetSectionLabel("模型服务")
                SheetRow(
                    label = "在线模型服务",
                    supporting = "Gemini 用于广告段语义扫描、AI 章节、本集问答与生词释义；密钥加密存本机、不可回看",
                    value = if (vm.aiConfigured) "${vm.aiKeyMask} · ${vm.aiModel}" else "未配置",
                ) {
                    sheet = "ai"
                }
                SheetRow(
                    label = "缓存",
                    supporting = "查看文字稿 / 译文缓存与封面临时文件的真实占用，或一键清空（内置稿与语音模型不受影响）",
                    value = "查看 / 清理",
                ) {
                    sheet = "cache"
                }
                SheetSectionLabel("本地能力")
                SheetRow(
                    label = "本地 ASR 模型",
                    supporting = "Vosk 英文小模型约 42 MB；用本机转写已下载音频，仅英文、无中文译文",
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
                    supporting = "本地从当前单集文字稿挑 4 句中英文句子生成学习卡片",
                    value = if (vm.pluginCardsEnabled) "已启用" else "已停用",
                ) {
                    sheet = "plugin"
                }
                Text(
                    text = "密钥已加密保存在本机，界面不可查看、只显示末四位；只在你点 AI 按钮时使用。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
            "cache" -> GlassSheet(title = "缓存", onDismiss = { sheet = null }) {
                LaunchedEffect(Unit) { vm.refreshCacheInfo() }
                SheetSectionLabel("磁盘占用")
                SheetRow(
                    label = "文字稿 / 译文缓存",
                    supporting = "缓存在本机的在线文字稿、双语译文与本机转写结果；内置文字稿不计入",
                    value = "${vm.transcriptCacheInfo.files} 个 · ${formatCacheSize(vm.transcriptCacheInfo.bytes)}",
                ) {}
                SheetRow(
                    label = "封面临时文件",
                    supporting = "外部 RSS 节目下载的封面缓存；清空后下次显示会重新下载",
                    value = "${vm.coverCacheInfo.files} 张 · ${formatCacheSize(vm.coverCacheInfo.bytes)}",
                ) {}
                SheetSectionLabel("清理")
                SheetRow(
                    label = "清空缓存",
                    supporting = "删除上面两类缓存；已下载音频、离线语音模型、订阅、笔记与书签均保留",
                    value = "清空",
                ) {
                    vm.clearAllCaches()
                }
                Text(
                    text = "缓存大小来自本机真实文件统计，不显示虚构占用；内置双语文字稿随应用打包，不占这两类缓存，清空后仍可离线阅读。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
            "ai" -> GlassSheet(title = "在线模型 · Gemini", onDismiss = { sheet = null }) {
                var keyInput by remember { mutableStateOf("") }
                Text(
                    text = "支持 Google Gemini API：配置后可到单集页使用「AI 语义扫描」找广告段、「AI 生成章节」、本集问答「AI 回答」以及生词本「AI 释义」。密钥只经本机加密保存，界面永远只显示末四位。",
                    color = Tokens.T2,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                )
                SheetSectionLabel("API Key")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Tokens.A10)
                        .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (keyInput.isEmpty()) {
                            Text("粘贴 Gemini API Key（输入时掩码）", color = Tokens.T3, fontSize = 13.sp, maxLines = 1)
                        }
                        BasicTextField(
                            value = keyInput,
                            onValueChange = { keyInput = it },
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
                        text = if (vm.aiKeySaving) "保存中…" else "保存",
                        height = 32.dp,
                        fontSize = 12.sp,
                        onClick = {
                            if (!vm.aiKeySaving && vm.saveAiKey(keyInput)) keyInput = ""
                        },
                    )
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
                    Text(
                        text = if (vm.aiConfigured) "${vm.aiKeyMask} · ${vm.aiModel}" else "未配置在线模型",
                        color = if (vm.aiConfigured) Tokens.Accent else Tokens.T2,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "完整密钥不可查看，只在本机加密保存，仅用于向 AI 服务发起请求",
                        color = Tokens.T3,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (vm.aiConfigured) {
                    SheetRow(
                        label = "清除密钥",
                        supporting = "移除本机保存的 Gemini 密钥；已缓存的 AI 广告段与 AI 章节仍保留，可继续使用或手动清除",
                        value = "清除",
                    ) {
                        vm.clearAiKey()
                    }
                }
                SheetSectionLabel("模型")
                GeminiProtocol.MODELS.forEach { model ->
                    val selected = vm.aiModel == model
                    SheetRow(
                        label = model,
                        supporting = when (model) {
                            "gemini-2.5-flash" -> "默认：速度与质量平衡，适合广告扫描、章节和问答"
                            "gemini-2.5-pro" -> "更强推理，适合长单集与复杂问题，耗时与额度消耗更高"
                            else -> "轻量快速模型，作为兼容备选"
                        },
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applyAiModel(model)
                    }
                }
                SheetSectionLabel("连接测试")
                SheetRow(
                    label = "测试连接",
                    supporting = "向 Gemini 发送一次最小请求，验证密钥与当前模型是否可用；不会写入任何单集数据",
                    value = if (vm.aiTesting) "测试中…" else "测试",
                ) {
                    vm.testAiConnection()
                }
                vm.aiTestMessage?.let { message ->
                    Text(
                        text = message,
                        color = if (message.startsWith("连接成功")) Tokens.Accent else Tokens.T2,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                    )
                }
                Text(
                    text = "提示：AI 广告段、AI 章节、本集问答与生词释义只在你点击对应 AI 按钮时才会上传必要片段（带时间戳的文字稿、命中的原话或单词与译文）；未配置密钥时本地功能照常可用。若无法直连 Google，请在 设置 → 订阅与 RSS → 代理与镜像 切换「走系统代理」或「自建镜像」后再点测试连接。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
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
                Text(
                    text = "播放页左右两侧的跳转按钮会立即使用新的步长；默认快退 15 秒、快进 30 秒。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
            "reader" -> GlassSheet(title = "文字稿与字幕", onDismiss = { sheet = null }) {
                ReaderSettingsContent(vm)
            }
            "theme" -> GlassSheet(title = "外观", onDismiss = { sheet = null }) {
                SheetSectionLabel("壁纸样式")
                AppViewModel.WALLPAPERS.forEach { (key, label) ->
                    val selected = vm.wallpaper == key
                    SheetRow(
                        label = label,
                        supporting = when (key) {
                            "tint" -> "当前节目封面主色逐层渐变（默认）"
                            "dusk" -> "封面色向暮色紫压暗，低对比夜间氛围"
                            "split" -> "上半亮、下半深的分层封面色"
                            "noir" -> "封面色大幅压向墨黑，只保留少量染色"
                            else -> null
                        },
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applyWallpaper(key)
                    }
                }
                SheetSectionLabel("封面染色强度")
                AppViewModel.TINT_STRENGTHS.forEach { (value, label) ->
                    val selected = abs(vm.tintStrength - value) < 0.01f
                    SheetRow(
                        label = label,
                        supporting = when (value) {
                            0.75f -> "更接近默认深色，封面色更克制"
                            1f -> "标准映射：c1 主色 → c2 深色"
                            else -> "提高主色饱和度与占比"
                        },
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applyTintStrength(value)
                    }
                }
                Text(
                    text = "壁纸与强度只改变封面染色背景的派生方式，颜色仍然完全来自当前节目封面的主色，没有独立主题色。封面墙栏数在封面墙双指捏合调整，也可在下方直接选择。",
                    color = Tokens.T2,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
                SheetSectionLabel("玻璃材质")
                GlassQuality.entries.forEach { quality ->
                    val selected = vm.glassQuality == quality.key
                    val effectiveLabel = resolveGlassQuality(quality).label
                    SheetRow(
                        label = quality.label,
                        supporting = if (quality == GlassQuality.AUTO) {
                            "${quality.summary}（本机实际：$effectiveLabel）"
                        } else {
                            quality.summary
                        },
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applyGlassQuality(quality.key)
                    }
                }
                Text(
                    text = "玻璃材质只影响底栏、顶栏、浮层和圆形玻璃按钮的后景采样/折射与高光细节，按设备 GPU 能力保存在本机，不随跨端同步覆盖其他设备。",
                    color = Tokens.T2,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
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
                    supporting = "悬浮胶囊：收起时左圆钮 + 正在播放胶囊 + 搜索圆钮；展开三段：播客 / 电台 / 搜索标签栏。点底栏左圆钮可随时切换",
                    value = if (vm.dockExpanded) "展开三段" else "悬浮胶囊",
                ) {
                    vm.toggleDock()
                    vm.toast(if (vm.dockExpanded) "底栏已切换为展开三段" else "底栏已切换为悬浮胶囊")
                }
            }
            "subs" -> GlassSheet(title = "订阅与 RSS · ${vm.subscriptions.size} 个订阅", onDismiss = { sheet = null }) {
                var feedInput by remember { mutableStateOf("") }
                Text(
                    text = "点击切换内置节目的订阅状态。也可以添外部 RSS 源：添加后会拉取节目与单集信息，并自动加入封面墙、订阅与搜索；也支持用 OPML 文件一次导入多个源。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                )
                SheetSectionLabel("添加外部 RSS 源 · ${vm.externalFeedUrls.size} 个")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Tokens.A10)
                        .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (feedInput.isEmpty()) {
                            Text("https://example.com/feed.xml", color = Tokens.T3, fontSize = 13.sp, maxLines = 1)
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
                        height = 32.dp,
                        fontSize = 12.sp,
                        onClick = {
                            if (vm.addExternalFeed(feedInput)) feedInput = ""
                        },
                    )
                }
                if (vm.externalFeedUrls.isEmpty()) {
                    Text(
                        text = "还没有外部 RSS 源。在下方填入节目的 RSS 地址后，会在后台拉取节目与单集信息；有章节或视频的集会自动识别。",
                        color = Tokens.T3,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                    )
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
                            supporting = when {
                                loading -> "正在抓取并解析 RSS… · $url"
                                error != null -> "失败原因：$error"
                                st != null && st.episodeCount > 0 -> "${st.episodeCount} 集 · 已加入封面墙与订阅 · $url"
                                else -> url
                            },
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
                                fontSize = 11.sp,
                                onClick = { vm.refreshExternalFeed(url) },
                            )
                            Spacer(Modifier.width(6.dp))
                            PrimaryPill(
                                text = "移除源",
                                primary = false,
                                height = 30.dp,
                                fontSize = 11.sp,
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
                    supporting = "把当前 ${vm.subscriptions.size} 个已订阅节目（含外部 RSS）写成 .opml 文件",
                    value = "${vm.subscriptions.size} 个节目",
                ) {
                    exportOpmlLauncher.launch("myt-subscriptions.opml")
                }
                SheetRow(
                    label = "导入 OPML",
                    supporting = "用 OPML 从其他播客应用导入订阅；已内置的节目自动归位，其余作为外部源添加",
                    value = "从文件",
                ) {
                    importOpmlLauncher.launch(arrayOf("*/*"))
                }
                SheetSectionLabel("网络")
                SheetRow(
                    label = "代理与镜像",
                    supporting = "直连 / 走系统代理 / 自建镜像；影响 RSS 刷新、榜单、电台、封面、文字稿与 AI 请求",
                    value = vm.proxyLabel,
                ) {
                    sheet = "proxy"
                }
                SheetSectionLabel("内置节目")
                vm.shows.filterNot { it.external }.forEach { s ->
                    val on = vm.isSubscribed(s.id)
                    SheetRow(
                        label = s.name,
                        supporting = "${s.host} · ${s.cat}",
                        selected = on,
                        value = if (on) "已订阅" else "未订阅",
                    ) {
                        vm.toggleSubscription(s.id)
                    }
                }
            }
            "asr" -> GlassSheet(title = "离线语音转写 · Vosk", onDismiss = { sheet = null }) {
                AsrPanel(vm, vm.currentEpisode(), showDeleteModel = true)
                Text(
                    text = "英文离线语音模型（约 42 MB）。下载中断后会自动续传；转写全程在本机完成、不联网不上传，目前仅支持英文，结果按单集保存在本机。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
            "data" -> GlassSheet(title = "数据管理", onDismiss = { sheet = null }) {
                SheetSectionLabel("备份与同步")
                ToggleRow(
                    label = "自动备份",
                    supporting = "每天最多一份，只保留最近 ${com.myt.cover.data.BackupRules.KEEP} 份（当前 ${vm.backupCount} 份${if (vm.lastBackupDate.isNotBlank()) " · 最近 ${vm.lastBackupDate}" else ""}）；只存本机、不联网",
                    checked = vm.autoBackup,
                    onCheckedChange = { vm.applyAutoBackup(it) },
                )
                ToggleRow(
                    label = "跨设备同步",
                    supporting = when {
                        vm.webDavConfigured && vm.lastSyncAt > 0L -> "WebDAV · ${vm.webDavLabel} · 上次同步 ${formatDateTime(vm.lastSyncAt)}"
                        vm.webDavConfigured -> "WebDAV · ${vm.webDavLabel} · 开启后上传本机快照并下载合并"
                        else -> "未配置：先点下方「WebDAV 配置」填写目录与账号（密码加密保存、不回显）"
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
                    supporting = "坚果云 / Nextcloud 等支持 WebDAV 的目录；只同步进度、订阅、收藏与偏好（不含音频、下载文件与 Key）",
                    value = vm.webDavLabel,
                ) {
                    sheet = "sync"
                }
                if (vm.syncMessage != null) {
                    Text(
                        text = vm.syncMessage ?: "",
                        color = if (vm.syncMessage!!.startsWith("同步失败")) Tokens.Live else Tokens.T2,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                    )
                }
                SheetSectionLabel("导出 / 导入")
                SheetRow(
                    label = "导出全部数据",
                    supporting = "全部数据（JSON）/ 收听记录（CSV）/ 笔记与书签（Markdown），写到系统文件选择的位置",
                    value = "JSON · CSV · MD",
                ) {
                    sheet = "export"
                }
                SheetRow(
                    label = "导入数据并合并",
                    supporting = "进度取较大值，订阅与收藏取并集，偏好以导入文件为准",
                    value = "从 JSON 文件",
                ) {
                    importJsonLauncher.launch(arrayOf("*/*"))
                }
                SheetSectionLabel("下载与离线")
                SheetRow(
                    label = "下载管理",
                    supporting = "查看已下载音频、正在下载的任务与占用空间",
                    value = "${vm.downloadedIds.size} 集 · ${formatBytes(vm.downloadedTotalBytes())}",
                ) {
                    sheet = null
                    vm.openDownloads()
                }
                SheetRow(
                    label = if (vm.asrModelReady) "离线语音模型已就绪" else "离线语音模型未下载",
                    supporting = "Vosk 英文小模型约 42 MB；下载并解压后可在本机转写已下载音频，仅英文、无中文译文",
                    value = if (vm.asrModelReady) formatBytes(vm.asrModelSize) else "管理",
                ) {
                    sheet = "asr"
                }
                SheetRow(
                    label = "清空文字稿缓存",
                    supporting = "删除已缓存的在线文字稿与本机离线 ASR 结果（内置稿与离线语音模型不受影响）",
                ) {
                    vm.clearTranscriptCache()
                    sheet = null
                }
                SheetSectionLabel("清理")
                SheetRow(
                    label = "清除本地数据",
                    supporting = "清除收听记录，或清空全部偏好/密钥/本机文件并重置应用（需二次确认）",
                    value = "需二次确认",
                ) {
                    sheet = "wipe"
                }
                Text(
                    text = "进度与偏好保存在本机；当前已记录 ${vm.progress.size} 集进度，收藏 ${vm.favorites.size} 集。没有官方账号后端：可在本机导出 JSON / CSV / Markdown 文件，或配置自己的 WebDAV 目录做跨设备同步。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
            "export" -> GlassSheet(title = "导出数据", onDismiss = { sheet = null }) {
                Text(
                    text = "导出写到系统文件选择器指定的位置，不上传服务器。JSON 可在另一台设备导入合并；CSV 可用表格软件打开；Markdown 可粘进任意笔记软件。",
                    color = Tokens.T2,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                )
                SheetSectionLabel("全部数据（JSON）")
                SheetRow(
                    label = "全部数据（JSON）",
                    supporting = "进度 / 订阅 / 收藏 / 偏好（含摘录、笔记、精听进度与广告修正）",
                    value = "${vm.progress.size} 集进度",
                ) {
                    exportJsonLauncher.launch("myt-sync.json")
                }
                SheetSectionLabel("收听记录（CSV）")
                SheetRow(
                    label = "收听记录（CSV）",
                    supporting = "按天统计总时长、单集数与各节目收听时长，UTF-8 CSV",
                    value = "${vm.listenLog.days.size} 天",
                ) {
                    exportListenCsvLauncher.launch("myt-listen-log.csv")
                }
                SheetSectionLabel("笔记与书签（Markdown）")
                SheetRow(
                    label = "笔记与书签（Markdown）",
                    supporting = "精听复述笔记与句子书签（含原文、译文与时间点）",
                    value = "${vm.notes.size} 笔记 · ${vm.bookmarks.size} 书签",
                ) {
                    exportNotesMdLauncher.launch("myt-notes-bookmarks.md")
                }
            }
            "sync" -> GlassSheet(title = "跨设备同步 · WebDAV", onDismiss = { sheet = null }) {
                var urlInput by remember(vm.webDavUrl) { mutableStateOf(vm.webDavUrl) }
                var userInput by remember(vm.webDavUser) { mutableStateOf(vm.webDavUser) }
                var passInput by remember { mutableStateOf("") }
                Text(
                    text = "填写你的 WebDAV 目录地址（如坚果云 / Nextcloud 的远程目录）。同步文件固定为目录下的 ${com.myt.cover.data.WebDavRules.SYNC_FILE_NAME}：先下载远端快照与本机合并，再上传合并结果，进度取较大值、订阅与收藏取并集；不包含音频、下载文件、文字稿与 API Key。",
                    color = Tokens.T2,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                )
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
                        .clip(RoundedCornerShape(14.dp))
                        .background(Tokens.A10)
                        .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (passInput.isEmpty()) {
                            Text(
                                if (vm.webDavHasPassword) "已保存密码（留空则保持不变）" else "WebDAV 应用密码（输入时掩码）",
                                color = Tokens.T3,
                                fontSize = 13.sp,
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
                        fontSize = 12.sp,
                        onClick = {
                            if (!vm.webDavSaving && vm.saveWebDavConfig(urlInput, userInput, passInput)) passInput = ""
                        },
                    )
                }
                Text(
                    text = "当前：${if (vm.webDavConfigured) "${vm.webDavUrl} · 用户 ${WebDavRules.maskUser(vm.webDavUser)} · 密码${if (vm.webDavHasPassword) "已保存" else "未设置"}" else "未配置"}\n需要 https 开头的目录地址；密码加密保存在本机、界面不回显；修改地址或用户名后需重新输入密码。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
                )
                SheetSectionLabel("同步")
                ToggleRow(
                    label = "启用跨设备同步",
                    supporting = if (vm.webDavConfigured) "开启时会立即同步一次，之后可随时点「立即同步」" else "先保存上方 WebDAV 配置再开启",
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
                        fontSize = 13.sp,
                        onClick = { vm.syncNow() },
                    )
                }
                Text(
                    text = vm.syncMessage ?: if (vm.lastSyncAt > 0L) "上次同步：${formatDateTime(vm.lastSyncAt)}" else "尚未同步。同步不会常驻后台，只在开启开关或点「立即同步」时执行。",
                    color = if (vm.syncMessage?.startsWith("同步失败") == true) Tokens.Live else Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                )
            }
            "wipe" -> GlassSheet(title = "清除本地数据", onDismiss = { sheet = null }) {
                var confirm by remember { mutableStateOf<String?>(null) }
                if (confirm == null) {
                    Text(
                        text = "破坏性操作，均需二次确认后才执行。",
                        color = Tokens.T2,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                    )
                    SheetRow(
                        label = "清除收听记录",
                        supporting = "重置全部单集的收听进度、继续收听、收听历史与统计；保留订阅、收藏、笔记与下载文件",
                        value = "需二次确认",
                    ) { confirm = "listen" }
                    SheetRow(
                        label = "清除全部数据",
                        supporting = "清空偏好、本机文件、缓存与全部密钥，应用回到首次安装状态",
                        value = "需二次确认",
                    ) { confirm = "all" }
                } else {
                    val all = confirm == "all"
                    GlassNote(
                        if (all) {
                            "即将清空全部本地数据（偏好、AI 与 WebDAV 密钥、订阅与收藏、笔记书签、本地文件、下载、缓存与插件），且无法恢复；应用会立即重置并重启。"
                        } else {
                            "即将清除全部收听进度、收听历史与统计；订阅、收藏、笔记、书签与下载文件不受影响。"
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
                            fontSize = 13.sp,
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
                            fontSize = 13.sp,
                            onClick = { confirm = null },
                        )
                    }
                }
            }
            "proxy" -> GlassSheet(title = "代理与镜像", onDismiss = { sheet = null }) {
                var mirrorInput by remember(vm.mirrorBase) { mutableStateOf(vm.mirrorBase) }
                Text(
                    text = "直连或走系统代理会影响 RSS 刷新、榜单、电台、封面、文字稿与 AI 请求（音频下载与离线模型始终走系统网络）；自建镜像会把全部远程请求改发到你的镜像网关。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                )
                SheetRow(
                    label = "直连",
                    supporting = "忽略系统代理，直接连接远端地址",
                    value = if (vm.proxyMode == "direct") "当前" else null,
                ) {
                    vm.applyNetMode("direct")
                }
                SheetRow(
                    label = "走系统代理",
                    supporting = "跟随 Wi-Fi / 移动网络的系统 HTTP 代理（例如 Clash）",
                    value = if (vm.proxyMode == "system") "当前" else null,
                ) {
                    vm.applyNetMode("system")
                }
                SheetRow(
                    label = "自建镜像",
                    supporting = "把 RSS / 榜单与电台目录 / 封面 / 文字稿请求改写到镜像网关；Gemini、WebDAV、模型下载等 API 请求不经镜像",
                    value = if (vm.proxyMode == "mirror") "当前" else if (vm.mirrorBase.isBlank()) "未配置" else "已配置",
                ) {
                    vm.applyNetMode("mirror")
                }
                SheetSectionLabel("自建镜像网关")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Tokens.A10)
                        .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (mirrorInput.isEmpty()) {
                            Text("https://mirror.example.com/{url}", color = Tokens.T3, fontSize = 13.sp, maxLines = 1)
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
                        fontSize = 12.sp,
                        onClick = { vm.applyMirrorBase(mirrorInput) },
                    )
                }
                Text(
                    text = "支持三种写法：{url} 占位符（替换为 URL 编码后的原地址）、以 ?url= 结尾的查询参数，或直接把镜像地址作为路径前缀。当前路由：${vm.proxyLabel}${if (vm.mirrorBase.isNotBlank()) " · ${vm.mirrorBase}" else ""}",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                )
            }
            "plugin" -> GlassSheet(title = "插件", onDismiss = { sheet = null }) {
                SheetSectionLabel("内置插件")
                SheetRow(
                    label = "文字稿库",
                    supporting = "内置插件：阅读 / 搜索 / 笔记书签 / 生词本与文字稿库检索",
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
                ToggleRow(
                    label = "悬浮字幕",
                    supporting = "内置插件：播放时在系统上层显示当前句，可拖动；需授予“显示在其他应用上层”权限",
                    checked = vm.moduleFloat,
                    onCheckedChange = { toggleFloat(it) },
                )
                ToggleRow(
                    label = "学习卡片",
                    supporting = "从当前单集的文字稿挑 4 句中英文句子生成卡片，点「去听」跳到对应时间点",
                    checked = vm.pluginCardsEnabled,
                    onCheckedChange = { vm.applyPluginCards(it) },
                )
                SheetRow(
                    label = "打开学习卡片",
                    supporting = "使用当前单集（${vm.currentEpisode()?.title ?: "未选中单集"}）的文字稿生成卡片",
                    value = if (vm.pluginCardsEnabled) "打开" else "已停用",
                ) {
                    if (!vm.pluginCardsEnabled) {
                        vm.toast("学习卡片已停用，请先打开开关")
                    } else {
                        sheet = null
                        vm.openPluginCards()
                    }
                }
                SheetSectionLabel("安装插件")
                SheetRow(
                    label = "安装插件",
                    supporting = "从文件选择插件清单（.json，或含 plugin.json 的 .zip）；只校验并登记声明式清单与宿主能力授权，不执行插件脚本，也拿不到密钥与原始存储",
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
                            Text(
                                text = "id: ${plugin.id} · ${if (plugin.enabled) "已启用" else "已停用"}",
                                color = Tokens.T3,
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f),
                            )
                            PrimaryPill(
                                text = "移除",
                                primary = false,
                                height = 28.dp,
                                fontSize = 11.sp,
                                onClick = { vm.removeInstalledPlugin(plugin.id) },
                            )
                        }
                    }
                }
                Text(
                    text = "内置插件（文字稿库、悬浮字幕、学习卡片）随应用提供；第三方插件需要你手动导入插件文件，安装前会明确列出它要读取的内容，不运行任何脚本，也无法读取你的 AI 密钥与原始数据。插件可随时停用或移除。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
            "ads" -> GlassSheet(title = "广告区间跳过", onDismiss = { sheet = null }) {
                ToggleRow(
                    label = "自动跳过已识别的广告区间",
                    supporting = "仅在播放本集时生效：播放到疑似广告/推广/寒暄区间会自动跳到段尾；离开该集或关闭开关即停止",
                    checked = vm.skipAds,
                    onCheckedChange = { vm.toggleAdAutoSkip() },
                )
                SheetSectionLabel("跳过级别")
                SkipLevel.entries.forEach { level ->
                    val selected = vm.skipLevel == level
                    SheetRow(
                        label = level.label,
                        supporting = when (level) {
                            SkipLevel.Ads -> "只自动跳过明确广告（sponsored by / 本节目由…赞助 / 优惠码 等）"
                            SkipLevel.AdsPromo -> "同时跳过广告与自我推广（subscribe / patreon / 周边 等）"
                            SkipLevel.All -> "连同开场客套与题外话（how are you doing / 题外话 等）一起跳过"
                        },
                        selected = selected,
                        value = if (selected) "当前" else null,
                    ) {
                        vm.applySkipLevel(level)
                    }
                }
                Text(
                    text = "广告区间由本机文字稿启发式扫描得出（对齐桌面端 adscan 口径），可能漏判或误判；配置 Gemini 后可在单集页「广告区间」点「AI 语义扫描」补找漏判，并逐段核对、忽略或手动标记；单集页「跳过这段」可随时手动跳过。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
            "licenses" -> GlassSheet(title = "开源许可", onDismiss = { sheet = null }) {
                SheetSectionLabel("本项目")
                Text(
                    text = "MIT License\n\nCopyright (c) 2026 MyTranscript\n\n特此授予任何获得本软件及相关文档文件副本的人免费使用、复制、修改、合并、发布、分发、再许可和/或销售本软件的权利，不受限制，包括但不限于使用、复制、修改、合并、发布、分发、再许可和/或销售本软件的权利，但须遵守以下条件：上述版权声明和本许可声明应包含在本软件的所有副本或实质部分中。\n\n本软件按“原样”提供，不附带任何明示或暗示的担保，包括但不限于适销性、特定用途适用性和非侵权性的担保。",
                    color = Tokens.T2,
                    fontSize = 13.sp,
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
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
                )
            }
            "about" -> GlassSheet(title = "关于 MyTranscript", onDismiss = { sheet = null }) {
                SheetRow(
                    label = "开源许可",
                    supporting = "MIT License · 2026；第三方依赖（Kotlin / Coroutines / Jetpack Compose / Media3 / Vosk 等）版权与许可归各自作者所有",
                    value = "MIT",
                ) { sheet = "licenses" }
                SheetRow(
                    label = "项目主页",
                    supporting = "github.com/lzoreal/MyTranscript",
                    value = "在浏览器打开",
                ) {
                    runCatching { uriHandler.openUri("https://github.com/lzoreal/MyTranscript") }
                        .onFailure { vm.toast("无法打开浏览器：${it.message ?: "未找到可用的浏览器"}") }
                }
                Column(Modifier.padding(horizontal = 22.dp, vertical = 8.dp)) {
                    Text(
                        text = "MyTranscript Cover MVP",
                        color = Tokens.T1,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = "版本 0.1.0 · 原生 Kotlin + Jetpack Compose + Media3",
                        color = Tokens.T2,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = "本地优先的播客客户端：订阅与 RSS、离线下载、双语文字稿、章节与视频、电台直播、AI 章节 / 广告段 / 本集问答（自备 Gemini Key）、离线英文转写、精听复读、摘录与收听统计。\n" +
                            "· 数据默认只存本机：可导出 JSON / CSV / Markdown，或填写 WebDAV 目录做跨设备同步；自动备份保留最近 7 份。\n" +
                            "· 需要知道的限制：跨设备同步需要自备 WebDAV 目录，AI 功能需要自备 Gemini Key；离线转写仅支持英文；广告段识别与 AI 结果可能漏判，可逐段忽略或手动修正；无在线音频的示例单集仅提供文字稿。",
                        color = Tokens.T2,
                        fontSize = 13.sp,
                        lineHeight = 21.sp,
                        modifier = Modifier.padding(top = 14.dp),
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
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.4.sp,
        modifier = Modifier.padding(start = 22.dp, top = 12.dp, bottom = 2.dp),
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
            .padding(horizontal = 18.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Tokens.A10)
            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = Tokens.T3, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = SettingsFieldTextStyle,
            cursorBrush = SolidColor(Tokens.Accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun formatDateTime(ms: Long): String {
    if (ms <= 0L) return "—"
    return java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))
}

/** 缓存面板按真实字节显示：小文件用 B/KB，避免 2 KB 被四舍五入成 0.0 MB。 */
private fun formatCacheSize(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}
