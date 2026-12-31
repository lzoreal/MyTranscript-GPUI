package com.myt.cover.theme.expressive

import com.myt.cover.data.DockItem
import com.myt.cover.data.DockLayoutRules
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.myt.cover.theme.schema.ThemeMode
import com.myt.cover.theme.schema.ThemeResolveResult
import com.myt.cover.theme.schema.ThemeSchema
import com.myt.cover.theme.store.ThemeStore
import com.myt.cover.theme.store.ThemeStyleSlot
import com.myt.cover.ui.LocalMotionEnabled
import com.myt.cover.ui.Motion
import com.myt.cover.ui.motion.Matter
import com.myt.cover.ui.motion.typed

/** 在线榜单封面的异步加载来源（宿主用 `vm.chartArtwork` 实现；演示页与测试用默认实现 → 落字母封面）。 */
fun interface ArtworkSource {
    suspend fun load(url: String): ImageBitmap?
}

/**
 * 主题包不直接碰 ViewModel，图片解码能力经这个组合局部传入。
 */
val LocalExpressiveArtwork = staticCompositionLocalOf<ArtworkSource> { ArtworkSource { null } }

/**
 * 表现力主题根节点：[state] 唯一数据源，[send] 唯一出口。
 *
 * 迁移三步：
 * 1. 用 `AppViewModel` 的字段构造 [ExUiState]（见仓库里的 `ExpressiveVmAdapter`，本包不依赖 ViewModel）；
 * 2. `send` 的一个 `when` 把 [ExIntent] 映射回既有 ViewModel 方法（`togglePlay` / `seek` / `setTheme` …）；
 * 3. 把根路由里某一个 `Screen` 分支替换成 [ExpressiveApp]，`LocalCoverLoader` / `LocalGlassQuality`
 *    沿用 App 根已有的提供者，即可整屏切换；删掉本包即可完整回退。
 */
