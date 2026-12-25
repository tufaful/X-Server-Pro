package com.example.data

import android.content.Context
import android.os.Environment
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.SharedScopeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light")
}

enum class AppLanguage(val code: String, val label: String) {
    EN("en", "English"),
    BN("bn", "বাংলা")
}

data class ServerConfig(
    val port: Int = 8080,
    val scopeMode: SharedScopeMode = SharedScopeMode.FULL_DEVICE,
    val customDirectory: String = defaultDownloadsPath(),
    val requirePin: Boolean = false,
    val pinCode: String = "1234",
    val readOnlyMode: Boolean = false,
    val uploadOnlyMode: Boolean = false,
    val showHiddenFiles: Boolean = false,
    val idleTimeoutMinutes: Int = 0, // 0 = Off
    val maxUploadSizeMb: Int = 0,    // 0 = Unlimited
    val smartWakeLock: Boolean = true,
    val appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val appLanguage: AppLanguage = AppLanguage.EN
) {
    val maxUploadBytes: Long
        get() = if (maxUploadSizeMb <= 0) 0L else maxUploadSizeMb.toLong() * 1024L * 1024L

    val effectiveCustomDirectory: String?
        get() = if (scopeMode == SharedScopeMode.CUSTOM_DIRECTORY) customDirectory else null

    companion object {
        fun defaultDownloadsPath(): String {
            return try {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)?.absolutePath
                    ?: "/storage/emulated/0/Download"
            } catch (_: Exception) {
                "/storage/emulated/0/Download"
            }
        }
    }
}

private val Context.serverSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "xserver_pro_settings"
)

class ServerPreferencesRepository(private val context: Context) {

    private object Keys {
        val PORT = intPreferencesKey("server_port")
        val SCOPE_MODE = stringPreferencesKey("scope_mode")
        val CUSTOM_DIRECTORY = stringPreferencesKey("custom_directory")
        val REQUIRE_PIN = booleanPreferencesKey("require_pin")
        val PIN_CODE = stringPreferencesKey("pin_code")
        val READ_ONLY_MODE = booleanPreferencesKey("read_only_mode")
        val UPLOAD_ONLY_MODE = booleanPreferencesKey("upload_only_mode")
        val SHOW_HIDDEN_FILES = booleanPreferencesKey("show_hidden_files")
        val IDLE_TIMEOUT_MINUTES = intPreferencesKey("idle_timeout_minutes")
        val MAX_UPLOAD_SIZE_MB = intPreferencesKey("max_upload_size_mb")
        val SMART_WAKE_LOCK = booleanPreferencesKey("smart_wake_lock")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
    }

    val configFlow: Flow<ServerConfig> = context.serverSettingsDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val scopeName = prefs[Keys.SCOPE_MODE]
            val scopeMode = try {
                if (scopeName != null) SharedScopeMode.valueOf(scopeName) else SharedScopeMode.FULL_DEVICE
            } catch (_: Exception) {
                SharedScopeMode.FULL_DEVICE
            }

            val themeName = prefs[Keys.APP_THEME_MODE]
            val themeMode = try {
                if (themeName != null) AppThemeMode.valueOf(themeName) else AppThemeMode.SYSTEM
            } catch (_: Exception) {
                AppThemeMode.SYSTEM
            }

            val langName = prefs[Keys.APP_LANGUAGE]
            val language = try {
                if (langName != null) AppLanguage.valueOf(langName) else AppLanguage.EN
            } catch (_: Exception) {
                AppLanguage.EN
            }

            val storedPort = prefs[Keys.PORT] ?: 8080
            val safePort = if (storedPort in 1024..65535) storedPort else 8080

            val readOnly = prefs[Keys.READ_ONLY_MODE] ?: false
            val uploadOnly = if (readOnly) false else (prefs[Keys.UPLOAD_ONLY_MODE] ?: false)

            ServerConfig(
                port = safePort,
                scopeMode = scopeMode,
                customDirectory = prefs[Keys.CUSTOM_DIRECTORY] ?: ServerConfig.defaultDownloadsPath(),
                requirePin = prefs[Keys.REQUIRE_PIN] ?: false,
                pinCode = prefs[Keys.PIN_CODE] ?: "1234",
                readOnlyMode = readOnly,
                uploadOnlyMode = uploadOnly,
                showHiddenFiles = prefs[Keys.SHOW_HIDDEN_FILES] ?: false,
                idleTimeoutMinutes = (prefs[Keys.IDLE_TIMEOUT_MINUTES] ?: 0).coerceAtLeast(0),
                maxUploadSizeMb = (prefs[Keys.MAX_UPLOAD_SIZE_MB] ?: 0).coerceAtLeast(0),
                smartWakeLock = prefs[Keys.SMART_WAKE_LOCK] ?: true,
                appThemeMode = themeMode,
                appLanguage = language
            )
        }

    suspend fun updatePort(port: Int) {
        if (port !in 1024..65535) return
        context.serverSettingsDataStore.edit { it[Keys.PORT] = port }
    }

    suspend fun updateScopeMode(mode: SharedScopeMode) {
        context.serverSettingsDataStore.edit { it[Keys.SCOPE_MODE] = mode.name }
    }

    suspend fun updateCustomDirectory(path: String) {
        context.serverSettingsDataStore.edit { it[Keys.CUSTOM_DIRECTORY] = path }
    }

    suspend fun updatePinProtection(enabled: Boolean) {
        context.serverSettingsDataStore.edit { it[Keys.REQUIRE_PIN] = enabled }
    }

    suspend fun updatePinCode(pin: String) {
        context.serverSettingsDataStore.edit { it[Keys.PIN_CODE] = pin }
    }

    suspend fun updateReadOnlyMode(enabled: Boolean) {
        context.serverSettingsDataStore.edit {
            it[Keys.READ_ONLY_MODE] = enabled
            if (enabled) it[Keys.UPLOAD_ONLY_MODE] = false
        }
    }

    suspend fun updateUploadOnlyMode(enabled: Boolean) {
        context.serverSettingsDataStore.edit {
            it[Keys.UPLOAD_ONLY_MODE] = enabled
            if (enabled) it[Keys.READ_ONLY_MODE] = false
        }
    }

    suspend fun updateShowHiddenFiles(enabled: Boolean) {
        context.serverSettingsDataStore.edit { it[Keys.SHOW_HIDDEN_FILES] = enabled }
    }

    suspend fun updateIdleTimeoutMinutes(minutes: Int) {
        context.serverSettingsDataStore.edit { it[Keys.IDLE_TIMEOUT_MINUTES] = minutes.coerceAtLeast(0) }
    }

    suspend fun updateMaxUploadSizeMb(sizeMb: Int) {
        context.serverSettingsDataStore.edit { it[Keys.MAX_UPLOAD_SIZE_MB] = sizeMb.coerceAtLeast(0) }
    }

    suspend fun updateSmartWakeLock(enabled: Boolean) {
        context.serverSettingsDataStore.edit { it[Keys.SMART_WAKE_LOCK] = enabled }
    }

    suspend fun updateAppThemeMode(mode: AppThemeMode) {
        context.serverSettingsDataStore.edit { it[Keys.APP_THEME_MODE] = mode.name }
    }

    suspend fun updateAppLanguage(language: AppLanguage) {
        context.serverSettingsDataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
    }
}
