package com.myt.cover.macrobenchmark

import android.os.SystemClock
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
                // 用 The Daily + 固定单集标题定位阅读器；编辑式节目页不再显示旧「有文字稿」标记。
                val daily = waitForPoster("The Daily", minTop = h / 5)
                assertNotNull("海报墙 The Daily 不可见", daily)
                daily!!.click()
                assertTrue("节目详情未打开", device.wait(Until.hasObject(By.text("最新一集")), 3_000L))
                val latestEpisode = device.wait(Until.findObject(By.textContains("Grand Theft Auto")), 4_000L)
                assertNotNull("节目详情未找到 The Daily 最新单集", latestEpisode)
                latestEpisode!!.click()
                assertTrue("单集页未打开", device.wait(Until.hasObject(By.text("读文字稿")), 3_000L)
                    || device.wait(Until.hasObject(By.text("读全文")), 3_000L))
                // 单集页主操作「读文字稿」首屏固定可见，作为稳定入口；预览区「读全文」随文字稿异步加载。
                val read = device.wait(Until.findObject(By.text("读文字稿")), 1_500L)
                    ?: device.wait(Until.findObject(By.text("读全文")), 500L)
                assertNotNull("单集页阅读器入口未出现", read)
                read!!.click()
                // 阅读器顶栏的「在本集里查找」是稳定锚点（contentDescription）。
                assertTrue("文字稿阅读器未打开", device.wait(Until.hasObject(By.desc("在本集里查找")), 5_000L))
                device.wait(Until.gone(By.textContains("正在加载文字稿")), 5_000L)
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
            val show = waitForPoster("The Daily", minTop = h / 5)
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
            assertTrue("我的浮层未打开", device.wait(Until.hasObject(By.text("本月收听")), 2_000L))
            device.waitForIdle()
            Thread.sleep(300L)
            device.pressBack()
            assertTrue("我的浮层未关闭", device.wait(Until.gone(By.text("本月收听")), 2_000L))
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

    /** Motion 3.0：节目页 push/pop（含共享封面启动/回归）连续往返，量转场帧。 */
    @Test
    fun pushPopFrames() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = { launchWall() },
        ) {
            val h = device.displayHeight
            repeat(2) {
                val show = waitForPoster("The Daily", minTop = h / 5)
                assertNotNull("海报墙 The Daily 不可见", show)
                show!!.click()
                assertTrue("节目详情 push 未完成", device.wait(Until.hasObject(By.text("最新一集")), 3_000L))
                device.waitForIdle()
                Thread.sleep(350L)
                device.pressBack()
                assertTrue("节目详情 pop 未回到海报墙", device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 3_000L))
                device.waitForIdle()
                Thread.sleep(350L)
            }
        }
    }

    /** Motion 3.0：播放器「更多」GlassSheet 打开/预测返回关闭，量跟手与 spring 进出帧。 */
    @Test
    fun sheetOpenCloseFrames() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = { launchWall() },
        ) {
            repeat(2) {
                val pill = device.wait(Until.findObject(By.desc("展开播放控制")), 2_000L)
                assertNotNull("底栏播放胶囊未找到", pill)
                pill!!.click()
                assertTrue("播放器未打开", device.wait(Until.hasObject(By.desc("收起播放器")), 2_500L))
                device.waitForIdle()
                Thread.sleep(350L)
                val more = device.wait(Until.findObject(By.desc("更多")), 1_500L)
                assertNotNull("播放器更多按钮未找到", more)
                more!!.click()
                assertTrue("更多面板未打开", device.wait(Until.hasObject(By.text("查看节目")), 2_000L))
                device.waitForIdle()
                Thread.sleep(300L)
                device.pressBack()
                assertTrue("更多面板未关闭", device.wait(Until.gone(By.text("查看节目")), 2_000L))
                device.waitForIdle()
                Thread.sleep(250L)
                device.pressBack()
                assertTrue("播放器未关闭", device.wait(Until.gone(By.desc("收起播放器")), 2_500L))
                device.waitForIdle()
                Thread.sleep(250L)
            }
        }
    }

    /** Motion 3.0：底栏胶囊 → 播放器整页浮层打开/关闭，量浮层转场与背层让位帧。 */
    @Test
    fun playerOpenCloseFrames() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = { launchWall() },
        ) {
            repeat(2) {
                val pill = device.wait(Until.findObject(By.desc("展开播放控制")), 2_000L)
                assertNotNull("底栏播放胶囊未找到", pill)
                pill!!.click()
                assertTrue("播放器未打开", device.wait(Until.hasObject(By.desc("收起播放器")), 2_500L))
                device.waitForIdle()
                Thread.sleep(380L)
                device.pressBack()
                assertTrue("播放器未关闭", device.wait(Until.gone(By.desc("收起播放器")), 2_500L))
                device.waitForIdle()
                Thread.sleep(300L)
            }
        }
    }

    /** Motion 3.0：底栏单容器变形（折叠 50dp 胶囊 ↔ 展开 tab 条），量展开/收起帧。 */
    @Test
    fun dockMorphFrames() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = { launchWall() },
        ) {
            val h = device.displayHeight
            repeat(2) {
                val expand = device.wait(Until.findObject(By.desc("展开底栏")), 2_000L)
                assertNotNull("底栏展开钮未找到", expand)
                expand!!.click()
                assertTrue("底栏未展开", device.wait(Until.hasObject(By.text("电台")), 2_000L))
                device.waitForIdle()
                Thread.sleep(300L)
                // 展开态 tab 位于屏幕底部；过滤掉可能同名但位于顶栏的节点。
                val podcastTab = device.findObjects(By.text("播客"))
                    .firstOrNull { it.visibleBounds.top > h * 0.7f }
                assertNotNull("底栏播客 tab 未找到", podcastTab)
                podcastTab!!.click()
                assertTrue("底栏未收起", device.wait(Until.hasObject(By.desc("展开底栏")), 2_000L))
                device.waitForIdle()
                Thread.sleep(250L)
            }
        }
    }

    /** 电台墙滑动：覆盖 37k 目录自绘虚拟墙平移/4 格桶窗口/可见性门控（修复 PERF-RECOMP-001 后回归）。 */
    @Test
    fun radioWallScrollFrames() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = { launchRadioWall() },
        ) {
            val w = device.displayWidth
            val h = device.displayHeight
            repeat(2) {
                device.swipe(w / 2, (h * 0.68f).toInt(), w / 2, (h * 0.34f).toInt(), 18)
                device.waitForIdle()
                device.swipe(w / 2, (h * 0.34f).toInt(), w / 2, (h * 0.68f).toInt(), 18)
                device.waitForIdle()
            }
        }
    }

