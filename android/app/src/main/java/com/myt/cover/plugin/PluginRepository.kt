package com.myt.cover.plugin

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.myt.cover.data.RepoHttp
import com.myt.cover.data.RepoUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * 插件仓库目录项。仓库结构：
 *   catalog.json             清单（schema=1，items）
 *   packages/<id>.zip        插件包（含 plugin.json / main.mjs）
 *   previews/<id>.webp      可选预览图
 */
data class PluginRepoItem(
    val id: String,
    val name: String,
    val version: String,
    val author: String = "",
    val description: String = "",
    val download: String,
    val preview: String = "",
    val size: Long = 0L,
    val sha256: String = "",
    /** 该条目来自哪个仓库根地址；空串兼容旧数据，按首个仓库处理。 */
    val repoUrl: String = "",
)

data class PluginRepoState(
    val catalog: List<PluginRepoItem> = emptyList(),
    /** 当前配置的插件仓库（按配置顺序，先配置的仓库在同名插件冲突时优先）。 */
    val repos: List<String> = emptyList(),
    /** 最近一次刷新中未能连上、沿用了本地缓存的仓库。 */
    val failedRepos: List<String> = emptyList(),
    val refreshing: Boolean = false,
    val installingId: String? = null,
    val catalogError: String? = null,
    val actionMessage: String? = null,
    val actionError: String? = null,
    val installedIds: Set<String> = emptySet(),
    /** 已安装插件的规范化版本号（id→version）；宿主未上报版本或旧状态时缺省。 */
    val installedVersions: Map<String, String> = emptyMap(),
    /** 目录最近一次成功拉取/缓存的时间（毫秒）。 */
    val lastUpdatedAt: Long = 0L,
    /** 安装成功/卸载等会改变宿主插件列表的操作后自增，供界面重新拉取插件列表。 */
    val revision: Int = 0,
)

/** 去掉显示用前缀 v/V，兼容仓库里把版本写成 `v1.0.0` 的情况（避免界面出现 `vv1.0.0`）。 */
internal fun normalizePluginVersion(raw: String): String = raw.trim().trimStart('v', 'V').trim()

private val PLUGIN_VERSION_RE = Regex("^(\\d+(?:\\.\\d+)*)(.*)$")

/** 插件版本比较：数字段逐位比较，同版本时正式版高于带后缀的预发布版；无法解析时退回忽略大小写的字典序。 */
internal fun comparePluginVersion(a: String, b: String): Int {
    val na = normalizePluginVersion(a)
    val nb = normalizePluginVersion(b)
    if (na == nb) return 0
    val ma = PLUGIN_VERSION_RE.matchEntire(na)
    val mb = PLUGIN_VERSION_RE.matchEntire(nb)
    if (ma != null && mb != null) {
        val pa = ma.groupValues[1].split('.').map { it.toLongOrNull() ?: 0L }
        val pb = mb.groupValues[1].split('.').map { it.toLongOrNull() ?: 0L }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val cmp = pa.getOrElse(i) { 0L }.compareTo(pb.getOrElse(i) { 0L })
            if (cmp != 0) return cmp
        }
        val sa = ma.groupValues[2]
        val sb = mb.groupValues[2]
        return when {
            sa == sb -> 0
            sa.isEmpty() -> 1
            sb.isEmpty() -> -1
            else -> sa.compareTo(sb, ignoreCase = true)
        }
    }
    return na.compareTo(nb, ignoreCase = true)
}

/** 目录项是否有比本机更新的版本；从未安装、版本未知或目录不高于本机时返回 false（不提供降级）。 */
internal fun pluginUpdateAvailable(item: PluginRepoItem, state: PluginRepoState): Boolean {
    if (item.id !in state.installedIds) return false
    val installed = state.installedVersions[item.id] ?: return false
    return comparePluginVersion(item.version, installed) > 0
}

internal interface PluginRepoFetcher {
    suspend fun fetch(path: String, maxBytes: Long): ByteArray
}

