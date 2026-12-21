package com.myt.cover.baselineprofile

import android.Manifest
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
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

    @Test
    fun startupAndKeyJourneys() {
        val target = "com.myt.cover"
        rule.collect(
            packageName = target,
            includeInStartupProfile = true,
        ) {
            pressHome()
            startActivityAndWait()
            device.wait(Until.hasObject(By.pkg(target).depth(0)), 5_000L)
            // 数据加载完成后首屏是海报墙；等 Loading 文案消失再交互，避免把加载态当稳定态。
            device.wait(Until.gone(By.textContains("正在载入")), 8_000L)
            device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 10_000L)

            val w = device.displayWidth
            val h = device.displayHeight

            // 墙面滚动（首屏卡片组合与滚动复用）。
            device.swipe(w / 2, (h * 0.72f).toInt(), w / 2, (h * 0.32f).toInt(), 18)
            device.waitForIdle()
            device.swipe(w / 2, (h * 0.32f).toInt(), w / 2, (h * 0.72f).toInt(), 18)
            device.waitForIdle()

            // 搜索浮层：打开、输入关键词、等待结果、关闭。
            device.findVisibleObject(By.desc("搜索（长按更多）"), minTop = h / 4)?.click()
            val input = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 4_000L)
            if (input != null) {
                input.text = "The"
                Thread.sleep(900L)
                device.waitForIdle()
            }
            // 关闭按钮位于左上角状态栏下方（top≈87），不能按高度比例过滤，否则浮层不会关闭、后续旅程全部偏移。
            val close = device.wait(Until.findObject(By.desc("关闭搜索")), 2_000L)
            if (close != null) {
                close.click()
                device.wait(Until.gone(By.clazz("android.widget.EditText")), 3_000L)
            }
            device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 3_000L)

            // 节目详情 -> 文字稿阅读器（覆盖详情页、文字稿加载与长列表滚动）。
            device.wait(Until.hasObject(By.desc("The Daily")), 3_000L)
            device.findVisibleObject(By.desc("The Daily"), minTop = h / 5)?.click()
            if (device.wait(Until.hasObject(By.text("最新一集")), 4_000L)) {
                val transcript = device.findObjects(By.text("文字稿"))
                    .firstOrNull { it.visibleBounds.centerY() > h / 2 }
                transcript?.click()
                if (device.wait(Until.hasObject(By.text("精听")), 5_000L)) {
                    if (device.wait(Until.hasObject(By.desc("在本集里查找")), 4_000L)) {
                        device.swipe(w / 2, (h * 0.78f).toInt(), w / 2, (h * 0.35f).toInt(), 18)
                        device.waitForIdle()
                        device.swipe(w / 2, (h * 0.35f).toInt(), w / 2, (h * 0.78f).toInt(), 18)
                        device.waitForIdle()
                    }
                    device.findVisibleObject(By.desc("返回"), minTop = 0)?.click()
                    device.wait(Until.hasObject(By.text("最新一集")), 3_000L)
                }
                device.findVisibleObject(By.desc("返回"), minTop = 0)?.click()
                device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 3_000L)
            }

            // 播放器起播：点推荐卡进入播放器并触发真实播放/缓冲路径，再收起回到墙面。
            device.wait(Until.hasObject(By.desc("How We Made Your Mother")), 3_000L)
            device.findVisibleObject(By.desc("How We Made Your Mother"), minTop = h / 5)?.click()
            if (device.wait(Until.hasObject(By.text("正在播放")), 4_000L)) {
                Thread.sleep(700L)
                device.findVisibleObject(By.desc("播放"), minTop = h / 4)?.click()
                Thread.sleep(600L)
                device.waitForIdle()
                device.pressBack()
                device.wait(Until.hasObject(By.desc("搜索（长按更多）")), 3_000L)
            }
            // 保持海报墙在前台，由 BaselineProfileRule 在轮次结束时统一结束进程并落盘。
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