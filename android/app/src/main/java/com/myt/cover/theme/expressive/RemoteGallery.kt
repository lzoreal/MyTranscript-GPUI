package com.myt.cover.theme.expressive

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.myt.cover.data.RepoHttp
import com.myt.cover.data.RepoUrls
import com.myt.cover.theme.schema.LyricStyleSpec
import com.myt.cover.theme.schema.PlayerStyleSpec
import com.myt.cover.theme.store.ThemeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * 在线样式与主题仓库：播放页样式 / 歌词样式 / 主题包从 GitHub 公开仓库拉取目录与预览图，
 * 用户点击预览卡后再下载对应包到本地并应用；目录与预览图带磁盘缓存，离线可继续使用已下载内容。
 *
 * 仓库：https://github.com/lzoreal/MyTranscript-Themes
 * 结构：
 *   catalog.json                        清单（schema=1，内含 items）
 *   previews/<kind>/<id>.webp           列表预览图（只用来展示，不参与渲染）
 *   packages/player/<id>.json           播放页样式包（style + 可选 player_style）
 *   packages/lyric/<id>.json            歌词样式包（style + follow_player + lyric_style）
 *   packages/theme/<id>.zip             主题包（theme.json，schema v2）
 */
enum class GalleryKind(val key: String, val label: String) {
    Player("player", "播放页样式"),
    Lyric("lyric", "歌词样式"),
    Theme("theme", "主题"),
}

data class GalleryItem(
    val kind: GalleryKind,
    val id: String,
    val name: String,
    val author: String = "",
    val version: Int = 1,
    val preview: String,
    val download: String,
    val size: Long = 0L,
    val sha256: String = "",
    /** 该条目来自哪个仓库根地址；空串兼容旧数据，按首个仓库处理。 */
    val repoUrl: String = "",
) {
    val key: String get() = "${kind.key}:$id"
    val previewKey: String get() = "${kind.key}:$id:v$version"
}

/** 远程播放页样式：`style` 决定五套原生播放页骨架；`spec` 可选，用来微调封面形状/进度样式/播控/取色/背景。 */
data class RemotePlayerStyle(
    val id: String,
    val name: String,
    val style: ExPlayerStyle,
    val spec: PlayerStyleSpec? = null,
)

/** 远程歌词样式：`followPlayer=true` 表示跟随播放页样式（等价 Auto），否则按 `visual` 渲染。 */
data class RemoteLyricStyle(
    val id: String,
    val name: String,
    val style: ExLyricStyle,
    val followPlayer: Boolean,
    val visual: ExLyricVisual?,
)

data class RemoteGalleryState(
    val catalog: List<GalleryItem> = emptyList(),
    /** 当前配置的主题/样式仓库（按配置顺序，先配置的仓库在同名条目冲突时优先）。 */
    val repos: List<String> = emptyList(),
    /** 最近一次刷新中未能连上、沿用了本地缓存的仓库。 */
    val failedRepos: List<String> = emptyList(),
    val refreshing: Boolean = false,
    val catalogError: String? = null,
    val lastUpdated: Long = 0L,
    val downloadingKey: String? = null,
    val installedStyleKeys: Set<String> = emptySet(),
    val selectedPlayerId: String? = null,
    val selectedLyricId: String? = null,
    val playerPreset: RemotePlayerStyle? = null,
    val lyricPreset: RemoteLyricStyle? = null,
    val previews: Map<String, ImageBitmap> = emptyMap(),
    val actionError: String? = null,
    val actionErrorKind: GalleryKind? = null,
) {
    fun items(kind: GalleryKind): List<GalleryItem> = catalog.filter { it.kind == kind }
}

/** 网络取数抽象：真机走 GitHub / jsDelivr 镜像，单测可替换为内存假实现。 */
internal interface GalleryFetcher {
    suspend fun fetch(path: String, maxBytes: Long): ByteArray
}

internal class HttpGalleryFetcher(
    private val mirrors: List<String> = RepoUrls.mirrors(RepoUrls.DEFAULT_THEME_REPO),
) : GalleryFetcher {
    override suspend fun fetch(path: String, maxBytes: Long): ByteArray =
        RepoHttp.fetchFromMirrors(mirrors, path, maxBytes, "无法连接主题仓库")

    companion object {
        val DEFAULT_MIRRORS: List<String> get() = RepoUrls.mirrors(RepoUrls.DEFAULT_THEME_REPO)
    }
}