internal class HttpPluginRepoFetcher(
    private val mirrors: List<String>,
) : PluginRepoFetcher {
    override suspend fun fetch(path: String, maxBytes: Long): ByteArray =
        RepoHttp.fetchFromMirrors(mirrors, path, maxBytes, "无法连接插件仓库")
}

/** 校验下载后的插件包并交给宿主插件管理器安装；测试可替换为内存实现。 */
internal interface PluginPackageInstaller {
    suspend fun install(context: Context, zipFile: File): Result<String>
}

internal object HostPluginPackageInstaller : PluginPackageInstaller {
    override suspend fun install(context: Context, zipFile: File): Result<String> = withContext(Dispatchers.IO) {
        val res = PluginHostClient.shared(context).call(
            "installZip",
            JSONObject().put("zip", zipFile.absolutePath),
            30_000,
        )
        if (!res.optBoolean("ok")) {
            Result.failure(IllegalStateException(res.optString("error", "安装失败").ifBlank { "安装失败" }))
        } else {
            val value = res.optJSONObject("value")
            Result.success(value?.optString("name")?.ifBlank { null } ?: "")
        }
    }
}

private val PLUGIN_ID_RE = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")
private val SHA256_RE = Regex("^[0-9a-fA-F]{64}$")

private fun isSafePluginPath(path: String): Boolean =
    path.isNotEmpty() && !path.startsWith("/") && !path.contains('\\') && !path.contains("..") &&
        !path.contains("://") && path.length <= 240

/** 解析插件仓库目录；非法条目跳过，重复 id 只保留第一条。 */
internal fun parsePluginCatalog(text: String, repoUrl: String = ""): List<PluginRepoItem> {
    val root = JSONObject(text)
    if (root.optInt("schema", 0) != 1) throw IOException("目录不兼容")
    val arr = root.optJSONArray("items") ?: throw IOException("目录不兼容")
    val seen = HashSet<String>()
    val out = ArrayList<PluginRepoItem>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val id = o.optString("id").trim()
        if (!PLUGIN_ID_RE.matches(id) || !seen.add(id)) continue
        val download = o.optString("download").trim()
        if (!isSafePluginPath(download) || !download.endsWith(".zip")) continue
        val preview = o.optString("preview").trim().let { p ->
            if (p.isEmpty() || !isSafePluginPath(p)) "" else p
        }
        val sha = o.optString("sha256").trim()
        if (sha.isNotEmpty() && !SHA256_RE.matches(sha)) continue
        val name = o.optString("name").trim().ifEmpty { id }
        val version = o.optString("version").trim().ifEmpty { "0.1.0" }
        val size = o.optLong("size", 0L).coerceAtLeast(0L)
        out += PluginRepoItem(
            id = id,
            name = name,
            version = version,
            author = o.optString("author").trim(),
            description = o.optString("description").trim(),
            download = download,
            preview = preview,
            size = size,
            sha256 = sha,
            repoUrl = repoUrl,
        )
    }
    return out
}

/** 多仓库目录合并：按配置顺序拼接，同名插件只保留先配置仓库里的条目。 */
internal fun mergePluginCatalogs(perRepo: List<Pair<String, List<PluginRepoItem>>>): List<PluginRepoItem> {
    val seen = HashSet<String>()
    val out = ArrayList<PluginRepoItem>()
    for ((repo, items) in perRepo) {
        for (item in items) {
            if (seen.add(item.id)) out += item.copy(repoUrl = repo)
        }
    }
    return out
}

private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private fun isRobolectricRuntime(): Boolean =
    Build.FINGERPRINT?.contains("robolectric", ignoreCase = true) == true ||
        Build.PRODUCT?.contains("robolectric", ignoreCase = true) == true

private data class PluginRepoFetchResult(
    val repo: String,
    val bytes: ByteArray?,
    val items: List<PluginRepoItem>?,
    val error: Throwable?,
)

