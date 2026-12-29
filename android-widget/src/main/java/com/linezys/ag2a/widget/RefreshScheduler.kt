package com.linezys.ag2a.widget

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * 刷新调度。
 * - 周期 15min 保底：unique KEEP（幂等），本机回环不依赖外网，不加网络约束。
 * - 点击/手动即时刷新：OneTime expedited；配额耗尽自动 fallback 普通 OneTime；
 *   入队异常再兜底普通 OneTime —— 绝不静默失败。
 * - priorityRange：本次交互所在组件的区间，Worker 会优先拉取它。
 */
object RefreshScheduler {
    private const val PERIODIC = "ag2a_stats_periodic"
    private const val NOW = "ag2a_stats_now"
    private const val SWEEP = "ag2a_stale_sweep"

    /** 交互写了乐观 loading 后延时兜底扫一次，防止 Worker 被杀后永久转圈。 */
    fun scheduleStaleSweep(context: Context) {
        runCatching {
            val request = OneTimeWorkRequestBuilder<StatsRefreshWorker>()
                .setInitialDelay(95, TimeUnit.SECONDS)
                .setInputData(workDataOf(StatsRefreshWorker.KEY_SWEEP_ONLY to true))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(SWEEP, ExistingWorkPolicy.REPLACE, request)
        }
    }

    fun ensurePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<StatsRefreshWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** 返回是否成功入队（供交互入口在失败时回退乐观 loading 状态）。 */
    fun requestImmediate(context: Context, priorityRange: String? = null): Boolean {
        val wm = WorkManager.getInstance(context)
        val input = priorityRange?.let {
            workDataOf(StatsRefreshWorker.KEY_PRIORITY_RANGE to it)
        }
        val expedited = OneTimeWorkRequestBuilder<StatsRefreshWorker>()
            .apply { if (input != null) setInputData(input) }
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        return try {
            wm.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, expedited)
            true
        } catch (_: Exception) {
            try {
                val fallback = OneTimeWorkRequestBuilder<StatsRefreshWorker>()
                    .apply { if (input != null) setInputData(input) }
                    .build()
                wm.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, fallback)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    fun cancelAll(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(PERIODIC)
        wm.cancelUniqueWork(NOW)
        wm.cancelUniqueWork(SWEEP)
    }
}
