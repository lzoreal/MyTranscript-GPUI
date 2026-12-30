package com.myt.cover.theme.expressive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 根层浮层隔离守卫：页面提供真实 LayerBackdrop 时，浮层内容必须拿到 null,
 * 不再触发 drawBackdrop 采样页面录制层（防 HWUI RenderNode 自引用递归闪退）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveOverlayIsolationUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun overlay_and_isolation_helper_block_page_backdrop() {
        var outerSeen: Any? = null
        var overlaySeen: Any? = null
        var helperSeen: Any? = null
        compose.setContent {
            val pageBackdrop = rememberLayerBackdrop()
            CompositionLocalProvider(LocalExBackdrop provides pageBackdrop) {
                outerSeen = LocalExBackdrop.current
                ExOverlaySheet(visible = true, onDismiss = {}) {
                    overlaySeen = LocalExBackdrop.current
                    Box(Modifier.size(40.dp))
                }
                ExNoBackdrop { helperSeen = LocalExBackdrop.current }
            }
        }
        compose.waitForIdle()
        assertNotNull(outerSeen)
        assertNull(overlaySeen)
        assertNull(helperSeen)
    }
}