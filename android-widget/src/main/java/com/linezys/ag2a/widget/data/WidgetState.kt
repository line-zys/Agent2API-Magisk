package com.linezys.ag2a.widget.data

import org.json.JSONArray
import org.json.JSONObject

/** 趋势柱状条的一个点（来自 dailyTrend）。 */
data class TrendPoint(
    val label: String,
    val tokens: Long,
    val requests: Long,
)

/** 排行榜单行（来自 models[] 等）。 */
data class RowStat(
    val label: String,
    val tokens: Long,
    val requests: Long,
    val costUsd: Double,
)

/**
 * Widget 渲染所需的全部缓存数据。
 * 字段映射见 README / 任务清单：overview.costUsd / unpricedRequests 等。
 * 仅缓存“最近一次成功”的报表；provideGlance 只读它，不联网。
 */
data class WidgetState(
    val configured: Boolean = false,
    val baseUrl: String = "http://127.0.0.1:3065",
    val loading: Boolean = false,
    val needLogin: Boolean = false,
    val error: String? = null,
    val lastUpdated: Long = 0L,
    val rangeLabel: String = "今天",
    val requests: Long = 0L,
    val successful: Long = 0L,
    val tokens: Long = 0L,
    val costUsd: Double = 0.0,
    val unpricedRequests: Long = 0L,
    val activeDays: Int = 0,
    val streak: Int = 0,
    val topModel: String? = null,
    val currency: String = "usd",
    val exchangeRate: Double = 7.2,
    val trend: List<TrendPoint> = emptyList(),
    val topModels: List<RowStat> = emptyList(),
) {
    fun toJson(): String {
        val o = JSONObject()
        o.put("configured", configured)
        o.put("baseUrl", baseUrl)
        o.put("needLogin", needLogin)
        o.put("error", error ?: JSONObject.NULL)
        o.put("lastUpdated", lastUpdated)
        o.put("rangeLabel", rangeLabel)
        o.put("requests", requests)
        o.put("successful", successful)
        o.put("tokens", tokens)
        o.put("costUsd", costUsd)
        o.put("unpricedRequests", unpricedRequests)
        o.put("activeDays", activeDays)
        o.put("streak", streak)
        o.put("topModel", topModel ?: JSONObject.NULL)
        o.put("currency", currency)
        o.put("exchangeRate", exchangeRate)
        o.put("trend", JSONArray().apply {
            trend.forEach { put(JSONObject().put("label", it.label).put("tokens", it.tokens).put("requests", it.requests)) }
        })
        o.put("topModels", JSONArray().apply {
            topModels.forEach {
                put(JSONObject().put("label", it.label).put("tokens", it.tokens).put("requests", it.requests).put("costUsd", it.costUsd))
            }
        })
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
                        trend.add(TrendPoint(t.optString("label"), t.optLong("tokens"), t.optLong("requests")))
                    }
                }
                val models = mutableListOf<RowStat>()
                o.optJSONArray("topModels")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val t = arr.optJSONObject(i) ?: continue
                        models.add(RowStat(t.optString("label"), t.optLong("tokens"), t.optLong("requests"), t.optDouble("costUsd", 0.0)))
                    }
                }
                WidgetState(
                    configured = o.optBoolean("configured", false),
                    baseUrl = o.optString("baseUrl", "http://127.0.0.1:3065"),
                    needLogin = o.optBoolean("needLogin", false),
                    error = o.optString("error").takeIf { it.isNotBlank() && it != "null" },
                    lastUpdated = o.optLong("lastUpdated", 0L),
                    rangeLabel = o.optString("rangeLabel", "今天"),
                    requests = o.optLong("requests"),
                    successful = o.optLong("successful"),
                    tokens = o.optLong("tokens"),
                    costUsd = o.optDouble("costUsd", 0.0),
                    unpricedRequests = o.optLong("unpricedRequests"),
                    activeDays = o.optInt("activeDays"),
                    streak = o.optInt("streak"),
                    topModel = o.optString("topModel").takeIf { it.isNotBlank() && it != "null" },
                    currency = o.optString("currency", "usd"),
                    exchangeRate = o.optDouble("exchangeRate", 7.2),
                    trend = trend,
                    topModels = models,
                )
            } catch (_: Exception) {
                WidgetState()
            }
        }
    }
}