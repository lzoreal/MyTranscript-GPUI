package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.myt.cover.AppViewModel
import com.myt.cover.data.AiProviders
import com.myt.cover.data.NetMode
import com.myt.cover.reader.ReaderStyle
import com.myt.cover.reader.SkipLevel
import java.util.Locale
import kotlin.math.abs
import com.myt.cover.theme.store.ThemeStore
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.Motion
import com.myt.cover.ui.motion.Matter
import com.myt.cover.ui.formatCacheSize

/** 设置页一级分组：默认只露出常用 4 张卡，其余按主题分页；「全部」保留完整长页供搜索/查找。 */
internal enum class ExSettingsGroup(val label: String, val cards: Set<ExSettingsCard>) {
    All("全部", ExSettingsCard.entries.toSet()),
    Common("常用", setOf(ExSettingsCard.Appearance, ExSettingsCard.Playback, ExSettingsCard.Subtitle, ExSettingsCard.Modules)),
    Content("内容与订阅", setOf(ExSettingsCard.LiveAsr, ExSettingsCard.SkipAds, ExSettingsCard.Refresh, ExSettingsCard.Subs)),
    Ai("AI 与转写", setOf(ExSettingsCard.AiModel, ExSettingsCard.AsrModel)),
    Data("数据", setOf(ExSettingsCard.Cache, ExSettingsCard.Data, ExSettingsCard.Sync)),
    System("系统", setOf(ExSettingsCard.Plugins, ExSettingsCard.About)),
}

internal fun ExSettingsCard.settingsGroup(): ExSettingsGroup =
    ExSettingsGroup.entries.firstOrNull { it != ExSettingsGroup.All && this in it.cards } ?: ExSettingsGroup.Common

