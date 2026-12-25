package com.linezys.ag2a.widget.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 面板会话失效（401 panel_login_required）→ 需重新登录。 */
class PanelLoginRequiredException(message: String) : Exception(message)

/** 其它 HTTP 错误（含 401 invalid_api_key）。 */
class ApiHttpException(val code: Int, val type: String?, message: String) : Exception(message)

data class AuthTokens(val access: String, val refresh: String, val expiresIn: Long)

/**
 * 本机网关 HTTP 封装。
 * - envelope 兼容 {data:{…}} 与直出对象（unwrap）。
 * - 统计接口需面板会话：x-panel-token + Authorization: Bearer。
 * - x-api-key 为可选高级项（仅当服务端要求时附带）。
 */
object StatsRepository {
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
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
                val err = json.optJSONObject("error")
                val type = err?.optString("type")?.takeIf { it.isNotBlank() }
                    ?: err?.optString("code")?.takeIf { it.isNotBlank() }
                val msg = err?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP ${resp.code}"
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

    /** 返回 ALTCHA 挑战；无验证码或解析失败返回 null。 */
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
     * 续期。按“只持久化 refreshToken”约束，默认仅带 x-panel-refresh。
     * 需确认：若服务端要求 x-panel-token，可传入 accessToken 一并附带。
     * 鉴权失败返回 null（→ 引导重登）；网络异常向上抛出（→  transient 错误）。
     */
    suspend fun refresh(
        baseUrl: String,
        refreshToken: String,
        accessToken: String? = null,
    ): AuthTokens? = withContext(Dispatchers.IO) {
        val b = Request.Builder()
            .url("$baseUrl/api/panel/refresh")
            .post("{}".toRequestBody(JSON))
            .header("Accept", "application/json")
            .header("x-panel-refresh", refreshToken)
            .header("x-panel-auth-mode", "body")
        if (!accessToken.isNullOrBlank()) b.header("x-panel-token", accessToken)
        try {
            val o = exec(b.build())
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
        val currency = o.optString("currency", "usd").ifBlank { "usd" }
        var rate = o.optDouble("exchangeRate", 7.2)
        o.optJSONObject("fx")?.optDouble("rate")?.takeIf { it > 0 }?.let { rate = it }
        if (!(rate > 0)) rate = 7.2

        val trend = mutableListOf<TrendPoint>()
        o.optJSONArray("dailyTrend")?.let { arr ->
            for (i in 0 until arr.length()) {
                val d = arr.optJSONObject(i) ?: continue
                val date = d.optString("date")
                trend.add(
                    TrendPoint(
                        label = if (date.length >= 10) date.substring(5) else date,
                        tokens = d.optLong("tokens", d.optLong("totalTokens")),
                        requests = d.optLong("requests"),
                    )
                )
            }
        }

        val models = mutableListOf<RowStat>()
        o.optJSONArray("models")?.let { arr ->
            for (i in 0 until minOf(arr.length(), 5)) {
                val m = arr.optJSONObject(i) ?: continue
                models.add(
                    RowStat(
                        label = m.optString("label").ifBlank { m.optString("model", "未知模型") },
                        tokens = m.optLong("totalTokens", m.optLong("tokens")),
                        requests = m.optLong("requests"),
                        costUsd = m.optDouble("costUsd", 0.0),
                    )
                )
            }
        }

        return WidgetState(
            configured = true,
            baseUrl = baseUrl,
            loading = false,
            needLogin = false,
            error = null,
            lastUpdated = System.currentTimeMillis(),
            rangeLabel = rangeLabel(range),
            requests = ov.optLong("requests"),
            successful = ov.optLong("successful"),
            tokens = ov.optLong("tokens"),
            costUsd = ov.optDouble("costUsd", 0.0),
            unpricedRequests = ov.optLong("unpricedRequests"),
            activeDays = ov.optInt("activeDays"),
            streak = ov.optInt("streak"),
            topModel = ov.optJSONObject("topModel")?.optString("model")?.takeIf { it.isNotBlank() },
            currency = currency,
            exchangeRate = rate,
            trend = trend.takeLast(14),
            topModels = models,
        )
    }

    private fun rangeLabel(range: String): String = when (range) {
        "today" -> "今天"
        "yesterday" -> "昨天"
        "7" -> "近 7 天"
        "30" -> "近 30 天"
        "month" -> "本月"
        "all" -> "全部"
        "custom" -> "自定义"
        else -> range
    }
}