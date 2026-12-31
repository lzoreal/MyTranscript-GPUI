package com.myt.cover.feature.update

import java.io.File

/** Semantic version parsed from app versionName / release tag (numeric major.minor.patch). */
data class SemVer(val major: Int, val minor: Int, val patch: Int) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int =
        compareValuesBy(this, other, SemVer::major, SemVer::minor, SemVer::patch)

    override fun toString(): String = "$major.$minor.$patch"
}

/** One downloadable GitHub release asset. */
data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val size: Long,
)

/** Parsed GitHub release metadata used by the updater. */
data class ReleaseInfo(
    val tag: String,
    val version: SemVer,
    val versionLabel: String,
    val title: String,
    val notes: String,
    val publishedAt: String,
    val htmlUrl: String,
    val assets: List<ReleaseAsset>,
)

enum class AppUpdatePhase { Idle, Checking, UpToDate, Available, Downloading, ReadyToInstall, Failed }

data class AppUpdateUiState(
    val phase: AppUpdatePhase = AppUpdatePhase.Idle,
    val release: ReleaseInfo? = null,
    val asset: ReleaseAsset? = null,
    val downloadedBytes: Long = 0L,
    val apkPath: String = "",
    val error: String = "",
    val lastCheckedAt: Long = 0L,
    val autoCheck: Boolean = true,
) {
    val latestVersion: String get() = release?.versionLabel.orEmpty()
    val notes: String get() = release?.notes.orEmpty()
    val assetSizeBytes: Long get() = asset?.size?.takeIf { it > 0L } ?: 0L
    val progress: Float
        get() {
            val total = assetSizeBytes
            return if (total > 0L) (downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
        }

    /** 检查成功但下载/校验失败：保留 release/asset 供重试下载。 */
    val isDownloadFailure: Boolean get() = phase == AppUpdatePhase.Failed && release != null && asset != null
}

interface AppUpdatePrefs {
    var autoCheck: Boolean
    var lastCheckAt: Long
    var notifiedVersion: String
    var pendingVersion: String
    var pendingNotes: String
    var pendingFile: String
}

interface AppUpdateGateway {
    suspend fun fetchLatestRelease(): ReleaseInfo

    /** Downloads the APK to app-private storage; resumes an existing .part when possible. */
    suspend fun downloadApk(asset: ReleaseAsset, versionLabel: String, onProgress: (Long, Long) -> Unit): File

    /** Returns an already downloaded APK for this version/ABI if present. */
    fun findDownloadedApk(assetName: String, versionLabel: String): File?

    /** Verifies archive package name, versionCode (> installed) and signing certificate (same as installed app). */
    suspend fun verifyDownloadedApk(file: File): Boolean

    fun abortDownload()
    fun canInstallPackages(): Boolean
    fun openInstallPermissionSettings()
    fun launchInstaller(file: File): Boolean
}
