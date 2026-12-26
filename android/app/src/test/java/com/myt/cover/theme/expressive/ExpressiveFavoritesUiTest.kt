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
 * 表现力主题「收藏单集」界面验收：全部功能里的入口 / 空态 / 行内容（标题、节目名、取消收藏键）/
 * 点行起播并进播放页 / 取消收藏发意图 / 返回首页。全部用例保持 isPlaying=false。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveFavoritesUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun favorites() = listOf(eps[0], eps[1].copy(numberLabel = ""), eps[3])

    /** 只落导航与取消收藏这类可观察状态；起播意图只记录（真正起播在 VM）。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenFavorites -> s.copy(
            view = ExView.Favorites,
            sheet = ExSheet.None,
            favorites = s.episodes.filter { it.isFavorite },
        )
        is ExIntent.Unfavorite -> s.copy(favorites = s.favorites.filterNot { it.id == i.id })
        is ExIntent.PlayEpisode -> s.copy(view = if (i.openPlayer) ExView.Player else s.view, nowPlayingId = i.id)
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
    fun features_sheet_entry_opens_favorites_page() {
        // 没有任何收藏单集时进入：空态
        launch(
            ExUiState(
                view = ExView.Home, sheet = ExSheet.Features,
                episodes = eps.map { it.copy(isFavorite = false) }, nowPlayingId = eps[0].id,
            ),
        )
        compose.onNodeWithText("收藏单集").performClick()
        assertEquals(ExIntent.OpenFavorites, intents.last())
        assertEquals(ExView.Favorites, state.view)
        // 页头标题只此一处（全部功能 Sheet 与首页筛选条都不在了）
        compose.onAllNodesWithText("收藏").assertCountEquals(1)
        compose.onNodeWithText("还没有收藏的单集").assertExists()
        compose.onAllNodesWithContentDescription("取消收藏").assertCountEquals(0)
        // 空态「去发现」→ 发起进发现页
        compose.onNodeWithText("去发现").performClick()
        assertEquals(ExIntent.OpenDiscover, intents.last())
    }

    @Test
    fun rows_show_title_show_name_and_play_on_tap() {
        launch(ExUiState(view = ExView.Favorites, episodes = eps, favorites = favorites()))
        compose.onNodeWithText(eps[0].episode.title).assertExists()
        compose.onNodeWithText(eps[1].episode.title).assertExists()
        compose.onNodeWithText(eps[3].episode.title).assertExists()
        compose.onNodeWithText("还没有收藏的单集").assertDoesNotExist()
        // 节目名：带期号的拼「节目名 · 期号」，无期号只留节目名
        compose.onAllNodesWithText("${eps[0].show.name} · #269").assertCountEquals(1)
        compose.onAllNodesWithText("${eps[3].show.name} · #24").assertCountEquals(1)
        compose.onAllNodesWithText(eps[1].show.name).assertCountEquals(1)
        compose.onAllNodesWithContentDescription("取消收藏").assertCountEquals(3)

        compose.onNodeWithText(eps[3].episode.title).performClick()
        assertEquals(ExIntent.PlayEpisode(eps[3].id, openPlayer = true), intents.last())
        assertEquals(ExView.Player, state.view)
    }

    @Test
    fun unfavorite_removes_row_and_unknown_is_not_sent() {
        launch(ExUiState(view = ExView.Favorites, episodes = eps, favorites = favorites()))
        compose.onAllNodesWithContentDescription("取消收藏")[1].performClick()
        assertEquals(ExIntent.Unfavorite(eps[1].id), intents.last())
        compose.waitForIdle()
        assertEquals(2, state.favorites.size)
        compose.onNodeWithText(eps[1].episode.title).assertDoesNotExist()
        compose.onAllNodesWithContentDescription("取消收藏").assertCountEquals(2)

        // 取消最后两集后落入空态
        compose.onAllNodesWithContentDescription("取消收藏")[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("取消收藏")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("还没有收藏的单集").assertExists()
    }

    @Test
    fun active_row_is_marked_and_back_returns_home() {
        launch(
            ExUiState(
                view = ExView.Favorites, episodes = eps, favorites = favorites(),
                nowPlayingId = eps[1].id, isPlaying = false,
            ),
        )
        // 当前播放那一行的标题仍在：收藏列表一行 + 底部迷你胶囊一行（其余行照常）
        compose.onAllNodesWithText(eps[1].episode.title).assertCountEquals(2)
        compose.onNodeWithContentDescription("返回播客").performClick()
        assertEquals(ExIntent.Back, intents.last())
        assertEquals(ExView.Home, state.view)
        compose.onNodeWithContentDescription("我的").assertExists() // 回到首页页头（头像圆钮）
    }
}