package kz.beelinekz.beedc.protocol

import kz.beelinekz.beedc.util.AppDebugLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random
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

    /**
     * NAT traversal between two passive clients (TCP hole punching): both sides
     * connect from the port their hub connection uses.
     */
    fun connectNat(
        ip: String,
        port: Int,
        local: InetSocketAddress,
        expectation: PeerExpectation,
        isAdc: Boolean,
        speakFirst: Boolean
    ) {
        if (port !in 1..65535 || ip.isBlank()) return
        val placeholder = Socket()
        handle(placeholder) {
            val socket = punch(local, InetSocketAddress(ip, port))
                ?: throw PeerException("Обход NAT не удался: $ip:$port")
            run(socket, expectation, isAdc, speakFirst)
        }
    }

    /** Runs the peer protocol over an already connected socket. */
    fun run(socket: Socket, expectation: PeerExpectation, isAdc: Boolean, speakFirst: Boolean) =
        session.runOutgoing(socket, expectation, isAdc, speakFirst)

    /** The two SYNs have to cross, so retry often and at irregular intervals. */
    private fun punch(local: InetSocketAddress, remote: InetSocketAddress): Socket? {
        val deadline = System.currentTimeMillis() + NAT_WINDOW_MS
        while (System.currentTimeMillis() < deadline) {
            val socket = Socket()
            try {
                socket.reuseAddress = true
                socket.bind(local)
                socket.connect(remote, NAT_TIMEOUT_MS)
                return socket
            } catch (e: Exception) {
                runCatching { socket.close() }
                Thread.sleep(Random.nextLong(NAT_MIN_PAUSE_MS, NAT_MAX_PAUSE_MS))
            }
        }
        return null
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
        const val NAT_WINDOW_MS = 15_000L
        const val NAT_TIMEOUT_MS = 2_000
        const val NAT_MIN_PAUSE_MS = 100L
        const val NAT_MAX_PAUSE_MS = 500L
    }
}
