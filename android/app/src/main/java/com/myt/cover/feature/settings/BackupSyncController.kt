package com.myt.cover.feature.settings

import com.myt.cover.data.BackupRules
import com.myt.cover.data.SyncSnapshot
import com.myt.cover.data.SyncCodec
import com.myt.cover.data.WebDavException
import com.myt.cover.data.WebDavRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 备份/同步域的全部可观察状态；整体替换，避免导入/同步过程中半更新。 */
data class BackupSyncState(
    val autoBackup: Boolean = false,
    val lastBackupDate: String = "",
    val backupCount: Int = 0,
    val syncEnabled: Boolean = false,
    val webDavUrl: String = "",
    val webDavUser: String = "",
    val webDavHasPassword: Boolean = false,
    val webDavSaving: Boolean = false,
    val syncBusy: Boolean = false,
    val syncMessage: String? = null,
    val lastSyncAt: Long = 0L,
) {
    val webDavConfigured: Boolean get() = WebDavRules.normalizeBase(webDavUrl) != null
    val webDavLabel: String get() = if (webDavConfigured) WebDavRules.hostLabel(webDavUrl) else "未配置"
    val canSync: Boolean get() = webDavConfigured && !syncBusy
}

data class BackupWriteOutcome(val ok: Boolean, val count: Int)

/** 偏好落盘端口；生产实现写 PrefsStore，单测记录调用。 */
interface BackupSyncPrefs {
    fun saveAutoBackup(enabled: Boolean)
    fun saveLastBackupDate(date: String)
    fun saveSyncEnabled(enabled: Boolean)
    fun saveWebDav(url: String, user: String)
    fun saveLastSyncAt(ms: Long)
}

/** WebDAV 单文件 GET/PUT 通道；实现必须阻塞并自行通过统一网络路由。 */
interface WebDavTransport {
    fun get(): String?
    fun put(text: String)
}

/**
 * 备份/同步的平台能力端口：SAF 读写、本机备份归档、Keystore 密码与 WebDAV 客户端。
 * 所有实现都是阻塞调用，由 [BackupSyncController] 统一切到 IO 调度器。
 */
interface BackupSyncGateway {
    fun writeUri(uri: String, text: String): Boolean
    fun readUri(uri: String): String?
    fun writeBackup(dateKey: String, payload: String): BackupWriteOutcome
    fun countBackups(): Int
    fun saveWebDavSecret(password: String): Boolean
    fun clearWebDavSecret()
    fun openWebDav(url: String, user: String, password: String): WebDavTransport
}

/**
 * 备份 / 导出 / WebDAV 同步状态机：
 * - 导出与导入、自动备份（每天最多一份保留 7 份）、WebDAV 密码变更策略与同步合并时序；
 * - 快照构造/应用由外部注入（生产读写 AppViewModel 的 Compose 状态，单测用内存快照）；
 * - 取消异常原样上抛，不写成失败提示。
 */
