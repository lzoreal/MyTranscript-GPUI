package com.myt.cover.theme.store

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.myt.cover.theme.schema.ThemeAsset
import com.myt.cover.theme.schema.ThemeIssue
import com.myt.cover.theme.schema.ThemeSchema
import com.myt.cover.data.SyncTheme
import com.myt.cover.data.SyncThemeAsset
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 主题库里的一套已安装主题（落盘在 `files/themes/<id>/theme.json` + `assets/`）。 */
data class StoredTheme(
    val id: String,
    val name: String,
    val author: String,
    val themeJson: String,
    val hasAssets: Boolean,
    val warnings: List<ThemeIssue> = emptyList(),
    /** 作者只读：本地拒绝覆盖、编辑、资源写删与删除。 */
    val readonly: Boolean = false,
)

/** 可独立挑选来源主题的局部样式槽位（对应 theme.json 顶层的 `player_style` / `lyric_style`）。 */
enum class ThemeStyleSlot(val key: String) {
    Player("player_style"),
    Lyric("lyric_style"),
}

data class ThemeLibraryState(
    val themes: List<StoredTheme> = emptyList(),
    val activeId: String? = null,
    /** 按节目绑定主题：showId -> themeId（仅节目详情视图中优先于 activeId）。 */
    val bindings: Map<String, String> = emptyMap(),
    /** 混搭：base 提供布局/资源/形状，overlay 提供亮暗颜色令牌与字体。 */
    val mix: ThemeMixConfig? = null,
    /** 亮暗定时 / 每日随机。 */
    val schedule: ThemeScheduleConfig? = null,
    /** 独立播放器样式来源主题 id；null = 跟随当前主题。 */
    val playerStyleId: String? = null,
    /** 独立歌词样式来源主题 id；null = 跟随当前主题。 */
    val lyricStyleId: String? = null,
)

data class ThemeMixConfig(val base: String, val overlay: String)

data class ThemeScheduleConfig(
    val lightAt: String = "07:00",
    val darkAt: String = "19:00",
    val random: Boolean = false,
)

/** 当前生效的主题及其资源目录归属（混搭时资源仍来自 base）。 */
data class EffectiveTheme(
    val id: String,
    val themeJson: String,
    val assetsId: String = id,
)

data class ThemeImportResult(
    val ok: Boolean,
    val id: String? = null,
    val name: String? = null,
    val error: String? = null,
    val warnings: Int = 0,
)

/** 主题库占用统计（主题数 / 已落盘资源文件数 / 资源总字节数）。 */
data class ThemeStorageStats(
    val themeCount: Int = 0,
    val assetCount: Int = 0,
    val assetBytes: Long = 0L,
)

/** 单个主题的已声明资源信息（供资源列表 / 占用统计展示）。 */
data class ThemeAssetInfo(
    val id: String,
    val path: String,
    val kind: String,
    val bytes: Long,
    val exists: Boolean,
)

/** 资源中心汇总：主题数、声明资源、未引用声明与磁盘占用。 */
data class ThemeResourceCenter(
    val themeCount: Int = 0,
    val declaredCount: Int = 0,
    val unusedDeclaredCount: Int = 0,
    val diskFiles: Int = 0,
    val diskBytes: Long = 0L,
)

/** 多主题归档导入结果（含归档指定时自动激活的主题 id）。 */
data class ThemeArchiveResult(
    val ok: Boolean,
    val count: Int = 0,
    val activeId: String? = null,
    val error: String? = null,
)

/**
 * Android 主题库持久化：导入 / 激活 / 停用 / 删除 / 导出。
 *
 * 与桌面共用同一份 schema（[ThemeSchema] 校验/解析），主题包是 zip：
 * 根目录 `theme.json`（也接受单层包裹目录）+ `assets/`；资源按 theme.json 的 `assets` 清单
 * 只复制声明的相对路径，防目录穿越。导入成功自动激活，与桌面设置页行为一致。
 */
object ThemeStore {
    private const val FILE = "myt_themes"
    private const val K_ACTIVE = "active_id"
    private const val K_BINDINGS = "bindings"
    private const val K_MIX = "mix"
    private const val K_SCHEDULE = "schedule"
    private const val K_PLAYER_STYLE = "player_style_id"
    private const val K_LYRIC_STYLE = "lyric_style_id"
    private const val MAX_BUNDLE_BYTES = 128L * 1024 * 1024
    private const val ASSETS = "assets"
    private const val ARCHIVE_FORMAT = "myt-theme-archive"
    private const val ENVELOPE_FORMAT = "myt-theme-envelope"
    private const val ENVELOPE_VERSION = 1
    private const val DEFAULT_ITERATIONS = 60_000
    private const val MAX_ITERATIONS = 5_000_000
    private const val ENVELOPE_KDF = "pbkdf2-hmac-sha256"
    private const val ENVELOPE_CIPHER = "aes-256-ctr"
    private const val ENVELOPE_MAC = "hmac-sha256"
    private val MAC_DOMAIN = "myt-theme-envelope-v1".toByteArray(Charsets.UTF_8)

    private var sp: SharedPreferences? = null
    private var root: File? = null

    var state by mutableStateOf(ThemeLibraryState())
        private set

    /** 最近一次导入/激活/删除/导出的失败原因（UI 展示；成功后清空）。 */
    var lastError by mutableStateOf<String?>(null)
        private set

    @Synchronized
    fun ensure(context: Context) {
        if (sp != null) return
        val app = context.applicationContext
        sp = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        root = File(app.filesDir, "themes")
        reload()
    }

    fun clearError() {
        if (lastError != null) lastError = null
    }

    fun reportError(message: String) {
        lastError = message
    }

    fun theme(id: String): StoredTheme? = state.themes.firstOrNull { it.id == id }

    fun activeTheme(): StoredTheme? = state.activeId?.let(::theme)

    /** 节目绑定：仅该节目详情页优先于全局激活主题。 */
    fun bindShow(context: Context, showId: String, themeId: String?): Boolean {
        ensure(context)
        lastError = null
        val show = showId.trim()
        if (show.isEmpty()) return false
        val next = themeId?.trim().orEmpty()
        if (next.isNotEmpty() && theme(next) == null) {
            lastError = "找不到主题：$next"
            return false
        }
        val bindings = LinkedHashMap(state.bindings)
        if (next.isEmpty()) bindings.remove(show) else bindings[show] = next
        persistBindings(bindings)
        state = state.copy(bindings = bindings)
        return true
    }

    fun unbindShow(context: Context, showId: String): Boolean = bindShow(context, showId, null)

    fun bindingForShow(showId: String?): String? =
        showId?.takeIf { it.isNotBlank() }?.let { state.bindings[it] }

    fun setMix(context: Context, base: String, overlay: String): Boolean {
        ensure(context)
        lastError = null
        if (theme(base) == null || theme(overlay) == null || base == overlay) {
            lastError = "混搭主题不存在"
            return false
        }
        val mix = ThemeMixConfig(base, overlay)
        sp?.edit()?.putString(K_MIX, JSONObject().put("base", base).put("overlay", overlay).toString())?.apply()
        state = state.copy(mix = mix)
        return true
    }

    fun clearMix(context: Context) {
        ensure(context)
        lastError = null
        sp?.edit()?.remove(K_MIX)?.apply()
        if (state.mix != null) state = state.copy(mix = null)
    }

    /** 某个已安装主题是否声明了指定局部样式（`player_style` / `lyric_style`）。 */
    fun declaresStyle(themeJson: String, slot: ThemeStyleSlot): Boolean =
        runCatching {
            val root = JSONObject(themeJson)
            root.has(slot.key) && !root.isNull(slot.key)
        }.getOrDefault(false)

