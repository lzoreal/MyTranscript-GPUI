package com.myt.cover

import com.myt.cover.reader.VocabStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabStoreFallbackTest {

    @Test
    fun suffixHintsAreCompleteSentences() {
        assertEquals("疑似 -ing 形式，可结合原句判断词义", VocabStore.fallbackMeaning("working"))
        assertEquals("疑似 -ed 过去式/过去分词形式", VocabStore.fallbackMeaning("worked"))
        assertEquals("疑似复数或第三人称单数形式", VocabStore.fallbackMeaning("joints"))
        assertEquals("疑似 -ly 副词形式", VocabStore.fallbackMeaning("quickly"))
    }

    @Test
    fun shortOrSuffixlessWordsDoNotGetFalseHints() {
        assertEquals("", VocabStore.fallbackMeaning(""))
        assertEquals("", VocabStore.fallbackMeaning("is"))
        assertEquals("", VocabStore.fallbackMeaning("this"))
        assertEquals("", VocabStore.fallbackMeaning("joint"))
        assertTrue(VocabStore.fallbackMeaning("joints").isNotBlank())
    }
}