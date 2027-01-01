package com.myt.cover.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.myt.cover.MainActivity
import com.myt.cover.R

/** 系统通知：新单集提醒（渠道一次创建、按节目合并、无权限静默跳过）。 */
object NotificationHelper {
    const val CHANNEL_NEW_EPISODES = "new_episodes"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_NEW_EPISODES) != null) return
        val channel = NotificationChannel(
            CHANNEL_NEW_EPISODES,
            "新单集",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "订阅的播客有新单集时提醒"
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun notifyNewEpisodes(context: Context, showName: String, titles: List<String>) {
        if (titles.isEmpty() || !canPost(context)) return
        ensureChannel(context)
        val app = context.applicationContext
        val open = PendingIntent.getActivity(
            app,
            2000,
            Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_inbox", true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (titles.size == 1) "$showName：${titles.first()}" else "$showName · ${titles.size} 个新单集"
        val text = if (titles.size == 1) "新单集已更新" else titles.take(3).joinToString("\n")
        val style = if (titles.size == 1) {
            NotificationCompat.BigTextStyle().bigText(titles.first())
        } else {
            NotificationCompat.InboxStyle().also { st -> titles.take(5).forEach { st.addLine(it) } }
        }
        val notification = NotificationCompat.Builder(app, CHANNEL_NEW_EPISODES)
            .setSmallIcon(R.drawable.ic_stat_subtitle)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(style)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val id = 2000 + (showName.hashCode() and 0x0FFF)
        runCatching { NotificationManagerCompat.from(app).notify(id, notification) }
    }
}