    fun themeDeclaresStyle(id: String, slot: ThemeStyleSlot): Boolean =
        theme(id)?.let { declaresStyle(it.themeJson, slot) } == true

    fun styleSlotId(slot: ThemeStyleSlot): String? = when (slot) {
        ThemeStyleSlot.Player -> state.playerStyleId
        ThemeStyleSlot.Lyric -> state.lyricStyleId
    }

    /** 选择独立播放器/歌词样式来源主题；传 null 或空串恢复为跟随当前主题。 */
    fun setStyleSlot(context: Context, slot: ThemeStyleSlot, themeId: String?): Boolean {
        ensure(context)
        lastError = null
        val id = themeId?.trim().orEmpty()
        if (id.isNotEmpty() && theme(id) == null) {
            lastError = "找不到主题：$id"
            return false
        }
        val next = id.ifEmpty { null }
        val key = when (slot) {
            ThemeStyleSlot.Player -> K_PLAYER_STYLE
            ThemeStyleSlot.Lyric -> K_LYRIC_STYLE
        }
        val ed = sp?.edit()
        if (next == null) ed?.remove(key) else ed?.putString(key, next)
        ed?.apply()
        state = when (slot) {
            ThemeStyleSlot.Player -> state.copy(playerStyleId = next)
            ThemeStyleSlot.Lyric -> state.copy(lyricStyleId = next)
        }
        return true
    }

    /**
     * 独立样式槽位当前应使用的来源主题；槽位未设置、主题不存在或未声明该样式时返回 null（跟随当前主题）。
     * 返回的 `assetsId` 指向来源主题自己的 `assets/`，避免跨主题引用字体/背景图时串目录。
     */
    fun effectiveStyleTheme(slot: ThemeStyleSlot): EffectiveTheme? {
        val id = styleSlotId(slot) ?: return null
        val provider = theme(id) ?: return null
        if (!declaresStyle(provider.themeJson, slot)) return null
        return EffectiveTheme(id = provider.id, themeJson = provider.themeJson, assetsId = provider.id)
    }

    fun setSchedule(context: Context, schedule: ThemeScheduleConfig): Boolean {
        ensure(context)
        lastError = null
        if (parseMinutes(schedule.lightAt) == null || parseMinutes(schedule.darkAt) == null) {
            lastError = "时间格式应为 HH:MM"
            return false
        }
        sp?.edit()?.putString(
            K_SCHEDULE,
            JSONObject()
                .put("light_at", schedule.lightAt.trim())
                .put("dark_at", schedule.darkAt.trim())
                .put("random", schedule.random)
                .toString(),
        )?.apply()
        state = state.copy(schedule = schedule.copy(lightAt = schedule.lightAt.trim(), darkAt = schedule.darkAt.trim()))
        return true
    }

    fun clearSchedule(context: Context) {
        ensure(context)
        lastError = null
        sp?.edit()?.remove(K_SCHEDULE)?.apply()
        if (state.schedule != null) state = state.copy(schedule = null)
    }

    /**
     * 解析当前生效主题：节目绑定优先，其次全局激活项；混搭时合并 overlay 的亮暗令牌与字体。
     * `showId` 为空（非节目详情页）时忽略节目绑定。
     */
    fun effectiveTheme(showId: String? = null): EffectiveTheme? {
        val bound = bindingForShow(showId)?.takeIf { theme(it) != null }
        val id = bound ?: state.activeId?.takeIf { theme(it) != null } ?: return null
        val base = theme(id) ?: return null
        val mix = state.mix?.takeIf { it.base == id }
        val overlay = mix?.let { theme(it.overlay) }
        if (overlay == null) return EffectiveTheme(id = id, themeJson = base.themeJson, assetsId = id)
        val merged = runCatching { mixedThemeJson(base.themeJson, overlay.themeJson) }.getOrNull() ?: base.themeJson
        return EffectiveTheme(id = id, themeJson = merged, assetsId = id)
    }

    /** 定时/每日随机是否覆盖亮暗；未配置定时返回 null（沿用应用外观）。 */
    fun scheduleDark(nowMillis: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): Boolean? {
        val schedule = state.schedule ?: return null
        val cal = Calendar.getInstance(zone).apply { timeInMillis = nowMillis }
        if (schedule.random) {
            val seed = cal.get(Calendar.YEAR) * 10000L + (cal.get(Calendar.MONTH) + 1) * 100L + cal.get(Calendar.DAY_OF_MONTH)
            return modeForDay(seed) == "dark"
        }
        val minutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return modeAt(schedule, minutes) == "dark"
    }

    /** 主题资源目录（`files/themes/<id>/assets`），供背景图 / 字体加载。 */
    fun assetDir(context: Context, themeId: String): File {
        ensure(context)
        return File(File(root!!, themeId), ASSETS)
    }

    /** 解析一个主题资源文件；越界路径返回 null。 */
    fun assetFile(context: Context, themeId: String, relPath: String): File? {
        val base = assetDir(context, themeId).canonicalFile
        val file = File(base, relPath).canonicalFile
        val prefix = base.path + File.separator
        if (file.path != base.path && !file.path.startsWith(prefix)) return null
        return file
    }

    fun importTheme(context: Context, bytes: ByteArray): ThemeImportResult {
        ensure(context)
        lastError = null
        if (bytes.isEmpty()) return fail("主题文件为空")
        if (bytes.size > MAX_BUNDLE_BYTES) return fail("主题包超过 128MB")
        val zip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
        val payload = if (zip) extractZip(bytes) ?: return fail(lastError ?: "主题包读取失败") else BundlePayload(
            themeJson = decodeText(bytes),
            files = emptyMap(),
        )
        return importPayload(payload)
    }

    fun activate(context: Context, id: String): Boolean {
        ensure(context)
        lastError = null
        if (theme(id) == null) {
            lastError = "找不到主题：$id"
            return false
        }
        sp?.edit()?.putString(K_ACTIVE, id)?.apply()
        state = state.copy(activeId = id)
        return true
    }

    /** 停用自定义主题，回到内置表现力配色。 */
    fun deactivate(context: Context) {
        ensure(context)
        lastError = null
        sp?.edit()?.remove(K_ACTIVE)?.apply()
        if (state.activeId != null) state = state.copy(activeId = null)
    }

    /** 原子写回编辑后的 theme.json；校验通过才覆盖，保留该主题已有 assets/。 */
    @Synchronized
    fun updateThemeJson(context: Context, id: String, rawJson: String): ThemeImportResult {
        ensure(context)
        lastError = null
        val check = ThemeSchema.check(rawJson)
        if (!check.ok) return fail(formatIssues(check.issues))
        if (check.id != id) return fail("主题 id 不一致：$id / ${check.id}")
        val dir = root ?: return fail("主题目录未就绪")
        val targetDir = File(dir, id)
        if (!targetDir.isDirectory) return fail("找不到主题：$id")
        if (theme(id)?.readonly == true) return fail("主题为作者只读，不能修改")
        val ok = writeThemeFile(targetDir, rawJson)
        if (!ok) return fail("写入主题失败：$id")
        reload()
        val warnings = ThemeSchema.check(rawJson).warnings.size
        return ThemeImportResult(ok = true, id = id, name = check.name, warnings = warnings)
    }

