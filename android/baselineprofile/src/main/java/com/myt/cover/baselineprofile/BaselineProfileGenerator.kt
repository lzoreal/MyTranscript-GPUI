package com.myt.cover.baselineprofile

import android.Manifest
import android.os.ParcelFileDescriptor
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 生成 release 构建消费的 Baseline Profile（输出到 app/src/release/generated/baselineProfiles）。
 * 在真机/模拟器上运行：`./gradlew :app:generateReleaseBaselineProfile`（或先只编 `:baselineprofile:assembleBenchmark`）。
 * 覆盖关键旅程：冷启动到海报墙首帧、墙面纵向滚动、搜索浮层输入、节目详情、文字稿阅读滚动、播放器起播。
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @get:Rule
    val notifications: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    /**
     * 自仪器化测试的 GrantPermissionRule 授权对象是测试包，首启仍可能弹出通知权限框挡住整条旅程；
     * 直接对被测包执行 pm grant，确保海报墙、搜索、阅读器与播放器步骤真实可达。
     */
    @Before
    fun grantTargetNotificationPermission() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val output = automation.executeShellCommand(
            "pm grant com.myt.cover android.permission.POST_NOTIFICATIONS",
        )
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    @Test
    fun startupAndKeyJourneys() {
        val target = "com.myt.cover"
        rule.collect(
            packageName = target,
            includeInStartupProfile = true,
        ) {
            pressHome()
            startActivityAndWait()
            assertTrue(
                "未进入被测应用",
                device.wait(Until.hasObject(By.pkg(target).depth(0)), 5_000L),
            )
            // 数据加载完成后首屏是海报墙；等 Loading 文案消失再交互，避免把加载态当稳定态。
            device.wait(Until.gone(By.textContains("正在载入")), 8_000L)
            assertTrue(
                "海报墙未就绪（是否被权限弹窗遮挡）",
                device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 10_000L),
            )

            val w = device.displayWidth
            val h = device.displayHeight

            // 墙面滚动（首屏卡片组合与滚动复用）。
            device.swipe(w / 2, (h * 0.72f).toInt(), w / 2, (h * 0.32f).toInt(), 18)
            device.waitForIdle()
            device.swipe(w / 2, (h * 0.32f).toInt(), w / 2, (h * 0.72f).toInt(), 18)
            device.waitForIdle()

            // 搜索浮层：打开、输入关键词、等待结果、关闭。
            val search = device.findVisibleObject(By.desc("搜索（长按更多）"), minTop = h / 4)
            assertNotNull("海报墙搜索入口未找到", search)
            search!!.click()
            val input = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 4_000L)
            assertNotNull("搜索浮层未打开", input)
            input!!.text = "The"
            Thread.sleep(900L)
            device.waitForIdle()
            // 关闭按钮位于左上角状态栏下方（top≈87），不能按高度比例过滤，否则浮层不会关闭、后续旅程全部偏移。
            val close = device.wait(Until.findObject(By.desc("关闭搜索")), 2_000L)
            assertNotNull("搜索关闭按钮未找到", close)
            close!!.click()
            assertTrue(
                "搜索浮层未关闭",
                device.wait(Until.gone(By.clazz("android.widget.EditText")), 3_000L),
            )
            assertTrue(
                "关闭搜索后未回到海报墙",
                device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 3_000L),
            )

            // 节目详情 -> 文字稿阅读器（覆盖详情页、文字稿加载与长列表滚动）。
            assertTrue("海报墙未出现 The Daily", device.wait(Until.hasObject(By.desc("The Daily")), 3_000L))
            val daily = device.findVisibleObject(By.desc("The Daily"), minTop = h / 5)
            assertNotNull("The Daily 海报不可见", daily)
            daily!!.click()
            assertTrue("节目详情未打开", device.wait(Until.hasObject(By.text("最新一集")), 4_000L))
            val transcript = device.findObjects(By.text("文字稿"))
                .firstOrNull { it.visibleBounds.centerY() > h / 2 }
            assertNotNull("详情页未找到可点击的文字稿入口", transcript)
            transcript!!.click()
            assertTrue("文字稿阅读器未打开", device.wait(Until.hasObject(By.text("精听")), 5_000L))
            assertTrue(
                "阅读器在本集查找入口未出现",
                device.wait(Until.hasObject(By.desc("在本集里查找")), 4_000L),
            )
            device.swipe(w / 2, (h * 0.78f).toInt(), w / 2, (h * 0.35f).toInt(), 18)
            device.waitForIdle()
            device.swipe(w / 2, (h * 0.35f).toInt(), w / 2, (h * 0.78f).toInt(), 18)
            device.waitForIdle()
            val readerBack = device.findVisibleObject(By.desc("返回"), minTop = 0)
            assertNotNull("阅读器返回按钮未找到", readerBack)
            readerBack!!.click()
            assertTrue("未返回节目详情", device.wait(Until.hasObject(By.text("最新一集")), 3_000L))
            val detailBack = device.findVisibleObject(By.desc("返回"), minTop = 0)
            assertNotNull("节目详情返回按钮未找到", detailBack)
            detailBack!!.click()
            assertTrue(
                "未返回海报墙",
                device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 3_000L),
            )

            // 播放器起播：点推荐卡进入播放器并触发真实播放/缓冲路径，再收起回到墙面。
            assertTrue(
                "海报墙未出现推荐节目 How We Made Your Mother",
                device.wait(Until.hasObject(By.desc("How We Made Your Mother")), 3_000L),
            )
            val showCard = device.findVisibleObject(By.desc("How We Made Your Mother"), minTop = h / 5)
            assertNotNull("推荐节目卡片不可见", showCard)
            showCard!!.click()
            assertTrue("播放器未打开", device.wait(Until.hasObject(By.text("正在播放")), 4_000L))
            Thread.sleep(700L)
            val playPause = device.findVisibleObject(By.desc("播放"), minTop = h / 4)
                ?: device.findVisibleObject(By.desc("暂停"), minTop = h / 4)
            if (playPause != null) {
                playPause.click()
                Thread.sleep(600L)
                device.waitForIdle()
            }
            device.pressBack()
            assertTrue(
                "退出播放器后未回到海报墙",
                device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 3_000L),
            )
            device.waitForIdle()

            // 电台墙：切到底部「电台」tab，等内置目录流式载入后滑动墙面，覆盖 RadioWall 平移/可见性门控/瓦片组合。
            val radioTab = device.wait(Until.findObject(By.text("电台")), 4_000L)
            assertNotNull("底部电台 tab 未找到", radioTab)
            radioTab!!.click()
            device.wait(Until.gone(By.textContains("正在加载电台目录")), 15_000L)
            device.waitForIdle()
            assertTrue(
                "电台墙未就绪（BBC Radio 1 瓦片未出现）",
                device.wait(Until.hasObject(By.desc("BBC Radio 1")), 12_000L),
            )
            repeat(2) {
                device.swipe(w / 2, (h * 0.68f).toInt(), w / 2, (h * 0.34f).toInt(), 18)
                device.waitForIdle()
                device.swipe(w / 2, (h * 0.34f).toInt(), w / 2, (h * 0.68f).toInt(), 18)
                device.waitForIdle()
            }

            // 电台详情 → 播放直播（HLS）→ 播放页「更多」里开关实时识别，覆盖直播播放/抽头识别/实时条 UI。
            val station = device.findVisibleObject(By.desc("BBC Radio 1"), minTop = h / 4)
            assertNotNull("电台墙未找到 BBC Radio 1 瓦片", station)
            station!!.click()
            assertTrue("电台详情未打开", device.wait(Until.hasObject(By.text("今天节目单")), 4_000L))
            val listen = device.wait(Until.findObject(By.text("收听直播")), 2_000L)
                ?: device.wait(Until.findObject(By.text("继续直播")), 1_500L)
            assertNotNull("电台详情未找到收听直播按钮", listen)
            listen!!.click()
            assertTrue("直播播放页未打开", device.wait(Until.hasObject(By.desc("更多")), 5_000L))
            Thread.sleep(800L)
            val more = device.wait(Until.findObject(By.desc("更多")), 4_000L)
            if (more != null) {
                more.click()
                val liveToggle = device.wait(Until.findObject(By.text("实时识别")), 3_000L)
                    ?: device.wait(Until.findObject(By.text("停止实时识别")), 1_500L)
                if (liveToggle != null) {
                    liveToggle.click()
                    Thread.sleep(700L)
                    device.waitForIdle()
                }
            }
            // 收起播放器回到电台页，再经「我的」进入本地文件页（覆盖本地文件列表与导入/录音入口首帧）。
            device.findVisibleObject(By.desc("收起播放器"), minTop = 0)?.click()
            device.waitForIdle()
            val meEntry = device.wait(Until.findObject(By.desc("我的")), 3_000L)
            if (meEntry != null) {
                meEntry.click()
                val localFiles = device.wait(Until.findObject(By.text("本地文件")), 3_000L)
                assertNotNull("我的页未找到本地文件入口", localFiles)
                localFiles!!.click()
                assertTrue("本地文件页未打开", device.wait(Until.hasObject(By.text("导入音频")), 4_000L))
            }
            // 保持本地文件页在前台，由 BaselineProfileRule 在轮次结束时统一结束进程并落盘。
            device.waitForIdle()
        }
    }
}

private fun UiDevice.findVisibleObject(
    selector: androidx.test.uiautomator.BySelector,
    minTop: Int,
): UiObject2? = findObjects(selector).firstOrNull {
    val b = it.visibleBounds
    b.width() > 16 && b.height() > 16 && b.top >= minTop && b.bottom <= displayHeight
}