/** 解析仓库清单；非法条目跳过，单条脏数据不影响整个目录。 */
internal fun parseGalleryCatalog(text: String, repoUrl: String = ""): List<GalleryItem> {
    val root = JSONObject(text)
    val schema = root.optInt("schema", 0)
    if (schema != 1) throw IOException("目录版本不兼容")
    val arr = root.optJSONArray("items") ?: JSONArray()
    val out = ArrayList<GalleryItem>()
    val seen = HashSet<String>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val kind = when (o.optString("kind").trim().lowercase()) {
            "player" -> GalleryKind.Player
            "lyric" -> GalleryKind.Lyric
            "theme" -> GalleryKind.Theme
            else -> continue
        }
        val id = o.optString("id").trim()
        val name = o.optString("name").trim().ifBlank { id }
        val preview = o.optString("preview").trim()
        val download = o.optString("download").trim()
        if (!isSafeGalleryId(id) || !isSafeGalleryPath(preview) || !isSafeGalleryPath(download)) continue
        if (!seen.add("${kind.key}:$id")) continue
        out += GalleryItem(
            kind = kind,
            id = id,
            name = name,
            author = o.optString("author").trim(),
            version = o.optInt("version", 1).coerceAtLeast(1),
            preview = preview,
            download = download,
            size = o.optLong("size", 0L).coerceAtLeast(0L),
            sha256 = o.optString("sha256").trim(),
            repoUrl = repoUrl,
        )
    }
    return out
}

/** 多仓库目录合并：按配置顺序拼接，同 kind:id 只保留先配置仓库里的条目。 */
internal fun mergeGalleryCatalogs(perRepo: List<Pair<String, List<GalleryItem>>>): List<GalleryItem> {
    val seen = HashSet<String>()
    val out = ArrayList<GalleryItem>()
    for ((repo, items) in perRepo) {
        for (item in items) {
            if (seen.add(item.key)) out += item.copy(repoUrl = repo)
        }
    }
    return out
}

internal fun parseRemotePlayerStyle(text: String, expectedId: String): RemotePlayerStyle {
    val o = JSONObject(text)
    if (o.optInt("schema", 0) != 1) throw IOException("内容校验失败")
    if (o.optString("kind").trim().lowercase() != "player") throw IOException("内容校验失败")
    val id = o.optString("id").trim()
    if (id != expectedId) throw IOException("内容校验失败")
    val style = parseExPlayerStyle(o.optString("style")) ?: throw IOException("内容校验失败")
    val spec = o.optJSONObject("player_style")?.let { PlayerStyleSpec.fromJson(it) }
    return RemotePlayerStyle(
        id = id,
        name = o.optString("name").trim().ifBlank { id },
        style = style,
        spec = spec,
    )
}

internal fun parseRemoteLyricStyle(text: String, expectedId: String): RemoteLyricStyle {
    val o = JSONObject(text)
    if (o.optInt("schema", 0) != 1) throw IOException("内容校验失败")
    if (o.optString("kind").trim().lowercase() != "lyric") throw IOException("内容校验失败")
    val id = o.optString("id").trim()
    if (id != expectedId) throw IOException("内容校验失败")
    val styleRaw = parseExLyricStyle(o.optString("style")) ?: ExLyricStyle.Auto
    val follow = o.optBoolean("follow_player", false) || styleRaw == ExLyricStyle.Auto
    val visual: ExLyricVisual? = if (follow) {
        null
    } else {
        val spec = o.optJSONObject("lyric_style")?.let { LyricStyleSpec.fromJson(it) }
        if (spec != null) exLyricVisualFromSpec(spec) else builtinExLyricVisual(styleRaw)
    }
    return RemoteLyricStyle(
        id = id,
        name = o.optString("name").trim().ifBlank { id },
        style = if (follow) ExLyricStyle.Auto else styleRaw,
        followPlayer = follow,
        visual = visual,
    )
}

internal fun parseExPlayerStyle(raw: String?): ExPlayerStyle? = when (raw?.trim()?.lowercase()) {
    "applemusic", "apple" -> ExPlayerStyle.AppleMusic
    "expressive" -> ExPlayerStyle.Expressive
    "classic" -> ExPlayerStyle.Classic
    "circle" -> ExPlayerStyle.Circle
    "immersive" -> ExPlayerStyle.Immersive
    else -> null
}

internal fun parseExLyricStyle(raw: String?): ExLyricStyle? = when (raw?.trim()?.lowercase()) {
    "auto" -> ExLyricStyle.Auto
    "apple" -> ExLyricStyle.Apple
    "expressive" -> ExLyricStyle.Expressive
    "classic" -> ExLyricStyle.Classic
    "circle" -> ExLyricStyle.Circle
    "immersive" -> ExLyricStyle.Immersive
    else -> null
}

internal fun ExPlayerStyle.galleryId(): String = when (this) {
    ExPlayerStyle.AppleMusic -> "apple"
    ExPlayerStyle.Expressive -> "expressive"
    ExPlayerStyle.Classic -> "classic"
    ExPlayerStyle.Circle -> "circle"
    ExPlayerStyle.Immersive -> "immersive"
}

internal fun ExLyricStyle.galleryId(): String = when (this) {
    ExLyricStyle.Auto -> "auto"
    ExLyricStyle.Apple -> "apple"
    ExLyricStyle.Expressive -> "expressive"
    ExLyricStyle.Classic -> "classic"
    ExLyricStyle.Circle -> "circle"
    ExLyricStyle.Immersive -> "immersive"
}

