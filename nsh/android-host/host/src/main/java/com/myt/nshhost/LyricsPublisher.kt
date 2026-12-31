package com.myt.nshhost

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log

data class LyricPublishResult(val published: Boolean, val protocol: String, val reason: String = "")

/**
 * Publishes the current lyric line to the lock screen / AOD / dynamic island through Xiaomi's
 * HyperOS focus notification protocol (same payload as the old Android app):
 * - HyperOS 1 (protocol 1): a regular ongoing BigText notification;
 * - HyperOS 2+: `miui.focus.param` FocusTemplateV3 (aodTitle + super island text).
 *
 * Not ported on purpose: the old app's XMSF validation bypass (HiddenApiBypass + blocking
 * `com.xiaomi.xmsf` during notify). It relied on hidden APIs and tampering with another package.
 * Without it HyperOS 2 may ignore the focus layout for apps not on its allow list; the
 * notification itself is still posted. Other Android vendors get no lyric notification here:
 * their lock screen media controls read the MediaSession metadata published by PlaybackService.
 */
class LyricsPublisher(context: Context) {
    private val app = context.applicationContext
    private val manager: NotificationManager? = app.getSystemService(NotificationManager::class.java)
    val protocol: XiaomiFocusProtocol by lazy { detectProtocol() }
    private var channelReady = false

    fun protocolName(): String = when (protocol) {
        XiaomiFocusProtocol.NONE -> "none"
        XiaomiFocusProtocol.LEGACY_REMOTE_VIEWS -> "legacy"
        XiaomiFocusProtocol.FOCUS_TEMPLATE_V3 -> "focus_v3"
    }

    fun isHyperOs(): Boolean = protocol != XiaomiFocusProtocol.NONE

    fun isAvailable(): Boolean = protocol != XiaomiFocusProtocol.NONE && canPost(app)

    fun status(): Map<String, Any?> = mapOf(
        "protocol" to protocolName(),
        "hyperOs" to isHyperOs(),
        "available" to isAvailable(),
        "notificationPermission" to (if (canPost(app)) "granted" else "denied"),
    )

