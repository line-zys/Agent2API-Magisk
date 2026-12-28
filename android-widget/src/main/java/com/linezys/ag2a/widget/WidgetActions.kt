package com.linezys.ag2a.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import com.linezys.ag2a.widget.data.WidgetStateStore

/** 右上角刷新按钮 → 先乐观进入加载态（原生转圈），再触发即时刷新。 */
class RefreshCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetInteraction.beginLoading(context)
    }
}

/** 点击区间标签：在 今天 / 昨天 / 近 7 天 / 近 30 天 / 本月 / 全部 之间循环并立即切换。 */
class CycleRangeCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val current = WidgetStateStore.range(context)
        WidgetInteraction.beginLoading(context, WidgetStateStore.nextRange(current))
    }
}

/** 分段控件：直接选中指定统计区间并立即切换（今天 / 昨天 / 7天 / 30天 / 本月 / 全部）。 */
class SetRangeCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val range = parameters[KEY_RANGE] ?: return
        if (range !in WidgetStateStore.RANGES) return
        WidgetInteraction.beginLoading(context, range)
    }

    companion object {
        val KEY_RANGE = ActionParameters.Key<String>("range")
    }
}

/**
 * 轻量交互动效的统一入口：
 * 1. 先写区间 / loading 并立刻重绘所有小组件，让分段胶囊立即切换、刷新按钮立即出现原生转圈；
 * 2. 再入队即时刷新，数据返回后由 Worker 统一落盘并重绘；
 * 3. 入队失败则回退 loading，避免一直转圈。
 */
internal object WidgetInteraction {
    suspend fun beginLoading(context: Context, range: String? = null) {
        val prev = WidgetStateStore.readState(context)
        if (range != null) WidgetStateStore.setRange(context, range)
        val targetRange = range ?: prev.rangeKey
        val optimistic = prev.copy(
            rangeKey = targetRange,
            rangeLabel = WidgetStateStore.rangeLabel(targetRange),
            loading = true,
            error = null,
        )
        WidgetStateStore.writeState(context, optimistic)
        updateAllWidgets(context)
        if (!RefreshScheduler.requestImmediate(context)) {
            val current = WidgetStateStore.readState(context)
            WidgetStateStore.writeState(
                context,
                current.copy(
                    loading = false,
                    error = current.error ?: prev.error ?: "无法启动刷新",
                )
            )
            updateAllWidgets(context)
        }
    }
}
