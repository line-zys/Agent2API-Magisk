package com.linezys.ag2a.widget.data

import android.content.Context

sealed class LoginResult {
    object Success : LoginResult()
    data class Failure(val message: String) : LoginResult()
}

/**
 * 面板鉴权编排。
 * 登录：先查 /api/panel/status；captchaEnabled=false 跳过验证码，
 *       否则 ALTCHA 自动求解（其它 provider 暂不支持，提示去面板关闭）。
 * 续期：只持久化 refreshToken，每次用其换取新 access（并滚动 refresh）。
 */
object PanelAuthManager {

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
                if (provider != "altcha") {
                    return LoginResult.Failure(
                        "当前验证码类型（$provider）不支持自动求解。请在面板关闭验证码，或改用 ALTCHA。"
                    )
                }
                val challenge = StatsRepository.captcha(baseUrl)
                    ?: return LoginResult.Failure("无法获取验证码挑战，请重试")
                payload = AltchaSolver.solve(challenge)
            }

            val tokens = StatsRepository.login(baseUrl, username, password, payload)
            SecureStore.putRefreshToken(context, tokens.refresh)
            SecureStore.putGatewayKey(context, gatewayKey?.takeIf { it.isNotBlank() })
            WidgetStateStore.saveConfig(context, baseUrl, port, username)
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
     * 用持久化的 refreshToken 换取 access。
     * 返回 null = 无凭据或续期被拒（→ 引导重登）；网络异常向上抛出（→ transient 错误）。
     */
    suspend fun obtainAccessToken(context: Context, baseUrl: String): String? {
        val rt = SecureStore.getRefreshToken(context) ?: return null
        val tokens = StatsRepository.refresh(baseUrl, rt) ?: return null
        // 滚动保存新的 refreshToken
        SecureStore.putRefreshToken(context, tokens.refresh)
        return tokens.access
    }

    fun logout(context: Context) {
        SecureStore.clearCredentials(context)
    }
}