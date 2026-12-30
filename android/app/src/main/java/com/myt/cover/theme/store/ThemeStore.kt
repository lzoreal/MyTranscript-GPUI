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
import java.util.Calendar
import java.util.TimeZone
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
)

data class ThemeLibraryState(
    val themes: List<StoredTheme> = emptyList(),
    val activeId: String? = null,
    /** 按节目绑定主题：showId -> themeId（仅节目详情视图中优先于 activeId）。 */
    val bindings: Map<String, String> = emptyMap(),
    /** 混搭：base 提供布局/资源/形状，overlay 提供亮暗颜色令牌与字体。 */
    val mix: ThemeMixConfig? = null,
    /** 亮暗定时 / 每日随机。 */
    val schedule: ThemeScheduleConfig? = null,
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
    private const val MAX_BUNDLE_BYTES = 128L * 1024 * 1024
    private const val ASSETS = "assets"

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

    /** 同步合入主题与携带资源：校验通过才写 theme.json；资源按声明校验后写入，保留本地已有文件。 */
    fun applySyncThemes(context: Context, themes: List<SyncTheme>, activeId: String?): Int {
        ensure(context)
        val dir = root ?: return 0
        if (!dir.exists() && !dir.mkdirs()) return 0
        var applied = 0
        for (theme in themes) {
            val id = theme.id.trim()
            if (id.isEmpty()) continue
            val check = ThemeSchema.check(theme.themeJson)
            if (!check.ok || check.id != id) continue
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
        sp?.edit()?.let { ed ->
            if (wanted != null) ed.putString(K_ACTIVE, wanted) else ed.remove(K_ACTIVE)
        }?.apply()
        reload()
        lastError = null
        return applied
    }

    fun applySyncLibrary(context: Context, themes: List<Pair<String, String>>, activeId: String?): Int =
        applySyncThemes(context, themes.map { SyncTheme(it.first, it.second) }, activeId)

    fun remove(context: Context, id: String): Boolean {
        ensure(context)
        lastError = null
        val dir = File(root!!, id)
        if (dir.exists() && !dir.deleteRecursively()) {
            lastError = "删除主题失败：$id"
            return false
        }
        val next = state.themes.filterNot { it.id == id }
        val nextActive = if (state.activeId == id) null else state.activeId
        val nextBindings = state.bindings.filterValues { it != id }
        val nextMix = state.mix?.takeIf { it.base != id && it.overlay != id }
        val ed = sp?.edit()
        if (ed != null) {
            if (nextActive == null && state.activeId != null) ed.remove(K_ACTIVE)
            if (nextBindings != state.bindings) writeBindings(ed, nextBindings)
            if (nextMix != state.mix) {
                if (nextMix == null) ed.remove(K_MIX)
                else ed.putString(K_MIX, JSONObject().put("base", nextMix.base).put("overlay", nextMix.overlay).toString())
            }
            ed.apply()
        }
        state = state.copy(themes = next, activeId = nextActive, bindings = nextBindings, mix = nextMix)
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
        state = ThemeLibraryState(
            themes = loaded,
            activeId = active,
            bindings = bindings,
            mix = mix,
            schedule = schedule,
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

    private fun importPayload(payload: BundlePayload): ThemeImportResult {
        val check = ThemeSchema.check(payload.themeJson)
        if (!check.ok) {
            val message = formatIssues(check.errors)
            lastError = message
            return ThemeImportResult(ok = false, error = message)
        }
        val id = check.id
        val assets = parseAssets(payload.themeJson)
        val missing = ArrayList<String>()
        val invalid = ArrayList<String>()
        val resolved = ArrayList<Pair<ThemeAsset, ByteArray>>()
        for (asset in assets) {
            val data = payload.files["$ASSETS/${asset.path}"] ?: payload.files[asset.path]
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
        val staging = File(dir, ".tmp-$id-${System.nanoTime()}")
        val target = File(dir, id)
        try {
            val assetsRoot = File(staging, ASSETS)
            if (!assetsRoot.mkdirs()) return fail("创建主题目录失败")
            File(staging, "theme.json").writeText(payload.themeJson, Charsets.UTF_8)
            for ((asset, data) in resolved) {
                val dest = File(assetsRoot, asset.path).canonicalFile
                val prefix = assetsRoot.canonicalFile.path + File.separator
                if (!dest.path.startsWith(prefix)) return fail("资源路径非法：${asset.path}")
                dest.parentFile?.mkdirs()
                dest.writeBytes(data)
            }
            // 覆盖安装前清掉旧版本目录，避免旧资源与新主题混用。
            if (target.exists() && !target.deleteRecursively()) return fail("覆盖主题失败：$id")
            if (!staging.renameTo(target)) {
                staging.copyRecursively(target, overwrite = true)
                staging.deleteRecursively()
            }
        } catch (e: Exception) {
            staging.deleteRecursively()
            val message = "写入主题失败：${e.message ?: "未知错误"}"
            lastError = message
            return ThemeImportResult(ok = false, error = message)
        }
        val stored = StoredTheme(
            id = id,
            name = check.name.ifBlank { id },
            author = runCatching { JSONObject(payload.themeJson).optString("author", "") }.getOrDefault(""),
            themeJson = payload.themeJson,
            hasAssets = assets.isNotEmpty(),
            warnings = check.issues.filter { !it.isError },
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
        val declared = parseAssets(theme.themeJson).map { it.path }.toSet()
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
