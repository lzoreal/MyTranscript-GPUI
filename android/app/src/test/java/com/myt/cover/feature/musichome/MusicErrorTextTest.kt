package com.myt.cover.feature.musichome

import com.myt.cover.feature.media.friendlyMusicError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 音乐错误文案：插件原始错误（带 [plugin_error] 前缀 / JS 栈帧）必须被收敛成一句人话，不铺到页面上。 */
class MusicErrorTextTest {
    @Test
    fun getStream_plugin_error_with_all_lines_failed_becomes_no_source_hint() {
        val raw = "[plugin_error] plugin call `sources.getStream` failed: Error: 未找到可播放链接：wy-official-eapi: " +
            "音频时长或码率明显低于请求音质; xinghai-api: 线路解析超时; wy-qjqq: qjqq 接口无可用链接\n" +
            "    at makeError (lx.d68f103263035a62/entry.js:1287:23)"
        val text = friendlyMusicError(raw)
        assertEquals("这首歌暂时没有可用的播放源，换一首或稍后再试", text)
        assertNoInternals(text)
    }

    @Test
    fun pure_getstream_timeout_or_failure_never_leaks_stack() {
        val timeout = friendlyMusicError("[plugin_error] plugin call `sources.getStream` timed out after 20000 ms")
        assertEquals("请求超时，请检查网络后重试", timeout)
        val generic = friendlyMusicError("[plugin_error] plugin call `sources.getStream` failed: Error: socket hang up at makeError (entry.js:1287:23)")
        assertNoInternals(generic)
        assertTrue(generic.isNotBlank())
    }

    @Test
    fun login_required_maps_to_relogin_hint() {
        assertEquals(
            "登录状态已失效，请重新登录后再试",
            friendlyMusicError("[plugin_error] plugin call `account.playlists` failed: Error: 未登录 at makeError (entry.js:12:3)"),
        )
    }

    @Test
    fun plugin_user_facing_message_is_kept_as_is() {
        // 插件脚本主动给出的用户级文案不带内部标记，原样保留
        assertEquals("二维码已过期，请刷新后重试", friendlyMusicError("二维码已过期，请刷新后重试"))
        assertEquals("歌单里没有可播放的歌曲", friendlyMusicError("歌单里没有可播放的歌曲"))
        // 多行时只取首句
        assertEquals("登录失败", friendlyMusicError("登录失败\n请稍后再试"))
    }

    @Test
    fun blank_or_null_falls_back_to_generic_message() {
        assertEquals("请求失败", friendlyMusicError(null))
        assertEquals("请求失败", friendlyMusicError("   "))
    }

    @Test
    fun unknown_internal_error_is_truncated_and_stripped() {
        val raw = "[plugin_error] plugin call `search.tracks` failed: " +
            "Error: 某个从未见过的非常长的内部错误描述一二三四五六七八九十甲乙丙丁戊己庚辛壬癸子丑寅卯 at foo (entry.js:1:1)"
        val text = friendlyMusicError(raw)
        assertNoInternals(text)
        assertTrue("过长应截断：$text", text.length <= 37)
    }

    private fun assertNoInternals(text: String) {
        listOf("[plugin_error]", "plugin call", "entry.js", "makeError", "Error:", " at ").forEach { bad ->
            assertFalse("不应暴露内部信息「$bad」：$text", text.contains(bad))
        }
    }
}