/**
 * 插件仓库状态与本地缓存：支持配置多个 GitHub/HTTPS 仓库；各仓库目录独立落盘（按 URL 哈希），
 * 6 小时内复用；某仓库失败时回退该仓库自己的缓存，全部失败且无缓存才报错。
 * 点击安装后再从条目所属仓库下载插件包，校验大小与 SHA-256 后交给宿主插件管理器安装。
 */
object PluginRepoStore {
    private const val PREFS = "myt_plugin_repo"
    /** 旧版单仓库键：仍保留写入并支持读取迁移。 */
    private const val K_REPO = "plugin_repo_url"
    private const val K_REPOS = "plugin_repo_urls"
    private const val K_CATALOG_REPO = "catalog_repo"
    private const val K_CATALOG_REPO_PREFIX = "catalog_repo_"
    private const val CATALOG_PATH = "catalog.json"
    private const val MAX_CATALOG_BYTES = 2L * 1024 * 1024
    private const val MAX_ZIP_BYTES = 16L * 1024 * 1024
    private const val CATALOG_TTL_MS = 6 * 60 * 60 * 1000L

    var state by mutableStateOf(PluginRepoState())
        private set

    /** 测试可注入；为空时真机按仓库镜像创建 HttpPluginRepoFetcher。 */
    internal var fetcher: PluginRepoFetcher? = null
    /** 按仓库地址注入不同取数实现（多仓库测试用）；返回 null 时回退 [fetcher]。 */
    internal var fetcherForRepo: ((String) -> PluginRepoFetcher?)? = null
    internal var installer: PluginPackageInstaller = HostPluginPackageInstaller

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun repoRoot(ctx: Context): File = File(ctx.applicationContext.filesDir, "plugin-repo")
    private fun catalogFile(ctx: Context): File = File(repoRoot(ctx), CATALOG_PATH)
    private fun reposCacheDir(ctx: Context): File = File(repoRoot(ctx), "repos")
    private fun repoHash(repo: String): String = sha256Hex(repo.toByteArray(Charsets.UTF_8)).take(16)
    private fun repoCatalogFile(ctx: Context, repo: String): File =
        File(reposCacheDir(ctx), "${repoHash(repo)}.json")
    private fun repoCacheKey(repo: String): String = K_CATALOG_REPO_PREFIX + repoHash(repo)
    private fun tempZipFile(ctx: Context, id: String): File = File(repoRoot(ctx), "install-$id.zip")

