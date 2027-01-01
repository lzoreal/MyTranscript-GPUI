package com.myt.cover.feature.update

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.coroutines.CoroutineContext

class AppUpdateControllerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val armAsset = ReleaseAsset(
        name = "MyTranscript-0.2.0-arm64-v8a.apk",
        downloadUrl = "https://github.com/lzoreal/MyTranscript-GPUI/releases/download/v0.2.0/MyTranscript-0.2.0-arm64-v8a.apk",
        size = 1000L,
    )
    private val x86Asset = ReleaseAsset(
        name = "MyTranscript-0.2.0-x86_64.apk",
        downloadUrl = "https://github.com/lzoreal/MyTranscript-GPUI/releases/download/v0.2.0/MyTranscript-0.2.0-x86_64.apk",
        size = 1100L,
    )
    private val release020 = ReleaseInfo(
        tag = "v0.2.0",
        version = SemVer(0, 2, 0),
        versionLabel = "0.2.0",
        title = "MyTranscript 0.2.0",
        notes = "新增自动更新",
        publishedAt = "2026-12-31T00:00:00Z",
        htmlUrl = "https://github.com/lzoreal/MyTranscript-GPUI/releases/tag/v0.2.0",
        assets = listOf(armAsset, x86Asset),
    )

    private class FakeGateway : AppUpdateGateway {
        var release: ReleaseInfo? = null
        var fetchError: Throwable? = null
        var fetchCount = 0

        var downloadFile: File? = null
        var downloadError: Throwable? = null
        var progressSteps: List<Pair<Long, Long>> = emptyList()
        var downloads = 0
        var aborts = 0

        var verifyResult = true
        var verifyCount = 0
        var findResult: File? = null
        var canInstall = true
        var launchResult = true
        var openSettingsCount = 0
        val launched = mutableListOf<File>()

        override suspend fun fetchLatestRelease(): ReleaseInfo {
            fetchCount++
            fetchError?.let { throw it }
            return release ?: throw IOException("尚无发布版本")
        }

        override suspend fun downloadApk(
            asset: ReleaseAsset,
            versionLabel: String,
            onProgress: (Long, Long) -> Unit,
        ): File {
            downloads++
            progressSteps.forEach { (done, total) -> onProgress(done, total) }
            downloadError?.let { throw it }
            downloadFile?.let {
                it.parentFile?.mkdirs()
                if (!it.isFile || it.length() == 0L) it.writeBytes(ByteArray(32) { 7 })
                return it
            }
            val f = File.createTempFile("MyTranscript-$versionLabel-", ".apk")
            f.deleteOnExit()
            f.writeBytes(ByteArray(32) { 7 })
            return f
        }

        override fun findDownloadedApk(assetName: String, versionLabel: String): File? = findResult

        override suspend fun verifyDownloadedApk(file: File): Boolean {
            verifyCount++
            return verifyResult
        }

        override fun abortDownload() {
            aborts++
        }

        override fun canInstallPackages(): Boolean = canInstall

        override fun openInstallPermissionSettings() {
            openSettingsCount++
        }

        override fun launchInstaller(file: File): Boolean {
            launched += file
            return launchResult
        }
    }

    private class FakePrefs : AppUpdatePrefs {
        override var autoCheck: Boolean = true
        override var lastCheckAt: Long = 0L
        override var notifiedVersion: String = ""
        override var pendingVersion: String = ""
        override var pendingNotes: String = ""
        override var pendingFile: String = ""
    }

    private class QueueDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queue.addLast(block)
        }
        fun runAll() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
    }

    private class InlineDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    private class Harness(
        queued: Boolean = false,
        currentVersion: String = "0.1.0",
        abis: List<String> = listOf("arm64-v8a"),
        prefs: FakePrefs = FakePrefs(),
    ) {
        val gateway = FakeGateway()
        val scope = CoroutineScope(SupervisorJob() + if (queued) QueueDispatcher() else InlineDispatcher())
        val queue = QueueDispatcher()
        val toasts = mutableListOf<String>()
        val states = mutableListOf<AppUpdateUiState>()
        var now = 1_000_000_000L
        val prefs = prefs
        val controller = AppUpdateController(
            scope = scope,
            gateway = gateway,
            prefs = prefs,
            currentVersionName = currentVersion,
            supportedAbis = abis,
            toast = { toasts += it },
            onChange = { states += it },
            now = { now },
        )
        fun close() = scope.cancel()
    }

    @Test
    fun autoCheckOnStart_findsUpdatePicksAbiAndNotifiesOncePerVersion() {
        val h = Harness()
        h.gateway.release = release020
        h.controller.onStart()
        assertEquals(1, h.gateway.fetchCount)
        val st = h.controller.state
        assertEquals(AppUpdatePhase.Available, st.phase)
        assertEquals("0.2.0", st.latestVersion)
        assertEquals("新增自动更新", st.notes)
        assertEquals(armAsset, st.asset)
        assertEquals("0.2.0", h.prefs.notifiedVersion)
        assertEquals(h.now, h.prefs.lastCheckAt)
        assertEquals(listOf("发现新版本 0.2.0，可在 设置 → 关于 更新"), h.toasts)
        h.close()

        // 24h 内再次启动：不再请求
        val h2 = Harness(prefs = FakePrefs().apply { lastCheckAt = h.now })
        h2.gateway.release = release020
        h2.controller.onStart()
        assertEquals(0, h2.gateway.fetchCount)
        assertEquals(AppUpdatePhase.Idle, h2.controller.state.phase)
        h2.close()

        // 同一版本已提示过：再查不再 toast
        val h3 = Harness(prefs = FakePrefs().apply { notifiedVersion = "0.2.0" })
        h3.gateway.release = release020
        h3.controller.onStart()
        assertEquals(1, h3.gateway.fetchCount)
        assertTrue(h3.toasts.isEmpty())
        h3.close()
    }

    @Test
    fun autoCheckDisabled_neverRequestsAndCanBeToggled() {
        val prefs = FakePrefs().apply { autoCheck = false }
        val h = Harness(prefs = prefs)
        h.gateway.release = release020
        h.controller.onStart()
        assertEquals(0, h.gateway.fetchCount)
        assertFalse(h.controller.state.autoCheck)
        h.controller.setAutoCheck(true)
        assertTrue(prefs.autoCheck)
        assertTrue(h.controller.state.autoCheck)
        assertEquals(1, h.gateway.fetchCount)
        assertEquals(AppUpdatePhase.Available, h.controller.state.phase)
        h.controller.setAutoCheck(false)
        assertFalse(prefs.autoCheck)
        assertFalse(h.controller.state.autoCheck)
        h.close()
    }

    @Test
    fun manualCheck_upToDateAndNoAssetAndFailure() {
        val h = Harness()
        h.gateway.release = ReleaseInfo(
            tag = "v0.1.0", version = SemVer(0, 1, 0), versionLabel = "0.1.0",
            title = "t", notes = "", publishedAt = "", htmlUrl = "", assets = listOf(armAsset),
        )
        h.controller.check(manual = true)
        assertEquals(AppUpdatePhase.UpToDate, h.controller.state.phase)
        assertEquals(listOf("已是最新版本"), h.toasts)
        h.close()

        val hNoAbi = Harness(abis = listOf("armeabi-v7a"))
        hNoAbi.gateway.release = release020
        hNoAbi.controller.check(manual = true)
        assertEquals(AppUpdatePhase.Failed, hNoAbi.controller.state.phase)
        assertEquals("未找到适配当前设备的安装包", hNoAbi.controller.state.error)
        assertEquals(release020, hNoAbi.controller.state.release)
        assertNull(hNoAbi.controller.state.asset)
        assertFalse(hNoAbi.controller.state.isDownloadFailure)
        assertEquals(listOf("未找到适配当前设备的安装包"), hNoAbi.toasts)
        hNoAbi.close()

        val hFail = Harness()
        hFail.gateway.fetchError = IOException("网络不可用或无法连接 GitHub")
        hFail.controller.check(manual = true)
        assertEquals(AppUpdatePhase.Failed, hFail.controller.state.phase)
        assertEquals("网络不可用或无法连接 GitHub", hFail.controller.state.error)
        assertEquals(listOf("检查更新失败：网络不可用或无法连接 GitHub"), hFail.toasts)
        hFail.close()
    }

    @Test
    fun checkFailure_keepsAvailableOrReadyState() {
        val h = Harness()
        h.gateway.release = release020
        h.controller.check(manual = false)
        assertEquals(AppUpdatePhase.Available, h.controller.state.phase)
        h.gateway.fetchError = IOException("连接超时")
        h.controller.check(manual = true)
        // 已有可用版本时不因一次检查失败抹掉下载入口
        assertEquals(AppUpdatePhase.Available, h.controller.state.phase)
        assertEquals("0.2.0", h.controller.state.latestVersion)
        assertTrue(h.toasts.last().startsWith("检查更新失败："))

        // Ready 状态检查失败同样保留安装入口
        h.gateway.fetchError = null
        h.controller.download()
        assertEquals(AppUpdatePhase.ReadyToInstall, h.controller.state.phase)
        h.gateway.fetchError = IOException("连接超时")
        h.controller.check(manual = true)
        assertEquals(AppUpdatePhase.ReadyToInstall, h.controller.state.phase)
        assertEquals("0.2.0", h.controller.state.latestVersion)
        h.close()
    }

    @Test
    fun download_reportsProgressVerifiesAndPersistsPending() {
        val h = Harness()
        h.gateway.release = release020
        h.gateway.progressSteps = listOf(250L to 1000L, 600L to 1000L)
        h.controller.check(manual = true)
        assertEquals(AppUpdatePhase.Available, h.controller.state.phase)
        h.controller.download()
        val st = h.controller.state
        assertEquals(AppUpdatePhase.ReadyToInstall, st.phase)
        assertEquals(1, h.gateway.downloads)
        assertEquals(1, h.gateway.verifyCount)
        val downloading = h.states.filter { it.phase == AppUpdatePhase.Downloading }
        assertTrue(downloading.any { it.downloadedBytes == 250L && it.progress == 0.25f })
        assertTrue(st.apkPath.isNotEmpty())
        assertEquals("0.2.0", h.prefs.pendingVersion)
        assertEquals("新增自动更新", h.prefs.pendingNotes)
        assertEquals(st.apkPath, h.prefs.pendingFile)
        assertTrue(h.toasts.last().startsWith("新版本已下载"))
        h.close()
    }

    @Test
    fun download_failureKeepsRetryableStateAndSuccessOnRetry() {
        val h = Harness()
        h.gateway.release = release020
        h.controller.check(manual = false)
        h.gateway.downloadError = IOException("连接超时")
        h.controller.download()
        val failed = h.controller.state
        assertEquals(AppUpdatePhase.Failed, failed.phase)
        assertTrue(failed.isDownloadFailure)
        assertEquals("连接超时", failed.error)
        assertEquals("0.2.0", failed.latestVersion)
        assertEquals(armAsset, failed.asset)
        assertEquals("下载失败：连接超时", h.toasts.last())

        // 重试下载不重新检查，直接复用 release/asset
        h.gateway.downloadError = null
        val fetchesBefore = h.gateway.fetchCount
        h.controller.download()
        assertEquals(fetchesBefore, h.gateway.fetchCount)
        assertEquals(AppUpdatePhase.ReadyToInstall, h.controller.state.phase)
        h.close()
    }

    @Test
    fun download_verificationFailureDeletesFileAndClearsPending() {
        val h = Harness()
        h.gateway.release = release020
        val bad = File(tmp.root, "bad-update.apk")
        h.gateway.downloadFile = bad
        h.controller.check(manual = false)
        h.gateway.verifyResult = false
        h.controller.download()
        val st = h.controller.state
        assertEquals(AppUpdatePhase.Failed, st.phase)
        assertEquals("安装包校验失败", st.error)
        assertTrue(st.isDownloadFailure)
        assertEquals("", h.prefs.pendingVersion)
        assertEquals("", h.prefs.pendingFile)
        assertEquals("安装包校验失败，请重新下载", h.toasts.last())
        assertFalse(bad.exists())
        h.close()
    }

    @Test
    fun download_rejectsUntrustedAssetUrlWithoutNetwork() {
        val h = Harness()
        val evil = armAsset.copy(downloadUrl = "https://evil.example.com/MyTranscript-0.2.0-arm64-v8a.apk")
        h.gateway.release = release020.copy(assets = listOf(evil))
        h.controller.check(manual = false)
        // 不可信地址在 pickAsset 阶段就被过滤，落为「未找到适配包」
        assertEquals(AppUpdatePhase.Failed, h.controller.state.phase)
        assertEquals("未找到适配当前设备的安装包", h.controller.state.error)
        assertEquals(0, h.gateway.downloads)
        h.close()
    }

    @Test
    fun cancelDownload_abortsAndReturnsToAvailable() {
        val queue = QueueDispatcher()
        val gateway = FakeGateway()
        val prefs = FakePrefs()
        val states = mutableListOf<AppUpdateUiState>()
        val scope = CoroutineScope(SupervisorJob() + queue)
        val controller = AppUpdateController(
            scope = scope,
            gateway = gateway,
            prefs = prefs,
            currentVersionName = "0.1.0",
            supportedAbis = listOf("arm64-v8a"),
            toast = {},
            onChange = { states += it },
            now = { 100L },
            initial = AppUpdateUiState(phase = AppUpdatePhase.Available, release = release020, asset = armAsset),
        )
        controller.download()
        assertEquals(AppUpdatePhase.Downloading, controller.state.phase)
        controller.cancelDownload()
        assertEquals(1, gateway.aborts)
        assertEquals(AppUpdatePhase.Available, controller.state.phase)
        assertEquals("", controller.state.error)
        queue.runAll()
        // 已取消的协程跑完后不能把状态改成失败或已下载
        assertEquals(AppUpdatePhase.Available, controller.state.phase)
        scope.cancel()
    }

    @Test
    fun install_requestsPermissionThenAutoContinuesOnForeground() {
        val h = Harness()
        h.gateway.release = release020
        h.controller.check(manual = false)
        h.controller.download()
        val file = File(h.controller.state.apkPath)
        assertTrue(file.isFile)

        h.gateway.canInstall = false
        h.controller.install()
        assertEquals(1, h.gateway.openSettingsCount)
        assertTrue(h.gateway.launched.isEmpty())
        assertEquals("请允许「安装未知应用」后返回继续", h.toasts.last())
        assertEquals(AppUpdatePhase.ReadyToInstall, h.controller.state.phase)

        h.gateway.canInstall = true
        h.controller.onAppForeground()
        assertEquals(listOf(file), h.gateway.launched)
        // 只自动继续一次
        h.controller.onAppForeground()
        assertEquals(1, h.gateway.launched.size)
        h.close()
    }

    @Test
    fun install_launchFailureAndMissingFile() {
        val h = Harness()
        h.gateway.release = release020
        h.controller.check(manual = false)
        h.controller.download()
        val file = File(h.controller.state.apkPath)
        h.gateway.launchResult = false
        h.controller.install()
        assertEquals(listOf(file), h.gateway.launched)
        assertEquals("无法启动系统安装器", h.toasts.last())
        assertEquals(AppUpdatePhase.ReadyToInstall, h.controller.state.phase)

        assertTrue(file.delete())
        h.controller.install()
        assertEquals(AppUpdatePhase.Failed, h.controller.state.phase)
        assertNull(h.controller.state.release)
        assertEquals("安装包已失效，请重新检查更新", h.controller.state.error)
        assertEquals("", h.prefs.pendingVersion)
        assertEquals("安装包已失效，请重新检查更新", h.toasts.last())
        h.close()
    }

    @Test
    fun restorePending_restoresReadyOrClearsInvalidPending() {
        val dir = tmp.newFolder("updates")
        val apk = File(dir, "MyTranscript-0.2.0-arm64-v8a.apk").apply { writeBytes(ByteArray(32) { 1 }) }
        val h = Harness(prefs = FakePrefs().apply {
            lastCheckAt = 1_000_000_000L // 24h 内，不触发自动检查
            pendingVersion = "0.2.0"
            pendingNotes = "新增自动更新"
            pendingFile = apk.absolutePath
        })
        h.gateway.verifyResult = true
        h.controller.onStart()
        val st = h.controller.state
        assertEquals(AppUpdatePhase.ReadyToInstall, st.phase)
        assertEquals("0.2.0", st.latestVersion)
        assertEquals("新增自动更新", st.notes)
        assertEquals(apk.absolutePath, st.apkPath)
        assertEquals(0, h.gateway.fetchCount)
        h.close()

        // 校验失败：删文件、清 pending
        val hBad = Harness(prefs = FakePrefs().apply {
            lastCheckAt = 1_000_000_000L
            pendingVersion = "0.2.0"
            pendingFile = apk.absolutePath
        })
        hBad.gateway.verifyResult = false
        hBad.controller.onStart()
        assertEquals(AppUpdatePhase.Idle, hBad.controller.state.phase)
        assertEquals("", hBad.prefs.pendingVersion)
        assertFalse(apk.exists())
        hBad.close()

        // pending 版本不高于当前版本：清掉
        val stale = File(dir, "stale.apk").apply { writeBytes(ByteArray(4)) }
        val hStale = Harness(
            currentVersion = "0.2.0",
            prefs = FakePrefs().apply {
                lastCheckAt = 1_000_000_000L
                pendingVersion = "0.2.0"
                pendingFile = stale.absolutePath
            },
        )
        hStale.controller.onStart()
        assertEquals(AppUpdatePhase.Idle, hStale.controller.state.phase)
        assertEquals("", hStale.prefs.pendingFile)
        assertFalse(stale.exists())
        hStale.close()
    }
}
