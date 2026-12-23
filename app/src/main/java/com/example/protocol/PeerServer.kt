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
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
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
                AppDebugLog.info("PeerServer", "TCP-слушатель запущен на порту ${ss.localPort}")

                while (isActive && !ss.isClosed) {
                    val client = ss.accept()
                    launch { handleIncomingPeer(client, myNick) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppDebugLog.error("PeerServer", "Не удалось открыть порт $targetPort: ${e.message}", e)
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
        try {
            socket.soTimeout = PEER_TIMEOUT_MS
            val input = socket.getInputStream()
            val output = socket.getOutputStream()

            // Peek first byte to differentiate NMDC ('$') vs ADC ('C')
            val firstByte = input.read()
            if (firstByte == -1) return
            val firstChar = firstByte.toChar()

            transferredOwnership = if (firstChar == '$') {
                handleNmdcPeer(socket, firstByte, input, output, myNick)
            } else if (firstChar == 'C') {
                handleAdcPeer(socket, firstByte, input, output, myNick)
            } else false
        } catch (e: Exception) {
            AppDebugLog.warn("PeerServer", "Ошибка входящего пира: ${e.message}")
        } finally {
            if (!transferredOwnership) runCatching { socket.close() }
            activePeers.decrementAndGet()
        }
    }

    private fun handleNmdcPeer(
        socket: Socket,
        firstByte: Int,
        input: InputStream,
        output: OutputStream,
        myNick: String
    ): Boolean {
        val safeNick = NmdcProtocol.sanitizeNick(myNick)
        var line = readUntil(firstByte, input, '|') ?: return false
        var sentHandshake = false
        var remoteNick = ""
        var peerSupportsAdcGet = false
        var pendingDownloadId: Long? = null

        while (true) {
            when {
                line.startsWith("\$MyNick ") -> {
                    remoteNick = line.removePrefix("\$MyNick ").trim()
                    pendingDownloadId = transferManager?.findQueuedForPeer(remoteNick)?.id
                    AppDebugLog.info(
                        "PeerServer",
                        "Входящий NMDC пир: $remoteNick (${if (pendingDownloadId != null) "Download" else "Upload"})"
                    )
                    if (!sentHandshake) {
                        writeUtf8(output, "\$MyNick $safeNick|")
                        writeUtf8(output, "\$Lock EXTENDEDPROTOCOLABCABCABCABCABCABC Pk=BeeDC1.0|")
                        sentHandshake = true
                    }
                }
                line.startsWith("\$Supports ") -> {
                    peerSupportsAdcGet = line.contains("ADCGet", ignoreCase = true)
                }
                line.startsWith("\$Lock ") -> {
                    val lockPayload = line.removePrefix("\$Lock ").substringBefore(" Pk=")
                    writeUtf8(output, "\$Supports MiniSlots XmlBZList ADCGet TTHL TTHF|")
                    val direction = if (pendingDownloadId != null) "Download 25000" else "Upload 1000"
                    writeUtf8(output, "\$Direction $direction|")
                    writeUtf8(output, "\$Key ${NmdcProtocol.lockToKey(lockPayload)}|")
                }
                line.startsWith("\$Key ") && pendingDownloadId != null -> {
                    transferManager?.downloadFromAcceptedNmdcSocket(
                        itemId = pendingDownloadId,
                        socket = socket,
                        input = input,
                        output = output,
                        peerSupportsAdcGet = peerSupportsAdcGet
                    )
                    return true
                }
                line.startsWith("\$ADCGET ") -> {
                    serveNmdcAdcGet(line, output)
                }
                line.startsWith("\$Get ") -> {
                    val spec = line.removePrefix("\$Get ").substringBefore('$').trim()
                    serveLegacyGet(spec, output)
                }
            }
            line = readUntil(null, input, '|') ?: break
        }
        return false
    }

    private fun serveNmdcAdcGet(line: String, output: OutputStream) {
        // $ADCGET <type> <identifier> <start> <bytes>
        val tokens = line.split(' ')
        if (tokens.size < 5) {
            writeUtf8(output, "\$Error Invalid ADCGET|")
            return
        }
        val identifier = tokens[2]
        val start = tokens[3].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        val requestedLen = tokens[4].toLongOrNull() ?: -1L

        val dataBytes = resolveRequestedBytes(identifier)
        if (dataBytes == null) {
            // Try streaming real SAF file directly
            val realEntry = resolveRealEntry(identifier)
            if (realEntry != null && realEntry.contentUri.isNotBlank()) {
                val len = if (requestedLen > 0L) minOf(requestedLen, realEntry.sizeBytes - start)
                else (realEntry.sizeBytes - start).coerceAtLeast(0L)
                writeUtf8(output, "\$ADCSND file $identifier $start $len|")
                streamUriBytes(Uri.parse(realEntry.contentUri), start, len, output)
                onUploadStatus("Отправлен файл: ${realEntry.name}")
                return
            }
            writeUtf8(output, "\$Error File Not Available|")
            return
        }

        val actualStart = start.coerceAtMost(dataBytes.size.toLong())
        val avail = dataBytes.size.toLong() - actualStart
        val sendLen = if (requestedLen > 0L) minOf(requestedLen, avail) else avail
        writeUtf8(output, "\$ADCSND file $identifier $actualStart $sendLen|")
        output.write(dataBytes, actualStart.toInt(), sendLen.toInt())
        output.flush()
        onUploadStatus("Отправлен список файлов: $identifier ($sendLen Б)")
    }

    private fun serveLegacyGet(spec: String, output: OutputStream) {
        val bytes = resolveRequestedBytes(spec)
        if (bytes == null) {
            writeUtf8(output, "\$Error File Not Available|")
            return
        }
        writeUtf8(output, "\$FileLength ${bytes.size}|")
        output.write(bytes)
        output.flush()
    }

    private fun handleAdcPeer(
        socket: Socket,
        firstByte: Int,
        input: InputStream,
        output: OutputStream,
        myNick: String
    ): Boolean {
        var line = readUntil(firstByte, input, '\n') ?: return false
        val (_, cid) = AdcProtocol.generatePidAndCid("peer:$myNick")

        while (true) {
            when {
                line.startsWith("CSUP ") -> {
                    writeUtf8(output, "CSUP ADBASE ADTIGR ADBZIP\n")
                    writeUtf8(output, "CINF ID$cid TO1\n")
                }
                line.startsWith("CINF ") -> {
                    val niToken = line.split(' ').firstOrNull { it.startsWith("NI") }?.drop(2)
                    val peerNick = niToken?.let(AdcProtocol::unescapeField).orEmpty()
                    val queued = if (peerNick.isNotBlank()) transferManager?.findQueuedForPeer(peerNick) else null
                    if (queued != null) {
                        transferManager?.downloadFromAcceptedAdcSocket(queued.id, socket, input, output)
                        return true
                    }
                }
                line.startsWith("CGET ") -> {
                    val tokens = line.split(' ')
                    if (tokens.size >= 5) {
                        val identifier = AdcProtocol.unescapeField(tokens[2])
                        val start = tokens[3].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                        val requestedLen = tokens[4].toLongOrNull() ?: -1L
                        val bytes = resolveRequestedBytes(identifier)
                        if (bytes != null) {
                            val sendLen = if (requestedLen > 0L) {
                                minOf(requestedLen, (bytes.size - start).coerceAtLeast(0L))
                            } else (bytes.size - start).coerceAtLeast(0L)
                            writeUtf8(output, "CSND file ${tokens[2]} $start $sendLen\n")
                            output.write(bytes, start.toInt(), sendLen.toInt())
                            output.flush()
                            onUploadStatus("ADC отправлен: $identifier ($sendLen Б)")
                        } else {
                            val realEntry = resolveRealEntry(identifier)
                            if (realEntry != null && realEntry.contentUri.isNotBlank()) {
                                val sendLen = if (requestedLen > 0L) {
                                    minOf(requestedLen, (realEntry.sizeBytes - start).coerceAtLeast(0L))
                                } else (realEntry.sizeBytes - start).coerceAtLeast(0L)
                                writeUtf8(output, "CSND file ${tokens[2]} $start $sendLen\n")
                                streamUriBytes(Uri.parse(realEntry.contentUri), start, sendLen, output)
                                onUploadStatus("ADC отправлен файл: ${realEntry.name}")
                            } else {
                                writeUtf8(output, "CSTA 151 File\\sNot\\sAvailable\n")
                            }
                        }
                    }
                }
            }
            line = readUntil(null, input, '\n') ?: break
        }
        return false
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
            if (start > 0L) stream.skip(start)
            val buf = ByteArray(16 * 1024)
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

    private fun readUntil(firstByte: Int?, input: InputStream, delimiter: Char): String? {
        val baos = ByteArrayOutputStream(256)
        if (firstByte != null) {
            if (firstByte == delimiter.code) return ""
            baos.write(firstByte)
        }
        while (baos.size() < 8192) {
            val b = input.read()
            if (b == -1) return null
            if (b == delimiter.code) return baos.toString("UTF-8")
            baos.write(b)
        }
        return baos.toString("UTF-8")
    }

    private fun writeUtf8(out: OutputStream, text: String) {
        out.write(text.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    companion object {
        private const val PEER_TIMEOUT_MS = 20_000
    }
}
