package com.linezys.ag2a.widget

import android.content.Context
import android.os.SystemClock
import com.linezys.ag2a.widget.data.StatsRepository
import com.linezys.ag2a.widget.data.WidgetStateStore
import com.linezys.ag2a.widget.ui.WallpaperGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 设备侧自诊断。
 *
 * 关键区分：**前台直连**（本函数，Activity 里跑）与 **后台 Worker**（桌面刷新走的路径）。
 * 前台通、后台不通 ⇒ 系统的后台联网/省电限制，不是网关或代码问题；
 * 两边都不通 ⇒ App 级联网权限或网关确实没起。
 */
object Diagnostics {
    /** 一次探测同时服务诊断文案与预览卡，避免重复解码壁纸 / 重复模糊。 */
    data class Report(val text: String, val blurAvailable: Boolean, val seed: Int?)

    suspend fun report(context: Context): Report = withContext(Dispatchers.IO) {
        val port = WidgetStateStore.savedPort(context) ?: WidgetStateStore.DEFAULT_PORT
        val base = WidgetStateStore.baseUrlFor(port)
        val probe = try {
            val t0 = SystemClock.elapsedRealtime()
            StatsRepository.panelStatus(base)
            "前台直连 OK ${SystemClock.elapsedRealtime() - t0}ms"
        } catch (e: Exception) {
            "前台直连失败 ${e.javaClass.simpleName}: ${(e.message ?: "").take(70)}"
        }
        val perm = WallpaperGlass.missingPermission(context)
        val permText = if (perm != null) "未授权读壁纸" else "壁纸权限已授予"
        // probe 同步算（本函数已在 IO），结果自带失败原因，不读全局可变状态
        val glass = WallpaperGlass.probe(context, 200f, 200f, 24f)
        val seedText = glass.seed?.let { String.format(Locale.US, "#%06X", it and 0xFFFFFF) } ?: "取不到"
        Report(
            text = "$probe\n${glass.mode}\n壁纸主色 $seedText · $permText",
            blurAvailable = glass.bitmap != null,
            seed = glass.seed,
        )
    }
}
