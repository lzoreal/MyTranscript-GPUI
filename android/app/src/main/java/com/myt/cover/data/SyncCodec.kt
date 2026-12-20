package com.myt.cover.data

import com.myt.cover.reader.AdEdit
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.Excerpts
import com.myt.cover.reader.Intensive
import com.myt.cover.reader.NoteItem
import com.myt.cover.reader.SkipLevel
import com.myt.cover.rust.RustCore
import org.json.JSONArray
import org.json.JSONObject

data class SyncPrefs(
    val speed: Float = 1f,
    val bilingual: Boolean = true,
    val autoNext: Boolean = true,
    val skipIntro: Boolean = true,
    val gapless: Boolean = false,
    val seekBackSec: Int = 15,
    val seekForwardSec: Int = 30,
    val readerFontSp: Float = 20f,
    val readerLead: Float = 1.45f,
    val autoScroll: Boolean = true,
    val wallCols: Int = 4,
    val wallpaper: String = "tint",
    val tintStrength: Float = 1f,
    val skipAds: Boolean = false,
    val skipLevel: String = SkipLevel.AdsPromo.key,
    val excerpts: List<Excerpt> = emptyList(),
    val adEdits: Map<String, AdEdit> = emptyMap(),
    val intensiveProgress: Map<String, List<Boolean>> = emptyMap(),
    val intensiveCollapsed: Boolean = true,
    val notes: List<NoteItem> = emptyList(),
)

data class SyncSnapshot(
    val version: Int = 1,
    val exportedAt: Long = 0L,
    val progress: Map<String, Long> = emptyMap(),
    val subscriptions: Set<String> = emptySet(),
    val favorites: Set<String> = emptySet(),
    val prefs: SyncPrefs = SyncPrefs(),
)

/**
 * 账号/跨设备同步使用的本地 JSON 快照编解码与合并规则。
 * 目前没有云端账号：导出 JSON 到文件，在另一台设备导入，合并策略为
 * 进度取较大值、订阅/收藏取并集、偏好以导入文件为准。
 */
object SyncCodec {

    fun encode(snapshot: SyncSnapshot): String =
        RustCore.syncEncode(snapshot) ?: encodeKotlin(snapshot)

    internal fun encodeKotlin(snapshot: SyncSnapshot): String {
        val root = JSONObject()
        root.put("app", "MyTranscript-Android")
        root.put("version", snapshot.version)
        root.put("exportedAt", snapshot.exportedAt)
        val progress = JSONObject()
        snapshot.progress.forEach { (k, v) -> if (v > 0L) progress.put(k, v) }
        root.put("progress", progress)
        root.put("subscriptions", JSONArray(snapshot.subscriptions.sorted()))
        root.put("favorites", JSONArray(snapshot.favorites.sorted()))
        val p = snapshot.prefs
        root.put(
            "prefs",
            JSONObject()
                .put("speed", p.speed.toDouble())
                .put("bilingual", p.bilingual)
                .put("autoNext", p.autoNext)
                .put("skipIntro", p.skipIntro)
                .put("gapless", p.gapless)
                .put("seekBackSec", p.seekBackSec)
                .put("seekForwardSec", p.seekForwardSec)
                .put("readerFontSp", p.readerFontSp.toDouble())
                .put("readerLead", p.readerLead.toDouble())
                .put("autoScroll", p.autoScroll)
                .put("wallCols", p.wallCols)
                .put("wallpaper", p.wallpaper)
                .put("tintStrength", p.tintStrength.toDouble())
                .put("skipAds", p.skipAds)
                .put("skipLevel", p.skipLevel)
                .put("intensiveCollapsed", p.intensiveCollapsed)
                .put("excerpts", JSONArray(Excerpts.encode(p.excerpts)))
                .put("adEdits", JSONObject(AdScan.encodeEdits(p.adEdits)))
                .put("intensiveProgress", JSONObject(Intensive.encodeProgress(p.intensiveProgress)))
                .put("notes", JSONArray(Intensive.encodeNotes(p.notes)))
        )
        return root.toString()
    }

