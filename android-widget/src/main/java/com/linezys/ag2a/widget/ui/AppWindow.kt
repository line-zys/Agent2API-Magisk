package com.linezys.ag2a.widget.ui

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * 统一 App 页面窗口：透明系统栏 + 边缘到边缘绘制极光背景，并按状态栏 / 导航栏 / 输入法 insets 给滚动内容留白。
 */
object AppWindow {
    fun setup(activity: Activity, root: View, scroll: View) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        @Suppress("DEPRECATION")
        activity.window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        activity.window.navigationBarColor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            Color.TRANSPARENT
        } else {
            // API 26 不支持深色导航栏图标，浅色模式下用不透明底色避免白图标看不见
            activity.getColor(com.linezys.ag2a.widget.R.color.app_aurora_bottom)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            activity.window.isNavigationBarContrastEnforced = false
        }
        root.background = AppAuroraDrawable(activity)

        val density = activity.resources.displayMetrics.density
        val extraTop = (12f * density).toInt()
        val extraBottom = (16f * density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(
                v.paddingLeft,
                bars.top + extraTop,
                v.paddingRight,
                maxOf(bars.bottom, ime.bottom) + extraBottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(scroll)
    }
}
