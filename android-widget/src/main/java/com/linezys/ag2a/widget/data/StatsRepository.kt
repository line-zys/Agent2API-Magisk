package com.linezys.ag2a.widget.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.time.YearMonth
import java.util.Locale
import java.util.concurrent.TimeUnit

/** 面板会话失效（401 panel_login_required）→ 需重新登录 / 强制续期。 */
class PanelLoginRequiredException(message: String) : Exception(message)

/** 其它 HTTP 错误（含管理接口 401/403 与 invalid_api_key）。 */
class ApiHttpException(val code: Int, val type: String?, message: String) : Exception(message)

data class AuthTokens(val access: String, val refresh: String, val expiresIn: Long)

/**
 * 本机网关 HTTP 封装（字段口径对照上游 3.7.x server）。
 * - envelope 兼容 {success:true,data:{…}} 与直出对象（unwrap）。
 * - 管理/统计接口需面板会话：x-panel-token + Authorization: Bearer。
 * - 登录/续期同时带 x-panel-auth-mode: body 与 ?auth-mode=body，令牌必进响应体。
 */
object StatsRepository {
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun unwrap(o: JSONObject): JSONObject =
        if (o.opt("data") is JSONObject) o.getJSONObject("data") else o

    private fun exec(request: Request): JSONObject {
        client.newCall(request).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            val json = try {
                JSONObject(bodyStr)
            } catch (_: Exception) {
                JSONObject()
            }
            if (!resp.isSuccessful) {
                val rawError = json.opt("error")
                val errObj = rawError as? JSONObject
                val type = errObj?.optString("type")?.takeIf { it.isNotBlank() }
                    ?: errObj?.optString("code")?.takeIf { it.isNotBlank() }
                val msg = when {
                    errObj != null -> errObj.optString("message").takeIf { it.isNotBlank() }
                        ?: "HTTP ${resp.code}"
                    rawError is String && rawError.isNotBlank() -> rawError
                    else -> json.optString("message").takeIf { it.isNotBlank() }
                        ?: "HTTP ${resp.code}"
                }
                if (resp.code == 401 && type == "panel_login_required") {
                    throw PanelLoginRequiredException(msg)
                }
                throw ApiHttpException(resp.code, type, msg)
            }
            return unwrap(json)
        }
    }

    suspend fun panelStatus(baseUrl: String): JSONObject = withContext(Dispatchers.IO) {
        exec(Request.Builder().url("$baseUrl/api/panel/status").get().build())
    }

    /** 返回 ALTCHA 挑战；无验证码或解析失败返回 null（直出 JSON，无 envelope）。 */
    suspend fun captcha(baseUrl: String): AltchaChallenge? = withContext(Dispatchers.IO) {
        val o = try {
            exec(Request.Builder().url("$baseUrl/api/panel/captcha").get().build())
        } catch (_: Exception) {
            return@withContext null
        }
        val challenge = o.optString("challenge")
        val salt = o.optString("salt")
        if (challenge.isBlank() || salt.isBlank()) return@withContext null
        AltchaChallenge(
            algorithm = o.optString("algorithm", "SHA-256"),
            challenge = challenge,
            maxnumber = o.optInt("maxnumber", 0),
            salt = salt,
            signature = o.optString("signature"),
        )
    }

    suspend fun login(
        baseUrl: String,
        username: String,
        password: String,
        captchaPayload: String?,
    ): AuthTokens = withContext(Dispatchers.IO) {
        val body = JSONObject().put("username", username).put("password", password)
        if (!captchaPayload.isNullOrBlank()) body.put("captcha", captchaPayload)
        val req = Request.Builder()
            .url("$baseUrl/api/panel/login?auth-mode=body")
            .post(body.toString().toRequestBody(JSON))
            .header("Accept", "application/json")
            .header("x-panel-auth-mode", "body")
            .build()
        val o = exec(req)
        val a = o.optString("accessToken")
        val r = o.optString("refreshToken")
        if (a.isBlank() || r.isBlank()) {
            throw ApiHttpException(200, "bad_token_response", "登录响应缺少 accessToken/refreshToken")
        }
        AuthTokens(a, r, o.optLong("expiresIn", 0L))
    }

    /**
     * 续期：只带 x-panel-refresh（上游 rotate_session 认该头）。
     * 鉴权被拒返回 null（→ 引导重登）；网络异常向上抛出（→ transient 错误）。
     */
    suspend fun refresh(baseUrl: String, refreshToken: String): AuthTokens? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$baseUrl/api/panel/refresh?auth-mode=body")
            .post("{}".toRequestBody(JSON))
            .header("Accept", "application/json")
            .header("x-panel-auth-mode", "body")
            .header("x-panel-refresh", refreshToken)
            .build()
        try {
            val o = exec(req)
            val a = o.optString("accessToken")
            val r = o.optString("refreshToken")
            if (a.isBlank() || r.isBlank()) null else AuthTokens(a, r, o.optLong("expiresIn", 0L))
        } catch (_: PanelLoginRequiredException) {
            null
        } catch (e: ApiHttpException) {
            if (e.code == 401) null else throw e
        }
    }

    suspend fun summary(
        baseUrl: String,
        accessToken: String,
        gatewayKey: String?,
        range: String,
    ): WidgetState = withContext(Dispatchers.IO) {
        val b = Request.Builder()
            .url("$baseUrl/api/stats/summary?range=$range")
            .get()
            .header("Accept", "application/json")
            .header("x-panel-token", accessToken)
            .header("Authorization", "Bearer $accessToken")
        if (!gatewayKey.isNullOrBlank()) b.header("x-api-key", gatewayKey)
        val o = exec(b.build())
        parseSummary(baseUrl, range, o)
    }

    private fun parseSummary(baseUrl: String, range: String, o: JSONObject): WidgetState {
        val ov = o.optJSONObject("overview") ?: JSONObject()

        val currency = o.optString("currency", "usd").trim().lowercase().ifBlank { "usd" }
        var rate = o.optDouble("exchangeRate", Double.NaN)
        if (!rate.isFinite() || rate <= 0.0) {
            val fxRate = o.optJSONObject("fx")?.optDouble("rate", Double.NaN) ?: Double.NaN
            if (fxRate.isFinite() && fxRate > 0.0) rate = fxRate
        }
        if (!rate.isFinite() || rate <= 0.0) rate = 7.2

        val requests = ov.optLong("requests", 0L)
        val successful = if (ov.has("successful")) ov.optLong("successful", 0L) else ov.optLong("success", 0L)
        val tokens = if (ov.has("tokens")) ov.optLong("tokens", 0L) else ov.optLong("totalTokens", 0L)

        val topModelObj = ov.optJSONObject("topModel")
        val topModel = topModelObj?.optString("model")?.takeIf { it.isNotBlank() }
        val topModelTokens = topModelObj?.optLong("tokens", 0L) ?: 0L
        val topModelPct = topModelObj?.optDouble("percentage", 0.0) ?: 0.0

        val daily = mutableListOf<TrendPoint>()
        o.optJSONArray("dailyTrend")?.let { arr ->
            for (i in 0 until arr.length()) {
                val d = arr.optJSONObject(i) ?: continue
                val date = d.optString("date")
                daily.add(
                    TrendPoint(
                        label = if (date.length >= 10) date.substring(5) else date,
                        tokens = d.optLong("tokens", d.optLong("totalTokens", 0L)),
                    )
                )
            }
        }

        // 今日/昨日只有 1 个点，趋势图改取 heatmap 最近 14 天，避免单柱无意义
        val trend: List<TrendPoint> = if (daily.size > 1) {
            daily.takeLast(14)
        } else {
            val heat = mutableListOf<TrendPoint>()
            o.optJSONArray("heatmap")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val d = arr.optJSONObject(i) ?: continue
                    val date = d.optString("date")
                    heat.add(
                        TrendPoint(
                            label = if (date.length >= 10) date.substring(5) else date,
                            tokens = d.optLong("tokens", 0L),
                        )
                    )
                }
            }
            heat.takeLast(14)
        }

        // 当前自然月每日用量（热力图数据源）：
        // 上游 heatmap 固定返回含今天在内的 365 天（与 range 无关、缺失日期补零），
        // 只截取当前自然月缓存；若响应没有 heatmap 则退回 dailyTrend 中属于本月的天。
        val ymNow = YearMonth.now()
        val currentMonth = String.format(Locale.US, "%04d-%02d", ymNow.year, ymNow.monthValue) // yyyy-MM
        val monthTokens = LinkedHashMap<String, Long>()
        fun collectMonth(arr: org.json.JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val d = arr.optJSONObject(i) ?: continue
                val date = d.optString("date")
                if (date.length >= 10 && date.startsWith(currentMonth)) {
                    monthTokens[date.substring(0, 10)] = d.optLong("tokens", d.optLong("totalTokens", 0L))
                }
            }
        }
        val heatArr = o.optJSONArray("heatmap")
        if (heatArr != null && heatArr.length() > 0) {
            collectMonth(heatArr)
        }
        // heatmap 缺失或没有当月条目（例如时区/字段异常）时退回 dailyTrend
        if (monthTokens.isEmpty()) {
            collectMonth(o.optJSONArray("dailyTrend"))
        }
        val monthDays = monthTokens.entries.sortedBy { it.key }.map { MonthDay(it.key, it.value) }

        val models = mutableListOf<RowStat>()
        o.optJSONArray("models")?.let { arr ->
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val label = m.optString("label").ifBlank {
                    m.optString("model").ifBlank { "未知模型" }
                }
                models.add(
                    RowStat(
                        label = label,
                        tokens = if (m.has("totalTokens")) m.optLong("totalTokens", 0L) else m.optLong("tokens", 0L),
                        requests = m.optLong("requests", 0L),
                        costUsd = m.optDouble("costUsd", 0.0),
                    )
                )
            }
        }
        models.sortWith(compareByDescending<RowStat> { it.tokens }.thenByDescending { it.requests })

        return WidgetState(
            configured = true,
            baseUrl = baseUrl,
            loading = false,
            needLogin = false,
            error = null,
            lastUpdated = System.currentTimeMillis(),
            rangeKey = range,
            rangeLabel = WidgetStateStore.rangeLabel(range),
            requests = requests,
            successful = successful,
            tokens = tokens,
            costUsd = ov.optDouble("costUsd", 0.0),
            unpricedRequests = ov.optLong("unpricedRequests", 0L),
            activeDays = ov.optInt("activeDays", 0),
            streak = ov.optInt("streak", 0),
            topModel = topModel,
            topModelTokens = topModelTokens,
            topModelPercentage = topModelPct,
            currency = currency,
            exchangeRate = rate,
            trend = trend,
            monthDays = monthDays,
            topModels = models.take(5),
            modelCount = models.count { it.tokens > 0 },
        )
    }
}
