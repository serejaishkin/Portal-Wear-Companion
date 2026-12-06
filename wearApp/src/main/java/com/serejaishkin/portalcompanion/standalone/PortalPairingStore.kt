package com.serejaishkin.portalcompanion.standalone

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the Portal client ID encrypted with an Android Keystore AES-GCM key.
 * The Bluetooth MAC and display name are encrypted together with the client ID.
 */
class PortalPairingStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("portal_standalone_pairing", Context.MODE_PRIVATE)

    data class SavedPair(val macAddress: String, val deviceName: String, val clientId: String)

    fun save(pair: SavedPair) {
        val json = JSONObject()
            .put("macAddress", pair.macAddress)
            .put("deviceName", pair.deviceName)
            .put("clientId", pair.clientId)
            .toString()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
        val combined = cipher.iv + encrypted
        check(preferences.edit().putString(KEY_DATA, Base64.encodeToString(combined, Base64.NO_WRAP)).commit()) {
            "Could not save paired Portal PC"
        }
    }

    fun load(): SavedPair? {
        val encoded = preferences.getString(KEY_DATA, null) ?: return null
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            require(combined.size > IV_LENGTH)
            val iv = combined.copyOfRange(0, IV_LENGTH)
            val encrypted = combined.copyOfRange(IV_LENGTH, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
            val json = JSONObject(cipher.doFinal(encrypted).toString(Charsets.UTF_8))
            SavedPair(
                macAddress = json.getString("macAddress"),
                deviceName = json.optString("deviceName"),
                clientId = json.getString("clientId")
            )
        } catch (_: Exception) {
            clear()
            null
        }
    }

    fun clear() {
        preferences.edit().remove(KEY_DATA).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val KEY_ALIAS = "portal_standalone_pairing_key"
        const val KEY_DATA = "encrypted_pairing"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_LENGTH_BITS = 128
    }
}