private fun isSafeGalleryId(id: String): Boolean =
    id.isNotEmpty() && id.length <= 64 && id.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }

private fun isSafeGalleryPath(path: String): Boolean =
    path.isNotEmpty() && !path.startsWith("/") && !path.contains('\\') && !path.contains("..") &&
        !path.contains("://") && path.length <= 240

private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private data class GalleryRepoFetchResult(
    val repo: String,
    val bytes: ByteArray?,
    val items: List<GalleryItem>?,
    val error: Throwable?,
)

/**
 * 在线仓库状态与本地落盘：Compose 单例状态，播放页/歌词页/设置页共同读取。
 * 支持配置多个主题/样式仓库；各仓库目录独立落盘（按 URL 哈希），单个仓库失败时回退自己的缓存。
 * `ensureLoaded` 只读取已下载预设与偏好（冷启动恢复），`refresh` / `useXxx` 在网络线程执行 I/O。
 */
object RemoteGalleryStore {
    private const val PREFS = "myt_remote_gallery"
    private const val K_PLAYER = "player_id"
    private const val K_LYRIC = "lyric_id"
    /** 旧版单仓库键：仍保留写入并支持读取迁移。 */
    private const val K_THEME_REPO = "theme_repo_url"
    private const val K_THEME_REPOS = "theme_repo_urls"
    private const val K_CATALOG_REPO = "catalog_repo"
    private const val K_CATALOG_REPO_PREFIX = "catalog_repo_"
    private const val CATALOG_TTL_MS = 6 * 60 * 60 * 1000L
    private const val CATALOG_PATH = "catalog.json"
    private const val MAX_CATALOG_BYTES = 2L * 1024 * 1024
    private const val MAX_PACKAGE_BYTES = 2L * 1024 * 1024
    private const val MAX_THEME_BYTES = 16L * 1024 * 1024
    private const val MAX_PREVIEW_BYTES = 2L * 1024 * 1024
    private const val PREVIEW_MEMORY_BYTES = 16 * 1024 * 1024

    var state by mutableStateOf(RemoteGalleryState())
        private set

    /** 测试可注入的取数实现；为空时真机按仓库镜像创建 HttpGalleryFetcher。 */
    internal var fetcher: GalleryFetcher? = null
    /** 按仓库地址注入不同取数实现（多仓库测试用）；返回 null 时回退 [fetcher]。 */
    internal var fetcherForRepo: ((String) -> GalleryFetcher?)? = null

    private var initialized = false
    /** 仓库配置每次变更自增；在飞刷新 / 下载 / 预览发现代际变化后丢弃结果，避免旧仓库回写新状态。 */
    private var repoGeneration = 0
    private val previewSemaphore = Semaphore(4)
    private val previewCache = object : LruCache<String, ImageBitmap>(PREVIEW_MEMORY_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 当前全部主题/样式仓库（按配置顺序）；未配置或配置失效时回落默认 GitHub 仓库。 */
    fun themeRepos(ctx: Context): List<String> {
        val sp = prefs(ctx)
        val raw = sp.getString(K_THEME_REPOS, null)
        if (raw != null) {
            val parsed = runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { i ->
                    arr.optString(i, "").takeIf { it.isNotBlank() }?.let { RepoUrls.normalizeRepoUrl(it) }
                }.distinct()
            }.getOrNull().orEmpty()
            if (parsed.isNotEmpty()) return parsed
        }
        val legacy = sp.getString(K_THEME_REPO, null)?.let { RepoUrls.normalizeRepoUrl(it) }
        return listOf(legacy ?: RepoUrls.DEFAULT_THEME_REPO)
    }

    /** 首个主题/样式仓库（旧单仓库入口的兼容值）。 */
    fun themeRepo(ctx: Context): String = themeRepos(ctx).firstOrNull() ?: RepoUrls.DEFAULT_THEME_REPO

    private fun writeRepos(ctx: Context, repos: List<String>) {
        val arr = JSONArray()
        repos.forEach { arr.put(it) }
        prefs(ctx).edit()
            .putString(K_THEME_REPOS, arr.toString())
            .putString(K_THEME_REPO, repos.firstOrNull() ?: RepoUrls.DEFAULT_THEME_REPO)
            .apply()
    }

    private fun clearForRepoChange(ctx: Context) {
        repoGeneration++
        runCatching { catalogFile(ctx).delete() }
        runCatching { reposCacheDir(ctx).deleteRecursively() }
        runCatching { previewDir(ctx).deleteRecursively() }
        previewCache.evictAll()
        state = state.copy(
            catalog = emptyList(),
            repos = themeRepos(ctx),
            failedRepos = emptyList(),
            refreshing = false,
            lastUpdated = 0L,
            catalogError = null,
            downloadingKey = null,
            previews = emptyMap(),
            actionError = null,
            actionErrorKind = null,
        )
    }

