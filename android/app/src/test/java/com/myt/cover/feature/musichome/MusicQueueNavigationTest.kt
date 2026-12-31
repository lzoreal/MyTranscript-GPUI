package com.myt.cover.feature.musichome

import com.myt.cover.feature.media.MediaPlayMode
import com.myt.cover.feature.media.manualQueueStep
import com.myt.cover.feature.media.prefetchQueueIndex
import org.junit.Assert.assertEquals
import org.junit.Test

/** 音乐播放页手动切歌与播放模式切换的纯规则验收（不依赖插件宿主）。 */
class MusicQueueNavigationTest {
    @Test
    fun playMode_cycles_order_shuffle_one_and_back() {
        assertEquals(MediaPlayMode.SHUFFLE, MediaPlayMode.ORDER.next())
        assertEquals(MediaPlayMode.ONE, MediaPlayMode.SHUFFLE.next())
        assertEquals(MediaPlayMode.ORDER, MediaPlayMode.ONE.next())
    }

    @Test
    fun manualNext_wraps_forward_and_backward() {
        // 3 首队列：0 → 1 → 2 → 0；0 → 2 → 1 → 0
        assertEquals(1, manualQueueStep(3, 0, 1))
        assertEquals(2, manualQueueStep(3, 1, 1))
        assertEquals(0, manualQueueStep(3, 2, 1))
        assertEquals(2, manualQueueStep(3, 0, -1))
        assertEquals(1, manualQueueStep(3, 2, -1))
        assertEquals(0, manualQueueStep(3, 1, -1))
    }

    @Test
    fun manualNext_single_track_replays_and_empty_queue_is_noop() {
        assertEquals(0, manualQueueStep(1, 0, 1))
        assertEquals(0, manualQueueStep(1, 0, -1))
        assertEquals(-1, manualQueueStep(0, 0, 1))
    }

    @Test
    fun manualNext_clamps_out_of_range_current_index() {
        assertEquals(1, manualQueueStep(3, -5, 1))
        assertEquals(0, manualQueueStep(3, 99, 1))
    }

    @Test
    fun prefetchTarget_follows_order_and_one_loop_next() {
        assertEquals(1, prefetchQueueIndex(3, 0, MediaPlayMode.ORDER, emptyList(), 0))
        assertEquals(0, prefetchQueueIndex(3, 2, MediaPlayMode.ORDER, emptyList(), 0))
        assertEquals(2, prefetchQueueIndex(3, 1, MediaPlayMode.ONE, emptyList(), 0))
        assertEquals(-1, prefetchQueueIndex(1, 0, MediaPlayMode.ORDER, emptyList(), 0))
        assertEquals(-1, prefetchQueueIndex(0, 0, MediaPlayMode.ORDER, emptyList(), 0))
    }

    @Test
    fun prefetchTarget_uses_known_shuffle_order_and_skips_unknown_tail() {
        // 当前在随机序列第 1 位（曲 2），序列还有确定的下一首曲 3。
        assertEquals(3, prefetchQueueIndex(4, 2, MediaPlayMode.SHUFFLE, listOf(1, 2, 3, 0), 1))
        // 当前已是随机序列最后一位，需要重排后才能知道下一首 → 不预取。
        assertEquals(-1, prefetchQueueIndex(4, 0, MediaPlayMode.SHUFFLE, listOf(1, 2, 3, 0), 3))
        // 随机序列尚未按当前曲对齐（例如切歌后）→ 不按错位下标猜目标。
        assertEquals(-1, prefetchQueueIndex(4, 2, MediaPlayMode.SHUFFLE, listOf(1, 2, 3, 0), 2))
        assertEquals(-1, prefetchQueueIndex(3, 0, MediaPlayMode.SHUFFLE, emptyList(), 0))
    }
}

