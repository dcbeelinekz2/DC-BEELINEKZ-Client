package kz.beelinekz.beedc.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kz.beelinekz.beedc.data.local.ClientPreferences
import kz.beelinekz.beedc.data.local.ClientSettings
import kz.beelinekz.beedc.data.local.FakeShareConfig
import kz.beelinekz.beedc.data.local.FavoriteHubEntity
import kz.beelinekz.beedc.data.local.FileListFile
import kz.beelinekz.beedc.data.local.FileListParser
import kz.beelinekz.beedc.data.local.HubImportExport
import kz.beelinekz.beedc.data.local.HubRepository
import kz.beelinekz.beedc.data.local.ParsedFileList
import kz.beelinekz.beedc.data.local.PublicHubEntry
import kz.beelinekz.beedc.data.local.PublicHubListLoader
import kz.beelinekz.beedc.data.local.ShareCatalog
import kz.beelinekz.beedc.data.local.ShareCatalogSnapshot
import kz.beelinekz.beedc.data.local.ShareIndexer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kz.beelinekz.beedc.protocol.ChatMessage
import kz.beelinekz.beedc.protocol.ConnectionMode
import kz.beelinekz.beedc.protocol.HubConnectConfig
import kz.beelinekz.beedc.protocol.HubConnectionState
import kz.beelinekz.beedc.protocol.HubEncoding
import kz.beelinekz.beedc.protocol.HubSessionManager
import kz.beelinekz.beedc.protocol.HubSessionSummary
import kz.beelinekz.beedc.protocol.HubUser
import kz.beelinekz.beedc.protocol.NmdcFormatters
import kz.beelinekz.beedc.protocol.NmdcProtocol
import kz.beelinekz.beedc.protocol.PeerServer
import kz.beelinekz.beedc.protocol.RawLogEntry
import kz.beelinekz.beedc.protocol.SearchFileType
import kz.beelinekz.beedc.protocol.SearchResult
import kz.beelinekz.beedc.protocol.TransferItem
import kz.beelinekz.beedc.protocol.TransferManager
import kz.beelinekz.beedc.service.BeeDcService
import kz.beelinekz.beedc.BuildConfig
import kz.beelinekz.beedc.ui.theme.ThemeMode
import kz.beelinekz.beedc.util.AppDebugLog
import kz.beelinekz.beedc.util.BeeSoundEffects
import kz.beelinekz.beedc.util.DebugLogEntry
import kz.beelinekz.beedc.util.UpdateCheckResult
import kz.beelinekz.beedc.util.UpdateChecker
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull
import kz.beelinekz.beedc.protocol.Trace
import kz.beelinekz.beedc.protocol.TransferStatus
import kz.beelinekz.beedc.util.ApkUpdater

enum class ChatTab(val label: String) {
    PUBLIC("Общий"),
    PRIVATE("ЛС"),
    RAW("Протокол")
}

enum class UserSortMode(val label: String) {
    STATUS("Опы"),
    NICK("Ник"),
    SHARE("Шара")
}