    /** 保存主题仓库地址（旧单仓库语义）：空输入还原默认仓库并替换为单仓库；非法地址返回 false 且不改动已存配置。 */
    fun saveThemeRepo(ctx: Context, raw: String): Boolean {
        val ctx = ctx.applicationContext
        val normalized = RepoUrls.normalizeInput(raw, RepoUrls.DEFAULT_THEME_REPO) ?: return false
        val next = listOf(normalized)
        if (next != themeRepos(ctx)) {
            writeRepos(ctx, next)
            clearForRepoChange(ctx)
        }
        return true
    }

    /** 追加一个主题/样式仓库；重复地址不重复添加。空输入或非法地址返回 false。 */
    fun addThemeRepo(ctx: Context, raw: String): Boolean {
        val ctx = ctx.applicationContext
        val text = raw.trim()
        if (text.isEmpty()) return false
        val normalized = RepoUrls.normalizeRepoUrl(text) ?: return false
        val old = themeRepos(ctx)
        if (normalized in old) return true
        writeRepos(ctx, old + normalized)
        clearForRepoChange(ctx)
        return true
    }

    /** 移除一个主题/样式仓库；全部移除后回落默认仓库。地址不在列表中返回 false。 */
    fun removeThemeRepo(ctx: Context, raw: String): Boolean {
        val ctx = ctx.applicationContext
        val normalized = RepoUrls.normalizeRepoUrl(raw) ?: return false
        val old = themeRepos(ctx)
        if (normalized !in old) return false
        val next = old.filter { it != normalized }.ifEmpty { listOf(RepoUrls.DEFAULT_THEME_REPO) }
        writeRepos(ctx, next)
        clearForRepoChange(ctx)
        return true
    }

    /** 调整仓库优先级（delta = -1 上移 / +1 下移）；越界或地址不在列表中返回 false。 */
    fun moveThemeRepo(ctx: Context, raw: String, delta: Int): Boolean {
        val ctx = ctx.applicationContext
        val normalized = RepoUrls.normalizeRepoUrl(raw) ?: return false
        val old = themeRepos(ctx)
        val index = old.indexOf(normalized)
        if (index < 0) return false
        val target = index + delta
        if (delta == 0 || target !in old.indices) return false
        val next = old.toMutableList().apply { add(target, removeAt(index)) }
        writeRepos(ctx, next)
        clearForRepoChange(ctx)
        return true
    }

    private fun activeFetcher(ctx: Context, repo: String): GalleryFetcher? {
        fetcherForRepo?.invoke(repo)?.let { return it }
        fetcher?.let { return it }
        if (isRobolectricRuntime()) return null
        return HttpGalleryFetcher(RepoUrls.mirrors(repo))
    }

    private fun galleryRoot(ctx: Context): File = File(ctx.applicationContext.filesDir, "gallery")

    private fun catalogFile(ctx: Context): File = File(galleryRoot(ctx), CATALOG_PATH)

    private fun reposCacheDir(ctx: Context): File = File(galleryRoot(ctx), "repos")

    private fun repoHash(repo: String): String = sha256Hex(repo.toByteArray(Charsets.UTF_8)).take(16)

    private fun repoCatalogFile(ctx: Context, repo: String): File =
        File(reposCacheDir(ctx), "${repoHash(repo)}.json")

    private fun repoCacheKey(repo: String): String = K_CATALOG_REPO_PREFIX + repoHash(repo)

    private fun styleDir(ctx: Context, kind: GalleryKind): File =
        File(galleryRoot(ctx), "styles/" + kind.key)

    private fun styleFile(ctx: Context, kind: GalleryKind, id: String): File =
        File(styleDir(ctx, kind), "$id.json")

    private fun previewDir(ctx: Context): File = File(galleryRoot(ctx), "previews")

    private fun previewFile(ctx: Context, item: GalleryItem): File =
        File(previewDir(ctx), "${item.kind.key}_${item.id}_v${item.version}.img")

