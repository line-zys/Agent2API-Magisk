package com.linezys.ag2a.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback

/** 右上角刷新按钮 → 即时 OneTimeWorkRequest（expedited，配额尽自动 fallback 普通）。 */
class RefreshCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        RefreshScheduler.requestImmediate(context)
    }
}