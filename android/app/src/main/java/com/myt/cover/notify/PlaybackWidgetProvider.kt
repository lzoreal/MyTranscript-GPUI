package com.myt.cover.notify

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.myt.cover.MainActivity
import com.myt.cover.R

/** 桌面小组件：MyTranscript 标题 + 「收件箱 / 搜索」两个直达键。 */
class PlaybackWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id -> update(context, appWidgetManager, id) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == AppWidgetManager.ACTION_APPWIDGET_UPDATE) {
            val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, PlaybackWidgetProvider::class.java))
            ids.forEach { id -> update(context, AppWidgetManager.getInstance(context), id) }
        }
    }

    companion object {
        private fun pending(context: Context, code: Int, extra: String?): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (extra != null) putExtra(extra, true)
            }
            return PendingIntent.getActivity(
                context,
                code,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun update(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_myt)
            views.setOnClickPendingIntent(R.id.widget_root, pending(context, 3000, null))
            views.setOnClickPendingIntent(R.id.widget_inbox, pending(context, 3001, "open_inbox"))
            views.setOnClickPendingIntent(R.id.widget_search, pending(context, 3002, "open_search"))
            manager.updateAppWidget(widgetId, views)
        }
    }
}