    @Synchronized
    fun publish(frame: LyricFrame): LyricPublishResult {
        val proto = protocolName()
        if (protocol == XiaomiFocusProtocol.NONE) {
            return LyricPublishResult(false, proto, "not_hyperos")
        }
        if (!canPost(app)) {
            return LyricPublishResult(false, proto, "no_notification_permission")
        }
        val nm = manager ?: return LyricPublishResult(false, proto, "no_notification_manager")
        val notification = try {
            ensureChannel(nm)
            when (protocol) {
                XiaomiFocusProtocol.LEGACY_REMOTE_VIEWS -> buildLegacyNotification(frame)
                XiaomiFocusProtocol.FOCUS_TEMPLATE_V3 -> buildV3Notification(frame)
                XiaomiFocusProtocol.NONE -> return LyricPublishResult(false, proto, "not_hyperos")
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Unable to build lyric notification", error)
            return LyricPublishResult(false, proto, "build_failed")
        }
        return try {
            nm.notify(HostLyricRules.NOTIFICATION_ID, notification)
            LyricPublishResult(
                published = true,
                protocol = proto,
                reason = if (protocol == XiaomiFocusProtocol.FOCUS_TEMPLATE_V3) "focus_v3_whitelist_dependent" else "ok",
            )
        } catch (error: Throwable) {
            Log.w(TAG, "Unable to publish lyric notification", error)
            LyricPublishResult(false, proto, "notify_failed")
        }
    }

    @Synchronized
    fun cancel() {
        runCatching { manager?.cancel(HostLyricRules.NOTIFICATION_ID) }
    }

    private fun ensureChannel(nm: NotificationManager) {
        val existing = nm.getNotificationChannel(HostLyricRules.CHANNEL_ID)
        if (channelReady && existing?.name?.toString() == CHANNEL_NAME) return
        if (existing != null && existing.name?.toString() != CHANNEL_NAME) {
            nm.deleteNotificationChannel(HostLyricRules.CHANNEL_ID)
        }
        val channel = NotificationChannel(
            HostLyricRules.CHANNEL_ID,
            CHANNEL_NAME,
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

    private fun buildV3Notification(frame: LyricFrame): Notification {
        val payload = HostLyricRules.buildFocusPayload(frame)
        val logo = Icon.createWithResource(app, resId("ic_stat_myt", "drawable"))
        val pictures = Bundle().apply {
            putParcelable(HostLyricRules.LOGO_KEY, logo)
            putParcelable(HostLyricRules.PRIMARY_IMAGE_KEY, logo)
            putParcelable(HostLyricRules.SECONDARY_IMAGE_KEY, logo)
        }
        val extras = Bundle().apply {
            putString(HostLyricRules.FOCUS_PARAM, payload)
            putBundle(HostLyricRules.FOCUS_PICS, pictures)
            putBoolean(KEY_UPDATE_NO_FLOAT, true)
            putBoolean(KEY_FIRST_FLOAT, false)
            putBoolean(KEY_ENABLE_FLOAT, false)
        }
        val title = frame.currentLine.ifBlank { frame.trackTitle }.ifBlank { frame.stationName }.ifBlank { "正在播放" }
        val text = listOf(frame.trackTitle, frame.artist)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" · ")
            .ifBlank { frame.stationName }
        return Notification.Builder(app, HostLyricRules.CHANNEL_ID)
            .setSmallIcon(resId("ic_stat_myt", "drawable"))
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppPending())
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

    private fun buildLegacyNotification(frame: LyricFrame): Notification {
        val heading = HostLyricRules.legacyHeading(frame)
        val current = HostLyricRules.clip(frame.currentLine, HostLyricRules.LINE_MAX_CHARS).ifBlank { heading }
        val next = HostLyricRules.clip(frame.nextLine, HostLyricRules.LINE_MAX_CHARS)
        val style = Notification.BigTextStyle()
            .setBigContentTitle(current)
            .bigText(listOf(current, next).filter { it.isNotBlank() }.distinctBy { it.lowercase() }.joinToString("\n"))
        return Notification.Builder(app, HostLyricRules.CHANNEL_ID)
            .setSmallIcon(resId("ic_stat_myt", "drawable"))
            .setContentTitle(current)
            .setContentText(heading)
            .setStyle(style)
            .setContentIntent(openAppPending())
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setAutoCancel(false)
            .setColorized(false)
            // Own group so HyperOS does not fold it into a summary card with the media notification.
            .setGroup("myt_lock_lyrics")
            .build()
    }

    private fun openAppPending(): PendingIntent {
        val launch = app.packageManager.getLaunchIntentForPackage(app.packageName)
            ?: android.content.Intent().setClassName(app.packageName, "com.longbridge.nsh.AppActivity")
        launch.addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            app,
            HostLyricRules.NOTIFICATION_ID,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun detectProtocol(): XiaomiFocusProtocol {
        val protocolSetting = runCatching {
            Settings.System.getInt(app.contentResolver, HostLyricRules.FOCUS_PROTOCOL_SETTING, 0)
        }.getOrDefault(0)
        val osVersion = readHyperOsVersionName()
        val resolved = HostLyricRules.resolveFocusProtocol(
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

    /**
     * Reads `ro.mi.os.version.name`. Not using HiddenApiBypass: on builds where the reflection is
     * blocked it falls back to the build fingerprint (HyperOS builds carry "OS..." / "HYPEROS").
     */
    private fun readHyperOsVersionName(): String {
        val viaProperty = runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val get = clazz.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, "ro.mi.os.version.name", "") as? String).orEmpty()
        }.getOrDefault("")
        if (viaProperty.isNotBlank()) return viaProperty
        val display = Build.DISPLAY.orEmpty().trim().uppercase()
        val incremental = Build.VERSION.INCREMENTAL.orEmpty().trim().uppercase()
        val combined = "$incremental $display"
        return if (combined.contains("HYPEROS") || display.startsWith("OS") || incremental.startsWith("OS")) "OS" else ""
    }

    private fun resId(name: String, type: String): Int = app.resources.getIdentifier(name, type, app.packageName)

    companion object {
        private const val TAG = "MytHostLyrics"
        private const val CHANNEL_NAME = "锁屏歌词"
        private const val KEY_UPDATE_NO_FLOAT = "miui.island.updateNoFloat"
        private const val KEY_FIRST_FLOAT = "miui.island.firstFloat"
        private const val KEY_ENABLE_FLOAT = "miui.enableFloat"

        fun canPost(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
}
