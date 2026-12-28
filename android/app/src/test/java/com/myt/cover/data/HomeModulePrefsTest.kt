package com.myt.cover.data

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 首页模块偏好：默认未写入 = 空（读取端归一化为默认顺序 / 全开），顺序与隐藏集合跨实例持久化。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HomeModulePrefsTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test
    fun home_module_prefs_default_empty_and_persist_across_instances() {
        val store = PrefsStore(app)
        assertEquals("", store.homeModuleOrder)
        assertTrue(store.homeModuleHidden.isEmpty())
        assertEquals(HomeLayoutRules.DEFAULT_ORDER, HomeLayoutRules.parseOrder(store.homeModuleOrder))
        assertTrue(HomeLayoutRules.parseHidden(store.homeModuleHidden).isEmpty())

        val order = HomeLayoutRules.move(HomeLayoutRules.DEFAULT_ORDER, HomeModule.Latest, -3)
        store.homeModuleOrder = HomeLayoutRules.encodeOrder(order)
        store.homeModuleHidden = HomeLayoutRules.encodeHidden(setOf(HomeModule.Hero, HomeModule.Discover))

        val reopened = PrefsStore(app)
        assertEquals(order, HomeLayoutRules.parseOrder(reopened.homeModuleOrder))
        assertEquals(setOf(HomeModule.Hero, HomeModule.Discover), HomeLayoutRules.parseHidden(reopened.homeModuleHidden))

        // 读出的集合是可写副本，外部修改不污染已存偏好。
        reopened.homeModuleHidden.toMutableSet().add("Queue")
        assertEquals(setOf("Hero", "Discover"), PrefsStore(app).homeModuleHidden)
    }
}