package com.locator.app.core.license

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
 * 授权数据的加密存储。
 *
 * 密钥由 Android Keystore 生成并保管，私钥材料不出安全硬件（有 TEE/SE 的机器上），
 * 应用只能拿它做加解密，无法读取密钥本身。这样即使把 SharedPreferences 文件
 * 拷出来，也解不出剩余次数，改文件只会让解密失败（按未激活处理），
 * 而不是像明文那样「把 5 改成 500」。
 *
 * 存储格式：AES-256-GCM，IV(12B) + 密文 + 认证标签，整体 Base64 后写入 prefs。
 *
 * 边界：root 设备可以 hook 应用进程直接调用解密接口，Keystore 挡不住这种情况。
 * 真正的额度以服务端为准，本地这一层只防「改文件」这类低成本绕过。
 */
object SecureStore {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "locator_license_key"
    private const val PREF = "locator_vault"
    private const val K_BLOB = "blob"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12

    fun read(context: Context): String? {
        val blob = context
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(K_BLOB, null)
            ?: return null

        return runCatching {
            val raw = Base64.decode(blob, Base64.NO_WRAP)
            if (raw.size <= IV_BYTES) return@runCatching null
            val iv = raw.copyOfRange(0, IV_BYTES)
            val body = raw.copyOfRange(IV_BYTES, raw.size)

            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        }.getOrNull() // 密钥失效、数据被改、系统升级导致解不开，一律当没有
    }

    fun write(context: Context, plain: String): Boolean = runCatching {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val blob = Base64.encodeToString(cipher.iv + body, Base64.NO_WRAP)

        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .putString(K_BLOB, blob)
            .commit()
    }.getOrDefault(false)

    fun clear(context: Context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // 不要求解锁设备才能用：定位工具常在锁屏状态下启动模拟
                .setUserAuthenticationRequired(false)
                .build()
        )
        return generator.generateKey()
    }
}