    fun decode(raw: String): SyncSnapshot {
        RustCore.syncDecode(raw)?.let { return it }
        return decodeKotlin(raw)
    }

    internal fun decodeKotlin(raw: String): SyncSnapshot {
        val root = JSONObject(raw.trim())
        require(root.optString("app", "MyTranscript-Android").startsWith("MyTranscript")) {
            "不是 MyTranscript 导出的同步文件"
        }
        val progressObj = root.optJSONObject("progress") ?: JSONObject()
        val progress = LinkedHashMap<String, Long>()
        progressObj.keys().forEach { key ->
            val v = progressObj.optLong(key, 0L)
            if (v > 0L) progress[key] = v
        }
        val defaults = SyncPrefs()
        val p = root.optJSONObject("prefs") ?: JSONObject()
        val prefs = SyncPrefs(
            speed = p.optDouble("speed", defaults.speed.toDouble()).toFloat(),
            bilingual = p.optBoolean("bilingual", defaults.bilingual),
            autoNext = p.optBoolean("autoNext", defaults.autoNext),
            skipIntro = p.optBoolean("skipIntro", defaults.skipIntro),
            gapless = p.optBoolean("gapless", defaults.gapless),
            seekBackSec = p.optInt("seekBackSec", defaults.seekBackSec),
            seekForwardSec = p.optInt("seekForwardSec", defaults.seekForwardSec),
            readerFontSp = p.optDouble("readerFontSp", defaults.readerFontSp.toDouble()).toFloat(),
            readerLead = p.optDouble("readerLead", defaults.readerLead.toDouble()).toFloat(),
            autoScroll = p.optBoolean("autoScroll", defaults.autoScroll),
            wallCols = p.optInt("wallCols", defaults.wallCols),
            wallpaper = p.optString("wallpaper", defaults.wallpaper).ifBlank { defaults.wallpaper },
            tintStrength = p.optDouble("tintStrength", defaults.tintStrength.toDouble()).toFloat(),
            skipAds = p.optBoolean("skipAds", defaults.skipAds),
            skipLevel = SkipLevel.fromKey(p.optString("skipLevel", defaults.skipLevel)).key,
            excerpts = Excerpts.decode(p.optJSONArray("excerpts")?.toString()),
            adEdits = AdScan.decodeEdits(p.optJSONObject("adEdits")?.toString()),
            intensiveProgress = Intensive.decodeProgress(p.optJSONObject("intensiveProgress")?.toString()),
            intensiveCollapsed = p.optBoolean("intensiveCollapsed", defaults.intensiveCollapsed),
            notes = Intensive.decodeNotes(p.optJSONArray("notes")?.toString()),
        )
        return SyncSnapshot(
            version = root.optInt("version", 1),
            exportedAt = root.optLong("exportedAt", 0L),
            progress = progress,
            subscriptions = root.optJSONArray("subscriptions").toStringSet(),
            favorites = root.optJSONArray("favorites").toStringSet(),
            prefs = prefs,
        )
    }

    fun merge(local: SyncSnapshot, incoming: SyncSnapshot): SyncSnapshot =
        RustCore.syncMerge(local, incoming) ?: mergeKotlin(local, incoming)

    internal fun mergeKotlin(local: SyncSnapshot, incoming: SyncSnapshot): SyncSnapshot {
        val progress = LinkedHashMap<String, Long>()
        local.progress.forEach { (k, v) -> progress[k] = v }
        incoming.progress.forEach { (k, v) ->
            val old = progress[k] ?: 0L
            if (v > old) progress[k] = v
        }
        return SyncSnapshot(
            version = maxOf(local.version, incoming.version),
            exportedAt = incoming.exportedAt,
            progress = progress,
            subscriptions = local.subscriptions + incoming.subscriptions,
            favorites = local.favorites + incoming.favorites,
            prefs = incoming.prefs,
        )
    }

    private fun JSONArray?.toStringSet(): Set<String> {
        if (this == null) return emptySet()
        val set = LinkedHashSet<String>()
        for (i in 0 until length()) {
            val s = optString(i).trim()
            if (s.isNotEmpty()) set.add(s)
        }
        return set
    }
}
