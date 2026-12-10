package com.omvapp.android

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 密码加密。
 *
 * 方案：Android Keystore 中生成一把 AES-256 密钥（硬件支持时存放在 TEE/StrongBox 中，
 * 密钥材料永远不出现在应用进程内、不可导出），使用 AES/GCM/NoPadding 认证加密：
 *  - 每次加密使用 Keystore 生成的随机 12 字节 IV；
 *  - 128 bit 认证标签，防篡改；
 *  - 以账户 ID 作为 AAD（附加认证数据），密文无法被挪用到其它账户。
 *
 * 说明：哈希是单向的，而 App 需要把明文密码提交给 OMV 完成登录，所以只能使用可逆的
 * 对称加密；这与主流 App（如浏览器的密码管理器、Jetpack Security）保存凭据的做法一致。
 */
object CryptoManager {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "omvapp_credentials_aes_gcm_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val PREFIX = "v1"

    /** 缓存 Keystore 密钥句柄（不含明文密钥材料），避免每次加解密重复进行 Keystore IPC。 */
    @Volatile
    private var cachedKey: SecretKey? = null

    private fun getOrCreateKey(): SecretKey {
        cachedKey?.let { return it }
        return synchronized(this) {
            cachedKey?.let { return@synchronized it }
            val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            val existing = (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            val key = existing ?: run {
                val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build()
                gen.init(spec)
                gen.generateKey()
            }
            cachedKey = key
            key
        }
    }

    fun encrypt(plain: String, aad: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return listOf(PREFIX, b64(cipher.iv), b64(ct)).joinToString(":")
    }

    fun decrypt(blob: String, aad: String): String {
        val parts = blob.split(":")
        require(parts.size == 3 && parts[0] == PREFIX) { "Unknown cipher format" }
        val iv = Base64.decode(parts[1], Base64.NO_WRAP)
        val ct = Base64.decode(parts[2], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
}
