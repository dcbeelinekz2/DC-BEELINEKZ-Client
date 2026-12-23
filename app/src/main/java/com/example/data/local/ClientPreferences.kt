package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.protocol.ConnectionMode
import com.example.protocol.HubEncoding
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.clientDataStore by preferencesDataStore(name = "beedc_settings")

data class ClientSettings(
    val nick: String = "BeeKZ_User",
    val description: String = "BeeDC Android • KZ",
    val email: String = "",
    val connectionSpeed: String = "100",
    val shareGb: Long = 10L,
    val connectionMode: ConnectionMode = ConnectionMode.PASSIVE,
    val activeIp: String = "",
    val activePort: Int = 1412,
    val defaultEncoding: HubEncoding = HubEncoding.AUTO,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val keepAlive: Boolean = true,
    val autoReconnect: Boolean = true,
    val backgroundService: Boolean = false,
    val allowSelfSignedTls: Boolean = false,
    val shareFolderUri: String = "",
    val shareFolderLabel: String = "",
    val indexedFileCount: Int = 0,
    val indexedBytes: Long = 0L,
    val searchHistory: List<String> = emptyList()
)

class ClientPreferences(private val context: Context) {
    private object Keys {
        val NICK = stringPreferencesKey("nick")
        val DESCRIPTION = stringPreferencesKey("description")
        val EMAIL = stringPreferencesKey("email")
        val SPEED = stringPreferencesKey("connection_speed")
        val SHARE_GB = longPreferencesKey("share_gb")
        val CONN_MODE = stringPreferencesKey("conn_mode")
        val ACTIVE_IP = stringPreferencesKey("active_ip")
        val ACTIVE_PORT = intPreferencesKey("active_port")
        val DEFAULT_ENCODING = stringPreferencesKey("default_encoding")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val KEEP_ALIVE = booleanPreferencesKey("keep_alive")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val BACKGROUND_SERVICE = booleanPreferencesKey("background_service")
        val ALLOW_SELF_SIGNED_TLS = booleanPreferencesKey("allow_self_signed_tls")
        val SHARE_FOLDER_URI = stringPreferencesKey("share_folder_uri")
        val SHARE_FOLDER_LABEL = stringPreferencesKey("share_folder_label")
        val INDEXED_FILE_COUNT = intPreferencesKey("indexed_file_count")
        val INDEXED_BYTES = longPreferencesKey("indexed_bytes")
        val SEARCH_HISTORY = stringPreferencesKey("search_history")
    }

    private fun decode(prefs: androidx.datastore.preferences.core.Preferences): ClientSettings {
        val historyRaw = prefs[Keys.SEARCH_HISTORY].orEmpty()
        val history = if (historyRaw.isBlank()) emptyList() else historyRaw.split('\n').filter { it.isNotBlank() }
        return ClientSettings(
            nick = prefs[Keys.NICK]?.ifBlank { "BeeKZ_User" } ?: "BeeKZ_User",
            description = prefs[Keys.DESCRIPTION] ?: "BeeDC Android • KZ",
            email = prefs[Keys.EMAIL] ?: "",
            connectionSpeed = prefs[Keys.SPEED] ?: "100",
            shareGb = prefs[Keys.SHARE_GB] ?: 10L,
            connectionMode = runCatching {
                ConnectionMode.valueOf(prefs[Keys.CONN_MODE] ?: ConnectionMode.PASSIVE.name)
            }.getOrDefault(ConnectionMode.PASSIVE),
            activeIp = prefs[Keys.ACTIVE_IP] ?: "",
            activePort = prefs[Keys.ACTIVE_PORT] ?: 1412,
            defaultEncoding = runCatching {
                HubEncoding.valueOf(prefs[Keys.DEFAULT_ENCODING] ?: HubEncoding.AUTO.name)
            }.getOrDefault(HubEncoding.AUTO),
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name)
            }.getOrDefault(ThemeMode.DARK),
            keepAlive = prefs[Keys.KEEP_ALIVE] ?: true,
            autoReconnect = prefs[Keys.AUTO_RECONNECT] ?: true,
            backgroundService = prefs[Keys.BACKGROUND_SERVICE] ?: false,
            allowSelfSignedTls = prefs[Keys.ALLOW_SELF_SIGNED_TLS] ?: false,
            shareFolderUri = prefs[Keys.SHARE_FOLDER_URI].orEmpty(),
            shareFolderLabel = prefs[Keys.SHARE_FOLDER_LABEL].orEmpty(),
            indexedFileCount = prefs[Keys.INDEXED_FILE_COUNT] ?: 0,
            indexedBytes = prefs[Keys.INDEXED_BYTES] ?: 0L,
            searchHistory = history
        )
    }

    val settingsFlow: Flow<ClientSettings> = context.clientDataStore.data.map(::decode)

    suspend fun update(transform: (ClientSettings) -> ClientSettings) {
        context.clientDataStore.edit { prefs ->
            val next = transform(decode(prefs))
            prefs[Keys.NICK] = next.nick
            prefs[Keys.DESCRIPTION] = next.description
            prefs[Keys.EMAIL] = next.email
            prefs[Keys.SPEED] = next.connectionSpeed
            prefs[Keys.SHARE_GB] = next.shareGb.coerceAtLeast(0L)
            prefs[Keys.CONN_MODE] = next.connectionMode.name
            prefs[Keys.ACTIVE_IP] = next.activeIp
            prefs[Keys.ACTIVE_PORT] = next.activePort.coerceIn(1, 65535)
            prefs[Keys.DEFAULT_ENCODING] = next.defaultEncoding.name
            prefs[Keys.THEME_MODE] = next.themeMode.name
            prefs[Keys.KEEP_ALIVE] = next.keepAlive
            prefs[Keys.AUTO_RECONNECT] = next.autoReconnect
            prefs[Keys.BACKGROUND_SERVICE] = next.backgroundService
            prefs[Keys.ALLOW_SELF_SIGNED_TLS] = next.allowSelfSignedTls
            prefs[Keys.SHARE_FOLDER_URI] = next.shareFolderUri
            prefs[Keys.SHARE_FOLDER_LABEL] = next.shareFolderLabel
            prefs[Keys.INDEXED_FILE_COUNT] = next.indexedFileCount.coerceAtLeast(0)
            prefs[Keys.INDEXED_BYTES] = next.indexedBytes.coerceAtLeast(0L)
            prefs[Keys.SEARCH_HISTORY] = next.searchHistory.take(8).joinToString("\n")
        }
    }
}
