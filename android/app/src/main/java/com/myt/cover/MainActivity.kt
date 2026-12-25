@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.myt.cover

import androidx.compose.ui.graphics.layer.drawLayer

import androidx.compose.ui.draw.drawWithContent

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.myt.cover.model.Screen
import com.myt.cover.feature.ui.BackdropFrameGate
import com.myt.cover.feature.ui.BackdropMotionMode
import com.myt.cover.feature.ui.BackdropRefreshScheduler
import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.ui.GlassBackdropHost
import com.myt.cover.feature.ui.LocalBackdropPause
import com.myt.cover.feature.ui.LocalGlassBackdrop
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.LocalGlassSheetHost
import com.myt.cover.feature.ui.MotionBackdrop
import com.myt.cover.feature.ui.RefreshRateController
import com.myt.cover.feature.ui.shouldShowAppDock
import com.myt.cover.ui.motion.AmbientMotionHost
import com.myt.cover.ui.motion.DismissAxis
import com.myt.cover.ui.motion.DismissFollowBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.myt.cover.ui.AddFeedSheet
import com.myt.cover.ui.AppDock
import com.myt.cover.ui.BookmarksScreen
import com.myt.cover.ui.DiscoverScreen
import com.myt.cover.ui.FavoritesScreen
import com.myt.cover.ui.NotesScreen
import com.myt.cover.ui.DownloadsScreen
import com.myt.cover.ui.EmptyHint
import com.myt.cover.ui.EpisodeScreen
import com.myt.cover.ui.EpisodeShareSheet
import com.myt.cover.ui.ExcerptsScreen
import com.myt.cover.ui.HistoryScreen
import com.myt.cover.ui.InboxScreen
import com.myt.cover.ui.LocalCoverLoader
import com.myt.cover.feature.library.AndroidCoverLoader
import com.myt.cover.ui.LocalFilesScreen
import com.myt.cover.ui.ListeningScreen
import com.myt.cover.ui.LocalWallStyle
import com.myt.cover.ui.MeScreen
import com.myt.cover.ui.Motion
import com.myt.cover.ui.PlayerScreen
import com.myt.cover.ui.PluginCardsScreen
import com.myt.cover.ui.PrimaryPill
import com.myt.cover.ui.QueueScreen
import com.myt.cover.ui.RadioScreen
import com.myt.cover.ui.ReaderScreen
import com.myt.cover.ui.SearchOverlay
import com.myt.cover.ui.SettingsScreen
import com.myt.cover.ui.ShowScreen
import com.myt.cover.ui.StatsScreen
import com.myt.cover.ui.TintBackground
import com.myt.cover.ui.Tokens
import com.myt.cover.ui.VideoScreen
import com.myt.cover.ui.WallScreen
import com.myt.cover.ui.WallStyle
import com.myt.cover.ui.motionDepth
import com.myt.cover.theme.expressive.ExpressivePrefs
import com.myt.cover.theme.expressive.ExpressiveThemeHost

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private var fullyDrawnReported = false
    private var previousDisplayModeId: Int = 0
    // 自适应刷新率：播放中或最近 5s 有交互保持高刷，静止且未播放降到 60Hz 省电。
    private val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var isResumed = false
    private var playbackActive = false
    private var highRefreshActive = false
    private var lastInteractionAt = 0L
    private val dropToLowRefresh = Runnable { applyRefreshForIdle() }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        StartupTrace.mark("Activity.onCreate")
        // 数据（目录 + 偏好水合后的首屏）未就绪前保持系统 Splash，避免闪白/闪空列表。
        splashScreen.setKeepOnScreenCondition { vm.isLoading }
        // 发布包禁止截屏与最近任务缩略图，避免文字稿/笔记/偏好等隐私内容被系统截图或侧栏暴露；
        // Debug 包保留截图能力，确保 adb/screencap 页面验收与设计对照有真实画面证据。
        if (!BuildConfig.DEBUG) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val debugError = if (BuildConfig.DEBUG) intent?.getStringExtra("myt_error") else null
        // Debug 包限定：运动中玻璃策略 A/B 实测开关（默认 FROZEN；`--es myt_backdrop_mode throttled` 切节流录制）。
        if (BuildConfig.DEBUG) {
            when (intent?.getStringExtra("myt_backdrop_mode")) {
                "throttled" -> MotionBackdrop.mode = BackdropMotionMode.THROTTLED
                "frozen" -> MotionBackdrop.mode = BackdropMotionMode.FROZEN
            }
        }
        if (intent?.getBooleanExtra("myt_wiped", false) == true) {
            android.widget.Toast.makeText(this, "已清除全部本地数据，应用已重置", android.widget.Toast.LENGTH_SHORT).show()
        }
        setContent {
            AppRoot(vm, debugError, onPlayingChanged = ::onPlaybackActivityChanged) {
                vm.onFirstFrameDrawn()
                if (!fullyDrawnReported) {
                    fullyDrawnReported = true
                    reportFullyDrawn()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onHostStart()
    }

    override fun onResume() {
        super.onResume()
        isResumed = true
        previousDisplayModeId = window.attributes.preferredDisplayModeId
        lastInteractionAt = android.os.SystemClock.elapsedRealtime()
        highRefreshActive = true
        RefreshRateController.apply(window, RefreshRateController.MAX_TARGET_HZ)
        scheduleIdleRefreshDrop()
    }

    override fun onPause() {
        isResumed = false
        uiHandler.removeCallbacks(dropToLowRefresh)
        RefreshRateController.restore(window, previousDisplayModeId)
        highRefreshActive = false
        super.onPause()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (!isResumed) return
        lastInteractionAt = android.os.SystemClock.elapsedRealtime()
        if (!highRefreshActive) {
            highRefreshActive = true
            RefreshRateController.apply(window, RefreshRateController.MAX_TARGET_HZ)
        }
        scheduleIdleRefreshDrop()
    }

    private fun onPlaybackActivityChanged(playing: Boolean) {
        playbackActive = playing
        if (playing) {
            uiHandler.removeCallbacks(dropToLowRefresh)
            if (isResumed && !highRefreshActive) {
                highRefreshActive = true
                RefreshRateController.apply(window, RefreshRateController.MAX_TARGET_HZ)
            }
        } else {
            scheduleIdleRefreshDrop()
        }
    }

    /** 播放中保持高刷；未播放时从最后一次交互起算，超过 5s 降到 60Hz。 */
    private fun scheduleIdleRefreshDrop() {
        uiHandler.removeCallbacks(dropToLowRefresh)
        if (!isResumed || playbackActive || !highRefreshActive) return
        val elapsed = android.os.SystemClock.elapsedRealtime() - lastInteractionAt
        val remain = (IDLE_REFRESH_TIMEOUT_MS - elapsed).coerceAtLeast(0L)
        uiHandler.postDelayed(dropToLowRefresh, remain)
    }

    private fun applyRefreshForIdle() {
        if (!isResumed || playbackActive) return
        highRefreshActive = false
        RefreshRateController.apply(window, RefreshRateController.LOW_TARGET_HZ)
    }

    override fun onStop() {
        vm.onHostStop()
        super.onStop()
    }

    companion object {
        private const val IDLE_REFRESH_TIMEOUT_MS = 5_000L
    }
}

@Composable
private fun AppRoot(
    vm: AppViewModel,
    debugError: String? = null,
    onPlayingChanged: (Boolean) -> Unit = {},
    onFirstFrame: () -> Unit = {},
) {
    var searchOpen by remember { mutableStateOf(false) }
    // 表现力主题开关（主题自有偏好，独立于主设置）：启用时由 ExpressiveThemeHost 接管整屏，其余保持既有封面染主题。
    val appContext = LocalContext.current.applicationContext
    remember(appContext) { ExpressivePrefs.ensure(appContext) }
    val expressiveOn = ExpressivePrefs.enabled
    val contentReady = !vm.isLoading && vm.loadError == null
    val playingNow = vm.playbackState.connected && vm.playbackState.isPlaying && !vm.playbackState.ended
    LaunchedEffect(playingNow) { onPlayingChanged(playingNow) }
    LaunchedEffect(contentReady) {
        if (contentReady) {
            // 等首屏组合提交后的下一帧再上报，reportFullyDrawn 才对应真实可见内容。
            withFrameNanos { }
            StartupTrace.markOnce("wall.drawn")
            onFirstFrame()
        }
    }
    androidx.compose.runtime.SideEffect {
        if (contentReady) StartupTrace.markOnce("wall.composed")
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 拒绝也不影响播放，只是不显示媒体通知 */ }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                vm.getApplication(),
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(Unit) {
        if (BuildConfig.DEBUG && debugError != null) vm.debugForceError(debugError)
    }

    val backdropLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val backdropHost = remember { GlassBackdropHost() }
    backdropHost.layer = backdropLayer
    val backdropPaused = remember { mutableStateOf(false) }
    // 原子录制闸门（Motion 3.0 P0-1）：静止帧录制整页离屏层；连续帧按 MotionBackdrop.mode（FROZEN/THROTTLED）处理，
    // 其中 FROZEN 沿用上一张真实快照继续供玻璃模糊，不再把材质硬切回纯色填充。
    val backdropGate = remember { BackdropFrameGate() }
    val backdropIdleTick = remember { mutableIntStateOf(0) }
    val backdropScheduler = remember { BackdropRefreshScheduler() }
    val idleScope = rememberCoroutineScope()
    // Motion 3.0 S8：模态浮层（播放器下拉 / 我的右滑）打开时底层页面收缩让位，
    // overlayFollow 为跟手进度 0..1（拖近关闭时让底层平滑回到 1.0），只在 graphicsLayer 读取。
    val overlayFollow = remember { mutableFloatStateOf(0f) }
    val overlayShrink = remember { Animatable(0f) }
    val overlayOpen = vm.isPlayerOpen || vm.isMeOpen
    val overlayPlayer = vm.isPlayerOpen
    // Motion 3.0 S3：根级页面预测性返回进度（0..1），只在绘制层读取 → 跟手 0 重组。
    val pageBack = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(overlayOpen, overlayPlayer) {
        if (overlayOpen) {
            overlayShrink.snapTo(0f)
            overlayShrink.animateTo(1f, tween(Motion.BASE, easing = Motion.Decel))
        } else {
            // 先让背层从收缩回弹到 1.0（跟手阶段 follow 已把让位吃掉），再清跟手进度避免跳变。
            overlayShrink.animateTo(0f, tween(Motion.EXIT, easing = Motion.Accel))
            overlayFollow.floatValue = 0f
        }
    }
    AmbientMotionHost {
    CompositionLocalProvider(
        LocalCoverLoader provides remember { AndroidCoverLoader(vm.coverRepository) },
        LocalWallStyle provides WallStyle(vm.wallpaper, vm.tintStrength),
        LocalGlassBackdrop provides backdropHost,
        LocalGlassSheetHost provides backdropHost,
        LocalGlassQuality provides vm.glassQualityMode,
        LocalBackdropPause provides backdropPaused,
    ) {
        // Motion 3.0 S4：共享元素作用域包住页面、底栏与播放器浮层；壁纸/加载态不参与，开销只在有 sharedBounds 时产生。
        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
        val shared = this
        Box(Modifier.fillMaxSize().background(Tokens.Ink)) {
            when {
                vm.isLoading -> LoadingScreen()
                vm.loadError != null -> ErrorScreen(vm.loadError ?: "") { vm.reload() }
                expressiveOn -> ExpressiveThemeHost(vm)
                else -> {
                    // 先注册根返回处理，页面/浮层内部再注册自己的 BackHandler / PredictiveBackHandler 时后注册者优先。
                    val performRootBack: () -> Unit = back@{
                        when {
                            searchOpen -> searchOpen = false
                            vm.isPlayerOpen -> vm.closePlayer()
                            vm.isMeOpen -> vm.closeMe()
                            else -> {
                                when {
                                    vm.handleBack() -> Unit
                                    vm.screen != Screen.Wall -> vm.goHome()
                                    vm.libraryView != "wall" -> vm.selectLibraryView("wall")
                                }
                            }
                        }
                    }
                    val rootBackEnabled = searchOpen || vm.isMeOpen || vm.isPlayerOpen ||
                        vm.screen != Screen.Wall || vm.libraryView != "wall"
                    val rootMotionOn = Motion.enabled()
                    if (Build.VERSION.SDK_INT >= 33 && rootMotionOn) {
                        // Motion 3.0 S3：根级预测性返回。页面级返回跟手把当前页按 0.10×宽右移并淡到 0.65
                        // （松手取消 → Spring.Settle 回位；确认 → 150ms accel 收尾后执行返回动作）。
                        // 浮层（搜索/播放器/我的）由各自内容的 predictiveDismiss 先行接管，根只兜底其余场景。
                        PredictiveBackHandler(enabled = rootBackEnabled) { flow ->
                            var pagePop = false
                            var maxProgress = 0f
                            try {
                                flow.collect { event ->
                                    if (!searchOpen && !vm.isPlayerOpen && !vm.isMeOpen &&
                                        vm.screen != Screen.Wall
                                    ) {
                                        pagePop = true
                                        val p = event.progress.coerceIn(0f, 1f)
                                        maxProgress = maxOf(maxProgress, p)
                                        pageBack.floatValue = p
                                    }
                                }
                                if (pagePop && maxProgress > 0.01f) {
                                    // 跟手松手提交：旧页退场动画立即启动，同时把位移平滑收回，不再空等 150ms 再跳回。
                                    performRootBack()
                                    idleScope.launch {
                                        Animatable(pageBack.floatValue).animateTo(
                                            0f,
                                            tween(Motion.EXIT, easing = Motion.Accel),
                                        ) { pageBack.floatValue = value }
                                        pageBack.floatValue = 0f
                                    }
                                } else {
                                    // 返回键 / 无跟手进度：立即返回，零延迟。
                                    pageBack.floatValue = 0f
                                    performRootBack()
                                }
                            } catch (e: CancellationException) {
                                if (pagePop) {
                                    idleScope.launch {
                                        Animatable(pageBack.floatValue).animateTo(0f, Motion.Spring.Settle) {
                                            pageBack.floatValue = value
                                        }
                                        pageBack.floatValue = 0f
                                    }
                                }
                                throw e
                            }
                        }
                    } else {
                        BackHandler(enabled = rootBackEnabled) { performRootBack() }
                    }

                    val screen = vm.screen
                    // 模态浮层打开或玻璃关闭时立刻失活并丢弃快照，避免底栏/Sheet 采样旧帧；恢复时首帧必定重新录制。
                    LaunchedEffect(
                        searchOpen, vm.isMeOpen, vm.isPlayerOpen, screen, vm.glassQualityMode,
                    ) {
                        if (searchOpen || vm.isMeOpen || vm.isPlayerOpen ||
                            vm.glassQualityMode == GlassQuality.OFF
                        ) {
                            backdropHost.active = false
                            backdropHost.frozen = false
                            backdropHost.hasSnapshot = false
                            backdropGate.reset()
                            backdropScheduler.cancel()
                        }
                    }
                    // 页面子树内的控件不能采样自身捕获层（会递归），改用前景材质；
                    // 底栏位于捕获层之外，通过 LocalGlassBackdrop 真实采样页面背景；
                    // 页面内 GlassSheet 通过 LocalGlassSheetHost 采样冻结快照（打开期间停止录制）。
                    CompositionLocalProvider(LocalGlassBackdrop provides null) {
                    // 模态覆盖层（搜索 / 我的 / 播放器）打开时，底层页面视觉仍保留但必须退出无障碍树，
                    // 否则 TalkBack 与自动化仍能聚焦被遮住的页头、筛选项和列表。
                    val coverModal = searchOpen || vm.isMeOpen || vm.isPlayerOpen
                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(if (coverModal) Modifier.clearAndSetSemantics {} else Modifier)
                            .drawWithContent {
                                val glassOn = vm.glassQualityMode != GlassQuality.OFF
                                val modalOverlay = searchOpen || vm.isMeOpen || vm.isPlayerOpen
                                val sheetOpen = backdropHost.openSheetCount > 0
                                // 读取 idleTick 让「静止后补录」的一次性重绘只失效绘制阶段，不重组页面。
                                val idleTick = backdropIdleTick.intValue
                                val now = System.nanoTime()
                                if (glassOn && !modalOverlay && !sheetOpen && !backdropPaused.value) {
                                    val allow = if (MotionBackdrop.mode == BackdropMotionMode.THROTTLED) {
                                        backdropGate.shouldRecordThrottled(now, MotionBackdrop.throttleGapNanos)
                                    } else {
                                        backdropGate.shouldRecord(now)
                                    }
                                    if (allow && idleTick >= 0) {
                                        backdropScheduler.cancel()
                                        backdropHost.hasSnapshot = true
                                        backdropHost.active = true
                                        backdropHost.frozen = false
                                        backdropLayer.record { this@drawWithContent.drawContent() }
                                        drawLayer(backdropLayer)
                                    } else {
                                        // 连续帧（动画/滚动）：不录新帧，沿用上一张真实快照（FROZEN）或按节拍跳过（THROTTLED）；
                                        // 底栏玻璃继续真实模糊，且运动期间不产生额外重绘帧，静止后仅补录一次。
                                        if (backdropHost.hasSnapshot) {
                                            backdropHost.active = true
                                            backdropHost.frozen = true
                                        }
                                        backdropScheduler.schedule(idleScope, backdropGate) {
                                            backdropIdleTick.intValue += 1
                                        }
                                        drawContent()
                                    }
                                } else {
                                    // 玻璃关闭 / 模态遮挡 / Sheet 打开 / 墙面拖拽暂停：本帧不录制，只维持空闲计时。
                                    // Sheet 打开期间主捕获层冻结为打开前一帧供 Sheet 采样（active 语义不变）。
                                    backdropGate.noteAttempt(now)
                                    backdropScheduler.cancel()
                                    backdropHost.active = sheetOpen && !modalOverlay && glassOn &&
                                        !backdropPaused.value && backdropHost.hasSnapshot
                                    if (backdropPaused.value && glassOn && !modalOverlay && !sheetOpen) {
                                        backdropScheduler.schedule(idleScope, backdropGate) {
                                            backdropIdleTick.intValue += 1
                                        }
                                    }
                                    drawContent()
                                }
                            },
                    ) {
                    AnimatedContent(
                        targetState = screen,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                // 模态浮层打开/跟手时底层页面收缩让位（播放器 6%、我的页 3%），
                                // 只读动画值 → 仅失效绘制层，不触发页面重组。
                                val amount = if (overlayPlayer) 0.06f else 0.03f
                                val follow = overlayFollow.floatValue.coerceIn(0f, 1f)
                                val s = 1f - amount * overlayShrink.value * (1f - follow)
                                scaleX = s
                                scaleY = s
                            },
                        transitionSpec = {
                            val fromDepth = initialState.motionDepth()
                            val toDepth = targetState.motionDepth()
                            when {
                                toDepth == 0 && fromDepth > 0 && targetState == Screen.Wall -> homeReturnTransition()
                                fromDepth == 0 && toDepth == 0 -> {
                                    // 平级 tab 不横向滑动，改用短淡入淡出给切换一个柔和反馈。
                                    fadeIn(tween(Motion.BASE, easing = Motion.Decel)) togetherWith
                                        fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                                }
                                kotlin.math.abs(toDepth - fromDepth) >= 2 -> depthJumpTransition()
                                else -> pageTransition(forward = toDepth >= fromDepth)
                            }
                        },
                        label = "screenRoute",
                    ) { target ->
                        // S3 页面返回跟手只作用在当前页（非 Wall）：返回提交时旧页平滑收尾，首页不被连带位移。
                        val pageBackLayer = if (target == Screen.Wall) {
                            Modifier
                        } else {
                            Modifier.fillMaxSize().graphicsLayer {
                                val pb = pageBack.floatValue.coerceIn(0f, 1f)
                                translationX = pb * size.width * 0.10f
                                alpha = 1f - 0.35f * pb
                            }
                        }
                        Box(pageBackLayer) {
                        when (target) {
                            Screen.Wall -> WallScreen(vm)
                            is Screen.ShowDetail -> ShowScreen(vm, target.showId, onSearch = { searchOpen = true })
                            is Screen.EpisodeDetail -> EpisodeScreen(vm, target.episodeId)
                            is Screen.Reader -> ReaderScreen(vm, target.episodeId)
                            Screen.Settings -> SettingsScreen(vm)
                            Screen.Downloads -> DownloadsScreen(vm)
                            Screen.Stats -> StatsScreen(vm)
                            Screen.Radio -> RadioScreen(vm)
                            Screen.PluginCards -> PluginCardsScreen(vm)
                            is Screen.Video -> VideoScreen(vm, target.episodeId)
                            Screen.Excerpts -> ExcerptsScreen(vm)
                            Screen.Queue -> QueueScreen(vm)
                            Screen.Inbox -> InboxScreen(vm)
                            Screen.History -> HistoryScreen(vm)
                            Screen.Favorites -> FavoritesScreen(vm)
                            Screen.Bookmarks -> BookmarksScreen(vm)
                            Screen.Notes -> NotesScreen(vm)
                            Screen.LocalFiles -> LocalFilesScreen(vm)
                            Screen.Listening -> ListeningScreen(vm)
                            Screen.Discover -> DiscoverScreen(vm, onSearch = { searchOpen = true })
                        }
                        }
                    }
                    }
                    }

                    AnimatedVisibility(
                        visible = searchOpen,
                        enter = fadeIn(tween(Motion.BASE, easing = Motion.Emphasized)) +
                            scaleIn(
                                animationSpec = tween(Motion.BASE, easing = Motion.Emphasized),
                                initialScale = 0.92f,
                                // 从底栏搜索圆钮（右下）位置展开。
                                transformOrigin = TransformOrigin(0.88f, 0.94f),
                            ),
                        exit = fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                            scaleOut(
                                animationSpec = tween(Motion.EXIT, easing = Motion.Accel),
                                targetScale = 0.96f,
                                transformOrigin = TransformOrigin(0.88f, 0.94f),
                            ),
                    ) {
                        DismissFollowBox(
                            axis = DismissAxis.Down,
                            onDismiss = { searchOpen = false },
                            onProgress = { p -> overlayFollow.floatValue = p },
                        ) {
                            SearchOverlay(vm = vm, onClose = { searchOpen = false })
                        }
                    }
                    val dockVisible = shouldShowAppDock(
                        screen = screen, isMeOpen = vm.isMeOpen, isPlayerOpen = vm.isPlayerOpen,
                        radioSheetOpen = vm.radioSheetOpen, discoverChartOpen = vm.discoverChartOpen,
                        libraryAddSheetOpen = vm.libraryAddSheetOpen,
                        hasCurrentEpisode = vm.currentEpisode() != null, hasLiveStation = vm.liveStation() != null,
                    )
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        AnimatedVisibility(
                            visible = dockVisible,
                            enter = fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                                slideInVertically(tween(Motion.BASE, easing = Motion.Decel)) { (it * 0.34f).toInt() } +
                                scaleIn(tween(Motion.BASE, easing = Motion.Decel), initialScale = 0.97f),
                            exit = fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                                slideOutVertically(tween(Motion.EXIT, easing = Motion.Accel)) { (it * 0.34f).toInt() } +
                                scaleOut(tween(Motion.EXIT, easing = Motion.Accel), targetScale = 0.97f),
                        ) {
                            AppDock(
                                vm = vm,
                                searchOpen = searchOpen,
                                onOpenSearch = { searchOpen = true },
                                onCloseSearch = { searchOpen = false },
                                shared = shared,
                                animatedScope = this,
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = vm.isMeOpen,
                        enter = fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                            slideInHorizontally(tween(Motion.PAGE, easing = Motion.Decel)) { (it * 0.16f).toInt() },
                        exit = fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                            slideOutHorizontally(tween(Motion.EXIT, easing = Motion.Accel)) { (it * 0.16f).toInt() },
                    ) {
                        DismissFollowBox(
                            axis = DismissAxis.Right,
                            onDismiss = { vm.closeMe() },
                            onProgress = { p -> overlayFollow.floatValue = p },
                        ) {
                            MeScreen(
                                vm = vm,
                                onClose = { vm.closeMe() },
                                onOpenSettings = { vm.openSettings() },
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = vm.isPlayerOpen,
                        enter = fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                            slideInVertically(tween(Motion.PAGE, easing = Motion.Decel)) { (it * 0.16f).toInt() },
                        exit = fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                            slideOutVertically(tween(Motion.EXIT, easing = Motion.Accel)) { (it * 0.16f).toInt() },
                    ) {
                        // DismissFollowBox 的内容是 BoxScope，先在 AnimatedVisibility 作用域捕获再传入。
                        val playerScope = this
                        DismissFollowBox(
                            axis = DismissAxis.Down,
                            onDismiss = { vm.closePlayer() },
                            onProgress = { p -> overlayFollow.floatValue = p },
                        ) {
                            PlayerScreen(vm, shared = shared, animatedScope = playerScope)
                        }
                    }
                    if (vm.libraryAddSheetOpen && !vm.isPlayerOpen) {
                        AddFeedSheet(vm = vm, onDismiss = vm::closeLibraryAddSheet)
                    }
                    vm.shareEpisodeId?.let { id -> vm.episode(id) }?.let { ep ->
                        vm.show(ep.showId)?.let { show -> EpisodeShareSheet(vm, ep, show) }
                    }
                }
            }
        }
        }
    }
    }
}

/**
 * 页面 push / pop：旧页 150ms accel 先退场，新页同帧起 220ms decel 进场（重叠并行，无额外延迟），
 * 点按到新页可读约 220–260ms。
 */
private fun AnimatedContentTransitionScope<Screen>.pageTransition(forward: Boolean): ContentTransform {
    val dir = if (forward) 1f else -1f
    val enter = fadeIn(tween(Motion.PAGE, easing = Motion.Decel)) +
        slideInHorizontally(tween(Motion.PAGE, easing = Motion.Decel)) {
            (it * 0.10f * dir).toInt()
        }
    // 旧页退场：150ms accel 淡出 + 0.10×宽横移 + 缩到 0.985「让位」（scaleOut 声明式，读在绘制层）。
    val exit = fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
        slideOutHorizontally(tween(Motion.EXIT, easing = Motion.Accel)) {
            (-it * 0.10f * dir).toInt()
        } +
        scaleOut(tween(Motion.EXIT, easing = Motion.Accel), targetScale = 0.985f)
    // SizeTransform(clip = false)：不裁剪退场页边缘，也不做无意义的尺寸动画。
    return (enter togetherWith exit).using(SizeTransform(clip = false))
}

/** 深度跳跃（|Δdepth| ≥ 2，如封面墙 → 文字稿）：横向位移没有方向语义，改用淡入 + 0.98→1 放大。 */
/**
 * 返回首页（节目详情/单集/阅读器 → 封面墙）：首页不再整页横移，避免与壁纸/瓦片网格叠加成乱动；
 * 仅轻淡入 + 0.985→1 落定，旧页 150ms 向右淡出收尾。
 */
private fun AnimatedContentTransitionScope<Screen>.homeReturnTransition(): ContentTransform {
    val enter = fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
        scaleIn(tween(Motion.BASE, easing = Motion.Decel), initialScale = 0.985f)
    val exit = fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
        slideOutHorizontally(tween(Motion.EXIT, easing = Motion.Accel)) { (it * 0.06f).toInt() } +
        scaleOut(tween(Motion.EXIT, easing = Motion.Accel), targetScale = 0.985f)
    return (enter togetherWith exit).using(SizeTransform(clip = false))
}

private fun AnimatedContentTransitionScope<Screen>.depthJumpTransition(): ContentTransform {
    val enter = fadeIn(tween(Motion.PAGE, easing = Motion.Decel)) +
        scaleIn(tween(Motion.PAGE, easing = Motion.Decel), initialScale = 0.98f)
    val exit = fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
        scaleOut(tween(Motion.EXIT, easing = Motion.Accel), targetScale = 0.985f)
    return (enter togetherWith exit).using(SizeTransform(clip = false))
}

@Composable
private fun LoadingScreen() {
    TintBackground(show = null) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(
                color = Tokens.Accent,
                strokeWidth = 3.dp,
                modifier = Modifier.size(32.dp),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "正在载入节目与文字稿…",
                color = Tokens.T2,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun ErrorScreen(message: String, onRetry: () -> Unit) {
    TintBackground(show = null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "MyTranscript",
                color = Tokens.T1,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "数据载入失败：$message",
                color = Tokens.T2,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            PrimaryPill(text = "重试", onClick = onRetry, height = 40.dp, fontSize = 14.sp)
        }
    }
}
