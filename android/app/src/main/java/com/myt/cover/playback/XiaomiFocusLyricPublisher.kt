package com.myt.cover.playback

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import com.myt.cover.MainActivity
import com.myt.cover.R
import com.myt.cover.notify.NotificationHelper
import org.lsposed.hiddenapibypass.HiddenApiBypass

/** 锁屏歌词发布口：控制器只依赖此接口，便于以后替换/测试。 */
interface XiaomiFocusLyricSink {
    fun isAvailable(): Boolean
    fun publish(frame: XiaomiFocusLyricFrame): Boolean
    fun cancel()
}

/**
 * 发布 HyperOS 锁屏歌词通知（不依赖 Root / Shizuku）：
 * - HyperOS 1（protocol 1）：发普通常驻歌词通知，由通知栏直接显示；
 * - HyperOS 2+：`miui.focus.param` FocusTemplateV3（`aodTitle` + 超级岛文本）。
 * 普通 Android / MIUI 不发通知，避免重复通知卡片。
 */
class XiaomiFocusLyricPublisher(context: Context) : XiaomiFocusLyricSink {
    private val app = context.applicationContext
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val gate = XiaomiAurogonNetworkGate(app)
    private val protocol: XiaomiFocusProtocol by lazy { detectProtocol() }
    private var channelReady = false

    override fun isAvailable(): Boolean = protocol != XiaomiFocusProtocol.NONE && NotificationHelper.canPost(app)