    /** 当前全部插件仓库（按配置顺序）；未配置或配置失效时回落默认 GitHub 仓库。 */
    fun pluginRepos(ctx: Context): List<String> {
        val sp = prefs(ctx)
        val raw = sp.getString(K_REPOS, null)
        if (raw != null) {
            val parsed = runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { i ->
                    arr.optString(i, "").takeIf { it.isNotBlank() }?.let { RepoUrls.normalizeRepoUrl(it) }
                }.distinct()
            }.getOrNull().orEmpty()
            if (parsed.isNotEmpty()) return parsed
        }
        val legacy = sp.getString(K_REPO, null)?.let { RepoUrls.normalizeRepoUrl(it) }
        return listOf(legacy ?: RepoUrls.DEFAULT_PLUGIN_REPO)
    }

    /** 首个插件仓库（旧单仓库入口的兼容值）。 */
    fun pluginRepo(ctx: Context): String = pluginRepos(ctx).firstOrNull() ?: RepoUrls.DEFAULT_PLUGIN_REPO

    private fun writeRepos(ctx: Context, repos: List<String>) {
        val arr = JSONArray()
        repos.forEach { arr.put(it) }
        prefs(ctx).edit()
            .putString(K_REPOS, arr.toString())
            .putString(K_REPO, repos.firstOrNull() ?: RepoUrls.DEFAULT_PLUGIN_REPO)
            .apply()
    }

    /** 保存仓库地址（旧单仓库语义）：空输入还原默认仓库并替换为单仓库；非法地址返回 false 且不改动已存配置。 */
    fun savePluginRepo(ctx: Context, raw: String): Boolean {
        val ctx = ctx.applicationContext
        val normalized = RepoUrls.normalizeInput(raw, RepoUrls.DEFAULT_PLUGIN_REPO) ?: return false
        val next = listOf(normalized)
        val old = pluginRepos(ctx)
        if (next != old) {
            writeRepos(ctx, next)
            resetCatalog(ctx)
        }
        return true
    }

    /** 追加一个仓库；重复地址不重复添加。空输入或非法地址返回 false。 */
    fun addPluginRepo(ctx: Context, raw: String): Boolean {
        val ctx = ctx.applicationContext
        val text = raw.trim()
        if (text.isEmpty()) return false
        val normalized = RepoUrls.normalizeRepoUrl(text) ?: return false
        val old = pluginRepos(ctx)
        if (normalized in old) return true
        writeRepos(ctx, old + normalized)
        resetCatalog(ctx)
        return true
    }

    /** 移除一个仓库；全部移除后回落默认仓库。地址不在列表中返回 false。 */
    fun removePluginRepo(ctx: Context, raw: String): Boolean {
        val ctx = ctx.applicationContext
        val normalized = RepoUrls.normalizeRepoUrl(raw) ?: return false
        val old = pluginRepos(ctx)
        if (normalized !in old) return false
        val next = old.filter { it != normalized }.ifEmpty { listOf(RepoUrls.DEFAULT_PLUGIN_REPO) }
        writeRepos(ctx, next)
        resetCatalog(ctx)
        return true
    }

    /** 调整仓库优先级（delta = -1 上移 / +1 下移）；越界或地址不在列表中返回 false。 */
    fun movePluginRepo(ctx: Context, raw: String, delta: Int): Boolean {
        val ctx = ctx.applicationContext
        val normalized = RepoUrls.normalizeRepoUrl(raw) ?: return false
        val old = pluginRepos(ctx)
        val index = old.indexOf(normalized)
        if (index < 0) return false
        val target = index + delta
        if (delta == 0 || target !in old.indices) return false
        val next = old.toMutableList().apply { add(target, removeAt(index)) }
        writeRepos(ctx, next)
        resetCatalog(ctx)
        return true
    }

    private fun resetCatalog(ctx: Context) {
        runCatching { catalogFile(ctx).delete() }
        runCatching { reposCacheDir(ctx).deleteRecursively() }
        state = state.copy(
            catalog = emptyList(),
            repos = pluginRepos(ctx),
            failedRepos = emptyList(),
            refreshing = false,
            installingId = null,
            catalogError = null,
            actionMessage = null,
            actionError = null,
            lastUpdatedAt = 0L,
        )
    }

    private fun activeFetcher(ctx: Context, repo: String): PluginRepoFetcher? {
        fetcherForRepo?.invoke(repo)?.let { return it }
        fetcher?.let { return it }
        if (isRobolectricRuntime()) return null
        return HttpPluginRepoFetcher(RepoUrls.mirrors(repo))
    }

    private fun readCachedCatalog(ctx: Context, repo: String): Pair<List<PluginRepoItem>, Long>? {
        val sp = prefs(ctx)
        val hashed = repoCatalogFile(ctx, repo)
        val file = when {
            sp.getString(repoCacheKey(repo), null) == repo && hashed.isFile -> hashed
            sp.getString(K_CATALOG_REPO, null) == repo && catalogFile(ctx).isFile -> catalogFile(ctx)
            else -> return null
        }
        return runCatching {
            parsePluginCatalog(file.readText(Charsets.UTF_8), repo) to file.lastModified()
        }.getOrNull()
    }

    private fun loadCached(ctx: Context, repos: List<String>): Pair<List<PluginRepoItem>, Long> {
        val perRepo = ArrayList<Pair<String, List<PluginRepoItem>>>()
        var newest = 0L
        for (repo in repos) {
            val hit = readCachedCatalog(ctx, repo) ?: continue
            if (hit.first.isNotEmpty()) {
                perRepo += repo to hit.first
                if (hit.second > newest) newest = hit.second
            }
        }
        return mergePluginCatalogs(perRepo) to newest
    }

    /** 拉取全部仓库目录：优先展示各仓库本地缓存；过期或强制刷新时联网，单个仓库失败不影响其它仓库。 */
    suspend fun refresh(context: Context, force: Boolean = false) {
        val ctx = context.applicationContext
        val repos = pluginRepos(ctx)
        if (state.repos != repos) state = state.copy(repos = repos)
        if (state.catalog.isEmpty()) {
            val cached = withContext(Dispatchers.IO) { loadCached(ctx, repos) }
            if (cached.first.isNotEmpty() && state.catalog.isEmpty()) {
                state = state.copy(catalog = cached.first, lastUpdatedAt = cached.second, catalogError = null)
            }
        }
        val now = System.currentTimeMillis()
        val freshEnough = state.catalog.isNotEmpty() && state.failedRepos.isEmpty() && state.repos == repos &&
            now - state.lastUpdatedAt in 0 until CATALOG_TTL_MS
        if (!force && freshEnough && withContext(Dispatchers.IO) { repos.all { readCachedCatalog(ctx, it) != null } }) return
        if (state.refreshing) return
        val fetchers = repos.associateWith { activeFetcher(ctx, it) }
        if (fetchers.values.all { it == null }) return
        state = state.copy(repos = repos, refreshing = true, catalogError = null)
        val results = withContext(Dispatchers.IO) {
            coroutineScope {
                repos.map { repo ->
                    async {
                        val active = fetchers[repo]
                            ?: return@async PluginRepoFetchResult(repo, null, null, IOException("无法连接插件仓库"))
                        try {
                            val bytes = active.fetch(CATALOG_PATH, MAX_CATALOG_BYTES)
                            val items = parsePluginCatalog(bytes.toString(Charsets.UTF_8), repo)
                            PluginRepoFetchResult(repo, bytes, items, null)
                        } catch (t: Throwable) {
                            PluginRepoFetchResult(repo, null, null, t)
                        }
                    }
                }.awaitAll()
            }
        }
        if (pluginRepos(ctx) != repos) {
            state = state.copy(refreshing = false)
            return
        }
        val fetchedAt = System.currentTimeMillis()
        val perRepo = ArrayList<Pair<String, List<PluginRepoItem>>>()
        val failed = ArrayList<String>()
        var anySuccess = false
        for (r in results) {
            val items = r.items
            if (items != null && items.isNotEmpty()) {
                anySuccess = true
                perRepo += r.repo to items
            } else {
                failed += r.repo
                // 该仓库本次不可用：回退它自己的旧缓存；没有缓存则保留已在展示的旧目录，不拖累其它仓库。
                val cached = withContext(Dispatchers.IO) { readCachedCatalog(ctx, r.repo) }
                val fallback = cached?.first?.takeIf { it.isNotEmpty() } ?: state.catalog.filter {
                    it.repoUrl == r.repo || (it.repoUrl.isBlank() && r.repo == repos.first())
                }
                if (fallback.isNotEmpty()) perRepo += r.repo to fallback
            }
        }
        val merged = mergePluginCatalogs(perRepo)
        val successes = results.filter { it.bytes != null && !it.items.isNullOrEmpty() }
        if (successes.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                for (r in successes) {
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
        state = state.copy(
            repos = repos,
            catalog = merged,
            refreshing = false,
            failedRepos = failed,
            lastUpdatedAt = if (anySuccess) fetchedAt else state.lastUpdatedAt,
            catalogError = if (merged.isEmpty()) "无法连接插件仓库" else null,
        )
    }

    /** 下载并安装目录项（从条目所属仓库取包）；已安装且目录版本更高时作为更新重新安装。 */
    suspend fun install(context: Context, item: PluginRepoItem): Boolean {
        val ctx = context.applicationContext
        val updating = pluginUpdateAvailable(item, state)
        if (state.installingId != null || (item.id in state.installedIds && !updating)) return false
        val repo = item.repoUrl.ifBlank { pluginRepo(ctx) }
        val active = activeFetcher(ctx, repo) ?: return false
        state = state.copy(installingId = item.id, actionMessage = null, actionError = null)
        val tmp = tempZipFile(ctx, item.id)
        try {
            val limit = if (item.size in 1..MAX_ZIP_BYTES) (item.size + 4096L).coerceAtMost(MAX_ZIP_BYTES) else MAX_ZIP_BYTES
            val bytes = active.fetch(item.download, limit)
            if (bytes.isEmpty()) throw IOException("插件包校验失败")
            if (item.size > 0L && bytes.size.toLong() != item.size) throw IOException("插件包校验失败")
            if (item.sha256.isNotBlank() && !sha256Hex(bytes).equals(item.sha256, ignoreCase = true)) {
                throw IOException("插件包校验失败")
            }
            withContext(Dispatchers.IO) {
                tmp.parentFile?.mkdirs()
                tmp.writeBytes(bytes)
            }
            val result = installer.install(ctx, tmp)
            result.getOrThrow()
            val installedName = result.getOrNull().orEmpty().ifBlank { item.name }
            // 安装完成后若仓库已切换，仍标记已安装但不再污染新仓库目录。
            val version = normalizePluginVersion(item.version).ifBlank { item.version }
            state = state.copy(
                installingId = null,
                installedIds = state.installedIds + item.id,
                installedVersions = state.installedVersions + (item.id to version),
                actionMessage = if (updating) "已更新：$installedName" else "已安装：$installedName",
                actionError = null,
                revision = state.revision + 1,
            )
            return true
        } catch (t: Throwable) {
            val msg = t.message.orEmpty()
            val reason = if (msg.contains("校验")) msg else "安装失败：${msg.ifBlank { "未知错误" }}"
            state = state.copy(installingId = null, actionError = reason)
            return false
        } finally {
            withContext(Dispatchers.IO) { runCatching { tmp.delete() } }
        }
    }

    /** 界面从宿主插件列表回填已安装状态（只知道 id、没有版本时保留已有版本信息）。 */
    fun syncInstalled(ids: Set<String>) {
        val versions = state.installedVersions.filterKeys { it in ids }
        if (state.installedIds == ids && state.installedVersions == versions) return
        state = state.copy(installedIds = ids, installedVersions = versions)
    }

    /** 从宿主插件列表回填已安装插件与版本（id→version），目录版本更高时界面给出「可更新」。 */
    fun syncInstalled(versions: Map<String, String>) {
        val normalized = buildMap {
            for ((id, raw) in versions) {
                val version = normalizePluginVersion(raw)
                if (version.isNotEmpty()) put(id, version)
            }
        }
        val ids = versions.keys
        if (state.installedIds == ids && state.installedVersions == normalized) return
        state = state.copy(installedIds = ids, installedVersions = normalized)
    }

    internal fun seedForTest(
        context: Context,
        catalog: List<PluginRepoItem> = emptyList(),
        installedIds: Set<String> = emptySet(),
        installedVersions: Map<String, String> = emptyMap(),
        failedRepos: List<String> = emptyList(),
    ) {
        resetForTest(context)
        val ctx = context.applicationContext
        state = PluginRepoState(
            catalog = catalog,
            repos = pluginRepos(ctx),
            failedRepos = failedRepos,
            installedIds = installedIds,
            installedVersions = installedVersions,
            lastUpdatedAt = System.currentTimeMillis(),
        )
    }

    internal fun resetForTest(context: Context) {
        val ctx = context.applicationContext
        state = PluginRepoState()
        fetcher = null
        fetcherForRepo = null
        installer = HostPluginPackageInstaller
        runCatching { prefs(ctx).edit().clear().apply() }
        runCatching { repoRoot(ctx).deleteRecursively() }
    }
}
