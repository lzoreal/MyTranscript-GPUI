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
 * 外观偏好落盘行为（真实 SharedPreferences，Robolectric 提供 Android 运行时）。
 * 封面染主题已删除：[ExpressivePrefs] 恒为启用，旧版残留的 `theme=classic` 冷启动时迁移为 `expressive`。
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
    fun fresh_install_is_always_expressive_and_persists_migrated_theme() {
        assertTrue(ExpressivePrefs.enabled)
        awaitDisk("fresh install written as expressive") {
            sp().getString("theme", null) == ExpressivePrefs.THEME_EXPRESSIVE
        }
    }

    @Test
    fun legacy_classic_preference_migrates_to_expressive_on_cold_start() {
        // 旧版用户磁盘里残留 theme=classic：冷启动后仍进表现力，并把落盘值改写为 expressive。
        sp().edit().putString("theme", "classic").commit()
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertTrue(ExpressivePrefs.enabled)
        assertTrue(sp().getString("theme", null) == ExpressivePrefs.THEME_EXPRESSIVE)
    }

    @Test
    fun legacy_expressive_style_migrates_to_apple_music_default_but_explicit_styles_keep() {
        // 旧默认样式 Expressive 迁移成新默认 AppleMusic 并改写磁盘
        sp().edit().putString("player_style", ExPlayerStyle.Expressive.name).commit()
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertEquals(ExPlayerStyle.AppleMusic, ExpressivePrefs.look.playerStyle)
        assertTrue(sp().getString("player_style", null) == ExPlayerStyle.AppleMusic.name)

        // 用户明确选过的其他样式（圆封面）保持不动
        ExpressivePrefs.setPlayerStyle(app, ExPlayerStyle.Circle)
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertEquals(ExPlayerStyle.Circle, ExpressivePrefs.look.playerStyle)
    }

    @Test
    fun lyric_style_defaults_to_auto_and_persists_explicit_choice() {
        assertEquals(ExLyricStyle.Auto, ExpressivePrefs.look.lyricStyle)
        ExpressivePrefs.setLyricStyle(app, ExLyricStyle.Circle)
        assertEquals(ExLyricStyle.Circle, ExpressivePrefs.look.lyricStyle)
        awaitDisk("lyric_style=Circle") { sp().getString("lyric_style", null) == "Circle" }
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertEquals(ExLyricStyle.Circle, ExpressivePrefs.look.lyricStyle)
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
    fun glass_tint_defaults_50_snaps_to_5_and_survives_restart() {
        assertEquals(50, ExpressivePrefs.look.glassStrength)
        ExpressivePrefs.setGlassStrength(app, 75)
        assertEquals(75, ExpressivePrefs.look.glassStrength)
        awaitDisk("glass_tint=75") { sp().getInt("glass_tint", -1) == 75 }

        // 中线 ±5% 吸附回默认 50（与 SimpMusic 的 Liquid glass look 相同）
        ExpressivePrefs.setGlassStrength(app, 52)
        assertEquals(50, ExpressivePrefs.look.glassStrength)
        awaitDisk("glass_tint snapped to 50") { sp().getInt("glass_tint", -1) == 50 }

        // 越界夹紧：999 落到着色端 100，负值落到清透端 0（清透玻璃，不是关闭）
        ExpressivePrefs.setGlassStrength(app, 999)
        assertEquals(100, ExpressivePrefs.look.glassStrength)
        ExpressivePrefs.setGlassStrength(app, -20)
        assertEquals(0, ExpressivePrefs.look.glassStrength)
        assertEquals(0, ExpressivePrefs.look.glassStrength)
        ExpressivePrefs.setGlassStrength(app, 35)
        assertEquals(35, ExpressivePrefs.look.glassStrength)

        // 冷启动重新从磁盘读取仍保持
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertEquals(35, ExpressivePrefs.look.glassStrength)
    }

    @Test
    fun legacy_glass_strength_migrates_to_tint_and_drops_old_key() {
        val disk = sp()
        disk.edit().clear().putInt("glass_strength", 100).commit()
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        // 旧默认 100 强度 → 新默认 50（标准外观），且移除旧键。
        assertEquals(50, ExpressivePrefs.look.glassStrength)
        awaitDisk("migrated to glass_tint=50") {
            val d = sp()
            d.getInt("glass_tint", -1) == 50 && !d.contains("glass_strength")
        }

        disk.edit().clear().putInt("glass_strength", 0).commit()
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertEquals(0, ExpressivePrefs.look.glassStrength)

        disk.edit().clear().putInt("glass_strength", 70).commit()
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertEquals(35, ExpressivePrefs.look.glassStrength)
    }

    @Test
    fun glass_tint_is_local_look_preference_and_survives_imported_sync() {
        ExpressivePrefs.setGlassStrength(app, 45)
        ExpressivePrefs.applyImportedSync(
            app,
            theme = "expressive",
            appearance = "Light",
            playerStyle = "Immersive",
            trLang = "Zh",
            motion = false,
            dynamicColor = false,
        )
        assertEquals(45, ExpressivePrefs.look.glassStrength)
        assertEquals(ExAppearance.Light, ExpressivePrefs.look.appearance)
        awaitDisk("glass_tint kept after sync") {
            val disk = sp()
            disk.getInt("glass_tint", -1) == 45 && disk.getString("appearance", null) == "Light"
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
    fun a11y_defaults_off_persist_and_clamp_font_scale() {
        assertFalse(ExpressivePrefs.look.highContrast)
        assertFalse(ExpressivePrefs.look.eink)
        assertEquals(1.0f, ExpressivePrefs.look.fontScale)

        ExpressivePrefs.setHighContrast(app, true)
        ExpressivePrefs.setEink(app, true)
        ExpressivePrefs.setFontScale(app, 1.3f)
        assertTrue(ExpressivePrefs.look.highContrast)
        assertTrue(ExpressivePrefs.look.eink)
        assertEquals(1.3f, ExpressivePrefs.look.fontScale)
        awaitDisk("a11y prefs flushed") {
            val disk = sp()
            disk.getBoolean("high_contrast", false) &&
                disk.getBoolean("eink", false) &&
                disk.getFloat("font_scale", 1.0f) == 1.3f
        }

        // 上限 / 下限 / 非法值夹取；同步快照不改写本机无障碍偏好。
        ExpressivePrefs.setFontScale(app, 9f)
        assertEquals(ExpressivePrefs.FONT_SCALE_MAX, ExpressivePrefs.look.fontScale)
        ExpressivePrefs.setFontScale(app, 0.1f)
        assertEquals(ExpressivePrefs.FONT_SCALE_MIN, ExpressivePrefs.look.fontScale)
        assertEquals(1.0f, ExpressivePrefs.clampFontScale(Float.NaN))
        ExpressivePrefs.applyImportedSync(app, "expressive", "Light", "Circle", "Zh", true, true)
        assertTrue(ExpressivePrefs.look.highContrast)
        assertTrue(ExpressivePrefs.look.eink)
        assertEquals(ExpressivePrefs.FONT_SCALE_MIN, ExpressivePrefs.look.fontScale)

        // 冷启动重新读盘。
        ExpressivePrefs.setFontScale(app, 1.2f)
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertTrue(ExpressivePrefs.look.highContrast)
        assertTrue(ExpressivePrefs.look.eink)
        assertEquals(1.2f, ExpressivePrefs.look.fontScale)
    }

    @Test
    fun imported_sync_applies_look_but_theme_always_stays_expressive() {
        // 旧版快照里携带 classic：导入后仍停留在表现力，外观与未知档位回落按既有口径落盘。
        ExpressiveUiHolder.ui = ExUiState(view = ExView.Search, searchQuery = "stale")
        ExpressivePrefs.applyImportedSync(
            app,
            theme = "classic",
            appearance = "Neon",
            playerStyle = "3D",
            trLang = "Fr",
            motion = false,
            dynamicColor = false,
        )
        assertTrue(ExpressivePrefs.enabled)
        assertEquals(
            ExpressiveLook(appearance = ExAppearance.Dark, playerStyle = ExPlayerStyle.AppleMusic, motion = false, dynamicColor = false),
            ExpressivePrefs.look,
        )
        awaitDisk("imported legacy sync flushed as expressive") {
            val disk = sp()
            disk.getString("theme", null) == ExpressivePrefs.THEME_EXPRESSIVE &&
                disk.getString("appearance", null) == "Dark" &&
                disk.getString("player_style", null) == "AppleMusic" &&
                !disk.getBoolean("motion", true) &&
                !disk.getBoolean("dynamic_color", true)
        }

        // 导入 expressive 外观：写盘并可冷启动恢复
        ExpressivePrefs.applyImportedSync(app, "expressive", "Light", "Circle", "Zh", true, false)
        assertEquals(ExAppearance.Light, ExpressivePrefs.look.appearance)
        assertEquals(ExPlayerStyle.Circle, ExpressivePrefs.look.playerStyle)
        assertEquals(ExTrLang.Zh, ExpressivePrefs.look.trLang)
        assertTrue(ExpressivePrefs.look.motion)
        assertFalse(ExpressivePrefs.look.dynamicColor)

        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertTrue(ExpressivePrefs.enabled)
        assertEquals(ExAppearance.Light, ExpressivePrefs.look.appearance)
        assertEquals(ExPlayerStyle.Circle, ExpressivePrefs.look.playerStyle)
        assertEquals(ExTrLang.Zh, ExpressivePrefs.look.trLang)
        assertTrue(ExpressivePrefs.look.motion)
        assertFalse(ExpressivePrefs.look.dynamicColor)
    }

    @Test
    fun word_mode_defaults_on_persists_switch_and_survives_import_sync() {
        // 默认逐词高亮
        assertTrue(ExpressivePrefs.look.wordMode)
        ExpressivePrefs.setWordMode(app, false)
        assertFalse(ExpressivePrefs.look.wordMode)
        awaitDisk("word_mode flushed false") {
            !sp().getBoolean("word_mode", true)
        }
        // 重启恢复为逐句
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertFalse(ExpressivePrefs.look.wordMode)

        // 主题备份导入同步不覆盖本机逐词/逐句偏好
        ExpressivePrefs.applyImportedSync(app, "expressive", "Light", "Circle", "Zh", true, true)
        assertFalse(ExpressivePrefs.look.wordMode)
        assertTrue(ExpressivePrefs.look.motion)
    }

    @Test
    fun lyric_tuning_persists_partial_overrides_and_clears_back_to_follow_style() {
        assertEquals(ExLyricTuning.NONE, ExpressivePrefs.look.lyricTuning)
        val tuning = ExLyricTuning(
            layout = ExLyricLayout.Split,
            align = ExLyricAlign.Start,
            highlight = ExLyricHighlight.WordSweep,
            effect = ExLyricEffect.Glow,
            effectIntensity = 0.6f,
            currentScale = 1.65f,
            otherScale = 0.85f,
            lineGapScale = 1.3f,
        )
        ExpressivePrefs.setLyricTuning(app, tuning)
        assertEquals(tuning, ExpressivePrefs.look.lyricTuning)
        awaitDisk("lyric_tuning flushed") { !sp().getString("lyric_tuning", null).isNullOrBlank() }

        // 模拟进程重启后完整恢复
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertEquals(tuning, ExpressivePrefs.look.lyricTuning)

        // 恢复跟随样式：清空覆盖与磁盘键
        ExpressivePrefs.clearLyricTuning(app)
        assertTrue(ExpressivePrefs.look.lyricTuning.isDefault)
        awaitDisk("lyric_tuning removed") { !sp().contains("lyric_tuning") }
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        assertTrue(ExpressivePrefs.look.lyricTuning.isDefault)
    }

    @Test
    fun lyric_tuning_ignores_unknown_values_when_reading_disk() {
        sp().edit().putString("lyric_tuning", "layout=Bogus;align=Start;current=9;gap=oops").commit()
        ExpressivePrefs.resetForTests()
        ExpressivePrefs.ensure(app)
        val tuning = ExpressivePrefs.look.lyricTuning
        assertEquals(null, tuning.layout)
        assertEquals(ExLyricAlign.Start, tuning.align)
        assertEquals(ExLyricTuning.CURRENT_MAX, tuning.currentScale)
        assertEquals(null, tuning.lineGapScale)
    }

    @Test
    fun cold_start_rereads_persisted_look() {
        ExpressivePrefs.setAppearance(app, ExAppearance.Light)
        ExpressivePrefs.setPlayerStyle(app, ExPlayerStyle.Immersive)
        awaitDisk("theme+look flushed") {
            sp().getString("theme", null) == ExpressivePrefs.THEME_EXPRESSIVE &&
                sp().getString("player_style", null) == "Immersive"
        }

        // 模拟进程重启：清掉内存缓存后从磁盘重读
        ExpressivePrefs.resetForTests()
        assertTrue(ExpressivePrefs.enabled)
        ExpressivePrefs.ensure(app)
        assertTrue(ExpressivePrefs.enabled)
        assertEquals(ExAppearance.Light, ExpressivePrefs.look.appearance)
        assertEquals(ExPlayerStyle.Immersive, ExpressivePrefs.look.playerStyle)
    }
}