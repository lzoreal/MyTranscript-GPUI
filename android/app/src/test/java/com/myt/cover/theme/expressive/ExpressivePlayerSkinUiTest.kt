package com.myt.cover.theme.expressive

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.myt.cover.ui.LocalCoverLoader
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 声明式播放器皮肤接入播放页：选中皮肤后替换封面舞台，标题/进度/播控仍保留可操作。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressivePlayerSkinUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private var state by mutableStateOf(ExUiState())
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun resetSkinPref() {
        ctx.getSharedPreferences("myt_expressive", Context.MODE_PRIVATE)
            .edit().remove("player_skin").commit()
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(ctx)
    }

    @Before
    fun setUp() {
        resetSkinPref()
    }

    @After
    fun tearDown() {
        resetSkinPref()
    }

    private fun launchPlayer() {
        state = ExUiState(
            view = ExView.Player,
            episodes = eps,
            queue = eps.take(3),
            nowPlayingId = "ep-0",
            positionMs = 125_000L,
            isPlaying = true,
            dateLabel = "12月26日 星期六",
        )
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = {})
            }
        }
    }

    @Test
    fun selectedLayeredSkinReplacesPlayerStageButKeepsNativeControls() {
        ExpressivePrefs.setPlayerSkin(ctx, "builtin:celadon_turntable")
        launchPlayer()
        compose.onNodeWithTag("ex-player-skin-body").assertExists()
        compose.onNodeWithTag("ex-player-skin-stage").assertExists()
        compose.onNodeWithText(eps[0].episode.title, substring = true).assertExists()
        compose.onNodeWithContentDescription("播放队列").assertExists()
    }

    @Test
    fun skinDisabledFallsBackToExistingPlayerStyle() {
        ExpressivePrefs.setPlayerSkin(ctx, PlayerSkinCatalog.PREF_NONE)
        launchPlayer()
        compose.onNodeWithTag("ex-player-skin-body").assertDoesNotExist()
        compose.onNodeWithText(eps[0].episode.title, substring = true).assertExists()
    }
}
