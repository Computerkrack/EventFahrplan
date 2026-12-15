package nerd.tuxmobil.fahrplan.congress.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import org.json.JSONObject
import java.nio.charset.StandardCharsets.UTF_8
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class NextcloudCredentialsStore(context: Context) {

    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun read(): NextcloudSyncConfig? {
        val encryptedValue = preferences.getString(CONFIG_KEY, null) ?: return null
        val decoded = Base64.decode(encryptedValue, Base64.NO_WRAP)
        val iv = decoded.copyOfRange(0, GCM_IV_LENGTH)
        val ciphertext = decoded.copyOfRange(GCM_IV_LENGTH, decoded.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val json = JSONObject(String(cipher.doFinal(ciphertext), UTF_8))
        return NextcloudSyncConfig(
            serverUrl = json.getString(SERVER_URL_KEY),
            username = json.getString(USERNAME_KEY),
            appPassword = json.getString(APP_PASSWORD_KEY),
            enabled = json.getBoolean(ENABLED_KEY),
        )
    }

    fun save(config: NextcloudSyncConfig) {
        val json = JSONObject()
            .put(SERVER_URL_KEY, config.serverUrl)
            .put(USERNAME_KEY, config.username)
            .put(APP_PASSWORD_KEY, config.appPassword)
            .put(ENABLED_KEY, config.enabled)
            .toString()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(json.toByteArray(UTF_8))
        val value = cipher.iv + encrypted
        check(preferences.edit().putString(CONFIG_KEY, Base64.encodeToString(value, Base64.NO_WRAP)).commit()) {
            "Could not save encrypted Nextcloud credentials."
        }
    }

    fun clear() {
        preferences.edit { remove(CONFIG_KEY) }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        val existingKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existingKey != null) return existingKey

        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE).run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "nextcloud_sync"
        const val CONFIG_KEY = "encrypted_config"
        const val KEY_ALIAS = "eventfahrplan_nextcloud_sync"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LENGTH = 12
        const val GCM_TAG_LENGTH_BITS = 128
        const val SERVER_URL_KEY = "server_url"
        const val USERNAME_KEY = "username"
        const val APP_PASSWORD_KEY = "app_password"
        const val ENABLED_KEY = "enabled"
    }
}