@Composable
fun ExpressiveApp(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
    bassSource: BassSource? = null,
    /** 视频页的真实视频画面（media3 Player，由宿主注入；为空时舞台只保留黑底与叠加控件）。 */
    videoPlayer: androidx.media3.common.Player? = null,
    /** 查词卡「用 Gemini 释义」的真实 AI 调用（由宿主注入；缺省时给出不可用错误）。 */
    defineWord: suspend (ExWord) -> Result<String> = { Result.failure(IllegalStateException("AI 释义未接入")) },
    /** 打开查词卡时的自动查词（宿主注入 AI 优先、词典兜底；缺省关闭，便于测试手动路径）。 */
    autoDefineWord: (suspend (ExWord) -> Result<String>)? = null,
) {
    val dark = state.dark
    // 无障碍：高对比、E-Ink 与全局字体缩放（本机外观偏好，持久化在 ExpressivePrefs）。
    val look = ExpressivePrefs.look
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity.density, baseDensity.fontScale, look.fontScale) {
        if (look.fontScale == 1f) {
            baseDensity
        } else {
            Density(baseDensity.density, baseDensity.fontScale * look.fontScale)
        }
    }
    // 封面动态取色只在沉浸播放相关页生效（播放 / 文字稿 / 视频 / 学习卡片）；
    // 首页、发现、设置等浏览页固定用基准色，避免后台在播的某个节目把整应用染成粉/蓝。
    val seedShow = state.nowPlaying?.show.takeIf {
        state.view == ExView.Player || state.view == ExView.Transcript ||
            state.view == ExView.Video || state.view == ExView.Cards
    }
    // 电台占用播放器时没有单集封面（nowPlaying 为空）：固定回落到品牌暖赭色相，
    // 不拿 episodes.firstOrNull 的种子封面色顶替，避免整个应用在电台/单集之间整屏变蓝或变色。
    val hasCoverSeed = seedShow != null && seedShow.c1 != 0L && seedShow.c2 != 0L
    // 激活自定义主题时，主题颜色令牌优先于封面动态取色；解析失败回退内置表现力配色。
    // 节目详情页优先使用节目绑定主题；支持混搭与亮暗定时/每日随机（每 30 秒复检时间）。
    val ctx = LocalContext.current
    remember(ctx) { RemoteGalleryStore.ensureLoaded(ctx.applicationContext) }
    val remotePlayerStyle = RemoteGalleryStore.state.playerPreset
    val remoteLyricStyle = RemoteGalleryStore.state.lyricPreset
    val storeState = ThemeStore.state
    var scheduleTick by remember { mutableStateOf(0) }
    LaunchedEffect(storeState.schedule) {
        if (storeState.schedule != null) {
            while (true) {
                kotlinx.coroutines.delay(30_000L)
                scheduleTick += 1
            }
        }
    }
    val runtimeTheme = remember(
        storeState,
        scheduleTick,
        state.showDetail?.id,
        state.activeCustomThemeJson,
        state.activeCustomThemeId,
        state.activeCustomThemeAssetsDir,
    ) {
        val effective = runCatching { ThemeStore.effectiveTheme(state.showDetail?.id) }.getOrNull()
        if (effective != null) {
            val assets = if (effective.assetsId == state.activeCustomThemeId && !state.activeCustomThemeAssetsDir.isNullOrBlank()) {
                state.activeCustomThemeAssetsDir
            } else {
                runCatching { ThemeStore.assetDir(ctx, effective.assetsId).absolutePath }.getOrNull()
                    ?: state.activeCustomThemeAssetsDir
            }
            Triple(effective.themeJson, effective.id, assets)
        } else {
            Triple(state.activeCustomThemeJson, state.activeCustomThemeId, state.activeCustomThemeAssetsDir)
        }
    }
    val scheduledDark = remember(storeState.schedule, scheduleTick) {
        if (storeState.schedule != null) runCatching { ThemeStore.scheduleDark() }.getOrNull() else null
    }
    val useDark = scheduledDark ?: dark
    val themeMode = if (useDark) ThemeMode.Dark else ThemeMode.Light
    val customTheme = remember(runtimeTheme.first, themeMode) {
        runtimeTheme.first?.let { json ->
            (ThemeSchema.resolve(json, themeMode) as? ThemeResolveResult.Ok)?.theme
        }
    }
    // 独立样式槽位：从主题库另一套主题取 `player_style` / `lyric_style` 与它自己的资源，
    // 颜色、页面骨架与全局字体仍由当前基础主题决定。
    val playerSlot = remember(storeState.themes, storeState.playerStyleId) {
        ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Player)
    }
    val lyricSlot = remember(storeState.themes, storeState.lyricStyleId) {
        ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Lyric)
    }
    val playerProvider = remember(playerSlot?.id, playerSlot?.themeJson, themeMode) {
        playerSlot?.themeJson?.let { json ->
            (ThemeSchema.resolve(json, themeMode) as? ThemeResolveResult.Ok)?.theme
        }
    }
    val lyricProvider = remember(lyricSlot?.id, lyricSlot?.themeJson, themeMode) {
        lyricSlot?.themeJson?.let { json ->
            (ThemeSchema.resolve(json, themeMode) as? ThemeResolveResult.Ok)?.theme
        }
    }
    val playerTheme = remember(customTheme, playerProvider) {
        overlayExPlayerTheme(customTheme, playerProvider)
    }
    val lyricTheme = remember(customTheme, lyricProvider) {
        overlayExLyricTheme(customTheme, lyricProvider)
    }
    val playerSlotApplied = playerProvider?.playerStyle != null && playerSlot != null
    val lyricSlotApplied = lyricProvider?.lyricStyle != null && lyricSlot != null
    val playerAssetsDir = remember(runtimeTheme.third, playerSlotApplied, playerSlot?.assetsId) {
        if (playerSlotApplied) {
            runCatching { ThemeStore.assetDir(ctx, playerSlot!!.assetsId).absolutePath }.getOrNull() ?: runtimeTheme.third
        } else {
            runtimeTheme.third
        }
    }
    val lyricAssetsDir = remember(runtimeTheme.third, lyricSlotApplied, lyricSlot?.assetsId) {
        if (lyricSlotApplied) {
            runCatching { ThemeStore.assetDir(ctx, lyricSlot!!.assetsId).absolutePath }.getOrNull() ?: runtimeTheme.third
        } else {
            runtimeTheme.third
        }
    }
    // 声明式播放器皮肤：内置分层场景或主题包 assets/skin/scene.json。
    val playerSkinSlotDir = remember(playerSlotApplied, playerSlot?.assetsId) {
        if (playerSlotApplied && playerSlot != null) {
            runCatching { ThemeStore.assetDir(ctx, playerSlot.assetsId).absolutePath }.getOrNull()
        } else null
    }
    val playerSkin = remember(
        ctx,
        look.playerSkin,
        runtimeTheme.first,
        runtimeTheme.second,
        runtimeTheme.third,
        playerSlotApplied,
        playerSlot?.id,
        playerSlot?.themeJson,
        playerSkinSlotDir,
        storeState.themes,
        state.activeCustomThemeJson,
        state.activeCustomThemeId,
    ) {
        runCatching {
            PlayerSkinCatalog.resolveActive(
                context = ctx,
                selection = look.playerSkin,
                runtimeThemeId = runtimeTheme.second,
                runtimeThemeJson = runtimeTheme.first,
                runtimeAssetsDir = runtimeTheme.third,
                slotThemeId = if (playerSlotApplied) playerSlot?.id else null,
                slotThemeJson = if (playerSlotApplied) playerSlot?.themeJson else null,
                slotAssetsDir = playerSkinSlotDir,
                storedThemes = storeState.themes,
            )
        }.getOrNull()
    }
    val palette = remember(
        customTheme,
        playerTheme,
        seedShow?.c1,
        seedShow?.c2,
        useDark,
        state.dynamicColor,
        hasCoverSeed,
        state.view,
        look.highContrast,
        look.eink,
    ) {
        val coverPalette = playerTheme?.playerStyle?.palette == "cover" &&
            hasCoverSeed && !look.highContrast && !look.eink
        val base = when {
            customTheme != null && coverPalette -> ExpressivePalettes.from(seedShow.c1, seedShow.c2, useDark, true)
            customTheme != null -> ExpressiveThemePalettes.fromTheme(customTheme)
            hasCoverSeed -> ExpressivePalettes.from(seedShow.c1, seedShow.c2, useDark, state.dynamicColor)
            else -> ExpressivePalettes.from(0L, 0L, useDark, dynamic = false)
        }
        ExpressiveA11y.apply(base, look.highContrast, look.eink)
    }
    val effectiveGlass = state.glass && !look.eink
    val chrome = remember(palette, effectiveGlass, state.glassStrength, look.eink) {
        ExpressiveChrome(palette, effectiveGlass, if (look.eink) 0 else state.glassStrength)
    }
    val fontFamily = rememberExFontFamily(customTheme, runtimeTheme.third)
    val themeHasDecoration = customTheme?.hasSurfaceDecoration() == true && !look.eink
    // 迷你播放条上滑进入播放页：跟手展开的覆盖层用播放页同源配色（封面动态取色 / 自定义主题），
    // 到 p=1 时与真实播放页同色，接管那帧不会闪色。
    val pull = rememberExPlayerPullState()
    val pullSeedShow = state.nowPlaying?.show
    val pullPalette = remember(
        customTheme,
        playerTheme,
        pullSeedShow?.c1,
        pullSeedShow?.c2,
        useDark,
        state.dynamicColor,
        look.highContrast,
        look.eink,
    ) {
        val seedOk = pullSeedShow != null && pullSeedShow.c1 != 0L && pullSeedShow.c2 != 0L
        val coverPalette = playerTheme?.playerStyle?.palette == "cover" &&
            seedOk && !look.highContrast && !look.eink
        val base = when {
            customTheme != null && coverPalette -> ExpressivePalettes.from(pullSeedShow!!.c1, pullSeedShow.c2, useDark, true)
            customTheme != null -> ExpressiveThemePalettes.fromTheme(customTheme)
            seedOk -> ExpressivePalettes.from(pullSeedShow!!.c1, pullSeedShow.c2, useDark, state.dynamicColor)
            else -> ExpressivePalettes.from(0L, 0L, useDark, dynamic = false)
        }
        ExpressiveA11y.apply(base, look.highContrast, look.eink)
    }
    val pullChrome = remember(pullPalette, effectiveGlass, state.glassStrength, look.eink) {
        ExpressiveChrome(pullPalette, effectiveGlass, if (look.eink) 0 else state.glassStrength)
    }
    LaunchedEffect(state.view) {
        when {
            // 真实播放页已接管：先让它无转场落一帧，再收起覆盖层，避免重播一次整页上滑。
            pull.handoff && state.view.isPlayerSheetView() -> {
                withFrameNanos { }
                pull.completeHandoff()
            }
            // 拖拽途中页面被外部切走：直接收起。
            pull.active || pull.handoff -> pull.cancel()
        }
    }
    // 收纳锚点：Dock 图标位置，浮层与底栏长按菜单从对应图标长出/收回。
    val tuckAnchors = remember { ExTuckAnchors() }
    // 底栏清透玻璃的采样源：把页面内容录成一层带空闲闸门的快照（滚动/动画期间沿用上一张快照，
    // 不逐帧重录整页），只供底部 chrome（底栏 / 迷你条 / 搜索钮）采样；设置页与播放页不显示 chrome，
    // 关闭液态玻璃或系统不支持时完全不录制，退回半透明表面。
    val tabBackdrop = rememberExBackdropSource()
    val recordTabBackdrop = state.view != ExView.Settings && !state.view.isPlayerSheetView() &&
        effectiveGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // 低音包络只在文字稿视图需要：播放中跟真实音频（或合成包络）；关闭界面动效或未开拟物动效时固定 0.5。
    val matterOn = state.motion && state.matter && !look.eink
    val bassActive = state.view == ExView.Transcript && state.isPlaying && matterOn
    val bass = rememberBassLevel(active = bassActive, still = !matterOn, source = bassSource)

    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        LocalExpressiveChrome provides chrome,
        LocalExpressiveMotion provides state.motion,
        LocalExpressiveMatter provides matterOn,
        LocalMotionEnabled provides state.motion,
        LocalExTuckAnchors provides tuckAnchors,
        LocalExPlayerPull provides pull,
        LocalExTheme provides customTheme,
        LocalExThemeAssetsDir provides runtimeTheme.third,
        LocalExPlayerTheme provides playerTheme,
        LocalExLyricTheme provides lyricTheme,
        LocalExRemotePlayerStyle provides remotePlayerStyle,
        LocalExRemoteLyricStyle provides remoteLyricStyle,
        LocalExPlayerAssetsDir provides playerAssetsDir,
        LocalExLyricAssetsDir provides lyricAssetsDir,
        LocalExPlayerSkin provides playerSkin,
        LocalExFontFamily provides fontFamily,
    ) {
        Box(modifier.fillMaxSize().background(palette.surface)) {
            if (customTheme != null && !look.eink) {
                ExThemeBackdrop(Modifier.matchParentSize())
                ExThemeEffects(Modifier.matchParentSize())
            }
            val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            // 页面转场：播放页等沉浸页由底部整页上滑，封面随 sheet 一起进场；
            // 不使用跨页共享封面覆盖层，避免整页上滑时覆盖层提前停在落位造成收尾融合。
            // 一级页左右滑动与底栏共用同一份可见页签顺序（含用户隐藏 / 模块可用性）。
            val dockTabs = exDockVisibleItems(state)
            val pagerOrder = dockTabs.map { it.exDockView() }
            val pagerIndex = pagerOrder.indexOf(state.view)
            Box(
                Modifier
                    .fillMaxSize()
                    .testTag("ex-pager")
                    .then(
                        if (pagerIndex >= 0) {
                            Modifier.pointerInput(pagerIndex, pagerOrder) {
                                // 一级页左右滑动切页：与底栏当前顺序一致（含音乐页，跳过已隐藏页签）。
                                // 横向滚动列表/书架的已消费事件会先取消本手势，互不抢交互。
                                val threshold = 72.dp.toPx()
                                var total = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { total = 0f },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        total += dragAmount
                                    },
                                    onDragEnd = {
                                        val step = when {
                                            total <= -threshold -> 1
                                            total >= threshold -> -1
                                            else -> 0
                                        }
                                        if (step != 0) {
                                            val target = pagerOrder.getOrNull(pagerIndex + step)
                                            if (target != null) {
                                                when (target) {
                                                    ExView.Home -> send(ExIntent.OpenHome)
                                                    ExView.Radio -> send(ExIntent.OpenRadio)
                                                    ExView.Discover -> send(ExIntent.OpenDiscover)
                                                    ExView.Music -> send(ExIntent.OpenMusic)
                                                    else -> Unit
                                                }
                                            }
                                        }
                                        total = 0f
                                    },
                                    onDragCancel = { total = 0f },
                                )
                            }
                        } else {
                            Modifier
                        }
                    ),
            ) {
                // 页面层单独录制带闸门的快照（不含底栏，避免同层录制 + 采样自引用）；只有底部 chrome 能拿到它。
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .exBackdropSource(tabBackdrop, recordTabBackdrop),
                ) {
                    AnimatedContent(
                        targetState = state.view,
                        transitionSpec = {
                            // 上滑迷你条跟手展开到全屏后，真实播放页直接接管，不再重播整页上滑。
                            if (pull.skipNextSheetEnter && targetState.isPlayerSheetView() && !initialState.isPlayerSheetView()) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                exViewContentTransform(initialState, targetState, state.motion, dockTabs)
                            }
                        },
                        label = "exView",
                    ) { view ->
                        // 这里的接收者 AnimatedContentScope 就是当前页面的 AnimatedVisibilityScope。
                        // 整页切页时新旧两页同时在场：非 sheet 页自身只有透明氛围底 + 内容，必须各自垫一层
                        // 主题 surface 实底，滑入的新页才能整幅盖住旧页（否则旧页文字会从新页空隙里透出来）；
                        // sheet 页自带 surface 实底与顶部圆角，不再包背景，保留圆角露出下层的效果。
                        val pageScope = this
                        val sheet = view.isPlayerSheetView()
                        val pageModifier = if (sheet || themeHasDecoration) {
                            Modifier.fillMaxSize()
                        } else {
                            Modifier.fillMaxSize().background(exPalette().surface)
                        }
                        Box(pageModifier) {
                            CompositionLocalProvider(LocalExTransitionScope provides pageScope) {
                                when (view) {
                    ExView.Home -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExHomeView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Me -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExMeView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Inbox -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExInboxView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.History -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExHistoryView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Stats -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExStatsView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Radio -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExRadioView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Notes -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExNotesView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Favorites -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExFavoritesView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Downloads -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExDownloadsView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Discover -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExDiscoverView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.YearEnd -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExYearEndView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.AllShows -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExAllShowsView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Library -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExLibraryView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Calendar -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExCalendarView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.ShowDetail -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExShowView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.EpisodeDetail -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExEpisodeView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.LocalFiles -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExLocalFilesView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Search -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExSearchView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.Settings -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        ExSettingsView(state = state, send = send, contentPadding = pad)
                    }
                    ExView.AudioSources -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        val mh = state.extras.musicHome
                        if (state.extras.musicHomeAvailable && mh != null) {
                            ExMusicHomeView(controller = mh, send = send, contentPadding = pad)
                        } else {
                            ExAudioSourcesView(state = state, send = send, contentPadding = pad)
                        }
                    }
                    ExView.Music -> ExTabScaffold(state, send, statusTop, navBottom) { pad ->
                        val mh = state.extras.musicHome
                        if (state.extras.musicHomeAvailable && mh != null) {
                            ExMusicHomeView(controller = mh, send = send, contentPadding = pad, showBack = false)
                        } else {
                            ExAudioSourcesView(state = state, send = send, contentPadding = pad)
                        }
                    }
                    ExView.Player -> ExPlayerSheet(onDismiss = { send(ExIntent.Back) }) {
                        if (state.radioPlayer != null) {
                            ExRadioPlayerView(
                                state = state,
                                send = send,
                                contentPadding = PaddingValues(top = statusTop, bottom = navBottom + 8.dp),
                            )
                        } else {
                            ExPlayerView(
                                state = state,
                                send = send,
                                contentPadding = PaddingValues(top = statusTop, bottom = navBottom + 8.dp),
                            )
                        }
                    }
                    ExView.Transcript -> ExPlayerSheet(onDismiss = { send(ExIntent.Back) }) {
                        ExTranscriptView(state = state, send = send, bass = bass)
                    }
                    ExView.Video -> ExPlayerSheet(onDismiss = { send(ExIntent.Back) }) {
                        ExVideoView(
                            state = state,
                            send = send,
                            contentPadding = PaddingValues(top = statusTop, bottom = navBottom + 8.dp),
                            videoPlayer = videoPlayer,
                        )
                    }
                    ExView.Cards -> ExPlayerSheet(onDismiss = { send(ExIntent.Back) }) {
                        ExCardsView(
                            state = state,
                            send = send,
                            contentPadding = PaddingValues(top = statusTop, bottom = navBottom + 8.dp),
                        )
                    }
                }
                            }
                        }
                    }
                }
                    // 底栏与迷你播放条挂在页面转场之外：切页时只有页面内容滑动，底栏保持锚定、
                    // 指示器在同一枚胶囊里滑到新格，不再随整页出场/进场出现两条底栏交叠。
                    if (!state.view.isPlayerSheetView() && state.view != ExView.Settings) {
                        CompositionLocalProvider(
                            LocalExBackdrop provides if (recordTabBackdrop) tabBackdrop else null,
                        ) {
                            ExBottomChrome(state = state, send = send, navBottom = navBottom)
                        }
                    }
                    ExSheetHost(state, send, defineWord = defineWord, autoDefineWord = autoDefineWord)
                    if (state.view == ExView.LocalFiles) ExLocalFilesSheet(state, send)
                    if (state.view == ExView.Discover) ExChartSheet(state, send)
                    if (state.view == ExView.YearEnd || state.view == ExView.Discover || state.yearPreview != null) {
                        ExYearEndShowSheet(state = state, send = send, navBottom = navBottom)
                    }
                    // 迷你播放条上滑跟手展开的播放页预览：挂在最上层，盖住底栏与迷你条。
                    ExPlayerPullOverlay(
                        state = state,
                        send = send,
                        pull = pull,
                        statusTop = statusTop,
                        navBottom = navBottom,
                        previewChrome = pullChrome,
                    )
                }
            // 自绘 Toast 挂在根层最上方，盖住底栏与各 Sheet；底部让开迷你播放条/控件区。
            ExToastHost(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .zIndex(60f),
                bottomPadding = navBottom + if (state.view.isPlayerSheetView() || state.view == ExView.Settings) 24.dp else 146.dp,
            )
        }
    }
}

