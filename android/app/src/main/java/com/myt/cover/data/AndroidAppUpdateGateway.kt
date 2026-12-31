package com.myt.cover.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.myt.cover.BuildConfig
import com.myt.cover.feature.update.AppUpdateGateway
import com.myt.cover.feature.update.AppUpdateRules
import com.myt.cover.feature.update.ReleaseAsset
import com.myt.cover.feature.update.ReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.util.Locale

/**
 * Android 端应用更新网关：GitHub Release API 检查、APK 断点续传下载、签名/版本校验与系统安装器拉起。
 * 安装包只写入应用私有目录 `filesDir/updates/`，通过现有 FileProvider（authority `${packageName}.files`）授权给系统安装器。
 */
class AndroidAppUpdateGateway(private val context: Context) : AppUpdateGateway {
    @Volatile
    private var activeConnection: HttpURLConnection? = null

    override suspend fun fetchLatestRelease(): ReleaseInfo = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = NetRoute.open(AppUpdateRules.API_LATEST, NetKind.API).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "MyTranscript-Android/${BuildConfig.VERSION_NAME} (GitHub release updater)")
            }
            val code = conn.responseCode
            when {
                code == 404 -> throw IOException("尚未发布可用版本")
                code == 403 || code == 429 -> throw IOException("GitHub 请求受限（HTTP $code）")
                code !in 200..299 -> throw IOException("检查更新失败（HTTP $code）")
            }
            val body = BoundedHttp.readText(conn, AppUpdateRules.MAX_RELEASE_JSON_BYTES)
            AppUpdateRules.parseRelease(body) ?: throw IOException("更新信息无效")
        } catch (e: IOException) {
            throw IOException(friendlyNetworkError(e), e)
        } finally {
            conn?.disconnect()
        }
    }

    override suspend fun downloadApk(
        asset: ReleaseAsset,
        versionLabel: String,
        onProgress: (Long, Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        if (!AppUpdateRules.isAllowedDownloadUrl(asset.downloadUrl)) throw IOException("下载地址无效")
        val abi = AppUpdateRules.assetAbi(asset.name) ?: throw IOException("安装包名称无效")
        val dir = File(context.filesDir, DIR_NAME)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("无法创建更新目录")
        val target = File(dir, AppUpdateRules.fileNameFor(versionLabel, abi))
        val part = File(dir, target.name + ".part")
        var existing = if (part.isFile) part.length() else 0L
        if (existing > AppUpdateRules.MAX_APK_BYTES) {
            runCatching { part.delete() }
            existing = 0L
        }
        var conn: HttpURLConnection? = null
        try {
            fun openConnection(rangeStart: Long): HttpURLConnection =
                NetRoute.open(asset.downloadUrl, NetKind.API).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 40_000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "application/octet-stream")
                    setRequestProperty("User-Agent", "MyTranscript-Android/${BuildConfig.VERSION_NAME} (GitHub release updater)")
                    if (rangeStart > 0L) setRequestProperty("Range", "bytes=$rangeStart-")
                }

            conn = openConnection(existing)
            var code = conn.responseCode
            if (existing > 0L && code == 416) {
                conn.disconnect()
                runCatching { part.delete() }
                existing = 0L
                conn = openConnection(0L)
                code = conn.responseCode
            }
            if (code !in 200..299) throw IOException("下载失败（HTTP $code）")
            val ranged = existing > 0L && code == 206
            if (existing > 0L && !ranged) existing = 0L
            val total = when {
                ranged -> AppUpdateRules.totalFromContentRange(conn.getHeaderField("Content-Range"))
                    ?: conn.contentLengthLong.takeIf { it > 0L }?.plus(existing) ?: asset.size
                else -> conn.contentLengthLong.takeIf { it > 0L } ?: asset.size
            }
            if (total > AppUpdateRules.MAX_APK_BYTES || existing > AppUpdateRules.MAX_APK_BYTES) {
                throw IOException("安装包超过大小上限")
            }
            activeConnection = conn
            var copied = existing
            var lastPct = -1
            var lastAt = 0L
            onProgress(copied, total)
            conn.inputStream.use { input ->
                FileOutputStream(part, ranged).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        if (copied + n > AppUpdateRules.MAX_APK_BYTES) throw IOException("安装包超过大小上限")
                        out.write(buf, 0, n)
                        copied += n
                        val nowMs = System.currentTimeMillis()
                        val pct = if (total > 0L) ((copied.coerceAtMost(total) * 100L) / total).toInt() else -1
                        if (pct != lastPct || nowMs - lastAt >= 200L) {
                            lastPct = pct
                            lastAt = nowMs
                            onProgress(copied, total)
                        }
                    }
                    out.fd.sync()
                }
            }
            currentCoroutineContext().ensureActive()
            if (copied <= 0L) throw IOException("下载内容为空")
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            // 只保留当前版本的安装包与残留分片，清理旧版本。
            dir.listFiles()?.forEach { f ->
                if (f.name != target.name && f.name != part.name &&
                    (f.name.endsWith(".apk") || f.name.endsWith(".apk.part"))
                ) {
                    runCatching { f.delete() }
                }
            }
            target
        } catch (e: IOException) {
            throw IOException(friendlyDownloadError(e), e)
        } finally {
            if (activeConnection === conn) activeConnection = null
            conn?.disconnect()
        }
    }

    override fun findDownloadedApk(assetName: String, versionLabel: String): File? {
        val abi = AppUpdateRules.assetAbi(assetName) ?: return null
        val file = File(File(context.filesDir, DIR_NAME), AppUpdateRules.fileNameFor(versionLabel, abi))
        return file.takeIf { it.isFile && it.length() in 1..AppUpdateRules.MAX_APK_BYTES }
    }

    override suspend fun verifyDownloadedApk(file: File): Boolean = withContext(Dispatchers.IO) {
        if (!file.isFile || file.length() <= 0L || file.length() > AppUpdateRules.MAX_APK_BYTES) {
            return@withContext false
        }
        try {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val archive = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return@withContext false
            if (archive.packageName != context.packageName) return@withContext false
            @Suppress("DEPRECATION")
            val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archive.longVersionCode
            } else {
                archive.versionCode.toLong()
            }
            if (archiveCode <= BuildConfig.VERSION_CODE.toLong()) return@withContext false
            val archiveCerts = signerDigests(archive)
            val installedCerts = signerDigests(pm.getPackageInfo(context.packageName, flags))
            archiveCerts.isNotEmpty() && archiveCerts == installedCerts
        } catch (t: Throwable) {
            false
        }
    }

    private fun signerDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo
            signing?.apkContentsSigners ?: signing?.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        return signatures?.map { sha256Hex(it.toByteArray()) }?.toSet().orEmpty()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { String.format(Locale.US, "%02x", it) }

    override fun abortDownload() {
        runCatching { activeConnection?.disconnect() }
        activeConnection = null
    }

    override fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    override fun openInstallPermissionSettings() {
        val appUri = Uri.parse("package:${context.packageName}")
        val direct = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, appUri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(direct) }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    override fun launchInstaller(file: File): Boolean {
        if (!file.isFile) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun friendlyNetworkError(e: IOException): String {
        val msg = e.message?.trim().orEmpty()
        if (msg.any { it.code > 127 }) return msg
        return when (e) {
            is java.net.UnknownHostException, is java.net.ConnectException -> "网络不可用或无法连接 GitHub"
            is java.net.SocketTimeoutException -> "连接超时"
            is javax.net.ssl.SSLException -> "HTTPS 连接失败"
            else -> "网络错误"
        }
    }

    private fun friendlyDownloadError(e: IOException): String {
        val msg = e.message?.trim().orEmpty()
        if (msg.any { it.code > 127 }) return msg
        return when (e) {
            is java.net.UnknownHostException, is java.net.ConnectException -> "网络不可用或无法连接 GitHub"
            is java.net.SocketTimeoutException -> "连接超时"
            else -> "网络错误"
        }
    }

    private companion object {
        const val DIR_NAME = "updates"
    }
}
