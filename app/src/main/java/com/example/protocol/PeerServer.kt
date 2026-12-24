package com.example.protocol

import android.content.Context
import android.net.Uri
import com.example.data.local.ShareCatalog
import com.example.util.AppDebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.Charset
import java.util.concurrent.atomic.AtomicInteger

/**
 * Active-mode TCP listener handling incoming NMDC and ADC peer-to-peer connections.
 * Serves generated `files.xml` / `files.xml.bz2` lists and real SAF-indexed files.
 */
class PeerServer(
    private val context: Context,
    private val shareCatalog: ShareCatalog,
    private val transferManager: TransferManager? = null,
    private val onUploadStatus: (String) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val activePeers = AtomicInteger(0)

    private val _listeningPort = MutableStateFlow<Int?>(null)
    val listeningPort: StateFlow<Int?> = _listeningPort.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    fun start(port: Int, myNick: String) {
        stop()
        val targetPort = port.coerceIn(1024, 65535)
        acceptJob = scope.launch {
            try {
                val ss = ServerSocket(targetPort)
                serverSocket = ss
                _listeningPort.value = ss.localPort
                _isRunning.value = true
                onUploadStatus("Активный TCP-слушатель запущен на порту ${ss.localPort}")
                AppDebugLog.info(
                    tag = "PeerServer",
                    message = "TCP-слушатель запущен на порту ${ss.localPort}"
                )

                while (isActive && !ss.isClosed) {
                    val client = ss.accept()
                    launch { handleIncomingPeer(client, myNick) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppDebugLog.error(
                    tag = "PeerServer",
                    message = "Не удалось открыть порт $targetPort: ${e.message}",
                    throwable = e,
                    context = mapOf("port" to targetPort.toString())
                )
                onUploadStatus("Не удалось открыть порт $targetPort: ${e.message}")
            } finally {
                _isRunning.value = false
                _listeningPort.value = null
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _isRunning.value = false
        _listeningPort.value = null
    }

    private fun handleIncomingPeer(socket: Socket, myNick: String) {
        activePeers.incrementAndGet()
        var transferredOwnership = false
        val remoteAddr = runCatching { "${socket.inetAddress?.hostAddress}:${socket.port}" }.getOrDefault("unknown")
        try {
            socket.soTimeout = PEER_TIMEOUT_MS
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream(), BUFFER_BYTES)
            val output = socket.getOutputStream()

            // Peek first byte to differentiate NMDC ('$') vs ADC ('C')
            val firstByte = input.read()
            if (firstByte == -1) return
            transferredOwnership = when (firstByte.toChar()) {
                '$' -> handleNmdcPeer(socket, firstByte, input, output, myNick, remoteAddr)
                'C' -> handleAdcPeer(socket, firstByte, input, output, myNick, remoteAddr)
                else -> false
            }
        } catch (e: Exception) {
            AppDebugLog.warn(
                tag = "PeerServer",
                message = "Ошибка входящего пира: ${e.message}",
                context = mapOf("remote" to remoteAddr, "exception" to e.javaClass.simpleName)
            )
        } finally {
            if (!transferredOwnership) runCatching { socket.close() }
            activePeers.decrementAndGet()
        }
    }

    private fun handleNmdcPeer(
        socket: Socket,
        firstByte: Int,
        input: BufferedInputStream,
        output: OutputStream,
        myNick: String,
        remoteAddr: String
    ): Boolean {
        val safeNick = NmdcProtocol.sanitizeNick(myNick)
        var line = readUntil(firstByte, input, '|') ?: return false
        var sentHandshake = false
        var remoteNick = ""
        var peerSupportsAdcGet = false
        var gotDirection = false
        var gotKey = false
        var pendingDownloadId: Long? = null

        while (true) {
            when {
                line.startsWith("\$MyNick ") -> {
                    remoteNick = line.removePrefix("\$MyNick ").trim()
                    pendingDownloadId = transferManager?.findQueuedForPeer(remoteNick)?.id
                    AppDebugLog.info(
                        tag = "PeerServer",
                        message = "Входящий NMDC пир: $remoteNick",
                        context = mapOf(
                            "remote" to remoteAddr,
                            "mode" to if (pendingDownloadId != null) "Download" else "Upload"
                        )
                    )
                    if (!sentHandshake) {
                        writeCmd(output, "\$MyNick $safeNick|")
                        writeCmd(output, "\$Lock EXTENDEDPROTOCOLABCABCABCABCABCABC Pk=BeeDC1.0|")
                        sentHandshake = true
                    }
                }
                line.startsWith("\$Supports ") -> {
                    peerSupportsAdcGet = line.contains("ADCGet", ignoreCase = true)
                }
                line.startsWith("\$Lock ") -> {
                    val lockPayload = line.removePrefix("\$Lock ").substringBefore(" Pk=")
                    writeCmd(output, "\$Supports MiniSlots XmlBZList ADCGet TTHL TTHF|")
                    val direction = if (pendingDownloadId != null) "Download 28000" else "Upload 1000"
                    writeCmd(output, "\$Direction $direction|")
                    writeCmd(output, "\$Key ${NmdcProtocol.lockToKey(lockPayload)}|", Charsets.ISO_8859_1)
                }
                line.startsWith("\$Direction ") -> {
                    gotDirection = true
                }
                line.startsWith("\$Key ") -> {
                    gotKey = true
                }
                line.startsWith("\$MaxedOut") -> {
                    pendingDownloadId?.let { transferManager?.failTransfer(it, "У пользователя нет свободных слотов") }
                    return false
                }
                line.startsWith("\$Error ") -> {
                    pendingDownloadId?.let { transferManager?.failTransfer(it, line.removePrefix("\$Error ")) }
                    return false
                }
                line.startsWith("\$ADCGET ") -> {
                    val tokens = line.split(' ')
                    if (tokens.size < 5) {
                        writeCmd(output, "\$Error Invalid ADCGET|")
                    } else {
                        val identifier = tokens[2]
                        val start = tokens[3].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                        val requestedLen = tokens[4].toLongOrNull() ?: -1L
                        servePayload(
                            isAdc = false,
                            rawToken = identifier,
                            identifier = identifier,
                            start = start,
                            requestedLen = requestedLen,
                            output = output
                        )
                    }
                }
                line.startsWith("\$Get ") -> {
                    val spec = line.removePrefix("\$Get ").substringBefore('$').trim()
                    val bytes = resolveRequestedBytes(spec)
                    if (bytes == null) {
                        writeCmd(output, "\$Error File Not Available|")
                    } else {
                        writeCmd(output, "\$FileLength ${bytes.size}|")
                        output.write(bytes)
                        output.flush()
                    }
                }
            }
            if (gotDirection && gotKey && pendingDownloadId != null) {
                transferManager?.downloadFromAcceptedNmdcSocket(
                    itemId = pendingDownloadId,
                    socket = socket,
                    input = input,
                    output = output,
                    peerSupportsAdcGet = peerSupportsAdcGet
                )
                return true
            }
            line = readUntil(null, input, '|') ?: break
        }
        return false
    }

    private fun handleAdcPeer(
        socket: Socket,
        firstByte: Int,
        input: BufferedInputStream,
        output: OutputStream,
        myNick: String,
        remoteAddr: String
    ): Boolean {
        var line = readUntil(firstByte, input, '\n') ?: return false
        val (_, cid) = AdcProtocol.generatePidAndCid("peer:$myNick")

        while (true) {
            when {
                line.startsWith("CSUP ") -> {
                    writeCmd(output, "CSUP ADBASE ADTIGR ADBZIP\n")
                    writeCmd(output, "CINF ID$cid TO1\n")
                }
                line.startsWith("CINF ") -> {
                    val niToken = line.split(' ').firstOrNull { it.startsWith("NI") }?.drop(2)
                    val peerNick = niToken?.let(AdcProtocol::unescapeField).orEmpty()
                    val queued = if (peerNick.isNotBlank()) transferManager?.findQueuedForPeer(peerNick) else null
                    AppDebugLog.info(
                        tag = "PeerServer",
                        message = "Входящий ADC пир: ${peerNick.ifBlank { "unknown" }}",
                        context = mapOf(
                            "remote" to remoteAddr,
                            "mode" to if (queued != null) "Download" else "Upload"
                        )
                    )
                    if (queued != null) {
                        transferManager?.downloadFromAcceptedAdcSocket(queued.id, socket, input, output)
                        return true
                    }
                }
                line.startsWith("CGET ") -> {
                    val tokens = line.split(' ')
                    if (tokens.size >= 5) {
                        val rawToken = tokens[2]
                        val identifier = AdcProtocol.unescapeField(rawToken)
                        val start = tokens[3].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                        val requestedLen = tokens[4].toLongOrNull() ?: -1L
                        servePayload(
                            isAdc = true,
                            rawToken = rawToken,
                            identifier = identifier,
                            start = start,
                            requestedLen = requestedLen,
                            output = output
                        )
                    } else {
                        writeCmd(output, "CSTA 110 Invalid\\sCGET\n")
                    }
                }
            }
            line = readUntil(null, input, '\n') ?: break
        }
        return false
    }

    private fun servePayload(
        isAdc: Boolean,
        rawToken: String,
        identifier: String,
        start: Long,
        requestedLen: Long,
        output: OutputStream
    ) {
        val dataBytes = resolveRequestedBytes(identifier)
        if (dataBytes != null) {
            val total = dataBytes.size.toLong()
            val actualStart = start.coerceIn(0L, total)
            val avail = (total - actualStart).coerceAtLeast(0L)
            val sendLen = if (requestedLen > 0L) minOf(requestedLen, avail) else avail
            val header = if (isAdc) "CSND file $rawToken $actualStart $sendLen\n"
            else "\$ADCSND file $rawToken $actualStart $sendLen|"
            writeCmd(output, header)
            if (sendLen > 0L) {
                output.write(dataBytes, actualStart.toInt(), sendLen.toInt())
                output.flush()
            }
            onUploadStatus("Отправлен список файлов: $identifier ($sendLen Б)")
            return
        }

        val realEntry = resolveRealEntry(identifier)
        if (realEntry != null && realEntry.contentUri.isNotBlank()) {
            val total = realEntry.sizeBytes.coerceAtLeast(0L)
            val actualStart = start.coerceIn(0L, total)
            val avail = (total - actualStart).coerceAtLeast(0L)
            val sendLen = if (requestedLen > 0L) minOf(requestedLen, avail) else avail
            val header = if (isAdc) "CSND file $rawToken $actualStart $sendLen\n"
            else "\$ADCSND file $rawToken $actualStart $sendLen|"
            writeCmd(output, header)
            if (sendLen > 0L) {
                streamUriBytes(Uri.parse(realEntry.contentUri), actualStart, sendLen, output)
            }
            onUploadStatus("Отправлен файл: ${realEntry.name}")
            return
        }

        writeCmd(
            output,
            if (isAdc) "CSTA 151 File\\sNot\\sAvailable\n" else "\$Error File Not Available|"
        )
    }

    private fun resolveRequestedBytes(identifier: String): ByteArray? = when {
        identifier.equals("files.xml.bz2", ignoreCase = true) -> shareCatalog.getFileListBytes(wantBz2 = true)
        identifier.equals("files.xml", ignoreCase = true) -> shareCatalog.getFileListBytes(wantBz2 = false)
        else -> null
    }

    private fun resolveRealEntry(identifier: String) = when {
        identifier.startsWith("TTH/", ignoreCase = true) -> {
            shareCatalog.findByTth(identifier.substring(4))
        }
        else -> shareCatalog.findByRemotePath(identifier)
    }

    private fun streamUriBytes(uri: Uri, start: Long, length: Long, output: OutputStream) {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            skipFully(stream, start)
            val buf = ByteArray(STREAM_BUFFER_BYTES)
            var remaining = length
            while (remaining > 0L) {
                val read = stream.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (read <= 0) break
                output.write(buf, 0, read)
                remaining -= read
            }
            output.flush()
        }
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val discard = ByteArray(8 * 1024)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = stream.read(discard, 0, minOf(discard.size.toLong(), remaining).toInt())
                if (read <= 0) break
                remaining -= read
            }
        }
    }

    private fun readUntil(firstByte: Int?, input: BufferedInputStream, delimiter: Char): String? {
        val baos = ByteArrayOutputStream(256)
        if (firstByte != null) {
            if (firstByte == delimiter.code) return ""
            baos.write(firstByte)
        }
        while (baos.size() < MAX_COMMAND_BYTES) {
            val b = input.read()
            if (b == -1) return null
            if (b == delimiter.code) return baos.toString("UTF-8")
            baos.write(b)
        }
        return baos.toString("UTF-8")
    }

    private fun writeCmd(out: OutputStream, text: String, charset: Charset = Charsets.UTF_8) {
        out.write(text.toByteArray(charset))
        out.flush()
    }

    companion object {
        private const val PEER_TIMEOUT_MS = 20_000
        private const val BUFFER_BYTES = 32 * 1024
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val MAX_COMMAND_BYTES = 8192
    }
}