private fun ExView.isPlayerSheetView(): Boolean = when (this) {
    ExView.Player, ExView.Transcript, ExView.Video, ExView.Cards -> true
    else -> false
}

/**
 * 整页层级：0 = 底栏一级页（首页 / 电台 / 发现），数字越大越深。
 * 仅用于决定整页切换的方向——进入更深层是「推入」（新页从右盖上来），回到浅层是「退回」（目标页从左推回）。
 * 不进底栏的「我的 / 搜索」是 1；从「我的」或发现页二级入口进去的列表页是 2；节目详情 3；单集详情 4。
 */
private fun exPageLevel(view: ExView): Int = when (view) {
    ExView.Home, ExView.Radio, ExView.Discover, ExView.Music -> 0
    ExView.Me, ExView.Search -> 1
    ExView.Inbox, ExView.History, ExView.Stats, ExView.Notes, ExView.Favorites, ExView.Downloads,
    ExView.YearEnd, ExView.AllShows, ExView.Library, ExView.Calendar, ExView.LocalFiles, ExView.Settings,
    ExView.AudioSources -> 2
    ExView.ShowDetail -> 3
    ExView.EpisodeDetail -> 4
    else -> 1
}

/** 底栏一级页在当前可见页签顺序里的下标（决定 tab 互切时的横滑方向）；非底栏页或已隐藏页签返回 -1。 */
private fun exDockTabIndex(view: ExView, dockTabs: List<DockItem>): Int {
    val item = exDockItemOf(view) ?: return -1
    return dockTabs.indexOf(item)
}

