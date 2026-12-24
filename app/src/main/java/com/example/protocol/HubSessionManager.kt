package com.example.protocol

import com.example.data.local.ShareCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class HubSessionSummary(
    val sessionKey: String,
    val title: String,
    val protocol: HubProtocol,
    val state: HubConnectionState,
    val userCount: Int,
    val unreadPmCount: Int
)

/**
 * Coordinates multiple simultaneous NMDC / ADC / ADCS hub sessions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HubSessionManager(
    private val transferManager: TransferManager,
    private val shareCatalog: ShareCatalog,
    private val getPinnedKeyprint: (hubKey: String) -> String? = { null },
    private val onKeyprintPinned: (hubKey: String, keyprint: String) -> Unit = { _, _ -> }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _sessionsMap = MutableStateFlow<Map<String, HubClient>>(emptyMap())
    private val _activeKey = MutableStateFlow<String?>(null)
    val activeKey: StateFlow<String?> = _activeKey.asStateFlow()

    private val _alerts = MutableSharedFlow<HubAlert>(extraBufferCapacity = 32)
    val alerts: SharedFlow<HubAlert> = _alerts.asSharedFlow()

    private val _connectedEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val connectedEvents: SharedFlow<String> = _connectedEvents.asSharedFlow()

    val sessionSummaries: StateFlow<List<HubSessionSummary>> = _sessionsMap
        .flatMapLatest { map ->
            if (map.isEmpty()) flowOf(emptyList())
            else {
                val perSessionFlows = map.entries.map { (key, client) ->
                    combine(
                        client.connectionState,
                        client.users,
                        client.unreadPmPeers,
                        client.protocol
                    ) { state, users, unread, proto ->
                        val title = when (state) {
                            is HubConnectionState.Connected -> state.hubName
                            is HubConnectionState.Connecting -> state.address.display
                            is HubConnectionState.Error -> state.address?.display ?: key
                            HubConnectionState.Disconnected -> key.substringAfter("://")
                        }
                        HubSessionSummary(
                            sessionKey = key,
                            title = title,
                            protocol = proto,
                            state = state,
                            userCount = users.size,
                            unreadPmCount = unread.size
                        )
                    }
                }
                combine(perSessionFlows) { it.toList() }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val activeClient: StateFlow<HubClient?> = combine(_sessionsMap, _activeKey) { map, key ->
        key?.let { map[it] } ?: map.values.firstOrNull()
    }.stateIn(scope, SharingStarted.Eagerly, null)

    val connectionState: StateFlow<HubConnectionState> = activeClient
        .flatMapLatest { it?.connectionState ?: flowOf(HubConnectionState.Disconnected) }
        .stateIn(scope, SharingStarted.Eagerly, HubConnectionState.Disconnected)

    val messages: StateFlow<List<ChatMessage>> = activeClient
        .flatMapLatest { it?.messages ?: flowOf(emptyList()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val users: StateFlow<List<HubUser>> = activeClient
        .flatMapLatest { it?.users ?: flowOf(emptyList()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val searchResults: StateFlow<List<SearchResult>> = activeClient
        .flatMapLatest { it?.searchResults ?: flowOf(emptyList()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val rawLog: StateFlow<List<RawLogEntry>> = activeClient
        .flatMapLatest { it?.rawLog ?: flowOf(emptyList()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val lastSearchQuery: StateFlow<String> = activeClient
        .flatMapLatest { it?.lastSearchQuery ?: flowOf("") }
        .stateIn(scope, SharingStarted.Eagerly, "")

    val unreadPmPeers: StateFlow<Set<String>> = activeClient
        .flatMapLatest { it?.unreadPmPeers ?: flowOf(emptySet()) }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    val activeConnectedCount: StateFlow<Int> = sessionSummaries
        .map { list -> list.count { it.state is HubConnectionState.Connected } }
        .stateIn(scope, SharingStarted.Eagerly, 0)

    fun connect(config: HubConnectConfig) {
        val key = config.address.sessionKey
        val existing = _sessionsMap.value[key]
        val client = existing ?: HubClient(
            sessionKey = key,
            shareCatalog = shareCatalog,
            onAlert = { _alerts.tryEmit(it) },
            onHubConnected = { _, hubName -> _connectedEvents.tryEmit(hubName) },
            onPassivePeerBlocked = { peerNick, reason -> transferManager.failQueuedForPeer(peerNick, reason) },
            onConnectToMe = { hubKey, myNick, ip, port, preferredPeer, isAdc ->
                transferManager.handleIncomingConnectToMe(hubKey, myNick, ip, port, preferredPeer, isAdc)
            },
            getPinnedKeyprint = getPinnedKeyprint,
            onKeyprintPinned = onKeyprintPinned
        ).also { created ->
            _sessionsMap.update { it + (key to created) }
        }
        _activeKey.value = key
        client.connect(config)
    }

    fun selectSession(sessionKey: String) {
        if (_sessionsMap.value.containsKey(sessionKey)) {
            _activeKey.value = sessionKey
        }
    }

    fun closeSession(sessionKey: String) {
        val client = _sessionsMap.value[sessionKey] ?: return
        client.disconnect(silent = true)
        _sessionsMap.update { it - sessionKey }
        if (_activeKey.value == sessionKey) {
            _activeKey.value = _sessionsMap.value.keys.firstOrNull()
        }
    }

    fun disconnectActive() {
        activeClient.value?.disconnect()
    }

    fun disconnectAll() {
        _sessionsMap.value.values.forEach { it.disconnect() }
    }

    fun reconnectActive() {
        activeClient.value?.reconnectLast()
    }

    fun currentSessionKey(): String? = activeClient.value?.sessionKey

    fun sendPublicMessage(text: String) {
        activeClient.value?.sendPublicMessage(text)
    }

    fun sendPrivateMessage(peerNick: String, text: String) {
        activeClient.value?.sendPrivateMessage(peerNick, text)
    }

    fun sendSearch(query: String, fileType: SearchFileType, minSizeMb: Long, broadcastAll: Boolean) {
        if (broadcastAll) {
            _sessionsMap.value.values.forEach { client ->
                if (client.connectionState.value is HubConnectionState.Connected) {
                    client.sendSearch(query, fileType, minSizeMb)
                }
            }
        } else {
            activeClient.value?.sendSearch(query, fileType, minSizeMb)
        }
    }

    fun requestRevConnect(remoteNick: String) {
        activeClient.value?.requestRevConnect(remoteNick)
    }

    fun clearUnreadPm(peerNick: String) {
        activeClient.value?.clearUnreadPm(peerNick)
    }

    fun clearChat() {
        activeClient.value?.clearChat()
    }

    fun clearRawLog() {
        activeClient.value?.clearRawLog()
    }

    fun clearSearchResults() {
        activeClient.value?.clearSearchResults()
    }

    fun setAutoReconnectAll(enabled: Boolean) {
        _sessionsMap.value.values.forEach { it.updateAutoReconnectSetting(enabled) }
    }
}