    @SuppressLint("MissingPermission")
    @Synchronized
    override fun publish(frame: XiaomiFocusLyricFrame): Boolean {
        if (!isAvailable()) return false
        val nm = manager ?: return false
        val notification = try {
            ensureChannel(nm)
            when (protocol) {
                XiaomiFocusProtocol.LEGACY_REMOTE_VIEWS -> buildLegacyNotification(frame)
                XiaomiFocusProtocol.FOCUS_TEMPLATE_V3 -> buildV3Notification(frame)
                XiaomiFocusProtocol.NONE -> return false
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Unable to build lockscreen lyric notification", error)
            return false
        }
        // XMSF 校验旁路只用于 FocusTemplateV3；旧版 RemoteViews 协议直接由 SystemUI 读取。
        val gated = protocol == XiaomiFocusProtocol.FOCUS_TEMPLATE_V3 && gate.setXmsfBlocked(true)
        return try {
            nm.notify(XiaomiFocusLyricRules.NOTIFICATION_ID, notification)
            if (gated) {
                try {
                    Thread.sleep(XMSF_VALIDATION_WINDOW_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
            true
        } catch (error: Throwable) {
            Log.w(TAG, "Unable to publish lockscreen lyric notification", error)
            false
        } finally {
            if (gated) gate.restoreIfNeeded()
        }
    }

    @Synchronized
    override fun cancel() {
        runCatching { manager?.cancel(XiaomiFocusLyricRules.NOTIFICATION_ID) }
        gate.restoreIfNeeded()
    }

    private fun ensureChannel(nm: NotificationManager) {
        val existing = nm.getNotificationChannel(XiaomiFocusLyricRules.CHANNEL_ID)
        if (channelReady && existing?.name?.toString() == "锁屏歌词") return
        // 早期版本渠道名是「息屏歌词」；部分 HyperOS 机型不会覆盖已存在渠道的名称，删掉重建一次。
        if (existing != null && existing.name?.toString() != "锁屏歌词") {
            nm.deleteNotificationChannel(XiaomiFocusLyricRules.CHANNEL_ID)
        }
        val channel = NotificationChannel(
            XiaomiFocusLyricRules.CHANNEL_ID,
            "锁屏歌词",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "锁屏与通知栏显示当前歌词"
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(channel)
        channelReady = true
    }

    private fun buildV3Notification(frame: XiaomiFocusLyricFrame): Notification {
        val payload = XiaomiFocusLyricRules.buildFocusPayload(frame)
        val logo = Icon.createWithResource(app, R.drawable.ic_launcher_foreground)
        val pictures = Bundle().apply {
            putParcelable(XiaomiFocusLyricRules.LOGO_KEY, logo)
            putParcelable(XiaomiFocusLyricRules.PRIMARY_IMAGE_KEY, logo)
            putParcelable(XiaomiFocusLyricRules.SECONDARY_IMAGE_KEY, logo)
        }
        val extras = Bundle().apply {
            putString(XiaomiFocusLyricRules.FOCUS_PARAM, payload)
            putBundle(XiaomiFocusLyricRules.FOCUS_PICS, pictures)
            putBoolean(KEY_UPDATE_NO_FLOAT, true)
            putBoolean(KEY_FIRST_FLOAT, false)
            putBoolean(KEY_ENABLE_FLOAT, false)
        }
        val open = PendingIntent.getActivity(
            app,
            XiaomiFocusLyricRules.NOTIFICATION_ID,
            Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = frame.currentLine.ifBlank { frame.trackTitle }.ifBlank { frame.stationName }.ifBlank { "正在播放" }
        val text = listOf(frame.trackTitle, frame.artist)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" · ")
            .ifBlank { frame.stationName }
        return Notification.Builder(app, XiaomiFocusLyricRules.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_subtitle)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setAutoCancel(false)
            .setColorized(false)
            .addExtras(extras)
            .build()
    }

    private fun buildLegacyNotification(frame: XiaomiFocusLyricFrame): Notification {
        val heading = legacyHeading(frame)
        val current = XiaomiFocusLyricRules.clip(frame.currentLine, XiaomiFocusLyricRules.LINE_MAX_CHARS)
            .ifBlank { heading }
        val next = XiaomiFocusLyricRules.clip(frame.nextLine, XiaomiFocusLyricRules.LINE_MAX_CHARS)
        // 免 Root 方案：HyperOS 1 会剥离/屏蔽非白名单应用的 miui.focus.* 附加字段，
        // 因此这里发普通常驻通知，由通知栏与锁屏直接渲染歌词，不再挂 Focus extras。
        val open = PendingIntent.getActivity(
            app,
            XiaomiFocusLyricRules.NOTIFICATION_ID,
            Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val style = Notification.BigTextStyle()
            .setBigContentTitle(current)
            .bigText(listOf(current, next).filter { it.isNotBlank() }.distinctBy { it.lowercase() }.joinToString("\n"))
        return Notification.Builder(app, XiaomiFocusLyricRules.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_subtitle)
            .setContentTitle(current)
            .setContentText(heading)
            .setStyle(style)
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setAutoCancel(false)
            .setColorized(false)
            // 独立分组，避免被 HyperOS 与同应用的插件/前台服务通知自动折叠成「MyTranscript」摘要卡。
            .setGroup("myt_lock_lyrics")
            .build()
    }

    private fun legacyHeading(frame: XiaomiFocusLyricFrame): String {
        val title = XiaomiFocusLyricRules.legacyTitleText(frame)
        val subtitle = XiaomiFocusLyricRules.legacySubtitleText(frame)
        return listOf(title, subtitle)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" · ")
            .let { XiaomiFocusLyricRules.clip(it, 48) }
    }

    private fun detectProtocol(): XiaomiFocusProtocol {
        val protocolSetting = runCatching {
            Settings.System.getInt(app.contentResolver, XiaomiFocusLyricRules.FOCUS_PROTOCOL_SETTING, 0)
        }.getOrDefault(0)
        val osVersion = readHyperOsVersionName()
        val resolved = XiaomiFocusLyricRules.resolveFocusProtocol(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            incremental = Build.VERSION.INCREMENTAL.orEmpty(),
            display = Build.DISPLAY.orEmpty(),
            osVersionName = osVersion,
            protocolSetting = protocolSetting,
        )
        Log.i(TAG, "HyperOS focus protocol=$resolved setting=$protocolSetting os=$osVersion")
        return resolved
    }

    private fun readHyperOsVersionName(): String {
        if (Build.VERSION.SDK_INT < 28) return ""
        return runCatching {
            HiddenApiBypass.invoke(
                Class.forName("android.os.SystemProperties"),
                null,
                "get",
                "ro.mi.os.version.name",
                "",
            ) as? String ?: ""
        }.getOrDefault("")
    }

    companion object {
        private const val TAG = "XiaomiAodLyrics"
        private const val XMSF_VALIDATION_WINDOW_MS = 220L
        private const val KEY_UPDATE_NO_FLOAT = "miui.island.updateNoFloat"
        private const val KEY_FIRST_FLOAT = "miui.island.firstFloat"
        private const val KEY_ENABLE_FLOAT = "miui.enableFloat"
    }
}
