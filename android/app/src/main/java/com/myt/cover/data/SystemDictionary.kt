package com.myt.cover.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URLEncoder

/**
 * 调起手机自带词典：
 * 1. Android 10+ 标准 `ACTION_DEFINE`（系统文本分类「定义」入口，Google/系统词典注册）；
 * 2. `ACTION_PROCESS_TEXT` 中选择词典/翻译类处理器（国产 ROM 自带词典多走这里）；
 * 3. 都没有时退回网页词典（Bing 词典），保证点击必有结果。
 */
object SystemDictionary {
    enum class Destination { SYSTEM, WEB, NONE }

    private const val ACTION_DEFINE = "android.intent.action.DEFINE"
    private const val EXTRA_FROM_TEXT_CLASSIFIER = "android.view.textclassifier.extra.FROM_TEXT_CLASSIFIER"

    /** 标准「定义」意图：部分系统需要 FROM_TEXT_CLASSIFIER，部分只读 EXTRA_TEXT。 */
    fun defineIntents(word: String): List<Intent> {
        val w = word.trim()
        if (w.isEmpty()) return emptyList()
        return listOf(
            Intent(ACTION_DEFINE).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(EXTRA_FROM_TEXT_CLASSIFIER, w)
                putExtra(Intent.EXTRA_TEXT, w)
            },
            Intent(ACTION_DEFINE).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                type = "text/plain"
                putExtra(EXTRA_FROM_TEXT_CLASSIFIER, w)
                putExtra(Intent.EXTRA_TEXT, w)
            },
            Intent(Intent.ACTION_PROCESS_TEXT).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_PROCESS_TEXT, w)
                putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
            },
        )
    }

    /** 处理器包名/标签像词典或翻译：用于从 `ACTION_PROCESS_TEXT` 候选中优先系统词典，而不是复制/笔记类 App。 */
    fun isDictionaryHandler(packageName: String, label: String): Boolean {
        val text = "$packageName $label".lowercase()
        return listOf(
            "dict", "define", "translat", "youdao", "eudic", "ciba", "iciba", "dictionary",
            "词典", "字典", "翻译", "定义", "查词", "知到", "小布",
        ).any { text.contains(it) }
    }

    private fun queryProcessHandlers(context: Context, intent: Intent): List<Pair<String, String>> {
        val pm = context.packageManager
        val list = @Suppress("DEPRECATION") pm.queryIntentActivities(intent, 0)
        return list.mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault("")
            pkg to label
        }.distinctBy { it.first }
    }

    fun open(context: Context, word: String): Destination {
        val w = word.trim()
        if (w.isEmpty()) return Destination.NONE
        val pm = context.packageManager
        val candidates = defineIntents(w)
        // 1) 标准定义动作：先找专门响应 ACTION_DEFINE 的系统词典。
        for (intent in candidates.dropLast(1)) {
            @Suppress("DEPRECATION")
            val handler = pm.resolveActivity(intent, 0) ?: continue
            val pkg = handler.activityInfo?.packageName
            if (pkg == context.packageName) continue
            if (start(context, intent)) return Destination.SYSTEM
        }
        // 2) 文本处理入口：在候选里挑词典/翻译类处理器，多个时交给系统选择器。
        val process = candidates.last()
        val handlers = queryProcessHandlers(context, process).filter { it.first != context.packageName }
        val dictHandlers = handlers.filter { isDictionaryHandler(it.first, it.second) }
        if (dictHandlers.isNotEmpty()) {
            if (dictHandlers.size == 1) {
                val pkg = dictHandlers.first().first
                @Suppress("DEPRECATION")
                val ri = pm.queryIntentActivities(process, 0).firstOrNull { it.activityInfo?.packageName == pkg }
                val name = ri?.activityInfo?.name
                if (name != null) {
                    val explicit = Intent(process).setComponent(ComponentName(pkg, name))
                    if (start(context, explicit)) return Destination.SYSTEM
                }
            } else if (start(context, Intent.createChooser(process, "选择词典"))) {
                return Destination.SYSTEM
            }
        }
        // 3) 兜底：网页词典。
        val url = "https://cn.bing.com/dict/search?q=" + URLEncoder.encode(w, "UTF-8")
        val web = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (start(context, web)) return Destination.WEB
        return Destination.NONE
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        val safe = Intent(intent)
        if (context !is android.app.Activity) safe.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(safe)
        true
    } catch (_: Throwable) {
        false
    }
}