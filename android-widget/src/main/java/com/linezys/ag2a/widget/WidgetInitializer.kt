package com.linezys.ag2a.widget

import android.content.Context
import com.linezys.ag2a.widget.data.SecureStore

/**
 * 轻量初始化：已配置（存在 refreshToken）时确保周期刷新已注册（幂等 KEEP）。
 * 周期任务优先在首次 ConfigActivity 登录成功后注册；此处作为应用启动兜底。
 */
object WidgetInitializer {
    fun ensure(context: Context) {
        if (SecureStore.hasRefreshToken(context)) {
            RefreshScheduler.ensurePeriodic(context)
        }
    }
}