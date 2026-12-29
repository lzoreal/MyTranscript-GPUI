package com.myt.cover.ui

import androidx.compose.animation.core.SpringSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Motion 3.0 词表守护：时长有序且不拖沓、错峰有界、四个弹簧角色参数合法且互不重复。 */
class MotionTokensTest {
    @Test
    fun durationsAreMonotonicAndBounded() {
        val chain = listOf(
            Motion.PRESS, Motion.FAST, Motion.EXIT, Motion.CONTROL,
            Motion.CONTENT, Motion.BASE, Motion.REVEAL, Motion.EMPTY_IN, Motion.SLOW, Motion.TINT, Motion.SEEK,
        )
        assertEquals(chain.sorted(), chain)
        assertEquals(chain.distinct(), chain)
        assertTrue("所有时长 ≤ 560ms", chain.max() <= 560)
        assertTrue("空态进场 ≤ 380ms", Motion.EMPTY_IN <= 380)
        assertTrue("Toast 停留 3–5s", Motion.TOAST_HOLD in 3000..5000)
        assertTrue("环境呼吸循环 ≥ 1.2s", Motion.AMBIENT_LOOP >= 1200)
        assertTrue("最短反馈不超过 160ms（保留下限同时为中间帧留时间）", Motion.PRESS in 110..160)
        assertTrue("整页转场 ≤ 300ms", Motion.PAGE <= 300)
        assertTrue("墙面缩放落位 in 160..260ms", Motion.SETTLE in 160..260)
        assertTrue("静止判定延迟 ≤ 260ms", Motion.REST_DELAY <= 260)
    }

    @Test
    fun shortTransitionsCarryEnoughFramesAt60Hz() {
        // 60Hz 下每 16.7ms 一帧：时长越长，同一段位移分到的中间帧越多，快速位移不再「跳格」。
        assertTrue("按压反馈 ≥ 8 帧", Motion.PRESS * 60 / 1000 >= 8)
        assertTrue("原地微交互 ≥ 9 帧", Motion.FAST * 60 / 1000 >= 9)
        assertTrue("浮层 / 换页 ≥ 16 帧", Motion.BASE * 60 / 1000 >= 16)
        assertTrue("列表逐项 ≥ 24 帧", Motion.SLOW * 60 / 1000 >= 24)
    }

    @Test
    fun decelFirstFrameStaysUnderFortyPercent() {
        // 60Hz 首帧（16.7ms）位移必须 ≤ 总位移 40%，避免页面转场第一帧就跳掉近半路程。
        val firstFrame = Motion.Decel.transform(16.7f / Motion.PAGE)
        assertTrue("Motion.Decel 60Hz 首帧位移 ${firstFrame * 100}% > 40%", firstFrame <= 0.40f)
        // 末帧增量必须 ≤ 8%，不能收尾硬跳。
        val lastFrame = 1f - Motion.Decel.transform((Motion.PAGE - 16.7f) / Motion.PAGE)
        assertTrue("Motion.Decel 末帧增量 ${lastFrame * 100}% > 8%", lastFrame <= 0.08f)
    }

    @Test
    fun staggerStaysWithinSixtyFourMillis() {
        assertTrue(Motion.MAX_STAGGER >= 1)
        assertTrue("STEP×MAX_STAGGER ≤ 64ms", Motion.STEP * Motion.MAX_STAGGER <= 64)
        assertTrue("只对前 4 项做错峰", Motion.MAX_STAGGER <= 4)
    }

    @Test
    fun springRolesAreValidAndDistinct() {
        val roles: List<Pair<String, SpringSpec<Float>>> = listOf(
            "Snappy" to Motion.Spring.Snappy,
            "Settle" to Motion.Spring.Settle,
            "Drag" to Motion.Spring.Drag,
            "Bouncy" to Motion.Spring.Bouncy,
        )
        for ((name, spec) in roles) {
            assertTrue("$name dampingRatio ∈ (0.5, 1.0]", spec.dampingRatio > 0.5f && spec.dampingRatio <= 1.0f)
            assertTrue("$name stiffness > 0", spec.stiffness > 0f)
        }
        // 拖拽回位必须临界阻尼（不过冲），弹跳/轻弹允许过冲但低于临界阻尼。
        assertEquals(1.0f, Motion.Spring.Drag.dampingRatio, 0.0001f)
        assertTrue(Motion.Spring.Bouncy.dampingRatio < 0.7f)
        assertTrue(Motion.Spring.Snappy.dampingRatio in 0.7f..0.85f)
        assertTrue(Motion.Spring.Settle.dampingRatio in 0.8f..0.95f)
        // 四角色参数两两不同，避免词表退化。
        val keys = roles.map { it.second.dampingRatio to it.second.stiffness }
        assertEquals(4, keys.distinct().size)
        // 尺寸生长弹簧参数与 Settle 对齐。
        assertEquals(Motion.Spring.Settle.dampingRatio, Motion.Spring.SettleSize.dampingRatio, 0.0001f)
        assertEquals(Motion.Spring.Settle.stiffness, Motion.Spring.SettleSize.stiffness, 0.0001f)
    }

    @Test
    fun springsAreTypedVariantsOfTheirRoles() {
        assertEquals(Motion.Spring.Snappy.dampingRatio, Motion.Spring.SnappyDp.dampingRatio, 0.0001f)
        assertEquals(Motion.Spring.Snappy.stiffness, Motion.Spring.SnappyDp.stiffness, 0.0001f)
    }

    @Test
    fun motionDepthMatchesPrototypeHierarchy() {
        assertEquals(0, com.myt.cover.model.Screen.Wall.motionDepth())
        assertEquals(0, com.myt.cover.model.Screen.Radio.motionDepth())
        assertEquals(1, com.myt.cover.model.Screen.Settings.motionDepth())
        assertEquals(2, com.myt.cover.model.Screen.ShowDetail("x").motionDepth())
        assertEquals(3, com.myt.cover.model.Screen.Reader("x").motionDepth())
    }
}