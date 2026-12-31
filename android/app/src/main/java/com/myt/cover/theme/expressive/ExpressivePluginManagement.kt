package com.myt.cover.theme.expressive

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.plugin.PluginHostClient
import com.myt.cover.plugin.PluginRepoStore
import com.myt.cover.plugin.normalizePluginVersion
import com.myt.cover.plugin.pluginUpdateAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private data class ExPlatformPlugin(
    val id: String,
    val name: String,
    val version: String,
    val enabled: Boolean,
    val loaded: Boolean,
    val healthy: Boolean,
    val lastError: String?,
    val permissions: List<String>,
    val signatureStatus: String,
)

private fun parseExPlatformPlugin(o: JSONObject): ExPlatformPlugin = ExPlatformPlugin(
    id = o.optString("id"),
    name = o.optString("name", o.optString("id")),
    version = o.optString("version"),
    enabled = o.optBoolean("enabled"),
    loaded = o.optBoolean("loaded"),
    healthy = o.optBoolean("healthy", true),
    lastError = o.optString("lastError").takeIf { it.isNotBlank() && it != "null" },
    permissions = (o.optJSONArray("permissions") ?: JSONArray()).let { arr ->
        (0 until arr.length()).mapNotNull { i -> runCatching { arr.getString(i) }.getOrNull() }
    },
    signatureStatus = o.optString("signatureStatus", "unsigned"),
)

private fun exPermissionLabel(permission: String): String = when (permission) {
    "audio.music" -> "音乐音源"
    "audio.audiobook" -> "有声书音源"
    "network.http" -> "访问网络"
    "commands" -> "动作命令"
    "ui.slots" -> "界面插槽"
    "library.read" -> "读取媒体库"
    "library.write" -> "写入媒体库"
    "transcript.read" -> "读取字幕"
    "transcript.write" -> "写入字幕"
    "player.read" -> "读取播放状态"
    "player.control" -> "控制播放"
    "settings.read" -> "读取设置"
    "settings.write" -> "写入设置"
    "storage" -> "本地存储"
    "notes.read" -> "读取笔记"
    "background" -> "后台任务"
    else -> permission
}

private fun exRobolectric(): Boolean =
    Build.FINGERPRINT?.contains("robolectric", ignoreCase = true) == true ||
        Build.PRODUCT?.contains("robolectric", ignoreCase = true) == true

/**
 * 设置 · 插件管理：在线插件仓库 + 已安装插件（宿主插件 + 历史声明式插件）。
 * 音源不再单独管理，全部由插件提供。
 */
