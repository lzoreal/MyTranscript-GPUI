package com.myt.cover.data

import android.content.Context
import com.myt.cover.model.AppData
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class CatalogRepository(private val context: Context) {

    fun load(): AppData {
        val root = JSONObject(readAsset("catalog.json"))
        val generatedAt = runCatching { Instant.parse(root.optString("generated_at")) }
            .getOrElse { Instant.now() }
        val catalogBySlug = HashMap<String, JSONObject>()
        val catalogShows = root.optJSONArray("shows") ?: JSONArray()
        for (i in 0 until catalogShows.length()) {
            val item = catalogShows.optJSONObject(i) ?: continue
            catalogBySlug[item.optString("slug")] = item
        }

        val shows = ArrayList<Show>(SEED_SHOWS.size)
        val episodesByShow = LinkedHashMap<String, List<Episode>>()
        val episodesById = HashMap<String, Episode>()

        SEED_SHOWS.forEach { seed ->
            val catalog = seed.slug?.let { catalogBySlug[it] }
            val episodes = if (catalog != null) {
                parseCatalogEpisodes(seed, catalog, generatedAt)
            } else {
                sampleEpisodes(seed)
            }
            val description = catalog?.optString("description")?.let { cleanText(it) }.orEmpty()
            val rawFeed = catalog?.optString("feed").orEmpty().trim()
            val feedUrl = if (rawFeed.isNotBlank()) "https://lzoreal.github.io/MyTranscript/$rawFeed" else ""
            val show = Show(
                id = seed.id,
                slug = seed.slug,
                name = seed.name,
                host = seed.host,
                freq = seed.freq,
                cat = seed.cat,
                c1 = seed.c1,
                c2 = seed.c2,
                mono = seed.mono,
                unread = seed.unread,
                description = description.ifBlank { "${seed.name} · ${seed.freq}更新" },
                latestDurationSec = episodes.firstOrNull()?.durationSec,
                feedUrl = feedUrl,
            )
            shows.add(show)
            episodesByShow[seed.id] = episodes
            episodes.forEach { episodesById[it.id] = it }
        }

        return AppData(
            shows = shows,
            episodesByShow = episodesByShow,
            episodesById = episodesById,
            showsById = shows.associateBy { it.id },
        )
    }

    private fun parseCatalogEpisodes(seed: SeedShow, catalog: JSONObject, generatedAt: Instant): List<Episode> {
        val latest = catalog.optJSONArray("latest") ?: JSONArray()
        val result = ArrayList<Episode>(latest.length())
        for (i in 0 until latest.length()) {
            val obj = latest.optJSONObject(i) ?: continue
            val catalogId = obj.optString("id")
            val title = obj.optString("title").trim().ifEmpty { "未命名单集" }
            val dateRaw = obj.optString("date")
            val date = parseRfc1123(dateRaw)
            val dateLabel = if (date != null) relativeLabel(date, generatedAt) else dateRaw.ifBlank { "" }
            val durationSec = parseDurationSeconds(obj.optString("duration"))
            val audioUrl = obj.optString("url").takeIf { it.startsWith("http") }
                ?: obj.optString("directUrl").takeIf { it.startsWith("http") }
            val transcriptUrl = obj.optJSONObject("transcript")?.optString("url")?.takeIf { it.startsWith("http") }
            val transcriptAsset = if (seed.id == "smartless" && catalogId == "5ed092a1-9148-4653-9112-288ddb9007da") {
                "transcripts/smartless_bill_hader.json"
            } else null
            val videoUrl = obj.optString("videoUrl").takeIf { it.startsWith("http") }
                ?: obj.optString("video").takeIf { it.startsWith("http") }
            val episode = Episode(
                id = "${seed.id}:$catalogId",
                showId = seed.id,
                title = title,
                dateLabel = dateLabel,
                durationSec = durationSec,
                audioUrl = audioUrl,
                description = cleanText(obj.optString("description")),
                transcriptUrl = transcriptUrl,
                transcriptAsset = transcriptAsset,
                videoUrl = videoUrl,
                // catalog 不携带章节数据；真实章节由节目 RSS（psc:chapter / podcast:chapters）按需补全。
                chapters = emptyList(),
            )
            result.add(episode)
        }
        return result
    }

    private fun sampleEpisodes(seed: SeedShow): List<Episode> {
        val rows = listOf(
            Triple("第 91 期：技术面试正在变成什么", 3960, "示例单集"),
            Triple("第 90 期：大厂里的技术债是怎么还的", 3720, "示例单集"),
            Triple("第 89 期：为什么我不再写周报", 3480, "示例单集"),
            Triple("第 88 期：小团队怎么招到第一个人", 3840, "示例单集"),
        )
        return rows.mapIndexed { index, (title, duration, label) ->
            Episode(
                id = "${seed.id}:sample-${index + 1}",
                showId = seed.id,
                title = title,
                dateLabel = label,
                durationSec = duration,
                audioUrl = null,
                description = "原型示例单集：本地没有该节目的 catalog 音频源，播放按钮不会假装有声音。",
                isSample = true,
                chapters = emptyList(),
            )
        }
    }

    private fun cleanText(value: String): String {
        var text = value
            .replace(RE_HTML_TAG, " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&hellip;", "…")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
        text = text.replace(RE_DEC_ENTITY) { m ->
            m.groupValues[1].toIntOrNull()?.let { code -> runCatching { String(Character.toChars(code)) }.getOrDefault("") } ?: ""
        }
        text = text.replace(RE_HEX_ENTITY) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { code -> runCatching { String(Character.toChars(code)) }.getOrDefault("") } ?: ""
        }
        // 部分 feed 摘要把句号与下一句首字母粘在一起（"...Daniels.Every Monday..."），只在英文句末补空格。
        text = text.replace(RE_SENTENCE_JOIN, "$1 ")
        return text.replace(RE_WHITESPACE, " ").trim()
    }

    private fun readAsset(name: String): String =
        context.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun parseRfc1123(value: String): Instant? = runCatching {
        ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
    }.getOrNull()

    private fun relativeLabel(date: Instant, base: Instant): String {
        val d = Duration.between(date, base)
        if (d.isNegative) return MONTH_DAY_FMT.format(date)
        val minutes = d.toMinutes()
        val hours = d.toHours()
        val days = d.toDays()
        return when {
            minutes < 60 -> "刚刚"
            hours < 24 -> "${hours} 小时前"
            days == 1L -> "昨天"
            days < 7 -> "${days} 天前"
            days < 30 -> "${days / 7} 周前"
            else -> MONTH_DAY_FMT.format(date)
        }
    }

    private companion object {
        // 启动时逐条清洗 100+ 集摘要：正则与格式化器只编译一次，避免冷启动堆积上千个临时 Pattern。
        val RE_HTML_TAG = Regex("<[^>]+>")
        val RE_DEC_ENTITY = Regex("&#(\\d+);")
        val RE_HEX_ENTITY = Regex("&#x([0-9a-fA-F]+);")
        val RE_SENTENCE_JOIN = Regex("([.!?])(?=[A-Z])")
        val RE_WHITESPACE = Regex("\\s+")
        val MONTH_DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日").withZone(ZoneId.systemDefault())
    }

    private fun parseDurationSeconds(text: String): Int {
        val parts = text.trim().split(":")
        return when (parts.size) {
            3 -> (parts[0].toIntOrNull() ?: 0) * 3600 + (parts[1].toIntOrNull() ?: 0) * 60 + (parts[2].toIntOrNull() ?: 0)
            2 -> (parts[0].toIntOrNull() ?: 0) * 60 + (parts[1].toIntOrNull() ?: 0)
            else -> text.toIntOrNull() ?: 0
        }
    }

}
