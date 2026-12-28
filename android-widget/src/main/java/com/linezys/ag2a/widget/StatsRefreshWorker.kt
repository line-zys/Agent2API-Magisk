package com.linezys.ag2a.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.linezys.ag2a.widget.data.ApiHttpException
import com.linezys.ag2a.widget.data.PanelAuthManager
import com.linezys.ag2a.widget.data.PanelLoginRequiredException
import com.linezys.ag2a.widget.data.SecureStore
import com.linezys.ag2a.widget.data.StatsRepository
import com.linezys.ag2a.widget.data.WidgetState
import com.linezys.ag2a.widget.data.WidgetStateStore
import kotlinx.coroutines.CancellationException
import java.io.IOException

/**
 * 后台刷新（CoroutineWorker，网络绝不在主线程/onUpdate）。
 * 鉴权 → 拉取 summary → 写缓存 → updateAll。
 * 失败把错误/需登录写进缓存供 Widget 显示，不静默。
 *
 * 与交互动效配合：
 * - 交互入口已乐观写过 loading 时，不再重复推一帧加载态，避免转圈闪动；
 * - 结果落盘前校验当前区间，旧区间的迟到结果直接丢弃，避免覆盖用户刚切换的新区间。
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
        val label = WidgetStateStore.rangeLabel(range)
        val loadingState = prev.copy(
            configured = true,
            loading = true,
            error = null,
            needLogin = false,
            rangeKey = range,
            rangeLabel = label,
        )
        if (!prev.loading || prev.error != null || prev.rangeKey != range) {
            publish(context, loadingState)
        }

        return try {
            val initialAccess = PanelAuthManager.obtainAccessToken(context, forceRefresh = false)
            if (initialAccess == null) {
                publishIfCurrent(
                    context, range,
                    loadingState.copy(loading = false, needLogin = true, error = null)
                )
                return Result.success()
            }
            val gatewayKey = SecureStore.getGatewayKey(context)
            val state = try {
                StatsRepository.summary(baseUrl, initialAccess, gatewayKey, range)
            } catch (_: PanelLoginRequiredException) {
                // access 可能刚好过期/被重置：强制续期后重试一次
                val refreshedAccess = PanelAuthManager.obtainAccessToken(context, forceRefresh = true)
                if (refreshedAccess == null) {
                    publishIfCurrent(
                        context, range,
                        loadingState.copy(loading = false, needLogin = true, error = null)
                    )
                    return Result.success()
                }
                try {
                    StatsRepository.summary(baseUrl, refreshedAccess, gatewayKey, range)
                } catch (_: PanelLoginRequiredException) {
                    // 刚续期仍被拒：清会话并引导重登
                    PanelAuthManager.logout(context)
                    publishIfCurrent(
                        context, range,
                        loadingState.copy(loading = false, needLogin = true, error = null)
                    )
                    return Result.success()
                }
            }
            publishIfCurrent(context, range, state)
            Result.success()
        } catch (e: CancellationException) {
            // 新点击会 REPLACE 旧任务：取消不是错误，不能写成失败覆盖新的 loading 状态
            throw e
        } catch (_: PanelLoginRequiredException) {
            publishIfCurrent(
                context, range,
                loadingState.copy(loading = false, needLogin = true, error = null)
            )
            Result.success()
        } catch (e: Exception) {
            val msg = when (e) {
                is ApiHttpException -> e.message ?: "HTTP ${e.code}"
                else -> "连接失败：${e.message ?: e.javaClass.simpleName}"
            }
            val published = publishIfCurrent(
                context, range,
                loadingState.copy(
                    loading = false,
                    error = msg.take(120),
                    needLogin = prev.needLogin,
                )
            )
            // 网络瞬时错误允许 WorkManager 退避重试；区间已被切走或其余错误按结束处理
            if (e is IOException && published) Result.retry() else Result.success()
        }
    }

    /**
     * 只有当前选中区间仍是本次请求区间时才落盘并重绘，避免旧请求的迟到结果
     * 覆盖用户刚切换的新区间（造成高亮与数据不一致 / 旧结果覆盖新 loading）。
     */
    private suspend fun publishIfCurrent(
        context: Context,
        range: String,
        state: WidgetState,
    ): Boolean {
        if (WidgetStateStore.range(context) != range) return false
        publish(
            context,
            state.copy(
                rangeKey = range,
                rangeLabel = WidgetStateStore.rangeLabel(range),
            )
        )
        return true
    }

    private suspend fun publish(context: Context, state: WidgetState) {
        WidgetStateStore.writeState(context, state)
        updateAllWidgets(context)
    }
}
