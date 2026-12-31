package com.myt.cover.theme.expressive

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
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
import kotlin.math.roundToInt
import kotlin.math.sin
import com.myt.cover.theme.store.ThemeStore
import com.myt.cover.theme.store.ThemeStyleSlot
import com.myt.cover.ui.CoverImage
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.Motion
import com.myt.cover.ui.motion.Matter
import com.myt.cover.ui.formatCacheSize

/** 设置页路由：主页目录 → 9 个二级页（外观页再进「我的主题」三级页）。 */
internal enum class ExSettingsRoute(val title: String) {
    Home("设置"),
    Appearance("外观与主题"),
    Themes("我的主题"),
    Playback("播放与字幕"),
    Modules("功能模块"),
    Notifications("通知与下载"),
    Subscription("订阅与网络"),
    Ai("AI 与转写"),
    Data("数据与备份"),
    Plugins("插件"),
    About("关于"),
}

/** 旧搜索 / 聚焦卡片到新二级页的映射，保证 [ExIntent.OpenSettingsAt] 直达语义不变。 */
internal fun exSettingsRouteFor(card: ExSettingsCard): ExSettingsRoute = when (card) {
    ExSettingsCard.Appearance -> ExSettingsRoute.Appearance
    ExSettingsCard.Playback, ExSettingsCard.Subtitle, ExSettingsCard.SkipAds -> ExSettingsRoute.Playback
    ExSettingsCard.Modules -> ExSettingsRoute.Modules
    ExSettingsCard.Refresh -> ExSettingsRoute.Notifications
    ExSettingsCard.Subs -> ExSettingsRoute.Subscription
    ExSettingsCard.AiModel, ExSettingsCard.AsrModel, ExSettingsCard.LiveAsr -> ExSettingsRoute.Ai
    ExSettingsCard.Cache, ExSettingsCard.Data, ExSettingsCard.Sync -> ExSettingsRoute.Data
    ExSettingsCard.Plugins -> ExSettingsRoute.Plugins
    ExSettingsCard.About -> ExSettingsRoute.About
}

private data class ExSettingsEntry(
    val route: ExSettingsRoute,
    val icon: MpIconKind,
    val title: String,
    val summary: String,
)

/** 设置：主页目录 + 二级详情页；搜索在主页内直接给出命中卡片，详情页隐藏底部 Dock / 迷你条占用全高。 */
@Composable
fun ExSettingsView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    var route by remember {
        mutableStateOf(state.settingsFocus?.let { exSettingsRouteFor(it) } ?: ExSettingsRoute.Home)
    }
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val searching = route == ExSettingsRoute.Home && q.isNotEmpty()

    fun open(next: ExSettingsRoute) {
        query = ""
        route = next
    }
    fun goBack() {
        route = when (route) {
            ExSettingsRoute.Themes -> ExSettingsRoute.Appearance
            else -> ExSettingsRoute.Home
        }
    }
    // 分区直达（全部功能 → 插件 / 关于；主题外观 → 外观）：直接打开对应二级页后清空定位。
    LaunchedEffect(state.settingsFocus) {
        val target = state.settingsFocus ?: return@LaunchedEffect
        route = exSettingsRouteFor(target)
        query = ""
        send(ExIntent.ClearSettingsFocus)
    }
    BackHandler(enabled = route != ExSettingsRoute.Home || q.isNotEmpty()) {
        if (route == ExSettingsRoute.Home) query = "" else goBack()
    }
    key(route) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(contentPadding)
                .padding(horizontal = 16.dp),
        ) {
            if (route == ExSettingsRoute.Home) {
                ExSettingsHomePage(
                    state = state,
                    send = send,
                    query = query,
                    onQueryChange = { query = it },
                    searching = searching,
                    onOpen = ::open,
                    onOpenThemes = { open(ExSettingsRoute.Themes) },
                )
            } else {
                ExSettingsDetailPage(
                    route = route,
                    state = state,
                    send = send,
                    onBack = ::goBack,
                    onOpenThemes = { open(ExSettingsRoute.Themes) },
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun ExSettingsHomePage(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    searching: Boolean,
    onOpen: (ExSettingsRoute) -> Unit,
    onOpenThemes: () -> Unit,
) {
    val p = exPalette()
    val q = query.trim()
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
                tint = p.onSurfaceVariant,
            )
        },
    )
    Spacer(Modifier.height(6.dp))
    ExSettingsSearchField(value = query, onChange = onQueryChange)
    Spacer(Modifier.height(16.dp))
    if (searching) {
        val cards = ExSettingsCard.entries.filter { ExpressiveMapping.settingsCardMatches(it, q) }
        if (cards.isEmpty()) {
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
                ExPillButton(label = "清除搜索") { onQueryChange("") }
            }
        } else {
            ExText(
                text = "搜索结果",
                size = 12.5.sp,
                weight = FontWeight.SemiBold,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, bottom = 10.dp),
            )
            cards.forEachIndexed { index, card ->
                if (index > 0) Spacer(Modifier.height(18.dp))
                ExSettingsCardBody(card, state, send, onOpenThemes)
            }
        }
    } else {
        val entries = settingsDirectoryEntries(state)
        ExSetSection {
            entries.forEachIndexed { index, entry ->
                if (index > 0) Spacer(Modifier.height(2.dp))
                ExSettingsDirectoryRow(entry) { onOpen(entry.route) }
            }
        }
    }
}

private fun settingsDirectoryEntries(state: ExUiState): List<ExSettingsEntry> {
    val modulesOn = listOf(
        state.moduleTranscript, state.moduleNotes, state.moduleDiscover, state.moduleVideo,
        state.moduleLocal, state.moduleStats, state.moduleFloat, state.moduleAodLyrics, state.cardsEnabled,
    ).count { it }
    val refreshLabel = ExpressiveMapping.REFRESH_HOURS_OPTIONS
        .firstOrNull { it.first == state.refreshHours }?.second ?: "手动刷新"
    val routeLabel = NetMode.fromKey(state.proxyMode)
    val cacheBytes = state.transcriptCacheBytes + state.coverCacheBytes
    return listOf(
        ExSettingsEntry(
            ExSettingsRoute.Appearance, MpIconKind.Palette, ExSettingsRoute.Appearance.title,
            "${state.appearance.label} · ${state.playerStyle.label}",
        ),
        ExSettingsEntry(
            ExSettingsRoute.Playback, MpIconKind.Play, ExSettingsRoute.Playback.title,
            "${state.speed.toString().removeSuffix(".0")}× · ${exReaderFontText(state.readerFontSp)}",
        ),
        ExSettingsEntry(
            ExSettingsRoute.Modules, MpIconKind.Grid, ExSettingsRoute.Modules.title,
            "$modulesOn/9 已开",
        ),
        ExSettingsEntry(
            ExSettingsRoute.Notifications, MpIconKind.Inbox, ExSettingsRoute.Notifications.title,
            refreshLabel,
        ),
        ExSettingsEntry(
            ExSettingsRoute.Subscription, MpIconKind.Radio, ExSettingsRoute.Subscription.title,
            if (routeLabel == NetMode.DIRECT) "${state.subscriptionsCount} 个订阅" else state.proxyLabel,
        ),
        ExSettingsEntry(
            ExSettingsRoute.Ai, MpIconKind.Mic, ExSettingsRoute.Ai.title,
            if (state.aiConfigured) state.aiModel.ifBlank { "已配置" } else "未配置在线模型",
        ),
        ExSettingsEntry(
            ExSettingsRoute.Data, MpIconKind.Folder, ExSettingsRoute.Data.title,
            "缓存 ${formatCacheSize(cacheBytes)}",
        ),
        ExSettingsEntry(
            ExSettingsRoute.Plugins, MpIconKind.Plug, ExSettingsRoute.Plugins.title,
            when {
                state.installedPlugins.isNotEmpty() -> "${state.installedPlugins.size} 个已安装"
                state.extras.musicHomeAvailable -> "内置已启用"
                else -> "未加载"
            },
        ),
        ExSettingsEntry(
            ExSettingsRoute.About, MpIconKind.Info, ExSettingsRoute.About.title,
            "版本 ${state.appVersion}",
        ),
    )
}