class BeeDcViewModel(
    private val hubRepository: HubRepository,
    private val clientPreferences: ClientPreferences,
    private val sessionManager: HubSessionManager,
    private val transferManager: TransferManager,
    private val shareCatalog: ShareCatalog,
    private val peerServer: PeerServer
) : ViewModel() {

    val shareSnapshot: StateFlow<ShareCatalogSnapshot> = shareCatalog.snapshot
    val peerServerRunning: StateFlow<Boolean> = peerServer.isRunning
    val peerServerPort: StateFlow<Int?> = peerServer.listeningPort

    val favoriteHubs: StateFlow<List<FavoriteHubEntity>> = hubRepository.favoriteHubs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private companion object {
        const val FILE_LIST_TIMEOUT_MS = 90_000L
    }

    val settings: StateFlow<ClientSettings> = clientPreferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ClientSettings())

    val sessions: StateFlow<List<HubSessionSummary>> = sessionManager.sessionSummaries
    val activeSessionKey: StateFlow<String?> = sessionManager.activeKey
    val connectionState: StateFlow<HubConnectionState> = sessionManager.connectionState
    val messages: StateFlow<List<ChatMessage>> = sessionManager.messages
    val users: StateFlow<List<HubUser>> = sessionManager.users
    val searchResults: StateFlow<List<SearchResult>> = sessionManager.searchResults
    val rawLog: StateFlow<List<RawLogEntry>> = sessionManager.rawLog
    val lastSearchQuery: StateFlow<String> = sessionManager.lastSearchQuery
    val unreadPmPeers: StateFlow<Set<String>> = sessionManager.unreadPmPeers
    val transfers: StateFlow<List<TransferItem>> = transferManager.items
    val debugLogs: StateFlow<List<DebugLogEntry>> = AppDebugLog.entries

    private val _quickAddressInput = MutableStateFlow("")
    val quickAddressInput: StateFlow<String> = _quickAddressInput.asStateFlow()

    private val _activeChatTab = MutableStateFlow(ChatTab.PUBLIC)
    val activeChatTab: StateFlow<ChatTab> = _activeChatTab.asStateFlow()

    private val _activePmPeer = MutableStateFlow<String?>(null)
    val activePmPeer: StateFlow<String?> = _activePmPeer.asStateFlow()

    private val _userFilter = MutableStateFlow("")
    val userFilter: StateFlow<String> = _userFilter.asStateFlow()

    private val _userSort = MutableStateFlow(UserSortMode.STATUS)
    val userSort: StateFlow<UserSortMode> = _userSort.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchFileType = MutableStateFlow(SearchFileType.ANY)
    val searchFileType: StateFlow<SearchFileType> = _searchFileType.asStateFlow()

    private val _searchMinSizeMb = MutableStateFlow(0L)
    val searchMinSizeMb: StateFlow<Long> = _searchMinSizeMb.asStateFlow()

    private val _groupSearchByTth = MutableStateFlow(true)
    val groupSearchByTth: StateFlow<Boolean> = _groupSearchByTth.asStateFlow()

    private val _searchAllHubs = MutableStateFlow(true)
    val searchAllHubs: StateFlow<Boolean> = _searchAllHubs.asStateFlow()

    private val _isIndexingShare = MutableStateFlow(false)
    val isIndexingShare: StateFlow<Boolean> = _isIndexingShare.asStateFlow()

    private val _openedFileList = MutableStateFlow<ParsedFileList?>(null)
    val openedFileList: StateFlow<ParsedFileList?> = _openedFileList.asStateFlow()

    private val _fileListStatus = MutableStateFlow("")
    val fileListStatus: StateFlow<String> = _fileListStatus.asStateFlow()
    private var fileListJob: Job? = null

    private val _updateProgress = MutableStateFlow<Int?>(null)
    val updateProgress: StateFlow<Int?> = _updateProgress.asStateFlow()

    private val _isLoadingFileList = MutableStateFlow(false)
    val isLoadingFileList: StateFlow<Boolean> = _isLoadingFileList.asStateFlow()

    private val _fileListError = MutableStateFlow<String?>(null)
    val fileListError: StateFlow<String?> = _fileListError.asStateFlow()

    private val _updateCheckResult = MutableStateFlow<UpdateCheckResult>(UpdateCheckResult.Idle)
    val updateCheckResult: StateFlow<UpdateCheckResult> = _updateCheckResult.asStateFlow()

    private val _publicHubs = MutableStateFlow<List<PublicHubEntry>>(emptyList())
    val publicHubs: StateFlow<List<PublicHubEntry>> = _publicHubs.asStateFlow()

    private val _isLoadingPublicHubs = MutableStateFlow(false)
    val isLoadingPublicHubs: StateFlow<Boolean> = _isLoadingPublicHubs.asStateFlow()

    private val _publicHubsError = MutableStateFlow<String?>(null)
    val publicHubsError: StateFlow<String?> = _publicHubsError.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 12)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    fun setQuickAddressInput(value: String) { _quickAddressInput.value = value }
    fun setUserFilter(value: String) { _userFilter.value = value }
    fun setUserSort(mode: UserSortMode) { _userSort.value = mode }
    fun setSearchQuery(value: String) { _searchQuery.value = value }
    fun setSearchFileType(type: SearchFileType) { _searchFileType.value = type }
    fun setSearchMinSizeMb(mb: Long) { _searchMinSizeMb.value = mb }
    fun setGroupSearchByTth(enabled: Boolean) { _groupSearchByTth.value = enabled }
    fun setSearchAllHubs(enabled: Boolean) { _searchAllHubs.value = enabled }

    fun selectSession(sessionKey: String) {
        sessionManager.selectSession(sessionKey)
    }

    fun closeSession(sessionKey: String) {
        sessionManager.closeSession(sessionKey)
    }

    fun setActiveChatTab(tab: ChatTab) {
        _activeChatTab.value = tab
        if (tab == ChatTab.PRIVATE) {
            _activePmPeer.value?.let { sessionManager.clearUnreadPm(it) }
        }
    }

    fun openPrivateChat(nick: String) {
        _activePmPeer.value = nick
        _activeChatTab.value = ChatTab.PRIVATE
        sessionManager.clearUnreadPm(nick)
    }

    private fun effectiveShareBytes(cfg: ClientSettings): Long {
        val snap = shareCatalog.snapshot.value
        val catalogBytes = snap.effectiveTotalBytes
        if (catalogBytes > 0L) return catalogBytes
        val base = if (cfg.indexedBytes > 0L) cfg.indexedBytes else cfg.shareGb * 1024L * 1024L * 1024L
        val fake = if (cfg.fakeShareEnabled) cfg.fakeShareGb * 1024L * 1024L * 1024L else 0L
        return base + fake
    }

    fun connectQuick(rawInput: String = _quickAddressInput.value): Boolean {
        val parsed = NmdcProtocol.parseHubAddress(rawInput)
        if (parsed == null) {
            emitToast("Неверный адрес. Поддерживаются dchub://, nmdcs://, adc://, adcs://")
            return false
        }
        val cfg = settings.value
        sessionManager.connect(
            HubConnectConfig(
                address = parsed,
                hubDisplayName = parsed.display,
                nick = NmdcProtocol.sanitizeNick(cfg.nick),
                description = cfg.description,
                email = cfg.email,
                shareBytes = effectiveShareBytes(cfg),
                connectionSpeed = cfg.connectionSpeed,
                connectionMode = cfg.connectionMode,
                activeIp = cfg.activeIp,
                activePort = cfg.activePort,
                encoding = cfg.defaultEncoding,
                keepAlive = cfg.keepAlive,
                autoReconnect = cfg.autoReconnect,
                allowSelfSignedTls = cfg.allowSelfSignedTls
            )
        )
        return true
    }

    fun connectToFavorite(hub: FavoriteHubEntity): Boolean {
        val parsed = NmdcProtocol.parseHubAddress(hub.address)
        if (parsed == null) {
            emitToast("Некорректный адрес хаба «${hub.name}»")
            return false
        }
        val cfg = settings.value
        val nick = hub.nickOverride.ifBlank { cfg.nick }
        sessionManager.connect(
            HubConnectConfig(
                address = parsed,
                hubDisplayName = hub.name,
                nick = NmdcProtocol.sanitizeNick(nick),
                description = cfg.description,
                email = cfg.email,
                shareBytes = effectiveShareBytes(cfg),
                connectionSpeed = cfg.connectionSpeed,
                connectionMode = cfg.connectionMode,
                activeIp = cfg.activeIp,
                activePort = cfg.activePort,
                encoding = hub.encoding,
                password = hub.password,
                keepAlive = cfg.keepAlive,
                autoReconnect = cfg.autoReconnect,
                allowSelfSignedTls = cfg.allowSelfSignedTls
            )
        )
        viewModelScope.launch { hubRepository.markConnected(hub.id) }
        return true
    }

    fun handleIncomingHubUri(uriText: String) {
        val parsed = NmdcProtocol.parseHubAddress(uriText)
        if (parsed != null) {
            _quickAddressInput.value = parsed.dchubUri
            emitToast("Загружена ссылка: ${parsed.dchubUri}")
        }
    }

    fun disconnect() = sessionManager.disconnectActive()
    fun reconnect() = sessionManager.reconnectActive()

    fun saveFavoriteHub(
        existingId: Long,
        name: String,
        address: String,
        city: String,
        description: String,
        encoding: HubEncoding,
        nickOverride: String,
        password: String
    ): Boolean {
        val parsed = NmdcProtocol.parseHubAddress(address)
        if (parsed == null) {
            emitToast("Укажите корректный адрес (dchub://, nmdcs://, adc:// или adcs://)")
            return false
        }
        val cleanName = name.trim().ifEmpty { parsed.display }
        viewModelScope.launch {
            hubRepository.saveHub(
                FavoriteHubEntity(
                    id = existingId,
                    name = cleanName,
                    address = parsed.dchubUri,
                    city = city.trim(),
                    description = description.trim(),
                    encodingName = encoding.name,
                    nickOverride = nickOverride.trim(),
                    password = password
                )
            )
            emitToast(if (existingId == 0L) "Хаб «$cleanName» добавлен" else "Хаб обновлён")
        }
        return true
    }

    fun deleteFavoriteHub(hub: FavoriteHubEntity) {
        viewModelScope.launch {
            hubRepository.deleteHub(hub.id)
            emitToast("Хаб «${hub.name}» удалён")
        }
    }

    fun importHubsContent(rawText: String) {
        viewModelScope.launch {
            val imported = runCatching { HubImportExport.importFromText(rawText) }
                .getOrElse { err ->
                    AppDebugLog.error("HubImport", "Ошибка чтения файла хабов: ${err.message}", err)
                    emitToast("Ошибка чтения файла: ${err.message}")
                    return@launch
                }
            if (imported.isEmpty()) {
                emitToast("В файле не найдено подходящих хабов")
                return@launch
            }
            imported.forEach { hubRepository.saveHub(it) }
            emitToast("Импортировано хабов: ${imported.size}")
        }
    }

    fun exportHubsJson(): String = HubImportExport.exportToJson(favoriteHubs.value)
    fun exportHubsXml(): String = HubImportExport.exportToFavoritesXml(favoriteHubs.value)

    fun sendChatMessage(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        when {
            trimmed.equals("/clear", ignoreCase = true) -> {
                if (_activeChatTab.value == ChatTab.RAW) clearRawLog() else clearChat()
                emitToast("Лог очищен")
                return null
            }
            trimmed.equals("/reconnect", ignoreCase = true) -> {
                reconnect()
                emitToast("Переподключение к хабу…")
                return null
            }
            trimmed.equals("/help", ignoreCase = true) -> {
                emitToast("Команды: /me, /search <запрос>, /share, /clear, /reconnect, /raw <команда>")
                return null
            }
            trimmed.startsWith("/search ", ignoreCase = true) -> {
                val query = trimmed.removeRange(0, 8).trim()
                if (query.isNotEmpty()) {
                    runSearch(customQuery = query)
                    return "open_search"
                }
                emitToast("Укажите запрос после /search")
                return null
            }
            trimmed.equals("/share", ignoreCase = true) -> {
                val snap = shareCatalog.snapshot.value
                val realBytes = snap.realFiles.sumOf { it.sizeBytes }
                val totalBytes = effectiveShareBytes(settings.value)
                val info = "Шара: ${NmdcFormatters.formatBytes(totalBytes)} " +
                    "(файлов: ${snap.effectiveFileCount}, реал.: ${NmdcFormatters.formatBytes(realBytes)})"
                if (connectionState.value is HubConnectionState.Connected && _activeChatTab.value == ChatTab.PUBLIC) {
                    sessionManager.sendPublicMessage("/me делится: $info")
                } else {
                    emitToast(info)
                }
                return null
            }
        }
        if (connectionState.value !is HubConnectionState.Connected) {
            emitToast("Сначала подключитесь к хабу")
            return null
        }
        when (_activeChatTab.value) {
            ChatTab.PUBLIC -> sessionManager.sendPublicMessage(text)
            ChatTab.PRIVATE -> {
                val peer = _activePmPeer.value
                if (peer == null) emitToast("Выберите пользователя для ЛС")
                else sessionManager.sendPrivateMessage(peer, text)
            }
            ChatTab.RAW -> sessionManager.sendPublicMessage("/raw $text")
        }
        return null
    }

    fun clearChat() = sessionManager.clearChat()
    fun clearRawLog() = sessionManager.clearRawLog()
    fun clearSearchResults() = sessionManager.clearSearchResults()

    fun runSearch(customQuery: String? = null, customType: SearchFileType? = null) {
        val query = (customQuery ?: _searchQuery.value).trim()
        val type = customType ?: _searchFileType.value
        if (query.isEmpty()) {
            emitToast("Введите запрос или TTH для поиска")
            return
        }
        if (sessions.value.none { it.state is HubConnectionState.Connected }) {
            emitToast("Для поиска нужно подключиться хотя бы к одному хабу")
            return
        }
        _searchQuery.value = query
        _searchFileType.value = type
        sessionManager.sendSearch(
            query = query,
            fileType = type,
            minSizeMb = _searchMinSizeMb.value,
            broadcastAll = _searchAllHubs.value
        )
        viewModelScope.launch {
            clientPreferences.update { current ->
                val updated = (listOf(query) + current.searchHistory.filterNot { it.equals(query, ignoreCase = true) })
                    .take(8)
                current.copy(searchHistory = updated)
            }
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            clientPreferences.update { it.copy(searchHistory = emptyList()) }
            emitToast("История поиска очищена")
        }
    }

    fun enqueueSearchDownload(result: SearchResult) {
        Trace.log(
            "SEARCH выбрано: nick=${result.ownerNick} path=${result.filePath} tth=${result.tth} " +
                "size=${result.sizeBytes} slots=${result.freeSlots}/${result.totalSlots}"
        )
        val hubKey = sessionManager.currentSessionKey()
        if (hubKey == null || connectionState.value !is HubConnectionState.Connected) {
            emitToast("Нет активного подключения к хабу")
            return
        }
        transferManager.enqueueFile(
            hubKey = hubKey,
            peerNick = result.ownerNick,
            fileName = result.fileName,
            remotePath = result.filePath,
            tth = result.tth,
            totalBytes = result.sizeBytes
        )
        transferManager.pump()
        emitToast("Добавлено в очередь загрузок: ${result.fileName}")
    }

    /** Asks [peerNick] for the file list and opens it as soon as it arrives. */
    fun requestFileList(peerNick: String): Boolean {
        val hubKey = sessionManager.currentSessionKey()
        if (hubKey == null || connectionState.value !is HubConnectionState.Connected) {
            emitToast("Нет активного подключения к хабу")
            return false
        }
        val request = transferManager.enqueueFileList(hubKey, peerNick)
        transferManager.pump()
        fileListJob?.cancel()
        _openedFileList.value = null
        _fileListError.value = null
        _isLoadingFileList.value = true
        _fileListStatus.value = "Запрашиваем файл-лист у $peerNick…"
        fileListJob = viewModelScope.launch {
            var lastError: String? = null
            val finished = withTimeoutOrNull(FILE_LIST_TIMEOUT_MS) {
                transferManager.items
                    .map { list -> list.firstOrNull { it.id == request.id } }
                    .onEach { item ->
                        item?.errorMessage?.let {
                            lastError = it
                            _fileListStatus.value = it
                        }
                    }
                    .first { it == null || it.status == TransferStatus.COMPLETED || it.status == TransferStatus.FAILED }
            }
            if (finished?.status == TransferStatus.COMPLETED) {
                openRemoteFileList(finished)
            } else {
                _fileListError.value = lastError
                    ?: "$peerNick не ответил. Запрос остаётся в очереди загрузок."
                _isLoadingFileList.value = false
            }
        }
        return true
    }

    fun enqueueFileListEntry(peerNick: String, hubKey: String?, file: FileListFile) {
        val targetHub = hubKey ?: sessionManager.currentSessionKey()
        if (targetHub == null) {
            emitToast("Нет активной сессии хаба для загрузки")
            return
        }
        transferManager.enqueueFile(
            hubKey = targetHub,
            peerNick = peerNick,
            fileName = file.name,
            remotePath = file.fullPath,
            tth = file.tth.ifBlank { null },
            totalBytes = file.sizeBytes
        )
        transferManager.pump()
        emitToast("Добавлено в очередь: ${file.name}")
    }

    fun openRemoteFileList(transfer: TransferItem) {
        val path = transfer.localPath
        if (path.isNullOrBlank()) {
            emitToast("Файл-лист ещё не сохранён")
            return
        }
        fileListJob?.cancel()
        fileListJob = viewModelScope.launch {
            _fileListStatus.value = "Распаковка files.xml.bz2…"
            _isLoadingFileList.value = true
            _fileListError.value = null
            _openedFileList.value = null
            try {
                val parsed = withContext(Dispatchers.IO) {
                    FileListParser.parseFile(
                        file = File(path),
                        title = transfer.peerNick.ifBlank { transfer.fileName },
                        peerNick = transfer.peerNick,
                        hubKey = transfer.hubKey,
                        isLocalOwnShare = false
                    )
                }
                _openedFileList.value = parsed
                BeeSoundEffects.playShareOpened()
            } catch (e: Exception) {
                AppDebugLog.error("FileList", "Ошибка чтения файл-листа ${transfer.fileName}: ${e.message}", e)
                _fileListError.value = e.message ?: "Ошибка чтения files.xml.bz2"
            } finally {
                _isLoadingFileList.value = false
            }
        }
    }

    fun openOwnFileList() {
        viewModelScope.launch {
            _isLoadingFileList.value = true
            _fileListError.value = null
            _openedFileList.value = null
            try {
                val target = if (shareCatalog.fileListBz2File.exists() && shareCatalog.fileListBz2File.length() > 0L) {
                    shareCatalog.fileListBz2File
                } else {
                    shareCatalog.fileListXmlFile
                }
                val parsed = withContext(Dispatchers.IO) {
                    FileListParser.parseFile(
                        file = target,
                        title = "Моя шара (${settings.value.nick})",
                        peerNick = settings.value.nick,
                        hubKey = null,
                        isLocalOwnShare = true
                    )
                }
                _openedFileList.value = parsed
                BeeSoundEffects.playShareOpened()
            } catch (e: Exception) {
                AppDebugLog.error("FileList", "Ошибка чтения собственного списка: ${e.message}", e)
                _fileListError.value = e.message ?: "Список файлов ещё не сформирован"
            } finally {
                _isLoadingFileList.value = false
            }
        }
    }

    fun cancelTransfer(id: Long) = transferManager.cancel(id)
    fun retryTransfer(id: Long) {
        transferManager.retry(id)
        transferManager.pump()
    }
    fun retryAllFailedTransfers() {
        val count = transferManager.retryAllFailed()
        if (count == 0) return
        transferManager.pump()
        emitToast("Повтор запущен для $count файлов")
    }
    fun removeTransfer(id: Long) = transferManager.remove(id)
    fun clearCompletedTransfers() = transferManager.clearCompleted()

    fun indexShareFolder(context: Context, uri: Uri) {
        viewModelScope.launch {
            _isIndexingShare.value = true
            try {
                val res = ShareIndexer.indexTree(context.applicationContext, uri, shareCatalog.knownHashes())
                val cfg = settings.value
                shareCatalog.setRealFiles(
                    files = res.files,
                    fakeConfig = FakeShareConfig(
                        enabled = cfg.fakeShareEnabled,
                        sizeGb = cfg.fakeShareGb,
                        fileCount = cfg.fakeShareFileCount,
                        folderName = cfg.fakeShareFolderName
                    )
                )
                val computedGb = (res.totalBytes / (1024L * 1024L * 1024L)).coerceAtLeast(0L)
                clientPreferences.update {
                    it.copy(
                        shareFolderUri = res.folderUri,
                        shareFolderLabel = res.folderLabel,
                        indexedFileCount = res.fileCount,
                        indexedBytes = res.totalBytes,
                        shareGb = if (computedGb > 0L) computedGb else it.shareGb
                    )
                }
                emitToast("Проиндексировано: ${res.fileCount} файлов (${NmdcFormatters.formatBytes(res.totalBytes)})")
            } catch (e: Exception) {
                AppDebugLog.error(
                    tag = "ShareIndexer",
                    message = "Ошибка сканирования папки: ${e.message}",
                    throwable = e,
                    context = mapOf("uri" to uri.toString())
                )
                emitToast("Ошибка сканирования папки: ${e.message}")
            } finally {
                _isIndexingShare.value = false
            }
        }
    }

    fun clearShareIndex() {
        viewModelScope.launch {
            val cfg = settings.value
            shareCatalog.setRealFiles(
                files = emptyList(),
                fakeConfig = FakeShareConfig(
                    enabled = cfg.fakeShareEnabled,
                    sizeGb = cfg.fakeShareGb,
                    fileCount = cfg.fakeShareFileCount,
                    folderName = cfg.fakeShareFolderName
                )
            )
            clientPreferences.update {
                it.copy(shareFolderUri = "", shareFolderLabel = "", indexedFileCount = 0, indexedBytes = 0L)
            }
            emitToast("Индекс шары сброшен")
        }
    }

    fun updateFakeShare(enabled: Boolean, sizeGb: Long, fileCount: Int, folderName: String) {
        val cleanGb = sizeGb.coerceIn(0L, 100_000L)
        val cleanCount = fileCount.coerceIn(0, 5_000)
        val cleanFolder = folderName.trim().ifEmpty { "KZ_Archive" }
        viewModelScope.launch {
            clientPreferences.update {
                it.copy(
                    fakeShareEnabled = enabled,
                    fakeShareGb = cleanGb,
                    fakeShareFileCount = cleanCount,
                    fakeShareFolderName = cleanFolder
                )
            }
            shareCatalog.updateFakeConfig(
                FakeShareConfig(
                    enabled = enabled,
                    sizeGb = cleanGb,
                    fileCount = cleanCount,
                    folderName = cleanFolder
                )
            )
            emitToast(
                if (enabled) "Виртуальная шара активна: $cleanGb ГБ ($cleanCount файлов)"
                else "Виртуальная шара отключена"
            )
        }
    }

    fun updateProfileSettings(nick: String, description: String, email: String, speed: String, shareGb: Long) {
        viewModelScope.launch {
            clientPreferences.update {
                it.copy(
                    nick = NmdcProtocol.sanitizeNick(nick),
                    description = description.trim(),
                    email = email.trim(),
                    connectionSpeed = speed.trim().ifEmpty { "100" },
                    shareGb = shareGb.coerceAtLeast(0L)
                )
            }
            emitToast("Профиль сохранён")
        }
    }

    fun updateConnectionMode(mode: ConnectionMode) {
        viewModelScope.launch {
            clientPreferences.update { it.copy(connectionMode = mode) }
            val cfg = settings.value
            if (mode == ConnectionMode.ACTIVE) {
                peerServer.start(cfg.activePort)
                emitToast("TCP-слушатель запускается на порту ${cfg.activePort}")
            } else {
                peerServer.stop()
                emitToast("TCP-слушатель остановлен (пассивный режим)")
            }
        }
    }

    fun updateActiveEndpoint(ip: String, portText: String) {
        val port = portText.toIntOrNull()?.takeIf { it in 1024..65535 } ?: 1412
        viewModelScope.launch {
            clientPreferences.update { it.copy(activeIp = ip.trim(), activePort = port) }
            val cfg = settings.value
            if (cfg.connectionMode == ConnectionMode.ACTIVE) {
                peerServer.start(port)
            }
            emitToast("Активный режим: ${ip.trim().ifBlank { "авто" }}:$port")
        }
    }

    fun updateDefaultEncoding(encoding: HubEncoding) {
        viewModelScope.launch { clientPreferences.update { it.copy(defaultEncoding = encoding) } }
    }

    fun updateThemeMode(mode: ThemeMode) {
        viewModelScope.launch { clientPreferences.update { it.copy(themeMode = mode) } }
    }

    fun updateKeepAlive(enabled: Boolean) {
        viewModelScope.launch { clientPreferences.update { it.copy(keepAlive = enabled) } }
    }

    fun updateAutoReconnect(enabled: Boolean) {
        sessionManager.setAutoReconnectAll(enabled)
        viewModelScope.launch { clientPreferences.update { it.copy(autoReconnect = enabled) } }
    }

    fun updateAllowSelfSignedTls(enabled: Boolean) {
        viewModelScope.launch { clientPreferences.update { it.copy(allowSelfSignedTls = enabled) } }
    }

    fun updateSoundEffects(enabled: Boolean) {
        BeeSoundEffects.enabled = enabled
        viewModelScope.launch { clientPreferences.update { it.copy(soundEffectsEnabled = enabled) } }
        if (enabled) BeeSoundEffects.playShareOpened()
    }

    fun updateSoundVolume(percent: Int) {
        val clamped = percent.coerceIn(15, 100)
        BeeSoundEffects.volumePercent = clamped
        viewModelScope.launch { clientPreferences.update { it.copy(soundVolumePercent = clamped) } }
    }

    fun updateChatFontSize(sp: Int) {
        val clamped = sp.coerceIn(12, 18)
        viewModelScope.launch { clientPreferences.update { it.copy(chatFontSizeSp = clamped) } }
    }

    fun updateShowChatTimestamps(enabled: Boolean) {
        viewModelScope.launch { clientPreferences.update { it.copy(showChatTimestamps = enabled) } }
    }

    fun updateShowSystemMessages(enabled: Boolean) {
        viewModelScope.launch { clientPreferences.update { it.copy(showSystemMessages = enabled) } }
    }

    fun updateAutoOpenChat(enabled: Boolean) {
        viewModelScope.launch { clientPreferences.update { it.copy(autoOpenChatOnConnect = enabled) } }
    }

    fun clearPinnedKeyprints(onCleared: () -> Unit = {}) {
        onCleared()
        viewModelScope.launch {
            clientPreferences.update { it.copy(pinnedKeyprints = emptyMap()) }
            emitToast("Сохранённые TLS Keyprint сброшены")
        }
    }

    fun testSoundEffects() {
        val prev = BeeSoundEffects.enabled
        BeeSoundEffects.enabled = true
        BeeSoundEffects.playHubConnected()
        BeeSoundEffects.enabled = prev
    }

    fun updateDoNotDisturb(enabled: Boolean) {
        BeeSoundEffects.muted = enabled
        viewModelScope.launch { clientPreferences.update { it.copy(doNotDisturb = enabled) } }
        emitToast(if (enabled) "Не беспокоить: звуки и уведомления выключены" else "Звуки и уведомления включены")
    }

    fun updateDebugMode(enabled: Boolean) {
        AppDebugLog.isDebugEnabled = enabled
        if (enabled) AppDebugLog.info("Debug", "Подробный режим отладки включён")
        viewModelScope.launch { clientPreferences.update { it.copy(debugModeEnabled = enabled) } }
    }

    fun clearDebugLogs() {
        AppDebugLog.clear()
        emitToast("Журнал отладки очищен")
    }

    fun checkForUpdates(repoInput: String) {
        val trimmed = repoInput.trim()
        val normalized = UpdateChecker.normalizeRepoSlug(trimmed)
        if (normalized == null) {
            _updateCheckResult.value = UpdateCheckResult.NeedsRepo(
                "Укажите репозиторий GitHub в формате owner/repo (например, Rafa/BeeDC)."
            )
            return
        }
        viewModelScope.launch {
            clientPreferences.update { it.copy(updateRepo = normalized) }
            _updateCheckResult.value = UpdateCheckResult.Checking
            val result = UpdateChecker.checkLatestRelease(normalized, BuildConfig.VERSION_NAME)
            _updateCheckResult.value = result
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> emitToast("Доступна новая версия: ${result.latestTag}")
                is UpdateCheckResult.UpToDate -> emitToast("У вас актуальная версия (${result.currentVersion})")
                is UpdateCheckResult.Error -> emitToast(result.message)
                else -> Unit
            }
        }
    }

    /** Downloads the new APK, verifies it and opens the system installer. */
    fun installUpdate(context: Context) {
        val update = _updateCheckResult.value as? UpdateCheckResult.UpdateAvailable ?: return
        val apkUrl = update.apkDownloadUrl ?: return
        if (_updateProgress.value != null) return
        val app = context.applicationContext
        _updateProgress.value = 0
        viewModelScope.launch {
            try {
                val apk = ApkUpdater.download(app, apkUrl, update.sha256Url) { _updateProgress.value = it }
                ApkUpdater.install(app, apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppDebugLog.error("Update", "Не удалось установить обновление: ${e.message}", e)
                emitToast("Не удалось обновить: ${e.message}")
            } finally {
                _updateProgress.value = null
            }
        }
    }

    /** Says why a download failed and where the report for it is. */
    private fun reportFailedDownloads() {
        viewModelScope.launch {
            var known: Set<Long>? = null
            transferManager.items.collect { items ->
                val failed = items.filter { it.status == TransferStatus.FAILED }
                val before = known
                known = failed.mapTo(HashSet()) { it.id }
                failed.firstOrNull { before != null && it.id !in before }?.let {
                    emitToast("Не скачалось: ${it.errorMessage}. Отчёт: Настройки → журнал отладки → «Поделиться»")
                }
            }
        }
    }

    private fun checkForUpdatesOnStart() {
        viewModelScope.launch {
            val repo = clientPreferences.settingsFlow.first().updateRepo
            val result = UpdateChecker.checkLatestRelease(repo, BuildConfig.VERSION_NAME)
            if (result is UpdateCheckResult.UpdateAvailable) {
                _updateCheckResult.value = result
                emitToast("Доступна версия ${result.latestTag}: Настройки → Обновления")
            }
        }
    }

    fun updateBackgroundService(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            clientPreferences.update { it.copy(backgroundService = enabled) }
            if (enabled) BeeDcService.start(context) else BeeDcService.stop(context)
            emitToast(if (enabled) "Фоновая служба включена" else "Фоновая служба остановлена")
        }
    }

    fun loadPublicHubList(rawUrl: String) {
        val clean = rawUrl.trim()
        if (!clean.startsWith("https://", ignoreCase = true)) {
            _publicHubsError.value = "Укажите корректный HTTPS-адрес списка (.xml или .xml.bz2)."
            return
        }
        viewModelScope.launch {
            _isLoadingPublicHubs.value = true
            _publicHubsError.value = null
            clientPreferences.update { it.copy(publicHubListUrl = clean) }
            try {
                val list = PublicHubListLoader.fetch(clean)
                _publicHubs.value = list
                if (list.isEmpty()) {
                    _publicHubsError.value = "Список пуст или формат не распознан."
                } else {
                    emitToast("Загружено публичных хабов: ${list.size}")
                }
            } catch (e: Exception) {
                _publicHubsError.value = "Ошибка загрузки: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _isLoadingPublicHubs.value = false
            }
        }
    }

    fun savePublicHubToFavorites(entry: PublicHubEntry) {
        saveFavoriteHub(
            existingId = 0L,
            name = entry.name,
            address = entry.server,
            city = "",
            description = entry.description,
            encoding = HubEncoding.AUTO,
            nickOverride = "",
            password = ""
        )
    }

    fun emitToast(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    // Last, so that every property is initialised.
    init {
        checkForUpdatesOnStart()
        reportFailedDownloads()
    }

    class Factory(
        private val hubRepository: HubRepository,
        private val clientPreferences: ClientPreferences,
        private val sessionManager: HubSessionManager,
        private val transferManager: TransferManager,
        private val shareCatalog: ShareCatalog,
        private val peerServer: PeerServer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BeeDcViewModel(
                hubRepository,
                clientPreferences,
                sessionManager,
                transferManager,
                shareCatalog,
                peerServer
            ) as T
        }
    }
}
