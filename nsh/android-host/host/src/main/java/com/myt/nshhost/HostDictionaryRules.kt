package com.myt.nshhost

import java.net.URLEncoder

/**
 * Pure rules for the system dictionary bridge (ported from legacy data/SystemDictionary.kt).
 * Kept free of Android framework types so they can be unit-tested on the JVM.
 */
object HostDictionaryRules {
    const val ACTION_DEFINE = "android.intent.action.DEFINE"
    const val ACTION_PROCESS_TEXT = "android.intent.action.PROCESS_TEXT"
    const val ACTION_VIEW = "android.intent.action.VIEW"
    const val EXTRA_FROM_TEXT_CLASSIFIER = "android.view.textclassifier.extra.FROM_TEXT_CLASSIFIER"
    const val WEB_DICT_BASE = "https://cn.bing.com/dict/search?q="

    private val KEYWORDS = listOf(
        "dict", "define", "translat", "youdao", "eudic", "ciba", "iciba", "dictionary",
        "词典", "字典", "翻译", "定义", "查词", "知到", "小布",
    )

    /** Package name or label looks like a dictionary / translation handler. */
    fun isDictionaryHandler(packageName: String, label: String): Boolean {
        val text = "$packageName $label".lowercase()
        return KEYWORDS.any { text.contains(it) }
    }

    /** Bing web dictionary fallback URL (URLEncoder UTF-8, matching the legacy contract). */
    fun webUrl(word: String): String {
        return WEB_DICT_BASE + URLEncoder.encode(word.trim(), "UTF-8")
    }
}
