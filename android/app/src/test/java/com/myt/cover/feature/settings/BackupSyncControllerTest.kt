package com.myt.cover.feature.settings

import com.myt.cover.data.BackupRules
import com.myt.cover.data.SyncCodec
import com.myt.cover.data.SyncPrefs
import com.myt.cover.data.SyncSnapshot
import com.myt.cover.data.WebDavException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

class BackupSyncControllerTest {

    private val fixedNow = Instant.parse("2026-12-21T10:00:00Z").toEpochMilli()

    private fun snap(
        progress: Map<String, Long> = emptyMap(),
        subs: Set<String> = emptySet(),
        favs: Set<String> = emptySet(),
        speed: Float = 1f,
    ) = SyncSnapshot(
        version = 1,
        exportedAt = 1L,
        progress = progress,
        subscriptions = subs,
        favorites = favs,
        prefs = SyncPrefs(speed = speed),
    )

    private class FakeTransport(
        var remote: String? = null,
        var fail: Throwable? = null,
    ) : WebDavTransport {
        val puts = mutableListOf<String>()
        var getCalls = 0
        var started: CountDownLatch? = null
        var release: CountDownLatch? = null
        override fun get(): String? {
            getCalls += 1
            started?.countDown()
            release?.await(5, TimeUnit.SECONDS)
            fail?.let { throw it }
            return remote
        }
        override fun put(text: String) { puts.add(text) }
    }

    private class FakeGateway : BackupSyncGateway {
        var writeUriOk = true
        val uriWrites = mutableListOf<Pair<String, String>>()
        var readUriText: String? = null
        var backupOk = true
        var backupCount = 1
        val backupWrites = mutableListOf<Pair<String, String>>()
        var currentCount = 0
        var secretOk = true
        val savedSecrets = mutableListOf<String>()
        var clearedSecrets = 0
        val transport = FakeTransport()

        override fun writeUri(uri: String, text: String): Boolean {
            uriWrites.add(uri to text)
            return writeUriOk
        }
        override fun readUri(uri: String): String? = readUriText
        override fun writeBackup(dateKey: String, payload: String): BackupWriteOutcome {
            backupWrites.add(dateKey to payload)
            return BackupWriteOutcome(backupOk, if (backupOk) backupCount else currentCount)
        }
        override fun countBackups(): Int = currentCount
        override fun saveWebDavSecret(password: String): Boolean {
            if (secretOk) savedSecrets.add(password)
            return secretOk
        }
        override fun clearWebDavSecret() { clearedSecrets += 1 }
        override fun openWebDav(url: String, user: String, password: String): WebDavTransport = transport
    }

    private class FakePrefs : BackupSyncPrefs {
        var autoBackup: Boolean? = null
        val backupDates = mutableListOf<String>()
        var syncEnabled: Boolean? = null
        val webDavs = mutableListOf<Pair<String, String>>()
        val lastSyncAts = mutableListOf<Long>()
        override fun saveAutoBackup(enabled: Boolean) { autoBackup = enabled }
        override fun saveLastBackupDate(date: String) { backupDates.add(date) }
        override fun saveSyncEnabled(enabled: Boolean) { syncEnabled = enabled }
        override fun saveWebDav(url: String, user: String) { webDavs.add(url to user) }
        override fun saveLastSyncAt(ms: Long) { lastSyncAts.add(ms) }
    }

