package com.example.protocol

import android.content.Context
import com.example.util.AppDebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

enum class TransferStatus(val label: String) {
    QUEUED("Ожидание пира"),
    CONNECTING("Подключение"),
    DOWNLOADING("Загрузка"),
    COMPLETED("Готово"),
    FAILED("Ошибка"),
    CANCELLED("Отменено")
}

data class TransferItem(
    val id: Long,
    val hubKey: String,
    val peerNick: String,
    val fileName: String,
    val remotePath: String,
    val tth: String?,
    val totalBytes: Long,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: TransferStatus = TransferStatus.QUEUED,
    val errorMessage: String? = null,
    val localPath: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        else if (status == TransferStatus.COMPLETED) 1f else 0f
}

/**
 * Manages the local download queue and real NMDC / ADC Client-to-Client (C2C) TCP transfers.
 */
class TransferManager(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val idGen = AtomicLong(1L)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val downloadsDir: File = File(context.applicationContext.filesDir, "downloads").apply {
        mkdirs()
    }

    private val _items = MutableStateFlow<List<TransferItem>>(emptyList())
    val items: StateFlow<List<TransferItem>> = _items.asStateFlow()

    fun enqueueFile(
        hubKey: String,
        peerNick: String,
        fileName: String,
        remotePath: String,
        tth: String?,
        totalBytes: Long
    ): TransferItem {
        val safeName = sanitizeFileName(fileName)
        val item = TransferItem(
            id = idGen.getAndIncrement(),
            hubKey = hubKey,
            peerNick = peerNick,
            fileName = safeName,
            remotePath = remotePath,
            tth = tth,
            totalBytes = totalBytes.coerceAtLeast(0L),
            status = TransferStatus.QUEUED
        )
        _items.update { listOf(item) + it }
        return item
    }

    fun enqueueFileList(hubKey: String, peerNick: String): TransferItem =
        enqueueFile(
            hubKey = hubKey,
            peerNick = peerNick,
            fileName = "${sanitizeFileName(peerNick)}_files.xml.bz2",
            remotePath = "files.xml.bz2",
            tth = null,
            totalBytes = 0L
        )

    fun findQueuedForPeer(peerNick: String): TransferItem? {
        if (peerNick.isBlank()) return null
        return _items.value.lastOrNull {
            it.status == TransferStatus.QUEUED &&
                !activeJobs.containsKey(it.id) &&
                it.peerNick.equals(peerNick, ignoreCase = true)
        }
    }

    fun failQueuedForPeer(peerNick: String, reason: String) {
        val affected = _items.value.filter {
            it.status == TransferStatus.QUEUED && it.peerNick.equals(peerNick, ignoreCase = true)
        }
        affected.forEach { item ->
            updateItem(item.id) {
                it.copy(
                    status = TransferStatus.FAILED,
                    speedBytesPerSec = 0L,
                    errorMessage = reason
                )
            }
        }
        if (affected.isNotEmpty()) {
            AppDebugLog.warn(
                tag = "Transfer",
                message = "Отмена загрузки у $peerNick: $reason",
                context = mapOf("peer" to peerNick, "count" to affected.size.toString())
            )
        }
    }

    fun failTransfer(itemId: Long, reason: String) {
        val item = _items.value.find { it.id == itemId } ?: return
        updateItem(itemId) {
            it.copy(
                status = TransferStatus.FAILED,
                speedBytesPerSec = 0L,
                errorMessage = reason
            )
        }
        AppDebugLog.warn(
            tag = "Transfer",
            message = "Ошибка загрузки у ${item.peerNick}: $reason",
            context = baseContext(item, "NMDC", "accepted")
        )
    }

    /**
     * Handles an incoming `$ConnectToMe <myNick> <ip>:<port>` or ADC `DCTM` from a hub session.
     * Prefers matching [preferredPeerNick] when known (e.g. ADC DCTM), else oldest queued on that hub.
     */
    fun handleIncomingConnectToMe(
        hubKey: String,
        myNick: String,
        ip: String,
        port: Int,
        preferredPeerNick: String? = null,
        isAdc: Boolean = false
    ) {
        if (port !in 1..65535 || ip.isBlank()) {
            AppDebugLog.warn(
                tag = "Transfer",
                message = "Некорректный адрес C2C: $ip:$port",
                context = mapOf("hub" to hubKey, "peer" to preferredPeerNick.orEmpty())
            )
            return
        }
        val preferred = if (!preferredPeerNick.isNullOrBlank()) {
            _items.value.lastOrNull {
                it.hubKey == hubKey &&
                    it.status == TransferStatus.QUEUED &&
                    it.peerNick.equals(preferredPeerNick, ignoreCase = true)
            }
        } else null
        val candidate = preferred
            ?: _items.value.lastOrNull {
                it.hubKey == hubKey && it.status == TransferStatus.QUEUED
            } ?: return

        startC2cDownload(candidate.id, myNick, ip, port, isAdc = isAdc)
    }

    /**
     * Runs an NMDC `$ADCGET` download directly on an incoming socket accepted by [PeerServer]
     * (used when we are Active and a Passive peer connects back to us).
     */
    fun downloadFromAcceptedNmdcSocket(
        itemId: Long,
        socket: Socket,
        input: InputStream,
        output: OutputStream,
        peerSupportsAdcGet: Boolean
    ) {
        val item = _items.value.find { it.id == itemId } ?: run {
            runCatching { socket.close() }
            return
        }
        if (activeJobs.containsKey(itemId)) {
            runCatching { socket.close() }
            return
        }
        val bufferedInput = input as? BufferedInputStream ?: BufferedInputStream(input, COMMAND_BUFFER_BYTES)
        val job = scope.launch {
            var partialFile: File? = null
            try {
                updateItem(itemId) {
                    it.copy(status = TransferStatus.CONNECTING, errorMessage = null, speedBytesPerSec = 0L)
                }
                val targetSpec = buildNmdcAdcGetTarget(item, peerSupportsAdcGet)
                writeCmd(output, "\$ADCGET $targetSpec 0 -1|")
                AppDebugLog.info(
                    tag = "Transfer",
                    message = "Active->Passive NMDC \$ADCGET $targetSpec",
                    context = baseContext(item, "NMDC", "accepted")
                )

                val response = readPipeCommand(bufferedInput)
                    ?: throw IllegalStateException("Пассивный пир закрыл соединение до начала передачи")
                if (response.startsWith("\$MaxedOut")) {
                    throw IllegalStateException("У пользователя нет свободных слотов")
                }
                if (response.startsWith("\$Error ")) {
                    throw IllegalStateException(response.removePrefix("\$Error "))
                }
                if (!response.startsWith("\$ADCSND ")) {
                    throw IllegalStateException("Неожиданный ответ пира: $response")
                }
                val byteCount = response.trim().split(' ').lastOrNull()?.toLongOrNull() ?: item.totalBytes
                partialFile = streamToDisk(itemId, item, bufferedInput, byteCount)
            } catch (ce: CancellationException) {
                partialFile?.delete()
                updateItem(itemId) { it.copy(status = TransferStatus.CANCELLED, speedBytesPerSec = 0L) }
                throw ce
            } catch (e: Exception) {
                partialFile?.delete()
                handleTransferError(item, e, protocol = "NMDC", endpoint = "accepted")
            } finally {
                runCatching { socket.close() }
                activeJobs.remove(itemId)
            }
        }
        activeJobs[itemId] = job
    }

    /**
     * Runs an ADC `CGET` download directly on an incoming socket accepted by [PeerServer].
     */
    fun downloadFromAcceptedAdcSocket(
        itemId: Long,
        socket: Socket,
        input: InputStream,
        output: OutputStream
    ) {
        val item = _items.value.find { it.id == itemId } ?: run {
            runCatching { socket.close() }
            return
        }
        if (activeJobs.containsKey(itemId)) {
            runCatching { socket.close() }
            return
        }
        val bufferedInput = input as? BufferedInputStream ?: BufferedInputStream(input, COMMAND_BUFFER_BYTES)
        val job = scope.launch {
            var partialFile: File? = null
            try {
                updateItem(itemId) {
                    it.copy(status = TransferStatus.CONNECTING, errorMessage = null, speedBytesPerSec = 0L)
                }
                partialFile = performAdcGetExchange(item, bufferedInput, output, endpoint = "accepted")
            } catch (ce: CancellationException) {
                partialFile?.delete()
                updateItem(itemId) { it.copy(status = TransferStatus.CANCELLED, speedBytesPerSec = 0L) }
                throw ce
            } catch (e: Exception) {
                partialFile?.delete()
                handleTransferError(item, e, protocol = "ADC", endpoint = "accepted")
            } finally {
                runCatching { socket.close() }
                activeJobs.remove(itemId)
            }
        }
        activeJobs[itemId] = job
    }

    fun startC2cDownload(itemId: Long, myNick: String, ip: String, port: Int, isAdc: Boolean = false) {
        val item = _items.value.find { it.id == itemId } ?: return
        if (activeJobs.containsKey(itemId)) return

        val endpoint = "$ip:$port"
        val proto = if (isAdc) "ADC" else "NMDC"
        updateItem(itemId) {
            it.copy(status = TransferStatus.CONNECTING, errorMessage = null, speedBytesPerSec = 0L)
        }

        val job = scope.launch {
            var socket: Socket? = null
            var partialFile: File? = null
            try {
                socket = Socket().apply {
                    tcpNoDelay = true
                    connect(InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS)
                    soTimeout = READ_TIMEOUT_MS
                }
                val input = BufferedInputStream(socket.getInputStream(), COMMAND_BUFFER_BYTES)
                val output = socket.getOutputStream()
                val safeMyNick = NmdcProtocol.sanitizeNick(myNick)

                if (isAdc) {
                    val (_, cid) = AdcProtocol.generatePidAndCid("client:$safeMyNick")
                    writeCmd(output, "CSUP ADBASE ADTIGR ADBZIP\n")
                    writeCmd(output, "CINF ID$cid\n")
                    var adcReady = false
                    val startWait = System.currentTimeMillis()
                    while (!adcReady && System.currentTimeMillis() - startWait < HANDSHAKE_TIMEOUT_MS) {
                        val line = readLineCommand(input) ?: break
                        if (line.startsWith("CINF ")) adcReady = true
                        else if (line.startsWith("CSTA ") && !line.startsWith("CSTA 0")) {
                            throw IllegalStateException(AdcProtocol.unescapeField(line.substringAfter(' ')))
                        }
                    }
                    if (!adcReady) throw IllegalStateException("Тайм-аут ADC C2C рукопожатия ($endpoint)")
                    partialFile = performAdcGetExchange(item, input, output, endpoint = endpoint)
                } else {
                    writeCmd(output, "\$MyNick $safeMyNick|")
                    writeCmd(output, "\$Lock EXTENDEDPROTOCOLABCABCABCABCABCABC Pk=BeeDC1.0|")

                    var peerSupportsAdcGet = false
                    var gotDirection = false
                    var gotKey = false
                    val startWait = System.currentTimeMillis()

                    while (!(gotDirection && gotKey) && System.currentTimeMillis() - startWait < HANDSHAKE_TIMEOUT_MS) {
                        val line = readPipeCommand(input) ?: break
                        when {
                            line.startsWith("\$Supports ") -> {
                                peerSupportsAdcGet = line.contains("ADCGet", ignoreCase = true)
                            }
                            line.startsWith("\$Lock ") -> {
                                val lockPayload = line.removePrefix("\$Lock ").substringBefore(" Pk=")
                                if (lockPayload.startsWith("EXTENDEDPROTOCOL")) {
                                    writeCmd(output, "\$Supports MiniSlots XmlBZList ADCGet TTHL TTHF|")
                                }
                                val randDir = Random.nextInt(25_000, 32_700)
                                writeCmd(output, "\$Direction Download $randDir|")
                                writeCmd(output, "\$Key ${NmdcProtocol.lockToKey(lockPayload)}|", Charsets.ISO_8859_1)
                            }
                            line.startsWith("\$Direction ") -> {
                                gotDirection = true
                            }
                            line.startsWith("\$Key ") -> {
                                gotKey = true
                            }
                            line.startsWith("\$MaxedOut") -> {
                                throw IllegalStateException("У пользователя нет свободных слотов")
                            }
                            line.startsWith("\$Error ") -> {
                                throw IllegalStateException(line.removePrefix("\$Error "))
                            }
                        }
                    }

                    if (!(gotDirection && gotKey)) {
                        throw IllegalStateException("Тайм-аут рукопожатия с пиром ($endpoint)")
                    }

                    val targetSpec = buildNmdcAdcGetTarget(item, peerSupportsAdcGet)
                    writeCmd(output, "\$ADCGET $targetSpec 0 -1|")

                    val response = readPipeCommand(input)
                        ?: throw IllegalStateException("Пир закрыл соединение до начала передачи")
                    if (response.startsWith("\$MaxedOut")) {
                        throw IllegalStateException("У пользователя нет свободных слотов")
                    }
                    if (response.startsWith("\$Error ")) {
                        throw IllegalStateException(response.removePrefix("\$Error "))
                    }
                    if (!response.startsWith("\$ADCSND ")) {
                        throw IllegalStateException("Неожиданный ответ пира: $response")
                    }

                    val byteCount = response.trim().split(' ').lastOrNull()?.toLongOrNull() ?: item.totalBytes
                    partialFile = streamToDisk(itemId, item, input, byteCount)
                }
            } catch (ce: CancellationException) {
                partialFile?.delete()
                updateItem(itemId) { it.copy(status = TransferStatus.CANCELLED, speedBytesPerSec = 0L) }
                throw ce
            } catch (e: Exception) {
                partialFile?.delete()
                handleTransferError(item, e, protocol = proto, endpoint = endpoint)
            } finally {
                runCatching { socket?.close() }
                activeJobs.remove(itemId)
            }
        }
        activeJobs[itemId] = job
    }

    private suspend fun performAdcGetExchange(
        item: TransferItem,
        input: BufferedInputStream,
        output: OutputStream,
        endpoint: String
    ): File {
        val target = buildAdcTarget(item)
        writeCmd(output, "CGET file ${AdcProtocol.escapeField(target)} 0 -1\n")
        AppDebugLog.info(
            tag = "Transfer",
            message = "ADC CGET $target",
            context = baseContext(item, "ADC", endpoint)
        )
        val response = readLineCommand(input)
            ?: throw IllegalStateException("ADC-пир закрыл соединение до начала передачи")
        if (response.startsWith("CSTA ")) {
            throw IllegalStateException(AdcProtocol.unescapeField(response.substringAfter(' ')))
        }
        if (!response.startsWith("CSND ")) {
            throw IllegalStateException("Неожиданный ADC-ответ: $response")
        }
        val byteCount = response.split(' ').lastOrNull()?.toLongOrNull() ?: item.totalBytes
        return streamToDisk(item.id, item, input, byteCount)
    }

    private fun buildAdcTarget(item: TransferItem): String = when {
        item.remotePath.equals("files.xml.bz2", ignoreCase = true) -> "files.xml.bz2"
        item.tth != null -> "TTH/${item.tth}"
        else -> item.remotePath.replace('\\', '/')
    }

    private fun buildNmdcAdcGetTarget(item: TransferItem, peerSupportsAdcGet: Boolean): String = when {
        item.remotePath.equals("files.xml.bz2", ignoreCase = true) -> "file files.xml.bz2"
        item.tth != null && peerSupportsAdcGet -> "file TTH/${item.tth}"
        else -> "file ${item.remotePath.replace('\\', '/')}"
    }

    private suspend fun streamToDisk(
        itemId: Long,
        item: TransferItem,
        input: InputStream,
        byteCount: Long
    ): File {
        val destFile = resolveSafeDestination(item.fileName)
        updateItem(itemId) {
            it.copy(
                status = TransferStatus.DOWNLOADING,
                totalBytes = if (byteCount > 0L) byteCount else it.totalBytes,
                localPath = destFile.absolutePath
            )
        }
        var completed = false
        try {
            FileOutputStream(destFile).use { fos ->
                val buf = ByteArray(STREAM_BUFFER_BYTES)
                var totalRead = 0L
                var windowBytes = 0L
                var lastTick = System.currentTimeMillis()
                while (byteCount <= 0L || totalRead < byteCount) {
                    currentCoroutineContext().ensureActive()
                    val maxRead = if (byteCount > 0L) {
                        minOf(buf.size.toLong(), byteCount - totalRead).toInt()
                    } else buf.size
                    val read = input.read(buf, 0, maxRead)
                    if (read <= 0) break
                    fos.write(buf, 0, read)
                    totalRead += read
                    windowBytes += read

                    val now = System.currentTimeMillis()
                    val dt = now - lastTick
                    if (dt >= PROGRESS_INTERVAL_MS) {
                        val speed = (windowBytes * 1000L) / dt.coerceAtLeast(1L)
                        updateItem(itemId) {
                            it.copy(downloadedBytes = totalRead, speedBytesPerSec = speed)
                        }
                        windowBytes = 0L
                        lastTick = now
                    }
                }
                fos.flush()
                if (byteCount > 0L && totalRead < byteCount) {
                    throw IllegalStateException("Передача прервана ($totalRead из $byteCount Б)")
                }
                completed = true
                updateItem(itemId) {
                    it.copy(
                        downloadedBytes = totalRead,
                        totalBytes = maxOf(it.totalBytes, totalRead),
                        speedBytesPerSec = 0L,
                        status = TransferStatus.COMPLETED,
                        localPath = destFile.absolutePath
                    )
                }
                AppDebugLog.info(
                    tag = "Transfer",
                    message = "Загрузка завершена: ${item.fileName} ($totalRead Б)",
                    context = mapOf("peer" to item.peerNick, "bytes" to totalRead.toString())
                )
            }
        } finally {
            if (!completed) {
                runCatching { destFile.delete() }
            }
        }
        return destFile
    }

    private fun handleTransferError(
        item: TransferItem,
        e: Exception,
        protocol: String,
        endpoint: String
    ) {
        val msg = e.message?.ifBlank { e.javaClass.simpleName } ?: "Ошибка передачи"
        AppDebugLog.error(
            tag = "Transfer",
            message = "Ошибка передачи от ${item.peerNick}: $msg",
            throwable = e,
            context = baseContext(item, protocol, endpoint)
        )
        updateItem(item.id) {
            it.copy(
                status = TransferStatus.FAILED,
                speedBytesPerSec = 0L,
                errorMessage = msg
            )
        }
    }

    private fun baseContext(item: TransferItem, protocol: String, endpoint: String): Map<String, String> =
        buildMap {
            put("protocol", protocol)
            put("endpoint", endpoint)
            put("peer", item.peerNick)
            put("hub", item.hubKey)
            put("file", item.fileName)
            if (!item.tth.isNullOrBlank()) put("tth", item.tth)
        }

    fun cancel(itemId: Long) {
        activeJobs.remove(itemId)?.cancel()
        updateItem(itemId) { it.copy(status = TransferStatus.CANCELLED, speedBytesPerSec = 0L) }
    }

    fun retry(itemId: Long) {
        updateItem(itemId) {
            it.copy(
                status = TransferStatus.QUEUED,
                downloadedBytes = 0L,
                speedBytesPerSec = 0L,
                errorMessage = null
            )
        }
    }

    fun retryAllFailed(): List<TransferItem> {
        val failed = _items.value.filter { it.status == TransferStatus.FAILED }
        if (failed.isEmpty()) return emptyList()
        val failedIds = failed.map { it.id }.toSet()
        _items.update { list ->
            list.map { item ->
                if (item.id in failedIds) {
                    item.copy(
                        status = TransferStatus.QUEUED,
                        downloadedBytes = 0L,
                        speedBytesPerSec = 0L,
                        errorMessage = null
                    )
                } else item
            }
        }
        return failed
    }

    fun remove(itemId: Long) {
        activeJobs.remove(itemId)?.cancel()
        _items.update { list -> list.filterNot { it.id == itemId } }
    }

    fun clearCompleted() {
        _items.update { list ->
            list.filterNot { it.status == TransferStatus.COMPLETED || it.status == TransferStatus.CANCELLED }
        }
    }

    private fun updateItem(id: Long, transform: (TransferItem) -> TransferItem) {
        _items.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun writeCmd(out: OutputStream, cmd: String, charset: Charset = Charsets.UTF_8) {
        out.write(cmd.toByteArray(charset))
        out.flush()
    }

    private fun readPipeCommand(input: BufferedInputStream): String? = readDelimitedCommand(input, '|')

    private fun readLineCommand(input: BufferedInputStream): String? = readDelimitedCommand(input, '\n')

    private fun readDelimitedCommand(input: BufferedInputStream, delimiter: Char): String? {
        val baos = ByteArrayOutputStream(256)
        while (baos.size() < MAX_COMMAND_BYTES) {
            val b = input.read()
            if (b == -1) return null
            if (b == delimiter.code) {
                return baos.toString("UTF-8")
            }
            baos.write(b)
        }
        return baos.toString("UTF-8")
    }

    /**
     * Prevents path traversal by stripping directory separators, parent refs, and control chars.
     */
    internal fun sanitizeFileName(raw: String): String {
        val stripped = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[\\u0000-\\u001F<>:\"|?*]"), "_")
            .replace("..", "_")
            .trim()
        return stripped.take(160).ifEmpty { "download_${System.currentTimeMillis()}.bin" }
    }

    private fun resolveSafeDestination(rawFileName: String): File {
        val safe = sanitizeFileName(rawFileName)
        val candidate = File(downloadsDir, safe)
        val baseCanonical = downloadsDir.canonicalPath + File.separator
        val candidateCanonical = candidate.canonicalPath
        if (!candidateCanonical.startsWith(baseCanonical)) {
            throw SecurityException("Недопустимый путь файла")
        }
        return candidate
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val HANDSHAKE_TIMEOUT_MS = 12_000L
        private const val PROGRESS_INTERVAL_MS = 350L
        private const val COMMAND_BUFFER_BYTES = 32 * 1024
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val MAX_COMMAND_BYTES = 8192
    }
}
