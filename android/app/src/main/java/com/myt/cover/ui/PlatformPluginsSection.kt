package com.myt.cover.ui

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.plugin.PluginHostClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private data class PlatformPluginUi(
    val id: String,
    val name: String,
    val version: String,
    val runtime: String,
    val enabled: Boolean,
    val loaded: Boolean,
    val healthy: Boolean,
    val lastError: String?,
    val permissions: List<String>,
    val granted: List<String>,
    val signatureStatus: String,
    val signatureKeyId: String,
)

private fun parsePlugin(o: JSONObject): PlatformPluginUi = PlatformPluginUi(
    id = o.optString("id"),
    name = o.optString("name", o.optString("id")),
    version = o.optString("version"),
    runtime = o.optString("runtime"),
    enabled = o.optBoolean("enabled"),
    loaded = o.optBoolean("loaded"),
    healthy = o.optBoolean("healthy", true),
    lastError = o.optString("lastError").takeIf { it.isNotBlank() && it != "null" },
    permissions = o.optJSONArray("permissions").strings(),
    granted = o.optJSONArray("grantedPermissions").strings(),
    signatureStatus = o.optString("signatureStatus", "unsigned"),
    signatureKeyId = o.optString("signatureKeyId"),
)

private fun JSONArray?.strings(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { runCatching { getString(it) }.getOrNull() }
}

