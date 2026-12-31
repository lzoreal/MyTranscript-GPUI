package com.myt.cover.plugin

import android.app.NotificationManager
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 独立进程插件宿主：AndroidManifest 中声明 android:process=":plugin_host"。
 * 进程内运行共享 Rust 插件管理器与 QuickJS 会话（mt-plugin-android + mt-plugin-embedded），
 * 主进程只通过 Messenger 请求代理能力，插件 JS 不能直接接触主进程内存。
 */
class PluginHostService : Service() {
    private var started = false

    /**
     * 插件调用线程池：每个插件在 Rust 侧有独立 worker，但取链/歌词/歌单/扫码请求会同步阻塞很长时间。
     * 全部压在 Service 主线程会让不同插件互相排队（例如歌词请求挡住下一首取链），这里按调用并发分发。
     */
    private val callExecutor = Executors.newFixedThreadPool(CALL_THREADS) { runnable ->
        Thread(runnable, "mt-plugin-call-${callThreadSeq.incrementAndGet()}").apply { isDaemon = true }
    }

    private val handler = Handler(Looper.getMainLooper()) { msg ->
        if (msg.what == MSG_CALL) {
            val method = msg.data.getString("method").orEmpty()
            val args = runCatching { JSONObject(msg.data.getString("args").orEmpty().ifBlank { "{}" }) }
                .getOrDefault(JSONObject())
            val requestId = msg.arg1
            val replyTo = msg.replyTo
            // 只在主线程做消息拆包，真正的插件/网络调用放到独立线程，避免整个宿主被单次慢请求堵住。
            callExecutor.execute {
                val out = runCatching { dispatch(method, args) }
                    .getOrElse { errorJson(it.message ?: "插件宿主调用失败") }
                val reply = Message.obtain(null, MSG_REPLY).apply {
                    arg1 = requestId
                    data = Bundle().apply { putString("json", out) }
                }
                runCatching { replyTo?.send(reply) }
            }
            true
        } else {
            false
        }
    }

    private val messenger = Messenger(handler)

    private val triggerPump = object : Runnable {
        override fun run() {
            if (!started) return
            // 时钟在服务主线程排期，实际插件触发器执行也放到调用线程池，别让后台触发堵住主线程收包。
            handler.postDelayed(this, TRIGGER_PUMP_MS)
            callExecutor.execute { runCatching { PluginPlatformBridge.nativePumpTriggers(0L) } }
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
        // 插件宿主是被主进程 bindService(BIND_AUTO_CREATE) 拉起的绑定服务，不需要常驻前台通知；
        // 后台定时触发器由 AlarmManager + WorkManager 唤醒（见 PluginTriggerAlarm / PluginTriggerWorker），
        // 这里顺手清掉旧版遗留的「插件平台运行中」通知与渠道。
        clearLegacyForegroundNotification()
        handler.postDelayed(triggerPump, TRIGGER_PUMP_MS)
        PluginTriggerAlarm.schedule(this)
    }

    private fun clearLegacyForegroundNotification() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.cancel(NOTIFICATION_ID) }
        runCatching { manager.deleteNotificationChannel(CHANNEL_ID) }
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        handler.removeCallbacks(triggerPump)
        callExecutor.shutdownNow()
        runCatching { PluginPlatformBridge.nativeShutdown() }
        super.onDestroy()
    }

    private fun dispatch(method: String, args: JSONObject): String = when (method) {
        "status" -> startStatusJson()
        "list" -> PluginPlatformBridge.nativeList()
        "installSample" -> PluginPlatformBridge.nativeInstallSample()
        "installMusicHome" -> PluginPlatformBridge.nativeInstallMusicHome()
        "installDir" -> PluginPlatformBridge.nativeInstallDir(args.getString("dir"))
        "installZip" -> PluginPlatformBridge.nativeInstallZip(args.getString("zip"))
        "installLxScript" -> PluginPlatformBridge.nativeInstallLxScript(args.getString("path"))
        "installBuiltinLxScript" -> PluginPlatformBridge.nativeInstallBuiltinLxScript()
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
        "renderSlot" -> PluginPlatformBridge.nativeRenderSlot(
            args.getString("slot"),
            args.optJSONObject("params")?.toString() ?: "{}",
        )
        "renderOverlays" -> PluginPlatformBridge.nativeRenderOverlays()
        "logs" -> PluginPlatformBridge.nativeLogs(args.getString("id"))
        "clearLogs" -> PluginPlatformBridge.nativeClearLogs(args.getString("id"))
        "restartHost" -> PluginPlatformBridge.nativeRestartHost()
        "updateCapabilities" -> PluginPlatformBridge.nativeUpdateCapabilities(
            args.optJSONObject("snapshot")?.toString() ?: "{}",
        )
        "drainCommands" -> PluginPlatformBridge.nativeDrainCommands()
        "pumpTriggers" -> PluginPlatformBridge.nativePumpTriggers(args.optLong("nowMs", 0L))
        "nextTriggerDue" -> PluginPlatformBridge.nativeNextTriggerDueMs()
        "trustPolicy" -> PluginPlatformBridge.nativeTrustPolicy()
        "setRequireSignature" -> PluginPlatformBridge.nativeSetRequireSignature(args.optBoolean("require", false))
        "addTrustedKey" -> PluginPlatformBridge.nativeAddTrustedKey(args.getString("key"))
        "removeTrustedKey" -> PluginPlatformBridge.nativeRemoveTrustedKey(args.getString("key"))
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
        private const val CHANNEL_ID = "plugin_host"
        private const val NOTIFICATION_ID = 0x504C
        private const val CALL_THREADS = 6
        private val callThreadSeq = AtomicInteger(0)
        @Volatile
        private var lastStart: String = ""
        @Suppress("unused")
        private fun emptyArray(): JSONArray = JSONArray()
    }
}