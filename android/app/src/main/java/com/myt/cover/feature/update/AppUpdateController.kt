package com.myt.cover.feature.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/**
 * 应用自动更新控制器（GitHub Releases）。
 *
 * 流程：24h 节流自动检查 / 手动检查 → 按设备 ABI 选 APK → 断点续传下载 → 校验签名与版本 →
 * 拉起系统安装器（无「安装未知应用」权限时先跳系统授权页，返回前台后自动继续）。
 * 状态通过 [onChange] 镜像到 Compose 可观察状态；网络与文件操作全在 [AppUpdateGateway] 内切 IO。
 */
class AppUpdateController(
    private val scope: CoroutineScope,
    private val gateway: AppUpdateGateway,
    private val prefs: AppUpdatePrefs,
    private val currentVersionName: String,
    private val supportedAbis: List<String>,
    private val toast: (String) -> Unit,
    private val onChange: (AppUpdateUiState) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    initial: AppUpdateUiState = AppUpdateUiState(autoCheck = prefs.autoCheck),
) {
    var state: AppUpdateUiState = initial
        private set

    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var pendingInstallAfterPermission = false
    private var started = false

    private fun emit(next: AppUpdateUiState) {
        state = next
        onChange(next)
    }

    /** 启动时：恢复已下载待安装的安装包；若距上次检查超过 24h 则静默检查一次。 */
    fun onStart() {
        if (!started) {
            started = true
            restorePending()
        }
        maybeAutoCheck()
    }

    /** 回到前台：从「安装未知应用」授权页回来时自动继续安装；顺带做 24h 节流的自动检查。 */
    fun onAppForeground() {
        if (pendingInstallAfterPermission) {
            if (state.phase == AppUpdatePhase.ReadyToInstall && gateway.canInstallPackages()) {
                pendingInstallAfterPermission = false
                val file = File(state.apkPath)
                if (file.isFile) {
                    if (!gateway.launchInstaller(file)) toast("无法启动系统安装器")
                } else {
                    expireInstall("安装包已失效，请重新检查更新")
                }
            } else if (state.phase != AppUpdatePhase.ReadyToInstall) {
                pendingInstallAfterPermission = false
            }
        }
        if (state.phase == AppUpdatePhase.Idle ||
            state.phase == AppUpdatePhase.UpToDate ||
            (state.phase == AppUpdatePhase.Failed && !state.isDownloadFailure)
        ) {
            maybeAutoCheck()
        }
    }

    private fun maybeAutoCheck() {
        if (!prefs.autoCheck) return
        val phase = state.phase
        if (phase == AppUpdatePhase.Checking || phase == AppUpdatePhase.Downloading ||
            phase == AppUpdatePhase.ReadyToInstall || phase == AppUpdatePhase.Available
        ) return
        val last = maxOf(prefs.lastCheckAt, state.lastCheckedAt)
        // 首次安装（从未检查过）立即查一次；之后严格按 24h 节流，重启进程也沿用持久化的上次检查时间。
        if (last <= 0L || now() - last >= AppUpdateRules.AUTO_CHECK_INTERVAL_MS) {
            check(manual = false)
        }
    }

    fun setAutoCheck(on: Boolean) {
        if (prefs.autoCheck == on && state.autoCheck == on) return
        prefs.autoCheck = on
        emit(state.copy(autoCheck = on))
        if (on) maybeAutoCheck()
    }

    /** 恢复上次进程已下载并校验过的安装包（应用重启后仍可直接安装）。 */
    private fun restorePending() {
        val versionText = prefs.pendingVersion
        val path = prefs.pendingFile
        val file = if (path.isNotBlank()) File(path) else null
        val pendingVer = AppUpdateRules.parseSemVer(versionText)
        val current = AppUpdateRules.installedVersion(currentVersionName)
        if (pendingVer != null && current != null && AppUpdateRules.isNewer(pendingVer, current) &&
            file != null && file.isFile && file.length() > 0L
        ) {
            scope.launch {
                val ok = runCatching { gateway.verifyDownloadedApk(file) }.getOrDefault(false)
                if (ok) {
                    val release = ReleaseInfo(
                        tag = "v$versionText",
                        version = pendingVer,
                        versionLabel = pendingVer.toString(),
                        title = "MyTranscript ${pendingVer}",
                        notes = prefs.pendingNotes,
                        publishedAt = "",
                        htmlUrl = "",
                        assets = emptyList(),
                    )
                    emit(
                        state.copy(
                            phase = AppUpdatePhase.ReadyToInstall,
                            release = release,
                            asset = null,
                            downloadedBytes = file.length(),
                            apkPath = file.absolutePath,
                            error = "",
                            autoCheck = prefs.autoCheck,
                        )
                    )
                } else {
                    clearPendingPrefs()
                    runCatching { file.delete() }
                }
            }
        } else if (versionText.isNotBlank() || path.isNotBlank()) {
            clearPendingPrefs()
            runCatching { file?.delete() }
        }
    }

    fun check(manual: Boolean) {
        if (state.phase == AppUpdatePhase.Checking || state.phase == AppUpdatePhase.Downloading) return
        val before = state
        emit(state.copy(phase = AppUpdatePhase.Checking, error = "", autoCheck = prefs.autoCheck))
        checkJob?.cancel()
        checkJob = scope.launch {
            val result = runCatching { gateway.fetchLatestRelease() }
            val release = result.getOrNull()
            if (release == null) {
                val err = result.exceptionOrNull()
                if (err is CancellationException) return@launch
                val message = errorText(err)
                // 一次检查失败不能抹掉已就绪的下载或已发现的新版本。
                when {
                    before.phase == AppUpdatePhase.ReadyToInstall && File(before.apkPath).isFile ->
                        emit(before.copy(phase = AppUpdatePhase.ReadyToInstall, error = "", autoCheck = prefs.autoCheck))
                    before.phase == AppUpdatePhase.Available ->
                        emit(before.copy(phase = AppUpdatePhase.Available, error = "", autoCheck = prefs.autoCheck, lastCheckedAt = prefs.lastCheckAt))
                    else -> emit(
                        state.copy(
                            phase = AppUpdatePhase.Failed,
                            release = null,
                            asset = null,
                            downloadedBytes = 0L,
                            apkPath = "",
                            error = message,
                            lastCheckedAt = prefs.lastCheckAt,
                            autoCheck = prefs.autoCheck,
                        )
                    )
                }
                if (manual) toast("检查更新失败：$message")
                return@launch
            }
            handleRelease(release, manual, before)
        }
    }

    private suspend fun handleRelease(release: ReleaseInfo, manual: Boolean, before: AppUpdateUiState) {
        val current = AppUpdateRules.installedVersion(currentVersionName)
        val timestamp = now()
        prefs.lastCheckAt = timestamp
        if (current == null) {
            emit(
                state.copy(
                    phase = AppUpdatePhase.Failed,
                    release = null,
                    asset = null,
                    error = "当前版本信息无效",
                    lastCheckedAt = timestamp,
                    autoCheck = prefs.autoCheck,
                )
            )
            if (manual) toast("检查更新失败：当前版本信息无效")
            return
        }
        if (!AppUpdateRules.isNewer(release.version, current)) {
            val pendingVer = AppUpdateRules.parseSemVer(prefs.pendingVersion)
            if (pendingVer == null || !AppUpdateRules.isNewer(pendingVer, current)) {
                clearPendingPrefs()
                File(state.apkPath).takeIf { it.isFile }?.let { runCatching { it.delete() } }
            }
            emit(
                state.copy(
                    phase = AppUpdatePhase.UpToDate,
                    release = release,
                    asset = null,
                    downloadedBytes = 0L,
                    apkPath = "",
                    error = "",
                    lastCheckedAt = timestamp,
                    autoCheck = prefs.autoCheck,
                )
            )
            if (manual) toast("已是最新版本")
            return
        }
        val asset = AppUpdateRules.pickAsset(release.assets, supportedAbis)
        if (asset == null) {
            emit(
                state.copy(
                    phase = AppUpdatePhase.Failed,
                    release = release,
                    asset = null,
                    downloadedBytes = 0L,
                    apkPath = "",
                    error = "未找到适配当前设备的安装包",
                    lastCheckedAt = timestamp,
                    autoCheck = prefs.autoCheck,
                )
            )
            if (manual) toast("未找到适配当前设备的安装包")
            return
        }
        val existing = gateway.findDownloadedApk(asset.name, release.versionLabel)
        val existingValid = existing != null && existing.isFile && existing.length() > 0L &&
            runCatching { gateway.verifyDownloadedApk(existing) }.getOrDefault(false)
        if (existing != null && existingValid) {
            savePending(release, existing)
            emit(
                state.copy(
                    phase = AppUpdatePhase.ReadyToInstall,
                    release = release,
                    asset = asset,
                    downloadedBytes = existing.length(),
                    apkPath = existing.absolutePath,
                    error = "",
                    lastCheckedAt = timestamp,
                    autoCheck = prefs.autoCheck,
                )
            )
            if (manual) toast("新版本 ${release.versionLabel} 已下载")
            return
        }
        // 旧的待安装包属于别的版本或已损坏：清掉，落到「可下载」。
        if (before.apkPath.isNotBlank() && before.apkPath != existing?.absolutePath) {
            File(before.apkPath).takeIf { it.isFile }?.let { runCatching { it.delete() } }
        }
        if (existing != null && existing.isFile) runCatching { existing.delete() }
        clearPendingPrefs()
        // 自动检查每个版本只提示一次；手动检查总是给出结果反馈。
        val alreadyNotified = prefs.notifiedVersion == release.versionLabel
        prefs.notifiedVersion = release.versionLabel
        emit(
            state.copy(
                phase = AppUpdatePhase.Available,
                release = release,
                asset = asset,
                downloadedBytes = 0L,
                apkPath = "",
                error = "",
                lastCheckedAt = timestamp,
                autoCheck = prefs.autoCheck,
            )
        )
        if (manual) {
            toast("发现新版本 ${release.versionLabel}")
        } else if (!alreadyNotified) {
            toast("发现新版本 ${release.versionLabel}，可在 设置 → 关于 更新")
        }
    }

    fun download() {
        val st = state
        val release = st.release ?: return
        val asset = st.asset ?: return
        if (st.phase == AppUpdatePhase.Downloading || st.phase == AppUpdatePhase.ReadyToInstall ||
            st.phase == AppUpdatePhase.Checking
        ) return
        if (st.phase != AppUpdatePhase.Available && !st.isDownloadFailure) return
        if (!AppUpdateRules.isAllowedDownloadUrl(asset.downloadUrl)) {
            emit(st.copy(phase = AppUpdatePhase.Failed, error = "下载地址无效"))
            toast("下载失败：下载地址无效")
            return
        }
        downloadJob?.cancel()
        emit(st.copy(phase = AppUpdatePhase.Downloading, downloadedBytes = 0L, error = ""))
        downloadJob = scope.launch {
            val result = runCatching {
                gateway.downloadApk(asset, release.versionLabel) { done, total ->
                    // 回调可能来自 IO 线程：投递回控制器作用域更新状态，保证 Compose 状态只在主线程写。
                    scope.launch { onDownloadProgress(release, asset, done, total) }
                }
            }
            val file = result.getOrNull()
            if (file == null) {
                val err = result.exceptionOrNull()
                if (err is CancellationException) return@launch
                val message = errorText(err)
                val cur = state
                if (cur.phase == AppUpdatePhase.Downloading && cur.release?.versionLabel == release.versionLabel) {
                    emit(cur.copy(phase = AppUpdatePhase.Failed, error = message))
                    toast("下载失败：$message")
                }
                return@launch
            }
            val cur = state
            if (cur.phase != AppUpdatePhase.Downloading || cur.release?.versionLabel != release.versionLabel) {
                return@launch
            }
            val valid = runCatching { gateway.verifyDownloadedApk(file) }.getOrDefault(false)
            if (!valid) {
                runCatching { file.delete() }
                emit(state.copy(phase = AppUpdatePhase.Failed, downloadedBytes = 0L, error = "安装包校验失败"))
                toast("安装包校验失败，请重新下载")
                return@launch
            }
            savePending(release, file)
            emit(
                state.copy(
                    phase = AppUpdatePhase.ReadyToInstall,
                    downloadedBytes = file.length(),
                    apkPath = file.absolutePath,
                    error = "",
                )
            )
            toast("新版本已下载，点击安装更新")
        }
    }

    private fun onDownloadProgress(release: ReleaseInfo, asset: ReleaseAsset, done: Long, total: Long) {
        val cur = state
        if (cur.phase != AppUpdatePhase.Downloading || cur.release?.versionLabel != release.versionLabel) return
        val clampedTotal = total.takeIf { it > 0L } ?: asset.size
        val nextAsset = if (clampedTotal > 0L && clampedTotal != asset.size) asset.copy(size = clampedTotal) else asset
        if (done == cur.downloadedBytes && nextAsset == cur.asset) return
        emit(cur.copy(asset = nextAsset, downloadedBytes = done))
    }

    fun cancelDownload() {
        if (state.phase != AppUpdatePhase.Downloading) return
        downloadJob?.cancel()
        downloadJob = null
        gateway.abortDownload()
        val st = state
        if (st.release != null && st.asset != null) {
            emit(st.copy(phase = AppUpdatePhase.Available, downloadedBytes = 0L, error = ""))
        }
    }

    fun install() {
        val st = state
        if (st.phase != AppUpdatePhase.ReadyToInstall) return
        val file = File(st.apkPath)
        if (!file.isFile || file.length() <= 0L) {
            expireInstall("安装包已失效，请重新检查更新")
            return
        }
        if (!gateway.canInstallPackages()) {
            pendingInstallAfterPermission = true
            gateway.openInstallPermissionSettings()
            toast("请允许「安装未知应用」后返回继续")
            return
        }
        pendingInstallAfterPermission = false
        if (!gateway.launchInstaller(file)) toast("无法启动系统安装器")
    }

    private fun expireInstall(message: String) {
        pendingInstallAfterPermission = false
        clearPendingPrefs()
        val st = state
        emit(
            AppUpdateUiState(
                phase = AppUpdatePhase.Failed,
                release = null,
                asset = null,
                downloadedBytes = 0L,
                apkPath = "",
                error = message,
                lastCheckedAt = st.lastCheckedAt,
                autoCheck = prefs.autoCheck,
            )
        )
        toast(message)
    }

    fun cancel() {
        checkJob?.cancel()
        downloadJob?.cancel()
        gateway.abortDownload()
    }

    private fun savePending(release: ReleaseInfo, file: File) {
        prefs.pendingVersion = release.versionLabel
        prefs.pendingNotes = release.notes
        prefs.pendingFile = file.absolutePath
    }

    private fun clearPendingPrefs() {
        prefs.pendingVersion = ""
        prefs.pendingNotes = ""
        prefs.pendingFile = ""
    }

    private fun errorText(t: Throwable?): String {
        val msg = t?.message?.trim().orEmpty()
        return msg.ifEmpty { t?.javaClass?.simpleName ?: "未知错误" }.take(120)
    }
}
