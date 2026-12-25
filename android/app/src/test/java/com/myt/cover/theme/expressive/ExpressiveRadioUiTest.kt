package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力主题「电台」界面验收：目录 / 分类 / 收藏 / 点台 / 在播卡片 / 电台胶囊 / 加载·错误·空态。
 * 所有用例保持 isPlaying=false（在播卡片显示「播放电台」），需要暂停态时单独置 isPlaying=true。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveRadioUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private val stations = listOf(
        ExStation(id = "s1", name = "BBC Radio 4", meta = "英国 · 谈话 · 文化", isFavorite = true),
        ExStation(id = "s2", name = "KEXP 90.3 FM", meta = "美国 · 独立音乐"),
        ExStation(id = "s3", name = "FIP", meta = "法国 · 音乐 · 爵士", isLive = true),
    )

    private fun radioState() = ExUiState(
        view = ExView.Radio,
        isPlaying = false,
        radioStations = stations,
        radioOnAir = stations[2],
        radioNowLine = "Kind of Blue · Miles Davis",
    )

    /** 只落导航/分类这类界面态；业务意图（点台 / 收藏 / 播放）只记录，由断言核对。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenRadio -> s.copy(view = ExView.Radio, sheet = ExSheet.None)
        is ExIntent.SetRadioCategory -> s.copy(radioCategory = i.key)
        ExIntent.Back -> s.copy(view = ExView.Home)
        else -> s
    }

    private fun launch(initial: ExUiState) {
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
    fun dock_has_radio_tab_and_home_radio_mini_bar_opens_radio_view() {
        // 首页有活动电台但无当前单集：底部出现电台胶囊（台名 + 在播行 + 播放键）
        launch(
            ExUiState(
                view = ExView.Home,
                radioStations = stations,
                radioOnAir = stations[2],
                radioNowLine = "Kind of Blue · Miles Davis",
            )
        )
        compose.onNodeWithText("FIP").assertExists()
        compose.onNodeWithText("Kind of Blue · Miles Davis").assertExists()
        compose.onNodeWithContentDescription("播放电台").assertExists() // 电台胶囊上的圆键

        // 点胶囊主体 → 回电台页；首页消失后胶囊不叠在电台页上（页内只有在播卡片这一个播放键）
        compose.onNodeWithText("FIP").performClick()
        assertEquals(ExIntent.OpenRadio, intents.last())
        compose.onAllNodesWithText("电台").assertCountEquals(2) // 页头大标题 + Dock 标签
        compose.onAllNodesWithContentDescription("播放电台").assertCountEquals(1)
        compose.onNodeWithText("新闻").assertExists() // 进入的是电台页（分类胶囊就位）
        compose.onNodeWithText("KEXP 90.3 FM").assertExists() // 目录列表也在
    }

    @Test
    fun radio_view_renders_header_chips_on_air_card_and_station_rows() {
        launch(radioState())
        compose.onAllNodesWithText("电台").assertCountEquals(2) // 页头大标题 + Dock 标签
        // 分类胶囊
        compose.onNodeWithText("全部").assertExists()
        compose.onNodeWithText("收藏").assertExists()
        compose.onNodeWithText("新闻").assertExists()
        compose.onNodeWithText("音乐").assertExists()
        // 在播卡片（活动台 FIP 同时出现在卡片与列表行）：台名 + 在播曲目 + 播放键
        compose.onAllNodesWithText("FIP").assertCountEquals(2)
        compose.onNodeWithText("Kind of Blue · Miles Davis").assertExists()
        compose.onNodeWithContentDescription("播放电台").assertExists()
        // 台列表：台名、副标题、收藏键（已收藏 / 未收藏两种文案）
        compose.onNodeWithText("BBC Radio 4").assertExists()
        compose.onNodeWithText("英国 · 谈话 · 文化").assertExists()
        compose.onNodeWithText("KEXP 90.3 FM").assertExists()
        compose.onNodeWithText("美国 · 独立音乐").assertExists()
        compose.onNodeWithContentDescription("取消收藏 BBC Radio 4").assertExists()
        compose.onNodeWithContentDescription("收藏 KEXP 90.3 FM").assertExists()
        // 刷新键
        compose.onNodeWithContentDescription("刷新电台目录").assertExists()
    }

    @Test
    fun radio_actions_dispatch_real_intents() {
        launch(radioState())
        // 切分类
        compose.onNodeWithText("音乐").performClick()
        assertEquals(ExIntent.SetRadioCategory(ExRadioCat.Music.key), intents.last())
        // 点台 → 播放
        compose.onNodeWithText("KEXP 90.3 FM").performClick()
        assertEquals(ExIntent.PlayStation("s2"), intents.last())
        // 收藏 / 取消收藏
        compose.onNodeWithContentDescription("收藏 KEXP 90.3 FM").performClick()
        assertEquals(ExIntent.ToggleRadioFavorite("s2"), intents.last())
        compose.onNodeWithContentDescription("取消收藏 BBC Radio 4").performClick()
        assertEquals(ExIntent.ToggleRadioFavorite("s1"), intents.last())
        // 在播卡片播放键
        compose.onNodeWithContentDescription("播放电台").performClick()
        assertEquals(ExIntent.ToggleRadioPlay, intents.last())
        // 刷新
        compose.onNodeWithContentDescription("刷新电台目录").performClick()
        assertEquals(ExIntent.RetryRadio, intents.last())
    }

    @Test
    fun radio_on_air_card_shows_pause_when_playing() {
        launch(radioState().copy(isPlaying = true))
        compose.onNodeWithContentDescription("暂停电台").assertExists()
        compose.onNodeWithContentDescription("暂停电台").performClick()
        assertEquals(ExIntent.ToggleRadioPlay, intents.last())
    }

    @Test
    fun radio_view_with_episode_now_playing_shows_episode_bar_not_radio_bar() {
        // 电台停在后台、当前在播单集：迷你胶囊归单集（上一集/播放/下一集），电台只在页内出现
        val ep = ExpressiveDemoData.episodes().first()
        launch(
            ExUiState(
                view = ExView.Home,
                episodes = listOf(ep),
                nowPlayingId = ep.id,
                radioStations = stations,
                radioOnAir = stations[2],
            )
        )
        compose.onAllNodesWithContentDescription("暂停电台").assertCountEquals(0)
        compose.onAllNodesWithText("Kind of Blue · Miles Davis").assertCountEquals(0)
        compose.onAllNodesWithText("FIP").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("播放电台").assertCountEquals(0)
    }

    @Test
    fun radio_loading_state_shows_status_text() {
        launch(radioState().copy(radioStations = emptyList(), radioOnAir = null, radioNowLine = "", radioLoading = true))
        compose.onNodeWithText("正在加载电台目录…").assertExists()
        compose.onAllNodesWithText("暂无电台").assertCountEquals(0)
    }

    @Test
    fun radio_error_state_shows_retry_and_dispatches_RetryRadio() {
        launch(
            radioState().copy(
                radioStations = emptyList(),
                radioOnAir = null,
                radioNowLine = "",
                radioError = "电台目录加载失败，请检查网络",
            )
        )
        compose.onNodeWithText("电台目录加载失败，请检查网络").assertExists()
        compose.onNodeWithText("重试").performClick()
        assertEquals(ExIntent.RetryRadio, intents.last())
    }

    @Test
    fun radio_empty_favorites_and_empty_catalog_have_distinct_labels() {
        launch(radioState().copy(radioStations = emptyList(), radioOnAir = null, radioNowLine = ""))
        compose.onNodeWithText("暂无电台").assertExists()
        // 切到收藏空态：文案改成「还没有收藏电台」
        compose.onNodeWithText("收藏").performClick()
        assertEquals(ExIntent.SetRadioCategory(ExRadioCat.Favorites.key), intents.last())
        compose.onNodeWithText("还没有收藏电台").assertExists()
    }

    @Test
    fun radio_on_air_live_asr_entry_bar_and_panel() {
        val liveId = "radio:s3"
        // 模块开 + 活动台：在播卡片有实时识别入口，点按发 LiveToggle；未识别时不显示停止键与识别面板
        launch(radioState().copy(radioLiveId = liveId))
        compose.onNodeWithContentDescription("实时识别").performClick()
        assertEquals(ExIntent.LiveToggle, intents.last())
        compose.onAllNodesWithContentDescription("停止实时识别").assertCountEquals(0)
        compose.onAllNodesWithText("跟随直播").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("实时识别状态条").assertCountEquals(0)

        // 直播识别中：入口变「停止实时识别」（再点发 LiveToggle），页内出现识别条（跟随直播 + 最新文本 + 复制 / 停止）与识别行面板
        val lines = listOf(
            ExLiveLine(0.0, "0:00", "这里是 FIP，正在直播。"),
            ExLiveLine(4.0, "0:04", "接下来这首歌来自新专辑。"),
        )
        state = radioState().copy(
            radioLiveId = liveId,
            live = ExLiveAsr(on = true, episodeId = liveId, stream = true, text = lines.last().text, lines = lines),
        )
        compose.onNodeWithContentDescription("停止实时识别").assertExists().performClick()
        assertEquals(ExIntent.LiveToggle, intents.last())
        compose.onNodeWithContentDescription("实时识别状态条").assertExists()
        compose.onNodeWithText("跟随直播").assertExists()
        compose.onNodeWithText(lines.last().text).assertExists() // 识别条最新文本
        compose.onAllNodesWithText(lines.first().text).assertCountEquals(1) // 识别行面板第一行
        compose.onNodeWithContentDescription("复制本次实时识别的全部行（带时间戳）").assertExists()
        compose.onNodeWithText("停止").assertExists()

        // 会话属于其它媒体（单集的实时识别）：电台页不显示识别条与识别行
        state = radioState().copy(
            radioLiveId = liveId,
            live = ExLiveAsr(
                on = true,
                episodeId = "ep-0",
                stream = false,
                text = "另一集的识别",
                lines = listOf(ExLiveLine(0.0, "0:00", "另一集的识别行")),
            ),
        )
        compose.onAllNodesWithContentDescription("实时识别状态条").assertCountEquals(0)
        compose.onAllNodesWithText("另一集的识别行").assertCountEquals(0)
        compose.onAllNodesWithText("跟随直播").assertCountEquals(0)

        // 模块关闭：在播卡片不再给入口
        state = radioState().copy(radioLiveId = liveId, live = ExLiveAsr(moduleOn = false))
        compose.onAllNodesWithContentDescription("实时识别").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("停止实时识别").assertCountEquals(0)
    }
}