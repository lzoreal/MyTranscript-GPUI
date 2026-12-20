package com.myt.cover.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 生成 release 构建消费的 Baseline Profile（输出到 app/src/release/generated/baselineProfiles）。
 * 在真机/模拟器上运行：`./gradlew :app:generateReleaseBaselineProfile`（或先只编 `:baselineprofile:assembleBenchmark`）。
 * 覆盖关键旅程：冷启动到海报墙首帧、墙面纵向滚动、点开节目详情、返回墙面。
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startupAndWallScroll() {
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

            // 墙面滚动（首屏卡片组合与滚动复用）。
            val w = device.displayWidth
            val h = device.displayHeight
            device.swipe(w / 2, (h * 0.72f).toInt(), w / 2, (h * 0.32f).toInt(), 18)
            device.waitForIdle()
            device.swipe(w / 2, (h * 0.32f).toInt(), w / 2, (h * 0.72f).toInt(), 18)
            device.waitForIdle()

            // 点开中间卡片进入节目详情（保持前台，由 BaselineProfileRule 在轮次结束时统一结束进程并落盘）。
            device.click(w / 2, (h * 0.40f).toInt())
            Thread.sleep(800L)
            device.waitForIdle()
        }
    }
}