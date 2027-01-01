package com.myt.cover.data

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 首页模块偏好：默认未写入（读取端归一化默认顺序，VM 启动时按迁移版本并入默认关闭模块），顺序 / 隐藏集合 / 样式 / 迁移版本跨实例持久化。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HomeModulePrefsTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test
    fun home_module_prefs_default_empty_and_persist_across_instances() {
        val store = PrefsStore(app)
        assertEquals("", store.homeModuleOrder)
        assertTrue(store.homeModuleHidden.isEmpty())
        assertTrue(store.homeModuleStyles.isEmpty())
        assertEquals(0, store.homeModuleDefaultsVersion)
        assertEquals(HomeLayoutRules.DEFAULT_ORDER, HomeLayoutRules.parseOrder(store.homeModuleOrder))
        assertTrue(HomeLayoutRules.parseHidden(store.homeModuleHidden).isEmpty())
        assertTrue(HomeLayoutRules.parseStyles(store.homeModuleStyles).isEmpty())

        val order = HomeLayoutRules.move(HomeLayoutRules.DEFAULT_ORDER, HomeModule.Latest, -3)
        store.homeModuleOrder = HomeLayoutRules.encodeOrder(order)
        store.homeModuleHidden = HomeLayoutRules.encodeHidden(setOf(HomeModule.Hero, HomeModule.Discover))
        store.homeModuleStyles = HomeLayoutRules.encodeStyles(
            mapOf(HomeModule.Resume to "stack", HomeModule.Stats to "ring")
        )
        store.homeModuleDefaultsVersion = HomeLayoutRules.HIDDEN_DEFAULTS_VERSION

        val reopened = PrefsStore(app)
        assertEquals(order, HomeLayoutRules.parseOrder(reopened.homeModuleOrder))
        assertEquals(setOf(HomeModule.Hero, HomeModule.Discover), HomeLayoutRules.parseHidden(reopened.homeModuleHidden))
        assertEquals(
            mapOf(HomeModule.Resume to "stack", HomeModule.Stats to "ring"),
            HomeLayoutRules.parseStyles(reopened.homeModuleStyles),
        )
        assertEquals(HomeLayoutRules.HIDDEN_DEFAULTS_VERSION, reopened.homeModuleDefaultsVersion)

        // 读出的集合是可写副本，外部修改不污染已存偏好。
        reopened.homeModuleHidden.toMutableSet().add("Queue")
        assertEquals(setOf("Hero", "Discover"), PrefsStore(app).homeModuleHidden)
        assertEquals("Resume=stack,Stats=ring", PrefsStore(app).homeModuleStyles)
    }
}