@Composable
private fun ExSettingsDirectoryRow(entry: ExSettingsEntry, onClick: () -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .semantics { contentDescription = "打开${entry.title}" }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(p.primary.copy(alpha = if (p.dark) 0.16f else 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(entry.icon, Modifier.size(19.dp), p.primary)
        }
        Spacer(Modifier.width(12.dp))
        ExText(
            text = entry.title,
            size = 15.sp,
            weight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        ExText(
            text = entry.summary,
            size = 12.5.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
        Spacer(Modifier.width(4.dp))
        MpIcon(MpIconKind.ChevronRight, Modifier.size(15.dp), p.onSurfaceFaint)
    }
}

@Composable
private fun ExSettingsDetailPage(
    route: ExSettingsRoute,
    state: ExUiState,
    send: (ExIntent) -> Unit,
    onBack: () -> Unit,
    onOpenThemes: () -> Unit,
) {
    ExTopBar(title = route.title, backContentDescription = "返回", onBack = onBack)
    Spacer(Modifier.height(6.dp))
    when (route) {
        ExSettingsRoute.Appearance -> ExAppearanceSections(state, send, onOpenThemes)
        ExSettingsRoute.Themes -> ExThemeLibrarySection(state, send)
        ExSettingsRoute.Playback -> {
            ExPlaybackCard(state, send)
            Spacer(Modifier.height(20.dp))
            ExSubtitleCard(state, send)
            Spacer(Modifier.height(20.dp))
            ExSkipAdsCard(state, send)
        }
        ExSettingsRoute.Modules -> ExModulesCard(state, send)
        ExSettingsRoute.Notifications -> ExRefreshSections(state, send)
        ExSettingsRoute.Subscription -> ExSubsSections(state, send)
        ExSettingsRoute.Ai -> {
            ExAiModelCard(state, send)
            Spacer(Modifier.height(20.dp))
            ExAsrModelCard(state, send)
            Spacer(Modifier.height(20.dp))
            ExLiveAsrCard(state, send)
        }
        ExSettingsRoute.Data -> {
            ExCacheCard(state, send)
            Spacer(Modifier.height(20.dp))
            ExDataCard(state, send)
            Spacer(Modifier.height(20.dp))
            ExSyncCard(state, send)
        }
        ExSettingsRoute.Plugins -> ExPluginsSections(state, send)
        ExSettingsRoute.About -> ExAboutSections(state, send)
        ExSettingsRoute.Home -> Unit
    }
}

@Composable
private fun ExSettingsCardBody(
    card: ExSettingsCard,
    state: ExUiState,
    send: (ExIntent) -> Unit,
    onOpenThemes: () -> Unit,
) {
    when (card) {
        ExSettingsCard.Appearance -> ExAppearanceSections(state, send, onOpenThemes)
        ExSettingsCard.LiveAsr -> ExLiveAsrCard(state, send)
        ExSettingsCard.Playback -> ExPlaybackCard(state, send)
        ExSettingsCard.Subtitle -> ExSubtitleCard(state, send)
        ExSettingsCard.Modules -> ExModulesCard(state, send)
        ExSettingsCard.SkipAds -> ExSkipAdsCard(state, send)
        ExSettingsCard.Refresh -> ExRefreshSections(state, send)
        ExSettingsCard.AiModel -> ExAiModelCard(state, send)
        ExSettingsCard.AsrModel -> ExAsrModelCard(state, send)
        ExSettingsCard.Cache -> ExCacheCard(state, send)
        ExSettingsCard.Data -> ExDataCard(state, send)
        ExSettingsCard.Sync -> ExSyncCard(state, send)
        ExSettingsCard.Subs -> ExSubsSections(state, send)
        ExSettingsCard.Plugins -> ExPluginsSections(state, send)
        ExSettingsCard.About -> ExAboutSections(state, send)
    }
}

/* ------------------------------------------------------------------ 设置通用容器与行 */

/**
 * 设置页统一表面（对照 SimpMusic SettingGroup）：半透明同色相卡片填色，不做后景采样、AGSL 高光或
 * 多层描边。设置页本身不显示底部 chrome，也没有可供采样的大 backdrop，改用平涂后滚动只剩一次
 * 圆角填色绘制，避免每张卡片各跑一遍着色器。
 */
@Composable
private fun Modifier.exSetSurface(shape: Shape): Modifier {
    val p = exPalette()
    return this
        .clip(shape)
        .background(p.cardFill)
}

@Composable
private fun ExSetSection(
    label: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = exPalette()
    Column(modifier.fillMaxWidth()) {
        if (label != null) {
            ExText(
                text = label,
                size = 12.5.sp,
                weight = FontWeight.SemiBold,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exSetSurface(RoundedCornerShape(24.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            content = content,
        )
    }
}

@Composable
private fun ExSetSwitch(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val p = exPalette()
    val source = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .exPressDraw(source, pressScale = 0.985f, highlight = 0.04f)
            .toggleable(
                value = checked,
                interactionSource = source,
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        ExText(
            text = label,
            size = 15.sp,
            weight = FontWeight.SemiBold,
            color = p.onSurface,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onPrimary,
                checkedTrackColor = p.primary,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = p.onSurface.copy(alpha = 0.92f),
                uncheckedTrackColor = p.surfaceHigh,
                uncheckedBorderColor = p.onSurfaceFaint.copy(alpha = 0.5f),
            ),
        )
    }
}

@Composable
private fun ExSetNavRow(
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(title, size = 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        ExText(
            text = value,
            size = 12.5.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
        Spacer(Modifier.width(4.dp))
        MpIcon(MpIconKind.ChevronRight, Modifier.size(15.dp), p.onSurfaceFaint)
    }
}

/* ------------------------------------------------------------------ 外观与主题 */

@Composable
private fun ExAppearanceSections(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    onOpenThemes: () -> Unit,
) {
    val ctx = LocalContext.current
    val look = ExpressivePrefs.look
    ExSetSection {
        Column(Modifier.padding(top = 8.dp, bottom = 6.dp)) {
            ExText("外观模式", size = 15.sp, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            ExSegment(
                options = ExAppearance.entries,
                selected = state.appearance,
                onSelect = { send(ExIntent.SetAppearance(it)) },
                label = { it.label },
                modifier = Modifier.fillMaxWidth(),
                trackHeight = 38.dp,
                contentDescription = "外观模式",
            )
        }
        ExSetSwitch("封面动态取色", state.dynamicColor, onCheckedChange = { send(ExIntent.SetDynamicColor(it)) })
        ExSetSwitch("液态玻璃", state.glass, onCheckedChange = { send(ExIntent.SetGlass(it)) })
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
        ExSetSwitch("界面动效", state.motion, onCheckedChange = { send(ExIntent.SetMotion(it)) })
        ExSetSwitch("拟物动效", state.matter, onCheckedChange = { send(ExIntent.SetMatter(it)) })
        ExSetSwitch("高对比度", look.highContrast, onCheckedChange = { ExpressivePrefs.setHighContrast(ctx, it) })
        ExSetSwitch("E-Ink 模式", look.eink, onCheckedChange = { ExpressivePrefs.setEink(ctx, it) })
        ExFontScaleControl(scale = look.fontScale, onScaleChange = { ExpressivePrefs.setFontScale(ctx, it) })
        ExSetNavRow(
            title = "我的主题",
            value = if (state.customThemes.isEmpty()) "未添加" else "${state.customThemes.size} 个主题",
            onClick = onOpenThemes,
        )
        ExSetNavRow(
            title = "底栏",
            value = exDockSummary(state),
            onClick = { send(ExIntent.OpenDockSettings) },
        )
    }
}

/** 在线播放页样式：只展示仓库预览图，点击后下载到本地并应用。 */
@Composable
private fun ExPlayerStylePreviewSection(state: ExUiState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val gallery = RemoteGalleryStore.state
    val selectedId = gallery.selectedPlayerId ?: state.playerStyle.galleryId()
    RemoteGallerySection(
        title = "播放页样式",
        kind = GalleryKind.Player,
        items = gallery.items(GalleryKind.Player),
        selectedId = selectedId,
        installedKeys = gallery.installedStyleKeys,
        downloadingKey = gallery.downloadingKey,
        refreshing = gallery.refreshing,
        catalogError = gallery.catalogError,
        actionError = gallery.actionError.takeIf { gallery.actionErrorKind == GalleryKind.Player },
        onRetry = { scope.launch { RemoteGalleryStore.refresh(ctx, force = true) } },
        onClick = { item -> scope.launch { RemoteGalleryStore.usePlayer(ctx, item) } },
    )
}

/** 在线主题：预览图卡片点击下载主题包到主题库并激活；已下载的主题再次点击直接启用。 */
@Composable
private fun ExThemeGallerySection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val gallery = RemoteGalleryStore.state
    val themes = ThemeStore.state
    val installedThemeIds = remember(themes.themes) { themes.themes.map { it.id }.toSet() }
    val themeItems = gallery.items(GalleryKind.Theme)
    val installedKeys = remember(themeItems, installedThemeIds) {
        themeItems.filter { it.id in installedThemeIds }.map { it.key }.toSet()
    }
    RemoteGallerySection(
        title = "主题",
        kind = GalleryKind.Theme,
        items = themeItems,
        selectedId = themes.activeId,
        installedKeys = installedKeys,
        downloadingKey = gallery.downloadingKey,
        refreshing = gallery.refreshing,
        catalogError = gallery.catalogError,
        actionError = gallery.actionError.takeIf { gallery.actionErrorKind == GalleryKind.Theme },
        onRetry = { scope.launch { RemoteGalleryStore.refresh(ctx, force = true) } },
        onClick = { item -> scope.launch { RemoteGalleryStore.useTheme(ctx, item) } },
    )
}

private enum class RemoteCardStatus { None, Downloading, Downloaded, Selected }

@Composable
private fun RemoteGallerySection(
    title: String,
    kind: GalleryKind,
    items: List<GalleryItem>,
    selectedId: String?,
    installedKeys: Set<String>,
    downloadingKey: String?,
    refreshing: Boolean,
    catalogError: String?,
    actionError: String?,
    onRetry: () -> Unit,
    onClick: (GalleryItem) -> Unit,
    footer: (@Composable () -> Unit)? = null,
) {
    val p = exPalette()
    ExSetSection(title) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (items.isEmpty()) {
                if (catalogError != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ExText(
                            text = catalogError,
                            size = 12.5.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            modifier = Modifier.weight(1f).testTag("ex-gallery-catalog-error-${kind.key}"),
                        )
                        ExPillButton("重试", onClick = onRetry)
                    }
                } else {
                    ExText(
                        text = "正在获取…",
                        size = 12.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.testTag("ex-gallery-loading-${kind.key}"),
                    )
                }
            } else {
                items.chunked(2).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        row.forEach { item ->
                            val status = when {
                                downloadingKey == item.key -> RemoteCardStatus.Downloading
                                selectedId == item.id -> RemoteCardStatus.Selected
                                item.key in installedKeys -> RemoteCardStatus.Downloaded
                                else -> RemoteCardStatus.None
                            }
                            RemoteGalleryCard(
                                item = item,
                                status = status,
                                onClick = { onClick(item) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                actionError?.let { error ->
                    ExText(
                        text = error,
                        size = 12.sp,
                        weight = FontWeight.Medium,
                        color = p.primary,
                        maxLines = 3,
                        modifier = Modifier.testTag("ex-gallery-error-${kind.key}"),
                    )
                }
            }
            footer?.invoke()
        }
    }
}

@Composable
private fun RemoteGalleryCard(
    item: GalleryItem,
    status: RemoteCardStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val ctx = LocalContext.current
    val selected = status == RemoteCardStatus.Selected
    val background = when {
        selected -> p.primary.copy(alpha = if (p.dark) 0.18f else 0.12f)
        p.dark -> p.surfaceHigh.copy(alpha = 0.55f)
        else -> p.surfaceLow.copy(alpha = 0.65f)
    }
    val preview = RemoteGalleryStore.state.previews[item.previewKey] ?: RemoteGalleryStore.peekPreview(item)
    LaunchedEffect(item.previewKey) {
        if (RemoteGalleryStore.state.previews[item.previewKey] == null) {
            RemoteGalleryStore.loadPreview(ctx, item)
        }
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .exClick(onClick = onClick, pressScale = 0.97f, highlight = 0.05f, role = Role.Button)
            .semantics {
                contentDescription = if (selected) "使用中：${item.name}" else "${item.name}${item.kind.label}"
                stateDescription = when (status) {
                    RemoteCardStatus.Selected -> "使用中"
                    RemoteCardStatus.Downloading -> "下载中"
                    RemoteCardStatus.Downloaded -> "已下载"
                    RemoteCardStatus.None -> "未下载"
                }
            }
            .testTag("ex-gallery-${item.kind.key}-${item.id}")
            .padding(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.8f)
                .clip(RoundedCornerShape(12.dp))
                .background(p.surfaceLow.copy(alpha = if (p.dark) 0.5f else 0.75f))
                .testTag("ex-gallery-preview-${item.kind.key}-${item.id}"),
            contentAlignment = Alignment.Center,
        ) {
            if (preview != null) {
                Image(
                    bitmap = preview,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (status == RemoteCardStatus.Downloading) {
                Box(
                    modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.42f)),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText("下载中", size = 11.sp, weight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText(
                text = item.name,
                size = 14.sp,
                weight = FontWeight.SemiBold,
                color = if (selected) p.primary else p.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            when (status) {
                RemoteCardStatus.Selected -> MpIcon(MpIconKind.Check, Modifier.size(15.dp), p.primary)
                RemoteCardStatus.None -> MpIcon(MpIconKind.Download, Modifier.size(15.dp), p.onSurfaceVariant.copy(alpha = 0.7f))
                else -> Unit
            }
        }
    }
}

/** 声明式播放器皮肤：内置分层/3D 预设 + 主题包自带 `assets/skin/scene.json` 的皮肤，卡片直接复用真实舞台渲染。 */
@Composable
private fun ExPlayerSkinSection(state: ExUiState) {
    val ctx = LocalContext.current
    val p = exPalette()
    val look = ExpressivePrefs.look
    val previewEpisode = state.nowPlaying ?: state.hero ?: state.episodes.firstOrNull() ?: state.queue.firstOrNull()
    val previewProgress = previewEpisode?.let { ep ->
        state.progressOf(ep).takeIf { it > 0.01f }?.coerceIn(0.05f, 0.92f)
    } ?: 0.42f
    val stored = ThemeStore.state.themes
    val builtins = remember(ctx) { PlayerSkinCatalog.builtins(ctx) }
    val themeSkins = remember(stored, ctx) {
        stored.filter { PlayerSkinCatalog.hasThemeSkin(ctx, it.id) }.mapNotNull { t ->
            val dir = runCatching { ThemeStore.assetDir(ctx, t.id).absolutePath }.getOrNull()
            PlayerSkinCatalog.themeSource(t.id, t.themeJson, dir)
        }
    }
    val all = builtins + themeSkins
    ExSetSection("播放器皮肤") {
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().testTag("ex-player-skin-choices"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExChip(
                    text = "跟随主题",
                    selected = look.playerSkin == PlayerSkinCatalog.PREF_AUTO,
                    onClick = { ExpressivePrefs.setPlayerSkin(ctx, PlayerSkinCatalog.PREF_AUTO) },
                    height = 30.dp,
                    horizontalPadding = 12.dp,
                )
                ExChip(
                    text = "不使用皮肤",
                    selected = look.playerSkin == PlayerSkinCatalog.PREF_NONE,
                    onClick = { ExpressivePrefs.setPlayerSkin(ctx, PlayerSkinCatalog.PREF_NONE) },
                    height = 30.dp,
                    horizontalPadding = 12.dp,
                )
            }
            all.chunked(2).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { skin ->
                        ExPlayerSkinCard(
                            skin = skin,
                            selected = look.playerSkin == skin.id,
                            episode = previewEpisode,
                            progress = previewProgress,
                            onClick = { ExpressivePrefs.setPlayerSkin(ctx, skin.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ExPlayerSkinCard(
    skin: PlayerSkinSource,
    selected: Boolean,
    episode: ExEpisode?,
    progress: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val background = when {
        selected -> p.primary.copy(alpha = if (p.dark) 0.18f else 0.12f)
        p.dark -> p.surfaceHigh.copy(alpha = 0.55f)
        else -> p.surfaceLow.copy(alpha = 0.65f)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .exClick(onClick = onClick, pressScale = 0.97f, highlight = 0.05f, role = Role.RadioButton)
            .semantics {
                contentDescription = "选择${skin.label}播放器皮肤"
                stateDescription = if (selected) "使用中" else "未选中"
            }
            .testTag("ex-player-skin-${skin.id}")
            .padding(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.84f)
                .clip(RoundedCornerShape(12.dp))
                .background(p.surfaceLow.copy(alpha = if (p.dark) 0.5f else 0.75f))
                .testTag("ex-player-skin-preview-${skin.id}"),
        ) {
            ExPlayerSkinStage(
                source = skin,
                show = episode?.show,
                title = episode?.episode?.title.orEmpty(),
                artist = episode?.show?.name.orEmpty(),
                progress = progress,
                isPlaying = true,
                motionOn = true,
                preview = true,
                modifier = Modifier.fillMaxSize().padding(6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText(
                text = skin.label,
                size = 14.sp,
                weight = FontWeight.SemiBold,
                color = if (selected) p.primary else p.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            if (selected) MpIcon(MpIconKind.Check, Modifier.size(15.dp), p.primary)
        }
    }
}

@Composable
private fun ExPlayerStyleCard(
    style: ExPlayerStyle,
    selected: Boolean,
    episode: ExEpisode?,
    progress: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val background = when {
        selected -> p.primary.copy(alpha = if (p.dark) 0.18f else 0.12f)
        p.dark -> p.surfaceHigh.copy(alpha = 0.55f)
        else -> p.surfaceLow.copy(alpha = 0.65f)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .exClick(onClick = onClick, pressScale = 0.97f, highlight = 0.05f, role = Role.RadioButton)
            .semantics {
                contentDescription = "选择${style.label}播放页样式"
                stateDescription = if (selected) "使用中" else "未选中"
            }
            .testTag("ex-player-style-${style.name}")
            .padding(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.84f)
                .clip(RoundedCornerShape(12.dp))
                .testTag("ex-player-style-preview-${style.name}"),
        ) {
            ExPlayerStylePreviewArt(style, episode, progress)
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText(
                text = style.label,
                size = 14.sp,
                weight = FontWeight.SemiBold,
                color = if (selected) p.primary else p.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (selected) MpIcon(MpIconKind.Check, Modifier.size(15.dp), p.primary)
        }
    }
}

@Composable
private fun ExPlayerStylePreviewArt(
    style: ExPlayerStyle,
    ep: ExEpisode?,
    progress: Float,
) {
    val p = exPalette()
    val placeholderText = ep == null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        Canvas(Modifier.fillMaxSize()) {
            when (style) {
                ExPlayerStyle.AppleMusic -> drawAppleStylePreview(p, progress, placeholderText)
                ExPlayerStyle.Expressive -> drawExpressiveStylePreview(p, progress, placeholderText)
                ExPlayerStyle.Classic -> drawClassicStylePreview(p, progress, placeholderText)
                ExPlayerStyle.Circle -> drawCircleStylePreview(p, progress, placeholderText)
                ExPlayerStyle.Immersive -> drawImmersiveStylePreview(p, progress, placeholderText)
            }
        }
        if (ep != null) {
            when (style) {
                ExPlayerStyle.AppleMusic -> CoverImage(
                    show = ep.show,
                    modifier = Modifier.offset(0.dp, 0.dp).size(w, h * 0.57f),
                    shape = RectangleShape,
                    monoSize = 22.sp,
                )
                ExPlayerStyle.Expressive -> {
                    val cover = w * 0.50f
                    CoverImage(
                        show = ep.show,
                        modifier = Modifier.offset(x = (w - cover) / 2f, y = h * 0.125f).size(cover),
                        shape = RoundedCornerShape(cover * 0.16f),
                        monoSize = 14.sp,
                    )
                }
                ExPlayerStyle.Classic -> {
                    val cover = w * 0.50f
                    CoverImage(
                        show = ep.show,
                        modifier = Modifier.offset(x = (w - cover) / 2f, y = h * 0.11f).size(cover),
                        shape = RoundedCornerShape(4.dp),
                        monoSize = 14.sp,
                    )
                }
                ExPlayerStyle.Circle -> {
                    val cover = w * 0.53f
                    CoverImage(
                        show = ep.show,
                        modifier = Modifier.offset(x = (w - cover) / 2f, y = h * 0.315f - cover / 2f).size(cover),
                        shape = CircleShape,
                        monoSize = 14.sp,
                    )
                }
                ExPlayerStyle.Immersive -> {
                    val cover = w * 0.50f
                    CoverImage(
                        show = ep.show,
                        modifier = Modifier.offset(x = (w - cover) / 2f, y = h * 0.125f).size(cover),
                        shape = RoundedCornerShape(4.dp),
                        monoSize = 14.sp,
                    )
                }
            }
        }
        if (style == ExPlayerStyle.AppleMusic) {
            val bg = Color(0xFF090A0C)
            Box(
                Modifier
                    .offset(0.dp, 0.dp)
                    .size(w, h * 0.68f)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.52f to Color.Transparent,
                            0.78f to bg.copy(alpha = 0.58f),
                            1f to bg,
                        )
                    )
            )
        }
        if (style == ExPlayerStyle.Circle) {
            val radius = w * 0.265f
            Box(
                modifier = Modifier
                    .offset(x = w / 2f - radius, y = h * 0.315f - radius)
                    .size(radius * 2f),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(radius * 0.36f)
                        .clip(CircleShape)
                        .background(p.surface.copy(alpha = 0.95f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(radius * 0.124f)
                            .clip(CircleShape)
                            .background(p.onSurface.copy(alpha = 0.62f))
                    )
                }
            }
        }
        if (ep != null) {
            PreviewTextOverlay(style, ep, p, w, h)
        }
    }
}

@Composable
private fun PreviewTextOverlay(
    style: ExPlayerStyle,
    ep: ExEpisode,
    p: ExpressivePalette,
    w: Dp,
    h: Dp,
) {
    val showLine = listOf(ep.show.name, ep.numberLabel).filter { it.isNotBlank() }.joinToString(" · ")
    when (style) {
        ExPlayerStyle.AppleMusic -> Column(
            modifier = Modifier.offset(x = w * 0.09f, y = h * 0.575f).width(w * 0.78f),
        ) {
            ExText(
                ep.episode.title,
                size = 10.5.sp,
                weight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
            )
            Spacer(Modifier.height(1.dp))
            ExText(
                showLine,
                size = 8.5.sp,
                weight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.68f),
                maxLines = 1,
            )
        }
        ExPlayerStyle.Expressive -> Column(
            modifier = Modifier.offset(x = w * 0.09f, y = h * 0.585f).width(w * 0.66f),
        ) {
            ExText(
                ep.episode.title,
                size = 10.5.sp,
                weight = FontWeight.SemiBold,
                color = p.onSurface,
                maxLines = 1,
            )
            Spacer(Modifier.height(1.dp))
            ExText(
                showLine,
                size = 8.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
            )
        }
        ExPlayerStyle.Classic, ExPlayerStyle.Circle -> {
            val colW = w * 0.70f
            val top = if (style == ExPlayerStyle.Classic) h * 0.585f else h * 0.602f
            Column(
                modifier = Modifier
                    .offset(x = (w - colW) / 2f, y = top)
                    .width(colW),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExText(
                    ep.episode.title,
                    size = 10.5.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurface,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(1.dp))
                ExText(
                    showLine,
                    size = 8.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        ExPlayerStyle.Immersive -> {
            val colW = w * 0.76f
            Column(
                modifier = Modifier
                    .offset(x = (w - colW) / 2f, y = h * 0.58f)
                    .width(colW),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExText(
                    ep.episode.title,
                    size = 11.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurface,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(1.dp))
                ExText(
                    showLine,
                    size = 8.sp,
                    weight = FontWeight.SemiBold,
                    color = p.primary,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private data class ExLyricPreviewLine(val text: String, val timeMs: Long?)

/** 歌词样式预览固定使用李叔同《送别》的三句真实歌词与时间戳，不随在播歌曲或无歌词状态变化。 */
private val exFixedLyricPreviewLines = listOf(
    ExLyricPreviewLine("长亭外，古道边", 12_000L),
    ExLyricPreviewLine("芳草碧连天", 28_000L),
    ExLyricPreviewLine("晚风拂柳笛声残", 44_000L),
)

/** 在线歌词样式：只展示仓库预览图，点击后下载到本地并应用；跟随播放器等同 Auto。 */
@Composable
private fun ExLyricStylePreviewSection(state: ExUiState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val gallery = RemoteGalleryStore.state
    val selectedId = gallery.selectedLyricId ?: state.lyricStyle.galleryId()
    val look = ExpressivePrefs.look
    val theme = LocalExLyricTheme.current ?: LocalExTheme.current
    val remotePlayer = LocalExRemotePlayerStyle.current
    val remoteLyric = LocalExRemoteLyricStyle.current
    val effectivePlayer = effectiveExPlayerStyle(remotePlayer, state.playerStyle)
    val baseVisual = remember(theme, look.highContrast, look.eink, state.lyricStyle, effectivePlayer, remoteLyric) {
        resolveExLyricVisual(theme, look.highContrast, look.eink, state.lyricStyle, effectivePlayer, remoteLyric)
    }
    RemoteGallerySection(
        title = "歌词样式",
        kind = GalleryKind.Lyric,
        items = gallery.items(GalleryKind.Lyric),
        selectedId = selectedId,
        installedKeys = gallery.installedStyleKeys,
        downloadingKey = gallery.downloadingKey,
        refreshing = gallery.refreshing,
        catalogError = gallery.catalogError,
        actionError = gallery.actionError.takeIf { gallery.actionErrorKind == GalleryKind.Lyric },
        onRetry = { scope.launch { RemoteGalleryStore.refresh(ctx, force = true) } },
        onClick = { item -> scope.launch { RemoteGalleryStore.useLyric(ctx, item) } },
        footer = { ExLyricTuningEntry(baseVisual) },
    )
}

@Composable
private fun ExLyricStyleCard(
    style: ExLyricStyle,
    selected: Boolean,
    playerStyle: ExPlayerStyle,
    lines: List<ExLyricPreviewLine>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val background = when {
        selected -> p.primary.copy(alpha = if (p.dark) 0.18f else 0.12f)
        p.dark -> p.surfaceHigh.copy(alpha = 0.55f)
        else -> p.surfaceLow.copy(alpha = 0.65f)
    }
    val resolved = remember(style, playerStyle) { style.resolve(playerStyle) }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .exClick(onClick = onClick, pressScale = 0.97f, highlight = 0.05f, role = Role.RadioButton)
            .semantics {
                contentDescription = "选择${style.label}歌词样式"
                stateDescription = if (selected) "使用中" else "未选中"
            }
            .testTag("ex-lyric-style-${style.name}")
            .padding(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.25f)
                .clip(RoundedCornerShape(12.dp))
                .testTag("ex-lyric-style-preview-${style.name}"),
        ) {
            ExLyricStylePreviewArt(resolved, lines)
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText(
                text = style.label,
                size = 14.sp,
                weight = FontWeight.SemiBold,
                color = if (selected) p.primary else p.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (selected) MpIcon(MpIconKind.Check, Modifier.size(15.dp), p.primary)
        }
    }
}

@Composable
private fun ExLyricStylePreviewArt(style: ExLyricStyle, lines: List<ExLyricPreviewLine>) {
    val p = exPalette()
    val currentLine = lines.getOrNull(1) ?: lines.firstOrNull()
    val topLine = lines.getOrNull(0)?.takeIf { lines.size >= 2 }
    val bottomLine = lines.getOrNull(2)
    val bgBrush = when (style) {
        ExLyricStyle.Expressive -> Brush.linearGradient(
            listOf(
                p.primaryContainer.copy(alpha = if (p.dark) 0.34f else 0.22f),
                p.surfaceLow,
                p.surface,
            )
        )
        ExLyricStyle.Circle -> Brush.verticalGradient(
            listOf(
                p.primaryContainer.copy(alpha = if (p.dark) 0.36f else 0.20f),
                p.surfaceLow,
                p.surface,
            )
        )
        ExLyricStyle.Immersive -> Brush.radialGradient(
            listOf(
                p.primary.copy(alpha = if (p.dark) 0.28f else 0.16f),
                p.surfaceLow,
            )
        )
        else -> Brush.verticalGradient(listOf(p.surfaceLow, p.surface))
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        when (style) {
            ExLyricStyle.Auto, ExLyricStyle.Apple -> Column(
                modifier = Modifier.fillMaxSize().align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
            ) {
                if (topLine != null) {
                    ExText(topLine.text, size = 8.5.sp, weight = FontWeight.Medium,
                        color = p.onSurface.copy(alpha = 0.42f), maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (currentLine != null) {
                    ExText(currentLine.text, size = 12.sp, weight = FontWeight.Bold,
                        color = p.onSurface, maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (bottomLine != null) {
                    ExText(bottomLine.text, size = 8.5.sp, weight = FontWeight.Medium,
                        color = p.onSurface.copy(alpha = 0.42f), maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
            ExLyricStyle.Expressive -> Column(
                modifier = Modifier.fillMaxSize().align(Alignment.Center),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                if (topLine != null) {
                    ExText(topLine.text, size = 8.5.sp, weight = FontWeight.Medium,
                        color = p.onSurface.copy(alpha = 0.42f), maxLines = 1)
                }
                if (currentLine != null) {
                    val text = currentLine.text
                    val cut = (text.length / 2).coerceAtLeast(1).coerceAtMost(text.length)
                    val sweep = buildAnnotatedString {
                        append(text.substring(0, cut))
                        addStyle(SpanStyle(color = p.primary), 0, cut)
                        if (cut < text.length) {
                            append(text.substring(cut))
                            addStyle(SpanStyle(color = p.onSurface.copy(alpha = 0.32f)), cut, text.length)
                        }
                    }
                    Text(
                        text = sweep,
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 11.5.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = ExFontFamily,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (bottomLine != null) {
                    ExText(bottomLine.text, size = 8.5.sp, weight = FontWeight.Medium,
                        color = p.onSurface.copy(alpha = 0.42f), maxLines = 1)
                }
            }
            ExLyricStyle.Classic -> Column(
                modifier = Modifier.fillMaxSize().align(Alignment.Center),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                if (topLine != null) LyricPreviewClassicRow(topLine, current = false, p = p)
                if (currentLine != null) LyricPreviewClassicRow(currentLine, current = true, p = p)
                if (bottomLine != null) LyricPreviewClassicRow(bottomLine, current = false, p = p)
            }
            ExLyricStyle.Circle -> Column(
                modifier = Modifier.fillMaxSize().align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
            ) {
                if (topLine != null) {
                    ExText(topLine.text, size = 8.5.sp, weight = FontWeight.Medium,
                        color = p.onSurface.copy(alpha = 0.34f), maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (currentLine != null) {
                    ExText(currentLine.text, size = 11.5.sp, weight = FontWeight.Bold,
                        color = p.primary, maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (bottomLine != null) {
                    ExText(bottomLine.text, size = 8.5.sp, weight = FontWeight.Medium,
                        color = p.onSurface.copy(alpha = 0.34f), maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
            ExLyricStyle.Immersive -> Column(
                modifier = Modifier.fillMaxSize().align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            ) {
                if (topLine != null) {
                    ExText(topLine.text, size = 8.sp, weight = FontWeight.Medium,
                        color = p.onSurface.copy(alpha = 0.28f), maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (currentLine != null) {
                    ExText(currentLine.text, size = 12.5.sp, weight = FontWeight.Bold,
                        color = p.onSurface, maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (bottomLine != null) {
                    ExText(bottomLine.text, size = 8.sp, weight = FontWeight.Medium,
                        color = p.onSurface.copy(alpha = 0.28f), maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun LyricPreviewClassicRow(line: ExLyricPreviewLine, current: Boolean, p: ExpressivePalette) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val time = line.timeMs?.let { ExFormat.clock(it) }
        if (time != null) {
            ExText(
                text = time,
                size = 8.sp,
                weight = FontWeight.Medium,
                color = if (current) p.onSurfaceVariant else p.onSurfaceFaint,
                maxLines = 1,
                tabularNums = true,
                modifier = Modifier.width(26.dp),
            )
        } else {
            Spacer(Modifier.width(26.dp))
        }
        ExText(
            text = line.text,
            size = if (current) 10.5.sp else 9.sp,
            weight = if (current) FontWeight.Bold else FontWeight.SemiBold,
            color = if (current) p.onSurface else p.onSurface.copy(alpha = 0.44f),
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun DrawScope.drawPreviewBar(
    color: Color,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    radius: Float = h / 2f,
) {
    if (w <= 0f || h <= 0f) return
    drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(radius, radius))
}

private fun DrawScope.drawPreviewCover(
    p: ExpressivePalette,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    radius: Float,
) {
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(p.primaryContainer, p.glowA, p.primary),
            start = Offset(x, y),
            end = Offset(x + w, y + h),
        ),
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(radius, radius),
    )
    val side = minOf(w, h)
    drawCircle(Color.White.copy(alpha = 0.12f), side * 0.25f, Offset(x + w * 0.72f, y + h * 0.26f))
    drawCircle(Color.Black.copy(alpha = 0.10f), side * 0.18f, Offset(x + w * 0.22f, y + h * 0.78f))
}

private fun DrawScope.drawPreviewPlay(cx: Float, cy: Float, r: Float, color: Color) {
    val path = Path().apply {
        moveTo(cx - r * 0.32f, cy - r * 0.56f)
        lineTo(cx - r * 0.32f, cy + r * 0.56f)
        lineTo(cx + r * 0.58f, cy)
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawPreviewSkip(cx: Float, cy: Float, r: Float, color: Color, next: Boolean) {
    val dir = if (next) 1f else -1f
    val path = Path().apply {
        moveTo(cx - r * 0.34f * dir, cy - r * 0.52f)
        lineTo(cx - r * 0.34f * dir, cy + r * 0.52f)
        lineTo(cx + r * 0.46f * dir, cy)
        close()
    }
    drawPath(path, color)
    drawLine(
        color = color,
        start = Offset(cx + r * 0.52f * dir, cy - r * 0.52f),
        end = Offset(cx + r * 0.52f * dir, cy + r * 0.52f),
        strokeWidth = r * 0.24f,
        cap = StrokeCap.Round,
    )
}

private fun DrawScope.drawPreviewDoubleTriangle(cx: Float, cy: Float, r: Float, color: Color, right: Boolean) {
    val dir = if (right) 1f else -1f
    repeat(2) { index ->
        val offset = (index - 0.5f) * r * 0.62f * dir
        val path = Path().apply {
            moveTo(cx + offset - r * 0.30f * dir, cy - r * 0.44f)
            lineTo(cx + offset - r * 0.30f * dir, cy + r * 0.44f)
            lineTo(cx + offset + r * 0.30f * dir, cy)
            close()
        }
        drawPath(path, color)
    }
}

private fun DrawScope.drawPreviewHeart(cx: Float, cy: Float, s: Float, color: Color, filled: Boolean = false) {
    val path = Path().apply {
        moveTo(cx, cy + 0.42f * s)
        cubicTo(cx - 0.72f * s, cy + 0.04f * s, cx - 0.66f * s, cy - 0.50f * s, cx - 0.28f * s, cy - 0.40f * s)
        cubicTo(cx - 0.12f * s, cy - 0.36f * s, cx, cy - 0.24f * s, cx, cy - 0.12f * s)
        cubicTo(cx, cy - 0.24f * s, cx + 0.12f * s, cy - 0.36f * s, cx + 0.28f * s, cy - 0.40f * s)
        cubicTo(cx + 0.66f * s, cy - 0.50f * s, cx + 0.72f * s, cy + 0.04f * s, cx, cy + 0.42f * s)
        close()
    }
    if (filled) {
        drawPath(path, color)
    } else {
        drawPath(path, color, style = Stroke(width = s * 0.17f, cap = StrokeCap.Round))
    }
}

private fun DrawScope.drawPreviewLineProgress(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    fraction: Float,
    active: Color,
    track: Color,
) {
    drawPreviewBar(track, x, y, w, h)
    drawPreviewBar(active, x, y, w * fraction, h)
}

private fun DrawScope.drawPreviewWaveProgress(
    x: Float,
    y: Float,
    w: Float,
    fraction: Float,
    active: Color,
    track: Color,
    stroke: Float,
    amplitude: Float,
) {
    fun wavePath(endX: Float): Path {
        val path = Path()
        val steps = 28
        val span = (endX - x).coerceAtLeast(1f)
        for (i in 0..steps) {
            val px = x + span * i / steps
            val py = y + sin(i * 0.72f) * amplitude
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        return path
    }
    drawPath(wavePath(x + w), track, style = Stroke(width = stroke, cap = StrokeCap.Round))
    drawPath(wavePath(x + w * fraction), active, style = Stroke(width = stroke, cap = StrokeCap.Round))
}

private fun DrawScope.drawPreviewTransportFive(
    p: ExpressivePalette,
    y: Float,
    tint: Color,
    playContainer: Color,
    playContent: Color,
) {
    val w = size.width
    val pad = w * 0.10f
    val usable = w - pad * 2f
    val step = usable / 5f
    val r = w * 0.052f
    fun cx(index: Int) = pad + step * (index + 0.5f)
    drawPreviewSkip(cx(0), y, r * 0.85f, tint, next = false)
    drawPreviewDoubleTriangle(cx(1), y, r * 0.9f, tint, right = false)
    val playR = w * 0.088f
    drawCircle(playContainer, playR, Offset(cx(2), y))
    drawPreviewPlay(cx(2), y, playR * 0.78f, playContent)
    drawPreviewDoubleTriangle(cx(3), y, r * 0.9f, tint, right = true)
    drawPreviewSkip(cx(4), y, r * 0.85f, tint, next = true)
}

private fun DrawScope.drawAppleStylePreview(
    p: ExpressivePalette,
    progress: Float,
    placeholderText: Boolean,
) {
    val w = size.width
    val h = size.height
    val bg = Color(0xFF090A0C)
    drawRect(bg)
    val coverH = h * 0.57f
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(p.primaryContainer, p.glowA, p.primary),
            start = Offset.Zero,
            end = Offset(w, coverH),
        ),
        topLeft = Offset.Zero,
        size = Size(w, coverH),
        cornerRadius = CornerRadius.Zero,
    )
    drawCircle(Color.White.copy(alpha = 0.12f), w * 0.31f, Offset(w * 0.72f, coverH * 0.30f))
    drawCircle(Color.Black.copy(alpha = 0.12f), w * 0.20f, Offset(w * 0.20f, coverH * 0.80f))
    val pad = w * 0.09f
    drawPreviewBar(Color.White.copy(alpha = 0.52f), w * 0.41f, h * 0.030f, w * 0.18f, h * 0.009f)
    if (placeholderText) {
        drawPreviewBar(Color.White.copy(alpha = 0.95f), pad, h * 0.615f, w * 0.54f, h * 0.044f)
        drawPreviewBar(Color.White.copy(alpha = 0.55f), pad, h * 0.678f, w * 0.31f, h * 0.025f)
    }
    val progressW = w - pad * 2f
    val progressH = h * 0.012f
    val progressY = h * 0.735f
    val fraction = progress.coerceIn(0.04f, 0.94f)
    drawPreviewBar(Color.White.copy(alpha = 0.24f), pad, progressY, progressW, progressH)
    drawPreviewBar(Color.White.copy(alpha = 0.92f), pad, progressY, progressW * fraction, progressH)
    drawCircle(Color.White, w * 0.015f, Offset(pad + progressW * fraction, progressY + progressH / 2f))
    val controlsY = h * 0.855f
    val centerX = w / 2f
    drawPreviewHeart(w * 0.17f, controlsY, w * 0.040f, Color.White.copy(alpha = 0.82f))
    drawPreviewSkip(centerX - w * 0.19f, controlsY, w * 0.042f, Color.White, next = false)
    drawCircle(Color.White, w * 0.078f, Offset(centerX, controlsY))
    drawPreviewPlay(centerX, controlsY, w * 0.078f * 0.78f, bg)
    drawPreviewSkip(centerX + w * 0.19f, controlsY, w * 0.042f, Color.White, next = true)
    repeat(3) { index ->
        drawPreviewBar(
            Color.White.copy(alpha = 0.82f),
            w * 0.83f - w * 0.02f,
            controlsY - h * 0.018f + index * h * 0.016f,
            w * 0.045f,
            h * 0.008f,
        )
    }
}

private fun DrawScope.drawExpressiveStylePreview(
    p: ExpressivePalette,
    progress: Float,
    placeholderText: Boolean,
) {
    val w = size.width
    val h = size.height
    val pad = w * 0.09f
    drawRect(
        Brush.verticalGradient(
            listOf(
                p.glowA.copy(alpha = if (p.dark) 0.30f else 0.22f),
                p.surfaceLow,
                p.surface,
            )
        )
    )
    val cover = w * 0.50f
    val cx = w / 2f
    val coverY = h * 0.125f
    val radius = cover * 0.16f
    drawRoundRect(
        color = p.surfaceTop,
        topLeft = Offset(cx - cover / 2f, coverY - h * 0.030f),
        size = Size(cover, cover),
        cornerRadius = CornerRadius(radius, radius),
    )
    drawPreviewCover(p, cx - cover / 2f, coverY, cover, cover, radius)
    if (placeholderText) {
        drawPreviewBar(p.onSurface, pad, h * 0.615f, w * 0.52f, h * 0.036f)
        drawPreviewBar(p.onSurfaceVariant, pad, h * 0.672f, w * 0.34f, h * 0.024f)
    }
    val heartRadius = w * 0.064f
    val heartCx = w - pad - heartRadius
    val heartCy = h * 0.632f
    drawCircle(p.surfaceHigh, heartRadius, Offset(heartCx, heartCy))
    drawPreviewHeart(heartCx, heartCy, heartRadius * 0.56f, p.onSurfaceVariant)
    drawPreviewWaveProgress(
        x = pad,
        y = h * 0.758f,
        w = w - pad * 2f,
        fraction = progress.coerceIn(0.04f, 0.94f),
        active = p.primary,
        track = p.onSurface.copy(alpha = 0.16f),
        stroke = w * 0.012f,
        amplitude = h * 0.012f,
    )
    val gap = w * 0.016f
    val total = w - pad * 2f - gap * 4f
    val weights = listOf(0.6f, 0.7f, 1.2f, 0.7f, 0.6f)
    var x = pad
    val pillY = h * 0.855f
    val pillH = h * 0.078f
    weights.forEachIndexed { index, weight ->
        val pillW = total * weight / weights.sum()
        val isPlay = index == 2
        drawRoundRect(
            color = if (isPlay) p.primary else p.secondaryContainer,
            topLeft = Offset(x, pillY),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(pillH / 2f, pillH / 2f),
        )
        if (isPlay) {
            drawPreviewPlay(x + pillW / 2f, pillY + pillH / 2f, pillH * 0.30f, p.onPrimary)
        }
        x += pillW + gap
    }
}

private fun DrawScope.drawClassicStylePreview(
    p: ExpressivePalette,
    progress: Float,
    placeholderText: Boolean,
) {
    val w = size.width
    val h = size.height
    val pad = w * 0.10f
    val cx = w / 2f
    drawRect(Brush.verticalGradient(listOf(p.surfaceLow, p.surface)))
    val cover = w * 0.50f
    val coverX = cx - cover / 2f
    val coverY = h * 0.11f
    drawRoundRect(
        color = p.onSurface.copy(alpha = 0.10f),
        topLeft = Offset(coverX, coverY + cover * 0.04f),
        size = Size(cover, cover),
        cornerRadius = CornerRadius(w * 0.026f, w * 0.026f),
    )
    drawPreviewCover(p, coverX, coverY, cover, cover, w * 0.024f)
    if (placeholderText) {
        drawPreviewBar(p.onSurface, cx - w * 0.27f, h * 0.635f, w * 0.54f, h * 0.038f)
        drawPreviewBar(p.onSurfaceVariant, cx - w * 0.15f, h * 0.692f, w * 0.30f, h * 0.025f)
    }
    drawPreviewHeart(w - pad, h * 0.635f, w * 0.036f, p.onSurfaceVariant)
    drawPreviewLineProgress(
        x = pad,
        y = h * 0.775f,
        w = w - pad * 2f,
        h = h * 0.012f,
        fraction = progress.coerceIn(0.04f, 0.94f),
        active = p.primary,
        track = p.onSurface.copy(alpha = 0.16f),
    )
    drawPreviewTransportFive(p, h * 0.885f, p.onSurface, p.primary, p.onPrimary)
}

private fun DrawScope.drawCircleStylePreview(
    p: ExpressivePalette,
    progress: Float,
    placeholderText: Boolean,
) {
    val w = size.width
    val h = size.height
    val pad = w * 0.10f
    val cx = w / 2f
    drawRect(
        Brush.verticalGradient(
            listOf(
                p.glowA.copy(alpha = if (p.dark) 0.26f else 0.18f),
                p.surfaceLow,
                p.surface,
            )
        )
    )
    val cy = h * 0.315f
    val radius = w * 0.265f
    drawCircle(p.onSurface.copy(alpha = 0.10f), radius * 1.04f, Offset(cx, cy + radius * 0.04f))
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(p.primary, p.primaryContainer, p.glowA),
            center = Offset(cx - radius * 0.28f, cy - radius * 0.28f),
            radius = radius * 1.6f,
        ),
        radius = radius,
        center = Offset(cx, cy),
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.12f),
        radius = radius * 0.72f,
        center = Offset(cx, cy),
        style = Stroke(width = w * 0.006f),
    )
    drawCircle(p.surface.copy(alpha = 0.95f), radius * 0.18f, Offset(cx, cy))
    drawCircle(p.onSurface.copy(alpha = 0.62f), radius * 0.062f, Offset(cx, cy))
    if (placeholderText) {
        drawPreviewBar(p.onSurface, cx - w * 0.25f, h * 0.652f, w * 0.50f, h * 0.038f)
        drawPreviewBar(p.onSurfaceVariant, cx - w * 0.14f, h * 0.706f, w * 0.28f, h * 0.025f)
    }
    drawPreviewLineProgress(
        x = pad,
        y = h * 0.785f,
        w = w - pad * 2f,
        h = h * 0.012f,
        fraction = progress.coerceIn(0.04f, 0.94f),
        active = p.primary,
        track = p.onSurface.copy(alpha = 0.16f),
    )
    drawPreviewTransportFive(p, h * 0.89f, p.onSurface, p.primary, p.onPrimary)
}

private fun DrawScope.drawImmersiveStylePreview(
    p: ExpressivePalette,
    progress: Float,
    placeholderText: Boolean,
) {
    val w = size.width
    val h = size.height
    val pad = w * 0.10f
    val cx = w / 2f
    drawRect(
        Brush.verticalGradient(
            listOf(
                p.primaryContainer.copy(alpha = if (p.dark) 0.88f else 0.72f),
                p.glowA.copy(alpha = if (p.dark) 0.56f else 0.46f),
                p.surface,
            )
        )
    )
    drawCircle(p.primary.copy(alpha = 0.16f), w * 0.40f, Offset(w * 0.18f, h * 0.14f))
    drawCircle(p.glowB.copy(alpha = 0.14f), w * 0.36f, Offset(w * 0.86f, h * 0.30f))
    val cover = w * 0.50f
    val coverX = cx - cover / 2f
    val coverY = h * 0.125f
    drawPreviewCover(p, coverX, coverY, cover, cover, w * 0.026f)
    if (placeholderText) {
        drawPreviewBar(p.onSurface, cx - w * 0.27f, h * 0.625f, w * 0.54f, h * 0.040f)
        drawPreviewBar(p.primary, cx - w * 0.15f, h * 0.687f, w * 0.30f, h * 0.026f)
    }
    drawPreviewLineProgress(
        x = pad,
        y = h * 0.782f,
        w = w - pad * 2f,
        h = h * 0.011f,
        fraction = progress.coerceIn(0.04f, 0.94f),
        active = p.onSurface.copy(alpha = 0.88f),
        track = p.onSurface.copy(alpha = 0.20f),
    )
    drawPreviewTransportFive(p, h * 0.885f, p.onSurface, p.onSurface, p.surface)
}

@Composable
private fun ExStyleSlotPicker(
    label: String,
    currentId: String?,
    candidates: List<Pair<String, String>>,
    testTag: String,
    onPick: (String?) -> Unit,
) {
    val p = exPalette()
    Column(Modifier.fillMaxWidth().testTag(testTag)) {
        ExText(label, size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
        FlowRow(
            modifier = Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ExChip(
                text = "跟随当前主题",
                selected = currentId == null,
                onClick = { onPick(null) },
                height = 28.dp,
                horizontalPadding = 11.dp,
            )
            candidates.forEach { (id, name) ->
                ExChip(
                    text = name,
                    selected = currentId == id,
                    onClick = { onPick(id) },
                    height = 28.dp,
                    horizontalPadding = 11.dp,
                )
            }
        }
    }
}

@Composable
private fun ExThemeLibrarySection(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val ctx = LocalContext.current
    var editingId by remember { mutableStateOf<String?>(null) }
    var assetsId by remember { mutableStateOf<String?>(null) }
    val stats = ThemeStore.stats(ctx)
    val center = ThemeStore.resourceCenter(ctx)
    val store = ThemeStore.state
    val scope = rememberCoroutineScope()
    LaunchedEffect(ctx) { RemoteGalleryStore.refresh(ctx, force = false) }
    Column(Modifier.padding(top = 4.dp, bottom = 4.dp)) {
        ExPlayerStylePreviewSection(state)
        Spacer(Modifier.height(12.dp))
        ExPlayerSkinSection(state)
        Spacer(Modifier.height(12.dp))
        ExLyricStylePreviewSection(state)
        Spacer(Modifier.height(16.dp))
        ExThemeGallerySection()
        Spacer(Modifier.height(16.dp))
        ExSetSection("主题库") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    ExText("${stats.themeCount} 个主题", size = 15.sp, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    ExText(
                        text = "${stats.assetCount} 个文件 · ${formatThemeBytes(stats.assetBytes)}",
                        size = 12.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.testTag("ex-theme-storage"),
                    )
                }
                ExPrimaryPillButton("导入主题", onClick = { send(ExIntent.ImportTheme) })
            }
            Row(
                modifier = Modifier.padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExPillButton("清理未引用资源", onClick = { ThemeStore.cleanupResources(ctx) })
                ExPillButton("刷新在线内容", onClick = { scope.launch { RemoteGalleryStore.refresh(ctx, force = true) } })
            }
            state.customThemeError?.let { error ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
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
        }
        Spacer(Modifier.height(16.dp))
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
        ExSetSection("自动切换") {
            ExText(
                text = scheduleLabel + mixLabel,
                size = 13.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp).testTag("ex-theme-runtime-status"),
            )
            FlowRow(
                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
                Column(Modifier.padding(bottom = 8.dp).testTag("ex-theme-bindings")) {
                    store.bindings.forEach { (showId, themeId) ->
                        val name = store.themes.firstOrNull { it.id == themeId }?.name ?: themeId
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ExText(
                                text = "$showId → $name",
                                size = 12.5.sp,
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
        Spacer(Modifier.height(16.dp))
        val playerStyleCandidates = store.themes.filter {
            ThemeStore.declaresStyle(it.themeJson, ThemeStyleSlot.Player)
        }
        val lyricStyleCandidates = store.themes.filter {
            ThemeStore.declaresStyle(it.themeJson, ThemeStyleSlot.Lyric)
        }
        if (playerStyleCandidates.isNotEmpty() || lyricStyleCandidates.isNotEmpty()) {
            ExSetSection("局部样式") {
                Column(
                    modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (playerStyleCandidates.isNotEmpty()) {
                        ExStyleSlotPicker(
                            label = "主题播放器样式",
                            currentId = store.playerStyleId,
                            candidates = playerStyleCandidates.map { it.id to it.name },
                            testTag = "ex-theme-player-style-slot",
                        ) { id -> ThemeStore.setStyleSlot(ctx, ThemeStyleSlot.Player, id) }
                    }
                    if (lyricStyleCandidates.isNotEmpty()) {
                        ExStyleSlotPicker(
                            label = "主题歌词样式",
                            currentId = store.lyricStyleId,
                            candidates = lyricStyleCandidates.map { it.id to it.name },
                            testTag = "ex-theme-lyric-style-slot",
                        ) { id -> ThemeStore.setStyleSlot(ctx, ThemeStyleSlot.Lyric, id) }
                    }
                }
            }
        }
        state.customThemes.forEach { theme ->
            val active = theme.id == state.activeCustomThemeId
            Spacer(Modifier.height(16.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .exSetSurface(RoundedCornerShape(22.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("ex-theme-${theme.id}"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        ExText(theme.name, size = 15.sp, weight = FontWeight.SemiBold)
                        val meta = buildList {
                            if (theme.author.isNotBlank()) add(theme.author)
                            if (theme.readonly) add("只读")
                            if (theme.hasAssets) add("含资源")
                        }.joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            ExText(meta, size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                        }
                    }
                    if (active) {
                        ExPillButton("停用") { send(ExIntent.DeactivateCustomTheme) }
                    } else {
                        ExPillButton("启用") { send(ExIntent.ActivateCustomTheme(theme.id)) }
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!theme.readonly) {
                        ExPillButton("编辑") { editingId = if (editingId == theme.id) null else theme.id }
                    }
                    ExPillButton("资源") { assetsId = if (assetsId == theme.id) null else theme.id }
                    ExPillButton("分享预览") { send(ExIntent.ShareCustomTheme(theme.id)) }
                    ExPillButton("导出 JSON") { send(ExIntent.ExportCustomTheme(theme.id, bundle = false)) }
                    ExPillButton("导出主题包") { send(ExIntent.ExportCustomTheme(theme.id, bundle = true)) }
                    if (!theme.readonly) {
                        ExPillButton("删除") { send(ExIntent.DeleteCustomTheme(theme.id)) }
                    }
                }
                if (assetsId == theme.id) {
                    Spacer(Modifier.height(6.dp))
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
                        Spacer(Modifier.height(6.dp))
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

/* ------------------------------------------------------------------ 播放与字幕 */

@Composable
private fun ExPlaybackCard(state: ExUiState, send: (ExIntent) -> Unit) {
    ExSetSection("播放") {
        ExSetSwitch("自动连播下一集", state.autoNext, onCheckedChange = { send(ExIntent.SetAutoNext(it)) })
        ExSetSwitch("无缝接续（跳过片尾）", state.gapless, onCheckedChange = { send(ExIntent.SetGapless(it)) })
        ExSetSwitch("跳过片头", state.skipIntro, onCheckedChange = { send(ExIntent.SetSkipIntro(it)) })
        ExSetSwitch("音量均衡", state.loudnessBoost, onCheckedChange = { send(ExIntent.SetLoudnessBoost(it)) })
        ExSetSwitch("静音跳过", state.skipSilence, onCheckedChange = { send(ExIntent.SetSkipSilence(it)) })
        ExSetSwitch("睡眠淡出", state.sleepFade, onCheckedChange = { send(ExIntent.SetSleepFade(it)) })
        ExSettingsChoice(
            label = "默认倍速",
            options = ExSpeedChoices(state.speed),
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
}

@Composable
private fun ExSubtitleCard(state: ExUiState, send: (ExIntent) -> Unit) {
    ExSetSection("字幕样式") {
        Spacer(Modifier.height(4.dp))
        ExReaderStyleControls(state = state, send = send)
        Spacer(Modifier.height(4.dp))
        ExSetSwitch("双语并排", state.bilingual, onCheckedChange = { send(ExIntent.SetBilingual(it)) })
        ExSetSwitch(
            "跟随播放自动滚动",
            state.readerAutoScroll,
            onCheckedChange = { send(ExIntent.ToggleReaderAutoScroll) },
        )
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun ExSkipAdsCard(state: ExUiState, send: (ExIntent) -> Unit) {
    ExSetSection("广告区间跳过") {
        ExSetSwitch("广告区间跳过", state.skipAds, onCheckedChange = { send(ExIntent.SetSkipAds(it)) })
        ExSettingsChoice(
            label = "跳过级别",
            options = SkipLevel.entries.map { it to it.label },
            selected = SkipLevel.fromKey(state.skipLevelKey),
            onSelect = { send(ExIntent.SetSkipLevel(it)) },
        )
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun ExModulesCard(state: ExUiState, send: (ExIntent) -> Unit) {
    ExSetSection {
        ExSetSwitch("文字稿与字幕", state.moduleTranscript, onCheckedChange = { send(ExIntent.SetModuleTranscript(it)) })
        ExSetSwitch("笔记与书签", state.moduleNotes, onCheckedChange = { send(ExIntent.SetModuleNotes(it)) })
        ExSetSwitch("发现与排行榜", state.moduleDiscover, onCheckedChange = { send(ExIntent.SetModuleDiscover(it)) })
        ExSetSwitch("视频播放", state.moduleVideo, onCheckedChange = { send(ExIntent.SetModuleVideo(it)) })
        ExSetSwitch("本地文件", state.moduleLocal, onCheckedChange = { send(ExIntent.SetModuleLocal(it)) })
        ExSetSwitch("收听统计", state.moduleStats, onCheckedChange = { send(ExIntent.SetModuleStats(it)) })
        ExSetSwitch("悬浮字幕", state.moduleFloat, onCheckedChange = { send(ExIntent.SetModuleFloat(it)) })
        ExSetSwitch("锁屏歌词", state.moduleAodLyrics, onCheckedChange = { send(ExIntent.SetModuleAodLyrics(it)) })
        ExSetSwitch("学习卡片", state.cardsEnabled, onCheckedChange = { send(ExIntent.SetPluginCards(it)) })
    }
}

/* ------------------------------------------------------------------ 通知与下载 */

@Composable
private fun ExRefreshSections(state: ExUiState, send: (ExIntent) -> Unit) {
    ExSetSection("自动刷新") {
        ExSettingsChoice(
            label = "定时刷新订阅",
            options = ExpressiveMapping.REFRESH_HOURS_OPTIONS,
            selected = state.refreshHours,
            onSelect = { send(ExIntent.SetRefreshHours(it)) },
        )
        ExActionRow(
            label = "立即刷新全部订阅",
            value = if (state.externalFeedCount > 0) "${state.externalFeedCount} 个外部源" else "未添加外部源",
            onClick = { send(ExIntent.RefreshFeedsNow) },
        )
    }
    Spacer(Modifier.height(20.dp))
    ExSetSection("收件箱与下载") {
        ExSetSwitch("新单集进收件箱", state.autoInbox, onCheckedChange = { send(ExIntent.SetAutoInbox(it)) })
        ExSetSwitch("只推我订阅的节目", state.inboxSubsOnly, onCheckedChange = { send(ExIntent.SetInboxSubsOnly(it)) })
        ExSetSwitch("新单集自动下载", state.autoDownloadLatest, onCheckedChange = { send(ExIntent.SetAutoDownloadLatest(it)) })
        ExSetSwitch("队列自动下载", state.queueAutoDownload, onCheckedChange = { send(ExIntent.SetQueueAutoDownload(it)) })
        ExSetSwitch("新单集通知", state.newEpisodeNotify, onCheckedChange = { send(ExIntent.SetNewEpisodeNotify(it)) })
        ExSetSwitch("听完自动删除下载", state.downloadAutoDelete, onCheckedChange = { send(ExIntent.SetDownloadAutoDelete(it)) })
        ExSetSwitch("只在充电时下载", state.downloadChargingOnly, onCheckedChange = { send(ExIntent.SetDownloadChargingOnly(it)) })
        ExSettingsChoice(
            label = "新单集保留",
            options = listOf(0 to "不删除", 3 to "最近 3 集", 5 to "最近 5 集", 10 to "最近 10 集", 20 to "最近 20 集"),
            selected = state.downloadKeepLatest,
            onSelect = { send(ExIntent.SetDownloadKeepLatest(it)) },
        )
        Spacer(Modifier.height(6.dp))
    }
}

/* ------------------------------------------------------------------ AI 与转写 */

@Composable
private fun ExAiModelCard(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val provider = AiProviders.byId(state.aiProvider)
    val label = state.aiProviderLabel.ifBlank { provider.label }
    val models = state.aiModels.ifEmpty { provider.models }
    val keyOptional = state.aiKeyOptional || provider.keyOptional
    val editableBase = state.aiEditableBaseUrl || provider.editableBaseUrl
    val customModel = state.aiCustomModel || provider.customModel
    ExSetSection("在线模型") {
        ExText(
            text = if (state.aiConfigured) "${state.aiKeyMask} · ${state.aiModel}" else "未配置在线模型",
            size = 13.sp,
            weight = FontWeight.SemiBold,
            color = if (state.aiConfigured) p.primary else p.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
        )
        ExSettingsChoice(
            label = "服务商",
            options = AiProviders.ALL.map { it.id to it.label },
            selected = state.aiProvider,
            onSelect = { send(ExIntent.SetAiProvider(it)) },
        )
        if (editableBase) {
            Column(Modifier.padding(bottom = 2.dp)) {
                ExText("接口地址", size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
                ExGlassInput(
                    value = state.aiBaseUrl,
                    placeholder = provider.defaultBaseUrl.ifBlank { "https://api.example.com/v1" },
                    contentDesc = "$label 接口地址",
                    keyboardType = KeyboardType.Uri,
                    onChange = { send(ExIntent.SetAiBaseUrl(it)) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .exSetSurface(RoundedCornerShape(50))
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (state.aiKeyInput.isEmpty()) {
                    ExText(
                        text = if (keyOptional) "API Key（可留空）" else "粘贴 $label API Key",
                        size = 13.5.sp,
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
                    textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(p.primary),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label API Key" },
                )
            }
            val canSave = state.aiKeyInput.isNotBlank() && !state.aiKeySaving
            Box(
                modifier = Modifier
                    .height(38.dp)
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
            ExActionRow(
                label = "清除密钥",
                value = "清除",
                onClick = { send(ExIntent.ClearAiKey) },
            )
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
            Column(Modifier.padding(bottom = 4.dp)) {
                ExText("模型名称", size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
                ExGlassInput(
                    value = state.aiModel,
                    placeholder = "输入模型名称",
                    contentDesc = "自定义模型名称",
                    onChange = { send(ExIntent.SetAiModelInput(it)) },
                )
            }
        }
        ExActionRow(
            label = "测试连接",
            value = if (state.aiTesting) "测试中…" else "测试",
            valueColor = if (state.aiTesting) p.onSurfaceFaint else p.onSurfaceVariant,
            onClick = { send(ExIntent.TestAiConnection) },
        )
        state.aiTestMessage?.let { msg ->
            ExText(
                text = msg,
                size = 12.5.sp,
                weight = FontWeight.Medium,
                color = if (msg.startsWith("连接成功")) p.primary else p.onSurfaceVariant,
                maxLines = 2,
                modifier = Modifier.padding(start = 2.dp, bottom = 10.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun ExAsrModelCard(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    ExSetSection("离线语音转写") {
        ExText(
            text = ExpressiveMapping.asrModelStatus(
                ready = state.asrModelReady,
                sizeLabel = state.asrModelSizeLabel,
                downloading = state.asrModelDownloading,
                stage = state.asrModelStage,
                fraction = state.asrModelFraction,
                error = state.asrModelError,
            ),
            size = 13.sp,
            weight = FontWeight.Medium,
            color = if (state.asrModelReady) p.primary else p.onSurfaceVariant,
            maxLines = 2,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
        )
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
}

@Composable
private fun ExLiveAsrCard(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    ExSetSection("实时字幕") {
        ExSetSwitch("实时识别", state.live.moduleOn, onCheckedChange = { send(ExIntent.SetModuleLiveAsr(it)) })
        Column(Modifier.padding(top = 8.dp, bottom = 12.dp)) {
            ExText("实时字幕提前量", size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
}

/* ------------------------------------------------------------------ 数据与备份 */

@Composable
private fun ExCacheCard(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    ExSetSection("缓存") {
        Row(
            modifier = Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText("文字稿 / 译文缓存", size = 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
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
            ExText("封面临时文件", size = 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            ExText(
                text = "${state.coverCacheFiles} 张 · ${formatCacheSize(state.coverCacheBytes)}",
                size = 12.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
            )
        }
        ExActionRow(
            label = "清空缓存",
            value = "清空",
            valueColor = p.onSurfaceFaint,
            onClick = { send(ExIntent.ClearAllCaches) },
        )
    }
}

@Composable
private fun ExDataCard(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    ExSetSection("数据管理") {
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
                maxLines = 3,
                modifier = Modifier.padding(top = 8.dp, bottom = 10.dp, start = 2.dp),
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
                        .exSetSurface(RoundedCornerShape(50))
                        .exClick(onClick = { send(ExIntent.CancelWipe) }, pressScale = 0.97f)
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText("取消", size = 13.sp, weight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun ExSyncCard(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    ExSetSection("备份与同步") {
        ExSetSwitch("自动备份", state.autoBackup, onCheckedChange = { send(ExIntent.SetAutoBackup(it)) })
        ExSetSwitch("跨设备同步", state.syncEnabled, onCheckedChange = { send(ExIntent.SetSyncEnabled(it)) })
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
        ExActionRow(
            label = "立即同步",
            value = when {
                state.syncBusy -> "同步中…"
                state.webDavConfigured -> "同步"
                else -> "—"
            },
            valueColor = if (canSync) p.onSurfaceVariant else p.onSurfaceFaint,
            onClick = { send(ExIntent.SyncNow) },
        )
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
            modifier = Modifier.padding(start = 2.dp, bottom = 12.dp),
        )
    }
}

/* ------------------------------------------------------------------ 订阅与网络 */

@Composable
private fun ExSubsSections(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    ExSetSection("订阅管理") {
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
    }
    Spacer(Modifier.height(20.dp))
    ExSetSection("外部 RSS 源") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .height(46.dp)
                .exSetSurface(RoundedCornerShape(50))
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
                    .height(38.dp)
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
        Spacer(Modifier.height(8.dp))
    }
    Spacer(Modifier.height(20.dp))
    ExSetSection("网络路由") {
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
                .height(46.dp)
                .exSetSurface(RoundedCornerShape(50))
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
                    .height(38.dp)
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
}

/* ------------------------------------------------------------------ 插件 */

@Composable
private fun ExPluginsSections(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val lxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) send(ExIntent.InstallLxScript(uri.toString()))
    }
    ExSetSection("内置功能") {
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
            label = "音乐",
            value = "打开",
            onClick = { send(ExIntent.OpenAudioSources) },
        )
    }
    Spacer(Modifier.height(20.dp))
    ExSetSection("外部插件") {
        ExActionRow(
            label = "导入洛雪脚本",
            value = "从文件",
            onClick = { lxPicker.launch(arrayOf("*/*")) },
        )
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
                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp, start = 2.dp),
            )
            state.installedPlugins.forEach { plugin ->
                ExSetSwitch(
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
                        modifier = Modifier.padding(start = 2.dp, bottom = 4.dp),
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
        Spacer(Modifier.height(6.dp))
    }
}

/* ------------------------------------------------------------------ 关于 */

@Composable
private fun ExAboutSections(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val update = state.appUpdate
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .exSetSurface(RoundedCornerShape(24.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        ExText("MyTranscript", size = 20.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        ExText(
            text = "版本 ${state.appVersion}",
            size = 13.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(20.dp))
    ExSetSection("更新") {
        ExActionRow(
            label = "检查更新",
            value = ExpressiveMapping.appUpdateStatus(update),
            valueColor = if (update.phase == ExUpdatePhase.Available ||
                update.phase == ExUpdatePhase.Downloading ||
                update.phase == ExUpdatePhase.ReadyToInstall
            ) {
                p.primary
            } else {
                p.onSurfaceVariant
            },
            onClick = { send(ExIntent.CheckAppUpdate) },
        )
        val showDetail = update.phase == ExUpdatePhase.Available ||
            update.phase == ExUpdatePhase.Downloading ||
            update.phase == ExUpdatePhase.ReadyToInstall ||
            (update.phase == ExUpdatePhase.Failed && update.version.isNotBlank())
        if (showDetail) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp, top = 2.dp, bottom = 6.dp),
            ) {
                ExText(
                    text = buildString {
                        append("新版本 ${update.version}")
                        if (update.sizeLabel.isNotBlank()) append(" · ${update.sizeLabel}")
                    },
                    size = 13.sp,
                    weight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                if (update.notes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    ExText(
                        text = update.notes,
                        size = 12.5.sp,
                        lineHeight = 19.sp,
                        color = p.onSurfaceVariant,
                        maxLines = 6,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
                if (update.phase == ExUpdatePhase.Downloading) {
                    Spacer(Modifier.height(6.dp))
                    val fraction by animateFloatAsState(
                        targetValue = update.progress.coerceIn(0f, 1f),
                        animationSpec = if (motionOn) tween(Motion.CONTROL, easing = Motion.Std) else snap(),
                        label = "exUpdateFraction",
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(p.surfaceHigh),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction)
                                .height(4.dp)
                                .background(p.primary),
                        )
                    }
                    if (update.progressLabel.isNotBlank()) {
                        ExText(
                            text = update.progressLabel,
                            size = 12.sp,
                            color = p.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                if (update.phase == ExUpdatePhase.Failed && update.error.isNotBlank()) {
                    ExText(
                        text = update.error,
                        size = 12.sp,
                        color = p.onSurfaceVariant,
                        maxLines = 2,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (update.phase) {
                        ExUpdatePhase.Available -> ExPrimaryPillButton("下载更新") { send(ExIntent.DownloadAppUpdate) }
                        ExUpdatePhase.Downloading -> ExPillButton("取消下载") { send(ExIntent.CancelAppUpdateDownload) }
                        ExUpdatePhase.ReadyToInstall -> ExPrimaryPillButton("安装更新") { send(ExIntent.InstallAppUpdate) }
                        ExUpdatePhase.Failed -> ExPrimaryPillButton("重试下载") { send(ExIntent.DownloadAppUpdate) }
                        else -> Unit
                    }
                }
            }
        }
        ExSetSwitch(
            label = "自动检查更新",
            checked = update.autoCheck,
            onCheckedChange = { send(ExIntent.SetAppUpdateAutoCheck(it)) },
        )
    }
    Spacer(Modifier.height(20.dp))
    ExSetSection("更多") {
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

/** 无障碍：全局字体缩放滑杆（80%–160%，10% 步进，对应 0.8–1.6 系数）。 */
@Composable
private fun ExFontScaleControl(
    scale: Float,
    onScaleChange: (Float) -> Unit,
) {
    val p = exPalette()
    val percent = (ExpressivePrefs.clampFontScale(scale) * 100f).roundToInt()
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
            ExText("界面字号", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            ExText("$percent%", size = 14.sp, weight = FontWeight.SemiBold, color = p.primary)
        }
        ExSlider(
            value = percent.toFloat(),
            onValueChange = { raw ->
                val snapped = (raw / 10f).roundToInt() * 10
                onScaleChange(snapped / 100f)
            },
            contentDescription = "界面字号",
            stateDescription = "$percent%",
            modifier = Modifier.fillMaxWidth(),
            valueRange = 80f..160f,
            steps = 7,
        )
    }
}

/** 液态玻璃外观滑杆的文字档位：清透 ↔ 标准 ↔ 着色（与 SimpMusic Clear / Tinted 同语义）。 */
private fun glassLookLabel(value: Int): String = when {
    value <= 20 -> "清透"
    value >= 80 -> "着色"
    else -> "标准"
}

/**
 * 液态玻璃外观：只在液态玻璃开启时出现。滑杆 0 清透 / 50 标准 / 100 着色，按 5% 步进、
 * 中线 ±5% 吸附（对齐 SimpMusic 的 Liquid glass look）；拖动时只更新本地草稿让样张跟手，
 * 抬手（或读屏 SetProgress）才派发落盘，避免整页重组；下方材质样张即时联动。
 */
@Composable
private fun ExGlassStrengthControl(
    strength: Int,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    val clamped = strength.coerceIn(0, 100)
    var draft by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(clamped) { draft = null }
    val shown = (draft ?: clamped).coerceIn(0, 100)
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
            ExText("液态玻璃外观", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            ExText(glassLookLabel(shown), size = 14.sp, weight = FontWeight.SemiBold, color = p.primary)
        }
        ExSlider(
            value = shown.toFloat(),
            onValueChange = { draft = ExpressiveMapping.snapGlassStrength(it) },
            onValueChangeFinished = {
                draft?.let { send(ExIntent.SetGlassStrength(it)) }
            },
            contentDescription = "液态玻璃外观",
            stateDescription = "$shown%",
            modifier = Modifier.fillMaxWidth(),
            valueRange = 0f..100f,
            steps = 19,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText("清透", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint, modifier = Modifier.weight(1f))
            // 中点「标准」可点：一键回到 50%，和滑杆刻度、右上角读数一一对应。
            ExText(
                text = "标准",
                size = 12.sp,
                weight = if (shown == 50) FontWeight.SemiBold else FontWeight.Medium,
                color = if (shown == 50) p.primary else p.onSurfaceFaint,
                modifier = Modifier
                    .exClick(onClick = { send(ExIntent.SetGlassStrength(50)) }, pressScale = 0.94f, highlight = 0.05f)
                    .semantics { contentDescription = "恢复标准液态玻璃（50%）" }
                    .padding(horizontal = 10.dp, vertical = 2.dp),
            )
            ExText("着色", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        }
        Spacer(Modifier.height(6.dp))
        ExGlassSample(strength = shown)
    }
}

/** 材质样张：彩色底板中央放一枚 Aa 玻璃圆片，直接反馈当前外观；与底栏/迷你条共用真实 backdrop 路径。 */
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
                .semantics(mergeDescendants = true) { contentDescription = "液态玻璃外观预览" },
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
            .exSetSurface(RoundedCornerShape(50))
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
            .exSetSurface(RoundedCornerShape(50))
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

/** 倍速常用档：只摆常用档位，当前值不在其中时补进列表，避免 26 个 0.5–3.0 档位铺成五行。 */
private fun ExSpeedChoices(current: Float): List<Pair<Float, String>> {
    val presets = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
    val all = (presets + current).distinct().sorted()
    return all.map { it to (it.toString().removeSuffix(".0") + "×") }
}

/** 设置项 · 横向单选芯片组：标题 + 一行可横滑的 ExChip（倍速 / 睡眠 / 快退快进 / 定时刷新共用）。 */
@Composable
private fun <T> ExSettingsChoice(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val p = exPalette()
    Column(Modifier.padding(top = 8.dp, bottom = 8.dp)) {
        ExText(label, size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().exHScrollFade(trailing = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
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
            .clip(RoundedCornerShape(14.dp))
            .exClick(onClick = onClick, pressScale = 0.98f, highlight = 0.04f)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(label, size = 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        ExText(
            text = value,
            size = 12.5.sp,
            weight = FontWeight.Medium,
            color = valueColor,
            textAlign = TextAlign.End,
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
                            ExSheet.RadioCountry -> RadioFilterSheetBody(state, send, country = true)
                            ExSheet.RadioLanguage -> RadioFilterSheetBody(state, send, country = false)
                            ExSheet.CalendarShows -> CalendarShowsSheetBody(state, send)
                            ExSheet.HomeModules -> HomeModulesSheetBody(state, send)
                            ExSheet.Dock -> DockSheetBody(state, send)
                            ExSheet.VocabReview -> VocabReviewSheetBody(state, send)
                            ExSheet.ReaderMore -> ReaderMoreSheetBody(state, send)
                            ExSheet.ReaderExport -> ReaderExportSheetBody(state, send)
                            ExSheet.ReaderAsk -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAsk)
                            ExSheet.ReaderAd -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAd)
                            ExSheet.ReaderAsr -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAsr)
                            ExSheet.MusicAccount -> MusicAccountSheetBody(state, send)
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
                                    ExSheet.RadioCountry -> RadioFilterSheetBody(state, send, country = true)
                                    ExSheet.RadioLanguage -> RadioFilterSheetBody(state, send, country = false)
                                    ExSheet.CalendarShows -> CalendarShowsSheetBody(state, send)
                                    ExSheet.HomeModules -> HomeModulesSheetBody(state, send)
                                    ExSheet.Dock -> DockSheetBody(state, send)
                            ExSheet.VocabReview -> VocabReviewSheetBody(state, send)
                                    ExSheet.ReaderMore -> ReaderMoreSheetBody(state, send)
                                    ExSheet.ReaderExport -> ReaderExportSheetBody(state, send)
                                    ExSheet.ReaderAsk -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAsk)
                                    ExSheet.ReaderAd -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAd)
                                    ExSheet.ReaderAsr -> ReaderPanelSheetBody(state, send, ExSheet.ReaderAsr)
                                    ExSheet.MusicAccount -> MusicAccountSheetBody(state, send)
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