class BackupSyncController(
    private val scope: CoroutineScope,
    private val gateway: BackupSyncGateway,
    private val prefs: BackupSyncPrefs,
    private val snapshot: () -> SyncSnapshot,
    private val applySnapshot: (SyncSnapshot) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val toast: (String) -> Unit = {},
    private val onChange: (BackupSyncState) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = { System.nanoTime() / 1_000_000L },
    initial: BackupSyncState = BackupSyncState(),
) {
    var state = initial
        private set(value) {
            field = value
            onChange(value)
        }

    private var webDavPassword: String? = null
    private var syncJob: Job? = null
    private var autoBackupJob: Job? = null
    private var lastBackupCheckAt = 0L

    /** 启动恢复：贴回本机备份份数与 Keystore 解密后的 WebDAV 密码。 */
    fun restore(backupCount: Int, webDavPassword: String?) {
        this.webDavPassword = webDavPassword
        state = state.copy(
            backupCount = backupCount,
            webDavHasPassword = webDavPassword != null,
        )
    }

    // ---------- 数据导出 / 导入 ----------

    fun exportDataJson(): String = SyncCodec.encode(snapshot())

    /** 应用导入的同步 JSON：进度取较大值、订阅/收藏并集、偏好以导入文件为准。 */
    fun applySyncJson(raw: String): String {
        val local = snapshot()
        val incoming = SyncCodec.decode(raw)
        val merged = SyncCodec.merge(local, incoming)
        applySnapshot(merged)
        return "已导入：进度 ${merged.progress.size} 集 · 订阅 ${merged.subscriptions.size} 个 · 收藏 ${merged.favorites.size} 集"
    }

    fun exportToUri(uri: String) {
        val snap = snapshot()
        val payload = SyncCodec.encode(snap)
        val progressCount = snap.progress.size
        scope.launch {
            val ok = try {
                withContext(io) { gateway.writeUri(uri, payload) }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                false
            }
            toast(if (ok) "已导出全部数据（进度 $progressCount 集）" else "导出失败：无法写入所选文件")
        }
    }

    fun importFromUri(uri: String) {
        scope.launch {
            val text = try {
                withContext(io) { gateway.readUri(uri) }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                null
            }
            if (text == null) {
                toast("导入失败：无法读取所选文件")
                return@launch
            }
            runCatching { applySyncJson(text) }
                .onSuccess { toast(it) }
                .onFailure { toast("导入失败：${it.message ?: "文件格式不正确"}") }
        }
    }

    /** 导出任意文本负载（收听 CSV / 笔记书签 Markdown 等）到 SAF 目标。 */
    fun exportTextToUri(uri: String, payload: String, label: String) {
        scope.launch {
            val ok = try {
                withContext(io) { gateway.writeUri(uri, payload) }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                false
            }
            toast(if (ok) "已导出$label" else "导出失败：无法写入所选文件")
        }
    }

    // ---------- 自动备份 ----------

    fun applyAutoBackup(value: Boolean) {
        prefs.saveAutoBackup(value)
        state = state.copy(autoBackup = value)
        if (value) {
            maybeAutoBackup(forceToast = true)
        } else {
            toast("已关闭自动备份")
        }
    }

    /** 每天最多写一份本机备份，保留最近 7 份；仅写应用私有 files/backups，不联网。 */
    fun maybeAutoBackup(forceToast: Boolean = false) {
        val today = BackupRules.dateKey(now())
        if (!BackupRules.shouldRun(state.autoBackup, state.lastBackupDate, today)) return
        if (autoBackupJob?.isActive == true) return
        prefs.saveLastBackupDate(today)
        state = state.copy(lastBackupDate = today)
        autoBackupJob = scope.launch {
            val outcome = try {
                withContext(io) {
                    // 快照遍历进度/订阅/收藏等全部状态，放到 IO 线程构造，不占启动首帧的主线程。
                    val outcome = gateway.writeBackup(today, SyncCodec.encode(snapshot()))
                    outcome
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                BackupWriteOutcome(false, runCatching { gateway.countBackups() }.getOrDefault(0))
            }
            state = state.copy(backupCount = outcome.count)
            if (!outcome.ok) {
                prefs.saveLastBackupDate("")
                state = state.copy(lastBackupDate = "")
                toast("自动备份失败：无法写入本机备份目录")
            } else if (forceToast) {
                toast("已备份到本机（保留最近 ${BackupRules.KEEP} 份）")
            }
        }
    }

    /** 播放 tick 调用：最多每 60 秒检查一次是否需要当日自动备份。 */
    fun tickAutoBackup() {
        val tick = elapsed()
        if (tick - lastBackupCheckAt > 60_000L) {
            lastBackupCheckAt = tick
            maybeAutoBackup()
        }
    }

    // ---------- WebDAV 配置与跨设备同步 ----------

    /**
     * 保存 WebDAV 配置：地址只接受 https 目录且禁止内嵌账号密码；密码用 Keystore 加密。
     * 地址或用户名变更时必须重新输入密码，旧密码会立即清空，绝不复用到新主机。
     */
    fun saveWebDavConfig(urlRaw: String, userRaw: String, passwordRaw: String): Boolean {
        val normalized = WebDavRules.normalizeBase(urlRaw)
        if (normalized == null) {
            toast("WebDAV 地址无效：需要 https 目录，不能内嵌账号密码或带查询参数")
            return false
        }
        val newUser = userRaw.trim()
        val endpointChanged = normalized != state.webDavUrl || newUser != state.webDavUser
        if (passwordRaw.isEmpty() && endpointChanged && state.webDavHasPassword) {
            if (state.webDavSaving) return false
            webDavPassword = ""
            state = state.copy(webDavHasPassword = false)
            scope.launch {
                withContext(io) { runCatching { gateway.clearWebDavSecret() } }
            }
            toast("WebDAV 地址或用户名已变更，请重新输入应用密码后保存")
            return false
        }
        if (passwordRaw.isNotEmpty()) {
            if (state.webDavSaving) return false
            state = state.copy(webDavSaving = true)
            scope.launch {
                val ok = try {
                    withContext(io) { gateway.saveWebDavSecret(passwordRaw) }
                } catch (c: CancellationException) {
                    state = state.copy(webDavSaving = false)
                    throw c
                } catch (_: Throwable) {
                    false
                }
                if (!ok) {
                    state = state.copy(webDavSaving = false)
                    toast("无法加密保存 WebDAV 密码，未保存配置")
                    return@launch
                }
                webDavPassword = passwordRaw
                prefs.saveWebDav(normalized, newUser)
                state = state.copy(
                    webDavSaving = false,
                    webDavHasPassword = true,
                    webDavUrl = normalized,
                    webDavUser = newUser,
                    syncMessage = null,
                )
                toast("已保存 WebDAV 配置 · ${WebDavRules.hostLabel(normalized)}")
            }
            return true
        }
        prefs.saveWebDav(normalized, newUser)
        state = state.copy(
            webDavUrl = normalized,
            webDavUser = newUser,
            syncMessage = null,
        )
        toast("已保存 WebDAV 配置 · ${WebDavRules.hostLabel(normalized)}")
        return true
    }

    fun applySyncEnabled(value: Boolean) {
        if (value && !state.webDavConfigured) {
            toast("请先配置 WebDAV 地址与账号")
            return
        }
        prefs.saveSyncEnabled(value)
        state = state.copy(syncEnabled = value)
        if (value) {
            syncNow()
        } else {
            syncJob?.cancel()
            syncJob = null
            state = state.copy(syncBusy = false, syncMessage = null)
            toast("已关闭跨设备同步")
        }
    }

    /** 跨设备同步：下载远端快照 → 与本机合并 → 上传合并结果 → 应用合并结果到本机。 */
    fun syncNow() {
        if (!state.webDavConfigured) {
            toast("请先配置 WebDAV 地址与账号")
            return
        }
        if (state.syncBusy) return
        val local = snapshot()
        val localJson = SyncCodec.encode(local)
        val url = state.webDavUrl
        val user = state.webDavUser
        val password = webDavPassword.orEmpty()
        state = state.copy(syncBusy = true, syncMessage = "正在同步…")
        syncJob = scope.launch {
            val result: Result<Pair<String, Boolean>> = try {
                Result.success(
                    withContext(io) {
                        val transport = gateway.openWebDav(url, user, password)
                        val remoteRaw = transport.get()
                        val outgoing = if (remoteRaw != null) {
                            val remote = SyncCodec.decode(remoteRaw)
                            SyncCodec.encode(SyncCodec.merge(local, remote))
                        } else {
                            localJson
                        }
                        transport.put(outgoing)
                        outgoing to (remoteRaw != null)
                    }
                )
            } catch (c: CancellationException) {
                state = state.copy(syncBusy = false)
                throw c
            } catch (t: Throwable) {
                Result.failure(t)
            }
            syncJob = null
            result.onSuccess { (outgoing, hadRemote) ->
                runCatching { applySyncJson(outgoing) }
                val at = now()
                prefs.saveLastSyncAt(at)
                val message = if (hadRemote) "已合并远端与本机数据并上传" else "远端为空，已上传本机数据"
                state = state.copy(
                    syncBusy = false,
                    syncMessage = message,
                    lastSyncAt = at,
                )
                toast("跨设备同步完成：$message")
            }.onFailure { error ->
                val msg = when (error) {
                    is WebDavException -> error.message ?: "WebDAV 请求失败"
                    else -> error.message ?: error.javaClass.simpleName
                }
                val message = "同步失败：$msg"
                state = state.copy(syncBusy = false, syncMessage = message)
                toast(message)
            }
        }
    }

    /** 清除数据 / ViewModel 销毁时取消在飞同步与备份任务。 */
    fun cancelActiveWork() {
        syncJob?.cancel()
        syncJob = null
        autoBackupJob?.cancel()
        autoBackupJob = null
        if (state.syncBusy || state.webDavSaving) {
            state = state.copy(syncBusy = false, webDavSaving = false)
        }
    }
}