package com.myt.cover.theme.expressive

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.myt.cover.BuildConfig
import com.myt.cover.data.AiKeyRules
import com.myt.cover.data.AiProviders
import com.myt.cover.feature.library.CoverLoader
import com.myt.cover.feature.media.MediaPlayMode
import com.myt.cover.reader.SkipLevel
import com.myt.cover.model.Show
import com.myt.cover.ui.LocalCoverLoader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 无封面加载器：真实 App 里由 AndroidCoverLoader 提供，冒烟测试不触盘/网。 */
internal object NullCoverLoader : CoverLoader {
    override fun peek(show: Show) = null
    override fun peekTint(show: Show) = null
    override suspend fun load(show: Show) = null
    override suspend fun tint(show: Show) = null
}

/**
 * 表现力主题界面验收（Robolectric + 真实 Compose 组合，本机无可用模拟器时的页面证据）。
 *
 * 用一份「本地 reducer」接住 [ExpressiveApp] 发出的全部意图：既验证各屏真实渲染，
 * 也验证每个可点控件的 onClick 发出的是预期 [ExIntent]（迁移到 AppViewModel 后由 ExpressiveBridge 路由）。
 * 全部用例保持 isPlaying=false，避免无限循环动画阻塞测试时钟。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    @Before
    fun resetRemoteGalleryBefore() {
        RemoteGalleryStore.resetForTest(RuntimeEnvironment.getApplication())
        com.myt.cover.plugin.PluginRepoStore.resetForTest(RuntimeEnvironment.getApplication())
    }

    @After
    fun resetRemoteGalleryAfter() {
        RemoteGalleryStore.resetForTest(RuntimeEnvironment.getApplication())
        com.myt.cover.plugin.PluginRepoStore.resetForTest(RuntimeEnvironment.getApplication())
    }

    private fun baseState() = ExUiState(
        episodes = eps,
        queue = eps.take(3),
        nowPlayingId = "ep-0",
        positionMs = 60_000L,
        isPlaying = false,
        dateLabel = "12月26日 星期六",
    )

    /** 模拟 ViewModel 的接线：只落导航/筛选/外观这类界面态，业务意图只记录不改状态。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        is ExIntent.SetFilter -> s.copy(homeFilter = i.filter)
        is ExIntent.SetSearchQuery -> s.copy(searchQuery = i.query)
        ExIntent.OpenSearch -> if (s.view == ExView.Search) {
            s.copy(searchFocusTick = s.searchFocusTick + 1)
        } else {
            s.copy(view = ExView.Search, sheet = ExSheet.None, searchQuery = "", searchScope = ExSearchScope.All, searchFocusTick = s.searchFocusTick + 1)
        }
        ExIntent.OpenHome -> {
            val already = s.view == ExView.Home
            s.copy(
                view = ExView.Home, sheet = ExSheet.None,
                homeFilter = if (already) ExHomeFilter.All else s.homeFilter,
                homeScrollTopTick = s.homeScrollTopTick + 1,
            )
        }
        ExIntent.OpenRadio -> if (s.view == ExView.Radio) {
            s.copy(sheet = ExSheet.None, radioScrollTopTick = s.radioScrollTopTick + 1)
        } else {
            s.copy(view = ExView.Radio, sheet = ExSheet.None)
        }
        ExIntent.OpenDiscover -> s.copy(view = ExView.Discover, sheet = ExSheet.None)
        ExIntent.OpenSettings -> s.copy(view = ExView.Settings, sheet = ExSheet.None)
        ExIntent.OpenQueue -> s.copy(sheet = ExSheet.Queue)
        ExIntent.OpenFeatures -> s.copy(sheet = ExSheet.Features)
        ExIntent.OpenTrMore -> s.copy(sheet = ExSheet.ReaderMore)
        ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None)
        ExIntent.OpenTranscript -> s.copy(view = ExView.Transcript, sheet = ExSheet.None)
        ExIntent.CloseTranscript -> s.copy(view = ExView.Player)
        ExIntent.Back -> when {
            s.sheet != ExSheet.None -> s.copy(sheet = ExSheet.None)
            s.trFocus -> s.copy(trFocus = false)
            s.view == ExView.Transcript -> s.copy(view = ExView.Player)
            else -> s.copy(view = ExView.Home)
        }
        is ExIntent.SetTrLang -> s.copy(trLang = i.lang)
        is ExIntent.SetTrFocus -> s.copy(trFocus = i.on)
        is ExIntent.SetAppearance -> s.copy(appearance = i.mode)
        is ExIntent.SetPlayerStyle -> s.copy(playerStyle = i.style)
        is ExIntent.SetLyricStyle -> s.copy(extras = s.extras.copy(lyricStyle = i.style))
        is ExIntent.SetGlass -> s.copy(glass = i.on)
        is ExIntent.SetGlassStrength -> s.copy(glassStrength = ExpressiveMapping.snapGlassStrength(i.value))
        is ExIntent.SetMotion -> s.copy(motion = i.on)
        is ExIntent.SetMatter -> s.copy(matter = i.on)
        is ExIntent.SetDynamicColor -> s.copy(dynamicColor = i.on)
        // 在线模型 · Gemini：按正式产品口径（AiKeyRules 校验与掩码）落状态，驱动整张卡片的界面回路
        is ExIntent.SetAiKeyInput -> s.copy(aiKeyInput = i.text)
        ExIntent.SaveAiKey -> AiKeyRules.normalize(s.aiKeyInput)?.let {
            s.copy(aiKeyInput = "", aiConfigured = true, aiKeyMask = AiKeyRules.mask(it), aiTestMessage = null)
        } ?: s
        ExIntent.ClearAiKey -> s.copy(
            aiKeyInput = "",
            aiConfigured = false,
            aiKeyMask = AiKeyRules.mask(null),
            aiTestMessage = null,
        )
        is ExIntent.SetAiModel -> s.copy(aiModel = i.model, aiTestMessage = null)
        ExIntent.TestAiConnection -> if (s.aiConfigured) {
            s.copy(aiTestMessage = "连接成功 · ${s.aiModel}")
        } else {
            s.copy(aiTestMessage = "先保存 Gemini API Key")
        }
        // 缓存：清空 → 归零占用（读数与经典面板同一套 formatCacheSize）
        ExIntent.ClearAllCaches -> s.copy(
            transcriptCacheFiles = 0,
            transcriptCacheBytes = 0L,
            coverCacheFiles = 0,
            coverCacheBytes = 0L,
        )
        // 数据：清除需二次确认；确认后清预览数据并收掉确认态
        is ExIntent.RequestWipe -> s.copy(wipeConfirm = i.kind)
        ExIntent.CancelWipe -> s.copy(wipeConfirm = null)
        ExIntent.ConfirmWipe -> if (s.wipeConfirm == "all") {
            s.copy(wipeConfirm = null, history = emptyList(), favorites = emptyList())
        } else {
            s.copy(wipeConfirm = null, history = emptyList())
        }
        // 备份与同步（WebDAV）：校验走 WebDavRules（与 VM 同源），立即同步写回消息与时间
        is ExIntent.SetAutoBackup -> s.copy(autoBackup = i.on)
        is ExIntent.SetSyncEnabled -> if (i.on && !s.webDavConfigured) {
            s.copy(webDavExpanded = true, syncMessage = "请先配置 WebDAV 地址与账号")
        } else {
            s.copy(syncEnabled = i.on)
        }
        ExIntent.ToggleWebDavConfig -> if (s.webDavExpanded) {
            s.copy(webDavExpanded = false, webDavPassInput = "")
        } else {
            s.copy(webDavExpanded = true, webDavUrlInput = s.webDavUrl, webDavUserInput = s.webDavUser, webDavPassInput = "")
        }
        is ExIntent.SetWebDavUrl -> s.copy(webDavUrlInput = i.text)
        is ExIntent.SetWebDavUser -> s.copy(webDavUserInput = i.text)
        is ExIntent.SetWebDavPass -> s.copy(webDavPassInput = i.text)
        ExIntent.SaveWebDavConfig -> com.myt.cover.data.WebDavRules.normalizeBase(s.webDavUrlInput)?.let { base ->
            s.copy(
                webDavUrl = base,
                webDavUser = s.webDavUserInput.trim(),
                webDavHasPassword = s.webDavHasPassword || s.webDavPassInput.isNotEmpty(),
                webDavConfigured = true,
                webDavLabel = com.myt.cover.data.WebDavRules.hostLabel(base),
                webDavExpanded = false,
                webDavPassInput = "",
                syncMessage = null,
            )
        } ?: s.copy(syncMessage = "WebDAV 地址无效：需要 https 目录，不能内嵌账号密码或带查询参数")
        ExIntent.SyncNow -> if (s.webDavConfigured) {
            s.copy(syncMessage = "远端为空，已上传本机数据", lastSyncAt = 1_798_248_600_000L)
        } else {
            s
        }
        // 订阅与 RSS：OPML 在界面测试里不改状态；外部源与网络路由按 VM 同源规则落状态
        ExIntent.ExportOpml -> s
        is ExIntent.SetSettingsFeedInput -> s.copy(settingsFeedInput = i.text)
        ExIntent.AddSettingsFeed -> if (s.settingsFeedInput.isNotBlank()) {
            val url = s.settingsFeedInput.trim()
            s.copy(
                settingsFeedInput = "",
                externalFeeds = s.externalFeeds + ExFeedRow(url, "feeds.example.com", "已解析"),
                externalFeedCount = s.externalFeedCount + 1,
            )
        } else {
            s
        }
        is ExIntent.RefreshFeed -> s.copy(
            externalFeeds = s.externalFeeds.map { if (it.url == i.url) it.copy(status = "已解析", error = null) else it },
        )
        is ExIntent.RemoveFeed -> s.copy(
            externalFeeds = s.externalFeeds.filterNot { it.url == i.url },
            externalFeedCount = maxOf(0, s.externalFeedCount - 1),
        )
        is ExIntent.SetNetMode -> {
            val target = com.myt.cover.data.NetMode.entries.firstOrNull { it.key == i.key } ?: com.myt.cover.data.NetMode.DIRECT
            if (target == com.myt.cover.data.NetMode.MIRROR &&
                com.myt.cover.data.NetRouteRules.normalizeMirrorBase(s.mirrorBase) == null
            ) {
                s
            } else {
                s.copy(
                    proxyMode = target.key,
                    proxyLabel = com.myt.cover.data.NetRouteRules.describe(target.key, s.mirrorBase),
                )
            }
        }
        is ExIntent.SetMirrorInput -> s.copy(mirrorInput = i.text)
        ExIntent.SaveMirrorBase -> com.myt.cover.data.NetRouteRules.normalizeMirrorBase(s.mirrorInput)?.let { base ->
            s.copy(
                mirrorBase = base,
                mirrorInput = base,
                proxyMode = "mirror",
                proxyLabel = com.myt.cover.data.NetRouteRules.describe("mirror", base),
            )
        } ?: s
        ExIntent.ToggleBuiltInShows -> s.copy(builtInShowsExpanded = !s.builtInShowsExpanded)
        is ExIntent.ToggleSubscribe -> s.copy(
            builtInShows = s.builtInShows.map { if (it.id == i.id) it.copy(subscribed = !it.subscribed) else it },
            subscriptionsCount = s.subscriptionsCount + (
                if (s.builtInShows.firstOrNull { it.id == i.id }?.subscribed == true) -1 else 1
            ),
        )
        // 插件：内置入口在界面测试里不切页；已安装插件开关 / 移除
        ExIntent.OpenBuiltInReader, ExIntent.OpenPluginCards, ExIntent.RefreshAudioSources -> s
        is ExIntent.ToggleInstalledPlugin -> s.copy(
            installedPlugins = s.installedPlugins.map { if (it.id == i.id) it.copy(enabled = !it.enabled) else it },
        )
        is ExIntent.RemoveInstalledPlugin -> s.copy(
            installedPlugins = s.installedPlugins.filterNot { it.id == i.id },
        )
        // 关于：项目主页在界面测试里不改状态；开源许可原地展开 / 收起
        ExIntent.OpenProjectHomepage -> s
        ExIntent.ToggleLicenses -> s.copy(licensesExpanded = !s.licensesExpanded)
        // 应用更新：检查→已是最新；下载→待安装；取消→可下载；安装不改状态；开关落状态
        ExIntent.CheckAppUpdate -> s.copy(
            extras = s.extras.copy(appUpdate = s.extras.appUpdate.copy(phase = ExUpdatePhase.UpToDate)),
        )
        ExIntent.DownloadAppUpdate -> s.copy(
            extras = s.extras.copy(appUpdate = s.extras.appUpdate.copy(phase = ExUpdatePhase.ReadyToInstall)),
        )
        ExIntent.CancelAppUpdateDownload -> s.copy(
            extras = s.extras.copy(appUpdate = s.extras.appUpdate.copy(phase = ExUpdatePhase.Available)),
        )
        ExIntent.InstallAppUpdate -> s
        is ExIntent.SetAppUpdateAutoCheck -> s.copy(
            extras = s.extras.copy(appUpdate = s.extras.appUpdate.copy(autoCheck = i.on)),
        )
        // 离线语音转写：下载即就绪（与预览同口径）；取消下载落到失败态；删除回未下载
        ExIntent.DownloadAsrModel -> s.copy(
            asrModelReady = true,
            asrModelDownloading = false,
            asrModelFraction = 0f,
            asrModelSizeLabel = "42.0 MB",
            asrModelError = null,
        )
        ExIntent.CancelAsrModelDownload -> s.copy(
            asrModelDownloading = false,
            asrModelFraction = 0f,
            asrModelError = "连接超时",
        )
        ExIntent.DeleteAsrModel -> s.copy(
            asrModelReady = false,
            asrModelSizeLabel = "",
            asrModelDeleting = false,
        )
        // 字幕样式：读写与设置页同源字段
        is ExIntent.SetReaderFont -> s.copy(readerFontSp = i.sp)
        is ExIntent.SetReaderLead -> s.copy(readerLead = i.multiplier)
        is ExIntent.SetBilingual -> s.copy(bilingual = i.value)
        ExIntent.ToggleReaderAutoScroll -> s.copy(readerAutoScroll = !s.readerAutoScroll)
        else -> s
    }

    // ---- 设置页滚动助手：把目标滚进「安全区」（去掉状态栏与底部悬浮迷你条 + 导航），
    // 芯片又嵌在横滑行里（performScrollTo 只会滚最近的横滑父级），所以这里直接对竖页做 ScrollBy。
    private fun SemanticsNodeInteraction.scrollIntoSafeZone(): SemanticsNodeInteraction {
        val rootH = compose.onRoot().fetchSemanticsNode().boundsInRoot.height
        val page = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        repeat(8) {
            val b = fetchSemanticsNode().boundsInRoot
            val cy = b.center.y
            val lo = rootH * 0.16f
            val hi = rootH * 0.66f
            if (cy in lo..hi) return this
            val target = if (cy < lo) lo + b.height / 2f else hi - b.height / 2f
            page.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, cy - target) }
            compose.waitForIdle()
        }
        return this
    }

    /** 从设置主页目录打开二级页。 */
    private fun openSettingsPage(title: String) {
        compose.onNodeWithContentDescription("打开$title")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    /** 滚到设置页底部（原「设置页底部」隐藏语义已移除，改为真实滚动）。 */
    private fun scrollSettingsToBottom() {
        val page = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        repeat(10) {
            page.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 2400f) }
            compose.waitForIdle()
        }
    }

    private fun launch(initial: ExUiState = baseState()) {
        state = initial
        intents.clear()
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(
                    state = state,
                    send = { intent ->
                        intents += intent
                        state = reduce(state, intent)
                    },
                )
            }
        }
    }

    @Test
    fun home_renders_header_chips_hero_and_episode_rows() {
        launch()
        // 对齐 SimpMusic 首页：无页头大标题，「播客」只出现在底部 Dock 标签
        compose.onAllNodesWithText("播客").assertCountEquals(1)
        // 页头只留「我的」圆钮 + 设置 / 模块 / 外观圆钮 + 筛选胶囊；日期、旧图标入口不再出现
        compose.onNodeWithContentDescription("我的").assertExists()
        compose.onNodeWithContentDescription("设置").assertExists()
        compose.onNodeWithText("12月26日 星期六").assertDoesNotExist()
        compose.onAllNodesWithContentDescription("收听历史").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("收听统计").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("收件箱").assertCountEquals(0)
        compose.onNodeWithText("全部 6").assertExists()
        // baseState 正在播的就是 Hero 那一集：Hero 与底部迷你胶囊重复时 Hero 让位，只留迷你胶囊承担当前集
        compose.onAllNodesWithTag("ex-hero", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("ex-mini-bar-main").assertExists()
        // 同一集可能同时出现在「接下来播放」队列条与新单集横滑里，取首个匹配即可
        compose.onAllNodesWithText(eps[1].episode.title, substring = true).onFirst().assertExists()
        // 底部导航与悬浮迷你胶囊都在（底栏第三格改为「发现」，「全部功能」入口在「我的」页）
        compose.onNodeWithText("发现").assertExists()
        compose.onAllNodesWithText("全部功能").assertCountEquals(0)
    }

    @Test
    fun home_inbox_card_keeps_gap_below_previous_section() {
        val resume = ExHistoryItem(
            id = "ep-4",
            episode = eps[4],
            title = eps[4].episode.title,
            showName = eps[4].show.name,
            positionMs = 600_000L,
            finished = false,
        )
        launch(baseState().copy(history = listOf(resume), inboxUnread = 1))
        compose.onNodeWithTag("ex-home-list").performScrollToNode(hasTestTag("ex-home-inbox"))
        val shelf = compose.onNodeWithTag("ex-home-resume").fetchSemanticsNode().boundsInRoot
        val inbox = compose.onNodeWithTag("ex-home-inbox").fetchSemanticsNode().boundsInRoot
        // 未听横条紧跟在「继续收听」横滑卡片下方，必须留出 ≥12dp（xxhdpi=36px）的呼吸间距。
        assertTrue(
            "未听横条与上方栏目间距过小：${inbox.top - shelf.bottom}px",
            inbox.top - shelf.bottom >= 30f,
        )
    }

    @Test
    fun home_shortcuts_and_discover_keep_gap_aligned_with_other_cards() {
        launch()
        compose.onNodeWithTag("ex-home-list").performScrollToNode(hasTestTag("ex-home-discover"))
        val fav = compose.onNodeWithTag("ex-home-fav-shortcut").fetchSemanticsNode().boundsInRoot
        val discover = compose.onNodeWithTag("ex-home-discover").fetchSemanticsNode().boundsInRoot
        // 收藏 / 已下载两张卡与「发现新节目」入口卡之间要留 ≥10dp（xxhdpi=30px），不能上下贴合；
        // 入口卡左缘与快捷卡对齐（都为 15dp 边距）。
        assertTrue(
            "发现新节目与上方快捷卡间距过小：${discover.top - fav.bottom}px",
            discover.top - fav.bottom >= 30f,
        )
        assertEquals("发现新节目左缘未对齐快捷卡", fav.left, discover.left, 0.5f)
    }

    @Test
    fun home_layers_sections_instead_of_flat_episode_list() {
        launch()
        compose.onNodeWithText("最近更新").assertExists()
        compose.onNodeWithText("接下来播放").assertExists()
        compose.onAllNodesWithText(eps[1].episode.title, substring = true).onFirst().assertExists()
        // 向下滑动：出现节目级「你的节目」横滑；收藏 / 已下载收成紧凑数字快捷入口
        compose.onNodeWithTag("ex-home-list").performScrollToNode(hasText("你的节目"))
        compose.onNodeWithText("你的节目").assertExists()
        compose.onNodeWithTag("ex-home-list").performScrollToNode(hasTestTag("ex-home-fav-shortcut"))
        compose.onNodeWithTag("ex-home-fav-shortcut").performScrollTo().assertExists()
        // 直接触发语义点击：快捷卡可能停在悬浮迷你条 / 底栏后方，注入触控会被 chrome 截走
        compose.onNodeWithTag("ex-home-fav-shortcut").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.OpenFavorites, intents.last())
        // 分区标题的「全部」直达全部节目（旧版平铺首页不会出现「你的节目」分区）；直接触发语义点击避开悬浮底栏
        compose.onNodeWithTag("ex-home-list").performScrollToNode(hasText("你的节目"))
        compose.onAllNodesWithText("全部").onLast().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.OpenAllShows, intents.last())
    }

    @Test
    fun home_filter_chip_dispatches_SetFilter_and_updates_section() {
        launch()
        compose.onNodeWithText("新单集 5").performClick()
        assertEquals(ExIntent.SetFilter(ExHomeFilter.New), intents.last())
        // 列表分节标题跟着筛选变；筛选 chip 仍保留计数文案
        compose.onNodeWithText("新单集").assertExists()
        compose.onAllNodesWithText("新单集").assertCountEquals(1)

        compose.onNodeWithText("收藏 5").performClick()
        assertEquals(ExIntent.SetFilter(ExHomeFilter.Favorites), intents.last())
        compose.onAllNodesWithText("收藏").assertCountEquals(1)
    }

    @Test
    fun episode_row_click_dispatches_PlayEpisode() {
        launch()
        compose.onAllNodesWithText(eps[1].episode.title, substring = true).onFirst().performClick()
        assertEquals(ExIntent.PlayEpisode(eps[1].id, openPlayer = true), intents.last())
    }

    @Test
    fun home_hero_priority_and_progress_helpers_follow_state() {
        val inProgress = listOf(
            ExHistoryItem("ep-4", eps[4], eps[4].episode.title, eps[4].show.name, 600_000L, finished = false),
        )
        // 正在播放的新单集优先于续播
        val playing = ExUiState(episodes = eps, nowPlayingId = "ep-2", heroId = "ep-2", positionMs = 0L, isPlaying = false, history = inProgress)
        assertEquals("ep-2", playing.hero?.id)
        assertEquals(ExHeroReason.New, playing.heroReason)
        // 没有在播 / 显式 Hero：回落到收听日志里听到一半的那一集，并带上进度
        val resumed = playing.copy(nowPlayingId = null, heroId = null)
        assertEquals("ep-4", resumed.hero?.id)
        assertEquals(ExHeroReason.Resume, resumed.heroReason)
        assertEquals(600_000L, resumed.progressMsOf(eps[4]))
        assertTrue(resumed.progressOf(eps[4]) > 0.15f)
        // 没有续播：最新未读新单集
        val fresh = resumed.copy(history = emptyList())
        assertEquals("ep-0", fresh.hero?.id)
        assertEquals(ExHeroReason.New, fresh.heroReason)
        // 没有在播 / 续播 / 新单集：最近更新首集
        val settled = ExUiState(episodes = eps.map { it.copy(isNew = false) })
        assertEquals("ep-0", settled.hero?.id)
        assertEquals(ExHeroReason.Latest, settled.heroReason)
        assertNull(ExUiState().hero)
    }

    @Test
    fun home_resume_shelf_shows_progress_and_queue_strip_dispatches() {
        val history = listOf(
            ExHistoryItem("ep-1", eps[1], eps[1].episode.title, eps[1].show.name, 4_159_000L, finished = true),
            ExHistoryItem("ep-4", eps[4], eps[4].episode.title, eps[4].show.name, 1_500_000L, finished = false),
        )
        launch(baseState().copy(history = history))
        compose.onNodeWithTag("ex-home-resume").assertExists()
        // 已听完的 ep-1 不进继续收听；半途的 ep-4 显示剩余时长
        compose.onNodeWithText(ExFormat.remaining(eps[4].durationMs - 1_500_000L)).assertExists()
        compose.onNodeWithText(eps[4].episode.title).performClick()
        assertEquals(ExIntent.PlayEpisode("ep-4", openPlayer = true), intents.last())
        // 紧凑队列条：点队列项即播
        compose.onNodeWithTag("ex-home-queue").assertExists()
        compose.onAllNodesWithText(eps[2].episode.title, substring = true).onFirst().performClick()
        assertEquals(ExIntent.PlayEpisode("ep-2", openPlayer = true), intents.last())
        compose.onNodeWithText("队列").performClick()
        assertEquals(ExIntent.OpenQueue, intents.last())
    }

    @Test
    fun home_inbox_summary_and_shortcuts_open_lists() {
        launch(baseState().copy(inboxUnread = 3))
        compose.onNodeWithTag("ex-home-list").performScrollToNode(hasText("5 个节目有 3 集未听"))
        compose.onNodeWithText("5 个节目有 3 集未听").performClick()
        assertEquals(ExIntent.OpenInbox, intents.last())

        compose.onNodeWithTag("ex-home-list").performScrollToNode(hasTestTag("ex-home-fav-shortcut"))
        // 快捷卡在列表可视区底部（悬浮迷你条附近）时注入触控会被 chrome 截走，直接派发语义点击
        compose.onNodeWithTag("ex-home-fav-shortcut").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.OpenFavorites, intents.last())
        compose.onNodeWithTag("ex-home-dl-shortcut").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.OpenDownloads, intents.last())
        compose.onNodeWithTag("ex-home-list").performScrollToNode(hasTestTag("ex-home-discover"))
        // 入口卡贴近底部 chrome，注入触控可能被悬浮迷你条 / 底栏截走，直接派发语义点击
        compose.onNodeWithTag("ex-home-discover").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.OpenDiscover, intents.last())
    }

    @Test
    fun home_empty_states_distinguish_unsubscribed_from_empty_catalog() {
        launch(ExUiState(episodes = emptyList(), nowPlayingId = null, isPlaying = false, subscriptionsCount = 0))
        compose.onNodeWithText("还没有订阅节目").assertExists()
        compose.onNodeWithText("发现节目").performClick()
        assertEquals(ExIntent.OpenDiscover, intents.last())

        compose.runOnIdle { state = state.copy(view = ExView.Home, subscriptionsCount = 2) }
        compose.onNodeWithText("已订阅的节目暂无单集").assertExists()
        compose.onNodeWithText("全部节目").performClick()
        assertEquals(ExIntent.OpenAllShows, intents.last())
    }

    @Test
    fun dock_search_opens_search_and_typing_filters_results() {
        launch()
        compose.onNodeWithTag("ex-dock-search").performClick()
        assertEquals(ExIntent.OpenSearch, intents.last())
        compose.onNodeWithText("搜索节目、单集、电台").assertExists()

        compose.onNode(hasSetTextAction()).performTextInput("Light Brigade")
        assertEquals(ExIntent.SetSearchQuery("Light Brigade"), intents.last())
        compose.onNodeWithText(eps[1].episode.title, substring = true).assertExists()

        compose.onNodeWithContentDescription("清除搜索").performClick()
        assertEquals(ExIntent.SetSearchQuery(""), intents.last())
    }

    @Test
    fun dock_features_opens_sheet_and_every_entry_dispatches_intent() {
        launch(baseState().copy(sheet = ExSheet.Features))
        // Dock 已无「全部功能」标签，本体只剩 Sheet 标题一处
        compose.onAllNodesWithText("全部功能").assertCountEquals(1)
        compose.onNodeWithText("播放队列").assertExists()
        compose.onNodeWithText("文字稿").assertExists()
        compose.onNodeWithText("设置").assertExists()
        compose.onNodeWithText("倍速 1.0×").assertExists()
        compose.onNodeWithText("睡眠定时").assertExists()
        // ep-0 已是下载态（限定在浮层内查找：Hero 让位后首页快捷卡也露出「已下载」）
        compose.onNode(hasText("已下载") and hasAnyAncestor(hasTestTag("ex-sheet"))).assertExists()
        compose.onNodeWithText("喜欢").assertExists()
        // 「搜索」为独立圆形搜索钮（无文字标签），只在全部功能网格出现一次
        compose.onNodeWithTag("ex-dock-search").assertExists()
        compose.onAllNodesWithText("搜索").assertCountEquals(1)
        // 全部功能 3×3：当前集（ep-0）初始不在队列 → 显示「加入队列」
        compose.onNodeWithText("加入队列").assertExists()

        compose.onNodeWithText("倍速 1.0×").performClick()
        assertEquals(ExIntent.CycleSpeed, intents.last())
        compose.onNodeWithText("睡眠定时").performClick()
        assertEquals(ExIntent.ToggleSleepTimer, intents.last())
        compose.onNode(hasText("已下载") and hasAnyAncestor(hasTestTag("ex-sheet"))).performClick()
        assertEquals(ExIntent.ToggleDownload, intents.last())
        compose.onNodeWithText("喜欢").performClick()
        assertEquals(ExIntent.ToggleLiked, intents.last())
        compose.onNodeWithText("加入队列").performClick()
        assertEquals(ExIntent.ToggleQueue, intents.last())

        // 导航类入口会切走 Sheet 内容：逐项重置回「全部功能」再点
        fun backToFeatures() = compose.runOnIdle { state = baseState().copy(sheet = ExSheet.Features) }
        compose.onNodeWithText("播放队列").performClick()
        assertEquals(ExIntent.OpenQueue, intents.last())
        backToFeatures()
        compose.onNodeWithText("文字稿").performClick()
        assertEquals(ExIntent.OpenTranscript, intents.last())
        backToFeatures()
        compose.onNodeWithText("设置").performClick()
        assertEquals(ExIntent.OpenSettings, intents.last())
    }

    @Test
    fun queue_sheet_lists_queue_switches_episode_and_handles_empty() {
        var queueState by mutableStateOf(baseState().copy(queue = eps.take(3)))
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                // 与真实 Sheet 宿主同构：QueueSheetBody 输出「标题行 + 列表」两个兄弟节点，宿主须是 Column
                Column(Modifier.fillMaxSize()) {
                    QueueSheetBody(state = queueState, send = { intents += it })
                }
            }
        }
        compose.onNodeWithText("播放队列").assertExists()
        // 副标题：待播单集数（不含当前正在播的那一集）+ 待播总时长摘要
        val upcoming = eps.take(3).filter { it.id != "ep-0" }
        val summary = "接下来 ${upcoming.size} 个单集 · ${ExFormat.durationSummary(upcoming.sumOf { it.durationMs })}"
        compose.onNodeWithText(summary).assertExists()
        compose.onNodeWithText(eps[2].episode.title, substring = true).performClick()
        assertEquals(ExIntent.PlayEpisode(eps[2].id, openPlayer = true), intents.last())

        // 单行移出：第一行的「移出队列」发 RemoveFromQueue(eps[0])
        compose.onAllNodesWithContentDescription("移出队列")[0].performClick()
        assertEquals(ExIntent.RemoveFromQueue(eps[0].id), intents.last())
        // 清空：两步确认后发 ClearQueue
        compose.onNodeWithText("清空").performClick()
        compose.onNodeWithText("确认清空").performClick()
        assertEquals(ExIntent.ClearQueue, intents.last())

        compose.runOnIdle { queueState = queueState.copy(queue = emptyList()) }
        compose.onNodeWithText("暂无待播").assertExists()
        compose.onNodeWithText("队列为空").assertExists()
        // 空队列不再出现「清空」与行内「移出队列」
        compose.onAllNodesWithText("清空").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("移出队列").assertCountEquals(0)
    }

    @Test
    fun features_sheet_shows_queued_state_and_toggles_queue() {
        launch(baseState().copy(sheet = ExSheet.Features, inQueue = true))
        compose.onNodeWithText("加入队列").assertDoesNotExist()
        compose.onNodeWithText("已在队列").performClick()
        assertEquals(ExIntent.ToggleQueue, intents.last())
    }

    @Test
    fun player_renders_expressive_style_and_transport_dispatches_intents() {
        launch(baseState().copy(view = ExView.Player, playerStyle = ExPlayerStyle.Expressive))
        compose.onNodeWithText("正在播放").assertExists()
        compose.onNodeWithText(eps[0].episode.title, substring = true).assertExists()

        compose.onNodeWithContentDescription("前进 30 秒").performClick()
        assertEquals(ExIntent.SkipBy(30), intents.last())
        compose.onNodeWithContentDescription("后退 15 秒").performClick()
        assertEquals(ExIntent.SkipBy(-15), intents.last())
        // 表现力样式：快捷胶囊排（倍速循环直达 CycleSpeed）+ 顶栏队列/文字稿入口；底排 FootRow 也有倍速，取首个胶囊
        compose.onAllNodesWithText("倍速 1.0×")[0].performClick()
        assertEquals(ExIntent.CycleSpeed, intents.last())
        compose.onNodeWithContentDescription("播放队列").performClick()
        assertEquals(ExIntent.OpenQueue, intents.last())
        // 关掉队列 Sheet 再点顶栏文字稿入口（否则点到的是 Sheet 遮罩）
        compose.runOnIdle { state = state.copy(sheet = ExSheet.None) }
        compose.onNodeWithContentDescription("字幕与文字稿").performClick()
        assertEquals(ExIntent.OpenTranscript, intents.last())
        assertEquals(ExView.Transcript, state.view)
    }

    @Test
    fun player_skip_steps_follow_settings_in_expressive_style() {
        launch(
            baseState().copy(
                view = ExView.Player,
                playerStyle = ExPlayerStyle.Expressive,
                seekBackSec = 10,
                seekForwardSec = 20,
            )
        )
        compose.onNodeWithContentDescription("前进 20 秒").performClick()
        assertEquals(ExIntent.SkipBy(20), intents.last())
        compose.onNodeWithContentDescription("后退 10 秒").performClick()
        assertEquals(ExIntent.SkipBy(-10), intents.last())
    }

    @Test
    fun sleep_timer_label_shows_in_player_foot_and_features_sheet() {
        // 「播完本集」这类非分钟档位也要原样显示，不再只剩「睡眠定时」
        launch(baseState().copy(view = ExView.Player, playerStyle = ExPlayerStyle.Expressive, sleepLabel = "播完本集"))
        compose.onAllNodesWithText("播完本集")[0].performClick()
        assertEquals(ExIntent.ToggleSleepTimer, intents.last())

        compose.runOnIdle { state = state.copy(sheet = ExSheet.Features) }
        compose.onAllNodesWithText("播完本集")[0].assertExists()
        compose.onAllNodesWithText("睡眠定时").assertCountEquals(0)
    }

    @Test
    fun player_classic_five_key_transport_dispatches_prev_next() {
        launch(baseState().copy(view = ExView.Player, playerStyle = ExPlayerStyle.Classic))
        compose.onNodeWithContentDescription("上一集").performClick()
        assertEquals(ExIntent.PrevEpisode, intents.last())
        compose.onNodeWithContentDescription("下一集").performClick()
        assertEquals(ExIntent.NextEpisode, intents.last())
    }

    @Test
    fun player_four_styles_all_render_and_immersive_hides_top_bar_titles() {
        launch(baseState().copy(view = ExView.Player))
        for (style in ExPlayerStyle.entries) {
            compose.runOnIdle { state = state.copy(playerStyle = style) }
            compose.onNodeWithContentDescription("收起播放页").assertExists()
            compose.onNodeWithText(eps[0].episode.title, substring = true).assertExists()
            if (style == ExPlayerStyle.Immersive) {
                // 沉浸样式顶栏是 plain：不显示「正在播放」标题与文字稿入口
                compose.onAllNodesWithText("正在播放").assertCountEquals(0)
                compose.onAllNodesWithContentDescription("字幕与文字稿").assertCountEquals(0)
            } else if (style == ExPlayerStyle.AppleMusic) {
                // Apple Music 风没有顶栏标题，文字稿入口在底部停靠行
                compose.onAllNodesWithText("正在播放").assertCountEquals(0)
                compose.onNodeWithContentDescription("字幕与文字稿").assertExists()
            } else {
                compose.onNodeWithText("正在播放").assertExists()
                compose.onNodeWithContentDescription("字幕与文字稿").assertExists()
            }
        }
    }

    @Test
    fun transcript_shows_current_line_seeks_and_switches_language() {
        launch(baseState().copy(view = ExView.Transcript))
        compose.onNodeWithText("字幕与文字稿").assertExists()
        val first = eps[0].transcript[0]
        compose.onNodeWithText(first.en, substring = true).assertExists()

        // 点当前句 → 按该句起始时间跳转
        compose.onNodeWithText(first.en, substring = true).performClick()
        assertEquals(ExIntent.Seek(first.startMs), intents.last())

        // 字幕语言收进「更多 › 阅读 › 双语译文 / 译文排版」，顶栏不再挤第二排 chip
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNodeWithText("译文排版").performClick()
        assertEquals(ExIntent.SetTrLang(ExTrLang.Zh), intents.last())
        compose.onNodeWithContentDescription("关闭更多").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(first.zh, substring = true).assertExists()

        // 进专注模式 / 退出
        compose.onNodeWithContentDescription("全屏专注").performClick()
        assertEquals(ExIntent.SetTrFocus(true), intents.last())
        compose.onNodeWithContentDescription("退出专注").assertExists()
        compose.onNodeWithContentDescription("退出专注").performClick()
        assertEquals(ExIntent.SetTrFocus(false), intents.last())

        compose.onNodeWithContentDescription("返回正在播放").performClick()
        assertEquals(ExIntent.CloseTranscript, intents.last())
    }

    @Test
    fun transcript_empty_state_distinguishes_loading_from_no_content() {
        val noLines = eps.mapIndexed { i, e -> if (i == 0) e.copy(transcript = emptyList()) else e }
        launch(baseState().copy(view = ExView.Transcript, episodes = noLines, transcriptLoading = true))
        compose.onNodeWithTag("ex-skeleton").assertExists()

        compose.runOnIdle { state = state.copy(transcriptLoading = false) }
        compose.onNodeWithText("暂无文字稿").assertExists()
        compose.onNodeWithTag("ex-skeleton").assertDoesNotExist()
    }

    @Test
    fun music_lyrics_page_applies_lyric_style_and_offers_reload_on_empty() {
        val base = eps[0]
        val musicEp = base.copy(
            episode = base.episode.copy(id = "music:test", title = "晴天"),
            show = base.show.copy(name = "周杰伦"),
        )
        val musicExtras = ExUiExtras(
            mediaPlayMode = MediaPlayMode.ORDER,
            lyricStyle = ExLyricStyle.Classic,
        )
        launch(
            baseState().copy(
                episodes = listOf(musicEp),
                queue = listOf(musicEp),
                nowPlayingId = "music:test",
                view = ExView.Transcript,
                extras = musicExtras,
            )
        )
        // 歌曲歌词使用「歌词」标题和真实歌名，不再复用播客的「字幕与文字稿」。
        compose.onNodeWithText("歌词").assertExists()
        compose.onAllNodesWithText("字幕与文字稿").assertCountEquals(0)
        val first = musicEp.transcript.first()
        compose.onNodeWithText(first.en, substring = true).assertExists()
        // 经典歌词样式展示左侧时间列。
        compose.onNodeWithText(ExFormat.clock(first.startMs)).assertExists()

        // 无歌词：保留「暂无歌词」并给出重新匹配入口。
        compose.runOnIdle {
            state = state.copy(
                episodes = listOf(musicEp.copy(transcript = emptyList())),
                queue = listOf(musicEp.copy(transcript = emptyList())),
            )
        }
        compose.onNodeWithText("暂无歌词").assertExists()
        compose.onNodeWithText("重新匹配").performClick()
        assertEquals(ExIntent.ReloadTranscript, intents.last())
    }

    @Test
    fun settings_glass_look_slider_drives_preview_and_remembers_across_switch() {
        launch(baseState().copy(view = ExView.Settings, glass = true, glassStrength = 100))
        openSettingsPage("外观与主题")
        compose.onNodeWithText("液态玻璃外观").assertExists()
        // 着色端：右侧档位名与滑杆右端标签都是「着色」；左端是「清透」。
        compose.onAllNodesWithText("着色").assertCountEquals(2)
        compose.onNodeWithText("清透").assertExists()
        compose.onNodeWithContentDescription("液态玻璃外观")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "100%"))
        compose.onNodeWithContentDescription("液态玻璃外观预览").assertExists()

        // 滑块走读屏进度语义（SetProgress）也按中点 ±5% 吸附：52 → 50（标准外观），并回写界面态与样张读数。
        compose.onNodeWithContentDescription("液态玻璃外观")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(52f) }
        assertEquals(ExIntent.SetGlassStrength(50), intents.last())
        assertEquals(50, state.glassStrength)
        compose.onNodeWithContentDescription("液态玻璃外观")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "50%"))
        compose.onAllNodesWithText("标准").assertCountEquals(2) // 右侧读数「标准」+ 滑杆中点可点的「标准」复位刻度
        compose.onNodeWithContentDescription("恢复标准液态玻璃（50%）").assertExists()
        compose.onAllNodesWithText("着色").assertCountEquals(1)

        // 关掉液态玻璃：外观控件收起，但原值保留；重新打开后恢复 50% 与预览。
        compose.onNodeWithText("液态玻璃").performClick()
        compose.waitForIdle()
        assertEquals(ExIntent.SetGlass(false), intents.last())
        assertFalse(state.glass)
        compose.onAllNodesWithContentDescription("液态玻璃外观").assertCountEquals(0)
        assertEquals(50, state.glassStrength)

        compose.onNodeWithText("液态玻璃").performClick()
        compose.waitForIdle()
        assertTrue(state.glass)
        compose.onNodeWithContentDescription("液态玻璃外观").assertExists()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "50%"))
    }

        @Test
    fun settings_renders_real_items_and_dispatches_appearance_style_switches_and_exit() {
        launch(baseState().copy(view = ExView.Settings))
        // 主页：9 个分组入口 + 当前值摘要，首屏不再堆开关墙。
        listOf("外观与主题", "播放与字幕", "功能模块", "通知与下载", "订阅与网络", "AI 与转写", "数据与备份", "插件", "关于").forEach {
            compose.onNodeWithContentDescription("打开$it").assertExists()
        }
        compose.onNodeWithText("外观模式").assertDoesNotExist()

        // 外观与主题：外观模式 / 玻璃与动效；播放页样式已迁入「我的主题」。
        openSettingsPage("外观与主题")
        compose.onNodeWithText("外观模式").assertExists()
        compose.onNodeWithText("封面动态取色").assertExists()
        compose.onNodeWithText("液态玻璃").assertExists()
        compose.onNodeWithText("界面动效").assertExists()
        compose.onNodeWithText("拟物动效").assertExists()
        compose.onNodeWithText("播放页样式").assertDoesNotExist()
        compose.onNodeWithText("亮色").performClick()
        assertEquals(ExIntent.SetAppearance(ExAppearance.Light), intents.last())
        assertEquals(ExAppearance.Light, state.appearance)
        // 外观页面开关：封面动态取色 / 液态玻璃 / 界面动效 / 拟物动效 / 高对比度 / E-Ink 模式
        compose.onAllNodes(isToggleable()).assertCountEquals(6)
        compose.onNodeWithText("封面动态取色").performClick()
        assertEquals(ExIntent.SetDynamicColor(false), intents.last())
        compose.onNodeWithText("液态玻璃").performClick()
        assertEquals(ExIntent.SetGlass(false), intents.last())
        compose.onNodeWithText("界面动效").performClick()
        assertEquals(ExIntent.SetMotion(false), intents.last())
        compose.onNodeWithText("拟物动效").performClick()
        assertEquals(ExIntent.SetMatter(true), intents.last())

        // 我的主题：播放页样式 / 歌词样式改为在线仓库预览图卡片，点卡片才下载到本地并应用。
        val playerPackages = ExPlayerStyle.entries.associate { style ->
            val raw = """{"schema":1,"kind":"player","id":"${style.galleryId()}","name":"${style.label}","style":"${style.galleryId()}"}"""
            style.galleryId() to raw
        }
        val lyricPackages = ExLyricStyle.entries.associate { style ->
            val raw = """{"schema":1,"kind":"lyric","id":"${style.galleryId()}","name":"${style.label}","style":"${style.galleryId()}"}"""
            style.galleryId() to raw
        }
        val galleryItems = ExPlayerStyle.entries.map { style ->
            val id = style.galleryId()
            GalleryItem(
                kind = GalleryKind.Player, id = id, name = style.label, version = 1,
                preview = "previews/player/$id.webp.json",
                download = "packages/player/$id.json",
                size = playerPackages.getValue(id).toByteArray().size.toLong(),
            )
        } + ExLyricStyle.entries.map { style ->
            val id = style.galleryId()
            GalleryItem(
                kind = GalleryKind.Lyric, id = id, name = style.label, version = 1,
                preview = "previews/lyric/$id.webp.json",
                download = "packages/lyric/$id.json",
                size = lyricPackages.getValue(id).toByteArray().size.toLong(),
            )
        }
        val previews = emptyMap<String, ImageBitmap>()
        val requests = mutableListOf<String>()
        val fakeFetcher = object : GalleryFetcher {
            override suspend fun fetch(path: String, maxBytes: Long): ByteArray {
                requests += path
                val id = path.substringAfterLast('/').removeSuffix(".json")
                val raw = if (path.startsWith("packages/player/")) playerPackages[id] else lyricPackages[id]
                return raw?.toByteArray() ?: error("unexpected path $path")
            }
        }
        compose.runOnIdle {
            RemoteGalleryStore.seedForTest(RuntimeEnvironment.getApplication(), galleryItems, previews)
            RemoteGalleryStore.fetcher = fakeFetcher
        }
        compose.onNodeWithText("我的主题").scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("播放页样式").assertExists()
        ExPlayerStyle.entries.forEach { style ->
            compose.onNodeWithTag("ex-gallery-player-${style.galleryId()}").scrollIntoSafeZone().assertExists()
            compose.onNodeWithTag("ex-gallery-preview-player-${style.galleryId()}", useUnmergedTree = true).assertExists()
        }
        compose.onNodeWithTag("ex-gallery-player-circle").scrollIntoSafeZone().performClick()
        compose.waitUntil(5_000) { RemoteGalleryStore.state.selectedPlayerId == "circle" }
        assertEquals(ExPlayerStyle.Circle, RemoteGalleryStore.state.playerPreset?.style)
        compose.onNodeWithContentDescription("使用中：圆封面").assertExists()

        // 歌词样式：远程预览卡（跟随播放器 + 五种预设），点击下载并切换。
        compose.onNodeWithText("歌词样式").scrollIntoSafeZone().assertExists()
        ExLyricStyle.entries.forEach { style ->
            compose.onNodeWithTag("ex-gallery-lyric-${style.galleryId()}").scrollIntoSafeZone().assertExists()
            compose.onNodeWithTag("ex-gallery-preview-lyric-${style.galleryId()}", useUnmergedTree = true).assertExists()
        }
        compose.onNodeWithTag("ex-gallery-lyric-expressive").scrollIntoSafeZone()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) { RemoteGalleryStore.state.selectedLyricId == "expressive" }
        assertEquals(ExLyricStyle.Expressive, RemoteGalleryStore.state.lyricPreset?.style)
        compose.onNodeWithContentDescription("返回").scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("返回").scrollIntoSafeZone().performClick()
        compose.waitForIdle()

        // 播放与字幕：播放偏好开关 + 倍速 / 睡眠 / 快退快进 + 字幕样式 + 广告跳过。
        openSettingsPage("播放与字幕")
        listOf("自动连播下一集", "无缝接续（跳过片尾）", "跳过片头", "音量均衡", "静音跳过", "睡眠淡出").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        compose.onNodeWithText("默认倍速").assertExists()
        compose.onNodeWithText("1.5×").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetSpeed(1.5f), intents.last())
        compose.onNodeWithText("睡眠定时").scrollIntoSafeZone()
        compose.onNodeWithText("15 分钟").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetSleepKey("15"), intents.last())
        compose.onNodeWithText("45 秒").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetSeekForward(45), intents.last())
        compose.onAllNodesWithText("30 秒").assertCountEquals(2)
        compose.onAllNodesWithText("30 秒")[0].scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetSeekBack(30), intents.last())
        compose.onAllNodesWithText("30 秒")[1].scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetSeekForward(30), intents.last())
        compose.onNodeWithText("跳过级别").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("广告 + 推广").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("广告 + 推广 + 寒暄").assertExists()
        compose.onNodeWithText("仅广告").scrollIntoSafeZone()
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.SetSkipLevel(SkipLevel.Ads), intents.last())
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitForIdle()

        // 功能模块：9 个模块开关集中一页。
        openSettingsPage("功能模块")
        compose.onAllNodes(isToggleable()).assertCountEquals(9)
        compose.onNodeWithText("文字稿与字幕").performClick()
        assertEquals(ExIntent.SetModuleTranscript(false), intents.last())
        compose.onNodeWithText("学习卡片").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetPluginCards(false), intents.last())
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitForIdle()

        // 通知与下载：定时刷新 / 立即刷新 / 收件箱。
        openSettingsPage("通知与下载")
        compose.onNodeWithText("定时刷新订阅").assertExists()
        compose.onNodeWithText("每 6 小时").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetRefreshHours(6), intents.last())
        compose.onNodeWithText("立即刷新全部订阅").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.RefreshFeedsNow, intents.last())
        compose.onNodeWithText("新单集进收件箱").performClick()
        assertEquals(ExIntent.SetAutoInbox(false), intents.last())
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitForIdle()

        // AI 与转写：实时识别开关与提前量。
        openSettingsPage("AI 与转写")
        compose.onNodeWithText("在线模型").assertExists()
        compose.onNodeWithText("离线语音转写").assertExists()
        compose.onNodeWithText("实时识别").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetModuleLiveAsr(false), intents.last())
        compose.onNodeWithText("实时字幕提前量").scrollIntoSafeZone().assertExists()
        compose.onAllNodesWithText("15 秒").onFirst().performClick()
        assertEquals(ExIntent.SetAdvanceSecs(15), intents.last())
        compose.onNodeWithText("跟随播放").performClick()
        assertEquals(ExIntent.SetAdvanceSecs(0), intents.last())
    }

