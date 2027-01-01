package com.myt.cover.feature.settings

import android.app.Application
import android.net.Uri
import com.myt.cover.data.AtomicFiles
import com.myt.cover.data.BackupRules
import com.myt.cover.data.WebDavClient
import com.myt.cover.data.WebDavSecretStore
import java.io.File

/** Android 平台实现：SAF 文件读写、files/backups 归档、Keystore 密码与 WebDAV 客户端。 */
class AndroidBackupSyncGateway(
    private val app: Application,
    private val webDavSecretStore: WebDavSecretStore,
) : BackupSyncGateway {

    override fun writeUri(uri: String, text: String): Boolean = try {
        app.contentResolver.openOutputStream(Uri.parse(uri), "wt")?.use {
            it.write(text.toByteArray(Charsets.UTF_8))
        } ?: error("无法打开输出文件")
        true
    } catch (_: Throwable) {
        false
    }

    override fun readUri(uri: String): String? = runCatching {
        app.contentResolver.openInputStream(Uri.parse(uri))
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: error("无法打开输入文件")
    }.getOrNull()

    override fun writeBackup(dateKey: String, payload: String): BackupWriteOutcome {
        val ok = runCatching {
            val dir = backupsDir()
            val tmp = File(dir, BackupRules.fileName(dateKey) + ".tmp")
            tmp.writeText(payload)
            AtomicFiles.replace(tmp, File(dir, BackupRules.fileName(dateKey)))
            val names = dir.list()?.toList().orEmpty()
            BackupRules.prune(names).forEach { runCatching { File(dir, it).delete() } }
        }.isSuccess
        return BackupWriteOutcome(ok, countBackups())
    }

    override fun countBackups(): Int = runCatching {
        backupsDir().list()?.count { it.matches(Regex("^backup-\\d{4}-\\d{2}-\\d{2}\\.json$")) } ?: 0
    }.getOrDefault(0)

    override fun saveWebDavSecret(password: String): Boolean = runCatching {
        webDavSecretStore.save(password)
    }.getOrDefault(false)

    override fun clearWebDavSecret() {
        runCatching { webDavSecretStore.clear() }
    }

    override fun openWebDav(url: String, user: String, password: String): WebDavTransport {
        val client = WebDavClient(url, user, password)
        return object : WebDavTransport {
            override fun get(): String? = client.get()
            override fun put(text: String) = client.put(text)
        }
    }

    private fun backupsDir(): File = File(app.filesDir, "backups").apply { mkdirs() }
}