/** 设置：只保留本主题真正生效的项，不摆占位分类与假入口。 */
@Composable
fun ExSettingsView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val settingsArchetype = themeSettingsArchetype(LocalExTheme.current)
    // 设置项搜索：页面内局部状态（与经典设置页同为 UI 本地过滤，不进 VM）。
    var query by remember { mutableStateOf("") }
    var group by remember(settingsArchetype) {
        mutableStateOf(if (settingsArchetype == "cards") ExSettingsGroup.All else ExSettingsGroup.Common)
    }
    val q = query.trim()
    val searching = q.isNotEmpty()
    fun show(card: ExSettingsCard): Boolean =
        if (searching) ExpressiveMapping.settingsCardMatches(card, q)
        else if (settingsArchetype == "cards") true
        else group == ExSettingsGroup.All || card.settingsGroup() == group
    // 分区直达（全部功能 → 内置插件 / 关于与诊断；主题外观 → 外观）：先切到目标分组，滚到对应卡片后清空定位。
    val appearanceReq = remember { BringIntoViewRequester() }
    val pluginsReq = remember { BringIntoViewRequester() }
    val aboutReq = remember { BringIntoViewRequester() }
    LaunchedEffect(state.settingsFocus, q, group) {
        val target = state.settingsFocus ?: return@LaunchedEffect
        if (!searching && target.settingsGroup() != group) {
            group = target.settingsGroup()
            return@LaunchedEffect
        }
        val req = when (target) {
            ExSettingsCard.Appearance -> appearanceReq
            ExSettingsCard.Plugins -> pluginsReq
            ExSettingsCard.About -> aboutReq
            else -> null
        }
        if (req != null) {
            withFrameNanos { }
            withFrameNanos { }
            req.bringIntoView()
        }
        send(ExIntent.ClearSettingsFocus)
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = 16.dp),
    ) {
        // 对齐 SimpMusic SettingTopBar：透明 TopAppBar，18sp SemiBold 标题 + 32dp 返回键；右挂外观键。
        ExTopBar(
            title = "设置",
            backContentDescription = "返回",
            onBack = { send(ExIntent.Back) },
            trailingShift = 10.dp,
            trailing = {
                ExGlyphButton(
                    glyph = if (state.dark) ExGlyphKind.Sun else ExGlyphKind.Moon,
                    contentDescription = if (state.dark) "切换到亮色" else "切换到暗色",
                    onClick = {
                        send(ExIntent.SetAppearance(if (state.dark) ExAppearance.Light else ExAppearance.Dark))
                    },
                    size = 40.dp,
                    iconSize = 19.dp,
                    glass = false,
                    tint = exPalette().onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(6.dp))
        // 设置项搜索：对齐经典设置页顶部「搜索设置项」——按关键词过滤分卡，无匹配时给空态与清除入口。
        ExSettingsSearchField(value = query, onChange = { query = it })
        Spacer(Modifier.height(12.dp))
        val filterHeader: @Composable (Boolean) -> Unit = { isSearch ->
            if (!isSearch) {
                when (settingsArchetype) {
                    "tabs" -> ExSegment(
                        options = ExSettingsGroup.entries,
                        selected = group,
                        onSelect = { group = it },
                        label = { it.label },
                        modifier = Modifier.fillMaxWidth(),
                        trackHeight = 38.dp,
                        contentDescription = "设置分类",
                    )
                    "cards" -> Unit
                    else -> Row(
                        modifier = Modifier.fillMaxWidth().exHScrollFade(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ExSettingsGroup.entries.forEach { g ->
                            ExChip(
                                text = g.label,
                                selected = g == group,
                                onClick = { group = g },
                                modifier = Modifier.semantics { contentDescription = "设置分类 ${g.label}" },
                            )
                        }
                    }
                }
            } else {
                ExText(
                    text = "搜索全部设置",
                    size = 11.5.sp,
                    weight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
        if (motionOn) {
            AnimatedContent(
                targetState = searching,
                transitionSpec = {
                    fadeIn(tween(Motion.BASE, easing = Motion.Decel)) togetherWith
                        fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                },
                label = "exSettingsFilterHeader",
            ) { isSearch -> filterHeader(isSearch) }
        } else {
            filterHeader(searching)
        }
        Spacer(Modifier.height(16.dp))
        if (show(ExSettingsCard.Appearance)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(appearanceReq)
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Column(Modifier.padding(vertical = 10.dp)) {
                ExText("外观模式", size = 16.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                ExSegment(
                    options = ExAppearance.entries,
                    selected = state.appearance,
                    onSelect = { send(ExIntent.SetAppearance(it)) },
                    label = { it.label },
                    modifier = Modifier.fillMaxWidth(),
                    trackHeight = 40.dp,
                    contentDescription = "外观模式",
                )
            }
            ExSwitchRow("封面动态取色", state.dynamicColor, onCheckedChange = { send(ExIntent.SetDynamicColor(it)) })
            ExSwitchRow("液态玻璃", state.glass, onCheckedChange = { send(ExIntent.SetGlass(it)) })
            AnimatedVisibility(
                visible = state.glass,
                enter = if (state.motion) {
                    fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
                        expandVertically(tween(Motion.CONTENT, easing = Motion.Decel))
                } else {
                    EnterTransition.None
                },
                exit = if (state.motion) {
                    fadeOut(tween(Motion.FAST, easing = Motion.Accel)) +
                        shrinkVertically(tween(Motion.EXIT, easing = Motion.Accel))
                } else {
                    ExitTransition.None
                },
            ) {
                ExGlassStrengthControl(strength = state.glassStrength, send = send)
            }
            ExSwitchRow("界面动效", state.motion, onCheckedChange = { send(ExIntent.SetMotion(it)) })
            ExSwitchRow("拟物动效", state.matter, onCheckedChange = { send(ExIntent.SetMatter(it)) })
            ExSwitchRow("学习卡片", state.cardsEnabled, onCheckedChange = { send(ExIntent.SetPluginCards(it)) })
            Column(Modifier.padding(top = 8.dp, bottom = 12.dp)) {
                ExText("播放页样式", size = 16.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                ExSegment(
                    options = ExPlayerStyle.entries,
                    selected = state.playerStyle,
                    onSelect = { send(ExIntent.SetPlayerStyle(it)) },
                    label = { it.label },
                    modifier = Modifier.fillMaxWidth(),
                    trackHeight = 40.dp,
                    contentDescription = "播放页样式",
                )
            }
            ExThemeLibrarySection(state, send)
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.LiveAsr)) {
        // 实时识别：模块开关 + 实时字幕提前量（改动对运行中的识别立即生效）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            ExSwitchRow("实时识别", state.live.moduleOn, onCheckedChange = { send(ExIntent.SetModuleLiveAsr(it)) })
            Column(Modifier.padding(top = 6.dp, bottom = 12.dp)) {
                ExText("实时字幕提前量", size = 16.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().exHScrollFade(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExpressiveMapping.ADVANCE_OPTIONS.forEach { (sec, label) ->
                        ExChip(
                            text = label,
                            selected = state.live.leadSecs == sec,
                            onClick = { send(ExIntent.SetAdvanceSecs(sec)) },
                            horizontalPadding = 12.dp,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.Playback)) {
        // 播放偏好：对应经典设置「播放」面板（自动连播 / 无缝接续 / 跳过片头 / 默认倍速 / 睡眠定时 / 快退快进）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            ExSwitchRow("自动连播下一集", state.autoNext, onCheckedChange = { send(ExIntent.SetAutoNext(it)) })
            ExSwitchRow("无缝接续（跳过片尾）", state.gapless, onCheckedChange = { send(ExIntent.SetGapless(it)) })
            ExSwitchRow("跳过片头", state.skipIntro, onCheckedChange = { send(ExIntent.SetSkipIntro(it)) })
            ExSwitchRow("音量均衡", state.loudnessBoost, onCheckedChange = { send(ExIntent.SetLoudnessBoost(it)) })
            ExSwitchRow("静音跳过", state.skipSilence, onCheckedChange = { send(ExIntent.SetSkipSilence(it)) })
            ExSwitchRow("睡眠淡出", state.sleepFade, onCheckedChange = { send(ExIntent.SetSleepFade(it)) })
            ExSettingsChoice(
                label = "默认倍速",
                options = AppViewModel.SPEED_OPTIONS.map { it to (it.toString().removeSuffix(".0") + "×") },
                selected = state.speed,
                onSelect = { send(ExIntent.SetSpeed(it)) },
            )
            ExSettingsChoice(
                label = "睡眠定时",
                options = ExpressiveMapping.SLEEP_OPTIONS,
                selected = state.sleepKey,
                onSelect = { send(ExIntent.SetSleepKey(it)) },
            )
            ExSettingsChoice(
                label = "快退",
                options = ExpressiveMapping.SEEK_BACK_OPTIONS.map { it to "$it 秒" },
                selected = state.seekBackSec,
                onSelect = { send(ExIntent.SetSeekBack(it)) },
            )
            ExSettingsChoice(
                label = "快进",
                options = ExpressiveMapping.SEEK_FORWARD_OPTIONS.map { it to "$it 秒" },
                selected = state.seekForwardSec,
                onSelect = { send(ExIntent.SetSeekForward(it)) },
            )
            Spacer(Modifier.height(6.dp))
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.Subtitle)) {
        // 字幕样式：对应经典设置「播放与阅读 · 文字稿与字幕 · 双语并排 · 字号」面板（字号 / 行距 / 双语 / 自动滚动），
        // 与阅读页右上角 Aa 的 ReaderSheetBody 读写同一组字段。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Column(Modifier.padding(top = 12.dp, bottom = 2.dp)) {
                ExText("字幕样式", size = 16.sp, weight = FontWeight.Bold)
            }
            ExReaderStyleControls(state = state, send = send)
            Spacer(Modifier.height(6.dp))
            ExSwitchRow("双语并排", state.bilingual, onCheckedChange = { send(ExIntent.SetBilingual(it)) })
            ExSwitchRow(
                "跟随播放自动滚动",
                state.readerAutoScroll,
                onCheckedChange = { send(ExIntent.ToggleReaderAutoScroll) },
            )
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.Modules)) {
        // 模块：对齐桌面端模块表——文字稿 / 笔记 / 发现 / 视频播放 / 本地文件 / 收听统计 / 悬浮字幕（实时识别与学习卡片各有独立开关）。
        ExText(
            "功能模块",
            size = 12.5.sp,
            weight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            color = p.onSurfaceFaint,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            ExHomeModulesEntry(state, onClick = { send(ExIntent.OpenHomeModules) })
            ExSwitchRow("文字稿与字幕", state.moduleTranscript, onCheckedChange = { send(ExIntent.SetModuleTranscript(it)) })
            ExSwitchRow("笔记与书签", state.moduleNotes, onCheckedChange = { send(ExIntent.SetModuleNotes(it)) })
            ExSwitchRow("发现与排行榜", state.moduleDiscover, onCheckedChange = { send(ExIntent.SetModuleDiscover(it)) })
            ExSwitchRow("视频播放", state.moduleVideo, onCheckedChange = { send(ExIntent.SetModuleVideo(it)) })
            ExSwitchRow("本地文件", state.moduleLocal, onCheckedChange = { send(ExIntent.SetModuleLocal(it)) })
            ExSwitchRow("收听统计", state.moduleStats, onCheckedChange = { send(ExIntent.SetModuleStats(it)) })
            ExSwitchRow("悬浮字幕", state.moduleFloat, onCheckedChange = { send(ExIntent.SetModuleFloat(it)) })
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.SkipAds)) {
        // 广告区间跳过：对应经典「播放 · 广告区间跳过」面板（开关 + 跳过级别）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            ExSwitchRow("广告区间跳过", state.skipAds, onCheckedChange = { send(ExIntent.SetSkipAds(it)) })
            ExSettingsChoice(
                label = "跳过级别",
                options = SkipLevel.entries.map { it to it.label },
                selected = SkipLevel.fromKey(state.skipLevelKey),
                onSelect = { send(ExIntent.SetSkipLevel(it)) },
            )
            Spacer(Modifier.height(6.dp))
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.Refresh)) {
        // 自动刷新与收件箱：对应经典设置「自动刷新」面板（定时刷新 / 立即刷新 / 收件箱 / 自动下载）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            ExSettingsChoice(
                label = "定时刷新订阅",
                options = ExpressiveMapping.REFRESH_HOURS_OPTIONS,
                selected = state.refreshHours,
                onSelect = { send(ExIntent.SetRefreshHours(it)) },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .exClick(onClick = { send(ExIntent.RefreshFeedsNow) }, pressScale = 0.98f, highlight = 0.04f)
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText("立即刷新全部订阅", size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                ExText(
                    text = "${state.externalFeedCount} 个外部源",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                )
            }
            ExSwitchRow("新单集进收件箱", state.autoInbox, onCheckedChange = { send(ExIntent.SetAutoInbox(it)) })
            ExSwitchRow("只推我订阅的节目", state.inboxSubsOnly, onCheckedChange = { send(ExIntent.SetInboxSubsOnly(it)) })
            ExSwitchRow("新单集自动下载", state.autoDownloadLatest, onCheckedChange = { send(ExIntent.SetAutoDownloadLatest(it)) })
            ExSwitchRow("队列自动下载", state.queueAutoDownload, onCheckedChange = { send(ExIntent.SetQueueAutoDownload(it)) })
            ExSwitchRow("新单集通知", state.newEpisodeNotify, onCheckedChange = { send(ExIntent.SetNewEpisodeNotify(it)) })
            ExSwitchRow("听完自动删除下载", state.downloadAutoDelete, onCheckedChange = { send(ExIntent.SetDownloadAutoDelete(it)) })
            ExSwitchRow("只在充电时下载", state.downloadChargingOnly, onCheckedChange = { send(ExIntent.SetDownloadChargingOnly(it)) })
            ExSettingsChoice(
                label = "新单集保留",
                options = listOf(0 to "不删除", 3 to "最近 3 集", 5 to "最近 5 集", 10 to "最近 10 集", 20 to "最近 20 集"),
                selected = state.downloadKeepLatest,
                onSelect = { send(ExIntent.SetDownloadKeepLatest(it)) },
            )
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.AiModel)) {
        // 在线模型：服务商 / 接口地址 / 密钥 / 模型 / 连接测试（Gemini 原生 + OpenAI 兼容 + Anthropic）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            val provider = AiProviders.byId(state.aiProvider)
            val label = state.aiProviderLabel.ifBlank { provider.label }
            val models = state.aiModels.ifEmpty { provider.models }
            val keyOptional = state.aiKeyOptional || provider.keyOptional
            val editableBase = state.aiEditableBaseUrl || provider.editableBaseUrl
            val customModel = state.aiCustomModel || provider.customModel
            Column(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
                ExText("在线模型", size = 16.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                // 与经典面板同口径：已配置「已配置 · …末四位 · 模型」，未配置「未配置」。
                ExText(
                    text = if (state.aiConfigured) "${state.aiKeyMask} · ${state.aiModel}" else "未配置在线模型",
                    size = 12.5.sp,
                    weight = FontWeight.SemiBold,
                    color = if (state.aiConfigured) p.primary else p.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            ExSettingsChoice(
                label = "服务商",
                options = AiProviders.ALL.map { it.id to it.label },
                selected = state.aiProvider,
                onSelect = { send(ExIntent.SetAiProvider(it)) },
            )
            if (editableBase) {
                Column(Modifier.padding(bottom = 4.dp)) {
                    ExText("接口地址", size = 16.sp, weight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .exGlass(RoundedCornerShape(50), 23.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (state.aiBaseUrl.isEmpty()) {
                                ExText(
                                    text = provider.defaultBaseUrl.ifBlank { "https://api.example.com/v1" },
                                    size = 13.5.sp,
                                    weight = FontWeight.Medium,
                                    color = p.onSurfaceFaint,
                                    maxLines = 1,
                                )
                            }
                            BasicTextField(
                                value = state.aiBaseUrl,
                                onValueChange = { send(ExIntent.SetAiBaseUrl(it)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                                cursorBrush = SolidColor(p.primary),
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label 接口地址" },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .exGlass(RoundedCornerShape(50), 25.dp)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (state.aiKeyInput.isEmpty()) {
                        ExText(
                            text = if (keyOptional) "API Key（可留空）" else "粘贴 $label API Key",
                            size = 14.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = state.aiKeyInput,
                        onValueChange = { send(ExIntent.SetAiKeyInput(it)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                        cursorBrush = SolidColor(p.primary),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label API Key" },
                    )
                }
                val canSave = state.aiKeyInput.isNotBlank() && !state.aiKeySaving
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (canSave) p.primary else p.primary.copy(alpha = 0.35f))
                        .exClick(onClick = { send(ExIntent.SaveAiKey) }, enabled = canSave, pressScale = 0.95f)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ExStateText(
                        text = if (state.aiKeySaving) "保存中…" else "保存",
                        size = 13.sp,
                        weight = FontWeight.Bold,
                        color = p.onPrimary,
                    )
                }
            }
            if (state.aiConfigured && state.aiKeyMask != "无需密钥") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .height(46.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .exClick(onClick = { send(ExIntent.ClearAiKey) }, pressScale = 0.98f, highlight = 0.04f)
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExText("清除密钥", size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    ExText("清除", size = 12.5.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                }
            }
            if (models.isNotEmpty()) {
                ExSettingsChoice(
                    label = "模型",
                    options = models.map { it to it },
                    selected = state.aiModel,
                    onSelect = { send(ExIntent.SetAiModel(it)) },
                )
            }
            if (customModel) {
                Column(Modifier.padding(top = 6.dp, bottom = 8.dp)) {
                    ExText("模型名称", size = 16.sp, weight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .exGlass(RoundedCornerShape(50), 23.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (state.aiModel.isEmpty()) {
                                ExText(
                                    text = "输入模型名称",
                                    size = 13.5.sp,
                                    weight = FontWeight.Medium,
                                    color = p.onSurfaceFaint,
                                    maxLines = 1,
                                )
                            }
                            BasicTextField(
                                value = state.aiModel,
                                onValueChange = { send(ExIntent.SetAiModelInput(it)) },
                                singleLine = true,
                                textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                                cursorBrush = SolidColor(p.primary),
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "自定义模型名称" },
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .height(46.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .exClick(onClick = { send(ExIntent.TestAiConnection) }, pressScale = 0.98f, highlight = 0.04f)
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText("测试连接", size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                ExStateText(
                    text = if (state.aiTesting) "测试中…" else "测试",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = if (state.aiTesting) p.onSurfaceFaint else p.onSurfaceVariant,
                )
            }
            state.aiTestMessage?.let { msg ->
                ExText(
                    text = msg,
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = if (msg.startsWith("连接成功")) p.primary else p.onSurfaceVariant,
                    maxLines = 2,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.AsrModel)) {
        // 离线语音转写：对应经典「离线语音转写 · Vosk」设置面板（模型状态 / 下载重试 / 取消 / 删除；按集转写入口在单集正文面板）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Column(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
                ExText("离线语音转写", size = 16.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                ExText(
                    text = ExpressiveMapping.asrModelStatus(
                        ready = state.asrModelReady,
                        sizeLabel = state.asrModelSizeLabel,
                        downloading = state.asrModelDownloading,
                        stage = state.asrModelStage,
                        fraction = state.asrModelFraction,
                        error = state.asrModelError,
                    ),
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = if (state.asrModelReady) p.primary else p.onSurfaceVariant,
                    maxLines = 2,
                    lineHeight = 18.sp,
                )
            }
            val asrDownloading = !state.asrModelReady && state.asrModelDownloading
            val asrFraction by animateFloatAsState(
                targetValue = state.asrModelFraction.coerceIn(0f, 1f),
                animationSpec = if (motionOn) tween(Motion.CONTROL, easing = Motion.Std) else snap(),
                label = "exSettingsAsrFraction",
            )
            AnimatedVisibility(
                visible = asrDownloading,
                enter = if (motionOn) {
                    fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                        expandVertically(tween(Motion.BASE, easing = Motion.Decel))
                } else {
                    EnterTransition.None
                },
                exit = if (motionOn) {
                    fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                        shrinkVertically(tween(Motion.EXIT, easing = Motion.Accel))
                } else {
                    ExitTransition.None
                },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(p.surfaceHigh),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(asrFraction)
                            .height(4.dp)
                            .background(p.primary),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    state.asrModelReady -> ExPillButton(
                        label = if (state.asrModelDeleting) "删除中…" else "删除模型",
                        enabled = !state.asrModelDeleting,
                    ) { send(ExIntent.DeleteAsrModel) }
                    state.asrModelDownloading -> ExPillButton("取消下载") { send(ExIntent.CancelAsrModelDownload) }
                    else -> ExPrimaryPillButton(
                        label = if (state.asrModelError != null) "重试下载模型" else "下载离线模型",
                    ) { send(ExIntent.DownloadAsrModel) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.Cache)) {
        // 缓存：对应经典设置「缓存」面板（文字稿 / 译文缓存、封面临时文件占用 + 清空缓存）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText("文字稿 / 译文缓存", size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                ExText(
                    text = "${state.transcriptCacheFiles} 个 · ${formatCacheSize(state.transcriptCacheBytes)}",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText("封面临时文件", size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                ExText(
                    text = "${state.coverCacheFiles} 张 · ${formatCacheSize(state.coverCacheBytes)}",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .exClick(onClick = { send(ExIntent.ClearAllCaches) }, pressScale = 0.98f, highlight = 0.04f)
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText("清空缓存", size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                ExText("清空", size = 12.5.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
            }
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.Data)) {
        // 数据：对应经典「数据管理」的导出 / 导入与清理（清除必须二次确认）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            ExActionRow(
                label = "导出全部数据",
                value = "${state.exportProgressCount} 集进度",
                onClick = { send(ExIntent.ExportAllData) },
            )
            ExActionRow(
                label = "收听记录 CSV",
                value = "${state.exportListenDays} 天",
                onClick = { send(ExIntent.ExportListenCsv) },
            )
            ExActionRow(
                label = "笔记与书签 Markdown",
                value = "${state.exportNotesCount} 笔记 · ${state.exportBookmarksCount} 书签",
                onClick = { send(ExIntent.ExportNotesMd) },
            )
            ExActionRow(
                label = "导入数据并合并",
                value = "从 JSON 文件",
                onClick = { send(ExIntent.ImportData) },
            )
            val wipe = state.wipeConfirm
            if (wipe == null) {
                ExActionRow(
                    label = "清除收听记录",
                    value = "需二次确认",
                    onClick = { send(ExIntent.RequestWipe("listen")) },
                )
                ExActionRow(
                    label = "清除全部数据",
                    value = "需二次确认",
                    valueColor = p.onSurfaceFaint,
                    onClick = { send(ExIntent.RequestWipe("all")) },
                )
            } else {
                val all = wipe == "all"
                ExText(
                    text = if (all) "将清空全部本地数据，且无法恢复；应用会立即重启。" else "将清除全部收听进度与统计。",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(50))
                            .background(p.primary)
                            .exClick(onClick = { send(ExIntent.ConfirmWipe) }, pressScale = 0.97f),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExText(
                            text = if (all) "确认清除全部数据" else "确认清除收听记录",
                            size = 13.sp,
                            weight = FontWeight.Bold,
                            color = p.onPrimary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(50))
                            .exGlass(RoundedCornerShape(50), 22.dp)
                            .exClick(onClick = { send(ExIntent.CancelWipe) }, pressScale = 0.97f)
                            .padding(horizontal = 22.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExText("取消", size = 13.sp, weight = FontWeight.Medium)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.Sync)) {
        // 备份与同步：对应经典「数据管理 · 自动备份 / 跨设备同步 / WebDAV 配置」（校验与加密存储走 VM / BackupSyncController）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            ExSwitchRow("自动备份", state.autoBackup, onCheckedChange = { send(ExIntent.SetAutoBackup(it)) })
            ExSwitchRow("跨设备同步", state.syncEnabled, onCheckedChange = { send(ExIntent.SetSyncEnabled(it)) })
            ExActionRow(
                label = "WebDAV 配置",
                value = state.webDavLabel,
                valueColor = if (state.webDavConfigured) p.primary else p.onSurfaceFaint,
                onClick = { send(ExIntent.ToggleWebDavConfig) },
            )
            ExCollapse(state.webDavExpanded) {
                Column(Modifier.fillMaxWidth()) {
                ExGlassInput(
                    value = state.webDavUrlInput,
                    placeholder = "https://dav.example.com/backup",
                    contentDesc = "WebDAV 地址",
                    keyboardType = KeyboardType.Uri,
                    onChange = { send(ExIntent.SetWebDavUrl(it)) },
                )
                ExGlassInput(
                    value = state.webDavUserInput,
                    placeholder = "用户名",
                    contentDesc = "WebDAV 用户名",
                    onChange = { send(ExIntent.SetWebDavUser(it)) },
                )
                ExGlassInput(
                    value = state.webDavPassInput,
                    placeholder = if (state.webDavHasPassword) "应用密码（已保存，留空不改）" else "应用密码",
                    contentDesc = "WebDAV 应用密码",
                    password = true,
                    keyboardType = KeyboardType.Password,
                    onChange = { send(ExIntent.SetWebDavPass(it)) },
                )
                val canSave = state.webDavUrlInput.isNotBlank() && !state.webDavSaving
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (canSave) p.primary else p.primary.copy(alpha = 0.35f))
                            .exClick(onClick = { send(ExIntent.SaveWebDavConfig) }, enabled = canSave, pressScale = 0.95f)
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExStateText(
                            text = if (state.webDavSaving) "保存中…" else "保存",
                            size = 13.sp,
                            weight = FontWeight.Bold,
                            color = p.onPrimary,
                        )
                    }
                }
                }
            }
            val canSync = state.webDavConfigured && !state.syncBusy
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .exClick(onClick = { send(ExIntent.SyncNow) }, enabled = canSync, pressScale = 0.98f, highlight = 0.04f)
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText("立即同步", size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                ExStateText(
                    text = when {
                        state.syncBusy -> "同步中…"
                        state.webDavConfigured -> "同步"
                        else -> "—"
                    },
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = if (canSync) p.onSurfaceVariant else p.onSurfaceFaint,
                )
            }
            val syncLine = state.syncMessage ?: ExpressiveMapping.syncTimeLabel(state.lastSyncAt)
            val failed = state.syncMessage?.startsWith("同步失败") == true
            val done = state.syncMessage != null && !failed && !state.syncBusy
            ExText(
                text = syncLine,
                size = 12.5.sp,
                weight = FontWeight.Medium,
                color = when {
                    failed -> p.onSurfaceVariant
                    done -> p.primary
                    else -> p.onSurfaceFaint
                },
                maxLines = 2,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.Subs)) {
        // 订阅与 RSS：对应经典「订阅与 RSS」+「代理与镜像」面板（OPML / 外部 RSS 源 / 内置节目订阅 / 网络路由）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            ExActionRow(
                label = "导出 OPML",
                value = "${state.subscriptionsCount} 个节目",
                onClick = { send(ExIntent.ExportOpml) },
            )
            ExActionRow(
                label = "导入 OPML",
                value = "从文件",
                onClick = { send(ExIntent.ImportOpml) },
            )
            ExActionRow(
                label = "内置节目订阅",
                value = "${state.builtInShows.count { it.subscribed }}/${state.builtInShows.size}",
                onClick = { send(ExIntent.ToggleBuiltInShows) },
            )
            ExCollapse(state.builtInShowsExpanded) {
                Column(Modifier.fillMaxWidth()) {
                state.builtInShows.forEach { show ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .exClick(
                                onClick = { send(ExIntent.ToggleSubscribe(show.id)) },
                                pressScale = 0.98f,
                                highlight = 0.04f,
                            )
                            .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExText(
                            text = show.name,
                            size = 14.5.sp,
                            weight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        ExText(
                            text = if (show.subscribed) "已订阅" else "未订阅",
                            size = 12.5.sp,
                            weight = FontWeight.Medium,
                            color = if (show.subscribed) p.primary else p.onSurfaceFaint,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                }
            }
            ExText(
                text = "外部 RSS 源",
                size = 12.5.sp,
                weight = FontWeight.SemiBold,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .height(48.dp)
                    .exGlass(RoundedCornerShape(50), 24.dp)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (state.settingsFeedInput.isEmpty()) {
                        ExText(
                            text = "https://example.com/feed.xml",
                            size = 13.5.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = state.settingsFeedInput,
                        onValueChange = { send(ExIntent.SetSettingsFeedInput(it)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                        cursorBrush = SolidColor(p.primary),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "外部 RSS 地址" },
                    )
                }
                val canAdd = state.settingsFeedInput.isNotBlank()
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (canAdd) p.primary else p.primary.copy(alpha = 0.35f))
                        .exClick(onClick = { send(ExIntent.AddSettingsFeed) }, enabled = canAdd, pressScale = 0.95f)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText("添加", size = 13.sp, weight = FontWeight.Bold, color = p.onPrimary)
                }
            }
            state.externalFeeds.forEach { feed ->
                Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExText(
                            text = feed.name,
                            size = 14.5.sp,
                            weight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        if (feed.status.isNotEmpty()) {
                            Spacer(Modifier.width(10.dp))
                            ExText(
                                text = feed.status,
                                size = 12.5.sp,
                                weight = FontWeight.Medium,
                                color = if (feed.error != null) p.onSurfaceVariant else p.primary,
                            )
                        }
                    }
                    feed.error?.let { err ->
                        ExText(
                            text = "失败原因：$err",
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 2,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.padding(top = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ExPillButton("刷新") { send(ExIntent.RefreshFeed(feed.url)) }
                        ExPillButton("移除") { send(ExIntent.RemoveFeed(feed.url)) }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            ExSettingsChoice(
                label = "代理与镜像",
                options = NetMode.entries.map { it.key to it.label },
                selected = state.proxyMode,
                onSelect = { send(ExIntent.SetNetMode(it)) },
            )
            ExText(
                text = "当前：${state.proxyLabel}",
                size = 12.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 2.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 10.dp)
                    .height(48.dp)
                    .exGlass(RoundedCornerShape(50), 24.dp)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (state.mirrorInput.isEmpty()) {
                        ExText(
                            text = "https://mirror.example.com/{url}",
                            size = 13.5.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = state.mirrorInput,
                        onValueChange = { send(ExIntent.SetMirrorInput(it)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                        cursorBrush = SolidColor(p.primary),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "镜像网关地址" },
                    )
                }
                val canSaveMirror = state.mirrorInput.isNotBlank()
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (canSaveMirror) p.primary else p.primary.copy(alpha = 0.35f))
                        .exClick(onClick = { send(ExIntent.SaveMirrorBase) }, enabled = canSaveMirror, pressScale = 0.95f)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText("保存", size = 13.sp, weight = FontWeight.Bold, color = p.onPrimary)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.Plugins)) {
        // 插件：对应经典「插件」面板（内置插件入口 / 安装外部插件 / 已安装外部插件开关与移除）。
        // 悬浮字幕与学习卡片的开关已在「模块」与「外观」卡片，这里只补经典插件面板里独有的入口。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(pluginsReq)
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            if (state.moduleTranscript) {
                ExActionRow(
                    label = "文字稿库",
                    value = "内置 · 已启用",
                    onClick = { send(ExIntent.OpenBuiltInReader) },
                )
            }
            if (state.cardsEnabled) {
                ExActionRow(
                    label = "打开学习卡片",
                    value = "打开",
                    onClick = { send(ExIntent.OpenPluginCards) },
                )
            }
            ExActionRow(
                label = "安装插件",
                value = "从文件",
                onClick = { send(ExIntent.InstallPluginFromFile) },
            )
            if (state.installedPlugins.isNotEmpty()) {
                ExText(
                    text = "已安装插件（${state.installedPlugins.size}）",
                    size = 12.5.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                )
                state.installedPlugins.forEach { plugin ->
                    ExSwitchRow(
                        label = "${plugin.name} · v${plugin.version}",
                        checked = plugin.enabled,
                        onCheckedChange = { send(ExIntent.ToggleInstalledPlugin(plugin.id)) },
                    )
                    if (plugin.capabilities.isNotBlank()) {
                        ExText(
                            text = "宿主能力：${plugin.capabilities}",
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 2,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        ExPillButton("移除") { send(ExIntent.RemoveInstalledPlugin(plugin.id)) }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        }
        if (show(ExSettingsCard.About)) {
        // 关于：对应经典「关于 MyTranscript」+「开源许可」面板（版本 / 项目主页 / 开源许可原地展开）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(aboutReq)
                .exGlass(RoundedCornerShape(20.dp), 20.dp, slot = "card")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Column(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
                ExText("MyTranscript", size = 16.sp, weight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                ExText(
                    text = "版本 ${state.appVersion}",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                )
            }
            ExActionRow(
                label = "项目主页",
                value = "在浏览器打开",
                onClick = { send(ExIntent.OpenProjectHomepage) },
            )
            ExActionRow(
                label = "开源许可",
                value = if (state.licensesExpanded) "MIT · 收起" else "MIT",
                onClick = { send(ExIntent.ToggleLicenses) },
            )
            ExCollapse(state.licensesExpanded) {
                Column(Modifier.fillMaxWidth()) {
                ExText(
                    text = ExpressiveMapping.ABOUT_LICENSE_MIT,
                    size = 12.sp,
                    lineHeight = 19.sp,
                    color = p.onSurfaceVariant,
                    maxLines = 40,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                ExText(
                    text = ExpressiveMapping.ABOUT_THIRD_PARTY,
                    size = 12.sp,
                    lineHeight = 19.sp,
                    color = p.onSurfaceVariant,
                    maxLines = 40,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                }
            }
        }
        }
        Spacer(Modifier.height(16.dp))
        // 空态：没有任何设置卡命中关键词（对齐经典「没有匹配「q」的设置项。」+ 清除搜索）。
        AnimatedVisibility(
            visible = ExSettingsCard.entries.none { show(it) },
            enter = if (motionOn) {
                fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                    expandVertically(tween(Motion.BASE, easing = Motion.Decel))
            } else {
                EnterTransition.None
            },
            exit = if (motionOn) {
                fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                    shrinkVertically(tween(Motion.EXIT, easing = Motion.Accel))
            } else {
                ExitTransition.None
            },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExText(
                    text = "没有匹配「$q」的设置项。",
                    size = 14.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))
                ExPillButton(label = "清除搜索") { query = "" }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** 设置项 · 顶部搜索框：玻璃胶囊 + 放大镜 + 占位「搜索设置项」+ 有内容时右侧清除钮（对齐经典设置页顶部搜索框）。 */
/** 设置项折叠区统一进出：展开淡入增高、收起淡出缩短；关闭「界面动效」时直接切换。 */
@Composable
private fun ExCollapse(visible: Boolean, content: @Composable () -> Unit) {
    val motionOn = LocalExpressiveMotion.current
    AnimatedVisibility(
        visible = visible,
        enter = if (motionOn) {
            fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
                expandVertically(tween(Motion.CONTENT, easing = Motion.Decel))
        } else {
            EnterTransition.None
        },
        exit = if (motionOn) {
            fadeOut(tween(Motion.FAST, easing = Motion.Accel)) +
                shrinkVertically(tween(Motion.EXIT, easing = Motion.Accel))
        } else {
            ExitTransition.None
        },
    ) {
        content()
    }
}

/**
 * 字幕样式 · 字号/行距/段间距三滑块（设置页与字幕页「字幕样式」浮层共用）：
 * 字号 16–28sp 每 0.5sp 一档，行距 1.30–1.65 倍每 0.05 一档，段间距 6–36dp 每 1dp 一档，实时写回同一组阅读偏好。
 */
@Composable
internal fun ExReaderStyleControls(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val font = ReaderStyle.snapFont(state.readerFontSp)
    val lead = ReaderStyle.snapLead(state.readerLead)
    val para = ReaderStyle.snapPara(state.readerParaDp)
    val fontText = exReaderFontText(font)
    val leadText = String.format(Locale.US, "%.2f 倍", lead)
    val paraText = ReaderStyle.paraLabel(para)
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ExText("字号", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            ExText(fontText, size = 14.sp, weight = FontWeight.SemiBold, color = p.primary)
        }
        ExSlider(
            value = font,
            onValueChange = { send(ExIntent.SetReaderFont(ReaderStyle.snapFont(it))) },
            contentDescription = "字号",
            stateDescription = fontText,
            modifier = Modifier.fillMaxWidth(),
            valueRange = ReaderStyle.MIN_FONT_SP..ReaderStyle.MAX_FONT_SP,
            steps = 23,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ExText("行距", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            ExText(leadText, size = 14.sp, weight = FontWeight.SemiBold, color = p.primary)
        }
        ExSlider(
            value = lead,
            onValueChange = { send(ExIntent.SetReaderLead(ReaderStyle.snapLead(it))) },
            contentDescription = "行距",
            stateDescription = leadText,
            modifier = Modifier.fillMaxWidth(),
            valueRange = ReaderStyle.MIN_LEAD..ReaderStyle.MAX_LEAD,
            steps = 6,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ExText("段间距", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            ExText(paraText, size = 14.sp, weight = FontWeight.SemiBold, color = p.primary)
        }
        ExSlider(
            value = para,
            onValueChange = { send(ExIntent.SetReaderPara(ReaderStyle.snapPara(it))) },
            contentDescription = "段间距",
            stateDescription = paraText,
            modifier = Modifier.fillMaxWidth(),
            valueRange = ReaderStyle.MIN_PARA_DP..ReaderStyle.MAX_PARA_DP,
            steps = (ReaderStyle.MAX_PARA_DP - ReaderStyle.MIN_PARA_DP).toInt() / ReaderStyle.PARA_STEP.toInt() - 1,
        )
    }
}

/** 阅读字号显示：整数省略小数，半档保留 1 位小数。 */
internal fun exReaderFontText(sp: Float): String {
    val v = ReaderStyle.clampFont(sp)
    return if (abs(v - v.toInt()) < 0.01f) "${v.toInt()} pt" else String.format(Locale.US, "%.1f pt", v)
}

/**
 * 液态玻璃强度：只在液态玻璃开启时出现；滑块走应用同一套 [ExSlider] 视觉与无障碍语义，
 * 0–100 按 5% 步进归一（不画刻度线）；下方材质样张随强度即时联动，关闭开关时整体收起并保留原值。
 */
@Composable
private fun ExGlassStrengthControl(
    strength: Int,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    val clamped = strength.coerceIn(0, 100)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ExText("液态玻璃强度", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            ExText("$clamped%", size = 14.sp, weight = FontWeight.SemiBold, color = p.primary)
        }
        ExSlider(
            value = clamped.toFloat(),
            onValueChange = { send(ExIntent.SetGlassStrength(ExpressiveMapping.snapGlassStrength(it))) },
            contentDescription = "液态玻璃强度",
            stateDescription = "$clamped%",
            modifier = Modifier.fillMaxWidth(),
            valueRange = 0f..100f,
            steps = 19,
        )
        Spacer(Modifier.height(4.dp))
        ExGlassSample(strength = clamped)
    }
}

/** 材质样张：彩色底板中央放一枚 Aa 玻璃圆片，直接反馈当前强度；与底栏/迷你条共用真实 backdrop 路径。 */
@Composable
private fun ExGlassSample(strength: Int) {
    val p = exPalette()
    val chrome = LocalExpressiveChrome.current
    val sampleChrome = remember(chrome.palette, strength) {
        chrome.copy(glass = true, glassStrength = strength)
    }
    val shape = RoundedCornerShape(18.dp)
    val sampleBackdrop = rememberLayerBackdrop()
    CompositionLocalProvider(
        LocalExpressiveChrome provides sampleChrome,
        LocalExBackdrop provides sampleBackdrop,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(shape)
                .semantics(mergeDescendants = true) { contentDescription = "液态玻璃强度预览" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .layerBackdrop(sampleBackdrop)
                    .background(
                        Brush.linearGradient(
                            0f to p.primary.copy(alpha = 0.86f),
                            0.55f to p.secondaryContainer,
                            1f to p.surfaceHigh,
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .exGlass(RoundedCornerShape(16.dp), 16.dp, fill = p.surfaceLow)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                ExText("Aa", size = 17.sp, weight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ExSettingsSearchField(value: String, onChange: (String) -> Unit) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .exGlass(RoundedCornerShape(50), 22.dp)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        MpIcon(MpIconKind.Search, Modifier.size(15.dp), p.onSurfaceVariant)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                ExText(text = "搜索设置项", size = 13.5.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(p.primary),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "搜索设置项" },
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = value.isNotEmpty(),
            enter = if (motionOn) {
                fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
                    scaleIn(tween(Motion.CONTROL, easing = Motion.Decel), initialScale = 0.6f)
            } else {
                EnterTransition.None
            },
            exit = if (motionOn) {
                fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                    scaleOut(tween(Motion.EXIT, easing = Motion.Accel), targetScale = 0.6f)
            } else {
                ExitTransition.None
            },
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .exClick(onClick = { onChange("") }, pressScale = 0.92f, highlight = 0.05f)
                    .semantics { contentDescription = "清除搜索" },
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(MpIconKind.Close, Modifier.size(14.dp), p.onSurfaceVariant)
            }
        }
    }
}

/** 设置项 · 玻璃胶囊输入框（WebDAV 地址 / 用户名 / 应用密码共用）。 */
@Composable
private fun ExGlassInput(
    value: String,
    placeholder: String,
    contentDesc: String,
    onChange: (String) -> Unit,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val p = exPalette()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .height(48.dp)
            .exGlass(RoundedCornerShape(50), 24.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            ExText(placeholder, size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint, maxLines = 1)
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
            cursorBrush = SolidColor(p.primary),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = contentDesc },
        )
    }
}

/** 设置 · 我的主题：导入 theme.json / 主题包，列出主题库并启用 / 停用 / 导出 / 删除。 */
@Composable
private fun ExThemeLibrarySection(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val ctx = LocalContext.current
    var editingId by remember { mutableStateOf<String?>(null) }
    var assetsId by remember { mutableStateOf<String?>(null) }
    val stats = ThemeStore.stats(ctx)
    val store = ThemeStore.state
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ExText("我的主题", size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ExPillButton("导入主题", onClick = { send(ExIntent.ImportTheme) })
        }
        ExText(
            text = "${stats.themeCount} 个主题 · ${stats.assetCount} 个资源 · ${formatThemeBytes(stats.assetBytes)}",
            size = 11.5.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceFaint,
            modifier = Modifier.padding(top = 4.dp).testTag("ex-theme-storage"),
        )
        state.customThemeError?.let { error ->
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExText(
                    text = error,
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = p.primary,
                    maxLines = 3,
                    modifier = Modifier.weight(1f).testTag("ex-theme-error"),
                )
                ExPillButton("关闭", onClick = { send(ExIntent.DismissThemeError) })
            }
        }
        run {
            val schedule = store.schedule
            val mix = store.mix
            val activeId = store.activeId ?: state.activeCustomThemeId
            val otherId = store.themes.firstOrNull { it.id != activeId }?.id
                ?: state.customThemes.firstOrNull { it.id != activeId }?.id
            val scheduleLabel = when {
                schedule == null -> "定时：关"
                schedule.random -> "定时：每日随机"
                else -> "定时：${schedule.lightAt} / ${schedule.darkAt}"
            }
            val mixLabel = mix?.let { " · 混搭：${it.base} × ${it.overlay}" }.orEmpty()
            ExText(
                text = scheduleLabel + mixLabel,
                size = 11.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                modifier = Modifier.padding(top = 8.dp).testTag("ex-theme-runtime-status"),
            )
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExPillButton("定时") {
                    if (schedule != null && !schedule.random) {
                        ThemeStore.clearSchedule(ctx)
                    } else {
                        ThemeStore.setSchedule(
                            ctx,
                            com.myt.cover.theme.store.ThemeScheduleConfig("07:00", "19:00", random = false),
                        )
                    }
                }
                ExPillButton("随机") {
                    if (schedule?.random == true) {
                        ThemeStore.clearSchedule(ctx)
                    } else {
                        ThemeStore.setSchedule(
                            ctx,
                            com.myt.cover.theme.store.ThemeScheduleConfig("07:00", "19:00", random = true),
                        )
                    }
                }
                if (activeId != null && otherId != null) {
                    ExPillButton("混搭") {
                        if (mix != null) {
                            ThemeStore.clearMix(ctx)
                        } else {
                            ThemeStore.setMix(ctx, activeId, otherId)
                        }
                    }
                }
            }
            if (store.bindings.isNotEmpty()) {
                Column(Modifier.padding(top = 6.dp).testTag("ex-theme-bindings")) {
                    store.bindings.forEach { (showId, themeId) ->
                        val name = store.themes.firstOrNull { it.id == themeId }?.name ?: themeId
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ExText(
                                text = "$showId → $name",
                                size = 11.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            ExPillButton("解除") { ThemeStore.unbindShow(ctx, showId) }
                        }
                    }
                }
            }
        }
        state.customThemes.forEach { theme ->
            val active = theme.id == state.activeCustomThemeId
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .testTag("ex-theme-${theme.id}"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        ExText(theme.name, size = 14.sp, weight = FontWeight.SemiBold)
                        val meta = buildList {
                            if (theme.author.isNotBlank()) add(theme.author)
                            if (theme.hasAssets) add("含资源")
                        }.joinToString(" · ")
                        if (meta.isNotBlank()) {
                            ExText(meta, size = 11.5.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                        }
                    }
                    if (active) {
                        ExPillButton("停用") { send(ExIntent.DeactivateCustomTheme) }
                    } else {
                        ExPillButton("启用") { send(ExIntent.ActivateCustomTheme(theme.id)) }
                    }
                }
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExPillButton("编辑") { editingId = if (editingId == theme.id) null else theme.id }
                    ExPillButton("资源") { assetsId = if (assetsId == theme.id) null else theme.id }
                    ExPillButton("分享预览") { send(ExIntent.ShareCustomTheme(theme.id)) }
                    ExPillButton("导出 JSON") { send(ExIntent.ExportCustomTheme(theme.id, bundle = false)) }
                    ExPillButton("导出主题包") { send(ExIntent.ExportCustomTheme(theme.id, bundle = true)) }
                    ExPillButton("删除") { send(ExIntent.DeleteCustomTheme(theme.id)) }
                }
                if (assetsId == theme.id) {
                    ExThemeAssetsPanel(
                        themeId = theme.id,
                        onAdd = { send(ExIntent.AddThemeAsset(theme.id)) },
                        onRemove = { path -> send(ExIntent.RemoveThemeAsset(theme.id, path)) },
                        onCleanup = { send(ExIntent.CleanupThemeAssets(theme.id)) },
                    )
                }
                if (editingId == theme.id) {
                    val currentJson = ThemeStore.theme(theme.id)?.themeJson
                    if (currentJson != null) {
                        ExThemeEditorPanel(
                            themeId = theme.id,
                            themeName = theme.name,
                            themeJson = currentJson,
                            onSave = { updated ->
                                send(ExIntent.UpdateCustomTheme(theme.id, updated))
                                editingId = null
                            },
                            onCancel = { editingId = null },
                        )
                    }
                }
            }
        }
    }
}

/** 设置项 · 横向单选芯片组：标题 + 可横滑的一排 ExChip（倍速 / 睡眠 / 快退快进 / 定时刷新共用）。 */
@Composable
private fun <T> ExSettingsChoice(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(Modifier.padding(top = 10.dp, bottom = 8.dp)) {
        ExText(label, size = 16.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().exHScrollFade(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, text) ->
                ExChip(
                    text = text,
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    horizontalPadding = 12.dp,
                )
            }
        }
    }
}

/** 设置项 · 小胶囊按钮（外部 RSS 源「刷新 / 移除」、插件「移除」、模型「删除 / 取消下载」共用；实底，不叠半透明玻璃）。 */
@Composable
private fun ExPillButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val p = exPalette()
    val theme = LocalExTheme.current
    val colorSpec = if (LocalExpressiveMotion.current) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val bg by animateColorAsState(
        targetValue = if (enabled) themeRecipeSurface(theme, "button") ?: p.surfaceHigh else p.surfaceLow,
        animationSpec = colorSpec,
        label = "settingsPillBg",
    )
    val tint by animateColorAsState(
        targetValue = if (enabled) themeRecipeText(theme, "button") ?: p.onSurfaceVariant else p.onSurfaceFaint,
        animationSpec = colorSpec,
        label = "settingsPillTint",
    )
    val shape = RoundedCornerShape(themeRecipeRadius(theme, "button", 50f).dp)
    val borderColor = themeRecipeBorder(theme, "button")
    val borderWidth = themeRecipeBorderWidth(theme, "button", themeStyleBorderWidth(theme, 0f))
    val padH = (theme?.recipes?.get("button")?.padding ?: 14f).dp
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(bg)
            .then(if (borderColor != null && borderWidth > 0f) Modifier.border(borderWidth.dp, borderColor, shape) else Modifier)
            .exClick(onClick = onClick, enabled = enabled, pressScale = 0.95f)
            .padding(horizontal = padH),
        contentAlignment = Alignment.Center,
    ) {
        ExStateText(
            text = label,
            size = 12.5.sp,
            weight = FontWeight.Medium,
            color = tint,
        )
    }
}

/** 设置项 · 主色胶囊按钮（模型下载 / 重试这类主行动）。 */
@Composable
private fun ExPrimaryPillButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val p = exPalette()
    val theme = LocalExTheme.current
    val bg by animateColorAsState(
        targetValue = if (enabled) themeRecipeSurface(theme, "button") ?: p.primary else p.primary.copy(alpha = 0.35f),
        animationSpec = if (LocalExpressiveMotion.current) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
        label = "settingsPrimaryPillBg",
    )
    val shape = RoundedCornerShape(themeRecipeRadius(theme, "button", 50f).dp)
    val borderColor = themeRecipeBorder(theme, "button")
    val borderWidth = themeRecipeBorderWidth(theme, "button", themeStyleBorderWidth(theme, 0f))
    val padH = (theme?.recipes?.get("button")?.padding ?: 16f).dp
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(bg)
            .then(if (borderColor != null && borderWidth > 0f) Modifier.border(borderWidth.dp, borderColor, shape) else Modifier)
            .exClick(onClick = onClick, enabled = enabled, pressScale = 0.95f)
            .padding(horizontal = padH),
        contentAlignment = Alignment.Center,
    ) {
        ExStateText(text = label, size = 12.5.sp, weight = FontWeight.Bold, color = themeRecipeText(theme, "button") ?: p.onPrimary)
    }
}

/** 设置项 · 一行动作：左标题 + 右读数，整行可点（导出 / 导入 / 清除共用）。 */
@Composable
private fun ExActionRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    valueColor: Color = exPalette().onSurfaceVariant,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.98f, highlight = 0.04f)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(label, size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        ExText(
            text = value,
            size = 12.5.sp,
            weight = FontWeight.Medium,
            color = valueColor,
        )
    }
}

/** 当前封面取色的实时色带：只展示色板本身（主色 / 容器 / 表面），不写说明文字。 */
@Composable
private fun ExPaletteStrip(modifier: Modifier = Modifier) {
    val p = exPalette()
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(
            p.primary, p.primaryContainer, p.surfaceHigh, p.surfaceLow, p.glowA, p.glowB,
        ).forEach { c ->
            Box(
                Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(50))
                    .background(c)
            )
        }
    }
}

/* ------------------------------------------------------------------ Sheets */

/**
 * 底部 Sheet：播放队列 / 全部功能。所有入口都有真实行为（由 [ExUiState] / [ExIntent] 驱动）。
 * 收纳（Tuck）：出现时顶条从 Dock 对应图标的位置长出并展开成整张浮层，关闭时沿同一点收回；
 * 关闭界面动效时直接出现/消失；开界面动效但未开拟物动效时只做轻微淡入上浮。
 */
@Composable
fun ExSheetHost(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
    defineWord: suspend (ExWord) -> Result<String> = { Result.failure(IllegalStateException("AI 释义未接入")) },
    autoDefineWord: (suspend (ExWord) -> Result<String>)? = null,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val matterOn = motionOn && LocalExpressiveMatter.current
    val anchors = LocalExTuckAnchors.current
    var lastSheet by remember { mutableStateOf(ExSheet.Queue) }
    if (state.sheet != ExSheet.None) lastSheet = state.sheet
    val visible = state.sheet != ExSheet.None
    val drag = rememberExSheetDragState(onDismiss = { send(ExIntent.CloseSheet) })
    val progress = remember { Animatable(if (visible) 1f else 0f) }
    var present by remember { mutableStateOf(visible) }
    var lastVisible by remember { mutableStateOf(visible) }
    LaunchedEffect(visible) {
        if (visible == lastVisible) return@LaunchedEffect
        lastVisible = visible
        if (visible) {
            drag.reset()
            present = true
            if (matterOn) {
                progress.snapTo(0f)
                progress.animateTo(1f, Matter.Enter)
            } else if (motionOn) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(Motion.SLOW, easing = Motion.Decel))
            } else {
                progress.snapTo(1f)
            }
        } else {
            if (motionOn) progress.animateTo(0f, tween(Motion.EXIT, easing = Motion.Accel)) else progress.snapTo(0f)
            present = false
            drag.reset()
        }
    }
    if (!present) return
    // 锚点与浮层几何（根坐标，px）：顶条从锚点长出，缩放枢轴落在锚点 x 上、底边从锚点 y 起步。
    val anchor = anchors.anchorFor(lastSheet)
    var sheetWidth by remember { mutableStateOf(1f) }
    var sheetBottom by remember { mutableStateOf(0f) }
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                .background(p.scrim)
                .exClick(onClick = { send(ExIntent.CloseSheet) }, role = null, pressScale = 1f, highlight = 0f)
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    val bounds = coords.boundsInRoot()
                    sheetWidth = bounds.width.coerceAtLeast(1f)
                    sheetBottom = bounds.bottom
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ex-sheet")
                    .exSheetDrag(drag)
                    .graphicsLayer {
                        val v = progress.value
                        val dragPx = drag.offsetY
                        if (matterOn) {
                            val frame = Matter.tuckFrame(v, anchor?.y ?: sheetBottom, sheetBottom)
                            transformOrigin = TransformOrigin(
                                if (anchor != null) (anchor.x / sheetWidth).coerceIn(0f, 1f) else 0.5f,
                                1f,
                            )
                            scaleX = frame.scaleX
                            scaleY = frame.scaleY
                            translationY = frame.translationY + dragPx
                            alpha = frame.alpha
                        } else {
                            // 朴素回退：不高出锚点、不缩放变形，只淡入 + 12dp 上浮。
                            transformOrigin = TransformOrigin(0.5f, 1f)
                            translationY = (1f - v) * 12.dp.toPx() + dragPx
                            alpha = v.coerceIn(0f, 1f)
                        }
                    }
                    .exGlass(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), 30.dp, fill = p.sheet, opaqueFill = true)
                    .navigationBarsPadding()
                    .padding(bottom = 10.dp),
            ) {
                Box(
                    Modifier
                        .padding(top = 10.dp)
                        .align(Alignment.CenterHorizontally)
                        .size(width = 38.dp, height = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(p.onSurface.copy(alpha = 0.26f))
                )
                ExNoBackdrop {
                    if (!motionOn) {
                        when (lastSheet) {
                            ExSheet.Queue -> QueueSheetBody(state, send)
                            ExSheet.Features -> FeaturesSheetBody(state, send)
                            ExSheet.Reader -> ReaderSheetBody(state, send)
                            ExSheet.Line -> LineSheetBody(state, send)
                            ExSheet.Word -> WordSheetBody(state, send, defineWord, autoDefineWord)
                            ExSheet.Share -> ShareSheetBody(state, send)
                            ExSheet.ShareLine -> ShareLineSheetBody(state, send)
                            ExSheet.Chapters -> ChaptersSheetBody(state, send)
                            ExSheet.ShowSettings -> ShowSettingsSheetBody(state, send)
                            ExSheet.Speed -> SpeedSheetBody(state, send)
                            ExSheet.Sleep -> SleepSheetBody(state, send)
                            ExSheet.AddFeed -> AddFeedSheetBody(state, send)
                            ExSheet.Station -> StationSheetBody(state, send)
                            ExSheet.AddStation -> AddStationSheetBody(state, send)
                            ExSheet.RadioSleep -> RadioSleepSheetBody(state, send)
                            ExSheet.RadioLyrics -> RadioLyricsSheetBody(state, send)
                            ExSheet.RadioMore -> RadioMoreSheetBody(state, send)
                            ExSheet.CalendarShows -> CalendarShowsSheetBody(state, send)
                            ExSheet.HomeModules -> HomeModulesSheetBody(state, send)
                            ExSheet.VocabReview -> VocabReviewSheetBody(state, send)
                            ExSheet.ReaderMore -> ReaderMoreSheetBody(state, send)
                            ExSheet.ReaderExport -> ReaderExportSheetBody(state, send)
                            ExSheet.ReaderAsk -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAsk)
                            ExSheet.ReaderAd -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAd)
                            ExSheet.ReaderAsr -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAsr)
                            ExSheet.None -> Unit
                        }
                    } else {
                        AnimatedContent(
                            targetState = lastSheet,
                            transitionSpec = {
                                fadeIn(tween(Motion.BASE, easing = Motion.Decel)) togetherWith
                                    fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                            },
                            label = "exSheetBody",
                        ) { which ->
                            Column(Modifier.fillMaxWidth()) {
                                when (which) {
                                    ExSheet.Queue -> QueueSheetBody(state, send)
                                    ExSheet.Features -> FeaturesSheetBody(state, send)
                                    ExSheet.Reader -> ReaderSheetBody(state, send)
                                    ExSheet.Line -> LineSheetBody(state, send)
                                    ExSheet.Word -> WordSheetBody(state, send, defineWord, autoDefineWord)
                                    ExSheet.Share -> ShareSheetBody(state, send)
                            ExSheet.ShareLine -> ShareLineSheetBody(state, send)
                            ExSheet.Chapters -> ChaptersSheetBody(state, send)
                            ExSheet.ShowSettings -> ShowSettingsSheetBody(state, send)
                            ExSheet.Speed -> SpeedSheetBody(state, send)
                            ExSheet.Sleep -> SleepSheetBody(state, send)
                                    ExSheet.AddFeed -> AddFeedSheetBody(state, send)
                                    ExSheet.Station -> StationSheetBody(state, send)
                                    ExSheet.AddStation -> AddStationSheetBody(state, send)
                                    ExSheet.RadioSleep -> RadioSleepSheetBody(state, send)
                                    ExSheet.RadioLyrics -> RadioLyricsSheetBody(state, send)
                                    ExSheet.RadioMore -> RadioMoreSheetBody(state, send)
                                    ExSheet.CalendarShows -> CalendarShowsSheetBody(state, send)
                                    ExSheet.HomeModules -> HomeModulesSheetBody(state, send)
                                    ExSheet.VocabReview -> VocabReviewSheetBody(state, send)
                                    ExSheet.ReaderMore -> ReaderMoreSheetBody(state, send)
                                    ExSheet.ReaderExport -> ReaderExportSheetBody(state, send)
                                    ExSheet.ReaderAsk -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAsk)
                                    ExSheet.ReaderAd -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAd)
                                    ExSheet.ReaderAsr -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAsr)
                                    ExSheet.None -> Unit
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}