package com.linezys.ag2a.widget

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * 刷新调度。
 * - 周期 15min 保底：unique KEEP（幂等），不加网络约束（本机回环不依赖外网）。
 * - 点击/手动即时刷新：OneTime expedited；配额耗尽自动 fallback 普通 OneTime；
 *   入队异常再兜底普通 OneTime —— 绝不静默失败。
 */
object RefreshScheduler {
    private const val PERIODIC = "ag2a_stats_periodic"
    private const val NOW = "ag2a_stats_now"

    /** 幂等注册周期任务（首次登录成功后调用；KEEP 保证不重复）。 */
    fun ensurePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<StatsRefreshWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** 即时刷新（expedited → 配额尽 fallback 普通；入队失败再兜底普通）。 */
    fun requestImmediate(context: Context) {
        val wm = WorkManager.getInstance(context)
        val expedited = OneTimeWorkRequestBuilder<StatsRefreshWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        try {
            wm.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, expedited)
        } catch (_: Exception) {
            val fallback = OneTimeWorkRequestBuilder<StatsRefreshWorker>().build()
            wm.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, fallback)
        }
    }

    fun cancelAll(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(PERIODIC)
        wm.cancelUniqueWork(NOW)
    }
}