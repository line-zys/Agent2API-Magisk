package com.linezys.ag2a.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import com.linezys.ag2a.widget.data.SecureStore

/** 系统 APPWIDGET_UPDATE 入口，桥接到 Glance；三种尺寸共用刷新逻辑。 */
abstract class BaseStatsWidgetReceiver : GlanceAppWidgetReceiver() {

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

class StatsWidgetReceiver : BaseStatsWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StatsWidget()
}

class MiniStatsWidgetReceiver : BaseStatsWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MiniStatsWidget()
}

class WideStatsWidgetReceiver : BaseStatsWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WideStatsWidget()
}
