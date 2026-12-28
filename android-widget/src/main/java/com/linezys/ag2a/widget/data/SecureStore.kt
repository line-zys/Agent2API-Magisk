package com.linezys.ag2a.widget.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 用 Android Keystore 的 AES-GCM 密钥加密敏感凭据。
 *
 * 保存内容：refreshToken、accessToken + 过期时刻、可选网关 API Key。
 * 不保存明文密码。解密失败（密钥失效/数据损坏/Keystore 重置）时清掉对应密文并返回 null，
 * 绝不抛异常 —— 调用方据此引导重新登录。
 */
object SecureStore {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "ag2a_widget_master"
    private const val PREFS = "ag2a_secure"
    private const val K_REFRESH = "refresh_token"
    private const val K_ACCESS = "access_token"
    private const val K_EXPIRY = "access_expiry"
    private const val K_GATEWAY = "gateway_key"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val IV_LEN = 12
    private const val TAG_BITS = 128
    private const val DEFAULT_ACCESS_TTL_MS = 2 * 60 * 60 * 1000L

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    @Synchronized
    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val blob = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, blob, 0, iv.size)
        System.arraycopy(ct, 0, blob, iv.size, ct.size)
        return Base64.encodeToString(blob, Base64.NO_WRAP)
    }

    /** 解密；任何异常都返回 null（不抛出）。 */
    @Synchronized
    private fun decrypt(blob: String): String? {
        return try {
            val raw = Base64.decode(blob, Base64.NO_WRAP)
            if (raw.size <= IV_LEN) return null
            val iv = raw.copyOfRange(0, IV_LEN)
            val ct = raw.copyOfRange(IV_LEN, raw.size)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun putInto(
        editor: android.content.SharedPreferences.Editor,
        key: String,
        value: String?,
    ) {
        if (value.isNullOrBlank()) {
            editor.remove(key)
        } else {
            try {
                editor.putString(key, encrypt(value))
            } catch (_: Exception) {
                // 加密失败（Keystore 异常）：不落盘明文，直接清除
                editor.remove(key)
            }
        }
    }

    private fun put(context: Context, key: String, value: String?) {
        val editor = prefs(context).edit()
        putInto(editor, key, value)
        editor.apply()
    }

    private fun get(context: Context, key: String): String? {
        val blob = prefs(context).getString(key, null) ?: return null
        val plain = decrypt(blob)
        if (plain == null) {
            // 解密失败：清掉坏密文，引导重登
            prefs(context).edit().remove(key).apply()
        }
        return plain
    }

    /** 保存会话双令牌与 access 过期时刻。 */
    @Synchronized
    fun putSession(
        context: Context,
        accessToken: String,
        refreshToken: String,
        expiresInSeconds: Long,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val ttlMs = if (expiresInSeconds > 0) expiresInSeconds * 1000L else DEFAULT_ACCESS_TTL_MS
        // 三个键必须一次落盘：分开 apply 时进程中途被杀会留下
        // 「新 access + 旧 refresh」或「有令牌但过期时刻是旧的」这种半截会话。
        val editor = prefs(context).edit()
        putInto(editor, K_ACCESS, accessToken)
        putInto(editor, K_REFRESH, refreshToken)
        editor.putLong(K_EXPIRY, nowMs + ttlMs)
        editor.apply()
    }

    fun getAccessToken(context: Context): String? = get(context, K_ACCESS)
    fun getRefreshToken(context: Context): String? = get(context, K_REFRESH)

    fun getAccessExpiry(context: Context): Long = prefs(context).getLong(K_EXPIRY, 0L)

    /** 只清令牌（access/refresh/过期时刻），保留网关 Key 等非会话配置。 */
    @Synchronized
    fun clearSession(context: Context) {
        prefs(context).edit()
            .remove(K_ACCESS)
            .remove(K_REFRESH)
            .remove(K_EXPIRY)
            .apply()
    }

    fun putGatewayKey(context: Context, key: String?) = put(context, K_GATEWAY, key)
    fun getGatewayKey(context: Context): String? = get(context, K_GATEWAY)

    @Synchronized
    fun clearAll(context: Context) {
        prefs(context).edit()
            .remove(K_ACCESS)
            .remove(K_REFRESH)
            .remove(K_EXPIRY)
            .remove(K_GATEWAY)
            .apply()
    }
}
