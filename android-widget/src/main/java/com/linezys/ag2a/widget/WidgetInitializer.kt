package com.linezys.ag2a.widget

import android.content.Context
import com.linezys.ag2a.widget.data.SecureStore

/**
 * 轻量初始化：已配置（存在 refreshToken）时确保周期刷新已注册（幂等 KEEP）。
 */
object WidgetInitializer {
    fun ensure(context: Context) {
        if (SecureStore.getRefreshToken(context) != null) {
            RefreshScheduler.ensurePeriodic(context)
        }
    }
}
