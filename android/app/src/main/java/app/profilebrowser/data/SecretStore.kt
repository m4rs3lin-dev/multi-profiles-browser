package app.profilebrowser.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Логины и пароли прокси — только в EncryptedSharedPreferences (ключ в Android Keystore). */
class SecretStore(context: Context) {
    private val prefs: SharedPreferences = run {
        val key = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context.applicationContext, "proxy_secrets", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun put(proxyId: String, login: String, password: String) {
        prefs.edit().putString("$proxyId.l", login).putString("$proxyId.p", password).apply()
    }

    fun login(proxyId: String): String = prefs.getString("$proxyId.l", "") ?: ""
    fun password(proxyId: String): String = prefs.getString("$proxyId.p", "") ?: ""

    fun remove(proxyId: String) {
        prefs.edit().remove("$proxyId.l").remove("$proxyId.p").apply()
    }
}
