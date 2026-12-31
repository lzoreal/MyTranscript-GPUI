package com.myt.cover.plugin

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.myt.cover.data.BoundedHttp
import com.myt.cover.data.RepoUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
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
)

data class PluginRepoState(
    val catalog: List<PluginRepoItem> = emptyList(),
    val refreshing: Boolean = false,
    val installingId: String? = null,
    val catalogError: String? = null,
    val actionMessage: String? = null,
    val actionError: String? = null,
    val installedIds: Set<String> = emptySet(),
    /** 目录最近一次成功拉取/缓存的时间（毫秒）。 */
    val lastUpdatedAt: Long = 0L,
    /** 安装成功/卸载等会改变宿主插件列表的操作后自增，供界面重新拉取插件列表。 */
    val revision: Int = 0,
)

internal interface PluginRepoFetcher {
    suspend fun fetch(path: String, maxBytes: Long): ByteArray
}

internal class HttpPluginRepoFetcher(
    private val mirrors: List<String>,
) : PluginRepoFetcher {
    override suspend fun fetch(path: String, maxBytes: Long): ByteArray = withContext(Dispatchers.IO) {
        var last: Throwable? = null
        for (base in mirrors) {
            val url = base.trimEnd('/') + "/" + path.trimStart('/')
            try {
                return@withContext get(url, maxBytes)
            } catch (t: Throwable) {
                last = t
            }
        }
        throw last ?: IOException("无法连接插件仓库")
    }

    private fun get(rawUrl: String, maxBytes: Long): ByteArray {
        val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MyTranscript-Android")
            setRequestProperty("Accept", "*/*")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return BoundedHttp.readBytes(conn, maxBytes)
        } finally {
            runCatching { conn.disconnect() }
        }
    }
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
internal fun parsePluginCatalog(text: String): List<PluginRepoItem> {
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
        )
    }
    return out
}

private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private fun isRobolectricRuntime(): Boolean =
    Build.FINGERPRINT?.contains("robolectric", ignoreCase = true) == true ||
        Build.PRODUCT?.contains("robolectric", ignoreCase = true) == true

/**
 * 插件仓库状态与本地缓存：默认 GitHub 仓库可在设置页修改；目录缓存 6 小时，
 * 点击安装后再下载插件包，校验大小与 SHA-256 后交给宿主插件管理器安装。
 */
object PluginRepoStore {
    private const val PREFS = "myt_plugin_repo"
    private const val K_REPO = "plugin_repo_url"
    private const val K_CATALOG_REPO = "catalog_repo"
    private const val CATALOG_PATH = "catalog.json"
    private const val MAX_CATALOG_BYTES = 2L * 1024 * 1024
    private const val MAX_ZIP_BYTES = 16L * 1024 * 1024
    private const val CATALOG_TTL_MS = 6 * 60 * 60 * 1000L

    var state by mutableStateOf(PluginRepoState())
        private set

    /** 测试可注入；为空时真机按当前仓库镜像创建 HttpPluginRepoFetcher。 */
    internal var fetcher: PluginRepoFetcher? = null
    internal var installer: PluginPackageInstaller = HostPluginPackageInstaller

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun repoRoot(ctx: Context): File = File(ctx.applicationContext.filesDir, "plugin-repo")
    private fun catalogFile(ctx: Context): File = File(repoRoot(ctx), CATALOG_PATH)
    private fun tempZipFile(ctx: Context, id: String): File = File(repoRoot(ctx), "install-$id.zip")

    fun pluginRepo(ctx: Context): String {
        val stored = prefs(ctx).getString(K_REPO, null)
        return stored?.let { RepoUrls.normalizeRepoUrl(it) } ?: RepoUrls.DEFAULT_PLUGIN_REPO
    }

    /** 保存仓库地址：空输入还原默认仓库；非法地址返回 false 且不改动已存配置。 */
    fun savePluginRepo(ctx: Context, raw: String): Boolean {
        val ctx = ctx.applicationContext
        val normalized = RepoUrls.normalizeInput(raw, RepoUrls.DEFAULT_PLUGIN_REPO) ?: return false
        val old = pluginRepo(ctx)
        prefs(ctx).edit().putString(K_REPO, normalized).apply()
        if (normalized != old) resetCatalog(ctx)
        return true
    }

