package com.myt.cover.theme.expressive

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun fresh_install_defaults_to_expressive_theme() {
        assertNull(sp().getString("theme", null))
        assertTrue(ExpressivePrefs.enabled)
        // 显式选过「封面染」后冷启动仍保持封面染
        ExpressivePrefs.disable(app)
        awaitDisk("theme=classic") { sp().getString("theme", null) == ExpressivePrefs.THEME_CLASSIC }
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertFalse(ExpressivePrefs.enabled)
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
    fun last_glass_quality_remembers_only_real_non_off_tiers_across_restart() {
        // 从未记过 → null（桥里回落自动档）
        assertNull(ExpressivePrefs.lastGlassQuality(app))
        // off / 空串是「关」本身，不能当成可恢复档位记下来
        ExpressivePrefs.setLastGlassQuality(app, "off")
        ExpressivePrefs.setLastGlassQuality(app, "")
        assertNull(ExpressivePrefs.lastGlassQuality(app))

        ExpressivePrefs.setLastGlassQuality(app, "high")
        assertEquals("high", ExpressivePrefs.lastGlassQuality(app))
        awaitDisk("glass_last=high") { sp().getString("glass_last", null) == "high" }

        // 冷启动后仍能恢复上次档位
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertEquals("high", ExpressivePrefs.lastGlassQuality(app))

        // 标准档同样可记（不是只有极致一档）
        ExpressivePrefs.setLastGlassQuality(app, "standard")
        assertEquals("standard", ExpressivePrefs.lastGlassQuality(app))
    }

    @Test
    fun imported_sync_applies_theme_and_look_persistently_and_resets_ui_only_on_switch() {
        // 先显式切到封面染，验证导入「表现力」时开关真正变化会重置界面状态。
        ExpressivePrefs.disable(app)
        ExpressiveUiHolder.ui = ExUiState(view = ExView.Search, searchQuery = "stale")
        ExpressivePrefs.applyImportedSync(
            app,
            theme = "expressive",
            appearance = "Light",
            playerStyle = "Circle",
            trLang = "Zh",
            motion = false,
            dynamicColor = false,
        )
        assertTrue(ExpressivePrefs.enabled)
        assertEquals(ExAppearance.Light, ExpressivePrefs.look.appearance)
        assertEquals(ExPlayerStyle.Circle, ExpressivePrefs.look.playerStyle)
        assertEquals(ExTrLang.Zh, ExpressivePrefs.look.trLang)
        assertFalse(ExpressivePrefs.look.motion)
        assertFalse(ExpressivePrefs.look.dynamicColor)
        // 主题开关真的变化（关 → 开）才重置界面状态
        assertEquals(ExUiState(), ExpressiveUiHolder.ui)
        awaitDisk("imported sync flushed") {
            val disk = sp()
            disk.getString("theme", null) == ExpressivePrefs.THEME_EXPRESSIVE &&
                disk.getString("appearance", null) == "Light" &&
                disk.getString("player_style", null) == "Circle" &&
                disk.getString("tr_lang", null) == "Zh" &&
                !disk.getBoolean("motion", true) &&
                !disk.getBoolean("dynamic_color", true)
        }

        // 冷启动重读：导入后的主题开关与外观从磁盘恢复
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertTrue(ExpressivePrefs.enabled)
        assertEquals(ExAppearance.Light, ExpressivePrefs.look.appearance)
        assertEquals(ExPlayerStyle.Circle, ExpressivePrefs.look.playerStyle)
        assertEquals(ExTrLang.Zh, ExpressivePrefs.look.trLang)
        assertFalse(ExpressivePrefs.look.motion)
        assertFalse(ExpressivePrefs.look.dynamicColor)

        // 开关未变时再次导入（换外观）：不清当前页内状态
        ExpressiveUiHolder.ui = ExUiState(view = ExView.Search, searchQuery = "keep")
        ExpressivePrefs.applyImportedSync(app, "expressive", "System", "Immersive", "En", true, true)
        assertEquals("keep", ExpressiveUiHolder.ui.searchQuery)
        assertEquals(ExAppearance.System, ExpressivePrefs.look.appearance)
        assertEquals(ExPlayerStyle.Immersive, ExpressivePrefs.look.playerStyle)

        // 未知档位回落默认；导入 classic 把主题关掉并重置界面状态
        ExpressivePrefs.applyImportedSync(app, "classic", "Neon", "3D", "Fr", true, true)
        assertFalse(ExpressivePrefs.enabled)
        assertEquals(ExpressiveLook(), ExpressivePrefs.look)
        assertEquals(ExUiState(), ExpressiveUiHolder.ui)
        awaitDisk("classic flushed") {
            sp().getString("theme", null) == ExpressivePrefs.THEME_CLASSIC &&
                sp().getString("appearance", null) == "Dark" &&
                sp().getBoolean("motion", false) &&
                sp().getBoolean("dynamic_color", false)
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