    /**
     * 冷启动恢复：读已选远程样式偏好与本地预设文件。只做小文件读取，不联网。
     */
    fun ensureLoaded(context: Context) {
        if (initialized) return
        val ctx = context.applicationContext
        val sp = prefs(ctx)
        val installed = scanInstalledStyles(ctx)
        var playerId = sp.getString(K_PLAYER, null)
        var playerPreset: RemotePlayerStyle? = null
        if (playerId != null) {
            val file = styleFile(ctx, GalleryKind.Player, playerId)
            val raw = runCatching { if (file.isFile) file.readText(Charsets.UTF_8) else null }.getOrNull()
            playerPreset = raw?.let { runCatching { parseRemotePlayerStyle(it, playerId) }.getOrNull() }
            if (playerPreset == null) {
                runCatching { file.delete() }
                sp.edit().remove(K_PLAYER).apply()
                playerId = null
            }
        }
        var lyricId = sp.getString(K_LYRIC, null)
        var lyricPreset: RemoteLyricStyle? = null
        if (lyricId != null) {
            val file = styleFile(ctx, GalleryKind.Lyric, lyricId)
            val raw = runCatching { if (file.isFile) file.readText(Charsets.UTF_8) else null }.getOrNull()
            lyricPreset = raw?.let { runCatching { parseRemoteLyricStyle(it, lyricId) }.getOrNull() }
            if (lyricPreset == null) {
                runCatching { file.delete() }
                sp.edit().remove(K_LYRIC).apply()
                lyricId = null
            }
        }
        state = state.copy(
            repos = themeRepos(ctx),
            installedStyleKeys = installed,
            selectedPlayerId = playerId,
            selectedLyricId = lyricId,
            playerPreset = playerPreset,
            lyricPreset = lyricPreset,
        )
        initialized = true
    }