    private fun resetCatalog(ctx: Context) {
        runCatching { catalogFile(ctx).delete() }
        state = state.copy(
            catalog = emptyList(),
            refreshing = false,
            installingId = null,
            catalogError = null,
            actionMessage = null,
            actionError = null,
        )
    }

    private fun activeFetcher(ctx: Context): PluginRepoFetcher? {
        fetcher?.let { return it }
        if (isRobolectricRuntime()) return null
        return HttpPluginRepoFetcher(RepoUrls.mirrors(pluginRepo(ctx)))
    }

    /** 拉取插件目录：优先展示匹配当前仓库的磁盘缓存；过期或强制刷新时联网。 */
    suspend fun refresh(context: Context, force: Boolean = false) {
        val ctx = context.applicationContext
        val repo = pluginRepo(ctx)
        val sp = prefs(ctx)
        if (state.catalog.isEmpty()) {
            val cached = withContext(Dispatchers.IO) {
                if (sp.getString(K_CATALOG_REPO, null) != repo) return@withContext null
                val f = catalogFile(ctx)
                if (!f.isFile) null else runCatching {
                    parsePluginCatalog(f.readText(Charsets.UTF_8)) to f.lastModified()
                }.getOrNull()
            }
            if (cached != null && state.catalog.isEmpty()) {
                state = state.copy(catalog = cached.first, lastUpdatedAt = cached.second, catalogError = null)
            }
        }
        val now = System.currentTimeMillis()
        if (!force && state.catalog.isNotEmpty() && now - state.lastUpdatedAt in 0 until CATALOG_TTL_MS) return
        if (state.refreshing) return
        val active = activeFetcher(ctx) ?: return
        state = state.copy(refreshing = true, catalogError = null)
        try {
            val bytes = active.fetch(CATALOG_PATH, MAX_CATALOG_BYTES)
            val items = parsePluginCatalog(bytes.toString(Charsets.UTF_8))
            if (items.isEmpty()) throw IOException("目录为空")
            if (pluginRepo(ctx) != repo) {
                state = state.copy(refreshing = false)
                return
            }
            withContext(Dispatchers.IO) {
                runCatching {
                    val f = catalogFile(ctx)
                    f.parentFile?.mkdirs()
                    f.writeBytes(bytes)
                    sp.edit().putString(K_CATALOG_REPO, repo).apply()
                }
            }
            state = state.copy(
                catalog = items,
                refreshing = false,
                lastUpdatedAt = System.currentTimeMillis(),
                catalogError = null,
            )
        } catch (t: Throwable) {
            state = state.copy(
                refreshing = false,
                catalogError = if (state.catalog.isEmpty()) "无法连接插件仓库" else null,
            )
        }
    }

    /** 下载并安装目录项；成功后刷新宿主列表并返回 true。 */
    suspend fun install(context: Context, item: PluginRepoItem): Boolean {
        val ctx = context.applicationContext
        if (state.installingId != null || item.id in state.installedIds) return false
        val repo = pluginRepo(ctx)
        val active = activeFetcher(ctx) ?: return false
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
            state = state.copy(
                installingId = null,
                installedIds = state.installedIds + item.id,
                actionMessage = "已安装：$installedName",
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

    /** 界面从宿主插件列表回填已安装状态，避免重复安装同一插件。 */
    fun syncInstalled(ids: Set<String>) {
        if (state.installedIds == ids) return
        state = state.copy(installedIds = ids)
    }

    internal fun seedForTest(
        context: Context,
        catalog: List<PluginRepoItem> = emptyList(),
        installedIds: Set<String> = emptySet(),
    ) {
        resetForTest(context)
        state = PluginRepoState(catalog = catalog, installedIds = installedIds, lastUpdatedAt = System.currentTimeMillis())
    }

    internal fun resetForTest(context: Context) {
        val ctx = context.applicationContext
        state = PluginRepoState()
        fetcher = null
        installer = HostPluginPackageInstaller
        runCatching { prefs(ctx).edit().clear().apply() }
        runCatching { repoRoot(ctx).deleteRecursively() }
    }
}
