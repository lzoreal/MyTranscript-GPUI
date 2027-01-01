package com.myt.nshhost

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/**
 * Home screen widget: current title / state plus previous, play-pause and next buttons.
 * State comes from HostStore (written by the app through the host channel); button presses are
 * forwarded to the app as transport events (queued and launched if the app is not running).
 */
class PlaybackWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        HostRuntime.init(context.applicationContext)
        appWidgetIds.forEach { id -> updateWidget(context, appWidgetManager, id) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        HostRuntime.init(context.applicationContext)
        if (intent.action == ACTION_WIDGET_TRANSPORT) {
            intent.getStringExtra(EXTRA_WIDGET_TRANSPORT)?.let { HostRuntime.dispatchTransport(it) }
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_WIDGET_TRANSPORT = "com.myt.nshhost.action.WIDGET_TRANSPORT"
        private const val EXTRA_WIDGET_TRANSPORT = "transport"

        fun refreshAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = runCatching {
                manager.getAppWidgetIds(ComponentName(app, PlaybackWidgetProvider::class.java))
            }.getOrDefault(IntArray(0))
            ids.forEach { id -> updateWidget(app, manager, id) }
        }

        private fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val layoutId = resId(context, "widget_myt", "layout")
            if (layoutId == 0) return
            val session = HostStore(context).loadSession()
            val views = RemoteViews(context.packageName, layoutId)
            val titleId = resId(context, "widget_title", "id")
            val statusId = resId(context, "widget_status", "id")
            val rootId = resId(context, "widget_root", "id")
            val prevId = resId(context, "widget_prev", "id")
            val toggleId = resId(context, "widget_toggle", "id")
            val nextId = resId(context, "widget_next", "id")

            val idleTitle = stringRes(context, "widget_idle_title", "MyTranscript")
            val playing = session.isPlaying
            views.setTextViewText(titleId, session.title.ifBlank { idleTitle })
            views.setTextViewText(statusId, statusText(context, session))
            views.setImageViewResource(
                toggleId,
                resId(context, if (playing) "ic_widget_pause" else "ic_widget_play", "drawable"),
            )
            views.setContentDescription(
                toggleId,
                stringRes(context, if (playing) "widget_toggle_pause" else "widget_toggle_play", if (playing) "暂停" else "播放"),
            )
            views.setOnClickPendingIntent(rootId, openPending(context))
            views.setOnClickPendingIntent(prevId, transportPending(context, "prev", 301))
            views.setOnClickPendingIntent(toggleId, transportPending(context, if (playing) "pause" else "play", 302))
            views.setOnClickPendingIntent(nextId, transportPending(context, "next", 303))
            runCatching { manager.updateAppWidget(widgetId, views) }
        }

        private fun statusText(context: Context, session: SessionState): String {
            val base = when {
                !session.hasTrack -> stringRes(context, "widget_idle_status", "未在播放")
                session.status == "playing" -> stringRes(
                    context,
                    if (session.isLive) "widget_live" else "widget_playing",
                    if (session.isLive) "直播中" else "播放中",
                )
                session.status == "loading" -> stringRes(context, "widget_loading", "缓冲中")
                session.status == "paused" -> stringRes(context, "widget_paused", "已暂停")
                session.status == "error" -> stringRes(context, "widget_error", "连接失败")
                session.status == "ended" -> stringRes(context, "widget_ended", "已播完")
                else -> stringRes(context, "widget_idle_status", "未在播放")
            }
            return listOf(base, session.artist).filter { it.isNotBlank() }.joinToString(" · ").take(80)
        }

        private fun transportPending(context: Context, transport: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, PlaybackWidgetProvider::class.java)
                .setAction(ACTION_WIDGET_TRANSPORT)
                .putExtra(EXTRA_WIDGET_TRANSPORT, transport)
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun openPending(context: Context): PendingIntent {
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?: Intent().setClassName(context.packageName, "com.longbridge.nsh.AppActivity")
            launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                context,
                300,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun resId(context: Context, name: String, type: String): Int =
            context.resources.getIdentifier(name, type, context.packageName)

        private fun stringRes(context: Context, name: String, fallback: String): String {
            val id = resId(context, name, "string")
            return if (id != 0) runCatching { context.getString(id) }.getOrDefault(fallback) else fallback
        }
    }
}