    private fun scanInstalledStyles(ctx: Context): Set<String> {
        val out = LinkedHashSet<String>()
        for (kind in listOf(GalleryKind.Player, GalleryKind.Lyric)) {
            val dir = styleDir(ctx, kind)
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.endsWith(".json")) {
                    val id = f.name.removeSuffix(".json")
                    if (isSafeGalleryId(id)) out += "${kind.key}:$id"
                }
            }
        }
        return out
    }

    private fun readCachedCatalog(ctx: Context, repo: String): Pair<List<GalleryItem>, Long>? {
        val sp = prefs(ctx)
        val hashed = repoCatalogFile(ctx, repo)
        val file = when {
            sp.getString(repoCacheKey(repo), null) == repo && hashed.isFile -> hashed
            sp.getString(K_CATALOG_REPO, null) == repo && catalogFile(ctx).isFile -> catalogFile(ctx)
            else -> return null
        }
        return runCatching {
            parseGalleryCatalog(file.readText(Charsets.UTF_8), repo) to file.lastModified()
        }.getOrNull()
    }

    private fun loadCached(ctx: Context, repos: List<String>): Pair<List<GalleryItem>, Long> {
        val perRepo = ArrayList<Pair<String, List<GalleryItem>>>()
        var newest = 0L
        for (repo in repos) {
            val hit = readCachedCatalog(ctx, repo) ?: continue
            if (hit.first.isNotEmpty()) {
                perRepo += repo to hit.first
                if (hit.second > newest) newest = hit.second
            }
        }
        return mergeGalleryCatalogs(perRepo) to newest
    }

    /** 拉取全部仓库目录：首次进入先用各仓库磁盘缓存立即展示，过期或强制刷新时联网；单个仓库失败保留其缓存。 */
    suspend fun refresh(context: Context, force: Boolean = false) {
        ensureLoaded(context)
        val ctx = context.applicationContext
        val gen = repoGeneration
        val repos = themeRepos(ctx)
        if (state.repos != repos) state = state.copy(repos = repos)
        if (state.catalog.isEmpty()) {
            val cached = withContext(Dispatchers.IO) { loadCached(ctx, repos) }
            if (gen == repoGeneration && cached.first.isNotEmpty() && state.catalog.isEmpty()) {
                state = state.copy(catalog = cached.first, lastUpdated = cached.second, catalogError = null)
            }
        }
        if (gen != repoGeneration) return
        val now = System.currentTimeMillis()
        val freshEnough = state.catalog.isNotEmpty() && state.failedRepos.isEmpty() && state.repos == repos &&
            now - state.lastUpdated in 0 until CATALOG_TTL_MS
        if (!force && freshEnough && withContext(Dispatchers.IO) { repos.all { readCachedCatalog(ctx, it) != null } }) return
        if (gen != repoGeneration || state.refreshing || state.downloadingKey != null) return
        // Robolectric 测试默认不联网；测试通过注入 fetcher 再显式 refresh。
        val fetchers = repos.associateWith { activeFetcher(ctx, it) }
        if (fetchers.values.all { it == null }) return
        state = state.copy(repos = repos, refreshing = true, catalogError = null)
        val results = withContext(Dispatchers.IO) {
            coroutineScope {
                repos.map { repo ->
                    async {
                        val active = fetchers[repo]
                            ?: return@async GalleryRepoFetchResult(repo, null, null, IOException("无法连接主题仓库"))
                        try {
                            val bytes = active.fetch(CATALOG_PATH, MAX_CATALOG_BYTES)
                            val items = parseGalleryCatalog(bytes.toString(Charsets.UTF_8), repo)
                            GalleryRepoFetchResult(repo, bytes, items, null)
                        } catch (t: Throwable) {
                            GalleryRepoFetchResult(repo, null, null, t)
                        }
                    }
                }.awaitAll()
            }
        }
        // 仓库在联网期间被切换：丢弃本次结果，不能把旧仓库目录写回新状态。
        if (gen != repoGeneration) return
        if (themeRepos(ctx) != repos) {
            state = state.copy(refreshing = false)
            return
        }
        val fetchedAt = System.currentTimeMillis()
        val perRepo = ArrayList<Pair<String, List<GalleryItem>>>()
        val failed = ArrayList<String>()
        var anySuccess = false
        for (r in results) {
            val items = r.items
            if (items != null && items.isNotEmpty()) {
                anySuccess = true
                perRepo += r.repo to items
            } else {
                failed += r.repo
                // 本次不可用的仓库回退自己的旧缓存；连缓存都没有（如内存种子数据）则保留已在展示的旧目录。
                val cached = withContext(Dispatchers.IO) { readCachedCatalog(ctx, r.repo) }
                val fallback = cached?.first?.takeIf { it.isNotEmpty() } ?: state.catalog.filter {
                    it.repoUrl == r.repo || (it.repoUrl.isBlank() && r.repo == repos.first())
                }
                if (fallback.isNotEmpty()) perRepo += r.repo to fallback
            }
        }
        val merged = mergeGalleryCatalogs(perRepo)
        val successes = results.filter { it.bytes != null && !it.items.isNullOrEmpty() }
        if (successes.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                for (r in successes) {
                    if (gen != repoGeneration) break
                    val bytes = r.bytes ?: continue
                    runCatching {
                        val f = repoCatalogFile(ctx, r.repo)
                        f.parentFile?.mkdirs()
                        f.writeBytes(bytes)
                        prefs(ctx).edit().putString(repoCacheKey(r.repo), r.repo).apply()
                        // 兼容旧缓存位置：首个仓库同时写 legacy catalog.json。
                        if (r.repo == repos.first()) {
                            val legacy = catalogFile(ctx)
                            legacy.parentFile?.mkdirs()
                            legacy.writeBytes(bytes)
                            prefs(ctx).edit().putString(K_CATALOG_REPO, r.repo).apply()
                        }
                    }
                }
            }
        }
        if (gen != repoGeneration) return
        state = state.copy(
            repos = repos,
            catalog = merged,
            refreshing = false,
            failedRepos = failed,
            lastUpdated = if (anySuccess) fetchedAt else state.lastUpdated,
            catalogError = if (merged.isEmpty()) "无法连接主题仓库" else null,
        )
    }

    suspend fun usePlayer(context: Context, item: GalleryItem) {
        ensureLoaded(context)
        if (item.kind != GalleryKind.Player || state.downloadingKey != null) return
        val ctx = context.applicationContext
        val gen = repoGeneration
        val existing = readStyleBytes(ctx, GalleryKind.Player, item.id)
        val preset: RemotePlayerStyle = try {
            if (existing != null) {
                parseRemotePlayerStyle(existing.toString(Charsets.UTF_8), item.id)
            } else {
                downloadAndParseStyle(ctx, item, gen) { text -> parseRemotePlayerStyle(text, item.id) }
            }
        } catch (t: Throwable) {
            if (existing != null) runCatching { styleFile(ctx, GalleryKind.Player, item.id).delete() }
            if (gen == repoGeneration) setActionError(GalleryKind.Player, actionErrorText(t, "下载失败，请检查网络"))
            return
        }
        if (gen != repoGeneration) return
        val sp = prefs(ctx)
        sp.edit().putString(K_PLAYER, item.id).apply()
        // 兼容旧偏好与旧入口：同步基础骨架并关闭声明式皮肤，点了预览立刻能看到对应播放页。
        ExpressivePrefs.setPlayerStyle(ctx, preset.style)
        ExpressivePrefs.setPlayerSkin(ctx, PlayerSkinCatalog.PREF_NONE)
        state = state.copy(
            selectedPlayerId = item.id,
            playerPreset = preset,
            installedStyleKeys = state.installedStyleKeys + item.key,
            downloadingKey = null,
            actionError = null,
            actionErrorKind = null,
        )
    }

    suspend fun useLyric(context: Context, item: GalleryItem) {
        ensureLoaded(context)
        if (item.kind != GalleryKind.Lyric || state.downloadingKey != null) return
        val ctx = context.applicationContext
        val gen = repoGeneration
        val existing = readStyleBytes(ctx, GalleryKind.Lyric, item.id)
        val preset: RemoteLyricStyle = try {
            if (existing != null) {
                parseRemoteLyricStyle(existing.toString(Charsets.UTF_8), item.id)
            } else {
                downloadAndParseStyle(ctx, item, gen) { text -> parseRemoteLyricStyle(text, item.id) }
            }
        } catch (t: Throwable) {
            if (existing != null) runCatching { styleFile(ctx, GalleryKind.Lyric, item.id).delete() }
            if (gen == repoGeneration) setActionError(GalleryKind.Lyric, actionErrorText(t, "下载失败，请检查网络"))
            return
        }
        if (gen != repoGeneration) return
        val sp = prefs(ctx)
        sp.edit().putString(K_LYRIC, item.id).apply()
        ExpressivePrefs.setLyricStyle(ctx, preset.style)
        state = state.copy(
            selectedLyricId = item.id,
            lyricPreset = preset,
            installedStyleKeys = state.installedStyleKeys + item.key,
            downloadingKey = null,
            actionError = null,
            actionErrorKind = null,
        )
    }

    /** 点击主题预览：未下载则下载主题包并导入（导入即激活）；已下载则直接激活。 */
    suspend fun useTheme(context: Context, item: GalleryItem) {
        ensureLoaded(context)
        if (item.kind != GalleryKind.Theme || state.downloadingKey != null) return
        val ctx = context.applicationContext
        val gen = repoGeneration
        val installed = ThemeStore.state.themes.any { it.id == item.id } || ThemeStore.theme(item.id) != null
        if (installed) {
            val ok = withContext(Dispatchers.IO) { ThemeStore.activate(ctx, item.id) }
            if (gen != repoGeneration) return
            if (!ok) setActionError(GalleryKind.Theme, ThemeStore.lastError ?: "启用主题失败")
            else {
                state = state.copy(actionError = null, actionErrorKind = null)
            }
            return
        }
        state = state.copy(downloadingKey = item.key, actionError = null, actionErrorKind = null)
        val error: String? = try {
            val bytes = downloadVerified(ctx, item, MAX_THEME_BYTES)
            if (gen != repoGeneration) return
            val result = withContext(Dispatchers.IO) { ThemeStore.importTheme(ctx, bytes) }
            if (gen != repoGeneration) return
            if (!result.ok) result.error ?: "主题导入失败" else null
        } catch (t: Throwable) {
            if (gen != repoGeneration) return
            actionErrorText(t, "下载失败，请检查网络")
        }
        if (gen != repoGeneration) return
        state = state.copy(
            downloadingKey = if (state.downloadingKey == item.key) null else state.downloadingKey,
            actionError = error,
            actionErrorKind = if (error != null) GalleryKind.Theme else null,
        )
    }

    /** 清理某个区块的错误提示（重试前/用户改选其它卡片后由 UI 调）。 */
    fun clearActionError(kind: GalleryKind) {
        if (state.actionErrorKind == kind) state = state.copy(actionError = null, actionErrorKind = null)
    }

    private fun setActionError(kind: GalleryKind, message: String) {
        state = state.copy(downloadingKey = null, actionError = message, actionErrorKind = kind)
    }

    private fun readStyleBytes(ctx: Context, kind: GalleryKind, id: String): ByteArray? {
        val f = styleFile(ctx, kind, id)
        if (!f.isFile) return null
        return runCatching { f.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private suspend fun <T> downloadAndParseStyle(
        ctx: Context,
        item: GalleryItem,
        gen: Int,
        parse: (String) -> T,
    ): T {
        state = state.copy(downloadingKey = item.key, actionError = null, actionErrorKind = null)
        val bytes = try {
            downloadVerified(ctx, item, MAX_PACKAGE_BYTES)
        } catch (t: Throwable) {
            if (gen == repoGeneration) state = state.copy(downloadingKey = null)
            throw t
        }
        val parsed = try {
            parse(bytes.toString(Charsets.UTF_8))
        } catch (t: Throwable) {
            if (gen == repoGeneration) state = state.copy(downloadingKey = null)
            throw t
        }
        // 仓库已切换：不把旧仓库样式落盘，也不清掉新仓库正在进行的下载标记。
        if (gen != repoGeneration) return parsed
        withContext(Dispatchers.IO) {
            if (gen != repoGeneration) return@withContext
            val f = styleFile(ctx, item.kind, item.id)
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(f)) {
                f.writeBytes(bytes)
                runCatching { tmp.delete() }
            }
        }
        if (gen == repoGeneration) state = state.copy(downloadingKey = null)
        return parsed
    }

    private suspend fun downloadVerified(ctx: Context, item: GalleryItem, maxBytes: Long): ByteArray {
        val repo = item.repoUrl.ifBlank { themeRepo(ctx) }
        val active = activeFetcher(ctx, repo) ?: throw IOException("无法连接主题仓库")
        val limit = if (item.size in 1..maxBytes) (item.size + 4096L).coerceAtMost(maxBytes) else maxBytes
        val bytes = active.fetch(item.download, limit)
        if (bytes.isEmpty()) throw IOException("内容校验失败")
        if (item.size > 0L && bytes.size.toLong() != item.size) throw IOException("内容校验失败")
        if (item.sha256.isNotBlank() && !sha256Hex(bytes).equals(item.sha256, ignoreCase = true)) {
            throw IOException("内容校验失败")
        }
        return bytes
    }

    private fun actionErrorText(t: Throwable, networkFallback: String): String {
        val msg = t.message.orEmpty()
        return if (msg.contains("校验") || msg.contains("不兼容")) msg else networkFallback
    }

    /** 预览图：内存 → 磁盘缓存 → 联网（镜像并发上限 4）；失败返回 null，不抛出。 */
    suspend fun loadPreview(context: Context, item: GalleryItem): ImageBitmap? {
        val ctx = context.applicationContext
        val gen = repoGeneration
        val key = item.previewKey
        state.previews[key]?.let { return it }
        previewCache.get(key)?.let {
            if (gen != repoGeneration) return null
            publishPreview(key, it)
            return it
        }
        val file = previewFile(ctx, item)
        if (file.isFile) {
            val disk = withContext(Dispatchers.IO) {
                runCatching { decodeGalleryPreview(file.readBytes()) }.getOrNull()
            }
            if (gen != repoGeneration) return null
            if (disk != null) {
                previewCache.put(key, disk)
                publishPreview(key, disk)
                return disk
            }
            runCatching { file.delete() }
        }
        val repo = item.repoUrl.ifBlank { themeRepo(ctx) }
        val active = activeFetcher(ctx, repo) ?: return null
        val imageBytes = try {
            val payload = previewSemaphore.withPermit { active.fetch(item.preview, MAX_PREVIEW_BYTES) }
            extractPreviewImageBytes(payload)
        } catch (t: Throwable) {
            return null
        }
        if (gen != repoGeneration) return null
        val image = withContext(Dispatchers.Default) {
            runCatching { decodeGalleryPreview(imageBytes) }.getOrNull()
        } ?: return null
        if (gen != repoGeneration) return null
        withContext(Dispatchers.IO) {
            if (gen != repoGeneration) return@withContext
            runCatching {
                file.parentFile?.mkdirs()
                file.writeBytes(imageBytes)
            }
        }
        if (gen != repoGeneration) return null
        previewCache.put(key, image)
        publishPreview(key, image)
        return image
    }

    /** 同步取已有预览（内存缓存），供卡片首次组合直接显示避免闪白。 */
    fun peekPreview(item: GalleryItem): ImageBitmap? =
        state.previews[item.previewKey] ?: previewCache.get(item.previewKey)

    private fun publishPreview(key: String, image: ImageBitmap) {
        if (state.previews[key] === image) return
        state = state.copy(previews = state.previews + (key to image))
    }

    /** 预览图网络载荷：仓库里是 `{"schema":1,"mime":"image/webp","data":"<base64>"}`（.json 才能被 jsDelivr 直出），
     *  也兼容直接返回 WebP/PNG/JPEG 原始字节。返回真正可解码的图片字节。 */
    internal fun extractPreviewImageBytes(payload: ByteArray): ByteArray {
        val first = payload.firstOrNull { !it.toInt().toChar().isWhitespace() }?.toInt()?.toChar()
        if (first != '{') return payload
        val o = JSONObject(payload.toString(Charsets.UTF_8))
        if (o.optInt("schema", 0) != 1) throw IOException("内容校验失败")
        val data = o.optString("data")
        if (data.isBlank()) throw IOException("内容校验失败")
        val raw = android.util.Base64.decode(data, android.util.Base64.DEFAULT)
        if (raw.isEmpty()) throw IOException("内容校验失败")
        return raw
    }

    private fun decodeGalleryPreview(bytes: ByteArray): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        var sample = 1
        while (width > 0 && width / (sample * 2) >= 420) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
    }

    // ---------- 测试辅助 ----------

    internal fun seedForTest(
        context: Context,
        items: List<GalleryItem>,
        previews: Map<String, ImageBitmap> = emptyMap(),
    ) {
        resetForTest(context)
        val ctx = context.applicationContext
        initialized = true
        state = RemoteGalleryState(
            catalog = items,
            repos = themeRepos(ctx),
            previews = previews,
            lastUpdated = System.currentTimeMillis(),
        )
    }

    internal fun resetForTest(context: Context) {
        val ctx = context.applicationContext
        repoGeneration++
        initialized = false
        previewCache.evictAll()
        state = RemoteGalleryState()
        fetcher = null
        fetcherForRepo = null
        runCatching { prefs(ctx).edit().clear().apply() }
        runCatching { galleryRoot(ctx).deleteRecursively() }
    }
}

/** 当前生效播放页样式：远程预设优先，未选择/已失效时回退旧偏好。 */
internal fun effectiveExPlayerStyle(remote: RemotePlayerStyle?, fallback: ExPlayerStyle): ExPlayerStyle =
    remote?.style ?: fallback

/** 当前生效歌词样式枚举（用于背景与跟随判断）：远程跟随播放器时等价 Auto。 */
internal fun effectiveExLyricStyle(
    remote: RemoteLyricStyle?,
    fallback: ExLyricStyle,
    playerStyle: ExPlayerStyle,
): ExLyricStyle {
    val base = when {
        remote == null -> fallback
        remote.followPlayer -> ExLyricStyle.Auto
        else -> remote.style
    }
    return base.resolve(playerStyle)
}
