package kz.beelinekz.beedc.protocol

import kz.beelinekz.beedc.util.AppDebugLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Owns client-to-client networking: the active-mode listener, outgoing peer
 * connections and the list of peers we are expecting.
 */
class PeerServer(
    downloads: DownloadSource,
    uploads: UploadSource,
    onUploadStatus: (String) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val expected = ConcurrentHashMap<String, PeerExpectation>()
    private val connections = AtomicInteger()
    private val session = PeerSession(downloads, uploads, { expected[it.lowercase()] }, onUploadStatus)

    @Volatile
    private var serverSocket: ServerSocket? = null

    private val _listeningPort = MutableStateFlow<Int?>(null)
    val listeningPort: StateFlow<Int?> = _listeningPort.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    /** Remembers who is going to connect: by nick for NMDC, by token for ADC. */
    fun expect(expectation: PeerExpectation) {
        val key = expectation.token.ifEmpty { expectation.peerNick }
        expected[key.lowercase()] = expectation
    }

    @Synchronized
    fun start(port: Int) {
        stop()
        val targetPort = port.coerceIn(1024, 65535)
        val server = try {
            ServerSocket(targetPort)
        } catch (e: Exception) {
            AppDebugLog.error("PeerServer", "Не удалось открыть порт $targetPort: ${e.message}", e)
            return
        }
        serverSocket = server
        _listeningPort.value = server.localPort
        _isRunning.value = true
        AppDebugLog.info("PeerServer", "TCP-слушатель запущен на порту ${server.localPort}")
        scope.launch {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                handle(client) { session.serveIncoming(client) }
            }
        }
    }

    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        _isRunning.value = false
        _listeningPort.value = null
    }

    /** Connects to a peer that sent us `$ConnectToMe` or `DCTM`. */
    fun connect(ip: String, port: Int, expectation: PeerExpectation, isAdc: Boolean) {
        if (port !in 1..65535 || ip.isBlank()) {
            AppDebugLog.warn("PeerServer", "Некорректный адрес пира: $ip:$port")
            return
        }
        val socket = Socket()
        handle(socket) {
            socket.connect(InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS)
            session.runOutgoing(socket, expectation, isAdc)
        }
    }

    private fun handle(socket: Socket, block: () -> Unit) {
        if (connections.incrementAndGet() > MAX_CONNECTIONS) {
            connections.decrementAndGet()
            runCatching { socket.close() }
            return
        }
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                AppDebugLog.warn("PeerServer", "Ошибка соединения с пиром: ${e.message}")
            } finally {
                runCatching { socket.close() }
                connections.decrementAndGet()
            }
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val MAX_CONNECTIONS = 32
    }
}
