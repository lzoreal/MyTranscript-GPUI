package com.myt.cover.theme.expressive

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 主题开关与外观偏好的落盘行为（真实 SharedPreferences，Robolectric 提供 Android 运行时）。
 * [ExpressivePrefs] 在进程内缓存了 SharedPreferences 实例；Robolectric 每个用例换一个 Application，
 * 所以每个用例开始先 [ExpressivePrefs.resetForTests] 并确保指向当前用例的 Application。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExpressivePrefsTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private fun sp() = app.getSharedPreferences("myt_expressive", Context.MODE_PRIVATE)

    @Before
    fun bindToFreshApp() {
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
    }

    /** apply() 落盘在后台线程完成：轮询等待磁盘值生效（最多 3 秒），超时直接判失败。 */
    private fun awaitDisk(what: String, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3000
        while (!cond()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("prefs not flushed: $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun enable_disable_persist_theme_choice_and_reset_ui_holder() {
        ExpressiveUiHolder.ui = ExUiState(view = ExView.Search, searchQuery = "stale")
        ExpressivePrefs.enable(app)
        assertTrue(ExpressivePrefs.enabled)
        awaitDisk("theme=expressive") { sp().getString("theme", null) == ExpressivePrefs.THEME_EXPRESSIVE }
        // 切换主题回到默认界面态，不把上一个主题的页内状态带进来
        assertEquals(ExUiState(), ExpressiveUiHolder.ui)

        ExpressivePrefs.disable(app)
        assertFalse(ExpressivePrefs.enabled)
        awaitDisk("theme=classic") { sp().getString("theme", null) == ExpressivePrefs.THEME_CLASSIC }
    }

    @Test
    fun look_updates_write_through_to_disk() {
        ExpressivePrefs.setAppearance(app, ExAppearance.Light)
        ExpressivePrefs.setPlayerStyle(app, ExPlayerStyle.Circle)
        ExpressivePrefs.setTrLang(app, ExTrLang.Zh)
        ExpressivePrefs.setMotion(app, false)
        ExpressivePrefs.setDynamicColor(app, false)

        val look = ExpressivePrefs.look
        assertEquals(ExAppearance.Light, look.appearance)
        assertEquals(ExPlayerStyle.Circle, look.playerStyle)
        assertEquals(ExTrLang.Zh, look.trLang)
        assertFalse(look.motion)
        assertFalse(look.dynamicColor)

        awaitDisk("look fields") {
            val disk = sp()
            disk.getString("appearance", null) == "Light" &&
                disk.getString("player_style", null) == "Circle" &&
                disk.getString("tr_lang", null) == "Zh" &&
                !disk.getBoolean("motion", true) &&
                !disk.getBoolean("dynamic_color", true)
        }
    }

    @Test
    fun cold_start_rereads_persisted_theme_and_look() {
        ExpressivePrefs.enable(app)
        ExpressivePrefs.setAppearance(app, ExAppearance.Light)
        ExpressivePrefs.setPlayerStyle(app, ExPlayerStyle.Immersive)
        awaitDisk("theme+look flushed") {
            sp().getString("theme", null) == ExpressivePrefs.THEME_EXPRESSIVE &&
                sp().getString("player_style", null) == "Immersive"
        }

        // 模拟进程重启：清掉内存缓存后从磁盘重读
        ExpressivePrefs.resetForTests()
        assertFalse(ExpressivePrefs.enabled)
        ExpressivePrefs.ensure(app)
        assertTrue(ExpressivePrefs.enabled)
        assertEquals(ExAppearance.Light, ExpressivePrefs.look.appearance)
        assertEquals(ExPlayerStyle.Immersive, ExpressivePrefs.look.playerStyle)
    }
}