package com.myt.nshhost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * System floating subtitle window for nsh: a foreground service (specialUse) that draws a
 * TYPE_APPLICATION_OVERLAY panel with the current sentence (primary), the next sentence
 * (secondary) and the time range (footer). Behaviour mirrors the legacy Android
 * FloatingSubtitleService: drag anywhere on the panel, clamped vertically, tap does nothing,
 * the notification opens the app; the service stops as soon as playback pauses or the switch
 * turns off (driven by [HostFloatingOverlay]).
 */
class FloatingSubtitleService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var panel: LinearLayout? = null
    private var headerView: TextView? = null
    private var primaryView: TextView? = null
    private var secondaryView: TextView? = null
    private var footerView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var store: HostStore? = null

    private val busListener: (FloatingSubtitleRules.Pushed?) -> Unit = {
        mainHandler.post { refresh() }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        windowManager = getSystemService(WindowManager::class.java)
        store = HostStore(applicationContext)
        ensureChannel()
        FloatingSubtitleBus.addListener(busListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startAsForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ensureOverlay()
        } catch (error: SecurityException) {
            Log.w(TAG, "Overlay permission missing", error)
            stopSelf()
            return START_NOT_STICKY
        } catch (error: Throwable) {
            Log.w(TAG, "Unable to add floating subtitle window", error)
            stopSelf()
            return START_NOT_STICKY
        }
        refresh()
        // Only alive while the app is playing; after process death the next playback session
        // restarts it through HostFloatingOverlay.syncWithSession.
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        FloatingSubtitleBus.removeListener(busListener)
        mainHandler.removeCallbacksAndMessages(null)
        panel?.let { view -> runCatching { windowManager?.removeView(view) } }
        panel = null
        headerView = null
        primaryView = null
        secondaryView = null
        footerView = null
        layoutParams = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Re-resolves what the overlay should show from the pushed frame, session and lyrics. */
    fun refresh() {
        val box = panel ?: return
        val session = store?.loadSession() ?: SessionState()
        val lyrics = store?.loadLyrics() ?: LyricsSpec()
        render(box, FloatingSubtitleRules.resolve(session, lyrics, FloatingSubtitleBus.current()))
    }

    private fun render(box: LinearLayout, frame: FloatingSubtitleRules.Frame) {
        headerView?.let { view ->
            view.text = frame.header
            view.visibility = if (frame.header.isBlank()) View.GONE else View.VISIBLE
        }
        primaryView?.let { view ->
            view.text = frame.primary
        }
        secondaryView?.let { view ->
            view.text = frame.secondary
            view.visibility = if (frame.secondary.isBlank()) View.GONE else View.VISIBLE
        }
        footerView?.let { view ->
            view.text = frame.footer
            view.visibility = if (frame.footer.isBlank()) View.GONE else View.VISIBLE
        }
        box.visibility = View.VISIBLE
    }

    private fun startAsForeground(): Boolean {
        return try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (error: Throwable) {
            Log.w(TAG, "Unable to start floating subtitle as foreground service", error)
            false
        }
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "悬浮字幕", NotificationManager.IMPORTANCE_LOW).apply {
                description = "播放时在其他应用上层显示当前句"
                setShowBadge(false)
            }
        )
    }

    private fun buildNotification(): Notification {
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(fallbackSmallIcon())
            .setContentTitle("悬浮字幕运行中")
            .setContentText("播放时在当前句显示悬浮窗，可在应用设置中关闭")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
        openAppPendingIntent()?.let { builder.setContentIntent(it) }
        return builder.build()
    }

    private fun fallbackSmallIcon(): Int {
        val specific = resources.getIdentifier("ic_stat_subtitle", "drawable", packageName)
        if (specific != 0) return specific
        val generic = resources.getIdentifier("ic_stat_myt", "drawable", packageName)
        return if (generic != 0) generic else android.R.drawable.ic_dialog_info
    }

    private fun openAppPendingIntent(): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        } ?: return null
        return PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureOverlay() {
        if (panel != null) return
        val wm = windowManager ?: throw IllegalStateException("window_manager_missing")
        val density = resources.displayMetrics.density
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f, density), dp(9f, density), dp(14f, density), dp(10f, density))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 16f * density
                setColor(0xEB101018.toInt())
                setStroke(dp(1f, density), 0x33FFFFFF)
            }
            visibility = View.VISIBLE
        }

        val header = TextView(this).apply {
            setTextColor(0x8FE4D7.toInt())
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setSingleLine(true)
            setEllipsize(TextUtils.TruncateAt.END)
            visibility = View.GONE
        }
        val primary = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            setEllipsize(TextUtils.TruncateAt.END)
        }
        val secondary = TextView(this).apply {
            setTextColor(0xD6FFFFFF.toInt())
            textSize = 13f
            maxLines = 2
            setEllipsize(TextUtils.TruncateAt.END)
            visibility = View.GONE
        }
        val footer = TextView(this).apply {
            setTextColor(0x99FFFFFF.toInt())
            textSize = 10f
            setSingleLine(true)
            visibility = View.GONE
        }
        box.addView(header)
        box.addView(primary)
        box.addView(secondary)
        box.addView(footer)

        val contentMaxWidth = minOf((screenWidth * 0.92f).toInt(), dp(480f, density)) - dp(28f, density)
        primary.maxWidth = contentMaxWidth
        header.maxWidth = contentMaxWidth
        secondary.maxWidth = contentMaxWidth

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18f, density)
            y = (screenHeight * 0.66f).toInt()
        }

        val slop = 4f * density
        box.setOnTouchListener { _, event ->
            val current = layoutParams ?: params
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = current.x
                    startY = current.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragged && FloatingSubtitleRules.dragThresholdPassed(dx, dy, slop)) dragged = true
                    if (dragged) {
                        val minY = -dp(12f, density)
                        val maxY = screenHeight - dp(48f, density)
                        current.x = startX + dx.toInt()
                        current.y = FloatingSubtitleRules.clampVertical(startY + dy.toInt(), minY, maxY)
                        runCatching { wm.updateViewLayout(box, current) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragged
                else -> false
            }
        }

        wm.addView(box, params)
        panel = box
        layoutParams = params
        headerView = header
        primaryView = primary
        secondaryView = secondary
        footerView = footer
    }

    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragged = false

    private fun dp(value: Float, density: Float): Int = (value * density + 0.5f).toInt()

    companion object {
        private const val TAG = "MytHostSubtitle"
        private const val CHANNEL_ID = "myt_floating_subtitle"
        private const val NOTIFICATION_ID = 4217
        private const val REQUEST_OPEN_APP = 21

        @Volatile
        var instance: FloatingSubtitleService? = null
            private set

        /** Starts (or keeps) the overlay foreground service; the window is added on the main thread. */
        fun start(context: Context) {
            val app = context.applicationContext
            if (instance != null) {
                instance?.let { service -> service.mainHandler.post { service.refresh() } }
                return
            }
            val intent = Intent(app, FloatingSubtitleService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    app.startForegroundService(intent)
                } else {
                    app.startService(intent)
                }
            }.onFailure { error ->
                Log.w(TAG, "Unable to start floating subtitle service", error)
            }
        }

        /** Stops the service and removes the overlay window. */
        fun stop(context: Context) {
            val app = context.applicationContext
            runCatching { app.stopService(Intent(app, FloatingSubtitleService::class.java)) }
                .onFailure { error -> Log.w(TAG, "Unable to stop floating subtitle service", error) }
        }

        /** Re-renders the overlay after session/lyrics changes; no-op when the service is not up. */
        fun requestRefresh() {
            val current = instance ?: return
            current.mainHandler.post { current.refresh() }
        }
    }
}