/**
 * 根页面转场：播放页 / 字幕 / 视频 / 学习卡片都是底部上滑的圆角 sheet：
 * 进入时 sheet 在上层不透明上滑盖住底层页，返回时 sheet 在下滑期间保持在目标页之上；
 * 其余页面按层级整页横向位移（新页盖旧页，两页全程不透明，避免中段双半透明发灰）；
 * 关闭「界面动效」时全部直接切换。
 */
internal fun exViewContentTransform(
    initial: ExView,
    target: ExView,
    motionOn: Boolean,
    dockTabs: List<DockItem> = DockLayoutRules.DEFAULT_ORDER,
): ContentTransform {
    fun sheetDepth(view: ExView): Int = when (view) {
        ExView.Player -> 0
        ExView.Transcript, ExView.Video, ExView.Cards -> 1
        else -> -1
    }
    val fromDepth = sheetDepth(initial)
    val toDepth = sheetDepth(target)
    val fromLevel = exPageLevel(initial)
    val toLevel = exPageLevel(target)
    val fromTab = exDockTabIndex(initial, dockTabs)
    val toTab = exDockTabIndex(target, dockTabs)
    return when {
        !motionOn -> EnterTransition.None togetherWith ExitTransition.None
        // 进入 sheet：目标 sheet 在上层；底层页用 alpha 维持 1 的 tween 撑到 sheet 完全盖住屏幕，
        // 不能用 ExitTransition.None（底层页会立刻移除，上滑期间露出 root surface 空白 / 闪白底）。
        toDepth >= 0 && (fromDepth < 0 || toDepth >= fromDepth) -> (
            slideInVertically(
                animationSpec = Matter.Enter.typed(),
                initialOffsetY = { it },
            ) togetherWith fadeOut(
                // Fade 的目标值与初值相等会被 Transition 直接判为已完成、底层页立即移除；
                // 留 0.1% 差额让 tween 真实跑满，底层页保持不透明直到 sheet 盖满屏幕。
                animationSpec = tween(durationMillis = Motion.SLOW, easing = Motion.Linear),
                targetAlpha = 0.999f,
            )
        ).apply { targetContentZIndex = 1f }
        // 退出 sheet：目标页在下层立即就位，退场 sheet 在上层按 EXIT + Accel 下滑露出目标页。
        // targetContentZIndex < 0 防止目标页以 EnterTransition.None 立即盖住退场 sheet（表现为 1 帧瞬灭）。
        fromDepth >= 0 && (toDepth < 0 || fromDepth > toDepth) -> (
            EnterTransition.None togetherWith slideOutVertically(
                animationSpec = tween(durationMillis = Motion.EXIT, easing = Motion.Accel),
                targetOffsetY = { it },
            )
        ).apply { targetContentZIndex = -1f }
        // 底栏三个一级页互切：轻横移视差（旧页只让出 1/5 屏），底栏本身固定在转场外。
        fromTab >= 0 && toTab >= 0 && fromTab != toTab -> {
            val dir = if (toTab > fromTab) 1 else -1
            tabSlideIn(dir) togetherWith tabSlideExit(dir)
        }
        // 前进到更深的层级 / 同级兄弟页：新页从右侧整幅推入盖住旧页，旧页向左让 1/4 屏。
        toLevel >= fromLevel -> pageSlideIn(1) togetherWith pageSlideExit(1)
        // 返回：目标页从左侧整幅推回，当前页向右让 1/4 屏，方向与进入严格镜像。
        else -> pageSlideIn(-1) togetherWith pageSlideExit(-1)
    }
}

