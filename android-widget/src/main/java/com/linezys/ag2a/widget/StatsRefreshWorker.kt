package com.linezys.ag2a.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.linezys.ag2a.widget.data.ApiHttpException
import com.linezys.ag2a.widget.data.PanelAuthManager
import com.linezys.ag2a.widget.data.PanelLoginRequiredException
import com.linezys.ag2a.widget.data.SecureStore
import com.linezys.ag2a.widget.data.StatsRepository
import com.linezys.ag2a.widget.data.WidgetState
import com.linezys.ag2a.widget.data.WidgetStateStore
import java.io.IOException

/**
 * 后台刷新（CoroutineWorker，网络绝不在主线程/onUpdate）。
 * 鉴权 → 拉取 summary → 写缓存 → updateAll。
 * 失败把错误/需登录写进缓存供 Widget 显示，不静默。
 */
class StatsRefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        RefreshScheduler.ensurePeriodic(context)

        val prev = WidgetStateStore.readState(context)
        if (!prev.configured) {
            publish(context, WidgetState(configured = false))
            return Result.success()
        }

        val baseUrl = WidgetStateStore.baseUrl(context)
        val range = WidgetStateStore.range(context)
        val loadingState = prev.copy(configured = true, loading = true, error = null, needLogin = false)
        publish(context, loadingState)

        return try {
            val initialAccess = PanelAuthManager.obtainAccessToken(context, forceRefresh = false)
            if (initialAccess == null) {
                publish(context, loadingState.copy(loading = false, needLogin = true, error = null))
                return Result.success()
            }
            val gatewayKey = SecureStore.getGatewayKey(context)
            val state = try {
                StatsRepository.summary(baseUrl, initialAccess, gatewayKey, range)
            } catch (_: PanelLoginRequiredException) {
                // access 可能刚好过期/被重置：强制续期后重试一次
                val refreshedAccess = PanelAuthManager.obtainAccessToken(context, forceRefresh = true)
                if (refreshedAccess == null) {
                    publish(context, loadingState.copy(loading = false, needLogin = true, error = null))
                    return Result.success()
                }
                try {
                    StatsRepository.summary(baseUrl, refreshedAccess, gatewayKey, range)
                } catch (_: PanelLoginRequiredException) {
                    // 刚续期仍被拒：清会话并引导重登
                    PanelAuthManager.logout(context)
                    publish(context, loadingState.copy(loading = false, needLogin = true, error = null))
                    return Result.success()
                }
            }
            publish(context, state)
            Result.success()
        } catch (_: PanelLoginRequiredException) {
            publish(context, loadingState.copy(loading = false, needLogin = true, error = null))
            Result.success()
        } catch (e: Exception) {
            val msg = when (e) {
                is ApiHttpException -> e.message ?: "HTTP ${e.code}"
                else -> "连接失败：${e.message ?: e.javaClass.simpleName}"
            }
            publish(
                context,
                loadingState.copy(
                    loading = false,
                    error = msg.take(120),
                    needLogin = prev.needLogin,
                )
            )
            // 网络瞬时错误允许 WorkManager 退避重试；其余错误已可见，按成功结束
            if (e is IOException) Result.retry() else Result.success()
        }
    }

    private suspend fun publish(context: Context, state: WidgetState) {
        WidgetStateStore.writeState(context, state)
        StatsWidget().updateAll(context)
    }
}
