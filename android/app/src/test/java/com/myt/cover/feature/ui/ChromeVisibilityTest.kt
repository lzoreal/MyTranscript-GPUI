package com.myt.cover.feature.ui

import com.myt.cover.model.Screen
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChromeVisibilityTest {
    private fun show(
        screen: Screen = Screen.Wall, me: Boolean = false, player: Boolean = false,
        radioSheet: Boolean = false, chart: Boolean = false, addSheet: Boolean = false,
        episode: Boolean = true, live: Boolean = false,
    ) = shouldShowAppDock(screen, me, player, radioSheet, chart, addSheet, episode, live)

    @Test fun showsOnAllowedScreensWithPlayableContent() {
        assertTrue(show(Screen.Wall))
        assertTrue(show(Screen.ShowDetail("s")))
        assertTrue(show(Screen.EpisodeDetail("e"), episode = false, live = true))
        assertTrue(show(Screen.Radio, live = true))
        assertTrue(show(Screen.Discover))
    }

    @Test fun hidesWithoutPlayableContentOrOverlays() {
        assertFalse(show(episode = false))
        assertFalse(show(me = true))
        assertFalse(show(player = true))
        assertFalse(show(Screen.Radio, radioSheet = true))
        assertFalse(show(Screen.Discover, chart = true))
        assertFalse(show(addSheet = true))
    }

    @Test fun hidesOnScreensOutsideDock() {
        assertFalse(show(Screen.Settings))
        assertFalse(show(Screen.Reader("e")))
        assertFalse(show(Screen.Video("e")))
    }
}