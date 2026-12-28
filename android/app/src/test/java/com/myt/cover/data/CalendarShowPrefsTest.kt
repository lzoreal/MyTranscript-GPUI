package com.myt.cover.data

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 更新日历「显示节目」偏好：默认空集（全部显示），隐藏集合跨实例持久化。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CalendarShowPrefsTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test
    fun hidden_shows_default_empty_and_persist_across_instances() {
        val store = PrefsStore(app)
        assertTrue(store.calendarHiddenShows.isEmpty())

        store.calendarHiddenShows = setOf("daily", "hardfork")
        val reopened = PrefsStore(app).calendarHiddenShows
        assertEquals(setOf("daily", "hardfork"), reopened)

        reopened.toMutableSet().add("mutable-copy-does-not-leak")
        assertEquals(setOf("daily", "hardfork"), PrefsStore(app).calendarHiddenShows)

        store.calendarHiddenShows = emptySet()
        assertTrue(PrefsStore(app).calendarHiddenShows.isEmpty())
    }
}