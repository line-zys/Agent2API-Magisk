package com.linezys.ag2a.widget.data

import android.util.Base64
import org.json.JSONObject
import java.security.MessageDigest

/** ALTCHA 挑战（GET /api/panel/captcha）。 */
data class AltchaChallenge(
    val algorithm: String,
    val challenge: String,
    val maxnumber: Int,
    val salt: String,
    val signature: String,
)

/**
 * ALTCHA proof-of-work 求解器。
 * 算法与上游手机面板一致：找 n∈[0,maxnumber] 使 SHA-256(salt + n) == challenge，
 * payload = base64(JSON{algorithm,challenge,number,salt,signature})。
 *
 * 口径：captcha 默认开（模块 env CAPTCHA_ENABLED=0 未 export 进网关），
 * 可在面板关闭或修 service.sh export；PanelAuthManager 先查 /api/panel/status，
 * captchaEnabled=false 时跳过本求解器。
 */
object AltchaSolver {
    fun solve(c: AltchaChallenge): String {
        val md = MessageDigest.getInstance("SHA-256")
        val target = c.challenge.lowercase()
        val upper = c.maxnumber.coerceIn(0, 1_000_000)
        for (n in 0..upper) {
            md.reset()
            val digest = md.digest((c.salt + n).toByteArray(Charsets.UTF_8))
            if (toHex(digest) == target) {
                val payload = JSONObject()
                    .put("algorithm", c.algorithm)
                    .put("challenge", c.challenge)
                    .put("number", n)
                    .put("salt", c.salt)
                    .put("signature", c.signature)
                return Base64.encodeToString(
                    payload.toString().toByteArray(Charsets.UTF_8),
                    Base64.NO_WRAP
                )
            }
        }
        throw IllegalStateException("ALTCHA 求解失败：未找到匹配 number")
    }

    private fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }
}