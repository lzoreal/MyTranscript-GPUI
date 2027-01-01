package com.myt.cover.theme.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RichNotesTest {
    @Test fun parsesClockFormats() {
        assertEquals(-1, parseNoteClock("开场"))
        assertEquals(90, parseNoteClock("01:30"))
        assertEquals(3725, parseNoteClock("1:02:05"))
        assertEquals(3725, parseNoteClock("1:02:05"))
        assertEquals(-1, parseNoteClock("02分05秒"))
    }

    @Test fun parsesParagraphsLinksAndTimestamps() {
        val html = """
            <style>.x{}</style>
            <p>本期聊 <a href="https://example.com/ref">参考资料</a>。</p>
            <p>00:12:30 进入正片&nbsp;&amp; 嘉宾讨论</p>
            <script>alert(1)</script>
        """.trimIndent()
        val tokens = parseShowNotes(html)
        val links = tokens.filterIsInstance<NoteToken.Link>()
        val stamps = tokens.filterIsInstance<NoteToken.Ts>()
        val text = tokens.filterIsInstance<NoteToken.Txt>().joinToString("") { it.text }
        assertEquals(1, links.size)
        assertEquals("https://example.com/ref", links[0].url)
        assertEquals("参考资料", links[0].text)
        assertEquals(1, stamps.size)
        assertEquals(750, stamps[0].sec)
        assertEquals("00:12:30", stamps[0].text)
        assertTrue(text.contains("嘉宾讨论"))
        assertTrue(!text.contains("alert"))
        assertTrue(!text.contains(".x{"))
    }

    @Test fun plainTextFallsBackToSingleTokenWithNoInteraction() {
        val tokens = parseShowNotes("只是一段普通简介，没有任何链接或时间戳。")
        assertEquals(1, tokens.size)
        assertTrue(tokens[0] is NoteToken.Txt)
        assertEquals(false, noteTokensInteractive(tokens))
    }
}