/**
 * 底栏一级页互切：新页整幅横滑盖入，旧页只让出 1/5 屏做视差；比层级 push/pop 更轻，强调「平级换台」。
 * 底栏已经固定在页面转场之外，所以这里只移动页面内容。
 */
private fun tabSlideIn(dir: Int): EnterTransition = slideInHorizontally(
    animationSpec = tween(durationMillis = Motion.PAGE, easing = Motion.Decel),
    initialOffsetX = { dir * it },
)

private fun tabSlideExit(dir: Int): ExitTransition = slideOutHorizontally(
    animationSpec = tween(durationMillis = Motion.EXIT, easing = Motion.Accel),
    targetOffsetX = { -dir * it / 5 },
)

/** 层级 push/pop：新页整幅滑入（PAGE/Decel），旧页让出 1/4 屏（EXIT/Accel）做视差。 */
private fun pageSlideIn(dir: Int): EnterTransition = slideInHorizontally(
    animationSpec = tween(durationMillis = Motion.PAGE, easing = Motion.Decel),
    initialOffsetX = { dir * it },
)

private fun pageSlideExit(dir: Int): ExitTransition = slideOutHorizontally(
    animationSpec = tween(durationMillis = Motion.EXIT, easing = Motion.Accel),
    targetOffsetX = { -dir * it / 4 },
)