    /** 列出主题声明的资源及实际落盘大小；未声明/未找到时按实际扫描补全。 */
    fun listAssets(context: Context, id: String): List<ThemeAssetInfo> {
        ensure(context)
        val theme = theme(id) ?: return emptyList()
        val out = ArrayList<ThemeAssetInfo>()
        runCatching {
            val arr = JSONObject(theme.themeJson).optJSONArray("assets") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val aid = o.optString("id", "")
                val rel = o.optString("path", "")
                val kind = o.optString("kind", "image")
                if (aid.isBlank() || rel.isBlank()) continue
                val f = assetFile(context, id, rel)
                out += ThemeAssetInfo(
                    id = aid,
                    path = rel,
                    kind = kind,
                    bytes = if (f != null && f.isFile) f.length() else 0L,
                    exists = f != null && f.isFile,
                )
            }
        }
        return out
    }

    /** 主题库占用统计：扫描所有主题的 assets/ 实际文件，包含未声明的残留文件。 */
    fun stats(context: Context): ThemeStorageStats {
        ensure(context)
        val dir = root ?: return ThemeStorageStats()
        var count = 0
        var bytes = 0L
        dir.listFiles()?.filter { it.isDirectory }?.forEach { td ->
            val assets = File(td, ASSETS)
            if (assets.isDirectory) {
                assets.walkTopDown().filter { it.isFile }.forEach {
                    count += 1
                    bytes += it.length()
                }
            }
        }
        return ThemeStorageStats(themeCount = state.themes.size, assetCount = count, assetBytes = bytes)
    }

    /** 同步合入主题库元数据：按 id 写入声明的 `theme.json`（保留本地已有 assets），跳过校验失败条目；
     * 激活 id 以同步快照为准（指向本地不存在主题时停用）。
     */
    @Synchronized
    /** 导出同步用主题列表：携带 theme.json 与已落盘的声明资源（base64）。 */
    fun syncThemes(context: Context): List<SyncTheme> {
        ensure(context)
        return state.themes.map { t ->
            val assets = ArrayList<SyncThemeAsset>()
            for (a in parseAssets(t.themeJson)) {
                val f = assetFile(context, t.id, a.path)
                if (f != null && f.isFile) {
                    val b64 = runCatching {
                        Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
                    }.getOrNull()
                    if (!b64.isNullOrEmpty()) assets.add(SyncThemeAsset(a.path, b64))
                }
            }
            SyncTheme(t.id, t.themeJson, assets.sortedBy { it.path })
        }
    }

    /** 同步合入主题与携带资源：校验通过才写 theme.json；资源按声明校验后写入，保留本地已有文件。
     * `playerStyleId` / `lyricStyleId` 为独立样式槽位来源主题 id，来源不存在或未声明对应样式时清空。 */
    fun applySyncThemes(
        context: Context,
        themes: List<SyncTheme>,
        activeId: String?,
        playerStyleId: String? = null,
        lyricStyleId: String? = null,
    ): Int {
        ensure(context)
        val dir = root ?: return 0
        if (!dir.exists() && !dir.mkdirs()) return 0
        var applied = 0
        for (theme in themes) {
            val id = theme.id.trim()
            if (id.isEmpty()) continue
            val check = ThemeSchema.check(theme.themeJson)
            if (!check.ok || check.id != id) continue
            if (theme(id)?.readonly == true) continue
            val target = File(dir, id)
            if (!target.exists() && !target.mkdirs()) continue
            val jsonOk = writeThemeFile(target, theme.themeJson)
            if (!jsonOk) continue
            val declared = parseAssets(theme.themeJson).associateBy { it.path }
            for (asset in theme.assets) {
                val decl = declared[asset.path] ?: continue
                val bytes = runCatching { Base64.decode(asset.base64, Base64.DEFAULT) }.getOrNull() ?: continue
                if (bytes.isEmpty() || verifyAssetData(decl, bytes) != null) continue
                val file = assetFile(context, id, asset.path) ?: continue
                if (!file.parentFile.exists() && !file.parentFile.mkdirs()) continue
                val tmp = File(file.parentFile, ".${file.name}.tmp")
                val ok = runCatching {
                    tmp.writeBytes(bytes)
                    if (file.exists() && !file.delete()) return@runCatching false
                    if (!tmp.renameTo(file)) {
                        file.writeBytes(bytes)
                        tmp.delete()
                    }
                    true
                }.getOrDefault(false)
                if (!ok) tmp.delete()
            }
            applied++
        }
        val wanted = activeId?.trim()?.takeIf { it.isNotEmpty() }?.takeIf { File(dir, it).isDirectory }
        reload()
        val wantedPlayer = resolveSlot(playerStyleId, ThemeStyleSlot.Player)
        val wantedLyric = resolveSlot(lyricStyleId, ThemeStyleSlot.Lyric)
        sp?.edit()?.let { ed ->
            if (wanted != null) ed.putString(K_ACTIVE, wanted) else ed.remove(K_ACTIVE)
            if (wantedPlayer != null) ed.putString(K_PLAYER_STYLE, wantedPlayer) else ed.remove(K_PLAYER_STYLE)
            if (wantedLyric != null) ed.putString(K_LYRIC_STYLE, wantedLyric) else ed.remove(K_LYRIC_STYLE)
        }?.apply()
        reload()
        lastError = null
        return applied
    }

    private fun resolveSlot(id: String?, slot: ThemeStyleSlot): String? {
        val v = id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (themeDeclaresStyle(v, slot)) v else null
    }

    fun applySyncLibrary(context: Context, themes: List<Pair<String, String>>, activeId: String?): Int =
        applySyncThemes(context, themes.map { SyncTheme(it.first, it.second) }, activeId)

    fun remove(context: Context, id: String): Boolean {
        ensure(context)
        lastError = null
        if (theme(id)?.readonly == true) {
            lastError = "主题为作者只读，不能删除"
            return false
        }
        val dir = File(root!!, id)
        if (dir.exists() && !dir.deleteRecursively()) {
            lastError = "删除主题失败：$id"
            return false
        }
        val next = state.themes.filterNot { it.id == id }
        val nextActive = if (state.activeId == id) null else state.activeId
        val nextBindings = state.bindings.filterValues { it != id }
        val nextMix = state.mix?.takeIf { it.base != id && it.overlay != id }
        val nextPlayerStyle = if (state.playerStyleId == id) null else state.playerStyleId
        val nextLyricStyle = if (state.lyricStyleId == id) null else state.lyricStyleId
        val ed = sp?.edit()
        if (ed != null) {
            if (nextActive == null && state.activeId != null) ed.remove(K_ACTIVE)
            if (nextBindings != state.bindings) writeBindings(ed, nextBindings)
            if (nextMix != state.mix) {
                if (nextMix == null) ed.remove(K_MIX)
                else ed.putString(K_MIX, JSONObject().put("base", nextMix.base).put("overlay", nextMix.overlay).toString())
            }
            if (nextPlayerStyle == null && state.playerStyleId != null) ed.remove(K_PLAYER_STYLE)
            if (nextLyricStyle == null && state.lyricStyleId != null) ed.remove(K_LYRIC_STYLE)
            ed.apply()
        }
        state = state.copy(
            themes = next,
            activeId = nextActive,
            bindings = nextBindings,
            mix = nextMix,
            playerStyleId = nextPlayerStyle,
            lyricStyleId = nextLyricStyle,
        )
        return true
    }

    /** 导出原始 theme.json 文本。 */
    fun exportJson(context: Context, id: String): String? {
        ensure(context)
        lastError = null
        val theme = theme(id)
        if (theme == null) {
            lastError = "找不到主题：$id"
            return null
        }
        return theme.themeJson
    }

    /** 导出主题包（zip：`theme.json` + `manifest.json` + `assets/` 声明的资源）。 */
    fun exportBundle(context: Context, id: String): ByteArray? {
        ensure(context)
        lastError = null
        val theme = theme(id)
        if (theme == null) {
            lastError = "找不到主题：$id"
            return null
        }
        val assets = parseAssets(theme.themeJson)
        val out = ByteArrayOutputStream()
        runCatching {
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("theme.json"))
                zip.write(theme.themeJson.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifestJson(theme.themeJson, assets).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                for (asset in assets) {
                    val file = assetFile(context, id, asset.path)
                    if (file == null || !file.isFile) {
                        lastError = "缺少资源：${asset.id} (${asset.path})"
                        return null
                    }
                    zip.putNextEntry(ZipEntry("$ASSETS/${asset.path}"))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }.onFailure {
            lastError = "导出主题包失败：${it.message ?: "未知错误"}"
            return null
        }
        return out.toByteArray()
    }

    /** 仅测试用：清掉内存缓存与磁盘主题库。 */
    @Synchronized
    internal fun resetForTests(context: Context) {
        clearMemoryForTests()
        val app = context.applicationContext
        app.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().commit()
        File(app.filesDir, "themes").deleteRecursively()
    }

    /** 仅测试用：清掉内存缓存（等价冷启动首次 ensure），保留磁盘主题库。 */
    @Synchronized
    internal fun clearMemoryForTests() {
        sp = null
        root = null
        state = ThemeLibraryState()
        lastError = null
    }

    private fun reload() {
        val dir = root ?: return
        val loaded = ArrayList<StoredTheme>()
        if (dir.isDirectory) {
            dir.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith(".") }
                ?.sortedBy { it.name }
                ?.forEach { themeDir ->
                    val json = runCatching { File(themeDir, "theme.json").readText(Charsets.UTF_8) }.getOrNull()
                        ?: return@forEach
                    val check = ThemeSchema.check(json)
                    if (!check.ok) return@forEach
                    val obj = runCatching { JSONObject(json) }.getOrNull() ?: return@forEach
                    loaded.add(
                        StoredTheme(
                            id = themeDir.name,
                            name = check.name.ifBlank { themeDir.name },
                            author = obj.optString("author", ""),
                            themeJson = json,
                            hasAssets = parseAssets(json).isNotEmpty(),
                            warnings = check.issues.filter { !it.isError },
                            readonly = obj.optBoolean("readonly", false),
                        )
                    )
                }
        }
        val storedActive = sp?.getString(K_ACTIVE, null)
        val active = storedActive?.takeIf { id -> loaded.any { it.id == id } }
        if (storedActive != null && active == null) sp?.edit()?.remove(K_ACTIVE)?.apply()
        val ids = loaded.map { it.id }.toSet()
        val bindings = readBindings().filter { (s, t) -> s.isNotBlank() && t in ids }
        val mix = readMix()?.takeIf { it.base in ids && it.overlay in ids }
        val schedule = readSchedule()
        val storedPlayerStyle = sp?.getString(K_PLAYER_STYLE, null)
        val playerStyle = storedPlayerStyle?.takeIf { it in ids }
        if (storedPlayerStyle != null && playerStyle == null) sp?.edit()?.remove(K_PLAYER_STYLE)?.apply()
        val storedLyricStyle = sp?.getString(K_LYRIC_STYLE, null)
        val lyricStyle = storedLyricStyle?.takeIf { it in ids }
        if (storedLyricStyle != null && lyricStyle == null) sp?.edit()?.remove(K_LYRIC_STYLE)?.apply()
        state = ThemeLibraryState(
            themes = loaded,
            activeId = active,
            bindings = bindings,
            mix = mix,
            schedule = schedule,
            playerStyleId = playerStyle,
            lyricStyleId = lyricStyle,
        )
    }

    private fun persistBindings(bindings: Map<String, String>) {
        val ed = sp?.edit() ?: return
        writeBindings(ed, bindings)
        ed.apply()
    }

    private fun writeBindings(ed: SharedPreferences.Editor, bindings: Map<String, String>) {
        if (bindings.isEmpty()) {
            ed.remove(K_BINDINGS)
        } else {
            val obj = JSONObject()
            bindings.forEach { (show, theme) -> obj.put(show, theme) }
            ed.putString(K_BINDINGS, obj.toString())
        }
    }

    private fun readBindings(): Map<String, String> {
        val raw = sp?.getString(K_BINDINGS, null) ?: return emptyMap()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (key in obj.keys()) {
            val theme = obj.optString(key, "").trim()
            if (key.isNotBlank() && theme.isNotEmpty()) out[key] = theme
        }
        return out
    }

    private fun readMix(): ThemeMixConfig? {
        val raw = sp?.getString(K_MIX, null) ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val base = obj.optString("base", "").trim()
        val overlay = obj.optString("overlay", "").trim()
        if (base.isEmpty() || overlay.isEmpty()) return null
        return ThemeMixConfig(base, overlay)
    }

    private fun readSchedule(): ThemeScheduleConfig? {
        val raw = sp?.getString(K_SCHEDULE, null) ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val light = obj.optString("light_at", "07:00")
        val dark = obj.optString("dark_at", "19:00")
        if (parseMinutes(light) == null || parseMinutes(dark) == null) return null
        return ThemeScheduleConfig(lightAt = light, darkAt = dark, random = obj.optBoolean("random", false))
    }

    /** 解析 `HH:MM` 为当日分钟数；非法返回 null。 */
    internal fun parseMinutes(raw: String): Int? {
        val parts = raw.trim().split(':')
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    /** 与桌面 `ThemeSchedule::mode_at` 同口径：返回 "light" 或 "dark"。 */
    internal fun modeAt(schedule: ThemeScheduleConfig, minutes: Int): String {
        val light = parseMinutes(schedule.lightAt) ?: return "light"
        val dark = parseMinutes(schedule.darkAt) ?: return "light"
        if (schedule.random) return "light"
        val m = ((minutes % 1440) + 1440) % 1440
        val isDark = when {
            light == dark -> false
            light < dark -> m >= dark || m < light
            else -> m >= dark && m < light
        }
        return if (isDark) "dark" else "light"
    }

    /** 与桌面 `ThemeSchedule::mode_for_day` 同口径：日期种子确定每日亮/暗。 */
    internal fun modeForDay(daySeed: Long): String {
        var x = daySeed + -7046029254386353131L
        x = (x xor (x ushr 30)) * -4658895280553007687L
        x = (x xor (x ushr 27)) * -7723592293110705685L
        x = x xor (x ushr 31)
        return if (x and 1L == 0L) "light" else "dark"
    }

    /** 混搭：以 base JSON 为骨架，替换 overlay 的亮暗令牌与已声明字体。 */
    internal fun mixedThemeJson(baseJson: String, overlayJson: String): String {
        val out = JSONObject(baseJson)
        val overlay = JSONObject(overlayJson)
        if (overlay.has("light")) out.put("light", overlay.get("light"))
        if (overlay.has("dark")) out.put("dark", overlay.get("dark"))
        val ovStyle = overlay.optJSONObject("style")
        if (ovStyle != null) {
            val style = out.optJSONObject("style") ?: JSONObject().also { out.put("style", it) }
            for (key in listOf("font_ui", "font_body", "font_title", "font_mono")) {
                if (ovStyle.has(key) && !ovStyle.isNull(key)) style.put(key, ovStyle.get(key))
            }
        }
        return out.toString(2)
    }

    private data class BundlePayload(val themeJson: String, val files: Map<String, ByteArray>)
    private data class ArchiveEntry(val id: String, val specJson: String, val resolved: List<Pair<ThemeAsset, ByteArray>>)

    private fun importPayload(payload: BundlePayload): ThemeImportResult {
        val p = payload.copy(themeJson = registerUndeclaredSkinAssets(payload.themeJson, payload.files))
        val check = ThemeSchema.check(p.themeJson)
        if (!check.ok) {
            val message = formatIssues(check.errors)
            lastError = message
            return ThemeImportResult(ok = false, error = message)
        }
        val id = check.id
        if (theme(id)?.readonly == true) return fail("主题「$id」为作者只读，不能覆盖")
        val assets = parseAssets(p.themeJson)
        val missing = ArrayList<String>()
        val invalid = ArrayList<String>()
        val resolved = ArrayList<Pair<ThemeAsset, ByteArray>>()
        for (asset in assets) {
            val data = p.files["$ASSETS/${asset.path}"] ?: p.files[asset.path]
            if (data == null) {
                missing.add("${asset.id} (${asset.path})")
            } else {
                val problem = verifyAssetData(asset, data)
                if (problem != null) invalid.add(problem) else resolved.add(asset to data)
            }
        }
        if (missing.isNotEmpty()) {
            val message = "缺少资源：${missing.joinToString(", ")}"
            lastError = message
            return ThemeImportResult(ok = false, error = message)
        }
        if (invalid.isNotEmpty()) {
            val message = "资源校验失败：${invalid.joinToString("; ")}"
            lastError = message
            return ThemeImportResult(ok = false, error = message)
        }
        val dir = root ?: return fail("主题目录不可用")
        if (!dir.exists() && !dir.mkdirs()) return fail("创建主题目录失败")
        if (!installThemeFiles(dir, id, p.themeJson, resolved)) {
            val message = lastError ?: "写入主题失败"
            return ThemeImportResult(ok = false, error = message)
        }
        val stored = StoredTheme(
            id = id,
            name = check.name.ifBlank { id },
            author = runCatching { JSONObject(p.themeJson).optString("author", "") }.getOrDefault(""),
            themeJson = p.themeJson,
            hasAssets = assets.isNotEmpty(),
            warnings = check.issues.filter { !it.isError },
            readonly = runCatching { JSONObject(p.themeJson).optBoolean("readonly", false) }.getOrDefault(false),
        )
        val next = state.themes.filterNot { it.id == id }.plus(stored).sortedBy { it.id }
        sp?.edit()?.putString(K_ACTIVE, id)?.apply()
        state = state.copy(themes = next, activeId = id)
        return ThemeImportResult(ok = true, id = id, name = stored.name, warnings = stored.warnings.size)
    }

    private fun extractZip(bytes: ByteArray): BundlePayload? {
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0L
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    if (entry.isDirectory) continue
                    if (!isSafeEntry(name)) continue
                    val data = readBounded(zip, MAX_BUNDLE_BYTES - total)
                    if (data == null) {
                        lastError = "主题包过大或读取失败"
                        return null
                    }
                    total += data.size
                    entries[name] = data
                }
            }
        }.onFailure {
            lastError = "主题包读取失败：${it.message ?: "未知错误"}"
            return null
        }
        if (entries.isEmpty()) {
            lastError = "压缩包为空"
            return null
        }
        val candidates = entries.keys.filter { it == "theme.json" || it.endsWith("/theme.json") }
        val themePath = candidates.minByOrNull { it.count { c -> c == '/' } }
        if (themePath == null) {
            lastError = "主题包内缺少 theme.json"
            return null
        }
        val prefix = themePath.removeSuffix("theme.json")
        val files = LinkedHashMap<String, ByteArray>()
        for ((name, data) in entries) {
            if (!name.startsWith(prefix)) continue
            val rel = name.removePrefix(prefix)
            if (rel.isNotEmpty()) files[rel] = data
        }
        return BundlePayload(themeJson = decodeText(entries.getValue(themePath)), files = files)
    }

    private fun isSafeEntry(name: String): Boolean {
        if (name.isEmpty() || name.startsWith("/") || name.contains(':')) return false
        if (name.any { it.code < 0x20 }) return false
        return name.split('/').all { it.isNotEmpty() && it != "." && it != ".." }
    }

    private fun readBounded(zip: ZipInputStream, remaining: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = zip.read(buf)
            if (n < 0) break
            if (out.size().toLong() + n > remaining) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun decodeText(bytes: ByteArray): String =
        bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")

    /**
     * 播放器场景资源自动登记：主题包里只要带上 `assets/skin/` 下的文件（如 `skin/scene.json`、分层贴图、glTF），
     * 即使作者没在 theme.json 的 assets 里逐条声明，导入时也自动登记为 image 资源（路径/大小/sha256 仍走原有校验），
     * 导出、同步、资源统计无需额外协议字段。
     */
    internal fun registerUndeclaredSkinAssets(themeJson: String, files: Map<String, ByteArray>): String {
        val skinFiles = files.filterKeys { it.startsWith("assets/skin/") }
        if (skinFiles.isEmpty()) return themeJson
        val rootObj = runCatching { JSONObject(themeJson) }.getOrNull() ?: return themeJson
        val assetsArr = rootObj.optJSONArray("assets") ?: JSONArray().also { rootObj.put("assets", it) }
        val existingPaths = HashSet<String>()
        val usedIds = HashSet<String>()
        for (i in 0 until assetsArr.length()) {
            val o = assetsArr.optJSONObject(i) ?: continue
            existingPaths.add(o.optString("path", "").removePrefix("assets/"))
            o.optString("id", "").takeIf { it.isNotBlank() }?.let { usedIds.add(it) }
        }
        var added = false
        for ((fullPath, data) in skinFiles) {
            val rel = fullPath.removePrefix("assets/")
            if (rel in existingPaths) continue
            val rawStem = rel.removePrefix("skin/").substringBeforeLast('.')
            val cleaned = rawStem.replace(Regex("[^A-Za-z0-9_-]+"), "-").trim('-', '_').lowercase()
                .ifEmpty { "asset" }
                .take(40)
            var base = "skinscene-$cleaned"
            var assetId = base
            var n = 2
            while (assetId in usedIds) {
                assetId = "${base.take(36)}-$n"
                n += 1
            }
            usedIds.add(assetId)
            val digest = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
            assetsArr.put(
                JSONObject()
                    .put("id", assetId)
                    .put("kind", "image")
                    .put("path", rel)
                    .put("bytes", data.size)
                    .put("sha256", digest)
            )
            existingPaths.add(rel)
            added = true
        }
        return if (added) rootObj.toString(2) else themeJson
    }

    /** 校验主题声明的 `bytes` 与 `sha256`（任一不符返回原因；未声明则跳过）。 */
    internal fun verifyAssetData(asset: ThemeAsset, data: ByteArray): String? {
        asset.bytes?.let { expected ->
            if (data.size.toLong() != expected) {
                return "${asset.id}: 大小不符（期望 $expected 字节，实际 ${data.size} 字节）"
            }
        }
        asset.sha256?.let { expected ->
            val digest = MessageDigest.getInstance("SHA-256").digest(data)
            val actual = digest.joinToString("") { "%02x".format(it) }
            if (!actual.equals(expected.trim(), ignoreCase = true)) {
                return "${asset.id}: sha256 不匹配"
            }
        }
        return null
    }

    private fun parseAssets(themeJson: String): List<ThemeAsset> {
        val arr = runCatching { JSONObject(themeJson).optJSONArray("assets") }.getOrNull() ?: return emptyList()
        val out = ArrayList<ThemeAsset>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { out.add(ThemeAsset.fromJson(it)) }
        }
        return out
    }

    /** 往主题 assets/ 导入一个资源文件，并登记到 theme.json 的 assets 声明（返回相对路径）。 */
    @Synchronized
    fun addAsset(context: Context, id: String, fileName: String, bytes: ByteArray): String? {
        ensure(context)
        lastError = null
        if (bytes.isEmpty()) {
            reportError("资源文件为空")
            return null
        }
        val theme = theme(id) ?: run {
            reportError("找不到主题：$id")
            return null
        }
        if (theme.readonly) {
            reportError("主题为作者只读，不能修改资源")
            return null
        }
        val rootDir = root ?: return null
        val cleanName = fileName.substringAfterLast('/').substringAfterLast('\\')
            .filter { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }
            .trim('.')
            .ifEmpty { "asset.bin" }
        val base = assetDir(context, id)
        val relDir = "imports"
        var rel = "$relDir/$cleanName"
        var n = 2
        while (assetFile(context, id, rel)?.exists() == true) {
            val dot = cleanName.lastIndexOf('.')
            val stem = if (dot > 0) cleanName.substring(0, dot) else cleanName
            val ext = if (dot > 0) cleanName.substring(dot) else ""
            rel = "$relDir/$stem-$n$ext"
            n += 1
        }
        val target = assetFile(context, id, rel) ?: run {
            reportError("资源路径无效：$rel")
            return null
        }
        if (target.parentFile?.let { !it.exists() && !it.mkdirs() } == true) {
            reportError("创建资源目录失败")
            return null
        }
        if (!runCatching { target.writeBytes(bytes) }.isSuccess) {
            reportError("写入资源失败：$rel")
            return null
        }
        val rootJson = runCatching { JSONObject(theme.themeJson) }.getOrNull() ?: JSONObject()
        val arr = rootJson.optJSONArray("assets") ?: JSONArray().also { rootJson.put("assets", it) }
        val usedIds = HashSet<String>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.optString("id")?.let { if (it.isNotEmpty()) usedIds.add(it) }
        val stem = cleanName.substringBeforeLast('.').ifEmpty { "asset" }
        var assetId = "asset-$stem"
        var k = 2
        while (assetId in usedIds) { assetId = "asset-$stem-$k"; k += 1 }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        arr.put(
            JSONObject()
                .put("id", assetId)
                .put("kind", "image")
                .put("path", rel)
                .put("bytes", bytes.size.toLong())
                .put("sha256", digest),
        )
        if (!writeThemeFile(File(rootDir, id), rootJson.toString(2))) {
            target.delete()
            reportError("写入主题失败：$id")
            return null
        }
        reload()
        return rel
    }

    /** 删除一个资源文件，并移除 theme.json 里引用它的声明。 */
    @Synchronized
    fun removeAsset(context: Context, id: String, relPath: String): Boolean {
        ensure(context)
        lastError = null
        val theme = theme(id) ?: run {
            reportError("找不到主题：$id")
            return false
        }
        if (theme.readonly) {
            reportError("主题为作者只读，不能修改资源")
            return false
        }
        val rootDir = root ?: return false
        val target = assetFile(context, id, relPath) ?: run {
            reportError("资源路径无效：$relPath")
            return false
        }
        val rootJson = runCatching { JSONObject(theme.themeJson) }.getOrNull() ?: return false
        val arr = rootJson.optJSONArray("assets")
        if (arr != null) {
            val kept = JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("path", "") != relPath) kept.put(o)
            }
            rootJson.put("assets", kept)
        }
        val ok = writeThemeFile(File(rootDir, id), rootJson.toString(2))
        if (!ok) {
            reportError("写入主题失败：$id")
            return false
        }
        if (target.isFile) target.delete()
        reload()
        return true
    }

    /** 清理主题目录里未被 theme.json 声明的残留资源，返回删除文件数。 */
    @Synchronized
    fun removeUnusedAssets(context: Context, id: String): Int {
        ensure(context)
        lastError = null
        val theme = theme(id) ?: return 0
        if (theme.readonly) {
            lastError = "主题为作者只读，不能修改资源"
            return 0
        }
        return removeUndeclaredFiles(context, id, theme.themeJson)
    }

    private fun removeUndeclaredFiles(context: Context, id: String, themeJson: String): Int {
        val declared = parseAssets(themeJson).map { it.path }.toSet()
        val base = assetDir(context, id)
        if (!base.isDirectory) return 0
        var removed = 0
        base.walkTopDown().filter { it.isFile }.toList().forEach { f ->
            val rel = f.relativeTo(base).invariantSeparatorsPath
            if (rel !in declared && runCatching { f.delete() }.getOrDefault(false)) removed += 1
        }
        return removed
    }

    /** 清理所有主题的未引用资源文件。 */
    fun removeAllUnusedAssets(context: Context): Int {
        ensure(context)
        return state.themes.sumOf { removeUnusedAssets(context, it.id) }
    }

    /** 资源中心：主题数 / 声明资源 / 未引用声明 / 磁盘文件与字节数。 */
    fun resourceCenter(context: Context): ThemeResourceCenter {
        ensure(context)
        var declared = 0
        var unused = 0
        for (t in state.themes) {
            for (a in parseAssets(t.themeJson)) {
                declared += 1
                if (!assetReferenced(t.themeJson, a)) unused += 1
            }
        }
        val st = stats(context)
        return ThemeResourceCenter(
            themeCount = state.themes.size,
            declaredCount = declared,
            unusedDeclaredCount = unused,
            diskFiles = st.assetCount,
            diskBytes = st.assetBytes,
        )
    }

    /**
     * 资源中心清理：删掉未引用的已声明图片资源（非只读主题）并清掉各主题目录里未声明的残留文件。
     * 返回移除的声明数 + 删除的文件数。
     */
    @Synchronized
    fun cleanupResources(context: Context): Int {
        ensure(context)
        lastError = null
        val dir = root ?: return 0
        var removed = 0
        for (t in state.themes) {
            if (t.readonly) continue
            val obj = runCatching { JSONObject(t.themeJson) }.getOrNull() ?: continue
            val assets = parseAssets(t.themeJson)
            val unused = assets.filter { !assetReferenced(t.themeJson, it) }
            if (unused.isNotEmpty()) {
                val keep = JSONArray()
                for (a in assets) {
                    if (assetReferenced(t.themeJson, a)) keep.put(assetToJson(a))
                }
                obj.put("assets", keep)
                if (writeThemeFile(File(dir, t.id), obj.toString(2))) {
                    removed += unused.size
                    for (a in unused) {
                        val f = assetFile(context, t.id, a.path)
                        if (f != null && f.isFile) f.delete()
                    }
                }
            }
            removed += removeUndeclaredFiles(context, t.id, if (unused.isNotEmpty()) obj.toString() else t.themeJson)
        }
        if (removed > 0) reload()
        return removed
    }

    /**
     * 导出多主题归档文本（含资源 base64；`password` 非空时包进加密信封，与 mt-core 逐字节互通）。
     * `markReadonly` 为 true 时把归档内每个主题标为作者只读。
     */
    @Synchronized
    fun exportArchive(
        context: Context,
        password: String? = null,
        markReadonly: Boolean = false,
        ids: List<String>? = null,
    ): String? {
        ensure(context)
        lastError = null
        val selected = if (ids == null) state.themes else ids.mapNotNull { theme(it) }
        if (selected.isEmpty()) {
            lastError = "主题库为空"
            return null
        }
        val arr = JSONArray()
        for (t in selected) {
            val spec = runCatching { JSONObject(t.themeJson) }.getOrNull() ?: continue
            if (markReadonly) spec.put("readonly", true)
            val assetsObj = JSONObject()
            for (a in parseAssets(spec.toString())) {
                val f = assetFile(context, t.id, a.path)
                if (f == null || !f.isFile) {
                    lastError = "缺少资源：${a.id} (${a.path})"
                    return null
                }
                assetsObj.put(a.path, Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
            }
            val entry = JSONObject().put("spec", spec)
            if (assetsObj.length() > 0) entry.put("assets", assetsObj)
            arr.put(entry)
        }
        if (arr.length() == 0) {
            lastError = "主题库为空"
            return null
        }
        val archive = JSONObject()
            .put("format", ARCHIVE_FORMAT)
            .put("version", 1)
        val active = state.activeId?.takeIf { id -> selected.any { it.id == id } }
        if (active != null) archive.put("active", active)
        val playerSlot = state.playerStyleId?.takeIf { id ->
            selected.any { it.id == id && declaresStyle(it.themeJson, ThemeStyleSlot.Player) }
        }
        if (playerSlot != null) archive.put("playerStyleId", playerSlot)
        val lyricSlot = state.lyricStyleId?.takeIf { id ->
            selected.any { it.id == id && declaresStyle(it.themeJson, ThemeStyleSlot.Lyric) }
        }
        if (lyricSlot != null) archive.put("lyricStyleId", lyricSlot)
        archive.put("themes", arr)
        val plain = archive.toString(2)
        val pwd = password.orEmpty()
        return if (pwd.isEmpty()) plain else encryptEnvelope(plain, pwd)
    }

    /** 导入多主题归档（明文或加密信封），全部校验通过才落盘；保留主题原有 readonly 标记。 */
    @Synchronized
    fun importArchive(context: Context, text: String, password: String? = null): ThemeArchiveResult {
        ensure(context)
        lastError = null
        val raw = text.removePrefix("\uFEFF").trim()
        if (raw.isEmpty()) return archiveFail("主题归档为空")
        val probe = runCatching { JSONObject(raw) }.getOrNull() ?: return archiveFail("主题归档 JSON 解析失败")
        val plain = if (probe.optString("format", "") == ENVELOPE_FORMAT) {
            if (password.isNullOrEmpty()) return archiveFail("密码错误或文件已损坏")
            val bytes = runCatching { decryptEnvelope(raw, password) }.getOrElse {
                return archiveFail(it.message ?: "密码错误或文件已损坏")
            }
            decodeText(bytes)
        } else {
            raw
        }
        val arc = runCatching { JSONObject(plain) }.getOrNull() ?: return archiveFail("主题归档 JSON 解析失败")
        val format = arc.optString("format", "")
        if (format != ARCHIVE_FORMAT) return archiveFail("不支持的主题归档格式：$format")
        val version = arc.optInt("version", 0)
        if (version != 1) return archiveFail("不支持的主题归档版本：$version")
        val arr = arc.optJSONArray("themes") ?: return archiveFail("主题归档为空")
        if (arr.length() == 0) return archiveFail("主题归档为空")
        val entries = ArrayList<ArchiveEntry>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: return archiveFail("主题归档条目无效")
            val specObj = e.optJSONObject("spec") ?: return archiveFail("主题归档条目缺少 spec")
            val specJson = specObj.toString()
            val check = ThemeSchema.check(specJson)
            if (!check.ok) {
                val message = "主题归档校验失败：${formatIssues(check.issues)}"
                lastError = message
                return ThemeArchiveResult(ok = false, error = message)
            }
            val id = check.id
            if (!seen.add(id)) return archiveFail("主题归档里有重复 id：$id")
            if (theme(id)?.readonly == true) return archiveFail("主题「$id」为作者只读，不能覆盖")
            val assetsObj = e.optJSONObject("assets") ?: JSONObject()
            val resolved = ArrayList<Pair<ThemeAsset, ByteArray>>()
            for (a in parseAssets(specJson)) {
                val b64 = assetsObj.optString(a.path, "")
                if (b64.isEmpty()) return archiveFail("主题归档校验失败：归档缺少资源文件 ${a.path}")
                val data = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                    ?: return archiveFail("主题归档校验失败：资源 base64 解码失败")
                val problem = verifyAssetData(a, data)
                if (problem != null) return archiveFail("主题归档校验失败：资源校验失败：$problem")
                resolved.add(a to data)
            }
            entries.add(ArchiveEntry(id, specJson, resolved))
        }
        val active = if (arc.has("active") && !arc.isNull("active")) {
            arc.optString("active", "").takeIf { it.isNotEmpty() }
        } else {
            null
        }
        if (active != null && entries.none { it.id == active }) {
            return archiveFail("启用主题不存在：$active")
        }
        var slotError: String? = null
        fun archiveSlot(field: String, slot: ThemeStyleSlot): String? {
            if (!arc.has(field) || arc.isNull(field)) return null
            val id = arc.optString(field, "").trim()
            if (id.isEmpty()) return null
            val entry = entries.firstOrNull { it.id == id }
            if (entry == null) {
                slotError = "${slotLabel(slot)}来源主题不存在：$id"
                return null
            }
            if (!declaresStyle(entry.specJson, slot)) {
                slotError = "${slotLabel(slot)}来源主题未声明该样式：$id"
                return null
            }
            return id
        }
        val playerSlot = archiveSlot("playerStyleId", ThemeStyleSlot.Player)
        val lyricSlot = archiveSlot("lyricStyleId", ThemeStyleSlot.Lyric)
        slotError?.let { return archiveFail(it) }
        val dir = root ?: return archiveFail("主题目录不可用")
        if (!dir.exists() && !dir.mkdirs()) return archiveFail("创建主题目录失败")
        for (entry in entries) {
            if (!installThemeFiles(dir, entry.id, entry.specJson, entry.resolved)) {
                return archiveFail(lastError ?: "写入主题失败")
            }
        }
        val ed = sp?.edit()
        if (ed != null) {
            if (active != null) ed.putString(K_ACTIVE, active)
            if (arc.has("playerStyleId")) {
                if (playerSlot != null) ed.putString(K_PLAYER_STYLE, playerSlot) else ed.remove(K_PLAYER_STYLE)
            }
            if (arc.has("lyricStyleId")) {
                if (lyricSlot != null) ed.putString(K_LYRIC_STYLE, lyricSlot) else ed.remove(K_LYRIC_STYLE)
            }
        }
        ed?.apply()
        reload()
        return ThemeArchiveResult(ok = true, count = entries.size, activeId = active ?: state.activeId)
    }

    private fun slotLabel(slot: ThemeStyleSlot): String = when (slot) {
        ThemeStyleSlot.Player -> "播放器样式"
        ThemeStyleSlot.Lyric -> "歌词样式"
    }

    private fun archiveFail(message: String): ThemeArchiveResult {
        lastError = message
        return ThemeArchiveResult(ok = false, error = message)
    }

    private fun assetReferenced(themeJson: String, asset: ThemeAsset): Boolean {
        if (asset.kind.key == "font") return true
        val obj = runCatching { JSONObject(themeJson) }.getOrNull() ?: return false
        val bg = obj.optJSONObject("background")
        val light = bg?.optJSONObject("light")?.optString("asset", "")
        val dark = bg?.optJSONObject("dark")?.optString("asset", "")
        val card = obj.optJSONObject("style")?.optJSONObject("card_background")?.optString("asset", "")
        return asset.id == light || asset.id == dark || asset.id == card
    }

    private fun assetToJson(a: ThemeAsset): JSONObject {
        val o = JSONObject()
            .put("id", a.id)
            .put("kind", a.kind.key)
            .put("path", a.path)
        a.sha256?.let { o.put("sha256", it) }
        a.bytes?.let { o.put("bytes", it) }
        return o
    }

    private fun installThemeFiles(
        dir: File,
        id: String,
        themeJson: String,
        resolved: List<Pair<ThemeAsset, ByteArray>>,
    ): Boolean {
        val staging = File(dir, ".tmp-$id-${System.nanoTime()}")
        val target = File(dir, id)
        try {
            val assetsRoot = File(staging, ASSETS)
            if (!assetsRoot.mkdirs()) {
                lastError = "创建主题目录失败"
                return false
            }
            File(staging, "theme.json").writeText(themeJson, Charsets.UTF_8)
            for ((asset, data) in resolved) {
                val dest = File(assetsRoot, asset.path).canonicalFile
                val prefix = assetsRoot.canonicalFile.path + File.separator
                if (!dest.path.startsWith(prefix)) {
                    lastError = "资源路径非法：${asset.path}"
                    staging.deleteRecursively()
                    return false
                }
                dest.parentFile?.mkdirs()
                dest.writeBytes(data)
            }
            // 覆盖安装前清掉旧版本目录，避免旧资源与新主题混用。
            if (target.exists() && !target.deleteRecursively()) {
                lastError = "覆盖主题失败：$id"
                staging.deleteRecursively()
                return false
            }
            if (!staging.renameTo(target)) {
                staging.copyRecursively(target, overwrite = true)
                staging.deleteRecursively()
            }
            return true
        } catch (e: Exception) {
            staging.deleteRecursively()
            lastError = "写入主题失败：${e.message ?: "未知错误"}"
            return false
        }
    }

    // ---------------- 加密信封（与 mt-core/archive.rs 逐字节一致） ----------------

    private fun encryptEnvelope(plain: String, password: String): String? {
        if (password.isEmpty()) {
            lastError = "密码不能为空"
            return null
        }
        return runCatching {
            val random = SecureRandom()
            val salt = ByteArray(16).also { random.nextBytes(it) }
            val iv = ByteArray(16).also { random.nextBytes(it) }
            val material = pbkdf2HmacSha256(password.toByteArray(Charsets.UTF_8), salt, DEFAULT_ITERATIONS, 64)
            val encKey = material.copyOfRange(0, 32)
            val macKey = material.copyOfRange(32, 64)
            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey, "AES"), IvParameterSpec(iv))
            val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val tag = hmacSha256(macKey, macInput(DEFAULT_ITERATIONS, salt, iv, data))
            JSONObject()
                .put("format", ENVELOPE_FORMAT)
                .put("version", ENVELOPE_VERSION)
                .put("kdf", ENVELOPE_KDF)
                .put("iterations", DEFAULT_ITERATIONS)
                .put("cipher", ENVELOPE_CIPHER)
                .put("mac", ENVELOPE_MAC)
                .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                .put("data", Base64.encodeToString(data, Base64.NO_WRAP))
                .put("tag", Base64.encodeToString(tag, Base64.NO_WRAP))
                .toString(2)
        }.getOrElse {
            lastError = "加密失败：${it.message ?: "未知错误"}"
            null
        }
    }

    private fun decryptEnvelope(text: String, password: String): ByteArray {
        val env = runCatching { JSONObject(text) }.getOrNull()
            ?: throw IllegalStateException("JSON 解析失败：加密容器不是对象")
        if (env.optString("format", "") != ENVELOPE_FORMAT ||
            env.optInt("version", 0) != ENVELOPE_VERSION ||
            env.optString("kdf", "") != ENVELOPE_KDF ||
            env.optString("cipher", "") != ENVELOPE_CIPHER ||
            env.optString("mac", "") != ENVELOPE_MAC
        ) {
            throw IllegalStateException("不是受支持的主题加密容器")
        }
        val iterations = env.optInt("iterations", 0)
        if (iterations <= 0 || iterations > MAX_ITERATIONS) {
            throw IllegalStateException("迭代次数超出范围：$iterations")
        }
        val salt = decodeB64(env.optString("salt", ""))
        val iv = decodeB64(env.optString("iv", ""))
        val data = decodeB64(env.optString("data", ""))
        val tag = decodeB64(env.optString("tag", ""))
        if (salt.size != 16 || iv.size != 16 || tag.size != 32) {
            throw IllegalStateException("密码错误或文件已损坏")
        }
        val material = pbkdf2HmacSha256(password.toByteArray(Charsets.UTF_8), salt, iterations, 64)
        val encKey = material.copyOfRange(0, 32)
        val macKey = material.copyOfRange(32, 64)
        val expected = hmacSha256(macKey, macInput(iterations, salt, iv, data))
        if (!MessageDigest.isEqual(expected, tag)) throw IllegalStateException("密码错误或文件已损坏")
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(encKey, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    private fun decodeB64(raw: String): ByteArray =
        runCatching { Base64.decode(raw, Base64.DEFAULT) }
            .getOrElse { throw IllegalStateException("base64 解码失败：${it.message ?: "非法字符"}") }

    private fun macInput(iterations: Int, salt: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        val out = ByteArray(MAC_DOMAIN.size + 4 + salt.size + iv.size + data.size)
        var p = 0
        System.arraycopy(MAC_DOMAIN, 0, out, p, MAC_DOMAIN.size); p += MAC_DOMAIN.size
        out[p++] = (iterations ushr 24).toByte()
        out[p++] = (iterations ushr 16).toByte()
        out[p++] = (iterations ushr 8).toByte()
        out[p++] = iterations.toByte()
        System.arraycopy(salt, 0, out, p, salt.size); p += salt.size
        System.arraycopy(iv, 0, out, p, iv.size); p += iv.size
        System.arraycopy(data, 0, out, p, data.size)
        return out
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun pbkdf2HmacSha256(password: ByteArray, salt: ByteArray, iterations: Int, outLen: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))
        val out = ByteArray(outLen)
        var block = 1
        var offset = 0
        while (offset < outLen) {
            val input = ByteArray(salt.size + 4)
            System.arraycopy(salt, 0, input, 0, salt.size)
            input[salt.size] = (block ushr 24).toByte()
            input[salt.size + 1] = (block ushr 16).toByte()
            input[salt.size + 2] = (block ushr 8).toByte()
            input[salt.size + 3] = block.toByte()
            var u = mac.doFinal(input)
            val t = u.copyOf()
            for (i in 1 until iterations) {
                u = mac.doFinal(u)
                for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            val take = minOf(32, outLen - offset)
            System.arraycopy(t, 0, out, offset, take)
            offset += take
            block += 1
        }
        return out
    }

    private fun manifestJson(themeJson: String, assets: List<ThemeAsset>): String {
        val raw = runCatching { JSONObject(themeJson) }.getOrNull()
        val arr = JSONArray()
        for (a in assets) {
            val o = JSONObject()
                .put("id", a.id)
                .put("kind", a.kind.key)
                .put("path", a.path)
            a.sha256?.let { o.put("sha256", it) }
            a.bytes?.let { o.put("bytes", it) }
            arr.put(o)
        }
        return JSONObject()
            .put("schema", raw?.optInt("schema", 1) ?: 1)
            .put("id", raw?.optString("id", "") ?: "")
            .put("name", raw?.optString("name", "") ?: "")
            .put("author", raw?.optString("author", "") ?: "")
            .put("theme", "theme.json")
            .put("assets", arr)
            .toString(2)
    }

    private fun writeThemeFile(themeDir: File, rawJson: String): Boolean = runCatching {
        if (!themeDir.exists() && !themeDir.mkdirs()) return false
        val tmp = File(themeDir, ".theme.json.tmp")
        tmp.writeText(rawJson, Charsets.UTF_8)
        val dest = File(themeDir, "theme.json")
        if (dest.exists() && !dest.delete()) {
            tmp.delete()
            return false
        }
        if (!tmp.renameTo(dest)) {
            dest.writeText(rawJson, Charsets.UTF_8)
            tmp.delete()
        }
        true
    }.getOrDefault(false)

    private fun formatIssues(issues: List<ThemeIssue>): String {
        if (issues.isEmpty()) return "主题校验失败"
        val first = issues.first()
        val field = if (first.field.isEmpty()) "" else "${first.field}："
        return "主题校验失败：$field${first.message}"
    }

    private fun fail(message: String): ThemeImportResult {
        lastError = message
        return ThemeImportResult(ok = false, error = message)
    }
}
