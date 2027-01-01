package com.myt.nshhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostDictionaryRulesTest {
    @Test fun keywordsMatchDictionaryAndTranslationHandlers() {
        assertTrue(HostDictionaryRules.isDictionaryHandler("com.example.dictionary", "Dictionary"))
        assertTrue(HostDictionaryRules.isDictionaryHandler("com.youdao.dict", "有道词典"))
        assertTrue(HostDictionaryRules.isDictionaryHandler("com.android.stardict", "StarDict"))
        assertTrue(HostDictionaryRules.isDictionaryHandler("com.miui.translation.kingsoft", "小布翻译"))
        assertTrue(HostDictionaryRules.isDictionaryHandler("jp.hjenglish.dict", "知到"))
        assertFalse(HostDictionaryRules.isDictionaryHandler("com.example.notes", "Notes"))
        assertFalse(HostDictionaryRules.isDictionaryHandler("com.example.copy", "Copy"))
    }

    @Test fun keywordsAreCaseInsensitiveAndCheckLabelToo() {
        assertTrue(HostDictionaryRules.isDictionaryHandler("com.example.app", "英汉词典"))
        assertTrue(HostDictionaryRules.isDictionaryHandler("com.example.app", "Translate"))
        assertFalse(HostDictionaryRules.isDictionaryHandler("com.example.app", "编辑器"))
    }

    @Test fun webUrlEncodesWordAsUtf8() {
        assertEquals("https://cn.bing.com/dict/search?q=hello", HostDictionaryRules.webUrl("hello"))
        assertEquals("https://cn.bing.com/dict/search?q=hello+world", HostDictionaryRules.webUrl("hello world"))
        assertEquals("https://cn.bing.com/dict/search?q=%E9%9D%A2%E5%AF%B9", HostDictionaryRules.webUrl("面对"))
        assertEquals("https://cn.bing.com/dict/search?q=", HostDictionaryRules.webUrl("   "))
    }
}
