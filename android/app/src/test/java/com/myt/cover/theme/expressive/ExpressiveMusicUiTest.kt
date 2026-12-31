package com.myt.cover.theme.expressive

import android.content.Context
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
import androidx.test.core.app.ApplicationProvider
import com.myt.cover.feature.musichome.MusicHomeController
import com.myt.cover.feature.musichome.MusicPlayMode
import com.myt.cover.ui.LocalCoverLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 音乐播放页模式胶囊、下一首意图与音乐首页紧凑账号入口的界面验收。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveMusicUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    @After
    fun tearDown() {
        controllerScope.cancel()
    }

    private fun launch(initial: ExUiState) {
        state = initial
        intents.clear()
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intents += it })
            }
        }
    }

    private fun musicEpisodeState(mode: MusicPlayMode?): ExUiState {
        val base = ExpressiveDemoData.episodes().first()
        val music = base.copy(
            episode = base.episode.copy(id = "music:netease:1", title = "晴天", description = "周杰伦"),
        )
        return ExUiState(
            view = ExView.Player,
            episodes = listOf(music),
            nowPlayingId = music.id,
            positionMs = 30_000L,
            dateLabel = "12月31日 星期四",
            extras = ExUiExtras(musicPlayMode = mode),
        )
    }

    @Test
    fun music_player_shows_mode_chip_and_dispatches_cycle_and_next() {
        launch(musicEpisodeState(MusicPlayMode.ORDER))
        compose.onNodeWithContentDescription("播放模式：顺序循环").assertExists()
        compose.onNodeWithContentDescription("播放模式：顺序循环").performClick()
        assertTrue(intents.contains(ExIntent.CycleMusicMode))

        intents.clear()
        compose.onNodeWithContentDescription("下一首").performClick()
        assertTrue(intents.contains(ExIntent.NextEpisode))
    }

    @Test
    fun music_player_mode_chip_updates_to_shuffle_and_one_labels() {
        launch(musicEpisodeState(MusicPlayMode.SHUFFLE))
        compose.onNodeWithContentDescription("播放模式：随机播放").assertExists()

        state = musicEpisodeState(MusicPlayMode.ONE)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("播放模式：单曲循环").assertExists()
    }

    @Test
    fun podcast_player_keeps_episode_controls_without_music_mode_chip() {
        val eps = ExpressiveDemoData.episodes()
        launch(
            ExUiState(
                view = ExView.Player,
                episodes = eps,
                nowPlayingId = "ep-0",
                positionMs = 30_000L,
                dateLabel = "12月31日 星期四",
            ),
        )
        compose.onAllNodesWithContentDescription("播放模式", substring = true).assertCountEquals(0)
        compose.onNodeWithContentDescription("下一集").assertExists()
    }

    @Test
    fun music_home_uses_compact_avatar_button_and_opens_account_sheet() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = MusicHomeController(
            scope = controllerScope,
            onPlayTrack = { _, _ -> "" },
            onToast = {},
            contextProvider = { context },
        )
        val extras = ExUiExtras(musicHomeAvailable = true, musicHome = controller)
        launch(
            ExUiState(
                view = ExView.Music,
                dateLabel = "12月31日 星期四",
                extras = extras,
            ),
        )
        // 账号区不再是整行「未登录 + 扫码登录」，只剩顶栏右侧圆形头像；页头左侧为「我的」，右侧另有设置键。
        compose.onNodeWithText("未登录").assertDoesNotExist()
        compose.onNodeWithText("扫码登录").assertDoesNotExist()
        compose.onNodeWithContentDescription("我的").assertExists()
        compose.onNodeWithContentDescription("设置").assertExists()
        compose.onNodeWithContentDescription("账号未登录").assertExists().performClick()
        assertTrue(intents.contains(ExIntent.OpenMusicAccount))

        intents.clear()
        compose.onNodeWithContentDescription("设置").performClick()
        assertTrue(intents.contains(ExIntent.OpenSettings))

        intents.clear()
        state = state.copy(sheet = ExSheet.MusicAccount)
        compose.waitForIdle()
        compose.onNodeWithText("账号").assertExists()
        compose.onNodeWithText("网易云音乐账号未登录").assertExists()
        compose.onNodeWithText("扫码登录").assertExists()
        compose.onNodeWithContentDescription("关闭账号").performClick()
        assertTrue(intents.contains(ExIntent.CloseSheet))
    }

    @Test
    fun music_view_renders_nothing_music_related_when_plugin_unavailable() {
        launch(
            ExUiState(
                view = ExView.Music,
                dateLabel = "12月31日 星期四",
                extras = ExUiExtras(
                    musicHomeAvailable = false,
                    audioPlugins = listOf(ExAudioPlugin("internet-archive", "Internet Archive 音乐", "music")),
                ),
            ),
        )
        // 插件关闭后不再回退到「音源」占位页，也不显示音乐相关入口或文案。
        compose.onAllNodesWithText("音源").assertCountEquals(0)
        compose.onAllNodesWithText("可用音源：Internet Archive 音乐").assertCountEquals(0)
        compose.onAllNodesWithText("暂无可用音源。").assertCountEquals(0)
        compose.onAllNodesWithText("音乐").assertCountEquals(0)
        compose.onAllNodesWithText("搜索音乐或有声书…").assertCountEquals(0)
    }
}
