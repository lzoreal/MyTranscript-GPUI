package com.myt.cover.plugin

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 主进程侧插件平台客户端：绑定 :plugin_host Service，通过 Messenger 发送 JSON 请求。
 * 所有调用都是带超时的同步调用，UI 层应放在 IO 线程执行。
 */
class PluginHostClient(context: Context) {
    private val app = context.applicationContext
    private val lock = java.lang.Object()
    private var remote: Messenger? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            synchronized(lock) {
                remote = service?.let { Messenger(it) }
                lock.notifyAll()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            synchronized(lock) { remote = null }
        }
    }

    private fun ensureBound() {
        synchronized(lock) {
            if (remote != null) return
            val intent = Intent(app, PluginHostService::class.java)
            runCatching { app.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
        }
        // 首次绑定是异步的：短暂等待服务连接，避免后台 Worker / 冷启动首个调用直接失败。
        val deadline = System.currentTimeMillis() + BIND_WAIT_MS
        synchronized(lock) {
            while (remote == null && System.currentTimeMillis() < deadline) {
                runCatching { lock.wait(100) }
            }
        }
    }

    fun call(method: String, args: JSONObject = JSONObject(), timeoutMs: Long = 15_000): JSONObject {
        ensureBound()
        val latches = HashMap<Int, CountDownLatch>()
        val responses = HashMap<Int, String>()
        val replyHandler = Handler(Looper.getMainLooper()) { msg ->
            if (msg.what == PluginHostService.MSG_REPLY) {
                val id = msg.arg1
                val json = msg.data?.getString("json").orEmpty()
                synchronized(latches) {
                    responses[id] = json
                    latches[id]?.countDown()
                }
            }
            true
        }
        val replyMessenger = Messenger(replyHandler)
        val id = nextId()
        val latch = CountDownLatch(1)
        synchronized(latches) { latches[id] = latch }
        val request = Message.obtain(null, PluginHostService.MSG_CALL).apply {
            arg1 = id
            replyTo = replyMessenger
            data = Bundle().apply {
                putString("method", method)
                putString("args", args.toString())
            }
        }
        val target = synchronized(lock) { remote }
            ?: return error("插件宿主服务未连接")
        return try {
            target.send(request)
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                error("插件宿主响应超时")
            } else {
                val raw = synchronized(latches) { responses.remove(id) }.orEmpty()
                if (raw.isBlank()) error("插件宿主返回为空") else JSONObject(raw)
            }
        } catch (t: Throwable) {
            error(t.message ?: "插件宿主调用失败")
        } finally {
            synchronized(latches) { latches.remove(id) }
        }
    }

    private fun error(message: String): JSONObject =
        JSONObject().put("ok", false).put("error", message)

    companion object {
        private const val BIND_WAIT_MS = 3_000L
        private var seq = 0
        private fun nextId(): Int = synchronized(this) { ++seq }

        @Volatile
        private var shared: PluginHostClient? = null

        fun shared(context: Context): PluginHostClient =
            shared ?: synchronized(this) {
                shared ?: PluginHostClient(context).also { shared = it }
            }
    }
}