package com.myt.cover.data

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 底栏偏好：默认未写入（读取端归一化默认顺序），顺序 / 隐藏集合 / 搜索钮开关跨实例持久化。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DockPrefsTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test
    fun dock_prefs_default_empty_and_persist_across_instances() {
        val store = PrefsStore(app)
        assertEquals("", store.dockOrder)
        assertTrue(store.dockHidden.isEmpty())
        assertTrue(store.dockSearchVisible)
        assertEquals(DockLayoutRules.DEFAULT_ORDER, DockLayoutRules.parseOrder(store.dockOrder))
        assertTrue(DockLayoutRules.parseHidden(store.dockHidden).isEmpty())

        val order = DockLayoutRules.move(DockLayoutRules.DEFAULT_ORDER, DockItem.Music, -3)
        store.dockOrder = DockLayoutRules.encodeOrder(order)
        store.dockHidden = DockLayoutRules.encodeHidden(setOf(DockItem.Discover, DockItem.Radio))
        store.dockSearchVisible = false

        val reopened = PrefsStore(app)
        assertEquals(order, DockLayoutRules.parseOrder(reopened.dockOrder))
        assertEquals(setOf(DockItem.Radio, DockItem.Discover), DockLayoutRules.parseHidden(reopened.dockHidden))
        assertFalse(reopened.dockSearchVisible)

        // 读出的集合是可写副本，外部修改不污染已存偏好。
        reopened.dockHidden.toMutableSet().add("Music")
        assertEquals(setOf("Discover", "Radio"), PrefsStore(app).dockHidden)
    }
}
