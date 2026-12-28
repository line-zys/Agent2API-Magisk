package com.linezys.ag2a.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import com.linezys.ag2a.widget.data.SecureStore

/** 系统 APPWIDGET_UPDATE 入口，桥接到 Glance。 */
class StatsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StatsWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetInitializer.ensure(context)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        if (SecureStore.getRefreshToken(context) != null) {
            RefreshScheduler.requestImmediate(context)
        }
    }
}
