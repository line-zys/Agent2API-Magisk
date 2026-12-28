package com.linezys.ag2a.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import com.linezys.ag2a.widget.data.WidgetStateStore

/** 右上角刷新按钮 → 即时 OneTimeWorkRequest（expedited，配额尽自动 fallback 普通）。 */
class RefreshCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        RefreshScheduler.requestImmediate(context)
    }
}

/** 点击区间标签：在 今天 / 昨天 / 近 7 天 / 近 30 天 / 本月 / 全部 之间切换并刷新。 */
class CycleRangeCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val current = WidgetStateStore.range(context)
        WidgetStateStore.setRange(context, WidgetStateStore.nextRange(current))
        RefreshScheduler.requestImmediate(context)
    }
}

/** 分段控件：直接选中指定统计区间并刷新（今天 / 昨天 / 7天 / 30天 / 本月 / 全部）。 */
class SetRangeCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val range = parameters[KEY_RANGE] ?: return
        if (range !in WidgetStateStore.RANGES) return
        WidgetStateStore.setRange(context, range)
        RefreshScheduler.requestImmediate(context)
    }

    companion object {
        val KEY_RANGE = ActionParameters.Key<String>("range")
    }
}
