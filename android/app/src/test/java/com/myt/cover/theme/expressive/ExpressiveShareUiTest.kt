package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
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
 * 表现力主题「单集分享面板」界面验收（对应经典 ui/ShareSheet 的 EpisodeShareSheet）：
 * - 播放页四种样式的「分享」入口（统一在页脚快捷操作行）发 ShareEpisode；
 * - 分享面板：标题、四行动作（复制单集链接 + 短显、复制当前位置 m:ss + 短显、系统分享、生成分享卡）、关闭键；
 * - 生成分享卡不自行收起面板（由宿主成功/失败决定），关闭键发 CloseSheet。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveShareUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun base(
        view: ExView,
        sheet: ExSheet = ExSheet.None,
        shareId: String? = null,
        share: ExShare? = null,
    ) = ExUiState(
        view = view,
        sheet = sheet,
        episodes = eps,
        queue = eps.take(3),
        nowPlayingId = "ep-0",
        positionMs = 125_000L,
        isPlaying = false,
        dateLabel = "12月26日 星期六",
        shareId = shareId,
        share = share,
    )

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        is ExIntent.ShareEpisode -> s.copy(sheet = ExSheet.Share, shareId = i.id)
        ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None, shareId = null, share = null)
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

    private fun swap(next: ExUiState) {
        intents.clear()
        state = next
    }

    @Test
    fun player_styles_expose_share_entry_emitting_share_episode() {
        val styles = listOf(
            ExPlayerStyle.Expressive,
            ExPlayerStyle.Classic,
            ExPlayerStyle.Circle,
            ExPlayerStyle.Immersive,
        )
        styles.forEachIndexed { i, style ->
            val next = base(ExView.Player).copy(playerStyle = style)
            if (i == 0) launch(next) else swap(next)
            compose.onNodeWithText("分享").performClick()
            assertEquals("样式 $style", ExIntent.ShareEpisode("ep-0"), intents.last())
        }

        // Apple Music 风的分享入口在标题行最右的 ⋮（contentDescription = 分享）
        swap(base(ExView.Player).copy(playerStyle = ExPlayerStyle.AppleMusic))
        compose.onNodeWithContentDescription("分享").performClick()
        assertEquals("样式 AppleMusic", ExIntent.ShareEpisode("ep-0"), intents.last())
    }

    @Test
    fun share_sheet_shows_rows_and_dispatches_four_actions_and_close() {
        val ep = eps.first()
        val share = ExpressiveMapping.share(ep.id, ep.show, ep.episode, 125)
        launch(base(ExView.Home, sheet = ExSheet.Share, shareId = ep.id, share = share))

        // 标题 + 四行动作 + 两行链接短显
        compose.onNodeWithText("分享").assertExists()
        compose.onAllNodesWithText(share.linkShort, substring = false).onFirst().assertExists()
        compose.onNodeWithText("复制单集链接").assertExists()
        compose.onNodeWithText("复制当前位置（2:05）").assertExists()
        compose.onAllNodesWithText(share.atLinkShort, substring = false).onFirst().assertExists()
        compose.onNodeWithText("系统分享").assertExists()
        compose.onNodeWithText("生成分享卡").assertExists()

        compose.onNodeWithText("复制单集链接").performClick()
        assertEquals(ExIntent.ShareCopyLink, intents.last())
        compose.onNodeWithText("复制当前位置（2:05）").performClick()
        assertEquals(ExIntent.ShareCopyAt, intents.last())
        compose.onNodeWithText("系统分享").performClick()
        assertEquals(ExIntent.ShareSystem, intents.last())
        compose.onNodeWithText("生成分享卡").performClick()
        assertEquals(ExIntent.ShareCard, intents.last())

        // 生成分享卡只发意图：面板仍保持打开
        assertEquals(ExSheet.Share, state.sheet)

        // 关闭键：发 CloseSheet 并收起面板
        compose.onNodeWithContentDescription("关闭分享").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
        assertEquals(ExSheet.None, state.sheet)
        compose.onAllNodesWithText("生成分享卡").assertCountEquals(0)
        compose.onAllNodesWithText("复制单集链接").assertCountEquals(0)
    }
}