package com.myt.cover.plugin

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * 精确闹钟唤醒：按 Rust 侧返回的下一周期定时器时间，用 AlarmManager 精确唤醒
 * :plugin_host 推送后台触发器；系统不支持精确闹钟时退化为非精确唤醒。
 */
object PluginTriggerAlarm {
    private const val REQUEST_CODE = 0x504C
    private const val FALLBACK_MS = 15 * 60 * 1000L
    private val io = Executors.newSingleThreadExecutor()

    fun schedule(context: Context) {
        val app = context.applicationContext
        io.execute {
            val delay = runCatching {
                val response = PluginHostClient(app).call("nextTriggerDue", JSONObject(), 8_000)
                val due = if (response.optBoolean("ok")) response.optLong("value", 0L) else 0L
                val now = System.currentTimeMillis()
                if (due > now) (due - now).coerceAtLeast(1_000L) else FALLBACK_MS
            }.getOrDefault(FALLBACK_MS)
            arm(app, System.currentTimeMillis() + delay)
        }
    }

    private fun arm(context: Context, atMs: Long) {
        runCatching {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, PluginTriggerAlarmReceiver::class.java)
            val pending = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()
            if (exact) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
            } else {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
            }
        }
    }
}

class PluginTriggerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        val app = context.applicationContext
        Thread({
            try {
                runCatching {
                    PluginHostClient(app).call("pumpTriggers", JSONObject(), 20_000)
                }
                PluginTriggerAlarm.schedule(app)
            } finally {
                pending.finish()
            }
        }, "plugin-trigger-alarm").start()
    }
}
