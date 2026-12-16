/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * On-device Curve25519 WireGuard keypair generation and AndroidKeyStore AES-GCM persistence.
 */
package io.braveo.vpn.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.wireguard.crypto.Key
import com.wireguard.crypto.KeyPair
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface VpnKeyStore {
    fun getOrCreateKeyPair(): KeyPair
    fun rotateDeviceKeys(): KeyPair
    fun saveEncryptedBlob(key: String, plainText: String)
    fun readEncryptedBlob(key: String): String?
    fun deleteEncryptedBlob(key: String)
}

class KeystoreBackedVpnKeyStore(
    context: Context
) : VpnKeyStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    override fun getOrCreateKeyPair(): KeyPair {
        val existingPrivate = readDecryptedPrivateKey()
        if (existingPrivate != null) {
            return runCatching { KeyPair(Key.fromBase64(existingPrivate)) }
                .getOrElse { generateAndSaveKeyPair() }
        }
        return generateAndSaveKeyPair()
    }

    @Synchronized
    override fun rotateDeviceKeys(): KeyPair = generateAndSaveKeyPair()

    @Synchronized
    override fun saveEncryptedBlob(key: String, plainText: String) {
        val secretKey = getOrCreateAesKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        prefs.edit()
            .putString("${key}_ct", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString("${key}_iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()
    }

    @Synchronized
    override fun readEncryptedBlob(key: String): String? {
        val cipherB64 = prefs.getString("${key}_ct", null) ?: return null
        val ivB64 = prefs.getString("${key}_iv", null) ?: return null
        return runCatching {
            val secretKey = getOrCreateAesKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP))
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
            val plain = cipher.doFinal(Base64.decode(cipherB64, Base64.NO_WRAP))
            String(plain, Charsets.UTF_8)
        }.getOrNull()
    }

    @Synchronized
    override fun deleteEncryptedBlob(key: String) {
        prefs.edit()
            .remove("${key}_ct")
            .remove("${key}_iv")
            .apply()
    }

    private fun generateAndSaveKeyPair(): KeyPair {
        val pair = KeyPair()
        saveEncryptedPrivateKey(pair.privateKey.toBase64())
        return pair
    }

    private fun saveEncryptedPrivateKey(privateKeyBase64: String) {
        val secretKey = getOrCreateAesKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val encrypted = cipher.doFinal(privateKeyBase64.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        prefs.edit()
            .putString(KEY_PRIVATE_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_PRIVATE_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()
    }

    private fun readDecryptedPrivateKey(): String? {
        val cipherB64 = prefs.getString(KEY_PRIVATE_CIPHERTEXT, null) ?: return null
        val ivB64 = prefs.getString(KEY_PRIVATE_IV, null) ?: return null
        return runCatching {
            val secretKey = getOrCreateAesKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP))
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
            val plain = cipher.doFinal(Base64.decode(cipherB64, Base64.NO_WRAP))
            String(plain, Charsets.UTF_8)
        }.getOrNull()
    }

    private fun getOrCreateAesKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "braveo_wg_private_key_aes"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "braveo_vpn_keystore"
        private const val KEY_PRIVATE_CIPHERTEXT = "wg_priv_ct"
        private const val KEY_PRIVATE_IV = "wg_priv_iv"
    }
}
