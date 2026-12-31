package kz.beelinekz.beedc.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kz.beelinekz.beedc.protocol.ConnectionMode
import kz.beelinekz.beedc.protocol.HubEncoding
import kz.beelinekz.beedc.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.clientDataStore by preferencesDataStore(name = "beedc_settings")

private const val DEFAULT_UPDATE_REPO = "dcbeelinekz2/DC-BEELINEKZ-Client"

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
    val backgroundService: Boolean = true,
    val allowSelfSignedTls: Boolean = false,
    val shareFolderUri: String = "",
    val shareFolderLabel: String = "",
    val indexedFileCount: Int = 0,
    val indexedBytes: Long = 0L,
    val searchHistory: List<String> = emptyList(),
    val fakeShareEnabled: Boolean = false,
    val fakeShareGb: Long = 100L,
    val fakeShareFileCount: Int = 120,
    val fakeShareFolderName: String = "KZ_Archive",
    val soundEffectsEnabled: Boolean = true,
    val doNotDisturb: Boolean = false,
    val soundVolumePercent: Int = 65,
    val debugModeEnabled: Boolean = false,
    val updateRepo: String = DEFAULT_UPDATE_REPO,
    val publicHubListUrl: String = DEFAULT_PUBLIC_HUBLIST_URL,
    val pinnedKeyprints: Map<String, String> = emptyMap(),
    val chatFontSizeSp: Int = 14,
    val showChatTimestamps: Boolean = true,
    val showSystemMessages: Boolean = true,
    val autoOpenChatOnConnect: Boolean = true
) {
    companion object {
        const val DEFAULT_PUBLIC_HUBLIST_URL = "https://dcnf.github.io/Hublist/hublist.xml.bz2"
    }
}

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
        val FAKE_SHARE_ENABLED = booleanPreferencesKey("fake_share_enabled")
        val FAKE_SHARE_GB = longPreferencesKey("fake_share_gb")
        val FAKE_SHARE_COUNT = intPreferencesKey("fake_share_count")
        val FAKE_SHARE_FOLDER = stringPreferencesKey("fake_share_folder")
        val DO_NOT_DISTURB = booleanPreferencesKey("do_not_disturb")
        val SOUND_EFFECTS = booleanPreferencesKey("sound_effects_enabled")
        val SOUND_VOLUME = intPreferencesKey("sound_volume_percent")
        val DEBUG_MODE = booleanPreferencesKey("debug_mode_enabled")
        val UPDATE_REPO = stringPreferencesKey("update_repo")
        val PUBLIC_HUBLIST_URL = stringPreferencesKey("public_hublist_url")
        val PINNED_KEYPRINTS = stringPreferencesKey("pinned_keyprints")
        val CHAT_FONT_SIZE_SP = intPreferencesKey("chat_font_size_sp")
        val SHOW_CHAT_TIMESTAMPS = booleanPreferencesKey("show_chat_timestamps")
        val SHOW_SYSTEM_MESSAGES = booleanPreferencesKey("show_system_messages")
        val AUTO_OPEN_CHAT = booleanPreferencesKey("auto_open_chat_on_connect")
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
            backgroundService = prefs[Keys.BACKGROUND_SERVICE] ?: true,
            allowSelfSignedTls = prefs[Keys.ALLOW_SELF_SIGNED_TLS] ?: false,
            shareFolderUri = prefs[Keys.SHARE_FOLDER_URI].orEmpty(),
            shareFolderLabel = prefs[Keys.SHARE_FOLDER_LABEL].orEmpty(),
            indexedFileCount = prefs[Keys.INDEXED_FILE_COUNT] ?: 0,
            indexedBytes = prefs[Keys.INDEXED_BYTES] ?: 0L,
            searchHistory = history,
            fakeShareEnabled = prefs[Keys.FAKE_SHARE_ENABLED] ?: false,
            fakeShareGb = prefs[Keys.FAKE_SHARE_GB] ?: 100L,
            fakeShareFileCount = prefs[Keys.FAKE_SHARE_COUNT] ?: 120,
            fakeShareFolderName = prefs[Keys.FAKE_SHARE_FOLDER]?.ifBlank { "KZ_Archive" } ?: "KZ_Archive",
            soundEffectsEnabled = prefs[Keys.SOUND_EFFECTS] ?: true,
            doNotDisturb = prefs[Keys.DO_NOT_DISTURB] ?: false,
            soundVolumePercent = (prefs[Keys.SOUND_VOLUME] ?: 65).coerceIn(15, 100),
            debugModeEnabled = prefs[Keys.DEBUG_MODE] ?: false,
            updateRepo = prefs[Keys.UPDATE_REPO]?.ifBlank { null } ?: DEFAULT_UPDATE_REPO,
            publicHubListUrl = prefs[Keys.PUBLIC_HUBLIST_URL]?.ifBlank { ClientSettings.DEFAULT_PUBLIC_HUBLIST_URL }
                ?: ClientSettings.DEFAULT_PUBLIC_HUBLIST_URL,
            pinnedKeyprints = decodeKeyprints(prefs[Keys.PINNED_KEYPRINTS].orEmpty()),
            chatFontSizeSp = (prefs[Keys.CHAT_FONT_SIZE_SP] ?: 14).coerceIn(12, 18),
            showChatTimestamps = prefs[Keys.SHOW_CHAT_TIMESTAMPS] ?: true,
            showSystemMessages = prefs[Keys.SHOW_SYSTEM_MESSAGES] ?: true,
            autoOpenChatOnConnect = prefs[Keys.AUTO_OPEN_CHAT] ?: true
        )
    }

    private fun decodeKeyprints(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            buildMap {
                json.keys().forEach { key ->
                    val value = json.optString(key)
                    if (value.isNotBlank()) put(key, value)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeKeyprints(map: Map<String, String>): String {
        val json = JSONObject()
        map.forEach { (k, v) -> json.put(k, v) }
        return json.toString()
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
            prefs[Keys.FAKE_SHARE_ENABLED] = next.fakeShareEnabled
            prefs[Keys.FAKE_SHARE_GB] = next.fakeShareGb.coerceIn(0L, 100_000L)
            prefs[Keys.FAKE_SHARE_COUNT] = next.fakeShareFileCount.coerceIn(0, 5_000)
            prefs[Keys.FAKE_SHARE_FOLDER] = next.fakeShareFolderName.ifBlank { "KZ_Archive" }
            prefs[Keys.SOUND_EFFECTS] = next.soundEffectsEnabled
            prefs[Keys.DO_NOT_DISTURB] = next.doNotDisturb
            prefs[Keys.SOUND_VOLUME] = next.soundVolumePercent.coerceIn(15, 100)
            prefs[Keys.DEBUG_MODE] = next.debugModeEnabled
            prefs[Keys.UPDATE_REPO] = next.updateRepo.trim()
            prefs[Keys.PUBLIC_HUBLIST_URL] = next.publicHubListUrl.trim()
                .ifBlank { ClientSettings.DEFAULT_PUBLIC_HUBLIST_URL }
            prefs[Keys.PINNED_KEYPRINTS] = encodeKeyprints(next.pinnedKeyprints)
            prefs[Keys.CHAT_FONT_SIZE_SP] = next.chatFontSizeSp.coerceIn(12, 18)
            prefs[Keys.SHOW_CHAT_TIMESTAMPS] = next.showChatTimestamps
            prefs[Keys.SHOW_SYSTEM_MESSAGES] = next.showSystemMessages
            prefs[Keys.AUTO_OPEN_CHAT] = next.autoOpenChatOnConnect
        }
    }
}
