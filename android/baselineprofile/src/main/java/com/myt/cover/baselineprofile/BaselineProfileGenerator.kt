package com.myt.cover.baselineprofile

import android.Manifest
import android.os.ParcelFileDescriptor
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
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
            // 节目详情页本身没有「文字稿」入口：先点最新一集卡片进单集页，再点「读文字稿」。
            val latestEpisode = device.wait(Until.findObject(By.textContains("Grand Theft Auto")), 4_000L)
            assertNotNull("节目详情未找到 The Daily 最新单集卡片", latestEpisode)
            latestEpisode!!.click()
            val readTranscript = device.wait(Until.findObject(By.text("读文字稿")), 4_000L)
                ?: device.wait(Until.findObject(By.text("读全文")), 1_500L)
            assertNotNull("单集页未找到可点击的文字稿入口", readTranscript)
            readTranscript!!.click()
            assertTrue(
                "阅读器在本集查找入口未出现",
                device.wait(Until.hasObject(By.desc("在本集里查找")), 6_000L),
            )
            device.swipe(w / 2, (h * 0.78f).toInt(), w / 2, (h * 0.35f).toInt(), 18)
            device.waitForIdle()
            device.swipe(w / 2, (h * 0.35f).toInt(), w / 2, (h * 0.78f).toInt(), 18)
            device.waitForIdle()
            val readerBack = device.findVisibleObject(By.desc("返回"), minTop = 0)
            assertNotNull("阅读器返回按钮未找到", readerBack)
            readerBack!!.click()
            assertTrue(
                "未返回单集页",
                device.wait(Until.hasObject(By.text("读文字稿")), 3_000L) ||
                    device.wait(Until.hasObject(By.text("读全文")), 1_500L),
            )
            val episodeBack = device.findVisibleObject(By.desc("返回"), minTop = 0)
            assertNotNull("单集页返回按钮未找到", episodeBack)
            episodeBack!!.click()
            assertTrue("未返回节目详情", device.wait(Until.hasObject(By.text("最新一集")), 3_000L))
            val detailBack = device.findVisibleObject(By.desc("返回"), minTop = 0)
            assertNotNull("节目详情返回按钮未找到", detailBack)
            detailBack!!.click()
            assertTrue(
                "未返回海报墙",
                device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 3_000L),
            )

            // 通过搜索稳定进入带音频的节目，避免依赖墙面推荐槽位（存在继续收听 Hero 时会被替换）。
            val searchForPlay = device.wait(Until.findObject(By.desc("搜索（长按更多）")), 3_000L)
            assertNotNull("海报墙搜索入口未找到", searchForPlay)
            searchForPlay!!.click()
            val playInput = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 4_000L)
            assertNotNull("搜索浮层未打开", playInput)
            playInput!!.text = "How We Made Your Mother"
            var showHit: UiObject2? = null
            for (attempt in 0 until 25) {
                showHit = device.findObjects(By.text("How We Made Your Mother"))
                    .firstOrNull {
                        it.className != "android.widget.EditText" && it.visibleBounds.top > h / 6
                    }
                if (showHit != null) break
                Thread.sleep(200L)
            }
            assertNotNull("搜索节目结果不可见", showHit)
            showHit!!.click()
            assertTrue("节目详情未打开", device.wait(Until.hasObject(By.text("最新一集")), 4_000L))
            assertTrue(
                "节目单集列表尚未加载",
                device.wait(Until.hasObject(By.textContains("How We Met Under the Table")), 8_000L),
            )
            val playLatest = device.wait(Until.findObject(By.text("最新一集")), 2_000L)
            assertNotNull("节目详情未找到最新一集播放入口", playLatest)
            playLatest!!.click()
            Thread.sleep(1_200L)
            device.waitForIdle()
            device.pressBack()
            assertTrue(
                "起播后未回到海报墙",
                device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 3_000L),
            )
            assertTrue(
                "起播后海报墙未出现继续收听 Hero 卡",
                device.wait(Until.hasObject(By.desc("继续收听列表")), 5_000L),
            )
            val heroCard = device.wait(Until.findObject(By.desc("How We Made Your Mother")), 3_000L)
            assertNotNull("继续收听 Hero 卡片不可见", heroCard)
            val heroBounds = heroCard.visibleBounds
            device.click(heroBounds.left + heroBounds.width() / 4, heroBounds.centerY())
            assertTrue("播放器未打开", device.wait(Until.hasObject(By.text("正在播放")), 4_000L))
            Thread.sleep(700L)
            val toggled = device.clickFresh(By.desc("暂停")) || device.clickFresh(By.desc("播放"))
            if (toggled) {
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
            val expandDock = device.wait(Until.findObject(By.desc("展开底栏")), 3_000L)
            if (expandDock != null) {
                expandDock.click()
                device.waitForIdle()
            }
            val radioTab = device.wait(Until.findObject(By.text("电台")), 4_000L)
            assertNotNull("底部电台 tab 未找到", radioTab)
            radioTab!!.click()
            device.wait(Until.gone(By.textContains("正在加载电台目录")), 15_000L)
            device.waitForIdle()
            assertTrue(
                "电台墙未就绪（Radio Paradise Main Mix 瓦片未出现）",
                device.wait(Until.hasObject(By.descContains("Radio Paradise Main Mix")), 12_000L),
            )
            // 电台详情 → 播放直播（HLS）→ 播放页「更多」里开关实时识别，覆盖直播播放/抽头识别/实时条 UI。
            assertTrue(
                "电台墙未找到 Radio Paradise Main Mix 瓦片",
                device.clickFresh(By.descContains("Radio Paradise Main Mix")),
            )
            assertTrue("电台详情未打开", device.wait(Until.hasObject(By.text("今天节目单")), 4_000L))
            assertTrue(
                "电台详情未找到收听直播按钮",
                device.clickFresh(By.text("收听直播")) || device.clickFresh(By.text("继续直播")),
            )
            assertTrue("直播播放页未打开", device.wait(Until.hasObject(By.desc("更多")), 5_000L))
            Thread.sleep(800L)
            if (device.clickFresh(By.desc("更多"))) {
                if (device.clickFresh(By.text("实时识别")) || device.clickFresh(By.text("停止实时识别"))) {
                    Thread.sleep(700L)
                }
            }
            // 收起播放器回到电台页，再经「我的」进入本地文件页（覆盖本地文件列表与导入/录音入口首帧）。
            device.findVisibleObject(By.desc("收起播放器"), minTop = 0)?.click()
            Thread.sleep(400L)
            // 收起播放器后电台详情 sheet 仍在：先返回关闭 sheet，再在电台墙上滑动覆盖虚拟墙平移。
            if (device.hasObject(By.text("今天节目单"))) {
                device.pressBack()
                device.wait(Until.gone(By.text("今天节目单")), 2_000L)
            }
            Thread.sleep(300L)
            repeat(2) {
                device.swipe(w / 2, (h * 0.68f).toInt(), w / 2, (h * 0.34f).toInt(), 18)
                Thread.sleep(300L)
                device.swipe(w / 2, (h * 0.34f).toInt(), w / 2, (h * 0.68f).toInt(), 18)
                Thread.sleep(300L)
            }
            // 回到海报墙（电台页底部无「我的」入口）。
            var wallTab = device.wait(Until.findObject(By.text("播客")), 1_500L)
            if (wallTab == null) {
                device.findVisibleObject(By.desc("展开底栏"), minTop = 0)?.click()
                device.waitForIdle()
                wallTab = device.wait(Until.findObject(By.text("播客")), 3_000L)
            }
            if (wallTab != null) {
                wallTab.click()
                device.waitForIdle()
            }
            val meEntry = device.wait(Until.hasObject(By.desc("我的")), 5_000L)
            if (meEntry) {
                assertTrue("我的入口点击失败", device.clickFresh(By.desc("我的")))
                var localFiles = device.wait(Until.hasObject(By.text("本地文件")), 1_500L)
                repeat(4) {
                    if (!localFiles) {
                        device.swipe(w / 2, (h * 0.72f).toInt(), w / 2, (h * 0.34f).toInt(), 320)
                        device.waitForIdle()
                        Thread.sleep(250L)
                        localFiles = device.wait(Until.hasObject(By.text("本地文件")), 1_500L)
                    }
                }
                assertTrue("我的页未找到本地文件入口", localFiles)
                // 再轻推一点，避免「本地文件」行落在底栏/播放器药丸遮挡带。
                device.swipe(w / 2, (h * 0.60f).toInt(), w / 2, (h * 0.46f).toInt(), 320)
                device.waitForIdle()
                Thread.sleep(300L)
                assertTrue("本地文件入口点击失败", device.clickFresh(By.text("本地文件")))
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
): UiObject2? = runCatching {
    findObjects(selector).firstOrNull {
        val b = it.visibleBounds
        b.width() > 16 && b.height() > 16 && b.top >= minTop && b.bottom <= displayHeight
    }
}.getOrNull()

/** 页面切换动画期间重新查询并点击，避免拿着旧节点触发 StaleObjectException。 */
private fun UiDevice.clickFresh(selector: BySelector, attempts: Int = 5): Boolean {
    repeat(attempts) {
        try {
            val node = findObject(selector)
            if (node != null) {
                node.click()
                return true
            }
        } catch (_: StaleObjectException) {
            // 下一轮重新查询
        }
        Thread.sleep(250L)
    }
    return false
}

