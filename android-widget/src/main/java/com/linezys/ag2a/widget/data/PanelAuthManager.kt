package com.linezys.ag2a.widget.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed class LoginResult {
    object Success : LoginResult()
    data class Failure(val message: String) : LoginResult()
}

/**
 * 面板鉴权编排。
 *
 * 登录：先查 /api/panel/status 决定是否需要 ALTCHA；成功后将
 * accessToken / refreshToken / expiresIn 加密保存。
 * 续期：优先使用未过期的缓存 access；过期前 60 秒或收到 401 时再用
 * refreshToken 换取新双令牌并滚动保存。所有续期经同一把互斥锁串行化，
 * 避免并发 worker 同时轮换 refresh 触发服务端重放检测。
 */
object PanelAuthManager {
    private const val EXPIRY_SKEW_MS = 60_000L
    private val refreshMutex = Mutex()

    suspend fun login(
        context: Context,
        port: Int,
        username: String,
        password: String,
        gatewayKey: String?,
    ): LoginResult {
        val baseUrl = WidgetStateStore.baseUrlFor(port)
        return try {
            val status = StatsRepository.panelStatus(baseUrl)
            val captchaEnabled = status.optBoolean("captchaEnabled", false)
            val provider = status.optString("captchaProvider", "altcha")

            var payload: String? = null
            if (captchaEnabled) {
                if (!provider.equals("altcha", ignoreCase = true)) {
                    return LoginResult.Failure(
                        "当前验证码类型（$provider）不支持自动求解。请在面板关闭验证码，或改用 ALTCHA。"
                    )
                }
                val challenge = StatsRepository.captcha(baseUrl)
                    ?: return LoginResult.Failure("无法获取验证码挑战，请重试")
                // ⛔ 求解是最多 500 万次 SHA-256 的纯 CPU 循环：调用方多为 lifecycleScope
                //    （Main.immediate），不切 dispatcher 会直接阻塞主线程导致 ANR。
                payload = withContext(Dispatchers.Default) { AltchaSolver.solve(challenge) }
            }

            val tokens = StatsRepository.login(baseUrl, username, password, payload)
            SecureStore.putSession(
                context = context,
                accessToken = tokens.access,
                refreshToken = tokens.refresh,
                expiresInSeconds = tokens.expiresIn,
            )
            SecureStore.putGatewayKey(context, gatewayKey?.trim()?.takeIf { it.isNotEmpty() })
            LoginResult.Success
        } catch (e: PanelLoginRequiredException) {
            LoginResult.Failure("登录被拒绝：用户名或密码错误")
        } catch (e: ApiHttpException) {
            LoginResult.Failure(e.message ?: "登录失败（HTTP ${e.code}）")
        } catch (e: Exception) {
            LoginResult.Failure("无法连接网关：${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * 获取可用 access token。
     * 返回 null = 无凭据或续期被拒（→ 引导重登）；网络异常向上抛出（→ transient 错误）。
     */
    suspend fun obtainAccessToken(
        context: Context,
        forceRefresh: Boolean = false,
    ): String? = refreshMutex.withLock {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = SecureStore.getAccessToken(context)
            val expiry = SecureStore.getAccessExpiry(context)
            if (!cached.isNullOrBlank() && expiry > now + EXPIRY_SKEW_MS) return@withLock cached
        }
        val refreshToken = SecureStore.getRefreshToken(context)
        if (refreshToken.isNullOrBlank()) {
            return@withLock null
        }
        val baseUrl = WidgetStateStore.baseUrl(context)
        val tokens = StatsRepository.refresh(baseUrl, refreshToken)
        if (tokens == null) {
            // refresh 被拒（过期/重放/撤销）：清掉会话，让 UI 引导重新登录
            SecureStore.clearSession(context)
            return@withLock null
        }
        SecureStore.putSession(
            context = context,
            accessToken = tokens.access,
            refreshToken = tokens.refresh,
            expiresInSeconds = tokens.expiresIn,
            nowMs = now,
        )
        tokens.access
    }

    suspend fun logout(context: Context) {
        SecureStore.clearSession(context)
    }
}
