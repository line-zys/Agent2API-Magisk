package com.linezys.ag2a.widget.data

import org.json.JSONArray
import org.json.JSONObject

/** 趋势柱状条的一个点（来自 dailyTrend / heatmap）。 */
data class TrendPoint(
    val label: String,
    val tokens: Long,
)

/** 某一天的 Token 用量（热力图用，date 为 yyyy-MM-dd）。 */
data class MonthDay(
    val date: String,
    val tokens: Long,
)

/** 排行榜单行（来自 models[]）。 */
data class RowStat(
    val label: String,
    val tokens: Long,
    val requests: Long,
    val costUsd: Double,
)

/**
 * Widget 渲染所需的全部缓存数据。
 * 仅缓存“最近一次成功”的报表与配置状态；Widget 渲染只读它，不联网。
 */
data class WidgetState(
    val configured: Boolean = false,
    val baseUrl: String = "http://127.0.0.1:3065",
    val loading: Boolean = false,
    /** loading 的写入时刻；超过 WidgetStateStore.LOADING_STALE_MS 视为失效，避免永久转圈。 */
    val loadingAt: Long = 0L,
    val needLogin: Boolean = false,
    val error: String? = null,
    val lastUpdated: Long = 0L,
    val rangeKey: String = "today",
    val rangeLabel: String = "今天",
    val requests: Long = 0L,
    val successful: Long = 0L,
    val tokens: Long = 0L,
    val costUsd: Double = 0.0,
    val unpricedRequests: Long = 0L,
    val activeDays: Int = 0,
    val streak: Int = 0,
    val topModel: String? = null,
    val topModelTokens: Long = 0L,
    val topModelPercentage: Double = 0.0,
    val currency: String = "usd",
    val exchangeRate: Double = 7.2,
    val trend: List<TrendPoint> = emptyList(),
    /** 当前自然月每日 Token 用量（热力图独立于区间缓存，由月统计刷新写入）。 */
    val monthDays: List<MonthDay> = emptyList(),
    val topModels: List<RowStat> = emptyList(),
    /** 当前区间内有 token 用量的模型总数（topModels 只缓存前 5 条）。 */
    val modelCount: Int = 0,
) {
    fun toJson(): String {
        val o = JSONObject()
        o.put("configured", configured)
        o.put("baseUrl", baseUrl)
        o.put("loading", loading)
        o.put("loadingAt", loadingAt)
        o.put("needLogin", needLogin)
        o.put("error", error ?: JSONObject.NULL)
        o.put("lastUpdated", lastUpdated)
        o.put("rangeKey", rangeKey)
        o.put("rangeLabel", rangeLabel)
        o.put("requests", requests)
        o.put("successful", successful)
        o.put("tokens", tokens)
        o.put("costUsd", costUsd)
        o.put("unpricedRequests", unpricedRequests)
        o.put("activeDays", activeDays)
        o.put("streak", streak)
        o.put("topModel", topModel ?: JSONObject.NULL)
        o.put("topModelTokens", topModelTokens)
        o.put("topModelPercentage", topModelPercentage)
        o.put("currency", currency)
        o.put("exchangeRate", exchangeRate)
        o.put("trend", JSONArray().apply {
            trend.forEach {
                put(JSONObject().put("label", it.label).put("tokens", it.tokens))
            }
        })
        o.put("monthDays", JSONArray().apply {
            monthDays.forEach {
                put(JSONObject().put("date", it.date).put("tokens", it.tokens))
            }
        })
        o.put("topModels", JSONArray().apply {
            topModels.forEach {
                put(
                    JSONObject()
                        .put("label", it.label)
                        .put("tokens", it.tokens)
                        .put("requests", it.requests)
                        .put("costUsd", it.costUsd)
                )
            }
        })
        o.put("modelCount", modelCount)
        return o.toString()
    }

    companion object {
        fun fromJson(s: String?): WidgetState {
            if (s.isNullOrBlank()) return WidgetState()
            return try {
                val o = JSONObject(s)
                val trend = mutableListOf<TrendPoint>()
                o.optJSONArray("trend")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val t = arr.optJSONObject(i) ?: continue
                        trend.add(TrendPoint(t.optString("label"), t.optLong("tokens")))
                    }
                }
                val monthDays = mutableListOf<MonthDay>()
                o.optJSONArray("monthDays")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val d = arr.optJSONObject(i) ?: continue
                        val date = d.optString("date")
                        if (date.isNotBlank()) {
                            monthDays.add(MonthDay(date, d.optLong("tokens", 0L)))
                        }
                    }
                }
                val models = mutableListOf<RowStat>()
                o.optJSONArray("topModels")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val t = arr.optJSONObject(i) ?: continue
                        models.add(
                            RowStat(
                                t.optString("label"),
                                t.optLong("tokens"),
                                t.optLong("requests"),
                                t.optDouble("costUsd", 0.0)
                            )
                        )
                    }
                }
                WidgetState(
                    configured = o.optBoolean("configured", false),
                    baseUrl = o.optString("baseUrl", "http://127.0.0.1:3065"),
                    loading = o.optBoolean("loading", false),
                    loadingAt = o.optLong("loadingAt", 0L),
                    needLogin = o.optBoolean("needLogin", false),
                    error = o.optString("error").takeIf { it.isNotBlank() && it != "null" },
                    lastUpdated = o.optLong("lastUpdated", 0L),
                    rangeKey = o.optString("rangeKey", "today"),
                    rangeLabel = o.optString("rangeLabel", "今天"),
                    requests = o.optLong("requests"),
                    successful = o.optLong("successful"),
                    tokens = o.optLong("tokens"),
                    costUsd = o.optDouble("costUsd", 0.0),
                    unpricedRequests = o.optLong("unpricedRequests"),
                    activeDays = o.optInt("activeDays"),
                    streak = o.optInt("streak"),
                    topModel = o.optString("topModel").takeIf { it.isNotBlank() && it != "null" },
                    topModelTokens = o.optLong("topModelTokens"),
                    topModelPercentage = o.optDouble("topModelPercentage", 0.0),
                    currency = o.optString("currency", "usd"),
                    exchangeRate = o.optDouble("exchangeRate", 7.2),
                    trend = trend,
                    monthDays = monthDays,
                    topModels = models,
                    modelCount = o.optInt("modelCount", 0),
                )
            } catch (_: Exception) {
                WidgetState()
            }
        }
    }
}
