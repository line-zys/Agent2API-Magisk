package com.linezys.ag2a.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import com.linezys.ag2a.widget.data.WidgetStateStore

/** 右上角刷新按钮 → 乐观进入该组件当前区间的加载态（原生转圈），优先刷新该区间。 */
class RefreshCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = WidgetInteraction.appWidgetId(context, glanceId)
        WidgetInteraction.beginLoadingForWidget(context, appWidgetId)
    }
}

/** 点击区间标签：在 今天 / 昨天 / 近 7 天 / 本月 / 全部 之间循环并立即切换。 */
class CycleRangeCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = WidgetInteraction.appWidgetId(context, glanceId)
        val current = if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            WidgetStateStore.ensureWidgetRange(context, appWidgetId)
        } else {
            WidgetStateStore.defaultRange(context)
        }
        WidgetInteraction.beginLoadingForWidget(context, appWidgetId, WidgetStateStore.nextRange(current))
    }
}

/** 分段控件：直接选中指定统计区间并立即切换（今天 / 昨天 / 7天 / 本月 / 全部）。 */
class SetRangeCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val range = parameters[KEY_RANGE] ?: return
        if (range !in WidgetStateStore.RANGES) return
        val appWidgetId = WidgetInteraction.appWidgetId(context, glanceId)
        WidgetInteraction.beginLoadingForWidget(context, appWidgetId, range)
    }

    companion object {
        val KEY_RANGE = ActionParameters.Key<String>("range")
    }
}

/**
 * 轻量交互动效的统一入口（按组件独立区间）：
 * 1. 仅改当前组件的区间映射，并先给“该区间缓存”写乐观 loading，立刻重绘所有组件；
 *    其它区间/组件的缓存不受影响；
 * 2. 再入队即时刷新（带 priorityRange），数据返回后 Worker 按区间落盘并重绘；
 * 3. 入队失败则回退 loading 并写上可读错误，避免一直转圈。
 */
internal object WidgetInteraction {

    fun appWidgetId(context: Context, glanceId: GlanceId): Int =
        runCatching { GlanceAppWidgetManager(context).getAppWidgetId(glanceId) }
            .getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)

    suspend fun beginLoadingForWidget(
        context: Context,
        appWidgetId: Int,
        newRange: String? = null,
    ) {
        val ctx = context.applicationContext
        val validId = appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID
        val currentRange = if (validId) {
            WidgetStateStore.ensureWidgetRange(ctx, appWidgetId)
        } else {
            WidgetStateStore.defaultRange(ctx)
        }
        val requested = (newRange ?: currentRange).takeIf { it in WidgetStateStore.RANGES } ?: currentRange
        val targetResolved = WidgetStateStore.readResolvedState(ctx, requested)
        // 只在目标区间自己的状态上置 loading。
        // ⛔ 不要借用其它区间的数字占位后落盘：缓存 key 是目标区间，一旦本次刷新失败，
        //    就会永久留下「本月标签 + 今天数字」这种对不上的数据。
        // needLogin 也要清：否则 NeedLoginContent 分支优先级高于 loading，
        // 用户点了刷新却看不到任何反馈（转圈根本不出现）。真的需要登录时 Worker 会写回来。
        val optimistic = targetResolved.copy(loading = true, error = null, needLogin = false)
        if (newRange != null && validId) {
            WidgetStateStore.setWidgetRange(ctx, appWidgetId, requested)
        }
        WidgetStateStore.writeRangeState(ctx, optimistic)
        updateAllWidgets(ctx)
        RefreshScheduler.scheduleStaleSweep(ctx)
        if (!RefreshScheduler.requestImmediate(ctx, requested)) {
            val fallbackError = targetResolved.error ?: "无法启动刷新"
            WidgetStateStore.writeRangeState(
                ctx,
                optimistic.copy(loading = false, error = fallbackError),
            )
            updateAllWidgets(ctx)
        }
    }
}
