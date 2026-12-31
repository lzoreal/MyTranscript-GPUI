package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力主题「底栏长按上下文菜单」界面验收（对齐经典 DockMenu）：
 * - 长按底栏「播客 / 电台 / 搜索」标签分别弹出浏览 / 电台 / 搜索菜单；长按迷你胶囊或「全部功能」标签弹「正在播放」菜单（无在播内容时不挂长按）；
 * - 行尾计数（下载完成 N 集 / 队列 N 集 / 收件箱 N 未读 / 最近搜索 N 条）与模块开关（收听统计 / 学习卡片）显隐；
 * - 单集菜单：睡眠定时 / 播放速度 / 收藏 / 播放队列 / 看文字稿 / 分享 / 下载（已下载·下载中只收菜单）/ 视频单集 / 查看节目 / 单集详情；
 * - 直播电台菜单：收藏电台·取消收藏 / 暂停直播·继续直播 / 打开播放页 / 分享电台，标题为「正在直播」；
 * - 任一行先发 CloseDockMenu 再发动作意图；点遮罩层 / 关闭按钮 / 返回键收起菜单。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveDockMenuUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private val videoLabel = if (eps[0].hasVideo) "播放视频" else "视频单集"

    private fun base(
        dockMenu: ExDockMenu? = null,
        episodes: List<ExEpisode> = eps,
        nowPlayingId: String? = "ep-0",
        radioOnAir: ExStation? = null,
        recent: List<String> = listOf("剧本", "排练", "地铁图"),
        downloads: List<ExDownloadItem> = listOf(
            ExDownloadItem("ep-0", eps[0].show, eps[0].episode.title, "42.3 MB · ${eps[0].show.name}", downloading = false, fraction = 0f, done = true),
            ExDownloadItem("ep-1", eps[1].show, eps[1].episode.title, "下载中 35% · ${eps[1].show.name}", downloading = true, fraction = 0.35f, done = false),
        ),
        statsEnabled: Boolean = true,
        cardsEnabled: Boolean = true,
        moduleTranscript: Boolean = true,
        moduleNotes: Boolean = true,
        liked: Boolean = false,
        inQueue: Boolean = false,
        speed: Float = 1f,
        sleepLabel: String? = null,
        isPlaying: Boolean = true,
    ) = ExUiState(
        episodes = episodes,
        queue = eps.take(2),
        nowPlayingId = nowPlayingId,
        positionMs = 60_000L,
        isPlaying = isPlaying,
        dateLabel = "12月26日 星期六",
        searchRecent = recent,
        downloads = downloads,
        inboxUnread = 3,
        radioOnAir = radioOnAir,
        statsEnabled = statsEnabled,
        cardsEnabled = cardsEnabled,
        moduleTranscript = moduleTranscript,
        moduleNotes = moduleNotes,
        liked = liked,
        inQueue = inQueue,
        speed = speed,
        sleepLabel = sleepLabel,
        dockMenu = dockMenu,
    )

    /** 只落与菜单显示相关的状态（开关菜单 / 清空最近搜索 / 收藏切换 / 播放切换），业务跳转意图只记录。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        is ExIntent.OpenDockMenu -> s.copy(dockMenu = i.menu)
        ExIntent.CloseDockMenu -> s.copy(dockMenu = null)
        ExIntent.ClearRecentSearch -> s.copy(dockMenu = null, searchRecent = emptyList())
        is ExIntent.ToggleRadioFavorite -> s.copy(
            dockMenu = null,
            radioOnAir = s.radioOnAir?.let { if (it.id == i.id) it.copy(isFavorite = !it.isFavorite) else it },
        )
        ExIntent.TogglePlay -> s.copy(dockMenu = null, isPlaying = !s.isPlaying)
        else -> s.copy(dockMenu = null)
    }

    private fun launch(initial: ExUiState) {
        state = initial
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

    private fun longClickDock(tag: String) {
        compose.onNodeWithTag(tag).performTouchInput { longClick() }
    }

    private fun hasTexts(vararg labels: String): Boolean =
        labels.all { label -> compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }

    private fun clickRow(vararg parts: String) {
        var matcher: SemanticsMatcher? = null
        for (part in parts) {
            val m = hasText(part)
            matcher = matcher?.and(m) ?: m
        }
        compose.onNode(matcher!!.and(hasClickAction())).performClick()
    }

    @Test
    fun long_press_podcasts_tab_opens_library_menu_with_counts() {
        launch(base())
        longClickDock("ex-dock-podcasts")
        assertEquals(listOf<ExIntent>(ExIntent.OpenDockMenu(ExDockMenu.Library)), intents)
        compose.onNodeWithTag("ex-dock-menu").assertExists()
        assertTrue(hasTexts("浏览", "发现", "排行榜", "本站榜", "下载管理", "1 集", "收听统计", "队列", "2 集", "收件箱", "3 未读", "学习卡片", "插件", videoLabel))
        assertTrue(hasTexts("队列", "2 集"))
    }

    @Test
    fun library_menu_row_closes_menu_then_fires_intent() {
        launch(base(dockMenu = ExDockMenu.Library))
        assertTrue(hasTexts("浏览", "队列", "2 集"))
        clickRow("队列", "2 集")
        assertEquals(listOf<ExIntent>(ExIntent.CloseDockMenu, ExIntent.OpenQueue), intents)
        compose.onNodeWithTag("ex-dock-menu").assertDoesNotExist()
    }

    @Test
    fun library_menu_hides_disabled_modules_and_current_video_without_playing() {
        launch(base(dockMenu = ExDockMenu.Library, nowPlayingId = null, statsEnabled = false, cardsEnabled = false))
        assertTrue(hasTexts("浏览", "发现", "排行榜", "下载管理", "队列", "收件箱"))
        assertTrue(compose.onAllNodesWithText("收听统计").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("学习卡片").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("视频单集").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("播放视频").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun module_off_hides_discover_chart_and_video_rows_plus_dock_tab() {
        launch(base(dockMenu = ExDockMenu.Library).copy(moduleDiscover = false, moduleVideo = false))
        // 发现模块关闭：底栏不再有「发现」格，浏览菜单不再有「发现 / 排行榜」
        compose.onNodeWithTag("ex-dock-discover").assertDoesNotExist()
        assertTrue(compose.onAllNodesWithText("发现").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("排行榜").fetchSemanticsNodes().isEmpty())
        // 视频模块关闭：有在播单集也不显示视频行
        assertTrue(compose.onAllNodesWithText("视频单集").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("播放视频").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun module_off_hides_transcript_entry_in_now_playing_menu() {
        launch(base(dockMenu = ExDockMenu.Player, moduleTranscript = false, moduleNotes = false))
        assertTrue(hasTexts("正在播放", "播放速度", "分享这一集", "查看节目", "单集详情"))
        assertTrue(compose.onAllNodesWithText("看文字稿").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun long_press_radio_tab_opens_radio_menu() {
        launch(base())
        longClickDock("ex-dock-radio")
        assertEquals(listOf<ExIntent>(ExIntent.OpenDockMenu(ExDockMenu.Radio)), intents)
        assertTrue(hasTexts("电台", "播客库", "发现", "排行榜", "收听统计", "下载管理", "学习卡片"))
        assertTrue(compose.onAllNodesWithText("收件箱").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("视频单集").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("播放视频").fetchSemanticsNodes().isEmpty())
        clickRow("播客库")
        assertEquals(listOf(ExIntent.CloseDockMenu, ExIntent.OpenLibrary), intents.takeLast(2))
    }

    @Test
    fun long_press_search_tab_opens_search_menu_and_clears_recent() {
        launch(base())
        longClickDock("ex-dock-search")
        assertEquals(listOf<ExIntent>(ExIntent.OpenDockMenu(ExDockMenu.Search)), intents)
        assertTrue(hasTexts("搜索", "清空最近搜索", "3 条", "发现", "排行榜", "收件箱", "3 未读", "队列", "2 集", "下载管理"))
        clickRow("清空最近搜索", "3 条")
        assertEquals(listOf(ExIntent.CloseDockMenu, ExIntent.ClearRecentSearch), intents.takeLast(2))
        compose.onNodeWithTag("ex-dock-menu").assertDoesNotExist()
        assertTrue(state.searchRecent.isEmpty())

        // 最近搜索清空后再开菜单：行尾不再有「N 条」计数
        longClickDock("ex-dock-search")
        assertTrue(hasTexts("清空最近搜索"))
        assertTrue(compose.onAllNodesWithText("3 条").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun long_press_mini_bar_opens_now_playing_menu_for_episode() {
        launch(base(sleepLabel = "15 分钟后", speed = 1.5f, liked = true, inQueue = true))
        compose.onNodeWithTag("ex-mini-bar-main").performTouchInput { longClick() }
        assertEquals(listOf<ExIntent>(ExIntent.OpenDockMenu(ExDockMenu.Player)), intents)
        compose.onNodeWithTag("ex-dock-menu").assertExists()
        val speedText = ExFormat.speedLabel(1.5f)
        assertTrue(hasTexts("正在播放", "睡眠定时", "15 分钟后", "播放速度", speedText, "取消收藏这一集", "移出播放队列", "已在队列", "看文字稿", "分享这一集", "下载这一集", videoLabel, "查看节目", eps[0].show.name, "单集详情"))
        assertTrue(compose.onAllNodesWithText("收件箱").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("6 条").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun now_playing_menu_defaults_for_unliked_episode() {
        launch(base(dockMenu = ExDockMenu.Player, speed = 1f, sleepLabel = null, liked = false, inQueue = false))
        val speedText = ExFormat.speedLabel(1f)
        assertTrue(hasTexts("正在播放", "睡眠定时", "关闭", "播放速度", speedText, "收藏这一集", "加入播放队列", "看文字稿", "分享这一集", "下载这一集", videoLabel, "查看节目", "单集详情"))
        assertTrue(compose.onAllNodesWithText("已在队列").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun now_playing_menu_rows_close_menu_then_fire_actions() {
        launch(base(dockMenu = ExDockMenu.Player))
        clickRow("看文字稿")
        assertEquals(listOf<ExIntent>(ExIntent.CloseDockMenu, ExIntent.OpenTranscript), intents)
        compose.onNodeWithTag("ex-dock-menu").assertDoesNotExist()

        // 重新打开菜单（长按迷你胶囊），点「单集详情」
        intents.clear()
        compose.onNodeWithTag("ex-mini-bar-main").performTouchInput { longClick() }
        assertEquals(listOf<ExIntent>(ExIntent.OpenDockMenu(ExDockMenu.Player)), intents)
        compose.onNodeWithTag("ex-dock-menu").assertExists()
        clickRow("单集详情")
        assertEquals(listOf(ExIntent.OpenDockMenu(ExDockMenu.Player), ExIntent.CloseDockMenu, ExIntent.OpenEpisodeDetail("ep-0")), intents)
    }

    @Test
    fun download_row_states_follow_episode_and_download_progress() {
        // 未下载：行尾无值，可发起下载（演示数据第 1 集默认已下载，这里改成未下载）
        launch(
            base(
                dockMenu = ExDockMenu.Player,
                episodes = eps.mapIndexed { i, e -> if (i == 0) e.copy(isDownloaded = false) else e },
                downloads = emptyList(),
            )
        )
        assertTrue(hasTexts("下载这一集"))
        // 只看菜单本体：Hero 让位后首页快捷卡进入视口，页面上本来就有「已下载」文案
        assertTrue(compose.onAllNodes(hasText("已下载") and hasAnyAncestor(hasTestTag("ex-dock-menu"))).fetchSemanticsNodes().isEmpty())
        clickRow("下载这一集")
        assertEquals(listOf<ExIntent>(ExIntent.CloseDockMenu, ExIntent.ToggleDownload), intents)
    }

    @Test
    fun download_row_only_closes_menu_when_downloading() {
        // 下载中：行尾显示进度百分比，点按只收起菜单、不重复起下载
        launch(
            base(
                dockMenu = ExDockMenu.Player,
                nowPlayingId = "ep-1",
                downloads = listOf(
                    ExDownloadItem("ep-1", eps[1].show, eps[1].episode.title, "下载中 35% · ${eps[1].show.name}", downloading = true, fraction = 0.35f, done = false),
                ),
            )
        )
        assertTrue(hasTexts("下载这一集", "35%"))
        clickRow("下载这一集", "35%")
        assertEquals(listOf<ExIntent>(ExIntent.CloseDockMenu), intents)
        compose.onNodeWithTag("ex-dock-menu").assertDoesNotExist()
    }

    @Test
    fun download_row_only_closes_menu_when_already_downloaded() {
        // 已下载：行尾显示「已下载」，点按不删文件、只收起菜单
        launch(base(dockMenu = ExDockMenu.Player, episodes = eps.mapIndexed { i, e -> if (i == 0) e.copy(isDownloaded = true) else e }))
        assertTrue(hasTexts("下载这一集", "已下载"))
        clickRow("下载这一集", "已下载")
        assertEquals(listOf<ExIntent>(ExIntent.CloseDockMenu), intents)
    }

    @Test
    fun long_press_radio_mini_bar_opens_live_menu_and_toggles_favorite() {
        val station = ExStation(id = "s3", name = "FIP", meta = "法国 · 音乐 · 爵士", isLive = true)
        launch(base(nowPlayingId = null, radioOnAir = station, isPlaying = true))
        compose.onNodeWithTag("ex-radio-mini-bar-main").performTouchInput { longClick() }
        assertEquals(listOf<ExIntent>(ExIntent.OpenDockMenu(ExDockMenu.Player)), intents)
        assertTrue(hasTexts("正在直播", "收藏电台", "暂停直播", "打开播放页", "分享电台"))
        assertTrue(compose.onAllNodesWithText("睡眠定时").fetchSemanticsNodes().isEmpty())

        clickRow("收藏电台")
        assertEquals(listOf(ExIntent.CloseDockMenu, ExIntent.ToggleRadioFavorite("s3")), intents.takeLast(2))
        assertTrue(state.radioOnAir?.isFavorite == true)

        // 已收藏且暂停中：再次长按打开菜单，文案切换
        state = state.copy(isPlaying = false)
        compose.waitForIdle()
        compose.onNodeWithTag("ex-radio-mini-bar-main").performTouchInput { longClick() }
        assertTrue(hasTexts("正在直播", "取消收藏电台", "继续直播", "打开播放页", "分享电台"))
    }

    @Test
    fun features_tab_long_press_only_available_while_something_is_playing() {
        launch(base(nowPlayingId = null))
        compose.onNodeWithTag("ex-dock-discover")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
        compose.onNodeWithTag("ex-dock-podcasts")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
        compose.onNodeWithTag("ex-dock-radio")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
        compose.onNodeWithTag("ex-dock-search")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
    }

    @Test
    fun scrim_and_close_button_and_back_dismiss_menu() {
        launch(base())
        longClickDock("ex-dock-podcasts")
        compose.onNodeWithTag("ex-dock-menu").assertExists()
        // 点菜单外的遮罩层收起（点屏幕左上角空白处，避开底部菜单卡片）
        compose.onNodeWithTag("ex-dock-menu-scrim").performTouchInput { click(Offset(40f, 120f)) }
        assertEquals(listOf<ExIntent>(ExIntent.OpenDockMenu(ExDockMenu.Library), ExIntent.CloseDockMenu), intents.takeLast(2))
        compose.onNodeWithTag("ex-dock-menu").assertDoesNotExist()

        // 再开菜单，点标题行关闭按钮收起
        longClickDock("ex-dock-search")
        compose.onNodeWithTag("ex-dock-menu").assertExists()
        compose.onNodeWithContentDescription("关闭菜单").performClick()
        assertEquals(ExIntent.CloseDockMenu, intents.last())
        compose.onNodeWithTag("ex-dock-menu").assertDoesNotExist()

        // 再开菜单，返回键（Back）收起菜单：等价于 reducer 收起
        longClickDock("ex-dock-radio")
        compose.onNodeWithTag("ex-dock-menu").assertExists()
        state = state.copy(dockMenu = null)
        compose.waitForIdle()
        compose.onNodeWithTag("ex-dock-menu").assertDoesNotExist()
    }
}