@Test
    fun settings_ai_model_card_saves_masked_key_switches_model_tests_and_clears() {
        launch(baseState().copy(view = ExView.Settings))
        openSettingsPage("AI 与转写")
        // 页面很长，底部还压着悬浮迷你条 + 导航：先把滚动贴到最后一个块，在线模型卡片整张落在安全区内再点。
        fun toEnd() {
            scrollSettingsToBottom()
        }
        toEnd()
        compose.onNodeWithText("在线模型").assertExists()
        compose.onNodeWithText("未配置在线模型").assertExists()

        // 空输入：保存按钮禁用，点了也不派发；测试连接仍派发（由 VM / 预览给出未配置结果）
        compose.onAllNodesWithText("保存")[0].scrollIntoSafeZone().performClick()
        assertTrue(intents.none { it == ExIntent.SaveAiKey })
        compose.onNodeWithText("测试连接").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.TestAiConnection, intents.last())
        compose.onNodeWithText("先保存 Gemini API Key").assertExists()

        // 输入密钥 → 保存：状态行只露末四位 + 模型名，草稿清空，出现「清除密钥」
        compose.onNodeWithContentDescription("Gemini API Key").scrollIntoSafeZone().performTextInput("AIzaSyD1234567890abcd")
        assertEquals(ExIntent.SetAiKeyInput("AIzaSyD1234567890abcd"), intents.last())
        compose.onAllNodesWithText("保存")[0].scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SaveAiKey, intents.last())
        assertTrue(state.aiConfigured)
        compose.onNodeWithText("已配置 · …abcd · gemini-2.5-flash").assertExists()
        compose.onNodeWithText("清除密钥").assertExists()

        // 切模型芯片 → 旧测试结果清掉，再测回执带新模型名
        compose.onNodeWithText("gemini-2.5-pro").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetAiModel("gemini-2.5-pro"), intents.last())
        assertEquals("gemini-2.5-pro", state.aiModel)
        toEnd()
        compose.onNodeWithText("测试连接").scrollIntoSafeZone().performClick()
        toEnd()
        compose.onNodeWithText("连接成功 · gemini-2.5-pro").assertExists()

        // 清除密钥 → 回未配置，输入与结果清空，模型选择保留
        compose.onNodeWithText("清除密钥").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ClearAiKey, intents.last())
        toEnd()
        // 清空输入框与结果，状态行回到「未配置在线模型」，模型选择保留
        compose.onNodeWithText("未配置在线模型").assertExists()
        compose.onNodeWithText("连接成功 · gemini-2.5-pro").assertDoesNotExist()
        compose.onNodeWithText("gemini-2.5-flash").assertExists()
        compose.onNodeWithText("gemini-2.5-pro").assertExists()
    }

    @Test
    fun settings_cache_card_shows_disk_usage_and_clears_all_caches() {
        launch(
            baseState().copy(
                view = ExView.Settings,
                transcriptCacheFiles = 12,
                transcriptCacheBytes = 3_481_600L, // 3.3 MB
                coverCacheFiles = 48,
                coverCacheBytes = 9_437_184L, // 9.0 MB
            )
        )
        openSettingsPage("数据与备份")
        fun toEnd() {
            scrollSettingsToBottom()
        }
        toEnd()
        // 占用读数与经典「缓存」面板同一套字节格式化（B / KB / MB / GB）
        compose.onNodeWithText("文字稿 / 译文缓存").assertExists()
        compose.onNodeWithText("12 个 · 3.3 MB").assertExists()
        compose.onNodeWithText("封面临时文件").assertExists()
        compose.onNodeWithText("48 张 · 9.0 MB").assertExists()

        // 清空缓存 → 派发意图，预览按同一口径归零
        compose.onNodeWithText("清空缓存").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ClearAllCaches, intents.last())
        compose.onNodeWithText("0 个 · 0 B").assertExists()
        compose.onNodeWithText("0 张 · 0 B").assertExists()
    }

    @Test
    fun settings_data_card_exports_imports_and_wipe_needs_second_confirm() {
        launch(
            baseState().copy(
                view = ExView.Settings,
                exportProgressCount = 3,
                exportListenDays = 14,
                exportNotesCount = 4,
                exportBookmarksCount = 6,
            )
        )
        openSettingsPage("数据与备份")
        fun toEnd() {
            scrollSettingsToBottom()
        }
        toEnd()
        // 三种导出 + 导入：读数与经典「数据管理」同口径
        compose.onNodeWithText("导出全部数据").assertExists()
        compose.onNodeWithText("3 集进度").assertExists()
        compose.onNodeWithText("收听记录 CSV").assertExists()
        compose.onNodeWithText("14 天").assertExists()
        compose.onNodeWithText("笔记与书签 Markdown").assertExists()
        compose.onNodeWithText("4 笔记 · 6 书签").assertExists()
        compose.onNodeWithText("导出全部数据").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ExportAllData, intents.last())
        compose.onNodeWithText("收听记录 CSV").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ExportListenCsv, intents.last())
        compose.onNodeWithText("笔记与书签 Markdown").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ExportNotesMd, intents.last())
        compose.onNodeWithText("导入数据并合并").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ImportData, intents.last())

        // 清除收听记录：先出二次确认，取消不执行；确认才发 ConfirmWipe
        compose.onNodeWithText("清除收听记录").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.RequestWipe("listen"), intents.last())
        compose.onNodeWithText("将清除全部收听进度与统计。").assertExists()
        compose.onNodeWithText("取消").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.CancelWipe, intents.last())
        assertNull(state.wipeConfirm)

        // 清除全部数据：确认按钮带「全部数据」文案，确认后回到选择态
        compose.onNodeWithText("清除全部数据").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.RequestWipe("all"), intents.last())
        compose.onNodeWithText("将清空全部本地数据，且无法恢复；应用会立即重启。").assertExists()
        compose.onNodeWithText("确认清除全部数据").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ConfirmWipe, intents.last())
        assertNull(state.wipeConfirm)
        compose.onNodeWithText("清除全部数据").assertExists()
    }

    @Test
    fun settings_sync_card_configures_webdav_and_runs_sync() {
        launch(baseState().copy(view = ExView.Settings))
        openSettingsPage("数据与备份")
        fun toEnd() {
            scrollSettingsToBottom()
        }
        toEnd()
        // 初始：自动备份关 / 同步关 / WebDAV 未配置 / 从未同步
        compose.onNodeWithText("自动备份").assertExists()
        compose.onNodeWithText("跨设备同步").assertExists()
        compose.onNodeWithText("WebDAV 配置").assertExists()
        compose.onNodeWithText("未配置").assertExists()
        compose.onNodeWithText("立即同步").assertExists()
        compose.onNodeWithText("尚未同步").assertExists()

        // 自动备份开关
        compose.onNodeWithText("自动备份").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetAutoBackup(true), intents.last())
        assertTrue(state.autoBackup)

        // 未配置时打开跨设备同步：派发意图但不打开开关，配置区展开并提示
        compose.onNodeWithText("跨设备同步").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetSyncEnabled(true), intents.last())
        assertFalse(state.syncEnabled)
        assertTrue(state.webDavExpanded)
        // 配置区展开：地址 / 用户名 / 应用密码三个输入框
        compose.onNodeWithContentDescription("WebDAV 地址").scrollIntoSafeZone().performTextInput("https://dav.example.com/backup")
        assertEquals(ExIntent.SetWebDavUrl("https://dav.example.com/backup"), intents.last())
        compose.onNodeWithContentDescription("WebDAV 用户名").scrollIntoSafeZone().performTextInput("yu")
        assertEquals(ExIntent.SetWebDavUser("yu"), intents.last())
        compose.onNodeWithContentDescription("WebDAV 应用密码").scrollIntoSafeZone().performTextInput("app-pass-1234")
        assertEquals(ExIntent.SetWebDavPass("app-pass-1234"), intents.last())
        // 页面里有两个「保存」（在线模型密钥 / WebDAV 配置），后者在树序靠后
        compose.onAllNodesWithText("保存")[0].scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SaveWebDavConfig, intents.last())
        assertTrue(state.webDavConfigured)
        assertFalse(state.webDavExpanded)

        // 配置成功：标签显示主机名，密码留空不改占位；再开同步开关生效
        toEnd()
        compose.onNodeWithText("dav.example.com").assertExists()
        compose.onNodeWithText("跨设备同步").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetSyncEnabled(true), intents.last())
        assertTrue(state.syncEnabled)
        // 立即同步 → 派发 SyncNow，状态行写回同步消息
        compose.onNodeWithText("立即同步").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SyncNow, intents.last())
        toEnd()
        compose.onNodeWithText("远端为空，已上传本机数据").assertExists()
    }

    @Test
    fun settings_subscriptions_card_opml_external_feeds_and_net_route() {
        launch(
            baseState().copy(
                view = ExView.Settings,
                subscriptionsCount = 3,
                externalFeeds = listOf(
                    ExFeedRow("https://feeds.example.com/rss.xml", "示例节目", "已解析"),
                    ExFeedRow("https://bad.example.com/x.xml", "bad.example.com", "失败", error = "timed out"),
                ),
                externalFeedCount = 2,
                builtInShows = listOf(
                    ExSettingsShow("s1", "节目一", subscribed = true),
                    ExSettingsShow("s2", "节目二", subscribed = false),
                ),
                proxyMode = "direct",
                proxyLabel = "直连",
            )
        )
        openSettingsPage("订阅与网络")
        fun toEnd() {
            scrollSettingsToBottom()
        }
        toEnd()
        // OPML 导入导出与内置节目订阅
        compose.onNodeWithText("导出 OPML").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("3 个节目").assertExists()
        compose.onNodeWithText("导出 OPML").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ExportOpml, intents.last())
        compose.onNodeWithText("导入 OPML").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ImportOpml, intents.last())
        compose.onNodeWithText("内置节目订阅").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("1/2").assertExists()
        compose.onNodeWithText("内置节目订阅").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ToggleBuiltInShows, intents.last())
        // 展开内置节目：未订阅行可点 → ToggleSubscribe，计数与订阅态同步
        compose.onNodeWithText("节目二").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ToggleSubscribe("s2"), intents.last())
        compose.onNodeWithText("2/2").assertExists()
        compose.onAllNodesWithText("已订阅").assertCountEquals(2)

        // 外部 RSS 源：已有列表（名称 / 状态 / 失败原因），刷新与移除
        compose.onNodeWithText("示例节目").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("已解析").assertExists()
        compose.onNodeWithText("失败原因：timed out").assertExists()
        compose.onAllNodesWithText("刷新")[0].scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.RefreshFeed("https://feeds.example.com/rss.xml"), intents.last())
        compose.onAllNodesWithText("移除")[0].scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.RemoveFeed("https://feeds.example.com/rss.xml"), intents.last())
        assertEquals(1, state.externalFeeds.size)

        // 添加外部源：输入 → 添加 → 入列，草稿清空
        compose.onNodeWithContentDescription("外部 RSS 地址").scrollIntoSafeZone()
            .performTextInput("https://new.example.com/feed.xml")
        assertEquals(ExIntent.SetSettingsFeedInput("https://new.example.com/feed.xml"), intents.last())
        compose.onNodeWithText("添加").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.AddSettingsFeed, intents.last())
        assertEquals("", state.settingsFeedInput)
        assertEquals(2, state.externalFeeds.size)

        // 代理与镜像：直连 → 走系统代理 → 自建镜像（镜像未配置时不生效）→ 保存镜像地址后生效
        compose.onNodeWithText("直连").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("走系统代理").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetNetMode("system"), intents.last())
        assertEquals("system", state.proxyMode)
        compose.onNodeWithText("自建镜像").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetNetMode("mirror"), intents.last())
        assertEquals("system", state.proxyMode)
        compose.onNodeWithContentDescription("镜像网关地址").scrollIntoSafeZone()
            .performTextInput("https://mirror.example.com/{url}")
        assertEquals(ExIntent.SetMirrorInput("https://mirror.example.com/{url}"), intents.last())
        // 页面里有两个「保存」（在线模型 / 镜像网关；WebDAV 配置未展开）
        compose.onAllNodesWithText("保存")[0].scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SaveMirrorBase, intents.last())
        assertEquals("mirror", state.proxyMode)
        assertEquals("https://mirror.example.com/{url}", state.mirrorBase)
        compose.onNodeWithText("当前：自建镜像").assertExists()
    }

    @Test
    fun settings_plugin_repo_lists_adds_and_removes_extra_repository() {
        val app = RuntimeEnvironment.getApplication()
        launch(baseState().copy(view = ExView.Settings, cardsEnabled = true, extras = ExUiExtras()))
        openSettingsPage("插件")
        val custom = "https://github.com/owner/extra-plugins"
        compose.onNodeWithTag("ex-plugin-repo-row-0").scrollIntoSafeZone().assertExists()
        compose.onNodeWithContentDescription("插件仓库地址").scrollIntoSafeZone()
            .performTextInput(custom)
        compose.onNodeWithText("添加").scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        assertEquals(listOf("https://github.com/lzoreal/MyTranscript-Plugins", custom), com.myt.cover.plugin.PluginRepoStore.pluginRepos(app))
        compose.onNodeWithTag("ex-plugin-repo-row-1").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText(custom).assertExists()
        // 上移 / 下移调整仓库优先级
        compose.onNodeWithTag("ex-plugin-repo-row-1-up").scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        assertEquals(listOf(custom, "https://github.com/lzoreal/MyTranscript-Plugins"), com.myt.cover.plugin.PluginRepoStore.pluginRepos(app))
        compose.onNodeWithTag("ex-plugin-repo-row-0-down").scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        assertEquals(listOf("https://github.com/lzoreal/MyTranscript-Plugins", custom), com.myt.cover.plugin.PluginRepoStore.pluginRepos(app))
        // 移除追加的仓库，列表恢复默认单仓库
        compose.onNode(hasText("移出") and hasAnyAncestor(hasTestTag("ex-plugin-repo-row-1")))
            .scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        assertEquals(listOf("https://github.com/lzoreal/MyTranscript-Plugins"), com.myt.cover.plugin.PluginRepoStore.pluginRepos(app))
        compose.onNodeWithTag("ex-plugin-repo-row-1").assertDoesNotExist()
    }

    @Test
    fun settings_plugin_repo_shows_update_when_catalog_version_is_newer() {
        val app = RuntimeEnvironment.getApplication()
        com.myt.cover.plugin.PluginRepoStore.seedForTest(
            app,
            catalog = listOf(
                com.myt.cover.plugin.PluginRepoItem(
                    id = "music-home",
                    name = "音乐首页",
                    version = "v0.9.0",
                    download = "packages/music-home.zip",
                    preview = "previews/music-home.webp",
                )
            ),
            installedIds = setOf("music-home"),
            installedVersions = mapOf("music-home" to "v0.7.0"),
            failedRepos = listOf("https://mirror.example.com/plugins"),
        )
        launch(baseState().copy(view = ExView.Settings, cardsEnabled = true, extras = ExUiExtras()))
        openSettingsPage("插件")
        compose.onNodeWithText("音乐首页 · v0.9.0").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("可更新").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("已安装").assertDoesNotExist()
        compose.onNodeWithText("1 个仓库未连接，已用缓存").scrollIntoSafeZone().assertExists()
    }

    @Test
    fun settings_theme_repo_lists_adds_and_removes_extra_repository() {
        val app = RuntimeEnvironment.getApplication()
        launch(baseState().copy(view = ExView.Settings))
        openSettingsPage("外观与主题")
        compose.onNodeWithText("我的主题").scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        val custom = "https://github.com/owner/extra-themes"
        compose.onNodeWithTag("ex-theme-repo-row-0").scrollIntoSafeZone().assertExists()
        compose.onNodeWithContentDescription("主题仓库地址").scrollIntoSafeZone()
            .performTextInput(custom)
        compose.onNodeWithText("添加").scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        assertEquals(listOf("https://github.com/lzoreal/MyTranscript-Themes", custom), RemoteGalleryStore.themeRepos(app))
        compose.onNodeWithTag("ex-theme-repo-row-1").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText(custom).assertExists()
        compose.onNodeWithTag("ex-theme-repo-row-1-up").scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        assertEquals(listOf(custom, "https://github.com/lzoreal/MyTranscript-Themes"), RemoteGalleryStore.themeRepos(app))
        compose.onNodeWithTag("ex-theme-repo-row-0-down").scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        assertEquals(listOf("https://github.com/lzoreal/MyTranscript-Themes", custom), RemoteGalleryStore.themeRepos(app))
        compose.onNode(hasText("移出") and hasAnyAncestor(hasTestTag("ex-theme-repo-row-1")))
            .scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        assertEquals(listOf("https://github.com/lzoreal/MyTranscript-Themes"), RemoteGalleryStore.themeRepos(app))
        compose.onNodeWithTag("ex-theme-repo-row-1").assertDoesNotExist()
    }

    @Test
    fun settings_plugin_card_repo_and_installed_plugin_controls() {
        launch(
            baseState().copy(
                view = ExView.Settings,
                cardsEnabled = true,
                extras = ExUiExtras(),
                installedPlugins = listOf(
                    ExInstalledPlugin("p1", "朗读卡片", "1.0.0", enabled = true, capabilities = "读取当前单集文字稿"),
                    ExInstalledPlugin("p2", "笔记导出", "0.9.0", enabled = false, capabilities = ""),
                ),
            )
        )
        openSettingsPage("插件")
        scrollSettingsToBottom()
        // 内置插件入口：文字稿库 / 打开学习卡片；不再提供外部音源文件导入入口
        compose.onNodeWithText("文字稿库").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.OpenBuiltInReader, intents.last())
        compose.onNodeWithText("打开学习卡片").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.OpenPluginCards, intents.last())
        compose.onNodeWithText("安装插件").assertDoesNotExist()
        compose.onNodeWithText("导入洛雪脚本").assertDoesNotExist()
        compose.onNodeWithText("插件仓库").scrollIntoSafeZone().assertExists()

        // 不再提供内置音源管理；音源全部来自插件
        compose.onNodeWithText("内置音源").assertDoesNotExist()
        compose.onNodeWithText("音源页").assertDoesNotExist()

        // 已安装外部插件：版本 / 宿主能力 / 开关 / 移除
        compose.onNodeWithText("已安装插件").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("朗读卡片 · v1.0.0").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("宿主能力：读取当前单集文字稿").assertExists()
        compose.onNodeWithText("朗读卡片 · v1.0.0").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ToggleInstalledPlugin("p1"), intents.last())
        assertFalse(state.installedPlugins.first { it.id == "p1" }.enabled)
        compose.onAllNodesWithText("移除")[0].scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.RemoveInstalledPlugin("p1"), intents.last())
        assertEquals(1, state.installedPlugins.size)
    }

    @Test
    fun settings_plugin_card_hides_entries_of_disabled_modules() {
        launch(baseState().copy(view = ExView.Settings, cardsEnabled = false, moduleTranscript = false, moduleNotes = false))
        openSettingsPage("插件")
        scrollSettingsToBottom()
        compose.onNodeWithText("文字稿库").assertDoesNotExist()
        compose.onNodeWithText("打开学习卡片").assertDoesNotExist()
        compose.onNodeWithText("插件仓库").scrollIntoSafeZone().assertExists()
    }

    @Test
    fun settings_about_card_shows_version_homepage_and_licenses() {
        // 适配器把 BuildConfig.VERSION_NAME 注入 state.appVersion；这里同样注入验证展示
        launch(baseState().copy(view = ExView.Settings, appVersion = BuildConfig.VERSION_NAME))
        openSettingsPage("关于")
        scrollSettingsToBottom()
        compose.onNodeWithText("版本 ${BuildConfig.VERSION_NAME}").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("项目主页").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("在浏览器打开").assertExists()
        compose.onNodeWithText("项目主页").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.OpenProjectHomepage, intents.last())
        compose.onNodeWithText("开源许可").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ToggleLicenses, intents.last())
        assertTrue(state.licensesExpanded)
        compose.onNodeWithText("MIT License", substring = true).assertExists()
        compose.onNodeWithText("· Jetpack Compose / AndroidX / Material 3（Apache-2.0）", substring = true).assertExists()
        compose.onNodeWithText("开源许可").scrollIntoSafeZone().performClick()
        assertFalse(state.licensesExpanded)
        compose.onNodeWithText("MIT License", substring = true).assertDoesNotExist()
    }

    @Test
    fun settings_about_update_checks_and_toggles_auto_check() {
        launch(baseState().copy(view = ExView.Settings))
        openSettingsPage("关于")
        scrollSettingsToBottom()
        compose.onNodeWithText("更新").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("检查更新").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("未检查").assertExists()
        compose.onNodeWithText("检查更新").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.CheckAppUpdate, intents.last())
        compose.onNodeWithText("已是最新").assertExists()
        compose.onNodeWithText("自动检查更新").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetAppUpdateAutoCheck(false), intents.last())
        assertFalse(state.appUpdate.autoCheck)
    }

    @Test
    fun settings_about_available_update_downloads_and_installs() {
        launch(
            baseState().copy(
                view = ExView.Settings,
                extras = ExUiExtras(
                    appUpdate = ExUpdateUi(
                        phase = ExUpdatePhase.Available,
                        version = "0.1.2",
                        notes = "修复播放器若干问题\n优化更新体验",
                        sizeLabel = "24.0 MB",
                    ),
                ),
            )
        )
        openSettingsPage("关于")
        scrollSettingsToBottom()
        compose.onNodeWithText("发现新版本").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("新版本 0.1.2 · 24.0 MB").assertExists()
        compose.onNodeWithText("修复播放器若干问题", substring = true).assertExists()
        compose.onNodeWithText("下载更新").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.DownloadAppUpdate, intents.last())
        compose.onNodeWithText("待安装").assertExists()
        compose.onNodeWithText("安装更新").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.InstallAppUpdate, intents.last())
    }

    @Test
    fun settings_about_update_downloading_shows_progress_and_cancel() {
        launch(
            baseState().copy(
                view = ExView.Settings,
                extras = ExUiExtras(
                    appUpdate = ExUpdateUi(
                        phase = ExUpdatePhase.Downloading,
                        version = "0.1.2",
                        sizeLabel = "24.0 MB",
                        progressLabel = "10.1 MB / 24.0 MB",
                        progress = 0.42f,
                    ),
                ),
            )
        )
        openSettingsPage("关于")
        scrollSettingsToBottom()
        compose.onNodeWithText("下载中 42%").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("10.1 MB / 24.0 MB").assertExists()
        compose.onNodeWithText("取消下载").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.CancelAppUpdateDownload, intents.last())
    }

    @Test
    fun settings_about_update_failures_offer_retry() {
        launch(
            baseState().copy(
                view = ExView.Settings,
                extras = ExUiExtras(
                    appUpdate = ExUpdateUi(
                        phase = ExUpdatePhase.Failed,
                        version = "0.1.2",
                        notes = "修复若干问题",
                        error = "连接超时",
                    ),
                ),
            )
        )
        openSettingsPage("关于")
        scrollSettingsToBottom()
        compose.onNodeWithText("下载失败，点击重试").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("连接超时").assertExists()
        compose.onNodeWithText("重试下载").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.DownloadAppUpdate, intents.last())
    }

    @Test
    fun settings_about_update_check_failure_retries_check() {
        launch(
            baseState().copy(
                view = ExView.Settings,
                extras = ExUiExtras(
                    appUpdate = ExUpdateUi(
                        phase = ExUpdatePhase.Failed,
                        error = "网络错误",
                    ),
                ),
            )
        )
        openSettingsPage("关于")
        scrollSettingsToBottom()
        compose.onNodeWithText("检查失败，点击重试").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("下载更新").assertDoesNotExist()
        compose.onNodeWithText("重试下载").assertDoesNotExist()
        compose.onNodeWithText("检查更新").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.CheckAppUpdate, intents.last())
    }

    @Test
    fun settings_asr_model_card_downloads_and_deletes_local_model() {
        launch(baseState().copy(view = ExView.Settings))
        openSettingsPage("AI 与转写")
        scrollSettingsToBottom()
        compose.onNodeWithText("离线语音转写").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("未下载 · 约 42 MB").assertExists()
        compose.onNodeWithText("下载离线模型").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.DownloadAsrModel, intents.last())
        assertTrue(state.asrModelReady)
        compose.onNodeWithText("已就绪 · 42.0 MB").assertExists()
        compose.onNodeWithText("删除模型").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.DeleteAsrModel, intents.last())
        assertFalse(state.asrModelReady)
        compose.onNodeWithText("未下载 · 约 42 MB").assertExists()
    }

    @Test
    fun settings_asr_model_card_shows_downloading_progress_then_retries_after_error() {
        launch(
            baseState().copy(
                view = ExView.Settings,
                asrModelDownloading = true,
                asrModelStage = "正在下载模型",
                asrModelFraction = 0.42f,
            )
        )
        openSettingsPage("AI 与转写")
        scrollSettingsToBottom()
        compose.onNodeWithText("正在下载模型 · 42%").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("取消下载").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.CancelAsrModelDownload, intents.last())
        // 取消后落到失败态（界面测试 reducer 模拟）：出失败原因与「重试下载模型」
        compose.onNodeWithText("上次下载失败：连接超时").assertExists()
        compose.onNodeWithText("重试下载模型").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.DownloadAsrModel, intents.last())
        assertTrue(state.asrModelReady)
    }

    @Test
    fun settings_subtitle_style_card_changes_reader_font_lead_and_flags() {
        launch(baseState().copy(view = ExView.Settings))
        openSettingsPage("播放与字幕")
        scrollSettingsToBottom()
        compose.onNodeWithText("字幕样式").scrollIntoSafeZone().assertExists()
        // 字号/行距改为自由滑块：0.5sp 与 0.05 倍细粒度，不再局限预设档位。
        compose.onNodeWithContentDescription("字号")
            .scrollIntoSafeZone()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(20.5f) }
        assertEquals(ExIntent.SetReaderFont(20.5f), intents.last())
        assertEquals(20.5f, state.readerFontSp)
        compose.onNodeWithText("20.5 pt").assertExists()
        compose.onNodeWithContentDescription("行距")
            .scrollIntoSafeZone()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1.55f) }
        assertEquals(ExIntent.SetReaderLead(1.55f), intents.last())
        assertEquals(1.55f, state.readerLead, 0.001f)
        compose.onNodeWithText("1.55 倍").assertExists()
        compose.onNodeWithText("双语并排").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetBilingual(false), intents.last())
        assertFalse(state.bilingual)
        compose.onNodeWithText("跟随播放自动滚动").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.ToggleReaderAutoScroll, intents.last())
        assertFalse(state.readerAutoScroll)
    }

        @Test
    fun settings_search_filters_cards_and_clear_button_restores_all() {
        launch(baseState().copy(view = ExView.Settings))
        // 初始：设置主页目录
        compose.onNodeWithContentDescription("打开外观与主题").assertExists()
        compose.onNodeWithContentDescription("搜索设置项").performClick()
        compose.onNodeWithContentDescription("搜索设置项").performTextInput("WebDAV")
        // 搜索直接渲染命中的设置卡：目录隐藏，WebDAV 配置出现
        compose.onNodeWithText("WebDAV 配置").assertExists()
        compose.onNodeWithText("备份与同步").assertExists()
        compose.onNodeWithContentDescription("打开外观与主题").assertDoesNotExist()
        compose.onNodeWithText("关于").assertDoesNotExist()
        // 清除钮恢复设置主页目录
        compose.onNodeWithContentDescription("清除搜索").performClick()
        compose.onNodeWithContentDescription("打开外观与主题").assertExists()
        compose.onNodeWithText("WebDAV 配置").assertDoesNotExist()
        // 按卡内标签命中（大小写不敏感）：gemini → 在线模型卡
        compose.onNodeWithContentDescription("搜索设置项").performTextInput("gemini")
        compose.onNodeWithText("在线模型").assertExists()
        compose.onNodeWithText("外观模式").assertDoesNotExist()
        compose.onNodeWithContentDescription("清除搜索").performClick()
        // 无匹配：空态文案 + 清除搜索按钮
        compose.onNodeWithContentDescription("搜索设置项").performTextInput("zzz不存在")
        compose.onNodeWithText("没有匹配「zzz不存在」的设置项。").assertExists()
        compose.onNodeWithText("外观模式").assertDoesNotExist()
        compose.onNodeWithText("清除搜索").performClick()
        compose.onNodeWithContentDescription("打开外观与主题").assertExists()
        compose.onNodeWithText("没有匹配「zzz不存在」的设置项。").assertDoesNotExist()
    }

    @Test
    fun settings_directory_opens_detail_pages_and_back_returns_home() {
        launch(baseState().copy(view = ExView.Settings))
        // 设置页占满全高：底部 Dock 与迷你条不再压在设置内容上
        compose.onAllNodesWithText("播客").assertCountEquals(0)
        compose.onNodeWithText("外观模式").assertDoesNotExist()
        compose.onNodeWithText("实时识别").assertDoesNotExist()
        // 目录 → 外观与主题
        compose.onNodeWithContentDescription("打开外观与主题").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("外观模式").assertExists()
        // 二级 → 三级「我的主题」
        compose.onNodeWithText("我的主题").scrollIntoSafeZone().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("主题库").assertExists()
        compose.onNodeWithText("导入主题").assertExists()
        // 返回：我的主题 → 外观与主题 → 设置主页
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("外观模式").assertExists()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("打开外观与主题").assertExists()
        // 插件 / 关于直达页
        openSettingsPage("插件")
        compose.onNodeWithText("文字稿库").assertExists()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitForIdle()
        openSettingsPage("关于")
        compose.onNodeWithText("版本 0.1.0").assertExists()
    }

