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
 * 仅持久化 refreshToken（与可选网关 Key），不长期明文存密码。
 *
 * 重要：解密失败（密钥失效/数据损坏/Keystore 重置）时**清空对应密文并返回 null**，
 * 绝不向上抛异常 —— 调用方据此引导重新登录。
 */
object SecureStore {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "ag2a_widget_master"
    private const val PREFS = "ag2a_secure"
    private const val K_REFRESH = "refresh_token"
    private const val K_GATEWAY = "gateway_key"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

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

    private fun put(context: Context, key: String, value: String?) {
        val p = prefs(context).edit()
        if (value.isNullOrBlank()) {
            p.remove(key)
        } else {
            try {
                p.putString(key, encrypt(value))
            } catch (_: Exception) {
                // 加密失败（Keystore 异常）：不落盘明文，直接清除
                p.remove(key)
            }
        }
        p.apply()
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

    fun putRefreshToken(context: Context, token: String?) = put(context, K_REFRESH, token)
    fun getRefreshToken(context: Context): String? = get(context, K_REFRESH)
    fun hasRefreshToken(context: Context): Boolean = prefs(context).contains(K_REFRESH)

    fun putGatewayKey(context: Context, key: String?) = put(context, K_GATEWAY, key)
    fun getGatewayKey(context: Context): String? = get(context, K_GATEWAY)

    fun clearCredentials(context: Context) {
        prefs(context).edit().remove(K_REFRESH).remove(K_GATEWAY).apply()
    }
}