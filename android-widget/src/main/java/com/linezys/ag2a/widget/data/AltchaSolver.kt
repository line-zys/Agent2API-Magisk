package com.linezys.ag2a.widget.data

import android.util.Base64
import org.json.JSONObject
import java.security.MessageDigest

/** ALTCHA 挑战（GET /api/panel/captcha，直出 JSON）。 */
data class AltchaChallenge(
    val algorithm: String,
    val challenge: String,
    val maxnumber: Int,
    val salt: String,
    val signature: String,
)

/**
 * ALTCHA proof-of-work 求解器（与上游 ui-shared/altcha.ts 同口径）：
 * 找 n ∈ [0, maxnumber] 使 hex(SHA-256(salt + n)) == challenge，
 * payload = base64(JSON{algorithm, challenge, number, salt, signature})。
 */
object AltchaSolver {
    fun solve(c: AltchaChallenge): String {
        val md = MessageDigest.getInstance("SHA-256")
        val target = c.challenge.trim().lowercase()
        val upper = c.maxnumber.coerceIn(0, 5_000_000)
        for (n in 0..upper) {
            val digest = md.digest((c.salt + n.toString()).toByteArray(Charsets.UTF_8))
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
        val table = "0123456789abcdef"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(table[v ushr 4])
            sb.append(table[v and 0x0F])
        }
        return sb.toString()
    }
}
