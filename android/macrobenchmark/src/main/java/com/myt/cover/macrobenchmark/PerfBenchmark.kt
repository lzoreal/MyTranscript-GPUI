package com.myt.cover.macrobenchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 性能审计收益复核（Macrobenchmark）：
 * - 冷/温/热启动：StartupTimingMetric（冷启动含 Splash 与 reportFullyDrawn）
 * - 海报墙滚动 / 搜索开关 / 文字稿滚动：FrameTimingMetric
 *
 * 运行：`ANDROID_SERIAL=emulator-5554 ./gradlew :macrobenchmark:connectedBenchmarkAndroidTest`
 * 模拟器软件渲染结果仅作相对基线；`androidx.benchmark.suppressErrors=EMULATOR` 已在模块配置中显式声明。
 */
@RunWith(AndroidJUnit4::class)
class PerfBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    private val target = "com.myt.cover"

    private val baselineProfile =
        CompilationMode.Partial(
            baselineProfileMode = BaselineProfileMode.UseIfAvailable,
            warmupIterations = 1,
        )

    @Test
    fun coldStartup() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.COLD,
            iterations = 5,
            setupBlock = {
                device.executeShellCommand("pm grant $target android.permission.POST_NOTIFICATIONS")
            },
        ) {
            pressHome()
            startActivityAndWait()
            device.wait(Until.gone(By.textContains("正在载入")), 8_000L)
            assertTrue("冷启动后海报墙未就绪", device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 8_000L))
        }
    }

    @Test
    fun warmStartup() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                device.executeShellCommand("pm grant $target android.permission.POST_NOTIFICATIONS")
                launchWall()
                // 结束 Activity 但保留进程，让下一次启动走温启动（进程存活、Activity 重建）。
                device.pressBack()
                assertTrue(
                    "温启动准备：Activity 未结束",
                    device.wait(Until.gone(By.desc("搜索（长按更多）")), 3_000L),
                )
                assertTrue("温启动准备：进程未保活", isProcessAlive())
            },
        ) {
            pressHome()
            startActivityAndWait()
            device.wait(Until.gone(By.textContains("正在载入")), 8_000L)
            assertTrue("温启动后海报墙未就绪", device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 8_000L))
        }
    }

    @Test
    fun hotStartup() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.HOT,
            iterations = 5,
            setupBlock = {
                launchWall()
                // 只按 Home 让 Activity 退后台而不销毁，再次启动直接复用已有 Activity。
                pressHome()
                assertTrue("热启动准备：进程未保活", isProcessAlive())
            },
        ) {
            startActivityAndWait()
            device.wait(Until.gone(By.textContains("正在载入")), 8_000L)
            assertTrue("热启动后海报墙未就绪", device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 8_000L))
        }
    }

    @Test
    fun wallScrollFrames() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = { launchWall() },
        ) {
            val w = device.displayWidth
            val h = device.displayHeight
            repeat(2) {
                device.swipe(w / 2, (h * 0.72f).toInt(), w / 2, (h * 0.32f).toInt(), 18)
                device.waitForIdle()
                device.swipe(w / 2, (h * 0.32f).toInt(), w / 2, (h * 0.72f).toInt(), 18)
                device.waitForIdle()
            }
        }
    }

    @Test
    fun searchOpenCloseFrames() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = { launchWall() },
        ) {
            val searchButton = device.wait(Until.findObject(By.desc("搜索（长按更多）")), 1_500L)
            assertNotNull("海报墙搜索入口未找到", searchButton)
            searchButton!!.click()
            val input = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 2_500L)
            assertNotNull("搜索浮层未打开", input)
            input!!.text = "The"
            Thread.sleep(600L)
            device.waitForIdle()
            // 关闭按钮位于状态栏下方左上角（top≈87），直接等待语义节点，避免被高度比例过滤或瞬时刷新漏掉。
            val close = device.wait(Until.findObject(By.desc("关闭搜索")), 1_500L)
            assertNotNull("关闭搜索按钮未找到", close)
            close!!.click()
            assertTrue("搜索浮层未关闭", device.wait(Until.gone(By.clazz("android.widget.EditText")), 2_500L))
        }
    }

    @Test
    fun readerScrollFrames() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                launchWall()
                val h = device.displayHeight
                assertTrue("海报墙未出现 The Daily", device.wait(Until.hasObject(By.desc("The Daily")), 3_000L))
                val daily = visible(By.desc("The Daily"), minTop = h / 5)
                assertNotNull("The Daily 海报不可见", daily)
                daily!!.click()
                assertTrue("节目详情未打开", device.wait(Until.hasObject(By.text("最新一集")), 3_000L))
                assertTrue("详情页文字稿入口未出现", device.wait(Until.hasObject(By.text("文字稿")), 3_000L))
                val transcript = device.findObjects(By.text("文字稿"))
                    .firstOrNull { it.visibleBounds.centerY() > h / 2 }
                assertNotNull("详情页未找到可点击的文字稿入口", transcript)
                transcript!!.click()
                assertTrue("文字稿阅读器未打开", device.wait(Until.hasObject(By.text("精听")), 5_000L))
                // 「在本集里查找」是顶栏按钮的 contentDescription，不是文本节点。
                assertTrue("阅读器在本集查找入口未出现", device.wait(Until.hasObject(By.desc("在本集里查找")), 3_000L))
            },
        ) {
            val w = device.displayWidth
            val h = device.displayHeight
            repeat(2) {
                device.swipe(w / 2, (h * 0.78f).toInt(), w / 2, (h * 0.35f).toInt(), 18)
                device.waitForIdle()
                device.swipe(w / 2, (h * 0.35f).toInt(), w / 2, (h * 0.78f).toInt(), 18)
                device.waitForIdle()
            }
        }
    }

    @Test
    fun motionTransitionsFrames() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = { launchWall() },
        ) {
            val h = device.displayHeight
            val show = visible(By.desc("The Daily"), minTop = h / 5)
            assertNotNull("海报墙 The Daily 不可见", show)
            show!!.click()
            assertTrue("节目详情 push 未完成", device.wait(Until.hasObject(By.text("最新一集")), 3_000L))
            device.waitForIdle()
            Thread.sleep(450L)
            device.pressBack()
            assertTrue("节目详情 pop 未回到海报墙", device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 3_000L))
            device.waitForIdle()
            Thread.sleep(450L)

            val meButton = device.wait(Until.findObject(By.desc("我的")), 1_500L)
            assertNotNull("海报墙「我的」入口未找到", meButton)
            meButton!!.click()
            assertTrue("我的浮层未打开", device.wait(Until.hasObject(By.desc("返回")), 2_000L))
            device.waitForIdle()
            Thread.sleep(300L)
            device.pressBack()
            assertTrue("我的浮层未关闭", device.wait(Until.gone(By.desc("返回")), 2_000L))
            device.waitForIdle()
            Thread.sleep(300L)

            val searchButton = device.wait(Until.findObject(By.desc("搜索（长按更多）")), 1_500L)
            assertNotNull("海报墙搜索入口未找到", searchButton)
            searchButton!!.click()
            assertTrue("搜索浮层未打开", device.wait(Until.hasObject(By.clazz("android.widget.EditText")), 2_500L))
            device.waitForIdle()
            Thread.sleep(300L)
            val close = device.wait(Until.findObject(By.desc("关闭搜索")), 1_500L)
            assertNotNull("关闭搜索按钮未找到", close)
            close!!.click()
            assertTrue("搜索浮层未关闭", device.wait(Until.gone(By.clazz("android.widget.EditText")), 2_500L))
            device.waitForIdle()
            Thread.sleep(250L)
        }
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.isProcessAlive(): Boolean =
        device.executeShellCommand("pidof $target").trim().isNotEmpty()

    private fun androidx.benchmark.macro.MacrobenchmarkScope.launchWall() {
        device.executeShellCommand("pm grant $target android.permission.POST_NOTIFICATIONS")
        pressHome()
        startActivityAndWait()
        device.wait(Until.gone(By.textContains("正在载入")), 8_000L)
        assertTrue("海报墙未就绪", device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 8_000L))
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.visible(
        selector: androidx.test.uiautomator.BySelector,
        minTop: Int = 0,
    ): UiObject2? = device.findObjects(selector).firstOrNull {
        val b = it.visibleBounds
        b.width() > 16 && b.height() > 16 && b.top >= minTop && b.bottom <= device.displayHeight
    }
}