/**
 * 沉浸式页面（播放 / 字幕 / 视频 / 学习卡片）的底部上滑转场外壳：滑入时顶部 28dp 圆角随落位收平，滑出时重新起圆角；静止态全屏无圆角。
 * 进场圆角与整页上滑用同一条 Matter.Enter 弹簧，退场与整页下滑同用 EXIT + Accel；关闭界面动效时直接跳变。
 */
@Composable
private fun ExPlayerSheet(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val scope = LocalExTransitionScope.current
    val motionOn = LocalExpressiveMotion.current
    val drag = rememberExSheetDragState(onDismiss = onDismiss)
    val radius = if (scope == null) {
        0.dp
    } else {
        val r by scope.transition.animateFloat(
            transitionSpec = {
                when {
                    !motionOn -> snap()
                    targetState == EnterExitState.PostExit -> tween(Motion.EXIT, easing = Motion.Accel)
                    else -> Matter.Enter
                }
            },
            label = "exPlayerSheetCorner",
        ) { state -> if (state == EnterExitState.Visible) 0f else 28f }
        // 弹簧（ζ0.86）收尾会极轻过冲：0 以下会得到负圆角，RoundedCornerShape 直接抛 IllegalArgumentException，必须夹住。
        r.coerceIn(0f, 28f).dp
    }
    // 抓手向下拖时整页跟手位移（只在图层阶段读 offsetY，不触发整页重组），松手回弹或按阈值收起。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = drag.offsetY }
            .clip(RoundedCornerShape(topStart = radius, topEnd = radius))
            .background(exPalette().surface),
    ) {
        CompositionLocalProvider(LocalExPlayerSheetDrag provides drag) {
            content()
        }
    }
}

