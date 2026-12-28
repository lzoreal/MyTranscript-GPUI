package com.myt.cover.data

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SystemDictionaryTest {
    @Test
    fun defineIntentsCarryWordForDefineAndProcessText() {
        val intents = SystemDictionary.defineIntents(" plates ")
        assertEquals(3, intents.size)
        assertTrue(intents.take(2).all { it.action == "android.intent.action.DEFINE" })
        assertEquals("plates", intents[0].getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("plates", intents[0].getStringExtra("android.view.textclassifier.extra.FROM_TEXT_CLASSIFIER"))
        val process = intents.last()
        assertEquals(Intent.ACTION_PROCESS_TEXT, process.action)
        assertEquals("text/plain", process.type)
        assertEquals("plates", process.getStringExtra(Intent.EXTRA_PROCESS_TEXT))
        assertTrue(process.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false))
    }

    @Test
    fun recognizesDictionaryAndTranslationHandlersOnly() {
        assertTrue(SystemDictionary.isDictionaryHandler("com.eusoft.eudic", "欧路词典"))
        assertTrue(SystemDictionary.isDictionaryHandler("com.android.dict", "字典"))
        assertTrue(SystemDictionary.isDictionaryHandler("com.google.android.apps.translate", "Google 翻译"))
        assertFalse(SystemDictionary.isDictionaryHandler("com.tencent.mm", "微信"))
        assertFalse(SystemDictionary.isDictionaryHandler("io.legado.kazusa", "阅读"))
    }

    @Test
    fun blankWordHasNoIntents() {
        assertTrue(SystemDictionary.defineIntents("  ").isEmpty())
    }
}