/** 电台详情 → 播放直播 → 播放页「更多」开关实时识别 → 收起播放器：覆盖直播/HLS 与抽头实时识别 UI。 */
    @Test
    fun radioLiveAsrFrames() {
        rule.measureRepeated(
            packageName = target,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = baselineProfile,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = { launchRadioWall() },
        ) {
            val station = device.wait(Until.findObject(By.descContains("Radio Paradise Main Mix")), 3_000L)
            assertNotNull("电台墙未找到 Radio Paradise Main Mix", station)
            station!!.click()
            assertTrue("电台详情未打开", device.wait(Until.hasObject(By.text("今天节目单")), 4_000L))
            val listen = device.wait(Until.findObject(By.text("收听直播")), 2_000L)
                ?: device.wait(Until.findObject(By.text("继续直播")), 1_500L)
                ?: device.wait(Until.findObject(By.text("暂停直播")), 1_000L)
            assertNotNull("电台详情未找到收听直播按钮", listen)
            listen!!.click()
            assertTrue("直播播放页未打开", device.wait(Until.hasObject(By.desc("更多")), 5_000L))
            Thread.sleep(500L)
            val more = device.wait(Until.findObject(By.desc("更多")), 2_500L)
            assertNotNull("播放页更多按钮未找到", more)
            more!!.click()
            val liveToggle = device.wait(Until.findObject(By.text("实时识别")), 2_500L)
                ?: device.wait(Until.findObject(By.text("停止实时识别")), 1_500L)
            assertNotNull("更多面板未找到实时识别开关", liveToggle)
            liveToggle!!.click()
            Thread.sleep(500L)
            device.waitForIdle()
            device.findObjects(By.desc("收起播放器")).firstOrNull()?.click()
            device.waitForIdle()
        }
    }

private fun androidx.benchmark.macro.MacrobenchmarkScope.launchRadioWall() {
        launchWall()
        val expandDock = device.wait(Until.findObject(By.desc("展开底栏")), 2_000L)
        if (expandDock != null) {
            expandDock.click()
            device.waitForIdle()
        }
        val radioTab = device.wait(Until.findObject(By.text("电台")), 3_000L)
        assertNotNull("底部电台 tab 未找到", radioTab)
        radioTab!!.click()
        device.wait(Until.gone(By.textContains("正在加载电台目录")), 15_000L)
        assertTrue(
            "电台墙未就绪",
            device.wait(Until.hasObject(By.descContains("Radio Paradise Main Mix")), 12_000L),
        )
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

    /**
     * Compose 海报卡片的语义节点在不同系统/无障碍配置下可能是 contentDescription，也可能只暴露文本子节点；
     * 两种都接受，并按可见区域过滤，避免匹配到折叠区或底部迷你播放器里的同名节点。
     */
    private fun androidx.benchmark.macro.MacrobenchmarkScope.waitForPoster(
        name: String,
        minTop: Int = 0,
        timeoutMs: Long = 5_000L,
    ): UiObject2? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            findPoster(name, minTop)?.let { return it }
            Thread.sleep(100L)
        }
        return findPoster(name, minTop)
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.findPoster(
        name: String,
        minTop: Int = 0,
    ): UiObject2? {
        val candidates = device.findObjects(By.desc(name)) + device.findObjects(By.text(name))
        return candidates.firstOrNull {
            val b = it.visibleBounds
            b.width() > 16 && b.height() > 16 && b.top >= minTop && b.bottom <= device.displayHeight
        }
    }
}