/** 一级画面外壳：封面氛围底 + 内容 + 悬浮迷你胶囊 + 底部导航。 */
@Composable
private fun ExTabScaffold(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    statusTop: androidx.compose.ui.unit.Dp,
    navBottom: androidx.compose.ui.unit.Dp,
    content: @Composable (PaddingValues) -> Unit,
) {
    val hasBar = state.nowPlaying != null || state.radioOnAir != null
    Box(Modifier.fillMaxSize()) {
        // 页内组件不再各自录整页 backdrop：一级页外壳只把「页面层」录成一份 LayerBackdrop 交给底部 chrome
        //（底栏 / 迷你条 / 搜索钮）做清透玻璃采样，chrome 自己不在录制层里，不存在同层录制 + 采样自引用。
        // 页内玻璃面仍退回高光 + 实底兜底，避免每张卡片都触发一次离屏采样。
        CompositionLocalProvider(LocalExBackdrop provides null) {
            ExAmbient(ExAmbientMode.Page, Modifier.matchParentSize())
            val chromeReserve = if (state.view == ExView.Settings) 12.dp else 64.dp + 8.dp + 12.dp + (if (hasBar) 64.dp + 10.dp else 0.dp)
            // 页面保持全高并滚到悬浮面板下方：面板外圈（底栏 / 迷你条 / 搜索钮之间的空隙）
            // 不能出现一块把内容硬裁掉的矩形留白；底部只通过列表 contentPadding 预留 chromeReserve，
            // 让内容在滚动时真正从清透玻璃后面经过、滚到底时最后一行仍能完整露在面板上方。
            Box(Modifier.fillMaxSize()) {
                content(PaddingValues(top = statusTop, bottom = navBottom + chromeReserve))
            }
        }
        // 状态栏安全区：滚动内容从顶栏下方穿过状态栏时由渐隐遮住。颜色取「surface 叠 10% glowA」——
// 与 ExAmbient(Page) 在页面最顶部的环境染色一致，避免用纯 surface 平铺形成一条与主题脱节的色带。
        val p = exPalette()
        val topTint = lerp(p.surface, p.glowA, 0.10f)
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(statusTop + 12.dp)
                .background(
                    Brush.verticalGradient(
                        0f to topTint,
                        0.72f to topTint,
                        1f to Color.Transparent,
                    )
                )
        )
    }
}