private fun permissionLabel(permission: String): String = when (permission) {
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

@Composable
internal fun PlatformPluginsSection(onChanged: () -> Unit = {}) {
    val appContext = LocalContext.current.applicationContext
    val client = remember { PluginHostClient.shared(appContext) }
    val scope = rememberCoroutineScope()
    var plugins by remember { mutableStateOf<List<PlatformPluginUi>>(emptyList()) }
    var hostStatus by remember { mutableStateOf("连接中…") }
    var hostRunning by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var logPluginId by remember { mutableStateOf<String?>(null) }
    var logLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var previewPluginId by remember { mutableStateOf<String?>(null) }
    var previewTree by remember { mutableStateOf<JSONObject?>(null) }
    var slotMounts by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var overlayMounts by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var hiddenOverlays by remember { mutableStateOf<Set<String>>(emptySet()) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var trustedKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    var requireSignature by remember { mutableStateOf(false) }

    fun loadPluginPreview(pluginId: String) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                client.call("renderUi", JSONObject().put("id", pluginId))
            }
            if (res.optBoolean("ok")) {
                previewPluginId = pluginId
                previewTree = res.optJSONObject("value")
                previewError = null
            } else if (previewPluginId == pluginId) {
                previewError = res.optString("error", "渲染插件 UI 失败")
            }
        }
    }

    fun refresh() {
        scope.launch {
            val (status, list) = withContext(Dispatchers.IO) {
                val st = client.call("status")
                val ls = client.call("list")
                st to ls
            }
            val stValue = status.optJSONObject("value")
            hostRunning = stValue?.optBoolean("hostRunning") == true
            hostStatus = when {
                status.optBoolean("ok").not() -> status.optString("error", "宿主未连接")
                hostRunning -> "宿主运行中 · ABI v${stValue?.optInt("abi", 0)}"
                else -> stValue?.optString("startError")?.takeIf { it.isNotBlank() } ?: "宿主未运行"
            }
            if (list.optBoolean("ok")) {
                val arr = list.optJSONArray("value")
                plugins = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            runCatching { add(parsePlugin(arr.getJSONObject(i))) }
                        }
                    }
                }
            } else {
                message = list.optString("error", "读取插件失败")
            }
        }
    }

    fun loadTrust() {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { client.call("trustPolicy", JSONObject(), 8_000) }.getOrNull()
            }
            val value = res?.takeIf { it.optBoolean("ok") }?.optJSONObject("value") ?: return@launch
            requireSignature = value.optBoolean("requireSignature", false)
            trustedKeys = value.optJSONArray("trustedPublicKeys").strings()
        }
    }

    fun runAction(label: String, action: () -> JSONObject, onOk: () -> Unit = {}) {
        if (busy) return
        busy = true
        message = label
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { action() }.getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "操作失败") } }
            busy = false
            message = if (res.optBoolean("ok")) null else res.optString("error", "操作失败").ifBlank { null }
            if (res.optBoolean("ok")) {
                onOk()
                onChanged()
                refresh()
                loadTrust()
            }
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        loadTrust()
    }

    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (busy) return@rememberLauncherForActivityResult
        busy = true
        message = "正在导入插件包…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = File(appContext.cacheDir, "plugin-import-${System.currentTimeMillis()}.zip")
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("无法读取所选文件")
                    val res = client.call("installZip", JSONObject().put("zip", tmp.path), 30_000)
                    tmp.delete()
                    res
                }.getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "导入失败") }
            }
            busy = false
            message = if (result.optBoolean("ok")) null else result.optString("error", "导入失败")
            if (result.optBoolean("ok")) onChanged()
            refresh()
        }
    }

    val lxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (busy) return@rememberLauncherForActivityResult
        busy = true
        message = "正在导入洛雪脚本…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = File(appContext.cacheDir, "lx-import-${System.currentTimeMillis()}.js")
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("无法读取所选文件")
                    val res = client.call("installLxScript", JSONObject().put("path", tmp.path), 30_000)
                    tmp.delete()
                    res
                }.getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "导入失败") }
            }
            busy = false
            message = if (result.optBoolean("ok")) null else result.optString("error", "导入失败")
            if (result.optBoolean("ok")) onChanged()
            refresh()
        }
    }

    val keyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (busy) return@rememberLauncherForActivityResult
        busy = true
        message = "正在导入公钥…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("无法读取所选文件")
                    val trimmed = raw.trim()
                    val key = if (trimmed.startsWith("{")) {
                        JSONObject(trimmed).optString("publicKey").ifBlank { error("JSON 中缺少 publicKey 字段") }
                    } else {
                        trimmed
                    }
                    client.call("addTrustedKey", JSONObject().put("key", key), 8_000)
                }.getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "导入失败") }
            }
            busy = false
            message = if (result.optBoolean("ok")) null else result.optString("error", "导入失败")
            loadTrust()
        }
    }

    SheetSectionLabel("插件平台")
    Text(
        text = hostStatus,
        color = Tokens.T3,
        fontSize = TypeScale.Meta,
        modifier = Modifier.padding(horizontal = 22.dp, vertical = 2.dp),
    )
    message?.let { notice ->
        Text(
            text = notice,
            color = Tokens.T2,
            fontSize = TypeScale.Meta,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
        )
    }
    val uiContext = LocalContext.current
    val canExactAlarm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        (uiContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.canScheduleExactAlarms() == true
    if (!canExactAlarm) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "精确闹钟未授权",
                color = Tokens.T3,
                fontSize = TypeScale.Meta,
                modifier = Modifier.weight(1f),
            )
            PrimaryPill(
                text = "去开启",
                primary = false,
                enabled = true,
                height = 30.dp,
                fontSize = TypeScale.Meta,
                onClick = {
                    runCatching {
                        uiContext.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:${uiContext.packageName}"),
                            ),
                        )
                    }
                },
            )
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrimaryPill(
            text = "安装示例音源",
            primary = true,
            enabled = !busy,
            height = 32.dp,
            fontSize = TypeScale.Meta,
            onClick = {
                runAction("正在安装示例音源…", { client.call("installSample") })
            },
        )
        PrimaryPill(
            text = "导入 ZIP",
            primary = false,
            enabled = !busy,
            height = 32.dp,
            fontSize = TypeScale.Meta,
            onClick = { zipLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
        )

        PrimaryPill(
            text = "导入洛雪脚本",
            primary = false,
            enabled = !busy,
            height = 32.dp,
            fontSize = TypeScale.Meta,
            onClick = { lxLauncher.launch(arrayOf("application/javascript", "text/javascript", "application/octet-stream", "*/*")) },
        )
        PrimaryPill(
            text = "重启宿主",
            primary = false,
            enabled = !busy && hostRunning,
            height = 32.dp,
            fontSize = TypeScale.Meta,
            onClick = {
                runAction("正在重启宿主…", { client.call("restartHost") }) {
                    logPluginId = null
                    logLines = emptyList()
                }
            },
        )
    }

    if (plugins.isEmpty()) {
        Text(
            text = "尚未安装插件音源",
            color = Tokens.T3,
            fontSize = TypeScale.Caption,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = Space.S),
        )
    }

    plugins.forEach { plugin ->
        val permissionKeys = plugin.permissions + plugin.granted.filter { it !in plugin.permissions }
        var selected by remember(plugin.id, plugin.granted) { mutableStateOf(plugin.granted.toSet()) }
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = plugin.name,
                    color = Tokens.T1,
                    fontSize = TypeScale.Body,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = buildString {
                        append("v${plugin.version} · ${if (plugin.runtime.isBlank()) "quickjs" else plugin.runtime}")
                        append(" · ")
                        append(
                            when (plugin.signatureStatus) {
                                "trusted" -> if (plugin.signatureKeyId.isBlank()) "已验证" else "已验证·${plugin.signatureKeyId}"
                                "untrusted" -> "公钥不受信"
                                else -> "未签名"
                            },
                        )
                    },
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                )
            }
            Text(
                text = buildString {
                    append(if (plugin.enabled) "已启用" else "已停用")
                    if (plugin.enabled) append(if (plugin.loaded) " · 已加载" else " · 未加载")
                    if (!plugin.healthy) append(" · 异常")
                },
                color = if (plugin.healthy) Tokens.T2 else Tokens.Danger,
                fontSize = TypeScale.Meta,
            )
            if (permissionKeys.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                permissionKeys.forEach { key ->
                    val checked = key in selected
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            enabled = plugin.enabled.not() && !busy,
                            onCheckedChange = { value ->
                                selected = if (value) selected + key else selected - key
                            },
                            modifier = Modifier.height(30.dp).width(30.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = permissionLabel(key),
                            color = Tokens.T2,
                            fontSize = TypeScale.Meta,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = key,
                            color = Tokens.T3,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
            if (plugin.enabled) {
                Text(
                    text = "停用后才能调整权限",
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                )
            }
            plugin.lastError?.let { err ->
                Text(
                    text = err,
                    color = Tokens.Danger,
                    fontSize = TypeScale.Meta,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (plugin.enabled) {
                    PrimaryPill(
                        text = "停用",
                        primary = false,
                        enabled = !busy,
                        height = 30.dp,
                        fontSize = TypeScale.Meta,
                        onClick = {
                            runAction("正在停用…", { client.call("disable", JSONObject().put("id", plugin.id)) }) {
                                if (logPluginId == plugin.id) {
                                    logPluginId = null
                                    logLines = emptyList()
                                }
                            }
                        },
                    )
                } else {
                    PrimaryPill(
                        text = "启用",
                        primary = true,
                        enabled = !busy,
                        height = 30.dp,
                        fontSize = TypeScale.Meta,
                        onClick = {
                            runAction("正在启用…", {
                                client.call(
                                    "enable",
                                    JSONObject()
                                        .put("id", plugin.id)
                                        .put("permissions", JSONArray(selected.toList())),
                                )
                            })
                        },
                    )
                }
                PrimaryPill(
                    text = if (previewPluginId == plugin.id) "收起 UI" else "预览 UI",
                    primary = false,
                    enabled = !busy,
                    height = 30.dp,
                    fontSize = TypeScale.Meta,
                    onClick = {
                        if (previewPluginId == plugin.id) {
                            previewPluginId = null
                            previewTree = null
                            previewError = null
                        } else {
                            loadPluginPreview(plugin.id)
                        }
                    },
                )
                PrimaryPill(
                    text = "查看日志",
                    primary = false,
                    enabled = !busy,
                    height = 30.dp,
                    fontSize = TypeScale.Meta,
                    onClick = {
                        if (logPluginId == plugin.id) {
                            logPluginId = null
                            logLines = emptyList()
                        } else {
                            scope.launch {
                                val res = withContext(Dispatchers.IO) { client.call("logs", JSONObject().put("id", plugin.id)) }
                                if (res.optBoolean("ok")) {
                                    val arr = res.optJSONArray("value")
                                    val lines = buildList {
                                        if (arr != null) {
                                            for (i in 0 until arr.length()) {
                                                val o = arr.optJSONObject(i) ?: continue
                                                add("[${o.optString("level")}] ${o.optString("message")}")
                                            }
                                        }
                                    }
                                    logPluginId = plugin.id
                                    logLines = lines.takeLast(20)
                                } else {
                                    message = res.optString("error", "读取日志失败")
                                }
                            }
                        }
                    },
                )
                PrimaryPill(
                    text = "卸载",
                    primary = false,
                    enabled = !busy,
                    height = 30.dp,
                    fontSize = TypeScale.Meta,
                    onClick = {
                        runAction("正在卸载…", {
                            client.call(
                                "uninstall",
                                JSONObject().put("id", plugin.id).put("deleteData", true),
                            )
                        }) {
                            if (logPluginId == plugin.id) {
                                logPluginId = null
                                logLines = emptyList()
                            }
                        }
                    },
                )
            }
            if (logPluginId == plugin.id) {
                Text(
                    text = if (logLines.isEmpty()) "暂无日志" else logLines.joinToString("\n"),
                    color = Tokens.T3,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (previewPluginId == plugin.id) {
                Spacer(Modifier.height(4.dp))
                val err = previewError
                val tree = previewTree
                if (err != null) {
                    Text(text = err, color = Tokens.Danger, fontSize = TypeScale.Meta)
                } else if (tree != null) {
                    PluginUiTree(tree, onEvent = { event ->
                        scope.launch {
                            val handled = withContext(Dispatchers.IO) {
                                client.call(
                                    "invoke",
                                    JSONObject()
                                        .put("id", plugin.id)
                                        .put("method", "ui.event")
                                        .put("params", event),
                                )
                            }
                            if (handled.optBoolean("ok")) {
                                loadPluginPreview(plugin.id)
                            } else if (previewPluginId == plugin.id) {
                                previewError = handled.optString("error", "插件处理 UI 事件失败")
                            }
                        }
                    })
                } else {
                    Text(text = "该插件未提供 UI", color = Tokens.T3, fontSize = TypeScale.Meta)
                }
            }
        }
    }
    fun loadHostUi() {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val slotRes = client.call("renderSlot", JSONObject().put("slot", "settings.plugins"))
                val overlayRes = client.call("renderOverlays")
                Pair(slotRes, overlayRes)
            }
            val slots = result.first.optJSONArray("value")
            val overlays = result.second.optJSONArray("value")
            slotMounts = (0 until (slots?.length() ?: 0)).mapNotNull { runCatching { slots!!.getJSONObject(it) }.getOrNull() }
            overlayMounts = (0 until (overlays?.length() ?: 0)).mapNotNull { runCatching { overlays!!.getJSONObject(it) }.getOrNull() }
        }
    }

    LaunchedEffect(plugins, hostRunning) { loadHostUi() }

    Spacer(Modifier.height(Space.M))
    if (overlayMounts.isNotEmpty()) {
        Text(text = "插件浮层", color = Tokens.T2, fontSize = TypeScale.Meta, fontWeight = FontWeight.Medium)
        overlayMounts.forEach { mount ->
            val pid = mount.optString("pluginId")
            val overlay = mount.optString("overlay")
            val key = "$pid:$overlay"
            if (key !in hiddenOverlays) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "插件 · ${mount.optString("pluginName", pid)}",
                        color = Tokens.T3,
                        fontSize = 10.sp,
                        modifier = Modifier.weight(1f),
                    )
                    PrimaryPill(
                        text = "关闭",
                        onClick = { hiddenOverlays = hiddenOverlays + key },
                        primary = false,
                        enabled = true,
                        height = 26.dp,
                    )
                }
                mount.optJSONObject("tree")?.let { tree ->
                    PluginUiTree(tree) { event ->
                        scope.launch {
                            val handled = withContext(Dispatchers.IO) {
                                client.call(
                                    "invoke",
                                    JSONObject()
                                        .put("id", pid)
                                        .put("method", "ui.event")
                                        .put("params", event.put("overlay", overlay)),
                                )
                            }
                            if (handled.optBoolean("ok")) loadHostUi()
                        }
                    }
                }
            }
        }
    }
    if (slotMounts.isNotEmpty()) {
        Text(
            text = "插件插槽",
            color = Tokens.T2,
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 10.dp),
        )
        slotMounts.forEach { mount ->
            val pid = mount.optString("pluginId")
            Text(
                text = "插件 · ${mount.optString("pluginName", pid)} · settings.plugins",
                color = Tokens.T3,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
            mount.optJSONObject("tree")?.let { tree ->
                PluginUiTree(tree) { event ->
                    scope.launch {
                        val handled = withContext(Dispatchers.IO) {
                            client.call(
                                "invoke",
                                JSONObject()
                                    .put("id", pid)
                                    .put("method", "ui.event")
                                    .put("params", event.put("slot", "settings.plugins")),
                            )
                        }
                        if (handled.optBoolean("ok")) loadHostUi()
                    }
                }
            }
        }
    }
    Text(
        text = "签名信任",
        color = Tokens.T2,
        fontSize = TypeScale.Meta,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 2.dp),
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrimaryPill(
            text = "导入公钥",
            primary = false,
            enabled = !busy,
            height = 32.dp,
            fontSize = TypeScale.Meta,
            onClick = {
                keyLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
            },
        )
        PrimaryPill(
            text = if (requireSignature) "要求签名：已开启" else "要求签名：已关闭",
            primary = false,
            enabled = !busy,
            height = 32.dp,
            fontSize = TypeScale.Meta,
            onClick = {
                runAction("正在更新签名策略…", {
                    client.call("setRequireSignature", JSONObject().put("require", !requireSignature), 8_000)
                })
            },
        )
    }
    if (trustedKeys.isEmpty()) {
        Text(
            text = "尚未添加受信公钥。",
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
        )
    } else {
        trustedKeys.forEach { key ->
            val short = if (key.length > 16) "${key.take(8)}…${key.takeLast(8)}" else key
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = short,
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    modifier = Modifier.weight(1f),
                )
                PrimaryPill(
                    text = "移除",
                    primary = false,
                    enabled = !busy,
                    height = 30.dp,
                    fontSize = TypeScale.Meta,
                    onClick = {
                        runAction("正在移除公钥…", {
                            client.call("removeTrustedKey", JSONObject().put("key", key), 8_000)
                        })
                    },
                )
            }
        }
    }
    Spacer(Modifier.height(Space.M))
}