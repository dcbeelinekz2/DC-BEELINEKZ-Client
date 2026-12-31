package kz.beelinekz.beedc.protocol

import kz.beelinekz.beedc.data.local.ShareCatalog
import kz.beelinekz.beedc.util.AppDebugLog
import kotlinx.coroutines.CancellationException
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.Charset
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

data class HubAlert(
    val hubKey: String,
    val hubName: String,
    val sender: String,
    val text: String,
    val isPrivate: Boolean
)

class HubClient(
    val sessionKey: String,
    private val shareCatalog: ShareCatalog? = null,
    private val onAlert: (HubAlert) -> Unit = {},
    private val onHubConnected: (hubKey: String, hubName: String) -> Unit = { _, _ -> },
    private val onExpectPeer: (PeerExpectation) -> Unit = {},
    private val onConnectToMe: (ip: String, port: Int, expectation: PeerExpectation, isAdc: Boolean) -> Unit = { _, _, _, _ -> },
    private val onNatConnect: (ip: String, port: Int, local: InetSocketAddress, expectation: PeerExpectation, isAdc: Boolean, speakFirst: Boolean) -> Unit = { _, _, _, _, _, _ -> },
    private val getPinnedKeyprint: (hubKey: String) -> String? = { null },
    private val onKeyprintPinned: (hubKey: String, keyprint: String) -> Unit = { _, _ -> }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val msgIdGen = AtomicLong(1L)
    private val logIdGen = AtomicLong(1L)
    private val manualDisconnect = AtomicBoolean(false)
    private var myAdcCid = ""
    private var utf8Balance = 0

    private var socket: Socket? = null
    private var outputStream: OutputStream? = null
    private var readerJob: Job? = null
    private var keepAliveJob: Job? = null
    private var reconnectJob: Job? = null
    private var currentConfig: HubConnectConfig? = null
    private var activeCharset: Charset = Charset.forName(HubEncoding.CP1251.charsetName)
    private val sendLock = Any()

    // ADC & TLS session state
    private var myAdcSid: String = ""
    private var myHubReportedIp: String = ""
    private var notifiedConnectedForSession: Boolean = false
    private var lastTlsKeyprint: String = ""
    private var lastKeyprintChanged: Boolean = false
    private val sidToNick = ConcurrentHashMap<String, String>()

    private val usersMap = ConcurrentHashMap<String, HubUser>()
    private val opSet = ConcurrentHashMap.newKeySet<String>()

    private val _connectionState = MutableStateFlow<HubConnectionState>(HubConnectionState.Disconnected)
    val connectionState: StateFlow<HubConnectionState> = _connectionState.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _users = MutableStateFlow<List<HubUser>>(emptyList())
    val users: StateFlow<List<HubUser>> = _users.asStateFlow()

    private val _searchResults = MutableStateFlow<List<SearchResult>>(emptyList())
    val searchResults: StateFlow<List<SearchResult>> = _searchResults.asStateFlow()

    private val _rawLog = MutableStateFlow<List<RawLogEntry>>(emptyList())
    val rawLog: StateFlow<List<RawLogEntry>> = _rawLog.asStateFlow()

    private val _lastSearchQuery = MutableStateFlow("")
    val lastSearchQuery: StateFlow<String> = _lastSearchQuery.asStateFlow()

    private val _unreadPmPeers = MutableStateFlow<Set<String>>(emptySet())
    val unreadPmPeers: StateFlow<Set<String>> = _unreadPmPeers.asStateFlow()

    private val _protocol = MutableStateFlow(HubProtocol.NMDC)
    val protocol: StateFlow<HubProtocol> = _protocol.asStateFlow()

    fun connect(config: HubConnectConfig, attemptNumber: Int = 0) {
        reconnectJob?.cancel()
        reconnectJob = null
        manualDisconnect.set(false)
        disconnectInternal(silent = true)

        currentConfig = config
        _protocol.value = config.address.protocol
        activeCharset = when (config.encoding) {
            HubEncoding.UTF8 -> Charsets.UTF_8
            // NMDC hubs default to CP1251; AUTO adapts to what others send.
            HubEncoding.AUTO -> if (config.address.protocol.isNmdcFamily()) ChatCharset.CP1251 else Charsets.UTF_8
            HubEncoding.CP1251 -> ChatCharset.CP1251
        }
        utf8Balance = 0

        usersMap.clear()
        opSet.clear()
        sidToNick.clear()
        myAdcSid = ""
        myHubReportedIp = ""
        notifiedConnectedForSession = false
        lastTlsKeyprint = ""
        lastKeyprintChanged = false
        _users.value = emptyList()
        _unreadPmPeers.value = emptySet()

        val attemptSuffix = if (attemptNumber > 0) " (попытка #${attemptNumber + 1})" else ""
        appendSystemMessage("Подключение к ${config.address.dchubUri} [${config.address.protocol.label}]$attemptSuffix…")
        _connectionState.value = HubConnectionState.Connecting(config.address, config.address.protocol.label)

        readerJob = scope.launch {
            try {
                val sock = openSocket(config)
                socket = sock
                outputStream = sock.getOutputStream()

                _connectionState.value = HubConnectionState.Connecting(config.address, "Рукопожатие")
                appendLog(LogDirection.INFO, "Connected ${config.address.protocol.label} -> ${config.address.display}")

                if (config.keepAlive) {
                    startKeepAlive(config.address.protocol)
                }

                when (config.address.protocol) {
                    HubProtocol.NMDC, HubProtocol.NMDCS -> readNmdcLoop(sock.getInputStream(), config)
                    HubProtocol.ADC, HubProtocol.ADCS -> {
                        sendRaw(AdcProtocol.buildSupports())
                        readAdcLoop(sock.getInputStream(), config)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val reason = e.message?.ifBlank { e.javaClass.simpleName } ?: "Ошибка сети"
                AppDebugLog.error(
                    tag = "Hub",
                    message = "Ошибка подключения: $reason",
                    throwable = e,
                    context = mapOf(
                        "hub" to sessionKey,
                        "protocol" to config.address.protocol.label,
                        "endpoint" to config.address.display,
                        "attempt" to (attemptNumber + 1).toString()
                    )
                )
                appendLog(LogDirection.INFO, "Connection error: $reason")
                appendSystemMessage("Ошибка подключения: $reason")
                _connectionState.value = HubConnectionState.Error(reason, config.address)
                closeSocketQuietly()
                val isFatalTlsReject = e is SSLHandshakeException &&
                    (e.cause is CertificateException || e.message?.contains("сертификат", ignoreCase = true) == true)
                if (!isFatalTlsReject) {
                    scheduleAutoReconnectIfNeeded(config, attemptNumber)
                }
            }
        }
    }

    private fun openSocket(config: HubConnectConfig): Socket {
        val rawSocket = Socket()
        // Lets a NAT traversal socket share this local port.
        rawSocket.reuseAddress = true
        rawSocket.connect(InetSocketAddress(config.address.host, config.address.port), CONNECT_TIMEOUT_MS)
        rawSocket.soTimeout = 0
        rawSocket.tcpNoDelay = true
        if (config.address.protocol != HubProtocol.ADCS && config.address.protocol != HubProtocol.NMDCS) {
            return rawSocket
        }

        val allowSelfSigned = config.allowSelfSignedTls || isPrivateLanHost(config.address.host)
        val sslFactory = createTofuTlsFactory(
            host = config.address.host,
            allowSelfSigned = allowSelfSigned
        )
        val tlsSocket = sslFactory.createSocket(rawSocket, config.address.host, config.address.port, true) as SSLSocket
        tlsSocket.startHandshake()
        verifyAndPinTlsKeyprint(tlsSocket)
        return tlsSocket
    }

    private fun verifyAndPinTlsKeyprint(tlsSocket: SSLSocket) {
        val cert = runCatching { tlsSocket.session?.peerCertificates?.firstOrNull() }.getOrNull() ?: return
        val keyprint = computeCertKeyprint(cert.encoded)
        lastTlsKeyprint = keyprint
        val previous = getPinnedKeyprint(sessionKey)
        if (previous.isNullOrBlank()) {
            onKeyprintPinned(sessionKey, keyprint)
            appendSystemMessage("TLS Keyprint сохранён: ${keyprint.take(26)}…")
            AppDebugLog.info("TLS", "Keyprint сохранён для $sessionKey", context = mapOf("keyprint" to keyprint))
        } else if (previous != keyprint) {
            lastKeyprintChanged = true
            appendSystemMessage("ВНИМАНИЕ: TLS Keyprint хаба изменился! Проверьте подлинность сервера.")
            AppDebugLog.warn(
                tag = "TLS",
                message = "TLS Keyprint изменился для $sessionKey",
                context = mapOf("old" to previous.take(26), "new" to keyprint.take(26))
            )
            onKeyprintPinned(sessionKey, keyprint)
        } else {
            appendLog(LogDirection.INFO, "TLS Keyprint verified: $keyprint")
        }
    }

    /**
     * Verifies server certificates against the Android system CA first.
     * For private LAN hubs (RFC 1918 / localhost / .local) or when the user explicitly opts in,
     * self-signed certificates are accepted under SHA-256 Keyprint TOFU verification.
     */
    private fun createTofuTlsFactory(
        host: String,
        allowSelfSigned: Boolean
    ): SSLSocketFactory {
        val defaultTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(null as KeyStore?)
        }
        val systemTrustManager = defaultTmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()

        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                systemTrustManager?.checkClientTrusted(chain, authType)
            }

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                if (chain.isEmpty()) {
                    throw CertificateException("Сервер не предоставил TLS-сертификат.")
                }
                val systemError = try {
                    if (systemTrustManager != null) {
                        systemTrustManager.checkServerTrusted(chain, authType)
                        return
                    }
                    null
                } catch (ce: CertificateException) {
                    ce
                }

                if (!allowSelfSigned) {
                    throw CertificateException(
                        "Самоподписанный TLS-сертификат хаба $host не доверен системой. " +
                            "Включите «Самоподписанный TLS» в Настройках для подключения по SHA-256 Keyprint.",
                        systemError
                    )
                }

                val leafKeyprint = computeCertKeyprint(chain[0].encoded)
                val previous = getPinnedKeyprint(sessionKey)
                val isLan = isPrivateLanHost(host)
                if (previous.isNullOrBlank()) {
                    appendLog(
                        LogDirection.INFO,
                        if (isLan) "Self-signed LAN certificate accepted (TOFU): $leafKeyprint"
                        else "Self-signed certificate accepted by user opt-in (TOFU): $leafKeyprint"
                    )
                } else if (previous == leafKeyprint) {
                    appendLog(LogDirection.INFO, "Self-signed certificate matched pinned keyprint")
                } else {
                    AppDebugLog.warn(
                        tag = "TLS",
                        message = "Самоподписанный сертификат $host изменился",
                        context = mapOf("old" to previous.take(26), "new" to leafKeyprint.take(26))
                    )
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> =
                systemTrustManager?.acceptedIssuers ?: emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(trustManager), SecureRandom())
        return ctx.socketFactory
    }

    private fun scheduleAutoReconnectIfNeeded(config: HubConnectConfig, previousAttempt: Int) {
        if (!config.autoReconnect || manualDisconnect.get()) return
        val delayMs = BACKOFF_SECONDS[previousAttempt.coerceAtMost(BACKOFF_SECONDS.lastIndex)] * 1000L
        appendSystemMessage("Автопереподключение через ${delayMs / 1000L} сек…")
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!manualDisconnect.get()) {
                connect(config, previousAttempt + 1)
            }
        }
    }

    fun disconnect(silent: Boolean = false) {
        manualDisconnect.set(true)
        reconnectJob?.cancel()
        reconnectJob = null
        disconnectInternal(silent)
    }

    private fun disconnectInternal(silent: Boolean) {
        keepAliveJob?.cancel()
        keepAliveJob = null
        val activeJob = readerJob
        readerJob = null
        closeSocketQuietly()
        activeJob?.cancel()

        if (!silent && _connectionState.value !is HubConnectionState.Disconnected) {
            appendSystemMessage("Отключено от хаба.")
            appendLog(LogDirection.INFO, "Disconnected by user")
        }
        _connectionState.value = HubConnectionState.Disconnected
    }

    fun reconnectLast() {
        val cfg = currentConfig ?: return
        connect(cfg, attemptNumber = 0)
    }

    fun sendPublicMessage(text: String) {
        val cfg = currentConfig ?: return
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return

        when {
            trimmed == "/clear" -> clearChat()
            trimmed == "/reconnect" -> reconnectLast()
            trimmed.startsWith("/raw ") -> {
                val raw = trimmed.removePrefix("/raw ").trim()
                if (raw.isNotEmpty()) {
                    val framed = if (cfg.address.protocol.isNmdcFamily()) {
                        if (raw.endsWith("|")) raw else "$raw|"
                    } else {
                        if (raw.endsWith("\n")) raw else "$raw\n"
                    }
                    sendRawAsync(framed)
                }
            }
            cfg.address.protocol.isNmdcFamily() -> {
                if (trimmed.startsWith("/me ")) {
                    val action = trimmed.removePrefix("/me ").trim()
                    if (action.isNotEmpty()) sendRawAsync(NmdcProtocol.buildActionChat(cfg.nick, action))
                } else {
                    sendRawAsync(NmdcProtocol.buildPublicChat(cfg.nick, trimmed))
                }
            }
            else -> {
                if (myAdcSid.isNotEmpty()) {
                    val msg = if (trimmed.startsWith("/me ")) {
                        "BMSG $myAdcSid ${AdcProtocol.escapeField(trimmed.removePrefix("/me ").trim())} ME1\n"
                    } else {
                        AdcProtocol.buildPublicChat(myAdcSid, trimmed)
                    }
                    sendRawAsync(msg)
                }
            }
        }
    }

    fun sendPrivateMessage(peerNick: String, text: String) {
        val cfg = currentConfig ?: return
        val trimmed = text.trim()
        if (trimmed.isEmpty() || peerNick.isBlank()) return

        if (cfg.address.protocol.isNmdcFamily()) {
            sendRawAsync(NmdcProtocol.buildPrivateMessage(peerNick, cfg.nick, trimmed))
        } else {
            val targetSid = sidToNick.entries.firstOrNull { it.value.equals(peerNick, ignoreCase = true) }?.key
            if (targetSid != null && myAdcSid.isNotEmpty()) {
                sendRawAsync(AdcProtocol.buildPrivateMessage(myAdcSid, targetSid, trimmed))
            } else {
                appendSystemMessage("Не найден ADC SID для $peerNick.")
                return
            }
        }

        appendMessage(
            ChatMessage(
                id = msgIdGen.getAndIncrement(),
                timestampMillis = System.currentTimeMillis(),
                sender = cfg.nick,
                text = trimmed,
                kind = ChatKind.PRIVATE,
                peerNick = peerNick,
                isOutgoing = true
            )
        )
    }

    fun sendSearch(query: String, fileType: SearchFileType, minSizeMb: Long) {
        val cfg = currentConfig ?: return
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return

        _searchResults.value = emptyList()
        _lastSearchQuery.value = trimmed
        val minBytes = minSizeMb.coerceAtLeast(0L) * 1024L * 1024L

        val cmd = if (cfg.address.protocol.isNmdcFamily()) {
            NmdcProtocol.buildSearch(
                query = trimmed,
                fileType = fileType,
                minSizeBytes = minBytes,
                // Active results arrive over UDP, which we do not receive; ask for them through the hub.
                mode = ConnectionMode.PASSIVE,
                myNick = cfg.nick,
                activeIp = cfg.activeIp,
                activePort = cfg.activePort
            )
        } else {
            if (myAdcSid.isEmpty()) return
            AdcProtocol.buildSearch(myAdcSid, trimmed, fileType, minBytes)
        }
        sendRawAsync(cmd)
        appendLog(LogDirection.INFO, "Search dispatched: \"$trimmed\" (${fileType.label})")
    }

    /** Asks [remoteNick] for a client-to-client connection. False if not possible right now. */
    fun requestRevConnect(remoteNick: String): Boolean {
        val cfg = currentConfig ?: return false
        if (_connectionState.value !is HubConnectionState.Connected) return false
        val remotePeer = usersMap[remoteNick] ?: return false
        val active = cfg.connectionMode == ConnectionMode.ACTIVE && cfg.activePort in 1..65535
        // Two passive users still get a request: the peer answers it with NAT traversal.
        if (!active && remotePeer.isPassive) {
            AppDebugLog.info("C2C", "Пассивный пир $remoteNick: пробуем обход NAT")
        }

        if (cfg.address.protocol.isNmdcFamily()) {
            val ip = resolveActiveIp(cfg)
            if (active && ip.isNotBlank()) {
                onExpectPeer(expectation(cfg, remoteNick))
                sendRawAsync(NmdcProtocol.buildConnectToMe(remoteNick, ip, cfg.activePort))
            } else {
                sendRawAsync(NmdcProtocol.buildRevConnectToMe(cfg.nick, remoteNick))
            }
        } else {
            val targetSid = sidToNick.entries.firstOrNull { it.value.equals(remoteNick, ignoreCase = true) }?.key
            if (targetSid == null || myAdcSid.isEmpty()) return false
            val token = AdcProtocol.newToken()
            if (active) {
                onExpectPeer(expectation(cfg, remoteNick, token))
                sendRawAsync(AdcProtocol.buildConnectToMe(myAdcSid, targetSid, cfg.activePort, token))
            } else {
                sendRawAsync(AdcProtocol.buildRevConnectToMe(myAdcSid, targetSid, token))
            }
        }
        AppDebugLog.info("C2C", "Запрошено соединение с $remoteNick")
        return true
    }

    private fun expectation(cfg: HubConnectConfig, peerNick: String, token: String = "") =
        PeerExpectation(sessionKey, peerNick, cfg.nick, myAdcCid, token, activeCharset)

    /** The local end of the hub connection, reused for NAT traversal. */
    private fun natLocal(): InetSocketAddress? =
        socket?.takeIf { it.isConnected }?.let { InetSocketAddress(it.localAddress, it.localPort) }

    private fun resolveActiveIp(cfg: HubConnectConfig): String {
        if (cfg.activeIp.isNotBlank()) return cfg.activeIp.trim()
        if (myHubReportedIp.isNotBlank()) return myHubReportedIp
        return detectLocalIpv4().orEmpty()
    }

    private fun detectLocalIpv4(): String? = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        interfaces
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress
    }.getOrNull()

    fun clearUnreadPm(peerNick: String) {
        _unreadPmPeers.update { it - peerNick }
    }

    fun clearChat() {
        _messages.value = emptyList()
    }

    fun clearRawLog() {
        _rawLog.value = emptyList()
    }

    fun clearSearchResults() {
        _searchResults.value = emptyList()
    }

    fun updateAutoReconnectSetting(enabled: Boolean) {
        currentConfig = currentConfig?.copy(autoReconnect = enabled)
    }

    private fun startKeepAlive(protocol: HubProtocol) {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (isActive) {
                delay(KEEP_ALIVE_MS)
                sendRaw(if (protocol.isNmdcFamily()) "|" else "\n")
            }
        }
    }

    private suspend fun readNmdcLoop(input: InputStream, config: HubConnectConfig) {
        val buffer = ByteArray(4096)
        val commandBuf = ByteArrayOutputStream(512)
        var sentHelloMyInfo = false

        while (isSocketLoopActive()) {
            val bytesRead = withContext(Dispatchers.IO) { input.read(buffer) }
            if (bytesRead == -1) {
                handleRemoteClose(config)
                break
            }

            for (i in 0 until bytesRead) {
                val b = buffer[i].toInt() and 0xFF
                if (b == '|'.code) {
                    val bytes = commandBuf.toByteArray()
                    commandBuf.reset()
                    if (bytes.isNotEmpty()) {
                        val rawLine = if (config.encoding == HubEncoding.AUTO) {
                            learnCharset(bytes)
                            ChatCharset.decode(bytes)
                        } else {
                            String(bytes, activeCharset)
                        }
                        appendLog(LogDirection.IN, rawLine)
                        val event = NmdcProtocol.parseLine(rawLine)
                        if (event != null) {
                            sentHelloMyInfo = handleNmdcEvent(event, config, sentHelloMyInfo)
                        }
                    }
                } else if (commandBuf.size() < MAX_COMMAND_BYTES) {
                    commandBuf.write(b)
                }
            }
        }
    }

    /** In AUTO mode we write in whatever most chat lines on this hub use. */
    private fun learnCharset(bytes: ByteArray) {
        if (bytes.firstOrNull() != '<'.code.toByte()) return
        val utf8 = ChatCharset.looksUtf8(bytes) ?: return
        utf8Balance = (utf8Balance + if (utf8) 1 else -1).coerceIn(-10, 10)
        activeCharset = if (utf8Balance > 2) Charsets.UTF_8 else ChatCharset.CP1251
    }

    private suspend fun readAdcLoop(input: InputStream, config: HubConnectConfig) {
        val buffer = ByteArray(4096)
        val lineBuf = ByteArrayOutputStream(512)

        while (isSocketLoopActive()) {
            val bytesRead = withContext(Dispatchers.IO) { input.read(buffer) }
            if (bytesRead == -1) {
                handleRemoteClose(config)
                break
            }

            for (i in 0 until bytesRead) {
                val b = buffer[i].toInt() and 0xFF
                if (b == '\n'.code) {
                    val rawLine = lineBuf.toString("UTF-8")
                    lineBuf.reset()
                    if (rawLine.isNotBlank()) {
                        appendLog(LogDirection.IN, rawLine)
                        AdcProtocol.parseLine(rawLine)?.let { handleAdcEvent(it, config) }
                    }
                } else if (lineBuf.size() < MAX_COMMAND_BYTES) {
                    lineBuf.write(b)
                }
            }
        }
    }

    private fun handleRemoteClose(config: HubConnectConfig) {
        appendSystemMessage("Хаб закрыл соединение.")
        appendLog(LogDirection.INFO, "EOF from remote hub")
        if (_connectionState.value !is HubConnectionState.Disconnected) {
            _connectionState.value = HubConnectionState.Error("Соединение закрыто хабом", config.address)
        }
        closeSocketQuietly()
        scheduleAutoReconnectIfNeeded(config, previousAttempt = 0)
    }

    private fun handleAdcEvent(event: AdcProtocol.AdcEvent, config: HubConnectConfig) {
        when (event) {
            is AdcProtocol.AdcEvent.Supports -> {
                appendLog(LogDirection.INFO, "ADC supports: ${event.features.joinToString(", ")}")
            }
            is AdcProtocol.AdcEvent.AssignSid -> {
                myAdcSid = event.sid
                val (pid, cid) = AdcProtocol.generatePidAndCid("${config.nick}@${config.address.host}")
                myAdcCid = cid
                sendRaw(
                    AdcProtocol.buildIdentify(
                        sid = myAdcSid,
                        cid = cid,
                        pid = pid,
                        nick = config.nick,
                        description = config.description,
                        shareBytes = config.shareBytes,
                        email = config.email,
                        mode = config.connectionMode
                    )
                )
                _connectionState.value = HubConnectionState.Connected(
                    address = config.address,
                    hubName = config.hubDisplayName.ifBlank { config.address.display },
                    nick = config.nick,
                    encoding = HubEncoding.UTF8,
                    tlsKeyprint = lastTlsKeyprint,
                    keyprintChanged = lastKeyprintChanged
                )
                appendSystemMessage("Вход в ADC выполнен как ${config.nick} (SID: $myAdcSid).")
                if (!notifiedConnectedForSession) {
                    notifiedConnectedForSession = true
                    onHubConnected(sessionKey, currentHubName(config))
                }
            }
            is AdcProtocol.AdcEvent.HubInfo -> {
                _connectionState.update { current ->
                    if (current is HubConnectionState.Connected) {
                        current.copy(
                            hubName = event.name.ifBlank { current.hubName },
                            hubTopic = event.topic.ifBlank { current.hubTopic }
                        )
                    } else current
                }
                if (event.topic.isNotBlank()) appendSystemMessage("Тема хаба: ${event.topic}")
            }
            is AdcProtocol.AdcEvent.UserInfo -> {
                val nick = event.fields["NI"]?.let(AdcProtocol::unescapeField) ?: sidToNick[event.sid] ?: return
                sidToNick[event.sid] = nick
                val ct = event.fields["CT"]?.toIntOrNull() ?: 0
                val isOp = (ct and 0x04) != 0 || (ct and 0x08) != 0 || (ct and 0x10) != 0
                val share = event.fields["SS"]?.toLongOrNull() ?: usersMap[nick]?.shareBytes ?: 0L
                val desc = event.fields["DE"]?.let(AdcProtocol::unescapeField) ?: usersMap[nick]?.description.orEmpty()
                val ve = event.fields["VE"]?.let(AdcProtocol::unescapeField) ?: usersMap[nick]?.tag.orEmpty()
                val em = event.fields["EM"]?.let(AdcProtocol::unescapeField) ?: usersMap[nick]?.email.orEmpty()
                val ip = event.fields["I4"]?.trim()?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
                    ?: usersMap[nick]?.ip.orEmpty()
                val supports = event.fields["SU"].orEmpty()
                val isPassive = supports.isNotBlank() && !supports.contains("TCP4", ignoreCase = true)
                if (event.sid == myAdcSid && ip.isNotBlank()) {
                    myHubReportedIp = ip
                }
                usersMap[nick] = HubUser(
                    nick = nick,
                    description = desc,
                    tag = ve,
                    email = em,
                    shareBytes = share,
                    ip = ip,
                    isPassive = if (supports.isNotBlank()) isPassive else (usersMap[nick]?.isPassive ?: false),
                    isOperator = isOp || (nick in opSet)
                )
                if (isOp) opSet.add(nick)
                publishUsers()
            }
            is AdcProtocol.AdcEvent.UserQuit -> {
                val nick = sidToNick.remove(event.sid) ?: return
                usersMap.remove(nick)
                opSet.remove(nick)
                publishUsers()
            }
            is AdcProtocol.AdcEvent.PublicMessage -> {
                val sender = sidToNick[event.fromSid] ?: event.fromSid
                appendMessage(
                    ChatMessage(
                        id = msgIdGen.getAndIncrement(),
                        timestampMillis = System.currentTimeMillis(),
                        sender = sender,
                        text = event.text,
                        kind = if (event.isAction) ChatKind.ACTION else ChatKind.PUBLIC,
                        isFromOperator = sender in opSet,
                        isOutgoing = sender.equals(config.nick, ignoreCase = true)
                    )
                )
                maybeNotifyMention(sender, event.text, config)
            }
            is AdcProtocol.AdcEvent.PrivateMessage -> {
                val sender = sidToNick[event.fromSid] ?: event.fromSid
                appendMessage(
                    ChatMessage(
                        id = msgIdGen.getAndIncrement(),
                        timestampMillis = System.currentTimeMillis(),
                        sender = sender,
                        text = event.text,
                        kind = ChatKind.PRIVATE,
                        peerNick = sender,
                        isFromOperator = sender in opSet
                    )
                )
                _unreadPmPeers.update { it + sender }
                onAlert(HubAlert(sessionKey, currentHubName(config), sender, event.text, isPrivate = true))
            }
            is AdcProtocol.AdcEvent.SearchResultEvent -> {
                val owner = sidToNick[event.fromSid] ?: event.fromSid
                val mapped = event.result.copy(ownerNick = owner, hubName = currentHubName(config))
                _searchResults.update { if (it.size >= MAX_SEARCH_RESULTS) it else it + mapped }
            }
            is AdcProtocol.AdcEvent.SearchRequest -> {
                if (event.fromSid != myAdcSid && myAdcSid.isNotEmpty()) {
                    val matches = shareCatalog?.searchEntries(
                        terms = event.terms,
                        minSizeBytes = event.minSizeBytes,
                        fileType = event.fileType,
                        maxResults = 4
                    ).orEmpty()
                    matches.forEach { entry ->
                        sendRawAsync(
                            AdcProtocol.buildSearchResponse(
                                mySid = myAdcSid,
                                targetSid = event.fromSid,
                                fileName = entry.relativePath,
                                sizeBytes = entry.sizeBytes,
                                tth = entry.tth,
                                freeSlots = 2,
                                token = event.token
                            )
                        )
                    }
                }
            }
            is AdcProtocol.AdcEvent.ConnectToMe -> {
                val senderNick = sidToNick[event.fromSid] ?: event.fromSid
                val peerIp = usersMap[senderNick]?.ip.orEmpty()
                appendLog(LogDirection.INFO, "ADC DCTM from $senderNick (${event.proto}, port ${event.port}, ip=$peerIp)")
                if (event.proto.startsWith("ADCS", ignoreCase = true)) {
                    AppDebugLog.warn("C2C", "TLS между клиентами не поддерживается ($senderNick)")
                } else {
                    onConnectToMe(peerIp, event.port, expectation(config, senderNick, event.token), true)
                }
            }
            is AdcProtocol.AdcEvent.RevConnectToMe -> {
                if (myAdcSid.isEmpty() || event.proto.startsWith("ADCS", ignoreCase = true)) return
                val senderNick = sidToNick[event.fromSid] ?: event.fromSid
                if (config.connectionMode == ConnectionMode.ACTIVE && config.activePort in 1..65535) {
                    onExpectPeer(expectation(config, senderNick, event.token))
                    sendRawAsync(AdcProtocol.buildConnectToMe(myAdcSid, event.fromSid, config.activePort, event.token))
                } else {
                    val local = natLocal() ?: return
                    sendRawAsync(AdcProtocol.buildNat("DNAT", myAdcSid, event.fromSid, local.port, event.token))
                }
            }
            is AdcProtocol.AdcEvent.Nat -> {
                if (event.toSid != myAdcSid || event.proto.startsWith("ADCS", ignoreCase = true)) return
                val senderNick = sidToNick[event.fromSid] ?: return
                val peerIp = usersMap[senderNick]?.ip.orEmpty()
                val local = natLocal() ?: return
                // DNAT: we connect and speak first, then tell the peer our port. DRNT: we connect and wait.
                val first = !event.isReply
                onNatConnect(peerIp, event.port, local, expectation(config, senderNick, event.token), true, first)
                if (first) sendRawAsync(AdcProtocol.buildNat("DRNT", myAdcSid, event.fromSid, local.port, event.token))
            }
            is AdcProtocol.AdcEvent.PasswordRequired -> {
                appendSystemMessage("ADC-хаб требует пароль для ника ${config.nick}.")
            }
            is AdcProtocol.AdcEvent.Status -> {
                if (event.message.isNotBlank()) {
                    appendSystemMessage("[${event.code}] ${event.message}")
                }
            }
        }
    }

    private fun handleNmdcEvent(
        event: NmdcEvent,
        config: HubConnectConfig,
        alreadySentMyInfo: Boolean
    ): Boolean {
        var sentMyInfo = alreadySentMyInfo
        when (event) {
            is NmdcEvent.Lock -> {
                if (event.lock.startsWith("EXTENDEDPROTOCOL")) {
                    sendRaw(NmdcProtocol.buildSupports())
                }
                sendRaw(NmdcProtocol.buildKey(event.lock), Charsets.ISO_8859_1)
                sendRaw(NmdcProtocol.buildValidateNick(config.nick))
                _connectionState.value = HubConnectionState.Connecting(config.address, "Авторизация")
            }
            is NmdcEvent.Supports -> {
                appendLog(LogDirection.INFO, "Hub supports: ${event.features.joinToString(", ")}")
            }
            is NmdcEvent.HubName -> {
                _connectionState.update { current ->
                    when (current) {
                        is HubConnectionState.Connected -> current.copy(hubName = event.name)
                        else -> HubConnectionState.Connected(
                            address = config.address,
                            hubName = event.name,
                            nick = config.nick,
                            encoding = config.encoding,
                            tlsKeyprint = lastTlsKeyprint,
                            keyprintChanged = lastKeyprintChanged
                        )
                    }
                }
            }
            is NmdcEvent.HubTopic -> {
                _connectionState.update { current ->
                    if (current is HubConnectionState.Connected) current.copy(hubTopic = event.topic) else current
                }
                if (event.topic.isNotBlank()) appendSystemMessage("Тема хаба: ${event.topic}")
            }
            is NmdcEvent.GetPass -> {
                if (config.password.isNotEmpty()) {
                    sendRaw(NmdcProtocol.buildPassword(config.password))
                } else {
                    appendSystemMessage("Хаб требует пароль для ника ${config.nick}.")
                }
            }
            is NmdcEvent.BadPass -> {
                AppDebugLog.warn(
                    tag = "Hub",
                    message = "Неверный пароль для ника ${config.nick}",
                    context = mapOf("hub" to sessionKey, "nick" to config.nick)
                )
                appendSystemMessage("Неверный пароль для ника ${config.nick}.")
                _connectionState.value = HubConnectionState.Error("Неверный пароль", config.address)
            }
            is NmdcEvent.ValidateDenied -> {
                AppDebugLog.warn(
                    tag = "Hub",
                    message = "Ник ${config.nick} занят или отклонён хабом",
                    context = mapOf("hub" to sessionKey, "nick" to config.nick)
                )
                appendSystemMessage("Ник ${config.nick} занят или отклонён хабом.")
                _connectionState.value = HubConnectionState.Error("Ник занят или отклонён", config.address)
            }
            is NmdcEvent.LogedIn -> appendSystemMessage("Вход как зарегистрированный пользователь.")
            is NmdcEvent.ForceMove -> appendSystemMessage("Хаб предлагает перейти на ${event.target}")
            is NmdcEvent.Hello -> {
                if (event.nick.equals(config.nick, ignoreCase = true) && !sentMyInfo) {
                    sendRaw(NmdcProtocol.buildVersion())
                    sendRaw(
                        NmdcProtocol.buildMyInfo(
                            nick = config.nick,
                            description = config.description,
                            connectionSpeed = config.connectionSpeed,
                            email = config.email,
                            shareBytes = config.shareBytes,
                            mode = config.connectionMode
                        )
                    )
                    sendRaw(NmdcProtocol.buildGetNickList())
                    sentMyInfo = true
                    _connectionState.update { current ->
                        if (current is HubConnectionState.Connected) current
                        else HubConnectionState.Connected(
                            address = config.address,
                            hubName = config.hubDisplayName.ifBlank { config.address.display },
                            nick = config.nick,
                            encoding = config.encoding,
                            tlsKeyprint = lastTlsKeyprint,
                            keyprintChanged = lastKeyprintChanged
                        )
                    }
                    appendSystemMessage("Вход выполнен как ${config.nick}.")
                    if (!notifiedConnectedForSession) {
                        notifiedConnectedForSession = true
                        onHubConnected(sessionKey, currentHubName(config))
                    }
                } else {
                    usersMap.putIfAbsent(event.nick, HubUser(nick = event.nick, isOperator = event.nick in opSet))
                    publishUsers()
                }
            }
            is NmdcEvent.NickList -> {
                event.nicks.forEach { nick ->
                    usersMap.putIfAbsent(nick, HubUser(nick = nick, isOperator = nick in opSet))
                }
                publishUsers()
            }
            is NmdcEvent.OpList -> {
                opSet.clear()
                opSet.addAll(event.nicks)
                event.nicks.forEach { nick ->
                    val existing = usersMap[nick]
                    usersMap[nick] = (existing ?: HubUser(nick = nick)).copy(isOperator = true)
                }
                usersMap.keys.forEach { nick ->
                    if (nick !in opSet) {
                        usersMap[nick]?.let { if (it.isOperator) usersMap[nick] = it.copy(isOperator = false) }
                    }
                }
                publishUsers()
            }
            is NmdcEvent.Quit -> {
                usersMap.remove(event.nick)
                opSet.remove(event.nick)
                publishUsers()
            }
            is NmdcEvent.UserIp -> {
                event.entries.forEach { (nick, ip) ->
                    if (nick.equals(config.nick, ignoreCase = true) && ip.isNotBlank()) {
                        myHubReportedIp = ip
                    }
                    val existing = usersMap[nick] ?: HubUser(nick = nick, isOperator = nick in opSet)
                    usersMap[nick] = existing.copy(ip = ip)
                }
                publishUsers()
            }
            is NmdcEvent.MyInfo -> {
                val existing = usersMap[event.user.nick]
                usersMap[event.user.nick] = event.user.copy(
                    ip = existing?.ip.orEmpty(),
                    isOperator = event.user.nick in opSet
                )
                publishUsers()
            }
            is NmdcEvent.PublicChat -> {
                appendMessage(
                    ChatMessage(
                        id = msgIdGen.getAndIncrement(),
                        timestampMillis = System.currentTimeMillis(),
                        sender = event.sender,
                        text = event.message,
                        kind = ChatKind.PUBLIC,
                        isFromOperator = event.sender in opSet,
                        isOutgoing = event.sender.equals(config.nick, ignoreCase = true)
                    )
                )
                maybeNotifyMention(event.sender, event.message, config)
            }
            is NmdcEvent.ActionChat -> {
                appendMessage(
                    ChatMessage(
                        id = msgIdGen.getAndIncrement(),
                        timestampMillis = System.currentTimeMillis(),
                        sender = event.sender,
                        text = event.action,
                        kind = ChatKind.ACTION,
                        isFromOperator = event.sender in opSet
                    )
                )
            }
            is NmdcEvent.PrivateMessage -> {
                appendMessage(
                    ChatMessage(
                        id = msgIdGen.getAndIncrement(),
                        timestampMillis = System.currentTimeMillis(),
                        sender = event.sender,
                        text = event.message,
                        kind = ChatKind.PRIVATE,
                        peerNick = event.sender,
                        isFromOperator = event.sender in opSet
                    )
                )
                _unreadPmPeers.update { it + event.sender }
                onAlert(HubAlert(sessionKey, currentHubName(config), event.sender, event.message, isPrivate = true))
            }
            is NmdcEvent.SearchResponse -> {
                _searchResults.update { list ->
                    if (list.size >= MAX_SEARCH_RESULTS) list else list + event.result
                }
            }
            is NmdcEvent.SearchRequest -> {
                val targetNick = if (event.target.startsWith("Hub:")) event.target.removePrefix("Hub:") else null
                if (targetNick != config.nick) {
                    val matches = shareCatalog?.searchEntries(
                        terms = event.terms,
                        minSizeBytes = event.minSizeBytes,
                        fileType = event.fileType,
                        maxResults = 4
                    ).orEmpty()
                    matches.forEach { entry ->
                        sendRawAsync(
                            NmdcProtocol.buildSearchResult(
                                myNick = config.nick,
                                remotePath = entry.relativePath,
                                sizeBytes = entry.sizeBytes,
                                freeSlots = PeerSession.DEFAULT_SLOTS,
                                totalSlots = PeerSession.DEFAULT_SLOTS,
                                tth = entry.tth,
                                hubName = currentHubName(config),
                                targetNick = targetNick
                            )
                        )
                    }
                }
            }
            is NmdcEvent.RevConnectToMe -> {
                Trace.log("HUB < RevConnectToMe ${event.remoteNick}")
                appendLog(LogDirection.INFO, "Peer ${event.remoteNick} requested reverse connect")
                val ip = resolveActiveIp(config)
                if (ip.isBlank()) return sentMyInfo
                if (config.connectionMode == ConnectionMode.ACTIVE && config.activePort in 1..65535) {
                    onExpectPeer(expectation(config, event.remoteNick))
                    sendRawAsync(NmdcProtocol.buildConnectToMe(event.remoteNick, ip, config.activePort))
                } else {
                    natLocal()?.let {
                        sendRawAsync(NmdcProtocol.buildNatConnectToMe(event.remoteNick, ip, it.port, "N", config.nick))
                    }
                }
            }
            is NmdcEvent.ConnectToMe -> {
                Trace.log("HUB < ConnectToMe ${event.ip}:${event.port}${event.natRole} ${event.senderNick}")
                appendLog(LogDirection.INFO, "ConnectToMe -> ${event.ip}:${event.port}${event.natRole}")
                if (event.natRole.isEmpty()) {
                    onConnectToMe(event.ip, event.port, expectation(config, event.senderNick), false)
                } else {
                    val local = natLocal() ?: return sentMyInfo
                    val first = event.natRole == "N"
                    onNatConnect(event.ip, event.port, local, expectation(config, event.senderNick), false, first)
                    val ip = resolveActiveIp(config)
                    if (first && ip.isNotBlank() && event.senderNick.isNotBlank()) {
                        sendRawAsync(NmdcProtocol.buildNatConnectToMe(event.senderNick, ip, local.port, "R", null))
                    }
                }
            }
            is NmdcEvent.StatusMessage -> {
                appendMessage(
                    ChatMessage(
                        id = msgIdGen.getAndIncrement(),
                        timestampMillis = System.currentTimeMillis(),
                        sender = "Хаб",
                        text = event.text,
                        kind = ChatKind.MOTD
                    )
                )
            }
        }
        return sentMyInfo
    }

    private fun maybeNotifyMention(sender: String, text: String, config: HubConnectConfig) {
        if (sender.equals(config.nick, ignoreCase = true)) return
        val myNick = config.nick
        if (myNick.length >= 2) {
            val escaped = Regex.escape(myNick)
            val isMention = Regex("(?i)(^|[\\s@,:(])$escaped($|[\\s,.:;!?\\)])").containsMatchIn(text)
            if (isMention || (myNick.length >= 3 && text.contains(myNick, ignoreCase = true))) {
                onAlert(HubAlert(sessionKey, currentHubName(config), sender, text, isPrivate = false))
            }
        }
    }

    private fun currentHubName(config: HubConnectConfig): String =
        (_connectionState.value as? HubConnectionState.Connected)?.hubName
            ?: config.hubDisplayName.ifBlank { config.address.display }

    private fun isSocketLoopActive(): Boolean {
        val sock = socket ?: return false
        return !sock.isClosed && readerJob?.isActive == true
    }

    private fun sendRawAsync(command: String) {
        scope.launch { sendRaw(command) }
    }

    private fun sendRaw(command: String, charset: Charset = activeCharset) {
        val out = outputStream ?: return
        if (command.startsWith("\$ConnectToMe") || command.startsWith("\$RevConnectToMe") ||
            command.startsWith("\$Search") || command.startsWith("BSCH") ||
            command.startsWith("DCTM") || command.startsWith("DRCM") || command.startsWith("DNAT") || command.startsWith("DRNT")
        ) Trace.log("HUB > ${command.trim()}")
        try {
            val bytes = ChatCharset.encode(command, charset)
            synchronized(sendLock) {
                out.write(bytes)
                out.flush()
            }
            val clean = command.trimEnd('|', '\n')
            if (clean.isNotEmpty()) {
                val redacted = if (clean.startsWith("\$MyPass ") || clean.startsWith("HPAS ")) {
                    "${clean.substringBefore(' ')} ••••••"
                } else clean
                appendLog(LogDirection.OUT, redacted)
            }
        } catch (e: Exception) {
            appendLog(LogDirection.INFO, "Write failed: ${e.message}")
            AppDebugLog.warn(
                tag = "Hub",
                message = "Ошибка отправки пакета: ${e.message}",
                context = mapOf("hub" to sessionKey, "exception" to e.javaClass.simpleName)
            )
        }
    }

    private fun closeSocketQuietly() {
        runCatching { outputStream?.close() }
        outputStream = null
        runCatching { socket?.close() }
        socket = null
    }

    private fun publishUsers() {
        val sorted = usersMap.values.sortedWith(
            compareByDescending<HubUser> { it.isOperator }.thenBy { it.nick.lowercase() }
        )
        _users.value = sorted
    }

    private fun appendSystemMessage(text: String) {
        appendMessage(
            ChatMessage(
                id = msgIdGen.getAndIncrement(),
                timestampMillis = System.currentTimeMillis(),
                sender = "BeeDC",
                text = text,
                kind = ChatKind.SYSTEM
            )
        )
    }

    private fun appendMessage(msg: ChatMessage) {
        _messages.update { current ->
            val next = current + msg
            if (next.size > MAX_MESSAGES) next.takeLast(MAX_MESSAGES) else next
        }
    }

    private fun appendLog(direction: LogDirection, line: String) {
        val entry = RawLogEntry(
            id = logIdGen.getAndIncrement(),
            timestampMillis = System.currentTimeMillis(),
            direction = direction,
            line = line
        )
        _rawLog.update { current ->
            val next = current + entry
            if (next.size > MAX_RAW_LOG) next.takeLast(MAX_RAW_LOG) else next
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val KEEP_ALIVE_MS = 60_000L
        private const val MAX_COMMAND_BYTES = 131_072
        private const val MAX_MESSAGES = 600
        private const val MAX_RAW_LOG = 300
        private const val MAX_SEARCH_RESULTS = 250
        private val BACKOFF_SECONDS = longArrayOf(3L, 6L, 12L, 24L, 45L)

        internal fun computeCertKeyprint(encodedCert: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(encodedCert)
            return "SHA256/${AdcProtocol.toBase32(digest)}"
        }

        internal fun isPrivateLanHost(rawHost: String): Boolean {
            val host = rawHost.trim().trimStart('[').trimEnd(']').lowercase()
            if (host.isEmpty()) return false
            if (host == "localhost" || host == "::1" ||
                host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")
            ) {
                return true
            }
            if (host.startsWith("fe80:") || host.startsWith("fc") || host.startsWith("fd")) {
                return host.contains(':')
            }
            val octets = host.split('.')
            if (octets.size != 4) return false
            val nums = octets.map { it.toIntOrNull() ?: return false }
            if (nums.any { it !in 0..255 }) return false
            val (a, b) = nums[0] to nums[1]
            return a == 10 ||
                a == 127 ||
                (a == 192 && b == 168) ||
                (a == 172 && b in 16..31) ||
                (a == 169 && b == 254)
        }
    }
}