@Test
    fun settings_ai_model_card_offers_all_mainstream_providers() {
        launch(baseState().copy(view = ExView.Settings))
        openSettingsPage("AI 与转写")
        scrollSettingsToBottom()
        compose.onNodeWithText("服务商").assertExists()
        listOf("Gemini", "OpenAI", "Claude", "DeepSeek", "通义千问", "Kimi", "智谱 GLM", "豆包", "OpenRouter", "Groq", "Ollama 本地", "自定义")
            .forEach { label ->
                compose.onNodeWithText(label).scrollIntoSafeZone().assertExists()
            }
        // Gemini 默认仍显示旧占位与密钥可访问性文案
        compose.onNodeWithContentDescription("Gemini API Key").scrollIntoSafeZone().assertExists()
        // 点选 OpenAI 服务商芯片发出切换意图
        compose.onNodeWithText("OpenAI").scrollIntoSafeZone().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.SetAiProvider("openai"), intents.last())
    }

    @Test
    fun settings_ai_model_card_openai_shows_base_url_presets_and_custom_model_input() {
        launch(
            baseState().copy(
                view = ExView.Settings,
                aiConfigured = true,
                aiKeyMask = "已配置 · …1234",
                aiModel = "gpt-4o-mini",
                extras = ExUiExtras(
                    aiProvider = "openai",
                    aiProviderLabel = "OpenAI",
                    aiBaseUrl = "https://api.openai.com/v1",
                    aiModels = AiProviders.byId("openai").models,
                    aiEditableBaseUrl = true,
                    aiCustomModel = true,
                ),
            )
        )
        openSettingsPage("AI 与转写")
        scrollSettingsToBottom()
        compose.onNodeWithText("已配置 · …1234 · gpt-4o-mini").assertExists()
        compose.onNodeWithText("接口地址").scrollIntoSafeZone().assertExists()
        compose.onNodeWithContentDescription("OpenAI 接口地址").scrollIntoSafeZone().performTextReplacement("https://proxy.example.com/v1")
        assertEquals(ExIntent.SetAiBaseUrl("https://proxy.example.com/v1"), intents.last())
        compose.onNodeWithContentDescription("OpenAI API Key").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("粘贴 OpenAI API Key").assertExists()
        // preset 模型芯片仍在，可切换
        compose.onNodeWithText("gpt-4.1").scrollIntoSafeZone().performClick()
        assertEquals(ExIntent.SetAiModel("gpt-4.1"), intents.last())
        // 也可手填自定义模型名
        compose.onNodeWithContentDescription("自定义模型名称").scrollIntoSafeZone().performTextReplacement("my-vllm-model")
        assertEquals(ExIntent.SetAiModelInput("my-vllm-model"), intents.last())
    }

    @Test
    fun settings_ai_model_card_local_provider_hides_clear_key_and_allows_empty_key() {
        launch(
            baseState().copy(
                view = ExView.Settings,
                aiConfigured = true,
                aiKeyMask = "无需密钥",
                aiModel = "qwen3",
                extras = ExUiExtras(
                    aiProvider = "ollama",
                    aiProviderLabel = "Ollama 本地",
                    aiBaseUrl = "http://127.0.0.1:11434/v1",
                    aiModels = AiProviders.byId("ollama").models,
                    aiKeyOptional = true,
                    aiEditableBaseUrl = true,
                    aiCustomModel = true,
                ),
            )
        )
        openSettingsPage("AI 与转写")
        scrollSettingsToBottom()
        compose.onNodeWithText("无需密钥 · qwen3").assertExists()
        compose.onNodeWithText("API Key（可留空）").scrollIntoSafeZone().assertExists()
        compose.onNodeWithText("清除密钥").assertDoesNotExist()
        compose.onNodeWithText("接口地址").scrollIntoSafeZone().assertExists()
    }

    @Test
    fun expressive_chrome_is_dynamic_so_dock_and_mini_react_to_appearance_without_page_switch() {
        var dark by mutableStateOf(true)
        compose.setContent {
            val chrome = ExpressiveChrome(
                palette = ExpressivePalettes.from(0L, 0L, dark = dark, dynamic = false),
                glass = false,
            )
            CompositionLocalProvider(LocalExpressiveChrome provides chrome) {
                // 两个无参颜色参数的可跳过组件，模拟固定在页外的底栏 / 迷你条：
                // 只靠 exPalette() 读取主题，必须在 chrome 变化时原地重组，不能等切页。
                ChromeProbe(tag = "dock")
                ChromeProbe(tag = "mini")
            }
        }
        compose.onNodeWithText("dock:dark").assertExists()
        compose.onNodeWithText("mini:dark").assertExists()
        compose.runOnIdle { dark = false }
        compose.waitForIdle()
        compose.onNodeWithText("dock:light").assertExists()
        compose.onNodeWithText("mini:light").assertExists()
    }
}

@Composable
private fun ChromeProbe(tag: String) {
    val p = exPalette()
    BasicText("$tag:${if (p.dark) "dark" else "light"}")
}

