package com.myt.cover.subtitle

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
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.ServiceCompat
import com.myt.cover.MainActivity
import com.myt.cover.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 真悬浮字幕窗：Android 系统级 TYPE_APPLICATION_OVERLAY（需用户授予“显示在其他应用上层”），
 * 订阅 FloatingSubtitleBus 的当前句文本，可全屏拖动；关闭模块开关即停止服务并移除窗口。
 */
class FloatingSubtitleService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var windowManager: WindowManager? = null
    private var panel: LinearLayout? = null
    private var headerView: TextView? = null
    private var primaryView: TextView? = null
    private var secondaryView: TextView? = null
    private var footerView: TextView? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        try {
            ensureOverlay()
        } catch (_: SecurityException) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (collectJob == null) {
            collectJob = scope.launch {
                FloatingSubtitleBus.state.collect { render(it) }
            }
        }
        // 悬浮字幕依赖「正在播放」上下文：进程被回收后不自动重建常驻前台服务，
        // 下一次播放由 FloatingSubtitleController.syncService() 按需重新拉起。
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        collectJob?.cancel()
        panel?.let { view -> runCatching { windowManager?.removeView(view) } }
        panel = null
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "悬浮字幕",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "播放时在其他应用上层显示当前句字幕"
                setShowBadge(false)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun startAsForeground() {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_subtitle)
            .setContentTitle("悬浮字幕运行中")
            .setContentText("播放时在当前句显示悬浮窗，可在应用设置 → 模块开关中关闭")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else 0,
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun ensureOverlay() {
        if (panel != null) return
        val wm = windowManager ?: return
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val maxTextWidth = minOf((screenW * 0.92f).toInt(), dp(480))

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(9), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#EB101018"))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            elevation = dp(10).toFloat()
        }

        headerView = TextView(this).apply {
            textSize = 10f
            setTextColor(Color.parseColor("#8FE4D7"))
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.06f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = maxTextWidth - dp(28)
        }
        // 当前句与译文都只占一行（超出末尾省略）：悬浮窗是一块轻量字幕条，长句不再撑成多行大框盖住对方应用。
        primaryView = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.12f)
            maxWidth = maxTextWidth - dp(28)
            setPadding(0, dp(3), 0, 0)
        }
        secondaryView = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#D6FFFFFF"))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.15f)
            maxWidth = maxTextWidth - dp(28)
            setPadding(0, dp(3), 0, 0)
        }
        footerView = TextView(this).apply {
            textSize = 10f
            setTextColor(Color.parseColor("#99FFFFFF"))
            maxLines = 1
            maxWidth = maxTextWidth - dp(28)
            setPadding(0, dp(3), 0, 0)
        }
        box.addView(headerView)
        box.addView(primaryView)
        box.addView(secondaryView)
        box.addView(footerView)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = (screenH * 0.66f).toInt()
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        box.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (!dragged && (kotlin.math.abs(dx) > dp(4) || kotlin.math.abs(dy) > dp(4))) dragged = true
                    if (dragged) {
                        lp.x = startX + dx
                        lp.y = (startY + dy).coerceIn(-dp(12), screenH - dp(48))
                        runCatching { wm.updateViewLayout(box, lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragged
                else -> false
            }
        }

        wm.addView(box, lp)
        panel = box
    }

    private fun render(state: FloatingSubtitleState) {
        val box = panel ?: return
        headerView?.apply {
            text = state.header
            visibility = if (state.header.isBlank()) View.GONE else View.VISIBLE
        }
        primaryView?.text = state.primary
        secondaryView?.apply {
            text = state.secondary
            visibility = if (state.secondary.isBlank()) View.GONE else View.VISIBLE
        }
        footerView?.apply {
            text = state.footer
            visibility = if (state.footer.isBlank()) View.GONE else View.VISIBLE
        }
        box.visibility = View.VISIBLE
    }

    companion object {
        private const val CHANNEL_ID = "myt_floating_subtitle"
        private const val NOTIFICATION_ID = 4217

        fun start(context: Context) {
            val intent = Intent(context, FloatingSubtitleService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, FloatingSubtitleService::class.java)) }
        }
    }
}