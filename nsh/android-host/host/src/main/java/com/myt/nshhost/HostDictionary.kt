package com.myt.nshhost

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Opens the phone's dictionary:
 * 1. Android 10+ ACTION_DEFINE (system text classifier "define" entry);
 * 2. a dictionary/translation handler among ACTION_PROCESS_TEXT candidates (chooser when >1);
 * 3. Bing web dictionary fallback, so a tap always has a destination.
 *
 * Returns `{source: "SYSTEM"|"WEB"|"NONE", opened: Boolean}`.
 */
object HostDictionary {
    private fun defineIntents(word: String): List<Intent> {
        return listOf(
            Intent(HostDictionaryRules.ACTION_DEFINE).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra(HostDictionaryRules.EXTRA_FROM_TEXT_CLASSIFIER, word)
                putExtra(Intent.EXTRA_TEXT, word)
            },
            Intent(HostDictionaryRules.ACTION_DEFINE).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                type = "text/plain"
                putExtra(HostDictionaryRules.EXTRA_FROM_TEXT_CLASSIFIER, word)
                putExtra(Intent.EXTRA_TEXT, word)
            },
            Intent(Intent.ACTION_PROCESS_TEXT).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_PROCESS_TEXT, word)
                putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
            },
        )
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

    fun open(context: Context, rawWord: String): Map<String, Any?> {
        val word = rawWord.trim()
        if (word.isEmpty()) return mapOf("source" to "NONE", "opened" to false)
        val pm = context.packageManager
        val candidates = defineIntents(word)
        // 1) Standard DEFINE action: prefer a dedicated system dictionary.
        for (intent in candidates.dropLast(1)) {
            @Suppress("DEPRECATION")
            val handler = pm.resolveActivity(intent, 0) ?: continue
            val pkg = handler.activityInfo?.packageName
            if (pkg == context.packageName) continue
            if (start(context, intent)) return mapOf("source" to "SYSTEM", "opened" to true)
        }
        // 2) Text-action handlers: pick dictionary/translation apps; chooser when several.
        val process = candidates.last()
        val handlers = queryProcessHandlers(context, process).filter { it.first != context.packageName }
        val dictHandlers = handlers.filter { HostDictionaryRules.isDictionaryHandler(it.first, it.second) }
        if (dictHandlers.isNotEmpty()) {
            if (dictHandlers.size == 1) {
                val pkg = dictHandlers.first().first
                @Suppress("DEPRECATION")
                val ri = pm.queryIntentActivities(process, 0).firstOrNull { it.activityInfo?.packageName == pkg }
                val name = ri?.activityInfo?.name
                if (name != null) {
                    val explicit = Intent(process).setComponent(ComponentName(pkg, name))
                    if (start(context, explicit)) return mapOf("source" to "SYSTEM", "opened" to true)
                }
            } else if (start(context, Intent.createChooser(process, "选择词典"))) {
                return mapOf("source" to "SYSTEM", "opened" to true)
            }
        }
        // 3) Web dictionary fallback.
        val web = Intent(HostDictionaryRules.ACTION_VIEW, Uri.parse(HostDictionaryRules.webUrl(word)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (start(context, web)) return mapOf("source" to "WEB", "opened" to true)
        return mapOf("source" to "NONE", "opened" to false)
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        val safe = Intent(intent)
        if (context !is Activity) safe.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(safe)
        true
    } catch (_: Throwable) {
        false
    }
}
