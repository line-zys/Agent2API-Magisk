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

/** 点击区间标签：在 今天 / 昨天 / 近 7 天 / 近 30 天 / 本月 / 全部 之间循环并立即切换。 */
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

/** 分段控件：直接选中指定统计区间并立即切换（今天 / 昨天 / 7天 / 30天 / 本月 / 全部）。 */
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
        val targetCached = WidgetStateStore.readRangeStateOrNull(ctx, requested)
        val targetResolved = WidgetStateStore.readResolvedState(ctx, requested)
        val source = WidgetStateStore.readResolvedState(ctx, currentRange)
        // 目标区间有缓存则直接在其上显示 loading；没有则先借用当前区间数据占位，避免闪空/闪 0。
        val optimistic = if (targetCached != null) {
            targetResolved.copy(loading = true, error = null)
        } else {
            source.copy(
                loading = true,
                error = null,
                rangeKey = requested,
                rangeLabel = WidgetStateStore.rangeLabel(requested),
            )
        }
        if (newRange != null && validId) {
            WidgetStateStore.setWidgetRange(ctx, appWidgetId, requested)
        }
        WidgetStateStore.writeRangeState(ctx, optimistic)
        updateAllWidgets(ctx)
        if (!RefreshScheduler.requestImmediate(ctx, requested)) {
            val fallbackError = targetResolved.error ?: source.error ?: "无法启动刷新"
            WidgetStateStore.writeRangeState(
                ctx,
                optimistic.copy(loading = false, error = fallbackError),
            )
            updateAllWidgets(ctx)
        }
    }
}