    private class Harness(
        initial: BackupSyncState = BackupSyncState(),
        var current: SyncSnapshot = SyncSnapshot(),
    ) {
        private val inline = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
        }
        val scope = CoroutineScope(SupervisorJob() + inline)
        val gateway = FakeGateway()
        val prefs = FakePrefs()
        val toasts = mutableListOf<String>()
        val states = mutableListOf<BackupSyncState>()
        var applied: SyncSnapshot? = null
        var nowMs = 0L
        var elapsedMs = 0L
        val controller = BackupSyncController(
            scope = scope,
            gateway = gateway,
            prefs = prefs,
            snapshot = { current },
            applySnapshot = { applied = it; current = it },
            io = inline,
            toast = { toasts.add(it) },
            onChange = { states.add(it) },
            now = { nowMs },
            elapsed = { elapsedMs },
            initial = initial,
        )
        fun close() = scope.cancel()
    }

    @Test fun restoreSetsBackupCountAndPasswordFlag() {
        val h = Harness()
        h.controller.restore(5, "pw")
        assertEquals(5, h.controller.state.backupCount)
        assertTrue(h.controller.state.webDavHasPassword)
        h.controller.restore(2, null)
        assertEquals(2, h.controller.state.backupCount)
        assertFalse(h.controller.state.webDavHasPassword)
        h.close()
    }

    @Test fun initialStateDerivesWebDavLabels() {
        val configured = BackupSyncState(webDavUrl = "https://dav.example.com/base")
        assertTrue(configured.webDavConfigured)
        assertEquals("dav.example.com", configured.webDavLabel)
        val empty = BackupSyncState()
        assertFalse(empty.webDavConfigured)
        assertEquals("未配置", empty.webDavLabel)
    }

    @Test fun autoBackupOnWritesBackupPersistsDateAndReportsCount() {
        val h = Harness()
        h.nowMs = fixedNow
        h.current = snap(progress = mapOf("ep1" to 100L))
        h.gateway.backupCount = 4
        h.controller.applyAutoBackup(true)
        val today = BackupRules.dateKey(fixedNow)
        assertEquals(true, h.prefs.autoBackup)
        assertEquals(listOf(today), h.prefs.backupDates)
        assertEquals(listOf(today), h.gateway.backupWrites.map { it.first })
        assertEquals(100L, SyncCodec.decode(h.gateway.backupWrites.single().second).progress["ep1"])
        assertTrue(h.controller.state.autoBackup)
        assertEquals(today, h.controller.state.lastBackupDate)
        assertEquals(4, h.controller.state.backupCount)
        assertEquals(listOf("已备份到本机（保留最近 7 份）"), h.toasts)
        h.close()
    }

    @Test fun autoBackupOffPersistsWithoutWritingBackup() {
        val h = Harness()
        h.controller.applyAutoBackup(false)
        assertEquals(false, h.prefs.autoBackup)
        assertFalse(h.controller.state.autoBackup)
        assertTrue(h.gateway.backupWrites.isEmpty())
        assertEquals(listOf("已关闭自动备份"), h.toasts)
        h.close()
    }

    @Test fun autoBackupFailureResetsDateAndNotifies() {
        val h = Harness()
        h.nowMs = fixedNow
        h.gateway.backupOk = false
        h.gateway.currentCount = 2
        h.controller.applyAutoBackup(true)
        assertEquals(listOf(BackupRules.dateKey(fixedNow), ""), h.prefs.backupDates)
        assertEquals("", h.controller.state.lastBackupDate)
        assertEquals(2, h.controller.state.backupCount)
        assertTrue(h.controller.state.autoBackup)
        assertEquals(listOf("自动备份失败：无法写入本机备份目录"), h.toasts)
        h.close()
    }

    @Test fun maybeAutoBackupSkipsWhenAlreadyDoneTodayOrDisabled() {
        val h = Harness(initial = BackupSyncState(autoBackup = true, lastBackupDate = BackupRules.dateKey(fixedNow)))
        h.nowMs = fixedNow
        h.controller.maybeAutoBackup()
        assertTrue(h.gateway.backupWrites.isEmpty())
        val disabled = Harness(initial = BackupSyncState(autoBackup = false))
        disabled.nowMs = fixedNow
        disabled.controller.maybeAutoBackup(forceToast = true)
        assertTrue(disabled.gateway.backupWrites.isEmpty())
        h.close()
        disabled.close()
    }

    @Test fun tickAutoBackupChecksAtMostOncePerMinute() {
        val h = Harness(initial = BackupSyncState(autoBackup = true))
        h.nowMs = fixedNow
        h.gateway.backupOk = false
        h.elapsedMs = 1_000L
        h.controller.tickAutoBackup()
        assertTrue(h.gateway.backupWrites.isEmpty())
        h.elapsedMs = 61_001L
        h.controller.tickAutoBackup()
        assertEquals(1, h.gateway.backupWrites.size)
        h.elapsedMs = 62_000L
        h.controller.tickAutoBackup()
        assertEquals(1, h.gateway.backupWrites.size)
        h.elapsedMs = 121_002L
        h.controller.tickAutoBackup()
        assertEquals(2, h.gateway.backupWrites.size)
        h.close()
    }

    @Test fun exportDataJsonRoundTripsCurrentSnapshot() {
        val h = Harness(current = snap(progress = mapOf("a" to 5L), subs = setOf("s1"), favs = setOf("f1")))
        val decoded = SyncCodec.decode(h.controller.exportDataJson())
        assertEquals(5L, decoded.progress["a"])
        assertEquals(setOf("s1"), decoded.subscriptions)
        assertEquals(setOf("f1"), decoded.favorites)
        h.close()
    }

    @Test fun exportToUriWritesPayloadAndReportsProgressCount() {
        val h = Harness(current = snap(progress = mapOf("a" to 5L, "b" to 2L)))
        h.controller.exportToUri("content://export.json")
        assertEquals("content://export.json", h.gateway.uriWrites.single().first)
        assertEquals(5L, SyncCodec.decode(h.gateway.uriWrites.single().second).progress["a"])
        assertEquals(listOf("已导出全部数据（进度 2 集）"), h.toasts)
        h.close()
    }

    @Test fun exportToUriFailureReportsError() {
        val h = Harness()
        h.gateway.writeUriOk = false
        h.controller.exportToUri("content://export.json")
        assertEquals(listOf("导出失败：无法写入所选文件"), h.toasts)
        h.close()
    }

    @Test fun importFromUriMergesAndReportsCounts() {
        val h = Harness(current = snap(progress = mapOf("a" to 100L), subs = setOf("s1"), favs = setOf("f1")))
        h.gateway.readUriText = SyncCodec.encode(
            snap(progress = mapOf("a" to 200L, "c" to 10L), subs = setOf("s2"), favs = setOf("f2"))
        )
        h.controller.importFromUri("content://import.json")
        val merged = h.applied!!
        assertEquals(200L, merged.progress["a"])
        assertEquals(10L, merged.progress["c"])
        assertEquals(setOf("s1", "s2"), merged.subscriptions)
        assertEquals(setOf("f1", "f2"), merged.favorites)
        assertEquals(listOf("已导入：进度 2 集 · 订阅 2 个 · 收藏 2 集"), h.toasts)
        h.close()
    }

    @Test fun importFromUriReportsReadAndParseFailures() {
        val h = Harness()
        h.gateway.readUriText = null
        h.controller.importFromUri("content://missing.json")
        assertEquals(listOf("导入失败：无法读取所选文件"), h.toasts)
        h.gateway.readUriText = "{not json"
        h.controller.importFromUri("content://bad.json")
        assertEquals(2, h.toasts.size)
        assertTrue(h.toasts.last().startsWith("导入失败："))
        assertNull(h.applied)
        h.close()
    }

    @Test fun applySyncJsonMergesDirectlyAndKeepsIncomingPrefs() {
        val h = Harness(current = snap(progress = mapOf("a" to 10L), speed = 1f))
        val msg = h.controller.applySyncJson(SyncCodec.encode(snap(progress = mapOf("a" to 20L), speed = 1.5f)))
        assertEquals(20L, h.applied!!.progress["a"])
        assertEquals(1.5f, h.applied!!.prefs.speed)
        assertEquals("已导入：进度 1 集 · 订阅 0 个 · 收藏 0 集", msg)
        h.close()
    }

    @Test fun exportTextToUriWritesArbitraryPayloadAndReportsLabel() {
        val h = Harness()
        h.controller.exportTextToUri("content://out.csv", "a,b\n", "收听记录 CSV（1 天）")
        assertEquals("content://out.csv", h.gateway.uriWrites.single().first)
        assertEquals("a,b\n", h.gateway.uriWrites.single().second)
        assertEquals(listOf("已导出收听记录 CSV（1 天）"), h.toasts)
        h.gateway.writeUriOk = false
        h.controller.exportTextToUri("content://out2.md", "x", "笔记与书签 Markdown")
        assertEquals(listOf("已导出收听记录 CSV（1 天）", "导出失败：无法写入所选文件"), h.toasts)
        h.close()
    }

    @Test fun saveWebDavConfigRejectsInvalidUrl() {
        val h = Harness()
        assertFalse(h.controller.saveWebDavConfig("http://dav.example.com/", "u", "p"))
        assertEquals(listOf("WebDAV 地址无效：需要 https 目录，不能内嵌账号密码或带查询参数"), h.toasts)
        assertTrue(h.gateway.savedSecrets.isEmpty())
        assertTrue(h.prefs.webDavs.isEmpty())
        h.close()
    }

    @Test fun saveWebDavConfigWithPasswordEncryptsAndPersists() {
        val h = Harness()
        assertTrue(h.controller.saveWebDavConfig(" https://dav.example.com/dir ", " alice ", "s3cret"))
        assertEquals(listOf("s3cret"), h.gateway.savedSecrets)
        assertEquals(listOf("https://dav.example.com/dir/" to "alice"), h.prefs.webDavs)
        assertFalse(h.controller.state.webDavSaving)
        assertTrue(h.controller.state.webDavHasPassword)
        assertEquals("https://dav.example.com/dir/", h.controller.state.webDavUrl)
        assertEquals("alice", h.controller.state.webDavUser)
        assertNull(h.controller.state.syncMessage)
        assertEquals(listOf("已保存 WebDAV 配置 · dav.example.com"), h.toasts)
        h.close()
    }

    @Test fun saveWebDavConfigSecretFailureDoesNotPersistConfig() {
        val h = Harness()
        h.gateway.secretOk = false
        assertTrue(h.controller.saveWebDavConfig("https://dav.example.com/dir", "alice", "s3cret"))
        assertFalse(h.controller.state.webDavSaving)
        assertFalse(h.controller.state.webDavHasPassword)
        assertEquals("", h.controller.state.webDavUrl)
        assertTrue(h.prefs.webDavs.isEmpty())
        assertEquals(listOf("无法加密保存 WebDAV 密码，未保存配置"), h.toasts)
        h.close()
    }

    @Test fun endpointChangeWithoutPasswordClearsOldSecretAndKeepsOldEndpoint() {
        val h = Harness(initial = BackupSyncState(webDavUrl = "https://old.example.com/", webDavUser = "alice"))
        h.controller.restore(0, "old-secret")
        assertFalse(h.controller.saveWebDavConfig("https://new.example.com/", "alice", ""))
        assertEquals(1, h.gateway.clearedSecrets)
        assertFalse(h.controller.state.webDavHasPassword)
        assertEquals("https://old.example.com/", h.controller.state.webDavUrl)
        assertTrue(h.prefs.webDavs.isEmpty())
        assertEquals(listOf("WebDAV 地址或用户名已变更，请重新输入应用密码后保存"), h.toasts)
        h.close()
    }

    @Test fun saveWebDavConfigWithoutPasswordKeepsExistingSecretOnSameEndpoint() {
        val h = Harness(initial = BackupSyncState(webDavUrl = "https://dav.example.com/", webDavUser = "alice"))
        h.controller.restore(0, "kept")
        assertTrue(h.controller.saveWebDavConfig("https://dav.example.com/", "alice", ""))
        assertTrue(h.controller.state.webDavHasPassword)
        assertEquals(0, h.gateway.clearedSecrets)
        assertEquals(listOf("https://dav.example.com/" to "alice"), h.prefs.webDavs)
        h.close()
    }

    @Test fun saveWebDavConfigBusyRejectsConcurrentSave() {
        val h = Harness()
        // 用一个会阻塞 secret 保存的网关验证重复提交保护。
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blockingPrefs = FakePrefs()
        val inline = h.scope
        val gateway = object : BackupSyncGateway by h.gateway {
            override fun saveWebDavSecret(password: String): Boolean {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                return true
            }
        }
        val controller = BackupSyncController(
            scope = inline,
            gateway = gateway,
            prefs = blockingPrefs,
            snapshot = { h.current },
            applySnapshot = {},
            io = object : CoroutineDispatcher() {
                override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
            },
            now = { fixedNow },
        )
        var first: Boolean? = null
        val worker = Thread { first = controller.saveWebDavConfig("https://dav.example.com/", "a", "p1") }
        worker.start()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertTrue(controller.state.webDavSaving)
        assertFalse(controller.saveWebDavConfig("https://dav.example.com/", "a", "p2"))
        release.countDown()
        worker.join(5000)
        assertTrue(first!!)
        assertFalse(controller.state.webDavSaving)
        h.close()
    }

    @Test fun applySyncEnabledRequiresWebDavConfig() {
        val h = Harness()
        h.controller.applySyncEnabled(true)
        assertEquals(listOf("请先配置 WebDAV 地址与账号"), h.toasts)
        assertFalse(h.controller.state.syncEnabled)
        assertNull(h.prefs.syncEnabled)
        h.close()
    }

    @Test fun applySyncEnabledTrueRunsSyncWithEmptyRemote() {
        val h = Harness(initial = BackupSyncState(webDavUrl = "https://dav.example.com/"))
        h.controller.restore(0, "pw")
        h.nowMs = fixedNow
        h.current = snap(progress = mapOf("a" to 7L))
        h.controller.applySyncEnabled(true)
        assertEquals(true, h.prefs.syncEnabled)
        assertTrue(h.controller.state.syncEnabled)
        assertEquals(1, h.gateway.transport.getCalls)
        assertEquals(1, h.gateway.transport.puts.size)
        assertEquals(7L, SyncCodec.decode(h.gateway.transport.puts.single()).progress["a"])
        assertFalse(h.controller.state.syncBusy)
        assertEquals("远端为空，已上传本机数据", h.controller.state.syncMessage)
        assertEquals(fixedNow, h.controller.state.lastSyncAt)
        assertEquals(listOf(fixedNow), h.prefs.lastSyncAts)
        assertEquals(listOf("跨设备同步完成：远端为空，已上传本机数据"), h.toasts)
        h.close()
    }

    @Test fun applySyncEnabledFalsePersistsAndReports() {
        val h = Harness(initial = BackupSyncState(syncEnabled = true))
        h.controller.applySyncEnabled(false)
        assertEquals(false, h.prefs.syncEnabled)
        assertFalse(h.controller.state.syncEnabled)
        assertEquals(listOf("已关闭跨设备同步"), h.toasts)
        h.close()
    }

    @Test fun syncNowMergesRemoteUploadsAndApplies() {
        val h = Harness(initial = BackupSyncState(webDavUrl = "https://dav.example.com/"))
        h.controller.restore(0, "pw")
        h.nowMs = fixedNow
        h.current = snap(progress = mapOf("a" to 100L, "b" to 50L), subs = setOf("s1"), favs = setOf("f1"))
        h.gateway.transport.remote = SyncCodec.encode(
            snap(progress = mapOf("a" to 200L, "c" to 10L), subs = setOf("s1", "s2"), favs = setOf("f2"), speed = 1.5f)
        )
        h.controller.syncNow()
        val outgoing = SyncCodec.decode(h.gateway.transport.puts.single())
        assertEquals(200L, outgoing.progress["a"])
        assertEquals(50L, outgoing.progress["b"])
        assertEquals(10L, outgoing.progress["c"])
        assertEquals(setOf("s1", "s2"), outgoing.subscriptions)
        assertEquals(setOf("f1", "f2"), outgoing.favorites)
        assertEquals(1.5f, outgoing.prefs.speed)
        assertEquals(outgoing, h.applied)
        assertEquals("已合并远端与本机数据并上传", h.controller.state.syncMessage)
        assertEquals(fixedNow, h.controller.state.lastSyncAt)
        assertEquals(listOf(fixedNow), h.prefs.lastSyncAts)
        assertEquals(listOf("跨设备同步完成：已合并远端与本机数据并上传"), h.toasts)
        h.close()
    }

    @Test fun syncNowFailureKeepsLastSyncTimeAndSurfacesWebDavMessage() {
        val h = Harness(initial = BackupSyncState(webDavUrl = "https://dav.example.com/", lastSyncAt = 123L))
        h.controller.restore(0, "pw")
        h.gateway.transport.fail = WebDavException("WebDAV 认证失败（HTTP 401，请检查用户名与应用密码）")
        h.controller.syncNow()
        assertFalse(h.controller.state.syncBusy)
        assertEquals("同步失败：WebDAV 认证失败（HTTP 401，请检查用户名与应用密码）", h.controller.state.syncMessage)
        assertEquals(123L, h.controller.state.lastSyncAt)
        assertTrue(h.prefs.lastSyncAts.isEmpty())
        assertNull(h.applied)
        assertEquals(listOf("同步失败：WebDAV 认证失败（HTTP 401，请检查用户名与应用密码）"), h.toasts)
        h.close()
    }

    @Test fun syncNowWithoutConfigReportsAndSkipsNetwork() {
        val h = Harness()
        h.controller.syncNow()
        assertEquals(listOf("请先配置 WebDAV 地址与账号"), h.toasts)
        assertEquals(0, h.gateway.transport.getCalls)
        assertFalse(h.controller.state.syncBusy)
        h.close()
    }

    @Test fun syncNowIgnoresSecondRequestWhileBusy() {
        val h = Harness(initial = BackupSyncState(webDavUrl = "https://dav.example.com/"))
        h.controller.restore(0, "pw")
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        h.gateway.transport.started = started
        h.gateway.transport.release = release
        val worker = Thread { h.controller.syncNow() }
        worker.start()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertTrue(h.controller.state.syncBusy)
        h.controller.syncNow()
        assertEquals(1, h.gateway.transport.getCalls)
        release.countDown()
        worker.join(5000)
        assertEquals(1, h.gateway.transport.puts.size)
        assertFalse(h.controller.state.syncBusy)
        h.close()
    }

    @Test fun cancelActiveWorkDuringSyncClearsBusyFlag() {
        val h = Harness(initial = BackupSyncState(webDavUrl = "https://dav.example.com/"))
        h.controller.restore(0, "pw")
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        h.gateway.transport.started = started
        h.gateway.transport.release = release
        val worker = Thread { h.controller.syncNow() }
        worker.start()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertTrue(h.controller.state.syncBusy)
        h.controller.cancelActiveWork()
        assertFalse(h.controller.state.syncBusy)
        release.countDown()
        worker.join(5000)
        h.close()
    }
}