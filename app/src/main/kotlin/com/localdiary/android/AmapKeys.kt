package com.localdiary.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.*
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal fun validMapKey(value: String) = value.isEmpty() || value.matches(Regex("[0-9a-fA-F]{32}"))

// Only the two service credentials live here. Never serialize them into journal archives.
internal class AmapKeys(
    context: Context, private val store: String = "place-search",
    private val defaultMap: String = BuildConfig.PERSONAL_AMAP_ANDROID,
    private val defaultWeb: String = BuildConfig.PERSONAL_AMAP_WEB
) {
    private val prefs = context.getSharedPreferences(store, Context.MODE_PRIVATE)
    private val alias = "localdiary.$store.amap"
    private class Values(val android: String, val web: String)
    private var values by mutableStateOf(Values("", ""))
    val android get() = values.android
    val web get() = values.web
    var unreadable by mutableStateOf(false)
        private set

    init {
        val encoded = prefs.getString("amap-keys-v1", null)
        if (encoded != null) {
            try {
                val bytes = Base64.decode(encoded, Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, secret(false), GCMParameterSpec(128, bytes, 0, 12))
                val parts = String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8).split('/')
                check(parts.size == 2 && parts.all(::validMapKey))
                values = Values(
                    if (parts[0].isEmpty() && prefs.getBoolean("inherit-map", false)) defaultMap else parts[0],
                    if (parts[1].isEmpty() && prefs.getBoolean("inherit-web", false)) defaultWeb else parts[1]
                )
            } catch (_: Exception) {
                unreadable = true
            }
        } else {
            // Migrate only an explicit on-device Web key from previous versions.
            val legacy = prefs.getString("amap-web-key", null)?.trim()
            if (!legacy.isNullOrEmpty()) {
                unreadable = !save(defaultMap, legacy)
            } else if (!prefs.getBoolean("amap-defaults-dismissed", false)) {
                // Personal defaults are used in memory only. Do not copy them to a shared installation.
                values = Values(defaultMap, defaultWeb)
            }
        }
    }

    private fun secret(create: Boolean): SecretKey {
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keystore.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    @Synchronized
    fun save(android: String, web: String): Boolean {
        if (!validMapKey(android) || !validMapKey(web) || (android.isNotEmpty() && android == web)) return false
        return try {
            val edit = prefs.edit().remove("amap-web-key").remove("inherit-map").remove("inherit-web")
            if (android.isEmpty() && web.isEmpty()) {
                edit.remove("amap-keys-v1")
                if (defaultMap.isNotEmpty() || defaultWeb.isNotEmpty()) {
                    edit.putBoolean("amap-defaults-dismissed", true)
                }
            }
            else {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, secret(true))
                check(cipher.iv.size == 12)
                // A default belongs to the installed build. Keep explicit clears distinct from defaults.
                val inheritMap = android.isNotEmpty() && android == defaultMap
                val inheritWeb = web.isNotEmpty() && web == defaultWeb
                if (inheritMap) edit.putBoolean("inherit-map", true)
                if (inheritWeb) edit.putBoolean("inherit-web", true)
                val mapOverride = if (inheritMap) "" else android
                val webOverride = if (inheritWeb) "" else web
                val data = cipher.iv + cipher.doFinal("$mapOverride/$webOverride".toByteArray())
                edit.putString("amap-keys-v1", Base64.encodeToString(data, Base64.NO_WRAP))
            }
            if (!edit.commit()) return false
            values = Values(android, web)
            unreadable = false
            true
        } catch (_: Exception) {
            false
        }
    }
}
