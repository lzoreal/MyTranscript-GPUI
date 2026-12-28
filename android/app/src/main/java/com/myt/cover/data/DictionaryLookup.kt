package com.myt.cover.data

import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * 英文词典兜底（对齐 Windows `src/word.rs`）：公开接口 `api.dictionaryapi.dev`，无本地离线词典。
 * 生词本里没写释义的词自动补一条英文释义 + 音标，避免列表中只剩「—」；用户自己写的释义永不覆盖。
 */
object DictionaryLookup {
    private const val BASE = "https://api.dictionaryapi.dev/api/v2/entries/en/"

    suspend fun define(word: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = word.trim().lowercase(Locale.ROOT)
            if (clean.isEmpty() || clean.any { it.isWhitespace() }) error("请输入英文单词")
            val url = BASE + URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
            val conn = NetRoute.open(url, NetKind.API)
            try {
                conn.connectTimeout = 6_000
                conn.readTimeout = 8_000
                conn.setRequestProperty("Accept", "application/json")
                if (conn.responseCode !in 200..299) error("查不到这个词")
                val body = BoundedHttp.readText(conn, 256L * 1024)
                parse(body) ?: error("查不到这个词")
            } finally {
                conn.disconnect()
            }
        }
    }

    /** 解析词典 JSON：取第一个词条的音标 + 前四条义项（每条最多两条定义），对齐 Windows `word::parse`。 */
    internal fun parse(body: String): String? {
        val first = runCatching { JSONArray(body).optJSONObject(0) }.getOrNull() ?: return null
        val phonetic = first.optString("phonetic").takeIf { it.isNotBlank() }
            ?: first.optJSONArray("phonetics")?.let { arr ->
                (0 until arr.length()).asSequence()
                    .mapNotNull { arr.optJSONObject(it)?.optString("text")?.takeIf { t -> t.isNotBlank() } }
                    .firstOrNull()
            }.orEmpty()
        val senses = ArrayList<String>()
        val meanings = first.optJSONArray("meanings")
        if (meanings != null) {
            for (i in 0 until minOf(meanings.length(), 4)) {
                val m = meanings.optJSONObject(i) ?: continue
                val pos = m.optString("partOfSpeech").trim()
                val def = m.optJSONArray("definitions")?.let { defs ->
                    (0 until minOf(defs.length(), 2)).asSequence()
                        .mapNotNull { defs.optJSONObject(it)?.optString("definition")?.trim()?.takeIf { s -> s.isNotEmpty() } }
                        .take(2).toList()
                }.orEmpty()
                if (def.isNotEmpty()) {
                    val head = if (pos.isNotEmpty()) "$pos. " else ""
                    senses.add(head + def.joinToString("; "))
                }
            }
        }
        val meaning = limitSenses(senses, 280)
        if (meaning.isEmpty()) return null
        return if (phonetic.isNotBlank()) "${phonetic.trim()}\n$meaning" else meaning
    }

    /** 超长时按完整义项行截断，避免半句被切掉；至少保留首条义项。 */
    private fun limitSenses(senses: List<String>, max: Int): String {
        val full = senses.joinToString("\n")
        if (full.length <= max) return full
        val sb = StringBuilder()
        for (s in senses) {
            if (sb.isNotEmpty() && sb.length + 1 + s.length > max) break
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(s)
        }
        return if (sb.isEmpty()) full.take(max) else sb.toString()
    }
}