package com.myt.nshhost

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log

/**
 * Host-side controller for the system floating subtitle overlay.
 *
 * Source of truth for the switch is the host store (`overlay_enabled_v1`): the app toggles it
 * through `myt.android.overlay.setEnabled`, reads it back via `myt.android.overlay.status`, and
 * the host keeps the foreground service in sync with every playback session update. This keeps
 * pause/resume working even when the app UI is not touching the bridge (e.g. in the background).
 */
internal object HostFloatingOverlay {
    private const val TAG = "MytHostOverlay"
    const val ERROR_PERMISSION_MISSING = "overlay_permission_missing"

    fun canDrawOverlays(context: Context): Boolean = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    fun isEnabled(context: Context): Boolean = HostStore(context).loadOverlayEnabled()

    /**
     * Current overlay state. Mirrors the legacy sanitize-on-read: when the switch is on but the
     * system overlay permission was revoked, the switch is turned off, the service stopped and
     * the reply carries `sanitized: true` so the UI can explain what happened.
     */
    fun status(context: Context): Map<String, Any?> {
        val app = context.applicationContext
        val store = HostStore(app)
        val granted = canDrawOverlays(app)
        var enabled = store.loadOverlayEnabled()
        var sanitized = false
        if (enabled && !granted) {
            store.saveOverlayEnabled(false)
            FloatingSubtitleService.stop(app)
            FloatingSubtitleBus.reset()
            enabled = false
            sanitized = true
        }
        if (!enabled && FloatingSubtitleService.instance != null) {
            FloatingSubtitleService.stop(app)
        }
        val result = linkedMapOf<String, Any?>(
            "ok" to true,
            "enabled" to enabled,
            "serviceRunning" to (FloatingSubtitleService.instance != null),
            "overlay" to if (granted) "granted" else "denied",
            "canDrawOverlays" to granted,
        )
        if (sanitized) result["sanitized"] = true
        return result
    }

    /** Turns the switch on/off; enabling without overlay permission refuses and persists off. */
    fun setEnabled(context: Context, enabled: Boolean): Map<String, Any?> {
        val app = context.applicationContext
        val store = HostStore(app)
        if (!enabled) {
            store.saveOverlayEnabled(false)
            FloatingSubtitleService.stop(app)
            FloatingSubtitleBus.reset()
            val result = LinkedHashMap<String, Any?>(status(app))
            result["ok"] = true
            return result
        }
        if (!canDrawOverlays(app)) {
            store.saveOverlayEnabled(false)
            FloatingSubtitleService.stop(app)
            FloatingSubtitleBus.reset()
            val result = LinkedHashMap<String, Any?>(status(app))
            result["ok"] = false
            result["errorCode"] = ERROR_PERMISSION_MISSING
            return result
        }
        store.saveOverlayEnabled(true)
        syncWithSession(app, store.loadSession())
        val result = LinkedHashMap<String, Any?>(status(app))
        result["ok"] = true
        return result
    }

    /**
     * Keeps the overlay service alive exactly while enabled + overlay permission + a playing
     * track. Called on every `myt.android.session.update`.
     */
    fun syncWithSession(context: Context, session: SessionState) {
        val app = context.applicationContext
        val store = HostStore(app)
        val enabled = store.loadOverlayEnabled()
        if (!enabled) {
            if (FloatingSubtitleService.instance != null) FloatingSubtitleService.stop(app)
            return
        }
        if (!canDrawOverlays(app)) {
            store.saveOverlayEnabled(false)
            FloatingSubtitleService.stop(app)
            FloatingSubtitleBus.reset()
            return
        }
        val wanted = FloatingSubtitleRules.shouldRun(
            enabled = true,
            canDrawOverlays = true,
            hasTrack = session.hasTrack,
            playing = session.isPlaying,
        )
        if (wanted) FloatingSubtitleService.start(app) else FloatingSubtitleService.stop(app)
    }

    /** Opens the system "display over other apps" screen for this app; never throws. */
    fun openSettings(context: Context): Map<String, Any?> {
        val app = context.applicationContext
        val packageUri = Uri.parse("package:${app.packageName}")
        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri),
        )
        for (intent in candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(intent)
                return linkedMapOf("ok" to true, "opened" to true)
            } catch (error: Throwable) {
                Log.w(TAG, "Overlay settings intent failed: ${error.message}")
            }
        }
        return linkedMapOf("ok" to false, "opened" to false, "errorCode" to "settings_unavailable")
    }

    /** Accepts a frame pushed by the app (`myt.android.overlay.update`) and re-renders if running. */
    fun update(map: Map<String, Any?>?): Map<String, Any?> {
        val title = HostJson.string(map, "title")
        val frame = FloatingSubtitleRules.normalize(
            header = HostJson.string(map, "header"),
            primary = HostJson.string(map, "primary"),
            secondary = HostJson.string(map, "secondary"),
            footer = HostJson.string(map, "footer"),
        )
        FloatingSubtitleBus.publish(title, frame)
        FloatingSubtitleService.requestRefresh()
        return linkedMapOf(
            "ok" to true,
            "stored" to true,
            "visible" to (FloatingSubtitleService.instance != null),
        )
    }
}