/**
 * 根层底部 chrome：固定悬浮的迷你播放条 + 底栏 + 长按菜单。
 * 挂在页面转场之外后，切页/返回只移动页面内容，底栏不跟着横滑；迷你条出现/收起也只做原地淡入上移。
 */
@Composable
private fun ExBottomChrome(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    navBottom: androidx.compose.ui.unit.Dp,
) {
    val motionOn = LocalExpressiveMotion.current
    val hasBar = state.nowPlaying != null || state.radioOnAir != null
    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnimatedVisibility(
                visible = hasBar,
                enter = if (motionOn) {
                    fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
                        slideInVertically(tween(Motion.CONTROL, easing = Motion.Decel)) { it / 3 }
                } else {
                    EnterTransition.None
                },
                exit = if (motionOn) {
                    fadeOut(tween(Motion.FAST, easing = Motion.Accel)) +
                        slideOutVertically(tween(Motion.FAST, easing = Motion.Accel)) { it / 3 }
                } else {
                    ExitTransition.None
                },
                label = "exMiniBar",
            ) {
                ExMiniBar(state = state, send = send)
            }
            ExDock(state = state, send = send)
        }
        // 底栏长按上下文菜单：画在底栏之上、Sheet 之下（Sheet 在根层，会盖住它）。
        ExDockMenuLayer(state = state, send = send, navBottom = navBottom)
    }
}