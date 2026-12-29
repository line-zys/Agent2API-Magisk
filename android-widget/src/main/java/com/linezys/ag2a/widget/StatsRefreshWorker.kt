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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

private sealed interface FetchOutcome {
    data class Success(val state: WidgetState) : FetchOutcome
    data class Failure(val error: Exception) : FetchOutcome
    object NeedLogin : FetchOutcome
}

/**
 * 后台刷新（CoroutineWorker，网络绝不在主线程/onUpdate）。
 * 鉴权 → 按“桌面当前活跃的去重区间列表”逐个拉取 summary → 写入对应区间缓存 → updateAll。
 *
 * v0.6 起每个区间独立缓存：
 * - 输入参数 priorityRange（点击/切换所在组件的区间）排在最前，先拉先渲染；
 * - 其它活跃区间随后静默刷新（已有缓存时不闪加载态），各自成功后立即独立落盘；
 * - 结果天然写入自己的区间 key，不会覆盖其它区间的新数据；
 * - 失败把错误/需登录写进对应区间缓存供 Widget 显示，不静默。
 */
class StatsRefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        RefreshScheduler.ensurePeriodic(context)
        WidgetStateStore.migrateLegacyIfNeeded(context)

        // 兜底扫描：只清过期 loading，不联网。由交互侧延时入队，
        // 保证 Worker 被系统杀掉后转圈不会挂到下一次 15 分钟周期。
        if (inputData.getBoolean(KEY_SWEEP_ONLY, false)) {
            if (WidgetStateStore.clearStaleLoading(context)) updateAllWidgets(context)
            return Result.success()
        }

        if (!WidgetStateStore.isConfigured(context)) {
            updateAllWidgets(context)
            return Result.success()
        }

        val priorityRange = inputData.getString(KEY_PRIORITY_RANGE)
            ?.takeIf { it in WidgetStateStore.RANGES }
        val activeRanges = WidgetStateStore.activeRanges(context)
        val targets = LinkedHashSet<String>().apply {
            if (priorityRange != null) add(priorityRange)
            addAll(activeRanges)
        }.toList()
        if (targets.isEmpty()) return Result.success()

        // 优先区间（用户刚点击的组件）立即显示加载态；未缓存的区间也先给加载态，
        // 其它已有缓存的区间静默刷新，避免一个组件的点击让所有组件一起转圈。
        var loadingChanged = false
        for (range in targets) {
            val cached = WidgetStateStore.readRangeStateOrNull(context, range)
            val resolved = WidgetStateStore.readResolvedState(context, range)
            val shouldShowLoading = range == priorityRange || cached == null
            if (shouldShowLoading && (!resolved.loading || resolved.error != null || resolved.needLogin)) {
                WidgetStateStore.writeRangeState(
                    context,
                    resolved.copy(
                        loading = true,
                        needLogin = false,
                        error = null,
                        rangeKey = range,
                        rangeLabel = WidgetStateStore.rangeLabel(range),
                    )
                )
                loadingChanged = true
            }
        }
        if (loadingChanged) {
            updateAllWidgets(context)
            RefreshScheduler.scheduleStaleSweep(context)
        }

        val baseUrl = WidgetStateStore.baseUrl(context)
        val initialAccess = try {
            PanelAuthManager.obtainAccessToken(context, forceRefresh = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            writeErrorForAll(context, targets, errorMessage(e))
            updateAllWidgets(context)
            return if (e is IOException) Result.retry() else Result.success()
        }
        if (initialAccess == null) {
            targets.forEach { publishNeedLogin(context, it) }
            updateAllWidgets(context)
            return Result.success()
        }

        var access: String = initialAccess
        val gatewayKey = SecureStore.getGatewayKey(context)
        var anyIoError = false
        var needLogin = false

        suspend fun fetchRange(range: String): FetchOutcome {
            return try {
                FetchOutcome.Success(StatsRepository.summary(baseUrl, access, gatewayKey, range))
            } catch (_: PanelLoginRequiredException) {
                val refreshed = PanelAuthManager.obtainAccessToken(context, forceRefresh = true)
                    ?: return FetchOutcome.NeedLogin
                access = refreshed
                try {
                    FetchOutcome.Success(StatsRepository.summary(baseUrl, access, gatewayKey, range))
                } catch (_: PanelLoginRequiredException) {
                    PanelAuthManager.logout(context)
                    FetchOutcome.NeedLogin
                }
            }
        }

        for (range in targets) {
            currentCoroutineContext().ensureActive()
            if (needLogin) {
                publishNeedLogin(context, range)
                continue
            }
            val outcome = try {
                fetchRange(range)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FetchOutcome.Failure(e)
            }
            when (outcome) {
                is FetchOutcome.Success -> {
                    // 区间数据 + 全局热力图一次落盘，避免中间态
                    WidgetStateStore.writeRangeStateWithMonth(context, outcome.state)
                    updateAllWidgets(context)
                }
                FetchOutcome.NeedLogin -> {
                    needLogin = true
                    publishNeedLogin(context, range)
                    updateAllWidgets(context)
                }
                is FetchOutcome.Failure -> {
                    val error = outcome.error
                    if (error is IOException) anyIoError = true
                    writeError(context, range, errorMessage(error))
                    updateAllWidgets(context)
                }
            }
        }
        return if (anyIoError) Result.retry() else Result.success()
    }

    private suspend fun publishNeedLogin(context: Context, range: String) {
        val current = WidgetStateStore.readResolvedState(context, range)
        WidgetStateStore.writeRangeState(
            context,
            current.copy(
                loading = false,
                needLogin = true,
                error = null,
                rangeKey = range,
                rangeLabel = WidgetStateStore.rangeLabel(range),
            )
        )
    }

    private suspend fun writeError(context: Context, range: String, message: String) {
        val current = WidgetStateStore.readResolvedState(context, range)
        WidgetStateStore.writeRangeState(
            context,
            current.copy(
                loading = false,
                needLogin = false,
                error = message.take(120),
                rangeKey = range,
                rangeLabel = WidgetStateStore.rangeLabel(range),
            )
        )
    }

    private suspend fun writeErrorForAll(context: Context, ranges: List<String>, message: String) {
        ranges.forEach { range -> writeError(context, range, message) }
    }

    private fun errorMessage(e: Exception): String = when (e) {
        is ApiHttpException -> e.message ?: "HTTP ${e.code}"
        else -> "连接失败：${e.message ?: e.javaClass.simpleName}"
    }

    companion object {
        const val KEY_PRIORITY_RANGE = "priority_range"
        const val KEY_SWEEP_ONLY = "sweep_only"
    }
}