@Composable
internal fun ExPluginManagementSections(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val repoState = PluginRepoStore.state

    var repoInput by remember { mutableStateOf("") }
    var repoError by remember { mutableStateOf<String?>(null) }
    var platformPlugins by remember { mutableStateOf<List<ExPlatformPlugin>>(emptyList()) }
    var platformLoaded by remember { mutableStateOf(false) }
    var platformBusy by remember { mutableStateOf(false) }
    var platformError by remember { mutableStateOf<String?>(null) }
    var pendingRemoveId by remember { mutableStateOf<String?>(null) }

    fun reloadPlatform() {
        if (exRobolectric()) {
            platformLoaded = true
            return
        }
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { PluginHostClient.shared(ctx).call("list", JSONObject(), 8_000) }.getOrNull()
            }
            val arr = res?.takeIf { it.optBoolean("ok") }?.optJSONArray("value")
            val rows = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val row = runCatching { parseExPlatformPlugin(arr.getJSONObject(i)) }.getOrNull()
                        if (row != null) add(row)
                    }
                }
            }
            platformLoaded = true
            if (res?.optBoolean("ok") == true) {
                platformPlugins = rows
                platformError = null
                PluginRepoStore.syncInstalled(rows.associate { it.id to it.version })
            } else {
                platformError = res?.optString("error").orEmpty().ifBlank { "插件宿主未连接" }
            }
        }
    }

    fun platformAction(action: () -> JSONObject, after: () -> Unit = {}) {
        if (platformBusy) return
        platformBusy = true
        platformError = null
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { action() }.getOrElse {
                    JSONObject().put("ok", false).put("error", it.message ?: "操作失败")
                }
            }
            platformBusy = false
            if (res.optBoolean("ok")) {
                after()
                reloadPlatform()
                send(ExIntent.RefreshAudioSources)
            } else {
                platformError = res.optString("error").ifBlank { "操作失败" }
            }
        }
    }

    LaunchedEffect(ctx) {
        scope.launch { PluginRepoStore.refresh(ctx, force = false) }
        reloadPlatform()
    }
    LaunchedEffect(repoState.revision) {
        if (repoState.revision > 0) {
            reloadPlatform()
            send(ExIntent.RefreshAudioSources)
        }
    }
    ExRepoUrlEditor(
        title = "插件仓库",
        contentDesc = "插件仓库地址",
        placeholder = "添加插件仓库地址",
        repos = repoState.repos.ifEmpty { PluginRepoStore.pluginRepos(ctx) },
        input = repoInput,
        onInputChange = { repoInput = it; repoError = null },
        error = repoError ?: repoState.catalogError,
        errorTag = "ex-plugin-repo-error",
        rowTagPrefix = "ex-plugin-repo-row",
        refreshing = repoState.refreshing,
        failedRepos = repoState.failedRepos,
        onAdd = {
            if (PluginRepoStore.addPluginRepo(ctx, repoInput)) {
                repoInput = ""
                repoError = null
                scope.launch { PluginRepoStore.refresh(ctx, force = true) }
            } else {
                repoError = "仓库地址无效"
            }
        },
        onRemove = { repo ->
            if (PluginRepoStore.removePluginRepo(ctx, repo)) {
                repoError = null
                scope.launch { PluginRepoStore.refresh(ctx, force = true) }
            }
        },
        onMove = { repo, delta ->
            if (PluginRepoStore.movePluginRepo(ctx, repo, delta)) {
                repoError = null
                scope.launch { PluginRepoStore.refresh(ctx, force = true) }
            }
        },
        onRefresh = { scope.launch { PluginRepoStore.refresh(ctx, force = true) } },
        onRestore = {
            if (PluginRepoStore.savePluginRepo(ctx, "")) {
                repoInput = ""
                repoError = null
                scope.launch { PluginRepoStore.refresh(ctx, force = true) }
            }
        },
    ) {
        if (repoState.catalog.isEmpty() && !repoState.refreshing && repoState.catalogError == null) {
            ExText(
                text = "暂无插件",
                size = 13.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
            )
        }
        repoState.catalog.forEach { item ->
            val installed = item.id in repoState.installedIds
            val hasUpdate = pluginUpdateAvailable(item, repoState)
            val installing = repoState.installingId == item.id
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("ex-plugin-repo-${item.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    ExText(
                        text = "${item.name} · v${normalizePluginVersion(item.version)}",
                        size = 15.sp,
                        weight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    val meta = listOf(item.author, item.description).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        ExText(
                            text = meta,
                            size = 12.5.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 2,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                ExPrimaryPillButton(
                    label = when {
                        installing -> if (hasUpdate) "更新中" else "安装中"
                        hasUpdate -> "可更新"
                        installed -> "已安装"
                        else -> "安装"
                    },
                    enabled = (!installed || hasUpdate) && !installing && repoState.installingId == null,
                    onClick = {
                        scope.launch { PluginRepoStore.install(ctx, item) }
                    },
                )
            }
        }
        repoState.actionMessage?.let {
            ExText(
                text = it,
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp).testTag("ex-plugin-repo-message"),
            )
        }
        repoState.actionError?.let {
            ExText(
                text = it,
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.primary,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp).testTag("ex-plugin-repo-action-error"),
            )
        }
    }

    Spacer(Modifier.height(20.dp))
    ExSetSection("已安装插件") {
        if (platformError != null) {
            ExText(
                text = platformError!!,
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.primary,
                modifier = Modifier.padding(start = 2.dp, top = 6.dp, bottom = 4.dp).testTag("ex-plugin-host-error"),
            )
        }
        platformPlugins.forEach { plugin ->
            ExSetSwitch(
                label = "${plugin.name} · v${normalizePluginVersion(plugin.version)}",
                checked = plugin.enabled,
                onCheckedChange = { checked ->
                    if (checked) {
                        platformAction({
                            PluginHostClient.shared(ctx).call(
                                "enable",
                                JSONObject()
                                    .put("id", plugin.id)
                                    .put("permissions", JSONArray(plugin.permissions)),
                            )
                        })
                    } else {
                        platformAction({
                            PluginHostClient.shared(ctx).call("disable", JSONObject().put("id", plugin.id))
                        })
                    }
                },
            )
            val details = buildList {
                if (plugin.permissions.isNotEmpty()) {
                    add("授权：${plugin.permissions.joinToString("、") { exPermissionLabel(it) }}")
                }
                if (plugin.enabled && (!plugin.loaded || !plugin.healthy)) {
                    add(if (!plugin.healthy) "异常" else "未加载")
                }
                if (plugin.signatureStatus == "verified") add("签名已验证") else add("未签名")
                plugin.lastError?.let { add(it) }
            }.joinToString(" · ")
            if (details.isNotBlank()) {
                ExText(
                    text = details,
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = if (plugin.enabled && !plugin.healthy) p.primary else p.onSurfaceVariant,
                    maxLines = 2,
                    modifier = Modifier.padding(start = 2.dp, bottom = 4.dp),
                )
            }
            if (pendingRemoveId == plugin.id) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    ExPillButton("取消", enabled = !platformBusy) { pendingRemoveId = null }
                    ExPillButton("确认卸载", enabled = !platformBusy) {
                        pendingRemoveId = null
                        platformAction({
                            PluginHostClient.shared(ctx).call(
                                "uninstall",
                                JSONObject().put("id", plugin.id).put("deleteData", true),
                            )
                        })
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    ExPillButton("卸载", enabled = !platformBusy) { pendingRemoveId = plugin.id }
                }
            }
        }
        if (state.installedPlugins.isNotEmpty()) {
            state.installedPlugins.forEach { plugin ->
                ExSetSwitch(
                    label = "${plugin.name} · v${normalizePluginVersion(plugin.version)}",
                    checked = plugin.enabled,
                    onCheckedChange = { send(ExIntent.ToggleInstalledPlugin(plugin.id)) },
                )
                if (plugin.capabilities.isNotBlank()) {
                    ExText(
                        text = "宿主能力：${plugin.capabilities}",
                        size = 12.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        maxLines = 2,
                        modifier = Modifier.padding(start = 2.dp, bottom = 4.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    ExPillButton("移除") { send(ExIntent.RemoveInstalledPlugin(plugin.id)) }
                }
            }
        }
        if (platformPlugins.isEmpty() && state.installedPlugins.isEmpty() && platformLoaded && platformError == null) {
            ExText(
                text = "暂无已安装插件",
                size = 13.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp, top = 6.dp, bottom = 8.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
    }
}
