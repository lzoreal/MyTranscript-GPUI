package com.myt.cover.data

import com.myt.cover.reader.AdEdit
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.Excerpts
import com.myt.cover.reader.Intensive
import com.myt.cover.reader.NoteItem
import com.myt.cover.reader.ReaderStyle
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
    val readerParaDp: Float = ReaderStyle.DEFAULT_PARA_DP,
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
    // 表现力主题开关与外观偏好（题面外只存纯字符串 / 布尔，取值域校验走 normalizeExpressive*，不依赖主题包）
    val expressiveTheme: String = "classic",
    val expressiveAppearance: String = "Dark",
    val expressivePlayerStyle: String = "Expressive",
    val expressiveTrLang: String = "En",
    val expressiveMotion: Boolean = true,
    val expressiveDynamicColor: Boolean = true,
)

/** 同步快照里携带的自定义主题声明（只含 theme.json，不含二进制资源）。 */
/** 同步携带的主题资源（path 相对 assets/，base64 为文件原始字节）。 */
data class SyncThemeAsset(
    val path: String,
    val base64: String,
)

data class SyncTheme(
    val id: String,
    val themeJson: String,
    val assets: List<SyncThemeAsset> = emptyList(),
)

data class SyncSnapshot(
    val version: Int = 1,
    val exportedAt: Long = 0L,
    val progress: Map<String, Long> = emptyMap(),
    val subscriptions: Set<String> = emptySet(),
    val favorites: Set<String> = emptySet(),
    val prefs: SyncPrefs = SyncPrefs(),
    val themes: List<SyncTheme> = emptyList(),
    val activeThemeId: String? = null,
    /** 独立播放器/歌词样式来源主题 id；null = 跟随当前主题。 */
    val playerStyleId: String? = null,
    val lyricStyleId: String? = null,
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
                .put("readerParaDp", p.readerParaDp.toDouble())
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
                .put("expressiveTheme", p.expressiveTheme)
                .put("expressiveAppearance", p.expressiveAppearance)
                .put("expressivePlayerStyle", p.expressivePlayerStyle)
                .put("expressiveTrLang", p.expressiveTrLang)
                .put("expressiveMotion", p.expressiveMotion)
                .put("expressiveDynamicColor", p.expressiveDynamicColor)
        )
        root.put("themes", JSONArray().apply {
            snapshot.themes
                .filter { it.id.trim().isNotEmpty() }
                .sortedBy { it.id.trim() }
                .forEach { t ->
                    val o = JSONObject().put("id", t.id.trim()).put("themeJson", t.themeJson)
                    if (t.assets.isNotEmpty()) {
                        o.put("assets", JSONArray().apply {
                            t.assets.sortedBy { it.path }.forEach { a ->
                                put(JSONObject().put("path", a.path).put("base64", a.base64))
                            }
                        })
                    }
                    put(o)
                }
        })
        val active = snapshot.activeThemeId?.trim()?.takeIf { it.isNotEmpty() }
        root.put("activeThemeId", active ?: JSONObject.NULL)
        val playerStyle = snapshot.playerStyleId?.trim()?.takeIf { it.isNotEmpty() }
        root.put("playerStyleId", playerStyle ?: JSONObject.NULL)
        val lyricStyle = snapshot.lyricStyleId?.trim()?.takeIf { it.isNotEmpty() }
        root.put("lyricStyleId", lyricStyle ?: JSONObject.NULL)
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
            readerParaDp = ReaderStyle.clampPara(
                p.optDouble("readerParaDp", defaults.readerParaDp.toDouble()).toFloat().takeIf { it.isFinite() }
                    ?: defaults.readerParaDp
            ),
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
            expressiveTheme = normalizeExpressiveTheme(p.optString("expressiveTheme", defaults.expressiveTheme)),
            expressiveAppearance = normalizeExpressiveAppearance(p.optString("expressiveAppearance", defaults.expressiveAppearance)),
            expressivePlayerStyle = normalizeExpressivePlayerStyle(p.optString("expressivePlayerStyle", defaults.expressivePlayerStyle)),
            expressiveTrLang = normalizeExpressiveTrLang(p.optString("expressiveTrLang", defaults.expressiveTrLang)),
            expressiveMotion = p.optBoolean("expressiveMotion", defaults.expressiveMotion),
            expressiveDynamicColor = p.optBoolean("expressiveDynamicColor", defaults.expressiveDynamicColor),
        )
        return SyncSnapshot(
            version = root.optInt("version", 1),
            exportedAt = root.optLong("exportedAt", 0L),
            progress = progress,
            subscriptions = root.optJSONArray("subscriptions").toStringSet(),
            favorites = root.optJSONArray("favorites").toStringSet(),
            prefs = prefs,
            themes = decodeSyncThemes(root.optJSONArray("themes")),
            activeThemeId = if (root.isNull("activeThemeId")) null
            else root.optString("activeThemeId", "").trim().takeIf { it.isNotEmpty() },
            playerStyleId = if (root.isNull("playerStyleId")) null
            else root.optString("playerStyleId", "").trim().takeIf { it.isNotEmpty() },
            lyricStyleId = if (root.isNull("lyricStyleId")) null
            else root.optString("lyricStyleId", "").trim().takeIf { it.isNotEmpty() },
        )
    }

    internal fun decodeSyncThemes(arr: JSONArray?): List<SyncTheme> {
        if (arr == null) return emptyList()
        val byId = LinkedHashMap<String, SyncTheme>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "").trim()
            if (id.isEmpty()) continue
            val assets = ArrayList<SyncThemeAsset>()
            o.optJSONArray("assets")?.let { aa ->
                for (j in 0 until aa.length()) {
                    val ao = aa.optJSONObject(j) ?: continue
                    val path = ao.optString("path", "").trim()
                    val b64 = ao.optString("base64", "")
                    if (path.isNotEmpty() && b64.isNotEmpty()) assets.add(SyncThemeAsset(path, b64))
                }
            }
            byId[id] = SyncTheme(id, o.optString("themeJson", ""), assets)
        }
        return byId.entries.sortedBy { it.key }.map { it.value }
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
        val themed = LinkedHashMap<String, SyncTheme>()
        local.themes.forEach { if (it.id.trim().isNotEmpty()) themed[it.id.trim()] = it }
        incoming.themes.forEach {
            val id = it.id.trim()
            if (id.isEmpty()) return@forEach
            val prev = themed[id]
            val assets = if (it.assets.isNotEmpty()) it.assets else prev?.assets.orEmpty()
            themed[id] = it.copy(id = id, assets = assets)
        }
        return SyncSnapshot(
            version = maxOf(local.version, incoming.version),
            exportedAt = incoming.exportedAt,
            progress = progress,
            subscriptions = local.subscriptions + incoming.subscriptions,
            favorites = local.favorites + incoming.favorites,
            prefs = incoming.prefs,
            themes = themed.entries.sortedBy { it.key }.map { it.value },
            activeThemeId = incoming.activeThemeId?.trim()?.takeIf { it.isNotEmpty() }
                ?: local.activeThemeId?.trim()?.takeIf { it.isNotEmpty() },
            playerStyleId = incoming.playerStyleId?.trim()?.takeIf { it.isNotEmpty() }
                ?: local.playerStyleId?.trim()?.takeIf { it.isNotEmpty() },
            lyricStyleId = incoming.lyricStyleId?.trim()?.takeIf { it.isNotEmpty() }
                ?: local.lyricStyleId?.trim()?.takeIf { it.isNotEmpty() },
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

/* ------------------------------------------------------------ 表现力主题同步字段取值域（Rust sync.rs 同口径） */

/** 主题开关：只认 `expressive`，其余（含旧备份缺省、乱码）一律 `classic`。 */
internal fun normalizeExpressiveTheme(raw: String?): String =
    if (raw?.trim() == "expressive") "expressive" else "classic"

/** 外观模式：Dark / Light / System，未知回落 Dark。 */
internal fun normalizeExpressiveAppearance(raw: String?): String =
    raw?.trim()?.takeIf { it == "Dark" || it == "Light" || it == "System" } ?: "Dark"

/** 播放页样式：Expressive / Classic / Circle / Immersive，未知回落 Expressive。 */
internal fun normalizeExpressivePlayerStyle(raw: String?): String =
    raw?.trim()?.takeIf { it == "Expressive" || it == "Classic" || it == "Circle" || it == "Immersive" }
        ?: "Expressive"

/** 文字稿语言：En / Zh，未知回落 En。 */
internal fun normalizeExpressiveTrLang(raw: String?): String =
    raw?.trim()?.takeIf { it == "En" || it == "Zh" } ?: "En"
