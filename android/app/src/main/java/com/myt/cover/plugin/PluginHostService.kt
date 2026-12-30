package com.myt.cover.plugin

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 独立进程插件宿主：AndroidManifest 中声明 android:process=":plugin_host"。
 * 进程内运行共享 Rust 插件管理器与 QuickJS 会话（mt-plugin-android + mt-plugin-embedded），
 * 主进程只通过 Messenger 请求代理能力，插件 JS 不能直接接触主进程内存。
 */
class PluginHostService : Service() {
    private var started = false

    private val handler = Handler(Looper.getMainLooper()) { msg ->
        if (msg.what == MSG_CALL) {
            val method = msg.data.getString("method").orEmpty()
            val args = runCatching { JSONObject(msg.data.getString("args").orEmpty().ifBlank { "{}" }) }
                .getOrDefault(JSONObject())
            val out = runCatching { dispatch(method, args) }
                .getOrElse { errorJson(it.message ?: "插件宿主调用失败") }
            val reply = Message.obtain(null, MSG_REPLY).apply {
                arg1 = msg.arg1
                data = Bundle().apply { putString("json", out) }
            }
            runCatching { msg.replyTo?.send(reply) }
            true
        } else {
            false
        }
    }

    private val messenger = Messenger(handler)

    private val triggerPump = object : Runnable {
        override fun run() {
            if (!started) return
            runCatching { PluginPlatformBridge.nativePumpTriggers(0L) }
            handler.postDelayed(this, TRIGGER_PUMP_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val root = File(filesDir, "plugin-platform").apply { mkdirs() }
        val pluginsDir = File(root, "packages").apply { mkdirs() }
        val dataDir = File(root, "data").apply { mkdirs() }
        val legacyDir = File(filesDir, "plugins")
        val start = runCatching {
            PluginPlatformBridge.nativeStart(applicationContext, pluginsDir.path, dataDir.path, legacyDir.path)
        }.getOrElse { errorJson("加载插件平台失败：${it.message}") }
        started = true
        // 保留启动结果供 hostStatus 查询；失败不阻止 Service 存活，后续调用会返回明确错误。
        lastStart = start
        handler.postDelayed(triggerPump, TRIGGER_PUMP_MS)
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        handler.removeCallbacks(triggerPump)
        runCatching { PluginPlatformBridge.nativeShutdown() }
        super.onDestroy()
    }

    private fun dispatch(method: String, args: JSONObject): String = when (method) {
        "status" -> startStatusJson()
        "list" -> PluginPlatformBridge.nativeList()
        "installSample" -> PluginPlatformBridge.nativeInstallSample()
        "installDir" -> PluginPlatformBridge.nativeInstallDir(args.getString("dir"))
        "installZip" -> PluginPlatformBridge.nativeInstallZip(args.getString("zip"))
        "enable" -> PluginPlatformBridge.nativeEnable(
            args.getString("id"),
            args.optJSONArray("permissions")?.toString() ?: "[]",
        )
        "disable" -> PluginPlatformBridge.nativeDisable(args.getString("id"))
        "updatePermissions" -> PluginPlatformBridge.nativeUpdatePermissions(
            args.getString("id"),
            args.optJSONArray("permissions")?.toString() ?: "[]",
        )
        "uninstall" -> PluginPlatformBridge.nativeUninstall(
            args.getString("id"),
            args.optBoolean("deleteData", true),
        )
        "invoke" -> PluginPlatformBridge.nativeInvoke(
            args.getString("id"),
            args.getString("method"),
            args.optJSONObject("params")?.toString() ?: "{}",
        )
        "renderUi" -> PluginPlatformBridge.nativeRenderUi(
            args.getString("id"),
            args.optJSONObject("params")?.toString() ?: "{}",
        )
        "logs" -> PluginPlatformBridge.nativeLogs(args.getString("id"))
        "clearLogs" -> PluginPlatformBridge.nativeClearLogs(args.getString("id"))
        "restartHost" -> PluginPlatformBridge.nativeRestartHost()
        "updateCapabilities" -> PluginPlatformBridge.nativeUpdateCapabilities(
            args.optJSONObject("snapshot")?.toString() ?: "{}",
        )
        "drainCommands" -> PluginPlatformBridge.nativeDrainCommands()
        "pumpTriggers" -> PluginPlatformBridge.nativePumpTriggers(args.optLong("nowMs", 0L))
        "emitEvent" -> PluginPlatformBridge.nativeEmitEvent(
            args.getString("topic"),
            args.optJSONObject("payload")?.toString() ?: "{}",
        )
        else -> errorJson("未知插件宿主方法：$method")
    }

    private fun startStatusJson(): String {
        val hostRunning = runCatching { PluginPlatformBridge.nativeHostRunning() }.getOrDefault(false)
        val start = runCatching { JSONObject(lastStart) }.getOrNull()
        return JSONObject()
            .put("ok", true)
            .put(
                "value",
                JSONObject()
                    .put("started", started)
                    .put("hostRunning", hostRunning)
                    .put("startError", start?.optString("error") ?: start?.optString("startError"))
                    .put("abi", PluginPlatformBridge.nativeAbiVersion()),
            )
            .toString()
    }

    private fun errorJson(message: String): String =
        JSONObject().put("ok", false).put("error", message).toString()

    companion object {
        const val MSG_CALL = 1
        const val MSG_REPLY = 2
        private const val TRIGGER_PUMP_MS = 15_000L
        @Volatile
        private var lastStart: String = ""
        @Suppress("unused")
        private fun emptyArray(): JSONArray = JSONArray()
    }
}